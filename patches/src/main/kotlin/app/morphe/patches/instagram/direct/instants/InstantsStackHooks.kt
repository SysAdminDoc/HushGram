/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.instants

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.util.ControlFlow
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Hide Instants"

/** Asked when the stack in your messages gets its "add Instants" state (#1269). */
internal const val HIDE_EMPTY_STACK = "$EXTENSION_PACKAGE/direct/Instants;->hideEmptyStack()Z"

/** Asked where the Instants viewer, past the last friend's Instant, would switch to its camera (#1269). */
internal const val CLOSE_AT_END = "$EXTENSION_PACKAGE/direct/Instants;->closeAtEnd(Landroid/app/Activity;)Z"

/**
 * What the binder of the stack of Instants in your messages logs about the previews it bound, the one
 * method of 460 loading it (`LX/077B;->A0S` on 386614099). It takes the stack's old state and new state.
 */
internal const val STACK_BINDER_MARKER = "bound_preview_prefetched_count"

/** What the stack's binder logs for the state with no friend's Instant in it, the "add Instants" card. */
internal const val EMPTY_STATE_LOG = "empty"

/** The toString of the stack's state before Instagram has loaded it, which shows nothing. */
internal const val GONE_STATE = "Gone"

/** The constant of the size enum the "add Instants" state carries, the card peeking from the edge. */
internal const val PEEKING = "COLLAPSED"

/** The suspend lambda the stack's states come through, by the name Kotlin gives it and Redex keeps. */
internal const val STACK_COLLECTOR_PREFIX = "Lcom/instagram/quicksnap/consumption/QuickSnapConsumptionPreviewBinder\$bindToViewModel\$"

/** What the Instants viewer logs when you've seen every friend's Instant, right before it switches to its camera. */
internal const val VIEWED_ALL = "viewed_all"

/** The quick promotion trigger the viewer fires after its switch to the camera, in one of the two places. */
internal const val PROMOTION_TRIGGER = "Lcom/instagram/quickpromotion/intf/Trigger;"

private const val FRAGMENT = "Landroidx/fragment/app/Fragment;"
private const val ACTIVITY_OF = "$FRAGMENT->getActivity()Landroidx/fragment/app/FragmentActivity;"
private const val ENUM = "Ljava/lang/Enum;"
private const val LIST = "Ljava/util/List;"
private const val SUSPEND = "invokeSuspend"
private const val OBJECT = "Ljava/lang/Object;"

/** How far after "viewed_all" the switch to the camera may come, in instructions. */
private const val SWITCH_REACH = 24

/** How far back from the hook the viewer's register may be read as the viewer, in instructions. */
private const val VIEWER_REACH = 40

private fun refuse(reason: String): Nothing = throw PatchException("$PATCH: $reason")

/**
 * Where the stack's new state is put in its register, the states that matter and a free register.
 * [at] is the instruction after the state's check-cast, where the hook goes, [state] the register
 * holding the new state, [empty] the type of the "add Instants" state and [gone] the static field
 * holding the state of a stack Instagram hasn't loaded.
 */
internal class EmptyStackSite(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val at: Int,
    val state: Int,
    val empty: String,
    val gone: String,
    val stateType: String,
    val scratch: Int,
)

/**
 * Finds where each new state of the stack of Instants in your messages arrives, failing before anything
 * changes when an update moved it. The binder is the one static `(binder, state, state, model)` method
 * loading [STACK_BINDER_MARKER] and [EMPTY_STATE_LOG], whose state is an interface. Among the types it
 * checks, the "add Instants" state is the one class implementing that state with an instance field of an
 * enum naming [PEEKING] and no list (the states with friends' Instants carry their lists), and the state
 * of a stack not loaded yet is the one with a static field of its own type and a toString loading
 * [GONE_STATE]. The lambda the states come through, [STACK_COLLECTOR_PREFIX], is the one `invokeSuspend`
 * calling the binder, and the hook goes right after it casts the new state, which is the binder's third
 * argument and nothing writes before the call.
 */
