/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.origin

import app.morphe.ExtensionDex
import app.morphe.patches.instagram.download.video.SAVED_TILE
import app.morphe.patches.instagram.download.video.SAVED_TILES
import app.morphe.patches.instagram.download.video.findSavedTiles
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.download.ACTIVE_TRIAL_GETTER
import app.morphe.patches.instagram.download.INSTAGRAM_MEDIA
import app.morphe.patches.instagram.download.PANDO_TRIAL_DICT
import app.morphe.patches.instagram.download.TRIAL_DICT
import app.morphe.patches.instagram.download.TRIAL_KEY
import app.morphe.patches.instagram.misc.extension.HELD_GETTER_PREFIX
import app.morphe.patches.instagram.misc.extension.LIVE_TREE
import app.morphe.patches.instagram.misc.extension.PatchLogCapture
import app.morphe.patches.instagram.reels.profiletabbar.OPEN_PROFILE_PAGE
import app.morphe.patches.instagram.reels.profiletabbar.SHORT_DRAMA_PROFILE
import app.morphe.util.namedRegisters
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction12x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction31i
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as MEDIA

class FindReelOriginHookTest {
    // Its switch starts off, so simple mode picks it (DefaultSelectionPolicyTest).
    @Test fun simpleModePicksThePatchSinceItsSwitchStartsOff() {
        assertTrue(findReelOriginPatch.default)
    }

    /**
     * The opener is handed the reel's item, which holds the media (0HbZ.A02 taking 0Maz on
     * 386614099). The hook reads the item, then its media, and hands over null for no item.
     */
    @Test fun bothHooksGoFirstInTheirMethodsAndNothingElseChanges() {
        val input = ReelOriginFixture.classes()
        val context = PatchContexts.of(input)
        val before = input.associate { it.type to snapshot(it.methods) }
        val open = ReelOriginFixture.opener().methods.single { it.name == "A03" }.code()
        val resume = ReelOriginFixture.tab().methods.single { it.name == "onResume" }.code()
        hookReelOrigin()

        val opener = context.mutableClassDefBy(ReelOriginFixture.OPENER).methods
        assertOpenHook(opener.single { it.name == "A03" }, open,
            "${ReelOriginFixture.REEL_ITEM}->A0g:$MEDIA", "${ReelOriginFixture.DESTINATION}->A01:${ReelOriginFixture.REEL_ITEM}")
        assertEquals("the opener's other methods stay as they were",
            before.getValue(ReelOriginFixture.OPENER).filter { !it.first.contains("->A03(") },
            snapshot(opener.filter { it.name != "A03" }))
        val tab = context.mutableClassDefBy(ReelOriginFixture.TAB).methods
        assertResumeHook(tab.single { it.name == "onResume" }, resume)
        assertEquals("the tab's other methods stay as they were",
            before.getValue(ReelOriginFixture.TAB).filter { !it.first.contains("->onResume(") },
            snapshot(tab.filter { it.name != "onResume" }))
        val stubs = context.mutableClassDefBy(INSTAGRAM_MEDIA).methods
        assertTrialBridge(stubs)
        assertIdBridge(stubs)
        val written = setOf("activeTrial", "mediaId")
        assertEquals("the other bridges stay unwritten",
            before.getValue(INSTAGRAM_MEDIA).filter { snapshot -> written.none { snapshot.first.contains("->$it(") } },
            snapshot(stubs.filter { it.name !in written }))
        assertMediaGains(context.mutableClassDefBy(MEDIA).methods, before.getValue(MEDIA), ACTIVE_TRIAL_GETTER)
        val hooked = setOf(ReelOriginFixture.OPENER, ReelOriginFixture.TAB, INSTAGRAM_MEDIA, MEDIA)
        for (other in input.filter { it.type !in hooked }) {
            assertEquals("${other.type} changed", before[other.type], snapshot(context.mutableClassDefBy(other.type).methods))
        }
    }

    @Test fun anOpenerNotReadingTheReelsItemIsRefused() = refuses("LX/07FC;->A03 doesn't read ${ReelOriginFixture.DESTINATION}->A01",
        ReelOriginFixture.with(ReelOriginFixture.opener(reads = "A03")))
    @Test fun anItemKeepingItsMediaPrivateIsRefused() = refuses("${ReelOriginFixture.REEL_ITEM}->A0g isn't a public field of a public class",
        ReelOriginFixture.with(ReelOriginFixture.reelItem(mediaFlags = AccessFlags.PRIVATE.value)))
    @Test fun anItemWithTwoMediaIsRefused() = refuses("${ReelOriginFixture.DESTINATION} doesn't hold exactly one item holding a $MEDIA",
        ReelOriginFixture.with(ReelOriginFixture.reelItem(media = 2)))

    /**
     * A trial reel isn't on its poster's profile, so the extension skips it (#225). No 460 build's
     * Media reads an `is_active_trial` flag: its holder keeps a `clips_trial` dict, whose status is an
     * enum. So the patch writes Media a getter answering true for the status built with "active",
     * false for another and null without a dict, and the trial bridge calls it; nothing else of Media
     * changes but the media type getter, and the log says nothing of trial reels.
     */
    @Test fun aMediaKeepingATrialDictIsAskedItsStatus() {
        val input = ReelOriginFixture.withPhotos()
        val context = PatchContexts.of(input)
        val before = snapshot(input.single { it.type == MEDIA }.methods)
        val warnings = PatchLogCapture.notes { hookReelOrigin() }

        assertTrue(warnings.toString(), warnings.none { "trial" in it })
        assertTrialBridge(context.mutableClassDefBy(INSTAGRAM_MEDIA).methods)
        val media = context.mutableClassDefBy(MEDIA).methods
        assertMediaGains(media, before, ACTIVE_TRIAL_GETTER, MEDIA_TYPE_GETTER)
        val getter = media.single { it.name == ACTIVE_TRIAL_GETTER }
        assertTrue("public", AccessFlags.PUBLIC.isSet(getter.accessFlags) && !AccessFlags.STATIC.isSet(getter.accessFlags))
        val code = getter.code()
        assertEquals("reads the holder, then its dict", listOf("$MEDIA->A09:${ReelOriginFixture.HOLDER}", "${ReelOriginFixture.HOLDER}->A0Z:$TRIAL_DICT"),
            code.filter { it.opcode == Opcode.IGET_OBJECT }.map { it.reference() })
        assertEquals("asks the dict the getter its tree reads status by", "$TRIAL_DICT->DXd()${ReelOriginFixture.STATUS}",
            code.single { it.opcode == Opcode.INVOKE_INTERFACE }.reference())
        assertEquals("against the constant built with active", "${ReelOriginFixture.STATUS}->A03:${ReelOriginFixture.STATUS}",
            code.first { it.opcode == Opcode.SGET_OBJECT }.reference())
        val answers = code.filter { it.opcode == Opcode.SGET_OBJECT }.drop(1).map { it.reference() }
        assertEquals("true when it's that one, else false", listOf("Ljava/lang/Boolean;->TRUE:Ljava/lang/Boolean;", "Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;"), answers)
        val other = code.single { it.opcode == Opcode.IF_NE } as BuilderOffsetInstruction
        assertEquals("another status answers false", "Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;", code[other.target.location.index].reference())
        assertEquals(listOf(Opcode.CONST_4, Opcode.RETURN_OBJECT), code.takeLast(2).map { it.opcode })
        assertEquals("no holder or no dict answers null", listOf(code.size - 2, code.size - 2),
            code.filter { it.opcode == Opcode.IF_EQZ }.map { (it as BuilderOffsetInstruction).target.location.index })
    }

