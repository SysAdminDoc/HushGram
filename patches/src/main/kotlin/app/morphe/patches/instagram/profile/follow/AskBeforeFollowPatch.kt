/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.follow

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.feed.confirm.publicStatic
import app.morphe.patches.instagram.feed.confirm.staticStub
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.uniqueMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable

private const val FOLLOW_PATCH = "Ask before a follow"

internal const val FOLLOW_CONFIRM = "$EXTENSION_PACKAGE/profile/FollowConfirm;"
internal const val HOLD_FOLLOW = "$FOLLOW_CONFIRM->hold(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;" +
    "[Ljava/lang/Object;)Z"

/** The public method the patch adds to the helper to run a private tap action again from the extension. */
internal const val FOLLOW_AGAIN_BRIDGE = "hushgramFollowAgain"

/** The extension's stubs the patch fills: the button's view, the status, the username and the follow again. */
internal const val VIEW_OF_STUB = "viewOf"
internal const val STATUS_OF_STUB = "statusOf"
internal const val USERNAME_OF_STUB = "usernameOf"
internal const val FOLLOW_AGAIN_STUB = "followAgain"

internal const val HOLD_FOLLOW_TAP = "$FOLLOW_CONFIRM->holdTap(Ljava/lang/Object;Ljava/lang/Object;)Z"

/** The stubs for the Follow button's own tap listener: what it holds, and the tap again. */
internal const val TAP_HELPER_STUB = "tapHelperOf"
internal const val TAP_SESSION_STUB = "tapSessionOf"
internal const val TAP_USER_STUB = "tapUserOf"
internal const val TAP_AGAIN_STUB = "tapAgain"

private const val VIEW_CLICK = "Landroid/view/View\$OnClickListener;"

/** Kept by name in every build: the Follow button every profile header and list row draws. */
internal const val FOLLOW_BUTTON_BASE = "Lcom/instagram/user/follow/FollowButtonBase;"

/** The status a Follow tap leaves, which only its enum's static setup loads. */
internal const val NOT_FOLLOWING = "FollowStatusNotFollowing"

internal const val FOLLOW_REVIEW = "$EXTENSION_PACKAGE/profile/FollowReview;"
internal const val SKIP_REVIEW = "$FOLLOW_REVIEW->skip(Ljava/lang/Object;)Z"

private const val CONTEXT = "Landroid/content/Context;"
private const val ON_CLICK = "Landroid/content/DialogInterface\$OnClickListener;"
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val SEARCH_CONTEXT = "Lcom/instagram/search/common/analytics/SearchContext;"
private const val DOUBLE = "Ljava/lang/Double;"
private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"
private const val OBJECTS = "[Ljava/lang/Object;"
private const val VIEW = "Landroid/view/View;"

/**
 * A Follow or Follow back button on a profile or in a Followers or Following list waits for a
 * question while the switch is on. Included in the default selection with its switch off, so asking
 * is the user's pick.
 */
@Suppress("unused")
val askBeforeFollowPatch = patch(
    name = "Ask before a follow",
    description = "Asks you to confirm before a Follow or Follow back button follows someone or sends them a " +
        "request, so a stray tap on a profile or in a Followers or Following list doesn't do it for you. " +
        "A second switch skips Instagram's \"Review this account before following\" sheet, so one tap follows. " +
        "Both start off. Turn them on in HushGram settings > Profiles.",
    default = true,
) {
    category("Profiles")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("askBeforeFollow")
        val button = findFollowButton()
        val tap = findFollowTap(button)
        askBeforeFollow(button)
        askBeforeFollowTap(tap)
        skipFollowReview(findReviewSheet())
        enableStatus("askBeforeFollow")
    }
}

private fun refuse(why: String): Nothing = throw PatchException("$FOLLOW_PATCH: $why")

/**
 * The Follow button's helper and its tap action, the status read, the button field, the user
 * model's field tree with its string getter, and the extension's stubs.
 */
