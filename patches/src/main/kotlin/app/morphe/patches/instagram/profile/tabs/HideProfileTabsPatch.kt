/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.tabs

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.stories.seen.hashedIdGetters
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import app.morphe.patches.instagram.misc.extension.modelUser

private const val PATCH = "Hide profile tabs"
internal const val PROFILE_TABS = "$EXTENSION_PACKAGE/profile/ProfileTabs;"
internal const val TABS_HOOK = "$PROFILE_TABS->tabs(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/List;)Ljava/util/List;"
internal const val PROFILE_MADE = "$PROFILE_TABS->made(Ljava/lang/Object;Ljava/lang/Object;)V"
internal const val MODEL_ID = "modelId"

/** The key of a GraphQL tree's "id" field, the hash of its name, which Instagram reads a profile's ID with. */
internal const val TREE_ID_KEY = 0xd1b

private const val LIST = "Ljava/util/List;"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private val USER: String get() = modelUser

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
 * Instagram draws no strip, as it does for an account that only has a grid. The builder takes a
 * profile model Instagram makes from the user (`LX/0Ake;->A01` takes a `LX/0ANb;` on 386614099), so
 * the maker tells the extension which user each one came from. A model it lost track of has its ID
 * read off its GraphQL tree, the way Instagram reads it ([findModelId]).
 */
@Suppress("unused")
val hideProfileTabsPatch = patch(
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
    /** The maker of the profile model the builder takes, made from the user. */
    val maker: ProfileMakerSite,
    /** How Instagram reads the ID off that model, or null when this build's read wasn't found. */
    val modelId: ModelIdSite?,
)

/**
 * How Instagram reads a profile's ID off the model the builder takes: the [field] of the model's
 * [base] keeping the profile's GraphQL tree, and the tree's [getter] of a string field by its key.
 */
internal class ModelIdSite(val base: String, val field: String, val getter: String)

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
 * Finds the builder of a profile's tab keys: the one method taking a model of the profile and
 * answering a list that names all four of [PROFILE_TAB_KEYS]. It has to be the only one, and return
 * in one place, with nothing jumping onto that return, since a jump keeps its target on the original
 * instruction and would skip the hook. The builder and what it takes have to be in their own
 * registers there, the builder's class has to keep one signed-in session, and the user's ID has to
 * come from the one getter its hashCode() asks. The code asking it for the tabs has to make the model
 * from a user with one static method ([findProfileMaker]). Fails before anything changes when any of
 * that isn't so, since that's an update this patch hasn't seen.
 */
internal fun findTabList(): TabListSite {
    val found = classesLoadingString(PROFILE_TAB_KEYS.last()).flatMap { holder ->
        holder.methods.filter { method ->
            method.returnType == LIST && method.parameterTypes.size == 1 && method.parameterTypes[0].toString().startsWith("L") &&
                PROFILE_TAB_KEYS.all { key -> loadsString(method, key) }
        }.map { holder to it }
    }
    val (holder, builder) = found.singleOrNull()
        ?: refuse("expected one builder of a profile's tab keys, found ${found.size}")
    val profile = builder.parameterTypes.single().toString()
    val maker = findProfileMaker(builder, profile)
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
    // A builder keeping more than sixteen registers puts this and the model past v15, where a call
    // can't name them, so each one up there is copied to a local nothing reads at the return. 460's
    // keeps fifteen (`LX/0Ake;->A01` on 386614099, the same on the other three), so none is.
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

    // The user model hashes its ID: every 460 build's hashCode() runs its one getter's code inline (A0D's on all four).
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
        findModelIdOrWarn(profile),
    )
}

/**
 * Finds how Instagram reads the ID off a [profile] model. On 460 the model (`LX/0ANb;` on 386614099)
 * holds no user, only its base's GraphQL tree of the user, and Instagram reads the profile's ID with a
 * static method taking the base whose whole body asks the tree's string getter for the "id" field by
 * its key ([TREE_ID_KEY]): `LX/08mW;->A05(LX/07hF;)` on 386614099, which keeps it in the tree's own class
 * on most builds and in other classes on others (two of them on 386614048). The base, its field and
 * the tree's type have to be public for the extension to read them, and every such read has to ask the
 * same getter of the same field.
 */
internal fun findModelId(profile: String): ModelIdSite {
    val model = classDefByOrNull(profile) ?: refuse("$profile isn't in this build")
    val base = model.superclass?.takeIf { it != OBJECT } ?: refuse("$profile has no model base")
    val baseClass = classDefByOrNull(base) ?: refuse("$base, the base of $profile, isn't in this build")
    val reads = baseClass.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type.startsWith("L") }.flatMap { field ->
        classesAccessing(base, field.name, Opcode.IGET_OBJECT).flatMap { it.methods }.mapNotNull { idRead(it, base, field) }
    }.distinctBy { "${it.first.name}->${it.second}" }
    val (field, getter) = reads.singleOrNull()
        ?: refuse("expected one way Instagram reads the ID off $base, found ${reads.map { "${it.first.name}->${it.second}" }}")
    val tree = classDefByOrNull(field.type) ?: refuse("${field.type}, the tree $base keeps, isn't in this build")
    if (!AccessFlags.PUBLIC.isSet(baseClass.accessFlags) || !AccessFlags.PUBLIC.isSet(field.accessFlags) ||
        !AccessFlags.PUBLIC.isSet(tree.accessFlags)
    ) {
        refuse("$base->${field.name} isn't public, so the extension can't read the profile's ID")
    }
    return ModelIdSite(base, "$base->${field.name}:${field.type}", "${field.type}->$getter(I)$STRING")
}