    /**
     * A Media keeping no trial dict, or a dict whose status the patch can't tell, leaves the trial
     * stub as it was and writes Media no trial getter, while every hook still goes in, after the
     * patch log says why, once.
     */
    @Test fun aMediaKeepingNoTrialDictLooksForTrialReelsToo() = skipsTrials(
        ReelOriginFixture.withPhotos(ReelOriginFixture.media(trial = false)), "$MEDIA keeps no $TRIAL_KEY")
    @Test fun aTrialDictWithoutAStatusGetterLooksForTrialReelsToo() = skipsTrials(
        ReelOriginFixture.withPhotos(*ReelOriginFixture.trialClasses(statusKey = "graduation_strategy").toTypedArray()),
        "expected one getter on $PANDO_TRIAL_DICT for status, found none")
    @Test fun aTrialStatusWithoutAnActiveOneLooksForTrialReelsToo() = skipsTrials(
        ReelOriginFixture.withPhotos(*ReelOriginFixture.trialClasses(active = "running").toTypedArray()),
        "expected one constant of ${ReelOriginFixture.STATUS} built with \"active\", found none")
    @Test fun aTrialDictTheInterfaceDoesntDeclareLooksForTrialReelsToo() = skipsTrials(
        ReelOriginFixture.withPhotos(*ReelOriginFixture.trialClasses(declared = false).toTypedArray()),
        "$TRIAL_DICT doesn't declare DXd, the getter for status")

    private fun skipsTrials(input: List<ClassDef>, reason: String) {
        val context = PatchContexts.of(input)
        val before = input.associate { it.type to snapshot(it.methods) }
        val gridResume = ReelOriginFixture.postsGrid().methods.single { it.name == "onResume" }.code()
        val tabResume = ReelOriginFixture.tab().methods.single { it.name == "onResume" }.code()
        val warnings = PatchLogCapture.notes { hookReelOrigin() }

        assertEquals(warnings.toString(), 1, warnings.size)
        assertTrue(warnings.single(), warnings.single().startsWith("$REEL_ORIGIN_PATCH: ") && reason in warnings.single() &&
            warnings.single().endsWith("$REEL_ORIGIN_PATCH goes in looking for trial reels too."))
        assertResumeHook(context.mutableClassDefBy(ReelOriginFixture.TAB).methods.single { it.name == "onResume" }, tabResume)
        assertGridHook(context.mutableClassDefBy(POSTS_GRID).methods.single { it.name == "onResume" }, gridResume)
        val stubs = context.mutableClassDefBy(INSTAGRAM_MEDIA).methods
        assertEquals("the trial stub stays as it was", before.getValue(INSTAGRAM_MEDIA).filter { it.first.contains("->activeTrial(") },
            snapshot(stubs.filter { it.name == "activeTrial" }))
        assertTrue("a trial getter was written on Media", context.mutableClassDefBy(MEDIA).methods.none { it.name == ACTIVE_TRIAL_GETTER })
        assertEquals("the media type bridge is still written", "$MEDIA->$MEDIA_TYPE_GETTER()Ljava/lang/Integer;",
            stubs.single { it.name == "mediaType" }.code()[1].reference())
    }

    @Test fun aMissingOpenerIsRefused() = refuses("loading both $OPEN_PROFILE_PAGE and $SHORT_DRAMA_PROFILE, found none",
        ReelOriginFixture.classes().filter { it.type != ReelOriginFixture.OPENER })
    @Test fun anOpenerInTwoMethodsIsRefused() = refuses("loading both $OPEN_PROFILE_PAGE and $SHORT_DRAMA_PROFILE, found LX/07FC;->A0",
        ReelOriginFixture.with(ReelOriginFixture.opener(twice = true)))
    @Test fun aStaticOpenerIsRefused() = refuses("LX/07FC;->A03 is static",
        ReelOriginFixture.with(ReelOriginFixture.opener(flags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)))
    @Test fun anOpenerTakingTwoArgumentsIsRefused() = refuses("LX/07FC;->A03 doesn't take one object",
        ReelOriginFixture.with(ReelOriginFixture.opener(parameters = listOf(ReelOriginFixture.DESTINATION, ReelOriginFixture.DESTINATION))))
    @Test fun aJumpToTheOpenersFirstInstructionIsRefused() = refuses("enters LX/07FC;->A03 at its first instruction",
        ReelOriginFixture.with(ReelOriginFixture.opener(loop = true)))
    @Test fun anOpenerWithoutALocalIsRefused() = refuses("LX/07FC;->A03 has no local register",
        ReelOriginFixture.with(ReelOriginFixture.opener(registers = 2)))
    @Test fun anOpenerReadingV0FirstIsRefused() = refuses("LX/07FC;->A03 reads v0 before writing it",
        ReelOriginFixture.with(ReelOriginFixture.opener(readsV0 = true)))
    @Test fun aDestinationWithoutAnItemIsRefused() = refuses("${ReelOriginFixture.DESTINATION} doesn't hold exactly one item holding a $MEDIA",
        ReelOriginFixture.with(ReelOriginFixture.destination(items = 0)))
    @Test fun aDestinationWithTwoItemsIsRefused() = refuses("${ReelOriginFixture.DESTINATION} doesn't hold exactly one item holding a $MEDIA",
        ReelOriginFixture.with(ReelOriginFixture.destination(items = 2)))
    @Test fun aMediaWithoutPublicGetIdIsRefused() = refuses("$MEDIA has no public id getter answering a String",
        ReelOriginFixture.with(ReelOriginFixture.media(AccessFlags.PRIVATE.value)))
    @Test fun aMissingTabIsRefused() = refuses("expected one onCreate(Bundle) reading $USER_KEY, found none",
        ReelOriginFixture.classes().filter { it.type != ReelOriginFixture.TAB })
    @Test fun aTabWithoutOnResumeIsRefused() = refuses("the Reels tab ${ReelOriginFixture.TAB} has no instance onResume()V",
        ReelOriginFixture.with(ReelOriginFixture.tab(resumeName = "onStart")))
    @Test fun aJumpToTheTabsFirstInstructionIsRefused() = refuses("enters the Reels tab's onResume at its first instruction",
        ReelOriginFixture.with(ReelOriginFixture.tab(loop = true)))
    @Test fun aTabThatNoLongerReadsWhoseProfileItIsIsRefused() = refuses("expected one onCreate(Bundle) reading $USER_KEY, found none",
        ReelOriginFixture.with(ReelOriginFixture.tab(userKey = false)))
    @Test fun aTabThatNoLongerFindsTilesByTransitionNameIsRefused() = refuses("doesn't look its tiles up by transition name",
        ReelOriginFixture.with(ReelOriginFixture.tab(transitionNames = false)))
    @Test fun aTileLookupInAnotherClassIsRefused() = refuses("the Reels tab doesn't look its tiles up by transition name",
        ReelOriginFixture.with(ReelOriginFixture.opener(lookup = true)).map {
            if (it.type == ReelOriginFixture.TAB) ReelOriginFixture.tab(lookup = false) else it
        })
    @Test fun aTabWithoutAGridIsRefused() = refuses("the Reels tab has 0 RecyclerView fields, not one",
        ReelOriginFixture.with(ReelOriginFixture.tab(grids = emptyList())))
    @Test fun aTabWithTwoGridsIsRefused() = refuses("the Reels tab has 2 RecyclerView fields, not one",
        ReelOriginFixture.with(ReelOriginFixture.tab(grids = listOf(AccessFlags.PUBLIC.value, AccessFlags.PUBLIC.value))))
    @Test fun aPrivateGridIsRefused() = refuses("the Reels tab's grid A01 isn't public",
        ReelOriginFixture.with(ReelOriginFixture.tab(grids = listOf(AccessFlags.PRIVATE.value))))
    @Test fun aTabThatIsNoFragmentIsRefused() = refuses("the Reels tab isn't a $FRAGMENT",
        ReelOriginFixture.classes().filter { it.type != ReelOriginFixture.BASE })
    @Test fun aFragmentWithoutGetActivityIsRefused() = refuses("$FRAGMENT has no public getActivity()$FRAGMENT_ACTIVITY",
        ReelOriginFixture.with(ReelOriginFixture.fragment(leaveOut = "getActivity")))
    @Test fun aFragmentWithoutGetArgumentsIsRefused() = refuses("$FRAGMENT has no public getArguments()$BUNDLE",
        ReelOriginFixture.with(ReelOriginFixture.fragment(leaveOut = "getArguments")))
    @Test fun aFragmentWithoutIsResumedIsRefused() = refuses("$FRAGMENT has no public isResumed()Z",
        ReelOriginFixture.with(ReelOriginFixture.fragment(leaveOut = "isResumed")))
    @Test fun anExtensionWithoutOpeningIsRefused() = refuses("extension has no public static opening(Ljava/lang/Object;)V",
        ReelOriginFixture.with(ReelOriginFixture.extension(leaveOut = "opening")))
    @Test fun anExtensionWithoutTheTabHookIsRefused() = refuses("extension has no public static reelsTabResumed(Ljava/lang/Object;)V",
        ReelOriginFixture.with(ReelOriginFixture.extension(leaveOut = "reelsTabResumed")))

