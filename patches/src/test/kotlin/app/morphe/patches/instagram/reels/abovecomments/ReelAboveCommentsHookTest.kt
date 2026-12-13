/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.abovecomments

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.direct.lock.HIDDEN_CHATS_TAP
import app.morphe.patches.instagram.direct.lock.findHiddenChatsTouch
import app.morphe.patches.instagram.direct.lock.hookHiddenChatsTouch
import app.morphe.patches.instagram.media.taptoplay.FRAGMENT_ACTIVITY
import app.morphe.patches.instagram.media.taptoplay.TOUCH as TAP_CLOCK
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
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Control the reel above comments (#665): the sheet's hooks, the touch hook and the filled stubs. */
class ReelAboveCommentsHookTest {
    private val manager = "Lfixture/WatchAndCommentViewManager;"
    private val controller = "Lfixture/ClipsVideoPlayerController;"
    private val player = "Lfixture/VideoPlayer;"
    private val reason = "Lfixture/DismissReason;"
    private val view = "Landroid/view/View;"
    private val lazy = "Lfixture/Lazy;"
    private val sheet = "Lfixture/BottomSheet;"
    private val sheetController = "Lfixture/SheetController;"
    private val hooks = listOf(SHEET_MOVED, SHEET_TAPPED, SHEET_TOUCH, LAID_OUT, SHEET_SEEN)
    private val stubs = listOf(
        "mediaView(Ljava/lang/Object;)Landroid/view/View;",
        "sheetOpen(Ljava/lang/Object;)I",
        "controllerOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "playingNow(Ljava/lang/Object;)I",
        "pausePlayer(Ljava/lang/Object;)V",
        "resumePlayer(Ljava/lang/Object;)V",
        "setPlayerSpeed(Ljava/lang/Object;F)V",
        "soundButton(Ljava/lang/Object;)Landroid/view/View;",
        "sheetTop(Ljava/lang/Object;)I",
        "sheetRoom(Ljava/lang/Object;)I",
        "moveSheet(Ljava/lang/Object;F)V",
    )

    /** Every hook the patch writes is in the ReelAboveComments the bundle ships, public and static, and so is every stub. */
    @Test
    fun theHooksAndStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(REEL_ABOVE_COMMENTS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (signature in hooks.map { it.substringAfter("->") } + stubs) {
            assertTrue("$signature is not in the extension: $declared", signature in declared)
        }
    }

    /**
     * The sheet tells the extension it moved first thing; each answer of the tap callback goes through
     * the tap hook, with a branch onto a return landing on the hook; every touch reaches the touch hook
     * first thing in the activity; and the stubs read the manager's fields and call the controller with
     * the arguments Instagram's own tap uses.
     */
    @Test
    fun everyHookGoesInAndEveryStubIsFilled() {
        val context = PatchContexts.of(classes())

        context.reelAboveComments()

        val height = context.method(manager, "heightChanged")
        // Four locals, then this and the height.
        assertCall("the sheet-moved hook", height[0], SHEET_MOVED, listOf(4, 5))
        // Two locals, then the bottom sheet.
        assertCall("the sheet-seen hook", context.method(manager, "sheetAt")[0], SHEET_SEEN, listOf(2))

        val tap = context.method(manager, "tapConfirmed")
        val sites = tap.indices.filter { tap[it].referenceText() == SHEET_TAPPED }
        assertEquals("a tap hook in front of each return", 2, sites.size)
        for (site in sites) {
            // Three locals, then this and the event; the answer is v0.
            assertCall("the tap hook", tap[site], SHEET_TAPPED, listOf(0, 3, 4))
            assertEquals(Opcode.MOVE_RESULT, tap[site + 1].opcode)
            assertEquals(0, (tap[site + 1] as OneRegisterInstruction).registerA)
            assertEquals(Opcode.RETURN, tap[site + 2].opcode)
        }
        val branch = tap.indexOfFirst { it.opcode == Opcode.IF_EQZ }
        assertEquals("the branch onto the first return lands on its hook", sites[0], tap.target(branch))
        assertTrue("a branch lands on a return past its hook", tap.branchTargets().none { tap[it].opcode == Opcode.RETURN })

        val touch = context.method(FRAGMENT_ACTIVITY, "dispatchTouchEvent")
        assertCall("the touch hook", touch[0], SHEET_TOUCH, listOf(1, 2))

        val media = context.method(REEL_ABOVE_COMMENTS, "mediaView")
        assertEquals(listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.RETURN_OBJECT), media.take(3).map { it.opcode })
        assertEquals("$manager->media:$view", media[1].referenceText())
        val open = context.method(REEL_ABOVE_COMMENTS, "sheetOpen")
        assertEquals(
            listOf("$manager->open:Z", "$manager->dismissing:Z"),
            open.filter { it.opcode == Opcode.IGET_BOOLEAN }.map { it.referenceText() },
        )
        val controllerOf = context.method(REEL_ABOVE_COMMENTS, "controllerOf")
        assertEquals("$manager->controller:$controller", controllerOf[1].referenceText())
        val playing = context.method(REEL_ABOVE_COMMENTS, "playingNow")
        assertEquals(
            listOf("$controller->current()$player", "$controller->playing($player)Z"),
            playing.mapNotNull { it.methodRef()?.text() },
        )
        val pause = context.method(REEL_ABOVE_COMMENTS, "pausePlayer")
        assertEquals(listOf(TAP_PAUSE_REASON), pause.mapNotNull { it.string() })
        assertEquals("$controller->pause(Ljava/lang/String;ZZ)V", pause.single { it.opcode == Opcode.INVOKE_VIRTUAL }.methodRef()?.text())
        val resume = context.method(REEL_ABOVE_COMMENTS, "resumePlayer")
        assertEquals(listOf(TAP_RESUME_REASON), resume.mapNotNull { it.string() })
        val resumeCall = resume.single { it.opcode == Opcode.INVOKE_VIRTUAL_RANGE }
        assertEquals("$controller->resume(Ljava/lang/String;JZZZ)V", resumeCall.methodRef()?.text())
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), resumeCall.registers())
        val speed = context.method(REEL_ABOVE_COMMENTS, "setPlayerSpeed")
        assertEquals("$controller->speed(Lkotlin/jvm/functions/Function1;F)V", speed.single { it.opcode == Opcode.INVOKE_VIRTUAL }.methodRef()?.text())

        // The sound button hook goes right before the layout's return, taking the branch onto it, with
        // the register the layout moved the manager into, since Redex reuses p0.
        val layout = context.method(manager, "layout")
        val placed = layout.indices.single { layout[it].referenceText() == LAID_OUT }
        assertEquals(Opcode.INVOKE_STATIC_RANGE, layout[placed].opcode)
        assertEquals("four locals; the manager was moved into v3", listOf(3), layout[placed].registers())
        assertEquals(Opcode.RETURN_VOID, layout[placed + 1].opcode)
        val skip = layout.indexOfFirst { it.opcode == Opcode.IF_EQZ }
        assertEquals("the branch onto the return lands on the hook", placed, layout.target(skip))
        val button = context.method(REEL_ABOVE_COMMENTS, "soundButton")
        assertEquals("$manager->sound:$lazy", button.single { it.opcode == Opcode.IGET_OBJECT }.referenceText())
        assertEquals("$lazy->getValue()Ljava/lang/Object;", button.single { it.opcode == Opcode.INVOKE_INTERFACE }.methodRef()?.text())
        assertEquals(listOf(Opcode.RETURN_OBJECT, Opcode.RETURN_OBJECT), button.filter { it.opcode == Opcode.RETURN_OBJECT }.map { it.opcode })

        // Move comments up to the reel reads the top the layout stored, asks the bottom sheet its room
        // and moves it through its own height call, saying not to tell the listeners.
        val top = context.method(REEL_ABOVE_COMMENTS, "sheetTop")
        assertEquals(listOf(Opcode.CHECK_CAST, Opcode.IGET, Opcode.RETURN), top.take(3).map { it.opcode })
        assertEquals("$manager->top:I", top[1].referenceText())
        val room = context.method(REEL_ABOVE_COMMENTS, "sheetRoom")
        assertEquals(sheet, room[0].referenceText())
        assertEquals("$sheet->room()I", room.single { it.opcode == Opcode.INVOKE_VIRTUAL }.methodRef()?.text())
        val move = context.method(REEL_ABOVE_COMMENTS, "moveSheet")
        assertEquals(sheet, move[0].referenceText())
        assertEquals(listOf(Opcode.CONST_4), move.filter { it.opcode == Opcode.CONST_4 }.map { it.opcode })
        assertEquals("quiet", 0, (move[1] as NarrowLiteralInstruction).narrowLiteral)
        val moveCall = move.single { it.opcode == Opcode.INVOKE_VIRTUAL }
        assertEquals("$sheet->move(ZF)V", moveCall.methodRef()?.text())
        assertEquals("one local, then the sheet and the share: the sheet, false, the share", listOf(1, 0, 2), moveCall.registers())
    }

    /** 458's height call takes the share first, (FZ)V, and the stub hands it the share and false that way round. */
    @Test
    fun aHeightCallTakingTheShareFirstGetsItFirst() {
        val context = PatchContexts.of(classes(Shape(shareFirst = true)))

        context.reelAboveComments()

        val move = context.method(REEL_ABOVE_COMMENTS, "moveSheet")
        assertEquals("quiet", 0, (move[1] as NarrowLiteralInstruction).narrowLiteral)
        val moveCall = move.single { it.opcode == Opcode.INVOKE_VIRTUAL }
        assertEquals("$sheet->move(FZ)V", moveCall.methodRef()?.text())
        assertEquals("one local, then the sheet and the share: the sheet, the share, false", listOf(1, 2, 0), moveCall.registers())
    }

    /** With the manager left in p0, the layout's hook reads p0. */
    @Test
    fun theSoundButtonHookReadsTheManagerWhereItStays() {
        val context = PatchContexts.of(classes(Shape(managerMoved = false)))

        context.reelAboveComments()

        val layout = context.method(manager, "layout")
        val placed = layout.indices.single { layout[it].referenceText() == LAID_OUT }
        assertEquals("four locals, then the manager", listOf(4), layout[placed].registers())
    }

    /**
     * Tap to play's TapClock stays first in the activity and the touch hook goes right after it. When
     * Hidden chats' double tap, a hook that can answer for the touch, is already in, the touch hook
     * goes ahead of it, and either way each hook goes in once.
     */
    @Test
    fun theTouchHookFollowsTapToPlay() {
        val watched = setOf(TAP_CLOCK, SHEET_TOUCH, HIDDEN_CHATS_TAP)
        val first = PatchContexts.of(classes(Shape(tapClock = true)))
        hookHiddenChatsTouch(first.findHiddenChatsTouch())
        first.reelAboveComments()
        val before = first.method(FRAGMENT_ACTIVITY, "dispatchTouchEvent").mapNotNull { it.referenceText() }.filter { it in watched }
        assertEquals(listOf(TAP_CLOCK, SHEET_TOUCH, HIDDEN_CHATS_TAP), before)

        val second = PatchContexts.of(classes(Shape(tapClock = true)))
        second.reelAboveComments()
        assertEquals(listOf(TAP_CLOCK, SHEET_TOUCH), second.method(FRAGMENT_ACTIVITY, "dispatchTouchEvent").take(2).map { it.referenceText() })
        hookHiddenChatsTouch(second.findHiddenChatsTouch())
        val after = second.method(FRAGMENT_ACTIVITY, "dispatchTouchEvent").mapNotNull { it.referenceText() }.filter { it in watched }
        assertEquals("TapClock stays first", TAP_CLOCK, after.first())
        assertEquals("each hook goes in once", watched, after.toSet())
        assertEquals(3, after.size)
    }

    /** A build the patch can't read fails at patch time, saying what it found, before anything is written. */
    @Test
    fun aBuildThePatchCantReadFailsBeforeAnythingChanges() {
        val cases = listOf(
            Shape(tapLoaders = 0) to "loading \"$SHEET_AUDIO_TAP\", its onBottomSheetSingleTapConfirmed, found 0",
            Shape(tapLoaders = 2) to "loading \"$SHEET_AUDIO_TAP\", its onBottomSheetSingleTapConfirmed, found 2",
            Shape(heightChanged = 0) to "its onBottomSheetHeightChanged, found 0",
            Shape(heightChanged = 2) to "its onBottomSheetHeightChanged, found 2",
            Shape(managerPublic = false) to "the manager $manager isn't public",
            Shape(heightLoops = true) to "jumps back to its first instruction",
            Shape(pauseTraced = false) to "loading \"$PLAYER_PAUSE_TRACE\", its pauseCurrentPlayer, found 0",
            Shape(controllerPublic = false) to "the controller $controller isn't public",
            Shape(resumeTakesInt = true) to "one instance (Ljava/lang/String;JZZZ)V method, its resumeCurrentPlayer, found 0",
            Shape(pausePublic = false) to "isn't public, so the extension can't call it",
            Shape(controllerFields = 2) to "has 2 $controller fields, expected one",
            Shape(controllerFieldPublic = false) to "isn't public, so the extension can't read it",
            Shape(openedPauses = false) to "its onFullyOpened, found 0",
            Shape(currentGetters = 2) to "makes 2 calls on the controller returning $player",
            Shape(mediaFound = false) to "finds no view",
            Shape(mediaElsewhere = true) to "somewhere other than a View field of the manager",
            Shape(mediaPublic = false) to "->media isn't a public instance field",
            Shape(dismissReasonEnum = false) to "its onBottomSheetDismissStarted, found 0",
            Shape(openCleared = false) to "doesn't clear open",
            Shape(dismissSetsOpenFirst = true) to "sets the open flag open first",
            Shape(eventOverwritten = true) to "writes over parameter 0",
            Shape(thisOverwritten = true) to "writes over this",
            Shape(tapRegisters = 20) to "past v15",
            Shape(activity = false) to "this build has no $FRAGMENT_ACTIVITY",
            Shape(soundChecked = false) to "checks a tap against 0 lazily made views of the manager, expected one: its sound button",
            Shape(soundPublic = false) to "->sound isn't a public instance field",
            Shape(lazyPublic = false) to "$lazy isn't a public interface",
            Shape(layouts = 0) to "makes 0 static calls taking the manager and the height, expected one: its layout",
            Shape(layouts = 2) to "makes 2 static calls taking the manager and the height",
            Shape(layoutPlaces = 0) to "puts the sound button sound with setY 0 times, expected once",
            Shape(layoutPlaces = 2) to "puts the sound button sound with setY 2 times, expected once",
            Shape(layoutReturns = 2) to "has 2 returns, expected one",
            Shape(managerOverwritten = true) to "keeps the manager in no register it leaves alone",
            Shape(heightStored = false) to "doesn't store its height in an int field of the manager before it branches or calls",
            Shape(topPublic = false) to "->top isn't a public instance field",
            Shape(readers = 0) to "has 0 static methods reading where a bottom sheet sits in the window, expected one",
            Shape(readers = 2) to "has 2 static methods reading where a bottom sheet sits in the window, expected one",
            Shape(readerLoops = true) to "->sheetAt($sheet)Ljava/lang/Integer; jumps back to its first instruction",
            Shape(sheetInApp = false) to "the bottom sheet $sheet isn't in the app",
            Shape(sheetPublic = false) to "the bottom sheet $sheet isn't public, so the extension can't reach it",
            Shape(movers = 0) to "to have one instance (ZF)V or (FZ)V method, its height call, found 0",
            Shape(movers = 2) to "to have one instance (ZF)V or (FZ)V method, its height call, found 2",
            Shape(moverStartsFromRoom = false) to "->move(ZF)V doesn't start from a static call answering the sheet's room",
            Shape(rooms = 0) to "()I method calling $sheetController->room($sheetController)I, its room, found 0",
            Shape(rooms = 2) to "()I method calling $sheetController->room($sheetController)I, its room, found 2",
            Shape(moverPublic = false) to "$sheet->move(ZF)V isn't public, so the extension can't call it",
            Shape(roomPublic = false) to "$sheet->room()I isn't public, so the extension can't call it",
        )
        for ((shape, expected) in cases) {
            val classes = classes(shape)
            val context = PatchContexts.of(classes)
            val failure = assertThrows(expected, PatchException::class.java) { context.reelAboveComments() }
            assertTrue("$expected: ${failure.message}", failure.message!!.contains(expected))
            assertTrue("$expected: ${failure.message}", failure.message!!.startsWith("Control the reel above comments: "))
            val written = classes.map { it.type }.distinct().filter { it != REEL_ABOVE_COMMENTS }
                .flatMap { type -> context.classDefByOrNull(type)?.methods?.toList().orEmpty() }
                .filter { method -> method.code().any { it.referenceText() in hooks } }
            assertTrue("$expected: something was written to ${written.map { it.name }}", written.isEmpty())
            val filled = context.classDefBy(REEL_ABOVE_COMMENTS).methods
                .filter { stub -> "${stub.name}(${stub.parameterTypes.joinToString("")})${stub.returnType}" in stubs }
                .filter { stub -> stub.code().any { it.opcode == Opcode.CHECK_CAST } }
            assertTrue("$expected: a stub was filled: ${filled.map { it.name }}", filled.isEmpty())
        }
    }

    /**
     * In each declared build every hook goes where the stand-ins put it: the sheet-moved hook first,
     * the tap hook in front of each return of the tap callback with no branch skipping it, and the
     * touch hook first in the activity; and the stubs reach the manager's fields and the controller.
     */
    @Test
    fun eachDeclaredBuildGetsEveryHook() {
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

    @Test
    fun eachOtherBuildGetsEveryHookToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, name: String) {
        // The classes loading the tap event and the pause trace, with any pool answering for them, and
        // the types the manager's methods take first, where the dismissal's reason is.
        val holders = (FixtureDex.classesLoading(bundle, SHEET_AUDIO_TAP) + FixtureDex.classesLoading(bundle, PLAYER_PAUSE_TRACE))
            .distinctBy { it.type }
        val byType = holders.associateBy { it.type }
        val instance = { method: Method -> !AccessFlags.STATIC.isSet(method.accessFlags) }
        val tap = holders.flatMap { it.methods }.single { instance(it) && FixtureDex.loads(it, SHEET_AUDIO_TAP, byType) }
        val pause = holders.flatMap { it.methods }.single { instance(it) && FixtureDex.loads(it, PLAYER_PAUSE_TRACE, byType) }
        val managerClass = holders.single { it.type == tap.definingClass }
        val firsts = managerClass.methods.mapNotNull { it.parameterTypes.firstOrNull()?.toString() }.toSet() - byType.keys
        // The lazy holder the tap callback reads the sound button from first.
        val holder = tap.code().first { it.opcode == Opcode.IGET_OBJECT }.fieldRef()!!.type
        val extra = FixtureDex.classes(bundle, firsts + FRAGMENT_ACTIVITY + holder).values
        val context = PatchContexts.of((holders + extra + ExtensionDex.classDef(REEL_ABOVE_COMMENTS)).distinctBy { it.type })
        val height = managerClass.methods.single { instance(it) && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("I") }
        val touch = extra.single { it.type == FRAGMENT_ACTIVITY }.methods.single {
            it.name == "dispatchTouchEvent" && it.returnType == "Z" &&
                it.parameterTypes.map(Any::toString) == listOf("Landroid/view/MotionEvent;") && it.implementation != null
        }

        context.reelAboveComments()

        val after = { method: Method -> context.method(method.definingClass, method.name, method.parameterTypes.map(Any::toString)) }
        val newHeight = after(height)
        assertEquals("$name: the sheet-moved hook", SHEET_MOVED, newHeight[0].referenceText())
        assertEquals("$name: onBottomSheetHeightChanged grew by the hook", height.code().counted() + 1, newHeight.counted())

        val returns = tap.code().count { it.opcode == Opcode.RETURN }
        val newTap = after(tap)
        assertEquals("$name: the tap callback grew by the hooks", tap.code().counted() + 2 * returns, newTap.counted())
        val sites = newTap.indices.filter { newTap[it].referenceText() == SHEET_TAPPED }
        assertEquals("$name: a tap hook in front of each return", returns, sites.size)
        for (site in sites) {
            val answer = newTap[site].registers().first()
            assertEquals("$name: the answer comes back", Opcode.MOVE_RESULT, newTap[site + 1].opcode)
            assertEquals("$name: into the answer's register", answer, (newTap[site + 1] as OneRegisterInstruction).registerA)
            assertEquals("$name: and is returned", answer, (newTap[site + 2] as OneRegisterInstruction).registerA)
            assertEquals("$name: the return follows", Opcode.RETURN, newTap[site + 2].opcode)
        }
        assertTrue("$name: a branch lands on a return past its hook", newTap.branchTargets().none { newTap[it].opcode == Opcode.RETURN })

        val newTouch = after(touch)
        assertEquals("$name: the touch hook", SHEET_TOUCH, newTouch[0].referenceText())

        val managerType = height.definingClass
        val controllerType = pause.definingClass
        assertEquals("$name: the reel view is the manager's", managerType, context.method(REEL_ABOVE_COMMENTS, "mediaView")[1].fieldRef()?.definingClass)
        val flags = context.method(REEL_ABOVE_COMMENTS, "sheetOpen").filter { it.opcode == Opcode.IGET_BOOLEAN }.mapNotNull { it.fieldRef() }
        assertEquals("$name: two flags of the manager", listOf(managerType, managerType), flags.map { it.definingClass })
        assertNotEquals("$name: the open and closing flags differ", flags[0].name, flags[1].name)
        assertEquals("$name: the controller field", controllerType, context.method(REEL_ABOVE_COMMENTS, "controllerOf")[1].fieldRef()?.type)
        for (stub in listOf("playingNow", "pausePlayer", "resumePlayer", "setPlayerSpeed")) {
            val calls = context.method(REEL_ABOVE_COMMENTS, stub).mapNotNull { it.methodRef() }
            assertTrue("$name: $stub calls the controller", calls.isNotEmpty() && calls.all { it.definingClass == controllerType })
        }

        // The sound button hook goes right before the one return of the static layout onBottomSheetHeightChanged
        // calls, with a register the stock layout only ever fills with the manager.
        val layoutCall = height.code().mapNotNull { it.methodRef() }.single {
            it.definingClass == managerType && it.parameterTypes.map(Any::toString) == listOf(managerType, "I")
        }
        val layout = managerClass.methods.single { it.name == layoutCall.name && it.parameterTypes.map(Any::toString) == listOf(managerType, "I") }
        val stockLayout = layout.code()
        val newLayout = after(layout)
        assertEquals("$name: the layout grew by the hook", stockLayout.counted() + 1, newLayout.counted())
        val placed = newLayout.indices.single { newLayout[it].referenceText() == LAID_OUT }
        assertEquals("$name: the return follows the hook", Opcode.RETURN_VOID, newLayout[placed + 1].opcode)
        assertTrue("$name: a branch lands on the return past its hook", newLayout.branchTargets().none { newLayout[it].opcode == Opcode.RETURN_VOID })
        val held = newLayout[placed].registers().single()
        val first = layout.implementation!!.registerCount - 2
        val writes = stockLayout.indices.filter { at ->
            stockLayout[at].opcode.setsRegister() && (stockLayout[at] as? OneRegisterInstruction)?.registerA == held
        }
        if (held == first) {
            assertTrue("$name: nothing writes over the manager's own register", writes.isEmpty())
        } else {
            assertEquals("$name: only the first instruction fills v$held", listOf(0), writes)
            assertEquals("$name: with the manager", first, (stockLayout[0] as TwoRegisterInstruction).registerB)
        }
        val button = context.method(REEL_ABOVE_COMMENTS, "soundButton")
        val read = button.single { it.opcode == Opcode.IGET_OBJECT }.fieldRef()!!
        assertEquals("$name: the sound button is the manager's", listOf(managerType, holder), listOf(read.definingClass, read.type))
        assertEquals("$name: through its holder", holder, button.single { it.opcode == Opcode.INVOKE_INTERFACE }.methodRef()?.definingClass)

        // Move comments up to the reel: the sheet-seen hook goes first in the manager's one read of where
        // a bottom sheet sits in the window, sheetTop reads the int the layout stores, and the room and
        // height call are that bottom sheet's.
        val reader = managerClass.methods.single { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Ljava/lang/Integer;" &&
                method.parameterTypes.size == 1 && method.parameterTypes[0].toString() != managerType &&
                method.code().any { it.methodRef()?.text() == "Landroid/view/View;->getLocationInWindow([I)V" }
        }
        val newReader = after(reader)
        assertEquals("$name: the sheet-seen hook", SHEET_SEEN, newReader[0].referenceText())
        assertEquals("$name: the reader grew by the hook", reader.code().counted() + 1, newReader.counted())
        val bottomSheet = reader.parameterTypes.single().toString()
        val top = context.method(REEL_ABOVE_COMMENTS, "sheetTop").single { it.opcode == Opcode.IGET }.fieldRef()!!
        assertEquals("$name: the top is an int of the manager's", listOf(managerType, "I"), listOf(top.definingClass, top.type))
        assertTrue(
            "$name: the layout stores the top",
            stockLayout.any { it.opcode == Opcode.IPUT && it.referenceText() == "${top.definingClass}->${top.name}:I" },
        )
        val room = context.method(REEL_ABOVE_COMMENTS, "sheetRoom").single { it.opcode == Opcode.INVOKE_VIRTUAL }.methodRef()!!
        assertEquals("$name: the room is the bottom sheet's", "$bottomSheet->${room.name}()I", room.text())
        val moveCall = context.method(REEL_ABOVE_COMMENTS, "moveSheet").single { it.opcode == Opcode.INVOKE_VIRTUAL }
        val move = moveCall.methodRef()!!
        // 458 takes the share first, (FZ)V; the stub hands each where the call takes it.
        val shareFirst = move.parameterTypes.first().toString() == "F"
        assertEquals("$name: the height call is the bottom sheet's", "$bottomSheet->${move.name}(${if (shareFirst) "FZ" else "ZF"})V", move.text())
        assertEquals("$name: the sheet, then false and the share in the call's order", if (shareFirst) listOf(1, 2, 0) else listOf(1, 0, 2), moveCall.registers())
    }

    // ---- stand-ins shaped like Instagram 456's -------------------------------------------------

    /** What each stand-in looks like; the defaults are 456's shape, and each case changes one thing. */
    private data class Shape(
        val tapLoaders: Int = 1,
        val heightChanged: Int = 1,
        val managerPublic: Boolean = true,
        val heightLoops: Boolean = false,
        val pauseTraced: Boolean = true,
        val controllerPublic: Boolean = true,
        val resumeTakesInt: Boolean = false,
        val pausePublic: Boolean = true,
        val controllerFields: Int = 1,
        val controllerFieldPublic: Boolean = true,
        val openedPauses: Boolean = true,
        val currentGetters: Int = 1,
        val mediaFound: Boolean = true,
        val mediaElsewhere: Boolean = false,
        val mediaPublic: Boolean = true,
        val dismissReasonEnum: Boolean = true,
        val openCleared: Boolean = true,
        val dismissSetsOpenFirst: Boolean = false,
        val eventOverwritten: Boolean = false,
        val thisOverwritten: Boolean = false,
        val tapRegisters: Int = 5,
        val activity: Boolean = true,
        val tapClock: Boolean = false,
        val soundChecked: Boolean = true,
        val soundPublic: Boolean = true,
        val lazyPublic: Boolean = true,
        val layouts: Int = 1,
        val layoutPlaces: Int = 1,
        val layoutReturns: Int = 1,
        val managerMoved: Boolean = true,
        val managerOverwritten: Boolean = false,
        val heightStored: Boolean = true,
        val topPublic: Boolean = true,
        val readers: Int = 1,
        val readerLoops: Boolean = false,
        val sheetInApp: Boolean = true,
        val sheetPublic: Boolean = true,
        val movers: Int = 1,
        val shareFirst: Boolean = false,
        val moverStartsFromRoom: Boolean = true,
        val rooms: Int = 1,
        val moverPublic: Boolean = true,
        val roomPublic: Boolean = true,
    )

    /**
     * The watch-and-comment manager with its sheet callbacks: the height change, which reads and sets
     * the open flag and stores the reel view it finds first; the tap callback, which keeps a tap on the
     * audio button, logging it, and answers false otherwise; the dismissal's start, taking its reason
     * and setting the closing flag; the dismissal, which clears both; and the full open, which pauses a
     * playing reel through the controller. The Reels player controller with its speed setter, pause,
     * which logs its trace, resume, current player and playing check. The dismissal's reason enum.
     * IgFragmentActivity's dispatchTouchEvent.
     */
    private fun classes(shape: Shape = Shape()): List<ClassDef> {
        val heights = (0 until shape.heightChanged).map { copy ->
            method(manager, if (copy == 0) "heightChanged" else "heightChangedToo", listOf("I"), "V", 6, """
                ${if (shape.heightLoops) ":top" else ""}
                iget-boolean v0, p0, $manager->open:Z
                ${if (shape.heightLoops) "if-eqz p1, :top" else ""}
                if-nez v0, :done
                const/4 v1, 0x1
                iput-boolean v1, p0, $manager->open:Z
                iget-object v2, p0, $manager->root:$view
                const v0, 0x7f0b0bbd
                ${if (shape.mediaFound) "invoke-virtual { v2, v0 }, $view->findViewById(I)$view" else "invoke-virtual { v2 }, $view->getRootView()$view"}
                move-result-object v0
                iput-object v0, ${if (shape.mediaElsewhere) "v2, Lfixture/Other;->media" else "p0, $manager->media"}:$view
                :done
                ${(0 until shape.layouts).joinToString("\n") { "invoke-static { p0, p1 }, $manager->${if (it == 0) "layout" else "layoutToo"}($manager" + "I)V" }}
                return-void
            """)
        }
        // The layout of the reel above the sheet: four locals, then the manager and the height. It moves
        // the manager into v3 and reuses p0, as 457's does, stores the height (the sheet's top) through
        // a copy, and puts the sound button with setY.
        val layouts = (0 until maxOf(shape.layouts, 1)).map { copy ->
            method(manager, if (copy == 0) "layout" else "layoutToo", listOf(manager, "I"), "V", 6, """
                ${if (shape.managerMoved) "move-object v3, p0" else ""}
                ${if (shape.managerMoved) "const/4 p0, 0x0" else ""}
                ${if (shape.heightStored) "move v2, p1" else ""}
                ${if (shape.heightStored) "iput v2, ${if (shape.managerMoved) "v3" else "p0"}, $manager->top:I" else ""}
                ${if (shape.layoutReturns > 1) "if-eqz p1, :early" else ""}
                ${(0 until maxOf(shape.layoutPlaces, 1)).joinToString("\n") { """
                    iget-object v0, ${if (shape.managerMoved) "v3" else "p0"}, $manager->sound:$lazy
                    invoke-interface { v0 }, $lazy->getValue()Ljava/lang/Object;
                    move-result-object v1
                    check-cast v1, $view
                    if-eqz v1, :done
                    int-to-float v0, p1
                    ${if (shape.layoutPlaces > 0) "invoke-virtual { v1, v0 }, $view->setY(F)V" else ""}
                """ }}
                ${if (shape.managerOverwritten) "const/4 v3, 0x0" else ""}
                :done
                return-void
                ${if (shape.layoutReturns > 1) ":early\nreturn-void" else ""}
            """, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)
        }
        // The manager's read of where the bottom sheet sits in the window: two locals, then the sheet.
        val readers = (0 until shape.readers).map { copy ->
            method(manager, if (copy == 0) "sheetAt" else "sheetAtToo", listOf(sheet), "Ljava/lang/Integer;", 3, """
                ${if (shape.readerLoops) ":top" else ""}
                const/4 v0, 0x2
                new-array v0, v0, [I
                invoke-virtual { p0, v0 }, $view->getLocationInWindow([I)V
                const/4 v1, 0x1
                aget v1, v0, v1
                ${if (shape.readerLoops) "if-eqz v1, :top" else ""}
                invoke-static { v1 }, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
                move-result-object v0
                return-object v0
            """, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)
        }
        // The bottom sheet: its height call takes whether to tell the listeners and the share of its
        // room, which it reads first from its controller, as its room getter does.
        val sheetFlags = { public: Boolean -> (if (public) AccessFlags.PUBLIC.value else AccessFlags.PRIVATE.value) or AccessFlags.FINAL.value }
        val readRoom = "invoke-static { v0 }, $sheetController->room($sheetController)I\nmove-result v0"
        val movers = (0 until shape.movers).map { copy ->
            method(sheet, if (copy == 0) "move" else "moveToo", if (shape.shareFirst) listOf("F", "Z") else listOf("Z", "F"), "V", 4, """
                iget-object v0, p0, $sheet->controller:$sheetController
                ${if (shape.moverStartsFromRoom) readRoom else "invoke-static { ${if (shape.shareFirst) "p1" else "p2"} }, Ljava/lang/Float;->valueOf(F)Ljava/lang/Float;"}
                return-void
            """, sheetFlags(shape.moverPublic))
        }
        val rooms = (0 until maxOf(shape.rooms, 1)).map { copy ->
            method(sheet, if (copy == 0) "room" else "roomToo", emptyList(), "I", 2, """
                iget-object v0, p0, $sheet->controller:$sheetController
                ${if (shape.rooms > 0) readRoom else "const/4 v0, 0x0"}
                return v0
            """, sheetFlags(shape.roomPublic))
        }
        val sheetClass = ImmutableClassDef(
            sheet, (if (shape.sheetPublic) AccessFlags.PUBLIC.value else 0) or AccessFlags.ABSTRACT.value, "Landroid/widget/FrameLayout;",
            null, null, null, listOf(field(sheet, "controller", sheetController)), movers + rooms,
        )

        val logged =if (shape.tapLoaders > 0) SHEET_AUDIO_TAP else "partial_modal_sheet_dismissed"
        // With this past v15 the callback only answers false, since a 4-bit form can't name it.
        val tapBody = if (shape.tapRegisters > 17) """
                const/4 v0, 0x0
                const-string v1, "$logged"
                return v0
            """ else """
                const/4 v0, 0x0
                iget-object v1, p0, $manager->sound:$lazy
                invoke-interface { v1 }, $lazy->getValue()Ljava/lang/Object;
                move-result-object v1
                check-cast v1, $view
                ${if (shape.eventOverwritten) "const/4 p1, 0x0" else ""}
                ${if (shape.thisOverwritten) "const/4 p0, 0x0" else ""}
                if-eqz v1, :answer
                invoke-virtual { v1 }, $view->getVisibility()I
                move-result v2
                if-eqz v2, :audio
                :answer
                return v0
                :audio
                new-instance v2, Landroid/graphics/Rect;
                invoke-direct { v2 }, Landroid/graphics/Rect;-><init>()V
                ${if (shape.soundChecked) "invoke-virtual { v1, v2 }, $view->getGlobalVisibleRect(Landroid/graphics/Rect;)Z" else ""}
                const-string v1, "$logged"
                const/4 v0, 0x1
                return v0
            """
        val tap = method(manager, "tapConfirmed", listOf("Landroid/view/MotionEvent;"), "Z", shape.tapRegisters, tapBody)
        val otherTaps = (1 until shape.tapLoaders).map { copy ->
            method("Lfixture/Other;", "logged$copy", emptyList(), "V", 2, """
                const-string v0, "$SHEET_AUDIO_TAP"
                return-void
            """)
        }

        val dismissStarted = method(manager, "dismissStarted", listOf(if (shape.dismissReasonEnum) reason else "Lfixture/Event;", "Ljava/lang/Integer;"),
            "V", 4, """
            const/4 v0, 0x1
            ${if (shape.dismissSetsOpenFirst) "iput-boolean v0, p0, $manager->open:Z" else ""}
            iput-boolean v0, p0, $manager->dismissing:Z
            return-void
        """)
        val dismissed = method(manager, "dismissed", emptyList(), "V", 2, """
            const/4 v0, 0x0
            ${if (shape.openCleared) "iput-boolean v0, p0, $manager->open:Z" else ""}
            iput-boolean v0, p0, $manager->dismissing:Z
            return-void
        """)
        val getters = (0 until shape.currentGetters).joinToString("\n") { copy ->
            "invoke-virtual { v1 }, $controller->${if (copy == 0) "current" else "currentToo"}()$player\nmove-result-object v0"
        }
        val fullyOpened = method(manager, "fullyOpened", emptyList(), "V", 5, """
            iget-object v1, p0, $manager->controller:$controller
            $getters
            if-eqz v0, :done
            invoke-virtual { v1, v0 }, $controller->playing($player)Z
            move-result v0
            if-eqz v0, :done
            const-string v0, "bottom_sheet"
            const/4 v2, 0x1
            const/4 v3, 0x0
            ${if (shape.openedPauses) "invoke-virtual { v1, v0, v2, v3 }, $controller->pause(Ljava/lang/String;ZZ)V" else ""}
            :done
            return-void
        """)
        val managerFields = listOf(
            field(manager, "open", "Z"),
            field(manager, "dismissing", "Z"),
            field(manager, "media", view, shape.mediaPublic),
            field(manager, "root", view),
            field(manager, "sound", lazy, shape.soundPublic),
            field(manager, "top", "I", shape.topPublic),
        ) + (0 until shape.controllerFields).map { copy ->
            field(manager, if (copy == 0) "controller" else "controllerToo", controller, shape.controllerFieldPublic)
        }
        val managerClass = ImmutableClassDef(
            manager, (if (shape.managerPublic) AccessFlags.PUBLIC.value else 0) or AccessFlags.FINAL.value, "Ljava/lang/Object;",
            null, null, null, managerFields,
            heights + layouts + readers + listOf(tap, dismissStarted, dismissed, fullyOpened),
        )
        val getValue = ImmutableMethod(
            lazy, "getValue", emptyList(), "Ljava/lang/Object;", AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value,
            null, null, null,
        )
        val lazyClass = ImmutableClassDef(
            lazy, (if (shape.lazyPublic) AccessFlags.PUBLIC.value else 0) or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value,
            "Ljava/lang/Object;", null, null, null, emptyList(), listOf(getValue),
        )

        val speed = method(controller, "speed", listOf("Lkotlin/jvm/functions/Function1;", "F"), "V", 4, """
            const/4 v0, 0x0
            return-void
        """)
        val pause = method(controller, "pause", listOf("Ljava/lang/String;", "Z", "Z"), "V", 5, """
            const-string v0, "${if (shape.pauseTraced) PLAYER_PAUSE_TRACE else "ClipsVideoPlayerController.pausePlayer pauseReason="}"
            return-void
        """, if (shape.pausePublic) AccessFlags.PUBLIC.value or AccessFlags.FINAL.value else AccessFlags.PRIVATE.value or AccessFlags.FINAL.value)
        val resume = method(controller, "resume", listOf("Ljava/lang/String;", if (shape.resumeTakesInt) "I" else "J", "Z", "Z", "Z"), "V",
            if (shape.resumeTakesInt) 7 else 8, """
            const/4 v0, 0x0
            return-void
        """)
        val current = (0 until shape.currentGetters).map { copy ->
            method(controller, if (copy == 0) "current" else "currentToo", emptyList(), player, 2, """
                iget-object v0, p0, $controller->player:$player
                return-object v0
            """)
        }
        val playing = method(controller, "playing", listOf(player), "Z", 3, """
            const/4 v0, 0x1
            return v0
        """)
        val controllerClass = ImmutableClassDef(
            controller, (if (shape.controllerPublic) AccessFlags.PUBLIC.value else 0) or AccessFlags.FINAL.value, "Ljava/lang/Object;",
            null, null, null, listOf(field(controller, "player", player)), listOf(speed, pause, resume, playing) + current,
        )

        val reasonClass = ImmutableClassDef(
            reason, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value or AccessFlags.ENUM.value, "Ljava/lang/Enum;",
            null, null, null, emptyList(), emptyList(),
        )

        return listOfNotNull(
            managerClass,
            controllerClass,
            reasonClass,
            lazyClass,
            if (shape.sheetInApp) sheetClass else null,
            if (otherTaps.isNotEmpty()) classDef("Lfixture/Other;", otherTaps) else null,
            if (shape.activity) activity(shape.tapClock) else null,
            ExtensionDex.classDef(REEL_ABOVE_COMMENTS),
        )
    }

    /** IgFragmentActivity's own dispatchTouchEvent: one local, then the activity and the event, after Tap to play's call when [tapClock]. */
    private fun activity(tapClock: Boolean): ClassDef {
        val touch = method(FRAGMENT_ACTIVITY, "dispatchTouchEvent", listOf("Landroid/view/MotionEvent;"), "Z", 3, """
            ${if (tapClock) "invoke-static/range { p0 .. p1 }, $TAP_CLOCK" else ""}
            invoke-super { p0, p1 }, Landroidx/appcompat/app/AppCompatActivity;->dispatchTouchEvent(Landroid/view/MotionEvent;)Z
            move-result v0
            return v0
        """, AccessFlags.PUBLIC.value)
        return ImmutableClassDef(
            FRAGMENT_ACTIVITY, AccessFlags.PUBLIC.value, "Landroidx/appcompat/app/AppCompatActivity;", null, null, null, null, listOf(touch),
        )
    }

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
        mutable.addInstructionsWithLabels(0, body.trimIndent().lines().filter { it.isNotBlank() }.joinToString("\n"))
        return ImmutableMethod.of(mutable)
    }

    private fun field(owner: String, name: String, type: String, public: Boolean = true) = ImmutableField(
        owner, name, type, if (public) AccessFlags.PUBLIC.value else AccessFlags.PRIVATE.value, null, null, null,
    )

    private fun classDef(type: String, methods: List<Method>): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, emptyList(), methods)

    private fun BytecodePatchContext.method(owner: String, name: String, parameters: List<String>? = null): List<Instruction> =
        mutableClassDefBy(owner).methods.single {
            it.name == name && (parameters == null || it.parameterTypes.map(Any::toString) == parameters)
        }.code()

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

    /** The indices every branch and goto lands on. */
    private fun List<Instruction>.branchTargets(): Set<Int> = indices
        .filter { this[it] is OffsetInstruction && this[it].opcode !in setOf(Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH, Opcode.FILL_ARRAY_DATA) }
        .map { target(it) }
        .toSet()

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    /** The instructions but the payload alignment nops, which shift when code goes in. */
    private fun List<Instruction>.counted(): Int = count { it.opcode != Opcode.NOP }

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.let {
        if (it is FieldReference) "${it.definingClass}->${it.name}:${it.type}" else it.toString()
    }

    private fun Instruction.string(): String? = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string

    private fun Instruction.methodRef(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.fieldRef(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

    private fun Instruction.registers(): List<Int> = when (this) {
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }

    private fun MethodReference.text(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"
}
