/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.commenttranslate

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.feed.commenttap.ACTIVITY
import app.morphe.patches.instagram.feed.commenttap.call
import app.morphe.patches.instagram.feed.commenttap.code
import app.morphe.patches.instagram.feed.commenttap.field
import app.morphe.patches.instagram.feed.commenttap.sameAs
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.reels.partnership.fillStub
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val AUTO_TRANSLATE_STATUS = "autoTranslateComments"

private const val PATCH = "Translate comments automatically"

internal const val AUTO_TRANSLATE = "$EXTENSION_PACKAGE/comment/AutoTranslate;"
internal const val AUTO_TRANSLATE_NATIVE = "$EXTENSION_PACKAGE/comment/AutoTranslateNative;"
internal const val SHOWN = "$AUTO_TRANSLATE->shown(Ljava/lang/Object;)V"

/** The names of the four constants of Instagram's comment translation state, in their order. */
internal const val SHOW_ORIGINAL = "SHOW_ORIGINAL"
internal const val SHOW_TRANSLATION = "SHOW_TRANSLATION"
private val STATE_NAMES = listOf(SHOW_ORIGINAL, "LOADING", SHOW_TRANSLATION, "RETRY_TRANSLATION")

private const val ENUM = "Ljava/lang/Enum;"
private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"

/** How far past the name the constant may be stored. */
private const val CONSTANT_REACH = 6

/**
 * One comment row that shows See translation and hands a tap on it to the screen's translate call.
 * [row] is the row's class; [render] is its method that builds what the row shows, the one reading
 * [flag], whether Instagram offers a translation of the comment. Its own fields hold the comment
 * ([comment]), the screen ([activity]) and the screen's comment actions ([delegate]), whose
 * [translate] takes the screen, the state asked for and the comment's two IDs, [first] and
 * [second], the way the row's own tap hands them over. [state] is the comment's translation state
 * and [text] its text as written. [original] and [translated] are the state's SHOW_ORIGINAL and
 * SHOW_TRANSLATION constants. Only references, so a row stays good after the patch has changed it.
 */
internal class TranslateRow(
    val row: String,
    val render: Method,
    val comment: FieldReference,
    val activity: FieldReference,
    val delegate: FieldReference,
    val translate: MethodReference,
    val first: FieldReference,
    val second: FieldReference,
    val flag: FieldReference,
    val state: FieldReference,
    val text: FieldReference,
    val original: FieldReference,
    val translated: FieldReference,
)

/**
 * The static fields the comment translation state's enum stores its [SHOW_ORIGINAL] and
 * [SHOW_TRANSLATION] constants in. It is the enum whose static initializer names all four states.
 */
internal fun BytecodePatchContext.translationStates(patch: String): Pair<FieldReference, FieldReference> {
    val found = classesLoadingString(SHOW_TRANSLATION).filter { it.superclass == ENUM }.mapNotNull { enum ->
        val clinit = enum.methods.singleOrNull { it.name == "<clinit>" } ?: return@mapNotNull null
        val code = clinit.code()
        val loads = code.indices.mapNotNull { at -> stringLoadedAt(code, at)?.let { it to at } }
        if (STATE_NAMES.any { name -> loads.count { it.first == name } != 1 }) return@mapNotNull null
        fun constant(name: String): FieldReference? {
            val at = loads.single { it.first == name }.second
            val store = (at + 1 until minOf(code.size, at + 1 + CONSTANT_REACH)).firstOrNull { code[it].opcode == Opcode.SPUT_OBJECT }
                ?: return null
            return code[store].field()?.takeIf { it.definingClass == enum.type && it.type == enum.type }
        }
        val original = constant(SHOW_ORIGINAL) ?: return@mapNotNull null
        val translated = constant(SHOW_TRANSLATION) ?: return@mapNotNull null
        original to translated
    }
    return found.singleOrNull()
        ?: throw PatchException("$patch: expected one enum naming the four comment translation states, found ${found.size}")
}

