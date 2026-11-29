/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderInstruction
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Backgrounds in the accent color and Classic colors (#577, #639): the Compose palettes' dark grays and
 * light fills are repainted as their set-up ends.
 */
class ComposeSurfacesTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(ACCENT_THEME).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$SWAP_SURFACE is not in the extension: $declared", SWAP_SURFACE in declared)
        assertTrue("$DARK_SCHEME_SURFACE is not in the extension: $declared", DARK_SCHEME_SURFACE in declared)
        assertTrue("$LIGHT_SCHEME_SURFACE is not in the extension: $declared", LIGHT_SCHEME_SURFACE in declared)
    }

    /**
     * A dark scheme's set-up and a light one's as 457 has them (#683): the flag picks each slot's
     * color, the other branch reading BasePrismColors' and jumping back onto the instruction after the
     * main read. Every read of the fills a screen of the scheme's kind paints with is hooked right after
     * itself, the light scheme's dark text grays aren't, the jumps back still land after the hook, and a
     * set-up reading only a few is left alone.
     */
    @Test
    fun eachSchemeReadIsHookedAndTheJumpsBackSkipTheHook() {
        val hook = ImmutableClassDef.of(ExtensionDex.classDef(ACCENT_THEME))
        val context = PatchContexts.of(palettes() + listOf(scheme(DARK_SCHEME, 10, 0), scheme(LIGHT_SCHEME, 10, 10), scheme(FEW, 4, 4), hook))
        val found = context.findColorSchemes().associateBy { it.method.definingClass }
        assertEquals(mapOf(DARK_SCHEME to true, LIGHT_SCHEME to false), found.mapValues { it.value.dark })
        for (scheme in found.values) assertEquals("${scheme.method.definingClass}: both branches' reads", 20, scheme.reads.size)
        val before = found.mapValues { branchTargets(it.value.method.code()) }
        context.hookColorSchemes(found.values.toList())
        for ((type, dark) in listOf(DARK_SCHEME to true, LIGHT_SCHEME to false)) {
            val code = context.mutableClassDefBy(type).methods.single { it.name == "<clinit>" }.code()
            assertHookedAfterEveryRead(type, code, 20, dark)
            assertEquals("$type: every branch keeps its target", before.getValue(type), branchTargets(code, unhooked(code)))
            for (jump in code.filter { it.opcode == Opcode.GOTO || it.opcode == Opcode.GOTO_16 }) {
                val target = code[(jump as BuilderOffsetInstruction).target.location.index]
                assertTrue("$type: a jump back lands past the hook: ${target.opcode}", target.opcode == Opcode.IF_EQZ || target.opcode == Opcode.SPUT_WIDE)
            }
        }
        assertTrue(FEW, context.mutableClassDefBy(FEW).methods.single().code().none { it.calls(DARK_SCHEME_SURFACE) || it.calls(LIGHT_SCHEME_SURFACE) })
    }

    @Test
    fun noSchemeOrNoHookRefuses() {
        val hook = ImmutableClassDef.of(ExtensionDex.classDef(ACCENT_THEME))
        for ((case, classes) in listOf(
            "no hook in the extension" to palettes() + scheme(DARK_SCHEME, 10, 0) + scheme(LIGHT_SCHEME, 10, 10),
            "only a light scheme" to palettes() + scheme(LIGHT_SCHEME, 10, 10) + hook,
            "only a dark scheme" to palettes() + scheme(DARK_SCHEME, 10, 0) + hook,
            "too few reads" to palettes() + scheme(FEW, 4, 4) + hook,
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes).findColorSchemes() }
            assertTrue("$case: ${failure.message}", failure.message!!.startsWith("Accent color"))
        }
    }

    /**
     * Every build has one dark scheme and one light one, the ones 457 builds its screens' colors in, and
     * each of their reads of the fills a screen of that kind paints with is hooked with every branch
     * keeping its target.
     */
    @Test
    fun everyBuildHooksBothSchemes() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val builds = (versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } } +
            Fixtures.otherBuilds()).associateBy { file ->
            (if (file.extension == "apks") file.nameWithoutExtension else file.parentFile.name).substringAfterLast('-')
        }.toSortedMap()
        assertEquals("every build of Instagram ${Fixtures.VERSION} has a fixture", Fixtures.BUILDS, builds.size)
        val dark = PALETTE_SURFACES.flatMap { (type, fields) -> fields.filter { it !in LIGHT_PALETTE_SURFACES }.map { "$type->$it" } }.toSet()
        val light = PALETTE_SURFACES.flatMap { (type, fields) -> fields.filter { it in LIGHT_PALETTE_SURFACES }.map { "$type->$it" } }.toSet()
        for ((code, bundle) in builds) {
            val readers = FixtureDex.methodsWhere(bundle, { true }) { method ->
                method.name == "<clinit>" && method.code().any { it.opcode == Opcode.SGET_WIDE && it.fieldKey() in dark }
            }
            fun Method.readsOf(of: Set<String>) = code().count { it.opcode == Opcode.SGET_WIDE && it.fieldKey() in of }
            val mostDark = readers.maxBy { it.readsOf(dark) }
            val mostLight = readers.maxBy { it.readsOf(light) }
            val classes = FixtureDex.classes(bundle, readers.map { it.definingClass }.toSet() + PALETTE_SURFACES.keys).values
                .map { ImmutableClassDef.of(it) }
            val context = PatchContexts.of(classes + ImmutableClassDef.of(ExtensionDex.classDef(ACCENT_THEME)))
            val found = context.findColorSchemes()
            assertEquals(
                "$code: the set-ups reading the most dark grays and the most whites",
                mapOf(mostDark.definingClass to true, mostLight.definingClass to false),
                found.associate { it.method.definingClass to it.dark },
            )
            val reads = mapOf(mostDark to mostDark.readsOf(dark), mostLight to mostLight.readsOf(light))
            assertTrue("$code: ${reads.getValue(mostDark)} dark reads", reads.getValue(mostDark) >= 40)
            assertTrue("$code: ${reads.getValue(mostLight)} light reads", reads.getValue(mostLight) >= 10)
            val before = found.associate { it.method.definingClass to branchTargets(it.method.code()) }
            context.hookColorSchemes(found)
            for ((setUp, count) in reads) {
                val type = setUp.definingClass
                val hooked = context.mutableClassDefBy(type).methods.single { it.name == "<clinit>" }.code()
                assertHookedAfterEveryRead("$code $type", hooked, count, setUp == mostDark)
                assertEquals("$code $type: every branch keeps its target", before.getValue(type), branchTargets(hooked, unhooked(hooked)))
            }
        }
    }

    /**
     * Each of [code]'s [reads] reads of the fills a [dark] screen or a light one paints with is followed by
     * that kind's hook on the read's pair, and the other kind's hook isn't there.
     */
    private fun assertHookedAfterEveryRead(what: String, code: List<Instruction>, reads: Int, dark: Boolean) {
        val hook = if (dark) DARK_SCHEME_SURFACE else LIGHT_SCHEME_SURFACE
        var seen = 0
        for ((at, instruction) in code.withIndex()) {
            if (instruction.opcode != Opcode.SGET_WIDE) continue
            val field = (instruction as ReferenceInstruction).reference as FieldReference
            if (PALETTE_SURFACES[field.definingClass]?.contains(field.name) != true || (field.name in LIGHT_PALETTE_SURFACES) == dark) continue
            val register = (instruction as OneRegisterInstruction).registerA
            val call = code[at + 1]
            assertTrue("$what @$at: the hook follows the read", call.calls(hook))
            assertEquals("$what @$at: the read's pair", register, (call as RegisterRangeInstruction).startRegister)
            assertEquals("$what @$at: two registers", 2, call.registerCount)
            assertEquals("$what @$at: result", Opcode.MOVE_RESULT_WIDE, code[at + 2].opcode)
            assertEquals("$what @$at: into the read's register", register, (code[at + 2] as OneRegisterInstruction).registerA)
            seen++
        }
        assertEquals("$what: every read", reads, seen)
        assertEquals("$what: one hook per read", reads, code.count { it.calls(hook) })
        assertEquals("$what: none of the other kind's", 0, code.count { it.calls(DARK_SCHEME_SURFACE) || it.calls(LIGHT_SCHEME_SURFACE) } - reads)
    }

    /** For each instruction of [code] the patch didn't add, its index before the patch; null for the hooks' own. */
    private fun unhooked(code: List<Instruction>): List<Int?> {
        var original = 0
        val hooks = listOf(DARK_SCHEME_SURFACE, LIGHT_SCHEME_SURFACE)
        return code.mapIndexed { at, instruction ->
            val added = hooks.any { instruction.calls(it) || at > 0 && code[at - 1].calls(it) }
            if (added) null else original++
        }
    }

    /**
     * Each if's and goto's target, both as indexes before the patch ([original] maps [code]'s indexes
     * back, identity when null). A target the patch added maps to null and fails the comparison.
     */
    private fun branchTargets(code: List<Instruction>, original: List<Int?>? = null): Map<Int?, Int?> {
        val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        val byAddress = addresses.withIndex().associate { (at, address) -> address to at }
        val targets = HashMap<Int?, Int?>()
        for ((at, instruction) in code.withIndex()) {
            if (instruction !is OffsetInstruction || instruction.opcode.format.isPayloadFormat) continue
            if (instruction.opcode == Opcode.PACKED_SWITCH || instruction.opcode == Opcode.SPARSE_SWITCH || instruction.opcode == Opcode.FILL_ARRAY_DATA) continue
            val target = if (instruction is BuilderOffsetInstruction) instruction.target.location.index
            else byAddress.getValue(addresses[at] + instruction.codeOffset)
            targets[original?.get(at) ?: at] = if (original == null) target else original[target]
        }
        return targets
    }

    private fun Instruction.calls(method: String): Boolean =
        (opcode == Opcode.INVOKE_STATIC_RANGE || opcode == Opcode.INVOKE_STATIC) && (this as ReferenceInstruction).reference.toString() == method

    private fun Instruction.fieldKey(): String =
        ((this as ReferenceInstruction).reference as FieldReference).let { "${it.definingClass}->${it.name}" }

    private fun palettes(): List<ClassDef> = PALETTE_SURFACES.map { (type, fields) -> palette(type, fields) }

    /**
     * A set-up reading [dark] of the palettes' dark grays and then [light] of their whites and light
     * grays from BasePrismColorsV2, each with the flag's other branch reading BasePrismColors' and
     * jumping back.
     */
    private fun scheme(type: String, dark: Int, light: Int): ClassDef {
        val main = StringBuilder("sget-boolean v0, Lfixture/Flag;->A00:Z\n")
        val others = StringBuilder()
        for (slot in 0 until dark + light) {
            val lit = slot >= dark
            val v2 = PALETTE_SURFACES.getValue(V2).filter { (it in LIGHT_PALETTE_SURFACES) == lit }
            val v1 = PALETTE_SURFACES.getValue(V1).filter { (it in LIGHT_PALETTE_SURFACES) == lit }
            val register = 2 + slot * 2
            main.append("if-eqz v0, :old$slot\nsget-wide v$register, $V2->${v2[slot % v2.size]}:J\n:back$slot\n")
            others.append(":old$slot\nsget-wide v$register, $V1->${v1[slot % v1.size]}:J\ngoto :back$slot\n")
        }
        main.append("sput-wide v2, $type->A00:J\nreturn-void\n")
        val setUp = ImmutableMethod.of(
            MutableMethod(
                ImmutableMethod(
                    type, "<clinit>", emptyList(), "V", AccessFlags.STATIC.value or AccessFlags.CONSTRUCTOR.value, null, null,
                    ImmutableMethodImplementation(2 + (dark + light) * 2 + 2, emptyList(), null, null),
                ),
            ).apply { addInstructionsWithLabels(0, main.toString() + others) },
        )
        val held = listOf(ImmutableField(type, "A00", "J", AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, null))
        return ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, held, listOf(setUp))
    }

    /** A branch landing on the return still runs the repaint, and each field is read, swapped and stored back. */
    @Test
    fun aBranchToTheReturnStillRepaints() {
        val context = PatchContexts.of(PALETTE_SURFACES.map { (type, fields) -> palette(type, fields) })
        context.swapComposeSurfaces()
        for ((type, fields) in PALETTE_SURFACES) {
            val code = context.mutableClassDefBy(type).methods.single { it.name == "<clinit>" }.code()
            assertRepaintedLast(type, fields, code)
            val jump = code.first { it.opcode == Opcode.IF_EQZ } as BuilderOffsetInstruction
            val target = code.first { (it as BuilderInstruction).location === jump.target.location }
            assertEquals("$type: the branch lands on the first read", Opcode.SGET_WIDE, target.opcode)
            assertEquals("$type: the branch lands on the first field", fields.first(), target.fieldName())
        }
    }

    @Test
    fun aMissingFieldOrHookRefuses() {
        val whole = PALETTE_SURFACES.map { (type, fields) -> palette(type, fields) }
        val noField = PALETTE_SURFACES.map { (type, fields) -> palette(type, fields.drop(1)) }
        val hook = ImmutableClassDef.of(ExtensionDex.classDef(ACCENT_THEME))
        for ((case, classes) in listOf(
            "no hook in the extension" to whole,
            "a field gone" to noField + hook,
            "a palette gone" to whole.drop(1) + hook,
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes).requirePaletteSurfaces() }
            assertTrue("$case: ${failure.message}", failure.message!!.startsWith("Accent color"))
        }
        PatchContexts.of(whole + hook).requirePaletteSurfaces()
    }

    @Test
    fun everyDeclaredBundleEndsWithTheRepaint() {
        var checked = 0
        for (version in AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    @Test
    fun everyOtherBuildEndsWithTheRepaint() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: java.io.File, label: String) {
        val found = FixtureDex.classes(bundle, PALETTE_SURFACES.keys).values.map { ImmutableClassDef.of(it) }
        val shades = storedShades(found)
        for ((field, rgb) in LIGHT_FILLS) {
            assertEquals("$label $field holds the shade AccentTheme.lightStep maps", rgb, shades[field])
        }
        val hook = ImmutableClassDef.of(ExtensionDex.classDef(ACCENT_THEME))
        val context = PatchContexts.of(found + hook)
        context.requirePaletteSurfaces()
        context.swapComposeSurfaces()
        for ((type, fields) in PALETTE_SURFACES) {
            assertRepaintedLast("$label $type", fields, context.mutableClassDefBy(type).methods.single { it.name == "<clinit>" }.code())
        }
    }

    private fun assertRepaintedLast(what: String, fields: List<String>, code: List<Instruction>) {
        val real = code.filter { it.opcode != Opcode.NOP }
        val tail = real.takeLast(fields.size * 4 + 1)
        assertEquals("$what: ends in a return", Opcode.RETURN_VOID, tail.last().opcode)
        for ((step, field) in fields.withIndex()) {
            val at = step * 4
            assertEquals("$what: read", Opcode.SGET_WIDE, tail[at].opcode)
            assertEquals("$what: read field", field, tail[at].fieldName())
            assertEquals("$what: hook", Opcode.INVOKE_STATIC_RANGE, tail[at + 1].opcode)
            assertEquals("$what: hook name", SWAP_SURFACE, (tail[at + 1] as ReferenceInstruction).reference.toString())
            assertEquals("$what: result", Opcode.MOVE_RESULT_WIDE, tail[at + 2].opcode)
            assertEquals("$what: store", Opcode.SPUT_WIDE, tail[at + 3].opcode)
            assertEquals("$what: store field", field, tail[at + 3].fieldName())
        }
    }

    /**
     * The RGB each palette's set-up stores as a constant, by `type->FIELD`: the last `const-wide` into the
     * stored register, through the shift or the static (J)J that makes it a Compose color. A field
     * copied from another one's isn't listed.
     */
    private fun storedShades(classes: List<ClassDef>): Map<String, Int> {
        val shades = HashMap<String, Int>()
        for (classDef in classes) {
            val code = classDef.methods.singleOrNull { it.name == "<clinit>" }?.code().orEmpty()
            val constants = HashMap<Int, Long>()
            for (instruction in code) {
                val written = (instruction as? OneRegisterInstruction)?.registerA
                when {
                    instruction.opcode in WIDE_CONSTANTS -> constants[written!!] = (instruction as WideLiteralInstruction).wideLiteral
                    instruction.opcode == Opcode.SPUT_WIDE -> {
                        val field = (instruction as ReferenceInstruction).reference as FieldReference
                        constants[written!!]?.let { shades["${field.definingClass}->${field.name}"] = (it and 0xffffff).toInt() }
                    }
                    instruction.opcode == Opcode.SHL_LONG_2ADDR || instruction.opcode == Opcode.MOVE_RESULT_WIDE -> Unit
                    written != null && instruction.opcode.setsRegister() -> {
                        constants.remove(written)
                        if (instruction.opcode.setsWideRegister()) constants.remove(written + 1)
                    }
                }
            }
        }
        return shades
    }

    private fun Instruction.fieldName(): String = ((this as ReferenceInstruction).reference as FieldReference).name

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun palette(type: String, fields: List<String>): ClassDef {
        val body = """
            const/4 v0, 0x0
            if-eqz v0, :end
            const-wide/16 v0, 0x1
            sput-wide v0, $type->${fields.first()}:J
            :end
            return-void
        """.trimIndent()
        val setUp = ImmutableMethod.of(
            MutableMethod(
                ImmutableMethod(
                    type, "<clinit>", emptyList(), "V", AccessFlags.STATIC.value or AccessFlags.CONSTRUCTOR.value, null, null,
                    ImmutableMethodImplementation(5, emptyList(), null, null),
                ),
            ).apply { addInstructionsWithLabels(0, body) },
        )
        val held = fields.map { ImmutableField(type, it, "J", AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, null) }
        return ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, held, listOf(setUp))
    }

    private companion object {
        val WIDE_CONSTANTS = setOf(Opcode.CONST_WIDE, Opcode.CONST_WIDE_16, Opcode.CONST_WIDE_32)

        const val V1 = "Lcom/instagram/compose/core/theme/BasePrismColors;"
        const val V2 = "Lcom/instagram/compose/core/theme/BasePrismColorsV2;"
        const val DARK_SCHEME = "Lfixture/DarkScheme;"
        const val LIGHT_SCHEME = "Lfixture/LightScheme;"
        const val FEW = "Lfixture/FewGrays;"

        /** The light fills Classic colors repaints, at the RGB each build stores them as (#639). */
        val LIGHT_FILLS = mapOf(
            "Lcom/instagram/compose/core/theme/BasePrismColors;->WHITE" to 0xffffff,
            "Lcom/instagram/compose/core/theme/BasePrismColors;->GRAY_1" to 0xf3f5f7,
            "Lcom/instagram/compose/core/theme/BasePrismColorsV2;->GRAY_0300" to 0xf0f2f5,
        )
    }
}
