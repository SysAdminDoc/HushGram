/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.headerlines

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.metaai.ATTRIBUTION_TYPE
import app.morphe.patches.instagram.metaai.STORY_CREDIT
import app.morphe.patches.instagram.metaai.STORY_CREDIT_PARAMETERS
import app.morphe.patches.instagram.metaai.findStoryCreditCheck
import app.morphe.patches.instagram.metaai.holdStoryCredit
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Hide Follow on stories' header line switches (#866) on each declared build and every other build of
 * the same version: their ask goes in at the start of the one check a story's header asks whether to
 * show a line of a kind, handed that kind, alone and with Hide Meta AI's ask put in ahead of it
 * afterwards, as the patcher's name order does.
 */
class StoryHeaderLinesHookTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(STORY_HEADER_LINE.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$STORY_HEADER_LINE is not in the extension: $declared", STORY_HEADER_LINE.substringAfter("->") in declared)
    }

    @Test
    fun eachDeclaredBuildAsksFirst() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        val declared = versions.flatMap { version ->
            Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }.map { version to it }
        }
        for ((version, bundle) in declared) {
            asksFirst(bundle, bundle.name, withMetaAi = false)
            asksFirst(bundle, "${bundle.name} with Hide Meta AI", withMetaAi = true)
            checked += version
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildAsksFirstToo() {
        for (base in Fixtures.otherBuilds()) asksFirst(base, base.parentFile.name, withMetaAi = true)
    }

    @Test
    fun aBuildWithoutTheCheckFailsUnderItsOwnName() {
        val refusal = assertThrows(PatchException::class.java) { PatchContexts.of(emptyList()).hideStoryHeaderLines() }
        assertTrue(refusal.message.orEmpty(), refusal.message.orEmpty().startsWith("Hide Follow on stories: 0 methods decide a story header's lines"))
    }

    /** Applies the ask, then Hide Meta AI's when [withMetaAi], and reads the asks at the check's start. */
    private fun asksFirst(bundle: File, label: String, withMetaAi: Boolean) {
        val holders = shaped(bundle)
        val patch = PatchContexts.of(holders)
        val found = patch.findStoryCreditCheck()
        val stock = holders.single { it.type == found.type }.methods.single {
            it.name == found.name && it.parameterTypes.map(CharSequence::toString) == found.parameters
        }
        val kind = stock.parameterRegisterNumber(STORY_CREDIT_PARAMETERS.indexOf(ATTRIBUTION_TYPE))
        val before = stock.implementation!!.instructions.toList()

        patch.hideStoryHeaderLines()
        if (withMetaAi) patch.holdStoryCredit(patch.findStoryCreditCheck())

        val after = patch.mutableClassDefBy(found.type).methods.single {
            it.name == found.name && it.parameterTypes.map(CharSequence::toString) == found.parameters
        }.implementation!!.instructions.toList()
        val at = if (withMetaAi) 5 else 0
        if (withMetaAi) {
            assertEquals("$label: Hide Meta AI's ask comes first", STORY_CREDIT, after[0].referenceText())
            assertEquals("$label: whose no goes on to this ask", at, (after[2] as BuilderOffsetInstruction).target.location.index)
        }
        assertEquals("$label: this ask", STORY_HEADER_LINE, after[at].referenceText())
        assertEquals("$label: as a range call", Opcode.INVOKE_STATIC_RANGE, after[at].opcode)
        assertEquals("$label: handed the line's kind", kind, (after[at] as RegisterRangeInstruction).startRegister)
        assertEquals("$label: one register", 1, (after[at] as RegisterRangeInstruction).registerCount)
        assertEquals("$label: answer", Opcode.MOVE_RESULT, after[at + 1].opcode)
        assertEquals("$label: test", Opcode.IF_EQZ, after[at + 2].opcode)
        assertEquals("$label: a no goes on to Instagram's own check", at + 5, (after[at + 2] as BuilderOffsetInstruction).target.location.index)
        assertEquals("$label: false", Opcode.CONST_4, after[at + 3].opcode)
        assertEquals("$label: answered", Opcode.RETURN, after[at + 4].opcode)
        assertEquals("$label: one ask of its own", 1, after.count { it.referenceText() == STORY_HEADER_LINE })
        assertEquals("$label: the rest is as it was", before.kinds(), after.drop(at + 5).kinds())
    }

    /** The opcodes, payload alignment NOPs left out and every goto read as one, since an insert can widen a goto. */
    private fun List<Instruction>.kinds(): List<Opcode> = map {
        when (it.opcode) {
            Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
            else -> it.opcode
        }
    }.filter { it != Opcode.NOP }

    /** The classes with a method taking (Context, session, the line's kind, story, ...), static or not. */
    private fun shaped(bundle: File): List<ClassDef> {
        val types = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it == ATTRIBUTION_TYPE } }) { method ->
            method.parameterTypes.map(CharSequence::toString).take(STORY_CREDIT_PARAMETERS.size) == STORY_CREDIT_PARAMETERS
        }.map { it.definingClass }.toSet()
        return FixtureDex.classes(bundle, types).values.toList()
    }

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()
}