internal class FollowButtonTargets(
    val helper: ClassDef,
    val action: MutableMethod,
    /** Where in the action's parameters the session and the account sit. */
    val sessionAt: Int,
    val userAt: Int,
    val status: Method,
    val button: Field,
    val buttonIsInterface: Boolean,
    val tree: Field,
    val stringGetter: MethodReference,
    val viewOf: MutableMethod,
    val statusOf: MutableMethod,
    val usernameOf: MutableMethod,
    val followAgain: MutableMethod,
)

private fun isPublic(flags: Int) = AccessFlags.PUBLIC.isSet(flags)
private fun isStatic(flags: Int) = AccessFlags.STATIC.isSet(flags)

/**
 * Finds what the hook needs and checks it before anything changes. FollowButtonBase.getHelper()
 * names the helper every Follow button runs its tap through. The status read is the helper's one
 * instance (session, user) method answering the enum whose setup loads [NOT_FOLLOWING], which names
 * the user model. The tap action is the helper's one instance void method taking the session second,
 * one search context, the user, one Double and a String last, all objects: each tap on a profile's
 * Follow button and a Followers or Following row's Follow or Follow back button comes here, before it
 * reads the status, updates the button or sends anything. Up to 458 it was public and took the post
 * third; 459 made it private, taking two more values in the post's place, behind a public wrapper
 * that takes the post and no Double, and the helper's static tap calls it straight. The button
 * field is the helper's field whose type has getHelper() answering the helper and getView(). The
 * username comes from the user model's field tree: the tree's (int) string getter the helper itself
 * calls right after loading "username".hashCode().
 */