internal fun findEmptyStack(): EmptyStackSite {
    val binders = classesLoadingString(STACK_BINDER_MARKER).flatMap { classDef ->
        classDef.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && method.parameterTypes.size == 4 &&
                method.parameterTypes[0].toString() == classDef.type &&
                method.parameterTypes[1].toString() == method.parameterTypes[2].toString() &&
                loadsString(method, STACK_BINDER_MARKER) && loadsString(method, EMPTY_STATE_LOG)
        }
    }
    val binder = binders.singleOrNull()
        ?: refuse("${binders.size} binders of the stack of Instants load \"$STACK_BINDER_MARKER\", not one")
    val state = binder.parameterTypes[1].toString()
    val stateClass = classDefByOrNull(state)
    if (stateClass == null || !AccessFlags.INTERFACE.isSet(stateClass.accessFlags)) {
        refuse("the stack's state $state isn't an interface")
    }
    val binderCode = binder.code()
    val checked = binderCode.mapNotNull { instruction ->
        when (instruction.opcode) {
            Opcode.INSTANCE_OF, Opcode.CHECK_CAST -> ((instruction as ReferenceInstruction).reference as TypeReference).type
            Opcode.SGET_OBJECT -> ((instruction as ReferenceInstruction).reference as FieldReference).definingClass
            else -> null
        }
    }.distinct().mapNotNull { classDefByOrNull(it) }.filter { state in it.interfaces && !AccessFlags.INTERFACE.isSet(it.accessFlags) }

    val empties = checked.filter { isEmptyState(it) }
    val empty = empties.singleOrNull()
        ?: refuse("${empties.size} states of the stack carry a size naming \"$PEEKING\" and no list, not one")
    val gones = checked.mapNotNull { goneField(it) }
    val gone = gones.singleOrNull()
        ?: refuse("${gones.size} states of the stack hold themselves and read \"$GONE_STATE\", not one")

    val collectors = classesCalling(binder.definingClass, binder.name, binder.parameterTypes.map(Any::toString), "V")
        .filter { it.type.startsWith(STACK_COLLECTOR_PREFIX) }
        .flatMap { classDef ->
            classDef.methods.filter { method ->
                method.name == SUSPEND && !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == OBJECT &&
                    method.parameterTypes.map(Any::toString) == listOf(OBJECT) && method.code().any { it.calls(binder) }
            }
        }
    val collector = collectors.singleOrNull()
        ?: refuse("${collectors.size} lambdas hand the stack's states to its binder, not one")
    val code = collector.code()
    val calls = code.indices.filter { code[it].calls(binder) }
    val call = calls.singleOrNull() ?: refuse("the stack's lambda calls its binder ${calls.size} times, not once")
    val arguments = (code[call] as? FiveRegisterInstruction)?.takeIf { it.registerCount == 4 }
        ?: refuse("the stack's lambda calls its binder in a form this patch doesn't know")
    val register = arguments.registerE
    val cast = (call - 1 downTo 0).firstOrNull { code[it].writes(register) || code[it].casts(register, state) }
        ?.takeIf { code[it].casts(register, state) }
        ?: refuse("the stack's lambda hands its binder a new state it doesn't cast to $state first")
    val at = cast + 1
    val flow = ControlFlow.of(collector)
    if (!flow.holdsFrom(cast, call)) refuse("something jumps between the cast of the stack's new state and its binder call")
    if (at in collector.jumpTargets()) refuse("something jumps to just after the stack's lambda casts the new state")
    val scratch = collector.freeLocalsAt(PATCH, at, 1, listOf(at), 15, listOf(register)).single()
    return EmptyStackSite(
        collector.definingClass, collector.name, collector.parameterTypes.map(Any::toString), at, register, empty.type, gone, state, scratch,
    )
}

/**
 * Puts the hook where the stack's new state lands: while Hide Instants when there are none is on, the
 * "add Instants" state becomes the state of a stack Instagram hasn't loaded, which shows nothing, and
 * the binder and the lambda's record of the last state both get that. A friend's Instant brings the
 * stack back the way it first appears.
 */
internal fun hideEmptyStack(site: EmptyStackSite) {
    val method = mutableMethod(site.type, site.name, site.parameters)
    val test = if (site.state <= 15) {
        "instance-of v${site.scratch}, v${site.state}, ${site.empty}"
    } else {
        "move-object/from16 v${site.scratch}, v${site.state}\n instance-of v${site.scratch}, v${site.scratch}, ${site.empty}"
    }
    method.addInstructions(
        site.at,
        """
            $test
            if-eqz v${site.scratch}, :keep
            invoke-static { }, $HIDE_EMPTY_STACK
            move-result v${site.scratch}
            if-eqz v${site.scratch}, :keep
            sget-object v${site.state}, ${site.gone}
            check-cast v${site.state}, ${site.stateType}
        """,
        ExternalLabel("keep", method.getInstruction(site.at)),
    )
}

