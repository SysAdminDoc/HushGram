/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.classesTouching
import app.morphe.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Accent color"

internal const val SWAP_COMPOSE = "$ACCENT_COLOR->composeColor(J)J"

/** The blues a palette has to store for the patch to know it found 451's: the dark link and Prism's indigo fill (#8). */
internal val NEEDED_PALETTE_BLUES = listOf(0x85a1ff, 0x4a5df9)

internal const val SWAP_SURFACE = "$ACCENT_THEME->composeSurface(J)J"

/**
 * The fields holding the grays a dark Compose screen paints itself with (#577), then the white page and
 * the search fields' gray a light one does (#639), by palette. The dark screens' text is in neither.
 */
internal val PALETTE_SURFACES = mapOf(
    "Lcom/instagram/compose/core/theme/BasePrismColors;" to
        listOf("BLACK", "GRAY_8", "GRAY_9", "GRAY_10", "GRAY_1100", "WHITE", "GRAY_1"),
    "Lcom/instagram/compose/core/theme/BasePrismColorsV2;" to
        listOf("GRAY_1300", "GRAY_1400", "GRAY_1500", "GRAY_1600", "WHITE", "GRAY_0200", "GRAY_0300"),
)

private val WIDE_CONSTS = setOf(Opcode.CONST_WIDE, Opcode.CONST_WIDE_32, Opcode.CONST_WIDE_16)

private fun refuse(why: String): Nothing = throw PatchException("$PATCH: $why")

/** An accent blue a Compose palette's set-up stores: in [method], the `sput-wide` at [store] of the pair from [register]. */
internal class PaletteStore(val method: Method, val store: Int, val register: Int, val argb: Int)

/**
 * Every accent blue Instagram's Compose palettes store as they're set up. Compose screens such as
 * the Activity tab and a profile's bio take their colors from palettes written into the code, not
 * from the theme, so no theme read or style reaches them (#8). A palette's static initializer writes
 * each color to a static long: its ARGB as a `const-wide`, made a Compose color by shifting it up 32
 * bits (`shl-long/2addr` by a register last set to 32) or by a static (J)J, then `sput-wide` to a
 * field of its own class. The classes read are the ones the literal index names for one of the
 * blues at full alpha, and in each every blue stored counts, see-through ones too.
 *
 * 451 keeps them in BasePrismColors, BasePrismColorsV2 and a holder of the dark link alone. Refuses
 * unless [NEEDED_PALETTE_BLUES] are among them, or without the extension's hook.
 */
