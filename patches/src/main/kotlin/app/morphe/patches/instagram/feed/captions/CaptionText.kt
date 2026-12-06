/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.captions

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val HASHTAGS_PATCH = "Expand captions: the caption's text"

internal const val CAPTION_HASHTAGS = "$EXTENSION_PACKAGE/feed/CaptionHashtags;"
internal const val CAPTION_WITHOUT_HASHTAGS = "$CAPTION_HASHTAGS->caption(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/String;"

private const val TEXT_STRING = "Ljava/lang/String;"
private const val TEXT_LENGTH = "Ljava/lang/String;->length()I"
private const val TEXT_SPANNABLE = "Landroid/text/SpannableStringBuilder;"
private const val TEXT_CONTEXT = "Landroid/content/Context;"

/**
 * The number Instagram's tree models look a comment's text up by, the hash of the field's name. It
 * stays the same from one build to the next while the classes and methods around it get new names.
 */
internal val CAPTION_TEXT_FIELD = "text".hashCode()

/** How far back from a read the props' own call may sit, the call that hands over the comment the text is read from. */
private const val PROPS_REACH = 8

/**
 * One read of a caption in a builder: the move-result at [read] puts it in v[text], with the props in
 * v[props]. [translated] marks the read of the translation Instagram shows after "See translation".
 */
internal class CaptionTextRead(val read: Int, val text: Int, val props: Int, val translated: Boolean)

/** A builder putting a caption's text in front of the call that makes it tappable, by its shape, and its reads. */
internal class CaptionTextBuilder(
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val reads: List<CaptionTextRead>,
)

/**
 * Where a caption's own text goes into the text a post shows (#771): each builder of [type] in
 * [builders] reads it from the comment the props in [props] hold, and [surface] is the props' field
 * naming the surface the post shows on.
 */
internal class CaptionText(
    val type: String,
    val props: String,
    val builders: List<CaptionTextBuilder>,
    val surface: String,
) {
    /**
     * Right after each read, the surface and the caption go to CaptionHashtags.caption and its answer
     * takes the caption's place, before Instagram wraps it for the reading direction, puts it after
     * the name, cuts it and makes its tags, mentions and links tappable. One low local nothing reads
     * after carries the surface. The reads are found again here, so a hook another part of the patch
     * put in the same builder first doesn't move them.
     */
    fun write(context: BytecodePatchContext) {
        for (builder in builders) {
            val method = context.mutableClassDefBy(type).methods.single {
                it.name == builder.name && it.returnType == builder.returnType &&
                    it.parameterTypes.map(CharSequence::toString) == builder.parameters
            }
            val reads = method.captionReads(type, props)
            if (reads.size != builder.reads.size) {
                refuseText("$type->${builder.name} read the caption ${builder.reads.size} times when found, ${reads.size} now")
            }
            for (read in reads.sortedByDescending { it.read }) {
                val at = read.read + 1
                val holder = method.freeLocalsAt(HASHTAGS_PATCH, at, 1, except = listOf(read.text, read.props)).first()
                method.addInstructions(
                    at,
                    """
                        iget-object v$holder, v${read.props}, $surface
                        invoke-static { v$holder, v${read.text} }, $CAPTION_WITHOUT_HASHTAGS
                        move-result-object v${read.text}
                    """,
                )
            }
        }
    }
}

/**
 * Finds where the caption builder [trim] found reads the caption's text. On 457's 386314341 the
 * builder, LX/02oM->A03, and the open caption's builder LX/02oM->A0F each read the caption out of the
 * comment the props hold (its "text" field, or the translation when the post shows one), wrap it for
 * the reading direction and hand it, as a SpannableStringBuilder, to the private LX/02oM->A01, which
 * puts what the props' own String field holds after it and makes it tappable. That String field is
 * empty on the feeds and Reels, so the hook goes on the reads: every method of the builder's class
 * calling that A01 gets one on its one read of the text field, and one on its read of the translation
 * when it has one. Anything else is an update this patch hasn't seen, and it stops.
 */
internal fun BytecodePatchContext.findCaptionText(trim: CaptionTrim): CaptionText {
    val props = trim.parameters.getOrNull(1) ?: refuseText("the caption builder ${trim.type}->${trim.name} takes no props")
    val owner = classDefByOrNull(trim.type) ?: refuseText("${trim.type} isn't in the app")
    val builder = owner.methods.singleOrNull {
        it.name == trim.name && it.returnType == trim.returnType && it.parameterTypes.map(CharSequence::toString) == trim.parameters
    } ?: refuseText("${trim.type} has no ${trim.name}")
    val calls = builder.textCode().mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        .filter { it.definingClass == trim.type && it.isTextBuilder(props) }
        .distinctBy { it.toString() }
    val call = calls.singleOrNull()
        ?: refuseText("expected ${trim.type}->${trim.name} to call one builder putting the caption after the name, found ${calls.size}")
    val target = owner.methods.singleOrNull {
        it.name == call.name && it.returnType == call.returnType &&
            it.parameterTypes.map(CharSequence::toString) == call.parameterTypes.map(CharSequence::toString)
    } ?: refuseText("${trim.type} doesn't hold $call")
    if (AccessFlags.STATIC.isSet(target.accessFlags)) refuseText("$call is static, where Instagram's is an instance method")
    val putting = owner.methods.filter { method ->
        method.textCode().any { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.toString() == call.toString() }
    }
    val builders = putting.map { method ->
        val where = "${method.definingClass}->${method.name}"
        val reads = method.captionReads(trim.type, props)
        val own = reads.count { !it.translated }
        if (own != 1) refuseText("$where reads the caption's text field $own times, not once")
        if (reads.count { it.translated } > 1) refuseText("$where reads ${reads.count { it.translated }} translations, not one")
        CaptionTextBuilder(method.name, method.parameterTypes.map(CharSequence::toString), method.returnType, reads)
    }
    return CaptionText(trim.type, props, builders, trim.surface)
}