/**
 * Finds every comment row whose See translation can be asked for the way its tap asks. A tap on See
 * translation reads [SHOW_TRANSLATION] and hands it, with the screen and the comment's two IDs, to
 * the screen's comment actions: one interface call taking (Activity, the state, String, String) and
 * answering nothing (`LX/0eyo;->I2j` on 386314341), right after the read or through one goto. The
 * IDs, the screen and the actions are read in the few instructions before it, from the comment and
 * the row. On each 457 build that's one row, `LX/0EC9` on 386314341, `LX/0EGz` on 385714286 and
 * `LX/0EhK` on 386314340.
 *
 * A row counts only when it keeps exactly one comment and one of its own methods reads the
 * comment's translation flag, then its state, the way the row asks whether to show See translation;
 * the same method picks the text it shows by that state. Places that hand over a state some other way
 * (a caption's See translation, Compose rows keeping something other than the comment) are left out.
 * Fails naming [patch] before anything changes when no row is left.
 */
internal fun BytecodePatchContext.findTranslateRows(patch: String): List<TranslateRow> {
    val (original, translated) = translationStates(patch)
    val rows = LinkedHashMap<String, TranslateRow>()
    for (tapClass in classesAccessing(translated.definingClass, translated.name, Opcode.SGET_OBJECT)) {
        for (tap in tapClass.methods) {
            if (tap.implementation == null) continue
            val code = tap.code()
            val reads = code.indices.filter { code[it].opcode == Opcode.SGET_OBJECT && code[it].field().sameAs(translated) }
            if (reads.isEmpty()) continue
            val flow = ControlFlow.of(tap)
            val targets = tap.jumpTargets()
            for (read in reads) {
                val site = tapSite(code, flow, targets, read, translated) ?: continue
                if (site.activity.definingClass in rows) continue
                val holder = classDefByOrNull(site.activity.definingClass) ?: continue
                val comment = holder.fields.filter { it.type == site.first.definingClass && !AccessFlags.STATIC.isSet(it.accessFlags) }
                    .singleOrNull() ?: continue
                val commentField = comment.asReference(holder.type)
                val render = renderOf(holder, commentField, translated) ?: continue
                rows[holder.type] = TranslateRow(
                    holder.type, render.method, commentField, site.activity, site.delegate, site.translate,
                    site.first, site.second, render.flag, render.state, render.text, original, translated,
                )
            }
        }
    }
    if (rows.isEmpty()) {
        throw PatchException("$patch: no comment row hands ${translated.definingClass}->${translated.name} to a translate call and shows See translation")
    }
    return rows.values.toList()
}

private class TapSite(
    val activity: FieldReference,
    val delegate: FieldReference,
    val translate: MethodReference,
    val first: FieldReference,
    val second: FieldReference,
)

/**
 * The translate call [read] of [translated] feeds in [code], with the fields its screen, actions and
 * IDs come from, each the last write of its register before the read and after the nearest place
 * something jumps to. Null when it isn't that shape.
 */
private fun tapSite(code: List<Instruction>, flow: ControlFlow, targets: Set<Int>, read: Int, translated: FieldReference): TapSite? {
    val next = code.getOrNull(read + 1) ?: return null
    val at = when (next.opcode) {
        Opcode.INVOKE_INTERFACE -> read + 1
        Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32 -> flow.normal[read + 1].singleOrNull() ?: return null
        else -> return null
    }
    val call = code[at]
    val translate = call.call() ?: return null
    if (call.opcode != Opcode.INVOKE_INTERFACE || translate.returnType != "V" ||
        translate.parameterTypes.map(Any::toString) != listOf(ACTIVITY, translated.type, STRING, STRING)
    ) {
        return null
    }
    val handed = call as FiveRegisterInstruction
    if (handed.registerCount != 5 || handed.registerE != (code[read] as OneRegisterInstruction).registerA) return null
    val start = targets.filter { it <= read }.maxOrNull() ?: 0
    fun readInto(register: Int): FieldReference? = (read - 1 downTo start).firstOrNull { code[it].writes(register) }
        ?.let { code[it] }?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.field()
    val delegate = readInto(handed.registerC) ?: return null
    val activity = readInto(handed.registerD)?.takeIf { it.type == ACTIVITY } ?: return null
    val first = readInto(handed.registerF)?.takeIf { it.type == STRING } ?: return null
    val second = readInto(handed.registerG)?.takeIf { it.type == STRING } ?: return null
    if (delegate.definingClass != activity.definingClass || first.definingClass != second.definingClass) return null
    return TapSite(activity, delegate, translate, first, second)
}

