/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.explore.recent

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
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hide Recent stories in Search (#1014) hands the Recent group's row-of-circles flag to the extension
 * in front of the group's emptiness test, and a yes skips where an empty group goes.
 */
class RecentStoriesRowHookTest {
    private val isEmpty = "Ljava/util/List;->isEmpty()Z"
    private val flags = "Lfixture/Flags;"
    private val circles = "$flags->A0C:Z"

    @Test
    fun theHookIsInTheExtension() {
        val hides = ExtensionDex.classDef(RECENT_SEARCHES).methods.single { it.name == "hidesStoryRow" && it.parameterTypes.size == 1 }
        assertEquals("Z", hides.returnType)
        assertEquals("a hook takes an int, never a boolean", listOf("I"), hides.parameterTypes.map(Any::toString))
        assertTrue(AccessFlags.PUBLIC.isSet(hides.accessFlags) && AccessFlags.STATIC.isSet(hides.accessFlags))
    }

    /** The flag goes to the hook right before the test, a yes lands where an empty group goes, and nothing else moves. */
    @Test
    fun theFlagGoesThroughTheHookInFrontOfTheTest() {
        val context = PatchContexts.of(listOf(builder("Lfixture/Search;")))
        val sites = context.findRecentStoriesRows()
        assertEquals(1, sites.size)
        val before = context.build("Lfixture/Search;").code()
        val check = before.indexOfFirst { it.reference() == isEmpty }
        val skip = before.indexOfFirst { it.reference() == "after" }

        context.hideRecentStoriesRows(sites)

        val method = context.build("Lfixture/Search;")
        val after = method.code()
        assertEquals(before.size + 4, after.size)
        assertEquals(Opcode.IGET_BOOLEAN, after[check].opcode)
        assertEquals(circles, after[check].reference())
        assertEquals(5 to 2, (after[check] as TwoRegisterInstruction).let { it.registerA to it.registerB })
        assertEquals(HIDES_STORY_ROW, after[check + 1].reference())
        assertEquals(Opcode.MOVE_RESULT, after[check + 2].opcode)
        assertEquals(Opcode.IF_NEZ, after[check + 3].opcode)
        assertEquals(5, (after[check + 3] as OneRegisterInstruction).registerA)
        assertEquals("a yes skips the whole group", skip + 4, (after[check + 3] as BuilderOffsetInstruction).target.location.index)
        assertEquals("the test follows", isEmpty, after[check + 4].reference())
        assertEquals("everything else stays as it was", before.map { it.shape() },
            after.filterIndexed { i, _ -> i !in check until check + 4 }.map { it.shape() })
    }

    /** A jump that landed on the test now lands on the hook, so no road to the group goes around it. */
    @Test
    fun aJumpToTheTestLandsOnTheHook() {
        val context = PatchContexts.of(listOf(builder("Lfixture/Search;", jumpToTest = true)))

        context.hideRecentStoriesRows(context.findRecentStoriesRows())

        val after = context.build("Lfixture/Search;").code()
        val jump = after.first { it.opcode == Opcode.IF_LEZ } as BuilderOffsetInstruction
        assertEquals(circles, after[jump.target.location.index].reference())
    }

    @Test
    fun aBuildThePatchCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            emptyList<ClassDef>() to "no builder",
            listOf(builder("Lfixture/A;", writesHolder = true)) to "writes v2",
            listOf(builder("Lfixture/A;", readsHolderFirst = false)) to "doesn't read v2",
        )
        for ((classes, expected) in cases) {
            val failure = assertThrows(expected, PatchException::class.java) { PatchContexts.of(classes).findRecentStoriesRows() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
        }
    }

    /** On each build the group is found once and the hook lands in front of its test, skipping where the test does. */
    @Test
    fun everyDeclaredBuildTakesTheHookInFrontOfTheTest() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                takesTheHook(bundle)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
        for (base in Fixtures.otherBuilds()) takesTheHook(base, base.parentFile.name)
    }

    private fun takesTheHook(bundle: java.io.File, label: String = bundle.name) {
        val holders = FixtureDex.classesLoading(bundle, NULL_STATE_RECENT)
        val context = PatchContexts.of(FixtureDex.withStringPools(bundle, holders) + ExtensionDex.classDef(RECENT_SEARCHES))
        val sites = context.findRecentStoriesRows()
        // 457 builds the Recent group in one place, the empty screen's builder (0GZI.A00 on 386314341).
        assertEquals("$label: sites", 1, sites.size)
        val site = sites.single()
        val method = context.mutableClassDefBy(site.type).methods.single {
            it.name == site.name && it.parameterTypes.map(Any::toString) == site.parameters
        }
        val before = method.code()
        assertEquals("$label: the test", isEmpty, before[site.check].reference())
        val skipped = before[site.skip]

        context.hideRecentStoriesRows(sites)

        val after = method.code()
        assertEquals("$label: one hook", 1, after.count { it.reference() == HIDES_STORY_ROW })
        val at = after.indexOfFirst { it.reference() == HIDES_STORY_ROW }
        assertEquals("$label: the flag read first", site.gate.toString(), after[at - 1].reference())
        val branch = after[at + 2] as BuilderOffsetInstruction
        assertTrue("$label: a yes lands where an empty group goes", after[branch.target.location.index] === skipped)
        assertEquals("$label: the test follows", isEmpty, after[at + 3].reference())
    }

    /**
     * A builder shaped like 457's: the object holding the group's flags read, the recent list's
     * isEmpty test skipping the group, the header, then the flag choosing the row of circles, which
     * names the group, or the list.
     */
    private fun builder(type: String, writesHolder: Boolean = false, readsHolderFirst: Boolean = true, jumpToTest: Boolean = false): ClassDef {
        val body = buildString {
            appendLine("const/4 v2, 0x0")
            appendLine("const/4 v7, 0x0")
            if (readsHolderFirst) appendLine("iget v5, v2, $flags->A00:I")
            appendLine("new-instance v4, Ljava/util/ArrayList;")
            appendLine("invoke-direct { v4 }, Ljava/util/ArrayList;-><init>()V")
            if (jumpToTest) appendLine("if-lez v7, :test")
            appendLine(":test")
            appendLine("invoke-interface { v4 }, $isEmpty")
            appendLine("move-result v5")
            appendLine("if-nez v5, :skip")
            appendLine("const/4 v6, 0x1")
            if (writesHolder) appendLine("const/4 v2, 0x0")
            appendLine("iget-boolean v5, v2, $circles")
            appendLine("if-eqz v5, :rows")
            appendLine("const-string v3, \"$NULL_STATE_RECENT\"")
            appendLine("new-instance v6, Lfixture/Circles;")
            appendLine("goto :skip")
            appendLine(":rows")
            appendLine("const-string v3, \"$NULL_STATE_RECENT\"")
            appendLine(":skip")
            appendLine("const-string v3, \"after\"")
            appendLine("return-void")
        }
        val mutable = MutableMethod(
            ImmutableMethod(type, "build", emptyList(), "V", AccessFlags.PUBLIC.value, null, null, ImmutableMethodImplementation(8, emptyList(), null, null)),
        )
        mutable.addInstructionsWithLabels(0, body)
        return ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, listOf(ImmutableMethod.of(mutable)))
    }

    private fun app.morphe.patcher.patch.BytecodePatchContext.build(type: String) =
        mutableClassDefBy(type).methods.single { it.name == "build" }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.reference() = (this as? ReferenceInstruction)?.reference?.let {
        (it as? com.android.tools.smali.dexlib2.iface.reference.StringReference)?.string ?: it.toString()
    }

    private fun Instruction.shape() = opcode to reference()
}