/**
 * One place the viewer, past the last friend's Instant, switches to its camera. [at] is the last call
 * of its "viewed_all" log, where the hook goes, [commit] that call written out to make again on the
 * way out (null when nothing jumps between the log and the switch, and the hook then goes on the load of
 * the camera's mode), [viewer] the register holding the viewer there and [skip] the instruction after
 * the switch, or after the quick promotion right behind it.
 */
internal class InstantsEndSite(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val at: Int,
    val commit: String?,
    val viewer: Int,
    val skip: Int,
    val scratch: Int,
)

/**
 * Finds every place the Instants viewer logs [VIEWED_ALL] and then switches to its camera, the static
 * `(viewer, mode)` call taking an enum constant loaded right before it, the viewer being a fragment.
 * 460 has two: the viewer's handler of its view model's effects and a lambda of its pager. In both the
 * log is in a branch of its own and the switch comes after the branch joins, so the hook goes on the
 * log's last call, inside the branch: it only runs when Instagram has decided you've seen them all.
 * Fails before anything changes when no such place is left, or one of them has a shape this patch
 * doesn't know.
 */
internal fun findInstantsEnds(): List<InstantsEndSite> {
    val sites = classesLoadingString(VIEWED_ALL).flatMap { classDef ->
        classDef.methods.filter { loadsString(it, VIEWED_ALL) }.flatMap { endsIn(it) }
    }
    if (sites.isEmpty()) refuse("nothing logging \"$VIEWED_ALL\" switches the Instants viewer to its camera")
    return sites
}

private fun endsIn(method: Method): List<InstantsEndSite> {
    val code = method.code()
    val where = "${method.definingClass}->${method.name}"
    val loads = code.indices.filter { stringLoadedAt(code, it) == VIEWED_ALL }
    val sites = loads.mapNotNull { load ->
        val switch = (load + 1 until minOf(code.size, load + SWITCH_REACH)).firstOrNull { isModeSwitch(code, it) }
            ?: return@mapNotNull null
        val viewerType = ((code[switch] as ReferenceInstruction).reference as MethodReference).parameterTypes[0].toString()
        if (!isFragment(viewerType)) refuse("$where switches a $viewerType to its camera, which isn't a fragment")
        val targets = method.jumpTargets()
        val join = (load + 1..switch).firstOrNull { it in targets }
        val at: Int
        val commit: String?
        if (join == null) {
            at = switch - 1
            commit = null
        } else {
            at = join - 1
            commit = code[at].writtenOut()
                ?: refuse("$where ends its \"$VIEWED_ALL\" log with something other than a call answering nothing")
            if (at <= load) refuse("$where jumps to its camera switch right after loading \"$VIEWED_ALL\"")
        }
        if (at in targets) refuse("something in $where jumps to where the hook goes, before its camera switch")
        val flow = ControlFlow.of(method)
        val viewer = viewerAt(code, flow, at, viewerType)
            ?: refuse("$where keeps the viewer in no register sure to hold it where the hook goes")
        var promotion: Int? = null
        var next = switch + 1
        while (next < code.size && code[next].opcode !in ENDS_STEP) {
            if (code[next].takes(PROMOTION_TRIGGER)) promotion = next
            next++
        }
        val skip = (promotion ?: switch) + 1
        if (skip >= code.size) refuse("$where has nothing after its camera switch")
        val keep = (code[at] as? FiveRegisterInstruction)?.let { five -> five.registers() }.orEmpty() +
            ((code[at] as? RegisterRangeInstruction)?.let { range -> range.startRegister until range.startRegister + range.registerCount }?.toList()
                .orEmpty()) + viewer
        val scratch = method.freeLocalsAt(PATCH, at, 1, listOf(at, skip), 255, keep).single()
        InstantsEndSite(method.definingClass, method.name, method.parameterTypes.map(Any::toString), at, commit, viewer, skip, scratch)
    }
    return sites
}