private class Render(val method: Method, val flag: FieldReference, val state: FieldReference, val text: FieldReference)

/**
 * [holder]'s one instance method that asks whether to show See translation: it reads a flag of the
 * comment, and when it's set reads the comment from [comment] and its translation state, and asks
 * the state's ordinal. The same method shows the comment's translated text when the state is
 * [translated], and else the text as written, which is [Render.text]. Null when no method, or more
 * than one, is that shape.
 */
private fun renderOf(holder: ClassDef, comment: FieldReference, translated: FieldReference): Render? {
    val found = holder.methods.filter { it.implementation != null && !AccessFlags.STATIC.isSet(it.accessFlags) }.mapNotNull { method ->
        val code = method.code()
        val gates = (0 until code.size - 4).filter { at ->
            val flag = code[at]
            val skip = code[at + 1]
            val load = code[at + 2]
            val state = code[at + 3]
            flag.opcode == Opcode.IGET_BOOLEAN && flag.field()?.definingClass == comment.type &&
                skip.opcode == Opcode.IF_EQZ && (skip as OneRegisterInstruction).registerA == (flag as TwoRegisterInstruction).registerA &&
                load.opcode == Opcode.IGET_OBJECT && load.field().sameAs(comment) &&
                state.opcode == Opcode.IGET_OBJECT && state.field()?.let { it.definingClass == comment.type && it.type == translated.type } == true &&
                (state as TwoRegisterInstruction).registerB == (load as TwoRegisterInstruction).registerA &&
                code[at + 4].call()?.let { it.definingClass == ENUM && it.name == "ordinal" } == true
        }
        val gate = gates.singleOrNull() ?: return@mapNotNull null
        val state = code[gate + 3].field()!!
        val flow = ControlFlow.of(method)
        val texts = (0 until code.size - 3).mapNotNull { at ->
            if (code[at].opcode != Opcode.IGET_OBJECT || !code[at].field().sameAs(state) ||
                code[at + 1].opcode != Opcode.SGET_OBJECT || !code[at + 1].field().sameAs(translated) ||
                code[at + 2].opcode != Opcode.IF_NE
            ) {
                return@mapNotNull null
            }
            val shown = code[at + 3].takeIf { it.opcode == Opcode.IGET_OBJECT }?.field()
                ?.takeIf { it.definingClass == comment.type && it.type == STRING } ?: return@mapNotNull null
            val written = flow.normal[at + 2].firstOrNull()?.let { code[it] }?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.field()
                ?.takeIf { it.definingClass == comment.type && it.type == STRING } ?: return@mapNotNull null
            written.takeIf { !it.sameAs(shown) }
        }.distinctBy { it.toString() }
        val text = texts.singleOrNull() ?: return@mapNotNull null
        Render(method, code[gate].field()!!, state, text)
    }
    return found.singleOrNull()
}

/**
 * The header at the top of a post's comments that shows the post's caption with See translation and
 * hands a tap on it to the screen's caption translate call. [row] is the header's class and [render]
 * its method that asks whether to show See translation: it reads [offered], whether Instagram offers
 * a translation of the caption, and when it's set the caption's translation [state]. The row's own
 * fields hold the caption ([caption]) and the screen's comment actions ([delegate]), whose
 * [translate] takes the state asked for, the caption's [first] and [second] strings and its [handed]
 * flag, the way the header's tap hands them over. [first] is the caption as written. [original] and
 * [translated] are the state's SHOW_ORIGINAL and SHOW_TRANSLATION constants.
 */
internal class CaptionRow(
    val row: String,
    val render: Method,
    val caption: FieldReference,
    val delegate: FieldReference,
    val translate: MethodReference,
    val first: FieldReference,
    val second: FieldReference,
    val handed: FieldReference,
    val offered: FieldReference,
    val state: FieldReference,
    val original: FieldReference,
    val translated: FieldReference,
)

