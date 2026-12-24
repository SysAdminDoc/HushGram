/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.share

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.flags.answerFlagReads
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #889: what a hold on Share asks on its way to the row is told to the extension, so Diagnostics can
 * say how far a reporter's holds got: the long press on a post's Share button hands it the answer
 * about Instagram's update prompt and the feed's flag that turns a hold away, and the row's builder
 * the answer of the server test that picks where the row's people come from. Each answer goes on
 * unchanged, and nothing else in those methods changes.
 */
class QuickSendTraceHookTest {
    @Test
    fun theHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(QUICK_SEND_UPDATE.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(QUICK_SEND_UPDATE, QUICK_SEND_AWAY, QUICK_SEND_FETCHED, QUICK_SEND_LAYOUT, QUICK_SEND_STARTS, QUICK_SEND_TOP)) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    /**
     * On every build the long press on a post's Share button asks about the update prompt and then
     * reads the feed's flag, each followed by its branch. With the row test answered first, as the
     * patch does it, each answer goes through its hook right before its branch, which still lands
     * where it did.
     */
    @Test
    fun everyBuildTellsTheChecksBeforeTheRowTest() {
        for (build in builds()) {
            val label = "${build.parentFile.name}/${build.name}"
            val holders = testHolders(build)
            val context = PatchContexts.of(holders)
            val reads = context.findQuickSendTest()
            val checks = runCatching { context.findQuickSendChecks(reads) }.getOrElse { throw AssertionError("$label: ${it.message}", it) }
            val where = "$label: ${checks.method.type}->${checks.method.name}"
            val stock = holders.single { it.type == checks.method.type }.methods
                .single { it.name == checks.method.name && it.parameterTypes.map(CharSequence::toString) == checks.method.parameters }.code()
            val ask = stock[checks.update - 1].methodReference()
            assertTrue("$where: the update question answers a yes or no", ask != null && ask.returnType == "Z" && ask.parameterTypes.isEmpty())
            assertEquals("$where: its answer and branch", listOf(Opcode.MOVE_RESULT, Opcode.IF_EQZ),
                listOf(stock[checks.update].opcode, stock[checks.update + 1].opcode))
            assertEquals("$where: the feed's flag and branch", listOf(Opcode.IGET_BOOLEAN, Opcode.IF_NEZ),
                listOf(stock[checks.away].opcode, stock[checks.away + 1].opcode))
            assertTrue("$where: both before the row test", checks.away < reads.single { it.parameters == context.QUICK_SEND_PRESS }.moveResult)
            val updateLands = stock[stock.targetOf(checks.update + 1)].shape()
            val awayLands = stock[stock.targetOf(checks.away + 1)].shape()

            context.answerFlagReads(reads, QUICK_SEND_ON)
            context.tellQuickSendChecks(checks)
            val hooked = context.mutable(checks.method).code()
            assertTold(hooked, checks.update, checks.updateRegister, QUICK_SEND_UPDATE, where)
            assertEquals("$where: its branch still lands where it did", updateLands, hooked[hooked.targetOf(checks.update + 3)].shape())
            val away = checks.away + 2
            assertEquals("$where: the feed's flag", stock[checks.away].shape(), hooked[away].shape())
            assertTold(hooked, away, checks.awayRegister, QUICK_SEND_AWAY, where)
            assertEquals("$where: its branch still lands where it did", awayLands, hooked[hooked.targetOf(away + 3)].shape())
            for (hook in listOf(QUICK_SEND_UPDATE, QUICK_SEND_AWAY, QUICK_SEND_ON)) {
                assertEquals("$where: $hook once", 1, hooked.count { it.reference() == hook })
            }
            assertEquals("$where: the rest is Instagram's", stock.shapes(), hooked.without(setOf(QUICK_SEND_UPDATE, QUICK_SEND_AWAY, QUICK_SEND_ON)).shapes())
        }
    }

