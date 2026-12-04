/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.tray

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.flags.FlagLoad
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SplitNotesRowHookTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(SPLIT_NOTES_ROW.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$SPLIT_NOTES_ROW is not in the extension: $declared", SPLIT_NOTES_ROW.substringAfter("->") in declared)
    }

    /**
     * On every build, the flag is read four times, once in the onCreate that opens your messages
     * and once in the launch every note tap goes through, the Stories stack's flag twice. Each
     * read's answer goes through its hook right after its move-result, except the launch's, which
     * keeps Instagram's answer so a tapped note opens the way it does with the switch off (#998).
     */
    @Test
    fun eachBuildAnswersEveryRead() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val builds: List<File> =
            Fixtures.files { file -> file.extension == "apks" && versions.any { file.name.contains("-$it-") } } + Fixtures.otherBuilds()
        assertTrue("no fixture builds", builds.isNotEmpty())
        for (build in builds) {
            val label = "${build.parentFile.name}/${build.name}"
            val holders = mutableListOf<ClassDef>()
            FixtureDex.forEach(build) { dex ->
                for (classDef in dex.classes) if (classDef.methods.any { it.loadsAFlag() }) holders += ImmutableClassDef.of(classDef)
            }
            val context = PatchContexts.of(holders)
            val reads = context.findSplitNotesRow()
            assertEquals("$label: reads of the flag", 4, reads.size)
            val launches = reads.filter { it.isNoteTapLaunch() }
            assertEquals("$label: reads in the note tap launch", 1, launches.size)
            val storiesReads = context.findSplitNotesStories()
            assertEquals("$label: reads of the Stories stack's flag", 2, storiesReads.size)
            context.splitNotesRow()
            assertEquals("$label: reads answered", 3, context.answered(label, reads - launches.toSet(), SPLIT_NOTES_ROW_FLAG, SPLIT_NOTES_ROW))
            assertEquals("$label: hooks in the note tap launch", 0, context.hookCalls(launches.single(), SPLIT_NOTES_ROW))
            assertEquals("$label: Stories reads answered", 2, context.answered(label, storiesReads, SPLIT_NOTES_STORIES_OFF_FLAG, SPLIT_NOTES_STORIES))
        }
    }

    /**
     * The launch every note tap goes through (0SvD.A01 on 457): it takes the activity first and the
     * caller's own opener as a Function0, and returns nothing. Written out here, apart from the
     * patch, so the test doesn't take the patch's word for which read that is.
     */
    private fun FlagLoad.isNoteTapLaunch() =
        returnType == "V" && parameters.firstOrNull() == "Landroidx/fragment/app/FragmentActivity;" &&
            "Lkotlin/jvm/functions/Function0;" in parameters

    /** How many calls to [hook] the method holding [read] makes after patching. */
    private fun BytecodePatchContext.hookCalls(read: FlagLoad, hook: String): Int =
        mutableClassDefBy(read.type).methods.single {
            it.name == read.name && it.parameterTypes.map(CharSequence::toString) == read.parameters
        }.implementation!!.instructions.count { (it as? ReferenceInstruction)?.reference?.toString() == hook }

    @Test
    fun noReadFailsThePatch() {
        assertThrows(PatchException::class.java) { PatchContexts.of(emptyList()).findSplitNotesRow() }
    }

    /** How many loads of [flag] in [reads]' methods have their answer go through [expected] right after the move-result. */
    private fun BytecodePatchContext.answered(
        label: String,
        reads: List<FlagLoad>,
        flag: Long,
        expected: String,
    ): Int {
        var answered = 0
        for (read in reads.distinctBy { "${it.type}->${it.name}" }) {
            val method = mutableClassDefBy(read.type).methods.single {
                it.name == read.name && it.parameterTypes.map(CharSequence::toString) == read.parameters
            }
            val code = method.implementation!!.instructions.toList()
            code.withIndex().filter { it.value.isFlag(flag) }.forEach { (load, _) ->
                val result = (load until code.size).first { code[it].opcode == Opcode.MOVE_RESULT }
                val register = (code[result] as OneRegisterInstruction).registerA
                val hook = code[result + 1]
                assertEquals("$label/${read.type}->${read.name}: the hook after the read", expected, (hook as? ReferenceInstruction)?.reference?.toString())
                assertEquals("$label: the hook reads the answer", register, (hook as RegisterRangeInstruction).startRegister)
                val back = code[result + 2]
                assertEquals("$label: the hook's answer goes back", Opcode.MOVE_RESULT, back.opcode)
                assertEquals("$label: into the same register", register, (back as OneRegisterInstruction).registerA)
                answered++
            }
        }
        return answered
    }

    private fun Method.loadsAFlag() =
        implementation?.instructions?.any { it.isFlag(SPLIT_NOTES_ROW_FLAG) || it.isFlag(SPLIT_NOTES_STORIES_OFF_FLAG) } == true

    private fun com.android.tools.smali.dexlib2.iface.instruction.Instruction.isFlag(flag: Long) =
        opcode == Opcode.CONST_WIDE && (this as WideLiteralInstruction).wideLiteral == flag
}
