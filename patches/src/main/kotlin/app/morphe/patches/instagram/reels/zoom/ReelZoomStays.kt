/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.zoom

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesAccessing
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterHeldAt
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val REEL_ZOOM_STAYS = "$EXTENSION_PACKAGE/reels/ReelZoomStays;"

/** Asked right before the zoom overlay springs a reel back, with the touch and the overlay; yes keeps it zoomed. */
internal const val KEEP_ZOOM = "$REEL_ZOOM_STAYS->keep(Landroid/view/MotionEvent;Ljava/lang/Object;)Z"

/** Asked at the top of the overlay's touch handler; yes when a finger lands on a zoom a lift kept. */
internal const val ZOOM_LANDED = "$REEL_ZOOM_STAYS->landed(Landroid/view/MotionEvent;Ljava/lang/Object;)Z"

internal const val ZOOM_STAYS_STATUS = "reelZoomStays"

/** The names of the zoom overlay's states, in its enum: at rest, under the fingers and springing back. */
internal val ZOOM_STATES = listOf("IDLE", "ZOOMING", "ANIMATING")
private const val SPRINGING = "ANIMATING"
private const val MOTION_EVENT = "Landroid/view/MotionEvent;"

/**
 * Where the zoom overlay springs a zoomed reel back: [handler], the overlay's touch handler, a
 * (MotionEvent)Z method, and [spring], the index of its one read of the springing state, which the
 * lift and the cancel of a zoom both come to. [overlay] is the handler's field holding the overlay,
 * and [focus] the overlay's static (MotionEvent, overlay, int) method that takes the fingers' middle
 * from a touch, which the handler calls before it moves the picture.
 */
internal class ReelZoomLift(val handler: Method, val spring: Int, val overlay: FieldReference, val focus: MethodReference)

/**
 * Keep the zoom (#1233), when it fits: has the zoom overlay's touch handler ask [KEEP_ZOOM] before
 * it springs a zoom back and [ZOOM_LANDED] as a touch comes in. Answers false, with a warning, when
 * the handler isn't as expected, and the patch goes in without it.
 */
internal fun BytecodePatchContext.addReelZoomStays(): Boolean = try {
    keepZoomOnLift(findReelZoomLift())
    true
} catch (failure: PatchException) {
    patchLog.warning("${failure.message}. Pinch to zoom on Reels goes in without Keep the zoom.")
    false
}

private fun refuse(detail: String): Nothing = throw PatchException("Keep the zoom: $detail")

/**
 * Finds the spring back before anything changes. The overlay's state is an enum naming
 * [ZOOM_STATES], and one (MotionEvent)Z method reads its springing state, in the class handling
 * the overlay's touches, and stores it into the overlay right away. Fails when any of it isn't
 * found once, when something jumps onto that read or onto the handler's first instruction, or when
 * the handler's touch or the overlay isn't in a register a call can read.
 */
internal fun BytecodePatchContext.findReelZoomLift(): ReelZoomLift {
    val enums = classesLoadingString(SPRINGING).filter { classDef ->
        classDef.superclass == "Ljava/lang/Enum;" && ZOOM_STATES.all { state -> classDef.methods.any { loadsString(it, state) } }
    }
    val states = enums.singleOrNull()
        ?: refuse("expected one enum naming ${ZOOM_STATES.joinToString()}, found ${enums.size}")
    val springing = springingField(states)
        ?: refuse("${states.type} keeps no field of its own for $SPRINGING")
    val handlers = classesAccessing(states.type, springing, Opcode.SGET_OBJECT).flatMap { it.methods }.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Z" &&
            method.parameterTypes.map(Any::toString) == listOf(MOTION_EVENT) && method.springs(states.type, springing).size == 1
    }
    val handler = handlers.singleOrNull()
        ?: refuse("expected one touch handler reading ${states.type}->$springing, found ${handlers.size}")
    val where = "${handler.definingClass}->${handler.name}"
    val code = handler.implementation!!.instructions.toList()
    val spring = handler.springs(states.type, springing).single()
    val store = code.getOrNull(spring + 1)
    val stored = (store as? ReferenceInstruction)?.reference as? FieldReference
    if (store == null || stored == null || store.opcode != Opcode.IPUT_OBJECT || stored.type != states.type ||
        (store as TwoRegisterInstruction).registerA != (code[spring] as OneRegisterInstruction).registerA
    ) {
        refuse("$where doesn't store the springing state right after reading it")
    }
    val overlayType = stored.definingClass
    val targets = handler.jumpTargets()
    if (spring in targets) refuse("something in $where jumps onto its spring back")
    if (0 in targets) refuse("something in $where jumps onto its first instruction")
    val self = handler.localRegisterCount()
    if (self + 1 > 15) refuse("$where keeps its touch in v${self + 1}, past what a call reads")
    val overlay = code.firstNotNullOfOrNull {
        val field = (it as? ReferenceInstruction)?.reference as? FieldReference
        val shaped = field != null && it.opcode == Opcode.IGET_OBJECT && (it as TwoRegisterInstruction).registerB == self &&
            field.definingClass == handler.definingClass && field.type == overlayType
        if (shaped) field else null
    } ?: refuse("$where reads no field of its own holding the overlay $overlayType")
    val focuses = code.mapNotNull {
        val call = (it as? ReferenceInstruction)?.reference as? MethodReference
        val shaped = call != null && (it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE) &&
            call.definingClass == overlayType && call.returnType == "V" &&
            call.parameterTypes.map(Any::toString) == listOf(MOTION_EVENT, overlayType, "I")
        if (shaped) call else null
    }.distinctBy { it.toString() }
    val focus = focuses.singleOrNull()
        ?: refuse("expected $where to call one static (MotionEvent, overlay, int) method of $overlayType, found ${focuses.size}")
    return ReelZoomLift(handler, spring, overlay, focus)
}