    /**
     * On every build the row's builder reads the server test that picks where the row's people come
     * from. With the people's hooks and the kept row's going in as the patch puts them, the answer goes
     * through the hook right after it's read, the kept row's hook stays right after its read, and
     * the builder reads the test once.
     */
    @Test
    fun everyBuildTellsWhereTheRowsPeopleComeFrom() {
        for (build in builds()) {
            val label = "${build.parentFile.name}/${build.name}"
            val classes = noteHolders(build)
            val context = PatchContexts.of(classes)
            val sites = runCatching { context.findQuickSend() }.getOrElse { throw AssertionError("$label: ${it.message}", it) }
            val fetch = runCatching { context.findQuickSendFetch() }.getOrElse { throw AssertionError("$label: ${it.message}", it) }
            val kept = context.findQuickSendKept()
            val site = SheetMethod(fetch.type, fetch.name, fetch.parameters)
            val where = "$label: ${fetch.type}->${fetch.name}"
            assertEquals("$where: the method keeping the row", listOf(kept.method.type, kept.method.name), listOf(fetch.type, fetch.name))
            val stock = context.mutable(site).code()
            val read = stock[fetch.moveResult - 1].methodReference()
            assertTrue("$where: a yes or no read", read != null && read.returnType == "Z" && read.parameterTypes.last().toString() == "J")
            assertTrue("$where: of the test's id", stock.subList(maxOf(0, fetch.moveResult - 4), fetch.moveResult - 1).any { it.isFetchTest() })
            assertEquals("$where: loads the test once", 1, stock.count { it.isFetchTest() })
            val next = stock[fetch.moveResult + 1].shape()

            context.askQuickSendPeople(sites)
            context.answerFlagReads(listOf(fetch), QUICK_SEND_FETCHED)
            context.askAboutKeptRow(kept)
            val hooked = context.mutable(site).code()
            assertEquals("$where: the kept row's hook stays right after its read", QUICK_SEND_KEPT, hooked[kept.read + 1].reference())
            val told = hooked.indices.filter { hooked[it].reference() == QUICK_SEND_FETCHED }
            assertEquals("$where: told once", 1, told.size)
            val at = told.single() - 1
            assertEquals("$where: right after the test's answer", listOf(Opcode.MOVE_RESULT, fetch.register),
                listOf(hooked[at].opcode, (hooked[at] as OneRegisterInstruction).registerA))
            assertEquals("$where: which the test's read gave", read.toString(), hooked[at - 1].reference())
            assertTold(hooked, at, fetch.register, QUICK_SEND_FETCHED, where)
            assertEquals("$where: and goes on as before", next, hooked[at + 3].shape())
        }
    }

    /**
     * #889: on every build the row's constructor reads the same test for its layout, and with every
     * other hook in, its answer goes through the extension too, so a row of people never gets the
     * apps' layout. #1181 and #1231: the constructor asks where the popup starts right before it
     * returns, and the finger is matched from where the popup really is.
     */
    @Test
    fun everyBuildGivesTheRowOneAnswerAndLinesItUpWithTheFinger() {
        for (build in builds()) {
            val label = "${build.parentFile.name}/${build.name}"
            val context = PatchContexts.of(noteHolders(build))
            val sites = context.findQuickSend()
            val fetch = context.findQuickSendFetch()
            val touch = runCatching { context.findQuickSendTouch() }.getOrElse { throw AssertionError("$label: ${it.message}", it) }
            val layout = runCatching { context.findQuickSendLayout(fetch) }.getOrElse { throw AssertionError("$label: ${it.message}", it) }
            assertEquals("$label: the layout and the place are the same constructor's", listOf(touch.build.type, "<init>"), listOf(layout.type, layout.name))
            val stock = context.mutable(touch.touch).code()

            context.askQuickSendPeople(sites)
            context.answerFlagReads(listOf(fetch), QUICK_SEND_FETCHED)
            context.answerFlagReads(listOf(context.findQuickSendLayout(fetch)), QUICK_SEND_LAYOUT)
            context.placeQuickSendTouch(touch)

            val built = context.mutable(touch.build).code()
            val answered = built.indices.single { built[it].reference() == QUICK_SEND_LAYOUT }
            assertTrue("$label: right after the test's read", built.subList(answered - 5, answered - 1).any { it.isFetchTest() })
            assertEquals("$label: which gave the answer", Opcode.MOVE_RESULT, built[answered - 1].opcode)
            val starts = built.indices.single { built[it].reference() == QUICK_SEND_STARTS }
            assertEquals("$label: the constructor returns on the row's place", listOf(Opcode.IGET, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IPUT, Opcode.RETURN_VOID),
                built.subList(starts - 1, starts + 4).map { it.opcode })
            assertEquals("$label: and nowhere else", starts + 3, built.indices.single { built[it].opcode == Opcode.RETURN_VOID })
            assertEquals("$label: into the field the finger is matched by", listOf(touch.field, touch.field), listOf(built[starts - 1], built[starts + 2]).map { it.reference() })

            val follows = context.mutable(touch.touch).code()
            assertEquals("$label: the finger's match", listOf(touch.field, QUICK_SEND_TOP), listOf(follows[touch.read], follows[touch.read + 1]).map { it.reference() })
            assertEquals("$label: the rest is Instagram's", stock.shapes(), follows.without(setOf(QUICK_SEND_TOP)).shapes())
        }
    }

