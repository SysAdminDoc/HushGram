/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.abovecomments

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.download.reel.rewriteStub
import app.morphe.patches.instagram.media.taptoplay.FRAGMENT_ACTIVITY
import app.morphe.patches.instagram.media.taptoplay.TOUCH as TAP_CLOCK
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.requireParameterIntact
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.requireThisIntact
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH = "Control the reel above comments"

internal const val REEL_ABOVE_COMMENTS = "$EXTENSION_PACKAGE/reels/ReelAboveComments;"
internal const val SHEET_MOVED = "$REEL_ABOVE_COMMENTS->sheetMoved(Ljava/lang/Object;I)V"
internal const val SHEET_TAPPED = "$REEL_ABOVE_COMMENTS->tapped(ILjava/lang/Object;Landroid/view/MotionEvent;)Z"
internal const val SHEET_TOUCH = "$REEL_ABOVE_COMMENTS->touch(Landroid/app/Activity;Landroid/view/MotionEvent;)V"
internal const val LAID_OUT = "$REEL_ABOVE_COMMENTS->laidOut(Ljava/lang/Object;)V"
internal const val SHEET_SEEN = "$REEL_ABOVE_COMMENTS->sheetSeen(Ljava/lang/Object;)V"

/**
 * The event the comments sheet's onBottomSheetSingleTapConfirmed logs for a tap on the audio button,
 * the one tap it keeps. No other method of Instagram's loads it.
 */
internal const val SHEET_AUDIO_TAP = "partial_modal_sheet_audio_control_button_tapped"

/** The trace the Reels player controller's pauseCurrentPlayer starts with. No other method of Instagram's loads it. */
internal const val PLAYER_PAUSE_TRACE = "ClipsVideoPlayerController.pauseCurrentPlayer pauseReason="

/** The reasons Instagram's own tap on a reel pauses and plays it with. */
internal const val TAP_PAUSE_REASON = "single_tap_paused"
internal const val TAP_RESUME_REASON = "resume"

private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val VIEW = "Landroid/view/View;"
private const val MOTION_EVENT = "Landroid/view/MotionEvent;"
private const val FUNCTION1 = "Lkotlin/jvm/functions/Function1;"
private const val FIND_VIEW_BY_ID = "Landroid/view/View;->findViewById(I)Landroid/view/View;"
private const val GLOBAL_VISIBLE_RECT = "Landroid/view/View;->getGlobalVisibleRect(Landroid/graphics/Rect;)Z"
private const val SET_Y = "Landroid/view/View;->setY(F)V"
private const val INTEGER = "Ljava/lang/Integer;"
private const val LOCATION_IN_WINDOW = "Landroid/view/View;->getLocationInWindow([I)V"

/**
 * With a reel's comments open, a tap on the reel shown above them pauses or plays it and a hold plays
 * it at 2x, and the comments stay open. See the extension's ReelAboveComments for the rules. Asked
 * for in #665.
 *
 * Instagram 454's watch-and-comment manager runs the comments sheet over a reel: it shrinks the reel
 * into the space above the sheet, and its onBottomSheetSingleTapConfirmed answers each tap the sheet's
 * gesture detector confirms outside the sheet, keeping only a tap on the audio button and closing the
 * sheet on any other. Each of its answers goes through the extension first, which keeps a tap on the
 * reel and pauses or plays it. Its onBottomSheetHeightChanged tells the extension which manager's sheet
 * is moving, and IgFragmentActivity's dispatchTouchEvent hands it every touch, where a hold on the reel
 * is read. The extension's stubs are filled with the manager's reel view, its open and closing flags
 * and its player controller, and the controller's own current-player check, pause, resume and speed
 * calls, with the arguments Instagram's tap on a full-screen reel uses.
 *
 * The tap callback is the one method loading the audio button's tap event and the controller's pause
 * the one loading its trace; the rest are the one method of their shape in the manager or the
 * controller. Everything is found and checked before anything changes, so a build that differs stops
 * the patch naming what it couldn't find, and nothing is half done.
 *
 * Put the sound button on the reel (#928) rides on the same manager. The view the tap callback
 * checks a tap against before anything else is the sound button, which the manager makes lazily;
 * the manager's one static method taking itself and the height, which onBottomSheetHeightChanged
 * calls, scales the reel for the sheet's height and puts the button with its one setY. The hook goes
 * right before that method's return, so the extension moves the button after Instagram is done, and
 * a stub hands it the button.
 *
 * Move comments up to the reel (#928) closes the gap a landscape reel leaves above the sheet. The
 * sheet-moved hook hands the extension the sheet's top too, and a stub reads the int field the layout
 * stores its height in first, where the manager keeps the sheet's top. The manager's one static method
 * taking one other type and answering an Integer reads where a bottom sheet sits in the window, and a
 * comments sheet calls it with its bottom sheet: a hook first thing there hands the extension that
 * bottom sheet. Its one instance (ZF)V method sets its height as a share of its room, telling its
 * listeners only when asked; stubs call it with them left out, and its one ()I method reading that
 * room.
 *
 * Keep the reel above other sheets (#939) opens the Likes and plays list, the Share sheet and the
 * More menu the way the comments open, with the reel shrunk above them; see ReelAboveSheets.kt. Each
 * of the three that doesn't fit a build stays out with a warning, and the rest goes in.
 */
