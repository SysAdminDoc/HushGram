/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val NOTE_BUBBLE = "$EXTENSION_PACKAGE/misc/NoteBubble;->color(I)I"

internal const val NOTE_CARD = "$EXTENSION_PACKAGE/misc/NoteBubble;->card(J)J"

/**
 * How the Compose trace of the card a note sits in on the notes row over the inbox starts. The
 * file's line number follows and changes from build to build.
 */
internal const val NOTE_CARD_TRACE = "com.instagram.direct.inbox.notes.tray.compose.bubble.NotesTrayBubbleCard ("

/**
 * The key the card's Compose trace starts with on 459, which logs the key without its label, as 457 and
 * 458 did (`LX/08av;->A01` in `LX/0OF4;->A0G` on 386513489). The key moves with the card's source, so it
 * holds for one version only: 457's and 458's was 0x4191fbaa, 456's 0xb2ebae6f.
 */
internal const val NOTE_CARD_TRACE_KEY = 0x58ad4862

/** A note's own theme, which the card takes as an argument. */
internal const val NOTE_CUSTOM_THEME = "Lcom/instagram/direct/inbox/notes/models/domain/notecustomtheme/NoteCustomTheme;"

private val WIDE_MOVES = setOf(Opcode.MOVE_WIDE, Opcode.MOVE_WIDE_FROM16, Opcode.MOVE_WIDE_16)

/** The view a note's bubble is, over the Direct inbox. */
internal const val NOTE_BUBBLE_VIEW = "Lcom/instagram/direct/inbox/notes/ui/NoteBubbleView;"

/** Where the bubble takes its fill: the bubble's paint and each of its cards, for every kind of note. */
internal const val NOTE_BUBBLE_SETTER = "setBubbleBackgroundColor"

private const val NOTE_PATCH = "Pure black dark mode"

/**
 * Sends the color [NOTE_BUBBLE_SETTER] is handed through the hook first, so the dark gray Instagram
 * fills a note's bubble with at night comes in black (#543). The constructor and every kind of note
 * (text, music, polls, a custom theme) fill the bubble through it, and the hook keeps a note's own
 * color and the day theme's white. A build without the setter fails the patch.
 */
internal fun blackenNoteBubbles() {
    val view = classDefByOrNull(NOTE_BUBBLE_VIEW)
        ?: throw PatchException("$NOTE_PATCH: $NOTE_BUBBLE_VIEW is gone, so a note's bubble would stay gray")
    val setter = view.methods.singleOrNull { method ->
        method.name == NOTE_BUBBLE_SETTER && method.returnType == "V" &&
            method.parameterTypes.map(Any::toString) == listOf("I") &&
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.implementation != null
    } ?: throw PatchException("$NOTE_PATCH: $NOTE_BUBBLE_VIEW no longer has $NOTE_BUBBLE_SETTER(I)V")
    val method = mutableClassDefBy(view.type).methods.single {
        it.name == setter.name && it.parameterTypes.map(Any::toString) == listOf("I") && it.returnType == "V"
    }
    // The color is the last register: p1 of an instance method taking one int.
    val color = method.implementation!!.registerCount - 1
    method.addInstructions(
        0,
        """
            invoke-static/range { v$color .. v$color }, $NOTE_BUBBLE
            move-result v$color
        """,
    )
}

/** Whether [method] starts the Compose trace of the note card, by its label [NOTE_CARD_TRACE] or its key [NOTE_CARD_TRACE_KEY]. */
internal fun tracesNoteCard(method: Method): Boolean = method.implementation?.instructions?.any { instruction ->
    (instruction.opcode == Opcode.CONST_STRING || instruction.opcode == Opcode.CONST_STRING_JUMBO) &&
        ((instruction as ReferenceInstruction).reference as StringReference).string.startsWith(NOTE_CARD_TRACE) ||
        instruction.opcode == Opcode.CONST && (instruction as NarrowLiteralInstruction).narrowLiteral == NOTE_CARD_TRACE_KEY
} == true

/**
 * Where the note card's hook goes ([at]), the register holding its fill there on every path, and
 * the registers holding a copy of it there ([copies]).
 */
internal class NoteCardFill(val at: Int, val fill: Int, val copies: List<Int>)

private fun Instruction.writesWide(register: Int) =
    (opcode in WIDE_MOVES || opcode == Opcode.MOVE_RESULT_WIDE || opcode == Opcode.IGET_WIDE) &&
        (this as OneRegisterInstruction).registerA == register

