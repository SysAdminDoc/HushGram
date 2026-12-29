/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.ghost

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.packageMetadata
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesCreating
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val PATCH = "Ghost mode entry"

/** The extension's listener for the New message button, null when the build has no ghost patch. */
internal const val GHOST_LONG_PRESS =
    "$EXTENSION_PACKAGE/settings/GhostModeEntry;->longPress()Landroid/view/View\$OnLongClickListener;"

/** Called with each New message action model the inbox's newer top bar is made from. */
internal const val GHOST_NEW_MESSAGE_ACTION =
    "$EXTENSION_PACKAGE/settings/GhostModeEntry;->newMessageAction(Ljava/lang/Object;)V"

/** Called first thing as the newer top bar binds one of its buttons to its action model. */
internal const val GHOST_BIND_ACTION =
    "$EXTENSION_PACKAGE/settings/GhostModeEntry;->bindAction(Landroid/view/View;Ljava/lang/Object;)V"

/** Instagram's newer top bar, a custom view Instagram's layouts name, so its name stays across builds. */
internal const val IGDS_ACTION_BAR = "Lcom/instagram/igds/components/actionbar/IgdsActionBar;"

/** What Instagram logs when the New message button in the inbox's top bar is tapped. */
internal const val NEW_MESSAGE_TAPPED = "direct_new_message_button_tapped"

/** What Instagram logs when the inbox's options button is tapped, which pins the inbox header's controller. */
internal const val INBOX_OPTIONS_TAPPED = "direct_inbox_options_button_click"

private const val VIEW = "Landroid/view/View;"
private const val CLICK_LISTENER = "Landroid/view/View\$OnClickListener;"
private const val LONG_LISTENER = "Landroid/view/View\$OnLongClickListener;"
private const val IMAGE_VIEW = "Landroid/widget/ImageView;"
private const val FUNCTION0 = "Lkotlin/jvm/functions/Function0;"

/**
 * Gives the New message button in the inbox's top bar a long press that turns Ghost mode on or off
 * from inside Instagram. It has no patch of its own: the seven Ghost mode patches depend on it, so
 * it goes in once, and the extension decides at press time whether anything is there to turn and
 * whether HushGram is paused. A build whose header it can't read keeps every Ghost mode switch in
 * HushGram's settings and loses only the shortcut, with a note in the patch log.
 *
 * Instagram 460 has two inbox top bars and a server flag picks one per account. The older one is
 * built from button configurations, and the newer one (IgdsActionBar) from action models that have
 * no long press at all, so each gets its own hook and either can be missing alone.
 */
internal val ghostModeEntryPatch = patch {
    dependsOn(instagramExtensionPatch)

    execute {
        addGhostModeEntry()
    }
}

/**
 * Where the button's configuration is built: the method, the instruction right after the one
 * that stores the button's tap listener in it, the registers holding the configuration and the
 * listener, a local register free there, and the configuration's long press and tap fields.
 */
internal class GhostEntry(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val insertAt: Int,
    val config: Int,
    val free: Int,
    val longPress: String,
    val listener: Int,
    val tap: String,
)

/**
 * What each patching run found of the two bars before changing them, for the patch hiding the New
 * message button, which reaches the same buttons and can't search again once these hooks are in.
 */
private val olderBars = java.util.WeakHashMap<Any, List<GhostEntry>>()
private val newerBars = java.util.WeakHashMap<Any, GhostAction>()

/** The older bar's New message configurations this run hooked, or null when its search refused. */
internal fun ghostEntriesFound(): List<GhostEntry>? = olderBars[packageMetadata]

/** The newer bar's New message maker and binder this run hooked, or null when its search refused. */
internal fun ghostActionFound(): GhostAction? = newerBars[packageMetadata]

/** Gives both inbox top bars the long press on New message. Returns whether either got it. */
internal fun addGhostModeEntry(): Boolean {
    val older = addGhostEntries()
    val newer = addGhostAction()
    return older || newer
}

