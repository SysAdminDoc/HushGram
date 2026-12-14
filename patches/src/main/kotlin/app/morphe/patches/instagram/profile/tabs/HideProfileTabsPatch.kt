/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.tabs

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.stories.seen.hashedIdGetters
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import app.morphe.patches.instagram.misc.extension.modelUser

private const val PATCH = "Hide profile tabs"
internal const val PROFILE_TABS = "$EXTENSION_PACKAGE/profile/ProfileTabs;"
internal const val TABS_HOOK = "$PROFILE_TABS->tabs(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/List;)Ljava/util/List;"
internal const val PROFILE_MADE = "$PROFILE_TABS->made(Ljava/lang/Object;Ljava/lang/Object;)V"

private const val LIST = "Ljava/util/List;"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private val BytecodePatchContext.USER: String get() = modelUser

/** The signed-in account, whose `getUserId()` keeps its name, so your own profile is told apart. */
private const val SIGNED_IN = "Lcom/instagram/common/session/UserSession;"
private const val SIGNED_IN_ID = "getUserId"

/** The keys Instagram gives the profile's tabs, which the builder of a profile's tab list names. */
internal val PROFILE_TAB_KEYS = listOf(
    "profile_media_grid", "profile_clips", "profile_reposts", "profile_tagged_media_photos_of_you",
)

/**
 * Leaves the Subscriptions (#721), Reels, Reposts and Tagged tabs off profiles as the user picks,
 * once for your own profile and once for everyone else's (#296). Included in the default selection
 * with nothing picked, so every tab stays until the user turns one off.
 *
 * Instagram builds the list of a profile's tab keys in one method, and the strip, the pager and the
 * tab providers are made from that list. The patch hands the list to the extension just before the
 * method returns it, with the builder (which keeps the signed-in session) and the profile's user,
 * so a tab is dropped by its key and not by where it sits, and the extension can tell your own
 * profile by comparing the two accounts' IDs. The grid is never offered. With a single tab left
 * Instagram draws no strip, as it does for an account that only has a grid. From 459 the builder
 * takes a profile model Instagram makes from the user, so the maker tells the extension which user
 * each one came from.
 */
@Suppress("unused")
val hideProfileTabsPatch = bytecodePatch(
    name = "Hide profile tabs",
    description = "Lets you take the Subscriptions, Reels, Reposts and Tagged tabs off profiles, yours and other people's, and keep " +
        "the grid. Starts with every tab showing. Pick which to hide in HushGram settings > Profiles.",
    default = true,
) {
    category("Profiles")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("profileTabs")
        hideProfileTabs(findTabList())
        enableStatus("profileTabs")
    }
}

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * Where the hook goes: the builder of a profile's tab keys and its one return, the registers
 * holding the builder, the user and the list there, a free local for each of those past v15 (a
 * call names v15 at most, so the hook copies them down first), the builder's field keeping the
 * signed-in session and the user's getter of its ID.
 */
internal class TabListSite(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val returns: Int,
    val register: Int,
    val self: Int,
    val user: Int,
    val scratch: List<Int>,
    val session: String,
    val userId: String,
    /** Where the builder takes a profile model made from the user (459 on), the maker of it; else null. */
    val maker: ProfileMakerSite? = null,
)

/**
 * The static method making the builder's profile model from a user: its returns, each with the
 * register it answers, and the user's register, all v15 or lower so a call can name them.
 */
internal class ProfileMakerSite(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val returns: List<Pair<Int, Int>>,
    val user: Int,
)

/**
 * Finds the builder of a profile's tab keys: the one method taking a user, or a model of the profile
 * (459 on), and answering a list that names all four of [PROFILE_TAB_KEYS]. It has to be the only
 * one, and return in one place, with nothing jumping onto that return, since a jump keeps its
 * target on the original instruction and would skip the hook. The builder and what it takes have to
 * be in their own registers there, the builder's class has to keep one signed-in session, and the
 * user's ID has to come from the one getter its hashCode() asks. When the builder takes a profile
 * model, the code asking it for the tabs has to make that model from a user with one static method
 * ([findProfileMaker]). Fails before anything changes when any of that isn't so, since that's an
 * update this patch hasn't seen.
 */