/**
 * The caption's reads in a builder of [owner], in order: the comment's text field (a call with the
 * field's number, answering a String), and the translation (a call of [owner]'s taking and answering
 * a String whose answer isn't then just tested for being empty). Each with the props the comment came
 * out of, from the call taking them a few instructions before and still in that register.
 */
private fun Method.captionReads(owner: String, props: String): List<CaptionTextRead> {
    val code = textCode()
    val where = "$definingClass->$name"
    val reads = mutableListOf<CaptionTextRead>()
    for (at in code.indices) {
        val translated = when {
            code[at].isTextFieldNumber() && code.getOrNull(at + 1).readsTextBy((code[at] as OneRegisterInstruction).registerA) -> false
            code[at].isTranslation(owner) && !code.lengthTestedAfter(at + 1) -> true
            else -> continue
        }
        val result = if (translated) at + 1 else at + 2
        val move = code.getOrNull(result)
        if (move?.opcode != Opcode.MOVE_RESULT_OBJECT) continue
        val text = (move as OneRegisterInstruction).registerA
        val from = (at - 1 downTo maxOf(0, at - PROPS_REACH)).firstOrNull { code[it].takesOnly(props) }
            ?: refuseText("$where reads the caption at $at with no call taking $props right before")
        val register = (code[from] as FiveRegisterInstruction).registerC
        if ((from + 1..result).any { code[it].writesText(register) }) refuseText("$where writes over the props before its caption read at $at")
        if (register > 15 || text > 15) refuseText("$where reads the caption at $at into v$text with the props in v$register, past v15")
        reads += CaptionTextRead(result, text, register, translated)
    }
    return reads
}

private fun Instruction.isTextFieldNumber(): Boolean =
    opcode.setsRegister() && (this as? NarrowLiteralInstruction)?.narrowLiteral == CAPTION_TEXT_FIELD

/** A call on a tree model answering the String under the number in v[number]. */
private fun Instruction?.readsTextBy(number: Int): Boolean {
    if (this == null || (opcode != Opcode.INVOKE_INTERFACE && opcode != Opcode.INVOKE_VIRTUAL)) return false
    val method = (this as ReferenceInstruction).reference as? MethodReference ?: return false
    val call = this as FiveRegisterInstruction
    return method.returnType == TEXT_STRING && method.parameterTypes.map(CharSequence::toString) == listOf("I") &&
        call.registerCount == 2 && call.registerD == number
}

/** A call of [owner]'s own taking a String and answering one, the way it looks a translation up. */
private fun Instruction.isTranslation(owner: String): Boolean {
    if (opcode != Opcode.INVOKE_VIRTUAL) return false
    val method = (this as ReferenceInstruction).reference as? MethodReference ?: return false
    return method.definingClass == owner && method.returnType == TEXT_STRING &&
        method.parameterTypes.map(CharSequence::toString) == listOf(TEXT_STRING)
}

/** Whether the answer the move-result at [at] takes is then only tested: null, then its length. */
private fun List<Instruction>.lengthTestedAfter(at: Int): Boolean {
    val move = getOrNull(at) ?: return false
    if (move.opcode != Opcode.MOVE_RESULT_OBJECT) return false
    val text = (move as OneRegisterInstruction).registerA
    val test = getOrNull(at + 1) ?: return false
    val length = getOrNull(at + 2) ?: return false
    return test.opcode == Opcode.IF_EQZ && (test as OneRegisterInstruction).registerA == text &&
        (length as? ReferenceInstruction)?.reference?.toString() == TEXT_LENGTH &&
        (length as FiveRegisterInstruction).registerC == text
}

/** A call taking only [props], such as the one handing over the comment they hold. */
private fun Instruction.takesOnly(props: String): Boolean {
    val method = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    if (opcode != Opcode.INVOKE_STATIC) return false
    return method.parameterTypes.map(CharSequence::toString) == listOf(props) && (this as FiveRegisterInstruction).registerCount == 1
}

private fun Instruction.writesText(register: Int): Boolean =
    opcode.setsRegister() && (this as? OneRegisterInstruction)?.registerA == register

/** An (Context, SpannableStringBuilder, ..., props, ...) SpannableStringBuilder method: the caption goes in, what follows it is put after. */
private fun MethodReference.isTextBuilder(props: String): Boolean {
    val parameters = parameterTypes.map(CharSequence::toString)
    return returnType == TEXT_SPANNABLE && parameters.size >= 3 && parameters[0] == TEXT_CONTEXT &&
        parameters[1] == TEXT_SPANNABLE && props in parameters
}

private fun Method.textCode(): List<Instruction> = readOnly().implementation?.instructions?.toList() ?: emptyList()

private fun refuseText(detail: String): Nothing = throw PatchException("$HASHTAGS_PATCH: $detail")
