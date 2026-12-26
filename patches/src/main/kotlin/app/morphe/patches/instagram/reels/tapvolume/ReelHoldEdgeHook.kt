/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tapvolume

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.reels.speed.LONG_PRESS_EDGE
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val LONG_PRESS_MIDDLE_HOLD = "$LONG_PRESS_BUTTONS->middleHold(F)Z"

private const val HOLD_EDGE_PATCH = "Control taps and volume on Reels"

/**
 * Instagram's test of whether a hold on a reel is at its edge (#1267), 0Qe2.A0E on 386614099: the
 * static (Owner, float) boolean of the class it takes, which fast play's hold handler, the lambda
 * loading [LONG_PRESS_EDGE], asks before it plays the reel at 2x. The reel long press handler's own
 * check asks it too, and the long press sheet goes away when that check says edge, so a hold it calls
 * an edge never opens the sheet. How wide the edge is comes from Instagram's server, a share of the
 * screen's width or a width of its own, with nothing keeping it under half, so for some accounts every
 * hold plays 2x. Found as the one such call in the hold handler's class (where Redex may move the
 * lambda's cases into statics), a body with a float compare and a local to borrow, and nothing jumping
 * to its start. Null with a note otherwise: the rest of the patch still goes in, and a hold Instagram
 * calls an edge stays 2x.
 */
internal fun findReelHoldEdge(): Method? {
    val edges = classesLoadingString(LONG_PRESS_EDGE).sortedBy { it.type }.flatMap { it.methods }.filter { loadsString(it, LONG_PRESS_EDGE) }
    val refusal: String
    val edge = edges.singleOrNull()
    if (edge == null) {
        refusal = "expected one method loading \"$LONG_PRESS_EDGE\", found ${edges.size}"
    } else {
        val tests = classDefBy(edge.definingClass).methods.flatMap { method -> method.edgeCode() }.mapNotNull { instruction ->
            val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            val static = instruction.opcode == Opcode.INVOKE_STATIC || instruction.opcode == Opcode.INVOKE_STATIC_RANGE
            call?.takeIf { static && it.returnType == "Z" && it.parameterTypes.map(Any::toString) == listOf(it.definingClass, "F") }
        }.distinctBy { "${it.definingClass}->${it.name}" }
        val call = tests.singleOrNull()
        val test = call?.let { found ->
            classDefByOrNull(found.definingClass)?.methods?.singleOrNull {
                it.name == found.name && it.returnType == "Z" && it.parameterTypes.map(Any::toString) == listOf(found.definingClass, "F")
            }
        }
        refusal = when {
            call == null -> "expected ${edge.definingClass} to ask one static (owner, float) boolean, found ${tests.size}"
            test == null || test.implementation == null || !AccessFlags.STATIC.isSet(test.accessFlags) ->
                "${call.definingClass}->${call.name} has no static body in this build"
            test.edgeCode().none { it.opcode == Opcode.CMPG_FLOAT || it.opcode == Opcode.CMPL_FLOAT } ->
                "${call.definingClass}->${call.name} compares no float"
            test.localRegisterCount() < 1 -> "${call.definingClass}->${call.name} has no local to borrow"
            0 in test.jumpTargets() -> "something in ${call.definingClass}->${call.name} jumps to its start"
            else -> return test
        }
    }
    patchLog.info("$HOLD_EDGE_PATCH: $refusal. A hold in a reel's middle plays 2x wherever Instagram's server says so in this build.")
    return null
}

/**
 * Asks the extension first thing in the edge test, handed the finger's x: a yes answers no edge before
 * Instagram measures, so the hold goes to the long press sheet; a no goes on to Instagram's own test.
 * The answer borrows the first local, which holds nothing yet.
 */
internal fun applyReelHoldEdge(test: Method) {
    val method = mutableClassDefBy(test.definingClass).methods.single {
        it.name == test.name && it.returnType == "Z" && it.parameterTypes.map(Any::toString) == test.parameterTypes.map(Any::toString) &&
            AccessFlags.STATIC.isSet(it.accessFlags)
    }
    method.addInstructions(
        0,
        """
            invoke-static/range { p1 .. p1 }, $LONG_PRESS_MIDDLE_HOLD
            move-result v0
            if-eqz v0, :edge
            const/4 v0, 0x0
            return v0
        """,
        ExternalLabel("edge", method.getInstruction(0)),
    )
}

private fun Method.edgeCode() = readOnly().implementation?.instructions?.toList().orEmpty()
