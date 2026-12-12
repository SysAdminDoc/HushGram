/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reel names and captions in the accent color (#1005) hands the color a reel's author name and its
 * caption are written in to the extension, right before the text takes it. These hold it on the real
 * builds: one method builds the name and two the caption, every place found is the text call's color or the caption style's
 * color field, the hook goes right before it on that register and answers into it, nothing branches
 * past the hook, and the rest of the code is as it was.
 */
class ReelTextFixtureTest {
    @Test
    fun theExtensionTakesAndAnswersTheColor() {
        val method = ExtensionDex.classDef(ACCENT_THEME).methods.single { it.name == "reelText" }
        assertEquals(listOf("I"), method.parameterTypes.map(Any::toString))
        assertEquals("I", method.returnType)
        assertTrue("public", AccessFlags.PUBLIC.isSet(method.accessFlags))
        assertTrue("static", AccessFlags.STATIC.isSet(method.accessFlags))
        assertEquals(REEL_TEXT_COLOR, "$ACCENT_THEME->reelText(I)I")
    }

    @Test
    fun eachDeclaredBuildTintsAReelsNameAndCaption() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                tintsTheText(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildTintsThemToo() {
        val builds = Fixtures.otherBuilds()
        for (apk in builds) tintsTheText(apk, apk.parentFile.name)
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, builds.size)
    }

    private fun tintsTheText(bundle: File, label: String) {
        val classes = FixtureDex.classesLoadingAny(bundle, setOf(REEL_NAME_TEXT, REEL_CAPTION_TEXT))
        val context = PatchContexts.of(classes + ExtensionDex.classDef(ACCENT_THEME))
        val sites = context.findReelTextColors().groupBy { it.method }
        val name = sites.keys.filter { context.loadsString(it, REEL_NAME_TEXT) }
        val caption = sites.keys.filter { context.loadsString(it, REEL_CAPTION_TEXT) }
        assertEquals("$label: one method builds the name", 1, name.size)
        // The caption's two looks, one calling 02Di.A00 and one calling A0A, are in every 457 build's dex
        // (0Iqv.A02 and 0Txr.A00 on 386314341). Which of the tags a build asks a string pool for varies:
        // 0Txr.A00's caption tag on 386314341, the name's on 386314286.
        assertEquals("$label: two methods build the caption", 2, caption.size)
        assertEquals("$label: and nothing else", 3, sites.size)

        val stock = sites.keys.associateWith { it.code() }
        for ((method, found) in sites) {
            val code = stock.getValue(method)
            for (site in found) {
                val taker = code[site.at]
                if (taker.opcode == Opcode.IPUT) {
                    assertTrue("$label: only the caption writes a style", method in caption)
                    assertEquals("$label: the style's color", site.register, (taker as TwoRegisterInstruction).registerA)
                } else {
                    assertEquals("$label: a text call", Opcode.INVOKE_STATIC_RANGE, taker.opcode)
                    val called = (taker as ReferenceInstruction).reference as MethodReference
                    val types = called.parameterTypes.map(Any::toString)
                    assertEquals("$label: typeface first", "Landroid/graphics/Typeface;", types.first())
                    assertTrue("$label: with the text", "Ljava/lang/CharSequence;" in types)
                    val color = types.indexOf("I")
                    val offset = types.take(color).sumOf { width(it) }
                    assertEquals("$label: the first int", (taker as RegisterRangeInstruction).startRegister + offset, site.register)
                }
            }
        }

        context.tintReelText()
        for ((method, found) in sites) {
            val code = stock.getValue(method)
            val patched = context.patched(method)
            val after = patched.code()
            assertEquals("$label: two instructions for each color", code.unpadded().size + 2 * found.size, after.unpadded().size)
            val hooks = found.sortedBy { it.at }.mapIndexed { before, site -> site to site.at + 2 * before }
            for ((site, at) in hooks) {
                val hook = after[at]
                assertEquals("$label: the call", Opcode.INVOKE_STATIC_RANGE, hook.opcode)
                assertEquals("$label: the hook", REEL_TEXT_COLOR, (hook as ReferenceInstruction).reference.toString())
                hook as RegisterRangeInstruction
                assertEquals("$label: with the color", site.register, hook.startRegister)
                assertEquals("$label: and nothing else", 1, hook.registerCount)
                val back = after[at + 1]
                assertEquals("$label: takes the answer", Opcode.MOVE_RESULT, back.opcode)
                assertEquals("$label: into the same register", site.register, (back as OneRegisterInstruction).registerA)
                assertEquals("$label: then the text takes it", code[site.at].opcode, after[at + 2].opcode)
            }
            val added = hooks.flatMap { (_, at) -> listOf(at, at + 1) }.toSet()
            assertEquals("$label: the rest as it was", code.unpadded().map(::kind), after.filterIndexed { at, _ -> at !in added }.unpadded().map(::kind))

            // A jump to the text call lands on the hook, so no color skips it.
            val landings = patched.implementation!!.instructions.filterIsInstance<BuilderOffsetInstruction>()
                .filter { it.opcode !in TABLES }
                .map { it.target.location.index }
            for ((_, at) in hooks) {
                assertTrue("$label: nothing lands past the hook", landings.none { it == at + 1 || it == at + 2 })
            }
        }

        // Without the hook in the extension the patch refuses rather than call nothing.
        val without = PatchContexts.of(classes)
        val failure = assertThrows(PatchException::class.java) { without.findReelTextColors() }
        assertTrue("$label: ${failure.message}", failure.message!!.contains("reelText"))
    }

    private fun BytecodePatchContext.patched(found: Method): Method =
        mutableClassDefBy(found.definingClass).methods.single {
            it.name == found.name && it.parameterTypes.map(Any::toString) == found.parameterTypes.map(Any::toString) &&
                it.returnType == found.returnType
        }

    private fun width(type: String): Int = if (type == "J" || type == "D") 2 else 1

    /** The patcher may widen a jump the insert pushes past its reach, which changes nothing. */
    private fun kind(instruction: Instruction): Opcode = when (instruction.opcode) {
        Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
        else -> instruction.opcode
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    /** Without the nops that line a table up, which an insert before it adds or takes away. */
    private fun List<Instruction>.unpadded(): List<Instruction> = filter { it.opcode != Opcode.NOP }

    private companion object {
        /** A switch's or an array fill's offset names its table, not a place the code goes on to. */
        val TABLES = setOf(Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH, Opcode.FILL_ARRAY_DATA)
    }
}
