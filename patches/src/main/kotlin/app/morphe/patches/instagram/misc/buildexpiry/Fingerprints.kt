/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.buildexpiry

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.loadsString
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

/** The preference the lockout keeps its state in. */
internal const val LOCKOUT_FLAG = "lockout_active"

private const val ACTIVITY = "Landroidx/fragment/app/FragmentActivity;"

/**
 * The method that shows the "this version of Instagram has expired" lockout over the main
 * activity. It takes the activity and a scope, checks the build's age and reads the "lockout_active"
 * flag: itself up to 458 (03sZ.A03 on 386421780), or from 459 in the coroutine it starts, a class of
 * its own loading the flag (01wN.A03 on 386513489 starts 0C5E, whose invokeSuspend reads it). The
 * one other method of the lockout's class naming the flag stores it and takes a boolean, so the
 * activity parameter tells them apart. Refuses unless exactly one method has that shape.
 */
internal fun BytecodePatchContext.findLockout(): MutableMethod {
    val holders = classesLoadingString(LOCKOUT_FLAG)
    val readers = holders.mapTo(HashSet()) { it.type }
    val found = holders.flatMap { holder ->
        holder.methods.filter { method -> method.isLockoutShape() && (loadsString(method, LOCKOUT_FLAG) || method.startsReader(readers)) }
    }
    val lockout = found.singleOrNull() ?: throw PatchException(
        "$PATCH_NAME: expected exactly one $LOCKOUT in this Instagram build, found " +
            if (found.isEmpty()) "none" else found.joinToString { "${it.definingClass}->${it.name}" },
    )
    return mutableClassDefBy(lockout.definingClass).methods.single {
        it.name == lockout.name && it.returnType == lockout.returnType &&
            it.parameterTypes.map(Any::toString) == lockout.parameterTypes.map(Any::toString)
    }
}

private fun Method.isLockoutShape(): Boolean {
    val parameters = parameterTypes.map(Any::toString)
    return returnType == "V" && implementation != null && parameters.size == 2 && parameters[0] == ACTIVITY && parameters[1].startsWith("L")
}

/** Whether this method makes an instance of one of [readers], the classes loading the flag. */
private fun Method.startsReader(readers: Set<String>): Boolean = implementation?.instructions?.any { instruction ->
    instruction.opcode == Opcode.NEW_INSTANCE && ((instruction as ReferenceInstruction).reference as TypeReference).type in readers
} == true