/**
 * Puts the extension's listener in each New message button's configuration, which Instagram's older action bar
 * binds to the button with setOnLongClickListener when the field isn't null. The button's tap listener goes to
 * the extension first, marked as New message's the way the newer bar's model is, so a bar binding a
 * configuration can tell that button by its listener. Returns whether it did.
 */
internal fun addGhostEntries(): Boolean {
    val entries = try {
        findGhostEntries()
    } catch (refusal: PatchException) {
        patchLog.info("${refusal.message}. Ghost mode is still in HushGram settings, and the long press on New message is left out of the older inbox top bar.")
        return false
    }
    olderBars[packageMetadata] = entries
    // Later instructions first, so an insert doesn't move the index of one still to come in the same method.
    for (found in entries.sortedByDescending { it.insertAt }) {
        val method = mutableClassDefBy(found.type).methods.single {
            it.name == found.name && it.parameterTypes.map(CharSequence::toString) == found.parameters
        }
        method.addInstructions(
            found.insertAt,
            """
                invoke-static/range { v${found.listener} .. v${found.listener} }, $GHOST_NEW_MESSAGE_ACTION
                invoke-static { }, $GHOST_LONG_PRESS
                move-result-object v${found.free}
                iput-object v${found.free}, v${found.config}, ${found.longPress}
            """,
        )
    }
    return true
}

/**
 * Where the newer top bar's New message button comes from: the method making its action model,
 * the indexes of that method's returns, and the bar's binder that takes a button and its model.
 */
internal class GhostAction(
    val makerType: String,
    val makerName: String,
    val makerParameters: List<String>,
    val returns: List<Int>,
    val binderName: String,
    val binderParameters: List<String>,
)

/**
 * Marks the New message action model as its maker answers it, and has the newer bar's binder hand
 * each button and its model to the extension first, which gives the New message one the long
 * press. The binder sets only a tap listener, so the long press is the extension's alone. Returns
 * whether it did.
 */
internal fun addGhostAction(): Boolean {
    val found = try {
        findGhostAction()
    } catch (refusal: PatchException) {
        patchLog.info("${refusal.message}. Ghost mode is still in HushGram settings, and the long press on New message is left out of the newer inbox top bar.")
        return false
    }
    newerBars[packageMetadata] = found
    val maker = mutableClassDefBy(found.makerType).methods.single {
        it.name == found.makerName && it.parameterTypes.map(CharSequence::toString) == found.makerParameters
    }
    // Later returns first, so each insert leaves the indexes still to come where they were.
    for (at in found.returns.sortedDescending()) {
        val answer = (maker.implementation!!.instructions.elementAt(at) as OneRegisterInstruction).registerA
        maker.addInstructionsAtControlFlowLabel(at, "invoke-static/range { v$answer .. v$answer }, $GHOST_NEW_MESSAGE_ACTION")
    }
    val binder = mutableClassDefBy(IGDS_ACTION_BAR).methods.single {
        it.name == found.binderName && it.parameterTypes.map(CharSequence::toString) == found.binderParameters
    }
    // p1 and p2 are the button and its model, next to each other, so a range call reaches them past v15.
    binder.addInstructionsAtControlFlowLabel(0, "invoke-static/range { p1 .. p2 }, $GHOST_BIND_ACTION")
    return true
}

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()
private fun Method.isStatic() = AccessFlags.STATIC.isSet(accessFlags)
private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference
private fun Instruction.call() = reference() as? MethodReference
private fun Method.holds(string: String) = code().any { (it.reference() as? StringReference)?.string == string }

/**
 * Finds the New message button's configuration in the older inbox header without a name that a
 * build renames. The New message tap logs [NEW_MESSAGE_TAPPED] in one method, and the one method of the
 * inbox class the inbox header's controller (the class holding [INBOX_OPTIONS_TAPPED]) keeps in a
 * field, that calls it starts a new message. The View.OnClickListener class that calls that start
 * (one on each 460 build) is a switch over its constructor's number, and a case reaching the call
 * starts a message. The header builder is the one place that makes such a listener with such a
 * number in a button's configuration. A different build fails the search with a reason, and
 * nothing is changed.
 */
