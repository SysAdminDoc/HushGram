/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.misc.glass

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patches.instagram.feed.topbar.keepHomeTopBarPatch
import app.morphe.patches.instagram.media.surface.videoSurfacePatch
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.misc.theme.sideTabBarPatch
import app.morphe.patches.instagram.reels.profiletabbar.findTabHosts
import app.morphe.patches.instagram.reels.profiletabbar.findTabRootCheck
import app.morphe.patches.instagram.reels.profiletabbar.keepProfileAsTabRoot
import app.morphe.patches.instagram.reels.profiletabbar.requirePublic
import app.morphe.patches.instagram.reels.profiletabbar.writeFragmentList
import app.morphe.patches.instagram.reels.fullscreen.CAMERA_STATUS_BAR_HEIGHT_HOOK
import app.morphe.patches.instagram.reels.fullscreen.FULL_SCREEN_BARS_PATCH
import app.morphe.patches.instagram.reels.fullscreen.barHeightStores
import app.morphe.patches.instagram.reels.fullscreen.barHeightsPatch
import app.morphe.patches.instagram.reels.fullscreen.findBarHeights
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val GLASS_TAB_BAR = "$EXTENSION_PACKAGE/misc/GlassTabBar;"
internal const val CAMERA_NAV_BAR_HEIGHT_HOOK = "$GLASS_TAB_BAR->cameraNavBarHeight(I)I"
internal const val SOLID_BAR_HOOK = "$GLASS_TAB_BAR->solidBarForReels(I)Z"
internal const val HOME_REEL_PILL_HOOK = "$EXTENSION_PACKAGE/reels/HomeReelPill;->keepTabRoot(ILjava/lang/Object;)I"
internal const val HOME_REEL_PILL_TARGETS = "$EXTENSION_PACKAGE/reels/HomeReelPillTargets;"

/** What Instagram's helper that turns the window dark for Reels traces its work as (09QO on 386614099). */
internal const val DARK_WINDOW_THEME = "DarkWindowThemeHelper.setDarkTheme"

/** What Instagram's switch between its tab bar's styles traces its work as (00vM.A0U on 386614099). */
internal const val APPLY_TAB_BAR_STYLE = "MainTabUtil.applyTabBarStyle"

/** The camera's 9:16 layout, by the name Instagram keeps for it as a Parcelable. */
internal const val CAMERA_LAYOUT =
    "Lcom/instagram/creation/capture/quickcapture/aspectratioutil/targetviewsizeprovider/NineSixteenLayoutConfigImpl;"

/**
 * Draws Instagram's tab bar as a floating, rounded glass pill. See GlassTabBar in the extension.
 *
 * The extension finds the bar by the id Instagram's own code looks it up by, once an activity
 * resumes, and the application-start hook the settings patch already writes is what starts the
 * watching. This patch switches the status method on, so the settings screen offers the switches and
 * the extension acts. One change to Instagram's code is shared with Full screen Reels and Home
 * ([barHeightsPatch]): the navigation bar's height Instagram pads its screens by asks the extension
 * first, which answers 0 while a floating pill shows, so the screens run down behind the gesture
 * handle and the pill keeps itself above it (#144). The camera's layout asks again for the height it
 * read ([giveTheCameraTheNavBar], #646), and Reels asks before it makes Instagram's own bar solid
 * ([askBeforeTheSolidBar], #1187). The tab hosts let the extension keep the pill on a reel opened from a
 * Home post ([keepThePillOnHomeReelsOrWarn], #1063). Instagram's own toasts go through the extension for
 * `Instagram's messages too` under Toasts above the tab bar ([routeInstagramToasts], #1084). The padding the
 * Messages inbox gives its Compose list of chats goes through the extension too, so Glass top bars on Explore,
 * profiles and Messages can run the chats on up under the inbox's top bar with the first still below it
 * ([roomOverInboxList], #1285). In the default selection with its switch off.
 */