/** [findModelId], or null with a note, so the tabs still go by the user each model was made from. */
private fun findModelIdOrWarn(profile: String): ModelIdSite? = try {
    findModelId(profile)
} catch (refusal: PatchException) {
    patchLog.info("${refusal.message}. $PATCH tells your own profile only by the user each model was made from.")
    null
}

/**
 * [field] and the name of the tree's getter [method] asks when its whole body is Instagram's ID read
 * of [base]: the tree out of [field] of its one parameter and the [TREE_ID_KEY] in either order, the
 * getter called with both, and its answer returned.
 */
private fun idRead(method: Method, base: String, field: Field): Pair<Field, String>? {
    if (!AccessFlags.STATIC.isSet(method.accessFlags) || method.returnType != STRING ||
        method.parameterTypes.map(CharSequence::toString) != listOf(base)
    ) {
        return null
    }
    val implementation = method.implementation ?: return null
    val code = implementation.instructions.filter { it.opcode != Opcode.NOP }
    if (code.size != 5) return null
    val read = code.take(2).singleOrNull { it.opcode == Opcode.IGET_OBJECT } as? TwoRegisterInstruction ?: return null
    val key = code.take(2).singleOrNull { (it as? NarrowLiteralInstruction)?.narrowLiteral == TREE_ID_KEY } as? OneRegisterInstruction
        ?: return null
    val tree = (read as ReferenceInstruction).reference as FieldReference
    if (tree.definingClass != base || tree.name != field.name || tree.type != field.type) return null
    if (read.registerB != implementation.registerCount - 1) return null
    val call = code[2] as? FiveRegisterInstruction ?: return null
    val getter = (call as? ReferenceInstruction)?.reference as? MethodReference ?: return null
    if (code[2].opcode != Opcode.INVOKE_INTERFACE || getter.definingClass != field.type || getter.returnType != STRING ||
        getter.parameterTypes.map(CharSequence::toString) != listOf("I") ||
        call.registerCount != 2 || call.registerC != read.registerA || call.registerD != key.registerA
    ) {
        return null
    }
    val answer = (code[3] as? OneRegisterInstruction)?.registerA
    if (code[3].opcode != Opcode.MOVE_RESULT_OBJECT || code[4].opcode != Opcode.RETURN_OBJECT ||
        (code[4] as OneRegisterInstruction).registerA != answer
    ) {
        return null
    }
    return field to getter.name
}

/**
 * The maker of the builder's [profile] model: the one static method taking a user and answering
 * [profile] that the classes calling the builder call. Each of its returns has to answer a register
 * a call can name, with the user still in its own register there, and nothing jumping onto it.
 */
private fun findProfileMaker(builder: Method, profile: String): ProfileMakerSite {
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
 * list, copying any of them kept past v15 to a free local first, and returns what comes back. Writes the readers the hook tells your own profile with:
 * the user's ID, the signed-in account's, and a field of the profile model's tree by its key when [TabListSite.modelId] was found.
 */
internal fun hideProfileTabs(site: TabListSite) {
    val extension = mutableClassDefBy(PROFILE_TABS)
    fun stub(name: String): MutableMethod = extension.methods.singleOrNull {
        it.name == name && it.returnType == STRING && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(CharSequence::toString) == listOf(OBJECT)
    } ?: refuse("$PROFILE_TABS has no static $STRING $name($OBJECT)")
    val profileId = stub("profileId")
    val viewerId = stub("viewerId")
    val modelId = extension.methods.singleOrNull {
        it.name == MODEL_ID && it.returnType == STRING && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(CharSequence::toString) == listOf(OBJECT, "I")
    } ?: refuse("$PROFILE_TABS has no static $STRING $MODEL_ID($OBJECT, int)")
    val made = PROFILE_MADE.substringAfter("->")
    if (extension.methods.none {
            "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == made && AccessFlags.STATIC.isSet(it.accessFlags)
        }
    ) {
        refuse("$PROFILE_TABS has no static $made")
    }

    val maker = site.maker
    val making = mutableClassDefBy(maker.type).methods.single {
        it.name == maker.name && it.parameterTypes.map(CharSequence::toString) == maker.parameters
    }
    for ((at, answer) in maker.returns.sortedByDescending { it.first }) {
        making.addInstructions(at, "invoke-static { v${maker.user}, v$answer }, $PROFILE_MADE")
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
    viewerId.addInstructions(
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
    // The model's tree asked for the field keyed p1, the way Instagram reads the profile's ID off it.
    site.modelId?.let { read ->
        modelId.addInstructions(
            0,
            """
                check-cast p0, ${read.base}
                iget-object p0, p0, ${read.field}
                if-nez p0, :tree
                const/4 p0, 0x0
                return-object p0
                :tree
                invoke-interface { p0, p1 }, ${read.getter}
                move-result-object p0
                return-object p0
            """,
        )
    }
}
