/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.theme

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoading
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH = "Side tab bar"

/**
 * Instagram's id/ls_nav_bar, the strip down the side a big screen's layout moves the tabs to: 0x7f0b255a
 * in all three of 460's builds, 386614099, 386614098 and 386614100 (aapt2). Its layout (ls_vertical_nav_bar)
 * sits behind a stub (id/ls_vertical_nav_bar_stub, 0x7f0b2560) the tab bar's holder inflates the first time
 * the window is big, and the holder then finds the strip in it as a ViewGroup (01lK.A00 on 386614099). Read
 * it again each update.
 */
internal const val SIDE_TAB_BAR_ID = 0x7f0b255aL

internal const val SIDE_TAB_BAR = "$EXTENSION_PACKAGE/misc/SideTabBar;"

/** The extension's hook given the strip as it's found in its freshly inflated layout (#1250). */
internal const val PAINT_SIDE_TAB_BAR = "$SIDE_TAB_BAR->rail(Landroid/view/View;)V"

private const val VIEW = "Landroid/view/View;"
private const val VIEW_GROUP = "Landroid/view/ViewGroup;"

/** Where the strip is found: the index of the check-cast making it a ViewGroup, and its register. */
internal class SideTabBarSite(val method: Method, val cast: Int, val register: Int)

/**
 * The one place that loads [SIDE_TAB_BAR_ID], asks a View (not an Activity) to find it, and casts what it
 * found to a ViewGroup right away: where the tab bar's holder finds the strip in the layout it just inflated.
 * The other readers ask the activity for a strip that's already there, or test it without the cast. Answers
 * none with a warning when there isn't exactly one, or something jumps onto the instruction after the cast,
 * and refuses without the extension's hook.
 */
internal fun BytecodePatchContext.findSideTabBar(): SideTabBarSite? {
    val sites = classesLoading(SIDE_TAB_BAR_ID).flatMap { classDef -> classDef.methods.mapNotNull(::sideTabBarSite) }
    val site = sites.singleOrNull() ?: run {
        patchLog.warning("$PATCH: found ${sites.size} places finding the strip of tabs down the side, so a tablet's keeps Instagram's color")
        return null
    }
    if (site.cast + 1 in site.method.jumpTargets()) {
        patchLog.warning("$PATCH: something in ${site.method.definingClass}->${site.method.name} jumps onto the instruction after the strip's cast, so a tablet's keeps Instagram's color")
        return null
    }
    if (classDefByOrNull(SIDE_TAB_BAR)?.methods?.any {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == PAINT_SIDE_TAB_BAR &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    ) {
        throw PatchException("$PATCH: the extension has no public static $PAINT_SIDE_TAB_BAR")
    }
    return site
}

/**
 * [method]'s strip when it loads [SIDE_TAB_BAR_ID] into a register a View's findViewById takes right after,
 * moves the view out and casts it to a ViewGroup.
 */
private fun sideTabBarSite(method: Method): SideTabBarSite? {
    val code = method.implementation?.instructions?.toList() ?: return null
    for (load in code.indices) {
        val literal = code[load] as? NarrowLiteralInstruction ?: continue
        if ((literal.narrowLiteral.toLong() and 0xffffffffL) != SIDE_TAB_BAR_ID) continue
        val find = code.getOrNull(load + 1) ?: continue
        val called = (find as? ReferenceInstruction)?.reference as? MethodReference ?: continue
        if (find.opcode != Opcode.INVOKE_VIRTUAL || called.definingClass != VIEW || called.name != "findViewById") continue
        if ((find as FiveRegisterInstruction).registerD != (literal as OneRegisterInstruction).registerA) continue
        val moved = code.getOrNull(load + 2)
        if (moved?.opcode != Opcode.MOVE_RESULT_OBJECT) continue
        val register = (moved as OneRegisterInstruction).registerA
        val cast = code.getOrNull(load + 3)
        if (cast?.opcode != Opcode.CHECK_CAST || (cast as OneRegisterInstruction).registerA != register) continue
        if (((cast as ReferenceInstruction).reference as TypeReference).type != VIEW_GROUP) continue
        return SideTabBarSite(method, load + 3, register)
    }
    return null
}

/**
 * Hands the strip [findSideTabBar] found to SideTabBar.rail right after it's cast, so it takes the color the
 * bar along the bottom has under the theme (#1250). A range call, so the register may be any. Leaves the
 * strip as it is when there's no such place.
 */
internal fun BytecodePatchContext.paintSideTabBar() {
    val site = findSideTabBar() ?: return
    val method = mutableClassDefBy(site.method.definingClass).methods.single {
        it.name == site.method.name && it.parameterTypes.map(Any::toString) == site.method.parameterTypes.map(Any::toString) &&
            it.returnType == site.method.returnType
    }
    method.addInstructions(site.cast + 1, "invoke-static/range { v${site.register} .. v${site.register} }, $PAINT_SIDE_TAB_BAR")
}

/**
 * Gives a tablet's strip of tabs down the side the bar's color (#1250), for each patch that colors the bar
 * along the bottom: Accent color's backgrounds, Pure black dark mode and Glass tab bar's tint. A shared
 * dependency, so the hook goes in once whichever of them are picked, and the extension paints for those.
 */
internal val sideTabBarPatch = bytecodePatch {
    dependsOn(instagramExtensionPatch)

    execute {
        paintSideTabBar()
    }
}