internal fun findGhostEntries(): List<GhostEntry> {
    val (controller, start) = findNewMessageStart()

    fun Method.callsStart() = callsOf(start.definingClass, start.name)
    val listeners = classesCalling(start.definingClass, start.name).filter { owner ->
        CLICK_LISTENER in owner.interfaces && owner.methods.any { it.name == "onClick" && it.callsStart().isNotEmpty() }
    }
    if (listeners.isEmpty()) refuse("no tap listener class starts a new message")
    if (listeners.size > 1) refuse("expected one tap listener class that starts a new message, found ${listeners.size}")

    // Every place that makes one of those listeners in a button configuration. The phone's New
    // message button is one; the same call also starts a message from other buttons, whose
    // listeners are made elsewhere and are left alone.
    val makers = listeners.flatMap { listener ->
        val onClick = listener.methods.singleOrNull { it.name == "onClick" && it.parameterTypes.map(CharSequence::toString) == listOf(VIEW) }
            ?: refuse("the tap listener ${listener.type} has no onClick(View)")
        val keys = onClick.callsStart().flatMap { caseReaching(onClick, it) }.distinct()
        if (keys.isEmpty()) refuse("no case of the tap listener ${listener.type} starts a new message")
        classesCreating(listener.type).flatMap { owner ->
            owner.methods.flatMap { method -> keys.mapNotNull { key -> listening(method, listener.type) { it == key } }.map { method to it } }
        }
    }
    val entries = makers.mapNotNull { (builder, made) -> entryAt(builder, made, controller.type) }
    if (entries.isEmpty()) refuse("none of the ${makers.size} places that make the New message listener is the inbox header's button builder")
    if (entries.size > 2) refuse("${entries.size} button builders make the New message listener, expected the phone's and at most one more")
    return entries
}

/**
 * Finds the newer top bar's New message button. The bar's binder is the one method of
 * [IGDS_ACTION_BAR] taking an ImageView and an action model and setting the button's tap
 * listener. The model's tap is a Kotlin lambda: a Function0 class whose invoke() starts a new
 * message the way the older bar's listener does, in one case of its switch. The one method that
 * makes such a lambda with such a number and answers a model of the binder's type is the New
 * message model's maker.
 */
internal fun findGhostAction(): GhostAction {
    val (_, start) = findNewMessageStart()

    val bar = classDefByOrNull(IGDS_ACTION_BAR) ?: refuse("the build has no $IGDS_ACTION_BAR")
    val binders = bar.methods.filter { method ->
        !method.isStatic() && method.returnType == "V" && method.parameterTypes.size == 2 &&
            method.parameterTypes[0].toString() == IMAGE_VIEW && method.code().any {
                val call = it.call()
                call != null && call.name == "setOnClickListener" && call.parameterTypes.map(CharSequence::toString) == listOf(CLICK_LISTENER)
            }
    }
    val binder = binders.singleOrNull() ?: refuse("expected one method of the newer top bar binding a button to its action, found ${binders.size}")
    val action = binder.parameterTypes[1].toString()
    if (!action.startsWith("L")) refuse("the newer top bar's action model isn't an object")

    fun Method.callsStart() = callsOf(start.definingClass, start.name)
    val lambdas = classesCalling(start.definingClass, start.name).filter { owner ->
        FUNCTION0 in owner.interfaces && owner.methods.any { it.name == "invoke" && it.parameterTypes.isEmpty() && it.callsStart().isNotEmpty() }
    }
    if (lambdas.isEmpty()) refuse("expected one lambda class that starts a new message, found 0")

    // Each 460 build has two lambda classes that start a new message, and only the bar's is made by
    // a method answering its action model, so the makers are gathered over every lambda and the one
    // maker decides. Each lambda's invoke is a switch over its number.
    val makers = lambdas.flatMap { lambda ->
        val invoke = lambda.methods.single { it.name == "invoke" && it.parameterTypes.isEmpty() && it.callsStart().isNotEmpty() }
        val keys = invoke.callsStart().flatMap { caseReaching(invoke, it) }.distinct()
        if (keys.isEmpty()) refuse("no case of the lambda ${lambda.type} starts a new message")
        classesCreating(lambda.type).flatMap { owner ->
            owner.methods.filter { method -> method.returnType == action && listening(method, lambda.type) { it in keys } != null }
        }
    }
    val maker = makers.singleOrNull() ?: refuse("expected one method making the New message action of the newer top bar, found ${makers.size}")
    val returns = maker.code().indices.filter { maker.code()[it].opcode == Opcode.RETURN_OBJECT }
    if (returns.isEmpty()) refuse("the New message action's maker never returns")
    return GhostAction(
        maker.definingClass, maker.name, maker.parameterTypes.map(CharSequence::toString), returns,
        binder.name, binder.parameterTypes.map(CharSequence::toString),
    )
}

