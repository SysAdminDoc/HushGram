/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.tab

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.flags.FlagLoad
import app.morphe.patches.instagram.misc.flags.answerFlagLoads
import app.morphe.patches.instagram.misc.flags.findFlagLoads
import app.morphe.patches.instagram.misc.openedlink.openedLinkPatch
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.readOnly
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val PATCH = "Hide the Reels tab"
private const val REELS_TAB = "$EXTENSION_PACKAGE/reels/ReelsTab;"
internal const val SHOWN_TABS = "$REELS_TAB->tabs(Ljava/util/List;)Ljava/util/List;"
internal const val TAB_TO_OPEN = "$REELS_TAB->tab(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val PAGER_START = "$REELS_TAB->startAtTab(I)Z"

/**
 * The server flag the tab switch reads as it makes the tab pager: on, the pager opens on the tab
 * asked for, off, on the pager's first tab. Off on most accounts, which is right only while Home is
 * first, so Tab order answers it.
 */
// 451: 0x8104dd00051545. 452 moved it to 0x8104d5000514d5, 453 to 0x8104c700051499, 454 to 0x8104a90005146d
// 455 to 0x8104a000051441 and 456 to 0x81049c0005141d, in the same tab switch.
// 460 moved it from 459's 0x81048d000513d6.
internal const val PAGER_START_FLAG = 0x81048500051391L

/** The names Instagram's tab enum gives Reels and Home, and the module name only its Reels tab carries. */
internal const val REELS = "CLIPS"
internal const val HOME = "FEED"
internal const val REELS_MODULE = "clips_viewer_clips_tab"

/** The saved-state key the tab host's constructor reads, and the report its tab switch files without a pager. */
internal const val TAB_HOST_STATE = "MainTabControllerImpl.BUNDLE_KEY_IS_CURRENT_TAB_LOADED"
internal const val TAB_SWITCH_REPORT = "feed_viewpager_view_not_found"

internal const val LIST = "Ljava/util/List;"
internal const val SESSION = "Lcom/instagram/common/session/UserSession;"

/**
 * Takes Reels off Instagram's tab bar. See ReelsTab in the extension for what each hook asks.
 *
 * Instagram 449 builds the tab host's list of tabs in one method, which hands back either a fixed
 * list or one ordered by the server; the extension gets the list as it's returned. The same class
 * has the method that names the home tab, which is Reels for accounts that open on Reels, and the
 * tab host's switch to a tab is where every start, notification and link that picks a tab ends up;
 * both hand their Reels to the extension, which answers with Home.
 *
 * Hide the Home tab adds three more, see HomeTabTargets: the method that names Home as the tab the
 * back stack starts from, the saved back stack read as Instagram restores, and the switch between
 * two tabs that can start the stack again. Each asks the extension, which answers with the Start tab
 * while Home is off the bar.
 *
 * Hide the tab bar with one tab left adds two, see LoneTabBarTargets: the main activity's methods that
 * take the visibility its tab bar is to have hand it to the extension first, which answers GONE while
 * the switches leave one tab on the bar, so Instagram hides the bar and lays its screens out without it.
 *
 * Favorites on the Reels tab adds two in the tab button's click handler, see TabTapTargets: a tap runs
 * its own switch and never the tab host's, so the handler hands its tab to the extension as it reads
 * it, and stops once that tab shows already when the extension says so.
 *
 * In the default selection with its switch off, so the tab bar stays as it was until the reader turns it
 * on.
 */
@Suppress("unused")
val hideReelsTabPatch = patch(
    name = "Hide the Reels tab",
    description = "Takes the Reels tab off the tab bar and brings Tab order, which puts your tabs in the order you pick. " +
        "It also brings Show the Activity tab, which puts Activity on the bar, and the buttons for Home's header. " +
        "Reels in your feed and reels people send you still open. A second switch, Show the Reels tab, puts it back after Home " +
        "when Instagram built your bar without one, and Hide wins if both are on. Restart Instagram to see the change. " +
        "Starts off. Turn it on in HushGram settings > Tab bar. " +
        "Under Tab bar, switches do the same for Home, Search, Create, Messages and Profile, one hides the whole bar once only one tab is left, one takes the unread count off the Messages button, a pick keeps the dot or count off the tabs you choose, one puts Messages on the bar when Instagram left it off, switches take the Create and notifications buttons off Home's header, others add a Search, Messages, Ghost mode or menu button to it or put Instagram's logo in its middle, two center the name at the top of profiles and the title on other screens, and another picks the tab Instagram opens on.",
) {
    // Most of its switches sit under Tab bar, as the glass tab bar's do, and Reels was past 15 patches.
    category("Interface")
    dependsOn(settingsPatch, instagramExtensionPatch, openedLinkPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        // Every anchor is found and checked, and SettingsStatus is confirmed to carry the switch's
        // method, before any hook changes an instruction.
        requireStatusMethod("reelsTab")
        // Home's header and what its Search button calls are found first too, so a build that lacks
        // any of it is left as it was.
        val header = findHomeHeader()
        val chevron = findChevronRoom()
        val tabs = findReelsTab()
        val tap = findTabTap(tabs.tabType)
        val search = findSearchButton(tabs)
        val home = findHomeTab(tabs)
        val badge = findMessagesBadge()
        val tabBadges = findTabBadges(tabs.tabType)
        val loneBar = findLoneTabBar()
        // Log out in Home's menu is left out alone when a build moved Instagram's own Log out.
        val logout = findHomeLogout()
        hideReelsTab(tabs)
        hookTabTap(tap, tabs.tabType)
        hideHomeHeaderButtons(header)
        keepChevronRoom(chevron)
        addSearchButton(search)
        hideHomeTab(home)
        hideMessagesBadge(badge)
        hideTabBadges(tabBadges)
        hideLoneTabBar(loneBar)
        logout?.let { writeHomeLogout(it) }
        enableStatus("reelsTab")
    }
}