@Suppress("unused")
val glassTabBarPatch = patch(
    name = "Glass tab bar",
    description = "Draws the tab bar as a floating, rounded pill of frosted glass that blurs what's behind it " +
        "(Android 12 and newer), with a highlight on the tab you're on. Content can optionally run down behind it. " +
        "`Tint color` makes the glass light, dark, AMOLED black, your wallpaper's accent or a color you type. " +
        "With the liquid look on, `Keep Search in the pill` keeps Search with the other tabs. " +
        "With it off, `Shrink the pill as you scroll` makes the pill smaller while you scroll down, " +
        "and `Material look` makes it a solid pill in your phone's colors. " +
        "Starts off. Turn it on in HushGram settings > Tab bar, then restart Instagram.",
) {
    category("Interface")
    // Keep Home's top bar's slide step is what holds a glazed Explore or profile top bar in place
    // (GlassTopBar.pinned), so without it those bars slid away (#1285). Its hooks change nothing
    // unless its own switch is on or a glass top bar holds.
    dependsOn(settingsPatch, instagramExtensionPatch, barHeightsPatch, videoSurfacePatch, sideTabBarPatch, keepHomeTopBarPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("glassTabBar")
        giveTheCameraTheNavBar(findBarHeights().barHeightStores()[1].field)
        askBeforeTheSolidBar()
        keepThePillOnHomeReelsOrWarn()
        roomOverInboxList()
        enableStatus("glassTabBar")
    }

    // Once every patch has made its changes: Instagram's own toasts (#1084).
    finalize {
        routeInstagramToasts()
    }
}

/**
 * The camera's 9:16 layout reads the navigation bar's height Instagram keeps ([nav]) once, as its
 * constructor from a Context builds it, and lays the gallery button and the mode picker out above it.
 * The camera opens in the main window, where a floating pill had Instagram answered 0, so they sat
 * under the navigation bar (#646). That constructor asks [CAMERA_NAV_BAR_HEIGHT_HOOK] about the height
 * right before it hands it to the layout's own constructor, which nothing jumps to.
 */
internal fun giveTheCameraTheNavBar(nav: FieldReference) =
    askTheCamera(nav, CAMERA_NAV_BAR_HEIGHT_HOOK, "navigation bar", "Glass tab bar")

/**
 * The same layout reads the status bar's height Instagram keeps ([status]) once too, and lays the
 * story editor out below it. Over Home with See-through status bar on, or with a Full screen switch
 * hiding the status bar, Instagram had been answered 0, so the editor for a gallery photo was drawn a
 * status bar's height too high (#1087). The constructor asks [CAMERA_STATUS_BAR_HEIGHT_HOOK] about
 * that height the same way. Part of [barHeightsPatch], which answers the 0.
 */
internal fun giveTheCameraTheStatusBar(status: FieldReference) =
    askTheCamera(status, CAMERA_STATUS_BAR_HEIGHT_HOOK, "status bar", FULL_SCREEN_BARS_PATCH)

/**
 * Has the camera's 9:16 layout, built from a Context, ask [hook] about the [bar]'s height it reads
 * from where Instagram keeps it ([kept]), right before it hands it to the layout's own constructor.
 * Refuses in [patch]'s name.
 */
private fun askTheCamera(kept: FieldReference, hook: String, bar: String, patch: String) {
    fun refuse(why: String): Nothing = throw PatchException("$patch: $why")
    classDefByOrNull(CAMERA_LAYOUT) ?: refuse("$CAMERA_LAYOUT isn't in the app")
    val holder = classDefByOrNull(kept.definingClass) ?: refuse("${kept.definingClass} isn't in the app")
    // The height getters are on the holder's companion, the class one of its static fields holds (on
    // 386614099 LX/07vl;'s A01 and A02 read LX/07vn;'s A0A and A0B, and LX/07vn;->A0G holds it).
    val companions = holder.fields.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.type != holder.type }
        .map { it.type }.distinct().mapNotNull { classDefByOrNull(it) }
    val getters = companions.flatMap { companion -> companion.methods }.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "I" && method.parameterTypes.isEmpty() &&
            method.implementation?.instructions?.any { it.opcode == Opcode.SGET && it.fieldIs(kept) } == true
    }.map { "${it.definingClass}->${it.name}" }.toSet()
    val method = mutableClassDefBy(CAMERA_LAYOUT).methods.singleOrNull {
        it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) == listOf("Landroid/content/Context;", "Z", "Z")
    } ?: refuse("$CAMERA_LAYOUT has no constructor from a Context")
    val code = method.implementation?.instructions?.toList() ?: emptyList()
    val read = code.indices.singleOrNull { at ->
        val call = code[at].calls() ?: return@singleOrNull false
        code[at].opcode == Opcode.INVOKE_STATIC && "${call.definingClass}->${call.name}" in getters &&
            call.parameterTypes.isEmpty() && call.returnType == "I"
    } ?: refuse("the camera's layout reads the $bar's height ${kept.definingClass} keeps other than once")
    val result = code.getOrNull(read + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT } as? OneRegisterInstruction
        ?: refuse("the camera's layout keeps no $bar height")
    val height = result.registerA
    if (height > 15) refuse("the camera's layout keeps the $bar's height in v$height, past what an invoke names")
    val build = code.indices.singleOrNull { at ->
        val call = code[at].calls()
        (code[at].opcode == Opcode.INVOKE_DIRECT || code[at].opcode == Opcode.INVOKE_DIRECT_RANGE) &&
            call != null && call.definingClass == CAMERA_LAYOUT && call.name == "<init>"
    } ?: refuse("the camera's layout doesn't build itself once")
    if (build < read || height !in code[build].arguments()) refuse("the camera's layout doesn't hand on the height it read")
    if ((read + 2 until build).any { code[it].writes(height) }) refuse("the camera's layout changes the height before handing it on")
    if (build in code.branchTargets()) refuse("something in the camera's layout jumps to where it builds itself")
    method.addInstructions(
        build,
        """
            invoke-static { v$height }, $hook
            move-result v$height
        """,
    )
}

