/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.fullscreen

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.freeLocalsAt
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.glass.DARK_WINDOW_THEME
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val REELS_LIGHT_BARS = "$EXTENSION_PACKAGE/reels/ReelsLightBars;"
internal const val KEEP_LIGHT_HOOK = "$REELS_LIGHT_BARS->keepLight(Landroid/app/Activity;Ljava/lang/Object;I)Z"
internal const val KEEP_DARK_HOOK = "$REELS_LIGHT_BARS->keepDark(Landroid/app/Activity;)Z"
internal const val LIGHT_BARS_STATUS = "reelsLightBars"

/** What the main activity's resume traces past its super call, held by it and by the static copy Redex makes of it. */
internal const val MAIN_RESUME = "InstagramMainActivity.onResumePostSuper"

/** android:windowLightStatusBar, which Instagram's status bar helper reads to pick the icons for a color. */
internal const val WINDOW_LIGHT_STATUS_BAR = 0x010104e0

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
 * can't be told keeps the rest of the patch, with a note, and its settings don't offer the switch.
 * With the switch off, the tab's dark bars then hold through the main activity's resume
 * ([keepReelsDarkOnResume]). Whether the hooks went in.
 */
internal fun addReelsLightBars(): Boolean = try {
    keepReelsLight(findReelsDarkLook())
    keepReelsDarkOnResume()
    true
} catch (unknown: PatchException) {
    patchLog.info("${unknown.message}. $FULL_SCREEN_BARS_PATCH goes in without Light bars on Reels.")
    false
}

/** The dark look, the blend toward it and the Reels tab's class. */
internal class ReelsDarkLook(val look: Method, val blend: Method, val tab: String)

private fun refuse(why: String): Nothing = throw PatchException("Light bars on Reels: $why")

private fun Method.parameters() = parameterTypes.map(CharSequence::toString)

