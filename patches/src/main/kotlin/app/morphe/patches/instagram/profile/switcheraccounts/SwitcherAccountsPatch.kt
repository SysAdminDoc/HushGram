/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.switcheraccounts

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.download.USER
import app.morphe.patches.instagram.download.pandoGetter
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.filterEveryReturn
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.instagram.reels.partnership.isStaticStub
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Hide accounts from the switcher"

internal const val SWITCHER_ACCOUNTS = "$EXTENSION_PACKAGE/profile/SwitcherAccounts;"
internal const val SWITCHER_LIST = "$SWITCHER_ACCOUNTS->switcherList(Ljava/util/ArrayList;)Ljava/util/ArrayList;"
internal const val SWITCHER_MAP = "$SWITCHER_ACCOUNTS->switcherMap(Ljava/util/LinkedHashMap;)Ljava/util/LinkedHashMap;"
internal const val SWITCHER_USERS = "$SWITCHER_ACCOUNTS->users(Ljava/util/List;)V"
internal const val SWITCHER_ACCOUNTS_STATUS = "switcherAccounts"

/** The switcher's entry for one account, a Kotlin data class whose name Redex keeps. */
internal const val ACCOUNT_INFO = "Llibraries/foa/products/accountswitcher/model/UserAccountInfo;"

/** What the switcher's list logs a fetch of the phone's shared accounts under, and the type it gives a signed-out one. */
internal const val SWITCHER_SURFACE = "account_switcher"
internal const val SHARED_SIGNED_OUT = "LOGGED_OUT_SHARED"

/** The older account picker's module name, and the name of its list of signed-in users. */
internal const val PICKER_MODULE = "account_switch_fragment"
internal const val PICKER_USERS = "loggedInUsers"

private const val CONTEXT = "Landroid/content/Context;"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val BUNDLE = "Landroid/os/Bundle;"
private const val ARRAY_LIST = "Ljava/util/ArrayList;"
private const val LINKED_HASH_MAP = "Ljava/util/LinkedHashMap;"
private const val LINKED_LIST = "Ljava/util/LinkedList;"
private const val LIST = "Ljava/util/List;"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"

/**
 * Keeps the accounts on the user's list out of Instagram's account switchers (#1277). The
 * switcher that opens from holding the Profile tab or tapping your name on your profile reads the
 * phone's accounts from one list of UserAccountInfo, built from a map of the same; each of their
 * returns goes through the extension, which takes the listed ones out. The older account picker
 * (AccountSwitchFragment) keeps its signed-in users in a LinkedList the extension trims as it's
 * stored, reading each user's name through the User model's username getter; a build where that
 * can't be found keeps the picker as it is. Nothing is signed out. In the default selection with
 * its switch off and an empty list, so nothing changes until the user types accounts in.
 */
@Suppress("unused")
val switcherAccountsPatch = patch(
    name = "Hide accounts from the switcher",
    description = "Keeps the accounts on your list out of the account switcher you get by holding the Profile tab or " +
        "tapping your name on your profile. They stay signed in, and Show hidden accounts brings them back for 5 " +
        "minutes after your PIN or phone lock. Starts off. Turn it on in HushGram settings > Ads and privacy.",
) {
    category("Privacy")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(SWITCHER_ACCOUNTS_STATUS)
        hideSwitcherAccounts(findSwitcherAccounts())
        enableStatus(SWITCHER_ACCOUNTS_STATUS)
    }
}

/** The switcher's list and map of accounts, and the older picker's list of users when it's found. */
internal class SwitcherAccountTargets(val list: Method, val map: Method, val picker: PickerUsers?)

/** Where the older picker stores its users: [method], the register holding them, the index after the store, and the username stub's body. */
internal class PickerUsers(val method: Method, val register: Int, val at: Int, val username: String)

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * The method building the switcher's list, the one taking a Context, a session and a boolean that
 * loads both [SWITCHER_SURFACE] and [SHARED_SIGNED_OUT] and answers an ArrayList, and the map of
 * accounts it reads, the one method of its class it calls answering a LinkedHashMap. Refuses a build
 * whose UserAccountInfo no longer prints its user type and username, which the extension reads.
 */
internal fun findSwitcherAccounts(): SwitcherAccountTargets {
    val info = classDefByOrNull(ACCOUNT_INFO) ?: refuse("this build has no $ACCOUNT_INFO")
    val printout = info.methods.singleOrNull { it.name == "toString" && it.parameterTypes.isEmpty() && it.returnType == STRING }
        ?: refuse("$ACCOUNT_INFO has no toString of its own")
    if (!loadsString(printout, ", userType=") || !loadsString(printout, ", username=")) {
        refuse("$ACCOUNT_INFO no longer prints its user type and username")
    }
    val lists = classesLoadingString(SHARED_SIGNED_OUT).flatMap { it.methods }.filter {
        it.returnType == ARRAY_LIST && it.parameterTypes.map(Any::toString) == listOf(CONTEXT, USER_SESSION, "Z") &&
            loadsString(it, SWITCHER_SURFACE) && loadsString(it, SHARED_SIGNED_OUT)
    }
    val list = lists.singleOrNull() ?: refuse("expected one list of the switcher's accounts, found ${lists.size}")
    val maps = list.implementation!!.instructions.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        .filter {
            it.definingClass == list.definingClass && it.returnType == LINKED_HASH_MAP &&
                it.parameterTypes.map(Any::toString) == listOf(CONTEXT, USER_SESSION)
        }.distinctBy { it.name }
    val mapCall = maps.singleOrNull() ?: refuse("expected the switcher's list to read one map of accounts, found ${maps.size}")
    val map = classDefBy(list.definingClass).methods.singleOrNull {
        it.name == mapCall.name && it.returnType == LINKED_HASH_MAP && it.parameterTypes.map(Any::toString) == listOf(CONTEXT, USER_SESSION)
    } ?: refuse("${list.definingClass} has no ${mapCall.name} of its own")
    return SwitcherAccountTargets(list, map, findPickerUsers())
}

