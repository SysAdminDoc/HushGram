/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.media.taptoplay

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.misc.extension.PatchLogCapture
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.namedRegisters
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
import com.android.tools.smali.dexlib2.iface.reference.StringReference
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

class TapToPlayHookTest {
    private val player = "Lfixture/VideoPlayer;"
    private val groot = "Lfixture/GrootPlayer;"
    private val core = "Lfixture/CorePlayer;"
    private val checker = "Lfixture/AutoplayChecker;"
    private val string = "Ljava/lang/String;"
    private val objectType = "Ljava/lang/Object;"
    private val navigator = "Lfixture/PauseAndMuteNavigator;"
    private val controller = "Lfixture/ClipsVideoPlayerController;"
    private val lookup = "Lfixture/ClipsPlayers;"
    private val holder = "Lfixture/ClipsViewHolder;"
    private val reelPlayer = "Lfixture/ClipsVideoPlayer;"
    private val state = "Lfixture/PlayerState;"
    private val reelPlayerImpl = "Lfixture/ClipsVideoPlayerImpl;"
    private val reelEngine = "Lfixture/ClipsVideoEngine;"
    private val function0 = "Lkotlin/jvm/functions/Function0;"
    private val binder = "Lfixture/VideoPlayButtonBinder;"
    private val buttonState = "Lfixture/PlayButtonState;"
    private val button = "Lfixture/LithoPlayButton;"
    private val lambdas = "Lfixture/Lambdas;"
    private val session = "Lcom/instagram/common/session/UserSession;"
    private val storyPlayerInterface = "Lfixture/StoryVideoPlayer;"
    private val storyPlayer = "Lfixture/StoryPlayer;"
    private val storyPlayerOther = "Lfixture/StoryPlayerOverVideoPlayer;"
    private val scrollerType = "Lfixture/ClipsAutoScroller;"
    private val scrollerBase = "Lfixture/ScrollerBase;"
    private val pager = "Lfixture/ClipsViewPager;"
    private val upNext = "Lfixture/UpNextNavigator;"
    private val dataSaver = "Lfixture/DataSaverDialog;->A00(Landroid/content/Context;Lfixture/Module;$session$function0)V"

    /** The feed carousel's page listener, what it holds and asks, and the feed's video controller it stops. */
    private val carouselListener = "Lfixture/CarouselPageListener;"
    private val carouselType = "Lfixture/Carousel;"
    private val carouselHelper = "Lfixture/CarouselHelper;"
    private val carouselMedia = "Lfixture/CarouselMedia;"
    private val lazyType = "Lfixture/Lazy;"
    private val feedController = "Lfixture/FeedVideoController;"
    private val feedPlayer = "Lfixture/FeedVideoPlayer;"
    private val booleanOf = "Ljava/lang/Boolean;->valueOf(Z)Ljava/lang/Boolean;"

    /** The players' video logger, the Reels viewer's, one the feed makes, and a Reels helper that's no logger. */
    private val logger = "Lfixture/VideoLogger;"
    private val reelsLogger = "Lfixture/ClipsVideoLogger;"
    private val feedLogger = "Lfixture/FeedVideoLogger;"
    private val clipsHelper = "Lfixture/ClipsViewerHelper;"

    /** What playInternal's hook reads before it asks: the IgGrootPlayer, then the logger it checks. */
    private val playInternalPrefix = listOf(Opcode.IGET_OBJECT, Opcode.IGET_OBJECT, Opcode.INSTANCE_OF)

    /** What the Reels pager keeps, and what its smooth scroll to the next item scrolls, which the fixture check holds the move to. */
    private val viewPager2 = "Landroidx/viewpager2/widget/ViewPager2;"
    private val recyclerView = "Landroidx/recyclerview/widget/RecyclerView;"

    /** What the controller's pause logs, which the fixture check finds it by. */
    private val pauseCurrentPlayerLog = "ClipsVideoPlayerController.pauseCurrentPlayer pauseReason="

    /** Every hook the patch writes is in the extension the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        for (hook in listOf(ALLOW_START, ALLOW_DIRECT_START, PAUSED, REBOUND, AUTOPLAY_ALLOWED, TOUCH, RESUME_ON_TAP, PLAY_BUTTON_TAPPED, RESUME_HELD_STORY, AUTO_SCROLLED, CAROUSEL_PAGE_WAITS)) {
            val type = hook.substringBefore("->")
            val declared = ExtensionDex.classDef(type).methods
                .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
                .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
        val stubs = ExtensionDex.classDef(REEL_STATE_READER).methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for ((name, count) in REEL_STUBS) {
            val stub = "$name(${objectType.repeat(count)})$objectType"
            assertTrue("the stub $stub is not in the extension: $stubs", stub in stubs)
        }
        val grootOf = ExtensionDex.classDef(STORY_PLAYER_READER).methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("the stub $GROOT_OF is not in the extension: $grootOf", "$GROOT_OF($objectType)$objectType" in grootOf)
        val carouselStubs = ExtensionDex.classDef(CAROUSEL_PAGE_READER).methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (stub in listOf("$VIDEO_PAGE(${objectType}I)$objectType", "$STOP_VIDEO($objectType)$objectType")) {
            assertTrue("the stub $stub is not in the extension: $carouselStubs", stub in carouselStubs)
        }
    }

    /**
     * playInternal hands over the IgGrootPlayer it would play and returns on a no, IgGrootPlayer's
     * play does the same, its pause and prepare report first thing, every return of the autoplay
     * check goes through the filter, and the touch dispatch feeds the tap clock.
     */
    @Test
    fun eachHookGoesFirst() {
        val context = PatchContexts.of(classes())

        val warnings = PatchLogCapture.notes { context.holdStartsWithoutATap() }

        assertEquals("nothing went without", emptyList<String>(), warnings)
        assertGateFirst("playInternal", context.method(player, "A0J").code(), ALLOW_START, prefix = playInternalPrefix)
        val internal = context.method(player, "A0J").code()
        assertEquals("the IgGrootPlayer comes from the player's field", "$player->groot:$groot", (internal[0] as ReferenceInstruction).reference.toString())
        assertEquals("read from playInternal's player", 2, (internal[0] as TwoRegisterInstruction).registerB)
        assertEquals("the logger comes from the player's field", "$player->logger:$logger", internal[1].referenceText())
        assertEquals("read from playInternal's player too", 2, (internal[1] as TwoRegisterInstruction).registerB)
        assertEquals("checked against the Reels viewer's logger", reelsLogger, internal[2].referenceText())
        assertEquals("the check reads the logger it read", (internal[1] as TwoRegisterInstruction).registerA, (internal[2] as TwoRegisterInstruction).registerB)
        val ask = internal[3] as FiveRegisterInstruction
        assertEquals(
            "the IgGrootPlayer, the reason and the check",
            listOf((internal[0] as TwoRegisterInstruction).registerA, 3, (internal[2] as TwoRegisterInstruction).registerA),
            listOf(ask.registerC, ask.registerD, ask.registerE),
        )

        val play = context.method(groot, "A0X").code()
        assertGateFirst("play", play, ALLOW_DIRECT_START)
        assertEquals("this and the reason", listOf(1, 2), (play[0] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })

        val pause = context.method(groot, "A0V").code()
        assertEquals(PAUSED, pause[0].referenceText())
        assertEquals("this and the reason", listOf(1, 2), (pause[0] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
        assertTrue("the other String method", context.method(groot, "A0W").code().none { it.referenceText() == PAUSED })

        val prepare = context.method(groot, "A0S").code()
        assertEquals(REBOUND, prepare[0].referenceText())
        assertEquals("this, past v15", listOf(21, 1), (prepare[0] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })

        val check = context.method(checker, "A01").code()
        val returns = check.indices.filter { check[it].opcode == Opcode.RETURN }
        assertEquals(2, returns.size)
        for (at in returns) {
            assertEquals(AUTOPLAY_ALLOWED, check[at - 2].referenceText())
            assertEquals(Opcode.MOVE_RESULT, check[at - 1].opcode)
        }
        val branch = check.indexOfFirst { it.opcode == Opcode.IF_EQZ }
        assertEquals("the branch to the second return passes through the filter", returns[1] - 2, check.target(branch))

        val touch = context.method(FRAGMENT_ACTIVITY, "dispatchTouchEvent").code()
        assertEquals(TOUCH, touch[0].referenceText())
        assertEquals("the activity and the event", listOf(1, 2), (touch[0] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })

        assertReelTapHooked(context.method(navigator, "A01").code(), decision = 1, navigatorRegister = 5)
        assertPlayButtonHooked(context.method(lambdas, "invoke").code(), eventRegister = 6)
        // Each stub, before its first return, reaches one step toward the state of the reel on screen.
        assertEquals(listOf(navigator, "$navigator->A03:$function0", "$function0->invoke()$objectType"), filled(context, "controllerOf"))
        assertEquals(listOf(controller, "$controller->A0f()$holder"), filled(context, "holderOf"))
        assertEquals(listOf(controller, "$controller->A0R:$lookup"), filled(context, "playersOf"))
        assertEquals(listOf(lookup, holder, "$lookup->A01($holder)$reelPlayer"), filled(context, "playerFor"))
        assertEquals(listOf(reelPlayer, "$reelPlayer->Cyy()$state"), filled(context, "stateOf"))
        assertStoryReleaseHooked(context.method(storyPlayer, "Gk2").code(), "$storyPlayer->A0W:Z", flag = 0, playerRegister = 7)
        assertEquals(listOf(storyPlayer, "$storyPlayer->A0E:$groot"), filled(context, GROOT_OF, STORY_PLAYER_READER))
        assertTrue("the player over IgVideoPlayerImpl", context.method(storyPlayerOther, "Gk2").code().none { it.referenceText() == RESUME_HELD_STORY })
        val scroll = context.method(scrollerType, "A03").code()
        assertAutoScrollHooked(scroll, "the auto scroll")
        val pagerRead = scroll[scroll.indexOfFirst { it.referenceText() == AUTO_SCROLLED } - 2] as TwoRegisterInstruction
        assertEquals("the second read of the pager, off the scroller in v8", listOf("$scrollerBase->A02:$pager", 8), listOf((pagerRead as ReferenceInstruction).reference.toString(), pagerRead.registerB))
        assertTrue("Up next's own move to the next reel", context.method(upNext, "A00").code().none { it.referenceText() == AUTO_SCROLLED })
        // `this` is v8, past the listener's eight locals.
        assertCarouselPageHooked(context.method(carouselListener, "G1V").code(), "$checker->A01()Z", thisRegister = 8)
        assertEquals(
            listOf(carouselListener, "$carouselListener->A04:$carouselType", "$carouselMedia->A08(${carouselType}I)Z", booleanOf),
            filled(context, VIDEO_PAGE, CAROUSEL_PAGE_READER),
        )
        assertEquals(
            listOf(
                carouselListener, "$carouselListener->A06:$carouselHelper", "$carouselHelper->A07:$lazyType",
                "$lazyType->getValue()$objectType", feedController, "$feedController->A0U()V",
            ),
            filled(context, STOP_VIDEO, CAROUSEL_PAGE_READER),
        )
    }

    /**
     * The carousel's page listener hands itself and both pages to the extension right after the
     * autoplay check's answer is moved into a register, in front of the branch on it, and nothing
     * jumps to the hook.
     */
    private fun assertCarouselPageHooked(code: List<Instruction>, check: String, thisRegister: Int, what: String = "the carousel page change") {
        val hook = code.indices.single { code[it].referenceText() == CAROUSEL_PAGE_WAITS }
        assertEquals("$what: right after the autoplay check", check, code[hook - 2].referenceText())
        assertEquals("$what: and its answer", Opcode.MOVE_RESULT, code[hook - 1].opcode)
        val call = code[hook] as RegisterRangeInstruction
        assertEquals("$what: this and the two pages", listOf(thisRegister, 3), listOf(call.startRegister, call.registerCount))
        val answer = (code[hook - 1] as OneRegisterInstruction).registerA
        assertEquals("$what: in front of the branch on the answer", listOf(Opcode.IF_EQZ, answer), listOf(code[hook + 1].opcode, (code[hook + 1] as OneRegisterInstruction).registerA))
        code.indices.filter { code[it] is OffsetInstruction && code[it].opcode !in setOf(Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH, Opcode.FILL_ARRAY_DATA) }
            .forEach { assertTrue("$what: the branch at $it lands on the hook", code.target(it) != hook) }
    }

    /** Each carousel page listener the patch can't hook safely fails at patch time with what it found, before anything is written. */
    @Test
    fun aCarouselPageListenerThePatchCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            Carousel(secondListener = true) to "expected one method loading \"$CAROUSELS_SWIPED\" and asking the autoplay check, found 2",
            Carousel(static = true) to "isn't an instance void (int, int, boolean)",
            Carousel(secondAsk = true) to "expected one call of the autoplay check",
            Carousel(jumpToHook = true) to "right after the autoplay check's answer",
            Carousel(pageWrittenOver = true) to "writes over parameter 1 (v10)",
            Carousel(stopWithoutReason = true) to "loading \"$SCROLL_STOP\", found 0",
            Carousel(unguardedStop = true) to "only when the page before is a video",
            Carousel(secondCarouselField = true) to "to hold one carousel field of $carouselType",
            Carousel(hiddenLazy = true) to "the extension can't reach $carouselHelper->A07:$lazyType",
        )
        for ((carousel, expected) in cases) {
            val context = PatchContexts.of(classes(carousel = carousel))
            val failure = assertThrows(PatchException::class.java) { context.holdStartsWithoutATap() }
            assertTrue("$carousel: ${failure.message}", failure.message!!.startsWith("$PATCH: the carousel page change: "))
            assertTrue("$carousel: ${failure.message}", failure.message!!.contains(expected))
            assertUntouched(context)
        }
    }

