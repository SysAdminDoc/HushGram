/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Instagram 459 moved the Ray-Ban Meta glasses label into the row of attributions under a reel's
 * caption (#1046). These hold the row's loop on the real builds: right after the render casts an
 * attribution, the hook reads the attribution's type off it, asks the extension, and on a yes goes back
 * to the loop's hasNext, so the attribution is never added. Everything else stays as it was.
 */
class ReelAttributionsFixtureTest {
    @Test
    fun eachDeclaredBuildSkipsAnAttributionTheExtensionLeavesOut() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                skips(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
        val builds = Fixtures.otherBuilds()
        for (apk in builds) skips(apk, apk.parentFile.name)
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, builds.size)
    }

    private fun skips(bundle: File, label: String) {
        val context = PatchContexts.of(rowClasses(bundle))
        val site = context.findAttributionSkipWhereItFits()
        assertNotNull("$label: the row's loop", site)
        site!!
        val before = site.method.implementation!!.instructions.toList()
        assertEquals("$label: casts the attribution right before", Opcode.CHECK_CAST, before[site.at - 1].opcode)
        assertEquals("$label: v${site.entry} is the attribution", site.entry, (before[site.at - 1] as OneRegisterInstruction).registerA)
        assertTrue("$label: the type is the attribution's own field", site.type.startsWith(
            ((before[site.at - 1] as ReferenceInstruction).reference as TypeReference).type + "->",
        ))
        assertEquals("$label: the loop's hasNext", "Ljava/util/Iterator;->hasNext()Z", before[site.next].method())
        assertTrue("$label: a free local an iget can name", site.free in 0..15)

        context.skipPromotedAttributions(site)
        val after = context.mutableClassDefBy(site.method.definingClass).methods.single {
            it.name == site.method.name && it.parameterTypes.map(CharSequence::toString) == site.method.parameterTypes.map(CharSequence::toString)
        }.implementation!!.instructions.toList()

        assertEquals("$label: five instructions added", before.size + 5, after.size)
        val at = site.at
        assertEquals("$label: the attribution copied", Opcode.MOVE_OBJECT_FROM16, after[at].opcode)
        assertEquals("$label: from its register", site.free to site.entry, (after[at] as TwoRegisterInstruction).let { it.registerA to it.registerB })
        assertEquals("$label: its type read", Opcode.IGET_OBJECT, after[at + 1].opcode)
        assertEquals("$label: off the type field", site.type, (after[at + 1] as ReferenceInstruction).reference.toString())
        assertEquals("$label: the call", Opcode.INVOKE_STATIC_RANGE, after[at + 2].opcode)
        assertEquals("$label: the hook", HIDE_ATTRIBUTION, after[at + 2].method())
        assertEquals("$label: with the type alone", site.free to 1, (after[at + 2] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
        assertEquals("$label: takes the answer", Opcode.MOVE_RESULT, after[at + 3].opcode)
        assertEquals("$label: a yes skips", Opcode.IF_NEZ, after[at + 4].opcode)
        assertEquals("$label: to the loop's hasNext", site.next, (after[at + 4] as BuilderOffsetInstruction).target.location.index)
        assertEquals("$label: the rest as it was", before.map(::kind), (after.take(at) + after.drop(at + 5)).map(::kind))
    }

    /** The patcher may widen a jump the insert pushes past its reach, which changes nothing. */
    private fun kind(instruction: Instruction): Opcode = when (instruction.opcode) {
        Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
        else -> instruction.opcode
    }

    private fun Instruction.method(): String? = ((this as? ReferenceInstruction)?.reference as? MethodReference)?.toString()

    /** The classes loading the row's name with their string pools, the classes they test entries against, and those classes' field types. */
    private fun rowClasses(bundle: File): List<ClassDef> {
        val loading = FixtureDex.withStringPools(bundle, FixtureDex.classesLoading(bundle, ORGANIC_ATTRIBUTION))
        assertTrue("no class loads \"$ORGANIC_ATTRIBUTION\"", loading.isNotEmpty())
        val tested = loading.flatMap { it.methods }.flatMap { it.implementation?.instructions?.toList().orEmpty() }
            .filter { it.opcode == Opcode.INSTANCE_OF }.map { ((it as ReferenceInstruction).reference as TypeReference).type }.toSet()
        val entries = FixtureDex.classes(bundle, tested).values
        val types = entries.flatMap { it.fields }.map { it.type }.filter { it.startsWith("L") }.toSet()
        return (loading + entries + FixtureDex.classes(bundle, types).values).associateBy { it.type }.values.toList()
    }
}