/** Checks the three hooks [found], then writes them. A build that fails any check is left as it was. */
internal fun hideReelsTab(found: ReelsTabHooks = findReelsTab()) {
    val builder = mutable(found.builder)
    val home = mutable(found.home)
    val switch = mutable(found.switch)
    // Code put in front of an instruction something jumps to would be skipped by the jump. The
    // builder's return may be a jump target, since it's replaced in place rather than put in front of.
    if (home.labelled(found.homeReturn)) refuse("something jumps to the return of Reels in ${home.describe()}")
    if (switch.labelled(0)) refuse("something jumps to the start of ${switch.describe()}")
    // move-result-object and check-cast name their register in eight bits.
    if (found.switchTab > 255) refuse("the tab switch ${switch.describe()} keeps its tab in v${found.switchTab}, past v255")

    askAtReturn(builder, found.builderReturn)
    askBefore(home, found.homeReturn, (home.getInstructionAt(found.homeReturn) as OneRegisterInstruction).registerA, found.tabType)
    // Worked out from the switch as it was found, so it goes in before the ask at its start moves it.
    answerFlagLoads(listOf(found.pagerStart to PAGER_START))
    askBefore(switch, 0, found.switchTab, found.tabType)
}

/**
 * The tab enum, the tab list builder and its single return, the home tab method and the return of
 * Reels in it, the tab host's switch with the register holding its tab, and the switch's read of
 * whether the pager opens on that tab.
 */
internal class ReelsTabHooks(
    val tabType: String,
    val builder: Method,
    val builderReturn: Int,
    val home: Method,
    val homeReturn: Int,
    val switch: Method,
    val switchTab: Int,
    val pagerStart: FlagLoad,
)

