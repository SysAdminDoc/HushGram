/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tapvolume

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method

internal const val LONG_PRESS_SHEET_SLIDE = "$EXTENSION_PACKAGE/reels/LongPressSheetSlide;"
internal const val LONG_PRESS_SHEET_SHOWN = "$LONG_PRESS_SHEET_SLIDE->sheetShown(Landroid/view/View;)V"

/** The module name the Reels long press sheet's fragment answers with (ClipsLongPressRedesignBottomSheetFragment). */
internal const val LONG_PRESS_SHEET_MODULE = "clips_long_press_redesign_bottom_sheet"

private const val SHEET_SLIDE_PATCH = "Control taps and volume on Reels"
private val ON_VIEW_CREATED = listOf("Landroid/view/View;", "Landroid/os/Bundle;")

/**
 * The Reels long press sheet's onViewCreated (#1126): the fragment whose getModuleName answers
 * [LONG_PRESS_SHEET_MODULE] (0ZQV on 386614099) builds the sheet's rows as views in its onCreateView,
 * and its own onViewCreated gets that view. Only the module-name map elsewhere loads the string too, and
 * it has no onViewCreated. Null with a warning when there isn't exactly one, or something jumps to its
 * start: the rest of the patch still goes in, and a slide over the sheet picks nothing.
 */
internal fun BytecodePatchContext.findLongPressSheetView(): Method? {
    val found = classesLoadingString(LONG_PRESS_SHEET_MODULE).filter { holder ->
        holder.methods.any { it.name == "getModuleName" && it.parameterTypes.isEmpty() && loadsString(it, LONG_PRESS_SHEET_MODULE) }
    }.flatMap { holder ->
        holder.methods.filter {
            it.name == "onViewCreated" && it.returnType == "V" && !AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.parameterTypes.map(Any::toString) == ON_VIEW_CREATED && it.implementation != null
        }
    }
    val method = found.singleOrNull()
    val refusal = when {
        method == null -> "expected one onViewCreated in a fragment named \"$LONG_PRESS_SHEET_MODULE\", found ${found.size}"
        0 in method.jumpTargets() -> "something in ${method.definingClass}->onViewCreated jumps to its start"
        else -> null
    }
    if (refusal != null) {
        patchLog.warning("$SHEET_SLIDE_PATCH: $refusal. A slide over a reel's long press menu picks nothing in this build.")
        return null
    }
    return method
}

/** Hands the sheet's view to the extension first thing in its onViewCreated; the range form reaches the view wherever it sits. */
internal fun BytecodePatchContext.applyLongPressSheetSlide(sheet: Method) {
    mutableClassDefBy(sheet.definingClass).methods.single {
        it.name == sheet.name && it.parameterTypes.map(Any::toString) == ON_VIEW_CREATED && !AccessFlags.STATIC.isSet(it.accessFlags)
    }.addInstructions(0, "invoke-static/range { p1 .. p1 }, $LONG_PRESS_SHEET_SHOWN")
}