@Suppress("unused")
val reelAboveCommentsPatch = bytecodePatch(
    name = "Control the reel above comments",
    description = "With a reel's comments open, a tap on the reel above them pauses or plays it and a hold plays it " +
        "at 2x, and the comments stay open. The sound button can sit on the reel's corner, and the comments can move " +
        "up to a landscape reel. Likes, Share and the More menu can open part way up too, with the reel above them. " +
        "All start off. Turn them on in HushGram settings > Reels.",
) {
    // Reels and Playback are at the limit, and the tap lands on a reel with its comments open.
    category("Comments")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("reelAboveComments")
        // Found first, so a sheet that doesn't fit stays out before anything changes.
        val sheets = findReelAboveSheets()
        reelAboveComments()
        reelAboveSheets(sheets)
        enableStatus("reelAboveComments")
    }
}

/** Finds and checks every hook and stub, then writes them. A build that fails any check is left as it was. */
internal fun BytecodePatchContext.reelAboveComments() {
    val found = findReelAboveComments()
    val stubs = reelAboveCommentsStubs()
    applyReelAboveComments(found)
    stubs.fill(found)
}

/** Every place the patch changes, and what the stubs reach. */
internal class ReelAboveCommentsHooks(
    /** The manager's onBottomSheetHeightChanged, where the sheet-moved hook goes first. */
    val heightChanged: Method,
    /** onBottomSheetSingleTapConfirmed, and the index of each of its returns. */
    val tapConfirmed: Method,
    val returns: List<Int>,
    /** IgFragmentActivity's dispatchTouchEvent. */
    val touch: Method,
    /** The manager's type, its reel view, its open and closing flags, and its player controller. */
    val manager: String,
    val media: FieldReference,
    val open: FieldReference,
    val dismissing: FieldReference,
    val controllerField: FieldReference,
    /** The controller's current player getter, its playing check, pause, resume and speed setter. */
    val current: MethodReference,
    val isPlaying: MethodReference,
    val pause: MethodReference,
    val resume: MethodReference,
    val speed: MethodReference,
    /** The manager's layout of the reel above the sheet, its one return and the register holding the manager there. */
    val layout: Method,
    val layoutReturn: Int,
    val layoutManager: Int,
    /** The manager's lazy field holding the sound button, and the call giving the button. */
    val sound: FieldReference,
    val soundValue: MethodReference,
    /** The manager's int field its layout stores the height in, the sheet's top. */
    val layoutTop: FieldReference,
    /** The manager's static read of where a bottom sheet sits, where the sheet-seen hook goes first. */
    val sheetReader: Method,
    /** The bottom sheet's type, its height call taking whether to tell its listeners and the share, and its room. */
    val bottomSheet: String,
    val mover: Method,
    val room: Method,
)

