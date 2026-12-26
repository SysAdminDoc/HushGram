/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.swipeprofile

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.media.taptoplay.FRAGMENT_ACTIVITY
import app.morphe.patches.instagram.media.taptoplay.TOUCH as TAP_CLOCK
import app.morphe.patches.instagram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.localRegisterCount
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11n
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Swipe left to open the profile (#245, #283): the answer of the Reels viewer's last swipe gate goes
 * through the extension right after Instagram reads it, the swipe setup's new-tab-bar answer goes
 * through it so the right panel gets built, and a build where the check, the gate or the setup can't
 * be told apart fails the patch before an instruction changes.
 */
class SwipeToProfileHookTest {
    // Its switch starts off, so simple mode picks it (DefaultSelectionPolicyTest).
    @Test
    fun simpleModePicksThePatchSinceItsSwitchStartsOff() {
        assertTrue(swipeToProfilePatch.default)
    }

    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(SWIPE_ALLOWED_HOOK.substringBefore("->")).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$SWIPE_ALLOWED_HOOK is not in the extension: $declared", SWIPE_ALLOWED_HOOK.substringAfter("->") in declared)
    }

    @Test
    fun theGateGoesThroughTheExtensionRightAfterItIsRead() {
        val context = PatchContexts.of(listOf(check()))

        val gate = findSwipeGate()
        hookSwipeGate(gate)

        assertEquals(2, gate.moveResult)
        assertEquals(0, gate.register)
        assertHooked("stand-in", context.mutableClassDefBy(CHECK).methods.single(), gate)
    }

    /** The register is whichever the move-result fills, and a high one is reached by the range form. */
    @Test
    fun aGateAnswerAboveV15IsHandedOverInItsOwnRegister() {
        val context = PatchContexts.of(listOf(check(register = 20)))

        val gate = findSwipeGate()
        hookSwipeGate(gate)

        assertEquals(20, gate.register)
        assertHooked("stand-in", context.mutableClassDefBy(CHECK).methods.single(), gate)
    }

    @Test
    fun theWholePatchHooksTheGateAndThePanelAndTurnsTheStatusOn() {
        val context = PatchContexts.of(
            listOf(check(), ExtensionDex.classDef(SETTINGS_STATUS), ExtensionDex.classDef(SWIPE_TARGETS)) + panelClasses() + closeClasses(),
        )

        swipeToProfilePatch.execute(context)

        val method = context.mutableClassDefBy(CHECK).methods.single()
        assertEquals(1, method.implementation!!.instructions.count { (it as? ReferenceInstruction)?.reference?.toString() == SWIPE_ALLOWED_HOOK })
        val setUp = context.mutableClassDefBy(HOST).methods.single { it.name == "A0I" }
        assertEquals(1, setUp.implementation!!.instructions.count { (it as? ReferenceInstruction)?.reference?.toString() == RIGHT_PANEL_HOOK })
        val touch = context.mutableClassDefBy(FRAGMENT_ACTIVITY).methods.single { it.name == "dispatchTouchEvent" }
        assertEquals(1, touch.implementation!!.instructions.count { it.names(CLOSES_PROFILE_HOOK) })
        val status = context.mutableClassDefBy(SETTINGS_STATUS).methods.single { it.name == "swipeToProfile" }
        assertEquals(Opcode.CONST_4, status.implementation!!.instructions.first().opcode)
    }

    @Test
    fun theTabHooksAndTheStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(SWIPE_TO_PROFILE).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (hook in listOf(
            TAB_CHANGING_HOOK, TAB_CHANGED_HOOK, CHILD_SCROLLS_HOOK, PAGER_INPUT_HOOK, TOUCHED_HOOK, RIGHT_PANEL_HOOK,
            CLOSES_PROFILE_HOOK, PROFILE_RESUMED_HOOK, PROFILE_PAUSED_HOOK,
        )) {
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
        val stubs = ExtensionDex.classDef(SWIPE_TARGETS).methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.name }.toSet()
        assertEquals(
            setOf("controller", "container", "tab", "reelsTab", "panel", "rightView", "panelOn", "turn", "childScrolls", "pager", "inputOn", "input"),
            stubs,
        )
    }

    /** The walk and the tabs' pager input call go through the extension on the registers they read, and the stubs reach the walk and the pager. */
    @Test
    fun theWalkAndThePagerInputGoThroughTheExtension() {
        val context = PatchContexts.of(panelClasses() + ExtensionDex.classDef(SWIPE_TARGETS))

        val panel = findProfilePanel()
        val pagers = findPagerHandling(panel.touch)
        hookPagerHandling(panel.touch, pagers)
        hookProfilePanel(panel)

        assertEquals(WALK_REF, pagers.walk.toString())
        assertEquals("$VIEW_PAGER->A09:Z", pagers.pagerInput.toString())
        assertPagersHooked("stand-in", context, panel, pagers)
        assertPanelHooked("stand-in", context, panel, returns = 2)
    }

    @Test
    fun aContainerWithoutThePagerFlagSetterFailsThePatch() {
        refuses("has no $PAGER_CHECK_SETTER") { PatchContexts.of(panelClasses(pagerSetter = false)).let { PatchContexts.on(it) { findPagerHandling(findProfilePanel().touch) } } }
    }

    @Test
    fun aWalkNotHandedTheFlagFailsThePatch() {
        refuses("doesn't hand the walk") { PatchContexts.of(panelClasses(walkHanded = false)).let { PatchContexts.on(it) { findPagerHandling(findProfilePanel().touch) } } }
    }

    @Test
    fun aWideWriteOverTheHandedFlagFailsThePatch() {
        refuses("doesn't hand the walk") {
            PatchContexts.of(panelClasses(afterMove = "const-wide/16 v6, 0x0")).let { PatchContexts.on(it) { findPagerHandling(findProfilePanel().touch) } }
        }
    }

    @Test
    fun twoPagerInputCallsFailThePatch() {
        refuses("found 2") { PatchContexts.of(panelClasses(inputCalls = 2)).let { PatchContexts.on(it) { findPagerHandling(findProfilePanel().touch) } } }
    }

    /** Each tab change is bracketed by the two calls, the stubs read the right panel, and the touch check's camera gate stays Instagram's. */
    @Test
    fun theRightPanelIsTurnedOnForReelsAndTheCameraIsLeftAlone() {
        val context = PatchContexts.of(panelClasses() + ExtensionDex.classDef(SWIPE_TARGETS))

        val panel = findProfilePanel()
        hookProfilePanel(panel)

        assertEquals("$SWIPE_CONTAINER->A0E:$PANEL_TYPE", panel.panel.toString())
        assertEquals("$SWIPE_CONTAINER->A02($CONTROLLER$SWIPE_CONTAINER$PANEL_TYPE$PANEL_TYPE${PANEL_TYPE}DD)V", panel.setter.toString())
        assertEquals("$PANEL_TYPE->A00:Z", panel.panelOn.toString())
        assertEquals("$PANEL_TYPE->A01:F", panel.position.toString())
        assertEquals("$TAB->A08:$TAB", panel.reelsTab.toString())
        assertEquals("$HOST->A03:$CONTROLLER", panel.controller.toString())
        assertEquals("$CONTROLLER->A0E:$SWIPE_CONTAINER", panel.container.toString())
        assertPanelHooked("stand-in", context, panel, returns = 2)
        assertEquals("the switch, its boolean first", TOGGLE, panel.toggle.toString())
        assertEquals("the container, on or off, the panel's position", listOf(0, 2, 1), turnArguments(context, panel))
        val reels = context.mutableClassDefBy(SWIPE_TARGETS).methods.single { it.name == "reelsTab" }.implementation!!.instructions.first()
        assertEquals(panel.reelsTab.toString(), (reels as ReferenceInstruction).reference.toString())
    }

    /** 458 swapped the switch's parameters (A04(FZ)V): the gate's answer is its second argument, and the stub hands it second. */
    @Test
    fun aPanelSwitchTakingItsFloatFirstIsHandedThePositionFirst() {
        val context = PatchContexts.of(panelClasses(floatFirst = true) + ExtensionDex.classDef(SWIPE_TARGETS))

        val panel = findProfilePanel()
        hookProfilePanel(panel)

        assertEquals("the switch, its float first", FLOAT_FIRST_TOGGLE, panel.toggle.toString())
        assertEquals("the container, the panel's position, on or off", listOf(0, 1, 2), turnArguments(context, panel))
        assertPanelHooked("stand-in", context, panel, returns = 2)
    }

    /** A gate whose answer goes to the switch as its float's argument isn't the panel gate. */
    @Test
    fun aGateAnswerHandedAsTheSwitchsOtherArgumentFailsThePatch() {
        refuses("found 0") { PatchContexts.of(panelClasses(floatFirst = true, answerHandedFirst = true)).let { _ -> findProfilePanel() } }
    }

    /**
     * 459's armeabi-v7a and x86 builds ask a static of the container whether the panel is on
     * (SwipeNavigationContainer.A02(LX/00tJ;)I on 386513438): its one boolean field is the panel's on flag,
     * not the container's flag read earlier in the touch check.
     */
    @Test
    fun aPanelFlagReadInAnOutlinedStaticIsTheOneItReads() {
        val context = PatchContexts.of(panelClasses(outlinedOnCheck = true) + ExtensionDex.classDef(SWIPE_TARGETS))

        val panel = findProfilePanel()
        hookProfilePanel(panel)

        assertEquals("$PANEL_TYPE->A00:Z", panel.panelOn.toString())
        assertEquals("$SWIPE_CONTAINER->A0E:$PANEL_TYPE", panel.panel.toString())
        assertPanelHooked("stand-in", context, panel, returns = 2)
    }

    /** An outlined panel check reading two boolean fields doesn't say which is the panel's. */
    @Test
    fun anOutlinedPanelCheckReadingTwoFlagsFailsThePatch() {
        refuses("reads 2 boolean fields, expected one") { PatchContexts.of(panelClasses(outlinedOnCheck = true, outlinedFlags = 2)).let { _ -> findProfilePanel() } }
    }

    /**
     * Which of the turn stub's parameters (the container, the panel, on or off) its call of the panel
     * switch hands over, in the call's order. The stub reads the panel's position into the panel's register.
     */
    private fun turnArguments(context: BytecodePatchContext, panel: ProfilePanel): List<Int> {
        val stub = context.mutableClassDefBy(SWIPE_TARGETS).methods.single { it.name == "turn" }
        val turn = stub.implementation!!.instructions.toList()
        assertEquals(panel.position.toString(), (turn[2] as ReferenceInstruction).reference.toString())
        assertEquals(panel.toggle.toString(), (turn[3] as ReferenceInstruction).reference.toString())
        val first = stub.implementation!!.registerCount - 3
        val call = turn[3] as FiveRegisterInstruction
        return listOf(call.registerC, call.registerD, call.registerE).map { it - first }
    }

    /** A tab change asking "is it Reels?" (454) hands the extension the host's getter reading the same tab stack. */
    @Test
    fun aTabChangeAskingWhetherItsReelsReadsTheTabThroughTheGetterBesideTheQuestion() {
        val context = PatchContexts.of(panelClasses(tabQuestion = true) + ExtensionDex.classDef(SWIPE_TARGETS))

        val panel = findProfilePanel()
        hookProfilePanel(panel)

        assertEquals("$HOST->A08()$TAB", panel.currentTab.toString())
        assertEquals("$TAB->A08:$TAB", panel.reelsTab.toString())
        val tab = context.mutableClassDefBy(SWIPE_TARGETS).methods.single { it.name == "tab" }.implementation!!.instructions.toList()
        assertEquals(panel.currentTab.toString(), (tab[1] as ReferenceInstruction).reference.toString())
        assertPanelHooked("stand-in", context, panel, returns = 2)
    }

    /** The setup's new-tab-bar answer and the holder go to the extension right after the answer is read, and the tab hook follows the panel setter. */
    @Test
    fun theSetUpBuildsTheRightPanelThroughTheExtension() {
        val context = PatchContexts.of(panelClasses() + ExtensionDex.classDef(SWIPE_TARGETS))

        val panel = findProfilePanel()
        val setUp = findPanelSetUp(panel)
        hookPanelSetUp(setUp)

        assertEquals("A0I", setUp.method.name)
        assertEquals(4, setUp.answer)
        assertEquals(0, setUp.register)
        assertEquals(13, setUp.holder)
        assertEquals(19, setUp.setterCall)
        assertEquals("$CONTROLLER->A0A:Landroid/view/View;", setUp.rightView.toString())
        assertSetUpHooked("stand-in", context, panel, setUp)
        val view = context.mutableClassDefBy(SWIPE_TARGETS).methods.single { it.name == "rightView" }.implementation!!.instructions.toList()
        assertEquals(setUp.rightView.toString(), (view[1] as ReferenceInstruction).reference.toString())
    }

    @Test
    fun aSetUpThatDoesntFlipTheAnswerFailsThePatch() {
        refuses("leave out the right panel on one session gate's answer, found 0") {
            PatchContexts.of(panelClasses(flip = false)).let { PatchContexts.on(it) { findPanelSetUp(findProfilePanel()) } }
        }
    }

    @Test
    fun aSetUpHandingThePanelsTwiceFailsThePatch() {
        refuses("hand the container its panels once, found 2") {
            PatchContexts.of(panelClasses(setterCalls = 2)).let { PatchContexts.on(it) { findPanelSetUp(findProfilePanel()) } }
        }
    }

    @Test
    fun aRightPanelBuiltOnAnotherViewFailsThePatch() {
        refuses("found 0") { PatchContexts.of(panelClasses(builtOnView = false)).let { PatchContexts.on(it) { findPanelSetUp(findProfilePanel()) } } }
    }

    @Test
    fun aPanelSwitchThatDoesntReadTheRightPanelFailsThePatch() {
        refuses("doesn't read the right panel") { PatchContexts.of(panelClasses(toggleReadsRight = false)).let { _ -> findProfilePanel() } }
    }

    @Test
    fun aBuildWithoutTheContainerFailsThePatch() {
        refuses("has no $SWIPE_CONTAINER") { PatchContexts.of(panelClasses().filterNot { it.type == SWIPE_CONTAINER }).let { _ -> findProfilePanel() } }
    }

    @Test
    fun aTouchCheckHandingTheSwitchTwoGatesFailsThePatch() {
        refuses("found 2") { PatchContexts.of(panelClasses(gates = 2)).let { _ -> findProfilePanel() } }
    }

    @Test
    fun aSecondCallerOfTheGateFailsThePatch() {
        refuses("found 2") { PatchContexts.of(panelClasses(secondCaller = true)).let { _ -> findProfilePanel() } }
    }

    /**
     * 460 dropped the panel gate's own flag, which left the static it asked first, shared by hundreds of methods
     * (LX/02zc;->A03 on 386614099): the tab change is the one asking it that works the panel switch too, and the
     * tab it asks about is the one it loaded at its start, not the last one it loaded before asking.
     */
    @Test
    fun aSharedStaticGateLeadsToTheTabChangeWorkingThePanelSwitch() {
        val context = PatchContexts.of(
            panelClasses(floatFirst = true, tabQuestion = true, sharedGate = true, secondCaller = true) + ExtensionDex.classDef(SWIPE_TARGETS),
        )

        val panel = findProfilePanel()
        hookProfilePanel(panel)

        assertEquals("A0O", panel.tabChange.name)
        assertEquals("$TAB->A08:$TAB", panel.reelsTab.toString())
        assertEquals("$HOST->A08()$TAB", panel.currentTab.toString())
        assertPanelHooked("stand-in", context, panel, returns = 2)
    }

    @Test
    fun aSecondCallerOfASharedGateWorkingTheSwitchFailsThePatch() {
        refuses("one caller working the panel switch besides the touch check, found 2") {
            PatchContexts.of(
                panelClasses(floatFirst = true, tabQuestion = true, sharedGate = true, secondCaller = true, secondCallerSwitches = true),
            ).let { _ -> findProfilePanel() }
        }
    }

    @Test
    fun aPanelFlagTheExtensionCantReadFailsThePatch() {
        refuses("isn't public") { PatchContexts.of(panelClasses(publicFlag = false)).let { _ -> findProfilePanel() } }
    }

    @Test
    fun aBuildWithoutTheCheckFailsThePatch() {
        refuses("found 0") { PatchContexts.of(listOf(check(loadsName = false))).let { _ -> findSwipeGate() } }
    }

    @Test
    fun twoChecksFailThePatch() {
        refuses("found 2") { PatchContexts.of(listOf(check(), check("Lfixture/OtherCheck;"))).let { _ -> findSwipeGate() } }
    }

    /** A static method loading the name, as 456's class initializer is, isn't taken for the check. */
    @Test
    fun aStaticMethodLoadingTheNameIsNotTheCheck() {
        refuses("found 0") { PatchContexts.of(listOf(check(static = true))).let { _ -> findSwipeGate() } }
    }

    @Test
    fun aCheckWithoutTheSessionGateFailsThePatch() {
        refuses("found 0") { PatchContexts.of(listOf(check(gates = 0))).let { _ -> findSwipeGate() } }
    }

    @Test
    fun aCheckWithTwoSessionGatesFailsThePatch() {
        refuses("found 2") { PatchContexts.of(listOf(check(gates = 2))).let { _ -> findSwipeGate() } }
    }

    @Test
    fun aGateNotBranchedOnWithIfNezFailsThePatch() {
        refuses("doesn't branch on the answer") { PatchContexts.of(listOf(check(branch = Opcode.IF_EQZ))).let { _ -> findSwipeGate() } }
    }

    @Test
    fun aBranchLandingOnTheGateBranchFailsThePatch() {
        refuses("jumps between") { PatchContexts.of(listOf(check(jumpIn = true))).let { _ -> findSwipeGate() } }
    }

    /** In each declared build: the one gate, read in the one check, with the extension's answer taking its place. */
    /** Every screen's touch dispatch asks the extension first and answers handled on yes, and the profile reports its resume and pause. */
    @Test
    fun aRightSwipeOnTheProfileIsAskedFirstInEveryScreensTouch() {
        val context = PatchContexts.of(closeClasses())

        val close = findProfileClose()
        hookProfileClose(close)

        assertCloseHooked("stand-in", context, close)
        assertEquals(0, context.mutated(close.touch).implementation!!.instructions.indexOfFirst { it.names(CLOSES_PROFILE_HOOK) })
    }

    /** Tap to play's clock still sees every touch: when its call is already first, the close goes right after it. */
    @Test
    fun tapToPlaysClockStaysFirstInTheTouch() {
        val context = PatchContexts.of(closeClasses(tapClock = true))

        val close = findProfileClose()
        hookProfileClose(close)

        val code = context.mutated(close.touch).implementation!!.instructions.toList()
        assertTrue(code[0].names(TAP_CLOCK))
        assertTrue(code[1].names(CLOSES_PROFILE_HOOK))
        assertCloseHooked("stand-in", context, close)
    }

    @Test
    fun aBuildWithoutTheBaseScreenFailsThePatch() {
        refuses("no $FRAGMENT_ACTIVITY") { PatchContexts.of(closeClasses(activity = false)).let { _ -> findProfileClose() } }
    }

    @Test
    fun aBaseScreenWithoutATouchDispatchOfItsOwnFailsThePatch() {
        refuses("one dispatchTouchEvent of its own, found 0") { PatchContexts.of(closeClasses(touch = false)).let { _ -> findProfileClose() } }
    }

    @Test
    fun aTouchDispatchWithoutALocalFailsThePatch() {
        refuses("no local register") { PatchContexts.of(closeClasses(locals = 0)).let { _ -> findProfileClose() } }
    }

    @Test
    fun aTouchDispatchJumpingBackToItsStartFailsThePatch() {
        refuses("jumps back to its start") { PatchContexts.of(closeClasses(loopsBack = true)).let { _ -> findProfileClose() } }
    }

    /** With Tap to play's call first the close goes right after it, so a jump landing there would skip the close. */
    @Test
    fun aTouchDispatchJumpingBackPastTapToPlaysCallFailsThePatch() {
        refuses("jumps back to its start") { PatchContexts.of(closeClasses(tapClock = true, loopsBack = true)).let { _ -> findProfileClose() } }
    }

    @Test
    fun aBuildWithoutTheProfileFailsThePatch() {
        refuses("no $PROFILE_FRAGMENT") { PatchContexts.of(closeClasses(profile = false)).let { _ -> findProfileClose() } }
    }

    @Test
    fun aProfileWithoutAResumeOfItsOwnFailsThePatch() {
        refuses("$PROFILE_FRAGMENT has no onResume()") { PatchContexts.of(closeClasses(resume = false)).let { _ -> findProfileClose() } }
    }

    @Test
    fun eachDeclaredBuildHooksTheGate() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        var checked = 0
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked++
            }
        }
        assertTrue("no fixture of a declared build", checked > 0)
    }

    /** The same hook on every other build of the version, each compiled on its own. */
    @Test
    fun eachOtherBuildHooksTheGateToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        val found = FixtureDex.classesLoading(bundle, REELS_MEGAPHONE)
        val screens = FixtureDex.classes(bundle, setOf(FRAGMENT_ACTIVITY, PROFILE_FRAGMENT)).values
        val context = PatchContexts.of(
            FixtureDex.withStringPools(bundle, found + fixturePanelClasses(bundle) + screens) +
                ExtensionDex.classDef(SETTINGS_STATUS) + ExtensionDex.classDef(SWIPE_TARGETS),
        )

        val gate = findSwipeGate()
        val panel = findProfilePanel()
        val setUp = findPanelSetUp(panel)
        val pagers = findPagerHandling(panel.touch)
        val close = findProfileClose()
        val returns = panel.tabChange.implementation!!.instructions.count { it.opcode == Opcode.RETURN_VOID }
        swipeToProfilePatch.execute(context)
        assertCloseHooked("$label $FRAGMENT_ACTIVITY->dispatchTouchEvent", context, close)

        val method = context.mutableClassDefBy(gate.type).methods.single {
            it.name == gate.name && it.parameterTypes.isEmpty() && it.returnType == "Z"
        }
        assertHooked("$label ${gate.type}->${gate.name}", method, gate)
        assertPanelHooked("$label ${panel.tabChange.definingClass}->${panel.tabChange.name}", context, panel, returns)
        assertSetUpHooked("$label ${setUp.method.definingClass}->${setUp.method.name}", context, panel, setUp)
        assertPagersHooked("$label $SWIPE_CONTAINER->onInterceptTouchEvent", context, panel, pagers)
    }

    /**
     * The container, the classes of the methods calling a session gate its touch check calls and its
     * panel switch, the classes those and the container keep in fields or take as parameters, the
     * walk's class and the pager, as [bundle] has them.
     */
    private fun fixturePanelClasses(bundle: File): List<ClassDef> {
        val container = FixtureDex.classes(bundle, setOf(SWIPE_CONTAINER)).values.single()
        val touch = container.methods.single { it.name == "onInterceptTouchEvent" && it.implementation != null }
        val walks = touch.implementation!!.instructions.mapNotNull { it.called() }
            .filter { it.returnType == "Z" && it.parameterTypes.map(CharSequence::toString) == WALK_SHAPE }
            .map { it.definingClass }
        val gates = touch.implementation!!.instructions.mapNotNull { it.called() }
            .filter { it.returnType == "Z" && it.parameterTypes.map(CharSequence::toString) == listOf(SESSION) }
        val owners = gates.map { it.definingClass }.toSet()
        val asked = gates.map { it.toString() }.toSet()
        val callers = FixtureDex.methodsWhere(bundle, { dex -> dex.typeSection.any { it in owners } }) { method ->
            val calls = method.implementation?.instructions?.mapNotNull { it.called() }.orEmpty()
            calls.any { it.toString() in asked } && calls.any { it.definingClass == SWIPE_CONTAINER && it.parameterTypes.map(CharSequence::toString).sorted() == listOf("F", "Z") }
        }
        val hosts = FixtureDex.classes(bundle, callers.map { it.definingClass }.toSet() - SWIPE_CONTAINER).values
        // 455's gate caller is a panel update taking nothing, so the tab it compares with comes in
        // through the static it loads (03am's on 386113969), not through a parameter.
        val loaded = callers.flatMap { method ->
            method.implementation!!.instructions.filter { it.opcode == Opcode.SGET_OBJECT }
                .mapNotNull { ((it as ReferenceInstruction).reference as? FieldReference)?.definingClass }
        }
        val kept = (hosts + container).flatMap { holder -> holder.fields.map { it.type } } +
            callers.flatMap { method -> method.parameterTypes.map(CharSequence::toString) } + loaded
        val have = hosts.map { it.type }.toSet() + SWIPE_CONTAINER
        val wanted = kept.filter { it.startsWith("L") }.toSet() + walks + VIEW_PAGER
        return listOf(container) + hosts + FixtureDex.classes(bundle, wanted - have).values
    }

    /**
     * [TOUCHED_HOOK] first, on this and the event; the walk and the tabs' pager input call replaced,
     * in their places one further on, by [CHILD_SCROLLS_HOOK] and [PAGER_INPUT_HOOK] on the registers
     * they read; and the stubs reaching the walk and the pager.
     */
    private fun assertPagersHooked(what: String, context: BytecodePatchContext, panel: ProfilePanel, pagers: PagerHandling) {
        val before = panel.touch.implementation!!.instructions.toList()
        val code = context.mutated(panel.touch).implementation!!.instructions.toList()
        val setInput = "$VIEW_PAGER->setUserInputEnabled(Z)V"
        assertEquals("$what: walks left", 0, code.count { it.names(pagers.walk.toString()) })
        assertEquals("$what: input calls left", 0, code.count { it.names(setInput) })

        assertEquals("$what: one touch hook", 1, code.count { it.names(TOUCHED_HOOK) })
        assertTrue("$what: the touch hook first", code[0].names(TOUCHED_HOOK))
        val touched = code[0] as RegisterRangeInstruction
        assertEquals("$what: on this", panel.touch.localRegisterCount(), touched.startRegister)
        assertEquals("$what: and the event", 2, touched.registerCount)

        val walks = code.indices.filter { code[it].names(CHILD_SCROLLS_HOOK) }
        assertEquals("$what: the walk in its place", listOf(pagers.walkCall + 1), walks)
        val walk = code[pagers.walkCall + 1] as RegisterRangeInstruction
        assertEquals("$what: the walk's registers", (before[pagers.walkCall] as RegisterRangeInstruction).startRegister, walk.startRegister)
        assertEquals("$what: six of them", 6, walk.registerCount)

        val inputs = code.indices.filter { code[it].names(PAGER_INPUT_HOOK) }
        assertEquals("$what: one input hook", 1, inputs.size)
        val input = code[inputs.single()] as FiveRegisterInstruction
        val asked = before[pagers.inputCall] as FiveRegisterInstruction
        assertEquals("$what: a static call", Opcode.INVOKE_STATIC, input.opcode)
        assertEquals("$what: two registers", 2, input.registerCount)
        assertEquals("$what: the pager", asked.registerC, input.registerC)
        assertEquals("$what: the input", asked.registerD, input.registerD)

        val stubs = context.mutableClassDefBy(SWIPE_TARGETS).methods
        fun at(name: String, index: Int) = stubs.single { it.name == name }.implementation!!.instructions.toList()[index] as ReferenceInstruction
        assertEquals("$what: the stub walks as Instagram does", pagers.walk.toString(), at("childScrolls", 0).reference.toString())
        assertEquals("$what: the stub asks for a pager", VIEW_PAGER, at("pager", 0).reference.toString())
        assertEquals("$what: the stub reads the pager's input", pagers.pagerInput.toString(), at("inputOn", 1).reference.toString())
        assertEquals("$what: the stub turns the pager's input", setInput, at("input", 1).reference.toString())
    }

    /**
     * The touch check's camera gate left to Instagram; the tab change opening with
     * [TAB_CHANGING_HOOK] on this and each of its [returns] right after [TAB_CHANGED_HOOK] on this,
     * with nothing jumping past the call.
     */
    private fun assertPanelHooked(what: String, context: BytecodePatchContext, panel: ProfilePanel, returns: Int) {
        val code = context.mutated(panel.touch).implementation!!.instructions.toList()
        assertEquals("$what: the camera gate is Instagram's", 0, code.count { it.names(SWIPE_ALLOWED_HOOK) })

        val change = context.mutated(panel.tabChange)
        val body = change.implementation!!.instructions.toList()
        val self = panel.tabChange.localRegisterCount()
        assertEquals("$what: tab hooks first", 1, body.count { it.names(TAB_CHANGING_HOOK) })
        assertTrue("$what: the first instruction", body[0].names(TAB_CHANGING_HOOK))
        assertEquals("$what: on this", self, (body[0] as RegisterRangeInstruction).startRegister)
        val ends = body.indices.filter { body[it].opcode == Opcode.RETURN_VOID }
        assertEquals("$what: returns", returns, ends.size)
        assertEquals("$what: tab hooks last", returns, body.count { it.names(TAB_CHANGED_HOOK) })
        val targets = change.jumpTargets()
        for (end in ends) {
            assertTrue("$what: the call before the return at $end", body[end - 1].names(TAB_CHANGED_HOOK))
            assertEquals("$what: on this before the return at $end", self, (body[end - 1] as RegisterRangeInstruction).startRegister)
            assertFalse("$what: something jumps past the call to the return at $end", end in targets)
        }
    }

    /**
     * The setup's new-tab-bar answer handed with the holder to [RIGHT_PANEL_HOOK] right after it's
     * read and back into its register before the flip, and [TAB_CHANGED_HOOK] on this right after the
     * panel setter; one of each.
     */
    private fun assertSetUpHooked(what: String, context: BytecodePatchContext, panel: ProfilePanel, setUp: PanelSetUp) {
        val code = context.mutated(setUp.method).implementation!!.instructions.toList()
        assertEquals("$what: setup hooks", 1, code.count { it.names(RIGHT_PANEL_HOOK) })
        assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[setUp.answer].opcode)
        val call = code[setUp.answer + 1]
        assertTrue("$what: the setup hook", call.names(RIGHT_PANEL_HOOK))
        assertEquals("$what: a static call", Opcode.INVOKE_STATIC, call.opcode)
        assertEquals("$what: two registers", 2, (call as FiveRegisterInstruction).registerCount)
        assertEquals("$what: the answer's register", setUp.register, call.registerC)
        assertEquals("$what: the holder", setUp.holder, call.registerD)
        val back = code[setUp.answer + 2]
        assertEquals("$what: back", Opcode.MOVE_RESULT, back.opcode)
        assertEquals("$what: into the same register", setUp.register, (back as OneRegisterInstruction).registerA)
        assertEquals("$what: then the flip", Opcode.XOR_INT_LIT8, code[setUp.answer + 3].opcode)

        assertEquals("$what: tab hooks", 1, code.count { it.names(TAB_CHANGED_HOOK) })
        val setter = setUp.setterCall + 2
        assertTrue("$what: the panel setter", code[setter].names(panel.setter.toString()))
        val after = code[setter + 1]
        assertTrue("$what: the tab hook after it", after.names(TAB_CHANGED_HOOK))
        assertEquals("$what: on this", setUp.method.localRegisterCount(), (after as RegisterRangeInstruction).startRegister)
        assertEquals("$what: alone", 1, after.registerCount)
    }

    /**
     * [CLOSES_PROFILE_HOOK] on this and the event, from the touch dispatch's range of parameters,
     * its answer in v0, an if-eqz over a `return v0` to the instruction that stood there, and every
     * instruction of the dispatch after it as it was; [PROFILE_RESUMED_HOOK] and [PROFILE_PAUSED_HOOK]
     * first in the profile's resume and pause, on this.
     */
    private fun assertCloseHooked(what: String, context: BytecodePatchContext, close: ProfileClose) {
        val before = close.touch.implementation!!.instructions.toList()
        val code = context.mutated(close.touch).implementation!!.instructions.toList()
        val at = code.indexOfFirst { it.names(CLOSES_PROFILE_HOOK) }
        assertTrue("$what: no $CLOSES_PROFILE_HOOK", at >= 0)
        assertEquals("$what: asked once", 1, code.count { it.names(CLOSES_PROFILE_HOOK) })
        val call = code[at] as RegisterRangeInstruction
        assertEquals("$what: hands this and the event", close.touch.localRegisterCount() to 2, call.startRegister to call.registerCount)
        assertEquals("$what: answer", Opcode.MOVE_RESULT to 0, code[at + 1].opcode to (code[at + 1] as OneRegisterInstruction).registerA)
        assertEquals("$what: branch", Opcode.IF_EQZ to 0, code[at + 2].opcode to (code[at + 2] as OneRegisterInstruction).registerA)
        assertEquals("$what: over the return", 3, (code[at + 2] as OffsetInstruction).codeOffset)
        assertEquals("$what: return", Opcode.RETURN to 0, code[at + 3].opcode to (code[at + 3] as OneRegisterInstruction).registerA)
        assertEquals("$what: rest as it was", before.drop(at).map { it.opcode }, code.drop(at + 4).map { it.opcode })
        assertEquals("$what: before it as it was", before.take(at).map { it.opcode }, code.take(at).map { it.opcode })
        for ((method, hook) in listOf(close.resume to PROFILE_RESUMED_HOOK, close.pause to PROFILE_PAUSED_HOOK)) {
            val lifecycle = context.mutated(method).implementation!!.instructions.toList()
            val first = lifecycle.first() as RegisterRangeInstruction
            assertTrue("$what: ${method.name} starts with $hook", lifecycle.first().names(hook))
            assertEquals("$what: ${method.name} hands this", method.localRegisterCount() to 1, first.startRegister to first.registerCount)
            assertEquals("$what: ${method.name} as it was", method.implementation!!.instructions.map { it.opcode }, lifecycle.drop(1).map { it.opcode })
        }
    }

    private fun BytecodePatchContext.mutated(method: Method) = mutableClassDefBy(method.definingClass).methods.single {
        it.name == method.name && it.parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString)
    }

    private fun Instruction.called() = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.names(reference: String) = (this as? ReferenceInstruction)?.reference?.toString() == reference

    /** The gate read, the hook taking its answer as a range of one, the answer back in the same register and the branch still on it; one hook in all. */
    private fun assertHooked(what: String, method: Method, gate: SwipeGate) {
        val code = method.implementation!!.instructions.toList()
        assertEquals("$what: hooks", 1, code.count { (it as? ReferenceInstruction)?.reference?.toString() == SWIPE_ALLOWED_HOOK })
        assertEquals("$what: the gate's answer", Opcode.MOVE_RESULT, code[gate.moveResult].opcode)
        assertEquals("$what: the answer's register", gate.register, (code[gate.moveResult] as OneRegisterInstruction).registerA)
        val read = (code[gate.moveResult - 1] as ReferenceInstruction).reference as MethodReference
        assertEquals("$what: read from the session gate", listOf(SESSION), read.parameterTypes.map(CharSequence::toString))
        assertEquals("$what: returning a boolean", "Z", read.returnType)
        val call = code[gate.moveResult + 1]
        assertEquals("$what: the call", Opcode.INVOKE_STATIC_RANGE, call.opcode)
        assertEquals("$what: the hook", SWIPE_ALLOWED_HOOK, (call as ReferenceInstruction).reference.toString())
        assertEquals("$what: the call's register", gate.register, (call as RegisterRangeInstruction).startRegister)
        assertEquals("$what: one register", 1, call.registerCount)
        val back = code[gate.moveResult + 2]
        assertEquals("$what: the answer", Opcode.MOVE_RESULT, back.opcode)
        assertEquals("$what: into the same register", gate.register, (back as OneRegisterInstruction).registerA)
        val branch = code[gate.moveResult + 3]
        assertEquals("$what: the branch", Opcode.IF_NEZ, branch.opcode)
        assertEquals("$what: still on the same register", gate.register, (branch as OneRegisterInstruction).registerA)
    }

    /** The patch refuses, for the reason given. */
    private fun refuses(reason: String, search: () -> Unit) {
        val refusal = assertThrows(PatchException::class.java) { search() }
        assertTrue("refused for another reason: ${refusal.message}", refusal.message.orEmpty().contains(reason))
    }

    private companion object {
        const val CHECK = "Lfixture/SwipeCheck;"
        const val SESSION = "Lcom/instagram/common/session/UserSession;"
        const val PANEL_TYPE = "Lfixture/Panel;"
        const val TAB = "Lfixture/Tab;"
        const val HOST = "Lfixture/Host;"
        const val CONTROLLER = "Lfixture/Controller;"
        const val PANEL_GATE = "Lfixture/PanelGate;->A08($SESSION)Z"
        const val SHARED_GATE = "Lfixture/Homecoming;->A03($SESSION)Z"
        const val NEW_TAB_BAR = "Lfixture/Nav;->A05($SESSION)Z"
        const val TOGGLE = "$SWIPE_CONTAINER->A05(ZF)V"
        const val FLOAT_FIRST_TOGGLE = "$SWIPE_CONTAINER->A04(FZ)V"
        const val WALK_TYPE = "Lfixture/Walk;"
        const val WALK_REF = "$WALK_TYPE->A00(Landroid/view/View;IIIZZ)Z"
        val WALK_SHAPE = listOf("Landroid/view/View;", "I", "I", "I", "Z", "Z")
        const val MOTION = "Landroid/view/MotionEvent;"
        const val ACTIVITY_SUPER = "Lcom/instagram/base/activity/BaseFragmentActivity;"
        const val FRAGMENT_SUPER = "Landroidx/fragment/app/Fragment;"

        /** A method whose body is [smali], assembled the way the patches assemble what they add. */
        fun assembled(owner: String, name: String, parameters: List<String>, returns: String, flags: Int, registers: Int, smali: String): ImmutableMethod =
            ImmutableMethod.of(
                ImmutableMethod(
                    owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                    ImmutableMethodImplementation(registers, emptyList(), null, null),
                ).toMutable().apply { addInstructions(0, smali) },
            )

        fun field(owner: String, name: String, type: String, flags: Int = AccessFlags.PUBLIC.value) =
            ImmutableField(owner, name, type, flags, null, null, null)

        /**
         * Shaped like 452's: the container's panel switch saying [CENTER_PANEL] and reading the
         * panel's position, its touch check handing the switch the panel gate's answer for the
         * panel at -1.0 while it's on, and the tab host's tab change asking the same gate when it
         * reaches the Reels tab and fetching the container after, its two returns both jumped to.
         * [gates] repeats the touch check's gate, [secondCaller] gives the host another method
         * asking the gate and [publicFlag] false hides the panel's on flag. Before the panel, the
         * touch check reads the container's pager flag and hands it last, through a move, to its
         * walk of the views under the finger, then turns the tabs' pager input on [inputCalls]
         * times after the panel switch; [pagerSetter] false drops the flag's setter and
         * [walkHanded] false hands the walk a constant instead. [afterMove] goes right after the
         * move.
         *
         * The container's static panel setter keeps its holder's left, middle and right panels in
         * A0F, A0D and A0E, and the switch reads A0E too unless [toggleReadsRight] is false. The
         * host's setup asks the new-tab-bar gate, flips the answer unless [flip] is false and, on
         * no, jumps ahead to read the holder's view, check it for null and build the right panel on
         * it (on a constant instead when [builtOnView] is false), then hands the panels to the
         * setter [setterCalls] times. With [tabQuestion] the tab change asks the host whether its
         * tab is Reels (A0U, 454's shape) instead of asking its tab, and the host's getter A08 reads
         * the same tab stack first; A09 stays as a getter that doesn't. [floatFirst] gives the
         * switch 458's shape, A04(FZ)V, handed the position and then the gate's answer, unless
         * [answerHandedFirst] hands the answer in the float's place. [outlinedOnCheck] has the touch
         * check ask a static of the container (A03) for the panel's on flag, as 459's armeabi-v7a and
         * x86 builds do, the static reading [outlinedFlags] boolean fields. [sharedGate] puts 460's
         * shared static in the gate's place and has the tab change work the panel switch itself and
         * load another tab between the Reels one and its question; [secondCallerSwitches] has the
         * second caller work the switch as well.
         */
        fun panelClasses(
            gates: Int = 1,
            secondCaller: Boolean = false,
            publicFlag: Boolean = true,
            pagerSetter: Boolean = true,
            walkHanded: Boolean = true,
            inputCalls: Int = 1,
            afterMove: String = "",
            toggleReadsRight: Boolean = true,
            flip: Boolean = true,
            builtOnView: Boolean = true,
            setterCalls: Int = 1,
            tabQuestion: Boolean = false,
            floatFirst: Boolean = false,
            answerHandedFirst: Boolean = false,
            outlinedOnCheck: Boolean = false,
            outlinedFlags: Int = 1,
            sharedGate: Boolean = false,
            secondCallerSwitches: Boolean = false,
        ): List<ClassDef> {
            val public = AccessFlags.PUBLIC.value
            val publicFinal = public or AccessFlags.FINAL.value
            val on = if (floatFirst) "p2" else "p1"
            fun askGate(owner: String, session: String) =
                if (sharedGate) "invoke-static { $session }, $SHARED_GATE" else "invoke-virtual { $owner, $session }, $PANEL_GATE"
            val handOver = """
                const/4 v4, 0x0
                const/4 v5, 0x0
                ${askGate("v4", "v5")}
                move-result v2
                invoke-virtual { p0, ${if (floatFirst && !answerHandedFirst) "v3, v2" else "v2, v3"} }, ${if (floatFirst) FLOAT_FIRST_TOGGLE else TOGGLE}
            """
            val inputOn = """
                const/4 v2, 0x0
                const/4 v1, 0x1
                invoke-virtual { v2, v1 }, $VIEW_PAGER->setUserInputEnabled(Z)V
            """
            val onCheck = if (outlinedOnCheck) {
                "invoke-static { p0 }, $SWIPE_CONTAINER->A03($SWIPE_CONTAINER)I\nmove-result v1\nif-eqz v1, :done"
            } else {
                "iget-object v1, p0, $SWIPE_CONTAINER->A0F:$PANEL_TYPE\nif-eqz v1, :done\niget-boolean v1, v1, $PANEL_TYPE->A00:Z\nif-eqz v1, :done"
            }
            val onAsked = if (!outlinedOnCheck) null else assembled(
                SWIPE_CONTAINER, "A03", listOf(SWIPE_CONTAINER), "I", public or AccessFlags.STATIC.value, 2,
                """
                    ${if (outlinedFlags > 1) "iget-boolean v0, p0, $SWIPE_CONTAINER->A0R:Z" else ""}
                    iget-object v0, p0, $SWIPE_CONTAINER->A0F:$PANEL_TYPE
                    if-eqz v0, :off
                    iget-boolean v0, v0, $PANEL_TYPE->A00:Z
                    return v0
                    :off
                    const/4 v0, 0x0
                    return v0
                """,
            )
            val container = ImmutableClassDef(
                SWIPE_CONTAINER, public, "Landroid/view/ViewGroup;", null, null, null,
                listOf(
                    field(SWIPE_CONTAINER, "A0D", PANEL_TYPE),
                    field(SWIPE_CONTAINER, "A0E", PANEL_TYPE),
                    field(SWIPE_CONTAINER, "A0F", PANEL_TYPE),
                    field(SWIPE_CONTAINER, "A0R", "Z"),
                ),
                listOfNotNull(
                    assembled(
                        SWIPE_CONTAINER, if (floatFirst) "A04" else "A05", if (floatFirst) listOf("F", "Z") else listOf("Z", "F"), "V", public, 5,
                        """
                            const-string v1, "$CENTER_PANEL"
                            ${if (toggleReadsRight) "iget-object v0, p0, $SWIPE_CONTAINER->A0E:$PANEL_TYPE" else ""}
                            iget-object v0, p0, $SWIPE_CONTAINER->A0F:$PANEL_TYPE
                            iget v1, v0, $PANEL_TYPE->A01:F
                            iput-boolean $on, v0, $PANEL_TYPE->A00:Z
                            return-void
                        """,
                    ),
                    assembled(
                        SWIPE_CONTAINER, "A02", listOf(CONTROLLER, SWIPE_CONTAINER, PANEL_TYPE, PANEL_TYPE, PANEL_TYPE, "D", "D"), "V",
                        public or AccessFlags.STATIC.value, 9,
                        """
                            iput-object p3, p1, $SWIPE_CONTAINER->A0D:$PANEL_TYPE
                            iput-object p2, p1, $SWIPE_CONTAINER->A0F:$PANEL_TYPE
                            iput-object p4, p1, $SWIPE_CONTAINER->A0E:$PANEL_TYPE
                            return-void
                        """,
                    ),
                    if (pagerSetter) {
                        assembled(
                            SWIPE_CONTAINER, PAGER_CHECK_SETTER, listOf("Z"), "V", public, 2,
                            """
                                iput-boolean p1, p0, $SWIPE_CONTAINER->A0R:Z
                                return-void
                            """,
                        )
                    } else {
                        null
                    },
                    assembled(
                        SWIPE_CONTAINER, "onInterceptTouchEvent", listOf("Landroid/view/MotionEvent;"), "Z", public, 12,
                        """
                            iget-boolean v0, p0, $SWIPE_CONTAINER->A0R:Z
                            const/4 v3, 0x1
                            const/4 v4, 0x0
                            const/4 v5, 0x0
                            const/4 v6, 0x0
                            ${if (walkHanded) "move v7, v0" else "const/4 v7, 0x0"}
                            $afterMove
                            move-object v2, p0
                            invoke-static/range { v2 .. v7 }, $WALK_REF
                            move-result v0
                            if-nez v0, :done
                            sget-object v0, $TAB->A08:$TAB
                            $onCheck
                            const/high16 v3, -0x40800000
                        """ + handOver.repeat(gates) + inputOn.repeat(inputCalls) + """
                            :done
                            const/4 v0, 0x0
                            return v0
                        """,
                    ),
                    onAsked,
                ),
            )
            val walk = ImmutableClassDef(
                WALK_TYPE, public, "Ljava/lang/Object;", null, null, null, emptyList(),
                listOf(
                    assembled(
                        WALK_TYPE, "A00", WALK_SHAPE, "Z", public or AccessFlags.STATIC.value, 8,
                        """
                            instance-of v0, p0, $VIEW_PAGER
                            if-eqz v0, :plain
                            move-object v1, p0
                            check-cast v1, $VIEW_PAGER
                            iget-boolean v0, v1, $VIEW_PAGER->A09:Z
                            :plain
                            invoke-static/range { p0 .. p5 }, $WALK_REF
                            move-result v0
                            return v0
                        """,
                    ),
                ),
            )
            val pager = ImmutableClassDef(
                VIEW_PAGER, public, "Landroid/view/ViewGroup;", null, null, null,
                listOf(field(VIEW_PAGER, "A09", "Z")),
                listOf(
                    assembled(
                        VIEW_PAGER, "setUserInputEnabled", listOf("Z"), "V", public, 2,
                        """
                            iput-boolean p1, p0, $VIEW_PAGER->A09:Z
                            return-void
                        """,
                    ),
                ),
            )
            val panel = ImmutableClassDef(
                PANEL_TYPE, publicFinal, "Ljava/lang/Object;", null, null, null,
                listOf(
                    field(PANEL_TYPE, "A00", "Z", if (publicFlag) public else 0),
                    field(PANEL_TYPE, "A01", "F", publicFinal),
                    field(PANEL_TYPE, "A02", "Landroid/view/View;"),
                ),
                emptyList(),
            )
            val tab = ImmutableClassDef(
                TAB, publicFinal, "Ljava/lang/Enum;", null, null, null,
                listOf(field(TAB, "A08", TAB, publicFinal or AccessFlags.STATIC.value)),
                emptyList(),
            )
            val controller = ImmutableClassDef(
                CONTROLLER, publicFinal, "Ljava/lang/Object;", null, null, null,
                listOf(field(CONTROLLER, "A0A", "Landroid/view/View;"), field(CONTROLLER, "A0E", SWIPE_CONTAINER)),
                listOf(
                    assembled(
                        CONTROLLER, "A05", listOf(CONTROLLER), SWIPE_CONTAINER, public or AccessFlags.STATIC.value, 1,
                        """
                            iget-object v0, p0, $CONTROLLER->A0E:$SWIPE_CONTAINER
                            return-object v0
                        """,
                    ),
                ),
            )
            val stack = "$HOST->A02:Ljava/util/Stack;"
            val host = ImmutableClassDef(
                HOST, publicFinal, "Ljava/lang/Object;", null, null, null,
                listOf(field(HOST, "A03", CONTROLLER), field(HOST, "A02", "Ljava/util/Stack;")),
                listOfNotNull(
                    assembled(
                        HOST, "A09", emptyList(), TAB, publicFinal, 2,
                        """
                            sget-object v0, $TAB->A08:$TAB
                            return-object v0
                        """,
                    ),
                    if (tabQuestion) {
                        assembled(
                            HOST, "A08", emptyList(), TAB, publicFinal, 2,
                            """
                                iget-object v0, p0, $stack
                                invoke-virtual { v0 }, Ljava/util/Stack;->peek()Ljava/lang/Object;
                                move-result-object v0
                                check-cast v0, $TAB
                                return-object v0
                            """,
                        )
                    } else {
                        null
                    },
                    if (tabQuestion) {
                        assembled(
                            HOST, "A0U", listOf(TAB), "Z", publicFinal, 2,
                            """
                                iget-object v0, p0, $stack
                                invoke-virtual { v0 }, Ljava/util/Stack;->peek()Ljava/lang/Object;
                                move-result-object v0
                                if-ne v0, p1, :no
                                const/4 v0, 0x1
                                return v0
                                :no
                                const/4 v0, 0x0
                                return v0
                            """,
                        )
                    } else {
                        null
                    },
                    assembled(
                        HOST, "A0O", listOf(TAB, TAB, "Ljava/lang/Integer;"), "V", publicFinal, 8,
                        """
                            if-eq p1, p2, :same
                            sget-object v0, $TAB->A08:$TAB
                            ${if (sharedGate) "sget-object v3, $TAB->A0E:$TAB" else ""}
                        """ + (
                            if (tabQuestion) {
                                "invoke-virtual { p0, v0 }, $HOST->A0U($TAB)Z\nmove-result v1\nif-eqz v1, :done\n"
                            } else {
                                "invoke-virtual { p0 }, $HOST->A09()$TAB\nmove-result-object v1\nif-ne v1, v0, :done\n"
                            }
                            ) + """
                            const/4 v2, 0x0
                            const/4 v3, 0x0
                            ${askGate("v2", "v3")}
                            move-result v2
                            iget-object v3, p0, $HOST->A03:$CONTROLLER
                            invoke-static { v3 }, $CONTROLLER->A05($CONTROLLER)$SWIPE_CONTAINER
                            move-result-object v3
                            ${if (sharedGate) "const/4 v1, 0x0\ninvoke-virtual { v3, v1, v2 }, $FLOAT_FIRST_TOGGLE" else ""}
                            :done
                            return-void
                            :same
                            return-void
                        """,
                    ),
                    assembled(
                        HOST, "A0I", listOf("Landroid/os/Bundle;"), "V", publicFinal, 16,
                        """
                            iget-object v13, p0, $HOST->A03:$CONTROLLER
                            const/4 v3, 0x0
                            const/4 v8, 0x0
                            invoke-static { v3 }, $NEW_TAB_BAR
                            move-result v0
                            ${if (flip) "xor-int/lit8 v0, v0, 0x1" else "nop"}
                            if-nez v0, :right
                            goto :set
                            :right
                            iget-object v1, v13, $CONTROLLER->A0A:Landroid/view/View;
                            if-eqz v1, :fail
                            const/high16 v0, 0x3f800000
                            new-instance v8, $PANEL_TYPE
                            ${if (builtOnView) "" else "const/4 v1, 0x0"}
                            invoke-direct { v8, v1, v0 }, $PANEL_TYPE-><init>(Landroid/view/View;F)V
                            :set
                            move-object v4, v13
                            const/4 v5, 0x0
                            const/4 v6, 0x0
                            const/4 v7, 0x0
                            const-wide/16 v9, 0x0
                            const-wide/16 v11, 0x0
                        """ + "invoke-static/range { v4 .. v12 }, $SWIPE_CONTAINER->A02($CONTROLLER$SWIPE_CONTAINER$PANEL_TYPE$PANEL_TYPE${PANEL_TYPE}DD)V\n".repeat(setterCalls) + """
                            return-void
                            :fail
                            return-void
                        """,
                    ),
                    if (secondCaller) {
                        assembled(
                            HOST, "A0P", emptyList(), "V", publicFinal, 3,
                            """
                                const/4 v0, 0x0
                                const/4 v1, 0x0
                                ${askGate("v0", "v1")}
                                move-result v0
                                ${if (secondCallerSwitches) "invoke-virtual { v1, v1, v0 }, $FLOAT_FIRST_TOGGLE" else ""}
                                return-void
                            """,
                        )
                    } else {
                        null
                    },
                ),
            )
            return listOf(container, panel, tab, controller, host, walk, pager)
        }

        /**
         * Shaped like 452's: the base screen's own touch dispatch, Tap to play's call first when
         * [tapClock], with [locals] locals, handing the event to its super's and answering what
         * that answers, or jumping back to its start on no when [loopsBack]; and the profile's
         * onResume and onPause, each calling its super's with this beyond v15. [activity],
         * [touch], [profile] and [resume] false leave each out.
         */
        fun closeClasses(
            activity: Boolean = true,
            touch: Boolean = true,
            tapClock: Boolean = false,
            locals: Int = 7,
            loopsBack: Boolean = false,
            profile: Boolean = true,
            resume: Boolean = true,
        ): List<ClassDef> {
            val public = AccessFlags.PUBLIC.value
            val classes = mutableListOf<ClassDef>()
            if (activity) {
                val dispatch = assembled(
                    FRAGMENT_ACTIVITY, "dispatchTouchEvent", listOf(MOTION), "Z", public, locals + 2,
                    """
                        ${if (tapClock) "invoke-static/range { p0 .. p1 }, $TAP_CLOCK" else ""}
                        :start
                        invoke-super { p0, p1 }, $ACTIVITY_SUPER->dispatchTouchEvent($MOTION)Z
                        move-result p1
                        ${if (loopsBack) "if-eqz p1, :start" else ""}
                        return p1
                    """,
                )
                classes += ImmutableClassDef(
                    FRAGMENT_ACTIVITY, public, ACTIVITY_SUPER, null, null, null, null, if (touch) listOf(dispatch) else emptyList(),
                )
            }
            if (profile) {
                fun lifecycle(name: String) = assembled(
                    PROFILE_FRAGMENT, name, emptyList(), "V", public, 26,
                    """
                        invoke-super/range { p0 .. p0 }, $FRAGMENT_SUPER->$name()V
                        return-void
                    """,
                )
                val methods = listOfNotNull(if (resume) lifecycle("onResume") else null, lifecycle("onPause"))
                classes += ImmutableClassDef(PROFILE_FRAGMENT, public, FRAGMENT_SUPER, null, null, null, null, methods)
            }
            return classes
        }

        /**
         * Shaped like 456's check: the megaphone name loaded first, then [gates] calls taking the session and
         * answering a boolean, each followed by a move-result into v[register], an if-nez on the last
         * answer over a `return false` to a `return true`. [jumpIn] adds a branch that lands on the if-nez.
         */
        fun check(
            type: String = CHECK,
            loadsName: Boolean = true,
            gates: Int = 1,
            register: Int = 0,
            branch: Opcode = Opcode.IF_NEZ,
            static: Boolean = false,
            jumpIn: Boolean = false,
        ): ClassDef {
            val code = MutableMethodImplementation(24)
            if (loadsName) {
                code.addInstruction(BuilderInstruction21c(Opcode.CONST_STRING, 3, ImmutableStringReference(REELS_MEGAPHONE)))
            }
            val jumpAt = code.instructions.size
            if (jumpIn) code.addInstruction(BuilderInstruction10x(Opcode.NOP))
            val gate = ImmutableMethodReference("Lfixture/Gate;", "A0U", listOf(SESSION), "Z")
            repeat(gates) {
                code.addInstruction(BuilderInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 1, 2, 0, 0, 0, gate))
                code.addInstruction(BuilderInstruction11x(Opcode.MOVE_RESULT, register))
            }
            val ifAt = code.instructions.size
            code.addInstruction(BuilderInstruction10x(Opcode.NOP))
            code.addInstruction(BuilderInstruction11n(Opcode.CONST_4, 3, 0))
            code.addInstruction(BuilderInstruction11x(Opcode.RETURN, 3))
            val allowed = code.instructions.size
            code.addInstruction(BuilderInstruction11n(Opcode.CONST_4, 3, 1))
            code.addInstruction(BuilderInstruction11x(Opcode.RETURN, 3))
            code.replaceInstruction(ifAt, BuilderInstruction21t(branch, register, code.newLabelForIndex(allowed)))
            if (jumpIn) code.replaceInstruction(jumpAt, BuilderInstruction21t(Opcode.IF_EQZ, 1, code.newLabelForIndex(ifAt)))
            val flags = AccessFlags.PUBLIC.value or if (static) AccessFlags.STATIC.value else 0
            return ImmutableClassDef(
                type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, null,
                listOf(ImmutableMethod(type, "A00", emptyList(), "Z", flags, null, null, code)),
            )
        }
    }
}