/**
 * Puts the hook on each end of the stack: while Close Instants after the last one is on, the viewer's
 * activity is handed to [CLOSE_AT_END], which presses Back once the viewer's step is over, and the step
 * goes on past the camera switch (and the quick promotion after it), so the camera stays shut and asks
 * for nothing. The log Instagram was making is made all the same.
 */
internal fun closeInstantsAtEnd(sites: List<InstantsEndSite>) {
    for (here in sites.groupBy { Triple(it.type, it.name, it.parameters) }.values) {
        val method = mutableMethod(here.first().type, here.first().name, here.first().parameters)
        // Every label first, while each index still names Instagram's instruction, then the last site first.
        val labels = here.associateWith { site -> method.getInstruction(site.at) to method.getInstruction(site.skip) }
        for (site in here.sortedByDescending { it.at }) {
            val t = "v${site.scratch}"
            val (camera, skip) = labels.getValue(site)
            method.addInstructions(
                site.at,
                """
                    invoke-virtual/range { v${site.viewer} .. v${site.viewer} }, $ACTIVITY_OF
                    move-result-object $t
                    invoke-static/range { $t .. $t }, $CLOSE_AT_END
                    move-result $t
                    if-eqz $t, :camera
                    ${site.commit.orEmpty()}
                    goto/16 :skip
                """,
                ExternalLabel("camera", camera),
                ExternalLabel("skip", skip),
            )
        }
    }
}

private fun mutableMethod(type: String, name: String, parameters: List<String>): MutableMethod =
    mutableClassDefBy(type).methods.single { it.name == name && it.parameterTypes.map(CharSequence::toString) == parameters }

/** Whether [classDef] is the "add Instants" state: an instance field of an enum naming [PEEKING], and no list. */
private fun isEmptyState(classDef: ClassDef): Boolean {
    val fields = classDef.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }
    if (fields.isEmpty() || fields.any { it.type == LIST }) return false
    return fields.any { field ->
        val size = if (field.type.startsWith("L")) classDefByOrNull(field.type) else null
        size != null && size.superclass == ENUM && size.methods.any { it.name == "<clinit>" && loadsString(it, PEEKING) }
    }
}

/**
 * The static field holding [classDef] when it is the state of a stack Instagram hasn't loaded: its one
 * static field of its own type, with a toString loading [GONE_STATE]. Null for any other class.
 */
private fun goneField(classDef: ClassDef): String? {
    val field = classDef.fields.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.type == classDef.type }.singleOrNull()
        ?: return null
    val text = classDef.methods.firstOrNull { it.name == "toString" && it.parameterTypes.isEmpty() && it.returnType == "Ljava/lang/String;" }
        ?: return null
    if (!loadsString(text, GONE_STATE)) return null
    return "${classDef.type}->${field.name}:${field.type}"
}

private fun isFragment(type: String): Boolean {
    var current: String? = type
    repeat(12) {
        if (current == FRAGMENT) return true
        current = current?.let { classDefByOrNull(it)?.superclass }
    }
    return false
}

/** The static `(viewer, mode)` call at [at], its enum mode loaded right before it from the enum's own static field. */
private fun isModeSwitch(code: List<Instruction>, at: Int): Boolean {
    val call = code[at]
    if (call.opcode != Opcode.INVOKE_STATIC || at == 0) return false
    val reference = (call as ReferenceInstruction).reference as MethodReference
    if (reference.returnType != "V" || reference.parameterTypes.size != 2) return false
    val mode = reference.parameterTypes[1].toString()
    val viewer = reference.parameterTypes[0].toString()
    if (!viewer.startsWith("L") || viewer.startsWith("Ljava/")) return false
    val load = code[at - 1]
    if (load.opcode != Opcode.SGET_OBJECT) return false
    val field = (load as ReferenceInstruction).reference as FieldReference
    if (field.definingClass != mode || field.type != mode) return false
    if ((load as OneRegisterInstruction).registerA != (call as FiveRegisterInstruction).registerD) return false
    return classDefByOrNull(mode)?.superclass == ENUM
}

/** What ends a step of the viewer's handler: a return or a goto. */
private val ENDS_STEP = setOf(
    Opcode.RETURN_VOID, Opcode.RETURN, Opcode.RETURN_WIDE, Opcode.RETURN_OBJECT, Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32,
)