    /** Without the people's hooks, everything else in the builder is Instagram's. */
    @Test
    fun theBuilderIsOtherwiseInstagrams() {
        val build = builds().first()
        val context = PatchContexts.of(noteHolders(build))
        val fetch = context.findQuickSendFetch()
        val kept = context.findQuickSendKept()
        val site = SheetMethod(fetch.type, fetch.name, fetch.parameters)
        val stock = context.mutable(site).code()
        context.answerFlagReads(listOf(fetch), QUICK_SEND_FETCHED)
        context.askAboutKeptRow(kept)
        val hooked = context.mutable(site).code()
        val ours = (kept.read + 1..kept.read + 3) + (fetch.moveResult + 4..fetch.moveResult + 5)
        assertEquals(QUICK_SEND_FETCHED, hooked[fetch.moveResult + 4].reference())
        assertEquals(stock.shapes(), hooked.filterIndexed { i, _ -> i !in ours }.shapes())
    }

    /** A second run finds its own hooks and refuses instead of telling twice. */
    @Test
    fun aSecondRunRefuses() {
        val build = builds().first()
        val checksContext = PatchContexts.of(testHolders(build))
        val reads = checksContext.findQuickSendTest()
        checksContext.tellQuickSendChecks(checksContext.findQuickSendChecks(reads))
        refuses("already tells $QUICK_SEND_UPDATE") { checksContext.findQuickSendChecks(checksContext.findQuickSendTest()) }

        val fetchContext = PatchContexts.of(noteHolders(build))
        fetchContext.answerFlagReads(listOf(fetchContext.findQuickSendFetch()), QUICK_SEND_FETCHED)
        refuses("already tells $QUICK_SEND_FETCHED") { fetchContext.findQuickSendFetch() }
    }

    /** A long press that no longer reads the feed's flag, or doesn't branch on the update answer, leaves the checks out and the rest in. */
    @Test
    fun aLongPressOfAnotherShapeLeavesTheChecksOut() {
        val build = builds().first()
        val noFlag = PatchContexts.of(testHolders(build))
        val checks = noFlag.findQuickSendChecks(noFlag.findQuickSendTest())
        noFlag.mutable(checks.method).replaceInstruction(checks.away, "const/4 v${checks.awayRegister}, 0x0")
        refuses("reads 0 flags") { noFlag.findQuickSendChecks(noFlag.findQuickSendTest()) }
        assertNull(noFlag.findQuickSendChecksOrWarn(noFlag.findQuickSendTest()))

        val noBranch = PatchContexts.of(testHolders(build))
        val again = noBranch.findQuickSendChecks(noBranch.findQuickSendTest())
        noBranch.mutable(again.method).replaceInstruction(again.update + 1, "nop")
        refuses("doesn't branch on the answer about the update prompt") { noBranch.findQuickSendChecks(noBranch.findQuickSendTest()) }
    }

    /** A build without the row's builder goes in without the hook. */
    @Test
    fun aBuildWithoutTheBuilderGoesInWithoutTheHook() {
        val context = PatchContexts.of(emptyList())
        refuses("found 0") { context.findQuickSendFetch() }
        assertNull(context.findQuickSendFetchOrWarn())
    }