/**
 * From 459 an account given Instagram's own floating tab bar gets a solid one on Reels, over a strip as
 * tall as the bar that the reel stops above (#1187). The helper turning the window dark does it: with the
 * bar shown and its last argument on, which only Reels passes, it hands the FIXED style to the switch
 * between the bar's styles, which makes the floating bar solid and gives the screens that margin. Right
 * before the helper checks that argument the extension answers it ([SOLID_BAR_HOOK]), and says no while
 * `Run Reels behind the tab bar` is on with Instagram's own bar.
 *
 * The switch is the one method loading [APPLY_TAB_BAR_STYLE], its last parameter the style, an enum whose
 * names the setup keeps. The place is the one in the class loading [DARK_WINDOW_THEME] where an if-eqz on
 * a method's last parameter, a boolean, guards nothing but reading FIXED and handing it to that switch.
 */
internal fun askBeforeTheSolidBar() {
    fun refuse(why: String): Nothing = throw PatchException("Glass tab bar: $why")
    val switches = classesLoadingString(APPLY_TAB_BAR_STYLE).flatMap { owner -> owner.methods.filter { loadsString(it, APPLY_TAB_BAR_STYLE) } }
    val switch = switches.singleOrNull() ?: refuse("expected one method loading \"$APPLY_TAB_BAR_STYLE\", found ${switches.size}")
    if (!AccessFlags.STATIC.isSet(switch.accessFlags) || switch.returnType != "V") refuse("${switch.definingClass}->${switch.name} isn't a static switch of the bar's style")
    val style = switch.parameterTypes.last().toString()
    val names = classDefByOrNull(style)?.enumFieldNames().orEmpty()
    val fixed = names["FIXED"] ?: refuse("$style names no FIXED style: ${names.keys}")
    if ("FLOATING" !in names) refuse("$style names no FLOATING style: ${names.keys}")

    val helpers = classesLoadingString(DARK_WINDOW_THEME)
    val helper = helpers.singleOrNull() ?: refuse("expected one class loading \"$DARK_WINDOW_THEME\", found ${helpers.size}")
    val places = mutableClassDefBy(helper.type).methods.flatMap { method ->
        val body = method.implementation
        if (body == null || method.parameterTypes.lastOrNull()?.toString() != "Z") return@flatMap emptyList()
        val asked = body.registerCount - 1
        val code = body.instructions.toList()
        code.indices.filter { at ->
            val given = code.getOrNull(at + 1)
            val call = code.getOrNull(at + 2)
            code[at].opcode == Opcode.IF_EQZ && (code[at] as OneRegisterInstruction).registerA == asked &&
                given?.opcode == Opcode.SGET_OBJECT && ((given as ReferenceInstruction).reference as FieldReference).let { it.definingClass == style && it.name == fixed } &&
                call?.opcode == Opcode.INVOKE_STATIC && call.calls()?.let { it.definingClass == switch.definingClass && it.name == switch.name } == true &&
                call.arguments().last() == (given as OneRegisterInstruction).registerA &&
                (code[at] as OffsetInstruction).codeOffset == code[at].codeUnits + given.codeUnits + call.codeUnits
        }.map { Triple(method, it, asked) }
    }
    val (method, at, asked) = places.singleOrNull() ?: refuse("expected one place making the bar solid for Reels, found ${places.size}")
    val code = method.implementation!!.instructions.toList()
    if (asked > 15) refuse("the argument asking for a solid bar sits in v$asked, past what an invoke names")
    if (at in code.branchTargets()) refuse("something jumps to the check for a solid bar")
    if (code.indices.any { it != at && asked in code[it].uses() } || code.any { it.writes(asked) }) {
        refuse("the argument asking for a solid bar is used for something else too")
    }
    method.addInstructions(
        at,
        """
            invoke-static { v$asked }, $SOLID_BAR_HOOK
            move-result v$asked
        """,
    )
}