    /**
     * A build where nothing loads the carousel's swipe count, or where it's renamed, still gets every
     * other hook, and the patch log says the page before plays on. Nothing goes into the listener and
     * the stubs stay as they are.
     */
    @Test
    fun withoutTheCarouselsSwipeCountTheRestIsHookedAndTheLogSaysSo() {
        for (swiped in listOf(null, "${CAROUSELS_SWIPED}_v2")) {
            val context = PatchContexts.of(classes(carousel = Carousel(swiped = swiped)))
            val warnings = PatchLogCapture.notes { context.holdStartsWithoutATap() }
            assertEquals("$swiped: one warning: $warnings", 1, warnings.size)
            assertTrue("$swiped: ${warnings.single()}", warnings.single().startsWith("$PATCH: no method loads Instagram's $CAROUSELS_SWIPED"))
            assertTrue("$swiped: the listener", context.method(carouselListener, "G1V").code().none { it.referenceText() == CAROUSEL_PAGE_WAITS })
            for (stub in listOf(VIDEO_PAGE, STOP_VIDEO)) {
                assertEquals("$swiped: the stub $stub", Opcode.SGET_OBJECT, context.method(CAROUSEL_PAGE_READER, stub).code().first().opcode)
            }
            assertGateFirst("$swiped: playInternal", context.method(player, "A0J").code(), ALLOW_START, prefix = playInternalPrefix)
            assertAutoScrollHooked(context.method(scrollerType, "A03").code(), "$swiped: the auto scroll")
        }
    }

