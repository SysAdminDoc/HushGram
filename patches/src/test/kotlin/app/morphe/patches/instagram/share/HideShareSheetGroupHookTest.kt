/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.share

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HideShareSheetGroupHookTest {
    /** Both hooks the patch writes are in the ShareSheet the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        for (hook in listOf(HIDE_GROUP_BUTTON, HIDE_GROUP_ACTION, HIDE_GROUP_SEND, HIDE_SEARCH_BOX, HIDE_PEOPLE)) {
            val declared = ExtensionDex.classDef(hook.substringBefore("->")).methods
                .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
                .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    /** The build returns before inflating its stub on a yes, and the reveal turns the search box's action off after showing it. */
    @Test
    fun theBuildAndTheRevealAreGuarded() {
        val context = PatchContexts.of(sheetClasses())

        val sites = context.findShareSheet()
        assertEquals("A0N", sites.build.name)
        assertEquals(listOf("A0D"), sites.reveals.map { it.method.name })
        assertNull("a build of its own", sites.inline)
        context.guardGroupAction(sites.reveals)
        context.guardGroupButton(sites)

        val methods = context.mutableClassDefBy(SHARE_SHEET).methods
        assertBuildGuarded("stand-in", methods.single { it.name == sites.build.name })
        assertRevealGuarded("stand-in", methods.single { it.name == "A0D" }, 1)
    }

    /**
     * 458 builds the button inside onViewCreated and keeps it in a keeper of its own: the guard goes
     * in front of the stub's inflate, and a yes jumps to where the method carries on with no button,
     * so the reveal after it still runs and is guarded too.
     */
    @Test
    fun aBuildInsideAMethodIsGuardedInFrontOfItsInflate() {
        val context = PatchContexts.of(inlineClasses())

        val sites = context.findShareSheet()
        assertEquals("onViewCreated", sites.build.name)
        val inline = sites.inline!!
        assertEquals("the inflate", 3, inline.at)
        assertEquals("the keeper's register", 4, inline.keeper)
        assertEquals("the keeper's search box", KEEPER_BOX.toString(), inline.box)
        assertEquals("two locals nothing reads on", listOf(0, 1), inline.free)
        assertEquals(listOf("onViewCreated"), sites.reveals.map { it.method.name })
        context.guardGroupAction(sites.reveals)
        context.guardGroupButton(sites)

        val method = context.mutableClassDefBy(SHARE_SHEET).methods.single { it.name == "onViewCreated" }
        assertInlineBuildGuarded("stand-in", method, inline)
        assertRevealGuarded("stand-in", method, 1)
    }

    /** A keeper holding two search boxes doesn't say which one the button sits beside. */
    @Test
    fun aKeeperWithTwoSearchBoxesFailsThePatch() {
        val context = PatchContexts.of(inlineClasses(keeperBoxes = 2))
        val refused = assertThrows(PatchException::class.java) { context.findShareSheet() }
        assertTrue(refused.message, refused.message!!.contains("in 0 places"))
    }

    /** Two stubs kept beside a search box: which is New group isn't told. */
    @Test
    fun aSecondInlineBuildFailsThePatch() {
        val context = PatchContexts.of(inlineClasses(secondBuild = true))
        val refused = assertThrows(PatchException::class.java) { context.findShareSheet() }
        assertTrue(refused.message, refused.message!!.contains("in 2 places"))
    }

    /** Without the null test after the keep there's no telling where the method carries on with no button. */
    @Test
    fun anInlineBuildNeverTestedFailsThePatch() {
        val context = PatchContexts.of(inlineClasses(testsBuilt = false))
        val refused = assertThrows(PatchException::class.java) { context.findShareSheet() }
        assertTrue(refused.message, refused.message!!.contains("doesn't test the button it builds"))
    }

    /** A jump landing on the inflate would go around a guard put in front of it. */
    @Test
    fun anInlineBuildJumpedIntoFailsThePatch() {
        val context = PatchContexts.of(inlineClasses(jumpsIn = true))
        val refused = assertThrows(PatchException::class.java) { context.findShareSheet() }
        assertTrue(refused.message, refused.message!!.contains("is jumped into"))
    }

    /** A yes jumps past the build, so a reveal standing before it would be one the jump never reaches. */
    @Test
    fun aRevealAheadOfTheInlineBuildFailsThePatch() {
        val context = PatchContexts.of(inlineClasses(revealFirst = true))
        val refused = assertThrows(PatchException::class.java) { context.findShareSheet() }
        assertTrue(refused.message, refused.message!!.contains("before it builds the button"))
    }

    /** With no reveal testing the keeper's button, the search box's action could still come back. */
    @Test
    fun anInlineBuildWithNoRevealFailsThePatch() {
        val context = PatchContexts.of(inlineClasses(reveals = false))
        val refused = assertThrows(PatchException::class.java) { context.findShareSheet() }
        assertTrue(refused.message, refused.message!!.contains("found none"))
    }

    /**
     * 451's 385713073 copies the reveal into onActivityResult and onViewCreated instead of keeping a
     * method of its own: each copy is guarded after its own call.
     */
    @Test
    fun aRevealCopiedIntoTwoMethodsIsGuardedInBoth() {
        val context = PatchContexts.of(sheetClasses(inlined = true))

        val sites = context.findShareSheet()
        assertEquals(listOf("onActivityResult", "onViewCreated"), sites.reveals.map { it.method.name }.sorted())
        context.guardGroupAction(sites.reveals)

        val methods = context.mutableClassDefBy(SHARE_SHEET).methods
        assertRevealGuarded("onActivityResult", methods.single { it.name == "onActivityResult" }, 1)
        assertRevealGuarded("onViewCreated", methods.single { it.name == "onViewCreated" }, 1)
    }

    /** A box shown its action without the button being tested first isn't the reveal. */
    @Test
    fun aRevealThatNeverTestsTheButtonFailsThePatch() {
        val context = PatchContexts.of(sheetClasses(testsButton = false))
        assertThrows(PatchException::class.java) { context.findShareSheet() }
    }

    @Test
    fun aSecondMethodKeepingTheButtonFailsThePatch() {
        val context = PatchContexts.of(sheetClasses(secondBuild = true))
        assertThrows(PatchException::class.java) { context.findShareSheet() }
    }

    /** A build that no longer inflates a stub it takes is an update the patch hasn't seen. */
    @Test
    fun aBuildInflatingNoStubFailsThePatch() {
        val context = PatchContexts.of(sheetClasses(inflates = false))
        assertThrows(PatchException::class.java) { context.findShareSheet() }
    }

    /** With no reveal showing the search box's action, the button could still come back that way. */
    @Test
    fun noRevealFailsThePatch() {
        val context = PatchContexts.of(sheetClasses(reveals = false))
        assertThrows(PatchException::class.java) { context.findShareSheet() }
    }

    @Test
    fun aSearchBoxWithoutItsSettersFailsThePatch() {
        val context = PatchContexts.of(sheetClasses(setters = listOf(ACTION_VISIBLE)))
        assertThrows(PatchException::class.java) { context.findShareSheet() }
    }

    @Test
    fun aSheetWithoutTheSearchBoxFieldFailsThePatch() {
        val context = PatchContexts.of(sheetClasses(searchBoxField = false))
        assertThrows(PatchException::class.java) { context.findShareSheet() }
    }

    /** The build's guard needs three registers of its own for the search box, its layout and the width. */
    @Test
    fun aBuildWithTwoRegistersOfItsOwnFailsThePatch() {
        val context = PatchContexts.of(sheetClasses(buildRegisters = 6))
        assertThrows(PatchException::class.java) { context.findShareSheet() }
    }

    /** The reveal's guard needs a free register of its own besides the search box's, for its answer and its false. */
    @Test
    fun aRevealWithOneRegisterOfItsOwnFailsThePatch() {
        val context = PatchContexts.of(sheetClasses(revealRegisters = 2))
        assertThrows(PatchException::class.java) { context.findShareSheet() }
    }

    /** onViewCreated hands the search box to the extension right after it keeps the box it found (#545). */
    @Test
    fun theSearchBoxIsHandedOverRightAfterTheSheetKeepsIt() {
        val context = PatchContexts.of(sheetClasses())

        val site = context.findSearchBox()
        assertEquals("onViewCreated", site.method.name)
        assertEquals(1, site.at)
        assertEquals(1, site.box)
        assertEquals(2, site.sheet)
        context.hookSearchBox(site)

        assertSearchBoxHooked("stand-in", context.mutableClassDefBy(SHARE_SHEET).methods.single { it.name == "onViewCreated" })
    }

    /**
     * onViewCreated keeps the list of people before the search box, so right after the box's own
     * hook the extension gets the list, read from the sheet into a free local, and the box (#899).
     */
    @Test
    fun thePeopleAreHandedOverRightAfterTheSearchBox() {
        val context = PatchContexts.of(sheetClasses(peopleKept = "before"))

        val search = context.findSearchBox()
        assertEquals(2, search.at)
        val people = context.findPeople(search)
        assertEquals(0, people.list)
        context.hookPeople(people)
        context.hookSearchBox(search)

        val method = context.mutableClassDefBy(SHARE_SHEET).methods.single { it.name == "onViewCreated" }
        assertSearchBoxHooked("stand-in", method)
        assertPeopleHooked("stand-in", method)
    }

    /** A sheet with no list of people of its own is one the patch hasn't seen: the switch stays out, the rest still goes in. */
    @Test
    fun noPeopleListLeavesTheSwitchOut() {
        val context = PatchContexts.of(sheetClasses(peopleKept = "before", peopleField = false))
        val search = context.findSearchBox()
        assertThrows(PatchException::class.java) { context.findPeople(search) }
        assertNull(context.findPeopleOrWarn(search))
    }

    /** A list kept only after the box would be read before it's there, so the switch stays out. */
    @Test
    fun aPeopleListKeptAfterTheBoxLeavesTheSwitchOut() {
        val context = PatchContexts.of(sheetClasses(peopleKept = "after"))
        val search = context.findSearchBox()
        assertThrows(PatchException::class.java) { context.findPeople(search) }
        assertNull(context.findPeopleOrWarn(search))
    }

    /** Two places keeping a found box is a sheet the patch hasn't seen: the switch stays out, the group buttons still go in. */
    @Test
    fun aSearchBoxKeptTwiceLeavesTheSwitchOut() {
        val context = PatchContexts.of(sheetClasses(searchBoxWrites = 2))
        assertThrows(PatchException::class.java) { context.findSearchBox() }
        assertNull(context.findSearchBoxOrWarn())
    }

    /** A write of the field with no cast before it isn't the find, so there's nothing to hook. */
    @Test
    fun aSearchBoxNeverCastLeavesTheSwitchOut() {
        val context = PatchContexts.of(sheetClasses(castsSearchBox = false))
        assertThrows(PatchException::class.java) { context.findSearchBox() }
        assertNull(context.findSearchBoxOrWarn())
    }

    /** The show asks the extension first, and on a yes calls the hide with its session and returns. */
    @Test
    fun theGroupSendIsGuarded() {
        val context = PatchContexts.of(composerClasses())

        val send = context.findGroupSend()
        assertEquals("A02", send.show.name)
        assertEquals("A00", send.hide?.name)
        assertEquals(3, send.session)
        context.guardGroupSend(send)

        assertGroupSendGuarded("stand-in", context.mutableClassDefBy(COMPOSER).methods.single { it.name == "A02" }, send)
    }

    /** With no hide (458), a yes reads the button the show reads, through the bar's views and their cast, and sets it gone. */
    @Test
    fun aBarWithNoHidePutsAwayTheButtonItShows() {
        val context = PatchContexts.of(composerKeepingViews())

        val send = context.findGroupSend()
        assertNull(send.hide)
        val shown = send.shown!!
        assertEquals(COMPOSER_VIEWS.toString(), shown.keeper)
        assertEquals(HOLDER, shown.views)
        assertEquals(SHOWN.toString(), shown.button)
        context.guardGroupSend(send)

        assertGroupSendGuarded("stand-in", context.mutableClassDefBy(COMPOSER).methods.single { it.name == "A02" }, send)
    }

    /** A show reading two buttons leaves the guard no way to tell which one it puts up. */
    @Test
    fun aBarWithNoHideReadingTwoButtonsFailsThePatch() {
        val context = PatchContexts.of(composerKeepingViews(twoButtons = true))
        assertThrows(PatchException::class.java) { context.findGroupSend() }
    }

    @Test
    fun aBarWithNoHideNotReachingTheButtonsViewsFailsThePatch() {
        val context = PatchContexts.of(composerKeepingViews(casts = false))
        assertThrows(PatchException::class.java) { context.findGroupSend() }
    }

    @Test
    fun aSecondMethodSettingUpTheGroupSendFailsThePatch() {
        val context = PatchContexts.of(composerClasses(secondShow = true))
        assertThrows(PatchException::class.java) { context.findGroupSend() }
    }

    /** Without the hide or a way to the button from the bar, a yes would leave the button as it was rather than put it away. */
    @Test
    fun noGroupSendHideFailsThePatch() {
        val context = PatchContexts.of(composerClasses(hides = false))
        assertThrows(PatchException::class.java) { context.findGroupSend() }
    }

    @Test
    fun aShowWithoutTheSessionFailsThePatch() {
        val context = PatchContexts.of(composerClasses(showTakesSession = false))
        assertThrows(PatchException::class.java) { context.findGroupSend() }
    }

    @Test
    fun noShareSheetFailsThePatch() {
        val context = PatchContexts.of(sheetClasses().filter { it.type != SHARE_SHEET })
        assertThrows(PatchException::class.java) { context.findShareSheet() }
    }

    /**
     * In each declared build the share sheet's build and reveals, and the bar's send-as-group show,
     * are found and guarded. On 451's 385713073 they're A0L, the reveal copied into onActivityResult
     * and onViewCreated, and the bar's show. On 458's 386421780 the build and its one reveal are both
     * inside onViewCreated, the button in a keeper of its own, and the bar has lost its name.
     */
    @Test
    fun eachDeclaredBuildGuardsTheNewGroupButton() {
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

    @Test
    fun eachOtherBuildGuardsTheNewGroupButtonToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        val holders = mutableListOf<ClassDef>()
        // The sheet, the search box and the bar by name, whatever keeps a search box or a
        // send-as-group button in a field (458's keeper of the New group button, and the bar's
        // views), and whatever reads such a button or reaches into it (458's renamed bar).
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                if (classDef.type in listOf(SHARE_SHEET, SEARCH_BOX, COMPOSER) ||
                    classDef.fields.any { it.type == SEARCH_BOX || it.type == GROUP_SEND_BUTTON } ||
                    classDef.methods.any { it.touchesGroupSendButton() }
                ) {
                    holders += ImmutableClassDef.of(classDef)
                }
            }
        }
        val context = PatchContexts.of(holders)

        val sites = context.findShareSheet()
        val send = context.findGroupSend()
        val search = context.findSearchBox()
        val people = context.findPeople(search)
        context.guardGroupAction(sites.reveals)
        context.guardGroupButton(sites)
        context.guardGroupSend(send)
        context.hookPeople(people)
        context.hookSearchBox(search)

        fun method(site: SheetMethod) = context.mutableClassDefBy(site.type).methods
            .single { it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters }
        val inline = sites.inline
        if (inline == null) {
            assertBuildGuarded("${label} ${sites.build.name}", method(sites.build))
        } else {
            assertInlineBuildGuarded("${label} ${sites.build.name}", method(sites.build), inline)
        }
        assertTrue("$label: no reveal", sites.reveals.isNotEmpty())
        sites.reveals.groupBy { it.method.name to it.method.parameters }.forEach { (_, inMethod) ->
            val reveal = inMethod.first().method
            assertRevealGuarded("${label} ${reveal.name}", method(reveal), inMethod.size)
        }
        val guarded = context.mutableClassDefBy(SHARE_SHEET).methods.sumOf { m -> m.implementation!!.instructions.count { it.names(HIDE_GROUP_ACTION) } }
        assertEquals("$label: one guard per reveal and none elsewhere", sites.reveals.size, guarded)
        assertGroupSendGuarded("${label} ${send.show.name}", method(send.show), send)
        assertSearchBoxHooked("$label ${search.method.name}", method(search.method))
        val handed = context.mutableClassDefBy(SHARE_SHEET).methods.sumOf { m -> m.implementation!!.instructions.count { it.names(HIDE_SEARCH_BOX) } }
        assertEquals("$label: one search box hook and none elsewhere", 1, handed)
        assertPeopleHooked("$label ${search.method.name}", method(search.method))
        val listed = context.mutableClassDefBy(SHARE_SHEET).methods.sumOf { m -> m.implementation!!.instructions.count { it.names(HIDE_PEOPLE) } }
        assertEquals("$label: one people hook and none elsewhere", 1, listed)
    }

    /**
     * Right after the search box's hook, which follows the write keeping the box: a read of the
     * sheet's [PEOPLE_LIST] from the register that write kept the box in, into a register that is
     * neither the box nor the sheet, then one plain call handing the extension that list and the
     * box, all in registers a plain call and a field read reach.
     */
    private fun assertPeopleHooked(what: String, method: Method) {
        val code = method.implementation!!.instructions.toList()
        val hooks = code.indices.filter { code[it].names(HIDE_PEOPLE) }
        assertEquals("$what: people hooks", 1, hooks.size)
        val hook = hooks.single()
        assertTrue("$what: the search box's hook before it", code[hook - 2].names(HIDE_SEARCH_BOX))
        assertTrue("$what: the box's write before that", code[hook - 3].names("$SHARE_SHEET->$STICKY_SEARCH_BOX:$SEARCH_BOX"))
        val kept = code[hook - 3] as TwoRegisterInstruction
        val read = code[hook - 1]
        assertEquals("$what: the list's read", Opcode.IGET_OBJECT, read.opcode)
        assertTrue("$what: reads the people", read.names("$SHARE_SHEET->$PEOPLE_LIST:$PEOPLE_LIST_TYPE"))
        val list = (read as TwoRegisterInstruction).registerA
        assertEquals("$what: from the sheet", kept.registerB, read.registerB)
        assertTrue("$what: the list's register is neither the box nor the sheet", list != kept.registerA && list != kept.registerB)
        assertEquals("$what: a plain call", Opcode.INVOKE_STATIC, code[hook].opcode)
        val call = code[hook] as FiveRegisterInstruction
        assertEquals("$what: the list and the box", listOf(list, kept.registerA), listOf(call.registerC, call.registerD))
        assertEquals("$what: two registers", 2, call.registerCount)
    }

    /**
     * Right after the write keeping the found box in [STICKY_SEARCH_BOX], one range call hands the
     * extension the register that write kept, and the write still has its cast before it.
     */
    private fun assertSearchBoxHooked(what: String, method: Method) {
        val code = method.implementation!!.instructions.toList()
        val hooks = code.indices.filter { code[it].names(HIDE_SEARCH_BOX) }
        assertEquals("$what: hooks", 1, hooks.size)
        val hook = hooks.single()
        val kept = code[hook - 1]
        assertEquals("$what: the write before it", Opcode.IPUT_OBJECT, kept.opcode)
        assertTrue("$what: keeps the search box", kept.names("$SHARE_SHEET->$STICKY_SEARCH_BOX:$SEARCH_BOX"))
        assertEquals("$what: the cast before that", SEARCH_BOX, (code[hook - 2] as ReferenceInstruction).reference.toString())
        assertEquals("$what: a range call", Opcode.INVOKE_STATIC_RANGE, code[hook].opcode)
        val call = code[hook] as RegisterRangeInstruction
        assertEquals("$what: one register", 1, call.registerCount)
        assertEquals("$what: the kept box", (kept as TwoRegisterInstruction).registerA, call.startRegister)
    }

    /**
     * The method opens with the extension call and its test, then on a yes reads the search box,
     * gives it the full width and returns before the stub is inflated; one call in all.
     */
    private fun assertBuildGuarded(what: String, method: Method) {
        val code = method.implementation!!.instructions.toList()
        assertEquals("$what: hooks", 1, code.count { it.names(HIDE_GROUP_BUTTON) })
        assertEquals("$what: the call", HIDE_GROUP_BUTTON, (code[0] as ReferenceInstruction).reference.toString())
        assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[1].opcode)
        assertEquals("$what: the test", Opcode.IF_EQZ, code[2].opcode)
        assertEquals("$what: the tested register", (code[1] as OneRegisterInstruction).registerA, (code[2] as OneRegisterInstruction).registerA)
        assertEquals("$what: the search box", "$SHARE_SHEET->$STICKY_SEARCH_BOX:$SEARCH_BOX", (code[3] as ReferenceInstruction).reference.toString())
        assertEquals("$what: its params", "Landroid/view/View;->getLayoutParams()Landroid/view/ViewGroup\$LayoutParams;", (code[5] as ReferenceInstruction).reference.toString())
        assertEquals("$what: full width", Opcode.CONST_4, code[8].opcode)
        assertEquals("$what: the width", "Landroid/view/ViewGroup\$LayoutParams;->width:I", (code[9] as ReferenceInstruction).reference.toString())
        assertEquals("$what: set back", "Landroid/view/View;->setLayoutParams(Landroid/view/ViewGroup\$LayoutParams;)V", (code[10] as ReferenceInstruction).reference.toString())
        assertEquals("$what: the early return", Opcode.RETURN_VOID, code[11].opcode)
        assertEquals("$what: no inflate before it", -1, code.take(12).indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString()?.contains("inflate") == true })
    }

    /**
     * In front of the stub's inflate, where [inline] found it: the extension call and its test,
     * then on a yes the keeper's search box read into the answer's register, its layout into a
     * second one, the full width written through the first, the box read again and the layout set
     * back, and a jump to where the method's own null test of the built button goes. A no lands on
     * the guard's last instruction, with the inflate, its result and the keep right behind it.
     */
    private fun assertInlineBuildGuarded(what: String, method: Method, inline: InlineBuild) {
        val code = method.implementation!!.instructions.toList()
        val hooks = code.indices.filter { code[it].names(HIDE_GROUP_BUTTON) }
        assertEquals("$what: hooks", 1, hooks.size)
        val hook = hooks.single()
        // On 458 the search box's hook (one call) and the people hook (a read and a call) go into the same
        // onViewCreated ahead of the inflate after this guard does, and move it on by their size.
        val movedBy = code.take(hook).count { it.names(HIDE_SEARCH_BOX) } + 2 * code.take(hook).count { it.names(HIDE_PEOPLE) }
        assertEquals("$what: where the inflate was", inline.at + movedBy, hook)
        assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[hook + 1].opcode)
        val answer = (code[hook + 1] as OneRegisterInstruction).registerA
        assertEquals("$what: the test", Opcode.IF_EQZ, code[hook + 2].opcode)
        assertEquals("$what: the tested register", answer, (code[hook + 2] as OneRegisterInstruction).registerA)
        for (read in listOf(hook + 3, hook + 10)) {
            assertEquals("$what: the box's read", Opcode.IGET_OBJECT, code[read].opcode)
            assertTrue("$what: the keeper's box", code[read].names(inline.box))
            assertEquals("$what: off the keeper", listOf(answer, inline.keeper), (code[read] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) })
        }
        assertTrue("$what: its params", code[hook + 5].names("Landroid/view/View;->getLayoutParams()Landroid/view/ViewGroup\$LayoutParams;"))
        assertEquals("$what: the params' register", Opcode.MOVE_RESULT_OBJECT, code[hook + 6].opcode)
        val layout = (code[hook + 6] as OneRegisterInstruction).registerA
        assertEquals("$what: the borrowed locals", inline.free, listOf(answer, layout))
        assertTrue("$what: three registers apart", setOf(answer, layout, inline.keeper).size == 3)
        assertEquals("$what: full width", Opcode.CONST_4, code[hook + 8].opcode)
        assertEquals("$what: full width", -1, (code[hook + 8] as NarrowLiteralInstruction).narrowLiteral)
        assertTrue("$what: the width", code[hook + 9].names("Landroid/view/ViewGroup\$LayoutParams;->width:I"))
        assertEquals("$what: the width's registers", listOf(answer, layout), (code[hook + 9] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) })
        assertTrue("$what: set back", code[hook + 11].names("Landroid/view/View;->setLayoutParams(Landroid/view/ViewGroup\$LayoutParams;)V"))
        assertEquals("$what: the box and its params", listOf(answer, layout), (code[hook + 11] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) })
        assertTrue("$what: the jump away", code[hook + 12].opcode in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32))
        assertEquals("$what: the guard's end", Opcode.NOP, code[hook + 13].opcode)
        val inflate = hook + 14
        assertTrue("$what: the inflate behind the guard", code[inflate].names("$VIEW_STUB->inflate()$VIEW"))
        assertEquals("$what: its result", Opcode.MOVE_RESULT_OBJECT, code[inflate + 1].opcode)
        assertEquals("$what: the keep", Opcode.IPUT_OBJECT, code[inflate + 2].opcode)
        assertEquals("$what: into the keeper", inline.keeper, (code[inflate + 2] as TwoRegisterInstruction).registerB)
        assertEquals("$what: a no goes on to build", hook + 13, (code[hook + 2] as BuilderOffsetInstruction).target.location.index)
        val none = (code[inflate + 3] as BuilderOffsetInstruction).target.location.index
        assertTrue("$what: no button is past the build", none > inflate + 3)
        for (jump in listOf(hook + 4, hook + 7, hook + 12)) {
            assertEquals("$what: a yes goes where no button does", none, (code[jump] as BuilderOffsetInstruction).target.location.index)
        }
    }

    /**
     * Right after each of the method's [sites] calls showing the search box's action: the extension
     * call and its test, then on a yes false into the answer's register, and the same box's action
     * hidden and turned off with it; one guard per site. A no jumps to the instruction right after
     * the guard in this method, not to its place in the compiled snippet, which the dex would read
     * as an offset from the method's start.
     */
    private fun assertRevealGuarded(what: String, method: Method, sites: Int) {
        val code = method.implementation!!.instructions.toList()
        val hooks = code.indices.filter { code[it].names(HIDE_GROUP_ACTION) }
        assertEquals("$what: hooks", sites, hooks.size)
        for (hook in hooks) {
            val shown = code[hook - 1]
            assertTrue("$what: the guard follows the box's show", shown.names("$SEARCH_BOX->$ACTION_VISIBLE(Z)V"))
            val box = (shown as FiveRegisterInstruction).registerC
            val answer = (code[hook + 1] as OneRegisterInstruction).registerA
            assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[hook + 1].opcode)
            assertTrue("$what: the answer isn't the box", answer != box)
            assertEquals("$what: the test", Opcode.IF_EQZ, code[hook + 2].opcode)
            assertEquals("$what: the tested register", answer, (code[hook + 2] as OneRegisterInstruction).registerA)
            assertEquals("$what: false", Opcode.CONST_4, code[hook + 3].opcode)
            for ((offset, setter) in listOf(4 to ACTION_VISIBLE, 5 to ACTION_ENABLED)) {
                val call = code[hook + offset]
                assertTrue("$what: $setter", call.names("$SEARCH_BOX->$setter(Z)V"))
                assertEquals("$what: $setter's box and false", listOf(box, answer), (call as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) })
            }
            val skip = (code[hook + 2] as BuilderOffsetInstruction).target.location
            assertEquals("$what: a no skips to the guard's end", hook + 6, skip.index)
            assertTrue("$what: the guard's end is its nop", skip.instruction === code[hook + 6] && code[hook + 6].opcode == Opcode.NOP)
        }
    }

    /**
     * The method opens with the extension call and its test, then on a yes calls the hide with this
     * and the session, or with no hide reads the shown button through the bar's views and sets it
     * gone, and returns; one call in all, and a no skips past the return.
     */
    private fun assertGroupSendGuarded(what: String, method: Method, send: GroupSendSites) {
        val code = method.implementation!!.instructions.toList()
        assertEquals("$what: hooks", 1, code.count { it.names(HIDE_GROUP_SEND) })
        assertEquals("$what: the call", HIDE_GROUP_SEND, (code[0] as ReferenceInstruction).reference.toString())
        assertEquals("$what: the answer", Opcode.MOVE_RESULT, code[1].opcode)
        assertEquals("$what: the test", Opcode.IF_EQZ, code[2].opcode)
        assertEquals("$what: this", Opcode.MOVE_OBJECT_FROM16, code[3].opcode)
        val hide = send.hide
        val back = if (hide != null) {
            assertEquals("$what: the session", Opcode.MOVE_OBJECT_FROM16, code[4].opcode)
            assertEquals("$what: the hide", "${hide.type}->${hide.name}($USER_SESSION)V", (code[5] as ReferenceInstruction).reference.toString())
            6
        } else {
            val shown = send.shown!!
            assertEquals("$what: the views", shown.keeper, (code[4] as ReferenceInstruction).reference.toString())
            assertEquals("$what: their cast", shown.views, (code[5] as ReferenceInstruction).reference.toString())
            assertEquals("$what: the button", shown.button, (code[6] as ReferenceInstruction).reference.toString())
            assertEquals("$what: gone", 8, (code[7] as NarrowLiteralInstruction).narrowLiteral)
            assertEquals("$what: set", "Landroid/view/View;->setVisibility(I)V", (code[8] as ReferenceInstruction).reference.toString())
            assertEquals("$what: on the button", (code[6] as TwoRegisterInstruction).registerA, (code[8] as FiveRegisterInstruction).registerC)
            9
        }
        assertEquals("$what: the early return", Opcode.RETURN_VOID, code[back].opcode)
        assertTrue("$what: a no skips the return", (code[2] as BuilderOffsetInstruction).target.location.index == back + 1)
    }

    private fun Instruction.names(reference: String) = (this as? ReferenceInstruction)?.reference?.toString() == reference

    /** Whether the method reads a send-as-group button or calls or reads one of its own members. */
    private fun Method.touchesGroupSendButton() = implementation?.instructions?.any {
        when (val reference = (it as? ReferenceInstruction)?.reference) {
            is FieldReference -> reference.type == GROUP_SEND_BUTTON || reference.definingClass == GROUP_SEND_BUTTON
            is MethodReference -> reference.definingClass == GROUP_SEND_BUTTON
            else -> false
        }
    } == true

    private companion object {
        const val VIEW = "Landroid/view/View;"
        const val VIEW_STUB = "Landroid/view/ViewStub;"

        val INSTANCE = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        val PRIVATE = AccessFlags.PRIVATE.value or AccessFlags.FINAL.value

        val BUTTON = ImmutableFieldReference(SHARE_SHEET, GROUP_BUTTON, VIEW)
        val BOX = ImmutableFieldReference(SHARE_SHEET, STICKY_SEARCH_BOX, SEARCH_BOX)
        val LIST = ImmutableFieldReference(SHARE_SHEET, PEOPLE_LIST, PEOPLE_LIST_TYPE)

        const val HOLDER = "Lfixture/ComposerViews;"

        /** 458's keeper of the New group button, with the button's view and the search box beside it. */
        const val KEEPER = "Lfixture/GroupButtonKeeper;"
        val KEEPER_BUTTON = ImmutableFieldReference(KEEPER, "A03", VIEW)
        val KEEPER_BOX = ImmutableFieldReference(KEEPER, "A05", SEARCH_BOX)

        fun parameters(vararg types: String) = types.map { ImmutableMethodParameter(it, null, null) }

        fun method(name: String, parameters: List<ImmutableMethodParameter>, registers: Int, code: List<Instruction>, type: String = SHARE_SHEET) =
            ImmutableMethod(type, name, parameters, "V", PRIVATE, null, null, ImmutableMethodImplementation(registers, code, null, null))

        /**
         * Shaped like 449's share sheet: a build inflating the stub it takes and keeping the button,
         * a reveal reading the button and showing the search box's action, and onViewCreated
         * reading the button too. Beside it the search box with its two public setters.
         */
        fun sheetClasses(
            secondBuild: Boolean = false,
            inflates: Boolean = true,
            reveals: Boolean = true,
            setters: List<String> = listOf(ACTION_VISIBLE, ACTION_ENABLED),
            searchBoxField: Boolean = true,
            revealRegisters: Int = 3,
            buildRegisters: Int = 9,
            inlined: Boolean = false,
            testsButton: Boolean = true,
            searchBoxWrites: Int = 1,
            castsSearchBox: Boolean = true,
            peopleField: Boolean = true,
            peopleKept: String = "none",
        ): List<ClassDef> {
            // A0N(ViewStub, boolean, boolean), in nine registers on 449: this is v5, the stub v6.
            val build = listOfNotNull(
                if (inflates) {
                    ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 6, 0, 0, 0, 0, ImmutableMethodReference(VIEW_STUB, "inflate", null, VIEW))
                } else {
                    ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 6, 0, 0, 0, 0, ImmutableMethodReference(VIEW_STUB, "getParent", null, "Landroid/view/ViewParent;"))
                },
                ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 4),
                ImmutableInstruction22c(Opcode.IPUT_OBJECT, 4, 5, BUTTON),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            )
            // A0D() with this in [self]: the button tested for null (a button of its own returns at
            // once), then the search box, true, and the setter showing its action.
            fun reveal(self: Int) = listOfNotNull(
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 1, self, BUTTON),
                if (testsButton) ImmutableInstruction21t(Opcode.IF_EQZ, 1, 3) else null,
                if (testsButton) ImmutableInstruction10x(Opcode.RETURN_VOID) else null,
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, self, BOX),
                ImmutableInstruction11n(Opcode.CONST_4, 1, 1),
                if (reveals) {
                    ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 0, 1, 0, 0, 0, ImmutableMethodReference(SEARCH_BOX, ACTION_VISIBLE, listOf("Z"), "V"))
                } else {
                    null
                },
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            )
            // onViewCreated in five registers, this in v2: the found box cast and kept, as 454 does
            // after requireViewById, then the button read.
            val keep = listOfNotNull(
                if (castsSearchBox) ImmutableInstruction21c(Opcode.CHECK_CAST, 1, ImmutableTypeReference(SEARCH_BOX)) else null,
                ImmutableInstruction22c(Opcode.IPUT_OBJECT, 1, 2, BOX),
            )
            // The list of people kept from v1 before the box, as 457 does, or after it, or not at all.
            val list = ImmutableInstruction22c(Opcode.IPUT_OBJECT, 1, 2, LIST)
            val created = listOfNotNull(list.takeIf { peopleKept == "before" }) + (1..searchBoxWrites).flatMap { keep } +
                listOfNotNull(list.takeIf { peopleKept == "after" }) + listOf(
                    ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 2, BUTTON),
                    ImmutableInstruction10x(Opcode.RETURN_VOID),
                )
            // Inlined as 451's 385713073 has it: the same reveal in onActivityResult and onViewCreated, this in v2 of each.
            val revealing = if (inlined) {
                listOf(
                    method("onActivityResult", parameters("I", "I", "Landroid/content/Intent;"), 6, reveal(2)),
                    method("onViewCreated", parameters(VIEW, "Landroid/os/Bundle;"), 5, reveal(2)),
                )
            } else {
                listOf(
                    method("A0D", emptyList(), revealRegisters, reveal(revealRegisters - 1)),
                    method("onViewCreated", parameters(VIEW, "Landroid/os/Bundle;"), 5, created),
                )
            }
            val methods = listOfNotNull(
                method("A0N", parameters(VIEW_STUB, "Z", "Z"), buildRegisters, build),
                if (secondBuild) method("A0M", parameters(VIEW_STUB, "Z", "Z"), 9, build) else null,
            ) + revealing
            val fields = listOfNotNull(
                ImmutableField(SHARE_SHEET, GROUP_BUTTON, VIEW, AccessFlags.PUBLIC.value, null, null, null),
                if (searchBoxField) ImmutableField(SHARE_SHEET, STICKY_SEARCH_BOX, SEARCH_BOX, AccessFlags.PUBLIC.value, null, null, null) else null,
                if (peopleField) ImmutableField(SHARE_SHEET, PEOPLE_LIST, PEOPLE_LIST_TYPE, AccessFlags.PUBLIC.value, null, null, null) else null,
            )
            val setterMethods = setters.map { name ->
                ImmutableMethod(
                    SEARCH_BOX, name, parameters("Z"), "V", INSTANCE, null, null,
                    ImmutableMethodImplementation(2, listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)), null, null),
                )
            }
            return listOf(
                ImmutableClassDef(SHARE_SHEET, INSTANCE, "Ljava/lang/Object;", null, null, null, fields, methods),
                ImmutableClassDef(SEARCH_BOX, INSTANCE, "Ljava/lang/Object;", null, null, null, null, setterMethods),
            )
        }

        /**
         * Shaped like 458's share sheet: no button field and no build method. onViewCreated, in nine
         * registers with this in v6, reads the button's keeper into v4 and the stub into v3, inflates
         * the stub, keeps the view in the keeper and tests it for null, and where there's no button
         * shows the action of the keeper's search box.
         */
        fun inlineClasses(
            keeperBoxes: Int = 1,
            secondBuild: Boolean = false,
            testsBuilt: Boolean = true,
            jumpsIn: Boolean = false,
            reveals: Boolean = true,
            revealFirst: Boolean = false,
        ): List<ClassDef> {
            val self = 6
            val keeper = ImmutableFieldReference(SHARE_SHEET, "A1u", KEEPER)
            val stub = ImmutableFieldReference(SHARE_SHEET, "A1v", VIEW_STUB)
            val shown = ImmutableMethodReference(SEARCH_BOX, if (reveals) ACTION_VISIBLE else ACTION_ENABLED, listOf("Z"), "V")
            // A reveal of its own ahead of the build: the keeper, its button tested, and the box's action shown.
            val ahead = listOf(
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 4, self, keeper),
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 2, 4, KEEPER_BUTTON),
                ImmutableInstruction21t(Opcode.IF_NEZ, 2, 8),
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 3, 4, KEEPER_BOX),
                ImmutableInstruction11n(Opcode.CONST_4, 2, 1),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 3, 2, 0, 0, 0, ImmutableMethodReference(SEARCH_BOX, ACTION_VISIBLE, listOf("Z"), "V")),
            )
            val created = listOf(
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 4, self, keeper),
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 3, self, stub),
                // No stub, no button: on to where the sheet carries on without one. Or, jumping in, onto the inflate.
                ImmutableInstruction21t(Opcode.IF_EQZ, 3, if (jumpsIn) 2 else 13),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 3, 0, 0, 0, 0, ImmutableMethodReference(VIEW_STUB, "inflate", null, VIEW)),
                ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 2),
                ImmutableInstruction22c(Opcode.IPUT_OBJECT, 2, 4, KEEPER_BUTTON),
                if (testsBuilt) ImmutableInstruction21t(Opcode.IF_EQZ, 2, 5) else ImmutableInstruction22c(Opcode.IGET_OBJECT, 5, 4, KEEPER_BOX),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 2, 0, 0, 0, 0, ImmutableMethodReference(VIEW, "getLayoutParams", null, "Landroid/view/ViewGroup\$LayoutParams;")),
                // No button: the keeper's is read and tested, and the search box shows its action instead.
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 2, 4, KEEPER_BUTTON),
                ImmutableInstruction21t(Opcode.IF_EQZ, 2, 3),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 3, 4, KEEPER_BOX),
                ImmutableInstruction21t(Opcode.IF_EQZ, 3, 6),
                ImmutableInstruction11n(Opcode.CONST_4, 2, 1),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 3, 2, 0, 0, 0, shown),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            )
            val methods = listOfNotNull(
                method("onViewCreated", parameters(VIEW, "Landroid/os/Bundle;"), 9, (if (revealFirst) ahead else emptyList()) + created),
                if (secondBuild) method("A0X", parameters(VIEW, "Landroid/os/Bundle;"), 9, created) else null,
            )
            val fields = listOf(
                ImmutableField(SHARE_SHEET, STICKY_SEARCH_BOX, SEARCH_BOX, AccessFlags.PUBLIC.value, null, null, null),
                ImmutableField(SHARE_SHEET, keeper.name, KEEPER, AccessFlags.PUBLIC.value, null, null, null),
                ImmutableField(SHARE_SHEET, stub.name, VIEW_STUB, AccessFlags.PUBLIC.value, null, null, null),
            )
            val kept = listOf(ImmutableField(KEEPER, KEEPER_BUTTON.name, VIEW, AccessFlags.PUBLIC.value, null, null, null)) +
                (0 until keeperBoxes).map { ImmutableField(KEEPER, if (it == 0) KEEPER_BOX.name else "A0$it", SEARCH_BOX, AccessFlags.PUBLIC.value, null, null, null) }
            return sheetClasses().filter { it.type == SEARCH_BOX } + listOf(
                ImmutableClassDef(SHARE_SHEET, INSTANCE, "Ljava/lang/Object;", null, null, null, fields, methods),
                ImmutableClassDef(KEEPER, INSTANCE, "Ljava/lang/Object;", null, null, null, kept, emptyList()),
            )
        }

        /**
         * Shaped like 449's message bar binder: A02(List, boolean, UserSession) in 21 registers, setting
         * up the send-as-group button and showing it, and A00(UserSession) reading that button to hide it.
         */
        fun composerClasses(secondShow: Boolean = false, hides: Boolean = true, showTakesSession: Boolean = true): List<ClassDef> {
            val button = ImmutableFieldReference(HOLDER, "A04", GROUP_SEND_BUTTON)
            val show = listOf(
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 1, button),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 0, 0, 0, 0, 0, ImmutableMethodReference(GROUP_SEND_BUTTON, "A00", null, "V")),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            )
            return composerWith(show, secondShow, hides, showTakesSession)
        }

        /**
         * Shaped like 458's bar (LX/0nuI; on 386421780): no hide of its own, and a show reading its
         * views from its own field, casting them to the class keeping the button, and reading the
         * button's own fields. With [twoButtons] it reads a second button field as well.
         */
        fun composerKeepingViews(twoButtons: Boolean = false, casts: Boolean = true): List<ClassDef> {
            val show = listOfNotNull(
                ImmutableInstruction22x(Opcode.MOVE_OBJECT_FROM16, 1, 17),
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 3, 1, COMPOSER_VIEWS),
                if (casts) ImmutableInstruction21c(Opcode.CHECK_CAST, 3, ImmutableTypeReference(HOLDER)) else null,
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 6, 3, SHOWN),
                if (twoButtons) ImmutableInstruction22c(Opcode.IGET_OBJECT, 7, 3, ImmutableFieldReference(HOLDER, "A04", GROUP_SEND_BUTTON)) else null,
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 6, ImmutableFieldReference(GROUP_SEND_BUTTON, "A02", VIEW)),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            )
            return composerWith(show, secondShow = false, hides = false, showTakesSession = true)
        }

        /** 458's bar keeps its views as their base class and casts them where it reads the button. */
        val COMPOSER_VIEWS = ImmutableFieldReference(COMPOSER, "A0A", "Lfixture/ComposerViewsBase;")
        val SHOWN = ImmutableFieldReference(HOLDER, "A05", GROUP_SEND_BUTTON)

        private fun composerWith(show: List<Instruction>, secondShow: Boolean, hides: Boolean, showTakesSession: Boolean): List<ClassDef> {
            val button = ImmutableFieldReference(HOLDER, "A04", GROUP_SEND_BUTTON)
            val hide = listOf(
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 2, button),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            )
            val showParameters = if (showTakesSession) parameters("Ljava/util/List;", "Z", USER_SESSION) else parameters("Ljava/util/List;", "Z", "Ljava/lang/Object;")
            val methods = listOfNotNull(
                method("A02", showParameters, 21, show, COMPOSER),
                if (secondShow) method("A03", showParameters, 21, show, COMPOSER) else null,
                if (hides) method("A00", parameters(USER_SESSION), 3, hide, COMPOSER) else null,
                method("A01", parameters(USER_SESSION, "Ljava/lang/String;"), 3, listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)), COMPOSER),
            )
            return listOf(ImmutableClassDef(COMPOSER, INSTANCE, "Ljava/lang/Object;", null, null, null, null, methods))
        }
    }
}