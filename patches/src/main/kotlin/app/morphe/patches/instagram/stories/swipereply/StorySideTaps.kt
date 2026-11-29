/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.stories.swipereply

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.patches.instagram.stories.autoadvance.STORY_VIEWER
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method

/** What a refusal from the side tap half of the patch is labelled with. */
private const val SIDE_TAPS = "Stop story side taps"
internal const val STORY_TAPS = "$EXTENSION_PACKAGE/stories/StoryTaps;"
internal const val STORY_TAPS_READER = "$EXTENSION_PACKAGE/stories/StoryTapsReader;"

/** Both hooks take the viewer and the tap's x and y as the handler got them. */
private const val HOOK_SHAPE = "(Ljava/lang/Object;Ljava/lang/Float;Ljava/lang/Float;)Z"
internal const val KEEPS_FORWARD_TAP = "$STORY_TAPS->keepsForwardTap$HOOK_SHAPE"
internal const val KEEPS_BACK_TAP = "$STORY_TAPS->keepsBackTap$HOOK_SHAPE"

/** The extension's stubs the patch fills, one per handler, each handed the viewer and a null. */
internal const val STUB_SHAPE = "(Ljava/lang/Object;Ljava/lang/Float;)Z"
internal const val STUB_FORWARD = "forward"
internal const val STUB_BACK = "back"

/** What the viewer's tap forward handler logs a tap as, and the tap back handler. */
internal const val TAP_FORWARD = "tap_forward"
internal const val TAP_BACK = "tap_back"

/** Both handlers take the tap's x and y, boxed, and Instagram's own seek path hands them nulls. */
internal val TAP_PARAMETERS = listOf("Ljava/lang/Float;", "Ljava/lang/Float;")

/*
 * The story tap switches of Stop swipe up to reply (#887): Stop story side taps, Tap the middle to
 * pause, Double tap to skip on stories and the Previous and next story buttons. They ride on that
 * patch because they all change a story gesture and the Stories group is full.
 *
 * On 457 the story viewer's item delegate (ReelViewerItemDelegateImpl) takes a single tap once the
 * finger is up, gives the story's stickers, links and buttons their turn, and hands what's left to
 * the viewer: a tap on the left side to its tap back handler, any other to its tap forward handler
 * (ReelViewerFragment.GY8 and GYF on 386314286), with the tap's screen x and y. They're the viewer's
 * two public instance (Float, Float)V methods holding "tap_back" and "tap_forward", and only the
 * delegate's tap and its seek path, with nulls, call them. They log the tap and call the viewer's
 * moves, which swipes, the story ending, and Instagram's own next and previous buttons call
 * directly. The patch asks [KEEPS_FORWARD_TAP] or [KEEPS_BACK_TAP] first thing in each handler,
 * with the viewer and the x and y, and returns on a no, so only taps change.
 *
 * The extension moves a story itself through StoryTapsReader's two stubs, which the patch fills
 * to call the handlers with nulls, as Instagram's seek path does.
 */

/** The viewer's tap forward and tap back handlers, by name, as found before anything changes. */
internal data class TapHandlers(val forward: String, val back: String)

/**
 * Finds the viewer's two tap handlers: for each of [TAP_FORWARD] and [TAP_BACK], the one public
 * instance method of the viewer taking [TAP_PARAMETERS], returning void and loading the string.
 * Throws before anything changes when either isn't exactly one method, when they're the same one,
 * when a branch lands on a handler's first instruction, where the guard goes, or when the
 * extension lacks the stubs.
 */
internal fun BytecodePatchContext.findTapHandlers(): TapHandlers {
    val viewer = classDefByOrNull(STORY_VIEWER) ?: throw PatchException("$SIDE_TAPS: no $STORY_VIEWER")
    fun handler(mark: String): Method {
        val found = viewer.methods.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.implementation != null &&
                method.returnType == "V" && method.parameterTypes.map(CharSequence::toString) == TAP_PARAMETERS &&
                loadsString(method, mark)
        }
        val one = found.singleOrNull()
            ?: throw PatchException("$SIDE_TAPS: expected one (Float, Float)V method of $STORY_VIEWER loading \"$mark\", found ${found.size}")
        if (!AccessFlags.PUBLIC.isSet(one.accessFlags)) throw PatchException("$SIDE_TAPS: $STORY_VIEWER->${one.name} isn't public")
        if (0 in one.jumpTargets()) throw PatchException("$SIDE_TAPS: a branch in $STORY_VIEWER->${one.name} lands on its first instruction")
        return one
    }
    val forward = handler(TAP_FORWARD)
    val back = handler(TAP_BACK)
    if (forward.name == back.name) throw PatchException("$SIDE_TAPS: \"$TAP_FORWARD\" and \"$TAP_BACK\" share $STORY_VIEWER->${forward.name}")
    val reader = classDefByOrNull(STORY_TAPS_READER) ?: throw PatchException("$SIDE_TAPS: the extension has no $STORY_TAPS_READER")
    listOf(STUB_FORWARD, STUB_BACK).forEach { name ->
        reader.methods.singleOrNull { it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.shape() == STUB_SHAPE }
            ?: throw PatchException("$SIDE_TAPS: $STORY_TAPS_READER has no static $name$STUB_SHAPE")
    }
    return TapHandlers(forward.name, back.name)
}

/**
 * Puts the guard first in both [handlers]: a no from the extension returns before the handler logs
 * or moves anything, a yes goes on into Instagram's code as it was. Each borrows one local, free at
 * the top of the method, for the answer. Then fills the extension's stubs to call the handlers.
 */
internal fun BytecodePatchContext.stopSideTaps(handlers: TapHandlers) {
    val viewer = mutableClassDefBy(STORY_VIEWER)
    for ((name, hook) in listOf(handlers.forward to KEEPS_FORWARD_TAP, handlers.back to KEEPS_BACK_TAP)) {
        viewer.methods.single { it.name == name && it.parameterTypes.map(CharSequence::toString) == TAP_PARAMETERS }.apply {
            requireLocals(SIDE_TAPS, 1)
            addInstructionsWithLabels(
                0,
                """
                    invoke-static/range { p0 .. p2 }, $hook
                    move-result v0
                    if-nez v0, :tap
                    return-void
                """,
                ExternalLabel("tap", getInstruction(0)),
            )
        }
    }
    val reader = mutableClassDefBy(STORY_TAPS_READER)
    for ((stub, handler) in listOf(STUB_FORWARD to handlers.forward, STUB_BACK to handlers.back)) {
        // The stub's own registers are its two parameters, so the code uses those.
        reader.methods.single { it.name == stub && it.shape() == STUB_SHAPE }.addInstructions(
            0,
            """
                check-cast p0, $STORY_VIEWER
                invoke-virtual { p0, p1, p1 }, $STORY_VIEWER->$handler(Ljava/lang/Float;Ljava/lang/Float;)V
                const/4 p0, 0x1
                return p0
            """,
        )
    }
}

private fun Method.shape(): String = "(${parameterTypes.joinToString("") { it.toString() }})$returnType"