/**
 * Puts the two asks in. Before the spring back, the handler's touch and the overlay the next
 * instruction stores the state in go to [KEEP_ZOOM], and a yes returns it, so the overlay stays
 * zooming and keeps taking the touches. At the top, the touch and the overlay go to [ZOOM_LANDED],
 * and a yes has the overlay take the fingers' middle from that touch with [ReelZoomLift.focus], the
 * way it does when a finger joins a zoom, so the next move goes from where the finger landed, not
 * from where the last one lifted. The spring back goes in first, as the top's code moves it down.
 */
internal fun BytecodePatchContext.keepZoomOnLift(lift: ReelZoomLift) {
    val handler = mutable(lift.handler)
    val what = "Keep the zoom"
    val event = handler.parameterHeldAt(what, 0, lift.spring)
    val overlay = handler.getInstruction<TwoRegisterInstruction>(lift.spring + 1).registerB
    if (event > 15 || overlay > 15) refuse("the touch or the overlay is in v$event or v$overlay, past what a call reads")
    val answer = handler.freeLocalsAt(what, lift.spring, 1, highest = 255).single()
    handler.addInstructionsWithLabels(
        lift.spring,
        """
            invoke-static { v$event, v$overlay }, $KEEP_ZOOM
            move-result v$answer
            if-eqz v$answer, :spring
            return v$answer
        """,
        ExternalLabel("spring", handler.getInstruction(lift.spring)),
    )
    // Nothing holds a local before a method's first instruction, so the top borrows v0 and v1.
    handler.requireLocals(what, 2)
    handler.addInstructionsWithLabels(
        0,
        """
            iget-object v0, p0, ${lift.overlay}
            invoke-static { p1, v0 }, $ZOOM_LANDED
            move-result v1
            if-eqz v1, :touch
            const/4 v1, -0x1
            invoke-static { p1, v0, v1 }, ${lift.focus}
        """,
        ExternalLabel("touch", handler.getInstruction(0)),
    )
}

/** The patch's own copy of [method], to change. */
internal fun BytecodePatchContext.mutable(method: Method): MutableMethod = mutableClassDefBy(method.definingClass).methods.single {
    it.name == method.name && it.parameterTypes.map(Any::toString) == method.parameterTypes.map(Any::toString) &&
        it.returnType == method.returnType
}

/** The static field [enum]'s initializer keeps its [SPRINGING] value in. */
private fun BytecodePatchContext.springingField(enum: ClassDef): String? {
    val init = enum.methods.singleOrNull { it.name == "<clinit>" } ?: return null
    val code = init.implementation?.instructions?.toList() ?: return null
    val named = code.indices.firstOrNull { stringLoadedAt(code, it) == SPRINGING } ?: return null
    return code.drop(named).firstNotNullOfOrNull {
        val field = (it as? ReferenceInstruction)?.reference as? FieldReference
        if (field != null && it.opcode == Opcode.SPUT_OBJECT && field.definingClass == enum.type && field.type == enum.type) field.name else null
    }
}

/** The indices of this method's reads of [enum]'s [field]. */
private fun Method.springs(enum: String, field: String): List<Int> {
    val code = implementation?.instructions?.toList() ?: return emptyList()
    return code.indices.filter {
        val reference = (code[it] as? ReferenceInstruction)?.reference as? FieldReference
        reference != null && code[it].opcode == Opcode.SGET_OBJECT && reference.definingClass == enum && reference.name == field
    }
}