/** The indexes in this method of its calls to the no-argument method [name] of [owner]. */
private fun Method.callsOf(owner: String, name: String) = code().indices.filter {
    val call = code()[it].call()
    call != null && call.definingClass == owner && call.name == name && call.parameterTypes.isEmpty()
}

/**
 * The inbox header's controller and the method that starts a new message. The New message tap
 * logs [NEW_MESSAGE_TAPPED] in one method, and the one no-argument method calling it starts a new
 * message. That method is the inbox class's, kept in a field of the inbox header controller (the
 * class holding [INBOX_OPTIONS_TAPPED]), and the listeners reach it through that field, so the
 * controller's fields are searched.
 */
private fun findNewMessageStart(): Pair<ClassDef, Method> {
    val taps = classesHolding(NEW_MESSAGE_TAPPED).flatMap { owner -> owner.methods.filter { it.holds(NEW_MESSAGE_TAPPED) }.map { owner to it } }
    val (tapOwner, tap) = taps.singleOrNull() ?: refuse("expected one method that logs $NEW_MESSAGE_TAPPED, found ${taps.size}")
    if (tap.isStatic() || tap.parameterTypes.isNotEmpty() || tap.returnType != "V") refuse("the New message tap isn't a no-argument instance method")

    val controllers = classesHolding(INBOX_OPTIONS_TAPPED)
    val controller = controllers.singleOrNull() ?: refuse("expected one inbox header controller holding $INBOX_OPTIONS_TAPPED, found ${controllers.size}")
    fun ClassDef.starts() = methods.filter { method ->
        !method.isStatic() && method.parameterTypes.isEmpty() && method.returnType == "V" && method.code().any {
            val call = it.call()
            call != null && call.definingClass == tapOwner.type && call.name == tap.name && call.parameterTypes.isEmpty()
        }
    }
    val starts = controller.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type != controller.type }
        .map { it.type }.distinct().mapNotNull { classDefByOrNull(it) }.flatMap { it.starts() }
    val start = starts.singleOrNull() ?: refuse("expected one inbox header method that starts a new message, found ${starts.size}")
    return controller to start
}

