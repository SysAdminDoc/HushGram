/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Accent color"

/** What Bloks logs when a themed color it got from Instagram's server doesn't parse. Only the resolver's own class loads it. */
internal const val BLOKS_COLOR_FAILURE = "Error parsing themed color"

/** The keys a Bloks themed color keeps its hex color for a dark screen and for a light one under, '#' and '$'. */
internal const val BLOKS_DARK_KEY = 0x23
internal const val BLOKS_LIGHT_KEY = 0x24

/** What a themed color's parse takes: the hex color and the color to fall back to, or from 458 the hex color alone. */
internal val BLOKS_PARSE_SHAPES = listOf(listOf("Ljava/lang/String;", "I"), listOf("Ljava/lang/String;"))

/** The extension's answers to a Bloks themed color's light and dark colors (#8). */
internal const val SWAP_BLOKS_LIGHT = "$ACCENT_THEME->bloksLight(I)I"
internal const val SWAP_BLOKS_DARK = "$ACCENT_THEME->bloksDark(I)I"

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

/** One of a themed color's two parses: the return of the parsed color, the register it's in and the hook it goes through. */
internal class BloksParse(val returnAt: Int, val register: Int, val hook: String)

/** Bloks' themed color resolver and its two parses. */
internal class BloksThemedColor(val method: MutableMethod, val parses: List<BloksParse>)

/**
 * Bloks' themed color resolver, the static (style, theme, int)I every Bloks screen reads a color
 * through, the profile's dashboard card among them. Instagram's server sends each color as a pair of
 * hex colors, one under '$' for a light screen and one under '#' for a dark one, and the resolver
 * parses the one the screen's theme asks for and returns it, or its default when the parse throws,
 * logging [BLOKS_COLOR_FAILURE]. No theme style or color table reaches those colors, so the profile
 * dashboard card kept Instagram's gray text and blue (#8). Answers null with a warning when there
 * isn't exactly one such method or something jumps onto one of its returns, and refuses without the
 * extension's hooks.
 */
internal fun BytecodePatchContext.findBloksThemedColor(): BloksThemedColor? {
    val found = classesLoadingString(BLOKS_COLOR_FAILURE).flatMap { type ->
        type.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "I" &&
                method.parameterTypes.size == 3 && method.parameterTypes.last().toString() == "I" &&
                loadsString(method, BLOKS_COLOR_FAILURE)
        }.mapNotNull { method -> method.bloksParses()?.let { method to it } }
    }
    val (resolver, parses) = found.singleOrNull() ?: run {
        patchLog.warning("$PATCH: expected one Bloks themed color resolver beside \"$BLOKS_COLOR_FAILURE\", found ${found.size}, so Bloks screens keep their own colors")
        return null
    }
    for (hook in listOf(SWAP_BLOKS_LIGHT, SWAP_BLOKS_DARK)) {
        if (classDefByOrNull(ACCENT_THEME)?.methods?.any {
                "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == hook &&
                    AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
            } != true
        ) {
            refuse("the extension has no public static $hook")
        }
    }
    val jumped = resolver.jumpTargets()
    if (parses.any { it.returnAt in jumped }) {
        patchLog.warning("$PATCH: something jumps onto a return of ${resolver.definingClass}->${resolver.name}, so Bloks screens keep their own colors")
        return null
    }
    val types = resolver.parameterTypes.map(Any::toString)
    val method = mutableClassDefBy(resolver.definingClass).methods.single {
        it.name == resolver.name && it.returnType == "I" && it.parameterTypes.map(Any::toString) == types
    }
    return BloksThemedColor(method, parses)
}

/**
 * The two parses of a themed color in this method: each a static (String, int)I call, its move-result
 * and a return of that register right after, told apart by the key loaded last before the call in the
 * same branch, [BLOKS_DARK_KEY] or [BLOKS_LIGHT_KEY]. Null unless there's one of each and nothing else.
 * 458 checks the hex color for null and empty in the resolver itself and returns its default there, so
 * its parse is a static (String)I that takes no default.
 */
private fun Method.bloksParses(): List<BloksParse>? {
    val code = readOnly().implementation?.instructions?.toList() ?: return null
    val parses = code.indices.mapNotNull { at ->
        val call = (code[at] as? ReferenceInstruction)?.reference as? MethodReference
        if (code[at].opcode != Opcode.INVOKE_STATIC || call == null || call.returnType != "I" ||
            call.parameterTypes.map(Any::toString) !in BLOKS_PARSE_SHAPES
        ) {
            return@mapNotNull null
        }
        val result = code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT } as? OneRegisterInstruction
        val returned = code.getOrNull(at + 2)?.takeIf { it.opcode == Opcode.RETURN } as? OneRegisterInstruction
        if (result == null || returned == null || returned.registerA != result.registerA) return@mapNotNull null
        val branchStart = code.subList(0, at).indexOfLast { it.opcode == Opcode.RETURN } + 1
        val key = code.subList(branchStart, at).lastOrNull { it is NarrowLiteralInstruction } as? NarrowLiteralInstruction
        val hook = when (key?.narrowLiteral) {
            BLOKS_DARK_KEY -> SWAP_BLOKS_DARK
            BLOKS_LIGHT_KEY -> SWAP_BLOKS_LIGHT
            else -> return@mapNotNull null
        }
        BloksParse(at + 2, result.registerA, hook)
    }
    return parses.takeIf { it.size == 2 && it.map(BloksParse::hook).toSet().size == 2 }
}

/**
 * Hands each color a Bloks themed color parses to AccentTheme.bloksLight or bloksDark, by the key it
 * was parsed from, right before the resolver returns it, and returns the answer instead (#8). The
 * failure path, which returns the default color, stays as it is. Leaves the colors as they are when
 * there's no such resolver.
 */
internal fun BytecodePatchContext.swapBloksColors() {
    val resolver = findBloksThemedColor() ?: return
    for (parse in resolver.parses.sortedByDescending { it.returnAt }) {
        resolver.method.addInstructions(
            parse.returnAt,
            """
                invoke-static/range { v${parse.register} .. v${parse.register} }, ${parse.hook}
                move-result v${parse.register}
            """,
        )
    }
}