/**
 * Where the note card has its fill in one register on every path, or null. The fill is the one
 * register more than one color read lands in: the color the card is handed, or else the theme's.
 * A note's own theme color lands there too. The hook goes after the last write to it that comes
 * before its first read, where the paths meet.
 *
 * A read lands in the register the wide move right after it copies it to, or else in its own
 * register. 459's 32-bit ARM build (386513438) reads the fill straight into v11 where the others
 * move it into v50. A read over the register it took its object from, with no move after it, is a
 * scratch read on its way somewhere else, and lands nowhere.
 *
 * From 458 Redex moves each color into a second register right beside the fill (p10 beside p12 in
 * `LX/0BX4;->A0C` on 386421780), where 457 copied the fill over later. The hook goes after those
 * copies too, and they take the hooked fill again. A write of the fill without the same copies
 * returns null, since the copies wouldn't hold the fill where the paths meet.
 */
internal fun noteCardFill(code: List<Instruction>): NoteCardFill? {
    val landed = code.indices.mapNotNull { at ->
        val read = code[at]
        if (read.opcode != Opcode.IGET_WIDE) return@mapNotNull null
        val into = (read as TwoRegisterInstruction).registerA
        val move = code.getOrNull(at + 1)
        when {
            move != null && move.opcode in WIDE_MOVES && (move as TwoRegisterInstruction).registerB == into ->
                (move as OneRegisterInstruction).registerA
            read.registerB !in into..into + 1 -> into
            else -> null
        }
    }
    val fill = landed.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.singleOrNull() ?: return null
    val read = code.indexOfFirst { it.opcode in WIDE_MOVES && (it as TwoRegisterInstruction).registerB == fill }
    if (read < 0) return null
    val write = (0 until read).lastOrNull { code[it].writesWide(fill) } ?: return null
    /** The registers the wide moves right after the fill's move at [at] copy that move's color into. */
    fun copiesAfter(at: Int): List<Int> {
        if (code[at].opcode !in WIDE_MOVES) return emptyList()
        val source = (code[at] as TwoRegisterInstruction).registerB
        return (at + 1 until code.size).asSequence().map { code[it] }
            .takeWhile { it.opcode in WIDE_MOVES && (it as TwoRegisterInstruction).registerB == source }
            .map { (it as OneRegisterInstruction).registerA }
            .takeWhile { it !in fill - 1..fill + 1 && it !in source - 1..source + 1 }
            .toList()
    }
    val copies = copiesAfter(write)
    if (code.indices.filter { code[it].writesWide(fill) }.any { copiesAfter(it) != copies }) return null
    return NoteCardFill(write + 1 + copies.size, fill, copies)
}

/**
 * Sends the fill of each note on the notes row over the inbox through the hook, so its dark gray
 * comes in black (#543). The row is Compose on 454 and never reaches the bubble view's setter. Its
 * card is the one composable taking a [NOTE_CUSTOM_THEME] that starts the [NOTE_CARD_TRACE] trace,
 * and the hook goes where every path has picked the fill, the branches into that spot included.
 * Anything else fails the patch.
 */
internal fun blackenNoteCards() {
    val cards = mutableListOf<Pair<String, Method>>()
    classDefForEach { classDef ->
        classDef.methods.forEach { method ->
            if (NOTE_CUSTOM_THEME in method.parameterTypes.map(Any::toString) && tracesNoteCard(method)) {
                cards += classDef.type to method
            }
        }
    }
    val (type, card) = cards.singleOrNull()
        ?: throw PatchException("$NOTE_PATCH: expected one note card on the inbox's notes row, found ${cards.size}")
    val found = noteCardFill(card.implementation!!.instructions.toList())
        ?: throw PatchException("$NOTE_PATCH: the inbox's note card no longer picks its fill in one register")
    val method = mutableClassDefBy(type).methods.single {
        it.name == card.name && it.returnType == card.returnType &&
            it.parameterTypes.map(Any::toString) == card.parameterTypes.map(Any::toString)
    }
    val fill = found.fill
    // The copies Redex keeps beside the fill take the hooked fill again (458).
    val copies = found.copies.joinToString("\n") { "move-wide/16 v$it, v$fill" }
    method.addInstructionsAtControlFlowLabel(
        found.at,
        """
            invoke-static/range { v$fill .. v${fill + 1} }, $NOTE_CARD
            move-result-wide v$fill
            $copies
        """,
    )
}