internal fun BytecodePatchContext.findTabList(): TabListSite {
    val found = classesLoadingString(PROFILE_TAB_KEYS.last()).flatMap { holder ->
        holder.methods.filter { method ->
            method.returnType == LIST && method.parameterTypes.size == 1 && method.parameterTypes[0].toString().startsWith("L") &&
                PROFILE_TAB_KEYS.all { key -> loadsString(method, key) }
        }.map { holder to it }
    }
    val (holder, builder) = found.singleOrNull()
        ?: refuse("expected one builder of a profile's tab keys, found ${found.size}")
    val profile = builder.parameterTypes.single().toString()
    val maker = if (profile == USER) null else findProfileMaker(builder, profile)
    val where = "${builder.definingClass}->${builder.name}"
    val code = builder.implementation?.instructions?.toList().orEmpty()
    val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
    val at = returns.singleOrNull() ?: refuse("$where returns in ${returns.size} places")
    if (at in builder.jumpTargets()) refuse("$where has a jump onto its return")
    val register = (code[at] as OneRegisterInstruction).registerA

    // The hook reads the builder and the user where the list goes back.
    if (AccessFlags.STATIC.isSet(builder.accessFlags)) refuse("$where is static, so it keeps no signed-in session")
    builder.requireThisIntact(PATCH, listOf(at))
    builder.requireParameterIntact(PATCH, 0, listOf(at))
    val self = builder.localRegisterCount()
    val user = builder.parameterRegisterNumber(0)
    // 458's builder keeps nineteen registers, which puts this and the user past v15, where a call
    // can't name them. Each one up there is copied to a local nothing reads at the return.
    val read = listOf(self, user, register)
    val scratch = builder.freeLocalsAt(PATCH, at, read.count { it > 15 }, except = read)

    // The extension reads the session off the builder, so the class and the field are public.
    val sessions = holder.fields.filter { it.type == SIGNED_IN && !AccessFlags.STATIC.isSet(it.accessFlags) }
    val session = sessions.singleOrNull()
        ?: refuse("expected ${holder.type} to keep one $SIGNED_IN, found ${sessions.size}")
    if (!AccessFlags.PUBLIC.isSet(holder.accessFlags) || !AccessFlags.PUBLIC.isSet(session.accessFlags)) {
        refuse("${holder.type}->${session.name} isn't public, so the extension can't read the session")
    }
    val signedIn = classDefByOrNull(SIGNED_IN) ?: refuse("$SIGNED_IN isn't in this build")
    signedIn.methods.singleOrNull {
        it.name == SIGNED_IN_ID && it.parameterTypes.isEmpty() && it.returnType == STRING &&
            AccessFlags.PUBLIC.isSet(it.accessFlags) && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("$SIGNED_IN has no public $SIGNED_IN_ID()")
    if (!AccessFlags.PUBLIC.isSet(signedIn.accessFlags)) refuse("$SIGNED_IN isn't public, so the extension can't reach it")

    // The user model hashes its ID, so hashCode() asks its one getter of it (or runs its code, on 454).
    val userClass = classDefByOrNull(USER) ?: refuse("$USER isn't in this build")
    val hashCode = userClass.methods.singleOrNull {
        it.name == "hashCode" && it.parameterTypes.isEmpty() && it.returnType == "I" && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: refuse("$USER has no hashCode()")
    val idGetters = hashedIdGetters(userClass.methods, hashCode)
    val idGetter = idGetters.singleOrNull()
        ?: refuse("expected $USER's hashCode() to ask one getter of its ID, found $idGetters")
    val getter = userClass.methods.singleOrNull { it.name == idGetter && it.parameterTypes.isEmpty() && it.returnType == STRING }
        ?: refuse("$USER has no $idGetter()")
    if (!AccessFlags.PUBLIC.isSet(userClass.accessFlags) || !AccessFlags.PUBLIC.isSet(getter.accessFlags)) {
        refuse("$USER->$idGetter isn't public, so the extension can't read the ID")
    }

    return TabListSite(
        builder.definingClass, builder.name, builder.parameterTypes.map(CharSequence::toString), at, register,
        self, user, scratch, "${holder.type}->${session.name}:$SIGNED_IN", "$USER->$idGetter()$STRING", maker,
    )
}

/**
 * The maker of the builder's [profile] model: the one static method taking a user and answering
 * [profile] that the classes calling the builder call. Each of its returns has to answer a register
 * a call can name, with the user still in its own register there, and nothing jumping onto it.
 */
private fun BytecodePatchContext.findProfileMaker(builder: Method, profile: String): ProfileMakerSite {
    val where = "${builder.definingClass}->${builder.name}"
    val makers = classesCalling(builder.definingClass, builder.name).flatMap { caller ->
        caller.methods.flatMap { method -> method.implementation?.instructions?.toList() ?: emptyList() }
    }.mapNotNull { instruction ->
        ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.takeIf {
            (instruction.opcode == Opcode.INVOKE_STATIC || instruction.opcode == Opcode.INVOKE_STATIC_RANGE) &&
                it.returnType == profile && it.parameterTypes.map(CharSequence::toString) == listOf(USER)
        }
    }.distinctBy { "${it.definingClass}->${it.name}" }
    val made = makers.singleOrNull()
        ?: refuse("$where takes a $profile, and the code asking it makes one from a $USER with ${makers.size} static methods, not one")
    val maker = classDefByOrNull(made.definingClass)?.methods?.singleOrNull {
        it.name == made.name && it.returnType == profile && it.parameterTypes.map(CharSequence::toString) == listOf(USER)
    } ?: refuse("${made.definingClass}->${made.name}, the maker of $profile, isn't in this build")
    val makerWhere = "${maker.definingClass}->${maker.name}"
    if (!AccessFlags.STATIC.isSet(maker.accessFlags)) refuse("$makerWhere, the maker of $profile, isn't static")
    val code = maker.implementation?.instructions?.toList().orEmpty()
    val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
    if (returns.isEmpty()) refuse("$makerWhere never returns its $profile")
    if (returns.any { it in maker.jumpTargets() }) refuse("$makerWhere has a jump onto a return")
    maker.requireParameterIntact(PATCH, 0, returns)
    val user = maker.parameterRegisterNumber(0)
    val answers = returns.map { it to (code[it] as OneRegisterInstruction).registerA }
    if (user > 15 || answers.any { it.second > 15 }) refuse("$makerWhere keeps the user or its $profile past v15")
    return ProfileMakerSite(maker.definingClass, maker.name, maker.parameterTypes.map(CharSequence::toString), answers, user)
}

/**
 * Hands the builder, the user and the list to [TABS_HOOK] right before the builder returns the
 * list, copying any of them kept past v15 to a free local first, and returns what comes back. Writes the two readers the hook tells your own profile with:
 * the profile's ID and the signed-in account's.
 */
internal fun BytecodePatchContext.hideProfileTabs(site: TabListSite) {
    val extension = mutableClassDefBy(PROFILE_TABS)
    fun stub(name: String): MutableMethod = extension.methods.singleOrNull {
        it.name == name && it.returnType == STRING && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(CharSequence::toString) == listOf(OBJECT)
    } ?: refuse("$PROFILE_TABS has no static $STRING $name($OBJECT)")
    val profileId = stub("profileId")
    val viewerId = stub("viewerId")
    val made = PROFILE_MADE.substringAfter("->")
    if (site.maker != null && extension.methods.none {
            "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == made && AccessFlags.STATIC.isSet(it.accessFlags)
        }
    ) {
        refuse("$PROFILE_TABS has no static $made")
    }

    site.maker?.let { maker ->
        val method = mutableClassDefBy(maker.type).methods.single {
            it.name == maker.name && it.parameterTypes.map(CharSequence::toString) == maker.parameters
        }
        for ((at, answer) in maker.returns.sortedByDescending { it.first }) {
            method.addInstructions(at, "invoke-static { v${maker.user}, v$answer }, $PROFILE_MADE")
        }
    }
    val builder = mutableClassDefBy(site.type).methods.single {
        it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters
    }
    val scratch = site.scratch.iterator()
    val moves = StringBuilder()
    fun pass(register: Int): Int {
        if (register <= 15) return register
        val to = scratch.next()
        moves.append("move-object${if (register > 255) "/16" else "/from16"} v$to, v$register\n")
        return to
    }
    val self = pass(site.self)
    val user = pass(site.user)
    val list = pass(site.register)
    builder.addInstructions(
        site.returns,
        "${moves}invoke-static { v$self, v$user, v$list }, $TABS_HOOK\nmove-result-object v${site.register}",
    )
    profileId.addInstructions(
        0,
        """
            check-cast p0, $USER
            invoke-virtual { p0 }, ${site.userId}
            move-result-object p0
            return-object p0
        """,
    )
    viewerId.addInstructionsWithLabels(
        0,
        """
            check-cast p0, ${site.type}
            iget-object p0, p0, ${site.session}
            if-nez p0, :signed_in
            const/4 p0, 0x0
            return-object p0
            :signed_in
            invoke-virtual { p0 }, $SIGNED_IN->$SIGNED_IN_ID()$STRING
            move-result-object p0
            return-object p0
        """,
    )
}