/** The older picker's users, or null with a note when this build's can't be found. */
internal fun findPickerUsers(): PickerUsers? = try {
    pickerUsers()
} catch (failure: PatchException) {
    patchLog.info("${failure.message}. $PATCH leaves the older account picker as it is.")
    null
}

/**
 * The picker's onCreate, the one loading [PICKER_MODULE] and [PICKER_USERS], copies the signed-in
 * users into a new LinkedList and stores it in a List field of its own, once. The hook goes right
 * after that store, where nothing jumps, and hands it the LinkedList.
 */
private fun pickerUsers(): PickerUsers {
    val creates = classesLoadingString(PICKER_USERS).flatMap { it.methods }.filter {
        it.name == "onCreate" && it.parameterTypes.map(Any::toString) == listOf(BUNDLE) &&
            loadsString(it, PICKER_USERS) && loadsString(it, PICKER_MODULE)
    }
    val create = creates.singleOrNull() ?: refuse("expected one account picker onCreate, found ${creates.size}")
    val code = create.implementation!!.instructions.toList()
    val stores = code.indices.filter { at ->
        val made = code[at]
        if (made.opcode != Opcode.NEW_INSTANCE || ((made as ReferenceInstruction).reference as TypeReference).type != LINKED_LIST) {
            return@filter false
        }
        val list = (made as OneRegisterInstruction).registerA
        val init = code.getOrNull(at + 1)
        val put = code.getOrNull(at + 2)
        val initCall = (init as? ReferenceInstruction)?.reference as? MethodReference
        val field = (put as? ReferenceInstruction)?.reference as? FieldReference
        init?.opcode == Opcode.INVOKE_DIRECT && initCall?.definingClass == LINKED_LIST && initCall.name == "<init>" &&
            initCall.parameterTypes.map(Any::toString) == listOf("Ljava/util/Collection;") &&
            (init as FiveRegisterInstruction).registerC == list &&
            put?.opcode == Opcode.IPUT_OBJECT && (put as TwoRegisterInstruction).registerA == list &&
            field?.definingClass == create.definingClass && field.type == LIST
    }
    val made = stores.singleOrNull() ?: refuse("expected the account picker to store its users once, found ${stores.size}")
    val at = made + 3
    if (at in create.jumpTargets()) refuse("something in ${create.definingClass}->onCreate jumps to where the hook goes")
    return PickerUsers(create, (code[made] as OneRegisterInstruction).registerA, at, usernameBody())
}

/** The body of the extension's username stub: the User model's username, or null for anything else. */
private fun usernameBody(): String {
    val extension = classDefByOrNull(SWITCHER_ACCOUNTS) ?: refuse("the extension has no $SWITCHER_ACCOUNTS")
    if (extension.methods.none { it.isStaticStub("username", listOf(OBJECT), STRING) }) {
        refuse("the extension has no static username(Object)String to fill")
    }
    val user = classDefByOrNull(USER) ?: refuse("$USER isn't in this build")
    if (!AccessFlags.PUBLIC.isSet(user.accessFlags)) refuse("$USER isn't public, so the extension can't reach it")
    val getter = pandoGetter(PATCH, USER, "username", STRING)
    if (!AccessFlags.PUBLIC.isSet(getter.accessFlags)) refuse("$USER->${getter.name} isn't public")
    return """
        instance-of v0, p0, $USER
        if-eqz v0, :none
        check-cast p0, $USER
        invoke-virtual { p0 }, $USER->${getter.name}()$STRING
        move-result-object v0
        return-object v0
        :none
        const/4 v0, 0x0
        return-object v0
    """
}

/** Hands the switcher's list and map to the extension at each return, and the picker's users as they're stored. */
internal fun hideSwitcherAccounts(targets: SwitcherAccountTargets) {
    mutable(targets.list).filterEveryReturn(PATCH, SWITCHER_LIST)
    mutable(targets.map).filterEveryReturn(PATCH, SWITCHER_MAP)
    val picker = targets.picker ?: return
    fillStub(SWITCHER_ACCOUNTS, "username", STRING, 2, picker.username)
    mutable(picker.method).addInstructions(
        picker.at,
        "invoke-static/range { v${picker.register} .. v${picker.register} }, $SWITCHER_USERS",
    )
}

private fun mutable(method: Method): MutableMethod = mutableClassDefBy(method.definingClass).methods.single {
    it.name == method.name && it.returnType == method.returnType &&
        it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
}
