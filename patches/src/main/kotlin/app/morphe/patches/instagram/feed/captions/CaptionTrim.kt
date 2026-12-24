/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.captions

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.parameterHeldAt
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.namedRegisters
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.util.BitSet

private const val TRIM_PATCH = "Expand captions"

internal const val CAPTION_LENGTH = "$EXTENSION_PACKAGE/feed/CaptionLength;"
internal const val CAPTION_MAX_LINES = "$CAPTION_LENGTH->maxLines(Ljava/lang/Object;I)I"

/** The caption view whose onMeasure cuts its text with the same helper the feed caption's builder calls. */
internal const val EXPANDING_TEXT_VIEW = "Lcom/instagram/ui/widget/expandingtextview/ExpandingTextView;"

/** Names the surface enum keeps for the main feed and the Reels viewer, which only it holds together. */
internal val SURFACE_NAMES = listOf("MAIN_FEED", "CLIPS_VIEWER")

private const val CHAR_SEQUENCE = "Ljava/lang/CharSequence;"
private const val SPANNABLE = "Landroid/text/SpannableStringBuilder;"
private const val CONTEXT = "Landroid/content/Context;"
private const val ENUM = "Ljava/lang/Enum;"

/**
 * Where a feed post's caption is cut (#771): in [type]->[name], the call at [call] to Instagram's
 * trim helper, whose line count sits in register [lines]. The caption's props come in as declared
 * parameter 1 and are still in register [props] at the call (459 copies them to a local first thing
 * and reuses the parameter's register), and [surface] is their field naming the surface the post
 * shows on.
 *
 * Where the builder also reads the count on the way to the cut (#1138), [settle] is the instruction
 * every path to the cut goes through once the count is settled, the count is in register [count]
 * there and the props in [settledProps]. 460 reads it to cut a caption that has a line after it with
 * a helper of its own, never reaching the trim call, so the question goes where the count settles
 * and every read sees the answer. Null where nothing but the cut reads the count.
 */
internal class CaptionTrim(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val call: Int,
    val lines: Int,
    val props: Int,
    val surface: String,
    val settle: Int? = null,
    val count: Int = lines,
    val settledProps: Int = props,
) {
    /**
     * Puts the extension's question where the count settles, the branches onto that instruction moved
     * onto the question, or else in front of the cut: the surface and Instagram's count go in, and the
     * answer replaces the count. Two low locals nothing reads after the question carry them.
     */
    fun write(context: BytecodePatchContext) {
        val method = context.mutableClassDefBy(type).methods.single {
            it.name == name && it.returnType == returnType && it.parameterTypes.map(CharSequence::toString) == parameters
        }
        val at = settle ?: call
        val register = if (settle == null) lines else count
        val from = if (settle == null) props else settledProps
        val (holder, answer) = method.freeLocalsAt(TRIM_PATCH, at, 2)
        val ask = """
            move-object/from16 v$holder, v$from
            iget-object v$holder, v$holder, $surface
            move/from16 v$answer, v$register
            invoke-static { v$holder, v$answer }, $CAPTION_MAX_LINES
            move-result v$answer
            move/from16 v$register, v$answer
        """
        if (settle == null) method.addInstructions(call, ask) else method.addInstructionsAtControlFlowLabel(settle, ask)
    }
}

/**
 * Finds the cut. The helper is the (layout builder, header, text, "more", line count, flag)
 * call [EXPANDING_TEXT_VIEW]'s onMeasure makes, on 456's 386214574 the static LX/01Gc->A00 and on
 * 460's 386614099 LX/06d2->A01, a method of a single instance. A dozen places call
 * it, so the patch hooks the one call that builds a feed caption: the single static method calling
 * it that takes a Context and the caption's props and returns a SpannableStringBuilder, LX/02pL->A03
 * there. The props have one field of the surface enum, the one whose constants include
 * [SURFACE_NAMES]. Anything else is an update this patch hasn't seen, and it stops.
 */
