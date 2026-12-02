/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.media.background

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.methodsCalling
import app.morphe.patches.instagram.reels.partnership.fillStub
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val PIP_WINDOW_WIDTHS = "$EXTENSION_PACKAGE/media/PipWindowWidths;"

private const val WINDOW_SIZES = "Ljava/util/WeakHashMap;"

/**
 * Instagram's map of the screen's width as read from the window, keyed by the app's Configuration:
 * the one static WeakHashMap a static (Context)int method reads and fills from a static
 * (Context)Size method of the same class, which reads the window's current metrics. Fails naming
 * [patch] before anything changes when that isn't found exactly once.
 */
internal fun BytecodePatchContext.findWindowWidths(patch: String): FieldReference {
    val sizes = methodsCalling("Landroid/view/WindowManager;", "getCurrentWindowMetrics").filter { it.readsWindowSize() }
    val maps = sizes.flatMap { size ->
        val owner = classDefByOrNull(size.definingClass) ?: return@flatMap emptyList()
        owner.methods.filter { it.isWidthOf(size) }.flatMap { reader -> reader.mapsRead() }
    }.distinctBy { "$it" }
    return maps.singleOrNull()
        ?: throw PatchException("$patch: expected one map of the window's width, found ${maps.size}")
}

/** A static (Context)Size method that reads the window's current metrics. */
private fun Method.readsWindowSize(): Boolean =
    AccessFlags.STATIC.isSet(accessFlags) && returnType == "Landroid/util/Size;" &&
        parameterTypes.map(Any::toString) == listOf("Landroid/content/Context;")

/** A static (Context)int method of [size]'s class that calls [size]. */
private fun Method.isWidthOf(size: Method): Boolean {
    if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != "I") return false
    if (parameterTypes.map(Any::toString) != listOf("Landroid/content/Context;")) return false
    return implementation?.instructions?.any { instruction ->
        val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        call != null && call.definingClass == size.definingClass && call.name == size.name &&
            call.returnType == size.returnType && call.parameterTypes.map(Any::toString) == listOf("Landroid/content/Context;")
    } == true
}

/** The static WeakHashMap fields of its own class the method reads. */
private fun Method.mapsRead(): List<FieldReference> =
    implementation?.instructions?.mapNotNull { instruction ->
        if (instruction.opcode != Opcode.SGET_OBJECT) return@mapNotNull null
        val field = (instruction as ReferenceInstruction).reference as FieldReference
        field.takeIf { it.type == WINDOW_SIZES && it.definingClass == definingClass }
    }?.toList() ?: emptyList()

/**
 * Fills the extension's forget stub, which empties Instagram's map of the window's width [map], so
 * the next read takes the width the window has after picture in picture (#909).
 */
internal fun BytecodePatchContext.forgetWindowWidths(map: FieldReference) {
    fillStub(
        PIP_WINDOW_WIDTHS, "forget", "V", 1,
        """
            sget-object v0, $map
            if-eqz v0, :none
            invoke-virtual { v0 }, $WINDOW_SIZES->clear()V
            :none
            return-void
        """,
        parameters = emptyList(),
    )
}