internal fun findFollowButton(): FollowButtonTargets {
    val base = classDefByOrNull(FOLLOW_BUTTON_BASE) ?: refuse("the app has no $FOLLOW_BUTTON_BASE")
    val getHelper = base.methods.singleOrNull { it.name == "getHelper" && it.parameterTypes.isEmpty() }
        ?: refuse("$FOLLOW_BUTTON_BASE has no getHelper()")
    val helperType = getHelper.returnType
    val helper = classDefByOrNull(helperType) ?: refuse("getHelper() answers $helperType, which isn't in the app")
    if (!isPublic(helper.accessFlags)) refuse("the Follow button's helper $helperType isn't public")

    val statuses = helper.methods.filter { method ->
        val types = method.parameterTypes.map(Any::toString)
        !isStatic(method.accessFlags) && types.size == 2 && types[0] == USER_SESSION && isFollowStatus(method.returnType)
    }
    val status = statuses.singleOrNull()
        ?: refuse("expected one (session, user) status read in $helperType answering the follow status, found ${statuses.size}")
    if (!isPublic(status.accessFlags)) refuse("$helperType->${status.name} isn't public")
    val user = status.parameterTypes[1].toString()

    val actions = helper.methods.filter { method ->
        val types = method.parameterTypes.map(Any::toString)
        !isStatic(method.accessFlags) && method.returnType == "V" && types.size >= 5 && types[1] == USER_SESSION &&
            types.count { it == USER_SESSION } == 1 && types.count { it == SEARCH_CONTEXT } == 1 &&
            types.count { it == user } == 1 && types.count { it == DOUBLE } == 1 && types.last() == STRING &&
            types.all { it.startsWith("L") }
    }
    val action = actions.singleOrNull()
        ?: refuse("expected one tap action in $helperType taking a session, search context, user, Double and String, found ${actions.size}")
    val where = "$helperType->${action.name}"
    val parameters = action.parameterTypes.map(Any::toString)
    for (type in parameters) {
        val classDef = classDefByOrNull(type)
        if (classDef != null && !isPublic(classDef.accessFlags)) refuse("$where takes $type, which isn't public")
        if (classDef == null && !type.startsWith("Ljava/")) refuse("$where takes $type, which isn't in the app")
    }
    // Every parameter is an object, so parameter i sits in p(i + 1).
    if (action.implementation!!.registerCount - 1 > 255) refuse("$where keeps its parameters above v255")
    if (helper.methods.any { it.name == FOLLOW_AGAIN_BRIDGE }) refuse("$helperType already has $FOLLOW_AGAIN_BRIDGE")

    val buttons = helper.fields.filter { field ->
        if (isStatic(field.accessFlags)) return@filter false
        val type = classDefByOrNull(field.type) ?: return@filter false
        type.methods.any { it.name == "getHelper" && it.parameterTypes.isEmpty() && it.returnType == helperType } &&
            type.methods.any { it.name == "getView" && it.parameterTypes.isEmpty() && it.returnType == VIEW }
    }
    val button = buttons.singleOrNull() ?: refuse("expected one Follow button field in $helperType, found ${buttons.size}")
    if (!isPublic(button.accessFlags)) refuse("$helperType->${button.name} isn't public")
    val buttonClass = classDefByOrNull(button.type)!!
    if (!isPublic(buttonClass.accessFlags)) refuse("the Follow button type ${button.type} isn't public")

    val trees = userFields(user).filter { field ->
        !isStatic(field.accessFlags) && classDefByOrNull(field.type)?.let { AccessFlags.INTERFACE.isSet(it.accessFlags) } == true
    }
    val getters = helper.methods.flatMap { usernameReads(it) }
        .filter { read -> trees.any { it.type == read.definingClass } }
        .distinctBy { "${it.definingClass}->${it.name}" }
    val getter = getters.singleOrNull()
        ?: refuse("expected one username read on the user's field tree in $helperType, found ${getters.size}")
    val tree = trees.filter { it.type == getter.definingClass }.singleOrNull()
        ?: refuse("$user keeps more than one ${getter.definingClass}")
    if (!isPublic(tree.accessFlags)) refuse("${tree.definingClass}->${tree.name} isn't public")
    if (classDefByOrNull(tree.definingClass)?.let { isPublic(it.accessFlags) } != true) refuse("${tree.definingClass} isn't public")
    if (classDefByOrNull(getter.definingClass)?.let { isPublic(it.accessFlags) } != true) refuse("${getter.definingClass} isn't public")

    val mutableAction = mutableClassDefBy(helperType).methods.single {
        it.name == action.name && it.parameterTypes.map(Any::toString) == parameters && it.returnType == "V"
    }
    if (mutableAction.localRegisterCount() < 4) refuse("$where has fewer than four locals for the arguments and the answer")
    if (0 in mutableAction.jumpTargets()) refuse("a jump or exception handler enters $where at its first instruction")

    val extension = classDefByOrNull(FOLLOW_CONFIRM) ?: refuse("the extension has no $FOLLOW_CONFIRM")
    extension.publicStatic(HOLD_FOLLOW) ?: refuse("the extension has no public static $HOLD_FOLLOW")
    val stubs = mutableClassDefBy(FOLLOW_CONFIRM)
    return FollowButtonTargets(
        helper = helper,
        action = mutableAction,
        sessionAt = parameters.indexOf(USER_SESSION),
        userAt = parameters.indexOf(user),
        status = status,
        button = button,
        buttonIsInterface = AccessFlags.INTERFACE.isSet(buttonClass.accessFlags),
        tree = tree,
        stringGetter = getter,
        viewOf = stubs.staticStub(VIEW_OF_STUB, listOf(OBJECT), VIEW, 1)
            ?: refuse("$FOLLOW_CONFIRM has no static View $VIEW_OF_STUB(Object)"),
        statusOf = stubs.staticStub(STATUS_OF_STUB, listOf(OBJECT, OBJECT, OBJECT), OBJECT, 3)
            ?: refuse("$FOLLOW_CONFIRM has no static Object $STATUS_OF_STUB(Object, Object, Object)"),
        usernameOf = stubs.staticStub(USERNAME_OF_STUB, listOf(OBJECT, "I"), STRING, 2)
            ?: refuse("$FOLLOW_CONFIRM has no static String $USERNAME_OF_STUB(Object, int)"),
        followAgain = stubs.staticStub(FOLLOW_AGAIN_STUB, listOf(OBJECT, OBJECTS), "V", 0)
            ?: refuse("$FOLLOW_CONFIRM has no static void $FOLLOW_AGAIN_STUB(Object, Object[])"),
    )
}