internal fun findReelsDarkLook(): ReelsDarkLook {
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
internal fun keepReelsLight(found: ReelsDarkLook) {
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
    addInstructions(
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

/**
 * Keeps the Reels tab's dark bars through the main activity's resume. In the light theme the resume
 * (InstagramMainActivity.A2M on 460's 386614099, and A0s, the static copy of it that A2M may run
 * instead) sets the status bar's color, with dark icons from the theme's windowLightStatusBar (02qF.A03),
 * and the navigation bar's light look (00vM.A0E). On a cold start Instagram defers the activity's
 * lifecycle until its async start is ready, and a change of theme brings the activity back, so the
 * resume can run after the tab's own onResume turned the window dark, leaving dark icons on black
 * until the tab comes back to the front. Each copy asks [KEEP_DARK_HOOK] right before the call whose
 * answer its theme branch tests, and on a yes goes on past the navigation bar's call; the extension
 * says yes while the Reels tab that last asked for the dark look is resumed. A build where the resume
 * can't be told keeps everything else, with a note. Whether the asks went in.
 */
internal fun keepReelsDarkOnResume(): Boolean = try {
    val found = findResumeBars()
    val sites = found.map { bars ->
        val method = mutableClassDefBy(bars.method.definingClass).methods.single { it.name == bars.method.name && it.parameters() == bars.method.parameters() }
        val free = method.freeLocalsAt("Dark bars on Reels", bars.ask, 1, targets = listOf(bars.after), highest = 255).single()
        Triple(method, bars, free)
    }
    sites.forEach { (method, bars, free) ->
        method.addInstructions(
            bars.ask,
            """
                invoke-static/range { v${bars.activity} .. v${bars.activity} }, $KEEP_DARK_HOOK
                move-result v$free
                if-nez v$free, :reels_dark
            """,
            ExternalLabel("reels_dark", method.getInstruction(bars.after)),
        )
    }
    true
} catch (unknown: PatchException) {
    patchLog.info("${unknown.message}. Light bars on Reels goes in without keeping the Reels tab's dark bars through a resume.")
    false
}

/**
 * Where the main activity's resume sets the bars for the theme: the call on the activity whose answer the
 * theme branch tests ([ask]), the instruction right after the navigation bar's call ([after]) and the
 * activity's register.
 */
internal class ResumeBars(val method: Method, val ask: Int, val after: Int, val activity: Int)

private fun refuseDark(why: String): Nothing = throw PatchException("Dark bars on Reels: $why")

/** The bars in each method of the main activity loading [MAIN_RESUME]. */
internal fun findResumeBars(): List<ResumeBars> {
    val main = classDefByOrNull(MAIN_ACTIVITY) ?: refuseDark("$MAIN_ACTIVITY isn't in the app")
    val resumes = main.methods.filter { loadsString(it, MAIN_RESUME) }
    if (resumes.isEmpty()) refuseDark("no method of $MAIN_ACTIVITY loads \"$MAIN_RESUME\"")
    return resumes.map { resumeBars(it) }
}

/**
 * In [method]: the status bar's color and icons set by the status bar helper, its (Activity, int) method
 * reading windowLightStatusBar and its (Activity, boolean) one, then right after them the navigation
 * bar's (Activity) call, which the other theme's branch jumps back to. Above them, the activity's call
 * whose object answer the theme branch tests for null. Nothing may jump in between, so going from that
 * call to past the navigation bar's skips only the bars.
 */
private fun resumeBars(method: Method): ResumeBars {
    val where = "${method.definingClass}->${method.name}"
    val code = method.implementation?.instructions?.toList() ?: refuseDark("$where has no body")
    val navs = (2 until code.size - 1).filter { setsBars(code, it) }
    val nav = navs.singleOrNull() ?: refuseDark("expected one place in $where setting the status bar and then the navigation bar, found ${navs.size}")
    val activity = (code[nav] as FiveRegisterInstruction).registerC
    val targets = method.jumpTargets()
    if (nav !in targets) refuseDark("nothing in $where jumps to its navigation bar call")
    val ask = (nav - 3 downTo maxOf(0, nav - 16)).firstOrNull { asksTheme(code, it, activity) }
        ?: refuseDark("$where tests no answer of a call on the activity right above its bars")
    if (ask in targets) refuseDark("something in $where jumps to the call its theme branch tests")
    val into = (ask + 1 until nav).filter { it in targets }
    if (into.isNotEmpty()) refuseDark("something in $where jumps into its bars at ${into.joinToString()}")
    return ResumeBars(method, ask, nav + 1, activity)
}

private fun Instruction.staticCall(): MethodReference? =
    if (opcode == Opcode.INVOKE_STATIC) (this as ReferenceInstruction).reference as? MethodReference else null

private fun MethodReference.takes(vararg types: String) =
    returnType == "V" && parameterTypes.map(CharSequence::toString) == types.toList()

/** Whether [code] calls the navigation bar at [at], right after the status bar helper's color and icons on the same activity. */
private fun setsBars(code: List<Instruction>, at: Int): Boolean {
    val nav = code[at].staticCall()?.takeIf { it.takes(ACTIVITY_TYPE) } ?: return false
    val icons = code[at - 1].staticCall()?.takeIf { it.takes(ACTIVITY_TYPE, "Z") } ?: return false
    val color = code[at - 2].staticCall()?.takeIf { it.takes(ACTIVITY_TYPE, "I") && it.definingClass == icons.definingClass } ?: return false
    if (nav.definingClass == icons.definingClass) return false
    val activity = (code[at] as FiveRegisterInstruction).registerC
    if (listOf(at - 1, at - 2).any { (code[it] as FiveRegisterInstruction).registerC != activity }) return false
    val helper = classDefByOrNull(color.definingClass)?.methods?.singleOrNull {
        it.name == color.name && it.parameters() == listOf(ACTIVITY_TYPE, "I") && it.returnType == "V"
    } ?: return false
    return helper.implementation?.instructions?.any { (it as? NarrowLiteralInstruction)?.narrowLiteral == WINDOW_LIGHT_STATUS_BAR } == true
}

/** Whether [code] at [at] calls a method on [activity] answering an object, moves the answer out and tests it for null. */
private fun asksTheme(code: List<Instruction>, at: Int, activity: Int): Boolean {
    val call = code[at]
    if (call.opcode != Opcode.INVOKE_VIRTUAL || call !is FiveRegisterInstruction || call.registerC != activity) return false
    if (((call as ReferenceInstruction).reference as? MethodReference)?.returnType?.startsWith("L") != true) return false
    val moved = code[at + 1].takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction ?: return false
    val test = code[at + 2].takeIf { it.opcode == Opcode.IF_EQZ } as? OneRegisterInstruction ?: return false
    return test.registerA == moved.registerA
}

private const val ACTIVITY_TYPE = "Landroid/app/Activity;"