/**
 * Finds every header that shows a post's caption at the top of its comments and whose See
 * translation can be asked for the way its tap asks. A tap there reads [SHOW_TRANSLATION] and hands
 * it, with two strings and a flag of the caption, to the screen's comment actions: one interface
 * call taking (the state, String, String, boolean) and answering nothing (`LX/0eyo;->Hz2` on
 * 386314341), right after the read or through one goto. The actions are read from the header and
 * the rest from its caption in the few instructions before it. On 386314341 that's `LX/0EBw` and
 * `LX/0Mu2`.
 *
 * A header counts only when it keeps exactly one caption and exactly one of its own methods reads a
 * flag of the caption and, when that's set, the caption's state, the way it asks whether to show See
 * translation. Fails naming [patch] before anything changes when no header is left, or when a
 * caption or header is also one of [comments]' comments or rows, which the bridges couldn't tell
 * apart.
 */
internal fun BytecodePatchContext.findCaptionRows(patch: String, comments: List<TranslateRow>): List<CaptionRow> {
    val (original, translated) = translationStates(patch)
    val rows = LinkedHashMap<String, CaptionRow>()
    for (tapClass in classesAccessing(translated.definingClass, translated.name, Opcode.SGET_OBJECT)) {
        for (tap in tapClass.methods) {
            if (tap.implementation == null) continue
            val code = tap.code()
            val reads = code.indices.filter { code[it].opcode == Opcode.SGET_OBJECT && code[it].field().sameAs(translated) }
            if (reads.isEmpty()) continue
            val flow = ControlFlow.of(tap)
            val targets = tap.jumpTargets()
            for (read in reads) {
                val site = captionSite(code, flow, targets, read, translated) ?: continue
                if (site.delegate.definingClass in rows) continue
                val holder = classDefByOrNull(site.delegate.definingClass) ?: continue
                val caption = holder.fields.filter { it.type == site.first.definingClass && !AccessFlags.STATIC.isSet(it.accessFlags) }
                    .singleOrNull() ?: continue
                val captionField = caption.asReference(holder.type)
                val gate = captionGateOf(holder, captionField, translated) ?: continue
                rows[holder.type] = CaptionRow(
                    holder.type, gate.method, captionField, site.delegate, site.translate, site.first, site.second,
                    site.flag, gate.flag, gate.state, original, translated,
                )
            }
        }
    }
    if (rows.isEmpty()) {
        throw PatchException("$patch: no caption header hands ${translated.definingClass}->${translated.name} to a translate call and shows See translation")
    }
    val commentTypes = comments.flatMap { listOf(it.row, it.comment.type) }.toSet()
    rows.values.firstOrNull { it.row in commentTypes || it.caption.type in commentTypes }?.let {
        throw PatchException("$patch: ${it.row} keeps its caption as ${it.caption.type}, which a comment row also is or keeps")
    }
    return rows.values.toList()
}

private class CaptionSite(
    val delegate: FieldReference,
    val translate: MethodReference,
    val first: FieldReference,
    val second: FieldReference,
    val flag: FieldReference,
)

/**
 * The caption translate call [read] of [translated] feeds in [code], with the fields its actions,
 * strings and flag come from, each the last write of its register before the read and after the
 * nearest place something jumps to. Null when it isn't that shape.
 */
private fun captionSite(code: List<Instruction>, flow: ControlFlow, targets: Set<Int>, read: Int, translated: FieldReference): CaptionSite? {
    val next = code.getOrNull(read + 1) ?: return null
    val at = when (next.opcode) {
        Opcode.INVOKE_INTERFACE -> read + 1
        Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32 -> flow.normal[read + 1].singleOrNull() ?: return null
        else -> return null
    }
    val call = code[at]
    val translate = call.call() ?: return null
    if (call.opcode != Opcode.INVOKE_INTERFACE || translate.returnType != "V" ||
        translate.parameterTypes.map(Any::toString) != listOf(translated.type, STRING, STRING, "Z")
    ) {
        return null
    }
    val handed = call as FiveRegisterInstruction
    if (handed.registerCount != 5 || handed.registerD != (code[read] as OneRegisterInstruction).registerA) return null
    val start = targets.filter { it <= read }.maxOrNull() ?: 0
    fun readInto(register: Int, opcode: Opcode): FieldReference? = (read - 1 downTo start).firstOrNull { code[it].writes(register) }
        ?.let { code[it] }?.takeIf { it.opcode == opcode }?.field()
    val delegate = readInto(handed.registerC, Opcode.IGET_OBJECT) ?: return null
    val first = readInto(handed.registerE, Opcode.IGET_OBJECT)?.takeIf { it.type == STRING } ?: return null
    val second = readInto(handed.registerF, Opcode.IGET_OBJECT)?.takeIf { it.type == STRING } ?: return null
    val flag = readInto(handed.registerG, Opcode.IGET_BOOLEAN)?.takeIf { it.type == "Z" } ?: return null
    if (first.definingClass != second.definingClass || first.definingClass != flag.definingClass ||
        delegate.definingClass == first.definingClass
    ) {
        return null
    }
    return CaptionSite(delegate, translate, first, second, flag)
}