/** Whether [type] is an enum whose own code loads [NOT_FOLLOWING]. */
internal fun isFollowStatus(type: String): Boolean {
    val classDef = classDefByOrNull(type) ?: return false
    return classDef.superclass == "Ljava/lang/Enum;" && classDef.methods.any { loadsString(it, NOT_FOLLOWING) }
}

/** The fields of [type] and of the classes it extends inside the app. */
internal fun userFields(type: String): List<Field> {
    val fields = mutableListOf<Field>()
    var at: String? = type
    while (at != null) {
        val classDef = classDefByOrNull(at) ?: break
        fields += classDef.fields
        at = classDef.superclass
    }
    return fields
}

/**
 * The (int) string getters [method] calls on an interface right after loading "username".hashCode(),
 * directly or through a static `(tree)String` that does only that (001B.A0s on 460's 386614048).
 */
internal fun usernameReads(method: Method, outlined: Boolean = true): List<MethodReference> {
    val code = method.implementation?.instructions?.toList() ?: return emptyList()
    val username = "username".hashCode()
    val direct = code.zipWithNext().mapNotNull { (load, call) ->
        if (load !is NarrowLiteralInstruction || load.narrowLiteral != username) return@mapNotNull null
        if (call.opcode != Opcode.INVOKE_INTERFACE && call.opcode != Opcode.INVOKE_INTERFACE_RANGE) return@mapNotNull null
        val reference = (call as ReferenceInstruction).reference as? MethodReference ?: return@mapNotNull null
        reference.takeIf { it.returnType == STRING && it.parameterTypes.map(Any::toString) == listOf("I") }
    }
    if (!outlined) return direct
    val helpers = code.mapNotNull { call ->
        if (call.opcode != Opcode.INVOKE_STATIC) return@mapNotNull null
        val reference = (call as ReferenceInstruction).reference as? MethodReference ?: return@mapNotNull null
        if (reference.returnType != STRING || reference.parameterTypes.size != 1) return@mapNotNull null
        val types = reference.parameterTypes.map(Any::toString)
        classDefByOrNull(reference.definingClass)?.methods?.firstOrNull {
            it.name == reference.name && it.returnType == STRING && it.parameterTypes.map(Any::toString) == types
        }?.takeIf { (it.implementation?.instructions?.count() ?: 0) == 4 }
    }
    return direct + helpers.flatMap { usernameReads(it, outlined = false) }
}

/**
 * Fills the stubs (the button's view, the status read, the username and a second call to the tap
 * action), then asks the extension first in the tap action, with the helper, its session and user,
 * and all of its arguments in an array. A yes returns before Instagram reads the status, touches the
 * button or sends anything. Each stub but the second call works in its parameters' registers alone,
 * since a compiled `return null` with unused parameters may have no other; the second call's stub is
 * written anew with a register per argument. A private action (459) is run again through a public
 * bridge the patch adds to the helper, since the extension can't call it.
 */