internal fun findReelsTab(): ReelsTabHooks {
    val enums = mutableListOf<ClassDef>()
    val hosts = mutableListOf<Method>()
    val holders = (classesHolding(REELS, REELS_MODULE) + classesHolding(TAB_HOST_STATE)).mapTo(HashSet()) { it.type }
    classDefForEach { classDef ->
        if (classDef.type !in holders) return@classDefForEach
        classDef.methods.forEach { method ->
            if (method.name != "<clinit>" && method.name != "<init>") return@forEach
            val strings = method.code().mapNotNull { it.stringLoaded() }
            if (method.name == "<clinit>" && classDef.superclass == "Ljava/lang/Enum;" && REELS in strings && REELS_MODULE in strings) {
                enums += classDef
            }
            if (method.name == "<init>" && TAB_HOST_STATE in strings) hosts += method
        }
    }
    val tabs = enums.singleOrNull()
        ?: refuse("expected one enum whose setup names $REELS with $REELS_MODULE, found ${enums.size}")
    val setup = tabs.methods.single { it.name == "<clinit>" }.code()
    if (setup.none { it.stringLoaded() == HOME }) refuse("${tabs.type} has no $HOME tab to send Reels to")
    val reels = reelsField(tabs.type, setup)

    val host = hosts.singleOrNull()
        ?: refuse("expected one constructor reading \"$TAB_HOST_STATE\", found ${hosts.size}")
    val hostCode = host.code()
    val calls = hostCode.indices.mapNotNull { index ->
        val call = hostCode[index].methodReference() ?: return@mapNotNull null
        if (call.returnType != LIST || SESSION !in call.parameterTypes.map(CharSequence::toString)) return@mapNotNull null
        val kept = hostCode.getOrNull(index + 2)
        val stored = hostCode.getOrNull(index + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT &&
            kept?.opcode == Opcode.IPUT_OBJECT && kept.fieldReference()?.let { it.definingClass == host.definingClass && it.type == LIST } == true
        if (stored) call else null
    }
    val call = calls.singleOrNull()
        ?: refuse("${host.definingClass}'s constructor keeps ${calls.size} tab lists built from the session, expected one")
    val builderClass = classDefByOrNull(call.definingClass) ?: refuse("the tab list builder's class ${call.definingClass} isn't in the app")
    val builder = builderClass.methods.singleOrNull { it.sameAs(call) } ?: refuse("${call.definingClass} has no ${call.name}")
    val builderCode = builder.code()
    val returns = builderCode.indices.filter { builderCode[it].opcode == Opcode.RETURN_OBJECT }
    val builderReturn = returns.singleOrNull()
        ?: refuse("the tab list builder ${builder.describe()} returns in ${returns.size} places, expected one")

    // The home tab: Reels read and straight away returned, in a method of the builder's class answering with a tab.
    val homes = builderClass.methods.filter { it.returnType == tabs.type }.flatMap { method ->
        val code = method.code()
        code.indices.filter { index ->
            val read = code[index]
            val back = code.getOrNull(index + 1)
            read.opcode == Opcode.SGET_OBJECT && read.fieldReference()?.sameField(reels) == true &&
                back?.opcode == Opcode.RETURN_OBJECT &&
                (back as OneRegisterInstruction).registerA == (read as OneRegisterInstruction).registerA
        }.map { method to it + 1 }
    }
    val (home, homeReturn) = homes.singleOrNull()
        ?: refuse("expected one method in ${builderClass.type} that returns Reels as a tab, found ${homes.size}")

    val hostClass = classDefByOrNull(host.definingClass) ?: refuse("the tab host ${host.definingClass} isn't in the app")
    val switches = hostClass.methods.filter { method -> method.code().any { it.stringLoaded() == TAB_SWITCH_REPORT } }
    val switch = switches.singleOrNull()
        ?: refuse("expected one method in ${hostClass.type} reporting \"$TAB_SWITCH_REPORT\", found ${switches.size}")
    val tabParameters = switch.parameterTypes.indices.filter { switch.parameterTypes[it].toString() == tabs.type }
    val tabParameter = tabParameters.singleOrNull()
        ?: refuse("the tab switch ${switch.describe()} takes ${tabParameters.size} tabs, expected one")

    val starts = findFlagLoads(PATCH, PAGER_START_FLAG, "Z").filter {
        it.type == switch.definingClass && it.name == switch.name && it.parameters == switch.parameterTypes.map(CharSequence::toString)
    }
    val pagerStart = starts.singleOrNull()
        ?: refuse("expected one read of the pager start flag ${PAGER_START_FLAG.toString(16)} in ${switch.describe()}, found ${starts.size}")
    if (pagerStart.shared) refuse("the read of ${PAGER_START_FLAG.toString(16)} in ${switch.describe()} is shared with another flag")

    return ReelsTabHooks(tabs.type, builder, builderReturn, home, homeReturn, switch, switch.parameterRegisterNumber(tabParameter), pagerStart)
}

/** The static field [type]'s setup stores its Reels tab in: the first one of that type written after the name. */
private fun reelsField(type: String, setup: List<Instruction>): FieldReference {
    val named = setup.indices.filter { setup[it].stringLoaded() == REELS }
    val at = named.singleOrNull() ?: refuse("$type's setup names $REELS ${named.size} times, expected once")
    return setup.drop(at).firstNotNullOfOrNull { instruction ->
        instruction.fieldReference()?.takeIf { instruction.opcode == Opcode.SPUT_OBJECT && it.definingClass == type && it.type == type }
    } ?: refuse("$type's setup doesn't store its $REELS tab")
}

/**
 * The builder's return becomes the ask, so whatever jumps to it jumps to the ask, and the answer is
 * returned right after.
 */
private fun askAtReturn(method: MutableMethod, index: Int) {
    val register = (method.getInstructionAt(index) as OneRegisterInstruction).registerA
    method.replaceInstruction(index, "invoke-static/range { v$register .. v$register }, $SHOWN_TABS")
    method.addInstructions(
        index + 1,
        """
            move-result-object v$register
            return-object v$register
        """,
    )
}

/** The tab in [register] goes to the extension at [index], and its answer, cast back to a tab, takes its place. */
private fun askBefore(method: MutableMethod, index: Int, register: Int, tabType: String) {
    method.addInstructions(
        index,
        """
            invoke-static/range { v$register .. v$register }, $TAB_TO_OPEN
            move-result-object v$register
            check-cast v$register, $tabType
        """,
    )
}

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

private fun mutable(method: Method): MutableMethod =
    mutableClassDefBy(method.definingClass).methods.single { it.sameAs(method) }

private fun MutableMethod.labelled(index: Int): Boolean =
    (implementation!!.instructions[index] as BuilderInstruction).location.labels.isNotEmpty()

private fun MutableMethod.getInstructionAt(index: Int): Instruction = implementation!!.instructions[index]

private fun Method.sameAs(other: MethodReference): Boolean =
    name == other.name && returnType == other.returnType &&
        parameterTypes.map(CharSequence::toString) == other.parameterTypes.map(CharSequence::toString)

private fun FieldReference.sameField(other: FieldReference): Boolean =
    definingClass == other.definingClass && name == other.name && type == other.type

private fun Method.describe(): String = "$definingClass->$name"

private fun Method.code(): List<Instruction> = readOnly().implementation?.instructions?.toList().orEmpty()

private fun Instruction.stringLoaded(): String? =
    if (opcode != Opcode.CONST_STRING && opcode != Opcode.CONST_STRING_JUMBO) null
    else ((this as ReferenceInstruction).reference as StringReference).string

private fun Instruction.fieldReference(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Instruction.methodReference(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
