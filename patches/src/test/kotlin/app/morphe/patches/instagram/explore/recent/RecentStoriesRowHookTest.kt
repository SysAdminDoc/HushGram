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
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hide Recent stories in Search (#1014) hands the Recent group's row-of-circles flag to the extension
 * in front of the group's emptiness test, or right after the config switch's answer on the classic
 * Search screen, and a yes skips where an empty group goes.
 */
class RecentStoriesRowHookTest {
    private val isEmpty = "Ljava/util/List;->isEmpty()Z"
    private val flags = "Lfixture/Flags;"
    private val circles = "$flags->A0C:Z"
    private val config = "Lfixture/Config;->A1L(Ljava/lang/Object;J)Z"
    private val anyIsEmpty = Regex("""Ljava/util/\w+;->isEmpty\(\)Z""")

    /** The string the classic builder loads first, which its contract rule picks it by. */
    private val classicMarker = "MainSearchResultsProvider.populateResultsForNullState"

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

    /**
     * On the classic Search screen's builder the flag is a config switch's answer: it goes to the hook
     * right after it lands, a yes goes where an empty group goes, and nothing else moves. Both
     * builders take the hook in one run.
     */
    @Test
    fun aConfigSwitchFlagGoesThroughTheHookRightAfterItLands() {
        val context = PatchContexts.of(listOf(builder("Lfixture/Search;"), configBuilder("Lfixture/Classic;")))
        val sites = context.findRecentStoriesRows()
        assertEquals(listOf("Lfixture/Classic;", "Lfixture/Search;"), sites.map { it.type }.sorted())
        val site = sites.single { it.type == "Lfixture/Classic;" }
        assertEquals(null, site.gate)
        val before = context.build("Lfixture/Classic;").code()
        val answer = before.indexOfFirst { it.reference() == config } + 1
        val skip = before.indexOfFirst { it.reference() == "after" }
        assertEquals(answer + 1, site.at)

        context.hideRecentStoriesRows(sites)

        val after = context.build("Lfixture/Classic;").code()
        assertEquals(before.size + 3, after.size)
        val at = answer + 1
        assertEquals(HIDES_STORY_ROW, after[at].reference())
        assertEquals("the flag goes in", 8 to 1, (after[at] as RegisterRangeInstruction).let { it.startRegister to it.registerCount })
        assertEquals(Opcode.MOVE_RESULT, after[at + 1].opcode)
        assertEquals("the test's answer register takes the hook's", 2, (after[at + 1] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.IF_NEZ, after[at + 2].opcode)
        assertEquals("a yes skips the whole group", skip + 3, (after[at + 2] as BuilderOffsetInstruction).target.location.index)
        assertEquals("everything else stays as it was", before.map { it.shape() },
            after.filterIndexed { i, _ -> i !in at until at + 3 }.map { it.shape() })
        assertEquals("the other builder takes its own", 1, context.build("Lfixture/Search;").code().count { it.reference() == HIDES_STORY_ROW })
    }

    @Test
    fun aClassicBuilderTheCheckCantSitInFailsBeforeAnythingChanges() {
        val cases = listOf(
            configBuilder("Lfixture/A;", branchBetween = true) to "branches at instruction",
            configBuilder("Lfixture/A;", jumpBetween = true) to "jumps to instruction",
            configBuilder("Lfixture/A;", readsChanged = true) to "reads v6 where an empty Recent group goes",
        )
        for ((builder, expected) in cases) {
            val failure = assertThrows(expected, PatchException::class.java) { PatchContexts.of(listOf(builder)).findRecentStoriesRows() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
        }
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
        // 460 builds the Recent group in two places: the empty screen's builder, which reads the flag
        // off an object (0T8j.A00 on 386614099), and the classic Search screen's, which asks a config
        // switch for it (MainSearchResultsProvider, 0SYC.Gqu on 386614099).
        assertEquals("$label: sites", 2, sites.size)
        val field = sites.single { it.gate != null }
        val classic = sites.single { it.gate == null }
        val picked = holders.flatMap { it.methods }.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.isEmpty() && method.returnType.startsWith("L") &&
                method.loads(NULL_STATE_RECENT) && method.loads(classicMarker)
        }.map { "${it.definingClass}->${it.name}" }
        assertEquals("$label: the second contract rule picks the classic builder alone", listOf("${classic.type}->${classic.name}"), picked)
        assertEquals("$label: and the first rule's builder is the other", "Ljava/util/List;", field.parameters.getOrNull(2))
        val stock = sites.associateWith { site ->
            val method = context.mutableClassDefBy(site.type).methods.single {
                it.name == site.name && it.parameterTypes.map(Any::toString) == site.parameters
            }
            assertTrue("$label: the test", anyIsEmpty.matches(method.code()[site.check].reference().orEmpty()))
            method to method.code()
        }

        context.hideRecentStoriesRows(sites)

        for ((site, pair) in stock) {
            val (method, before) = pair
            val after = method.code()
            assertEquals("$label: one hook", 1, after.count { it.reference() == HIDES_STORY_ROW })
            val at = after.indexOfFirst { it.reference() == HIDES_STORY_ROW }
            val branch = after[at + 2] as BuilderOffsetInstruction
            assertTrue("$label: a yes lands where an empty group goes", after[branch.target.location.index] === before[site.skip])
            if (site.gate != null) {
                assertEquals("$label: the flag read first", site.gate.toString(), after[at - 1].reference())
                assertEquals("$label: the test follows", isEmpty, after[at + 3].reference())
            } else {
                assertEquals("$label: right after the config switch's answer", site.at, at)
                assertEquals("$label: the answer is the flag", site.holder, (after[at - 1] as OneRegisterInstruction).registerA)
                val asked = (after[at - 2] as ReferenceInstruction).reference as MethodReference
                assertTrue("$label: a config switch, asked with a long", asked.returnType == "Z" && asked.parameterTypes.any { it.toString() == "J" })
                assertTrue("$label: what came next follows", after[at + 3] === before[site.at])
            }
        }
    }

    private fun Method.loads(string: String) = implementation?.instructions?.any {
        (it.opcode == Opcode.CONST_STRING || it.opcode == Opcode.CONST_STRING_JUMBO) &&
            ((it as ReferenceInstruction).reference as StringReference).string == string
    } == true

    /**
     * A builder shaped like 460's classic Search screen: the recent list's isEmpty test skipping the
     * group, a config switch asked for the row-of-circles flag, the header, then the flag choosing the
     * row of circles, which names the group, or the list.
     */
    private fun configBuilder(type: String, branchBetween: Boolean = false, jumpBetween: Boolean = false, readsChanged: Boolean = false): ClassDef {
        val body = buildString {
            appendLine("const/4 v7, 0x0")
            appendLine("new-instance v4, Ljava/util/ArrayList;")
            appendLine("invoke-direct { v4 }, Ljava/util/ArrayList;-><init>()V")
            if (jumpBetween) appendLine("if-lez v7, :ask")
            appendLine("invoke-virtual { v4 }, Ljava/util/AbstractCollection;->isEmpty()Z")
            appendLine("move-result v2")
            appendLine("if-nez v2, :skip")
            if (branchBetween) appendLine("if-lez v7, :skip")
            appendLine("invoke-static { }, Lfixture/Configs;->get()Ljava/lang/Object;")
            appendLine("move-result-object v6")
            if (jumpBetween) appendLine(":ask")
            appendLine("const-wide v2, 0x810fef00155c21L")
            appendLine("invoke-static { v6, v2, v3 }, $config")
            appendLine("move-result v8")
            appendLine("const/4 v7, 0x1")
            appendLine("new-instance v6, Lfixture/Header;")
            appendLine("if-eqz v8, :list")
            appendLine("const-string v5, \"$NULL_STATE_RECENT\"")
            appendLine("new-instance v3, Lfixture/Circles;")
            appendLine("goto :skip")
            appendLine(":list")
            appendLine("const-string v5, \"list\"")
            appendLine(":skip")
            if (readsChanged) appendLine("invoke-static { v6 }, Lfixture/Use;->a(Ljava/lang/Object;)V")
            appendLine("const-string v3, \"after\"")
            appendLine("return-void")
        }
        val mutable = MutableMethod(
            ImmutableMethod(type, "build", emptyList(), "V", AccessFlags.PUBLIC.value, null, null, ImmutableMethodImplementation(9, emptyList(), null, null)),
        )
        mutable.addInstructionsWithLabels(0, body)
        return ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null, listOf(ImmutableMethod.of(mutable)))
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