internal fun askBeforeFollow(found: FollowButtonTargets) {
    val helper = found.helper.type
    val action = found.action
    val parameters = action.parameterTypes.map(Any::toString)
    val user = parameters[found.userAt]
    val getView = "${found.button.type}->getView()$VIEW"
    found.viewOf.addInstructions(
        0,
        """
            check-cast p0, $helper
            iget-object p0, p0, $helper->${found.button.name}:${found.button.type}
            if-nez p0, :attached
            const/4 p0, 0x0
            return-object p0
            :attached
            ${if (found.buttonIsInterface) "invoke-interface" else "invoke-virtual"} { p0 }, $getView
            move-result-object p0
            return-object p0
        """,
    )
    found.statusOf.addInstructions(
        0,
        """
            check-cast p0, $helper
            check-cast p1, $USER_SESSION
            check-cast p2, $user
            invoke-virtual { p0, p1, p2 }, $helper->${found.status.name}($USER_SESSION$user)${found.status.returnType}
            move-result-object p0
            return-object p0
        """,
    )
    val getter = found.stringGetter
    found.usernameOf.addInstructions(
        0,
        """
            check-cast p0, $user
            iget-object p0, p0, ${found.tree.definingClass}->${found.tree.name}:${found.tree.type}
            if-eqz p0, :none
            invoke-interface { p0, p1 }, ${getter.definingClass}->${getter.name}(I)$STRING
            move-result-object p0
            return-object p0
            :none
            const/4 p0, 0x0
            return-object p0
        """,
    )
    val count = parameters.size
    val shape = "(${parameters.joinToString("")})V"
    val again = if (AccessFlags.PRIVATE.isSet(action.accessFlags)) {
        val bridge = ImmutableMethod(
            helper, FOLLOW_AGAIN_BRIDGE, parameters.map { ImmutableMethodParameter(it, null, null) }, "V",
            AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null,
            ImmutableMethodImplementation(count + 1, emptyList(), null, null),
        ).toMutable()
        bridge.addInstructions(
            0,
            """
                invoke-direct/range { p0 .. p$count }, $helper->${action.name}$shape
                return-void
            """,
        )
        mutableClassDefBy(helper).methods.add(bridge)
        "$helper->$FOLLOW_AGAIN_BRIDGE$shape"
    } else "$helper->${action.name}$shape"
    // v0 the helper, v1..v[count] the arguments, p0 then the index.
    val reads = parameters.indices.joinToString("\n") { at ->
        """
            const/16 p0, $at
            aget-object v${at + 1}, p1, p0
            check-cast v${at + 1}, ${parameters[at]}
        """
    }
    val stubs = mutableClassDefBy(FOLLOW_CONFIRM)
    val stub = found.followAgain
    stubs.methods.remove(stub)
    stubs.methods.add(
        ImmutableMethod(
            stub.definingClass, stub.name, stub.parameters, stub.returnType, stub.accessFlags, stub.annotations,
            stub.hiddenApiRestrictions, ImmutableMethodImplementation(count + 3, emptyList(), null, null),
        ).toMutable().apply {
            addInstructions(
                0,
                """
                    check-cast p0, $helper
                    move-object/from16 v0, p0
                    $reads
                    invoke-virtual/range { v0 .. v$count }, $again
                    return-void
                """,
            )
        },
    )
    // v3 the array, v0 its length and each index, then v0..v2 the helper, session and user.
    val stores = parameters.indices.joinToString("\n") { at ->
        """
            const/16 v0, $at
            aput-object p${at + 1}, v3, v0
        """
    }
    action.addInstructions(
        0,
        """
            const/16 v0, $count
            new-array v3, v0, $OBJECTS
            $stores
            move-object/from16 v0, p0
            move-object/from16 v1, p${found.sessionAt + 1}
            move-object/from16 v2, p${found.userAt + 1}
            invoke-static/range { v0 .. v3 }, $HOLD_FOLLOW
            move-result v0
            if-eqz v0, :instagram
            return-void
        """,
        ExternalLabel("instagram", action.getInstruction(0)),
    )
}

/**
 * The Follow button's own tap listener (#1069), the helper, session and user fields it holds, and the
 * extension's stubs for it.
 */
internal class FollowTapTargets(
    val listener: String,
    val onClick: MutableMethod,
    val helper: Field,
    val session: Field,
    val user: Field,
    val tapHelperOf: MutableMethod,
    val tapSessionOf: MutableMethod,
    val tapUserOf: MutableMethod,
    val tapAgain: MutableMethod,
)