internal fun BytecodePatchContext.findReelAboveComments(): ReelAboveCommentsHooks {
    // The manager: the one method loading the audio button's tap event is its onBottomSheetSingleTapConfirmed.
    val tapConfirmed = loader(SHEET_AUDIO_TAP, "onBottomSheetSingleTapConfirmed")
    tapConfirmed.requireShape("onBottomSheetSingleTapConfirmed", listOf(MOTION_EVENT), "Z")
    val manager = tapConfirmed.definingClass
    val managerClass = classDefByOrNull(manager) ?: refuse("the manager $manager isn't in the app")
    if (!AccessFlags.PUBLIC.isSet(managerClass.accessFlags)) refuse("the manager $manager isn't public, so the extension can't reach it")
    val callbacks = managerClass.methods.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null }
    fun callback(what: String, matches: (Method) -> Boolean): Method {
        val found = callbacks.filter(matches)
        return found.singleOrNull() ?: refuse("expected the manager $manager to have one $what, found ${found.size}")
    }
    // onBottomSheetHeightChanged is its one instance (I)V method.
    val heightChanged = callback("instance (I)V method, its onBottomSheetHeightChanged") {
        it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("I")
    }
    if (0 in heightChanged.jumpTargets()) refuse("${heightChanged.text()} jumps back to its first instruction")

    // The controller: the one method loading pauseCurrentPlayer's trace is its pause, and resumeCurrentPlayer
    // and setPlaybackSpeed are its one instance method of their shape.
    val pause = loader(PLAYER_PAUSE_TRACE, "pauseCurrentPlayer")
    pause.requireShape("pauseCurrentPlayer", listOf(STRING, "Z", "Z"), "V")
    val controller = pause.definingClass
    val controllerClass = classDefByOrNull(controller) ?: refuse("the controller $controller isn't in the app")
    if (!AccessFlags.PUBLIC.isSet(controllerClass.accessFlags)) refuse("the controller $controller isn't public, so the extension can't reach it")
    fun controllerMethod(what: String, parameters: List<String>, returns: String): Method {
        val found = controllerClass.methods.filter {
            !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == returns && it.parameterTypes.map(Any::toString) == parameters
        }
        return found.singleOrNull()
            ?: refuse("expected the controller $controller to have one instance (${parameters.joinToString("")})$returns method, its $what, found ${found.size}")
    }
    val resume = controllerMethod("resumeCurrentPlayer", listOf(STRING, "J", "Z", "Z", "Z"), "V")
    val speed = controllerMethod("setPlaybackSpeed", listOf(FUNCTION1, "F"), "V")
    listOf(speed, pause, resume).forEach { method ->
        if (method.definingClass != controller) refuse("${method.text()} isn't in the controller $controller")
        if (!AccessFlags.PUBLIC.isSet(method.accessFlags)) refuse("${method.text()} isn't public, so the extension can't call it")
    }

    // The manager plays its reel through its one controller field.
    val controllerFields = managerClass.fields.filter { it.type == controller && !AccessFlags.STATIC.isSet(it.accessFlags) }
    val controllerField = controllerFields.singleOrNull()
        ?: refuse("the manager $manager has ${controllerFields.size} $controller fields, expected one")
    if (!AccessFlags.PUBLIC.isSet(controllerField.accessFlags)) refuse("$manager->${controllerField.name} isn't public, so the extension can't read it")

    // onFullyOpened, the manager's one ()V method pausing, pauses a playing reel through the controller's
    // current player and its playing check.
    val fullyOpened = callback("()V method pausing through ${pause.text()}, its onFullyOpened") { method ->
        method.returnType == "V" && method.parameterTypes.isEmpty() &&
            method.code().any { it.opcode == Opcode.INVOKE_VIRTUAL && it.methodReference()?.text() == pause.text() }
    }
    val openedCalls = fullyOpened.code().filter { it.opcode == Opcode.INVOKE_VIRTUAL }.mapNotNull { it.methodReference() }
        .filter { it.definingClass == controller }
    val playingChecks = openedCalls.filter { it.returnType == "Z" && it.parameterTypes.size == 1 }.distinctBy { it.text() }
    val isPlaying = playingChecks.singleOrNull()
        ?: refuse("${fullyOpened.text()} makes ${playingChecks.size} one-argument boolean calls on the controller, expected one: its playing check")
    val playerType = isPlaying.parameterTypes.single().toString()
    val getters = openedCalls.filter { it.parameterTypes.isEmpty() && it.returnType == playerType }.distinctBy { it.text() }
    val current = getters.singleOrNull()
        ?: refuse("${fullyOpened.text()} makes ${getters.size} calls on the controller returning $playerType, expected one: its current player")
    listOf(isPlaying, current).forEach { call ->
        val declared = controllerClass.methods.singleOrNull {
            it.name == call.name && it.returnType == call.returnType &&
                it.parameterTypes.map(Any::toString) == call.parameterTypes.map(Any::toString)
        } ?: refuse("the controller $controller doesn't declare ${call.text()}")
        if (!AccessFlags.PUBLIC.isSet(declared.accessFlags) || AccessFlags.STATIC.isSet(declared.accessFlags)) {
            refuse("${call.text()} isn't a public instance method, so the extension can't call it")
        }
    }

    // onBottomSheetHeightChanged stores the scaled reel view it finds first.
    val media = heightChanged.mediaField(manager)
    // The open flag is the first one it reads, which it sets.
    val heightCode = heightChanged.code()
    val open = heightCode.firstOrNull { it.opcode == Opcode.IGET_BOOLEAN && it.fieldReference()?.definingClass == manager }
        ?.fieldReference() ?: refuse("${heightChanged.text()} reads no flag of the manager")
    if (heightCode.none { it.writesField(open) }) refuse("${heightChanged.text()} reads ${open.name} but never sets it")
    // onBottomSheetDismissStarted, the one callback taking the dismissal's reason, an enum, first, sets
    // the closing flag first.
    val dismissStarted = callback("method taking an enum first and returning V, its onBottomSheetDismissStarted") { method ->
        method.returnType == "V" && method.parameterTypes.firstOrNull()?.toString()
            ?.let { type -> classDefByOrNull(type)?.let { AccessFlags.ENUM.isSet(it.accessFlags) } } == true
    }
    val dismissing = dismissStarted.code().firstOrNull { it.opcode == Opcode.IPUT_BOOLEAN && it.fieldReference()?.definingClass == manager }
        ?.fieldReference() ?: refuse("${dismissStarted.text()} sets no flag of the manager")
    if (dismissing.name == open.name) refuse("${dismissStarted.text()} sets the open flag ${open.name} first")
    // onBottomSheetDismissed, the one ()V callback clearing it, clears the open flag too.
    val dismissed = callback("()V method clearing ${dismissing.name}, its onBottomSheetDismissed") { method ->
        method.returnType == "V" && method.parameterTypes.isEmpty() && method.code().any { it.writesField(dismissing) }
    }
    if (dismissed.code().none { it.writesField(open) }) refuse("${dismissed.text()} doesn't clear ${open.name}")
    listOf(media, open, dismissing).forEach { field ->
        val declared = managerClass.fields.singleOrNull { it.name == field.name && it.type == field.type }
            ?: refuse("the manager $manager doesn't declare ${field.name}:${field.type}")
        if (!AccessFlags.PUBLIC.isSet(declared.accessFlags) || AccessFlags.STATIC.isSet(declared.accessFlags)) {
            refuse("$manager->${field.name} isn't a public instance field, so the extension can't read it")
        }
    }

    // Each answer of onBottomSheetSingleTapConfirmed goes through the hook, which names its return register, this and the event.
    val tapCode = tapConfirmed.code()
    val returns = tapCode.indices.filter { tapCode[it].opcode == Opcode.RETURN }
    if (returns.isEmpty()) refuse("${tapConfirmed.text()} has no return")
    val self = tapConfirmed.localRegisterCount()
    val event = tapConfirmed.parameterRegisterNumber(0)
    val high = (returns.map { (tapCode[it] as OneRegisterInstruction).registerA } + self + event).filter { it > 15 }
    if (high.isNotEmpty()) refuse("${tapConfirmed.text()} holds its answer, this or the event in ${high.joinToString { "v$it" }}, past v15")
    tapConfirmed.requireThisIntact(PATCH, returns)
    tapConfirmed.requireParameterIntact(PATCH, 0, returns)

    // IgFragmentActivity's own dispatchTouchEvent, which every touch passes through first.
    val activity = classDefByOrNull(FRAGMENT_ACTIVITY) ?: refuse("this build has no $FRAGMENT_ACTIVITY")
    val touches = activity.methods.filter {
        it.name == "dispatchTouchEvent" && it.returnType == "Z" && it.parameterTypes.map(Any::toString) == listOf(MOTION_EVENT) &&
            it.implementation != null
    }
    val touch = touches.singleOrNull() ?: refuse("expected $FRAGMENT_ACTIVITY to have one dispatchTouchEvent of its own, found ${touches.size}")

    // The sound button: the one lazily made view of the manager's that the tap callback checks a tap against.
    val buttons = tapConfirmed.lazyViews(manager, GLOBAL_VISIBLE_RECT).distinctBy { it.first.name }
    val (sound, soundValue) = buttons.singleOrNull()
        ?: refuse("${tapConfirmed.text()} checks a tap against ${buttons.size} lazily made views of the manager, expected one: its sound button")
    val soundDeclared = managerClass.fields.singleOrNull { it.name == sound.name && it.type == sound.type }
        ?: refuse("the manager $manager doesn't declare ${sound.name}:${sound.type}")
    if (!AccessFlags.PUBLIC.isSet(soundDeclared.accessFlags) || AccessFlags.STATIC.isSet(soundDeclared.accessFlags)) {
        refuse("$manager->${sound.name} isn't a public instance field, so the extension can't read it")
    }
    val lazy = classDefByOrNull(soundValue.definingClass) ?: refuse("the sound button's holder ${soundValue.definingClass} isn't in the app")
    if (!AccessFlags.PUBLIC.isSet(lazy.accessFlags) || !AccessFlags.INTERFACE.isSet(lazy.accessFlags)) {
        refuse("the sound button's holder ${soundValue.definingClass} isn't a public interface, so the extension can't call it")
    }
    // The layout: the one static method of the manager's taking it and the height that onBottomSheetHeightChanged
    // calls, which puts the sound button with one setY.
    val layouts = heightChanged.code().filter { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }
        .mapNotNull { it.methodReference() }
        .filter { it.definingClass == manager && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(manager, "I") }
        .distinctBy { it.text() }
    val layoutCall = layouts.singleOrNull()
        ?: refuse("${heightChanged.text()} makes ${layouts.size} static calls taking the manager and the height, expected one: its layout")
    val layout = managerClass.methods.singleOrNull {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.name == layoutCall.name && it.returnType == "V" &&
            it.parameterTypes.map(Any::toString) == listOf(manager, "I") && it.implementation != null
    } ?: refuse("the manager $manager doesn't declare ${layoutCall.text()}")
    val placed = layout.lazyViews(manager, SET_Y).count { it.first.name == sound.name }
    if (placed != 1) refuse("${layout.text()} puts the sound button ${sound.name} with setY $placed times, expected once")
    val layoutCode = layout.code()
    val layoutReturns = layoutCode.indices.filter { layoutCode[it].opcode == Opcode.RETURN_VOID }
    val layoutReturn = layoutReturns.singleOrNull() ?: refuse("${layout.text()} has ${layoutReturns.size} returns, expected one")
    val layoutManager = layout.managerRegister()
        ?: refuse("${layout.text()} keeps the manager in no register it leaves alone, for the hook at its return")

    // Move comments up to the reel: the layout stores the height it was given, the sheet's top, in a
    // field of the manager's before anything else.
    val layoutTop = layout.heightField(manager)
        ?: refuse("${layout.text()} doesn't store its height in an int field of the manager before it branches or calls")
    val layoutTopDeclared = managerClass.fields.singleOrNull { it.name == layoutTop.name && it.type == layoutTop.type }
        ?: refuse("the manager $manager doesn't declare ${layoutTop.name}:${layoutTop.type}")
    if (!AccessFlags.PUBLIC.isSet(layoutTopDeclared.accessFlags) || AccessFlags.STATIC.isSet(layoutTopDeclared.accessFlags)) {
        refuse("$manager->${layoutTop.name} isn't a public instance field, so the extension can't read it")
    }
    // The bottom sheet: the manager's one static method taking one other type and answering an Integer,
    // which reads where that bottom sheet sits in the window.
    val readers = managerClass.methods.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.implementation != null && method.returnType == INTEGER &&
            method.parameterTypes.size == 1 && method.parameterTypes[0].toString() != manager &&
            method.code().any { it.methodReference()?.text() == LOCATION_IN_WINDOW }
    }
    val sheetReader = readers.singleOrNull()
        ?: refuse("the manager $manager has ${readers.size} static methods reading where a bottom sheet sits in the window, expected one")
    if (0 in sheetReader.jumpTargets()) refuse("${sheetReader.text()} jumps back to its first instruction")
    val bottomSheet = sheetReader.parameterTypes.single().toString()
    val sheetClass = classDefByOrNull(bottomSheet) ?: refuse("the bottom sheet $bottomSheet isn't in the app")
    if (!AccessFlags.PUBLIC.isSet(sheetClass.accessFlags)) refuse("the bottom sheet $bottomSheet isn't public, so the extension can't reach it")
    // Its height call: its one instance method taking whether to tell its listeners and the share,
    // which sets the height to the share of its room. (ZF)V up to 457; 458 takes the share first, (FZ)V.
    val movers = sheetClass.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null && it.returnType == "V" &&
            it.parameterTypes.map(Any::toString).let { taken -> taken == listOf("Z", "F") || taken == listOf("F", "Z") }
    }
    val mover = movers.singleOrNull()
        ?: refuse("expected the bottom sheet $bottomSheet to have one instance (ZF)V or (FZ)V method, its height call, found ${movers.size}")
    val roomCall = mover.code().firstOrNull { it.opcode == Opcode.INVOKE_STATIC }?.methodReference()
        ?.takeIf { it.returnType == "I" && it.parameterTypes.size == 1 }
        ?: refuse("${mover.text()} doesn't start from a static call answering the sheet's room")
    // Its room: its one ()I method making that same call.
    val rooms = sheetClass.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "I" && method.parameterTypes.isEmpty() &&
            method.code().any { it.opcode == Opcode.INVOKE_STATIC && it.methodReference()?.text() == roomCall.text() }
    }
    val room = rooms.singleOrNull()
        ?: refuse("expected the bottom sheet $bottomSheet to have one ()I method calling ${roomCall.text()}, its room, found ${rooms.size}")
    listOf(mover, room).forEach { method ->
        if (!AccessFlags.PUBLIC.isSet(method.accessFlags)) refuse("${method.text()} isn't public, so the extension can't call it")
    }

    return ReelAboveCommentsHooks(
        heightChanged, tapConfirmed, returns, touch, manager, media, open, dismissing, controllerField,
        current, isPlaying, pause, resume, speed, layout, layoutReturn, layoutManager, sound, soundValue,
        layoutTop, sheetReader, bottomSheet, mover, room,
    )
}