private class CaptionGate(val method: Method, val flag: FieldReference, val state: FieldReference)

/** How many plain instructions may sit between the read of the caption's flag and the skip on it. */
private const val GATE_REACH = 3

private val PLAIN = setOf(
    Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST, Opcode.CONST_HIGH16,
    Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16, Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16,
)

/**
 * [holder]'s one instance method that asks whether to show See translation on its caption: it reads
 * a flag of the caption, skips when the flag is clear, and else reads the caption's translation state
 * off the same register. Null when no method, or more than one, does, or one does it with two flags.
 */
private fun captionGateOf(holder: ClassDef, caption: FieldReference, translated: FieldReference): CaptionGate? {
    val found = holder.methods.filter { it.implementation != null && !AccessFlags.STATIC.isSet(it.accessFlags) }.mapNotNull { method ->
        val code = method.code()
        val gates = code.indices.mapNotNull { at -> captionGateAt(code, at, caption.type, translated.type) }
            .distinctBy { (flag, state) -> "$flag $state" }
        val (flag, state) = gates.singleOrNull() ?: return@mapNotNull null
        CaptionGate(method, flag, state)
    }
    return found.singleOrNull()
}

/**
 * At [at], a boolean of a [captionType] read, a skip when it's clear no more than [GATE_REACH] plain
 * instructions on, and right after the skip a read of the caption's [stateType] state off the same
 * register: the flag and the state, or null.
 */
private fun captionGateAt(code: List<Instruction>, at: Int, captionType: String, stateType: String): Pair<FieldReference, FieldReference>? {
    val read = code[at]
    if (read.opcode != Opcode.IGET_BOOLEAN) return null
    val flag = read.field()?.takeIf { it.definingClass == captionType } ?: return null
    val value = (read as TwoRegisterInstruction).registerA
    val holder = read.registerB
    var skip = at + 1
    while (skip < code.size && code[skip].opcode != Opcode.IF_EQZ) {
        if (skip - at > GATE_REACH || code[skip].opcode !in PLAIN || code[skip].writes(value) || code[skip].writes(holder)) return null
        skip++
    }
    if ((code.getOrNull(skip) as? OneRegisterInstruction)?.registerA != value) return null
    val load = code.getOrNull(skip + 1)?.takeIf { it.opcode == Opcode.IGET_OBJECT } ?: return null
    if ((load as TwoRegisterInstruction).registerB != holder) return null
    val state = load.field()?.takeIf { it.definingClass == captionType && it.type == stateType } ?: return null
    return flag to state
}

private val rowsFound = java.util.WeakHashMap<BytecodePatchContext, List<TranslateRow>>()
private val captionsFound = java.util.WeakHashMap<BytecodePatchContext, List<CaptionRow>>()

/** [findTranslateRows], read once per patching from the stock code. A refusal isn't kept. */
internal fun BytecodePatchContext.translateRows(patch: String): List<TranslateRow> =
    synchronized(rowsFound) { rowsFound.getOrPut(this) { findTranslateRows(patch) } }

/** [findCaptionRows] beside [translateRows], read once per patching from the stock code. A refusal isn't kept. */
internal fun BytecodePatchContext.captionRows(patch: String): List<CaptionRow> {
    val comments = translateRows(patch)
    return synchronized(captionsFound) { captionsFound.getOrPut(this) { findCaptionRows(patch, comments) } }
}