/**
 * The listener the Follow button hands its taps to. It reaches the tap action through the helper's
 * one static tap, a void taking (object, session, helper, user) that calls the action, and the
 * listener is the one View.OnClickListener whose onClick calls that static tap. On reels, onClick
 * runs the Follow chip's own callbacks before that call, so the question goes first thing there.
 * The listener holds the helper, the session and the user, one field each.
 */
internal fun findFollowTap(button: FollowButtonTargets): FollowTapTargets {
    val helperType = button.helper.type
    val action = button.action
    val actionParameters = action.parameterTypes.map(Any::toString)
    val user = actionParameters[button.userAt]
    fun Method.calls(owner: String, name: String, parameters: List<String>) = implementation?.instructions?.any { instruction ->
        val called = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        called != null && called.definingClass == owner && called.name == name && called.parameterTypes.map(Any::toString) == parameters
    } == true

    // 459's static tap takes one more value after the user, the post's wrapper the action takes.
    val taps = button.helper.methods.filter { method ->
        val types = method.parameterTypes.map(Any::toString)
        isStatic(method.accessFlags) && method.returnType == "V" && types.size >= 4 && types[1] == USER_SESSION &&
            types[2] == helperType && types[3] == user && method.calls(helperType, action.name, actionParameters)
    }
    val tap = taps.singleOrNull()
        ?: refuse("expected one static tap in $helperType taking (object, session, helper, user, ...) that runs ${action.name}, found ${taps.size}")
    val tapParameters = tap.parameterTypes.map(Any::toString)
    val listeners = classesCalling(helperType, tap.name).filter { owner ->
        VIEW_CLICK in owner.interfaces && owner.methods.any { method ->
            method.name == "onClick" && method.returnType == "V" && method.parameterTypes.map(Any::toString) == listOf(VIEW) &&
                method.calls(helperType, tap.name, tapParameters)
        }
    }
    val listener = listeners.singleOrNull()
        ?: refuse("expected one View.OnClickListener calling $helperType->${tap.name}, found ${listeners.size}")
    val where = "${listener.type}->onClick"
    if (!isPublic(listener.accessFlags)) refuse("the Follow button's tap listener ${listener.type} isn't public")
    fun held(type: String): Field {
        val fields = listener.fields.filter { !isStatic(it.accessFlags) && it.type == type }
        val field = fields.singleOrNull() ?: refuse("expected one $type field in ${listener.type}, found ${fields.size}")
        if (!isPublic(field.accessFlags)) refuse("${listener.type}->${field.name} isn't public")
        return field
    }
    val helperField = held(helperType)
    val sessionField = held(USER_SESSION)
    val userField = held(user)

    val onClick = mutableClassDefBy(listener.type).methods.single {
        it.name == "onClick" && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(VIEW)
    }
    if (onClick.localRegisterCount() < 1) refuse("$where has no local for the answer")
    if (0 in onClick.jumpTargets()) refuse("a jump or exception handler enters $where at its first instruction")

    val extension = classDefByOrNull(FOLLOW_CONFIRM) ?: refuse("the extension has no $FOLLOW_CONFIRM")
    extension.publicStatic(HOLD_FOLLOW_TAP) ?: refuse("the extension has no public static $HOLD_FOLLOW_TAP")
    val stubs = mutableClassDefBy(FOLLOW_CONFIRM)
    fun reader(name: String) = stubs.staticStub(name, listOf(OBJECT), OBJECT, 1)
        ?: refuse("$FOLLOW_CONFIRM has no static Object $name(Object)")
    return FollowTapTargets(
        listener = listener.type,
        onClick = onClick,
        helper = helperField,
        session = sessionField,
        user = userField,
        tapHelperOf = reader(TAP_HELPER_STUB),
        tapSessionOf = reader(TAP_SESSION_STUB),
        tapUserOf = reader(TAP_USER_STUB),
        tapAgain = stubs.staticStub(TAP_AGAIN_STUB, listOf(OBJECT, OBJECT), "V", 2)
            ?: refuse("$FOLLOW_CONFIRM has no static void $TAP_AGAIN_STUB(Object, Object)"),
    )
}