/**
 * The sheet-moved hook goes first in onBottomSheetHeightChanged, where nothing jumps back to. Each
 * return of onBottomSheetSingleTapConfirmed takes the tap hook ahead of it with its label, so every
 * path to it runs the hook, the later one first so the earlier index still points where it did. The
 * touch hook goes first in dispatchTouchEvent, or right after Tap to play's TapClock when that's
 * already there. It never answers, so the hooks after it see every touch as before. The layout hook
 * takes the layout's return label, so every path to the return runs it. The sheet-seen hook goes
 * first in the manager's read of the bottom sheet, where nothing jumps back to.
 */
internal fun BytecodePatchContext.applyReelAboveComments(found: ReelAboveCommentsHooks) {
    mutable(found.layout).addInstructionsAtControlFlowLabel(
        found.layoutReturn,
        "invoke-static/range { v${found.layoutManager} .. v${found.layoutManager} }, $LAID_OUT",
    )
    mutable(found.heightChanged).addInstructions(0, "invoke-static/range { p0 .. p1 }, $SHEET_MOVED")
    mutable(found.sheetReader).addInstructions(0, "invoke-static/range { p0 .. p0 }, $SHEET_SEEN")

    val tap = mutable(found.tapConfirmed)
    val self = found.tapConfirmed.localRegisterCount()
    val event = found.tapConfirmed.parameterRegisterNumber(0)
    found.returns.sortedDescending().forEach { at ->
        val answer = (found.tapConfirmed.code()[at] as OneRegisterInstruction).registerA
        tap.addInstructionsAtControlFlowLabel(
            at,
            """
                invoke-static { v$answer, v$self, v$event }, $SHEET_TAPPED
                move-result v$answer
            """,
        )
    }

    val touch = mutable(found.touch)
    val first = touch.code().firstOrNull()?.methodReference()
    val at = if (first != null && first.text() == TAP_CLOCK) 1 else 0
    touch.addInstructions(at, "invoke-static/range { p0 .. p1 }, $SHEET_TOUCH")
}