/**
 * A reel or video opened from a Home post plays in the Reels viewer put on Home's tab, and on accounts whose
 * tab hosts hide the bar for anything put on a tab, the pill went with it (#1063, #1210). Each host's method
 * deciding on the bar lets [HOME_REEL_PILL_HOOK] answer its root check, as Keep the tab bar on reel links does,
 * and the stub lists a host's screens the way the check does. A build where the hosts aren't as expected
 * keeps the rest of the glass and logs why. Answers whether it's in.
 */
internal fun keepThePillOnHomeReelsOrWarn(): Boolean = try {
    val check = findTabRootCheck()
    val hosts = findTabHosts(check.method)
    val manager = hosts.map { it.manager }.distinctBy { it.toString() }.singleOrNull()
        ?: throw PatchException("Glass tab bar: the tab hosts get their fragment manager differently")
    requirePublic(listOf(manager, check.fragments))
    check.store?.let { requirePublic(it) }
    hosts.forEach { keepProfileAsTabRoot(it, HOME_REEL_PILL_HOOK) }
    writeFragmentList(manager, check, HOME_REEL_PILL_TARGETS)
    true
} catch (refused: PatchException) {
    patchLog.warning("${refused.message}. Glass tab bar goes in, and a reel opened from a Home post may hide the pill.")
    false
}

/** The field each of this enum's names is kept in, read from the setup that builds them: a name, an ordinal, and the store. */
internal fun ClassDef.enumFieldNames(): Map<String, String> {
    val code = methods.singleOrNull { it.name == "<clinit>" }?.implementation?.instructions?.toList() ?: return emptyMap()
    val held = HashMap<Int, String>()
    val built = HashMap<Int, String>()
    val names = HashMap<String, String>()
    for (step in code) {
        val made = step.calls()
        when {
            step.opcode == Opcode.CONST_STRING -> held[(step as OneRegisterInstruction).registerA] = (step as ReferenceInstruction).reference.toString()
            made != null && made.name == "<init>" && made.definingClass == type -> {
                val given = step.arguments()
                given.getOrNull(1)?.let { held[it] }?.let { built[given[0]] = it }
            }
            step.opcode == Opcode.SPUT_OBJECT && ((step as ReferenceInstruction).reference as FieldReference).type == type ->
                built[(step as OneRegisterInstruction).registerA]?.let { names[it] = ((step as ReferenceInstruction).reference as FieldReference).name }
        }
    }
    return names
}

/** Every register this names, whether it reads or writes it. */
private fun Instruction.uses(): List<Int> = arguments() + listOfNotNull(
    (this as? OneRegisterInstruction)?.registerA, (this as? TwoRegisterInstruction)?.registerB, (this as? ThreeRegisterInstruction)?.registerC,
)

private fun Instruction.calls() = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.fieldIs(field: FieldReference): Boolean {
    val read = (this as? ReferenceInstruction)?.reference as? FieldReference ?: return false
    return read.definingClass == field.definingClass && read.name == field.name && read.type == field.type
}

private fun Instruction.arguments(): List<Int> = when (this) {
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    else -> emptyList()
}

private fun Instruction.writes(register: Int): Boolean {
    val first = (this as? OneRegisterInstruction)?.registerA ?: return false
    return (opcode.setsRegister() && first == register) || (opcode.setsWideRegister() && first + 1 == register)
}

/** The index each branch and switch in the code goes to. A switch's cases count as all of its code. */
private fun List<Instruction>.branchTargets(): Set<Int> {
    if (any { it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH }) return indices.toSet()
    val addresses = IntArray(size)
    var address = 0
    forEachIndexed { index, instruction -> addresses[index] = address; address += instruction.codeUnits }
    return indices.filter { this[it] is OffsetInstruction }
        .map { addresses.indexOf(addresses[it] + (this[it] as OffsetInstruction).codeOffset) }.toSet()
}