    /**
     * The extension hears of the auto scroller's move right in front of the pager's call, which comes
     * straight after its null check of the pager it just read, and nothing jumps to the hook or the call.
     */
    private fun assertAutoScrollHooked(code: List<Instruction>, what: String) {
        val hook = code.indices.single { code[it].referenceText() == AUTO_SCROLLED }
        assertEquals("$what: the hook names no register", 0, (code[hook] as FiveRegisterInstruction).registerCount)
        val move = code[hook + 1]
        val moved = move.referenceText()!!
        assertTrue("$what: right in front of a virtual call", move.opcode in setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_INTERFACE))
        assertTrue("$what: $moved takes nothing and returns nothing", moved.endsWith("()V"))
        val pagerRegister = (move as FiveRegisterInstruction).registerC
        assertEquals(
            "$what: right after the pager's null check", listOf(Opcode.IF_EQZ, pagerRegister),
            listOf(code[hook - 1].opcode, (code[hook - 1] as OneRegisterInstruction).registerA),
        )
        assertEquals("$what: whose no lands past the move", hook + 2, code.target(hook - 1))
        val read = code[hook - 2]
        assertEquals("$what: and the pager's read", listOf(Opcode.IGET_OBJECT, pagerRegister), listOf(read.opcode, (read as TwoRegisterInstruction).registerA))
        assertEquals("$what: of the field the move calls on", moved.substringBefore("->"), ((read as ReferenceInstruction).reference as FieldReference).type)
        code.indices.filter { code[it] is OffsetInstruction && code[it].opcode !in setOf(Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH, Opcode.FILL_ARRAY_DATA) }
            .forEach { assertTrue("$what: the branch at $it lands on the hook or the move", code.target(it) !in setOf(hook, hook + 1)) }
    }

    /** Each auto scroller the patch can't hook safely fails at patch time with what it found, before anything is written. */
    @Test
    fun aReelsAutoScrollerThePatchCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            Scroller(secondMove = true) to "expected one method loading \"$AUTOPLAY_SCROLL_EVENT\", found 2",
            Scroller(instance = true) to "isn't static void ($scrollerType, boolean)",
            Scroller(extendsObject = true) to "extends no class of Instagram's",
            Scroller(secondPagerField = true) to "its pager, found 2",
            Scroller(moveTakesAnInt = true) to "the move, found 0",
            Scroller(secondMoveCall = true) to "the move, found 2",
            Scroller(moveOnOther = true) to "doesn't move the pager it reads",
            Scroller(pagerOffAnother = true) to "doesn't move the pager it reads",
            Scroller(jumpToMove = true) to "jumps straight to the move",
            Scroller(jumpBetween = true) to "between the pager's read",
            Scroller(scrollerWrittenOver = true) to "writes over parameter 0 (v8)",
        )
        for ((scroller, expected) in cases) {
            val context = PatchContexts.of(classes(scroller = scroller))
            val failure = assertThrows(PatchException::class.java) { context.holdStartsWithoutATap() }
            assertTrue("$scroller: ${failure.message}", failure.message!!.startsWith("$PATCH: the Reels auto scroller: "))
            assertTrue("$scroller: ${failure.message}", failure.message!!.contains(expected))
            assertUntouched(context)
        }
    }

    /**
     * playInternal's hook tells Reels apart by the player's logger, so a build where the Reels
     * viewer's logger isn't the one class made with its config, or where the player keeps more
     * than one logger of that type, stops the patch before anything changes.
     */
    @Test
    fun aReelsLoggerThePatchCantTellFailsBeforeAnythingChanges() {
        val cases = listOf(
            classes(reelsLoggers = 0) to "found 0",
            classes(reelsLoggers = 2) to "found 2",
            classes(twoLoggerFields = true) to "more than one final field of $logger",
        )
        for ((classes, expected) in cases) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(PatchException::class.java) { context.holdStartsWithoutATap() }
            assertTrue("$expected: ${failure.message}", failure.message!!.startsWith("$PATCH: ") && failure.message!!.contains(expected))
            assertUntouched(context)
        }
        assertEquals("the Reels viewer's logger", reelsLogger, PatchContexts.of(classes()).findReelsLogger(player).type)
    }

    /**
     * A build where nothing loads the auto scroller's event, or where it's renamed, still gets every
     * other hook, and the patch log says auto scroll won't start the reel it moves to. Nothing goes
     * into the method that lost its event.
     */
    @Test
    fun withoutTheAutoScrollerEventTheRestIsHookedAndTheLogSaysSo() {
        for (event in listOf(null, "${AUTOPLAY_SCROLL_EVENT}_v2")) {
            val context = PatchContexts.of(classes(scroller = Scroller(event = event)))
            val warnings = PatchLogCapture.notes { context.holdStartsWithoutATap() }
            assertEquals("$event: one warning: $warnings", 1, warnings.size)
            assertTrue("$event: ${warnings.single()}", warnings.single().startsWith("$PATCH: no method loads") && AUTOPLAY_SCROLL_EVENT in warnings.single())
            assertTrue("$event: the move", context.method(scrollerType, "A03").code().none { it.referenceText() == AUTO_SCROLLED })
            assertGateFirst("$event: playInternal", context.method(player, "A0J").code(), ALLOW_START, prefix = playInternalPrefix)
            assertReelTapHooked(context.method(navigator, "A01").code(), decision = 1, navigatorRegister = 5)
            assertStoryReleaseHooked(context.method(storyPlayer, "Gk2").code(), "$storyPlayer->A0W:Z", flag = 0, playerRegister = 7)
        }
    }

    /**
     * The flag the story player's resume reads goes past the extension, with the player, between
     * the read and the branch testing it, and the extension's answer replaces it.
     */
    private fun assertStoryReleaseHooked(code: List<Instruction>, flagField: String, flag: Int, playerRegister: Int, what: String = "the story release") {
        val hook = code.indices.single { code[it].referenceText() == RESUME_HELD_STORY }
        assertEquals("$what: right after the flag's read", listOf(Opcode.IGET_BOOLEAN, flagField), listOf(code[hook - 1].opcode, code[hook - 1].referenceText()))
        assertEquals("$what: the flag and the player", listOf(flag, playerRegister), (code[hook] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) })
        assertEquals(
            "$what: the answer replaces the flag, and the branch tests it", listOf(Opcode.MOVE_RESULT, flag, Opcode.IF_EQZ, flag),
            listOf(code[hook + 1].opcode, (code[hook + 1] as OneRegisterInstruction).registerA, code[hook + 2].opcode, (code[hook + 2] as OneRegisterInstruction).registerA),
        )
    }

    /** Each story player the patch can't hook safely fails at patch time with what it found, before anything is written. */
    @Test
    fun aStoryPlayerThePatchCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            Story(fragment = false) to "this build has no $REEL_VIEWER_FRAGMENT",
            Story(secondGrootPlayer = true) to "expected one $storyPlayerInterface holding one $groot, found 2",
            Story(pauseSetsFlag = false) to "expected one flag $storyPlayer->Gk2 reads",
            Story(resumeClearsFlag = false) to "expected one flag $storyPlayer->Gk2 reads",
            Story(thisWrittenOver = true) to "writes over this (v7)",
            Story(privateGroot = true) to "can't reach $storyPlayer->A0E",
        )
        for ((story, expected) in cases) {
            val context = PatchContexts.of(classes(story = story))
            val failure = assertThrows(PatchException::class.java) { context.holdStartsWithoutATap() }
            assertTrue("$story: ${failure.message}", failure.message!!.contains(expected))
            assertUntouched(context)
        }
    }

    /**
     * The Litho play button's click tells the extension right after it hands its start to
     * Instagram, with the click event, and a branch from the click's other cases to the instruction
     * after that call still skips the hook. The start's call is the click's one static (Context, *,
     * UserSession, Function0) call, the shape the patch takes it by, handed a Function0 the click
     * read from a field. A merged click's other cases make static calls of their own that take a
     * Context first (385611400 and 385611440 each have one well before the start's), so the first
     * such call isn't the start's. 459's click runs the start itself, and another case jumps onto
     * that run, so there the hook goes right in front of the run and the jump still lands on the run.
     * Answers the call's index in the stock click.
     */
    private fun assertPlayButtonHooked(code: List<Instruction>, eventRegister: Int, what: String = "the play button's click"): Int {
        val calls = code.indices.filter { code[it].handsOverTheStart() }
        val hooks = code.indices.filter { code[it].referenceText() == PLAY_BUTTON_TAPPED }
        assertEquals("$what: one hook", 1, hooks.size)
        val at = hooks.single()
        val runs = calls.isEmpty()
        val call = if (runs) at + 1 else calls.single()
        if (runs) {
            assertEquals("$what: the start's own run right after the hook", "$function0->invoke()$objectType", code[call].referenceText())
            assertEquals("$what: as an interface call", Opcode.INVOKE_INTERFACE, code[call].opcode)
        } else {
            assertEquals("$what: one call handing over the start", 1, calls.size)
            assertEquals("$what: the hook right after the call", call + 1, at)
        }
        val start = code[call].namedRegisters().last()
        val read = (call - 1 downTo 0).first { code[it].opcode.setsRegister() && (code[it] as? OneRegisterInstruction)?.registerA == start }
        assertEquals("$what: the start handed over is read from a field", Opcode.IGET_OBJECT, code[read].opcode)
        assertEquals("$what: the start is a Function0", function0, ((code[read] as ReferenceInstruction).reference as FieldReference).type)
        assertEquals("$what: the click event", listOf(eventRegister, 1), (code[at] as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) })
        code.indices.filter { code[it] is OffsetInstruction && code[it].opcode != Opcode.PACKED_SWITCH && code[it].opcode != Opcode.SPARSE_SWITCH }
            .forEach { assertTrue("$what: the branch at $it lands on the hook", code.target(it) != at) }
        return if (runs) at else call
    }

    /** A static (Context, *, UserSession, Function0) call answering nothing, the data saver check handed the start. */
    private fun Instruction.handsOverTheStart(): Boolean {
        val called = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
        val parameters = called.parameterTypes.map(Any::toString)
        return opcode == Opcode.INVOKE_STATIC && called.returnType == "V" && parameters.size == 4 &&
            parameters[0] == "Landroid/content/Context;" && parameters[2] == session && parameters[3] == function0
    }

    /**
     * 459's click runs the start it read itself, and another case of the merged lambda jumps onto
     * that run with a Function0 of its own. The hook goes right in front of the run, and that jump
     * still lands on the run, so only the play button's click tells the extension.
     */
    @Test
    fun aClickRunningItsStartItselfIsHookedRightBeforeTheRun() {
        val context = PatchContexts.of(classes(start = Start.RUN))
        context.holdStartsWithoutATap()
        val code = context.method(lambdas, "invoke").code()
        val hook = assertPlayButtonHooked(code, eventRegister = 6)
        val jump = code.indices.last { code[it].opcode == Opcode.GOTO }
        assertEquals("the other case's jump lands on the run, past the hook", hook + 1, code.target(jump))
    }

    /**
     * 459's x86 build merges the click into a static void (Object event, lambda, int case) the
     * lambda's invoke(Object) calls, so there the hook hands over the first parameter, and the
     * lambda's invoke stays as it was.
     */
    @Test
    fun aMergedVoidClickHandsOverItsFirstParameter() {
        val context = PatchContexts.of(classes(start = Start.RUN, mergedVoidClick = true))
        context.holdStartsWithoutATap()
        val code = context.method(lambdas, "A0J").code()
        val hook = assertPlayButtonHooked(code, eventRegister = 5)
        val jump = code.indices.last { code[it].opcode == Opcode.GOTO }
        assertEquals("the other case's jump lands on the run, past the hook", hook + 1, code.target(jump))
        assertTrue("the lambda's invoke only calls the click", context.method(lambdas, "invoke").code().none { it.referenceText() == PLAY_BUTTON_TAPPED })
    }

    /**
     * 460's armeabi-v7a build outlines the click into a static handed the lambda alone (0B4G.A01 on
     * 386614098), so the hook goes into a copy of it that takes the event too, which the lambda's
     * invoke now calls with both. The click it was stays as it was.
     */
    @Test
    fun anOutlinedClickIsHookedInACopyTakingTheEvent() {
        val context = PatchContexts.of(classes(outlinedClick = OutlinedCall.ONCE))
        context.holdStartsWithoutATap()
        val copy = context.method(lambdas, PLAY_BUTTON_CLICK, listOf(objectType, objectType))
        assertEquals("one register more, the event's", 4, copy.implementation!!.registerCount)
        assertPlayButtonHooked(copy.code(), eventRegister = 3)
        assertOutlinedClickReplaced(context, context.method(lambdas, "invoke"), "A01")
        assertTrue("the click itself", context.method(lambdas, "A01").code().none { it.referenceText() == PLAY_BUTTON_TAPPED })
    }

    /** [invoke] calls the copy with the lambda and the event, its last two registers, and no longer the click [name]. */
    private fun assertOutlinedClickReplaced(context: BytecodePatchContext, invoke: Method, name: String, what: String = "the lambda's invoke") {
        val type = invoke.definingClass
        val code = context.method(type, invoke.name, invoke.parameterTypes.map(Any::toString)).code()
        val call = code.single { it.referenceText() == "$type->$PLAY_BUTTON_CLICK($objectType$objectType)$objectType" }
        assertEquals("$what: the copy's call", Opcode.INVOKE_STATIC_RANGE, call.opcode)
        assertEquals(
            "$what: the lambda and the event", listOf(invoke.implementation!!.registerCount - 2, 2),
            (call as RegisterRangeInstruction).let { listOf(it.startRegister, it.registerCount) },
        )
        assertTrue("$what: the click it called", code.none { it.referenceText() == "$type->$name($objectType)$objectType" })
    }

    /**
     * A play button the patch can't pick out, or a click that writes over its event before the
     * call, fails the patch before anything changes.
     */
    @Test
    fun aPlayButtonThePatchCantHookFailsBeforeAnythingChanges() {
        for ((case, classes) in listOf(
            "no button" to classes(buttons = 0),
            "two buttons" to classes(buttons = 2),
            "two starts" to classes(twoStarts = true),
            "event written over" to classes(clobberedEvent = true),
            "a merged void click's event written over" to classes(clobberedEvent = true, start = Start.RUN, mergedVoidClick = true),
            "start read twice" to classes(start = Start.READ_TWICE),
            "start written over before the call" to classes(start = Start.WRITTEN_OVER),
            "another Function0 handed over" to classes(start = Start.OTHER),
            "another Function0 run" to classes(start = Start.RUN_OTHER),
            "two calls" to classes(start = Start.TWO_CALLS),
            "an outlined click called twice" to classes(outlinedClick = OutlinedCall.TWICE),
            "an outlined click called after the event is written over" to classes(outlinedClick = OutlinedCall.EVENT_CLOBBERED),
            "an outlined click handed something else" to classes(outlinedClick = OutlinedCall.ANOTHER_OBJECT),
            "no binder" to classes(binder = false),
            "a state that isn't an enum" to classes(enumState = false),
        )) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(case, PatchException::class.java) { context.holdStartsWithoutATap() }
            assertTrue("$case: ${failure.message}", failure.message!!.startsWith(PATCH))
            assertUntouched(context)
        }
    }

    /** What the filled stub [name] names before its first return. Its own body stays behind it, unreached. */
    private fun filled(context: BytecodePatchContext, name: String, reader: String = REEL_STATE_READER): List<String> =
        context.method(reader, name).code().takeWhile { it.opcode != Opcode.RETURN_OBJECT }.mapNotNull { it.referenceText() }

    /** The decision goes past the extension, with the navigator, just before the branch to the pause path. */
    private fun assertReelTapHooked(
        code: List<Instruction>,
        decision: Int,
        navigatorRegister: Int,
        what: String = "the Reels tap",
        context: BytecodePatchContext? = null,
    ) {
        // A build asking a string pool for "clips_pause" (456.1) branches to the number it hands the pool.
        // 460's has no such string: its pause path is what comes after its resume, a call of its own, returns.
        val pausePath = code.indexOfFirst { it.referenceText() == CLIPS_PAUSE }.takeIf { it >= 0 }
            ?: code.indices.firstOrNull { context?.stringLoadedAt(code, it) == CLIPS_PAUSE }?.minus(1)
            ?: (code.indices.single { it.let(code::get).referenceText()?.endsWith("(ZJ)V") == true && code[it + 1].opcode == Opcode.RETURN_VOID } + 2)
        val branch = code.indices.single { code[it].opcode == Opcode.IF_EQZ && code.target(it) == pausePath }
        assertEquals("$what: the hook", RESUME_ON_TAP, code[branch - 2].referenceText())
        assertEquals(
            "$what: the decision and the navigator", listOf(decision, navigatorRegister),
            (code[branch - 2] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) },
        )
        assertEquals(
            "$what: the answer replaces the decision", listOf(Opcode.MOVE_RESULT, decision),
            listOf(code[branch - 1].opcode, (code[branch - 1] as OneRegisterInstruction).registerA),
        )
        assertEquals("$what: the branch tests it", decision, (code[branch] as OneRegisterInstruction).registerA)
    }

    /** Each Reels tap the patch can't hook safely fails at patch time with what it found, before anything is written. */
    @Test
    fun aReelsTapThePatchCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            Reel(secondPauseBranch = true) to "one branch to the pause path",
            Reel(decision = "p3") to "in a parameter's register",
            Reel(decision = "v16") to "past v15",
            Reel(objectDecision = true) to "v1 holds something other than a boolean",
            Reel(pauseCall = "A0d") to "pausing through $controller->A0c, found 0",
            Reel(privateSupplier = true) to "can't reach $navigator->A03",
            Reel(privateHolder = true) to "can't reach $holder",
            Reel(secondHolderAccessor = true) to "one holder accessor on $controller",
            Reel(playerIsInterface = false) to "$reelPlayer isn't an interface",
            Reel(stateNames = listOf("IDLE", "PLAYING")) to "one state accessor on $reelPlayer",
            Reel(heldState = true, stateNames = listOf("IDLE", "PLAYING")) to "one state accessor on $reelPlayer, found 0",
            Reel(heldState = true, privateEngine = true) to "can't reach $reelEngine->A0Q",
        )
        for ((reel, expected) in cases) {
            val context = PatchContexts.of(classes(reel = reel))
            val failure = assertThrows(PatchException::class.java) { context.holdStartsWithoutATap() }
            assertTrue("$reel: ${failure.message}", failure.message!!.contains(expected))
            assertUntouched(context)
        }
    }

    /**
     * Instagram 457's player interface has no state accessor: its controller casts the player to its
     * one implementation and asks the engine that holds. The state stub walks the same way, and a
     * player without an engine answers no state.
     */
    @Test
    fun aStateHeldByThePlayerIsAskedTheControllersWay() {
        val context = PatchContexts.of(classes(reel = Reel(heldState = true)))

        context.holdStartsWithoutATap()

        assertEquals(listOf(reelPlayerImpl, "$reelPlayerImpl->A0B:$reelEngine", "$reelEngine->A0Q()$state"), filled(context, "stateOf"))
        val stub = context.method(REEL_STATE_READER, "stateOf").code()
        assertEquals(
            listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.IF_EQZ, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
            stub.take(6).map { it.opcode },
        )
        assertEquals("a null engine skips the call", 5, stub.target(2))
    }

    /** A playInternal that reads its IgGrootPlayer from anything but its player can't be gated first thing. */
    @Test
    fun aGrootReadFromElsewhereFailsBeforeAnythingChanges() {
        val context = PatchContexts.of(classes(grootFromElsewhere = true))
        val failure = assertThrows(PatchException::class.java) { context.holdStartsWithoutATap() }
        assertTrue(failure.message!!, failure.message!!.contains("other than its player"))
        assertUntouched(context)
    }

    /**
     * The gate passes playInternal's start reason in a plain invoke-static, which names nothing past
     * v15. With 20 registers the reason sits at v17, so the patch refuses before anything changes.
     */
    @Test
    fun aStartReasonPastV15FailsBeforeAnythingChanges() {
        val context = PatchContexts.of(classes(playInternalRegisters = 20))
        val failure = assertThrows(PatchException::class.java) { context.holdStartsWithoutATap() }
        assertTrue(failure.message!!, failure.message!!.contains("start reason past v15"))
        assertUntouched(context)
    }

    @Test
    fun twoPausesFailBeforeAnythingChanges() {
        val context = PatchContexts.of(classes(secondPause = true))
        val failure = assertThrows(PatchException::class.java) { context.holdStartsWithoutATap() }
        assertTrue(failure.message!!, failure.message!!.contains("pause"))
        assertUntouched(context)
    }

    @Test
    fun withoutTheActivityNothingChanges() {
        val context = PatchContexts.of(classes(activity = false))
        val failure = assertThrows(PatchException::class.java) { context.holdStartsWithoutATap() }
        assertTrue(failure.message!!, failure.message!!.contains(FRAGMENT_ACTIVITY))
        assertUntouched(context)
    }

    /**
     * In each declared build, playInternal, IgGrootPlayer's play, pause and prepare, the autoplay
     * check and the touch dispatch are each found once, and each gets its hook first.
     */
    @Test
    fun eachDeclaredBuildGatesItsPlayers() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    /** The same checks on every other build of the version, each compiled on its own. */
    @Test
    fun eachOtherBuildGatesItsPlayersToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        // The Reels tap's navigator and controller, then the classes the controller's pause
        // names, then the classes their methods return, which reaches the player interface
        // and its state enum.
        val reel = FixtureDex.classesLoading(bundle, SINGLE_TAP_PAUSED) + FixtureDex.classesHolding(bundle, pauseCurrentPlayerLog)
        val pauses = reel.flatMap { it.methods }.filter { pauseCurrentPlayerLog in it.strings() }
        val near = FixtureDex.classes(bundle, pauses.flatMap { it.namedTypes() }.toSet()).values.toList()
        val returned = FixtureDex.classes(bundle, near.flatMap { it.methods }.map { it.returnType }.toSet()).values.toList()
        // 457's controller asks the player's state of what the player's implementation holds: the
        // classes it casts to, the fields it reads and what its no-argument calls answer.
        val held = FixtureDex.classes(bundle, reel.filter { classDef -> classDef.methods.any { it in pauses } }.flatMap { it.methods }.flatMap { it.heldTypes() }.toSet())
            .values.toList()
        // The story viewer, and every class implementing its video player's interface.
        val viewer = FixtureDex.classes(bundle, setOf(REEL_VIEWER_FRAGMENT)).values.toList()
        val storyInterface = viewer.single().fields.single { it.name == VIDEO_PLAYER_FIELD }.type
        val storyPlayers = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex -> dex.classes.filterTo(storyPlayers) { storyInterface in it.interfaces } }
        // Every class made with a ClipsViewerConfig first, the Reels viewer's video logger among them.
        val madeWithConfig = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            dex.classes.filterTo(madeWithConfig) { classDef ->
                classDef.methods.any { it.name == "<init>" && it.parameterTypes.firstOrNull()?.toString() == CLIPS_VIEWER_CONFIG }
            }
        }
        // The carousel's page listener with the pools it asks (460's armeabi-v7a asks one for the swipe
        // count), and the classes its methods name: its carousel and helper, the helper's field, the
        // page check and the feed's video controller.
        val carousels = FixtureDex.classesLoading(bundle, CAROUSELS_SWIPED)
        val carouselNamed = FixtureDex.classes(bundle, carousels.flatMap { it.methods }.flatMap { it.namedTypes() }.toSet()).values.toList()
        val classes = (
            FixtureDex.classesHolding(bundle, PLAY_INTERNAL) + FixtureDex.classesHolding(bundle, GROOT_PREPARE) +
                FixtureDex.classesHolding(bundle, AUTOPLAY_CHECKER.last()) +
                listOfNotNull(FixtureDex.classes(bundle, setOf(FRAGMENT_ACTIVITY))[FRAGMENT_ACTIVITY]) +
                reel + near + returned + held + playButtonClasses(bundle) + viewer + storyPlayers + scrollToNextReelClasses(bundle) + madeWithConfig +
                carousels + carouselNamed +
                // Some builds ask Redex's string pool for the story viewer's resume strings.
                FixtureDex.withStringPools(bundle, viewer) +
                ExtensionDex.classDef(TAP_TO_PLAY) + ExtensionDex.classDef(REEL_STATE_READER) + ExtensionDex.classDef(STORY_PLAYER_READER) +
                ExtensionDex.classDef(CAROUSEL_PAGE_READER)
            ).distinctBy { it.type }
        val context = PatchContexts.of(classes)
        val hooks = context.findPlayerHooks()
        val reelTap = context.findReelTap()
        val storyRelease = context.findStoryRelease(hooks.prepare.definingClass)
        val flagField = storyRelease.resume.code()[storyRelease.read].referenceText()!!
        val autoScroll = context.findAutoScroll()
            ?: throw AssertionError("$label: no method loads $AUTOPLAY_SCROLL_EVENT")
        // The call the patch found by its shape is the Reels pager's smooth scroll to the next item.
        val moveCall = (autoScroll.move.code()[autoScroll.call] as ReferenceInstruction).reference as MethodReference
        val declared = FixtureDex.classes(bundle, setOf(moveCall.definingClass)).values.single()
        // 451 called the pager class itself. 452 calls its interface, so the class holding the ViewPager2 is
        // the one implementing that interface and the method.
        val pagerClass = if (AccessFlags.INTERFACE.isSet(declared.accessFlags)) {
            val implementers = mutableListOf<ClassDef>()
            FixtureDex.forEach(bundle) { dex ->
                dex.classes.filterTo(implementers) { classDef ->
                    declared.type in classDef.interfaces.map(CharSequence::toString) &&
                        classDef.methods.any { it.name == moveCall.name && it.parameterTypes.isEmpty() && it.returnType == "V" }
                }
            }
            implementers.single()
        } else declared
        val target = pagerClass.methods.single { it.name == moveCall.name && it.parameterTypes.isEmpty() && it.returnType == "V" }
        assertTrue("$label: ${pagerClass.type} holds a ViewPager2", pagerClass.fields.any { it.type == viewPager2 })
        // Its smooth scroll to the next item: it reads its ViewPager2, adds one to the item it shows and scrolls a list to that.
        val pagerCode = target.code()
        assertTrue("$label: $moveCall reads its ViewPager2", pagerCode.any {
            it.opcode == Opcode.IGET_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).type == viewPager2
        })
        assertTrue("$label: $moveCall counts one on", pagerCode.any { it.opcode == Opcode.ADD_INT_LIT8 && (it as NarrowLiteralInstruction).narrowLiteral == 1 })
        assertTrue("$label: $moveCall scrolls to a position", pagerCode.any { instruction ->
            val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            call != null && call.definingClass == recyclerView && call.parameterTypes.map(Any::toString) == listOf("I") && call.returnType == "V"
        })
        assertEquals("$label: the player's IgGrootPlayer field", hooks.prepare.definingClass, hooks.grootField.type)
        assertEquals("$label: play and prepare are one class's", hooks.prepare.definingClass, hooks.play.definingClass)
        assertEquals("$label: pause is theirs too", hooks.prepare.definingClass, hooks.pause.definingClass)
        // The logger is the player's own, kept from its making, and the Reels viewer's keeps its config.
        assertEquals("$label: the logger field", hooks.playInternal.definingClass, hooks.reelsLogger.field.definingClass)
        val loggerClass = madeWithConfig.single { it.type == hooks.reelsLogger.type }
        assertEquals("$label: the Reels viewer's logger extends the field's type", hooks.reelsLogger.field.type, loggerClass.superclass)
        assertTrue("$label: and keeps its config", loggerClass.fields.any { it.type == CLIPS_VIEWER_CONFIG })
        val checkCall = "${hooks.checker.definingClass}->${hooks.checker.name}()Z"
        val carouselPage = context.findCarouselPage(hooks.checker)
            ?: throw AssertionError("$label: no page listener loads $CAROUSELS_SWIPED and asks the autoplay check")
        // The stop the patch found by its shape is the feed's video controller's: it hands "scroll" to a (String, boolean) stop.
        val stopMethod = carouselNamed.single { it.type == carouselPage.stop.definingClass }.methods
            .single { it.name == carouselPage.stop.name && it.parameterTypes.isEmpty() && it.returnType == "V" }
        assertTrue("$label: ${carouselPage.stop} stops for \"scroll\"", SCROLL_STOP in stopMethod.strings())
        assertTrue("$label: ${carouselPage.stop} hands it to a (String, boolean) stop", stopMethod.code().any { instruction ->
            val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            call != null && call.parameterTypes.map(Any::toString) == listOf(string, "Z") && call.returnType == "V"
        })
        // The page check reads the carousel's media at the page and answers a boolean.
        val pageCheck = carouselNamed.single { it.type == carouselPage.videoPage.definingClass }.methods
            .single { it.name == carouselPage.videoPage.name && it.parameterTypes.map(Any::toString) == carouselPage.videoPage.parameterTypes.map(Any::toString) }
        assertTrue("$label: ${carouselPage.videoPage} reads the carousel", pageCheck.code().any {
            it.opcode == Opcode.IGET_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).definingClass == carouselPage.carousel.type
        })
        // What the carouselPageWaits rule in scripts/injected-mutation-contracts.txt picks: of every method in
        // the build loading the swipe count, itself or through a pool, the one instance (int, int, boolean) void.
        val byType = carousels.associateBy { it.type }
        val picked = carousels.flatMap { it.methods }.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                method.parameterTypes.map(Any::toString) == listOf("I", "I", "Z") && FixtureDex.loads(method, CAROUSELS_SWIPED, byType)
        }.map { "${it.definingClass}->${it.name}" }
        assertEquals("$label: the contract rule picks the listener alone", listOf("${carouselPage.listener.definingClass}->${carouselPage.listener.name}"), picked)

        context.holdStartsWithoutATap()

        fun after(method: Method) = context.method(method.definingClass, method.name, method.parameterTypes.map(Any::toString)).code()
        val internal = after(hooks.playInternal)
        assertEquals("$label: playInternal", hooks.grootField.toString(), internal[0].referenceText())
        assertGateFirst("$label: playInternal", internal, ALLOW_START, prefix = playInternalPrefix)
        assertEquals("$label: the logger read", hooks.reelsLogger.field.toString(), internal[1].referenceText())
        assertEquals("$label: the logger check", hooks.reelsLogger.type, internal[2].referenceText())
        // The gate hands over the start reason, playInternal's one String: p1 when it was static (its
        // player first), p2 on 459's instance method, past `this` and the play-after-seek flag.
        val internalTakes = hooks.playInternal.parameterTypes.map(Any::toString)
        val static = AccessFlags.STATIC.isSet(hooks.playInternal.accessFlags)
        assertEquals("$label: playInternal's shape", if (static) listOf(hooks.playInternal.definingClass, "Ljava/lang/String;", "Z", "Z") else listOf("Z", "Ljava/lang/String;", "Z", "Z"), internalTakes)
        val reason = hooks.playInternal.implementation!!.registerCount - internalTakes.size - (if (static) 0 else 1) + (if (static) 1 else 2)
        assertEquals("$label: the gate's start reason", reason, (internal[3] as FiveRegisterInstruction).registerD)
        assertGateFirst("$label: play", after(hooks.play), ALLOW_DIRECT_START)
        assertEquals("$label: pause", PAUSED, after(hooks.pause)[0].referenceText())
        assertEquals("$label: prepare", REBOUND, after(hooks.prepare)[0].referenceText())
        val check = after(hooks.checker)
        val returns = check.indices.filter { check[it].opcode == Opcode.RETURN }
        assertTrue("$label: the check returns", returns.isNotEmpty())
        returns.forEach { assertEquals("$label: the check's return at $it", AUTOPLAY_ALLOWED, check[it - 2].referenceText()) }
        assertEquals("$label: touch", TOUCH, after(hooks.touch)[0].referenceText())
        // `this` is the first register past the locals: the count less the declared parameters and itself
        // (457's tap took three; how many a build declares moves with Redex).
        val tapParameters = reelTap.tap.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
        assertReelTapHooked(after(reelTap.tap), reelTap.decision, reelTap.tap.implementation!!.registerCount - 1 - tapParameters, "$label: the Reels tap", context)
        assertEquals("$label: the state stub", reelTap.state.toString(), filled(context, "stateOf").last())
        assertEquals("$label: the controller stub", "$function0->invoke()$objectType", filled(context, "controllerOf").last())
        // `this` is the first register past the locals: the count less the two declared parameters and itself.
        assertStoryReleaseHooked(
            after(storyRelease.resume), flagField, storyRelease.flag, storyRelease.resume.implementation!!.registerCount - 3,
            "$label: the story release",
        )
        assertEquals(
            "$label: the story player stub", listOf(storyRelease.resume.definingClass, storyRelease.groot.toString()),
            filled(context, GROOT_OF, STORY_PLAYER_READER),
        )
        val click = hooks.playButton.method
        // The event is the click's last parameter, except in x86's merged static void (Object event, lambda, int case).
        // An outlined click's is the register past its own, in the copy the lambda's invoke calls (460's armeabi-v7a).
        val outlined = hooks.playButton.outlined
        val eventRegister = if (outlined != null) click.implementation!!.registerCount
        else click.implementation!!.registerCount - if (click.returnType == "V") click.parameterTypes.size else 1
        val hooked = if (outlined == null) after(click) else context.method(click.definingClass, PLAY_BUTTON_CLICK, listOf(objectType, objectType)).code()
        outlined?.let { assertOutlinedClickReplaced(context, it.caller, click.name, "$label: ${it.caller.definingClass}->${it.caller.name}") }
        val call = assertPlayButtonHooked(hooked, eventRegister, "$label: the play button's click")
        assertEquals("$label: the start's call is the one the patch found", hooks.playButton.call, call)
        val scroll = after(autoScroll.move)
        assertAutoScrollHooked(scroll, "$label: the auto scroll")
        assertEquals("$label: the hook is in front of the call found", moveCall.toString(), scroll[scroll.indexOfFirst { it.referenceText() == AUTO_SCROLLED } + 1].referenceText())
        // `this` is the first register past the locals: the count less the three declared parameters and itself.
        assertCarouselPageHooked(
            after(carouselPage.listener), checkCall, carouselPage.listener.implementation!!.registerCount - 4, "$label: the carousel page change",
        )
        assertEquals(
            "$label: the video page stub",
            listOf(carouselPage.listener.definingClass, carouselPage.carousel.toString(), carouselPage.videoPage.toString(), booleanOf),
            filled(context, VIDEO_PAGE, CAROUSEL_PAGE_READER),
        )
        assertEquals(
            "$label: the stop stub",
            listOf(
                carouselPage.listener.definingClass, carouselPage.helper.toString(), carouselPage.lazy.toString(),
                carouselPage.controller.toString(), carouselPage.stop.definingClass, carouselPage.stop.toString(),
            ),
            filled(context, STOP_VIDEO, CAROUSEL_PAGE_READER),
        )
    }

    private fun assertGateFirst(what: String, code: List<Instruction>, hook: String, prefix: List<Opcode> = emptyList()) {
        val gate = listOf(
            if (prefix.isEmpty()) Opcode.INVOKE_STATIC_RANGE else Opcode.INVOKE_STATIC,
            Opcode.MOVE_RESULT, Opcode.IF_NEZ, Opcode.RETURN_VOID,
        )
        assertEquals("$what: the gate's opcodes", prefix + gate, code.take(prefix.size + gate.size).map { it.opcode })
        assertEquals("$what: the hook called", hook, code[prefix.size].referenceText())
        val branch = prefix.size + 2
        assertEquals("$what: a yes lands on the original first instruction", prefix.size + gate.size, code.target(branch))
    }

    private fun assertUntouched(context: BytecodePatchContext) {
        val hooks = setOf(ALLOW_START, ALLOW_DIRECT_START, PAUSED, REBOUND, AUTOPLAY_ALLOWED, TOUCH, RESUME_ON_TAP, PLAY_BUTTON_TAPPED, RESUME_HELD_STORY, AUTO_SCROLLED, CAROUSEL_PAGE_WAITS)
        for ((type, name) in listOf(player to "A0J", groot to "A0X", groot to "A0V", groot to "A0S", checker to "A01", navigator to "A01", lambdas to "invoke")) {
            assertTrue("$type->$name changed", context.method(type, name).code().none { it.referenceText() in hooks })
        }
        for ((name, _) in REEL_STUBS) {
            assertEquals("the stub $name was filled", Opcode.SGET_OBJECT, context.method(REEL_STATE_READER, name).code().first().opcode)
        }
        assertEquals("the stub $GROOT_OF was filled", Opcode.SGET_OBJECT, context.method(STORY_PLAYER_READER, GROOT_OF).code().first().opcode)
        context.classDefByOrNull(storyPlayer)?.let { player ->
            assertTrue("$storyPlayer->Gk2 changed", player.methods.first { it.name == "Gk2" }.code().none { it.referenceText() in hooks })
        }
        for (stub in listOf(VIDEO_PAGE, STOP_VIDEO)) {
            assertEquals("the stub $stub was filled", Opcode.SGET_OBJECT, context.method(CAROUSEL_PAGE_READER, stub).code().first().opcode)
        }
        for (type in listOf(scrollerType, "Lfixture/OtherScroller;", upNext, carouselListener, "Lfixture/OtherCarouselListener;")) {
            context.classDefByOrNull(type)?.methods?.forEach { method ->
                assertTrue("$type->${method.name} changed", method.code().none { it.referenceText() in hooks })
            }
        }
    }

    private fun BytecodePatchContext.method(type: String, name: String, parameters: List<String>? = null): Method =
        classDefBy(type).methods.first { it.name == name && (parameters == null || it.parameterTypes.map(Any::toString) == parameters) }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Method.strings(): Set<String> =
        code().mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }.toSet()

    /** The classes [this] names: its return, and the fields' and calls' types and owners. */
    private fun Method.namedTypes(): Set<String> = (
        listOf(returnType) + code().mapNotNull { (it as? ReferenceInstruction)?.reference }.flatMap { reference ->
            when (reference) {
                is FieldReference -> listOf(reference.definingClass, reference.type)
                is MethodReference -> listOf(reference.definingClass, reference.returnType)
                else -> emptyList()
            }
        }
        ).filter { it.startsWith("L") }.toSet()

    /** The classes [this] casts to, the fields it reads with their owners, and what its no-argument calls answer. */
    private fun Method.heldTypes(): Set<String> = code().flatMap { instruction ->
        when (val reference = (instruction as? ReferenceInstruction)?.reference) {
            is TypeReference -> if (instruction.opcode == Opcode.CHECK_CAST) listOf(reference.type) else emptyList()
            is FieldReference -> if (instruction.opcode == Opcode.IGET_OBJECT) listOf(reference.definingClass, reference.type) else emptyList()
            is MethodReference -> if (reference.parameterTypes.isEmpty()) listOf(reference.returnType) else emptyList()
            else -> emptyList()
        }
    }.filter { it.startsWith("L") }.toSet()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    /** The index [branch] at [index] lands on. */
    private fun List<Instruction>.target(index: Int): Int {
        val address = IntArray(size + 1)
        forEachIndexed { i, instruction -> address[i + 1] = address[i] + instruction.codeUnits }
        return address.indexOf(address[index] + (this[index] as OffsetInstruction).codeOffset)
    }

    /** Every class in [bundle] loading the auto scroller's event, itself or through a pool, with the pools it asks. */
    private fun scrollToNextReelClasses(bundle: File): List<ClassDef> = FixtureDex.classesLoading(bundle, AUTOPLAY_SCROLL_EVENT)

    // ---- stand-ins shaped like Instagram 449's -------------------------------------------------

    /**
     * The play button's binders, its state, the Litho button and its click in [bundle]: the classes
     * holding the binders' string, the enum they all take, then every class declaring a field of
     * that state and a Function0, then every class reading one of those classes' Function0 fields.
     */
    private fun playButtonClasses(bundle: File): List<ClassDef> {
        val binders = FixtureDex.classesHolding(bundle, PLAY_BUTTON_BINDER)
        val shared = binders.flatMap { it.methods }.filter { PLAY_BUTTON_BINDER in it.strings() }
            .map { it.parameterTypes.map(Any::toString).toSet() }.reduce { all, next -> all intersect next }
        val stateClass = FixtureDex.classes(bundle, shared).values.single { it.superclass == "Ljava/lang/Enum;" }
        val state = stateClass.type
        val buttons = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            dex.classes.filterTo(buttons) { classDef ->
                classDef.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.type }.let { state in it && function0 in it }
            }
        }
        val starts = buttons.flatMap { classDef -> classDef.fields.filter { it.type == function0 }.map { "${classDef.type}->${it.name}:$function0" } }.toSet()
        val clicks = mutableListOf<ClassDef>()
        FixtureDex.forEach(bundle) { dex ->
            if (dex.fieldSection.none { it.toString() in starts }) return@forEach
            dex.classes.filterTo(clicks) { classDef ->
                classDef.methods.any { method -> method.code().any { it.opcode == Opcode.IGET_OBJECT && it.referenceText() in starts } }
            }
        }
        return binders + stateClass + buttons + clicks
    }

    private fun classes(
        grootFromElsewhere: Boolean = false,
        secondPause: Boolean = false,
        activity: Boolean = true,
        reel: Reel = Reel(),
        buttons: Int = 1,
        twoStarts: Boolean = false,
        clobberedEvent: Boolean = false,
        binder: Boolean = true,
        enumState: Boolean = true,
        start: Start = Start.HANDED_OVER,
        mergedVoidClick: Boolean = false,
        outlinedClick: OutlinedCall? = null,
        story: Story = Story(),
        scroller: Scroller = Scroller(),
        carousel: Carousel = Carousel(),
        reelsLoggers: Int = 1,
        twoLoggerFields: Boolean = false,
        playInternalRegisters: Int = 6,
    ): List<ClassDef> {
        val videoPlayer = classDef(
            player,
            listOf(
                // playInternal: static, (player, reason, playAfterSeek, fromPrepare), two locals.
                // Past 16 registers its parameters can't be named in a plain invoke, so it only logs.
                method(player, "A0J", listOf(player, string, "Z", "Z"), "V", playInternalRegisters, static = true, body = if (playInternalRegisters > 16) """
                    const-string v0, "$PLAY_INTERNAL"
                    return-void
                """ else """
                    const-string v0, "$PLAY_INTERNAL"
                    ${if (grootFromElsewhere) "sget-object v1, $player->shared:$groot" else "iget-object v1, p0, $player->groot:$groot"}
                    if-eqz v1, :end
                    invoke-virtual { v1, p1, p2 }, $groot->A0X(Ljava/lang/String;Z)V
                    ${if (grootFromElsewhere) "iget-object v1, v0, $player->groot:$groot" else ""}
                    :end
                    return-void
                """),
            ),
            listOfNotNull(
                ImmutableField(player, "groot", groot, AccessFlags.PUBLIC.value, null, null, null),
                ImmutableField(player, "shared", groot, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, null),
                ImmutableField(player, "logger", logger, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null),
                // A logger the player isn't made with: not final, so not the one it keeps.
                ImmutableField(player, "lastLogger", logger, AccessFlags.PUBLIC.value, null, null, null),
                if (twoLoggerFields) ImmutableField(player, "otherLogger", logger, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null) else null,
            ),
        )
        // The Reels viewer's logger keeps the ClipsViewerConfig it's made with; the feed's is made
        // without one, and the helper keeps one but is no logger.
        val madeWithConfig = { type: String, superclass: String ->
            classDef(
                type,
                listOf(
                    method(type, "<init>", listOf(CLIPS_VIEWER_CONFIG, session), "V", 3, static = false, body = """
                        invoke-direct { p0 }, $superclass-><init>()V
                        iput-object p1, p0, $type->config:$CLIPS_VIEWER_CONFIG
                        return-void
                    """),
                ),
                listOf(ImmutableField(type, "config", CLIPS_VIEWER_CONFIG, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null)),
                superclass,
            )
        }
        val loggers = listOf(
            classDef(logger, emptyList()),
            classDef(
                feedLogger,
                listOf(
                    method(feedLogger, "<init>", listOf(session), "V", 2, static = false, body = """
                        invoke-direct { p0 }, $logger-><init>()V
                        return-void
                    """),
                ),
                superclass = logger,
            ),
            madeWithConfig(clipsHelper, objectType),
        ) + (0 until reelsLoggers).map { madeWithConfig(if (it == 0) reelsLogger else "Lfixture/ClipsVideoLogger$it;", logger) }
        // Shaped like 451's: the pause notes whether the reason is a tap's, then hands the reason on.
        val pause = { name: String ->
            method(groot, name, listOf(string), "V", 3, static = false, body = """
                const-string v0, "tapped"
                invoke-virtual { p1, v0 }, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
                iget-object v0, p0, $groot->core:$core
                invoke-virtual { v0, p1 }, $core->A0b(Ljava/lang/String;)V
                return-void
            """)
        }
        val grootPlayer = classDef(
            groot,
            listOfNotNull(
                method(groot, "A0S", listOf("Landroid/view/ViewGroup;", "Ljava/lang/Object;", "Ljava/lang/Integer;"), "V", 25, static = false, body = """
                    const-string v0, "$GROOT_PREPARE"
                    return-void
                """),
                method(groot, "A0X", listOf(string, "Z"), "V", 4, static = false, body = """
                    const-string v0, "retry"
                    const-string v0, "play_after_recovery"
                    return-void
                """),
                pause("A0V"),
                if (secondPause) pause("A0U") else null,
                // The other String method hands its parameter on beside a name of its own, and hands
                // the player underneath a String it loads, not its parameter: it isn't the pause.
                method(groot, "A0W", listOf(string), "V", 4, static = false, body = """
                    iget-object v1, p0, $groot->core:$core
                    const-string v0, "current_watching_module"
                    invoke-virtual { v1, v0, p1 }, $core->A07(Ljava/lang/String;Ljava/lang/String;)V
                    invoke-virtual { v1, v0 }, $core->A0b(Ljava/lang/String;)V
                    return-void
                """),
            ),
            listOf(ImmutableField(groot, "core", core, AccessFlags.PUBLIC.value, null, null, null)),
        )
        val autoplayChecker = classDef(
            checker,
            listOf(
                method(checker, "A01", emptyList(), "Z", 3, static = false, body = """
                    const-string v0, "VideoAutoplayChecker"
                    const-string v0, "egress_capping_enabled"
                    const/4 v1, 0x1
                    if-eqz v1, :done
                    const/4 v1, 0x0
                    return v1
                    :done
                    return v1
                """),
            ),
        )
        val fragmentActivity = classDef(
            FRAGMENT_ACTIVITY,
            listOf(
                method(FRAGMENT_ACTIVITY, "dispatchTouchEvent", listOf("Landroid/view/MotionEvent;"), "Z", 3, static = false, body = """
                    const/4 v0, 0x0
                    return v0
                """),
            ),
        )
        return listOfNotNull(videoPlayer, grootPlayer, autoplayChecker, if (activity) fragmentActivity else null) + loggers +
            reelClasses(reel) + playButtonClasses(buttons, twoStarts, clobberedEvent, binder, enumState, start, mergedVoidClick, outlinedClick) + storyClasses(story) +
            scrollerClasses(scroller) + carouselClasses(carousel) +
            ExtensionDex.classDef(TAP_TO_PLAY) + ExtensionDex.classDef(REEL_STATE_READER) + ExtensionDex.classDef(STORY_PLAYER_READER) +
            ExtensionDex.classDef(CAROUSEL_PAGE_READER)
    }

    /**
     * The view-based button's two binders, holding its string and both taking the button state, an
     * enum; the Litho button, holding that state and its start; and a lambda class whose invoke is the
     * button's click on one arm, handing the start to the data saver check, and another click on
     * the other, which branches to the instruction after that call. The event is p1, v6.
     */
    private fun playButtonClasses(
        buttons: Int,
        twoStarts: Boolean,
        clobberedEvent: Boolean,
        binder: Boolean,
        enumState: Boolean,
        start: Start,
        mergedVoid: Boolean,
        outlined: OutlinedCall?,
    ): List<ClassDef> {
        val binderClass = classDef(
            this.binder,
            listOf(
                method(this.binder, "A00", listOf("Landroid/content/Context;", "Lfixture/Module;", session, "Lfixture/Listener;", buttonState, "Lfixture/ButtonHolder;", "Z"), "V", 9, static = true, body = """
                    const-string v0, "$PLAY_BUTTON_BINDER"
                    return-void
                """),
                method(this.binder, "A01", listOf("Lfixture/Module;", session, "Lfixture/Listener;", buttonState, "Lfixture/ButtonHolder;", "Z"), "V", 8, static = true, body = """
                    const-string v0, "$PLAY_BUTTON_BINDER"
                    return-void
                """),
            ),
        )
        val stateClass = ImmutableClassDef(
            buttonState, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value or (if (enumState) AccessFlags.ENUM.value else 0),
            if (enumState) "Ljava/lang/Enum;" else "Ljava/lang/Object;", null, null, null, emptyList(), emptyList(),
        )
        val holderClass = classDef("Lfixture/ButtonHolder;", emptyList())
        val field = { owner: String, name: String, type: String -> ImmutableField(owner, name, type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null) }
        val buttonClasses = (0 until buttons).map { i ->
            val type = if (i == 0) button else "Lfixture/OtherPlayButton$i;"
            classDef(
                type,
                emptyList(),
                listOfNotNull(
                    field(type, "A00", "Lfixture/Module;"), field(type, "A01", session), field(type, "A02", function0),
                    field(type, "A04", buttonState), if (twoStarts) field(type, "A05", function0) else null,
                ),
            )
        }
        // 459's x86 build merges the click into a static void (Object event, lambda, int case): the
        // event in p0, the lambda in p1 and the case in p2, past the same five locals.
        val self = if (mergedVoid) "p1" else "p0"
        val event = if (mergedVoid) "p0" else "p1"
        val clickBody = """
            ${if (mergedVoid) "move v0, p2" else "iget v0, p0, $lambdas->kind:I"}
            if-eqz v0, :other
            ${if (clobberedEvent) "const/4 $event, 0x0" else ""}
            iget-object v0, $self, $lambdas->A01:$objectType
            check-cast v0, $button
            iget-object v1, v0, $button->A01:$session
            iget-object v2, v0, $button->A00:Lfixture/Module;
            iget-object v3, v0, $button->A02:$function0
            ${if (start == Start.WRITTEN_OVER) "const/4 v3, 0x0" else ""}
            const/4 v0, 0x0
            ${when (start) {
                Start.RUN -> ":run\ninvoke-interface { v3 }, $function0->invoke()$objectType"
                Start.RUN_OTHER -> ":run\ninvoke-interface { v4 }, $function0->invoke()$objectType"
                else -> "invoke-static { v0, v2, v1, ${if (start == Start.OTHER) "v4" else "v3"} }, $dataSaver"
            }}
            ${if (start == Start.TWO_CALLS) "invoke-static { v0, v2, v1, v3 }, $dataSaver" else ""}
            :done
            ${if (mergedVoid) "return-void" else "const/4 v0, 0x0\nreturn-object v0"}
            :other
            move-object $self, $event
            ${if (start == Start.READ_TWICE) "iget-object v4, v0, $button->A02:$function0" else ""}
            ${if (start == Start.RUN || start == Start.RUN_OTHER) "const/4 v3, 0x0\nconst/4 v4, 0x0\ngoto :run" else "goto :done"}
        """
        val clickMethods = if (outlined != null) {
            val click = "$lambdas->A01($objectType)$objectType"
            listOf(
                method(lambdas, "invoke", listOf(objectType), objectType, 4, static = false, body = """
                    iget v0, p0, $lambdas->kind:I
                    if-eqz v0, :other
                    ${if (outlined == OutlinedCall.EVENT_CLOBBERED) "const/4 p1, 0x0" else ""}
                    ${if (outlined == OutlinedCall.TWICE) "invoke-static { p0 }, $click" else ""}
                    invoke-static { ${if (outlined == OutlinedCall.ANOTHER_OBJECT) "p1" else "p0"} }, $click
                    move-result-object v0
                    return-object v0
                    :other
                    const/4 v0, 0x0
                    return-object v0
                """),
                method(lambdas, "A01", listOf(objectType), objectType, 3, static = true, body = """
                    check-cast p0, $lambdas
                    iget-object v1, p0, $lambdas->A01:$objectType
                    check-cast v1, $button
                    iget-object v0, v1, $button->A02:$function0
                    invoke-interface { v0 }, $function0->invoke()$objectType
                    const/4 v0, 0x0
                    return-object v0
                """),
            )
        } else if (mergedVoid) {
            listOf(
                method(lambdas, "invoke", listOf(objectType), objectType, 3, static = false, body = """
                    iget v0, p0, $lambdas->kind:I
                    invoke-static { p1, p0, v0 }, $lambdas->A0J($objectType${lambdas}I)V
                    const/4 v0, 0x0
                    return-object v0
                """),
                method(lambdas, "A0J", listOf(objectType, lambdas, "I"), "V", 8, static = true, body = clickBody),
            )
        } else {
            listOf(method(lambdas, "invoke", listOf(objectType), objectType, 7, static = false, body = clickBody))
        }
        val lambdaClass = classDef(lambdas, clickMethods, listOf(field(lambdas, "kind", "I"), field(lambdas, "A01", objectType)))
        return listOfNotNull(if (binder) binderClass else null) + stateClass + holderClass + buttonClasses + lambdaClass
    }

    /** How the lambda's invoke calls a click outlined into a static handed the lambda alone. */
    private enum class OutlinedCall { ONCE, TWICE, EVENT_CLOBBERED, ANOTHER_OBJECT }

    /** How the play button's click hands its start to the data saver check. */
    private enum class Start {
        /** As 449 does: read once, straight into the call's last argument. */
        HANDED_OVER,
        READ_TWICE,
        WRITTEN_OVER,
        OTHER,
        TWO_CALLS,
        /** As 459 does: read once and run by the click itself, with another case jumping onto that run. */
        RUN,
        RUN_OTHER,
    }

    /** How a test's Reels tap stand-ins differ from 449's. */
    private data class Reel(
        val secondPauseBranch: Boolean = false,
        /** The register the tap decides in, v1 in 449. */
        val decision: String = "v1",
        /** The decision's register holds an object before the branch. */
        val objectDecision: Boolean = false,
        /** The controller method the pause path calls, A0c in 449. */
        val pauseCall: String = "A0c",
        val privateSupplier: Boolean = false,
        val privateHolder: Boolean = false,
        val secondHolderAccessor: Boolean = false,
        val playerIsInterface: Boolean = true,
        val stateNames: List<String> = PLAYER_STATES,
        /** The player interface has no state accessor, and the controller asks its implementation's engine (457). */
        val heldState: Boolean = false,
        val privateEngine: Boolean = false,
    )

    /**
     * PauseAndMuteNavigator's tap, shaped like 449's: nine registers, the decision in v1, `this` in
     * v5, the resume path first and the pause path after the branch. Then the
     * ClipsVideoPlayerController it reaches through a Function0 field, whose pause looks up the
     * player for the holder on screen, the holder, the player interface, and its state enum.
     */
    private fun reelClasses(reel: Reel): List<ClassDef> {
        val d = reel.decision
        val wide = d == "v16"
        // Past v15, `this` is too, so the stand-in reads its field through a copy in v5.
        val self = if (wide) "v5" else "p0"
        val setDecision = { value: Int ->
            when {
                reel.objectDecision -> "iget-object $d, $self, $navigator->A03:$function0"
                wide -> "const/16 $d, 0x$value"
                else -> "const/4 $d, 0x$value"
            }
        }
        val tap = classDef(
            navigator,
            listOf(
                method(navigator, "A01", listOf("Landroid/view/View;", objectType, objectType), "V", if (wide) 24 else 9, static = false, body = """
                    ${if (wide) "move-object/from16 v5, p0" else ""}
                    const-string v0, "PauseAndMuteNavigator"
                    ${if (d == "p3") "" else setDecision(0)}
                    if-eqz p3, :decided
                    ${if (d == "p3") "" else setDecision(1)}
                    :decided
                    ${if (reel.secondPauseBranch) "if-eqz p2, :pause" else ""}
                    if-eqz $d, :pause
                    const-wide/16 v0, 0x0
                    return-void
                    :pause
                    const-string v3, "$CLIPS_PAUSE"
                    iget-object v0, $self, $navigator->A03:$function0
                    invoke-interface { v0 }, $function0->invoke()$objectType
                    move-result-object v2
                    check-cast v2, $controller
                    const/4 v0, 0x1
                    invoke-virtual { v2, v3, v0, v0 }, $controller->${reel.pauseCall}(Ljava/lang/String;ZZ)I
                    return-void
                """),
            ),
            listOf(ImmutableField(navigator, "A03", function0, if (reel.privateSupplier) AccessFlags.PRIVATE.value else AccessFlags.PUBLIC.value, null, null, null)),
        )
        val clipsController = classDef(
            controller,
            listOf(
                method(controller, "A0c", listOf(string, "Z", "Z"), "I", 7, static = false, body = """
                    const-string v0, "$REELS_PLAYER_PAUSE"
                    invoke-virtual { p0 }, $controller->A0f()$holder
                    move-result-object v2
                    if-eqz v2, :none
                    iget-object v0, p0, $controller->A0R:$lookup
                    invoke-virtual { v0, v2 }, $lookup->A01($holder)$reelPlayer
                    move-result-object v3
                    if-eqz v3, :none
                    invoke-interface { v3, p1 }, $reelPlayer->GS8(Ljava/lang/String;)I
                    move-result v0
                    return v0
                    :none
                    const/4 v0, 0x0
                    return v0
                """),
                method(controller, "A0f", emptyList(), holder, 2, static = false, body = """
                    const/4 v0, 0x0
                    return-object v0
                """),
            ) + (if (reel.secondHolderAccessor) listOf(method(controller, "A0g", emptyList(), holder, 2, static = false, body = """
                    const/4 v0, 0x0
                    return-object v0
                """)) else emptyList()) + (if (reel.heldState) listOf(method(controller, "A1t", listOf("I"), "Z", 4, static = false, body = """
                    invoke-virtual { p0 }, $controller->A0f()$holder
                    move-result-object v0
                    iget-object v1, p0, $controller->A0R:$lookup
                    invoke-virtual { v1, v0 }, $lookup->A01($holder)$reelPlayer
                    move-result-object v0
                    if-eqz v0, :none
                    check-cast v0, $reelPlayerImpl
                    iget-object v0, v0, $reelPlayerImpl->A0B:$reelEngine
                    if-eqz v0, :none
                    invoke-virtual { v0 }, $reelEngine->A0Q()$state
                    move-result-object v1
                    :none
                    const/4 v0, 0x0
                    return v0
                """)) else emptyList()),
            listOf(ImmutableField(controller, "A0R", lookup, AccessFlags.PUBLIC.value, null, null, null)),
        )
        val players = classDef(
            lookup,
            listOf(
                method(lookup, "A01", listOf(holder), reelPlayer, 3, static = false, body = """
                    const/4 v0, 0x0
                    return-object v0
                """),
            ),
        )
        val holderClass = ImmutableClassDef(
            holder, if (reel.privateHolder) 0 else AccessFlags.PUBLIC.value, objectType, null, null, null, emptyList(), emptyList(),
        )
        val playerInterface = ImmutableClassDef(
            reelPlayer, AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value or (if (reel.playerIsInterface) AccessFlags.INTERFACE.value else 0),
            objectType, null, null, null,
            emptyList(),
            listOfNotNull(abstractMethod(reelPlayer, "GS8", listOf(string), "I"), if (reel.heldState) null else abstractMethod(reelPlayer, "Cyy", emptyList(), state)),
        )
        val implClass = ImmutableClassDef(
            reelPlayerImpl, AccessFlags.PUBLIC.value, objectType, listOf(reelPlayer), null, null,
            listOf(ImmutableField(reelPlayerImpl, "A0B", reelEngine, AccessFlags.PUBLIC.value, null, null, null)), emptyList(),
        )
        val engineClass = ImmutableClassDef(
            reelEngine, if (reel.privateEngine) 0 else AccessFlags.PUBLIC.value, objectType, null, null, null, emptyList(),
            listOf(method(reelEngine, "A0Q", emptyList(), state, 2, static = false, body = """
                const/4 v0, 0x0
                return-object v0
            """)),
        )
        val stateEnum = ImmutableClassDef(
            state, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value or AccessFlags.ENUM.value, "Ljava/lang/Enum;", null, null, null,
            emptyList(),
            listOf(
                method(state, "<clinit>", emptyList(), "V", 1, static = true, body = reel.stateNames.joinToString("\n") { "const-string v0, \"$it\"" } + "\nreturn-void"),
            ),
        )
        return listOf(tap, clipsController, players, holderClass, playerInterface, stateEnum) +
            if (reel.heldState) listOf(implClass, engineClass) else emptyList()
    }

    /** How a test's story player stand-ins differ from 449's. */
    private data class Story(
        val fragment: Boolean = true,
        /** A second player over IgGrootPlayer, beside the one 449 has. */
        val secondGrootPlayer: Boolean = false,
        val pauseSetsFlag: Boolean = true,
        val resumeClearsFlag: Boolean = true,
        /** The resume writes over `this` before it reads the flag. */
        val thisWrittenOver: Boolean = false,
        val privateGroot: Boolean = false,
    )

    /**
     * The story viewer, shaped like 449's: its video player field, its pause and resume logging
     * their strings and calling the player, the player interface, the player over IgGrootPlayer with
     * its bound flag, its resume flag and a preparing flag, and the other player over
     * IgVideoPlayerImpl, which the patch leaves alone.
     */
    private fun storyClasses(story: Story): List<ClassDef> {
        val flagField = { owner: String, name: String -> ImmutableField(owner, name, "Z", AccessFlags.PUBLIC.value, null, null, null) }
        val viewer = classDef(
            REEL_VIEWER_FRAGMENT,
            listOf(
                method(REEL_VIEWER_FRAGMENT, "A10", listOf(REEL_VIEWER_FRAGMENT, string), "V", 3, static = true, body = """
                    iget-object v0, p0, $REEL_VIEWER_FRAGMENT->$VIDEO_PLAYER_FIELD:$storyPlayerInterface
                    invoke-interface { v0, p1 }, $storyPlayerInterface->GS9($string)V
                    const-string v1, "$PAUSE_STORY"
                    return-void
                """),
                method(REEL_VIEWER_FRAGMENT, "A11", listOf(REEL_VIEWER_FRAGMENT, string, "Z"), "V", 5, static = true, body = """
                    const-string v1, "${RESUME_STORY[0]}"
                    iget-object v0, p0, $REEL_VIEWER_FRAGMENT->$VIDEO_PLAYER_FIELD:$storyPlayerInterface
                    invoke-interface { v0, p1, p2 }, $storyPlayerInterface->Gk2(${string}Z)V
                    const-string v1, "${RESUME_STORY[1]}"
                    return-void
                """),
            ),
            listOf(ImmutableField(REEL_VIEWER_FRAGMENT, VIDEO_PLAYER_FIELD, storyPlayerInterface, AccessFlags.PUBLIC.value, null, null, null)),
        )
        val playerInterface = ImmutableClassDef(
            storyPlayerInterface, AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value or AccessFlags.INTERFACE.value,
            objectType, null, null, null, emptyList(),
            listOf(abstractMethod(storyPlayerInterface, "GS9", listOf(string), "V"), abstractMethod(storyPlayerInterface, "Gk2", listOf(string, "Z"), "V")),
        )
        val self = "p0"
        val implementer = { type: String, heldType: String ->
            ImmutableClassDef(
                type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, objectType, listOf(storyPlayerInterface), null, null,
                listOf(
                    ImmutableField(type, "A0E", heldType, if (story.privateGroot) AccessFlags.PRIVATE.value else AccessFlags.PUBLIC.value, null, null, null),
                    flagField(type, "A0T"), flagField(type, "A0W"), flagField(type, "A0i"),
                ),
                listOf(
                    method(type, "GS9", listOf(string), "V", 6, static = false, body = """
                        const/4 v2, 0x1
                        ${if (story.pauseSetsFlag) "iput-boolean v2, $self, $type->A0W:Z" else ""}
                        return-void
                    """),
                    method(type, "Gk2", listOf(string, "Z"), "V", 10, static = false, body = """
                        ${if (story.thisWrittenOver) "move-object/from16 p0, p0" else ""}
                        const/4 v4, 0x0
                        iget-boolean v0, $self, $type->A0i:Z
                        if-eqz v0, :end
                        iget-boolean v0, $self, $type->A0W:Z
                        if-eqz v0, :end
                        ${if (story.resumeClearsFlag) "iput-boolean v4, $self, $type->A0W:Z" else ""}
                        iget-boolean v0, $self, $type->A0T:Z
                        if-nez v0, :end
                        return-void
                        :end
                        return-void
                    """),
                ),
            )
        }
        return listOfNotNull(
            if (story.fragment) viewer else null,
            playerInterface,
            implementer(storyPlayer, groot),
            implementer(storyPlayerOther, if (story.secondGrootPlayer) groot else player),
        )
    }

    /** How a test's auto scroller stand-ins differ from 449's. */
    private data class Scroller(
        /** The event the move logs, null for none at all. */
        val event: String? = AUTOPLAY_SCROLL_EVENT,
        /** A second method elsewhere loading the same event. */
        val secondMove: Boolean = false,
        val instance: Boolean = false,
        val extendsObject: Boolean = false,
        /** The move reads a second field the scroller inherits. */
        val secondPagerField: Boolean = false,
        /** The pager's move takes the position. */
        val moveTakesAnInt: Boolean = false,
        /** A second call on the pager taking nothing and returning nothing. */
        val secondMoveCall: Boolean = false,
        /** The move is called on a pager read from the scroller's own field. */
        val moveOnOther: Boolean = false,
        /** The move is called on the pager field read off another scroller the scroller holds. */
        val pagerOffAnother: Boolean = false,
        /** The no-pager path jumps straight to the move. */
        val jumpToMove: Boolean = false,
        /** The no-pager path jumps to the null check between the pager's read and the move. */
        val jumpBetween: Boolean = false,
        /** The move writes over the scroller before it reads the pager the second time. */
        val scrollerWrittenOver: Boolean = false,
    )

    /**
     * The auto scroller's move, shaped like 449's 07SD.A03: static, (scroller, flag), ten registers,
     * the scroller in v8. It reads the pager from the field its superclass keeps first thing, and when
     * there's none it goes back with no item; then it reads the pager again, checks it, moves it on,
     * writes over the scroller once it's done with it, and logs its event. Beside it, Up next's own
     * move, which moves the same pager and logs an event of its own.
     */
    private fun scrollerClasses(s: Scroller): List<ClassDef> {
        val item = "Lfixture/ClipsItem;"
        val pagerRead = "iget-object v0, p0, $scrollerBase->A02:$pager"
        val move = method(scrollerType, "A03", listOf(scrollerType, "Z"), "V", 10, static = !s.instance, body = """
            const-string v0, "ClipsAutoScroller"
            $pagerRead
            if-eqz v0, :none
            invoke-virtual { v0 }, $pager->A0N()$item
            move-result-object v2
            :got
            ${if (s.secondPagerField) "iget-object v5, p0, $scrollerBase->A01:$pager" else ""}
            iget v3, p0, $scrollerType->A00:I
            const/4 v4, 0x1
            iput-boolean v4, p0, $scrollerType->A07:Z
            ${if (s.scrollerWrittenOver) "iget-object p0, p0, $scrollerType->A0E:$session" else ""}
            ${if (s.pagerOffAnother) "iget-object v5, p0, $scrollerType->A0T:$scrollerBase" else ""}
            ${if (s.moveOnOther) "iget-object v0, p0, $scrollerType->A0S:$pager" else if (s.pagerOffAnother) "iget-object v0, v5, $scrollerBase->A02:$pager" else pagerRead}
            :check
            if-eqz v0, :moved
            :move
            ${if (s.moveTakesAnInt) "invoke-virtual { v0, v3 }, $pager->A0X(I)V" else "invoke-virtual { v0 }, $pager->A0X()V"}
            ${if (s.secondMoveCall) "invoke-virtual { v0 }, $pager->A0Y()V" else ""}
            :moved
            iget-object p0, p0, $scrollerType->A0E:$session
            const-string v0, "${s.event ?: "from_timer"}"
            return-void
            :none
            const/4 v2, 0x0
            goto ${if (s.jumpToMove) ":move" else if (s.jumpBetween) ":check" else ":got"}
        """)
        val field = { owner: String, name: String, type: String -> ImmutableField(owner, name, type, AccessFlags.PUBLIC.value, null, null, null) }
        val base = ImmutableClassDef(
            scrollerBase, AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, objectType, null, null, null,
            listOf(field(scrollerBase, "A01", pager), field(scrollerBase, "A02", pager)), emptyList(),
        )
        val scrollerClass = ImmutableClassDef(
            scrollerType, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, if (s.extendsObject) objectType else scrollerBase, null, null, null,
            listOf(field(scrollerType, "A00", "I"), field(scrollerType, "A07", "Z"), field(scrollerType, "A0E", session), field(scrollerType, "A0S", pager), field(scrollerType, "A0T", scrollerBase)),
            listOf(move),
        )
        val upNextClass = classDef(upNext, listOf(method(upNext, "A00", listOf(upNext, "Z"), "V", 3, static = true, body = """
            iget-object v0, p0, $scrollerBase->A02:$pager
            invoke-virtual { v0 }, $pager->A0X()V
            const-string v0, "instagram_clips_viewer_up_next_scroll"
            return-void
        """)))
        val other = if (s.secondMove) classDef("Lfixture/OtherScroller;", listOf(method("Lfixture/OtherScroller;", "A00", emptyList(), "V", 1, static = true, body = """
            const-string v0, "$AUTOPLAY_SCROLL_EVENT"
            return-void
        """))) else null
        return listOfNotNull(base, scrollerClass, upNextClass, other)
    }

    /** How a test's carousel stand-ins differ from 460's. */
    private data class Carousel(
        /** What the listener counts swipes under, null for nothing at all. */
        val swiped: String? = CAROUSELS_SWIPED,
        /** A second listener elsewhere loading the count and asking the check. */
        val secondListener: Boolean = false,
        val static: Boolean = false,
        /** The listener asks the check a second time. */
        val secondAsk: Boolean = false,
        /** A branch lands right after the check's answer, where the hook would go. */
        val jumpToHook: Boolean = false,
        /** The listener writes over the page before ahead of the check. */
        val pageWrittenOver: Boolean = false,
        /** The controller's stop loads no "scroll". */
        val stopWithoutReason: Boolean = false,
        /** The listener stops the feed's video whatever the page before is. */
        val unguardedStop: Boolean = false,
        /** The listener holds a second field of the carousel's type. */
        val secondCarouselField: Boolean = false,
        /** The helper's field holding the controller isn't public. */
        val hiddenLazy: Boolean = false,
    )

    /**
     * The feed carousel's page listener, shaped like 460's 046f.G1V: (page, page before, flag), twelve
     * registers, `this` in v8. When the new page is a video it asks the autoplay check, and on a yes
     * asks the feed's video controller (through a field of its helper) whether it's suspended, where
     * Instagram starts the page. When the new page is a photo it asks whether the page before is a
     * video and, if so, has the controller stop the feed's video, which hands the player "scroll".
     */
    private fun carouselClasses(c: Carousel): List<ClassDef> {
        val pageCheck = "$carouselMedia->A08(${carouselType}I)Z"
        val controllerOf = { register: String -> """
            iget-object $register, v5, $carouselHelper->A07:$lazyType
            invoke-interface { $register }, $lazyType->getValue()$objectType
            move-result-object $register
            check-cast $register, $feedController
        """ }
        val listen = method(carouselListener, "G1V", listOf("I", "I", "Z"), "V", 12, static = c.static, body = """
            move-object v7, p0
            iget-object v6, v7, $carouselListener->A04:$carouselType
            iget-object v5, v7, $carouselListener->A06:$carouselHelper
            ${if (c.pageWrittenOver) "const/4 p2, 0x0" else ""}
            move v4, p2
            ${c.swiped?.let { "const-string v0, \"$it\"" } ?: ""}
            ${if (c.jumpToHook) "if-eqz v4, :answered" else ""}
            invoke-static { v6, p1 }, $pageCheck
            move-result v0
            if-eqz v0, :photo
            sget-object v0, $checker->instance:$checker
            invoke-virtual { v0 }, $checker->A01()Z
            move-result v0
            ${if (c.jumpToHook) ":answered" else ""}
            if-eqz v0, :waits
            ${if (c.secondAsk) "invoke-virtual { v1 }, $checker->A01()Z" else ""}
            ${controllerOf("v1")}
            invoke-virtual { v1 }, $feedController->A0e()Z
            :waits
            return-void
            :photo
            ${if (c.unguardedStop) "" else "invoke-static { v6, v4 }, $pageCheck"}
            ${if (c.unguardedStop) "" else "move-result v0"}
            ${if (c.unguardedStop) "" else "if-eqz v0, :done"}
            ${controllerOf("v0")}
            invoke-virtual { v0 }, $feedController->A0U()V
            :done
            return-void
        """)
        val field = { owner: String, name: String, type: String, flags: Int -> ImmutableField(owner, name, type, flags, null, null, null) }
        val shown = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        val listener = classDef(
            carouselListener, listOf(listen),
            listOfNotNull(
                field(carouselListener, "A04", carouselType, shown),
                field(carouselListener, "A06", carouselHelper, shown),
                if (c.secondCarouselField) field(carouselListener, "A09", carouselType, shown) else null,
            ),
        )
        val helper = classDef(
            carouselHelper, emptyList(),
            listOf(
                field(carouselHelper, "A04", session, shown),
                field(carouselHelper, "A07", lazyType, if (c.hiddenLazy) AccessFlags.PRIVATE.value or AccessFlags.FINAL.value else shown),
            ),
        )
        val media = classDef(carouselMedia, listOf(method(carouselMedia, "A08", listOf(carouselType, "I"), "Z", 3, static = true, body = """
            const/4 v0, 0x0
            return v0
        """)))
        val lazy = ImmutableClassDef(
            lazyType, AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value, objectType, null, null, null,
            emptyList(), listOf(abstractMethod(lazyType, "getValue", emptyList(), objectType)),
        )
        val controllerClass = classDef(
            feedController,
            listOf(
                method(feedController, "A0U", emptyList(), "V", 4, static = false, body = """
                    iget-object v0, p0, $feedController->A0J:$feedPlayer
                    const-string v1, "${if (c.stopWithoutReason) "pause" else SCROLL_STOP}"
                    const/4 v2, 0x0
                    invoke-virtual { v0, v1, v2 }, $feedPlayer->A0R(Ljava/lang/String;Z)V
                    return-void
                """),
                method(feedController, "A0e", emptyList(), "Z", 2, static = false, body = """
                    const/4 v0, 0x0
                    return v0
                """),
            ),
            listOf(field(feedController, "A0J", feedPlayer, shown)),
        )
        val other = if (c.secondListener) classDef("Lfixture/OtherCarouselListener;", listOf(
            method("Lfixture/OtherCarouselListener;", "A00", emptyList(), "V", 2, static = false, body = """
                const-string v0, "$CAROUSELS_SWIPED"
                invoke-virtual { p0 }, $checker->A01()Z
                return-void
            """),
        )) else null
        return listOfNotNull(listener, helper, classDef(carouselType, emptyList()), media, lazy, controllerClass, other)
    }

    private fun abstractMethod(owner: String, name: String, parameters: List<String>, returns: String): Method = ImmutableMethod(
        owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns,
        AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, null, null, null,
    )

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, registers: Int, static: Boolean, body: String): Method {
        val flags = AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0)
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(registers, emptyList(), null, null),
            ),
        )
        mutable.addInstructionsWithLabels(0, body.trimIndent())
        return ImmutableMethod.of(mutable)
    }

    private fun classDef(type: String, methods: List<Method>, fields: List<ImmutableField> = emptyList(), superclass: String = objectType): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value, superclass, null, null, null, fields, methods)
}
