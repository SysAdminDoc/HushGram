/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.media.background

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.requireLocals
import app.morphe.util.isA
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/**
 * Thrown by the spring system's activate for a spring id it doesn't know (02iJ.A03 on 454). The
 * system is Rebound's BaseSpringSystem, which the story viewer's pager (ReboundViewPager) slides to
 * the next story with.
 */
internal const val SPRING_UNREGISTERED = " does not reference a registered spring"

/** Told by the spring system's activate, each time one of its springs sets off, the system's frame callback. */
internal const val SPRING_MOVING = "$BACKGROUND_PLAY->springMoving(Ljava/lang/Object;)V"

private const val FRAME_CALLBACK = "Landroid/view/Choreographer\$FrameCallback;"

/**
 * The spring system's [activate] (String), its [looper] field (02iJ.A01 on 454) and the looper's
 * [frames], the Choreographer frame callback that steps every spring of the system (02iI.A03).
 * From 458 the system keeps its looper as the abstract class, and [frames] is a field of the one
 * looper that runs on a Choreographer (08Dz.A04 holding a 0Kcj, and 03pG.A02).
 */
internal class SpringActivate(val activate: Method, val looper: FieldReference, val frames: FieldReference)

/**
 * Finds [SpringActivate] before anything changes: the one instance (String) void method loading
 * [SPRING_UNREGISTERED], the one frame callback field it reads, and the one field of its own class
 * it reads holding the class that callback belongs to. 458's activate starts its looper with a call
 * instead of posting the callback itself, so there the callback is found by [startedLooperFrames].
 */
internal fun BytecodePatchContext.findSpringActivate(patch: String): SpringActivate {
    val found = classesLoadingString(SPRING_UNREGISTERED).flatMap { it.methods }.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.implementation != null && method.returnType == "V" &&
            method.parameterTypes.map(Any::toString) == listOf("Ljava/lang/String;") && loadsString(method, SPRING_UNREGISTERED)
    }
    val activate = found.singleOrNull()
        ?: throw PatchException("$patch: expected one spring system activate loading \"$SPRING_UNREGISTERED\", found ${found.size}")
    val code = activate.implementation?.instructions?.toList() ?: emptyList()
    val reads = code.filter { it.opcode == Opcode.IGET_OBJECT }.mapNotNull { (it as? ReferenceInstruction)?.reference as? FieldReference }
    val read = reads.filter { it.type == FRAME_CALLBACK }.distinctBy { it.toString() }
    if (read.size > 1) throw PatchException("$patch: the spring system's activate reads ${read.size} frame callbacks in ${activate.definingClass}")
    val frames = read.singleOrNull() ?: startedLooperFrames(patch, activate, code, reads)
    val looper = reads.filter { it.definingClass == activate.definingClass && isA(frames.definingClass, it.type) }
        .distinctBy { it.toString() }.singleOrNull()
        ?: throw PatchException("$patch: the spring system's activate reads no one ${frames.definingClass} of its own")
    return SpringActivate(activate, looper, frames)
}

/**
 * The frame callback of the looper [activate] starts with a call: the one frame callback field held
 * by the classes extending the type of a field of its own that the activate reads and calls a
 * no-argument void method of. Instagram's other loopers step their springs some other way and hold
 * no frame callback. The hook reads the field from the system's own class, so it can't be private.
 */
private fun BytecodePatchContext.startedLooperFrames(
    patch: String,
    activate: Method,
    code: List<Instruction>,
    reads: List<FieldReference>,
): FieldReference {
    val started = code.filter { it.opcode == Opcode.INVOKE_VIRTUAL }
        .mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        .filter { it.parameterTypes.isEmpty() && it.returnType == "V" }.map { it.definingClass }.toSet()
    val loopers = reads.filter { it.definingClass == activate.definingClass && it.type in started }.map { it.type }.toSet()
    val callbacks = mutableListOf<Field>()
    if (loopers.isNotEmpty()) {
        classDefForEach { classDef ->
            if (classDef.superclass in loopers) {
                callbacks += classDef.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == FRAME_CALLBACK }
            }
        }
    }
    val frames = callbacks.singleOrNull() ?: throw PatchException(
        "$patch: the spring system's activate reads no one frame callback in ${activate.definingClass}, " +
            "and the loopers it starts hold ${callbacks.size}",
    )
    if (AccessFlags.PRIVATE.isSet(frames.accessFlags)) {
        throw PatchException("$patch: the looper's frame callback ${frames.text()} is private, so the spring system can't read it")
    }
    return frames
}

/**
 * Hands the extension the system's frame callback first thing in [SpringActivate.activate], after
 * any hook another patch put there, so a slide that sets off while Instagram is in the background
 * gets frames (#497). Nothing holds a local before the method's own first instruction, so v0 is
 * free, and v1 too where the looper is held as its abstract class and has to be checked and cast
 * first. A system with no looper, or with one that keeps no frame callback, skips the call.
 */
internal fun BytecodePatchContext.keepSpringsMoving(patch: String, springs: SpringActivate) {
    val held = springs.looper.type
    val owner = springs.frames.definingClass
    mutable(springs.activate).apply {
        requireLocals(patch, if (held == owner) 1 else 2)
        val walk = if (held == owner) {
            "if-eqz v0, :start"
        } else {
            listOf("instance-of v1, v0, $owner", "if-eqz v1, :start", "check-cast v0, $owner").joinToString("\n")
        }
        addAfterLeadingHooks(
            """
                move-object/from16 v0, p0
                iget-object v0, v0, ${springs.looper.text()}
                $walk
                iget-object v0, v0, ${springs.frames.text()}
                invoke-static/range { v0 .. v0 }, $SPRING_MOVING
            """,
            guard = true,
        )
    }
}

private fun FieldReference.text() = "$definingClass->$name:$type"