internal fun BytecodePatchContext.findCaptionTrim(): CaptionTrim {
    val view = classDefByOrNull(EXPANDING_TEXT_VIEW) ?: refuseTrim("$EXPANDING_TEXT_VIEW isn't in the app")
    val measure = view.methods.singleOrNull { it.name == "onMeasure" && it.parameterTypes.map(CharSequence::toString) == listOf("I", "I") }
        ?: refuseTrim("$EXPANDING_TEXT_VIEW has no onMeasure")
    val helpers = measure.trimCode().mapNotNull { it.trimCall() }.filter { it.isTrimHelper() }.distinctBy { it.toString() }
    val helper = helpers.singleOrNull()
        ?: refuseTrim("expected onMeasure to call one trim helper, found ${helpers.size}")
    val helperParameters = helper.parameterTypes.map(CharSequence::toString)

    val builders = classesCalling(helper.definingClass, helper.name, helperParameters, helper.returnType).flatMap { classDef ->
        classDef.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == SPANNABLE &&
                method.parameterTypes.size >= 2 && method.parameterTypes[0].toString() == CONTEXT &&
                method.trimCode().any { it.trimCall()?.toString() == helper.toString() }
        }
    }
    val builder = builders.singleOrNull()
        ?: refuseTrim("expected one caption builder calling $helper, found ${builders.size}")
    val where = "${builder.definingClass}->${builder.name}"
    val code = builder.trimCode()
    val calls = code.indices.filter { code[it].trimCall()?.toString() == helper.toString() }
    val call = calls.singleOrNull() ?: refuseTrim("$where calls the trim helper ${calls.size} times, not once")
    val range = code[call] as? RegisterRangeInstruction
        ?: refuseTrim("$where doesn't hand the trim helper its arguments as a range")
    if (call in builder.jumpTargets()) refuseTrim("$where jumps straight to the trim call, past where the hook would go")
    // An instance helper is handed itself first.
    val self = if (code[call].opcode == Opcode.INVOKE_STATIC_RANGE) 0 else 1
    val lines = range.startRegister + self + helperParameters.indexOf("I")
    if (lines > 255) refuseTrim("$where keeps the line count in v$lines, past what the hook can write back")

    val props = builder.parameterTypes[1].toString()
    val surfaces = (classDefByOrNull(props) ?: refuseTrim("$where takes props $props the app doesn't have"))
        .fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && isSurfaceEnum(it.type) }
    val surface = surfaces.singleOrNull()
        ?: refuseTrim("expected $props to hold one surface, found ${surfaces.size}")
    val held = builder.parameterHeldAt(TRIM_PATCH, 1, call)
    val field = "${surface.definingClass}->${surface.name}:${surface.type}"
    val settled = builder.countSettle(code, call, lines)?.let { (at, register) ->
        // The props must be sure to be in a register there too, or the question stays at the cut.
        runCatching { Triple(at, register, builder.parameterHeldAt(TRIM_PATCH, 1, at)) }.getOrNull()
    }
    return CaptionTrim(builder.definingClass, builder.name, builder.parameterTypes.map(CharSequence::toString),
        builder.returnType, call, lines, held, field, settled?.first, settled?.second ?: lines, settled?.third ?: held)
}

/**
 * Where the count handed to the cut at [call] in register [lines] settles, and the register it's in
 * there (#1138), when something besides the cut reads it. The count is copied into the call's range
 * right before it (460's `move/from16 v23, v2`), so it's followed back to the register it came from.
 * The place is the first instruction every path to the copy goes through after which nothing on the
 * way writes that register, and some instruction reached from there before the copy reads it, as 460's
 * two-line cut and its cut for a caption with a line after it do. Null otherwise, and the question
 * stays in front of the cut.
 */