internal fun BytecodePatchContext.findPaletteStores(): List<PaletteStore> {
    val classes = ACCENT_BLUES.keys.flatMap { classesLoading(0xff000000L or it.toLong()) }.distinctBy { it.type }
    val stores = classes.flatMap { classDef -> classDef.methods.filter { it.name == "<clinit>" }.flatMap { it.paletteStores() } }
    for (needed in NEEDED_PALETTE_BLUES) {
        if (stores.none { it.argb and 0xffffff == needed }) refuse("no Compose palette stores #%06x".format(needed))
    }
    if (classDefByOrNull(ACCENT_COLOR)?.methods?.any {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == SWAP_COMPOSE &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    ) {
        refuse("the extension has no public static $SWAP_COMPOSE")
    }
    return stores
}

/**
 * Each blue [stores] names goes through AccentColor.composeColor right before it's stored, at the
 * store's own label, so the palette holds the picked color's shade from the start. Each palette is
 * read again as it stands now, in case another patch changed it after it was found.
 */
internal fun BytecodePatchContext.swapComposePalettes(stores: List<PaletteStore> = findPaletteStores()) {
    for (type in stores.map { it.method.definingClass }.distinct()) {
        val setUp = mutableClassDefBy(type).methods.single { it.name == "<clinit>" }
        val now = setUp.paletteStores()
        if (now.isEmpty()) refuse("$type's set-up no longer stores a blue")
        for (store in now.asReversed()) {
            setUp.addInstructionsAtControlFlowLabel(
                store.store,
                """
                    invoke-static/range { v${store.register} .. v${store.register + 1} }, $SWAP_COMPOSE
                    move-result-wide v${store.register}
                """,
            )
        }
    }
}

/** Refuses unless every palette holds its [PALETTE_SURFACES] and a set-up to repaint them in, and the extension has the hook. */
internal fun BytecodePatchContext.requirePaletteSurfaces() {
    for ((type, fields) in PALETTE_SURFACES) {
        val palette = classDefByOrNull(type) ?: refuse("$type is gone")
        val held = palette.fields.map { it.name }.toSet()
        fields.firstOrNull { it !in held }?.let { refuse("$type has no $it") }
        if (palette.methods.none { it.name == "<clinit>" }) refuse("$type has no set-up")
    }
    if (classDefByOrNull(ACCENT_THEME)?.methods?.any {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == SWAP_SURFACE &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    ) {
        refuse("the extension has no public static $SWAP_SURFACE")
    }
}

/**
 * Backgrounds in the accent color's and Classic colors' Compose half (#577, #639): the message list and
 * other Compose screens paint their rows from these palettes, so the theme styles never reach them. Each surface is read
 * back through AccentTheme.composeSurface and stored again as the set-up ends, after every store and
 * Pure black's rewrite. The registers are free there, right before the return.
 */
internal fun BytecodePatchContext.swapComposeSurfaces() {
    for ((type, fields) in PALETTE_SURFACES) {
        val setUp = mutableClassDefBy(type).methods.single { it.name == "<clinit>" }
        val returns = setUp.implementation!!.instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }
        if (returns.isEmpty()) refuse("$type's set-up has no return")
        val repaint = fields.joinToString("\n") {
            """
                sget-wide v0, $type->$it:J
                invoke-static/range { v0 .. v1 }, $SWAP_SURFACE
                move-result-wide v0
                sput-wide v0, $type->$it:J
            """
        }
        for (at in returns.asReversed()) setUp.addInstructionsAtControlFlowLabel(at, repaint)
    }
}

internal const val DARK_SCHEME_SURFACE = "$ACCENT_THEME->darkSchemeSurface(J)J"
internal const val LIGHT_SCHEME_SURFACE = "$ACCENT_THEME->lightSchemeSurface(J)J"

/** The [PALETTE_SURFACES] fields a light screen paints with. The others are the grays a dark one does. */
internal val LIGHT_PALETTE_SURFACES = setOf("WHITE", "GRAY_1", "GRAY_0200", "GRAY_0300")

/**
 * The fewest of the fills a screen of its kind paints with that a static initializer reads to be taken
 * for a color scheme's set-up. 457's dark scheme reads 50 dark grays and its light one 13 whites and
 * light grays. The next most of either is 3.
 */
private const val SCHEME_READS = 10

/**
 * A Compose color scheme's set-up, [method], for dark screens or light ones, and the indexes of its
 * `sget-wide`s of the fills a screen of that kind paints with: a palette's dark grays, or its white
 * and light grays.
 */
internal class ColorScheme(val method: Method, val dark: Boolean, val reads: List<Int>) {
    /** The extension method each of [reads] goes through. */
    val hook: String get() = if (dark) DARK_SCHEME_SURFACE else LIGHT_SCHEME_SURFACE
}

/**
 * The set-ups of Instagram's Compose color schemes (#683). Its screens' message list, search band and
 * headers take their fills from a scheme built once, in a static initializer, out of the palettes'
 * colors, with a flag picking BasePrismColorsV2's or BasePrismColors' for each slot. A dark scheme's
 * set-up is a static initializer reading at least [SCHEME_READS] of the palettes' dark grays and three
 * times as many of them as of the white and light grays. A light scheme's reads at least
 * [SCHEME_READS] of those, and about as many dark grays, its text. The classes read are the ones the
 * index names for reading a dark gray, which both read. Refuses without one of each, or without the
 * extension's hooks.
 */
internal fun BytecodePatchContext.findColorSchemes(): List<ColorScheme> {
    val classes = PALETTE_SURFACES.flatMap { (type, fields) ->
        fields.filter { it !in LIGHT_PALETTE_SURFACES }.flatMap { classesTouching(type, it) }
    }.distinctBy { it.type }
    val schemes = classes.flatMap { classDef -> classDef.methods.filter { it.name == "<clinit>" } }.mapNotNull { setUp ->
        val (dark, light) = setUp.surfaceReads()
        when {
            dark.size >= SCHEME_READS && dark.size >= light.size * 3 -> ColorScheme(setUp, true, dark)
            light.size >= SCHEME_READS -> ColorScheme(setUp, false, light)
            else -> null
        }
    }
    if (schemes.none { it.dark }) refuse("no dark Compose color scheme is built from the palettes' grays")
    if (schemes.none { !it.dark }) refuse("no light Compose color scheme is built from the palettes' whites")
    val declared = classDefByOrNull(ACCENT_THEME)?.methods
        ?.filter { AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags) }
        ?.map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        .orEmpty()
    for (hook in listOf(DARK_SCHEME_SURFACE, LIGHT_SCHEME_SURFACE)) {
        if (hook !in declared) refuse("the extension has no public static $hook")
    }
    return schemes
}