private val INVOKES = setOf(
    Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_SUPER, Opcode.INVOKE_DIRECT, Opcode.INVOKE_STATIC, Opcode.INVOKE_INTERFACE,
    Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_SUPER_RANGE, Opcode.INVOKE_DIRECT_RANGE, Opcode.INVOKE_STATIC_RANGE,
    Opcode.INVOKE_INTERFACE_RANGE,
)

private fun Instruction.isInvoke(): Boolean = opcode in INVOKES

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Instruction.calls(method: Method): Boolean {
    val reference = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return opcode == Opcode.INVOKE_STATIC && reference.definingClass == method.definingClass && reference.name == method.name &&
        reference.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) && reference.returnType == method.returnType
}

private fun Instruction.takes(type: String): Boolean {
    if (!isInvoke()) return false
    val reference = (this as ReferenceInstruction).reference as? MethodReference ?: return false
    return reference.parameterTypes.any { it.toString() == type }
}

private fun Instruction.casts(register: Int, type: String): Boolean =
    opcode == Opcode.CHECK_CAST && (this as OneRegisterInstruction).registerA == register &&
        ((this as ReferenceInstruction).reference as TypeReference).type == type

/** Whether this writes [register], a check-cast left out: it keeps the object it checks. */
private fun Instruction.writes(register: Int): Boolean {
    if (!opcode.setsRegister() || opcode == Opcode.CHECK_CAST) return false
    val destination = (this as? OneRegisterInstruction)?.registerA ?: return false
    return destination == register || (opcode.setsWideRegister() && destination + 1 == register)
}

private fun FiveRegisterInstruction.registers(): List<Int> =
    listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)

/** A call answering nothing written out as smali, to be made again elsewhere in the method. */
private fun Instruction.writtenOut(): String? {
    if (!isInvoke()) return null
    val reference = (this as ReferenceInstruction).reference as? MethodReference ?: return null
    if (reference.returnType != "V") return null
    val descriptor = "${reference.definingClass}->${reference.name}(${reference.parameterTypes.joinToString("")})${reference.returnType}"
    val name = opcode.name.lowercase().replace('_', '-').replace("-range", "/range")
    return when (this) {
        is RegisterRangeInstruction ->
            "$name { v$startRegister .. v${startRegister + registerCount - 1} }, $descriptor"
        is FiveRegisterInstruction ->
            "$name { ${registers().joinToString { "v$it" }} }, $descriptor"
        else -> null
    }
}

/**
 * Whether the path from [from] to [to] is the only way into the instructions after [from] up to [to]:
 * nothing outside that run jumps, falls or throws into it.
 */
private fun ControlFlow.holdsFrom(from: Int, to: Int): Boolean =
    instructions.indices.filter { it < from || it >= to }.none { outside ->
        (normal[outside] + exceptional[outside]).any { it in (from + 1)..to }
    }

/**
 * The register sure to hold the viewer, of [type], at [at]: one an instruction at most [VIEWER_REACH]
 * before reads as the viewer (a field of the viewer read or written through it, a call handing it on
 * as the viewer, or a cast to the viewer's type), that nothing writes after that and the only way in
 * to [at] goes through that instruction.
 */
private fun viewerAt(code: List<Instruction>, flow: ControlFlow, at: Int, type: String): Int? {
    for (use in at - 1 downTo maxOf(0, at - VIEWER_REACH)) {
        val instruction = code[use]
        val register = instruction.viewerRead(type) ?: continue
        if (instruction.writes(register)) continue
        if ((use + 1 until at).any { code[it].writes(register) }) continue
        if (!flow.holdsFrom(use, at)) continue
        return register
    }
    return null
}

private fun Instruction.viewerRead(type: String): Int? {
    val reference = (this as? ReferenceInstruction)?.reference
    return when {
        opcode == Opcode.CHECK_CAST -> (this as OneRegisterInstruction).registerA.takeIf { (reference as TypeReference).type == type }
        reference is FieldReference && this is TwoRegisterInstruction && reference.definingClass == type -> registerB
        reference is MethodReference && this is FiveRegisterInstruction && opcode == Opcode.INVOKE_STATIC ->
            reference.parameterTypes.indexOfFirst { it.toString() == type }.takeIf { it >= 0 && it < registerCount }
                ?.let { registers()[it] }
        reference is MethodReference && this is FiveRegisterInstruction && isInvoke() &&
            reference.definingClass == type && registerCount > 0 -> registerC
        else -> null
    }
}