private fun Method.countSettle(code: List<Instruction>, call: Int, lines: Int): Pair<Int, Int>? {
    val targets = jumpTargets()
    var anchor = call
    var register = lines
    for (at in call - 1 downTo 0) {
        val instruction = code[at]
        if (instruction.writes(lines)) {
            if (instruction.opcode in INT_COPIES) {
                anchor = at
                register = (instruction as TwoRegisterInstruction).registerB
            }
            break
        }
        if (at in targets) break
    }
    if (register > 255) return null
    val flow = ControlFlow.of(this)
    val size = flow.instructions.size
    val predecessors = Array(size) { mutableListOf<Int>() }
    for (at in 0 until size) (flow.normal[at] + flow.exceptional[at]).forEach { predecessors[it] += at }
    // The instructions every path from the top to each instruction goes through.
    val through = Array(size) { at -> BitSet(size).apply { if (at == 0) set(0) else set(0, size) } }
    var changed = true
    while (changed) {
        changed = false
        for (at in 1 until size) {
            val from = predecessors[at]
            val next = BitSet(size)
            if (from.isNotEmpty()) {
                next.or(through[from[0]])
                for (other in from.drop(1)) next.and(through[other])
            }
            next.set(at)
            if (next != through[at]) {
                through[at] = next
                changed = true
            }
        }
    }
    val leadsToAnchor = BitSet(size).apply { set(anchor) }
    val back = ArrayDeque<Int>().apply { add(anchor) }
    while (back.isNotEmpty()) predecessors[back.removeFirst()].forEach { if (!leadsToAnchor[it]) { leadsToAnchor.set(it); back += it } }
    // From the top down, the first place no write of the count on the way to the copy follows.
    val candidates = (0 until size).filter { it != anchor && through[anchor][it] }.sortedBy { through[it].cardinality() }
    for (candidate in candidates) {
        val reached = BitSet(size)
        val pending = ArrayDeque<Int>()
        fun visit(at: Int) { if (!reached[at]) { reached.set(at); pending += at } }
        visit(candidate)
        var read = false
        while (pending.isNotEmpty()) {
            val at = pending.removeFirst()
            if (at == anchor) continue
            val instruction = flow.instructions[at]
            if (instruction.reads(register)) read = true
            flow.exceptional[at].forEach(::visit)
            if (!instruction.writes(register)) flow.normal[at].forEach(::visit)
        }
        val written = (0 until size).any { it != anchor && reached[it] && leadsToAnchor[it] && flow.instructions[it].writes(register) }
        if (written) continue
        if (!read || flow.instructions[candidate].opcode in UNSPLITTABLE) return null
        return candidate to register
    }
    return null
}

private val INT_COPIES = setOf(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16)

/** Instructions nothing may go in front of: each belongs to the one before it. */
private val UNSPLITTABLE = setOf(
    Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_OBJECT, Opcode.MOVE_RESULT_WIDE, Opcode.MOVE_EXCEPTION,
)

private fun Instruction.writes(register: Int): Boolean =
    opcode.setsRegister() && (this as? OneRegisterInstruction)?.registerA == register

/** Whether this reads [register]: names it anywhere but as the plain destination of a write. */
private fun Instruction.reads(register: Int): Boolean {
    val name = opcode.name.lowercase()
    val plainWrite = opcode.setsRegister() && !name.endsWith("/2addr") && !name.endsWith("_2addr") && opcode != Opcode.CHECK_CAST
    return namedRegisters().withIndex().any { (position, named) -> named == register && !(position == 0 && plainWrite) }
}

/** Whether [type] is an enum whose static initializer loads every one of [SURFACE_NAMES]. */
private fun BytecodePatchContext.isSurfaceEnum(type: String): Boolean {
    val enum = classDefByOrNull(type)?.takeIf { it.superclass == ENUM } ?: return false
    val initializer = enum.methods.singleOrNull { it.name == "<clinit>" } ?: return false
    val code = initializer.trimCode()
    val names = code.indices.mapNotNullTo(HashSet()) { stringLoadedAt(code, it) }
    return names.containsAll(SURFACE_NAMES)
}

/** The (object, CharSequence x3, int, boolean) CharSequence helper Instagram cuts captions with. */
private fun MethodReference.isTrimHelper(): Boolean {
    val parameters = parameterTypes.map(CharSequence::toString)
    return returnType == CHAR_SEQUENCE && parameters.size == 6 && parameters[0].startsWith("L") &&
        parameters.subList(1, 4).all { it == CHAR_SEQUENCE } && parameters[4] == "I" && parameters[5] == "Z"
}

private fun Instruction.trimCall(): MethodReference? = when (opcode) {
    Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE, Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE ->
        (this as ReferenceInstruction).reference as? MethodReference
    else -> null
}

private fun Method.trimCode(): List<Instruction> = readOnly().implementation?.instructions?.toList() ?: emptyList()

private fun refuseTrim(detail: String): Nothing = throw PatchException("$TRIM_PATCH: $detail")
