/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.ContractRules
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.download.reel.MUTE_CLEAR_MODE
import app.morphe.patches.instagram.download.reel.MUTE_ICON_TYPE
import app.morphe.patches.instagram.download.reel.addMuteButtonToClearMode
import app.morphe.patches.instagram.download.reel.findClearModeRowAdd
import app.morphe.patches.shared.compat.AppCompatibilities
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
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ClearModeHookTest {
    private val handler = "Lfixture/FullscreenHandler;"
    private val reason = "Lfixture/FullscreenReason;"
    private val item = "Lfixture/ClipsItem;"
    private val viewer = "Lfixture/Viewer;"
    private val pager = "Lfixture/Pager;"
    private val actions = "Lfixture/ViewerActions;"
    private val caller = "Lfixture/LongPress;"
    private val listener = "Lfixture/PagerListener;"
    private val button = "Lfixture/ExitButton;"
    private val scope = "Lfixture/Scope;"
    private val component = "Lfixture/Component;"
    private val function1 = "Lkotlin/jvm/functions/Function1;"
    private val function2 = "Lfixture/Function2;"
    private val row = "Lfixture/ScrubberRow;"
    private val rowState = "Lfixture/RowState;"
    private val reelState = "Lfixture/ReelState;"
    private val scrubberChild = "Lfixture/Scrubber;"
    private val holder = "Lfixture/ReelHolder;"
    private val cell = "Lfixture/Cell;"
    private val function0 = "Lkotlin/jvm/functions/Function0;"
    private val builder = "Ljava/lang/StringBuilder;"
    private val boxed = "Ljava/lang/Boolean;"
    private val anyType = "Ljava/lang/Object;"
    private val stringType = "Ljava/lang/String;"
    private val floatValue = "Ljava/lang/Number;->floatValue()F"
    private val scrollState = "Lfixture/ScrollState;"
    private val pagerHost = "Lfixture/PagerHost;"
    private val haptics = "Lfixture/Haptics;"
    private val hooks = listOf(
        CLEAR_MODE_LEFT, CLEAR_MODE_CURRENT, CLEAR_MODE_PAGED, CLEAR_MODE_BUILT, CLEAR_MODE_SCRUBBER, CLEAR_MODE_CHROME_ALPHA,
        CLEAR_MODE_SETTLED, CLEAR_MODE_READY, CLEAR_MODE_QUIET,
    )

    /** Every hook the patch writes is in the ReelClearMode the bundle ships, public and static, and so is every stub. */
    @Test
    fun theHooksAndStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(CLEAR_MODE).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        val stubs = listOf(
            "$CLEAR_MODE_ENTER_STUB($anyType$anyType)V", "$CLEAR_MODE_ID_STUB($anyType)$stringType",
            "$CLEAR_MODE_ACTION_STUB($anyType)$anyType", "$CLEAR_MODE_SET_ACTION_STUB($anyType$anyType)V",
            "${CLEAR_MODE_CHROME_STUB}(${anyType}F)V", "$CLEAR_MODE_LEAVE_STUB($anyType$anyType$anyType)V",
        )
        for (signature in hooks.map { it.substringAfter("->") } + stubs) {
            assertTrue("$signature is not in the extension: $declared", signature in declared)
        }
    }

    /**
     * Mute button in clear mode (#608): the speaker goes in the list the exit button's render hands
     * its row, right after the last add to it, with that list. The render is the one Keep clear mode
     * on finds. A render shaped any other way, or an extension without the speaker, is refused and
     * the render is left as it was.
     */
    @Test
    fun theClearModeSpeakerGoesInRightAfterTheRowListsLastAdd() {
        val buttonRow = "Lfixture/ButtonRow;"
        val arrayList = "Ljava/util/ArrayList;"
        fun render(
            lists: Int = 1, answered: Boolean = true, answerOverList: Boolean = false, rowTakesList: Boolean = true,
            rowJumpedTo: Boolean = false,
        ) = method(button, "render", listOf(anyType), anyType, 5, buildString {
            appendLine("iget-object v0, p0, $button->state:$reelState")
            appendLine("iget-boolean v0, v0, $reelState->fullscreen:Z")
            repeat(lists) { appendLine("new-instance v1, $arrayList\ninvoke-direct { v1 }, $arrayList-><init>()V") }
            appendLine("invoke-virtual { v1, p1 }, $arrayList->add(Ljava/lang/Object;)Z")
            appendLine("invoke-virtual { v1, p1 }, $arrayList->add(Ljava/lang/Object;)Z")
            if (answered) appendLine("move-result ${if (answerOverList) "v1" else "v2"}")
            if (rowJumpedTo) appendLine("if-eqz v2, :row\n:row")
            appendLine("new-instance v0, $buttonRow")
            appendLine(if (rowTakesList) "invoke-direct { v0, v1 }, $buttonRow-><init>(Ljava/util/List;)V" else "invoke-direct { v0 }, $buttonRow-><init>()V")
            appendLine("return-object v0")
        })
        fun withRender(render: Method, speaker: Boolean = true) = classes().map { if (it.type == button) buttonClass(render) else it } +
            listOfNotNull(if (speaker) ExtensionDex.classDef(MUTE_ICON_TYPE) else null)

        for (answered in listOf(true, false)) {
            val stock = render(answered = answered)
            val context = PatchContexts.of(withRender(stock))
            val (_, at, list) = findClearModeRowAdd()
            assertEquals("answered $answered: the list is v1", 1, list)
            addMuteButtonToClearMode()
            val code = context.method(button, "render")
            assertEquals("answered $answered: one call more", stock.code().size + 1, code.size)
            assertEquals("answered $answered: in front of the row", buttonRow, code[at + 1].type())
            assertEquals("answered $answered: the speaker's hook", MUTE_CLEAR_MODE, code[at].referenceText())
            assertEquals("answered $answered: by range", Opcode.INVOKE_STATIC_RANGE, code[at].opcode)
            assertEquals("answered $answered: with the list", listOf(1), code[at].registers())
            assertEquals("answered $answered: after the last add", "add", code[if (answered) at - 2 else at - 1].methodRef()?.name)
        }

        for ((what, stock, speaker) in listOf(
            Triple("no speaker in the extension", render(), false),
            Triple("two lists", render(lists = 2), true),
            Triple("the add's answer over the list", render(answerOverList = true), true),
            Triple("a row that takes no list", render(rowTakesList = false), true),
            Triple("a jump onto the row", render(rowJumpedTo = true), true),
        )) {
            val context = PatchContexts.of(withRender(stock, speaker))
            assertThrows("$what: refused", PatchException::class.java) { findClearModeRowAdd() }
            addMuteButtonToClearMode()
            assertEquals("$what: the render is as it was", stock.code().map { it.opcode }, context.method(button, "render").map { it.opcode })
        }
    }

    /**
     * The handler's turn-off tells the extension after its action's call, where the branch around a
     * missing action still lands past the hook. The viewer's turn-on passes the reel it read off the
     * pager through the extension in front of its own test. The pager's listener and the exit
     * button's render each ask first thing. The seek bar row's builder asks in front of its add of
     * the scrubber. The reel holder's chrome setter passes the alpha it was asked for through the
     * extension right after reading the one it holds. The pager listener's scroll state change hands
     * over the pager right after reading it, with the state. The viewer's setup hands over the
     * handler right after giving it its turn-on action (#138). The stubs run, read and write the
     * handler's action, and call the handler's turn-off, the holder's chrome setter and the reel's getId.
     */
    @Test
    fun everyHookGoesInAndEveryStubIsFilled() {
        val classes = classes()
        val context = PatchContexts.of(classes)
        val found = findClearMode()
        val stockBuilder = classes.single { it.type == row }.methods.single().code()

        keepClearMode()

        val setup = context.method(actions, "setup")
        assertEquals("the turn-on action isn't set just before", "$handler->onEnable:$function1", setup[0].referenceText())
        // One local, then the handler and the action.
        assertCall("the setup's hook", setup[1], CLEAR_MODE_READY, listOf(1))
        assertEquals(Opcode.RETURN_VOID, setup[2].opcode)

        val dismiss = context.method(handler, "dismiss")
        // One local, then this, the reel and the reason.
        assertCall("the turn-off's hook", dismiss[4], CLEAR_MODE_LEFT, listOf(1, 2, 3))
        assertEquals("the action's call doesn't come just before", "$function2->invoke($anyType$anyType)$anyType", dismiss[3].referenceText())
        assertEquals(Opcode.RETURN_VOID, dismiss[5].opcode)
        assertEquals("a handler with no action runs the hook", 5, dismiss.target(dismiss.indexOfFirst { it.opcode == Opcode.IF_EQZ }))

        val enabled = context.method(actions, "enabled")
        val asked = enabled.indexOfFirst { it.referenceText() == CLEAR_MODE_CURRENT }
        assertEquals("the reel isn't read off the pager just before", "$pager->current()$item", enabled[asked - 2].referenceText())
        assertEquals(Opcode.MOVE_RESULT_OBJECT, enabled[asked - 1].opcode)
        assertCall("the reel handed over", enabled[asked], CLEAR_MODE_CURRENT, listOf(2))
        assertEquals(Opcode.MOVE_RESULT_OBJECT, enabled[asked + 1].opcode)
        assertEquals("the answer goes where the reel was", 2, (enabled[asked + 1] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.CHECK_CAST, enabled[asked + 2].opcode)
        assertEquals("the answer is cast back to the reel", item, enabled[asked + 2].type())
        assertEquals(2, (enabled[asked + 2] as OneRegisterInstruction).registerA)
        assertEquals("Instagram's own test doesn't follow", Opcode.IF_EQZ, enabled[asked + 3].opcode)
        assertEquals(2, (enabled[asked + 3] as OneRegisterInstruction).registerA)
        assertEquals("no reel doesn't go straight to the return", enabled.size - 1, enabled.target(asked + 3))

        val paged = context.method(listener, "onPageSelected")
        assertCall("the page report's hook", paged[0], CLEAR_MODE_PAGED, emptyList())

        val render = context.method(button, "render")
        assertEquals(Opcode.MOVE_OBJECT_FROM16, render[0].opcode)
        // Two locals, then this and the scope.
        assertEquals(0, (render[0] as TwoRegisterInstruction).registerA)
        assertEquals("the button itself isn't what the reel is read from", 2, (render[0] as TwoRegisterInstruction).registerB)
        assertEquals("$button->reel:$item", render[1].referenceText())
        assertCall("the exit button's hook", render[2], CLEAR_MODE_BUILT, listOf(0))
        // Its buzz (#480): the extension is asked into v1, the local nothing reads past the buzz, right
        // before the call, and a yes jumps to what follows it.
        val quiet = render.indexOfFirst { it.referenceText() == CLEAR_MODE_QUIET }
        assertEquals("the haptics helper isn't read just before", "$haptics->get()$haptics", render[quiet - 2].referenceText())
        assertEquals(Opcode.MOVE_RESULT_OBJECT, render[quiet - 1].opcode)
        assertCall("the buzz's hook", render[quiet], CLEAR_MODE_QUIET, emptyList())
        assertEquals(Opcode.MOVE_RESULT, render[quiet + 1].opcode)
        assertEquals("the answer isn't in the free local", 1, (render[quiet + 1] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.IF_NEZ, render[quiet + 2].opcode)
        assertEquals(1, (render[quiet + 2] as OneRegisterInstruction).registerA)
        assertEquals("the buzz doesn't follow", "$haptics->tap()V", render[quiet + 3].referenceText())
        assertEquals("a yes doesn't skip the buzz alone", quiet + 4, render.target(quiet + 2))
        assertEquals("the render asks once", 1, render.count { it.referenceText() == CLEAR_MODE_QUIET })

        // The seek bar row's builder: the reel state's flag, walked to in a second local from the row
        // state the builder took, goes to the extension with a yes right in front of the scrubber's
        // add, and a no skips the add. The two locals are the lowest nothing reads from the add on, so
        // not v1, the scrubber the add hands the list.
        val add = found.scrubberAdd ?: throw AssertionError("the seek bar row's builder wasn't found")
        assertEquals("the row state isn't the builder's second parameter", 5, add.rowState)
        assertEquals("the hook's locals", listOf(0, 2), listOf(add.flag, add.scratch))
        scrubberAddHook("the stand-ins", add, stockBuilder, context.method(row, "build"), reelState)

        // The chrome setter: the holder, the alpha asked for and the one it holds, right after reading
        // that one, and the answer goes where the asked one was, ahead of Instagram's own compare and store.
        val chrome = context.method(holder, "updateChrome")
        val holds = chrome.indexOfFirst { it.referenceText() == CLEAR_MODE_CHROME_ALPHA }
        assertEquals("the held alpha isn't read just before", floatValue, chrome[holds - 2].referenceText())
        assertEquals(Opcode.MOVE_RESULT, chrome[holds - 1].opcode)
        // Three locals, then this and the alpha asked for.
        assertCall("the chrome setter's hook", chrome[holds], CLEAR_MODE_CHROME_ALPHA, listOf(3, 4, 1))
        assertEquals(Opcode.MOVE_RESULT, chrome[holds + 1].opcode)
        assertEquals("the answer goes where the asked alpha was", 4, (chrome[holds + 1] as OneRegisterInstruction).registerA)
        assertEquals("the lock isn't read next", "$holder->locked:$function0", chrome[holds + 2].referenceText())
        assertEquals("the chrome setter asks once", 1, chrome.count { it.referenceText() == CLEAR_MODE_CHROME_ALPHA })

        // The scroll state change: the pager it just read and the state, ahead of Instagram's own test of the pager.
        val scrolled = context.method(listener, "onScrollStateChanged")
        val settles = scrolled.indexOfFirst { it.referenceText() == CLEAR_MODE_SETTLED }
        assertEquals("the pager isn't read just before", "$pagerHost->pager:$VIEW_PAGER", scrolled[settles - 1].referenceText())
        // Two locals, then this and the state.
        assertCall("the scroll state's hook", scrolled[settles], CLEAR_MODE_SETTLED, listOf(1, 3))
        assertEquals("Instagram's own test of the pager doesn't follow", Opcode.IF_EQZ, scrolled[settles + 1].opcode)
        assertEquals(1, (scrolled[settles + 1] as OneRegisterInstruction).registerA)
        assertEquals("the scroll state change hands over once", 1, scrolled.count { it.referenceText() == CLEAR_MODE_SETTLED })

        // The turn-on stub runs the handler's action with the reason, as its callers do, and a handler
        // with no action turns nothing on.
        val enter = context.method(CLEAR_MODE, CLEAR_MODE_ENTER_STUB)
        assertEquals(
            listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.IF_EQZ, Opcode.INVOKE_INTERFACE, Opcode.RETURN_VOID),
            enter.take(5).map { it.opcode },
        )
        assertEquals(handler, enter[0].type())
        assertEquals("$handler->onEnable:$function1", enter[1].referenceText())
        assertEquals("$function1->invoke($anyType)$anyType", enter[3].referenceText())
        assertEquals("the action gets the reason", listOf(0, 1), enter[3].registers())
        assertEquals("no action skips the run", 4, enter.target(2))
        // The action's stubs read and write it, so the extension can wrap it.
        val read = context.method(CLEAR_MODE, CLEAR_MODE_ACTION_STUB)
        assertEquals(listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.RETURN_OBJECT), read.take(3).map { it.opcode })
        assertEquals(handler, read[0].type())
        assertEquals("$handler->onEnable:$function1", read[1].referenceText())
        val write = context.method(CLEAR_MODE, CLEAR_MODE_SET_ACTION_STUB)
        assertEquals(
            listOf(Opcode.CHECK_CAST, Opcode.CHECK_CAST, Opcode.IPUT_OBJECT, Opcode.RETURN_VOID),
            write.take(4).map { it.opcode },
        )
        assertEquals(listOf(handler, function1), write.take(2).map { it.type() })
        assertEquals("$handler->onEnable:$function1", write[2].referenceText())
        // The extension takes a reel out of clear mode for a pinch through the handler's own turn-off (#744).
        val leave = context.method(CLEAR_MODE, CLEAR_MODE_LEAVE_STUB)
        assertEquals(
            listOf(Opcode.CHECK_CAST, Opcode.CHECK_CAST, Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.RETURN_VOID),
            leave.take(5).map { it.opcode },
        )
        assertEquals(listOf(handler, item, reason), leave.take(3).map { it.type() })
        assertEquals("$handler->dismiss($item$reason)V", leave[3].referenceText())
        assertEquals("the handler, the reel and the reason go in", listOf(0, 1, 2), leave[3].registers())
        val reelId = context.method(CLEAR_MODE, CLEAR_MODE_ID_STUB)
        assertEquals(
            listOf(Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
            reelId.take(4).map { it.opcode },
        )
        assertEquals(item, reelId[0].type())
        assertEquals("$item->getId()$stringType", reelId[1].referenceText())
        // The extension gives a holder its buttons back through the holder's own setter (#740).
        val setChrome = context.method(CLEAR_MODE, CLEAR_MODE_CHROME_STUB)
        assertEquals(
            listOf(Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.RETURN_VOID),
            setChrome.take(3).map { it.opcode },
        )
        assertEquals(holder, setChrome[0].type())
        assertEquals("$holder->updateChrome(F)V", setChrome[1].referenceText())
        assertEquals("the holder and the alpha go in", listOf(0, 1), setChrome[1].registers())
    }

    /** A build the patch can't read fails at patch time, saying what it found, before anything is written. */
    @Test
    fun aBuildThePatchCantReadFailsBeforeAnythingChanges() {
        val noAction = "expected one Function1 run with a constant of $reason, found []"
        val noTurnOn = "$actions has 0 methods taking the reason and reading the reel once, expected one"
        val noSetter = "tells reel holders with 0 alpha setters by type, expected one"
        val noRender = "in a class holding the reel, its state and the handler, found 0"
        val cases = listOf(
            Shape(reasonInApp = false) to "expected one enum naming $CLEAR_MODE_SWIPED_AWAY, found 0",
            Shape(reasonIsEnum = false) to "expected one enum naming $CLEAR_MODE_SWIPED_AWAY, found 0",
            Shape(reasonNamesSwipe = false) to "expected one enum naming $CLEAR_MODE_SWIPED_AWAY, found 0",
            Shape(reasons = 2) to "expected one enum naming $CLEAR_MODE_SWIPED_AWAY, found 2",
            Shape(reasonPublic = false) to "the reason $reason isn't a public enum",
            Shape(callers = 0) to noAction,
            Shape(dismisses = 0) to noAction,
            Shape(twoActions = true) to "found [$handler->onEnable:$function1, $handler->onOther:$function1]",
            Shape(actionFinal = true) to "$handler->onEnable:$function1 isn't a public field of a public class the extension can set",
            Shape(handlerPublic = false) to "$handler->onEnable:$function1 isn't a public field of a public class the extension can set",
            Shape(dismisses = 2) to "$handler has 2 instance (reel, reason) methods, expected one",
            Shape(itemInApp = false) to "the reel $item isn't in the app",
            Shape(itemPublic = false) to "the reel $item isn't public",
            Shape(itemHasId = false) to "has 0 public getId() answering a string, expected one",
            Shape(dismissActions = 0) to "runs 0 actions, expected one",
            Shape(dismissActions = 2) to "runs 2 actions, expected one",
            Shape(dismissHandsReason = false) to "doesn't hand its action what it was called with",
            Shape(dismissEndsAtCall = true) to "ends at its action's call",
            Shape(dismissKeepsResult = true) to "keeps what its action answers",
            Shape(reasonOverwritten = true) to "writes over parameter 1",
            Shape(handlerOverwritten = true) to "writes over this",
            Shape(setups = 0) to "expected one method setting $handler->onEnable:$function1, found 0",
            Shape(setups = 2) to "expected one method setting $handler->onEnable:$function1, found 2",
            Shape(setupSets = 2) to "sets the handler's turn-on action 2 times, expected once",
            Shape(setupEndsAtSet = true) to "ends at setting the handler's turn-on action",
            Shape(jumpToReady = true) to "jumps past its setting of the turn-on action",
            Shape(turnOns = 0) to noTurnOn,
            Shape(turnOns = 2) to "$actions has 2 methods taking the reason and reading the reel once, expected one",
            Shape(pagerReads = 0) to noTurnOn,
            Shape(pagerReads = 2) to noTurnOn,
            Shape(reelTested = false) to "doesn't test the reel for null right after reading it off the pager",
            Shape(jumpToTest = true) to "jumps to its test of the reel",
            Shape(noReelCalls = true) to "does more than return when the pager has no reel",
            Shape(noReelReturns = false) to "doesn't return when the pager has no reel",
            Shape(turnOnInSetup = true) to "two hooks would go in one method",
            Shape(chromes = 0) to noSetter,
            Shape(chromes = 2) to "tells reel holders with 2 alpha setters by type, expected one",
            Shape(chromeTakesAlpha = false) to noSetter,
            Shape(chromeStatic = true) to noSetter,
            Shape(chromeReturns = "Z") to noSetter,
            Shape(chromeEndsAtRead = true) to "ends at reading the alpha it holds",
            Shape(alphaReads = 0) to "reads the alpha it holds 0 times, expected once",
            Shape(alphaReads = 2) to "reads the alpha it holds 2 times, expected once",
            Shape(alphaKept = false) to "doesn't keep the alpha it holds",
            Shape(jumpToHold = true) to "jumps past its read of the alpha it holds",
            Shape(alphaHigh = true) to "keeps the alphas in v18 and v1, which the hook's call can't name",
            Shape(askedOverwritten = true) to "ReelHolder;->updateChrome writes over parameter 0",
            Shape(holderOverwritten = true) to "ReelHolder;->updateChrome writes over this",
            Shape(chromePublic = false) to "isn't public, so the extension can't give a reel its buttons back",
            Shape(holderPublic = false) to "isn't public, so the extension can't give a reel its buttons back",
            Shape(alphaStored = false) to "doesn't store the alpha it was asked for",
            Shape(pages = 0) to "expected one method loading \"$REEL_PAGE_SELECTED_TRACE\", found 0",
            Shape(pages = 2) to "expected one method loading \"$REEL_PAGE_SELECTED_TRACE\", found 2",
            Shape(pageTakesInts = false) to "isn't an instance (int, int) method returning nothing",
            Shape(scrollStates = 0) to "expected one method loading \"$REEL_SCROLL_STATE_TRACE\", found 0",
            Shape(scrollStates = 2) to "expected one method loading \"$REEL_SCROLL_STATE_TRACE\", found 2",
            Shape(scrollTakesState = false) to "isn't an instance method taking the scroll state",
            Shape(stateInApp = false) to "the scroll state $scrollState isn't in the app",
            Shape(stateIsEnum = false) to "the scroll state $scrollState isn't an enum",
            Shape(stateNamesIdle = false) to "the scroll state $scrollState doesn't name $REEL_AT_REST",
            Shape(viewPagerReads = 0) to "reads the pager 0 times, expected once",
            Shape(viewPagerReads = 2) to "reads the pager 2 times, expected once",
            Shape(settleEndsAtRead = true) to "ends at reading the pager",
            Shape(jumpToSettle = true) to "jumps past its read of the pager",
            Shape(settleHigh = true) to "keeps the pager and the state in v1 and v17, which the hook's call can't name",
            Shape(stateOverwritten = true) to "PagerListener;->onScrollStateChanged writes over parameter 0",
            Shape(flagNames = 0) to "expected one reel state naming its clear mode flag, found 0",
            Shape(flagNames = 2) to "names the clear mode flag 2 times, expected once",
            Shape(flagFromCall = true) to "move-result, not a field it read",
            Shape(flagJump = true) to "jumps between reading the clear mode flag and appending it",
            Shape(flagOtherClass = true) to "appends Lfixture/OtherState;'s flag, not its own",
            Shape(nameThenOther = true) to "names something else before appending the clear mode flag",
            Shape(flagAppended = false) to "appends no yes or no after naming the clear mode flag",
            Shape(flagUnfilled = true) to "appends the clear mode flag from a register nothing filled",
            Shape(flagFieldMissing = true) to "$reelState has no boolean field fullscreen",
            Shape(buttonReels = 0) to noRender,
            Shape(buttonTakesScope = false) to noRender,
            Shape(buttonReels = 2) to "holds the reel in 2 fields, expected one",
            Shape(buttonLocals = false) to "has no local register for the hook",
            Shape(stubs = false) to "has no static $stringType $CLEAR_MODE_ID_STUB(",
        )
        for ((shape, expected) in cases) {
            val classes = classes(shape)
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) { keepClearMode() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            assertTrue("$expected: ${failure.message}", failure.message!!.startsWith("Clean up Reels: Keep clear mode on: "))
            val written = context.written(classes)
            assertTrue("$expected: something was written to $written", written.isEmpty())
            val stubs = context.classDefBy(CLEAR_MODE).methods.filter {
                it.name in setOf(
                    CLEAR_MODE_ENTER_STUB, CLEAR_MODE_ID_STUB, CLEAR_MODE_ACTION_STUB, CLEAR_MODE_SET_ACTION_STUB, CLEAR_MODE_CHROME_STUB,
                    CLEAR_MODE_LEAVE_STUB,
                )
            }
            assertTrue("$expected: a stub was filled", stubs.none { stub -> stub.code().any { it.opcode == Opcode.CHECK_CAST } })
        }
    }

    /**
     * An exit button whose buzz can't be told apart or hooked (#480) leaves Don't vibrate in clear
     * mode out and nothing else: every other hook goes in, and the render buzzes as Instagram has it.
     * A buzz three calls down isn't one.
     */
    @Test
    fun aBuzzThePatchCantPlaceLeavesOnlyItsHookOut() {
        for ((shape, what) in listOf(
            Shape(buzzes = 0) to "no buzz",
            Shape(buzzes = 2) to "two buzzes",
            Shape(jumpToBuzz = true) to "a jump onto the buzz",
            Shape(buzzBusy = true) to "no free local",
            Shape(buzzDeep = true) to "a buzz too deep",
        )) {
            val classes = classes(shape)
            val context = PatchContexts.of(classes)
            val stock = classes.single { it.type == button }.methods.single().implementation!!.instructions.toList()

            keepClearMode()

            val written = context.written(classes)
            for (method in listOf("dismiss", "enabled", "onPageSelected", "updateChrome", "onScrollStateChanged", "setup", "build")) {
                assertTrue("$what: $method has no hook: $written", method in written)
            }
            val render = context.method(button, "render")
            assertCall("$what: the exit button's hook", render[2], CLEAR_MODE_BUILT, listOf(0))
            assertTrue("$what: the buzz was hooked", render.none { it.referenceText() == CLEAR_MODE_QUIET })
            assertEquals("$what: the render changed past its first hook", stock.map { it.opcode }, render.drop(3).map { it.opcode })
        }
    }

    /**
     * A seek bar row builder the patch can't place the scrubber's hook in leaves that hook out and
     * nothing else (#277): the builder says why, every other hook goes in, and the builder is as
     * Instagram has it, so a long reel in clear mode keeps its seek bar.
     */
    @Test
    fun aSeekBarRowBuilderThePatchCantPlaceLeavesOnlyItsHookOut() {
        for ((shape, why) in listOf(
            Shape(builders = 0) to "0 static methods build a row under \"$SCRUBBER_ROW_TRANSITION\" from the reel and a row state, expected one",
            Shape(builders = 2) to "2 static methods build a row under \"$SCRUBBER_ROW_TRANSITION\"",
            Shape(rowReelStates = 2) to "the row state $rowState holds 2 reel states, expected one",
            Shape(flagPrivate = true) to "can't read $reelState->fullscreen:Z",
            Shape(reelStatePrivate = true) to "can't read $rowState->reel:$reelState",
            Shape(farState = true) to "can't read Lfixture/far/ReelState;->fullscreen:Z",
            Shape(childTakesState = false) to "makes 0 components from the row's state, expected the scrubber alone",
            Shape(scrubbersMade = 2) to "makes 2 components from the row's state, expected the scrubber alone",
            Shape(scrubberAdded = false) to "adds the scrubber to no list",
            Shape(jumpToAdd = true) to "doesn't add the scrubber in a straight line after making it",
            Shape(builderEndsAtAdd = true) to "ends at its add of the scrubber",
            Shape(addAnswered = true) to "reads what its add of the scrubber answers",
            Shape(builderLocalsFree = false) to "has 0 local register(s) up to v15 that nothing reads",
        )) {
            val classes = classes(shape)
            val context = PatchContexts.of(classes)
            val stock = classes.single { it.type == row }.methods.map { method -> method.code().map { it.opcode } }
            val refused = assertThrows(why, PatchException::class.java) { findScrubberAdd(item) }
            assertTrue("$why: ${refused.message}", refused.message!!.contains(why))

            keepClearMode()

            val written = context.written(classes)
            for (method in listOf("dismiss", "enabled", "onPageSelected", "render", "updateChrome", "onScrollStateChanged", "setup")) {
                assertTrue("$why: $method has no hook: $written", method in written)
            }
            val now = context.classDefBy(row).methods.map { method -> method.code().map { it.opcode } }
            assertEquals("$why: the builder changed", stock, now)
        }
    }

    /**
     * The hooks go in by the index the find phase read. A method that grew between the two would take
     * its hook in the wrong place, so the patch stops instead.
     */
    @Test
    fun aMethodChangedAfterItsPlaceWasFoundStopsThePatch() {
        for (changed in listOf(
            handler to "dismiss", actions to "enabled", holder to "updateChrome", listener to "onScrollStateChanged",
            actions to "setup", button to "render", row to "build",
        )) {
            val classes = classes()
            val context = PatchContexts.of(classes)
            val found = findClearMode()
            context.mutableClassDefBy(changed.first).methods.single { it.name == changed.second }.addInstructions(0, "nop")

            val failure = assertThrows(changed.second, PatchException::class.java) { applyClearMode(found) }

            assertTrue("${changed.second}: ${failure.message}", failure.message!!.contains("changed after its hook's place was found"))
            val written = context.written(classes)
            assertTrue("${changed.second}: something was written to $written", written.isEmpty())
        }
    }

    /**
     * In each declared build every hook goes where the stand-ins put it: after the action's call in
     * the handler's turn-off, in front of the viewer's own test of the pager's reel, first thing in
     * the pager listener's page report and the exit button's render, in front of the seek bar row
     * builder's add of the scrubber, right after the reel holder's chrome setter reads the alpha it
     * holds, right after the pager listener's scroll state change reads the pager, and right after
     * the viewer's setup gives the handler its turn-on action. The stubs run, read and write the
     * handler's action.
     */
    @Test
    fun eachDeclaredBuildGetsEveryHook() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name, declared = true)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildGetsEveryHookToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name, declared = false)
    }

    /**
     * [bundle]'s build by the strings it keeps: the reason naming the swipe away, the reel state naming
     * its clear mode flag, and the pager listener's two traces. The slice carries those, every class
     * reading the reason's constants or taking the reason, every class holding the reel state, every
     * class touching the handler's fields, and the types the hooks' methods tell apart or call.
     */
    private fun builds(bundle: File, label: String, declared: Boolean) {
        val name = label
        val loading = FixtureDex.classesLoadingAny(
            bundle, setOf(CLEAR_MODE_SWIPED_AWAY, CLEAR_MODE_FLAG_NAME, REEL_PAGE_SELECTED_TRACE, REEL_SCROLL_STATE_TRACE),
        )
        val byType = loading.associateBy { it.type }
        val reasonType = loading.single { reason ->
            reason.superclass == "Ljava/lang/Enum;" && reason.methods.any { it.name == "<clinit>" && FixtureDex.loads(it, CLEAR_MODE_SWIPED_AWAY, byType) }
        }.type
        val stateType = loading.single { state ->
            state.methods.any { it.name == "toString" && FixtureDex.loads(it, CLEAR_MODE_FLAG_NAME, byType) }
        }.type
        val near = walk(bundle, setOf(reasonType, stateType)) { classDef ->
            classDef.fields.any { it.type == stateType } || classDef.methods.any { method ->
                method.parameterTypes.any { it.toString() == reasonType } ||
                    method.code().any { (it as? ReferenceInstruction)?.reference.let { ref -> ref is FieldReference && ref.definingClass == reasonType } }
            }
        }
        // Each class with an action and a turn-off taking the reason may be the handler.
        val handlers = near.filter { holder ->
            holder.instanceFields.any { it.type == function1 } && holder.methods.any { method ->
                method.returnType == "V" && method.parameterTypes.size == 2 && method.parameterTypes[1].toString() == reasonType
            }
        }
        val handlerTypes = handlers.map { it.type }.toSet()
        assertTrue("$name: no class may be the handler", handlerTypes.isNotEmpty())
        val items = handlers.flatMap { it.methods }.filter { it.parameterTypes.size == 2 && it.parameterTypes[1].toString() == reasonType }
            .map { it.parameterTypes[0].toString() }
        // The types the handler holds besides its turn-on action, and every type the exit button holds, the reel among them.
        val heldTypes = handlers.flatMap { it.instanceFields }.map { it.type }.filter { it != function1 } +
            near.filter { holder -> holder.instanceFields.any { it.type == stateType } && holder.instanceFields.any { it.type in handlerTypes } }
                .flatMap { it.instanceFields }.map { it.type }
        val takingReason = near.flatMap { it.methods }.filter { method -> method.parameterTypes.any { it.toString() == reasonType } }
        val tagged = takingReason.flatMap { it.code() }.filter { it.opcode == Opcode.INSTANCE_OF }.mapNotNull { it.type() }
        val scrollStates = loading.flatMap { it.methods }.filter { FixtureDex.loads(it, REEL_SCROLL_STATE_TRACE, byType) }
            .flatMap { it.parameterTypes.map(Any::toString) }
        val buttons = near.filter { holder -> holder.instanceFields.any { it.type == stateType } && holder.instanceFields.any { it.type in handlerTypes } }
        val called = buttons.flatMap { it.methods }.flatMap { it.code() }.mapNotNull { it.methodRef()?.definingClass }.filter { it.startsWith("LX/") }
        val touching = walk(bundle, handlerTypes) { classDef ->
            classDef.methods.any { method ->
                method.code().any { (it as? ReferenceInstruction)?.reference.let { ref -> ref is FieldReference && ref.definingClass in handlerTypes } }
            }
        }
        val known = (loading + near + touching).mapTo(HashSet()) { it.type }
        val types = (items + heldTypes + handlerTypes + tagged + scrollStates + called).filter { it.startsWith("L") && it !in known }.toSet()
        // Pinch for clear mode's pinch listener, the one whose scale end logs a pinch.
        val pinchListeners = FixtureDex.classesLoading(bundle, PINCH_TO_ZOOM)
        assertTrue("$name: nothing loads $PINCH_TO_ZOOM", pinchListeners.isNotEmpty())
        // The seek bar row's builder: the static methods loading the row's transition key, what
        // they take, the row's state among it, and what they make, the scrubber among it.
        val rowBuilders = FixtureDex.classesLoading(bundle, SCRUBBER_ROW_TRANSITION)
        val rowBuildersByType = rowBuilders.associateBy { it.type }
        val rowBuilderMethods = rowBuilders.flatMap { it.methods }.filter {
            AccessFlags.STATIC.isSet(it.accessFlags) && FixtureDex.loads(it, SCRUBBER_ROW_TRANSITION, rowBuildersByType)
        }
        assertTrue("$name: no static method loads the seek bar row's key", rowBuilderMethods.isNotEmpty())
        val rowTypes = rowBuilderMethods.flatMap { method ->
            method.parameterTypes.map(Any::toString) + method.code().filter { it.opcode == Opcode.NEW_INSTANCE }.mapNotNull { it.type() }
        }.filterTo(HashSet()) { it.startsWith("LX/") }
        val sliced = (loading + near + touching + rowBuilders + pinchListeners + FixtureDex.classes(bundle, types + rowTypes).values)
            .distinctBy { it.type }
        val classes = FixtureDex.withStringPools(bundle, sliced).distinctBy { it.type } +
            ExtensionDex.classDef(CLEAR_MODE) + ExtensionDex.classDef(MUTE_ICON_TYPE) + ExtensionDex.classDef(REEL_PINCH_CLEAR_MODE)
        val context = PatchContexts.of(classes.distinctBy { it.type })

        val found = findClearMode()
        // Clean up Reels finds the pinch's places before Keep clear mode on changes anything.
        val pinch = findPinchClearMode(found)
        // The reel's render builds the row through the row's own static builder, and the hook goes in there.
        val scrubberAdd = found.scrubberAdd ?: throw AssertionError("$name: the seek bar row's builder wasn't found")
        val rowBuilder = scrubberAdd.method
        assertTrue(
            "$name: the row's builder isn't a static method loading the row's key",
            rowBuilderMethods.any { it.definingClass == rowBuilder.definingClass && it.name == rowBuilder.name },
        )
        val stockRowBuilder = rowBuilder.code()
        assertEquals("$name: the reason is the one naming the swipe away", reasonType, found.reason)
        val handlerType = found.handler
        val itemType = found.item
        val action = found.action
        assertEquals("$name: the action is the handler's own", handlerType, action.substringBefore("->"))
        assertEquals("$name: the action is a Function1", function1, action.substringAfter(":"))
        val actionName = action.substringAfter("->").substringBefore(":")
        // The handler's callers run the action themselves, with one of the reason's constants.
        val runs = classes.flatMap { it.methods }.filter { method ->
            val code = method.code()
            code.any { it.opcode == Opcode.IGET_OBJECT && it.referenceText() == action } &&
                code.any { it.opcode == Opcode.SGET_OBJECT && (it as ReferenceInstruction).reference.let { ref -> ref is FieldReference && ref.definingClass == reasonType } } &&
                code.any { it.methodRef()?.let { call -> call.definingClass == function1 && call.name == "invoke" } == true }
        }
        assertTrue("$name: nothing runs the handler's action with a reason", runs.isNotEmpty())
        assertTrue("$name: the paged report doesn't load its trace", FixtureDex.loads(found.paged, REEL_PAGE_SELECTED_TRACE, byType))
        assertTrue("$name: the scroll state change doesn't load its trace", FixtureDex.loads(found.scrolled, REEL_SCROLL_STATE_TRACE, byType))
        assertTrue("$name: the viewer's turn-on doesn't take the reason", reasonType in found.enabled.parameterTypes.map(Any::toString))
        assertEquals("$name: the exit button isn't one of the classes holding the reel state", true, found.button.definingClass in buttons.map { it.type })

        keepClearMode()

        sharedHooks(
            context, name, declared,
            Sites(found.dismiss, found.enabled, found.paged, found.button, found.chrome, found.scrolled, found.setup),
            handlerType, itemType, actionName,
        )

        // The seek bar's hook goes into the row's builder alone.
        val patched = classes.map { it.type }.distinct().flatMap { type -> context.classDefBy(type).methods.toList() }
        val asking = patched.filter { method -> method.code().any { it.referenceText() == CLEAR_MODE_SCRUBBER } }
        assertEquals(
            "$name: the methods asking about the seek bar",
            listOf("${rowBuilder.definingClass}->${rowBuilder.name}"), asking.map { "${it.definingClass}->${it.name}" },
        )
        scrubberAddHook(name, scrubberAdd, stockRowBuilder, context.now(rowBuilder), stateType)

        // The stubs run the action the handler's callers run, and read and write it for the extension.
        val enter = context.method(CLEAR_MODE, CLEAR_MODE_ENTER_STUB)
        assertEquals(
            "$name: the turn-on stub",
            listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.IF_EQZ, Opcode.INVOKE_INTERFACE, Opcode.RETURN_VOID),
            enter.take(5).map { it.opcode },
        )
        assertEquals("$name: the turn-on stub casts to the handler", handlerType, enter[0].type())
        assertEquals("$name: the turn-on stub reads the action", action, enter[1].referenceText())
        assertEquals("$name: the turn-on stub runs it", "$function1->invoke($anyType)$anyType", enter[3].referenceText())
        assertEquals("$name: the turn-on stub runs it with the reason", listOf(0, 1), enter[3].registers())
        assertEquals("$name: no action skips the run", 4, enter.target(2))
        val read = context.method(CLEAR_MODE, CLEAR_MODE_ACTION_STUB)
        assertEquals("$name: the action stub", listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.RETURN_OBJECT), read.take(3).map { it.opcode })
        assertEquals("$name: the action stub reads the action", action, read[1].referenceText())
        val write = context.method(CLEAR_MODE, CLEAR_MODE_SET_ACTION_STUB)
        assertEquals(
            "$name: the set action stub",
            listOf(Opcode.CHECK_CAST, Opcode.CHECK_CAST, Opcode.IPUT_OBJECT, Opcode.RETURN_VOID),
            write.take(4).map { it.opcode },
        )
        assertEquals("$name: the set action stub casts to the handler", handlerType, write[0].type())
        assertEquals("$name: the set action stub casts the action", function1, write[1].type())
        assertEquals("$name: the set action stub writes the action", action, write[2].referenceText())
        val reelId = context.method(CLEAR_MODE, CLEAR_MODE_ID_STUB)
        assertEquals("$name: the stub reads the reel's id", "$itemType->getId()$stringType", reelId[1].referenceText())

        pinchHooks(context, name, pinch, found.button, itemType)
        exitRenderRulesPick(bundle, name, found.button)
    }

    /**
     * What the exit button render's rules in scripts/injected-mutation-contracts.txt pick on
     * [bundle]'s build, an instance method taking one Redex object and answering one that loads the
     * icon and makes an OvalShape, is the render the patch hooks and nothing else in the APK, and the
     * file holds Hide the exit button in clear mode's two rules there: its icon once, its circle and
     * tap at two sites (#744).
     */
    private fun exitRenderRulesPick(bundle: File, name: String, render: Method) {
        val picked = FixtureDex.methodsWhere(bundle, { dex -> dex.stringSection.any { it == OVAL_SHAPE } }) { method ->
            val code = method.code()
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.size == 1 &&
                method.parameterTypes.single().startsWith("LX/") && method.returnType.startsWith("LX/") &&
                code.any { (it as? NarrowLiteralInstruction)?.narrowLiteral == EXIT_ICON_ID } &&
                code.any { it.referenceText() == "$OVAL_SHAPE-><init>()V" }
        }.map { "${it.definingClass}->${it.name}" }
        assertEquals("$name: the exit button rules pick the hooked render alone", listOf("${render.definingClass}->${render.name}"), picked)
        // The rules DexDiff holds this build to, scoped ones included (048 and 049 leave the button out).
        val contracts = ContractRules.holdingOn(ContractRules.versionCodeOf(name))
        val held = "in instance (LX/*;)LX/*;"
        val holding = "holding const:0x7f08110d $OVAL_SHAPE-><init>()V"
        for (rule in listOf("once-call $CLEAR_MODE_EXIT_ICON $held $holding", "once-call $CLEAR_MODE_EXIT_PART $held sites 2 $holding")) {
            assertTrue("$name: no rule: $rule", rule in contracts)
        }
    }

    /**
     * Pinch for clear mode (#744) from 459: the pinch listener, a SimpleOnGestureListener that is
     * also its scale detector's listener and whose scale end logs a pinch, holds the reel Keep clear
     * mode on found in one field, and its scale end hands that reel to [PINCH_CLEAR_MODE_SCALED]
     * first thing, read into its first local from `this`. Nothing else in the scale end changes. In
     * the exit button's render, which Keep clear mode on hooked first, the icon's drawable goes
     * through [CLEAR_MODE_EXIT_ICON] right before the icon's call, and the circle and the tap each go
     * through [CLEAR_MODE_EXIT_PART] right after their move-results, with the modifier they were
     * handed, cast back. Nothing else in the render moves.
     */
    private fun pinchHooks(
        context: BytecodePatchContext,
        name: String,
        found: PinchClearModeHooks,
        button: Method,
        itemType: String,
    ) {
        val listener = context.classDefBy(found.listener)
        assertEquals("$name: the pinch listener is a gesture listener", "Landroid/view/GestureDetector\$SimpleOnGestureListener;", listener.superclass)
        assertTrue("$name: and its scale detector's", "Landroid/view/ScaleGestureDetector\$OnScaleGestureListener;" in listener.interfaces.map(Any::toString))
        assertEquals("$name: its field holds the reel", itemType, found.item.type)
        assertEquals("$name: the field is the listener's own", found.listener, found.item.definingClass)
        assertEquals("$name: the exit button is Keep clear mode on's", "$button", "${found.button}")
        val first = found.parts ?: throw AssertionError("$name: the exit button's parts weren't found")
        val scaleEnd = {
            context.mutableClassDefBy(found.listener).methods.single {
                it.name == "onScaleEnd" && it.parameterTypes.map(Any::toString) == listOf("Landroid/view/ScaleGestureDetector;")
            }
        }
        val stockEnd = scaleEnd().code()
        val endRegisters = scaleEnd().implementation!!.registerCount
        val renderMethod = {
            context.mutableClassDefBy(button.definingClass).methods.single {
                it.name == button.name && it.returnType == button.returnType &&
                    it.parameterTypes.map(Any::toString) == button.parameterTypes.map(Any::toString)
            }
        }
        val render = { renderMethod().code() }
        val before = render()
        // Keep clear mode on went into this render first and moved its places, so they're read again
        // from the hooked render, the way the patch reads them.
        val parts = renderMethod().exitButtonParts()
        assertTrue("$name: the exit button kept its registers through Keep clear mode on", parts.sameShape(first))
        assertEquals("$name: the icon's call", EXIT_BUTTON_DRAWABLE, before[parts.icon].methodRef()?.parameterTypes?.first()?.toString())
        assertEquals("$name: the tap's answer is what the icon gets", parts.tapAnswer, before[parts.icon].registers()[1])
        assertEquals("$name: the tap's move-result", parts.tapAnswer, (before[parts.tap + 1] as OneRegisterInstruction).registerA)
        assertEquals("$name: the circle's move-result", parts.circleAnswer, (before[parts.circle + 1] as OneRegisterInstruction).registerA)

        PatchContexts.on(context) { pinchClearMode(found) }

        val end = scaleEnd().code()
        assertEquals("$name: three instructions go first into the scale end", stockEnd.size + 3, end.size)
        assertEquals("$name: `this` moved into the first local", Opcode.MOVE_OBJECT_FROM16, end[0].opcode)
        assertEquals("$name: from `this`", listOf(0, endRegisters - 2), (end[0] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) })
        assertEquals("$name: the reel read from the listener", Opcode.IGET_OBJECT, end[1].opcode)
        assertEquals("$name: from its field", found.itemField, end[1].referenceText())
        assertEquals("$name: into the first local", listOf(0, 0), (end[1] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) })
        assertCall("$name: the pinch hook", end[2], PINCH_CLEAR_MODE_SCALED, listOf(0))
        assertEquals("$name: nothing else in the scale end changes", stockEnd.map { it.opcode }, end.drop(3).map { it.opcode })

        val after = render()
        assertEquals("$name: eight instructions go into the render", before.size + 8, after.size)
        val icons = after.indices.filter { after[it].referenceText() == CLEAR_MODE_EXIT_ICON }
        assertEquals("$name: one icon hook", 1, icons.size)
        val icon = icons.single()
        assertEquals("$name: the icon hook takes the icon's drawable", listOf(parts.iconDrawable), after[icon].registers())
        assertEquals("$name: and answers into it", parts.iconDrawable, (after[icon + 1] as OneRegisterInstruction).registerA)
        assertEquals("$name: right before the icon's call", "${before[parts.icon].methodRef()}", "${after[icon + 2].methodRef()}")
        val kept = after.indices.filter { after[it].referenceText() == CLEAR_MODE_EXIT_PART }
        assertEquals("$name: the circle and the tap", 2, kept.size)
        val (circle, tap) = kept
        assertEquals("$name: the circle's hook right after its move-result", "${before[parts.circle].methodRef()}", "${after[circle - 2].methodRef()}")
        assertCall("$name: the circle's hook", after[circle], CLEAR_MODE_EXIT_PART, listOf(parts.circleBefore, parts.circleAnswer))
        assertEquals("$name: the tap's hook right after its move-result", "${before[parts.tap].methodRef()}", "${after[tap - 2].methodRef()}")
        assertCall("$name: the tap's hook", after[tap], CLEAR_MODE_EXIT_PART, listOf(parts.tapBefore, parts.tapAnswer))
        assertEquals("$name: the tap's hook goes before the icon's", icon - 3, tap)
        for ((at, answer) in listOf(circle to parts.circleAnswer, tap to parts.tapAnswer)) {
            assertEquals("$name: the part's answer", Opcode.MOVE_RESULT_OBJECT, after[at + 1].opcode)
            assertEquals("$name: into the part's register", answer, (after[at + 1] as OneRegisterInstruction).registerA)
            assertEquals("$name: cast back", Opcode.CHECK_CAST, after[at + 2].opcode)
            assertEquals("$name: to the modifier", parts.modifier, after[at + 2].type())
        }
        val unhooked = after.filterIndexed { at, _ -> at !in (icon..icon + 1) && at !in (circle..circle + 2) && at !in (tap..tap + 2) }
        assertEquals("$name: nothing else in the render changes", before.map { it.opcode }, unhooked.map { it.opcode })
    }

    /** Hide the exit button in clear mode (#744): every hook it and Pinch for clear mode write is in the extension, public and static. */
    @Test
    fun thePinchHooksAreInTheExtension() {
        val declared = ExtensionDex.classDef(REEL_PINCH_CLEAR_MODE).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(PINCH_CLEAR_MODE_SCALED, CLEAR_MODE_EXIT_ICON, CLEAR_MODE_EXIT_PART, PINCH_CLEAR_MODE_TOUCH)) {
            assertTrue("$hook is not in the extension: $declared", hook in declared)
        }
    }

    /** A render shaped like 456's exit button, with [tapAnswer] and the instructions in [between] the tap and the icon. */
    private fun exitRender(tapAnswer: Int = 4, between: String = "", icons: Int = 1, jumpToIcon: Boolean = false): Method {
        val shapes = "Lfixture/Shapes;"
        val modifier = "Lfixture/Modifier;"
        val drawable = EXIT_BUTTON_DRAWABLE
        return method(button, "render", listOf(modifier), "Lfixture/Node;", 9, """
            const/4 v0, 0x0
            const/4 v1, 0x0
            const/4 v2, 0x0
            ${if (jumpToIcon) "if-eqz v0, :icon" else "nop"}
            invoke-static { v2, v8 }, $shapes->circle($drawable$modifier)$modifier
            move-result-object v3
            invoke-static { v3, v0 }, $shapes->tap(${modifier}Lkotlin/jvm/functions/Function1;)$modifier
            move-result-object v$tapAnswer
            $between
            :icon
            ${"invoke-static { v1, v$tapAnswer }, $shapes->icon($drawable$modifier)Lfixture/Node;\n".repeat(icons)}
            move-result-object v5
            return-object v5
        """)
    }

    /** The exit button's parts are read where 456 has them, and a render shaped any other way is refused. */
    @Test
    fun theExitButtonsPartsAreFoundOnlyWhereTheyFit() {
        val parts = exitRender().exitButtonParts()
        assertEquals("the icon", 8, parts.icon)
        assertEquals("its drawable", 1, parts.iconDrawable)
        assertEquals("the circle", 4, parts.circle)
        assertEquals("its answer", 3, parts.circleAnswer)
        assertEquals("the modifier handed to it", 8, parts.circleBefore)
        assertEquals("the tap", 6, parts.tap)
        assertEquals("its answer", 4, parts.tapAnswer)
        assertEquals("the modifier handed to it", 3, parts.tapBefore)
        assertEquals("Lfixture/Modifier;", parts.modifier)
        for ((render, why) in listOf(
            exitRender(tapAnswer = 3) to "writes a modifier over the one it was handed",
            exitRender(between = "move-object v4, v3") to "doesn't get its modifier straight from the call adding its tap",
            exitRender(icons = 2) to "expected one call building the exit button's icon, found 2",
            exitRender(jumpToIcon = true) to "jumps into a place a hook goes",
        )) {
            val refused = assertThrows(PatchException::class.java) { render.exitButtonParts() }
            assertTrue("${refused.message} isn't why: $why", refused.message!!.contains(why))
        }
    }

    /** The methods Keep clear mode on hooks in a build. */
    private class Sites(
        val dismiss: Method,
        val enabled: Method,
        val paged: Method,
        val render: Method,
        val chrome: Method,
        val scrolled: Method,
        val setup: Method,
    )

    /**
     * The hooks every build gets, where each goes: after the action's
     * call in the handler's turn-off, in front of the viewer's own test of the pager's reel, first
     * thing in the page report and the exit button's render, with the speaker in clear mode in the
     * render's row, right after the chrome setter reads the alpha it holds, right after the scroll
     * state change reads the pager, and right after the setup gives the handler its [action].
     */
    private fun sharedHooks(
        context: BytecodePatchContext,
        name: String,
        declared: Boolean,
        sites: Sites,
        handlerType: String,
        itemType: String,
        action: String,
    ) {
        val after = { method: Method -> context.now(method) }
        val dismiss = sites.dismiss
        val enabled = sites.enabled
        val paged = sites.paged
        val render = sites.render
        val chrome = sites.chrome
        val scrolled = sites.scrolled
        val setup = sites.setup

        // The turn-off: this, the reel and the reason, right after the action's call, and the branch
        // around a missing action lands past the hook.
        val newDismiss = after(dismiss)
        assertEquals("$name: the turn-off grew", dismiss.code().size + 1, newDismiss.size)
        val left = newDismiss.indexOfFirst { it.referenceText() == CLEAR_MODE_LEFT }
        val dismissThis = dismiss.implementation!!.registerCount - 3
        assertEquals(
            "$name: the turn-off hands over this, the reel and the reason",
            listOf(dismissThis, dismissThis + 1, dismissThis + 2),
            newDismiss[left].registers(),
        )
        assertEquals("$name: the turn-off's action comes just before", "invoke", newDismiss[left - 1].methodRef()?.name)
        assertEquals("$name: a missing action skips the turn-off's hook", left + 1, newDismiss.target(newDismiss.indexOfFirst { it.opcode == Opcode.IF_EQZ }))
        // The extension takes a reel out of clear mode for a pinch through that same turn-off (#744).
        val reasonType = dismiss.parameterTypes[1].toString()
        val leave = context.method(CLEAR_MODE, CLEAR_MODE_LEAVE_STUB)
        assertEquals(
            "$name: the leave stub",
            listOf(Opcode.CHECK_CAST, Opcode.CHECK_CAST, Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.RETURN_VOID),
            leave.take(5).map { it.opcode },
        )
        assertEquals("$name: the leave stub casts", listOf(handlerType, itemType, reasonType), leave.take(3).map { it.type() })
        assertEquals("$name: the leave stub runs the turn-off", "$handlerType->${dismiss.name}($itemType$reasonType)V", leave[3].referenceText())
        assertEquals("$name: with the handler, the reel and the reason", listOf(0, 1, 2), leave[3].registers())

        // The viewer's turn-on: the reel read off the pager goes through the extension and comes back
        // in the same register, cast to the reel, in front of Instagram's own test, and no reel only returns.
        val newEnabled = after(enabled)
        assertEquals("$name: the viewer's turn-on grew", enabled.code().size + 3, newEnabled.size)
        val asked = newEnabled.indexOfFirst { it.referenceText() == CLEAR_MODE_CURRENT }
        assertEquals("$name: the pager's reel is read just before", itemType, newEnabled[asked - 2].methodRef()?.returnType)
        assertEquals("$name: the read is kept", Opcode.MOVE_RESULT_OBJECT, newEnabled[asked - 1].opcode)
        val reel = (newEnabled[asked - 1] as OneRegisterInstruction).registerA
        assertEquals("$name: the reel handed over is the pager's", listOf(reel), newEnabled[asked].registers())
        assertEquals("$name: the answer is kept", Opcode.MOVE_RESULT_OBJECT, newEnabled[asked + 1].opcode)
        assertEquals("$name: the answer goes where the reel was", reel, (newEnabled[asked + 1] as OneRegisterInstruction).registerA)
        assertEquals("$name: the answer is cast back", Opcode.CHECK_CAST, newEnabled[asked + 2].opcode)
        assertEquals("$name: the answer is cast to the reel", itemType, newEnabled[asked + 2].type())
        assertEquals("$name: the cast is on the reel's register", reel, (newEnabled[asked + 2] as OneRegisterInstruction).registerA)
        assertEquals("$name: Instagram's own test follows", Opcode.IF_EQZ, newEnabled[asked + 3].opcode)
        assertEquals("$name: the test is of the answer", reel, (newEnabled[asked + 3] as OneRegisterInstruction).registerA)
        val withoutReel = newEnabled.drop(newEnabled.target(asked + 3)).takeWhile { it.opcode !in setOf(Opcode.RETURN_VOID, Opcode.RETURN, Opcode.RETURN_OBJECT, Opcode.RETURN_WIDE) }
        assertTrue("$name: no reel does more than return", withoutReel.none { it.methodRef() != null || it is OffsetInstruction })

        val newPaged = after(paged)
        assertEquals("$name: the page report grew", paged.code().size + 1, newPaged.size)
        assertEquals("$name: the page report's first instruction", CLEAR_MODE_PAGED, newPaged[0].referenceText())

        // The exit button: its own reel, read off this into the first local, first thing.
        val newRender = after(render)
        assertEquals("$name: the exit button's render grew", render.code().size + 6, newRender.size)
        assertEquals("$name: the render's first instruction", Opcode.MOVE_OBJECT_FROM16, newRender[0].opcode)
        assertEquals("$name: this is what the reel is read from", render.implementation!!.registerCount - 2, (newRender[0] as TwoRegisterInstruction).registerB)
        val reelField = (newRender[1] as ReferenceInstruction).reference as FieldReference
        assertEquals("$name: the reel is the exit button's own", render.definingClass, reelField.definingClass)
        assertEquals("$name: the field holds a reel", itemType, reelField.type)
        assertEquals("$name: the exit button's hook", CLEAR_MODE_BUILT, newRender[2].referenceText())
        assertEquals("$name: the reel handed over is the one read", listOf(0), newRender[2].registers())
        // Its buzz (#480): asked about once, into a local, and a yes skips the one call to the haptics helper.
        val quiet = newRender.indexOfFirst { it.referenceText() == CLEAR_MODE_QUIET }
        assertEquals("$name: the render asks about its buzz once", 1, newRender.count { it.referenceText() == CLEAR_MODE_QUIET })
        val quietLocal = (newRender[quiet + 1] as OneRegisterInstruction).registerA
        assertEquals("$name: the answer is kept", Opcode.MOVE_RESULT, newRender[quiet + 1].opcode)
        assertTrue("$name: the answer is in a local", quietLocal < render.implementation!!.registerCount - 2)
        assertEquals("$name: the answer is tested", Opcode.IF_NEZ, newRender[quiet + 2].opcode)
        assertEquals("$name: the test is of the answer", quietLocal, (newRender[quiet + 2] as OneRegisterInstruction).registerA)
        val buzz = newRender[quiet + 3].methodRef()
        assertEquals("$name: the buzz answers nothing", "V", buzz?.returnType)
        assertTrue("$name: the buzz is the haptics helper's", context.classDefBy(buzz!!.definingClass).fields.any { it.type == VIBRATOR })
        assertEquals("$name: a yes skips the buzz alone", quiet + 4, newRender.target(quiet + 2))

        // The speaker in clear mode (#608): with the list the render hands its row, right after its
        // last add to it and right before the row is built. Another build may be left without it.
        val rowAdd = runCatching { PatchContexts.on(context) { findClearModeRowAdd() } }
        if (declared || rowAdd.isSuccess) {
            val (_, rowAt, rowList) = rowAdd.getOrThrow()
            PatchContexts.on(context) { addMuteButtonToClearMode() }
            val spoken = after(render)
            assertEquals("$name: one call more in the render", newRender.count { it.opcode != Opcode.NOP } + 1, spoken.count { it.opcode != Opcode.NOP })
            assertEquals("$name: the speaker's hook", MUTE_CLEAR_MODE, spoken[rowAt].referenceText())
            assertEquals("$name: it's handed the list", listOf(rowList), spoken[rowAt].registers())
            val addAt = if (spoken[rowAt - 1].opcode == Opcode.MOVE_RESULT) rowAt - 2 else rowAt - 1
            assertEquals("$name: an add to the list comes just before", "add", spoken[addAt].methodRef()?.name)
            assertEquals("$name: the add is to that list", rowList, spoken[addAt].registers().first())
            assertEquals("$name: the row is built right after", Opcode.NEW_INSTANCE, spoken[rowAt + 1].opcode)
            val listMade = spoken.single { it.opcode == Opcode.NEW_INSTANCE && it.type() == "Ljava/util/ArrayList;" }
            assertEquals("$name: the list is the one the render builds", rowList, (listMade as OneRegisterInstruction).registerA)
        } else {
            assertTrue("$name: a render the speaker can't go in is refused", rowAdd.exceptionOrNull() is PatchException)
        }

        // The chrome setter: the alpha asked for and the one held, right after reading the held one,
        // and the answer goes back where the asked one was.
        val newChrome = after(chrome)
        assertEquals("$name: the chrome setter grew", chrome.code().size + 2, newChrome.size)
        val holds = newChrome.indexOfFirst { it.referenceText() == CLEAR_MODE_CHROME_ALPHA }
        assertEquals("$name: the chrome setter asks once", 1, newChrome.count { it.referenceText() == CLEAR_MODE_CHROME_ALPHA })
        assertEquals("$name: the held alpha is read just before", floatValue, newChrome[holds - 2].referenceText())
        assertEquals("$name: the held alpha is kept", Opcode.MOVE_RESULT, newChrome[holds - 1].opcode)
        val heldAlpha = (newChrome[holds - 1] as OneRegisterInstruction).registerA
        val askedAlpha = chrome.implementation!!.registerCount - 1
        assertEquals(
            "$name: the hook hands over the holder, the asked alpha and the held one",
            listOf(askedAlpha - 1, askedAlpha, heldAlpha), newChrome[holds].registers(),
        )
        assertEquals("$name: the answer is kept", Opcode.MOVE_RESULT, newChrome[holds + 1].opcode)
        assertEquals("$name: the answer goes where the asked alpha was", askedAlpha, (newChrome[holds + 1] as OneRegisterInstruction).registerA)
        // The extension reaches that same setter to give a holder its buttons back (#740).
        val setChrome = context.method(CLEAR_MODE, CLEAR_MODE_CHROME_STUB)
        assertEquals("$name: the chrome stub casts to the holder", chrome.definingClass, setChrome[0].type())
        assertEquals(
            "$name: the chrome stub calls the holder's setter",
            "${chrome.definingClass}->${chrome.name}(F)V", setChrome[1].referenceText(),
        )

        // The scroll state change: the pager it just read and the state, right after the read.
        val newScrolled = after(scrolled)
        assertEquals("$name: the scroll state change grew", scrolled.code().size + 1, newScrolled.size)
        val settles = newScrolled.indexOfFirst { it.referenceText() == CLEAR_MODE_SETTLED }
        assertEquals("$name: the scroll state change hands over once", 1, newScrolled.count { it.referenceText() == CLEAR_MODE_SETTLED })
        assertEquals("$name: the pager is read just before", Opcode.IGET_OBJECT, newScrolled[settles - 1].opcode)
        val pagerField = (newScrolled[settles - 1] as ReferenceInstruction).reference as FieldReference
        assertEquals("$name: the read is of the pager", VIEW_PAGER, pagerField.type)
        val pagerRegister = (newScrolled[settles - 1] as TwoRegisterInstruction).registerA
        assertEquals(
            "$name: the hook hands over the pager and the state",
            listOf(pagerRegister, scrolled.implementation!!.registerCount - 1),
            newScrolled[settles].registers(),
        )

        // The viewer's setup: the handler, by range, right after it's given the action its turn-on reads.
        val newSetup = after(setup)
        val unpadded = { code: List<Instruction> -> code.filter { it.opcode != Opcode.NOP } }
        assertEquals("$name: the viewer's setup grew", unpadded(setup.code()).size + 1, unpadded(newSetup).size)
        val ready = newSetup.indexOfFirst { it.referenceText() == CLEAR_MODE_READY }
        assertEquals("$name: the setup hands over once", 1, newSetup.count { it.referenceText() == CLEAR_MODE_READY })
        assertEquals("$name: the turn-on action is set just before", Opcode.IPUT_OBJECT, newSetup[ready - 1].opcode)
        val set = (newSetup[ready - 1] as ReferenceInstruction).reference as FieldReference
        assertEquals("$name: the action set is the handler's", handlerType, set.definingClass)
        assertEquals("$name: the action set is the one the turn-on reads", action, set.name)
        assertEquals("$name: the hook is a range call", Opcode.INVOKE_STATIC_RANGE, newSetup[ready].opcode)
        assertEquals(
            "$name: the hook hands over the handler the action went to",
            listOf((newSetup[ready - 1] as TwoRegisterInstruction).registerB),
            newSetup[ready].registers(),
        )
    }

    /**
     * The seek bar row's builder, right in front of its add of the scrubber: the flag starts off, the
     * row state the builder took is walked to the reel state's clear mode flag in a second local, a
     * missing row or reel state going straight to the ask, the hook is asked with a yes and that flag,
     * and a no jumps to the instruction after the add. The rest of the builder is as it was.
     */
    private fun scrubberAddHook(name: String, add: ClearModeScrubberAdd, stock: List<Instruction>, now: List<Instruction>, stateType: String) {
        val where = "$name: ${add.method.definingClass}->${add.method.name}"
        assertEquals("$where: asks once", 1, now.count { it.referenceText() == CLEAR_MODE_SCRUBBER })
        val start = now.indexOfFirst { it.referenceText() == CLEAR_MODE_SCRUBBER } - 7
        assertTrue("$where: the ask comes too early", start >= 0)
        assertEquals(
            "$where: the hook's code",
            listOf(
                Opcode.CONST_4, Opcode.MOVE_OBJECT_FROM16, Opcode.IF_EQZ, Opcode.IGET_OBJECT, Opcode.IF_EQZ, Opcode.IGET_BOOLEAN,
                Opcode.CONST_4, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ,
            ),
            now.subList(start, start + 10).map { it.opcode },
        )
        val flag = add.flag
        val walk = add.scratch
        assertTrue("$where: the hook's locals fit its call", flag in 0..15 && walk in 0..15 && flag != walk)
        assertEquals("$where: the flag starts off", flag, (now[start] as OneRegisterInstruction).registerA)
        assertEquals("$where: the flag starts off", 0, (now[start] as NarrowLiteralInstruction).narrowLiteral)
        val copy = now[start + 1] as TwoRegisterInstruction
        assertEquals("$where: the row state is copied to the walk", listOf(walk, add.rowState), listOf(copy.registerA, copy.registerB))
        val words = add.method.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
        val registerCount = add.method.implementation!!.registerCount
        assertTrue("$where: the row state is one of the builder's parameters", add.rowState in registerCount - words until registerCount)
        val held = now[start + 3] as TwoRegisterInstruction
        assertEquals("$where: the reel state is read off the row state", add.reelState, now[start + 3].referenceText())
        assertEquals("$where: the reel state is the one naming clear mode", stateType, add.reelState.substringAfter(":"))
        assertEquals("$where: in the walk", listOf(walk, walk), listOf(held.registerA, held.registerB))
        val read = now[start + 5] as TwoRegisterInstruction
        assertEquals("$where: the flag is the reel state's", add.flagField, now[start + 5].referenceText())
        assertEquals("$where: the flag's read", listOf(flag, walk), listOf(read.registerA, read.registerB))
        for (check in listOf(start + 2, start + 4)) {
            assertEquals("$where: a missing state checks its own walk", walk, (now[check] as OneRegisterInstruction).registerA)
            assertEquals("$where: a missing state asks with the flag off", start + 6, now.target(check))
        }
        assertEquals("$where: the ask is told the row draws", walk, (now[start + 6] as OneRegisterInstruction).registerA)
        assertEquals("$where: the ask is told the row draws", 1, (now[start + 6] as NarrowLiteralInstruction).narrowLiteral)
        assertCall("$where: the ask", now[start + 7], CLEAR_MODE_SCRUBBER, listOf(walk, flag))
        assertEquals("$where: the answer", flag, (now[start + 8] as OneRegisterInstruction).registerA)
        assertEquals("$where: the answer decides", flag, (now[start + 9] as OneRegisterInstruction).registerA)
        val added = start + 10
        assertEquals("$where: the add of the scrubber follows", stock[add.add].referenceText(), now[added].referenceText())
        assertEquals("$where: the add of the scrubber follows", stock[add.add].registers(), now[added].registers())
        assertEquals("$where: a no skips the add alone", added + 1, now.target(start + 9))
        fun kinds(code: List<Instruction>) = code.filter { it.opcode != Opcode.NOP }.map { instruction ->
            if (instruction.opcode == Opcode.GOTO_16 || instruction.opcode == Opcode.GOTO_32) Opcode.GOTO else instruction.opcode
        }
        assertEquals("$where: the rest is as it was", kinds(stock), kinds(now.take(start) + now.drop(added)))
        assertEquals("$where: the hook goes in front of the add", kinds(stock.take(add.add)), kinds(now.take(start)))
    }

    /** [method]'s code as the context has it now. */
    private fun BytecodePatchContext.now(method: Method): List<Instruction> =
        mutableClassDefBy(method.definingClass).methods.single {
            it.name == method.name && it.returnType == method.returnType &&
                it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString)
        }.code()

    /** Every class [wanted] picks, copied out, in the dex files naming one of [types] (a class can't use a type its dex doesn't name). */
    private fun walk(bundle: File, types: Set<String>, wanted: (ClassDef) -> Boolean): List<ClassDef> {
        val found = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            if (dex.typeSection.none { it in types }) return@forEach
            for (classDef in dex.classes) if (wanted(classDef)) found += ImmutableClassDef.of(classDef)
        }
        return found
    }

    // ---- stand-ins shaped like Instagram 460's -------------------------------------------------

    /** What each stand-in looks like; the defaults are 460's shape, and each case changes one thing. */
    private data class Shape(
        val reasonInApp: Boolean = true,
        val reasonIsEnum: Boolean = true,
        val reasonPublic: Boolean = true,
        val reasonNamesSwipe: Boolean = true,
        val reasons: Int = 1,
        val callers: Int = 1,
        val twoActions: Boolean = false,
        val actionFinal: Boolean = false,
        val handlerPublic: Boolean = true,
        val dismisses: Int = 1,
        val dismissActions: Int = 1,
        val dismissHandsReason: Boolean = true,
        val dismissEndsAtCall: Boolean = false,
        val dismissKeepsResult: Boolean = false,
        val reasonOverwritten: Boolean = false,
        val handlerOverwritten: Boolean = false,
        val itemInApp: Boolean = true,
        val itemPublic: Boolean = true,
        val itemHasId: Boolean = true,
        val setups: Int = 1,
        val setupSets: Int = 1,
        val setupEndsAtSet: Boolean = false,
        val jumpToReady: Boolean = false,
        val turnOns: Int = 1,
        val turnOnInSetup: Boolean = false,
        val pagerReads: Int = 1,
        val reelTested: Boolean = true,
        val jumpToTest: Boolean = false,
        val noReelCalls: Boolean = false,
        val noReelReturns: Boolean = true,
        val pages: Int = 1,
        val pageTakesInts: Boolean = true,
        val buttonTakesScope: Boolean = true,
        val buttonReels: Int = 1,
        val buttonLocals: Boolean = true,
        val buzzes: Int = 1,
        val jumpToBuzz: Boolean = false,
        val buzzBusy: Boolean = false,
        val buzzDeep: Boolean = false,
        val flagNames: Int = 1,
        val flagFromCall: Boolean = false,
        val flagJump: Boolean = false,
        val flagPrivate: Boolean = false,
        val rowReelStates: Int = 1,
        val reelStatePrivate: Boolean = false,
        val farState: Boolean = false,
        val flagOtherClass: Boolean = false,
        val nameThenOther: Boolean = false,
        val flagAppended: Boolean = true,
        val flagUnfilled: Boolean = false,
        val flagFieldMissing: Boolean = false,
        val builders: Int = 1,
        val scrubbersMade: Int = 1,
        val childTakesState: Boolean = true,
        val scrubberAdded: Boolean = true,
        val jumpToAdd: Boolean = false,
        val builderEndsAtAdd: Boolean = false,
        val addAnswered: Boolean = false,
        val builderLocalsFree: Boolean = true,
        val chromes: Int = 1,
        val chromeTakesAlpha: Boolean = true,
        val chromeStatic: Boolean = false,
        val chromeReturns: String = "V",
        val chromePublic: Boolean = true,
        val holderPublic: Boolean = true,
        val holderOverwritten: Boolean = false,
        val chromeEndsAtRead: Boolean = false,
        val alphaReads: Int = 1,
        val alphaKept: Boolean = true,
        val jumpToHold: Boolean = false,
        val alphaHigh: Boolean = false,
        val askedOverwritten: Boolean = false,
        val alphaStored: Boolean = true,
        val scrollStates: Int = 1,
        val scrollTakesState: Boolean = true,
        val stateInApp: Boolean = true,
        val stateIsEnum: Boolean = true,
        val stateNamesIdle: Boolean = true,
        val viewPagerReads: Int = 1,
        val settleEndsAtRead: Boolean = false,
        val jumpToSettle: Boolean = false,
        val settleHigh: Boolean = false,
        val stateOverwritten: Boolean = false,
        val stubs: Boolean = true,
    )

    /**
     * The fullscreen view's action handler, which holds the turn-on action the viewer's setup sets
     * and its callers run with one of the reason's constants, and whose turn-off runs its own action;
     * a caller turning clear mode on that way; the reason enum and the reel with its getId; the
     * viewer's turn-on, which reads the reel the pager is on, does nothing without one and tells the
     * page's holder by type; the pager's listener, whose page report and scroll state change load
     * their traces; the exit button a reel in clear mode draws, which holds its reel, the reel's state
     * and the handler, and reads the state's clear mode flag; the reel state, which names that flag in
     * its toString; the seek bar row's builder, which loads the row's key, takes the reel, the row's
     * state and the row's list, makes the scrubber from the row's state and adds it; the reel holder,
     * whose chrome setter reads the alpha its cell holds, keeps the asked one from rising past it
     * while locked, and stores the asked one; and the scroll state enum, which the scroll state change
     * tests for rest before it reads the pager.
     */
    private fun classes(shape: Shape = Shape()): List<ClassDef> {
        // The far shape moves the reel state to another package, where the row's builder can't see a class that isn't public.
        val reelState = if (shape.farState) "Lfixture/far/ReelState;" else this.reelState
        val otherState = "Lfixture/OtherState;"

        // The handler's turn-off runs the action the viewer set for it with the reason and the reel.
        val handed = if (shape.dismissHandsReason) "p2, p1" else "p1, p1"
        val dismissCalls = "invoke-interface { v0, $handed }, $function2->invoke($anyType$anyType)$anyType\n".repeat(shape.dismissActions)
        val dismissBody = if (shape.dismissEndsAtCall) {
            """
                invoke-static { p1 }, Lfixture/Checks;->notNull($anyType)V
                iget-object v0, p0, $handler->onDismiss:$function2
                if-nez v0, :call
                return-void
                :call
                invoke-interface { v0, p2, p1 }, $function2->invoke($anyType$anyType)$anyType
            """
        } else {
            """
                invoke-static { p1 }, Lfixture/Checks;->notNull($anyType)V
                iget-object v0, p0, $handler->onDismiss:$function2
                if-eqz v0, :done
                ${if (shape.reasonOverwritten) "const/4 p2, 0x0" else ""}
                ${if (shape.handlerOverwritten) "const/4 p0, 0x0" else ""}
                $dismissCalls
                ${if (shape.dismissKeepsResult) "move-result-object v0" else ""}
                :done
                return-void
            """
        }
        val dismisses = (0 until shape.dismisses).map { copy ->
            method(handler, if (copy == 0) "dismiss" else "dismissAgain", listOf(item, reason), "V", 4, dismissBody)
        }
        val actionField = ImmutableField(
            handler, "onEnable", function1, AccessFlags.PUBLIC.value or (if (shape.actionFinal) AccessFlags.FINAL.value else 0),
            null, null, null,
        )
        val handlerFields = listOf(actionField, field(handler, "onDismiss", function2)) +
            (if (shape.twoActions) listOf(field(handler, "onOther", function1)) else emptyList())
        val handlerClass = ImmutableClassDef(
            handler, (if (shape.handlerPublic) AccessFlags.PUBLIC.value else 0) or AccessFlags.FINAL.value, anyType,
            null, null, null, handlerFields, dismisses,
        )

        // A caller turning clear mode on reads the handler's action and runs it with one of the reason's constants.
        fun runAction(action: String) = """
            iget-object v0, p1, $handler->$action:$function1
            if-eqz v0, :skip$action
            sget-object v1, $reason->LONG_PRESS:$reason
            invoke-interface { v0, v1 }, $function1->invoke($anyType)$anyType
            :skip$action
        """
        val callerClass = classDef(
            caller,
            listOf(method(caller, "press", listOf(handler), "V", 4, runAction("onEnable") + (if (shape.twoActions) runAction("onOther") else "") + "\nreturn-void")),
        )

        val names = listOfNotNull("LONG_PRESS", "EXIT_BUTTON", if (shape.reasonNamesSwipe) CLEAR_MODE_SWIPED_AWAY else null, "OVERFLOW_MENU")
        val reasonClass = enumClass(
            reason, names, (if (shape.reasonPublic) AccessFlags.PUBLIC.value else 0) or AccessFlags.FINAL.value or AccessFlags.ENUM.value,
            if (shape.reasonIsEnum) "Ljava/lang/Enum;" else anyType,
        )
        val otherReason = enumClass(
            "Lfixture/OtherReason;", listOf(CLEAR_MODE_SWIPED_AWAY),
            AccessFlags.PUBLIC.value or AccessFlags.FINAL.value or AccessFlags.ENUM.value, "Ljava/lang/Enum;",
        )
        val itemClass = ImmutableClassDef(
            item, (if (shape.itemPublic) AccessFlags.PUBLIC.value else 0) or AccessFlags.FINAL.value, anyType,
            null, null, null, listOf(field(item, "id", stringType)),
            if (!shape.itemHasId) emptyList() else listOf(
                method(item, "getId", emptyList(), stringType, 2, """
                    iget-object v0, p0, $item->id:$stringType
                    return-object v0
                """),
            ),
        )

        // The viewer's turn-on, with its viewer and reason in [viewerAt] and [reasonAt]: reads the reel the
        // pager is on into v2, tests it, tells the page's holder by type and shows the reel. Without a
        // reel it only returns.
        fun turnOn(viewerAt: String, reasonAt: String): String {
            val read = "invoke-virtual { v0 }, $pager->current()$item\nmove-result-object v2\n".repeat(shape.pagerReads)
            return """
                iget-object v0, $viewerAt, $viewer->pager:$pager
                $read
                ${if (shape.reelTested) "" else "const/4 v1, 0x0"}
                ${if (shape.jumpToTest) ":test" else ""}
                if-eqz v2, :none
                iget-object v0, $viewerAt, $viewer->tag:$anyType
                instance-of v1, v0, $holder
                if-eqz v1, :none
                invoke-static { v2, $reasonAt }, $viewer->show($item$reason)V
                ${if (shape.jumpToTest) "if-nez v2, :test" else ""}
                ${if (shape.noReelReturns) "" else "return-void"}
                :none
                ${if (shape.noReelCalls) "invoke-static { }, Lfixture/Log;->none()V" else ""}
                ${if (shape.noReelReturns) "return-void" else "const/4 v0, 0x0"}
            """
        }
        val statics = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
        val turnOns = if (shape.turnOnInSetup) emptyList() else (0 until shape.turnOns).map { copy ->
            method(actions, if (copy == 0) "enabled" else "enabledAgain", listOf(viewer, reason), "V", 5, turnOn("p0", "p1"), statics)
        }

        // The viewer's setup gives the handler the action its callers run; the folded shape turns clear mode on there too.
        val setAction = "iput-object p1, p0, $handler->onEnable:$function1\n".repeat(shape.setupSets)
        val setupBody = when {
            shape.turnOnInSetup -> setAction + turnOn("p2", "p3")
            shape.setupEndsAtSet -> setAction
            shape.jumpToReady -> "if-eqz p1, :ready\n$setAction:ready\nreturn-void"
            else -> "${setAction}return-void"
        }
        val setupParameters = if (shape.turnOnInSetup) listOf(handler, function1, viewer, reason) else listOf(handler, function1)
        val setups = (0 until shape.setups).map { copy ->
            method(actions, if (copy == 0) "setup" else "setupAgain", setupParameters, "V", if (shape.turnOnInSetup) 7 else 3, setupBody, statics)
        }

        val pageTrace = if (shape.pages == 0) "ClipsViewerViewPagerListener.onPageScrolled" else REEL_PAGE_SELECTED_TRACE
        val pages = (0 until maxOf(shape.pages, 1)).map { copy ->
            method(listener, if (copy == 0) "onPageSelected" else "onPageSelectedAgain", if (shape.pageTakesInts) listOf("I", "I") else listOf("I"), "V", 5, """
                const/4 v0, 0x0
                const-string v1, "$pageTrace"
                return-void
            """)
        }

        // The scroll state change reads the pager into v1 on the way to rest only and tests it for
        // null; the high shape keeps the state past v15 and tests a copy of it.
        val scrollHigh = shape.settleHigh
        val scrollSelf = if (scrollHigh) "v3" else "p0"
        val scrollTested = if (scrollHigh) "v2" else "p1"
        val scrollTrace = if (shape.scrollStates == 0) "ClipsViewerViewPagerListener.onPageScrollStateIdle" else REEL_SCROLL_STATE_TRACE
        val pagerRead = (
            if (shape.viewPagerReads == 0) "iget-object v1, v0, $pagerHost->view:$anyType\n"
            else "iget-object v1, v0, $pagerHost->pager:$VIEW_PAGER\n".repeat(shape.viewPagerReads)
            )
        val scrollBody = if (shape.settleEndsAtRead) {
            """
                const-string v0, "$scrollTrace"
                iget-object v0, p0, $listener->host:$pagerHost
                $pagerRead
            """
        } else {
            """
                ${if (scrollHigh) "move-object/from16 v3, p0\nmove-object/from16 v2, p1" else ""}
                const-string v0, "$scrollTrace"
                sget-object v0, $scrollState->IDLE:$scrollState
                if-ne $scrollTested, v0, :done
                ${if (shape.stateOverwritten) "const/4 p1, 0x0" else ""}
                iget-object v0, $scrollSelf, $listener->host:$pagerHost
                ${if (shape.jumpToSettle) "if-eqz v0, :settle" else ""}
                $pagerRead
                ${if (shape.jumpToSettle) ":settle" else ""}
                if-eqz v1, :done
                invoke-static { v1 }, Lfixture/Log;->rest($anyType)V
                :done
                return-void
            """
        }
        val scrollParameters = if (shape.scrollTakesState) listOf(scrollState) else listOf(scrollState, "I")
        val scrolls = (0 until maxOf(shape.scrollStates, 1)).map { copy ->
            method(
                listener, if (copy == 0) "onScrollStateChanged" else "onScrollStateChangedAgain", scrollParameters, "V",
                (if (scrollHigh) 17 else 3) + scrollParameters.size, scrollBody,
            )
        }
        val stateNames = listOfNotNull(if (shape.stateNamesIdle) REEL_AT_REST else null, "DRAGGING", "SETTLING")
        val stateClass = enumClass(
            scrollState, stateNames, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value or AccessFlags.ENUM.value,
            if (shape.stateIsEnum) "Ljava/lang/Enum;" else anyType,
        )

        // The exit button's render reads its reel state's clear mode flag, then reads the haptics helper
        // into v0 and buzzes through it; the busy shape keeps v1 for after the buzz, so no local is free there.
        val local = if (shape.buttonLocals) "v0" else "p1"
        val renderParameters = if (shape.buttonTakesScope) listOf(scope) else listOf(scope, "I")
        val tap = "invoke-virtual { $local }, $haptics->${if (shape.buzzDeep) "tapDeep" else "tap"}()V\n"
        val render = method(button, "render", renderParameters, component, if (shape.buttonLocals) 3 + renderParameters.size else 2, """
            iget-object $local, p0, $button->state:$reelState
            iget-boolean $local, $local, $reelState->fullscreen:Z
            ${if (shape.buzzBusy) "const/4 v1, 0x1" else ""}
            invoke-static { }, $haptics->get()$haptics
            move-result-object $local
            ${if (shape.jumpToBuzz) "if-eqz $local, :buzz\n:buzz" else ""}
            ${tap.repeat(shape.buzzes)}
            ${if (shape.buzzBusy) "invoke-static { v1 }, Lfixture/Log;->kept(I)V" else ""}
            const/4 $local, 0x0
            return-object $local
        """)
        // The helper buzzes for 30 ms through a method of its own; tapDeep goes through one more.
        val hapticsClass = classDef(
            haptics,
            listOf(
                method(haptics, "get", emptyList(), haptics, 1, "const/4 v0, 0x0\nreturn-object v0", statics),
                method(haptics, "tap", emptyList(), "V", 4, """
                    const-wide/16 v0, 0x1e
                    const/4 v2, 0x0
                    invoke-virtual { p0, v0, v1, v2 }, $haptics->buzz(JZ)V
                    return-void
                """),
                method(haptics, "tapDeep", emptyList(), "V", 1, "invoke-virtual { p0 }, $haptics->tap()V\nreturn-void"),
                method(haptics, "buzz", listOf("J", "Z"), "V", 5, """
                    iget-object v0, p0, $haptics->vibrator:$VIBRATOR
                    invoke-virtual { v0, p1, p2 }, $VIBRATOR->vibrate(J)V
                    return-void
                """),
            ),
            fields = listOf(field(haptics, "vibrator", VIBRATOR)),
        )

        // The seek bar row's builder keeps the row's key in v0 and the scrubber in v1; v2 and v3 are free.
        val list = "Ljava/util/List;"
        val rowKey = if (shape.builders == 0) "trans_key_thumb" else SCRUBBER_ROW_TRANSITION
        val makes = "new-instance v1, $scrubberChild\n" +
            "invoke-direct { v1, p1 }, $scrubberChild-><init>(${if (shape.childTakesState) rowState else "I"})V\n"
        val builderBody = """
            const-string v0, "$rowKey"
            invoke-static { v0 }, Lfixture/Log;->key($stringType)V
            ${makes.repeat(shape.scrubbersMade)}
            ${if (shape.jumpToAdd) "if-eqz v1, :add\n:add" else ""}
            ${if (shape.scrubberAdded) "invoke-interface { p2, v1 }, $list->add($anyType)Z" else "invoke-static { v1 }, Lfixture/Log;->kept($anyType)V"}
            ${if (shape.addAnswered) "move-result v2" else ""}
            ${if (shape.builderLocalsFree) "" else "invoke-static { v0, v1, v2, v3 }, Lfixture/Log;->all($anyType$anyType$anyType$anyType)V"}
            ${if (shape.builderEndsAtAdd) "" else "const/4 v0, 0x0\nreturn-object v0"}
        """
        val builders = (0 until maxOf(shape.builders, 1)).map { copy ->
            method(row, if (copy == 0) "build" else "buildAgain", listOf(item, rowState, list), component, 7, builderBody, statics)
        }
        val reelField = if (shape.reelStatePrivate) {
            ImmutableField(rowState, "reel", reelState, AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, null, null, null)
        } else {
            field(rowState, "reel", reelState)
        }
        val rowStateClass = classDef(
            rowState, emptyList(),
            fields = listOf(field(rowState, "item", item), reelField, field(rowState, "count", "I")) +
                (if (shape.rowReelStates == 2) listOf(field(rowState, "previous", reelState)) else emptyList()),
        )
        val flagName = if (shape.flagNames == 0) ", isOtherViewActive=" else CLEAR_MODE_FLAG_NAME
        val flagRead = when {
            shape.flagFromCall -> "invoke-virtual { p0 }, $reelState->isFullscreen()Z\nmove-result v0"
            shape.flagOtherClass -> "iget-object v1, p0, $reelState->other:$otherState\niget-boolean v0, v1, $otherState->fullscreen:Z"
            else -> "iget-boolean v0, p0, $reelState->fullscreen:Z"
        }
        // v3 is p0: a parameter, so no instruction fills it.
        val flagAppend = when {
            !shape.flagAppended -> ""
            shape.flagUnfilled -> "invoke-virtual { v1, v3 }, $builder->append(Z)$builder"
            else -> "move v0, v2\ninvoke-virtual { v1, v0 }, $builder->append(Z)$builder"
        }
        val toString = method(reelState, "toString", emptyList(), stringType, 4, """
            $flagRead
            move v2, v0
            new-instance v1, $builder
            invoke-direct { v1 }, $builder-><init>()V
            const-string v0, "ReelState(isPlaying="
            invoke-virtual { v1, v0 }, $builder->append($stringType)$builder
            iget-boolean v0, p0, $reelState->playing:Z
            ${if (shape.flagJump) "if-eqz v0, :flag" else ""}
            invoke-virtual { v1, v0 }, $builder->append(Z)$builder
            const-string v0, "$flagName"
            invoke-virtual { v1, v0 }, $builder->append($stringType)$builder
            ${if (shape.nameThenOther) "const-string v0, \", isMuted=\"\ninvoke-virtual { v1, v0 }, $builder->append($stringType)$builder" else ""}
            ${if (shape.flagJump) ":flag" else ""}
            $flagAppend
            ${if (shape.flagNames == 2) "const-string v0, \"$flagName\"\ninvoke-virtual { v1, v0 }, $builder->append($stringType)$builder" else ""}
            invoke-virtual { v1 }, $builder->toString()$stringType
            move-result-object v0
            return-object v0
        """)
        val reelStateFields = listOf(
            field(reelState, "playing", "Z"),
            when {
                shape.flagPrivate -> ImmutableField(reelState, "fullscreen", "Z", AccessFlags.PRIVATE.value or AccessFlags.FINAL.value, null, null, null)
                shape.flagFieldMissing -> field(reelState, "fullscreen", "I")
                else -> field(reelState, "fullscreen", "Z")
            },
        )
        val reelStateClass = if (shape.farState) {
            ImmutableClassDef(reelState, AccessFlags.FINAL.value, anyType, null, null, null, reelStateFields, listOf(toString))
        } else {
            classDef(reelState, listOf(toString), fields = reelStateFields)
        }
        val childClass = classDef(
            scrubberChild,
            listOf(
                method(
                    scrubberChild, "<init>", listOf(if (shape.childTakesState) rowState else "I"), "V", 2, "return-void",
                    AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value,
                ),
            ),
        )

        // The holder reads the alpha its cell holds into v1 and is asked for one in p1; the high shape
        // keeps the asked one past v15 and reads through a copy of this.
        val high = shape.alphaHigh
        val holderSelf = if (high) "v3" else "p0"
        val alphaRead = "iget-object v0, v2, $cell->value:$anyType\ncheck-cast v0, Ljava/lang/Number;\n" +
            "invoke-virtual { v0 }, $floatValue\n" + (if (shape.alphaKept) "move-result v1\n" else "const/4 v1, 0x0\n")
        val fullChrome = """
            ${if (high) "move-object/from16 v3, p0" else ""}
            ${if (shape.askedOverwritten) "const/4 p1, 0x0" else ""}
            iget-object v2, $holderSelf, $holder->alpha:$cell
            ${if (shape.holderOverwritten) "move-object p0, v2" else ""}
            ${if (shape.jumpToHold) "if-eqz v2, :hold" else ""}
            ${alphaRead.repeat(shape.alphaReads)}
            ${if (shape.alphaReads == 0) "iget v1, v2, $cell->raw:F" else ""}
            ${if (shape.jumpToHold) ":hold" else ""}
            iget-object v0, $holderSelf, $holder->locked:$function0
            invoke-interface { v0 }, $function0->invoke()$anyType
            move-result-object v0
            check-cast v0, $boxed
            invoke-virtual { v0 }, $boxed->booleanValue()Z
            move-result v0
            if-eqz v0, :store
            cmpl-float v0, p1, v1
            if-lez v0, :store
            ${if (high) "move/from16 p1, v1" else "move p1, v1"}
            :store
            ${when {
                !shape.alphaStored -> "invoke-static { v1 }, Ljava/lang/Float;->valueOf(F)Ljava/lang/Float;"
                high -> "invoke-static/range { p1 .. p1 }, Ljava/lang/Float;->valueOf(F)Ljava/lang/Float;"
                else -> "invoke-static { p1 }, Ljava/lang/Float;->valueOf(F)Ljava/lang/Float;"
            }}
            move-result-object v0
            invoke-virtual { v2, v0 }, $cell->set($anyType)V
            ${if (shape.chromeReturns == "V") "return-void" else "const/4 v0, 0x0\nreturn v0"}
        """
        val chromeBody = when {
            shape.chromeStatic -> "return-void"
            shape.chromeEndsAtRead -> "iget-object v2, p0, $holder->alpha:$cell\n" + alphaRead
            else -> fullChrome
        }
        val chromeFlags = (if (shape.chromePublic) AccessFlags.PUBLIC.value else 0) or
            (if (shape.chromeStatic) AccessFlags.STATIC.value else AccessFlags.FINAL.value)
        val chromes = (0 until shape.chromes).map { copy ->
            method(
                holder, if (copy == 0) "updateChrome" else "updateChromeAgain",
                if (shape.chromeTakesAlpha) listOf("F") else listOf("I"), shape.chromeReturns, if (high) 19 else 5, chromeBody,
                chromeFlags,
            )
        }
        val holderFields = listOf(field(holder, "alpha", cell), field(holder, "locked", function0))
        val holderClass = if (shape.holderPublic) {
            classDef(holder, chromes, fields = holderFields)
        } else {
            ImmutableClassDef(holder, AccessFlags.FINAL.value, anyType, null, null, null, holderFields, chromes)
        }

        val extension = if (shape.stubs) {
            ExtensionDex.classDef(CLEAR_MODE)
        } else {
            classDef(CLEAR_MODE, listOf(method(CLEAR_MODE, CLEAR_MODE_ENTER_STUB, listOf(anyType, anyType), "V", 2, "return-void", statics)))
        }

        return listOfNotNull(
            handlerClass,
            if (shape.callers > 0) callerClass else null,
            if (shape.reasonInApp) reasonClass else null,
            if (shape.reasons == 2) otherReason else null,
            if (shape.itemInApp) itemClass else null,
            classDef(actions, turnOns + setups),
            classDef(listener, pages + scrolls, fields = listOf(field(listener, "host", pagerHost))),
            if (shape.stateInApp) stateClass else null,
            buttonClass(render, shape.buttonReels, reelState),
            hapticsClass,
            classDef(row, builders),
            rowStateClass,
            reelStateClass,
            childClass,
            holderClass,
            extension,
        )
    }

    /** The exit button: [reels] fields holding the reel, then the reel's state and the handler, with [render]. */
    private fun buttonClass(render: Method, reels: Int = 1, reelState: String = this.reelState): ClassDef = classDef(
        button, listOf(render),
        fields = (0 until reels).map { field(button, if (it == 0) "reel" else "other", item) } +
            listOf(field(button, "state", reelState), field(button, "handler", handler), field(button, "exited", "Z")),
    )

    /** An enum [type] with [flags] and [superclass] whose constants are [names], each a static field its initializer names. */
    private fun enumClass(type: String, names: List<String>, flags: Int, superclass: String): ClassDef = ImmutableClassDef(
        type, flags, superclass, null, null, null,
        names.map { name ->
            ImmutableField(
                type, name, type,
                AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value or AccessFlags.ENUM.value,
                null, null, null,
            )
        },
        listOf(
            method(
                type, "<clinit>", emptyList(), "V", 1, names.joinToString("\n") { "const-string v0, \"$it\"" } + "\nreturn-void",
                AccessFlags.STATIC.value or AccessFlags.CONSTRUCTOR.value,
            ),
        ),
    )

    private fun method(
        owner: String,
        name: String,
        parameters: List<String>,
        returns: String,
        registers: Int,
        body: String,
        flags: Int = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
    ): Method {
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(registers, emptyList(), null, null),
            ),
        )
        mutable.addInstructions(0, body.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n"))
        return ImmutableMethod.of(mutable)
    }

    private fun field(owner: String, name: String, type: String) = ImmutableField(
        owner, name, type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null,
    )

    private fun classDef(type: String, methods: List<Method>, fields: List<ImmutableField> = emptyList()): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, fields, methods)

    private fun BytecodePatchContext.method(owner: String, name: String): List<Instruction> =
        mutableClassDefBy(owner).methods.single { it.name == name }.code()

    /** The names of the methods of [classes] that call one of the hooks, as the context has them now. */
    private fun BytecodePatchContext.written(classes: List<ClassDef>): List<String> =
        classes.map { it.type }.distinct().flatMap { type -> classDefByOrNull(type)?.methods?.toList().orEmpty() }
            .filter { method -> method.code().any { it.referenceText() in hooks } }.map { it.name }

    private fun assertCall(what: String, instruction: Instruction, hook: String, registers: List<Int>) {
        assertEquals("$what: the hook", hook, instruction.referenceText())
        assertEquals("$what: the registers", registers, instruction.registers())
    }

    /** The index the branch at [index] lands on. */
    private fun List<Instruction>.target(index: Int): Int {
        var address = 0
        val addresses = map { instruction -> address.also { address += instruction.codeUnits } }
        val landing = addresses[index] + (this[index] as OffsetInstruction).codeOffset
        return addresses.indexOf(landing)
    }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.let {
        if (it is FieldReference) "${it.definingClass}->${it.name}:${it.type}" else it.toString()
    }

    private fun Instruction.type(): String? = ((this as? ReferenceInstruction)?.reference as? TypeReference)?.type

    private fun Instruction.methodRef(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.registers(): List<Int> = when (this) {
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }
}

/** The exit button's icon in Clean up Reels' render on every 460 build, and the shape drawn behind it. */
private const val EXIT_ICON_ID = 0x7f08110d
private const val OVAL_SHAPE = "Landroid/graphics/drawable/shapes/OvalShape;"
