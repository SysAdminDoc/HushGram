/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.fullscreen

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.glass.DARK_WINDOW_THEME
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val REELS_LIGHT_BARS = "$EXTENSION_PACKAGE/reels/ReelsLightBars;"
internal const val KEEP_LIGHT_HOOK = "$REELS_LIGHT_BARS->keepLight(Landroid/app/Activity;Ljava/lang/Object;I)Z"
internal const val LIGHT_BARS_STATUS = "reelsLightBars"

/** What the Reels tab traces as it comes back to the front, held by its onResume alone. */
internal const val REELS_TAB_RESUME = "ClipsTabFragment.onResume"

/** Every way the window turns dark takes the activity, the fragment asking and its session first. */
internal val DARK_LOOK_LEADS = listOf("Landroid/app/Activity;", "Landroidx/fragment/app/Fragment;", "Lcom/instagram/common/session/UserSession;")

/** The dark look itself: the leads, the status bar's color and four switches. */
internal val DARK_LOOK = DARK_LOOK_LEADS + listOf("I", "Z", "Z", "Z", "Z")

/**
 * Light bars on Reels (#1173). In Instagram's light theme the Reels tab turns the window dark as it
 * comes to the front: a black status bar, a black navigation bar and the dark tab bar, which the other
 * tabs don't have. Two callers ask for it, both through the helper class that traces
 * DarkWindowThemeHelper.setDarkTheme (09QO on 460's 386614099): the tab's onResume, through
 * setDarkTheme (A02), and the Reels viewer inside the tab, through its own theme controller (0T6L.A02
 * calls A03). Both end in the same static, the dark look (A01, [DARK_LOOK]). As a sheet slides up over a
 * reel the controller also blends the window toward that look (A0B, the helper's one method taking a
 * float after the leads). Each of the two asks [KEEP_LIGHT_HOOK] at its entry whether the fragment asking
 * is the Reels tab or a viewer of the tab's, and whether the window keeps its light look, and returns on a
 * yes, so nothing turns dark. The tab's and the viewer's onStop put the light look back as before.
 *
 * The helper is the one class loading [DARK_WINDOW_THEME]. The tab is the class whose method loads
 * [REELS_TAB_RESUME] and asks the helper's method loading that string once. A build where any of them
 * can't be told keeps the rest of the patch, with a warning, and its settings don't offer the switch.
 * Whether the hooks went in.
 */
internal fun BytecodePatchContext.addReelsLightBars(): Boolean = try {
    keepReelsLight(findReelsDarkLook())
    true
} catch (unknown: PatchException) {
    patchLog.warning("${unknown.message}. $FULL_SCREEN_BARS_PATCH goes in without Light bars on Reels.")
    false
}

/** The dark look, the blend toward it and the Reels tab's class. */
internal class ReelsDarkLook(val look: Method, val blend: Method, val tab: String)

private fun refuse(why: String): Nothing = throw PatchException("Light bars on Reels: $why")

private fun Method.parameters() = parameterTypes.map(CharSequence::toString)

internal fun BytecodePatchContext.findReelsDarkLook(): ReelsDarkLook {
    val helpers = classesLoadingString(DARK_WINDOW_THEME)
    val helper = helpers.singleOrNull() ?: refuse("expected one class loading \"$DARK_WINDOW_THEME\", found ${helpers.size}")
    val setDark = helper.methods.filter { loadsString(it, DARK_WINDOW_THEME) }.singleOrNull()
        ?: refuse("expected one method of ${helper.type} loading \"$DARK_WINDOW_THEME\"")
    val looks = helper.methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.parameters() == DARK_LOOK }
    val look = looks.singleOrNull() ?: refuse("expected one static ${DARK_LOOK.joinToString("", "(", ")V")} in ${helper.type}, found ${looks.size}")
    val blends = helper.methods.filter { it.returnType == "V" && it.parameters().take(4) == DARK_LOOK_LEADS + "F" }
    val blend = blends.singleOrNull() ?: refuse("expected one method of ${helper.type} blending toward the dark look by a float, found ${blends.size}")

    val resumes = classesLoadingString(REELS_TAB_RESUME).flatMap { owner -> owner.methods.filter { loadsString(it, REELS_TAB_RESUME) } }
    val resume = resumes.singleOrNull() ?: refuse("expected one method loading \"$REELS_TAB_RESUME\", found ${resumes.size}")
    val asks = resume.implementation?.instructions?.count { instruction ->
        val call = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        call != null && call.definingClass == setDark.definingClass && call.name == setDark.name &&
            call.parameterTypes.map(CharSequence::toString) == setDark.parameters()
    } ?: 0
    if (asks != 1) refuse("${resume.definingClass}->${resume.name} asks ${setDark.definingClass}->${setDark.name} $asks times, not once")
    return ReelsDarkLook(look, blend, resume.definingClass)
}

/** Puts the ask first in the dark look and in the blend toward it. */
internal fun BytecodePatchContext.keepReelsLight(found: ReelsDarkLook) {
    val methods = listOf(found.look, found.blend).map { method ->
        mutableClassDefBy(method.definingClass).methods.single { it.name == method.name && it.parameters() == method.parameters() }
    }
    methods.forEach { it.checkLightAsk() }
    methods.forEach { it.askToStayLight(found.tab) }
}

/** The leads' registers, checked to fit the ask: the activity's and the fragment's. */
private fun MutableMethod.checkLightAsk(): Pair<Int, Int> {
    val where = "$definingClass->$name"
    if (localRegisterCount() < 1) refuse("$where has no local register")
    val activity = parameterRegisterNumber(0)
    val fragment = parameterRegisterNumber(1)
    if (activity > 15 || fragment > 15) refuse("$where holds its activity and fragment in v$activity and v$fragment, past what an invoke names")
    if (0 in jumpTargets()) refuse("something in $where jumps to its first instruction")
    return activity to fragment
}

/**
 * At the entry: is the fragment (the leads' second) the Reels tab, or a viewer the extension reads as the
 * tab's, and should the window stay light? A yes returns before anything changes. The answer borrows the
 * first local, which holds nothing yet.
 */
private fun MutableMethod.askToStayLight(tab: String) {
    val (activity, fragment) = checkLightAsk()
    addInstructionsWithLabels(
        0,
        """
            instance-of v0, v$fragment, $tab
            invoke-static { v$activity, v$fragment, v0 }, $KEEP_LIGHT_HOOK
            move-result v0
            if-eqz v0, :dark
            return-void
        """,
        ExternalLabel("dark", getInstruction(0)),
    )
}
