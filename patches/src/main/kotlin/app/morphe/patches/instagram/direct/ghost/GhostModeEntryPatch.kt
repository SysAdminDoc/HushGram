/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.ghost

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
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
 * HushGram's settings and loses only the shortcut, with a warning in the patch log.
 *
 * Instagram 450 has two inbox top bars and a server flag picks one per account. The older one is
 * built from button configurations, and the newer one (IgdsActionBar) from action models that have
 * no long press at all, so each gets its own hook and either can be missing alone.
 */
internal val ghostModeEntryPatch = bytecodePatch {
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
private val olderBars = java.util.WeakHashMap<BytecodePatchContext, List<GhostEntry>>()
private val newerBars = java.util.WeakHashMap<BytecodePatchContext, GhostAction>()

/** The older bar's New message configurations this run hooked, or null when its search refused. */
internal fun BytecodePatchContext.ghostEntriesFound(): List<GhostEntry>? = olderBars[this]

/** The newer bar's New message maker and binder this run hooked, or null when its search refused. */
internal fun BytecodePatchContext.ghostActionFound(): GhostAction? = newerBars[this]

/** Gives both inbox top bars the long press on New message. Returns whether either got it. */
internal fun BytecodePatchContext.addGhostModeEntry(): Boolean {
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
internal fun BytecodePatchContext.addGhostEntries(): Boolean {
    val entries = try {
        findGhostEntries()
    } catch (refusal: PatchException) {
        patchLog.warning("${refusal.message}. Ghost mode is still in HushGram settings, and the long press on New message is left out of the older inbox top bar.")
        return false
    }
    olderBars[this] = entries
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
internal fun BytecodePatchContext.addGhostAction(): Boolean {
    val found = try {
        findGhostAction()
    } catch (refusal: PatchException) {
        patchLog.warning("${refusal.message}. Ghost mode is still in HushGram settings, and the long press on New message is left out of the newer inbox top bar.")
        return false
    }
    newerBars[this] = found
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
 * inbox header's controller (the class holding [INBOX_OPTIONS_TAPPED]), or from 452 of the inbox
 * class it keeps in a field, that calls it starts a new message. The View.OnClickListener classes
 * that call that start (one on 450, two on 451) are
 * switches over their constructor's number, and a case reaching the call starts a message. The
 * header builder is the one place that makes such a listener with such a number in a button's
 * configuration. A different build fails the search with a reason, and nothing is changed.
 */
internal fun BytecodePatchContext.findGhostEntries(): List<GhostEntry> {
    val (controller, start) = findNewMessageStart()

    fun Method.callsStart() = callsOf(start.definingClass, start.name)
    val listeners = classesCalling(start.definingClass, start.name).filter { owner ->
        CLICK_LISTENER in owner.interfaces && owner.methods.any { it.name == "onClick" && it.callsStart().isNotEmpty() }
    }
    if (listeners.isEmpty()) refuse("no tap listener class starts a new message")
    if (listeners.size > 2) refuse("expected one or two tap listener classes that start a new message, found ${listeners.size}")

    // Every place that makes one of those listeners in a button configuration. The phone's New
    // message button is one; the same call also starts a message from other buttons, whose
    // listeners are made elsewhere and are left alone. 451 adds the inbox fragment's own listener,
    // an if chain over its number rather than a switch, made only by the fragment and never by a
    // button builder; it has no case to match and is passed over. If the button ever moved to such
    // a listener, no builder is found and the search refuses.
    val makers = listeners.flatMap { listener ->
        val onClick = listener.methods.singleOrNull { it.name == "onClick" && it.parameterTypes.map(CharSequence::toString) == listOf(VIEW) }
            ?: refuse("the tap listener ${listener.type} has no onClick(View)")
        if (onClick.code().none { it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH }) return@flatMap emptyList<Pair<Method, Int>>()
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
 * message the way the older bar's listener does, in one case of its switch, or on one side of a
 * test of its number against zero where Redex merged it with a single other lambda, or from 455 in
 * one case of a static method of its class that its invoke hands the number to. The one method
 * that makes such a lambda with such a number and answers a model of the binder's type is the New
 * message model's maker.
 */
internal fun BytecodePatchContext.findGhostAction(): GhostAction {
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
    val candidates = classesCalling(start.definingClass, start.name).filter { FUNCTION0 in it.interfaces }
    val lambdas = candidates.filter { owner ->
        owner.methods.any { it.name == "invoke" && it.parameterTypes.isEmpty() && it.callsStart().isNotEmpty() }
    }
    // 455's Redex moves a lambda's cases out of its invoke. 386113923's 09j6 hands the numbers its
    // own switch doesn't take to A0E(LX/010U;I), whose case 28 starts a new message, and the bar's
    // maker is 05MC.A06. The other builds of 455 still start it from the invoke.
    val outlined = candidates.filter { it !in lambdas }.mapNotNull { owner -> outlinedStart(owner, start)?.let { owner to it } }
    if (lambdas.isEmpty() && outlined.isEmpty()) refuse("expected one lambda class that starts a new message, found 0")
    fun made(lambda: ClassDef, starts: (Int) -> Boolean) = classesCreating(lambda.type).flatMap { owner ->
        owner.methods.filter { method -> method.returnType == action && listening(method, lambda.type, starts) != null }
    }

    // 452 has two lambda classes that start a new message (0Au0 and 0675), and only the bar's is
    // made by a method answering its action model, so the makers are gathered over every lambda
    // and the one maker decides. Most builds' bar lambda is a switch over its number. 453.0.0.57.79's
    // 385914510 merged it with one other lambda instead (0A3z: onNewMessageButtonClick at 0,
    // onTitleBadgeBind otherwise), and its invoke tests the number against zero. A lambda with
    // neither has no number to match.
    val makers = lambdas.flatMap { lambda ->
        val invoke = lambda.methods.single { it.name == "invoke" && it.parameterTypes.isEmpty() && it.callsStart().isNotEmpty() }
        val starts: (Int) -> Boolean = if (invoke.code().any { it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH }) {
            val keys = invoke.callsStart().flatMap { caseReaching(invoke, it) }.distinct()
            if (keys.isEmpty()) refuse("no case of the lambda ${lambda.type} starts a new message")
            ({ it in keys })
        } else {
            invoke.callsStart().singleOrNull()?.let { zeroTestReaching(invoke, it) } ?: return@flatMap emptyList<Method>()
        }
        made(lambda, starts)
    } + outlined.flatMap { (lambda, starts) -> made(lambda, starts) }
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
 * message. Through 451 that method is the inbox header controller's own (the class holding
 * [INBOX_OPTIONS_TAPPED]). 452 moved it to the inbox class the controller keeps in a field
 * (07Bp.A03 is 06Sw, whose A0C calls the tap 06Ur.A07), and the listeners reach it through that
 * field, so the controller's fields are searched when the controller has none of its own.
 */
private fun BytecodePatchContext.findNewMessageStart(): Pair<ClassDef, Method> {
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
    val starts = controller.starts().ifEmpty {
        controller.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type != controller.type }
            .map { it.type }.distinct().mapNotNull { classDefByOrNull(it) }.flatMap { it.starts() }
    }
    val start = starts.singleOrNull() ?: refuse("expected one inbox header method that starts a new message, found ${starts.size}")
    return controller to start
}

/** The hook's place in the header builder [builder], whose `invoke-direct` at [made] makes the listener, or null when it isn't a button builder. */
private fun BytecodePatchContext.entryAt(builder: Method, made: Int, controller: String): GhostEntry? {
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
 * Which numbers reach the instruction at [call] in [invoke], a lambda's invoke that reads its own
 * int field and tests it against zero instead of switching on it. Null unless that one test stands
 * between the start of the method and the call, and the call is on one side of it only.
 */
private fun zeroTestReaching(invoke: Method, call: Int): ((Int) -> Boolean)? {
    val code = invoke.code()
    val read = code.indexOfFirst {
        val field = it.reference() as? FieldReference
        it.opcode == Opcode.IGET && field != null && field.definingClass == invoke.definingClass && field.type == "I"
    }
    if (read < 0) return null
    val number = (code[read] as TwoRegisterInstruction).registerA
    val flow = try { ControlFlow.of(invoke) } catch (failure: IllegalArgumentException) { return null }
    val test = (read + 1..code.lastIndex).firstOrNull { at ->
        (code[at].opcode == Opcode.IF_EQZ || code[at].opcode == Opcode.IF_NEZ) && (code[at] as OneRegisterInstruction).registerA == number
    } ?: return null
    if ((read + 1 until test).any { at -> code[at].opcode.setsRegister() && (code[at] as? OneRegisterInstruction)?.registerA == number }) return null
    fun reached(from: Int): Set<Int> {
        val seen = HashSet<Int>()
        val pending = ArrayDeque<Int>().apply { add(from) }
        while (pending.isNotEmpty()) {
            val index = pending.removeFirst()
            if (index == test || !seen.add(index)) continue
            pending.addAll(flow.normal[index])
        }
        return seen
    }
    if (call in reached(0)) return null
    val jump = flow.normal[test].singleOrNull { it != test + 1 } ?: return null
    val onJump = call in reached(jump)
    if (onJump == call in reached(test + 1)) return null
    val zeroJumps = code[test].opcode == Opcode.IF_EQZ
    return if (onJump == zeroJumps) ({ made: Int -> made == 0 }) else ({ made: Int -> made != 0 })
}

/**
 * Which numbers start a new message in [lambda] when its invoke doesn't call [start] itself but
 * hands its number to the one static method of its class taking the lambda and a number that does:
 * the numbers that method's switch (or its chain of tests, see [chainReaching]) takes to the call,
 * among those the invoke hands it. Null when the class has no such method, or its invoke doesn't
 * hand that method the number it switches on.
 */
private fun outlinedStart(lambda: ClassDef, start: Method): ((Int) -> Boolean)? {
    val invoke = lambda.methods.singleOrNull { it.name == "invoke" && it.parameterTypes.isEmpty() } ?: return null
    val helpers = lambda.methods.filter { method ->
        val types = method.parameterTypes.map(CharSequence::toString)
        method.isStatic() && types.size == 2 && types[0].startsWith("L") && types[1] == "I" &&
            method.callsOf(start.definingClass, start.name).isNotEmpty()
    }
    val helper = helpers.singleOrNull() ?: return null
    val handed = handedNumbers(invoke, helper) ?: return null
    // The helper switches on its number as it came in, or on 459's v7a and x86 builds tells its few
    // numbers apart with a chain of tests against constants (LX/0JiA;->A00 on 386513438).
    val code = helper.code()
    val switchAt = code.indexOfFirst { it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH }
    val number = helper.implementation!!.registerCount - 1
    if (switchAt < 0) {
        val chained = helper.callsOf(start.definingClass, start.name).map { chainReaching(helper, number, it) ?: return null }
        if (chained.isEmpty()) return null
        return { made: Int -> chained.any { it(made) } && handed(made) }
    }
    if ((code[switchAt] as OneRegisterInstruction).registerA != number) return null
    if ((0 until switchAt).any { code[it].opcode.setsRegister() && (code[it] as? OneRegisterInstruction)?.registerA == number }) return null
    val keys = helper.callsOf(start.definingClass, start.name).flatMap { caseReaching(helper, it) }.toSet()
    return { made: Int -> made in keys && handed(made) }
}

/**
 * Which numbers reach the instruction at [call] in [helper], which tells the number in register
 * [number] apart with a chain of if-eq and if-ne tests against constants from its first instruction on,
 * the way a small switch comes out of Redex. Walks the chain once for each number it tests and once
 * for a number it doesn't, and the first instruction off the chain starts that number's case, so a
 * case reaches the call when its code does. Null when the chain writes [number], tests it any other
 * way, or compares it with a register holding no constant.
 */
private fun chainReaching(helper: Method, number: Int, call: Int): ((Int) -> Boolean)? {
    val code = helper.code()
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
    fun target(at: Int): Int? = address.indexOf(address[at] + (code[at] as OffsetInstruction).codeOffset).takeIf { it in code.indices }
    val constants = setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST, Opcode.CONST_HIGH16)
    val tests = setOf(Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_EQZ, Opcode.IF_NEZ)
    val otherTests = setOf(
        Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT, Opcode.IF_LE, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ,
        Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH,
    )
    val gotos = setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)
    val compared = HashSet<Int>()
    // The first instruction off the chain for [value], or null when the chain can't be read.
    fun landing(value: Int): Int? {
        val known = HashMap<Int, Int>()
        val seen = HashSet<Int>()
        var at = 0
        while (true) {
            if (at !in code.indices || !seen.add(at)) return null
            val instruction = code[at]
            when (instruction.opcode) {
                in constants -> {
                    val register = (instruction as OneRegisterInstruction).registerA
                    if (register == number) return null
                    known[register] = (instruction as NarrowLiteralInstruction).narrowLiteral
                    at++
                }
                in gotos -> at = target(at) ?: return null
                in tests -> {
                    val first = (instruction as OneRegisterInstruction).registerA
                    val second = (instruction as? TwoRegisterInstruction)?.registerB
                    val other = when {
                        second == null -> if (first == number) 0 else null
                        first == number -> known[second] ?: return null
                        second == number -> known[first] ?: return null
                        else -> null
                    } ?: return at
                    compared += other
                    val equal = value == other
                    val jumps = if (instruction.opcode == Opcode.IF_EQ || instruction.opcode == Opcode.IF_EQZ) equal else !equal
                    at = if (jumps) target(at) ?: return null else at + 1
                }
                in otherTests -> {
                    val first = (instruction as OneRegisterInstruction).registerA
                    if (first == number || (instruction as? TwoRegisterInstruction)?.registerB == number) return null
                    return at
                }
                else -> return at
            }
        }
    }
    val unseen = Int.MIN_VALUE
    val landings = HashMap<Int, Int>()
    landings[unseen] = landing(unseen) ?: return null
    while (true) {
        val next = compared.firstOrNull { it !in landings } ?: break
        landings[next] = landing(next) ?: return null
    }
    if (unseen in compared || compared.isEmpty()) return null
    val flow = try { ControlFlow.of(helper) } catch (failure: IllegalArgumentException) { return null }
    fun reaches(from: Int): Boolean {
        val seen = HashSet<Int>()
        val pending = ArrayDeque<Int>().apply { add(from) }
        while (pending.isNotEmpty()) {
            val index = pending.removeFirst()
            if (!seen.add(index)) continue
            pending.addAll(flow.normal[index])
        }
        return call in seen
    }
    val keys = compared.filter { reaches(landings.getValue(it)) }.toSet()
    val others = reaches(landings.getValue(unseen))
    return { made: Int -> if (made in compared) made in keys else others }
}

/**
 * Which numbers [invoke], switching on its own int field, hands straight to [helper] with the lambda:
 * those whose arm lands on the one call to it, and those with no arm when the switch falls through
 * onto it. Null unless that call takes the switched number and only the switch leads to it.
 */
private fun handedNumbers(invoke: Method, helper: Method): ((Int) -> Boolean)? {
    val code = invoke.code()
    val helperTypes = helper.parameterTypes.map(CharSequence::toString)
    val hands = code.indices.filter { at ->
        val call = code[at].call()
        code[at].opcode == Opcode.INVOKE_STATIC && call != null && call.definingClass == helper.definingClass &&
            call.name == helper.name && call.parameterTypes.map(CharSequence::toString) == helperTypes
    }
    val hand = hands.singleOrNull() ?: return null
    val switchAt = code.indices.singleOrNull { code[it].opcode == Opcode.PACKED_SWITCH || code[it].opcode == Opcode.SPARSE_SWITCH } ?: return null
    val number = (code[switchAt] as OneRegisterInstruction).registerA
    val read = (switchAt - 1 downTo 0).firstOrNull { at ->
        code[at].opcode.setsRegister() && (code[at] as? OneRegisterInstruction)?.registerA == number
    } ?: return null
    val field = code[read].reference() as? FieldReference
    if (code[read].opcode != Opcode.IGET || field == null || field.definingClass != invoke.definingClass || field.type != "I") return null
    val call = code[hand] as FiveRegisterInstruction
    if (call.registerCount != 2 || call.registerD != number) return null
    val flow = try { ControlFlow.of(invoke) } catch (failure: IllegalArgumentException) { return null }
    if (code.indices.any { from -> from != switchAt && hand in flow.normal[from] + flow.exceptional[from] }) return null
    val address = IntArray(code.size + 1)
    code.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
    val payload = code.getOrNull(address.indexOf(address[switchAt] + (code[switchAt] as OffsetInstruction).codeOffset)) as? SwitchPayload
        ?: return null
    val arms = payload.switchElements.associate { arm -> arm.key to (address.indexOf(address[switchAt] + arm.offset) == hand) }
    val fallsOnto = switchAt + 1 == hand
    return { made: Int -> arms[made] ?: fallsOnto }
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