/** The hook's place in the header builder [builder], whose `invoke-direct` at [made] makes the listener, or null when it isn't a button builder. */
private fun entryAt(builder: Method, made: Int, controller: String): GhostEntry? {
    val owner = classDefByOrNull(builder.definingClass) ?: return null
    if (!builder.isStatic() || builder.returnType != "V" || owner.fields.none { it.type == controller }) return null
    val code = builder.code()
    val listenerRegister = (code[made] as FiveRegisterInstruction).registerC
    val store = (made + 1..minOf(made + 3, code.lastIndex)).firstOrNull { at ->
        val put = code[at]
        put.opcode == Opcode.IPUT_OBJECT && (put as TwoRegisterInstruction).registerA == listenerRegister &&
            (put.reference() as? FieldReference)?.type == CLICK_LISTENER
    } ?: return null
    val tapField = code[store].reference() as FieldReference
    val config = (code[store] as TwoRegisterInstruction).registerB
    val configClass = classDefByOrNull(tapField.definingClass) ?: refuse("the button configuration's class is missing")
    val field = configClass.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == LONG_LISTENER }
        .singleOrNull() ?: refuse("the button configuration has no single long press field")
    val longPress = "${configClass.type}->${field.name}:${field.type}"

    // A fresh configuration has no long press: nothing writes the field in the builder or in the
    // configuration's constructors, so the button has none until this hook gives it one.
    fun Method.writesLongPress() = code().any { it.opcode == Opcode.IPUT_OBJECT && it.reference().toString() == longPress }
    if (builder.writesLongPress()) refuse("the header builder already sets the button's long press")
    if (configClass.methods.any { it.name == "<init>" && it.writesLongPress() }) refuse("a new button configuration already has a long press")
    if (config > 15) refuse("the button configuration sits in a register past v15")

    val insertAt = store + 1
    if (insertAt >= code.size || insertAt in builder.jumpTargets()) refuse("the place after the listener is stored is a jump target")
    val free = builder.freeLocalsAt(PATCH, insertAt, 1, except = listOf(config)).single()
    val tap = "${tapField.definingClass}->${tapField.name}:${tapField.type}"
    return GhostEntry(
        builder.definingClass, builder.name, builder.parameterTypes.map(CharSequence::toString), insertAt, config, free, longPress,
        listenerRegister, tap,
    )
}

/**
 * The numbers of the cases of the switch in [onClick] (a tap listener's onClick or a lambda's
 * invoke) whose code reaches the instruction at [call]. The cases end in the shared tail, so a case
 * that reaches the call is a case that makes it.
 */
private fun caseReaching(onClick: Method, call: Int): List<Int> {
    val code = onClick.code()
    val switches = code.indices.filter { code[it].opcode == Opcode.PACKED_SWITCH || code[it].opcode == Opcode.SPARSE_SWITCH }
    val at = switches.singleOrNull() ?: refuse("${onClick.definingClass}->${onClick.name} has ${switches.size} switches, not one")
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
    fun indexOf(unit: Int): Int = address.indexOf(unit).also { if (it < 0 || it >= code.size) refuse("a switch arm lands between instructions") }
    val payload = code[indexOf(address[at] + (code[at] as OffsetInstruction).codeOffset)] as? SwitchPayload
        ?: refuse("${onClick.definingClass}->${onClick.name}'s switch has no payload")
    val flow = try { ControlFlow.of(onClick) } catch (failure: IllegalArgumentException) { refuse("${onClick.definingClass}->${onClick.name} has unreadable control flow") }
    return payload.switchElements.filter { arm ->
        val seen = HashSet<Int>()
        val pending = ArrayDeque<Int>().apply { add(indexOf(address[at] + arm.offset)) }
        while (pending.isNotEmpty()) {
            val index = pending.removeFirst()
            if (index == at || !seen.add(index)) continue
            pending.addAll(flow.normal[index])
        }
        call in seen
    }.map { it.key }
}

/**
 * The index of the `invoke-direct` in [method] that makes a [listener] (a tap listener or a lambda)
 * with an int that [accepts], set by a constant just before the call, or null when there isn't one.
 */
private fun listening(method: Method, listener: String, accepts: (Int) -> Boolean): Int? {
    val code = method.code()
    return code.indices.firstOrNull { at ->
        val call = code[at].call()
        if (code[at].opcode != Opcode.INVOKE_DIRECT || call == null || call.definingClass != listener || call.name != "<init>" ||
            call.parameterTypes.map(CharSequence::toString) != listOf("Ljava/lang/Object;", "I")) return@firstOrNull false
        val counter = (code[at] as FiveRegisterInstruction).registerE
        val write = (at - 1 downTo maxOf(0, at - 6)).firstOrNull { before ->
            code[before].opcode.setsRegister() && (code[before] as? OneRegisterInstruction)?.registerA == counter
        } ?: return@firstOrNull false
        val literal = code[write] as? NarrowLiteralInstruction
        literal != null && accepts(literal.narrowLiteral)
    }
}