/** The extension's stubs, found before anything changes, and the step that fills them. */
internal class ReelAboveCommentsStubs(
    private val extension: MutableClass,
    private val mediaView: MutableMethod,
    private val sheetOpen: MutableMethod,
    private val controllerOf: MutableMethod,
    private val playingNow: MutableMethod,
    private val pausePlayer: MutableMethod,
    private val resumePlayer: MutableMethod,
    private val setPlayerSpeed: MutableMethod,
    private val soundButton: MutableMethod,
    private val sheetTop: MutableMethod,
    private val sheetRoom: MutableMethod,
    private val moveSheet: MutableMethod,
) {
    fun fill(found: ReelAboveCommentsHooks) {
        val manager = found.manager
        val controller = found.speed.definingClass
        val bottomSheet = found.bottomSheet
        rewriteStub(
            extension, sheetTop, 0,
            """
                check-cast p0, $manager
                iget p0, p0, ${found.layoutTop.text()}
                return p0
            """,
        )
        rewriteStub(
            extension, sheetRoom, 0,
            """
                check-cast p0, $bottomSheet
                invoke-virtual { p0 }, ${found.room.text()}
                move-result p0
                return p0
            """,
        )
        // Its listeners left out: the manager keeps the reel where it laid it out. The share goes
        // where the height call takes it, second up to 457 and first on 458.
        val moved = if (found.mover.parameterTypes.first().toString() == "F") "p0, p1, v0" else "p0, v0, p1"
        rewriteStub(
            extension, moveSheet, 1,
            """
                check-cast p0, $bottomSheet
                const/4 v0, 0x0
                invoke-virtual { $moved }, ${found.mover.text()}
                return-void
            """,
        )
        rewriteStub(
            extension, soundButton, 1,
            """
                check-cast p0, $manager
                iget-object p0, p0, ${found.sound.text()}
                if-eqz p0, :none
                invoke-interface { p0 }, ${found.soundValue.text()}
                move-result-object p0
                instance-of v0, p0, $VIEW
                if-eqz v0, :none
                check-cast p0, $VIEW
                return-object p0
                :none
                const/4 p0, 0x0
                return-object p0
            """,
        )
        rewriteStub(
            extension, mediaView, 0,
            """
                check-cast p0, $manager
                iget-object p0, p0, ${found.media.text()}
                return-object p0
            """,
        )
        rewriteStub(
            extension, sheetOpen, 1,
            """
                check-cast p0, $manager
                iget-boolean v0, p0, ${found.open.text()}
                if-eqz v0, :shut
                iget-boolean v0, p0, ${found.dismissing.text()}
                if-nez v0, :shut
                const/4 v0, 0x1
                return v0
                :shut
                const/4 v0, 0x0
                return v0
            """,
        )
        rewriteStub(
            extension, controllerOf, 0,
            """
                check-cast p0, $manager
                iget-object p0, p0, ${found.controllerField.text()}
                return-object p0
            """,
        )
        rewriteStub(
            extension, playingNow, 1,
            """
                check-cast p0, $controller
                invoke-virtual { p0 }, ${found.current.text()}
                move-result-object v0
                if-eqz v0, :none
                invoke-virtual { p0, v0 }, ${found.isPlaying.text()}
                move-result v0
                return v0
                :none
                const/4 v0, -0x1
                return v0
            """,
        )
        rewriteStub(
            extension, pausePlayer, 2,
            """
                check-cast p0, $controller
                const-string v0, "$TAP_PAUSE_REASON"
                const/4 v1, 0x1
                invoke-virtual { p0, v0, v1, v1 }, ${found.pause.text()}
                return-void
            """,
        )
        rewriteStub(
            extension, resumePlayer, 7,
            """
                move-object v0, p0
                check-cast v0, $controller
                const-string v1, "$TAP_RESUME_REASON"
                const-wide/16 v2, 0x0
                const/4 v4, 0x1
                const/4 v5, 0x0
                const/4 v6, 0x0
                invoke-virtual/range { v0 .. v6 }, ${found.resume.text()}
                return-void
            """,
        )
        rewriteStub(
            extension, setPlayerSpeed, 1,
            """
                check-cast p0, $controller
                const/4 v0, 0x0
                invoke-virtual { p0, v0, p1 }, ${found.speed.text()}
                return-void
            """,
        )
    }
}