/**
 * Fills the listener's stubs (its helper, session and user, and onClick again), then asks the
 * extension first thing in onClick with the listener and the view. A yes returns before the chip's
 * callbacks, the logging or the tap action run. The listener and the view are the last two registers,
 * past v15 in Instagram's onClick, so the call takes the range form.
 */
internal fun askBeforeFollowTap(found: FollowTapTargets) {
    val listener = found.listener
    for ((stub, field) in listOf(found.tapHelperOf to found.helper, found.tapSessionOf to found.session, found.tapUserOf to found.user)) {
        stub.addInstructions(
            0,
            """
                check-cast p0, $listener
                iget-object p0, p0, $listener->${field.name}:${field.type}
                return-object p0
            """,
        )
    }
    found.tapAgain.addInstructions(
        0,
        """
            check-cast p0, $listener
            check-cast p1, $VIEW
            invoke-virtual { p0, p1 }, $listener->onClick($VIEW)V
            return-void
        """,
    )
    found.onClick.addInstructions(
        0,
        """
            invoke-static/range { p0 .. p1 }, $HOLD_FOLLOW_TAP
            move-result v0
            if-eqz v0, :instagram
            return-void
        """,
        ExternalLabel("instagram", found.onClick.getInstruction(0)),
    )
}

/**
 * The "Review this account before following" sheet's builder: the one static void taking (Context,
 * Follow listener, Cancel listener, session) and two of Instagram's own types, its logger and the
 * about-this-account data. Every place that opens the sheet (a Follow button, a comment's follow,
 * follow requests) calls it with the listener its Follow button runs. 458's Redex dropped the
 * session, which the builder never read (0I37.A09 on 386421780), so it may be missing.
 */
internal object ReviewSheetFingerprint : Fingerprint(
    returnType = "V",
    custom = { method, _ -> AccessFlags.STATIC.isSet(method.accessFlags) && isReviewSheetShape(method.parameterTypes.map(Any::toString)) },
)

/** (Context, listener, listener, session, object, object), or the same without the session. */
internal fun isReviewSheetShape(types: List<String>): Boolean {
    val own = when {
        types.size == 6 && types[3] == USER_SESSION -> types.drop(4)
        types.size == 5 -> types.drop(3)
        else -> return false
    }
    return types.take(3) == listOf(CONTEXT, ON_CLICK, ON_CLICK) &&
        own.all { it.startsWith("L") && !it.startsWith("Ljava/") && !it.startsWith("Landroid/") }
}

/** Finds the review sheet's builder and checks the hook fits, before anything changes. */
internal fun findReviewSheet(): MutableMethod {
    val sheet = uniqueMethod(FOLLOW_PATCH, "follow review sheet", ReviewSheetFingerprint)
    val where = "${sheet.definingClass}->${sheet.name}"
    if (sheet.localRegisterCount() < 1) refuse("$where has no local for the answer")
    if (0 in sheet.jumpTargets()) refuse("a jump or exception handler enters $where at its first instruction")
    val extension = classDefByOrNull(FOLLOW_REVIEW) ?: refuse("the extension has no $FOLLOW_REVIEW")
    extension.publicStatic(SKIP_REVIEW) ?: refuse("the extension has no public static $SKIP_REVIEW")
    return sheet
}

/**
 * Asks the extension first thing in the review sheet's builder, with the Follow listener. A yes means
 * the listener already ran as the sheet's Follow button would, so the builder returns before it
 * logs or shows the sheet. The listener is the second parameter, past v15 once the builder has fifteen
 * locals or more, so the call takes the range form.
 */
internal fun skipFollowReview(sheet: MutableMethod) {
    sheet.addInstructions(
        0,
        """
            invoke-static/range { p1 .. p1 }, $SKIP_REVIEW
            move-result v0
            if-eqz v0, :instagram
            return-void
        """,
        ExternalLabel("instagram", sheet.getInstruction(0)),
    )
}