    /**
     * A photo reel's search: the posts grid goes to the extension right after its super.onResume(),
     * and the media type bridge reads Media's media_type getter (#225).
     */
    @Test fun thePostsGridHookFollowsItsSuperCallAndTheMediaTypeBridgeIsWritten() {
        val input = ReelOriginFixture.withPhotos()
        val context = PatchContexts.of(input)
        val before = input.associate { it.type to snapshot(it.methods) }
        val gridResume = ReelOriginFixture.postsGrid().methods.single { it.name == "onResume" }.code()
        val tabResume = ReelOriginFixture.tab().methods.single { it.name == "onResume" }.code()
        val bind = ReelOriginFixture.cell().methods.single { it.name == "A02" }.code()
        hookReelOrigin()

        val grid = context.mutableClassDefBy(POSTS_GRID).methods
        assertGridHook(grid.single { it.name == "onResume" }, gridResume)
        assertEquals("the posts grid's other methods stay as they were",
            before.getValue(POSTS_GRID).filter { !it.first.contains("->onResume(") },
            snapshot(grid.filter { it.name != "onResume" }))
        assertResumeHook(context.mutableClassDefBy(ReelOriginFixture.TAB).methods.single { it.name == "onResume" }, tabResume)
        // Each posts tile and its item's media go to the extension as the tile binds (#689).
        val cell = context.mutableClassDefBy(ReelOriginFixture.CELL).methods
        assertTileHook(cell.single { it.name == "A02" }, bind, "${ReelOriginFixture.ITEM}->A01:$MEDIA")
        assertEquals("the binder's other methods stay as they were",
            before.getValue(ReelOriginFixture.CELL).filter { !it.first.contains("->A02(") },
            snapshot(cell.filter { it.name != "A02" }))

        val stubs = context.mutableClassDefBy(INSTAGRAM_MEDIA).methods
        val bridge = stubs.single { it.name == "mediaType" }.code()
        assertEquals(listOf(Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
            bridge.take(4).map { it.opcode })
        assertEquals(MEDIA, bridge[0].reference())
        assertEquals("the getter written for media_type", "$MEDIA->$MEDIA_TYPE_GETTER()Ljava/lang/Integer;", bridge[1].reference())
        val media = context.mutableClassDefBy(MEDIA).methods
        assertEquals("it reads media_type's holder field, not its neighbor's",
            listOf("$MEDIA->A09:${ReelOriginFixture.HOLDER}", "${ReelOriginFixture.HOLDER}->A5x:Ljava/lang/Integer;"),
            media.single { it.name == MEDIA_TYPE_GETTER }.code().filter { it.opcode == Opcode.IGET_OBJECT }.map { it.reference() })
        assertMediaGains(media, before.getValue(MEDIA), MEDIA_TYPE_GETTER, ACTIVE_TRIAL_GETTER)
        assertTrialBridge(stubs)
        assertIdBridge(stubs)
        val written = setOf("mediaType", "activeTrial", "mediaId")
        assertEquals("the other bridges stay unwritten",
            before.getValue(INSTAGRAM_MEDIA).filter { snapshot -> written.none { snapshot.first.contains("->$it(") } },
            snapshot(stubs.filter { it.name !in written }))
        val hooked = setOf(ReelOriginFixture.OPENER, ReelOriginFixture.TAB, POSTS_GRID, ReelOriginFixture.CELL, INSTAGRAM_MEDIA, MEDIA)
        for (other in input.filter { it.type !in hooked }) {
            assertEquals("${other.type} changed", before[other.type], snapshot(context.mutableClassDefBy(other.type).methods))
        }
    }

    /**
     * #1097: Download any video hooks the same tile binder for Mark what you've saved's dot on each
     * tile. With Find the reel in first, each call is there once with the tile and its item's media,
     * the newer one in front, and Instagram's code runs after both as it was.
     */
    @Test fun theSavedDotHooksTheSameTileBinderAsFindTheReel() {
        val input = ReelOriginFixture.withPhotos() + ExtensionDex.classDef(SAVED_TILES)
        val context = PatchContexts.of(input)
        val bind = ReelOriginFixture.cell().methods.single { it.name == "A02" }.code()
        hookReelOrigin()
        val tiles = requireNotNull(findSavedTiles()) { "no tile binder for the saved dot" }
        hookTileBind(tiles, SAVED_TILE)

        val method = context.mutableClassDefBy(ReelOriginFixture.CELL).methods.single { it.name == "A02" }
        val media = "${ReelOriginFixture.ITEM}->A01:$MEDIA"
        assertTileHook(method, bind, media, hook = SAVED_TILE, at = 0, front = 10)
        assertTileHook(method, bind, media, hook = TILE_BOUND, at = 5, front = 10)
    }

    /**
     * Profile posts as a list puts its own call first in the same onResume, with a start-call
     * contract. Whichever patch goes in first, it stays first and this hook still follows the super call.
     */
    @Test fun profilePostsAsAListKeepsTheFirstSpot() {
        val input = ReelOriginFixture.withPhotos()
        val context = PatchContexts.of(input)
        val gridResume = ReelOriginFixture.postsGrid().methods.single { it.name == "onResume" }.code()
        val postsList = "Lapp/hushgram/extension/instagram/profile/PostsList;->resumed(Ljava/lang/Object;)V"
        val grid = context.mutableClassDefBy(POSTS_GRID).methods.single { it.name == "onResume" }
        grid.addInstructions(0, "invoke-static/range { p0 .. p0 }, $postsList")
        hookReelOrigin()

        val code = grid.code()
        assertEquals("Profile posts as a list stays first", postsList, code[0].reference())
        assertGridHook(grid, listOf(code[0]) + gridResume)
    }

    @Test fun withoutThePostsGridOnlyTheReelsTabIsHooked() = skipsPhotos(ReelOriginFixture.withPhotos().filter { it.type != POSTS_GRID },
        "no $POSTS_GRID")
    @Test fun aPostsGridWithoutItsKeyIsSkipped() = skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.postsGrid(key = false)),
        "the posts grid's onCreate doesn't read $GRID_KEY")
    @Test fun aJumpToJustPastThePostsGridsSuperCallIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.postsGrid(jumpPastSuper = true)),
            "something in the posts grid's onResume jumps to just past its super call")
    @Test fun aPostsGridNotCallingSuperOnResumeIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.postsGrid(supers = 0)),
            "the posts grid's onResume doesn't call super.onResume once, found 0")
    @Test fun aPostsGridCallingSuperOnResumeTwiceIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.postsGrid(supers = 2)),
            "the posts grid's onResume doesn't call super.onResume once, found 2")
    @Test fun aPostsGridWithTwoGridsIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.postsGrid(grids = listOf(AccessFlags.PUBLIC.value, AccessFlags.PUBLIC.value))),
            "the posts grid has 2 RecyclerView fields, not one")
    @Test fun aPrivatePostsGridIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.postsGrid(grids = listOf(AccessFlags.PRIVATE.value))),
            "the posts grid's recyclerView isn't public")
    @Test fun aPostsGridThatIsNoFragmentIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.postsGrid(superclass = "Ljava/lang/Object;")),
            "the posts grid isn't a $FRAGMENT")
    @Test fun anExtensionWithoutThePostsGridHookIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.extension(leaveOut = "postsGridResumed")),
            "extension has no public static postsGridResumed(Ljava/lang/Object;)V")
    @Test fun aMediaNotHoldingMediaTypeIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.media(typeCases = 0)), "for media_type, found none")
    @Test fun aMediaHoldingMediaTypeTwiceIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.media(typeCases = 2)), "for media_type, found none")

    // Posts tiles bear no transition name the search can match, so the tile binder names them to the extension (#689).
    @Test fun withoutTheTileBinderOnlyTheReelsTabIsHooked() =
        skipsPhotos(ReelOriginFixture.withPhotos().filter { it.type != ReelOriginFixture.CELL },
            "expected one method loading $POSTS_TILE, found none")
    @Test fun aStaticTileBinderIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.cell(flags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)),
            "LX/094u;->A02 isn't an instance method returning void")
    @Test fun aTileBinderNotReadingItsItemsMediaIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.cell(reads = "A00")),
            "LX/094u;->A02 doesn't read one $MEDIA of an item it binds, found 0")
    @Test fun anItemNotDeclaringItsMediaIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos().filter { it.type != ReelOriginFixture.ITEM },
            "LX/092v; doesn't declare A01")
    @Test fun aJumpToTheTileBindersFirstInstructionIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.cell(loop = true)),
            "a jump or exception handler enters LX/094u;->A02 at its first instruction")
    @Test fun aTileBinderWithOneLocalIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.cell(locals = 1)),
            "LX/094u;->A02 has fewer than two local registers for the hook")
    @Test fun anExtensionWithoutTheTileHookIsSkipped() =
        skipsPhotos(ReelOriginFixture.withPhotos(ReelOriginFixture.extension(leaveOut = "postsTileBound")),
            "extension has no public static postsTileBound(Ljava/lang/Object;Ljava/lang/Object;)V")

    /**
     * The Reels tab is hooked as ever, while the posts grid and the media type stub are left as they
     * were, and the patch log says why, once. The trial stub, which video reels need too, is written.
     */
    private fun skipsPhotos(input: List<ClassDef>, reason: String) {
        val context = PatchContexts.of(input)
        val before = input.associate { it.type to snapshot(it.methods) }
        val tabResume = ReelOriginFixture.tab().methods.single { it.name == "onResume" }.code()
        val warnings = PatchLogCapture.notes { hookReelOrigin() }

        assertEquals(warnings.toString(), 1, warnings.size)
        assertTrue(warnings.single(), warnings.single().startsWith("$REEL_ORIGIN_PATCH: ") && reason in warnings.single() &&
            warnings.single().endsWith("$REEL_ORIGIN_PATCH goes in finding video reels alone."))
        assertResumeHook(context.mutableClassDefBy(ReelOriginFixture.TAB).methods.single { it.name == "onResume" }, tabResume)
        for (photos in listOf(POSTS_GRID, ReelOriginFixture.CELL)) {
            if (input.any { it.type == photos }) {
                assertEquals("$photos changed", before[photos], snapshot(context.mutableClassDefBy(photos).methods))
            }
        }
        assertMediaGains(context.mutableClassDefBy(MEDIA).methods, before.getValue(MEDIA), ACTIVE_TRIAL_GETTER)
        val stubs = context.mutableClassDefBy(INSTAGRAM_MEDIA).methods
        assertTrialBridge(stubs)
        assertIdBridge(stubs)
        val written = setOf("activeTrial", "mediaId")
        assertEquals("$INSTAGRAM_MEDIA changed", before.getValue(INSTAGRAM_MEDIA).filter { snapshot -> written.none { snapshot.first.contains("->$it(") } },
            snapshot(stubs.filter { it.name !in written }))
    }

    /** Refused for [reason], with every class as it was. */
    private fun refuses(reason: String, input: List<ClassDef>) {
        val context = PatchContexts.of(input)
        val before = input.associate { it.type to snapshot(it.methods) }
        val refusal = assertThrows(PatchException::class.java) { hookReelOrigin() }
        assertTrue(refusal.message, refusal.message!!.startsWith("$REEL_ORIGIN_PATCH: ") && reason in refusal.message!!)
        input.forEach { assertEquals("${it.type} was edited before refusal", before[it.type], snapshot(context.mutableClassDefBy(it.type).methods)) }
    }

    companion object {
        /**
         * The opener reads the reel's [item] its argument holds into v0, then the item's media unless
         * there's no item, and hands it to the extension, five instructions in front, and then
         * Instagram's [original] code runs as it was. Payload alignment nops are left out of the count.
         */
        internal fun assertOpenHook(method: Method, original: List<Instruction>, media: String, item: String) {
            val code = method.code()
            val argument = method.implementation!!.registerCount - 1
            val added = 5
            assertEquals(1, code.count { it.reference() == OPENING })
            assertEquals(Opcode.MOVE_OBJECT_FROM16, code[0].opcode)
            assertEquals("the argument goes into v0", listOf(0, argument), code[0].namedRegisters())
            assertEquals(Opcode.IGET_OBJECT, code[1].opcode)
            assertEquals(item, code[1].reference())
            assertEquals("v0's item is read into v0", listOf(0, 0), code[1].namedRegisters())
            assertEquals(Opcode.IF_EQZ, code[2].opcode)
            assertEquals("no item skips its media's read", listOf(0), code[2].namedRegisters())
            assertEquals("to the call", 4, (code[2] as OffsetInstruction).codeOffset)
            assertEquals(Opcode.IGET_OBJECT, code[added - 2].opcode)
            assertEquals(media, code[added - 2].reference())
            assertEquals("v0's media is read into v0", listOf(0, 0), code[added - 2].namedRegisters())
            assertEquals(Opcode.INVOKE_STATIC_RANGE, code[added - 1].opcode)
            assertEquals(OPENING, code[added - 1].reference())
            assertEquals("the hook reads only v0", listOf(0), code[added - 1].namedRegisters())
            val stock = original.filter { it.opcode != Opcode.NOP }
            val rest = code.drop(added).filter { it.opcode != Opcode.NOP }
            assertEquals("$added instructions come in front, nothing else", stock.size, rest.size)
            assertEquals(stock.map { Triple(it.opcode, it.reference(), it.namedRegisters()) },
                rest.map { Triple(it.opcode, it.reference(), it.namedRegisters()) })
        }

        /** The tab goes to the extension's [hook] first, in its own register, and then Instagram's [original] onResume runs as it was. */
        internal fun assertResumeHook(method: Method, original: List<Instruction>, hook: String = TAB_RESUMED) {
            val code = method.code()
            val self = method.implementation!!.registerCount - 1
            assertEquals(1, code.count { it.reference() == hook })
            assertEquals(Opcode.INVOKE_STATIC_RANGE, code[0].opcode)
            assertEquals(hook, code[0].reference())
            assertEquals("the hook reads only the tab, p0", listOf(self), code[0].namedRegisters())
            assertEquals("one instruction comes in front, nothing else", original.size + 1, code.size)
            assertEquals(original.map { Triple(it.opcode, it.reference(), it.namedRegisters()) },
                code.drop(1).map { Triple(it.opcode, it.reference(), it.namedRegisters()) })
        }

        /**
         * The posts grid goes to [GRID_RESUMED] right after its super.onResume(), in its own register,
         * and the rest of its [original] onResume runs as it was, whatever sits in front.
         */
        /**
         * The tile binder hands the extension its tile, p0, and the media of the item it binds, or
         * null for no item, read into v0 and v1 by five instructions in front, and then Instagram's
         * [original] code runs as it was (#689). Payload alignment nops are left out of the count.
         */
        internal fun assertTileHook(method: Method, original: List<Instruction>, media: String, hook: String = TILE_BOUND, at: Int = 0, front: Int = 5) {
            val code = method.code()
            val parameters = method.parameterTypes.map(Any::toString)
            val widths = parameters.map { if (it == "J" || it == "D") 2 else 1 }
            val self = method.implementation!!.registerCount - 1 - widths.sum()
            val item = self + 1 + widths.take(parameters.indexOf(media.substringBefore("->"))).sum()
            assertEquals(1, code.count { it.reference() == hook })
            assertEquals(listOf(Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_FROM16, Opcode.IF_EQZ, Opcode.IGET_OBJECT, Opcode.INVOKE_STATIC),
                code.drop(at).take(5).map { it.opcode })
            assertEquals("the tile goes into v0", listOf(0, self), code[at].namedRegisters())
            assertEquals("the item goes into v1", listOf(1, item), code[at + 1].namedRegisters())
            assertEquals("no item skips its read", listOf(1), code[at + 2].namedRegisters())
            assertEquals("to the call", 4, (code[at + 2] as OffsetInstruction).codeOffset)
            assertEquals(media, code[at + 3].reference())
            assertEquals("v1's media is read into v1", listOf(1, 1), code[at + 3].namedRegisters())
            assertEquals(hook, code[at + 4].reference())
            assertEquals("the hook reads v0 and v1", listOf(0, 1), code[at + 4].namedRegisters())
            val stock = original.filter { it.opcode != Opcode.NOP }
            val rest = code.drop(front).filter { it.opcode != Opcode.NOP }
            assertEquals("$front instructions come in front, nothing else", stock.size, rest.size)
            assertEquals(stock.map { Triple(it.opcode, it.reference(), it.namedRegisters()) },
                rest.map { Triple(it.opcode, it.reference(), it.namedRegisters()) })
        }

        internal fun assertGridHook(method: Method, original: List<Instruction>) {
            val code = method.code()
            val self = method.implementation!!.registerCount - 1
            assertEquals(1, code.count { it.reference() == GRID_RESUMED })
            val at = code.indexOfFirst { it.reference() == GRID_RESUMED }
            assertEquals(Opcode.INVOKE_STATIC_RANGE, code[at].opcode)
            assertEquals("the hook reads only the grid, p0", listOf(self), code[at].namedRegisters())
            assertEquals(Opcode.INVOKE_SUPER, code[at - 1].opcode)
            assertTrue("right after super.onResume(), not ${code[at - 1].reference()}", code[at - 1].reference()!!.endsWith("->onResume()V"))
            assertEquals("one instruction goes in, nothing else", original.size + 1, code.size)
            assertEquals(original.map { Triple(it.opcode, it.reference(), it.namedRegisters()) },
                code.filterIndexed { index, _ -> index != at }.map { Triple(it.opcode, it.reference(), it.namedRegisters()) })
        }

        /** The trial bridge casts to Media and calls the getter the patch wrote on it, which answers from the trial dict. */
        internal fun assertTrialBridge(stubs: Iterable<Method>) {
            val bridge = stubs.single { it.name == "activeTrial" }.code()
            assertEquals(listOf(Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
                bridge.take(4).map { it.opcode })
            assertEquals(MEDIA, bridge[0].reference())
            assertEquals("the getter written on Media", "$MEDIA->$ACTIVE_TRIAL_GETTER()Ljava/lang/Boolean;", bridge[1].reference())
        }

        /** What the patch names the getter it writes on Media for its held `media_type`. */
        internal const val MEDIA_TYPE_GETTER = "${HELD_GETTER_PREFIX}media_type"

        /** Media's own methods as they were, [before], with [written] the only getters the patch wrote on it. */
        internal fun assertMediaGains(media: Iterable<Method>, before: List<Pair<String, Any?>>, vararg written: String) {
            val names = before.map { it.first.substringAfter("->").substringBefore("(") }.toSet()
            assertEquals("the getters written on Media", written.toSet(), media.map { it.name }.filter { it !in names }.toSet())
            assertEquals("Media's own methods stay as they were", before, snapshot(media.filter { it.name !in written }))
        }

        /** The extension reads a reel's id through InstagramMedia.mediaId, since no 460 build keeps Media's getId name. */
        internal fun assertIdBridge(stubs: Iterable<Method>) {
            val bridge = stubs.single { it.name == "mediaId" }.code()
            assertEquals(listOf(Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
                bridge.take(4).map { it.opcode })
            assertEquals(MEDIA, bridge[0].reference())
            assertEquals("$MEDIA->getId()Ljava/lang/String;", bridge[1].reference())
        }

        internal fun snapshot(methods: Iterable<Method>) = methods.map { method ->
            method.toString() to method.code().map { Triple(it.opcode, it.reference(), it.namedRegisters()) }
        }

        internal fun Method.code() = implementation?.instructions?.toList().orEmpty()
        internal fun Instruction.reference() = (this as? ReferenceInstruction)?.reference?.toString()
    }
}

/**
 * Stand-ins for 460's profile opener (0HbZ.A02 on 386614099) and what it's handed, the reel's item
 * holding Media, Media with the trial dict its holder keeps, the Reels tab of a profile with the
 * classes between it and Fragment, and the extension.
 */
internal object ReelOriginFixture {
    private const val OBJECT = "Ljava/lang/Object;"
    const val OPENER = "LX/07FC;"
    const val DESTINATION = "LX/0Kxa;"
    const val TAB = "LX/091H;"
    /** The tab's own superclass, which the posts grid extends too (08Oy on 386614099), and the one between it and Fragment (07Yx). */
    const val BASE = "LX/08Oy;"
    const val FRAGMENT_BASE = "LX/07Yx;"

    fun classes(): List<ClassDef> = listOf(opener(), destination(), reelItem(), media(), tab(), clazz(BASE, FRAGMENT_BASE, emptyList()),
        clazz(FRAGMENT_BASE, FRAGMENT, emptyList()), fragment(), extension(), ExtensionDex.classDef(INSTAGRAM_MEDIA)) + trialClasses()

    /** [classes] with [replacement] in place of the class of its type. */
    fun with(replacement: ClassDef): List<ClassDef> = classes().map { if (it.type == replacement.type) replacement else it }

    /**
     * 460's opener: the two strings it's found by, then the read of the destination's item, [reads]
     * here, and the rest. v0 and v1 are its locals, p1 the destination.
     */
    fun opener(
        flags: Int = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
        parameters: List<String> = listOf(DESTINATION),
        registers: Int = 4,
        loop: Boolean = false,
        readsV0: Boolean = false,
        reads: String = "A01",
        twice: Boolean = false,
        lookup: Boolean = false,
    ): ClassDef {
        val argument = registers - 1
        val code = mutableListOf<Instruction>()
        if (readsV0) code += ImmutableInstruction12x(Opcode.MOVE_OBJECT, 1, 0)
        code += ImmutableInstruction11n(Opcode.CONST_4, 1, 0)
        code += ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(OPEN_PROFILE_PAGE))
        code += ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(SHORT_DRAMA_PROFILE))
        val type = if (reads == "A01") REEL_ITEM else MEDIA
        code += ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, argument, ImmutableFieldReference(DESTINATION, reads, type))
        // A goto back to the start, seven code units back.
        code += if (loop) ImmutableInstruction10t(Opcode.GOTO, -7) else ImmutableInstruction11x(Opcode.RETURN, 1)
        val methods = mutableListOf(method(OPENER, "A03", parameters, "Z", registers, code, flags))
        if (twice) methods += method(OPENER, "A04", listOf(DESTINATION), "Z", 4, listOf(
            ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(OPEN_PROFILE_PAGE)),
            ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(SHORT_DRAMA_PROFILE)),
            ImmutableInstruction11n(Opcode.CONST_4, 0, 0), ImmutableInstruction11x(Opcode.RETURN, 0)), flags)
        if (lookup) methods += method(OPENER, "A05", emptyList(), "V", 1, listOf(
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 0, 0, 0, 0, 0,
                ImmutableMethodReference("Landroid/view/View;", "getTransitionName", emptyList(), "Ljava/lang/String;")),
            ImmutableInstruction10x(Opcode.RETURN_VOID)), AccessFlags.PUBLIC.value)
        // Another method of the class, which the hook leaves alone.
        methods += method(OPENER, "A02", emptyList(), "V", 1, listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)), AccessFlags.PUBLIC.value)
        return clazz(OPENER, OBJECT, methods)
    }

    /**
     * What the opener is handed: [items] fields of the reel's item and, like 460's, a field beside
     * them of a class the app doesn't hold here.
     */
    fun destination(items: Int = 1): ClassDef = clazz(DESTINATION, OBJECT, emptyList(),
        listOf(field(DESTINATION, "A00", "LX/05e1;", AccessFlags.PUBLIC.value)) +
            (0 until items).map { field(DESTINATION, "A0${1 + it}", REEL_ITEM, AccessFlags.PUBLIC.value) })

    /** The reel's item the opener is handed, which holds the media. */
    const val REEL_ITEM = "LX/011g;"

    /** The reel's item, a class with [media] Media fields. */
    fun reelItem(mediaFlags: Int = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, media: Int = 1): ClassDef =
        clazz(REEL_ITEM, OBJECT, emptyList(), (0 until media).map { field(REEL_ITEM, "A0${"gh"[it]}", MEDIA, mediaFlags) })

    /** 460's Media holder (09a3 on 386614099) and its trial's status enum (0UGX). */
    const val HOLDER = "LX/09a3;"
    const val STATUS = "LX/0UGX;"

    /**
     * 460's Media (06xt on 386614099): its id getter, named getId() as the stand-ins name it, and no
     * getter of its own per field. Its static refresh A09 copies the tree into [HOLDER], one case per
     * field: [typeCases] of `media_type`, beside `original_media_type`, and the `clips_trial` dict
     * unless not [trial], each case asking Media's LiveTreeJNI by the field's hash.
     */
    fun media(getIdFlags: Int = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, typeCases: Int = 1, trial: Boolean = true): ClassDef {
        val getId = method(MEDIA, "getId", emptyList(), "Ljava/lang/String;", 1,
            listOf(ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("1_2")), ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0)),
            getIdFlags)
        val integers = List(typeCases) { "media_type" to "A5${"xw"[it]}" } + ("original_media_type" to "A5y")
        val cases = integers.joinToString("\n") { (key, held) ->
            """
                iget-object v3, p0, $MEDIA->A09:$HOLDER
                iget-object v2, p0, $MEDIA->A0A:$LIVE_TREE
                const v1, ${key.hashCode()}
                invoke-virtual { v2, v1 }, $LIVE_TREE->getOptionalIntValueByHashCode(I)Ljava/lang/Integer;
                move-result-object v1
                iput-object v1, v3, $HOLDER->$held:Ljava/lang/Integer;
            """.trimIndent()
        }
        val dict = if (!trial) "" else """
            iget-object v3, p0, $MEDIA->A09:$HOLDER
            iget-object v2, p0, $MEDIA->A0A:$LIVE_TREE
            const v1, ${TRIAL_KEY.hashCode()}
            const-class v0, $PANDO_TRIAL_DICT
            invoke-virtual { v2, v1, v0 }, $LIVE_TREE->getOptionalTreeValueByHashCode(ILjava/lang/Class;)Ljava/lang/Object;
            move-result-object v1
            check-cast v1, $TRIAL_DICT
            iput-object v1, v3, $HOLDER->A0Z:$TRIAL_DICT
        """.trimIndent()
        val refresh = smali(MEDIA, "A09", listOf(MEDIA, "[I"), "V", 6, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            listOf(cases, dict, "return-void").filter { it.isNotEmpty() }.joinToString("\n"))
        val fields = listOf(field(MEDIA, "A09", HOLDER, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value),
            field(MEDIA, "A0A", LIVE_TREE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value))
        return clazz(MEDIA, OBJECT, listOf(getId, refresh), fields)
    }

    private const val BOOLEAN = "Ljava/lang/Boolean;"

    /**
     * The holder's dict, [TRIAL_DICT], declaring its status getter DXd (unless not [declared]) beside
     * a Boolean one, the tree-backed class reading DXd by [statusKey]'s hash, the holder with the
     * fields Media's refresh fills, and the status enum building UNSET, ACTIVE by [active] and
     * GRADUATED in that order, as 460's 0UGX does on 386614099.
     */
    fun trialClasses(statusKey: String = "status", active: String = "active", declared: Boolean = true): List<ClassDef> {
        val abstract = AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value
        val dict = ImmutableClassDef(TRIAL_DICT, abstract or AccessFlags.INTERFACE.value, OBJECT, null, null, null, null,
            listOfNotNull(
                if (declared) ImmutableMethod(TRIAL_DICT, "DXd", emptyList(), STATUS, abstract, null, null, null) else null,
                ImmutableMethod(TRIAL_DICT, "EaB", emptyList(), BOOLEAN, abstract, null, null, null),
            ))
        val public = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        val pando = ImmutableClassDef(PANDO_TRIAL_DICT, public, OBJECT, listOf(TRIAL_DICT), null, null, null, listOf(
            smali(PANDO_TRIAL_DICT, "DXd", emptyList(), STATUS, 2, public, "const v0, ${statusKey.hashCode()}\nconst/4 v0, 0x0\nreturn-object v0"),
            smali(PANDO_TRIAL_DICT, "EaB", emptyList(), BOOLEAN, 2, public, "const v0, ${"is_revealed".hashCode()}\nconst/4 v0, 0x0\nreturn-object v0"),
        ))
        val constants = listOf("A05" to "UNSET_OR_UNRECOGNIZED_ENUM_VALUE", "A03" to active, "A04" to "graduated")
        val build = constants.withIndex().joinToString("\n") { (ordinal, constant) ->
            """
                const/4 v2, $ordinal
                const-string v1, "${constant.second}"
                const-string v0, "${constant.second.uppercase()}"
                new-instance v4, $STATUS
                invoke-direct { v4, v0, v2, v1 }, $STATUS-><init>(Ljava/lang/String;ILjava/lang/String;)V
                sput-object v4, $STATUS->${constant.first}:$STATUS
            """.trimIndent()
        }
        val status = clazz(STATUS, "Ljava/lang/Enum;", listOf(
            smali(STATUS, "<clinit>", emptyList(), "V", 6, AccessFlags.STATIC.value or AccessFlags.CONSTRUCTOR.value, "$build\nreturn-void"),
        ), constants.map { field(STATUS, it.first, STATUS, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value) })
        val held = listOf("A5w", "A5x", "A5y").map { field(HOLDER, it, "Ljava/lang/Integer;", AccessFlags.PUBLIC.value) } +
            field(HOLDER, "A0Z", TRIAL_DICT, AccessFlags.PUBLIC.value)
        return listOf(dict, pando, clazz(HOLDER, OBJECT, emptyList(), held), status)
    }

    /** A method of [type] whose code is [body], in smali. */
    private fun smali(type: String, name: String, parameters: List<String>, returns: String, registers: Int, flags: Int, body: String): Method {
        val method = MutableMethod(ImmutableMethod(type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
            ImmutableMethodImplementation(registers, emptyList(), null, null)))
        method.addInstructions(0, body.trimIndent())
        return ImmutableMethod.of(method)
    }

    /**
     * [classes] with what a photo reel's search needs too: 460's posts grid with the class between it
     * and the tab's own base, its posts tile binder and the item it binds, then [replacements] in
     * place of the classes of their types.
     */
    fun withPhotos(vararg replacements: ClassDef): List<ClassDef> =
        (classes() + postsGrid() + clazz(GRID_BASE, BASE, emptyList()) + cell() + item())
            .map { classDef -> replacements.firstOrNull { it.type == classDef.type } ?: classDef }

    /** 460's posts tile binder and the grid item it binds (094u and 092v on 386614099). */
    const val CELL = "LX/094u;"
    const val ITEM = "LX/092v;"

    /** What 460's tile binder takes, the grid item it binds seventh. */
    private val TILE_PARAMETERS = listOf("Lcom/instagram/common/session/UserSession;", "LX/0Hbo;", "LX/0Oh5;", "LX/0Oc3;", "LX/0Oc4;",
        "LX/04nO;", ITEM, "Ljava/lang/Float;", "Ljava/lang/String;", "Ljava/lang/String;", "Ljava/lang/String;", "Ljava/util/Map;",
        "F", "I", "I", "I", "Z", "Z", "Z", "Z")

    /**
     * 460's posts tile binder, 094u.A02 on 386614099: it names the tile's picture by [POSTS_TILE]
     * and its place, and reads the media of the item it binds, [reads] here. The item is p7, past
     * [locals] locals.
     */
    fun cell(
        locals: Int = 2,
        loop: Boolean = false,
        reads: String = "A01",
        flags: Int = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
    ): ClassDef {
        val registers = locals + 1 + TILE_PARAMETERS.size
        val type = if (reads == "A01") MEDIA else "LX/0AN6;"
        val code = listOf<Instruction>(
            ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(POSTS_TILE)),
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, locals + 7, ImmutableFieldReference(ITEM, reads, type)),
            // A goto back to the start, four code units back.
            if (loop) ImmutableInstruction10t(Opcode.GOTO, -4) else ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        return clazz(CELL, OBJECT, listOf(
            method(CELL, "A02", TILE_PARAMETERS, "V", registers, code, flags),
            // Another method of the class, which the hook leaves alone.
            method(CELL, "A00", emptyList(), "V", 1, listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)), AccessFlags.PUBLIC.value),
        ))
    }

    /** The posts grid's item: like 460's, its media between two other fields. */
    fun item(): ClassDef = clazz(ITEM, OBJECT, emptyList(), listOf(
        field(ITEM, "A00", "LX/0AN6;", AccessFlags.PUBLIC.value or AccessFlags.FINAL.value),
        field(ITEM, "A01", MEDIA, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value),
        field(ITEM, "A02", "LX/04sp;", AccessFlags.PUBLIC.value or AccessFlags.FINAL.value),
    ))

    /** The posts grid's own superclass, between it and the tab's base (0AuC on 386614099). */
    const val GRID_BASE = "LX/0AuC;"

    /**
     * 460's posts grid, ProfileMediaTabFragment: an onResume holding no string, only its trace
     * number handed to the trace's start, then its super call to the tab's base, an onCreate reading
     * which of the profile's grids it is, and its grid.
     */
    fun postsGrid(
        jumpPastSuper: Boolean = false,
        supers: Int = 1,
        key: Boolean = true,
        grids: List<Int> = listOf(AccessFlags.PUBLIC.value),
        superclass: String = GRID_BASE,
    ): ClassDef {
        val resume = mutableListOf<Instruction>(
            ImmutableInstruction31i(Opcode.CONST, 0, 0x421bb1cc),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 0, 0, 0, 0, 0, ImmutableMethodReference(TRACE, "A02", listOf("I"), "I")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
        )
        // A branch over the super calls to what follows them: two code units of its own, three each call.
        if (jumpPastSuper) resume += ImmutableInstruction21t(Opcode.IF_EQZ, 0, 2 + 3 * supers)
        repeat(supers) {
            resume += ImmutableInstruction35c(Opcode.INVOKE_SUPER, 1, 1, 0, 0, 0, 0, ImmutableMethodReference(BASE, "onResume", emptyList(), "V"))
        }
        resume += ImmutableInstruction10x(Opcode.RETURN_VOID)
        val create = listOfNotNull<Instruction>(
            if (key) ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(GRID_KEY)) else null,
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        val final = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        val methods = listOf(
            method(POSTS_GRID, "onResume", emptyList(), "V", 2, resume, final),
            method(POSTS_GRID, "onCreate", listOf(BUNDLE), "V", 3, create, final),
            // Another method of the same shape, which the hook leaves alone.
            method(POSTS_GRID, "onPause", emptyList(), "V", 1, listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)), final),
        )
        val fields = grids.mapIndexed { at, flags -> field(POSTS_GRID, if (at == 0) "recyclerView" else "A0$at", RECYCLER_VIEW, flags) } +
            field(POSTS_GRID, "A0G", "Ljava/lang/String;", AccessFlags.PUBLIC.value)
        return clazz(POSTS_GRID, superclass, methods, fields)
    }

    /** The trace class whose static A02 starts a method's trace from its number (02LU on 386614099). */
    private const val TRACE = "LX/02LU;"

    /**
     * 460's Reels tab, 091H on 386614099: its onResume starting its trace and loading its trace
     * name before its super call, its onCreate, its tile lookup and its grid.
     */
    fun tab(
        resumeName: String = "onResume",
        loop: Boolean = false,
        userKey: Boolean = true,
        transitionNames: Boolean = true,
        lookup: Boolean = true,
        grids: List<Int> = listOf(AccessFlags.PUBLIC.value),
    ): ClassDef {
        val resume = mutableListOf<Instruction>(
            ImmutableInstruction31i(Opcode.CONST, 0, 0x18829255),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 0, 0, 0, 0, 0, ImmutableMethodReference(TRACE, "A02", listOf("I"), "I")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 1),
            ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("ClipsProfileTabFragment.onResume")),
            ImmutableInstruction35c(Opcode.INVOKE_SUPER, 1, 2, 0, 0, 0, 0, ImmutableMethodReference(BASE, "onResume", emptyList(), "V")),
        )
        // A goto back to the start, twelve code units back.
        resume += if (loop) ImmutableInstruction10t(Opcode.GOTO, -12) else ImmutableInstruction10x(Opcode.RETURN_VOID)
        val create = listOfNotNull<Instruction>(
            ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("ClipsProfileTabFragment.onCreate")),
            if (userKey) ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(USER_KEY)) else null,
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        val find = listOfNotNull<Instruction>(
            if (transitionNames) ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 0, 0, 0, 0, 0,
                ImmutableMethodReference("Landroid/view/View;", "getTransitionName", emptyList(), "Ljava/lang/String;")) else null,
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        val final = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        val methods = listOfNotNull(
            method(TAB, resumeName, emptyList(), "V", 3, resume, final),
            method(TAB, "onCreate", listOf(BUNDLE), "V", 3, create, final),
            if (lookup) method(TAB, "FrH", listOf("Ljava/util/List;", "Ljava/util/Map;"), "V", 3, find, final) else null,
            // Another method of the same shape, which the hook leaves alone.
            method(TAB, "onPause", emptyList(), "V", 1, listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)), final),
        )
        val fields = grids.mapIndexed { at, flags -> field(TAB, "A0${1 + at}", RECYCLER_VIEW, flags) } +
            field(TAB, "A0B", "Ljava/lang/String;", AccessFlags.PUBLIC.value)
        return clazz(TAB, BASE, methods, fields)
    }

    fun fragment(leaveOut: String? = null): ClassDef = clazz(FRAGMENT, OBJECT,
        listOf("getActivity" to FRAGMENT_ACTIVITY, "getArguments" to BUNDLE, "isResumed" to "Z").filter { it.first != leaveOut }
            .map { (name, returns) ->
                method(FRAGMENT, name, emptyList(), returns, 2, listOf(ImmutableInstruction11n(Opcode.CONST_4, 0, 0),
                    if (returns == "Z") ImmutableInstruction11x(Opcode.RETURN, 0) else ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0)),
                    AccessFlags.PUBLIC.value or AccessFlags.FINAL.value)
            })

    fun extension(leaveOut: String? = null): ClassDef = clazz(REEL_ORIGIN, OBJECT,
        listOf("opening" to 1, "reelsTabResumed" to 1, "postsGridResumed" to 1, "postsTileBound" to 2)
            .filter { it.first != leaveOut }
            .map { (name, arguments) -> method(REEL_ORIGIN, name, List(arguments) { OBJECT }, "V", arguments,
                listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)), AccessFlags.PUBLIC.value or AccessFlags.STATIC.value) })

    fun clazz(type: String, superclass: String, methods: List<Method>, fields: List<Field> = emptyList()): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value, superclass, null, null, null, fields, methods)

    fun field(type: String, name: String, fieldType: String, flags: Int): Field =
        ImmutableField(type, name, fieldType, flags, null, null, null)

    fun method(type: String, name: String, parameters: List<String>, returns: String, registers: Int, code: List<Instruction>, flags: Int): Method =
        ImmutableMethod(type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
            ImmutableMethodImplementation(registers, code, null, null))
}