internal fun BytecodePatchContext.reelAboveCommentsStubs(): ReelAboveCommentsStubs {
    val extension = mutableClassDefBy(REEL_ABOVE_COMMENTS)
    fun stub(name: String, parameters: List<String>, returns: String): MutableMethod = extension.methods.singleOrNull {
        it.name == name && it.returnType == returns && AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(Any::toString) == parameters
    } ?: refuse("$REEL_ABOVE_COMMENTS has no static $returns $name(${parameters.joinToString("")})")
    return ReelAboveCommentsStubs(
        extension,
        mediaView = stub("mediaView", listOf(OBJECT), VIEW),
        sheetOpen = stub("sheetOpen", listOf(OBJECT), "I"),
        controllerOf = stub("controllerOf", listOf(OBJECT), OBJECT),
        playingNow = stub("playingNow", listOf(OBJECT), "I"),
        pausePlayer = stub("pausePlayer", listOf(OBJECT), "V"),
        resumePlayer = stub("resumePlayer", listOf(OBJECT), "V"),
        setPlayerSpeed = stub("setPlayerSpeed", listOf(OBJECT, "F"), "V"),
        soundButton = stub("soundButton", listOf(OBJECT), VIEW),
        sheetTop = stub("sheetTop", listOf(OBJECT), "I"),
        sheetRoom = stub("sheetRoom", listOf(OBJECT), "I"),
        moveSheet = stub("moveSheet", listOf(OBJECT, "F"), "V"),
    )
}