/**
 * First in each comment row's and caption header's render, hands the row to [SHOWN], which notes
 * the comment or caption and, when it's due, asks for its translation through the bridges
 * [fillTranslateBridges] writes. Nothing jumps to a render's start, and the hook reads only the row
 * itself, so no register is borrowed.
 */
internal fun BytecodePatchContext.noteShownComments(rows: List<TranslateRow>, captions: List<CaptionRow>) {
    for ((type, stock) in rows.map { it.row to it.render } + captions.map { it.row to it.render }) {
        val render = mutableClassDefBy(type).methods.single {
            it.name == stock.name && it.returnType == stock.returnType &&
                it.parameterTypes.map(Any::toString) == stock.parameterTypes.map(Any::toString)
        }
        if (0 in render.jumpTargets()) throw PatchException("$PATCH: $type->${render.name} jumps back to its start")
        render.addInstructions(0, "invoke-static/range { p0 .. p0 }, $SHOWN")
    }
}

/**
 * Fills [AUTO_TRANSLATE_NATIVE]'s reads of [rows], [captions] and what they show, each a run of
 * instance-of checks answering null, or 0, for anything else:
 * - comment(row), a comment row's comment or a caption header's caption;
 * - state(comment), its translation state, or null unless Instagram offers a translation;
 * - first(comment) and second(comment), the two strings the row's tap hands over, a comment's IDs
 *   and a caption's text and its other string, and text(comment), what it says as written;
 * - translate(row), which asks for the translation the way a tap on See translation does, only
 *   while the row has its actions (and a comment row its screen) and what it shows offers a
 *   translation still showing as written, and answers 1 when it asked.
 */