/**
 * Each fill [schemes] read for a screen of its kind goes through AccentTheme.darkSchemeSurface or
 * lightSchemeSurface right after the read, in the same register, so a dark scheme holds the accent's
 * dark shades even when it was built on a light screen and a light scheme its light ones after a dark
 * start (#683). The hook goes in after the read and not at the next instruction's label: the flag's
 * other branch reads its own color and jumps back onto that next instruction, past this hook, and is
 * hooked after its own read. Each set-up is read again as it stands now, in case another patch changed it.
 */
internal fun BytecodePatchContext.hookColorSchemes(schemes: List<ColorScheme> = findColorSchemes()) {
    for (scheme in schemes.distinctBy { it.method.definingClass }) {
        val type = scheme.method.definingClass
        val setUp = mutableClassDefBy(type).methods.single { it.name == "<clinit>" }
        val reads = setUp.surfaceReads().let { if (scheme.dark) it.first else it.second }
        if (reads.isEmpty()) refuse("$type's set-up no longer reads a ${if (scheme.dark) "dark gray" else "white"}")
        val code = setUp.implementation!!.instructions.toList()
        for (at in reads.asReversed()) {
            val register = (code[at] as OneRegisterInstruction).registerA
            setUp.addInstructions(
                at + 1,
                """
                    invoke-static/range { v$register .. v${register + 1} }, ${scheme.hook}
                    move-result-wide v$register
                """,
            )
        }
    }
}

/** The indexes of this method's `sget-wide`s of a palette's dark gray, then of its white and light grays. */
internal fun Method.surfaceReads(): Pair<List<Int>, List<Int>> {
    val dark = ArrayList<Int>()
    val light = ArrayList<Int>()
    for ((at, instruction) in implementation?.instructions?.withIndex() ?: emptyList()) {
        if (instruction.opcode != Opcode.SGET_WIDE) continue
        val field = (instruction as ReferenceInstruction).reference as FieldReference
        if (PALETTE_SURFACES[field.definingClass]?.contains(field.name) != true) continue
        if (field.name in LIGHT_PALETTE_SURFACES) light += at else dark += at
    }
    return dark to light
}

/** The accent blues this method stores into its own class's static longs as Compose colors, in order. */
internal fun Method.paletteStores(): List<PaletteStore> {
    val code = implementation?.instructions?.toList().orEmpty()
    val stores = ArrayList<PaletteStore>()
    for ((at, instruction) in code.withIndex()) {
        if (instruction.opcode !in WIDE_CONSTS) continue
        val value = (instruction as WideLiteralInstruction).wideLiteral
        if (value ushr 32 != 0L) continue
        val argb = value.toInt()
        if (argb ushr 24 == 0 || ACCENT_BLUES[argb and 0xffffff] == null) continue
        val register = (instruction as OneRegisterInstruction).registerA
        val next = code.getOrNull(at + 1) ?: continue
        val store = when {
            next.opcode == Opcode.SHL_LONG_2ADDR && (next as TwoRegisterInstruction).registerA == register &&
                next.registerB != register && next.registerB != register + 1 &&
                code.lastWriteBefore(at, next.registerB)?.let { it is NarrowLiteralInstruction && it.narrowLiteral == 32 } == true -> at + 2
            next.convertsPair(register) && code.getOrNull(at + 2)?.let {
                it.opcode == Opcode.MOVE_RESULT_WIDE && (it as OneRegisterInstruction).registerA == register
            } == true -> at + 3
            else -> continue
        }
        val put = code.getOrNull(store) ?: continue
        if (put.opcode != Opcode.SPUT_WIDE || (put as OneRegisterInstruction).registerA != register) continue
        val field = (put as ReferenceInstruction).reference as FieldReference
        if (field.definingClass != definingClass || field.type != "J") continue
        stores += PaletteStore(this, store, register, argb)
    }
    return stores
}

/** Whether this is `invoke-static {vN, vN+1}` of a static (J)J, the pair being [register]'s. */
private fun Instruction.convertsPair(register: Int): Boolean {
    if (opcode != Opcode.INVOKE_STATIC) return false
    val called = (this as ReferenceInstruction).reference as MethodReference
    if (called.parameterTypes.map(Any::toString) != listOf("J") || called.returnType != "J") return false
    val passed = this as FiveRegisterInstruction
    return passed.registerCount == 2 && passed.registerC == register && passed.registerD == register + 1
}

/** The last instruction before [at] writing [register], as one register or half of a pair, or null for none. */
private fun List<Instruction>.lastWriteBefore(at: Int, register: Int): Instruction? =
    subList(0, at).lastOrNull { instruction ->
        val written = (instruction as? OneRegisterInstruction)?.registerA
        instruction.opcode.setsRegister() && written != null &&
            (written == register || instruction.opcode.setsWideRegister() && written + 1 == register)
    }