private val RETURNS = setOf(Opcode.RETURN_VOID, Opcode.RETURN, Opcode.RETURN_WIDE, Opcode.RETURN_OBJECT)
private val MOVES = setOf(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16)

/**
 * The int field of [manager]'s that [this], the static layout taking the manager and the height,
 * stores the height in before its first branch, call or return: straight from the height's own
 * register or from one a move put it in. Null when it stores none there.
 */
private fun Method.heightField(manager: String): FieldReference? {
    val holding = mutableSetOf(localRegisterCount() + 1)
    for (instruction in code()) {
        if (instruction is OffsetInstruction || instruction.methodReference() != null || instruction.opcode in RETURNS) return null
        if (instruction.opcode == Opcode.IPUT) {
            val field = instruction.fieldReference()
            if (field != null && field.definingClass == manager && field.type == "I" && (instruction as TwoRegisterInstruction).registerA in holding) {
                return field
            }
            continue
        }
        val move = instruction as? TwoRegisterInstruction
        if (instruction.opcode in MOVES && move != null && move.registerB in holding) {
            holding += move.registerA
            continue
        }
        holding.removeAll { instruction.writes(it) }
    }
    return null
}

/**
 * Each view of [manager]'s that [this] gets from a lazy field, with the field and the call giving the
 * view, where the view then goes to [call] before its register holds anything else: an iget-object of
 * the field, a no-argument interface call on it answering an Object, and that answer cast to a View.
 */