internal fun BytecodePatchContext.fillTranslateBridges(rows: List<TranslateRow>, captions: List<CaptionRow>) {
    val comments = rows.distinctBy { it.comment.type }
    val models = captions.distinctBy { it.caption.type }

    fillStub(AUTO_TRANSLATE_NATIVE, "comment", OBJECT, 2, buildString {
        for ((index, held) in (rows.map { it.comment } + captions.map { it.caption }).withIndex()) {
            appendLine("instance-of v0, p0, ${held.definingClass}")
            appendLine("if-eqz v0, :next_$index")
            appendLine("check-cast p0, ${held.definingClass}")
            appendLine("iget-object v0, p0, $held")
            appendLine("return-object v0")
            appendLine(":next_$index")
        }
        appendLine("const/4 v0, 0x0")
        appendLine("return-object v0")
    })

    fillStub(AUTO_TRANSLATE_NATIVE, "state", OBJECT, 2, buildString {
        for ((index, gate) in (comments.map { it.flag to it.state } + models.map { it.offered to it.state }).withIndex()) {
            val (flag, state) = gate
            appendLine("instance-of v0, p0, ${state.definingClass}")
            appendLine("if-eqz v0, :next_$index")
            appendLine("check-cast p0, ${state.definingClass}")
            appendLine("iget-boolean v0, p0, $flag")
            appendLine("if-eqz v0, :none")
            appendLine("iget-object v0, p0, $state")
            appendLine("return-object v0")
            appendLine(":next_$index")
        }
        appendLine(":none")
        appendLine("const/4 v0, 0x0")
        appendLine("return-object v0")
    })

    val reads = listOf<Triple<String, (TranslateRow) -> FieldReference, (CaptionRow) -> FieldReference>>(
        Triple("first", { it.first }, { it.first }),
        Triple("second", { it.second }, { it.second }),
        Triple("text", { it.text }, { it.first }),
    )
    for ((name, comment, caption) in reads) {
        fillStub(AUTO_TRANSLATE_NATIVE, name, STRING, 2, buildString {
            for ((index, field) in (comments.map(comment) + models.map(caption)).withIndex()) {
                appendLine("instance-of v0, p0, ${field.definingClass}")
                appendLine("if-eqz v0, :next_$index")
                appendLine("check-cast p0, ${field.definingClass}")
                appendLine("iget-object v0, p0, $field")
                appendLine("return-object v0")
                appendLine(":next_$index")
            }
            appendLine("const/4 v0, 0x0")
            appendLine("return-object v0")
        })
    }

    fillStub(AUTO_TRANSLATE_NATIVE, "translate", "I", 7, buildString {
        rows.forEachIndexed { index, row ->
            appendLine("instance-of v0, p0, ${row.row}")
            appendLine("if-eqz v0, :next_$index")
            appendLine("check-cast p0, ${row.row}")
            appendLine("iget-object v0, p0, ${row.comment}")
            appendLine("if-eqz v0, :none")
            appendLine("iget-boolean v1, v0, ${row.flag}")
            appendLine("if-eqz v1, :none")
            appendLine("iget-object v1, v0, ${row.state}")
            appendLine("sget-object v2, ${row.original}")
            appendLine("if-ne v1, v2, :none")
            appendLine("iget-object v1, p0, ${row.activity}")
            appendLine("if-eqz v1, :none")
            appendLine("iget-object v2, p0, ${row.delegate}")
            appendLine("if-eqz v2, :none")
            appendLine("iget-object v3, v0, ${row.first}")
            appendLine("iget-object v4, v0, ${row.second}")
            appendLine("sget-object v0, ${row.translated}")
            appendLine("invoke-interface { v2, v1, v0, v3, v4 }, ${row.translate}")
            appendLine("const/4 v0, 0x1")
            appendLine("return v0")
            appendLine(":next_$index")
        }
        captions.forEachIndexed { index, row ->
            appendLine("instance-of v0, p0, ${row.row}")
            appendLine("if-eqz v0, :caption_$index")
            appendLine("check-cast p0, ${row.row}")
            appendLine("iget-object v0, p0, ${row.caption}")
            appendLine("if-eqz v0, :none")
            appendLine("iget-boolean v1, v0, ${row.offered}")
            appendLine("if-eqz v1, :none")
            appendLine("iget-object v1, v0, ${row.state}")
            appendLine("sget-object v2, ${row.original}")
            appendLine("if-ne v1, v2, :none")
            appendLine("iget-object v2, p0, ${row.delegate}")
            appendLine("if-eqz v2, :none")
            appendLine("iget-object v3, v0, ${row.first}")
            appendLine("iget-object v4, v0, ${row.second}")
            appendLine("iget-boolean v5, v0, ${row.handed}")
            appendLine("sget-object v1, ${row.translated}")
            appendLine("invoke-interface { v2, v1, v3, v4, v5 }, ${row.translate}")
            appendLine("const/4 v0, 0x1")
            appendLine("return v0")
            appendLine(":caption_$index")
        }
        appendLine(":none")
        appendLine("const/4 v0, 0x0")
        appendLine("return v0")
    })
}

private fun com.android.tools.smali.dexlib2.iface.Field.asReference(definingClass: String): FieldReference =
    com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference(definingClass, name, type)

private fun Instruction.writes(register: Int) = opcode.setsRegister() &&
    (this as? OneRegisterInstruction)?.let { it.registerA == register || opcode.setsWideRegister() && it.registerA + 1 == register } == true

/**
 * Comments Instagram offers to translate, and the caption at the top of a post's comments, are
 * translated as they show, as if See translation had been tapped (#920). See AutoTranslate in the
 * extension.
 *
 * Each comment row's and caption header's render goes to the extension first, which reads the
 * translation state and asks for a translation the way the row's own See translation does, through
 * Instagram's own translate call, one at a time. In the default selection with its switch off.
 */
@Suppress("unused")
val autoTranslateCommentsPatch = bytecodePatch(
    name = "Translate comments automatically",
    description = "Comments Instagram offers to translate, and the caption above them, are translated as they " +
        "show, as if you'd tapped See translation, one a second. You can list languages to leave alone. Starts " +
        "off. Turn it on in HushGram settings > Comments.",
) {
    category("Comments")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(AUTO_TRANSLATE_STATUS)
        val rows = translateRows(PATCH)
        val captions = captionRows(PATCH)
        fillTranslateBridges(rows, captions)
        noteShownComments(rows, captions)
        enableStatus(AUTO_TRANSLATE_STATUS)
    }
}
