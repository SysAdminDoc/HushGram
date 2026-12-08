/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.seekbar

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Scrub through stories (#1000): the story viewer options' scrubber flag goes through
 * StoryScrubber.scrubber on its own register right before the options' constructor stores it, and
 * nothing else in the constructor moves. The flag is the one the options' reader hands the viewer's
 * state first among its booleans; on 457 that is the field the nine parameter constructor stores from
 * its last boolean, A06 on 386314341 (a dex dump of that build), which this reads from each fixture on
 * its own.
 */
class StoryScrubberHookTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(STORY_SCRUBBER).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "$STORY_SCRUBBER->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$STORY_SCRUBBER_HOOK is not in the extension: $declared", STORY_SCRUBBER_HOOK in declared)
    }

    @Test
    fun anExtensionWithoutTheHookFailsThePatch() {
        val missing = assertThrows(PatchException::class.java) { PatchContexts.of(emptyList()).findStoryScrubber() }
        assertTrue(missing.message, missing.message!!.contains("the extension has no $STORY_SCRUBBER"))
    }

    @Test
    fun aBuildWithoutTheOptionsFailsThePatch() {
        val missing = assertThrows(PatchException::class.java) {
            PatchContexts.of(listOf(ExtensionDex.classDef(STORY_SCRUBBER))).findStoryScrubber()
        }
        assertTrue(missing.message, missing.message!!.contains("this build has no $REEL_VIEWER_CONFIG"))
    }

    @Test
    fun eachDeclaredBuildPassesTheFlagThrough() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                passesThrough(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildPassesTheFlagThroughToo() {
        for (base in Fixtures.otherBuilds()) passesThrough(base, base.parentFile.name)
    }

    private fun passesThrough(bundle: File, label: String) {
        val config = FixtureDex.classes(bundle, setOf(REEL_VIEWER_CONFIG))[REEL_VIEWER_CONFIG]
            ?: throw AssertionError("$label: no $REEL_VIEWER_CONFIG")
        val classes = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, VIEWER_SOURCE_MODULE) + config)

        // The nine parameter constructor and the field it stores its last boolean in, read from the stock class.
        val stock = config.methods.single { it.name == "<init>" && it.parameterTypes.map(Any::toString) == NINE }
        val stockCode = stock.code()
        val last = stock.localRegisters() + 1 + NINE.size - 1
        val stores = stockCode.indices.filter { at ->
            stockCode[at].opcode == Opcode.IPUT_BOOLEAN && (stockCode[at] as TwoRegisterInstruction).registerA == last
        }
        val store = stores.singleOrNull() ?: throw AssertionError("$label: expected one store of v$last, found $stores")
        val expected = (stockCode[store] as ReferenceInstruction).reference as FieldReference
        if ("386314341" in label) assertEquals("$label: the dump's flag", "A06", expected.name)

        val context = PatchContexts.of(classes + ExtensionDex.classDef(STORY_SCRUBBER))
        val site = context.findStoryScrubber()
        assertEquals("$label: the flag", expected.name, site.field)
        assertEquals("$label: only the nine parameter constructor stores it", listOf(NINE), site.constructors)

        context.hookStoryScrubber(site)

        val hooked = context.mutableClassDefBy(REEL_VIEWER_CONFIG).methods.single {
            it.name == "<init>" && it.parameterTypes.map(Any::toString) == NINE
        }
        // The rule in scripts/injected-mutation-contracts.txt picks this constructor by its shape.
        assertEquals("$label: the shape", CONTRACT_SHAPE, "(${NINE.joinToString("")})V")
        val code = hooked.code()
        assertEquals("$label: two instructions in", stockCode.size + 2, code.size)
        val call = code[store]
        assertEquals("$label: the hook", STORY_SCRUBBER_HOOK, (call as ReferenceInstruction).reference.toString())
        assertEquals("$label: on the flag's register", Opcode.INVOKE_STATIC_RANGE, call.opcode)
        val range = call as RegisterRangeInstruction
        assertEquals("$label: one register", 1, range.registerCount)
        assertEquals("$label: the flag's", last, range.startRegister)
        assertEquals("$label: its answer", Opcode.MOVE_RESULT, code[store + 1].opcode)
        assertEquals("$label: back on that register", last, (code[store + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: is what's stored", stockCode[store].text(), code[store + 2].text())
        val rest = code.filterIndexed { at, _ -> at != store && at != store + 1 }.map { it.text() }
        assertEquals("$label: nothing else moves", stockCode.map { it.text() }, rest)

        val elsewhere = classes.filter { it.type != REEL_VIEWER_CONFIG }.flatMap { classDef ->
            context.mutableClassDefBy(classDef.type).methods.filter { method -> method.code().any { it.text().contains(STORY_SCRUBBER) } }
                .map { "${classDef.type}->${it.name}" }
        }
        assertEquals("$label: no other method asks", emptyList<String>(), elsewhere)
        val parcel = context.mutableClassDefBy(REEL_VIEWER_CONFIG).methods.filter { method ->
            method.name == "<init>" && method.parameterTypes.map(Any::toString) == listOf("Landroid/os/Parcel;")
        }
        assertTrue("$label: the Parcel constructor reads back what was stored", parcel.all { m -> m.code().none { it.text().contains(STORY_SCRUBBER) } })
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    private fun Method.localRegisters(): Int = implementation!!.registerCount - 1 - parameterTypes.size

    private fun Instruction.text(): String = "$opcode ${(this as? ReferenceInstruction)?.reference ?: ""} " + when (this) {
        is RegisterRangeInstruction -> "${startRegister}+$registerCount"
        is TwoRegisterInstruction -> "$registerA,$registerB"
        is OneRegisterInstruction -> "$registerA"
        else -> ""
    }

    private companion object {
        val NINE = listOf(
            "Lcom/instagram/model/reels/ReelViewerContextButtonType;", "Ljava/lang/Integer;", "Ljava/util/List;",
            "Z", "Z", "Z", "Z", "Z", "Z",
        )
        const val CONTRACT_SHAPE =
            "(Lcom/instagram/model/reels/ReelViewerContextButtonType;Ljava/lang/Integer;Ljava/util/List;ZZZZZZ)V"
    }
}