private fun Method.lazyViews(manager: String, call: String): List<Pair<FieldReference, MethodReference>> {
    val code = code()
    return code.indices.mapNotNull { at ->
        val read = code[at] as? TwoRegisterInstruction
        val field = read?.takeIf { it.opcode == Opcode.IGET_OBJECT }?.fieldReference()?.takeIf { it.definingClass == manager }
            ?: return@mapNotNull null
        val get = code.getOrNull(at + 1) as? FiveRegisterInstruction
        val value = get?.methodReference()
        if (get == null || get.opcode != Opcode.INVOKE_INTERFACE || value == null || get.registerCount != 1 ||
            get.registerC != read.registerA || value.parameterTypes.isNotEmpty() || value.returnType != OBJECT
        ) {
            return@mapNotNull null
        }
        val moved = code.getOrNull(at + 2) as? OneRegisterInstruction
        val cast = code.getOrNull(at + 3)
        if (moved == null || moved.opcode != Opcode.MOVE_RESULT_OBJECT || cast == null || cast.opcode != Opcode.CHECK_CAST ||
            (cast as OneRegisterInstruction).registerA != moved.registerA || (cast as ReferenceInstruction).reference.toString() != VIEW
        ) {
            return@mapNotNull null
        }
        val view = moved.registerA
        for (next in code.drop(at + 4)) {
            if (next.methodReference()?.text() == call && (next as? FiveRegisterInstruction)?.registerC == view) return@mapNotNull field to value
            if (next.writes(view)) return@mapNotNull null
        }
        null
    }
}

/**
 * The register [this], a static method taking the manager first, keeps the manager in through to its
 * end: its first parameter's own when nothing writes over it, or the one its first instruction moves
 * the manager into when nothing else writes there. Null when neither holds.
 */
private fun Method.managerRegister(): Int? {
    val code = code()
    val first = localRegisterCount()
    fun written(register: Int, besides: Int) = code.indices.any { it != besides && code[it].writes(register) }
    if (!written(first, -1)) return first
    val move = code.firstOrNull() as? TwoRegisterInstruction ?: return null
    if (move.opcode !in setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16) || move.registerB != first) return null
    return move.registerA.takeIf { !written(it, 0) }
}

/** Whether [this] puts a value in [register], or in the pair a wide value takes it into. */
private fun Instruction.writes(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val destination = (this as? OneRegisterInstruction)?.registerA ?: return false
    return destination == register || (opcode.setsWideRegister() && destination + 1 == register)
}

/**
 * The view field [this], onBottomSheetHeightChanged, stores the scaled reel in: its first
 * findViewById's answer, moved straight into a [manager] View field.
 */
private fun Method.mediaField(manager: String): FieldReference {
    val code = code()
    val find = code.indices.firstOrNull { code[it].methodReference()?.text() == FIND_VIEW_BY_ID }
        ?: refuse("${text()} finds no view")
    val moved = code.getOrNull(find + 1) as? OneRegisterInstruction
    val store = code.getOrNull(find + 2) as? TwoRegisterInstruction
    if (moved == null || store == null || moved.opcode != Opcode.MOVE_RESULT_OBJECT || store.opcode != Opcode.IPUT_OBJECT) {
        refuse("${text()} doesn't store the first view it finds straight into a field")
    }
    val field = store.fieldReference()
    if (field == null || field.definingClass != manager || field.type != VIEW ||
        store.registerA != moved.registerA || store.registerB != localRegisterCount()
    ) {
        refuse("${text()} stores the first view it finds somewhere other than a View field of the manager")
    }
    return field
}

/**
 * The one instance method of Instagram's loading [value], which is [what]. A static string pool
 * answering for it holds it too, so only instance methods count.
 */
private fun BytecodePatchContext.loader(value: String, what: String): Method {
    val found = classesLoadingString(value).flatMap { it.methods }
        .filter { !AccessFlags.STATIC.isSet(it.accessFlags) && loadsString(it, value) }
    return found.singleOrNull() ?: refuse("expected one instance method loading \"$value\", its $what, found ${found.size}")
}

/** Throws unless [this], Instagram's [what], is an instance method taking [parameters] and returning [returns]. */
private fun Method.requireShape(what: String, parameters: List<String>, returns: String) {
    if (AccessFlags.STATIC.isSet(accessFlags) || returnType != returns || parameterTypes.map(Any::toString) != parameters) {
        refuse("${text()}, its $what, isn't an instance (${parameters.joinToString("")})$returns method")
    }
}

private fun Instruction.writesField(field: FieldReference): Boolean =
    opcode == Opcode.IPUT_BOOLEAN && fieldReference()?.let { it.definingClass == field.definingClass && it.name == field.name } == true

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

private fun BytecodePatchContext.mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
            it.returnType == method.returnType
    }

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.fieldReference(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun MethodReference.text(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun FieldReference.text(): String = "$definingClass->$name:$type"
