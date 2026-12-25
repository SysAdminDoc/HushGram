/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.abovecomments

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.media.taptoplay.REELS_PLAYER_PAUSE
import app.morphe.patches.instagram.misc.extension.PatchLogCapture
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Keep the reel above other sheets (#939): the Likes and plays, Share sheet and More menu hooks and the filled stubs, on each build. */
class ReelAboveSheetsHookTest {
    /** The More menu's height hook, written out so the test reads the same against a patch without it. */
    private val growing = "$REEL_ABOVE_SHEETS->moreGrowing(Ljava/lang/Object;D)D"
    private val hooks = listOf(CHROME_HIDING, LIKES_OPENING, MORE_OPENING, MORE_SHEET_TOP, growing, MORE_PAUSING, SHARE_STARTING, SHARE_ROUTE, SHARE_OPENING)
    private val stubs = listOf(
        "viewerOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "pinnerOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "listenerOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "tapOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "builderOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "moreChromeOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "moreBuilderOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "shareChromeOf(Ljava/lang/Object;)Ljava/lang/Object;",
        "sheetListener(Ljava/lang/Object;)Ljava/lang/Object;",
        "pinBuilder(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;F)V",
        "capBuilder(Ljava/lang/Object;F)V",
        "addListener(Ljava/lang/Object;Ljava/lang/Object;)V",
        "isLikes(Ljava/lang/Object;)I",
    )
    private val readers = listOf("viewerOf", "pinnerOf", "listenerOf", "tapOf", "builderOf", "moreChromeOf", "moreBuilderOf", "shareChromeOf", "sheetListener")

    /** Every hook the patch writes is in the ReelAboveSheets the bundle ships, public and static, and so is every stub. */
    @Test
    fun theHooksAndStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(REEL_ABOVE_SHEETS).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        for (signature in hooks.map { it.substringAfter("->") } + stubs) {
            assertTrue("$signature is not in the extension: $declared", signature in declared)
        }
    }

    @Test
    fun eachDeclaredBuildGetsEverySheet() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                builds(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    @Test
    fun eachOtherBuildGetsEverySheetToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    /** A build whose More helper doesn't fit keeps Likes and plays and the Share sheet, and says which sheet stayed out. */
    @Test
    fun aMoreHelperThatDoesntFitLeavesTheOtherSheets() {
        val context = PatchContexts.of(without(bundle(), LONG_PRESS_MENU))
        lateinit var found: ReelAboveSheetsSites
        val warnings = PatchLogCapture.warnings { found = context.findReelAboveSheets() }
        assertNull(found.more)
        assertNotNull(found.share)
        assertNotNull(found.pins)
        assertNotNull(found.likes)
        assertEquals(warnings.toString(), 1, warnings.size)
        assertTrue(warnings[0], warnings[0].endsWith("goes in without $SHEETS_SWITCH for the More menu."))
        context.reelAboveSheets(found)
        for (stub in listOf("moreChromeOf", "moreBuilderOf")) {
            assertEquals("the $stub stub stays empty", listOf(Opcode.CONST_4, Opcode.RETURN_OBJECT), context.stub(stub).map { it.opcode })
        }
        assertEquals("the capBuilder stub stays empty", listOf(Opcode.RETURN_VOID), context.stub("capBuilder").map { it.opcode })
        assertEquals(1, context.code(found.share!!.opener).count { it.referenceText() == SHARE_OPENING })
    }

    /** A build whose More listener doesn't fit still opens the More menu under the reel, capped, and says the reel's pause stays Instagram's. */
    @Test
    fun aMoreListenerThatDoesntFitKeepsTheMenuUnderTheReel() {
        val classes = gather(bundle())
        val dispatcher = PatchContexts.of(classes).findReelAboveSheets().more!!.pause!!.check.method.definingClass
        val context = PatchContexts.of(classes.filter { it.type != dispatcher })
        lateinit var found: ReelAboveSheetsSites
        val warnings = PatchLogCapture.warnings { found = context.findReelAboveSheets() }
        val more = need("the More menu", found.more)
        assertNull(more.pause)
        assertEquals(warnings.toString(), 1, warnings.size)
        assertTrue(warnings[0], warnings[0].endsWith("goes in without $SHEETS_SWITCH for the More menu's playback."))
        context.reelAboveSheets(found)
        assertEquals(1, context.code(more.show.method).count { it.referenceText() == MORE_OPENING })
        assertTrue("the cap is filled", context.stub("capBuilder").size > 1)
    }

    /** The More listener's pause check something moved gets no hook, and the menu's other hook still goes in. */
    @Test
    fun aPauseCheckThatMovedGetsNoHook() {
        val context = PatchContexts.of(gather(bundle()))
        val found = context.findReelAboveSheets()
        val check = found.more!!.pause!!.check.method
        context.mutableClassDefBy(check.definingClass).methods.single { it.sameAs(check) }.addInstructions(0, "nop")
        val warnings = PatchLogCapture.warnings { context.reelAboveSheets(found) }
        assertEquals(warnings.toString(), 1, warnings.size)
        assertTrue(warnings[0], warnings[0].startsWith("$SHEETS_SWITCH: ") && warnings[0].endsWith("so the More menu pauses the reel as Instagram has it"))
        assertTrue("no hook in the listener", context.code(check).none { it.referenceText() == MORE_SHEET_TOP })
        assertEquals(1, context.code(found.more!!.show.method).count { it.referenceText() == MORE_OPENING })
    }

    /** Without the comments recipe no sheet goes in, and nothing throws. */
    @Test
    fun noCommentsRecipeLeavesEverySheet() {
        val context = PatchContexts.of(without(bundle(), COMMENTS_FACTORY))
        lateinit var found: ReelAboveSheetsSites
        val warnings = PatchLogCapture.warnings { found = context.findReelAboveSheets() }
        assertNull(found.pins)
        assertNull(found.likes)
        assertNull(found.share)
        assertNull(found.more)
        assertEquals(warnings.toString(), 1, warnings.size)
        assertTrue(warnings[0], warnings[0].endsWith("goes in without $SHEETS_SWITCH for any sheet."))
        context.reelAboveSheets(found)
        assertEquals("the stubs stay empty", listOf(Opcode.RETURN_VOID), context.stub("pinBuilder").map { it.opcode })
    }

    /** Without the Reels share opener nothing of the switch goes in, and nothing throws. */
    @Test
    fun noShareOpenerLeavesEverySheet() {
        val context = PatchContexts.of(without(bundle(), SHARE_ARGUMENT))
        lateinit var found: ReelAboveSheetsSites
        val warnings = PatchLogCapture.warnings { found = context.findReelAboveSheets() }
        assertNull(found.share)
        assertNull(found.pins)
        assertNull(found.likes)
        assertNull(found.more)
        assertEquals(warnings.toString(), 1, warnings.size)
        assertTrue(warnings[0], warnings[0].endsWith("goes in without $SHEETS_SWITCH for any sheet."))
        context.reelAboveSheets(found)
    }

    /** A call something moved between the find and the change gets no hook, and the other sheets' hooks still go in. */
    @Test
    fun aCallThatMovedGetsNoHook() {
        val context = PatchContexts.of(gather(bundle()))
        val found = context.findReelAboveSheets()
        val presenter = found.likes!!.show.method
        val opener = found.share!!.opener
        for (moved in listOf(presenter, opener)) {
            context.mutableClassDefBy(moved.definingClass).methods.single { it.sameAs(moved) }.addInstructions(0, "nop")
        }
        val warnings = PatchLogCapture.warnings { context.reelAboveSheets(found) }
        assertEquals(warnings.toString(), 3, warnings.size)
        assertTrue(warnings.toString(), warnings.all { it.startsWith("$SHEETS_SWITCH: ") && it.contains("moved in") })
        val movedPresenter = context.code(presenter)
        assertTrue("no hook in the presenter", movedPresenter.none { it.referenceText() in setOf(CHROME_HIDING, LIKES_OPENING) })
        val movedOpener = context.code(opener)
        assertTrue("no hook in the share opener", movedOpener.none { it.referenceText() in setOf(SHARE_STARTING, SHARE_ROUTE, SHARE_OPENING) })
        assertEquals(1, context.code(found.more!!.show.method).count { it.referenceText() == MORE_OPENING })
    }

    private fun builds(bundle: File, name: String) {
        val classes = gather(bundle)
        val context = PatchContexts.of(classes)
        val found = context.findReelAboveSheets()
        val pins = need("$name: the comments recipe and the viewer", found.pins)
        val likes = need("$name: Likes and plays", found.likes)
        val share = need("$name: the Share sheet", found.share)
        val more = need("$name: the More menu", found.more)
        val pause = need("$name: the More menu's pause", more.pause)
        val player = need("$name: the Reels player's pause", more.player)
        val stockShare = share.opener.code()
        val stockPresenter = likes.show.method.code()
        val stockMore = more.show.method.code()
        val stockPause = pause.check.method.code()
        val stockPlayer = player.code()
        // The More menu's moves of its sheet: each sheet container (D)V call in the classes extending
        // the menu and in the classes reading a field of one, found here, not by the patch's finder.
        val container = pins.containerOf.returnType
        val kinds = classes.filter { it.superclass == more.menu }.map { it.type }.toSet()
        assertTrue("$name: a class extends the menu ${more.menu}", kinds.isNotEmpty())
        val stockMoves = classes.filter { classDef ->
            classDef.type in kinds || classDef.methods.any { method -> method.code().any { it.opcode == Opcode.IGET_OBJECT && it.fieldRef()?.type in kinds } }
        }.flatMap { it.methods }.filter { method -> method.code().any { it.movesTheSheet(container) } }.associateWith { it.code() }

        context.reelAboveSheets(found)

        // The More menu's moves: the menu and the share through the extension right before each, the
        // share taking the answer, so a menu opened under the reel grows no higher than it opened.
        var moved = 0
        for ((method, stock) in stockMoves) {
            val patched = context.code(method)
            val moves = patched.indices.filter { patched[it].movesTheSheet(container) }
            assertEquals("$name: ${method.text()} keeps its moves", stock.count { it.movesTheSheet(container) }, moves.size)
            assertEquals("$name: ${method.text()} grew by a hook and its answer for each move", stock.counted() + 2 * moves.size, patched.counted())
            val menuRegister = menuRegister(method, stock, kinds)
            for (at in moves) {
                val share = patched[at].registers()
                assertEquals("$name: the container and the share's pair", 3, share.size)
                assertEquals("$name: the hook right before the move in ${method.text()}", growing, patched[at - 2].referenceText())
                assertEquals("$name: handed the menu and the share", listOf(menuRegister, share[1], share[2]), patched[at - 2].registers())
                assertEquals("$name: the answer comes back", Opcode.MOVE_RESULT_WIDE, patched[at - 1].opcode)
                assertEquals("$name: into the share", share[1], (patched[at - 1] as OneRegisterInstruction).registerA)
                moved++
            }
        }
        assertTrue("$name: the More menu moves its sheet", moved > 0)
        if (name.contains("-460.0.0.45.74-")) {
            assertEquals("$name: fitting its rows, putting its height back, and the runnable's: ${stockMoves.keys.map { it.text() }}", 3, moved)
        }

        // The Share sheet: the opener handed over first, the route's answer through the extension
        // before its branch, and the built sheet and the activity right before the bottom sheet's show.
        val newShare = context.code(share.opener)
        assertEquals("$name: the share opener grew by the hooks", stockShare.counted() + 4, newShare.counted())
        assertEquals("$name: the opener first", SHARE_STARTING, newShare[0].referenceText())
        assertEquals("$name: as a range", Opcode.INVOKE_STATIC_RANGE, newShare[0].opcode)
        assertEquals("$name: of the opener's own parameter", listOf(parameterRegister(share.opener)), newShare[0].registers())
        assertEquals("$name: then the opener's first instruction", stockShare[0].opcode, newShare[1].opcode)
        val route = newShare.indices.single { newShare[it].referenceText() == SHARE_ROUTE }
        val answer = newShare[route].registers().single()
        assertEquals("$name: right after the answer", Opcode.MOVE_RESULT, newShare[route - 1].opcode)
        assertEquals("$name: of the answer's register", answer, (newShare[route - 1] as OneRegisterInstruction).registerA)
        assertTrue("$name: of a static check", newShare[route - 2].opcode in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE))
        assertEquals("$name: answering Z", "Z", newShare[route - 2].methodRef()!!.returnType)
        assertEquals("$name: the route's answer comes back", Opcode.MOVE_RESULT, newShare[route + 1].opcode)
        assertEquals("$name: into it", answer, (newShare[route + 1] as OneRegisterInstruction).registerA)
        assertEquals("$name: before the branch", Opcode.IF_EQZ, newShare[route + 2].opcode)
        assertEquals("$name: on it", answer, (newShare[route + 2] as OneRegisterInstruction).registerA)
        val shared = newShare.indices.single { newShare[it].referenceText() == SHARE_OPENING }
        assertTrue("$name: the route before the show", route < shared)
        val shareShow = newShare[shared + 1].methodRef()!!
        assertEquals("$name: the bottom sheet's show follows", listOf("Landroid/app/Activity;", "Landroidx/fragment/app/Fragment;"), shareShow.parameterTypes.map(Any::toString))
        assertEquals("$name: on the built sheet", pins.sheet, shareShow.definingClass)
        assertEquals("$name: with the sheet and the activity", newShare[shared + 1].registers().take(2), newShare[shared].registers())
        assertTrue("$name: then on past the other route", newShare[shared + 2].opcode in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32))
        // The opener's media-pinned block casts the listener and the tap handler and adds the listener as the stubs do.
        val casts = stockShare.filter { it.opcode == Opcode.CHECK_CAST }.map { ((it as ReferenceInstruction).reference as TypeReference).type }
        assertTrue("$name: the listener and tap types are the share opener's casts", pins.listenerField.type in casts && pins.tapField.type in casts)
        assertTrue("$name: the share opener adds the listener with the stubs' call", stockShare.any { it.methodRef()?.text() == pins.addListener.text() })

        // Likes and plays: the hide hook right before the presenter hides the viewer's buttons, the sheet hook right before it shows the sheet.
        val newPresenter = context.code(likes.show.method)
        assertEquals("$name: the presenter grew by the two hooks", stockPresenter.counted() + 2, newPresenter.counted())
        val hidden = newPresenter.indices.single { newPresenter[it].referenceText() == CHROME_HIDING }
        val opened = newPresenter.indices.single { newPresenter[it].referenceText() == LIKES_OPENING }
        assertTrue("$name: the hide first", hidden < opened)
        assertEquals("$name: the presenter's hide follows", pins.hide.text(), newPresenter[hidden + 1].methodRef()?.text())
        assertEquals("$name: with its own register", newPresenter[hidden + 1].registers(), newPresenter[hidden].registers())
        val show = newPresenter[opened + 1].methodRef()!!
        assertEquals("$name: the show follows", listOf("Landroid/app/Activity;", "Landroidx/fragment/app/Fragment;"), show.parameterTypes.map(Any::toString))
        assertEquals("$name: on the built sheet", pins.sheet, show.definingClass)
        assertEquals("$name: with its registers", newPresenter[opened + 1].registers(), newPresenter[opened].registers())

        // The More menu: the menu, the context and the helper, right before the helper shows the menu.
        val newMore = context.code(more.show.method)
        assertEquals("$name: the More helper grew by the hook", stockMore.counted() + 1, newMore.counted())
        val moreOpened = newMore.indices.single { newMore[it].referenceText() == MORE_OPENING }
        val moreShow = newMore[moreOpened + 1].methodRef()!!
        assertEquals("$name: the menu's show follows", more.menu, moreShow.definingClass)
        assertEquals("$name: in the helper's method answering the menu", more.menu, more.show.method.returnType)
        assertEquals("$name: of the helper", more.helper, more.show.method.definingClass)
        assertEquals("$name: taking the context", listOf("Landroid/content/Context;"), moreShow.parameterTypes.map(Any::toString))
        val handed = newMore[moreOpened].registers()
        assertEquals("$name: with the menu and the context", newMore[moreOpened + 1].registers(), handed.take(2))
        assertEquals("$name: and the helper", listOf(parameterRegister(more.show.method, more.helper)), handed.drop(2))
        // The tag is the helper's own up to 457, and on 458 a lambda's the helper makes, which calls back into it.
        val tagged = classes.flatMap { it.methods }.filter { method -> !method.isStringPool() && method.code().any { it.loadsTheTag() } }
        assertTrue("$name: something loads the long press menu's tag", tagged.isNotEmpty())
        assertTrue("$name: the helper loads the long press menu's tag, or the method loading it calls the helper", tagged.all { method ->
            method.definingClass == more.helper || method.code().any { it.methodRef()?.definingClass == more.helper }
        })
        assertEquals("$name: the helper keeps the viewer's buttons", more.helper, more.helperChrome.definingClass)
        assertEquals(pins.chrome, more.helperChrome.type)

        // The More menu's listener: the helper and the sheet's top through the extension right before
        // its pause check, which returns next, and the extension's answer in the top's place.
        val newPause = context.code(pause.check.method)
        assertEquals("$name: the listener grew by the hook and its answer", stockPause.counted() + 2, newPause.counted())
        val asked = newPause.indices.single { newPause[it].referenceText() == MORE_SHEET_TOP }
        val top = pause.check.method.implementation!!.registerCount - 2
        assertEquals("$name: (II)V, the sheet's top first", listOf("I", "I"), pause.check.method.parameterTypes.map(Any::toString))
        assertEquals("$name: an instance method", false, AccessFlags.STATIC.isSet(pause.check.method.accessFlags))
        assertEquals("$name: the top is the first parameter", top, pause.top)
        val handedPause = newPause[asked].registers()
        assertEquals("$name: the top last", top, handedPause.last())
        assertEquals(Opcode.MOVE_RESULT, newPause[asked + 1].opcode)
        assertEquals("$name: the answer into the top", top, (newPause[asked + 1] as OneRegisterInstruction).registerA)
        val pauseCall = newPause[asked + 2].methodRef()!!
        assertEquals("$name: the check follows", pause.check.called, pauseCall.text())
        assertEquals("$name: a static check", Opcode.INVOKE_STATIC, newPause[asked + 2].opcode)
        assertEquals("$name: taking a context first and the top last", listOf("Landroid/content/Context;", "I"),
            pauseCall.parameterTypes.map(Any::toString).let { listOf(it.first(), it.last()) })
        assertEquals("$name: the top as the check's last", top, newPause[asked + 2].registers().last())
        assertEquals("$name: then the listener returns", Opcode.RETURN_VOID, newPause[asked + 3].opcode)
        val helperRead = (asked - 1 downTo 0).first { newPause[it].opcode == Opcode.IGET_OBJECT && newPause[it].fieldRef()?.type == more.helper }
        assertEquals("$name: the helper the listener keeps", (newPause[helperRead] as TwoRegisterInstruction).registerA, handedPause.first())
        val checkClass = FixtureDex.classes(bundle, setOf(pauseCall.definingClass)).values.single()
        val checkCode = checkClass.methods.single { it.name == pauseCall.name && it.parameterTypes.map(Any::toString) == pauseCall.parameterTypes.map(Any::toString) }.code()
        // 460's check (LX/0bxM;->A00 on 386614099) resumes the player through a shared helper holding the reason (LX/0E6d;->A1W).
        val helpers = checkCode.mapNotNull { it.methodRef() }.filter { it.returnType == "V" && it.parameterTypes.size == 1 }.map { it.text() }.toSet()
        val helperCode = FixtureDex.classes(bundle, helpers.map { it.substringBefore("->") }.toSet()).values.flatMap { it.methods }
            .filter { helper -> "${helper.definingClass}->${helper.name}(${helper.parameterTypes.joinToString("")})${helper.returnType}" in helpers }.flatMap { it.code() }
        assertTrue("$name: the check plays the reel when the top is low",
            (checkCode + helperCode).any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "resume" })
        assertTrue("$name: and pauses it at a fifth of the screen", checkCode.any { it.opcode == Opcode.CONST && (it as NarrowLiteralInstruction).narrowLiteral == 0x3e4ccccd })

        // The Reels player's pause (#1060): the reason through the extension first, read from the first
        // parameter, and a true answer returns before Instagram's own pause.
        val newPlayer = context.code(player)
        assertEquals("$name: the pause grew by the hook, its answer, the branch and the return", stockPlayer.counted() + 4, newPlayer.counted())
        assertEquals("$name: the hook first", MORE_PAUSING, newPlayer[0].referenceText())
        assertEquals("$name: as a range", Opcode.INVOKE_STATIC_RANGE, newPlayer[0].opcode)
        val playerRegisters = player.implementation!!.registerCount
        assertEquals("$name: of the reason", listOf(playerRegisters - 3), newPlayer[0].registers())
        assertEquals(Opcode.MOVE_RESULT, newPlayer[1].opcode)
        val kept = (newPlayer[1] as OneRegisterInstruction).registerA
        assertTrue("$name: into a local", kept < playerRegisters - 4)
        assertEquals("$name: then a branch on it", Opcode.IF_EQZ, newPlayer[2].opcode)
        assertEquals(kept, (newPlayer[2] as OneRegisterInstruction).registerA)
        assertEquals("$name: past the return to Instagram's pause", 3, (newPlayer[2] as OffsetInstruction).codeOffset)
        assertEquals("$name: the return", Opcode.RETURN_VOID, newPlayer[3].opcode)
        assertEquals("$name: then Instagram's own pause", stockPlayer.map { it.opcode }.filter { it != Opcode.NOP },
            newPlayer.drop(4).map { it.opcode }.filter { it != Opcode.NOP })
        // What scripts/injected-mutation-contracts.txt picks for the hook: the one instance (String, boolean, boolean) void method holding the trace.
        val picked = FixtureDex.classesLoading(bundle, REELS_PLAYER_PAUSE).flatMap { it.methods }.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                method.parameterTypes.map(Any::toString) == listOf("Ljava/lang/String;", "Z", "Z") &&
                method.code().any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == REELS_PLAYER_PAUSE }
        }.map { "${it.definingClass}->${it.name}" }
        assertEquals("$name: the rule picks the hooked pause alone", listOf("${player.definingClass}->${player.name}"), picked)

        // The More menu's sheet: sized by the screen, a half sheet, at most the share the extension hands over.
        val cap = context.stub("capBuilder")
        val capped = cap.filter { it.opcode in setOf(Opcode.IPUT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_OBJECT) }.map { it.fieldRef()!! }
        assertEquals("$name: the rows flag, the half sheet, the highest share", listOf(more.cap.sizedField.text(), more.cap.halfField.text(), more.cap.maxField.text()), capped.map { it.text() })
        assertEquals(listOf("Z", "Ljava/lang/Boolean;", "F"), capped.map { it.type })
        assertTrue("$name: all on the builder", capped.all { it.definingClass == pins.builder })
        assertTrue("$name: not the height it opens to", more.cap.maxField.text() != pins.heightField.text())
        assertEquals("$name: the rows flag cleared", 0, cap.filter { it.opcode == Opcode.CONST_4 }.map { (it as NarrowLiteralInstruction).narrowLiteral }.single())
        assertEquals("$name: a half sheet", "Ljava/lang/Boolean;->TRUE:Ljava/lang/Boolean;", cap.single { it.opcode == Opcode.SGET_OBJECT }.fieldRef()!!.text())
        val capParameter = context.mutableClassDefBy(REEL_ABOVE_SHEETS).methods.single { it.name == "capBuilder" }.implementation!!.registerCount - 1
        assertEquals("$name: the share handed over", capParameter, (cap.single { it.opcode == Opcode.IPUT } as TwoRegisterInstruction).registerA)

        // The builder gets what the comments factory sets: four of its fields, each written in the factory's class.
        val factoryWrites = FixtureDex.classesLoading(bundle, COMMENTS_FACTORY).flatMap { it.methods }.flatMap { it.code() }
            .filter { it.opcode in setOf(Opcode.IPUT, Opcode.IPUT_BOOLEAN) }.mapNotNull { it.fieldRef()?.text() }.toSet()
        val pin = context.stub("pinBuilder")
        val written = pin.filter { it.opcode in setOf(Opcode.IPUT, Opcode.IPUT_BOOLEAN, Opcode.IPUT_OBJECT) }.map { it.fieldRef()!! }
        assertEquals("$name: the tap handler, the listener, no dimming, the mode, the height, media-pinned", 6, written.size)
        assertTrue("$name: all on the builder", written.all { it.definingClass == pins.builder })
        assertEquals(listOf(pins.tapField.text(), pins.listenerField.text()), written.take(2).map { it.text() })
        assertEquals(listOf("Z", "I", "F", "Z"), written.drop(2).map { it.type })
        for (field in written.drop(2)) assertTrue("$name: the comments factory writes ${field.text()}", field.text() in factoryWrites)
        assertEquals("$name: the comments' mode", 3, pin.filter { it.opcode == Opcode.CONST_16 }.map { (it as NarrowLiteralInstruction).narrowLiteral }.single())
        val add = context.stub("addListener").mapNotNull { it.methodRef() }
        assertEquals("$name: the activity's container, then its add", listOf(pins.containerOf.text(), pins.addListener.text()), add.map { it.text() })
        for (stub in readers) {
            assertEquals("$name: $stub reads its argument", Opcode.CHECK_CAST, context.stub(stub).first().opcode)
        }
        fun read(stub: String): FieldReference = context.stub(stub).firstNotNullOf { it.fieldRef() }
        assertEquals("$name: the helper's viewer buttons", listOf(more.helper, pins.chrome), read("moreChromeOf").let { listOf(it.definingClass, it.type) })
        assertEquals("$name: the menu's builder", listOf(more.menu, pins.builder), read("moreBuilderOf").let { listOf(it.definingClass, it.type) })
        assertEquals("$name: the opener's viewer buttons", listOf(share.opener.definingClass, pins.chrome), read("shareChromeOf").let { listOf(it.definingClass, it.type) })
        val isLikes = context.stub("isLikes")
        assertEquals("$name: isLikes asks the list's type", Opcode.INSTANCE_OF, isLikes.first().opcode)
        assertEquals("$name: the likes list", likes.fragment, (isLikes.first() as ReferenceInstruction).reference.toString())
    }

    /** The register of [method]'s `this` when it's an instance method of [type], else of its one parameter of [type], as it starts. */
    private fun parameterRegister(method: Method, type: String = method.definingClass): Int {
        val static = AccessFlags.STATIC.isSet(method.accessFlags)
        val types = method.parameterTypes.map(Any::toString)
        val sizes = types.map { if (it == "J" || it == "D") 2 else 1 }
        val first = method.implementation!!.registerCount - sizes.sum() - (if (static) 0 else 1)
        if (!static && method.definingClass == type) return first
        val index = types.indices.single { types[it] == type }
        return first + (if (static) 0 else 1) + sizes.take(index).sum()
    }

    /** The register holding the menu in [method]: its `this` or parameter of one of [kinds], else the one register it reads a field of one into. */
    private fun menuRegister(method: Method, stock: List<Instruction>, kinds: Set<String>): Int {
        if (!AccessFlags.STATIC.isSet(method.accessFlags) && method.definingClass in kinds) return parameterRegister(method)
        method.parameterTypes.map(Any::toString).firstOrNull { it in kinds }?.let { return parameterRegister(method, it) }
        return stock.filter { it.opcode == Opcode.IGET_OBJECT && it.fieldRef()?.type in kinds }.map { (it as TwoRegisterInstruction).registerA }.distinct().single()
    }

    /** A virtual (D)V call on the sheet container, moving a sheet to a share of the screen. */
    private fun Instruction.movesTheSheet(container: String): Boolean {
        val called = methodRef() ?: return false
        return opcode in setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE) && called.definingClass == container &&
            called.returnType == "V" && called.parameterTypes.map(Any::toString) == listOf("D")
    }

    private fun bundle(): File =
        Fixtures.files { it.extension == "apks" && it.name.contains("-${Fixtures.VERSION}-") }.first()

    /** [gather] without the classes loading [string], but the string pools, which hold the other strings too. */
    private fun without(bundle: File, string: String): List<ClassDef> {
        val pool = { method: Method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "Ljava/lang/String;" && method.parameterTypes.map(Any::toString) == listOf("I")
        }
        val gone = FixtureDex.classesLoading(bundle, string).filter { classDef -> classDef.methods.none(pool) }.map { it.type }.toSet()
        assertTrue("nothing loads $string", gone.isNotEmpty())
        return gather(bundle).filter { it.type !in gone }
    }

    /**
     * The classes the patch reads: those loading its four strings, with their pools, the types their
     * code reaches, the types the More helper reaches where a lambda it makes loads the long press
     * menu's tag for it, the types the sheet presenter's code reaches (the built sheet and the viewer's
     * buttons), those classes' fields' types (the viewer the buttons keep), the answers of those
     * classes' static getters taking themselves (the viewer's media-pinned helper), and the extension.
     * Only the default build's are kept between tests, so one build's classes are in the heap at a time
     * with the build under test.
     */
    private fun gather(bundle: File): List<ClassDef> =
        if (bundle == bundle()) gathered.getOrPut(bundle.path) { collect(bundle) } else collect(bundle)

    private fun collect(bundle: File): List<ClassDef> {
        val have = LinkedHashMap<String, ClassDef>()
        FixtureDex.classesLoadingAny(bundle, setOf(SHARE_ARGUMENT, COMMENTS_FACTORY, LIKES_ARGUMENT, LONG_PRESS_MENU)).forEach { have[it.type] = it }
        fun add(types: Set<String>): List<ClassDef> {
            have.putAll(FixtureDex.classes(bundle, types.filter { it.startsWith("L") }.toSet() - have.keys))
            return types.mapNotNull { have[it] }
        }
        val reached = add(have.values.flatMap { it.reached() }.toSet())
        // Where a lambda loads the long press menu's tag (458), the class making that lambda and
        // called from it is the More helper, which reaches the menu and its listener.
        val taggers = have.values.flatMap { it.methods }.filter { method -> !method.isStringPool() && method.code().any { it.loadsTheTag() } }
        val lambdas = taggers.map { it.definingClass }.toSet()
        val makers = taggers.flatMap { it.code() }.mapNotNull { it.methodRef()?.definingClass }.toSet().mapNotNull { have[it] }
            .filter { it.type !in lambdas && it.makesOneOf(lambdas) }
        add(makers.flatMap { it.reached() }.toSet())
        val presenters = reached.filter { classDef ->
            classDef.methods.any { it.returnType == "V" && it.parameterTypes.map(Any::toString) == PRESENTER_SHAPE }
        }
        val behind = add(presenters.flatMap { it.reached() }.toSet())
        val held = add(behind.flatMap { classDef -> classDef.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.type } }.toSet())
        add(held.flatMap { classDef ->
            classDef.methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == listOf(classDef.type) }
                .map { it.returnType }
        }.toSet())
        // The classes above them, where Redex merged a listener's code (the More menu's sheet listener's).
        add(have.values.mapNotNull { it.superclass }.toSet())
        // The Reels player's controller, whose pause takes a hook too (#1060).
        FixtureDex.classesLoading(bundle, REELS_PLAYER_PAUSE).forEach { have.putIfAbsent(it.type, it) }
        have.remove(REEL_ABOVE_SHEETS)
        // The classes extending the More menu and those reading a field of one (458's runnable),
        // which move the menu's sheet to fit its rows.
        val menu = PatchContexts.of(have.values.toList() + ExtensionDex.classDef(REEL_ABOVE_SHEETS)).findReelAboveSheets().more?.menu
        if (menu != null) {
            val kinds = FixtureDex.subclasses(bundle, setOf(menu)).onEach { have.putIfAbsent(it.type, it) }.map { it.type }.toSet()
            val readers = FixtureDex.methodsWhere(bundle, { dex -> dex.fieldSection.any { it.type in kinds } }) { method ->
                method.code().any { it.opcode == Opcode.IGET_OBJECT && it.fieldRef()?.type in kinds }
            }.map { it.definingClass }.toSet()
            add(readers)
            have.remove(REEL_ABOVE_SHEETS)
        }
        return have.values.toList() + ExtensionDex.classDef(REEL_ABOVE_SHEETS)
    }

    private fun ClassDef.reached(): Set<String> = methods.flatMap { it.code() }.flatMap { instruction ->
        when (val reference = (instruction as? ReferenceInstruction)?.reference) {
            is MethodReference -> listOf(reference.definingClass, reference.returnType) + reference.parameterTypes.map(Any::toString)
            is FieldReference -> listOf(reference.definingClass, reference.type)
            is TypeReference -> listOf(reference.type)
            else -> emptyList()
        }
    }.filter { it.startsWith("L") }.toSet()

    private fun ClassDef.makesOneOf(types: Set<String>): Boolean = methods.flatMap { it.code() }.any {
        it.opcode == Opcode.NEW_INSTANCE && ((it as ReferenceInstruction).reference as TypeReference).type in types
    }

    private fun BytecodePatchContext.code(method: Method): List<Instruction> =
        mutableClassDefBy(method.definingClass).methods.single { it.sameAs(method) }.code()

    private fun BytecodePatchContext.stub(name: String): List<Instruction> =
        mutableClassDefBy(REEL_ABOVE_SHEETS).methods.single { it.name == name }.code()

    private fun Method.sameAs(other: Method): Boolean =
        name == other.name && returnType == other.returnType && parameterTypes.map(Any::toString) == other.parameterTypes.map(Any::toString)

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList() ?: emptyList()

    /** The instructions but the payload alignment nops, which shift when code goes in. */
    private fun List<Instruction>.counted(): Int = count { it.opcode != Opcode.NOP }

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.let {
        if (it is FieldReference) it.text() else it.toString()
    }

    private fun Instruction.methodRef(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference

    private fun Instruction.loadsTheTag(): Boolean = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string == LONG_PRESS_MENU

    /** A string pool's lookup, which holds every pooled string and isn't anyone's use of one. */
    private fun Method.isStringPool(): Boolean =
        AccessFlags.STATIC.isSet(accessFlags) && returnType == "Ljava/lang/String;" && parameterTypes.map(Any::toString) == listOf("I")

    private fun Instruction.fieldRef(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference

    private fun Instruction.registers(): List<Int> = when (this) {
        is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
        is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
        else -> emptyList()
    }

    private fun MethodReference.text(): String = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

    private fun FieldReference.text(): String = "$definingClass->$name:$type"

    private fun <T : Any> need(what: String, value: T?): T {
        org.junit.Assert.assertNotNull(what, value)
        return value!!
    }

    private companion object {
        val PRESENTER_SHAPE = listOf(
            "Landroid/view/View;", "Landroidx/fragment/app/Fragment;", "Ljava/lang/CharSequence;", "Ljava/lang/String;",
            "Ljava/util/List;", "Lkotlin/jvm/functions/Function0;", "Z",
        )
        val gathered = HashMap<String, List<ClassDef>>()
    }
}
