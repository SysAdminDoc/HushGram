/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.following

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.flags.answerFlagReads
import app.morphe.patches.instagram.misc.flags.findFlagReads
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction51l
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StartOnFollowingHookTest {
    /** The hooks the patch writes are in the FollowingFeed the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        for (hook in listOf(FEED_FLAG, SAVED_FEED, LIMIT_PICKER, PICKED_FEED, SAVED_FEED_WINS)) {
            val declared = ExtensionDex.classDef(hook.substringBefore("->")).methods
                .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
                .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    @Test
    fun theSavedFeedsReturnIsFound() {
        val context = PatchContexts.of(listOf(savedFeed()))

        val found = context.findSavedFeedReturn()

        assertEquals(SAVED, found.type)
        assertEquals("A01", found.name)
        assertEquals(8, found.returnAt)
        assertEquals(0, found.register)
    }

    /** The saved name goes past the extension on its way out, and both flags' reads answer through it too. */
    @Test
    fun theSavedFeedAndBothFlagsAnswerThroughTheExtension() {
        val context = PatchContexts.of(listOf(savedFeed(), pickerGate()))

        val reads = context.findFlagReads("test", FEED_PICKER_FLAGS)
        context.defaultSavedFeed(context.findSavedFeedReturn())
        context.answerFlagReads(reads, FEED_FLAG)

        assertEquals(FEED_PICKER_FLAGS.toSet(), reads.map { it.flag }.toSet())
        assertDefaultedAndAnswered("stand-in", context.mutableClassDefBy(SAVED).methods.single { it.name == "A01" })
        assertAnsweredAfterEveryRead("picker", context.mutableClassDefBy(PICKER).methods.single())
    }

    /** Without the For you flag's read, the picker would come up without For you, so that's an update the patch hasn't seen. */
    @Test
    fun aPickerFlagNobodyReadsFailsThePatch() {
        val context = PatchContexts.of(listOf(savedFeed()))
        assertThrows(PatchException::class.java) { context.findFlagReads("test", FEED_PICKER_FLAGS) }
    }

    @Test
    fun noClassKeepingTheSavedFeedFailsThePatch() {
        val context = PatchContexts.of(listOf(savedFeed(key = "last_selected_tab")))
        assertThrows(PatchException::class.java) { context.findSavedFeedReturn() }
    }

    @Test
    fun twoGettersFailThePatch() {
        val context = PatchContexts.of(listOf(savedFeed(getters = 2)))
        assertThrows(PatchException::class.java) { context.findSavedFeedReturn() }
    }

    /** A getter that no longer asks the flag is an update the patch hasn't seen. */
    @Test
    fun aGetterWithoutTheFlagFailsThePatch() {
        val context = PatchContexts.of(listOf(savedFeed(flag = FOR_YOU_PICKER_FLAG)))
        assertThrows(PatchException::class.java) { context.findSavedFeedReturn() }
    }

    @Test
    fun aGetterReturningItUncastFailsThePatch() {
        val context = PatchContexts.of(listOf(savedFeed(cast = false)))
        assertThrows(PatchException::class.java) { context.findSavedFeedReturn() }
    }

    /** The list the picker fills goes through the extension just before it's frozen, branch included. */
    @Test
    fun thePickersFeedsGoThroughTheExtensionBeforeTheyFreeze() {
        val context = PatchContexts.of(listOf(savedFeed(), pickerList()))

        val freeze = context.findPickerFreeze(context.findSavedFeedReturn())
        assertEquals(LIST_PICKER, freeze.type)
        assertEquals(5, freeze.at)
        assertEquals(1, freeze.register)
        context.limitPicker(freeze)

        assertLimited("stand-in", context.mutableClassDefBy(LIST_PICKER).methods.single())
    }

    @Test
    fun twoFreezesBeforeTheReadFailThePatch() {
        val context = PatchContexts.of(listOf(savedFeed(), pickerList(freezes = 2)))
        assertThrows(PatchException::class.java) { context.findPickerFreeze(context.findSavedFeedReturn()) }
    }

    /** A frozen list nothing was added to isn't the picker's feeds. */
    @Test
    fun aListNothingIsAddedToFailsThePatch() {
        val context = PatchContexts.of(listOf(savedFeed(), pickerList(adds = false)))
        assertThrows(PatchException::class.java) { context.findPickerFreeze(context.findSavedFeedReturn()) }
    }

    @Test
    fun noPickerFailsThePatch() {
        val context = PatchContexts.of(listOf(savedFeed(), pickerList(trace = "FeedTitle")))
        assertThrows(PatchException::class.java) { context.findPickerFreeze(context.findSavedFeedReturn()) }
    }

    /** A method switching Home to a feed type hands it through the extension first thing; one taking anything else is left alone. */
    @Test
    fun theFeedSwitchHandsItsFeedThroughTheExtension() {
        val context = PatchContexts.of(listOf(feedType(), feedSwitch(SWITCH, FEED_TYPE), feedSwitch(OTHER_SWITCH, STRING_TYPE), savedFeed(), pickerGate()))

        val reads = context.findFlagReads("test", FEED_PICKER_FLAGS)
        val switches = context.findFeedSwitches(reads)
        assertEquals(listOf(SWITCH), switches.map { it.type })
        assertEquals(FEED_TYPE, switches.single().feedType)
        context.answerFlagReads(reads, FEED_FLAG)
        context.keepFeedLinksInPlace(switches)

        val method = context.mutableClassDefBy(SWITCH).methods.single()
        assertFeedHandedThrough("stand-in", method, FEED_TYPE)
        assertAnsweredAfterEveryRead("stand-in", method)
    }

    /** Without a method switching Home to a feed type, Back to home would still close Instagram. */
    @Test
    fun noFeedSwitchFailsThePatch() {
        val context = PatchContexts.of(listOf(feedType(), feedSwitch(OTHER_SWITCH, STRING_TYPE), savedFeed(), pickerGate()))
        val reads = context.findFlagReads("test", FEED_PICKER_FLAGS)
        assertThrows(PatchException::class.java) { context.findFeedSwitches(reads) }
    }

    @Test
    fun theExtensionIsLeftAlone() {
        val own = savedFeed(type = "Lapp/hushgram/extension/instagram/feed/Probe;")
        val context = PatchContexts.of(listOf(own, savedFeed()))

        assertEquals(SAVED, context.findSavedFeedReturn().type)
    }

    /**
     * #952 on 458: the request's source is settled in a method of its own, which answers the source
     * it was handed unless there's none and the flag lets the saved feed set it. The extension is
     * asked in front of the null test, where the branch around the request's own source lands too,
     * and the saved feed's source goes in only when it has one.
     */
    @Test
    fun theSavedFeedsSourceTakesTheSourcesPlace() {
        val stock = homeSource().methods.single().implementation!!.instructions.toList()
        val context = PatchContexts.of(listOf(homeSource()))

        val check = context.findHomeSourceCheck()
        context.keepSavedFeedSource(check)

        assertEquals(HOME_SOURCE, check.type)
        val hooked = context.mutableClassDefBy(HOME_SOURCE).methods.single()
        assertSourceKept("stand-in", hooked)
        val code = hooked.implementation!!.instructions.toList()
        // The two kind tests copied, then six asking the extension; one null test and two reads around the saved source.
        assertEquals("eight instructions in front of the test, three around the saved feed's source", stock.size + 11, code.size)
        assertEquals("the branch around the request's own source lands on the hook", HOME_SOURCE_TEST, ControlFlow.of(hooked).normal[0].first())
        assertEquals("the hook starts with the request's kind", Opcode.IF_NEZ, code[HOME_SOURCE_TEST].opcode)
        assertEquals("the paging flag", 5, (code[HOME_SOURCE_TEST] as OneRegisterInstruction).registerA)
    }

    /**
     * 460 drops the source for some accounts and goes on past its null test, which sits at the end.
     * It goes to the hook in front of that test instead, so the extension hears about that request
     * too, and the test, the kind tests and the flag come after it as they did.
     */
    @Test
    fun aSourceDroppedPastTheNullTestReachesTheHookToo() {
        val stock = droppedSource().methods.first().implementation!!.instructions.toList()
        val context = PatchContexts.of(listOf(droppedSource()))

        context.keepSavedFeedSource(context.findHomeSourceCheck())

        val hooked = context.mutableClassDefBy(HOME_SOURCE).methods.single { it.name == "A00" }
        assertSourceKept("stand-in", hooked)
        // The eleven of the shape before it, and the jump to the hook.
        assertEquals("instructions added", stock.size + 12, hooked.implementation!!.instructions.toList().size)
    }

    /** Nothing but a dropped source may go around the null test. */
    @Test
    fun aSourceKeptPastTheNullTestFailsThePatch() {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(listOf(droppedSource("move-object p1, p1"))).findHomeSourceCheck() }
        assertTrue(failure.message, failure.message!!.contains("goes around its source test 1 times"))
    }

    /** The method is the source's only when the one sending it asks it. */
    @Test
    fun aSourceNothingSendsFailsThePatch() {
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(listOf(droppedSource(sent = false))).findHomeSourceCheck() }
        assertTrue(failure.message, failure.message!!.contains("expected one method settling $SOURCE_PARAM"))
    }

    /** A source check the patch can't read fails the patch, saying what it found. */
    @Test
    fun aSourceCheckThePatchCantReadFailsThePatch() {
        val cases = mapOf(
            "tests twice" to "tests 2 sources for null, expected one",
            "answers another" to "doesn't answer the source it was handed from its own register",
            "no null answer" to "doesn't answer null alone when there's no saved feed",
            "flag far off" to "doesn't read the remembered feed flag right after its source test",
        )
        for ((shape, expected) in cases) {
            val failure = assertThrows(shape, PatchException::class.java) { PatchContexts.of(listOf(homeSource(shape))).findHomeSourceCheck() }
            assertTrue("$shape: ${failure.message}", failure.message!!.contains("$HOME_SOURCE->A00 $expected"))
        }
    }

    /**
     * In each declared build every read of both flags and the saved feed's getter are found, and
     * after the patch each answer and the saved name go through the extension. On 449 that's twelve
     * reads of the remembered feed flag, three of the For you one, and LX/00lX.
     */
    @Test
    fun eachDeclaredBuildStartsHomeOnFollowing() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /** The same checks on every other build of the version, each compiled on its own. */
    @Test
    fun eachOtherBuildStartsHomeOnFollowingToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        val holders = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                if (classDef.methods.any { it.loadsTheFlag() || it.holds(SAVED_FEED_KEY) || it.holds(FOR_YOU_FEED) }) {
                    holders += ImmutableClassDef.of(classDef)
                }
            }
        }
        val context = PatchContexts.of(holders)

        val reads = context.findFlagReads("test", FEED_PICKER_FLAGS)
        val saved = context.findSavedFeedReturn()
        val switches = context.findFeedSwitches(reads)
        val source = context.findHomeSourceCheck()
        context.defaultSavedFeed(saved)
        context.answerFlagReads(reads, FEED_FLAG)
        context.keepSavedFeedSource(source)
        context.keepFeedLinksInPlace(switches)

        assertSourceKept(
            "$label ${source.type}->${source.name}",
            context.mutableClassDefBy(source.type).methods.single {
                it.name == source.name && it.parameterTypes.map(CharSequence::toString) == source.parameters
            },
        )

        // The picker's switch and the listener that opens a feed it doesn't switch to in place.
        assertEquals("$label: feed switches", 2, switches.size)
        for (switch in switches) {
            assertFeedHandedThrough(
                "$label ${switch.type}->${switch.name}",
                context.mutableClassDefBy(switch.type).methods.single {
                    it.name == switch.name && it.parameterTypes.map(CharSequence::toString) == listOf(switch.feedType)
                },
                switch.feedType,
            )
        }
        assertEquals("$label: remembered feed reads", 13, reads.count { it.flag == REMEMBERED_FEED_FLAG })
        assertEquals("$label: For you reads", 3, reads.count { it.flag == FOR_YOU_PICKER_FLAG })
        assertDefaultedAndAnswered(
            "$label ${saved.type}",
            context.mutableClassDefBy(saved.type).methods.single { it.name == saved.name && it.parameterTypes.isEmpty() },
        )
        for (read in reads) {
            val method = context.mutableClassDefBy(read.type).methods.single {
                it.name == read.name && it.parameterTypes.map(CharSequence::toString) == read.parameters
            }
            assertAnsweredAfterEveryRead("$label ${read.type}->${read.name}", method)
        }
        val freeze = context.findPickerFreeze(saved)
        context.limitPicker(freeze)
        assertLimited(
            "$label ${freeze.type}->${freeze.name}",
            context.mutableClassDefBy(freeze.type).methods.single {
                it.name == freeze.name && it.parameterTypes.map(CharSequence::toString) == freeze.parameters
            },
        )
    }

    private fun Method.loadsTheFlag(): Boolean = implementation?.instructions?.any {
        it.opcode == Opcode.CONST_WIDE && (it as WideLiteralInstruction).wideLiteral in FEED_PICKER_FLAGS
    } == true

    private fun Method.holds(string: String): Boolean = implementation?.instructions?.any {
        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == string
    } == true

    /**
     * Home's source check (#952). In front of Instagram's null test of the source, the request's
     * kind is tested as Instagram tests it right after, each test leaving for Instagram's own; then
     * the extension is handed the source and whether there's none, and a yes lands past Instagram's
     * tests, where the flag's read starts. After the flag the saved feed's source is read into the
     * saved feed's own register, and a saved feed that's missing or has none leaves for the return
     * with the source still in place. One call in all.
     */
    private fun assertSourceKept(what: String, method: Method) {
        val code = method.implementation!!.instructions.toList()
        val flow = ControlFlow.of(method)
        fun target(at: Int) = flow.normal[at].first()
        fun register(at: Int) = (code[at] as OneRegisterInstruction).registerA
        val hooks = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == SAVED_FEED_WINS }
        assertEquals("$what: hooks", 1, hooks.size)
        val hook = hooks.single()
        val call = code[hook] as FiveRegisterInstruction
        assertEquals("$what: the call", Opcode.INVOKE_STATIC, call.opcode)
        assertEquals("$what: two registers", 2, call.registerCount)
        val source = call.registerC
        val scratch = call.registerD
        val returned = code.filter { it.opcode == Opcode.RETURN_OBJECT }.map { (it as OneRegisterInstruction).registerA }.toSet()
        assertTrue("$what: the source handed is what the method answers", source in returned)
        // 460 answers a null of its own without a saved feed: a register set to it once, at the start.
        val nothing = (returned - source).singleOrNull()
        assertTrue("$what: it answers nothing else but a null", returned.size == 1 || nothing != null && code.indices.none {
            it > 0 && code[it].opcode.setsRegister() && (code[it] as? OneRegisterInstruction)?.registerA == nothing
        } && code[0].opcode == Opcode.CONST_4 && register(0) == nothing && (code[0] as NarrowLiteralInstruction).narrowLiteral == 0)

        assertEquals("$what: none, unless there's a source", listOf(Opcode.CONST_4, Opcode.IF_EQZ, Opcode.CONST_4), code.subList(hook - 3, hook).map { it.opcode })
        assertEquals("$what: none", 1, (code[hook - 3] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("$what: none's register", scratch, register(hook - 3))
        assertEquals("$what: the source tested", source, register(hook - 2))
        assertEquals("$what: no source goes straight to the call", hook, target(hook - 2))
        assertEquals("$what: a source", 0, (code[hook - 1] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("$what: a source's register", scratch, register(hook - 1))
        assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[hook + 1].opcode)
        assertEquals("$what: into the borrowed register", scratch, register(hook + 1))
        assertEquals("$what: a yes skips Instagram's tests", Opcode.IF_NEZ, code[hook + 2].opcode)
        assertEquals("$what: of the answer", scratch, register(hook + 2))

        val stock = hook + 3
        assertEquals("$what: Instagram's null test", Opcode.IF_NEZ, code[stock].opcode)
        assertEquals("$what: of the source", source, register(stock))
        val exit = target(stock)
        assertEquals("$what: a source leaves for the return", Opcode.RETURN_OBJECT, code[exit].opcode)
        val flagAt = target(hook + 2)
        val kinds = mutableListOf<Int>()
        var next = stock + 1
        while (next != flagAt && next < code.size && kinds.size < 4) {
            if (code[next].opcode == Opcode.GOTO) next = target(next) else kinds += next++
        }
        assertTrue("$what: the request's kind is tested", kinds.isNotEmpty())
        assertEquals("$what: a yes lands past the kind tests", flagAt, next)
        for (at in kinds) {
            assertTrue("$what: a test at $at", code[at].opcode == Opcode.IF_EQZ || code[at].opcode == Opcode.IF_NEZ)
            assertEquals("$what: the test at $at leaves for the return", exit, target(at))
        }
        val copies = (hook - 3 - kinds.size until hook - 3).toList()
        assertEquals(
            "$what: the same tests in front of the call",
            kinds.map { code[it].opcode to register(it) }, copies.map { code[it].opcode to register(it) },
        )
        for (at in copies) assertEquals("$what: the copy at $at leaves for Instagram's test", stock, target(at))
        assertTrue("$what: the remembered feed's flag right after", (flagAt..minOf(flagAt + SOURCE_CHECK_REACH, code.lastIndex)).any {
            code[it].opcode == Opcode.CONST_WIDE && (code[it] as WideLiteralInstruction).wideLiteral == REMEMBERED_FEED_FLAG
        })

        val (drops, moves) = code.indices
            .filter { code[it].opcode == Opcode.MOVE_OBJECT && (code[it] as TwoRegisterInstruction).registerA == source }
            .partition { (code[it] as TwoRegisterInstruction).registerB == nothing }
        for (drop in drops) {
            assertEquals("$what: a dropped source jumps", Opcode.GOTO, code[drop + 1].opcode)
            assertEquals("$what: to the hook's first line", copies.first(), target(drop + 1))
        }
        assertEquals("$what: moves into the source", 1, moves.size)
        val move = moves.single()
        val saved = (code[move] as TwoRegisterInstruction).registerB
        assertEquals("$what: the return right after", exit, move + 1)
        assertEquals("$what: no source on the saved feed", Opcode.IF_EQZ, code[move - 1].opcode)
        assertEquals("$what: tested in its register", saved, register(move - 1))
        assertEquals("$what: leaves for the return", exit, target(move - 1))
        val read = code[move - 2]
        assertEquals("$what: the saved feed's source", Opcode.IGET_OBJECT, read.opcode)
        assertEquals("$what: read into the saved feed's register", saved, (read as TwoRegisterInstruction).registerA)
        assertEquals("$what: off the saved feed", saved, read.registerB)
        assertEquals("$what: a name", STRING_TYPE, ((read as ReferenceInstruction).reference as FieldReference).type)
        assertEquals("$what: Instagram's test of the saved feed", Opcode.IF_EQZ, code[move - 3].opcode)
        assertEquals("$what: no saved feed", Opcode.IF_EQZ, code[move - 4].opcode)
        assertEquals("$what: tested in its register too", saved, register(move - 4))
        assertEquals("$what: leaves for the return too", exit, target(move - 4))
        assertTrue("$what: nothing else writes the source after the flag", (flagAt until code.size).none {
            it != move && code[it].opcode != Opcode.CONST_4 && code[it].opcode.setsRegister() && (code[it] as? OneRegisterInstruction)?.registerA == source
        })
    }

    /** The getter's String cast is followed by the extension call, the answer back in its register and the return; one call in all. */
    private fun assertDefaultedAndAnswered(what: String, method: Method) {
        val code = method.implementation!!.instructions.toList()
        val hooks = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == SAVED_FEED }
        assertEquals("$what: hooks", 1, hooks.size)
        val hook = hooks.single()
        assertEquals("$what: the cast", Opcode.CHECK_CAST, code[hook - 1].opcode)
        val register = (code[hook - 1] as OneRegisterInstruction).registerA
        assertEquals("$what: the call", Opcode.INVOKE_STATIC_RANGE, code[hook].opcode)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT_OBJECT, code[hook + 1].opcode)
        assertEquals("$what: the register", register, (code[hook + 1] as OneRegisterInstruction).registerA)
        assertEquals("$what: the return", Opcode.RETURN_OBJECT, code[hook + 2].opcode)
        assertEquals("$what: the returned register", register, (code[hook + 2] as OneRegisterInstruction).registerA)
        assertAnsweredAfterEveryRead(what, method)
    }

    /** The first three instructions take the feed type parameter through the extension and cast the answer back; one call in all. */
    private fun assertFeedHandedThrough(what: String, method: Method, feedType: String) {
        val code = method.implementation!!.instructions.toList()
        val feed = method.implementation!!.registerCount - 1
        assertEquals("$what: hooks", 1, code.count { (it as? ReferenceInstruction)?.reference?.toString() == PICKED_FEED })
        assertEquals("$what: the call", Opcode.INVOKE_STATIC_RANGE, code[0].opcode)
        assertEquals("$what: the hook", PICKED_FEED, (code[0] as ReferenceInstruction).reference.toString())
        assertEquals("$what: the feed handed", feed, (code[0] as RegisterRangeInstruction).startRegister)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT_OBJECT, code[1].opcode)
        assertEquals("$what: the answer's register", feed, (code[1] as OneRegisterInstruction).registerA)
        assertEquals("$what: the cast", Opcode.CHECK_CAST, code[2].opcode)
        assertEquals("$what: the cast's register", feed, (code[2] as OneRegisterInstruction).registerA)
        assertEquals("$what: the cast's type", feedType, (code[2] as ReferenceInstruction).reference.toString())
    }

    /** After each flag load, its read's move-result is followed by the extension call and a move-result into the same register. */
    private fun assertAnsweredAfterEveryRead(what: String, method: Method) {
        val code = method.implementation!!.instructions.toList()
        val loads = code.indices.filter {
            code[it].opcode == Opcode.CONST_WIDE && (code[it] as WideLiteralInstruction).wideLiteral in FEED_PICKER_FLAGS
        }
        assertTrue("$what loads no flag", loads.isNotEmpty())
        for (load in loads) {
            val result = (load + 1 until code.size).first { code[it].opcode == Opcode.MOVE_RESULT }
            val register = (code[result] as OneRegisterInstruction).registerA
            val call: Instruction = code[result + 1]
            assertEquals("$what: the call", Opcode.INVOKE_STATIC_RANGE, call.opcode)
            assertEquals("$what: the hook", FEED_FLAG, (call as ReferenceInstruction).reference.toString())
            assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[result + 2].opcode)
            assertEquals("$what: the register", register, (code[result + 2] as OneRegisterInstruction).registerA)
        }
    }

    /**
     * One call to the extension, handed the list the next instruction freezes, and every branch
     * that would have landed on the freeze lands on the call.
     */
    private fun assertLimited(what: String, method: Method) {
        val code = method.implementation!!.instructions.toList()
        val hooks = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == LIMIT_PICKER }
        assertEquals("$what: hooks", 1, hooks.size)
        val hook = hooks.single()
        val call = code[hook] as RegisterRangeInstruction
        assertEquals("$what: one register", 1, call.registerCount)
        val freeze = code[hook + 1]
        assertEquals("$what: the freeze after the hook", Opcode.INVOKE_STATIC, freeze.opcode)
        val frozen = (freeze as ReferenceInstruction).reference as MethodReference
        assertEquals("$what: the frozen list", listOf("Ljava/util/List;"), frozen.parameterTypes.map(CharSequence::toString))
        assertEquals("$what: the hook's list", (freeze as FiveRegisterInstruction).registerC, call.startRegister)

        val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        for ((at, instruction) in code.withIndex()) {
            if (instruction !is OffsetInstruction) continue
            assertTrue("$what: the branch at $at skips the hook", addresses[at] + instruction.codeOffset != addresses[hook + 1])
        }
    }

    private companion object {
        const val LIST_PICKER = "Lfixture/FeedPicker;"
        const val SAVED = "Lfixture/SavedFeedType;"
        const val PICKER = "Lfixture/FeedTitle;"
        const val CONFIG = "Lfixture/MobileConfig;"
        const val STORE = "Lfixture/Store;"
        const val FEED_TYPE = "Lfixture/FeedType;"
        const val SWITCH = "Lfixture/FeedSwitch;"
        const val OTHER_SWITCH = "Lfixture/TabSwitch;"
        const val STRING_TYPE = "Ljava/lang/String;"
        const val HOME_SOURCE = "Lfixture/HomeSource;"
        const val SESSION = "Lfixture/Session;"
        const val FEED = "Lfixture/Feed;"

        /** Where [homeSource] tests the source for null. */
        const val HOME_SOURCE_TEST = 7

        /**
         * Shaped like 458's LX/03ca.A00: a static taking the session, the request's source, whether
         * it pages on and whether it's for the top of Home. A request that doesn't page on gets a
         * source of Instagram's own; then, with no source, for the top of Home and with the flag on,
         * the saved feed's source is answered, or null without a saved feed. [shape] names what a
         * case changes.
         */
        fun homeSource(shape: String = ""): ClassDef {
            val flags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value
            val body = listOfNotNull(
                if (shape == "tests twice") "if-nez p1, :exit" else null,
                "if-nez p2, :settled",
                "new-instance v2, Ljava/util/LinkedHashMap;",
                "invoke-direct {v2}, Ljava/util/LinkedHashMap;-><init>()V",
                "const-string v1, " + '"' + "$SOURCE_PARAM" + '"',
                "invoke-virtual {v2, v1}, Ljava/util/AbstractMap;->get(Ljava/lang/Object;)Ljava/lang/Object;",
                "move-result-object p1",
                "check-cast p1, $STRING_TYPE",
                ":settled",
                "if-nez p1, :exit",
                "if-nez p2, :exit",
                "if-eqz p3, :exit",
            ) + (if (shape == "flag far off") List(SOURCE_CHECK_REACH) { "const/4 v0, 0x0" } else emptyList()) + listOf(
                "const/4 v0, 0x0",
                "invoke-static {p0, v0}, $CONFIG->of(${SESSION}Z)$CONFIG",
                "move-result-object v2",
                "const-wide v0, 0x${REMEMBERED_FEED_FLAG.toString(16)}L",
                "invoke-interface {v2, v0, v1}, $CONFIG->Bae(J)Z",
                "move-result v0",
                "if-eqz v0, :exit",
                "invoke-static {p0}, $FEED->saved($SESSION)$FEED",
                "move-result-object v0",
                if (shape == "no null answer") "if-eqz v0, :exit" else "if-eqz v0, :none",
                "iget-object p1, v0, $FEED->A05:$STRING_TYPE",
                ":exit",
                "return-object p1",
            ) + when (shape) {
                "no null answer" -> emptyList()
                "answers another" -> listOf(":none", "const/4 v0, 0x0", "return-object v0")
                else -> listOf(":none", "const/4 p1, 0x0", "return-object p1")
            }
            val method = MutableMethod(
                ImmutableMethod(
                    HOME_SOURCE, "A00", listOf(SESSION, STRING_TYPE, "Z", "Z").map { ImmutableMethodParameter(it, null, null) }, STRING_TYPE,
                    flags, null, null, ImmutableMethodImplementation(7, emptyList(), null, null),
                ),
            ).apply { addInstructionsWithLabels(0, body.joinToString("\n")) }
            return ImmutableClassDef(
                HOME_SOURCE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, null,
                listOf(ImmutableMethod.of(method)),
            )
        }

        /**
         * Shaped like 460's LX/03ch: A00 takes the same as [homeSource]'s and holds a null from the
         * start. A request that doesn't page on loses its source in some accounts, by [drop], and
         * goes on past the null test at the end. A02 beside it sends what A00 answers, unless [sent]
         * is false.
         */
        fun droppedSource(drop: String = "move-object p1, v3", sent: Boolean = true): ClassDef {
            val flags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value
            fun method(name: String, parameters: List<String>, returns: String, registers: Int, body: List<String>) = ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        HOME_SOURCE, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns,
                        flags, null, null, ImmutableMethodImplementation(registers, emptyList(), null, null),
                    ),
                ).apply { addInstructionsWithLabels(0, body.joinToString("\n")) },
            )
            val settles = method("A00", listOf(SESSION, STRING_TYPE, "Z", "Z"), STRING_TYPE, 8, listOf(
                "const/4 v3, 0x0",
                "if-nez p2, :settled",
                "invoke-static {p0}, $FEED->mixed($SESSION)Z",
                "move-result v0",
                "if-nez v0, :settled",
                drop,
                ":top",
                "if-eqz p3, :exit",
                "const/4 v0, 0x0",
                "invoke-static {p0, v0}, $CONFIG->of(${SESSION}Z)$CONFIG",
                "move-result-object v2",
                "const-wide v0, 0x${REMEMBERED_FEED_FLAG.toString(16)}L",
                "invoke-interface {v2, v0, v1}, $CONFIG->Bae(J)Z",
                "move-result v0",
                "if-eqz v0, :exit",
                "invoke-static {p0}, $FEED->saved($SESSION)$FEED",
                "move-result-object v0",
                "if-eqz v0, :none",
                "iget-object p1, v0, $FEED->A05:$STRING_TYPE",
                ":exit",
                "return-object p1",
                ":settled",
                "if-nez p1, :exit",
                "if-nez p2, :exit",
                "goto :top",
                ":none",
                "return-object v3",
            ))
            val sends = method("A02", listOf(SESSION, STRING_TYPE, "Z", "Z"), "V", 6, listOfNotNull(
                if (sent) "invoke-static {p0, p1, p2, p3}, $HOME_SOURCE->A00(${SESSION}${STRING_TYPE}ZZ)$STRING_TYPE" else null,
                if (sent) "move-result-object v1" else null,
                "const-string v0, " + '"' + "$SOURCE_PARAM" + '"',
                "return-void",
            ))
            return ImmutableClassDef(
                HOME_SOURCE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, null,
                listOf(settles, sends),
            )
        }

        /** Shaped like 452's LX/02sV: an enum whose static initializer names its constants, For you among them. */
        fun feedType(): ClassDef {
            val static = AccessFlags.STATIC.value or AccessFlags.CONSTRUCTOR.value
            val code = listOf<Instruction>(
                ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(FOR_YOU_FEED)),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            )
            return ImmutableClassDef(
                FEED_TYPE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value or AccessFlags.ENUM.value, "Ljava/lang/Enum;",
                null, null, null, null,
                listOf(ImmutableMethod(FEED_TYPE, "<clinit>", null, "V", static, null, null, ImmutableMethodImplementation(1, code, null, null))),
            )
        }

        /** Shaped like 452's LX/02tL.A00: an instance method taking [parameter] that reads the remembered feed flag. */
        fun feedSwitch(type: String, parameter: String): ClassDef {
            val instance = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
            val code = listOf<Instruction>(
                ImmutableInstruction51l(Opcode.CONST_WIDE, 0, REMEMBERED_FEED_FLAG),
                ImmutableInstruction21c(Opcode.CHECK_CAST, 2, ImmutableTypeReference(CONFIG)),
                ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 3, 2, 0, 1, 0, 0, ImmutableMethodReference(CONFIG, "Bae", listOf("J"), "Z")),
                ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            )
            return ImmutableClassDef(
                type, instance, "Ljava/lang/Object;", null, null, null, null,
                listOf(
                    ImmutableMethod(
                        type, "A00", listOf(ImmutableMethodParameter(parameter, null, null)), "V", instance, null, null,
                        ImmutableMethodImplementation(5, code, null, null),
                    ),
                ),
            )
        }

        /**
         * Shaped like 449's LX/00lX: a constructor naming the preference, and a getter that asks
         * the flag, then returns the stored name cast to a String, or null without the flag.
         */
        fun savedFeed(
            type: String = SAVED,
            key: String = SAVED_FEED_KEY,
            flag: Long = REMEMBERED_FEED_FLAG,
            getters: Int = 1,
            cast: Boolean = true,
        ): ClassDef {
            val instance = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
            val constructor = ImmutableMethod(
                type, "<init>", null, "V", AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value, null, null,
                ImmutableMethodImplementation(
                    2,
                    listOf(
                        ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(key)),
                        ImmutableInstruction10x(Opcode.RETURN_VOID),
                    ),
                    null, null,
                ),
            )
            val code = listOfNotNull<Instruction>(
                ImmutableInstruction51l(Opcode.CONST_WIDE, 0, flag),
                ImmutableInstruction21c(Opcode.CHECK_CAST, 2, ImmutableTypeReference(CONFIG)),
                ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 3, 2, 0, 1, 0, 0, ImmutableMethodReference(CONFIG, "BXd", listOf("J"), "Z")),
                ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
                ImmutableInstruction21t(Opcode.IF_EQZ, 0, if (cast) 9 else 7),
                ImmutableInstruction35c(Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0, ImmutableMethodReference(STORE, "read", null, "Ljava/lang/Object;")),
                ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
                if (cast) ImmutableInstruction21c(Opcode.CHECK_CAST, 0, ImmutableTypeReference("Ljava/lang/String;")) else null,
                ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
                ImmutableInstruction11n(Opcode.CONST_4, 0, 0),
                ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
            )
            val methods = (1..getters).map { n ->
                ImmutableMethod(
                    type, "A0$n", null, "Ljava/lang/String;", instance, null, null,
                    ImmutableMethodImplementation(4, code, null, null),
                )
            }
            return ImmutableClassDef(
                type, instance, "Ljava/lang/Object;", null, null, null, null, listOf(constructor) + methods,
            )
        }

        /**
         * Shaped like the picker's case in 449's LX/08rS.A0D: it names its trace, fills a list,
         * branches to where it freezes the list, then reads the saved feed.
         *
         *     0 const-string v0, trace
         *     1 new-instance v1, ArrayList
         *     2 invoke-direct {v1}, ArrayList-><init>()V
         *     3 invoke-virtual {v1, v0}, AbstractCollection->add (or a nop)
         *     4 if-eqz v3, :freeze
         *     5 :freeze invoke-static {v1}, Lists->freeze(List)List
         *     6 move-result-object v2
         *     7 invoke-virtual {v0}, saved getter
         *     8 move-result-object v0
         *     9 return-object v2
         */
        fun pickerList(freezes: Int = 1, adds: Boolean = true, trace: String = FEED_PICKER): ClassDef {
            val list = "Ljava/util/ArrayList;"
            val freeze = ImmutableMethodReference("Lfixture/Lists;", "freeze", listOf("Ljava/util/List;"), "Ljava/util/List;")
            val code = mutableListOf<Instruction>(
                ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(trace)),
                ImmutableInstruction21c(Opcode.NEW_INSTANCE, 1, ImmutableTypeReference(list)),
                ImmutableInstruction35c(Opcode.INVOKE_DIRECT, 1, 1, 0, 0, 0, 0, ImmutableMethodReference(list, "<init>", null, "V")),
                if (adds) {
                    ImmutableInstruction35c(
                        Opcode.INVOKE_VIRTUAL, 2, 1, 0, 0, 0, 0,
                        ImmutableMethodReference("Ljava/util/AbstractCollection;", "add", listOf("Ljava/lang/Object;"), "Z"),
                    )
                } else {
                    ImmutableInstruction10x(Opcode.NOP)
                },
                ImmutableInstruction21t(Opcode.IF_EQZ, 3, 2),
            )
            repeat(freezes) {
                code += ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 1, 0, 0, 0, 0, freeze)
                code += ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 2)
            }
            code += ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 0, 0, 0, 0, 0, ImmutableMethodReference(SAVED, "A01", null, "Ljava/lang/String;"))
            code += ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0)
            code += ImmutableInstruction11x(Opcode.RETURN_OBJECT, 2)
            val static = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
            return ImmutableClassDef(
                LIST_PICKER, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, null,
                listOf(
                    ImmutableMethod(
                        LIST_PICKER, "A0D", listOf(ImmutableMethodParameter("I", null, null)), "Ljava/lang/Object;", static,
                        null, null, ImmutableMethodImplementation(4, code, null, null),
                    ),
                ),
            )
        }

        /** Shaped like 449's title setup: the For you flag's read, and a return when it's off. */
        fun pickerGate(): ClassDef {
            val instance = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
            val code = listOf<Instruction>(
                ImmutableInstruction51l(Opcode.CONST_WIDE, 0, FOR_YOU_PICKER_FLAG),
                ImmutableInstruction21c(Opcode.CHECK_CAST, 2, ImmutableTypeReference(CONFIG)),
                ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 3, 2, 0, 1, 0, 0, ImmutableMethodReference(CONFIG, "BXd", listOf("J"), "Z")),
                ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            )
            return ImmutableClassDef(
                PICKER, instance, "Ljava/lang/Object;", null, null, null, null,
                listOf(ImmutableMethod(PICKER, "A09", null, "V", instance, null, null, ImmutableMethodImplementation(4, code, null, null))),
            )
        }
    }
}
