/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.viewonce

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.media.taptoplay.FRAGMENT_ACTIVITY
import app.morphe.patches.instagram.media.taptoplay.TOUCH as TAP_CLOCK
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** Zoom view once photos (#1132): handed every touch, true keeps it from Instagram for the zoom. */
internal const val VIEW_ONCE_ZOOM = "$EXTENSION_PACKAGE/direct/ViewOnceZoom;->touch(Landroid/app/Activity;Landroid/view/MotionEvent;)Z"

internal const val VIEW_ONCE_ZOOM_STATUS = "viewOnceZoom"

private const val MOTION_EVENT = "Landroid/view/MotionEvent;"

/**
 * Zoom view once photos, when it fits: hands every touch to [VIEW_ONCE_ZOOM] in IgFragmentActivity's
 * dispatchTouchEvent. The extension finds the view once viewer's photo itself, by its resource name,
 * and only scales and moves that view, so nothing of the message or its view once state is touched.
 * Answers false, with a warning, when the activity isn't as expected, and Mark one-time photos and
 * videos goes in without it.
 */
internal fun BytecodePatchContext.addViewOnceZoom(): Boolean = try {
    hookViewOnceZoom(findViewOnceZoomTouch())
    true
} catch (failure: PatchException) {
    patchLog.warning("${failure.message}. $VIEW_ONCE_MARK_PATCH goes in without Zoom view once photos.")
    false
}

private fun refuse(why: String): Nothing = throw PatchException("Zoom view once photos: $why")

/**
 * IgFragmentActivity's own dispatchTouchEvent, which every touch on an Instagram screen passes
 * through before any of its views, the visual message viewer's included (it opens in a modal
 * activity, an IgFragmentActivity too). The hook's answer goes in the method's first local, which is
 * written before it's read. Fails when there isn't one such method, it has no local, it already
 * calls the hook, or something jumps to where the hook goes.
 */
internal fun BytecodePatchContext.findViewOnceZoomTouch(): MutableMethod {
    val activity = classDefByOrNull(FRAGMENT_ACTIVITY) ?: refuse("this build has no $FRAGMENT_ACTIVITY")
    val touches = activity.methods.filter {
        it.name == "dispatchTouchEvent" && it.returnType == "Z" &&
            it.parameterTypes.map(CharSequence::toString) == listOf(MOTION_EVENT) && it.implementation != null
    }
    val touch = touches.singleOrNull()
        ?: refuse("expected $FRAGMENT_ACTIVITY to have one dispatchTouchEvent of its own, found ${touches.size}")
    if (touch.localRegisterCount() < 1) refuse("$FRAGMENT_ACTIVITY->dispatchTouchEvent has no local register for the hook's answer")
    val calls = touch.implementation!!.instructions.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
    if (calls.any { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == VIEW_ONCE_ZOOM }) {
        refuse("$FRAGMENT_ACTIVITY->dispatchTouchEvent already calls the zoom")
    }
    val mutable = mutableClassDefBy(FRAGMENT_ACTIVITY).methods.single {
        it.name == touch.name && it.returnType == "Z" && it.parameterTypes.map(CharSequence::toString) == listOf(MOTION_EVENT)
    }
    if (hookIndex(mutable) in mutable.jumpTargets()) refuse("something in $FRAGMENT_ACTIVITY->dispatchTouchEvent jumps to where the hook goes")
    return mutable
}

/** First, or right after Tap to play's call, which every touch reaches first. */
private fun hookIndex(touch: MutableMethod): Int {
    val first = (touch.getInstruction(0) as? ReferenceInstruction)?.reference as? MethodReference
    return if (first != null && "${first.definingClass}->${first.name}(${first.parameterTypes.joinToString("")})${first.returnType}" == TAP_CLOCK) 1 else 0
}

/**
 * Hands the activity and the event to [VIEW_ONCE_ZOOM] first thing in [touch], or right after Tap
 * to play's call. When it answers true the touch belongs to a zoom and is answered as handled;
 * otherwise the code after it runs as it was.
 */
internal fun hookViewOnceZoom(touch: MutableMethod) {
    val at = hookIndex(touch)
    touch.addInstructionsWithLabels(
        at,
        """
            invoke-static/range { p0 .. p1 }, $VIEW_ONCE_ZOOM
            move-result v0
            if-eqz v0, :instagram
            return v0
        """,
        ExternalLabel("instagram", touch.getInstruction(at)),
    )
}
