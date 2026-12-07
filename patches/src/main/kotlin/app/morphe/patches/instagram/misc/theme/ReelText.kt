/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Accent color"

/** The tag the render of a reel author's name gives its text. */
internal const val REEL_NAME_TEXT = "clips_author_info_username_component"

/** The tag the builder of a reel's caption gives its text. */
internal const val REEL_CAPTION_TEXT = "clips_user_caption_text_component"

/** The extension's answer to the color a reel's name or caption is written in (#1005). */
internal const val REEL_TEXT_COLOR = "$ACCENT_THEME->reelText(I)I"

private const val TYPEFACE = "Landroid/graphics/Typeface;"
private const val CHARS = "Ljava/lang/CharSequence;"
private const val CONTEXT = "Landroid/content/Context;"

/** Where a reel's name or caption takes its text color: right before [at] in [method], the color in v[register]. */
internal class ReelTextSite(val method: Method, val at: Int, val register: Int)

/**
 * Finds every place a reel's name and caption take their text color. Each is built in the methods
 * loading its tag ([REEL_NAME_TEXT], [REEL_CAPTION_TEXT]) that build text: a static call taking a
 * typeface first and the text, whose first int is the color the theme resolved for the text (`LX/02Di;->A00`
 * on 386314341). The caption has two such methods on every 457 build, one calling `A00` and one calling
 * `A0A`, and either tag may come from a string pool; the `A00` one has a second look, behind a server test,
 * that writes that color into a text style instead: the int field set from the color a theme attribute
 * resolves to, two calls back. A tag with no such method, or a method with no such place, keeps
 * Instagram's color with a warning. Refuses when the extension lacks the hook.
 */
internal fun BytecodePatchContext.findReelTextColors(): List<ReelTextSite> {
    val hook = classDefByOrNull(ACCENT_THEME)?.methods?.any {
        "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == REEL_TEXT_COLOR &&
            AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
    } == true
    if (!hook) throw PatchException("$PATCH: the extension has no public static $REEL_TEXT_COLOR")
    val sites = mutableListOf<ReelTextSite>()
    for ((tag, what) in listOf(REEL_NAME_TEXT to "a reel's name", REEL_CAPTION_TEXT to "a reel's caption")) {
        val builders = classesLoadingString(tag).flatMap { it.methods }.filter { method ->
            method.code().any { it.textColorArgument() != null } && loadsString(method, tag)
        }
        if (builders.isEmpty()) patchLog.warning("$PATCH: no method builds $what's text, so it keeps Instagram's color")
        for (builder in builders) {
            val code = builder.code()
            val found = code.indices.mapNotNull { at ->
                (code[at].textColorArgument() ?: styleColor(code, at))?.let { ReelTextSite(builder, at, it) }
            }
            val usable = found.filter { site ->
                (site.register <= 255).also { fits ->
                    if (!fits) patchLog.warning("$PATCH: ${builder.definingClass}->${builder.name} keeps $what's color in v${site.register}")
                }
            }
            if (usable.isEmpty()) patchLog.warning("$PATCH: ${builder.definingClass}->${builder.name} sets no color for $what, so it keeps Instagram's")
            sites += usable
        }
    }
    return sites
}

/**
 * For a static call building text, taking a typeface first, the text and at least one int, the
 * register its first int (the text color) is passed in; null for any other instruction.
 */
private fun Instruction.textColorArgument(): Int? {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return null
    val called = (this as ReferenceInstruction).reference as? MethodReference ?: return null
    val types = called.parameterTypes.map(Any::toString)
    if (types.firstOrNull() != TYPEFACE || CHARS !in types || !called.returnType.startsWith("L")) return null
    val color = types.indexOf("I").takeIf { it >= 0 } ?: return null
    val offset = types.take(color).sumOf { if (it == "J" || it == "D") 2L else 1L }.toInt()
    return when (this) {
        is RegisterRangeInstruction -> startRegister + offset
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).getOrNull(offset)
        else -> null
    }
}

/**
 * For an int field write at [at] whose value is the color a static `(scope, int)int` resolves from
 * what a static `(Context, int)int` answered for a theme attribute, the instructions right before it,
 * the register the color is in; null otherwise.
 */
private fun styleColor(code: List<Instruction>, at: Int): Int? {
    if (at < 4 || code[at].opcode != Opcode.IPUT) return null
    val color = (code[at] as TwoRegisterInstruction).registerA
    val taken = code[at - 1].takeIf { it.opcode == Opcode.MOVE_RESULT } as? OneRegisterInstruction ?: return null
    if (taken.registerA != color) return null
    val resolve = code[at - 2] as? FiveRegisterInstruction ?: return null
    val resolved = staticCall(code[at - 2]) ?: return null
    if (resolved.returnType != "I" || resolved.parameterTypes.size != 2 || resolved.parameterTypes[1].toString() != "I") return null
    val attribute = code[at - 3].takeIf { it.opcode == Opcode.MOVE_RESULT } as? OneRegisterInstruction ?: return null
    if (resolve.registerCount != 2 || resolve.registerD != attribute.registerA) return null
    val read = staticCall(code[at - 4]) ?: return null
    if (read.returnType != "I" || read.parameterTypes.map(Any::toString) != listOf(CONTEXT, "I")) return null
    return color
}

private fun staticCall(instruction: Instruction): MethodReference? =
    if (instruction.opcode == Opcode.INVOKE_STATIC) (instruction as ReferenceInstruction).reference as? MethodReference else null

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

/**
 * Hands each color a reel's name and caption take to the extension, right before the text or its
 * style takes it and at that instruction's own label, which answers the picked color with Reel names
 * and captions in the accent color on (#1005). Leaves the text as it is where [findReelTextColors]
 * finds nothing.
 */
internal fun BytecodePatchContext.tintReelText() {
    for ((found, sites) in findReelTextColors().groupBy { it.method }) {
        val method = mutableClassDefBy(found.definingClass).methods.single {
            it.name == found.name && it.returnType == found.returnType &&
                it.parameterTypes.map(Any::toString) == found.parameterTypes.map(Any::toString)
        }
        for (site in sites.sortedByDescending { it.at }) {
            method.addInstructionsAtControlFlowLabel(
                site.at,
                """
                    invoke-static/range { v${site.register} .. v${site.register} }, $REEL_TEXT_COLOR
                    move-result v${site.register}
                """,
            )
        }
    }
}
