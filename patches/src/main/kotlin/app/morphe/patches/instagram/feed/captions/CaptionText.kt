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
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val HASHTAGS_PATCH = "Expand captions: the caption's text"

internal const val CAPTION_HASHTAGS = "$EXTENSION_PACKAGE/feed/CaptionHashtags;"
internal const val CAPTION_WITHOUT_HASHTAGS = "$CAPTION_HASHTAGS->caption(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/String;"

private const val TEXT_STRING = "Ljava/lang/String;"
private const val TEXT_LENGTH = "Ljava/lang/String;->length()I"
private const val TEXT_SPANNABLE = "Landroid/text/SpannableStringBuilder;"
private const val TEXT_CONTEXT = "Landroid/content/Context;"

/**
 * Where a caption's own text goes into the text a post shows (#771): in [type]->[name], the read at
 * [read] of the caption the props hold, into v[text] from the props in v[props]. [surface] is the props'
 * field naming the surface the post shows on.
 */
internal class CaptionText(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val read: Int,
    val text: Int,
    val props: Int,
    val surface: String,
) {
    /**
     * Right after the read, the surface and the caption go to CaptionHashtags.caption and its answer
     * takes the caption's place, before Instagram checks it's empty, puts the name in front of it and
     * makes its tags, mentions and links tappable. One low local nothing reads after carries the surface.
     */
    fun write(context: BytecodePatchContext) {
        val method = context.mutableClassDefBy(type).methods.single {
            it.name == name && it.returnType == returnType && it.parameterTypes.map(CharSequence::toString) == parameters
        }
        val at = read + 1
        val holder = method.freeLocalsAt(HASHTAGS_PATCH, at, 1, except = listOf(text, props)).first()
        method.addInstructions(
            at,
            """
                iget-object v$holder, v$props, $surface
                invoke-static { v$holder, v$text }, $CAPTION_WITHOUT_HASHTAGS
                move-result-object v$text
            """,
        )
    }
}

/**
 * Finds where the caption builder [trim] found reads the caption's text. On 457's 386314341 the
 * builder, LX/02oM->A03, has the private LX/02oM->A01 (Context, the name as a SpannableStringBuilder,
 * props, SearchContext, String) put the caption after the name, and the open caption's builder
 * (A0F) calls the same A01, so every caption Instagram shows goes through it. A01 reads the props'
 * caption, their one String field it reads, and tests its length right away: the hook goes between.
 * Anything else is an update this patch hasn't seen, and it stops.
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
    val method = owner.methods.singleOrNull {
        it.name == call.name && it.returnType == call.returnType &&
            it.parameterTypes.map(CharSequence::toString) == call.parameterTypes.map(CharSequence::toString)
    } ?: refuseText("${trim.type} doesn't hold $call")
    if (AccessFlags.STATIC.isSet(method.accessFlags)) refuseText("$call is static, where Instagram's is an instance method")
    val where = "${method.definingClass}->${method.name}"
    val code = method.textCode()
    val reads = code.indices.filter { code[it].readsTextOf(props) }
    val read = reads.singleOrNull() ?: refuseText("$where reads ${reads.size} text fields of $props, not one")
    val get = code[read] as TwoRegisterInstruction
    if (get.registerA == get.registerB) refuseText("$where reads the caption over its props, which the hook still needs")
    val next = code.getOrNull(read + 1)
    val tested = next?.opcode == Opcode.INVOKE_VIRTUAL && (next as ReferenceInstruction).reference.toString() == TEXT_LENGTH &&
        (next as FiveRegisterInstruction).registerC == get.registerA
    if (!tested) refuseText("$where doesn't test the caption's length right after reading it")
    if (read + 1 in method.jumpTargets()) refuseText("$where jumps onto the caption's length test, past where the hook would go")
    return CaptionText(trim.type, method.name, method.parameterTypes.map(CharSequence::toString), method.returnType,
        read, get.registerA, get.registerB, trim.surface)
}

/** An (Context, SpannableStringBuilder, ..., props, ...) SpannableStringBuilder method: the name goes in, the caption is put after it. */
private fun MethodReference.isTextBuilder(props: String): Boolean {
    val parameters = parameterTypes.map(CharSequence::toString)
    return returnType == TEXT_SPANNABLE && parameters.size >= 3 && parameters[0] == TEXT_CONTEXT &&
        parameters[1] == TEXT_SPANNABLE && props in parameters
}

private fun Instruction.readsTextOf(props: String): Boolean {
    if (opcode != Opcode.IGET_OBJECT) return false
    val field = (this as ReferenceInstruction).reference as? FieldReference ?: return false
    return field.definingClass == props && field.type == TEXT_STRING
}

private fun Method.textCode(): List<Instruction> = readOnly().implementation?.instructions?.toList() ?: emptyList()

private fun refuseText(detail: String): Nothing = throw PatchException("$HASHTAGS_PATCH: $detail")
