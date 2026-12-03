/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tapvolume

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.video.REEL_TOUCH_STRING
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesCalling
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.reels.cleanup.SIMPLE_GESTURE_LISTENER
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method

internal const val REEL_LONG_PRESS = "$EXTENSION_PACKAGE/reels/ReelLongPress;"
internal const val REEL_LONG_PRESS_STALE = "$REEL_LONG_PRESS->stale(Ljava/lang/Object;Landroid/view/MotionEvent;)Z"

private const val REEL_LONG_PRESS_PATCH = "Control taps and volume on Reels"
private const val ON_LONG_PRESS = "onLongPress"
private const val RLP_VIEW = "Landroid/view/View;"
private const val RLP_MOTION_EVENT = "Landroid/view/MotionEvent;"

private class ReelLongPressMissing(why: String) : Exception(why)

private fun rlpMissing(why: String): Nothing = throw ReelLongPressMissing(why)

/**
 * The reel touch listener's long presses (#992). Instagram's reel touch listener is the
 * GestureDetector listener whose touch method, taking the reel's View and the MotionEvent and
 * answering whether it took them, loads [REEL_TOUCH_STRING] (0Ijz on 457). Its onLongPress opens the
 * reel's actions, and the classes extending it for other Reels screens declare their own onLongPress
 * (0Ikq's opens the long press sheet through its handlers before it calls the listener's; 01K8's and
 * 01K9's call it and then do more). The listener's own onLongPress comes first in the list, then each
 * subclass's that does more than return. Each one takes the question at its start, borrowing a local
 * nothing holds yet. Null with a warning when the listener or its own onLongPress can't be read, so
 * the rest of the patch still goes in and every long press stays Instagram's; a subclass's that can't
 * take the question is left out with a warning.
 */
internal fun BytecodePatchContext.findReelLongPress(): List<Method>? = try {
    reelLongPresses()
} catch (missing: ReelLongPressMissing) {
    patchLog.warning("$REEL_LONG_PRESS_PATCH: ${missing.message}. A long press on a reel isn't checked against the finger in this build.")
    null
}

private fun BytecodePatchContext.reelLongPresses(): List<Method> {
    val touches = classesLoadingString(REEL_TOUCH_STRING).sortedBy { it.type }.flatMap { it.methods }.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Z" &&
            method.parameterTypes.map(Any::toString) == listOf(RLP_VIEW, RLP_MOTION_EVENT) && loadsString(method, REEL_TOUCH_STRING)
    }
    val touch = touches.singleOrNull()
        ?: rlpMissing("expected one reel touch method loading \"$REEL_TOUCH_STRING\", found ${touches.size}")
    val listener = classDefByOrNull(touch.definingClass) ?: rlpMissing("this build has no ${touch.definingClass}")
    if (listener.superclass != SIMPLE_GESTURE_LISTENER) {
        rlpMissing("${listener.type} extends ${listener.superclass}, not GestureDetector's listener")
    }
    val own = listener.ownLongPress() ?: rlpMissing("${listener.type} has no onLongPress of its own")
    rlpRefusal(own)?.let { rlpMissing(it) }

    val presses = mutableListOf(own)
    val seen = mutableSetOf(listener.type)
    val parents = ArrayDeque(listOf(listener.type))
    while (parents.isNotEmpty()) {
        val parent = parents.removeFirst()
        // A class extending the listener calls the listener's constructor from its own.
        val children = classesCalling(parent, "<init>").filter { it.superclass == parent && seen.add(it.type) }.sortedBy { it.type }
        for (child in children) {
            parents.addLast(child.type)
            val press = child.ownLongPress() ?: continue
            if (press.rlpCode().all { it.opcode == Opcode.RETURN_VOID }) continue
            val refusal = rlpRefusal(press)
            if (refusal != null) {
                patchLog.warning("$REEL_LONG_PRESS_PATCH: $refusal. A long press there isn't checked against the finger.")
                continue
            }
            presses += press
        }
    }
    return presses
}

/** The class's own instance onLongPress(MotionEvent)V with a body, or null. */
private fun ClassDef.ownLongPress(): Method? = methods.singleOrNull {
    it.name == ON_LONG_PRESS && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(RLP_MOTION_EVENT) &&
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null
}

/** Why the question can't go first in [press], or null when it can. */
private fun rlpRefusal(press: Method): String? = when {
    press.localRegisterCount() < 1 -> "${press.definingClass}->$ON_LONG_PRESS has no local to borrow"
    0 in press.jumpTargets() -> "something in ${press.definingClass}->$ON_LONG_PRESS jumps to its start"
    else -> null
}

/**
 * Puts the question first in each long press: a yes means the gesture's finger already lifted or moved
 * away, so the long press returns before Instagram acts on it, and a no goes on unchanged. The range
 * form names the listener and the event wherever they sit, and the answer borrows the first local,
 * which holds nothing yet.
 */
internal fun BytecodePatchContext.applyReelLongPress(presses: List<Method>) {
    for (press in presses) {
        val method = mutableClassDefBy(press.definingClass).methods.single {
            it.name == ON_LONG_PRESS && it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf(RLP_MOTION_EVENT) &&
                !AccessFlags.STATIC.isSet(it.accessFlags)
        }
        method.addInstructionsWithLabels(
            0,
            """
                invoke-static/range { p0 .. p1 }, $REEL_LONG_PRESS_STALE
                move-result v0
                if-eqz v0, :press
                return-void
            """,
            ExternalLabel("press", method.getInstruction(0)),
        )
    }
}

private fun Method.rlpCode() = readOnly().implementation?.instructions?.toList().orEmpty()