    private fun assertTold(code: List<Instruction>, at: Int, register: Int, hook: String, where: String) {
        val call = code[at + 1]
        val range = call as? RegisterRangeInstruction
        assertEquals("$where: $hook takes the answer", listOf(Opcode.INVOKE_STATIC_RANGE, hook, 1, register),
            listOf(call.opcode, call.reference(), range?.registerCount, range?.startRegister))
        assertEquals("$where: $hook's answer comes back", listOf(Opcode.MOVE_RESULT, register),
            listOf(code[at + 2].opcode, (code[at + 2] as? OneRegisterInstruction)?.registerA))
    }

    private fun builds(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val builds = Fixtures.files { file -> file.extension == "apks" && versions.any { file.name.contains("-$it-") } } + Fixtures.otherBuilds()
        assertTrue("no fixture builds", builds.isNotEmpty())
        return builds
    }

    /** The classes loading the row test's id. */
    private fun testHolders(build: File): List<ClassDef> {
        val holders = mutableListOf<ClassDef>()
        FixtureDex.forEach(build) { dex ->
            for (classDef in dex.classes) {
                val loads = classDef.methods.any { method ->
                    method.code().any { it.opcode == Opcode.CONST_WIDE && (it as WideLiteralInstruction).wideLiteral == QUICK_SEND_FLAG }
                }
                if (loads) holders += ImmutableClassDef.of(classDef)
            }
        }
        // The post model, which the long press takes and 458's Redex renamed.
        holders += FixtureDex.classes(build, setOf(FixtureDex.models(build).media)).values
        return holders
    }

    /**
     * The classes loading the note, those making one of them, the classes they call an `(int)void`
     * on (the row's width clamp among them), the class making a face by rank, and the string pools
     * they ask.
     */
    private fun noteHolders(build: File): List<ClassDef> {
        val loading = FixtureDex.classesLoading(build, QUICK_SEND_NOTE)
        val called = loading.flatMap { it.methods }.flatMap { it.code() }.mapNotNull { instruction ->
            instruction.methodReference()?.takeIf {
                instruction.opcode == Opcode.INVOKE_VIRTUAL && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("I")
            }?.definingClass
        }.toSet()
        val clamps = FixtureDex.classes(build, called).values
        val makers = FixtureDex.classesLoading(build, QUICK_SEND_RANKS)
        val builders = FixtureDex.classesCreating(build, loading.map { it.type }.toSet())
        return FixtureDex.withStringPools(build, (loading + clamps + makers + builders).distinctBy { it.type })
    }

    private fun refuses(reason: String, search: () -> Unit) {
        val refusal = assertThrows(PatchException::class.java) { search() }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains(reason))
    }

    /** The code without each call to [hooks] and the move-result taking its answer. */
    private fun List<Instruction>.without(hooks: Set<String>): List<Instruction> {
        val calls = indices.filter { this[it].reference() in hooks }
        val dropped = calls.flatMap { listOf(it, it + 1) }.toSet()
        return filterIndexed { i, _ -> i !in dropped }
    }

    /** The index a branch or goto at [at] lands on. */
    private fun List<Instruction>.targetOf(at: Int): Int {
        val addresses = runningFold(0) { address, instruction -> address + instruction.codeUnits }
        val target = addresses[at] + (this[at] as OffsetInstruction).codeOffset
        return addresses.indexOf(target).also { assertTrue("no instruction at $target", it in indices) }
    }

    /** Each instruction's kind and reference, nops left out and a widened goto read as a goto. */
    private fun List<Instruction>.shapes() = filter { it.opcode != Opcode.NOP && !it.opcode.format.isPayloadFormat }.map { it.shape() }

    private fun Instruction.shape(): String {
        val kind = when (opcode) {
            Opcode.GOTO_16, Opcode.GOTO_32 -> Opcode.GOTO
            else -> opcode
        }
        return "$kind ${reference().orEmpty()}"
    }

    private fun Instruction.isFetchTest() = opcode == Opcode.CONST_WIDE && (this as WideLiteralInstruction).wideLiteral == QUICK_SEND_FETCH_FLAG

    private fun BytecodePatchContext.mutable(site: SheetMethod): MutableMethod =
        mutableClassDefBy(site.type).methods.single { it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()
    private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
    private fun Instruction.reference(): String? = (this as? ReferenceInstruction)?.reference?.toString()
}
