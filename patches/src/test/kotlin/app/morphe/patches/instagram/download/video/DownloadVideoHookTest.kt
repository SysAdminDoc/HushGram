/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.download.video

import app.morphe.patches.instagram.misc.extension.heldFieldIn
import app.morphe.patches.instagram.misc.extension.parameterRegisterNumber
import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.download.IMAGE_INFO
import app.morphe.patches.instagram.download.IMAGE_URL
import app.morphe.patches.instagram.download.INSTAGRAM_MEDIA
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as MEDIA
import app.morphe.patches.instagram.download.PANDO_IMAGE_INFO
import app.morphe.patches.instagram.download.PANDO_VIDEO_VERSION
import app.morphe.patches.instagram.misc.extension.NAMED_USER as USER
import app.morphe.patches.instagram.download.VIDEO_VERSION
import app.morphe.patches.instagram.download.reel.BLOCK_HELPER_ANCHOR
import app.morphe.patches.instagram.download.reel.DOWNLOAD
import app.morphe.patches.instagram.download.reel.ELIGIBILITY_PATH
import app.morphe.patches.instagram.download.reel.OPTION
import app.morphe.patches.instagram.download.reel.anchoredClasses
import app.morphe.patches.instagram.download.reel.downloadCheckIn
import app.morphe.patches.instagram.download.reel.ROW_ICON
import app.morphe.patches.instagram.feed.hold.SPEED_RESET_TAG
import app.morphe.patches.instagram.feed.suggested.HideRowAsserts
import app.morphe.patches.instagram.feed.suggested.ALLOW_HIDE
import app.morphe.patches.instagram.feed.suggested.OFFER_HIDE
import app.morphe.patches.instagram.feed.suggested.hideAccountRowOrWarn
import app.morphe.patches.instagram.misc.extension.originalName
import app.morphe.patches.instagram.share.REPOSTS_FEED_UFI
import app.morphe.patches.instagram.share.REPOSTS_UFI_ICON_ID
import app.morphe.patches.instagram.share.findFeedUfiSite
import app.morphe.patches.instagram.share.hideFeedUfi
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.value.ImmutableStringEncodedValue
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA_HELPERS as MEDIA_EXT

class DownloadVideoHookTest {
    private val helper = "Lfixture/FeedMenu;"
    private val lambda = "Lfixture/MergedLambda;"
    private val util = "Lfixture/DownloadUtil;"
    private val session = "Lcom/instagram/common/session/UserSession;"
    private val activity = "Landroidx/fragment/app/FragmentActivity;"
    private val checked = "Lfixture/Checked;"
    private val check = "$util->A08($session$checked)Z"
    private val flag = "Lfixture/MobileConfig;->A1A(Ljava/lang/Object;J)Z"
    private val sheet = "$util->A0B(${session}Z)Z"
    private val state = "Lfixture/State;"
    private val kind = "Lfixture/Kind;"
    private val logger = "Lfixture/Logger;"
    private val contextType = "Landroid/content/Context;"
    private val mine = "Lfixture/Owner;->mine(Ljava/lang/Object;)Z"
    private val adder = "$state->A00($kind$OPTION$state${logger}Ljava/lang/CharSequence;Ljava/util/ArrayList;Z)V"
    private val rowType = "Lfixture/Row;"
    private val fenceType = "Lredex/${'$'}StoreFenceHelper;"
    private val fence = "$fenceType->DUMMY_VOLATILE:I"
    private val listAdd = "Ljava/util/AbstractCollection;->add(Ljava/lang/Object;)Z"
    private val helperField = "$lambda->helper:Ljava/lang/Object;"

    /** The builder's p0, its lambda: the last of its 15 registers. */
    private val lambdaRegister = 14
    private val shortMenu = "Lfixture/ShortMenu;"
    private val itemState = "Lfixture/ItemState;"
    private val pager = "Lfixture/Pager;"
    private val elsewhere = "Lfixture/Elsewhere;"
    private val pageLookup = "$MEDIA_EXT->A0Q($MEDIA" + "I)$MEDIA"
    private val outline = "Lfixture/Outlined;"

    /** The hooks the patch writes are in the extension the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        for (hook in listOf(OFFER_VIDEO, SAVE_VIDEO, ALLOW_VIDEO, OFFER_ALL, SAVE_ALL, ALL_OPTION, OWN_POST, OFFER_PLAYER, PLAYER_OPTION, PLAY_VIDEO,
            OFFER_DETAILS, DETAILS_OPTION, SHOW_DETAILS, OFFER_COVER, COVER_OPTION, SAVE_COVER, CHOOSE_OPTION, CHOOSE_PAGES,
            OFFER_LOOP, LOOP_OPTION, TOGGLE_LOOP,
            OFFER_POST_ROWS, POST_BLOCK_OPTION, BLOCK_POST, POST_SPEED_OPTION, PICK_POST_SPEED, POST_COPY_TEXT_OPTION, COPY_POST_TEXT,
            FEED_PLAYER_MADE, RESTING_SPEED)) {
            val declared = ExtensionDex.classDef(hook.substringBefore("->")).methods
                .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
                .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    /**
     * Anyone else's rows start with offer(), handed the menu's helper, read off the builder's lambda
     * into a free register, and the row list, and the jump that went to those rows goes to the read.
     * Your own rows are as Instagram builds them.
     */
    @Test
    fun anyoneElsesRowsStartWithOffer() {
        val context = PatchContexts.of(classes())

        offerDownloadOnEveryVideo()

        val code = context.method(lambda, "invoke").code()
        val offer = code.indexOfFirst { it.referenceText() == OFFER_VIDEO }
        val call = code[offer] as Instruction35c
        assertHelperRead(code, offer, call.registerC)
        assertEquals("offer()'s rows", 3, call.registerD)
        assertEquals("anyone else's first row follows", "$state->other:Ljava/lang/Object;", code[offer + 1].referenceText())
        val owner = code.indexOfFirst { it.referenceText() == mine }
        assertEquals("the owner check's jump", offer - 2, code.target(owner + 2))
        assertEquals("nine separate actions in the builder", 9, code.count { it.referenceText()?.startsWith("Lapp/hushgram/") == true })
    }

    /**
     * Block and Playback speed in a feed post's menu (#743) answer their own taps ahead of the rest of
     * the handler. Anything else tapped falls through to it, untouched.
     */
    @Test
    fun theFeedPostRowsAnswerTheirTapsFirst() {
        val context = PatchContexts.of(postRowClasses())
        val page = offerDownloadOnEveryVideo()
        val before = context.method(helper, "A09").code()

        addFeedPostRows(page)

        val code = context.method(helper, "A09").code()
        assertEquals("the tapped option, p1 of 42 registers", 41, (code[0] as TwoRegisterInstruction).registerB)
        assertEquals("Block is asked about first", POST_BLOCK_OPTION, code[1].referenceText())
        assertEquals("no Block row goes on to Playback speed", 10, code.target(3))
        assertEquals("another row goes on to Playback speed", 10, code.target(4))
        assertEquals("the menu", 40, (code[5] as TwoRegisterInstruction).registerB)
        assertEquals("the post", "$helper->A01($helper)$MEDIA", code[6].referenceText())
        assertEquals(BLOCK_POST, code[8].referenceText())
        assertEquals("the post, then the menu", listOf(1, 0), (code[8] as Instruction35c).let { listOf(it.registerC, it.registerD) })
        assertEquals("a Block tap ends there", Opcode.RETURN_VOID, code[9].opcode)

        assertEquals(POST_SPEED_OPTION, code[10].referenceText())
        assertEquals("no speed row goes on to Copy text", 21, code.target(12))
        assertEquals("another row goes on to Copy text", 21, code.target(13))
        assertEquals("the post", "$helper->A01($helper)$MEDIA", code[15].referenceText())
        assertEquals("the activity", "$helper->activity:$activity", code[17].referenceText())
        assertEquals("the feed state", page.menuState.toString(), code[18].referenceText())
        assertEquals(PICK_POST_SPEED, code[19].referenceText())
        assertEquals("the post, the feed state, the activity", listOf(1, 0, 2),
            (code[19] as Instruction35c).let { listOf(it.registerC, it.registerD, it.registerE) })
        assertEquals("a speed tap ends there", Opcode.RETURN_VOID, code[20].opcode)

        // #1119: Copy text, after Playback speed, with the same three values.
        assertEquals(POST_COPY_TEXT_OPTION, code[21].referenceText())
        assertEquals("no Copy text row goes on to the handler", 32, code.target(23))
        assertEquals("another row goes on to the handler", 32, code.target(24))
        assertEquals("the post", "$helper->A01($helper)$MEDIA", code[26].referenceText())
        assertEquals("the activity", "$helper->activity:$activity", code[28].referenceText())
        assertEquals("the feed state", page.menuState.toString(), code[29].referenceText())
        assertEquals(COPY_POST_TEXT, code[30].referenceText())
        assertEquals("the post, the feed state, the activity", listOf(1, 0, 2),
            (code[30] as Instruction35c).let { listOf(it.registerC, it.registerD, it.registerE) })
        assertEquals("a Copy text tap ends there", Opcode.RETURN_VOID, code[31].opcode)
        assertEquals("the handler is as it was", before.map { it.opcode to it.referenceText() }, code.drop(32).map { it.opcode to it.referenceText() })
    }

    /** The bridges go through Instagram's own block sheet and the player its hold for 2x sets. */
    @Test
    fun theFeedPostRowsBridgesReachInstagram() {
        val context = PatchContexts.of(postRowClasses())

        addFeedPostRows(offerDownloadOnEveryVideo())

        fun references(name: String) = context.method(FEED_POST_ROWS, name).code().mapNotNull { it.referenceText() }
        assertEquals("Block can open", 1, blockReady(context))
        assertEquals(
            listOf(helper, USER, "$blockSheet->INSTANCE:$blockSheet", "$helper->activity:$activity", "$helper->session:$session", blockOpen),
            references("blockRun"),
        )
        assertEquals(listOf(feedSpeed, "$feedSpeed->function:$functionZero", "$functionZero->invoke()Ljava/lang/Object;"), references("managerRun"))
        assertEquals(
            "the record's post, and only when it's a post",
            listOf(feedManager, "$feedManager->playback:$feedRecord", "$feedRecordBase->post:Ljava/lang/Object;", MEDIA),
            references("mediaRun"),
        )
        assertEquals(listOf(feedManager, "$feedManager->player:$feedPlayer", "$feedPlayer->engine:$feedEngine"), references("playerRun"))
        assertEquals(listOf(feedEngine, "$feedEngine->A0U(F)V"), references("speedRun"))
        assertEquals(listOf(feedManager, "$feedManager->playback:$feedRecord"), references("playbackRun"))
        val made = context.method(feedSpeed, "<init>").code()
        assertEquals("the extension hears of each controller as it's finished", FEED_PLAYER_MADE, made[made.size - 2].referenceText())
        assertEquals(Opcode.RETURN_VOID, made.last().opcode)
    }

    /** A row this build can't support stays away by itself. The other row and Download any video go on. */
    @Test
    fun aFeedPostRowThatCantWorkIsLeftOutAlone() {
        val noSession = PatchContexts.of(postRowClasses(menuSession = false))
        addFeedPostRows(offerDownloadOnEveryVideo())
        assertEquals("no session, no Block", 0, blockReady(noSession))
        assertEquals("Playback speed still works", Opcode.CHECK_CAST, noSession.method(FEED_POST_ROWS, "speedRun").code().first().opcode)

        val noPlayer = PatchContexts.of(postRowClasses(player = false))
        addFeedPostRows(offerDownloadOnEveryVideo())
        assertEquals("Block still works", 1, blockReady(noPlayer))
        assertTrue("no player, no Playback speed", noPlayer.method(FEED_POST_ROWS, "managerRun").code().none { it.opcode == Opcode.CHECK_CAST })

        val neither = PatchContexts.of(postRowClasses(sheet = false, player = false))
        addFeedPostRows(offerDownloadOnEveryVideo())
        assertEquals("no sheet, no Block", 0, blockReady(neither))
        assertEquals("the rest of the handler is still there", 1, neither.method(helper, "A09").code().count { it.referenceText() == SAVE_VIDEO })
    }

    /**
     * Which post the feed's player has loaded is read the way the manager's own getter reads it: the manager's record,
     * then the record's post. A manager whose getter is missing, is one of two, reads two records or reads no post off
     * its record leaves Playback speed out, and the hold for 2x stays as it was.
     */
    @Test
    fun aManagerThatDoesntSayWhatItLoadedLeavesPlaybackSpeedOut() {
        for (loaded in listOf("no getter", "two getters", "two records", "no post")) {
            val context = PatchContexts.of(postRowClasses(loaded = loaded))
            assertEquals("$loaded: no feed player", null, findFeedPlayer())
            val before = context.method(feedSpeed, "A01").code().map { it.opcode to it.referenceText() }

            addFeedPostRows(offerDownloadOnEveryVideo())

            assertTrue("$loaded: no Playback speed", context.method(FEED_POST_ROWS, "managerRun").code().none { it.opcode == Opcode.CHECK_CAST })
            assertTrue("$loaded: nothing reads a post", context.method(FEED_POST_ROWS, "mediaRun").code().none { it.opcode == Opcode.IGET_OBJECT })
            assertEquals("$loaded: the hold is untouched", before, context.method(feedSpeed, "A01").code().map { it.opcode to it.referenceText() })
            assertEquals("$loaded: Block still works", 1, blockReady(context))
        }
    }

    /** The end of a hold for 2x asks the extension what speed to go back to, so a picked speed survives the hold. */
    @Test
    fun theEndOfAHoldAsksWhatSpeedToGoBackTo() {
        val context = PatchContexts.of(postRowClasses())

        addFeedPostRows(offerDownloadOnEveryVideo())

        val code = context.method(feedSpeed, "A01").code()
        val set = code.indexOfFirst { it.referenceText() == "$feedEngine->A0U(F)V" }
        assertEquals(RESTING_SPEED, code[set - 2].referenceText())
        assertEquals("the controller, p0 of 4 registers, then the speed", listOf(2, 1),
            (code[set - 2] as Instruction35c).let { listOf(it.registerC, it.registerD) })
        assertEquals(Opcode.MOVE_RESULT, code[set - 1].opcode)
        assertEquals("the answer is what gets set", 1, (code[set - 1] as OneRegisterInstruction).registerA)
    }

    /**
     * Something jumping onto the speed's call would skip the question, and a controller overwritten by then
     * would answer for the wrong thing. Either way Playback speed stays out and the hold is left as it is.
     */
    @Test
    fun anEndOfAHoldThatCantAskLeavesPlaybackSpeedOut() {
        for (beforeSet in listOf("goto :set\n:set", "const/4 p0, 0x0")) {
            val context = PatchContexts.of(postRowClasses(beforeSet = beforeSet))
            val before = context.method(feedSpeed, "A01").code().map { it.opcode to it.referenceText() }

            addFeedPostRows(offerDownloadOnEveryVideo())

            assertTrue("$beforeSet: no Playback speed", context.method(FEED_POST_ROWS, "managerRun").code().none { it.opcode == Opcode.CHECK_CAST })
            assertEquals("$beforeSet: the hold is untouched", before, context.method(feedSpeed, "A01").code().map { it.opcode to it.referenceText() })
        }
    }

    private fun blockReady(context: BytecodePatchContext) =
        (context.method(FEED_POST_ROWS, "blockReady").code().first() as NarrowLiteralInstruction).narrowLiteral

    /**
     * Your own post's download check hands its answer and the menu's helper to ownPost(), which
     * answers in the same register before the branch to the Download row reads it (#57). From 455
     * the check is handed a wrapper the builder makes, not the post, so the helper answers the post.
     */
    @Test
    fun yourOwnPostsCheckAsksOwnPost() {
        val context = PatchContexts.of(classes())

        offerDownloadOnEveryVideo()

        val code = context.method(lambda, "invoke").code()
        val checked = code.indexOfFirst { it.referenceText() == check }
        assertEquals("the check's answer", Opcode.MOVE_RESULT, code[checked + 1].opcode)
        val own = code[checked + 4] as Instruction35c
        assertEquals(OWN_POST, own.referenceText())
        assertEquals("ownPost()'s answer", 1, own.registerC)
        assertHelperRead(code, checked + 4, own.registerD)
        assertEquals(Opcode.MOVE_RESULT, code[checked + 5].opcode)
        assertEquals("the answer goes back where the branch reads it", 1, (code[checked + 5] as OneRegisterInstruction).registerA)
        assertEquals("the branch to the Download row", Opcode.IF_EQZ, code[checked + 6].opcode)
        assertEquals("one ownPost() call", 1, code.count { it.referenceText() == OWN_POST })
    }

    /**
     * Past the check's yes, the builder state's flag that sends Instagram's download to the share
     * sheet goes to ownPostRow() with the menu's helper, and its answer goes back where the branch
     * to the Download row reads it (#57).
     */
    @Test
    fun yourOwnPostsShareSheetFlagAsksOwnPostRow() {
        val context = PatchContexts.of(classes())

        offerDownloadOnEveryVideo()

        val code = context.method(lambda, "invoke").code()
        val flagged = code.indexOfFirst { it.referenceText() == "$state->flagged:Z" }
        val row = code[flagged + 3] as Instruction35c
        assertEquals(OWN_POST_ROW, row.referenceText())
        assertEquals("ownPostRow()'s flag", 1, row.registerC)
        assertHelperRead(code, flagged + 3, row.registerD)
        assertEquals(Opcode.MOVE_RESULT, code[flagged + 4].opcode)
        assertEquals("the answer goes back where the branch reads it", 1, (code[flagged + 4] as OneRegisterInstruction).registerA)
        val branch = flagged + 6
        assertEquals("the branch to the Download row", Opcode.IF_EQZ, code[branch].opcode)
        assertEquals(DOWNLOAD, code[code.target(branch)].referenceText())
        assertEquals("one ownPostRow() call", 1, code.count { it.referenceText() == OWN_POST_ROW })
    }

    /** A builder reading the helper out of two fields of its lambda, or out of one that isn't final, fails before anything changes. */
    @Test
    fun aHelperItCantReadAgainFailsBeforeAnythingChanges() {
        for ((case, classes) in listOf(
            "out of 2 fields" to classes(helperFields = 2),
            "isn't a final field" to classes(helperFieldFinal = false),
        )) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(case, PatchException::class.java) { offerDownloadOnEveryVideo() }
            assertTrue(failure.message!!, failure.message!!.contains(case))
            assertUntouched(context)
        }
    }

    /** A row the adder makes in a way the patch's own rows can't copy fails before anything changes. */
    @Test
    fun aRowItCantCopyFailsBeforeAnythingChanges() {
        for ((case, classes) in listOf(
            "isn't public with public fields" to classes(rowPublic = false),
            "isn't a constant" to classes(fenceConstant = false),
        )) {
            val context = PatchContexts.of(classes)
            val failure = assertThrows(case, PatchException::class.java) { offerDownloadOnEveryVideo() }
            assertTrue(failure.message!!, failure.message!!.contains(case))
            assertUntouched(context)
        }
    }

    /** A flag whose 0 doesn't lead to the Download row isn't the one that moves it, and nothing changes. */
    @Test
    fun aShareSheetFlagThatSkipsTheRowFailsBeforeAnythingChanges() {
        val context = PatchContexts.of(classes(flagSkipsRow = true))
        val failure = assertThrows(PatchException::class.java) { offerDownloadOnEveryVideo() }
        assertTrue(failure.message!!, failure.message!!.contains("doesn't lead to the Download row"))
        assertUntouched(context)
    }

    /**
     * From 456 the Download row runs straight on into the rest of your own post's rows, and the
     * flag goes through the share sheet's check, whose yes skips the row. offer() still starts
     * anyone else's rows, where the jump before the download check lands, and ownPostRow() answers
     * in the flag's register before the check takes it (#57).
     */
    @Test
    fun anInlineRowStillGetsEveryHook() {
        val context = PatchContexts.of(classes(inlineRow = true))

        offerDownloadOnEveryVideo()

        val code = context.method(lambda, "invoke").code()
        val offer = code.indexOfFirst { it.referenceText() == OFFER_VIDEO }
        assertEquals("anyone else's first row follows", "$state->other:Ljava/lang/Object;", code[offer + 1].referenceText())
        val owner = code.indexOfFirst { it.referenceText() == mine }
        assertEquals("the owner check's jump", offer - 2, code.target(owner + 2))
        assertEquals("one ownPost() call", 1, code.count { it.referenceText() == OWN_POST })
        val flagged = code.indexOfFirst { it.referenceText() == "$state->flagged:Z" }
        val row = code[flagged + 3] as Instruction35c
        assertEquals(OWN_POST_ROW, row.referenceText())
        assertEquals("ownPostRow()'s flag", 1, row.registerC)
        assertHelperRead(code, flagged + 3, row.registerD)
        assertEquals("the answer goes back where the check reads it", 1, (code[flagged + 4] as OneRegisterInstruction).registerA)
        val asked = code[flagged + 5] as Instruction35c
        assertEquals("then the share sheet's check", sheet, asked.referenceText())
        assertEquals("handed the answer", 1, asked.registerD)
        assertEquals("whose no runs into the row", DOWNLOAD, code[flagged + 8].referenceText())
        assertEquals("nine separate actions in the builder", 9, code.count { it.referenceText()?.startsWith("Lapp/hushgram/") == true })
    }

    /**
     * 457's x86_64 386314286 inlines the share sheet's check: a 0 flag jumps to a skip past the row on
     * a register set to 0 right before, which runs on into the row. ownPostRow() still answers in the
     * flag's register right after it's read (#57).
     */
    @Test
    fun anInlinedShareSheetCheckStillLeadsToTheRow() {
        val context = PatchContexts.of(classes(inlinedSheet = true))

        offerDownloadOnEveryVideo()

        val code = context.method(lambda, "invoke").code()
        val flagged = code.indexOfFirst { it.referenceText() == "$state->flagged:Z" }
        val row = code[flagged + 3] as Instruction35c
        assertEquals(OWN_POST_ROW, row.referenceText())
        assertEquals("ownPostRow()'s flag", 1, row.registerC)
        assertHelperRead(code, flagged + 3, row.registerD)
        assertEquals("the answer goes back where the branch reads it", 1, (code[flagged + 4] as OneRegisterInstruction).registerA)
        val branch = (flagged + 5 until code.size).first { code[it].opcode == Opcode.IF_EQZ }
        assertEquals("the branch reads the answer", 1, (code[branch] as OneRegisterInstruction).registerA)
        val skip = code.target(branch)
        assertEquals("a 0 lands on the skip", Opcode.IF_NEZ, code[skip].opcode)
        assertEquals("which runs on into the row", DOWNLOAD, code[skip + 1].referenceText())
        assertEquals("one ownPost() call", 1, code.count { it.referenceText() == OWN_POST })
        assertEquals("one ownPostRow() call", 1, code.count { it.referenceText() == OWN_POST_ROW })
    }

    /** An inlined check whose skip is set before the branch skips the row on a 0 too, and nothing changes. */
    @Test
    fun anInlinedShareSheetCheckThatSkipsTheRowFailsBeforeAnythingChanges() {
        val context = PatchContexts.of(classes(inlinedSheet = true, flagSkipsRow = true))
        val failure = assertThrows(PatchException::class.java) { offerDownloadOnEveryVideo() }
        assertTrue(failure.message!!, failure.message!!.contains("doesn't lead to the Download row"))
        assertUntouched(context)
    }

    /** A share sheet check that doesn't answer no on a 0 flag would hide the row the hook keeps, and nothing changes. */
    @Test
    fun aShareSheetCheckThatAsksFirstFailsBeforeAnythingChanges() {
        val context = PatchContexts.of(classes(inlineRow = true, sheetNoOnANo = false))
        val failure = assertThrows(PatchException::class.java) { offerDownloadOnEveryVideo() }
        assertTrue(failure.message!!, failure.message!!.contains("doesn't lead to the Download row"))
        assertUntouched(context)
    }

    /**
     * In a merged lambda (456's armv7 and x86 builds) the other cases come first, and their jumps
     * go past the row too. Anyone else's rows still start where the owner check skips to, the last
     * of those jumps before the download check.
     */
    @Test
    fun anEarlierJumpPastAnInlineRowIsntTheOwnerCheck() {
        val context = PatchContexts.of(classes(inlineRow = true, earlyExit = true))

        offerDownloadOnEveryVideo()

        val code = context.method(lambda, "invoke").code()
        val offer = code.indexOfFirst { it.referenceText() == OFFER_VIDEO }
        assertEquals("anyone else's first row follows", "$state->other:Ljava/lang/Object;", code[offer + 1].referenceText())
        val owner = code.indexOfFirst { it.referenceText() == mine }
        assertEquals("the owner check's jump", offer - 2, code.target(owner + 2))
        assertEquals("the early jump still ends the builder", Opcode.RETURN_OBJECT, code[code.target(code.indexOfFirst { it.opcode == Opcode.IF_EQZ })].opcode)
    }

    /**
     * The row bridge makes Instagram's Download row the way the builder's adder does, without the
     * adder's logging: the row with Download as its option, the label read by its resource id through
     * the builder state's context, the row kind and a false flag, then the adder's static write and its
     * add to the list. The menu it's handed is the helper, which keeps the builder's state. The post
     * bridge asks the helper's getter.
     */
    @Test
    fun theBridgesAddInstagramsDownloadRow() {
        val context = PatchContexts.of(classes())

        offerDownloadOnEveryVideo()

        val bridge = context.method(INSTAGRAM_MEDIA, "addDownloadRow")
        assertEquals("registers", 6, bridge.implementation!!.registerCount)
        val code = bridge.code()
        assertEquals("the row", rowType, code.first().referenceText())
        assertEquals(Opcode.NEW_INSTANCE, code.first().opcode)
        assertEquals("made as the adder makes it", "Ljava/lang/Object;-><init>()V", code[1].referenceText())
        assertEquals(listOf(DOWNLOAD, "$kind->A05:$kind"), code.filter { it.opcode == Opcode.SGET_OBJECT }.map { it.referenceText() })
        assertEquals("the state, then its context", listOf("$helper->rows:$state", "$state->context:$contextType"),
            code.filter { it.opcode == Opcode.IGET_OBJECT }.map { it.referenceText() })
        assertEquals("the label", 0x7f131703, code.filterIsInstance<NarrowLiteralInstruction>().single { it.narrowLiteral != 0 }.narrowLiteral)
        assertEquals("the row's fields", listOf("$rowType->option:$OPTION", "$rowType->label:Ljava/lang/CharSequence;", "$rowType->kind:$kind", "$rowType->flag:Z"),
            code.filter { it.opcode == Opcode.IPUT_OBJECT || it.opcode == Opcode.IPUT_BOOLEAN }.map { it.referenceText() })
        assertEquals("the adder's static write", fence, code.single { it.opcode == Opcode.SPUT }.referenceText())
        val add = code.single { it.referenceText() == listAdd } as Instruction35c
        assertEquals(Opcode.INVOKE_VIRTUAL, add.opcode)
        assertEquals("the row put on the list", listOf(5, 1), listOf(add.registerC, add.registerD))
        assertTrue("nothing static called", code.none { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE })
        assertEquals(Opcode.RETURN_VOID, code.last().opcode)

        val media = context.method(INSTAGRAM_MEDIA, "feedMenuMedia").code()
        assertEquals(listOf(Opcode.CHECK_CAST, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT), media.take(4).map { it.opcode })
        assertEquals(helper, media[0].referenceText())
        assertEquals("the getter that reads the post", "$helper->A01($helper)$MEDIA", media[1].referenceText())
    }

    /**
     * The carousel bridges read the post's feed state off the menu's helper, the page that state
     * keeps (the field most calls to the page lookup are handed) and a Media's pages.
     */
    @Test
    fun theCarouselBridgesReadThePageOnScreen() {
        val context = PatchContexts.of(classes())

        offerDownloadOnEveryVideo()

        val item = context.method(INSTAGRAM_MEDIA, "feedMenuItemState").code()
        assertEquals(listOf(Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.RETURN_OBJECT), item.take(3).map { it.opcode })
        assertEquals("$helper->item:$itemState", item[1].referenceText())
        val index = context.method(INSTAGRAM_MEDIA, "carouselIndex").code()
        assertEquals(listOf(Opcode.CHECK_CAST, Opcode.IGET, Opcode.RETURN), index.take(3).map { it.opcode })
        assertEquals(itemState, index[0].referenceText())
        assertEquals("the page, not the field read less often", "$itemState->page:I", index[1].referenceText())
        val pages = context.method(INSTAGRAM_MEDIA, "carouselMedia").code()
        assertEquals(listOf(Opcode.CHECK_CAST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT), pages.take(4).map { it.opcode })
        assertEquals("$MEDIA->A8k()Ljava/util/List;", pages[1].referenceText())
    }

    /** A photo post's picture is read through the same bridges Download stories writes. */
    @Test
    fun thePictureBridgesAreWritten() {
        val context = PatchContexts.of(classes())

        offerDownloadOnEveryVideo()

        assertEquals("$MEDIA->A3F()$IMAGE_INFO", context.method(INSTAGRAM_MEDIA, "imageVersions").code()[1].referenceText())
        assertEquals("$IMAGE_INFO->Bd1()Ljava/util/List;", context.method(INSTAGRAM_MEDIA, "imageCandidates").code()[1].referenceText())
        assertEquals("$IMAGE_URL->getWidth()I", context.method(INSTAGRAM_MEDIA, "candidateWidth").code()[1].referenceText())
    }

    /** A build whose caption can't be told still gets Download and Details, without Copy caption's bridges. */
    @Test
    fun aCaptionItCantFindLeavesItsBridgesUnwritten() {
        val context = PatchContexts.of(classes())

        offerDownloadOnEveryVideo()

        for (name in listOf("caption", "captionText")) {
            assertEquals(name, Opcode.CONST_4, context.method(INSTAGRAM_MEDIA, name).code().first().opcode)
        }
        assertEquals(Opcode.CHECK_CAST, context.method(INSTAGRAM_MEDIA, "videoVersions").code().first().opcode)
    }

    /**
     * A tap on Download asks save() first, with the post, the post's feed state and the menu's
     * activity; any other option goes on.
     */
    @Test
    fun theHandlerAsksSaveFirst() {
        val context = PatchContexts.of(classes())

        offerDownloadOnEveryVideo()

        val code = context.method(helper, "A09").code().drop(55)
        assertEquals(
            listOf(
                Opcode.MOVE_OBJECT_FROM16, Opcode.SGET_OBJECT, Opcode.IF_NE, Opcode.MOVE_OBJECT_FROM16, Opcode.INVOKE_STATIC,
                Opcode.MOVE_RESULT_OBJECT, Opcode.IGET_OBJECT, Opcode.IGET_OBJECT, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT,
                Opcode.IF_EQZ, Opcode.RETURN_VOID,
            ),
            code.take(12).map { it.opcode },
        )
        assertEquals(DOWNLOAD, code[1].referenceText())
        assertEquals("the getter that reads the post", "$helper->A01($helper)$MEDIA", code[4].referenceText())
        assertEquals("$helper->activity:$activity", code[6].referenceText())
        assertEquals("the post's feed state", "$helper->item:$itemState", code[7].referenceText())
        val save = code[8] as Instruction35c
        assertEquals(SAVE_VIDEO, save.referenceText())
        assertEquals("save()'s arguments", listOf(1, 0, 2), listOf(save.registerC, save.registerD, save.registerE))
        assertEquals("any other option goes on to the Choose pages check", CHOOSE_OPTION, code[12].referenceText())
        assertEquals("the branch at 2", 12, code.target(2))
        assertEquals("the original code moved", Opcode.CONST_STRING, code[22].opcode)
        assertEquals("a save that didn't start, to the original code", 22, code.target(10))
    }

    /** The separate batch action never changes the enum's native constants or Download's route. */
    @Test
    fun saveAllHasItsOwnIdentityAndIsOfferedBeforeTheOwnershipSplit() {
        val original = classes()
        val context = PatchContexts.of(original)
        val before = context.classDefBy(OPTION).methods.map { it.code().map { instruction -> instruction.referenceText() } }
        offerDownloadOnEveryVideo()
        assertEquals(before, context.classDefBy(OPTION).methods.map { it.code().map { instruction -> instruction.referenceText() } })
        val factory = context.method(INSTAGRAM_MEDIA, "saveAllOption").code()
        assertEquals(DOWNLOAD, factory.first().referenceText())
        assertTrue(factory.any { it.referenceText() == "Ljava/lang/Enum;->ordinal()I" })
        assertTrue(factory.any { it.opcode == Opcode.NEW_INSTANCE && it.referenceText() == OPTION })
        assertTrue(factory.any { it.opcode == Opcode.INVOKE_DIRECT && it.referenceText() == "$OPTION-><init>(Ljava/lang/String;II)V" })
        assertTrue("the enum arrays were edited", factory.none { it.opcode == Opcode.SPUT_OBJECT })
        val row = context.method(INSTAGRAM_MEDIA, "addSaveAllRow").code()
        assertTrue("the separate row reused Download's identity", row.none { it.referenceText() == DOWNLOAD })
        assertEquals("the same native row", rowType, row.first().referenceText())
        assertTrue("nothing static called", row.none { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE })
        fun put(field: String) = row.single { it.referenceText() == field } as TwoRegisterInstruction
        assertEquals("the option handed over", 6, put("$rowType->option:$OPTION").registerA)
        assertEquals("the localized title handed over", 7, put("$rowType->label:Ljava/lang/CharSequence;").registerA)
        assertEquals("put on the list", listOf(5, 1), (row.single { it.referenceText() == listAdd } as Instruction35c).let { listOf(it.registerC, it.registerD) })
        val builder = context.method(lambda, "invoke").code()
        val all = builder.indexOfFirst { it.referenceText() == OFFER_ALL }
        val list = builder.indexOfFirst { it.referenceText() == "Ljava/util/ArrayList;-><init>()V" }
        assertEquals("both ownership paths reach Save all, right after the list is made", list + 3, all)
        assertHelperRead(builder, all, (builder[all] as Instruction35c).registerC)
        assertEquals("Save all's rows", 3, (builder[all] as Instruction35c).registerD)
        assertTrue(all < builder.indexOfFirst { it.referenceText() == mine })
        val menu = context.method(helper, "A09").code()
        assertEquals(ALL_OPTION, menu[1].referenceText())
        assertEquals(SAVE_ALL, menu[9].referenceText())
        assertEquals("the batch tap stops native dispatch", Opcode.RETURN_VOID, menu[10].opcode)
        for (branch in listOf(3, 4)) assertEquals("native options reach the player check", 11, menu.target(branch))
    }

    /**
     * Open in another player has an option of its own, offered right after Download cover on both
     * ownership paths, and a tap on it goes to play() with the post, its feed state and the activity.
     */
    @Test
    fun openInAnotherPlayerHasItsOwnOptionAndTap() {
        val context = PatchContexts.of(classes())
        offerDownloadOnEveryVideo()
        val factory = context.method(INSTAGRAM_MEDIA, "feedOption").code()
        assertEquals(DOWNLOAD, factory.first().referenceText())
        assertTrue(factory.any { it.opcode == Opcode.INVOKE_DIRECT && it.referenceText() == "$OPTION-><init>(Ljava/lang/String;II)V" })
        assertTrue("the name isn't the one handed over", factory.any {
            it.opcode == Opcode.MOVE_OBJECT && (it as TwoRegisterInstruction).registerA == 1 && it.registerB == 4
        })
        // The name and Download's icon go through rowIcon, so the feed's Details row draws the info glyph.
        val icon = factory.indexOfFirst { it.referenceText() == ROW_ICON }
        assertEquals("rowIcon takes the name and the icon", listOf(1, 3),
            (factory[icon] as Instruction35c).let { listOf(it.registerC, it.registerD) })
        assertEquals(Opcode.MOVE_RESULT, factory[icon + 1].opcode)
        assertTrue("before the option is made", icon < factory.indexOfFirst { it.opcode == Opcode.INVOKE_DIRECT })
        val builder = context.method(lambda, "invoke").code()
        val cover = builder.indexOfFirst { it.referenceText() == OFFER_COVER }
        assertEquals("offered right after Download cover", cover + 1, builder.indexOfFirst { it.referenceText() == OFFER_PLAYER })
        assertEquals(1, builder.count { it.referenceText() == OFFER_PLAYER })
        val offer = builder[cover + 1] as Instruction35c
        val offerCover = builder[cover] as Instruction35c
        assertEquals("the same helper and rows", listOf(offerCover.registerC, offerCover.registerD), listOf(offer.registerC, offer.registerD))
        val menu = context.method(helper, "A09").code()
        assertEquals(PLAYER_OPTION, menu[11].referenceText())
        assertEquals("the post's feed state", "$helper->item:$itemState", menu[19].referenceText())
        val play = menu[20] as Instruction35c
        assertEquals(PLAY_VIDEO, play.referenceText())
        assertEquals("play()'s arguments", listOf(1, 0, 2), listOf(play.registerC, play.registerD, play.registerE))
        assertEquals("the player tap stops native dispatch", Opcode.RETURN_VOID, menu[21].opcode)
        for (branch in listOf(13, 14)) assertEquals("other options reach the Details check", 22, menu.target(branch))
    }

    /**
     * Details has an option of its own too, offered right after Open in another player on both
     * ownership paths, and a tap on it goes to show() with the post, its feed state and the
     * activity. Every other option goes on to the Download cover check.
     */
    @Test
    fun detailsHasItsOwnOptionAndTap() {
        val context = PatchContexts.of(classes())
        offerDownloadOnEveryVideo()
        val builder = context.method(lambda, "invoke").code()
        val player = builder.indexOfFirst { it.referenceText() == OFFER_PLAYER }
        assertEquals("offered right after the player row", player + 1, builder.indexOfFirst { it.referenceText() == OFFER_DETAILS })
        assertEquals(1, builder.count { it.referenceText() == OFFER_DETAILS })
        val offer = builder[player + 1] as Instruction35c
        val offerPlayer = builder[player] as Instruction35c
        assertEquals("the same helper and rows", listOf(offerPlayer.registerC, offerPlayer.registerD), listOf(offer.registerC, offer.registerD))
        val menu = context.method(helper, "A09").code()
        assertEquals(DETAILS_OPTION, menu[22].referenceText())
        assertEquals("the post's feed state", "$helper->item:$itemState", menu[30].referenceText())
        val show = menu[31] as Instruction35c
        assertEquals(SHOW_DETAILS, show.referenceText())
        assertEquals("show()'s arguments", listOf(1, 0, 2), listOf(show.registerC, show.registerD, show.registerE))
        assertEquals("the Details tap stops native dispatch", Opcode.RETURN_VOID, menu[32].opcode)
        for (branch in listOf(24, 25)) assertEquals("other options reach the Download cover check", 33, menu.target(branch))
    }

    /**
     * Download cover has an option of its own (#94), offered right after Save all on both
     * ownership paths, and a tap on it goes to saveCover() with the post, its feed state and the
     * activity. Every other option goes on to the Loop this video check.
     */
    @Test
    fun downloadCoverHasItsOwnOptionAndTap() {
        val context = PatchContexts.of(classes())
        offerDownloadOnEveryVideo()
        val builder = context.method(lambda, "invoke").code()
        val all = builder.indexOfFirst { it.referenceText() == OFFER_ALL }
        assertEquals("offered right after Save all", all + 1, builder.indexOfFirst { it.referenceText() == OFFER_COVER })
        assertEquals(1, builder.count { it.referenceText() == OFFER_COVER })
        val offer = builder[all + 1] as Instruction35c
        val offerAll = builder[all] as Instruction35c
        assertEquals("the same helper and rows", listOf(offerAll.registerC, offerAll.registerD), listOf(offer.registerC, offer.registerD))
        val menu = context.method(helper, "A09").code()
        assertEquals(COVER_OPTION, menu[33].referenceText())
        assertEquals("the getter that reads the post", "$helper->A01($helper)$MEDIA", menu[38].referenceText())
        assertEquals("$helper->activity:$activity", menu[40].referenceText())
        assertEquals("the post's feed state", "$helper->item:$itemState", menu[41].referenceText())
        val save = menu[42] as Instruction35c
        assertEquals(SAVE_COVER, save.referenceText())
        assertEquals("saveCover()'s arguments", listOf(1, 0, 2), listOf(save.registerC, save.registerD, save.registerE))
        assertEquals("the cover tap stops native dispatch", Opcode.RETURN_VOID, menu[43].opcode)
        for (branch in listOf(35, 36)) assertEquals("other options reach the Loop this video check", 44, menu.target(branch))
    }

    /**
     * Loop this video has an option of its own (#610), offered right after Details on both
     * ownership paths, and a tap on it goes to loop() with the post, its feed state and the
     * activity. Every other option goes on to the current page's Download.
     */
    @Test
    fun loopThisVideoHasItsOwnOptionAndTap() {
        val context = PatchContexts.of(classes())
        offerDownloadOnEveryVideo()
        val builder = context.method(lambda, "invoke").code()
        val details = builder.indexOfFirst { it.referenceText() == OFFER_DETAILS }
        assertEquals("offered right after Details", details + 1, builder.indexOfFirst { it.referenceText() == OFFER_LOOP })
        assertEquals(1, builder.count { it.referenceText() == OFFER_LOOP })
        val offer = builder[details + 1] as Instruction35c
        val offerDetails = builder[details] as Instruction35c
        assertEquals("the same helper and rows", listOf(offerDetails.registerC, offerDetails.registerD), listOf(offer.registerC, offer.registerD))
        val menu = context.method(helper, "A09").code()
        assertEquals(LOOP_OPTION, menu[44].referenceText())
        assertEquals("the getter that reads the post", "$helper->A01($helper)$MEDIA", menu[49].referenceText())
        assertEquals("$helper->activity:$activity", menu[51].referenceText())
        assertEquals("the post's feed state", "$helper->item:$itemState", menu[52].referenceText())
        val loop = menu[53] as Instruction35c
        assertEquals(TOGGLE_LOOP, loop.referenceText())
        assertEquals("loop()'s arguments", listOf(1, 0, 2), listOf(loop.registerC, loop.registerD, loop.registerE))
        assertEquals("the loop tap stops native dispatch", Opcode.RETURN_VOID, menu[54].opcode)
        for (branch in listOf(46, 47)) assertEquals("native options reach current-page handling", 55, menu.target(branch))
        assertEquals(DOWNLOAD, menu[56].referenceText())
    }

    /**
     * Choose pages, which offerAll() adds after Save all, has a tap of its own: an option that
     * isn't Download goes on to it, and choosePages() gets the post and the activity. Every other
     * option goes on to Instagram's own handling, as before.
     */
    @Test
    fun choosePagesHasItsOwnTap() {
        val context = PatchContexts.of(classes())
        offerDownloadOnEveryVideo()
        val menu = context.method(helper, "A09").code()
        assertEquals("not Download, on to Choose pages", 67, menu.target(57))
        assertEquals(CHOOSE_OPTION, menu[67].referenceText())
        assertEquals("the getter that reads the post", "$helper->A01($helper)$MEDIA", menu[72].referenceText())
        assertEquals("$helper->activity:$activity", menu[74].referenceText())
        val choose = menu[75] as Instruction35c
        assertEquals(CHOOSE_PAGES, choose.referenceText())
        assertEquals("choosePages()'s arguments", listOf(1, 2), listOf(choose.registerC, choose.registerD))
        assertEquals("the Choose pages tap stops native dispatch", Opcode.RETURN_VOID, menu[76].opcode)
        for (branch in listOf(65, 69, 70)) assertEquals("everything else reaches Instagram's own handling", 77, menu.target(branch))
        assertEquals(1, menu.count { it.referenceText() == CHOOSE_PAGES })
    }

    /** Unknown enum initialization and a branch between the row list and the split cannot write half a patch. */
    @Test
    fun unknownBatchOptionOrEntryFailsBeforeAnythingChanges() {
        for ((case, classes) in listOf(
            "not an enum" to classes(optionEnum = false),
            "icon initialized from the ordinal" to classes(optionInitializesIcon = false),
            "branch between the list and the split" to classes(branchBeforeSplit = true),
        )) {
            val context = PatchContexts.of(classes)
            assertThrows(case, PatchException::class.java) { offerDownloadOnEveryVideo() }
            assertUntouched(context)
            assertEquals("$case: the option bridge changed", Opcode.CONST_4,
                context.method(INSTAGRAM_MEDIA, "saveAllOption").code().first().opcode)
            assertEquals("$case: the batch row bridge changed", Opcode.RETURN_VOID,
                context.method(INSTAGRAM_MEDIA, "addSaveAllRow").code().first().opcode)
            assertEquals("$case: the player option bridge changed", Opcode.CONST_4,
                context.method(INSTAGRAM_MEDIA, "feedOption").code().first().opcode)
        }
    }

    /**
     * A carousel page the patch can't place fails it before anything changes: two fields read as
     * often, no page lookup reading a carousel's pages, or the feed state missing from the menu.
     */
    @Test
    fun aPageItCantPlaceFailsBeforeAnythingChanges() {
        for ((case, classes) in listOf(
            "two fields as often" to classes(pageReads = 2 to 2),
            "no page lookup" to classes(lookupReadsPages = false),
            "no feed state on the menu" to classes(menuHoldsItem = false),
        )) {
            val context = PatchContexts.of(classes)
            assertThrows(case, PatchException::class.java) { offerDownloadOnEveryVideo() }
            assertUntouched(context)
            assertEquals("$case: the page bridge was written", Opcode.CONST_4, context.method(INSTAGRAM_MEDIA, "carouselIndex").code().first().opcode)
        }
    }

    /**
     * Each return of the short menu's list hands the list to allow() first, with Download in a
     * register the list isn't in, and takes back what it answers. A jump that went to a return goes
     * to its hook.
     */
    @Test
    fun theShortMenuListAsksAllowAtEachReturn() {
        val context = PatchContexts.of(classes())

        offerDownloadOnEveryVideo()

        val code = context.method(shortMenu, "A01").code()
        val returns = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
        assertEquals("the returns", 2, returns.size)
        for ((at, list) in returns.zip(listOf(1, 0))) {
            val spare = if (list == 0) 1 else 0
            assertEquals("the option at $at", DOWNLOAD, code[at - 3].referenceText())
            assertEquals("its register", spare, (code[at - 3] as OneRegisterInstruction).registerA)
            val call = code[at - 2] as Instruction35c
            assertEquals(ALLOW_VIDEO, call.referenceText())
            assertEquals("allow()'s arguments at $at", listOf(list, spare), listOf(call.registerC, call.registerD))
            assertEquals(Opcode.MOVE_RESULT_OBJECT, code[at - 1].opcode)
            assertEquals("the list taken back at $at", list, (code[at - 1] as OneRegisterInstruction).registerA)
            assertEquals("the list returned at $at", list, (code[at] as OneRegisterInstruction).registerA)
        }
        val jump = code.indexOfFirst { it.opcode == Opcode.IF_EQZ }
        assertEquals("the jump to the last return", returns.last() - 3, code.target(jump))
        assertEquals("allow() calls", 2, code.count { it.referenceText() == ALLOW_VIDEO })
    }

    /** A short menu list the patch can't tell apart or can't hook fails the patch before anything changes. */
    @Test
    fun aShortMenuListItCantHookFailsBeforeAnythingChanges() {
        for ((case, classes) in listOf(
            "no list" to classes(shortLists = 0),
            "two lists" to classes(shortLists = 2),
            "one local register" to classes(shortListRegisters = 2),
        )) {
            val context = PatchContexts.of(classes)
            assertThrows(case, PatchException::class.java) { offerDownloadOnEveryVideo() }
            assertUntouched(context)
            if (case != "no list") {
                assertTrue("$case: the list changed", context.method(shortMenu, "A01").code().none { it.referenceText() == ALLOW_VIDEO })
            }
        }
    }

    /** Rows after Download that the download check can reach aren't anyone else's for sure, and nothing changes. */
    @Test
    fun aJumpAfterTheCheckFailsBeforeAnythingChanges() {
        val context = PatchContexts.of(classes(lateJump = true))
        assertThrows(PatchException::class.java) { offerDownloadOnEveryVideo() }
        assertUntouched(context)
    }

    /**
     * A builder that calls nothing of the menu's past reading it off its lambda still gets offer():
     * it's found by its row adder, a static method of the state the menu keeps a field of. 450's
     * 385611395 build merged the builder somewhere it never touches the menu (#77).
     */
    @Test
    fun aBuilderThatNeverTouchesTheMenuIsFoundByItsState() {
        val context = PatchContexts.of(classes(builderUsesMenu = false))

        offerDownloadOnEveryVideo()

        val code = context.method(lambda, "invoke").code()
        val offer = code.indexOfFirst { it.referenceText() == OFFER_VIDEO }
        assertEquals("offer() calls", 1, code.count { it.referenceText() == OFFER_VIDEO })
        assertEquals("anyone else's first row follows", "$state->other:Ljava/lang/Object;", code[offer + 1].referenceText())
    }

    /** A builder adding rows of a state the menu doesn't keep isn't the feed menu's, and nothing changes. */
    @Test
    fun aBuilderOfAStateTheMenuDoesntKeepFailsBeforeAnythingChanges() {
        val context = PatchContexts.of(classes(menuKeepsState = false))
        val failure = assertThrows(PatchException::class.java) { offerDownloadOnEveryVideo() }
        assertTrue(failure.message!!, failure.message!!.contains("expected one builder of the feed menu"))
        assertUntouched(context)
    }

    /**
     * A builder that makes its list and reads Download's label through methods R8 outlined, as
     * 450's 385611400 build does, gets every row in the same places, and the row bridge reads the
     * label by the same resource id itself (#77).
     */
    @Test
    fun anOutlinedListAndLabelStillGetEveryRow() {
        val context = PatchContexts.of(classes(outlinedList = true, outlinedLabel = true, builderUsesMenu = false))

        offerDownloadOnEveryVideo()

        val code = context.method(lambda, "invoke").code()
        val offered = code.indexOfFirst { it.referenceText() == OFFER_VIDEO }
        val offer = code[offered] as Instruction35c
        assertHelperRead(code, offered, offer.registerC)
        assertEquals("offer()'s rows", 3, offer.registerD)
        val list = code.indexOfFirst { it.referenceText() == "$outline->A0b()Ljava/util/ArrayList;" } + 1
        assertEquals("the outline's list", Opcode.MOVE_RESULT_OBJECT, code[list].opcode)
        assertEquals("Save all right after the list is made", OFFER_ALL, code[list + 3].referenceText())
        assertEquals("one ownPost() call", 1, code.count { it.referenceText() == OWN_POST })
        val bridge = context.method(INSTAGRAM_MEDIA, "addDownloadRow").code()
        assertEquals("the label", 0x7f131703, bridge.filterIsInstance<NarrowLiteralInstruction>().single { it.narrowLiteral != 0 }.narrowLiteral)
        assertTrue("the bridge reads the label itself", bridge.any { it.referenceText() == "Landroid/content/res/Resources;->getString(I)Ljava/lang/String;" })
    }

    /** A method of an outline's shape that does something else isn't taken for one, and nothing changes. */
    @Test
    fun anOutlineThatDoesSomethingElseFailsBeforeAnythingChanges() {
        for ((case, classes) in listOf(
            "the list" to classes(outlinedList = true, outlinesOnlyDoThat = false),
            "the label" to classes(outlinedLabel = true, outlinesOnlyDoThat = false),
        )) {
            val context = PatchContexts.of(classes)
            assertThrows(case, PatchException::class.java) { offerDownloadOnEveryVideo() }
            assertUntouched(context)
        }
    }

    @Test
    fun aMissingMenuClassFailsThePatch() {
        val context = PatchContexts.of(classes(name = "SomethingElse"))
        val failure = assertThrows(PatchException::class.java) { offerDownloadOnEveryVideo() }
        assertTrue(failure.message!!, failure.message!!.contains(FEED_HELPER_NAME))
    }

    @Test
    fun aHandlerWithoutLocalsFailsBeforeAnythingChanges() {
        val context = PatchContexts.of(classes(handlerRegisters = 3))
        assertThrows(PatchException::class.java) { offerDownloadOnEveryVideo() }
        assertUntouched(context)
    }

    /**
     * In each declared build, the feed menu's class is found by its kept name, its builder calls
     * offer() once, where a jump from before the download check lands after the Download row, the
     * handler asks save() first, and the post, row, video and picture bridges are written.
     */
    @Test
    fun eachDeclaredBuildOffersDownloadOnEveryVideo() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                offersDownloadOnEveryVideo(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    /**
     * The same holds in the other arm64 builds of each declared version, where R8 merged the
     * builder elsewhere and outlined its list and label in some (#77).
     */
    @Test
    fun eachOtherBuildOffersDownloadOnEveryVideo() {
        for (apk in Fixtures.otherBuilds()) offersDownloadOnEveryVideo(apk, apk.parentFile.name)
    }

    /**
     * Hide posts from this account puts its hooks in the same builder, handler and short list, so a
     * build that patches both gets both sets, whichever patch runs first, and Download's are as
     * they were.
     */
    @Test
    fun hidePostsFromThisAccountBeforeDownloadLeavesBothRowsWorking() {
        for (bundle in declaredBundles()) offersDownloadOnEveryVideo(bundle, bundle.name, HideRow.BEFORE)
    }

    @Test
    fun hidePostsFromThisAccountAfterDownloadLeavesBothRowsWorking() {
        for (bundle in declaredBundles()) offersDownloadOnEveryVideo(bundle, bundle.name, HideRow.AFTER)
    }

    private enum class HideRow { NONE, BEFORE, AFTER }

    private fun declaredBundles(): List<File> {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        return versions.flatMap { version -> Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") } }
    }

    private fun offersDownloadOnEveryVideo(bundle: File, label: String, hide: HideRow = HideRow.NONE) {
        val MEDIA = FixtureDex.models(bundle).media
        val MEDIA_EXT = FixtureDex.models(bundle).mediaHelpers
        val USER = FixtureDex.models(bundle).user
        val types = setOf(MEDIA, USER, VIDEO_VERSION, PANDO_VIDEO_VERSION, IMAGE_INFO, PANDO_IMAGE_INFO, IMAGE_URL, MEDIA_EXT, OPTION)
        val classes = mutableListOf<ClassDef>(ExtensionDex.classDef(INSTAGRAM_MEDIA), ExtensionDex.classDef(FEED_BUTTON.substringBefore("->")))
        if (hide != HideRow.NONE) classes += ExtensionDex.classDef(app.morphe.patches.instagram.feed.suggested.HIDE_ROW)
        // The download flow's class, which holds the download check, and the pools it reads.
        classes += anchoredClasses(bundle, ELIGIBILITY_PATH)
        val anchored = classes.mapTo(HashSet()) { it.type }
        FixtureDex.forEach(bundle) { dex ->
            val loads = dex.fieldSection.any { it.toString() == DOWNLOAD }
            val named = dex.stringSection.any { it == FEED_HELPER_NAME }
            val options = dex.fieldSection.any { it.toString() == WHY_OPTION }
            val pages = dex.methodSection.any { it.definingClass == MEDIA_EXT }
            if (!loads && !named && !options && !pages && dex.classes.none { it.type in types }) return@forEach
            for (classDef in dex.classes) {
                if (classDef.type in anchored) continue
                val wanted = classDef.type in types || classDef.originalName() == FEED_HELPER_NAME || classDef.methods.any { method ->
                    method.code().any { it.referenceText() == DOWNLOAD } ||
                        method.isShortMenuList() || method.pageReads(MEDIA, MEDIA_EXT).isNotEmpty()
                }
                if (wanted) classes += ImmutableClassDef.of(classDef)
            }
        }
        // The caption's comment type, from Media's getter that holds the key's hash, and its
        // classes, which Copy caption's bridges read.
        // 458 holds the caption instead of answering it from a getter, so its type is the held field's.
        val mediaClass = classes.single { it.type == MEDIA }
        val captionGetter = mediaClass.methods.singleOrNull { method ->
            method.parameterTypes.isEmpty() && !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType.startsWith("L") &&
                method.code().any { it is NarrowLiteralInstruction && it.narrowLiteral == "caption".hashCode() }
        }
        val captionType = captionGetter?.returnType ?: heldFieldIn(mediaClass, "caption", FixtureDex.holders(bundle))!!.value.type
        val captionName = captionGetter?.name ?: "hush\$caption"
        FixtureDex.forEach(bundle) { dex ->
            for (classDef in dex.classes) {
                if ((classDef.type == captionType || captionType in classDef.interfaces) && classes.none { it.type == classDef.type }) {
                    classes += ImmutableClassDef.of(classDef)
                }
            }
        }
        // The static methods R8 outlined `new ArrayList()` and getString into, in a build that has them.
        val outlined = classes.asSequence().flatMap { it.methods.asSequence() }.flatMap { it.code().asSequence() }
            .mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            .filter { (it.returnType == "Ljava/util/ArrayList;" && it.parameterTypes.isEmpty()) ||
                (it.returnType == "Ljava/lang/String;" && it.parameterTypes.map(Any::toString) == listOf("Landroid/content/res/Resources;", "I")) }
            .map { it.definingClass }.filter { type -> classes.none { it.type == type } }.toSet()
        if (outlined.isNotEmpty()) classes += FixtureDex.classes(bundle, outlined).values
        // The Feed action-row binder the button hook is in, and the classes it takes (its holder, row state and feed state).
        val binders = FixtureDex.methodsWhere(bundle, { true }) { method ->
            method.implementation?.instructions?.any { it is NarrowLiteralInstruction && it.opcode == Opcode.CONST && it.narrowLiteral == REPOSTS_UFI_ICON_ID } == true
        }
        val feed = binders.flatMap { listOf(it.definingClass) + it.parameterTypes.map(Any::toString) }.filter { type -> classes.none { it.type == type } }.toSet()
        if (feed.isNotEmpty()) classes += FixtureDex.classes(bundle, feed).values
        // The component row's builder, which composes Save's button, and the icon spec it builds.
        val rowBuilders = FixtureDex.methodsWhere(bundle, { true }) { method ->
            val loads = method.implementation?.instructions?.filter { it is NarrowLiteralInstruction && it.opcode == Opcode.CONST }
                ?.map { (it as NarrowLiteralInstruction).narrowLiteral }.orEmpty()
            !AccessFlags.CONSTRUCTOR.isSet(method.accessFlags) && SAVE_BUTTON_ID in loads
        }
        val specs = rowBuilders.flatMap { it.code() }.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            .filter { it.name == "<init>" && it.parameterTypes.size == 6 && it.parameterTypes[0] == "Landroid/widget/ImageView${'$'}ScaleType;" }
            .map { it.definingClass }
        // 452 composes the row in another method of the class that builds Save's spec.
        val rowComposers = FixtureDex.methodsWhere(bundle, { true }) { method ->
            !AccessFlags.CONSTRUCTOR.isSet(method.accessFlags) && method.implementation?.instructions?.any {
                it is NarrowLiteralInstruction && it.opcode == Opcode.CONST && it.narrowLiteral == ROW_BUTTONS_ID
            } == true
        }
        val lithoTypes = (rowBuilders.map { it.definingClass } + rowComposers.map { it.definingClass } + specs).filter { type -> classes.none { it.type == type } }.toSet()
        if (lithoTypes.isNotEmpty()) classes += FixtureDex.classes(bundle, lithoTypes).values
        // The drawable Save's icon spec draws its glyph with, and the class it extends (#840).
        val iconTypes = classes.filter { it.type in specs }.flatMap { it.methods }.flatMap { it.code() }
            .mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            .filter { it.name == "<init>" && it.parameterTypes.size == 6 && it.parameterTypes[0].toString() == "Landroid/content/Context;" }
            .map { it.definingClass }
        load(bundle, classes, iconTypes)
        load(bundle, classes, classes.filter { it.type in iconTypes }.mapNotNull { it.superclass })
        // Save's modifier and the styles the builder gives it, then what the modifier is made of: its
        // part, its empty one, and the parts and kinds the styles (and the calls they make) build.
        val modifiers = rowBuilders.flatMap { it.code() }.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            .filter { it.name == "<init>" && it.parameterTypes.size == 6 && it.parameterTypes[0] == "Landroid/widget/ImageView${'$'}ScaleType;" }
            .map { it.parameterTypes[1].toString() }.toSet()
        val styleTypes = rowBuilders.flatMap { it.code() }.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            .filter { it.returnType in modifiers }.map { it.definingClass }
        load(bundle, classes, modifiers + styleTypes)
        val styleCalls = classes.filter { it.type in styleTypes }.flatMap { it.methods }.filter { it.returnType in modifiers }
            .flatMap { it.code() }.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        val partTypes = classes.filter { it.type in modifiers }.flatMap { it.fields }.map { it.type }.filter { it.startsWith("L") }
        load(bundle, classes, partTypes + styleCalls.filter { it.returnType in modifiers }.map { it.definingClass } +
            styleCalls.filter { it.name == "<init>" && it.parameterTypes.size == 2 }.flatMap { listOf(it.definingClass, it.parameterTypes[0].toString()) })
        val callTypes = styleCalls.map { it.definingClass }.toSet()
        val innerCalls = classes.filter { it.type in callTypes }.flatMap { it.methods }
            .filter { it.returnType in modifiers }.flatMap { it.code() }.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        load(bundle, classes, innerCalls.filter { it.name == "<init>" && it.parameterTypes.size == 2 }.flatMap { listOf(it.definingClass, it.parameterTypes[0].toString()) })
        // The preparable that binds a post's row drawn with Compose, its string pools, and the class making it (#792).
        val preparables = FixtureDex.classesLoading(bundle, PREPARABLE_BIND)
        classes += preparables.filter { found -> classes.none { it.type == found.type } }
        val preparableTypes = preparables.filter { classDef ->
            classDef.methods.any { it.returnType == "V" && it.parameterTypes.map(Any::toString) == listOf("Landroid/view/View;") }
        }.map { it.type }.toSet()
        val preparableMakers = FixtureDex.methodsWhere(bundle, { true }) { method ->
            method.code().any { it.opcode == Opcode.NEW_INSTANCE && it.referenceText() in preparableTypes }
        }
        load(bundle, classes, preparableMakers.map { it.definingClass })
        HideRowAsserts.loadMenuClasses(bundle, classes)
        loadFeedPostRowClasses(bundle, classes)
        val context = PatchContexts.of(classes)

        if (hide == HideRow.BEFORE) requireNotNull(hideAccountRowOrWarn()) { "$label: no row found" }.write()
        val page = offerDownloadOnEveryVideo()
        if (hide == HideRow.AFTER) requireNotNull(hideAccountRowOrWarn()) { "$label: no row found after Download" }.write()
        assertFeedDownloadButton(context, page, label)
        val litho = assertLithoDownloadButton(context, page, label)
        assertRowIconsKeepTheirSize(context, litho, label)
        assertRowIconsCanTakeTheSavedDot(context, litho, label)
        assertComposeDownloadButton(context, MEDIA, label)

        // Copy caption reads Media's caption, then the comment's text through its interface,
        // by the name the tree-backed class that holds the text's hash gives the getter.
        val captionRead = context.method(INSTAGRAM_MEDIA, "caption").code()
        assertEquals("$label: caption", "$MEDIA->$captionName()$captionType", captionRead[1].referenceText())
        val textRead = context.method(INSTAGRAM_MEDIA, "captionText").code()
        assertEquals("$label: the caption's type", captionType, textRead[0].referenceText())
        assertEquals("$label: through the interface", Opcode.INVOKE_INTERFACE, textRead[1].opcode)
        val textGetter = textRead[1].referenceText()!!
        assertTrue("$label: $textGetter", textGetter.startsWith("$captionType->") && textGetter.endsWith("()Ljava/lang/String;"))
        val tree = classes.filter { captionType in it.interfaces }.single { type ->
            type.methods.any { "$captionType->${it.name}()${it.returnType}" == textGetter &&
                it.code().any { instruction -> instruction is NarrowLiteralInstruction && instruction.narrowLiteral == "text".hashCode() } }
        }
        assertTrue("$label: a tree-backed caption", tree.superclass != "Ljava/lang/Object;")

        if (hide != HideRow.NONE) HideRowAsserts.assertRowWritten(context, label)
        val menu = classes.single { it.originalName() == FEED_HELPER_NAME }
        val handler = menu.methods.single { !AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.map(Any::toString) == listOf(OPTION) && it.returnType == "V" }
        val handled = context.method(menu.type, handler.name, listOf(OPTION)).code()
        val save = handled.indexOfFirst { it.referenceText() == SAVE_VIDEO }
        assertEquals("$label: the current-page save", SAVE_VIDEO, handled[save].referenceText())
        assertEquals("$label: one batch tap", 1, handled.count { it.referenceText() == SAVE_ALL })
        assertEquals("$label: one player tap", 1, handled.count { it.referenceText() == PLAY_VIDEO })
        assertEquals("$label: one Details tap", 1, handled.count { it.referenceText() == SHOW_DETAILS })
        assertEquals("$label: one Download cover tap", 1, handled.count { it.referenceText() == SAVE_COVER })
        assertEquals("$label: one Choose pages tap", 1, handled.count { it.referenceText() == CHOOSE_PAGES })
        assertEquals("$label: one Loop this video tap", 1, handled.count { it.referenceText() == TOGGLE_LOOP })
        val constructor = context.method(INSTAGRAM_MEDIA, "saveAllOption").code().single { it.opcode == Opcode.INVOKE_DIRECT }
        assertEquals("$label: direct native construction", "$OPTION-><init>(Ljava/lang/String;II)V", constructor.referenceText())
        assertEquals("$label: the native option class was preserved", classes.single { it.type == OPTION }.methods.map { it.code().map { instruction -> instruction.referenceText() } },
            context.classDefBy(OPTION).methods.map { it.code().map { instruction -> instruction.referenceText() } })
        // The menu hands save() the feed state whose page the index bridge reads.
        val itemType = handled[save - 1].referenceText()!!.substringAfterLast(':')
        val index = context.method(INSTAGRAM_MEDIA, "carouselIndex").code()
        assertEquals("$label: the page's class", itemType, index[0].referenceText())
        assertEquals("$label: the page", Opcode.IGET, index[1].opcode)
        assertTrue("$label: the page is on the feed state", index[1].referenceText()!!.startsWith("$itemType->"))
        val item = context.method(INSTAGRAM_MEDIA, "feedMenuItemState").code()
        assertTrue("$label: the menu's feed state", item[1].referenceText()!!.let { it.startsWith("${menu.type}->") && it.endsWith(":$itemType") })
        assertEquals("$label: the carousel bridge", Opcode.INVOKE_VIRTUAL, context.method(INSTAGRAM_MEDIA, "carouselMedia").code()[1].opcode)
        val builders = classes.flatMap { it.methods }.filter { method ->
            context.method(method.definingClass, method.name, method.parameterTypes.map(Any::toString)).code().any { it.referenceText() == OFFER_VIDEO }
        }
        assertEquals("$label: the builders offering Download", 1, builders.size)
        val code = context.method(builders.single().definingClass, builders.single().name, builders.single().parameterTypes.map(Any::toString)).code()
        assertEquals("$label: offer() calls", 1, code.count { it.referenceText() == OFFER_VIDEO })
        assertEquals("$label: Save all offered once", 1, code.count { it.referenceText() == OFFER_ALL })
        assertEquals("$label: Download cover offered once, right after it",
            code.indexOfFirst { it.referenceText() == OFFER_ALL } + 1, code.indexOfLast { it.referenceText() == OFFER_COVER })
        assertEquals("$label: the player offered once, right after Download cover",
            code.indexOfFirst { it.referenceText() == OFFER_COVER } + 1, code.indexOfLast { it.referenceText() == OFFER_PLAYER })
        assertEquals("$label: Details offered once, right after the player",
            code.indexOfFirst { it.referenceText() == OFFER_PLAYER } + 1, code.indexOfLast { it.referenceText() == OFFER_DETAILS })
        assertEquals("$label: Loop this video offered once, right after Details",
            code.indexOfFirst { it.referenceText() == OFFER_DETAILS } + 1, code.indexOfLast { it.referenceText() == OFFER_LOOP })
        assertEquals("$label: Block and Playback speed offered once, right after Loop this video",
            code.indexOfFirst { it.referenceText() == OFFER_LOOP } + 1, code.indexOfLast { it.referenceText() == OFFER_POST_ROWS })
        // The check's answer, then the menu's helper read off the builder's lambda, go to ownPost().
        val own = code.indexOfFirst { it.referenceText() == OWN_POST }
        assertEquals("$label: ownPost() calls", 1, code.count { it.referenceText() == OWN_POST })
        assertEquals("$label: ownPost() takes the download check's answer", Opcode.MOVE_RESULT, code[own - 3].opcode)
        val eligible = downloadCheckIn(classes)
        assertEquals("$label: right after the check", "${eligible.definingClass}->${eligible.name}(${eligible.parameterTypes.joinToString("")})Z",
            code[own - 4].referenceText())
        assertEquals("$label: the helper copied off the lambda", listOf(Opcode.MOVE_OBJECT_FROM16, Opcode.IGET_OBJECT), listOf(code[own - 2].opcode, code[own - 1].opcode))
        val asked = code[own] as Instruction35c
        assertEquals("$label: ownPost() is handed the answer and the helper",
            listOf((code[own - 3] as OneRegisterInstruction).registerA, (code[own - 1] as TwoRegisterInstruction).registerA),
            listOf(asked.registerC, asked.registerD))
        assertEquals("$label: its answer replaces the check's", (code[own - 3] as OneRegisterInstruction).registerA,
            (code[own + 1] as OneRegisterInstruction).registerA)
        // offer() follows the menu's helper read off the lambda. Hide posts from this account, when it
        // went in after this patch, sits in front of that read with its own and takes the jump.
        val offered = code.indexOfFirst { it.referenceText() == OFFER_VIDEO }
        assertEquals("$label: the helper copied off the lambda for offer()", Opcode.MOVE_OBJECT_FROM16, code[offered - 2].opcode)
        val offer = if (code[offered - 3].referenceText() == OFFER_HIDE) offered - 5 else offered - 2
        assertTrue("$label: offer() follows the Download row's jump", code[offer - 1].opcode in gotos)
        assertTrue("$label: a jump reaches offer()", code.indices.any { it < offer && code[it].opcode == Opcode.IF_EQZ && code.target(it) == offer })
        val row = context.method(INSTAGRAM_MEDIA, "addDownloadRow").code()
        assertEquals("$label: the row bridge makes the row", Opcode.NEW_INSTANCE, row.first().opcode)
        assertTrue("$label: the row bridge offers Download", row.any { it.referenceText() == DOWNLOAD })
        assertTrue("$label: the row bridge puts it on the list", row.any { it.referenceText()?.endsWith("->add(Ljava/lang/Object;)Z") == true })
        assertTrue("$label: the row bridge calls nothing static", row.none { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE })
        val post = context.method(INSTAGRAM_MEDIA, "feedMenuMedia").code()
        assertEquals("$label: the post bridge", listOf(Opcode.CHECK_CAST, Opcode.INVOKE_STATIC), post.take(2).map { it.opcode })
        assertTrue("$label: the post bridge asks the helper", post[1].referenceText()!!.startsWith("${menu.type}->"))
        val lists = classes.flatMap { it.methods }.filter { it.isShortMenuList() }
        assertEquals("$label: the short menu's lists", 1, lists.size)
        val list = context.method(lists.single().definingClass, lists.single().name, listOf("Z")).code()
        val returns = list.indices.filter { list[it].opcode == Opcode.RETURN_OBJECT }
        assertEquals("$label: allow() calls", returns.size, list.count { it.referenceText() == ALLOW_VIDEO })
        returns.forEach { at ->
            // Hide posts from this account, when it went in too, asks right before the return, after Download's.
            val from = if (list[at - 2].referenceText() == ALLOW_HIDE) at - 2 else at
            assertEquals("$label: allow() before the return at $at", ALLOW_VIDEO, list[from - 2].referenceText())
            assertEquals("$label: Download handed to it", DOWNLOAD, list[from - 3].referenceText())
        }
        val bridges = context.classDefBy(INSTAGRAM_MEDIA).methods.filter { it.name in videoBridges }
        assertEquals("$label: the video bridges", videoBridges.size, bridges.size)
        bridges.forEach { assertEquals("$label: ${it.name}", Opcode.CHECK_CAST, it.code().first().opcode) }
        assertFeedPostRows(context, page, label, USER)
    }

    /** What Block and Playback speed reach: the block sheet's helper, the end of a hold for 2x and what it reads. */
    private fun loadFeedPostRowClasses(bundle: File, classes: MutableList<ClassDef>) {
        val tagged = FixtureDex.classesLoading(bundle, SPEED_RESET_TAG)
        assertTrue("no class loads \"$SPEED_RESET_TAG\"", tagged.isNotEmpty())
        val found = FixtureDex.withStringPools(bundle, tagged + FixtureDex.classesLoading(bundle, BLOCK_HELPER_ANCHOR)) +
            ExtensionDex.classDef(FEED_POST_ROWS)
        found.forEach { one -> if (classes.none { it.type == one.type }) classes += one }
        val reads = tagged.flatMap { it.methods }.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "Z" }
            .flatMap { it.code() }.mapNotNull { (it as? ReferenceInstruction)?.reference }
            .flatMap { reference ->
                when (reference) {
                    is FieldReference -> listOf(reference.definingClass, reference.type)
                    is MethodReference -> listOf(reference.definingClass)
                    is TypeReference -> listOf(reference.type)
                    else -> emptyList()
                }
            }
        load(bundle, classes, reads)
        // The manager's getter of the post it has loaded reads its record, and the post off a class above it.
        val media = FixtureDex.models(bundle).media
        val named = reads.toSet()
        val loaded = classes.filter { it.type in named }.flatMap { it.methods }
            .filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == media && it.parameterTypes.isEmpty() }
            .flatMap { it.code() }.mapNotNull { (it as? ReferenceInstruction)?.reference as? FieldReference }
            .flatMap { listOf(it.definingClass, it.type) }
        load(bundle, classes, loaded)
    }

    /** In each build both rows of the feed menu find everything they need, so neither is left out; [user] is the build's User. */
    private fun assertFeedPostRows(context: BytecodePatchContext, page: PageIndex, label: String, user: String) {
        val player = assertNotNullSite("$label: the feed's player", PatchContexts.on(context) { findFeedPlayer() })
        assertEquals("$label: the setter is the player's", player.inner.type, player.setSpeed.definingClass)

        PatchContexts.on(context) { addFeedPostRows(page) }

        val menu = context.classDefBy(page.menuState.definingClass)
        val code = context.method(menu.type, PatchContexts.on(context) { findMenuHandler(menu) }.handler.name, listOf(OPTION)).code()
        assertEquals("$label: Block is asked about first", POST_BLOCK_OPTION, code[1].referenceText())
        assertEquals("$label: one Block tap", 1, code.count { it.referenceText() == BLOCK_POST })
        assertEquals("$label: one speed tap", 1, code.count { it.referenceText() == PICK_POST_SPEED })
        assertEquals("$label: one Copy text tap (#1119)", 1, code.count { it.referenceText() == COPY_POST_TEXT })
        assertEquals("$label: Block can open", 1, blockReady(context))
        val opens = context.method(FEED_POST_ROWS, "blockRun").code().single { it.opcode == Opcode.INVOKE_VIRTUAL_RANGE }
        assertTrue("$label: ${opens.referenceText()}", opens.referenceText()!!.endsWith("$session${user}Ljava/lang/String;Ljava/lang/String;)V"))
        assertEquals("$label: the speed's setter", player.setSpeed.toString(),
            context.method(FEED_POST_ROWS, "speedRun").code().firstNotNullOf { call -> call.referenceText()?.takeIf { "->" in it } })
        val made = context.method(player.made.definingClass, "<init>").code()
        assertEquals("$label: the controller is reported as it's finished", FEED_PLAYER_MADE, made[made.size - 2].referenceText())
        assertEquals("$label: the record of what's loaded", player.loaded.toString(),
            context.method(FEED_POST_ROWS, "playbackRun").code().firstNotNullOf { read -> read.referenceText()?.takeIf { "->" in it } })
        assertEquals("$label: the post comes off that record", listOf(player.manager, player.loaded.toString(), player.post.toString()),
            context.method(FEED_POST_ROWS, "mediaRun").code().mapNotNull { it.referenceText() }.take(3))
        assertTrue("$label: the record keeps the post as an object", player.post.type == "Ljava/lang/Object;" && player.post.definingClass != player.manager)
        val ended = context.method(player.reset.definingClass, player.reset.name, player.reset.parameterTypes.map(Any::toString)).code()
        val set = ended.indexOfFirst { it.referenceText() == player.setSpeed.toString() }
        assertEquals("$label: the end of a hold asks what speed to go back to", RESTING_SPEED, ended[set - 2].referenceText())
        assertEquals("$label: and sets the answer", (ended[set] as Instruction35c).registerD, (ended[set - 1] as OneRegisterInstruction).registerA)
    }

    private fun <T : Any> assertNotNullSite(message: String, site: T?): T {
        assertTrue(message, site != null)
        return site!!
    }

    /**
     * In each build the button hook finds the binder, the holder's Save button, the row state's post,
     * the feed state and the activity, lands first in the binder, and leaves Hide the Repost button's
     * hook of the same binder in place and found.
     */
    private fun assertFeedDownloadButton(context: BytecodePatchContext, page: PageIndex, label: String) {
        val site = PatchContexts.on(context) { findFeedButtonSite(page) }
        PatchContexts.on(context) { addFeedDownloadButton(site) }
        val code = context.method(site.type, site.name, site.parameters).code()
        assertEquals("$label: one button hook", 1, code.count { it.referenceText() == FEED_BUTTON })
        assertEquals("$label: the hook is first", 7, code.indexOfFirst { it.referenceText() == FEED_BUTTON })
        assertEquals("$label: the Save button", site.save.toString(), code[1].referenceText())
        assertTrue("$label: the Save button is a bouncy field of the holder", site.save.toString().startsWith(site.parameters[site.holder] + "->"))
        assertEquals("$label: the post", site.media.toString(), code[3].referenceText())
        assertEquals("$label: the activity", site.activity.toString(), code[6].referenceText())
        assertEquals("$label: the feed state is the carousel page's", page.index.definingClass, site.parameters[site.item])
        PatchContexts.on(context) { hideFeedUfi(findFeedUfiSite()) }
        val both = context.method(site.type, site.name, site.parameters).code()
        assertEquals("$label: Hide the Repost button still lands beside it", 1, both.count { it.referenceText() == REPOSTS_FEED_UFI })
        assertEquals("$label: the button hook stays once", 1, both.count { it.referenceText() == FEED_BUTTON })
    }

    /**
     * In each build the component row's builder is found by Save's id and the row's, Save's icon spec
     * by its constructor, and the hook lands once right after it with three free low registers
     * carrying the list, the spec and the state, each still holding what the hook reads. The bridges
     * go through the build's own post and feed state fields and its own modifier styles.
     */
    private fun assertLithoDownloadButton(context: BytecodePatchContext, page: PageIndex, label: String): LithoSaveSite {
        val button = PatchContexts.on(context) { findFeedButtonSite(page) }
        val site = PatchContexts.on(context) { findLithoSaveSite(button, page) }
        PatchContexts.on(context) { addLithoDownloadButton(site) }
        val code = context.method(site.type, site.name, site.parameters).code()
        val hook = code.indexOfFirst { it.referenceText() == LITHO_BUTTON }
        assertEquals("$label: one component hook", 1, code.count { it.referenceText() == LITHO_BUTTON })
        assertEquals("$label: three moves then the call, right after Save's spec", site.at + 3, hook)
        if (code[site.at - 1].opcode == Opcode.MOVE_RESULT_OBJECT) {
            assertEquals("$label: the spec's register", site.spec, (code[site.at - 1] as OneRegisterInstruction).registerA)
        } else {
            assertEquals("$label: Save's icon spec", site.specConstructor.toString(), code[site.at - 1].referenceText())
        }
        val moves = (0..2).map { code[site.at + it] as TwoRegisterInstruction }
        assertEquals("$label: the list, the spec and the state", listOf(site.list, site.spec, site.state), moves.map { it.registerB })
        assertTrue("$label: low registers of their own", moves.map { it.registerA }.let { it.toSet().size == 3 && it.all { r -> r < 16 } })
        val list = code.drop(hook + 1).firstOrNull { it.referenceText()?.endsWith("->add(Ljava/lang/Object;)Z") == true }
        assertEquals("$label: Save's button is added to the same list after", site.list, (list as Instruction35c).registerC)
        assertEquals("$label: the row state is the one the binder reads", button.media.definingClass, site.stateType)
        assertEquals("$label: the post is read from the same field", button.media.toString(), site.media.toString())
        assertEquals("$label: the feed state is the carousel page's", page.index.definingClass, site.item.type)
        assertTrue("$label: tap and long press differ", site.click.toString() != site.longClick.toString())
        val bridges = context.classDefBy(FEED_BUTTON.substringBefore("->")).methods.associateBy { it.name }
        assertEquals("$label: the post bridge", site.media.toString(), bridges.getValue("lithoPost").code()[1].referenceText())
        assertEquals("$label: the feed state bridge", site.item.toString(), bridges.getValue("lithoItem").code()[1].referenceText())
        val icon = bridges.getValue("lithoIcon").code().map { it.referenceText() }
        for (used in listOf(site.id, site.click, site.longClick, site.description, site.specConstructor)) {
            assertEquals("$label: the icon bridge calls $used", 1, icon.count { it == used.toString() })
        }
        assertEquals("$label: the icon never takes Save's modifier whole", 0, icon.count { it == site.modifier.toString() })
        // 451 builds Save in the hooked method; 452 builds its spec in another method of the class.
        val saveCode = context.classDefBy(site.type).methods.map { it.code() }.single { instructions ->
            instructions.any { (it as? NarrowLiteralInstruction)?.narrowLiteral == SAVE_BUTTON_ID }
        }
        assertDownloadModifierHasNoneOfSavesOwnParts(context, site, saveCode, label)
        return site
    }

    /**
     * #840: in each build Save's icon spec makes one drawable for its glyph, whose superclass hands
     * the glyph the box in its bounds change. The hook goes in there first, once: instance-of tells
     * the row's drawable from any other of the class, the call takes this, the bounds and that answer,
     * and its answer is the bounds the glyph is then given.
     */
    private fun assertRowIconsKeepTheirSize(context: BytecodePatchContext, site: LithoSaveSite, label: String) {
        val icons = requireNotNull(PatchContexts.on(context) { findRowIconBounds(site.specType) }) { "$label: no row icon drawable found" }
        assertEquals("$label: the drawable extends the class hooked", icons.wrapperType, context.classDefBy(icons.iconType).superclass)
        PatchContexts.on(context) { keepRowIconsAtTheirSize(icons) }
        val method = context.method(icons.wrapperType, "onBoundsChange", listOf("Landroid/graphics/Rect;"))
        val code = method.code()
        val locals = method.implementation!!.registerCount - 2
        val (self, bounds) = locals to locals + 1
        assertEquals("$label: one hook", 1, code.count { it.referenceText() == ICON_BOUNDS })
        val instanceOf = code[0] as TwoRegisterInstruction
        assertEquals("$label: first, the row's own drawable", Opcode.INSTANCE_OF to icons.iconType, code[0].opcode to code[0].referenceText())
        assertEquals("$label: asked of this", self, instanceOf.registerB)
        val call = code[1] as Instruction35c
        assertEquals("$label: then the hook", ICON_BOUNDS, call.referenceText())
        assertEquals("$label: this, the bounds and the answer", listOf(self, bounds, instanceOf.registerA), listOf(call.registerC, call.registerD, call.registerE))
        assertEquals("$label: its answer replaces the bounds", Opcode.MOVE_RESULT_OBJECT to bounds, code[2].opcode to (code[2] as OneRegisterInstruction).registerA)
        val handed = code.single { it.referenceText() == "Landroid/graphics/drawable/Drawable;->setBounds(Landroid/graphics/Rect;)V" } as Instruction35c
        assertEquals("$label: the glyph gets the hook's answer", bounds, handed.registerD)
        assertTrue("$label: low registers", listOf(self, bounds, instanceOf.registerA).all { it < 16 })
    }

    /**
     * #792: in each build Save's icon spec makes the mount of its glyph's drawable once, in its
     * render, and returns it. The hook goes in right before the mount is made, where nothing jumps:
     * it takes the spec's own modifier and the drawable the mount's constructor then reads, and its
     * answer is the drawable the mount gets.
     */
    private fun assertRowIconsCanTakeTheSavedDot(context: BytecodePatchContext, site: LithoSaveSite, label: String) {
        val mount = requireNotNull(PatchContexts.on(context) { findRowIconMount(site) }) { "$label: no mount of the row icon found" }
        PatchContexts.on(context) { markRowIcons(mount) }
        val code = context.method(mount.method.definingClass, mount.method.name, mount.method.parameterTypes.map(Any::toString)).code()
        assertEquals("$label: one hook", 1, code.count { it.referenceText() == ROW_ICON_DRAWN })
        val at = code.indexOfFirst { it.referenceText() == ROW_ICON_DRAWN }
        val call = code[at] as Instruction35c
        assertEquals("$label: the modifier, then the drawable", listOf(mount.modifier, mount.drawable), listOf(call.registerC, call.registerD))
        assertEquals("$label: its answer replaces the drawable", Opcode.MOVE_RESULT_OBJECT to mount.drawable,
            code[at + 1].opcode to (code[at + 1] as OneRegisterInstruction).registerA)
        assertEquals("$label: then the mount is made", Opcode.NEW_INSTANCE, code[at + 2].opcode)
        val made = code[at + 3] as Instruction35c
        assertEquals("$label: from that drawable and the same modifier", listOf(mount.drawable, mount.modifier), listOf(made.registerD, made.registerF))
        assertEquals("$label: and returned", Opcode.RETURN_OBJECT, code[at + 4].opcode)
        val loaded = code.subList(0, at).last { it.opcode.setsRegister() && (it as? OneRegisterInstruction)?.registerA == mount.modifier }
        assertEquals("$label: the modifier is the spec's own", site.modifier.toString(), loaded.referenceText())
        assertTrue("$label: low registers", mount.modifier < 16 && mount.drawable < 16)
    }

    /**
     * #792: in each build one preparable binds a post's row drawn with Compose, and one method makes
     * it, reading the post first through a Function0 and a Function1 parameter. Right after the
     * preparable is made, its hook hands the extension the preparable and the three functions, each
     * copied into a low local of its own. Right after the bind tags the host with the preparable, its
     * hook hands the extension that host and the tag, read from the tag's own registers.
     */
    private fun assertComposeDownloadButton(context: BytecodePatchContext, media: String, label: String) {
        val site = requireNotNull(PatchContexts.on(context) { findComposeRowSite() }) { "$label: no Compose row preparable found" }
        val parameters = site.maker.parameterTypes.map(Any::toString)
        val held = parameters.indices.associateBy { site.maker.parameterRegisterNumber(it) }
        assertEquals("$label: the feed entry's Function0, the post's Function1, the feed state's Function1",
            listOf("Lkotlin/jvm/functions/Function0;", "Lkotlin/jvm/functions/Function1;", "Lkotlin/jvm/functions/Function1;"),
            listOf(site.source, site.toPost, site.toItem).map { parameters[held.getValue(it)] })
        PatchContexts.on(context) { addComposeDownloadButton(site) }

        val made = context.method(site.maker.definingClass, site.maker.name, parameters).code()
        assertEquals("$label: one hook where the preparable is made", 1, made.count { it.referenceText() == COMPOSE_ROW_MADE })
        val call = made.indexOfFirst { it.referenceText() == COMPOSE_ROW_MADE }
        assertEquals("$label: four moves, then the call, right after the preparable is made", site.madeAt + 4, call)
        assertEquals("$label: the preparable's constructor", "${site.bind.definingClass}-><init>",
            made[site.madeAt - 1].referenceText()?.substringBefore("("))
        val moves = (0..3).map { made[site.madeAt + it] as TwoRegisterInstruction }
        assertEquals("$label: the preparable, then the functions", listOf(site.preparable, site.source, site.toPost, site.toItem), moves.map { it.registerB })
        val handed = made[call] as Instruction35c
        assertEquals("$label: copied into the call's registers", moves.map { it.registerA },
            listOf(handed.registerC, handed.registerD, handed.registerE, handed.registerF))
        assertTrue("$label: low registers of their own", moves.map { it.registerA }.let { it.toSet().size == 4 && it.all { r -> r < 16 } })
        assertTrue("$label: the maker narrows the post to $media", made.any { it.opcode == Opcode.CHECK_CAST && it.referenceText() == media })

        val bind = context.method(site.bind.definingClass, site.bind.name, listOf("Landroid/view/View;")).code()
        assertEquals("$label: one hook where the host is bound", 1, bind.count { it.referenceText() == COMPOSE_ROW_BOUND })
        val bound = bind.indexOfFirst { it.referenceText() == COMPOSE_ROW_BOUND }
        assertEquals("$label: right after the tag", site.boundAt, bound)
        val tag = bind[bound - 1] as Instruction35c
        assertEquals("$label: the host is tagged", "Landroid/view/View;->setTag(ILjava/lang/Object;)V", tag.referenceText())
        assertEquals("$label: the tag is the preparable itself", site.bind.implementation!!.registerCount - 2, tag.registerE)
        val hook = bind[bound] as Instruction35c
        assertEquals("$label: the tagged host and the preparable", listOf(tag.registerC, tag.registerE), listOf(hook.registerC, hook.registerD))
    }

    /**
     * The Download icon's modifier is Save's with every part of Save's two kinds left out, and on
     * each build those kinds cover what must not reach the icon: the binder Save's mount gets right
     * after its id (the view-interaction tracker's Save element) and Save's selected state. Save's
     * description and size styles make parts of other kinds, so the icon keeps those.
     */
    private fun assertDownloadModifierHasNoneOfSavesOwnParts(context: BytecodePatchContext, site: LithoSaveSite, code: List<Instruction>, label: String) {
        val parts = site.parts
        val bridges = context.classDefBy(FEED_BUTTON.substringBefore("->")).methods.associateBy { it.name }
        assertEquals("$label: the modifier bridge reads Save's spec", site.modifier.toString(), bridges.getValue("lithoModifier").code()[1].referenceText())
        assertEquals("$label: the walk", parts.walk.toString(), bridges.getValue("lithoParts").code()[2].referenceText())
        assertEquals("$label: the empty modifier", parts.empty.toString(), bridges.getValue("lithoEmpty").code()[0].referenceText())
        assertEquals("$label: the join", parts.join.toString(), bridges.getValue("lithoJoin").code()[2].referenceText())
        val saveOnly = bridges.getValue("lithoSaveOnly").code()
        assertEquals("$label: the kind", parts.kind.toString(), saveOnly[1].referenceText())
        assertEquals("$label: Save's two kinds", parts.saveKinds, saveOnly.filter { it.opcode == Opcode.INSTANCE_OF }.map { it.referenceText() })

        fun style(call: MethodReference): Method = context.method(call.definingClass, call.name, call.parameterTypes.map(Any::toString))
        fun kindsMadeBy(method: Method, depth: Int = 1): Set<String> {
            val calls = method.code().mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            val own = calls.filter {
                it.name == "<init>" && it.parameterTypes.size == 2 && it.parameterTypes[1] == "Ljava/lang/Object;" &&
                    context.classDefByOrNull(it.definingClass)?.interfaces?.contains(parts.part) == true
            }.map { it.parameterTypes[0].toString() }.toSet()
            if (depth == 0) return own
            return own + calls.filter { it.name != "<init>" && it.returnType == site.modifierType }.flatMap { kindsMadeBy(style(it), depth - 1) }
        }
        val idAt = code.indexOfFirst { (it as? NarrowLiteralInstruction)?.narrowLiteral == SAVE_BUTTON_ID }
        val calls = code.mapIndexedNotNull { index, instruction -> ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.let { index to it } }
            .filter { (_, call) -> call.name != "<init>" && call.returnType == site.modifierType }
        val selected = calls.last { (index, call) -> index < idAt && call.parameterTypes.map(Any::toString) == listOf(site.modifierType, "Z") }.second
        val binder = calls.first { (index, call) ->
            index > idAt && call != site.id && site.modifierType in call.parameterTypes.map(Any::toString) && call.parameterTypes.size > 2
        }.second
        val saveKinds = parts.saveKinds.toSet()
        val binderKinds = kindsMadeBy(style(binder))
        assertTrue("$label: the binder $binder makes its part of a kind left out ($binderKinds)", binderKinds.isNotEmpty() && binderKinds.all { it in saveKinds })
        val selectedKinds = kindsMadeBy(style(selected))
        assertTrue("$label: the selected state $selected is left out ($selectedKinds)", selectedKinds.isNotEmpty() && selectedKinds.all { it in saveKinds })
        val descriptionKinds = kindsMadeBy(style(site.description))
        assertTrue("$label: the description stays ($descriptionKinds)", descriptionKinds.isNotEmpty() && descriptionKinds.none { it in saveKinds })
        val size = calls.first { (_, call) -> call.parameterTypes.map(Any::toString) == listOf(site.modifierType, "J") }.second
        val sizeKinds = style(size).code().mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            .filter { it.name == "<init>" && it.parameterTypes.size == 2 && it.parameterTypes[1] == "J" }.map { it.parameterTypes[0].toString() }
        assertTrue("$label: the size $size stays ($sizeKinds)", sizeKinds.isNotEmpty() && sizeKinds.none { it in saveKinds })
    }

    /** Adds the classes of [types] the fixture holds and [classes] doesn't have yet. */
    private fun load(bundle: File, classes: MutableList<ClassDef>, types: Collection<String>) {
        val missing = types.filter { type -> type.startsWith("L") && classes.none { it.type == type } }.toSet()
        if (missing.isNotEmpty()) classes += FixtureDex.classes(bundle, missing).values
    }
    private val videoBridges = setOf(
        "videoVersions", "dashManifest", "mediaId", "owner", "takenAt", "username", "versionUrl", "versionWidth", "versionHeight",
        "imageVersions", "imageCandidates", "candidateUrl", "candidateWidth", "candidateHeight", "caption", "captionText",
    )

    private val gotos = setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)

    /**
     * The two instructions in front of [at] in the builder put the menu's helper in [register], a low
     * register of the hook's own: the lambda copied there, then its helper field read over it.
     */
    private fun assertHelperRead(code: List<Instruction>, at: Int, register: Int) {
        assertEquals("the lambda copied", Opcode.MOVE_OBJECT_FROM16, code[at - 2].opcode)
        assertEquals("from the lambda into the hook's register", listOf(register, lambdaRegister),
            (code[at - 2] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) })
        assertEquals("the helper read", Opcode.IGET_OBJECT, code[at - 1].opcode)
        assertEquals(helperField, code[at - 1].referenceText())
        assertEquals("over the copy", listOf(register, register), (code[at - 1] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) })
        assertTrue("v$register is under v16 and not the lambda's", register < 16 && register != lambdaRegister)
    }

    private fun assertUntouched(context: BytecodePatchContext) {
        assertTrue("the builder changed", context.method(lambda, "invoke").code().none { it.referenceText()?.startsWith("Lapp/hushgram/") == true })
        assertEquals("the handler changed", Opcode.CONST_STRING, context.method(helper, "A09").code().first().opcode)
        assertEquals("a bridge was written", Opcode.CONST_4, context.method(INSTAGRAM_MEDIA, "videoVersions").code().first().opcode)
        assertEquals("the row bridge was written", Opcode.RETURN_VOID, context.method(INSTAGRAM_MEDIA, "addDownloadRow").code().first().opcode)
    }

    private fun BytecodePatchContext.method(type: String, name: String, parameters: List<String>? = null): Method =
        classDefBy(type).methods.single { it.name == name && (parameters == null || it.parameterTypes.map(Any::toString) == parameters) }

    private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

    /** The index [branch] at [index] lands on. */
    private fun List<Instruction>.target(index: Int): Int {
        val address = IntArray(size + 1)
        forEachIndexed { i, instruction -> address[i + 1] = address[i] + instruction.codeUnits }
        return address.indexOf(address[index] + (this[index] as OffsetInstruction).codeOffset)
    }

    // ---- stand-ins shaped like Instagram 455's -------------------------------------------------

    private fun classes(
        name: String = FEED_HELPER_NAME,
        lateJump: Boolean = false,
        handlerRegisters: Int = 42,
        shortLists: Int = 1,
        shortListRegisters: Int = 4,
        pageReads: Pair<Int, Int> = 3 to 1,
        lookupReadsPages: Boolean = true,
        menuHoldsItem: Boolean = true,
        branchBeforeSplit: Boolean = false,
        flagSkipsRow: Boolean = false,
        inlineRow: Boolean = false,
        inlinedSheet: Boolean = false,
        sheetNoOnANo: Boolean = true,
        earlyExit: Boolean = false,
        optionEnum: Boolean = true,
        optionInitializesIcon: Boolean = true,
        menuKeepsState: Boolean = true,
        builderUsesMenu: Boolean = true,
        outlinedList: Boolean = false,
        outlinedLabel: Boolean = false,
        outlinesOnlyDoThat: Boolean = true,
        helperFields: Int = 1,
        helperFieldFinal: Boolean = true,
        rowPublic: Boolean = true,
        fenceConstant: Boolean = true,
        menuSession: Boolean = false,
    ): List<ClassDef> {
        val menu = ImmutableClassDef(
            helper, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null,
            listOfNotNull(
                ImmutableField(helper, "__redex_internal_original_name", "Ljava/lang/String;",
                    AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value, ImmutableStringEncodedValue(name), null, null),
                field(helper, "activity", activity),
                field(helper, "post", MEDIA),
                field(helper, "item", itemState).takeIf { menuHoldsItem },
                field(helper, "rows", state).takeIf { menuKeepsState },
                field(helper, "session", session).takeIf { menuSession },
            ),
            listOf(
                method(helper, "A09", listOf(OPTION), "V", handlerRegisters, static = false, body = """
                    const-string v0, "feed_action_sheet"
                    return-void
                """),
                // The getter that throws on null, by calling the one that reads the field.
                method(helper, "A00", listOf(helper), "$MEDIA", 2, static = true, body = """
                    invoke-static { p0 }, $helper->A01($helper)$MEDIA
                    move-result-object v0
                    return-object v0
                """),
                method(helper, "A01", listOf(helper), "$MEDIA", 2, static = true, body = """
                    iget-object v0, p0, $helper->post:$MEDIA
                    return-object v0
                """),
            ),
        )
        // The feed menu's builder, one case of a merged lambda: it reads the menu's helper out of a
        // final field of its lambda and the builder's state off the helper. Your own post goes past
        // the download check, handed a wrapper of the post, and two flags to the Download row, out of
        // line; anyone else's jumps past it. Some builds make the list and read the label through
        // methods R8 outlined, and some call nothing of the menu's past reading it. From 456 the row
        // is in line ([inlineRow]): the flag goes to the share sheet's check, whose yes skips the row.
        // 457's x86_64 inlines that check ([inlinedSheet]): a 0 flag jumps to a skip past the row on a
        // register set to 0 just before, so it runs on into the row.
        val finalField = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        val ownRows = if (inlinedSheet) """
            const/4 v5, 0x0
            iget-boolean v1, v0, $state->flagged:Z
            const/4 v9, ${if (flagSkipsRow) "0x1" else "0x0"}
            if-eqz v1, :skip
            const-wide v6, 0x81030300060b78L
            invoke-static { v2, v6, v7 }, $flag
            move-result v1
            if-eqz v1, :skip
            const/4 v9, 0x1
            :skip
            if-nez v9, :mine
            ${rowSmali(outlinedLabel)}
            :mine
            ${if (builderUsesMenu) "invoke-static { v13 }, $helper->A00($helper)$MEDIA" else "nop"}
            return-object v3
        """ else if (inlineRow) """
            const/4 v5, 0x0
            iget-boolean v1, v0, $state->flagged:Z
            invoke-static { v2, v1 }, $sheet
            move-result v1
            if-nez v1, :mine
            ${rowSmali(outlinedLabel)}
            :mine
            ${if (builderUsesMenu) "invoke-static { v13 }, $helper->A00($helper)$MEDIA" else "nop"}
            return-object v3
        """ else """
            iget-boolean v1, v0, $state->flagged:Z
            const/4 v5, 0x0
            if-eqz v1, ${if (flagSkipsRow) ":mine" else ":row"}
            const-wide v6, 0x81034200060c62L
            invoke-static { v2, v6, v7 }, $flag
            move-result v1
            if-eqz v1, :row
            :mine
            ${if (builderUsesMenu) "invoke-static { v13 }, $helper->A00($helper)$MEDIA" else "nop"}
            return-object v3
            :row
            ${rowSmali(outlinedLabel)}
            goto :mine
        """
        val lambdaFields = listOfNotNull(
            ImmutableField(lambda, "helper", "Ljava/lang/Object;", if (helperFieldFinal) finalField else AccessFlags.PUBLIC.value, null, null, null),
            ImmutableField(lambda, "helper2", "Ljava/lang/Object;", finalField, null, null, null).takeIf { helperFields == 2 },
            ImmutableField(lambda, "post", MEDIA, finalField, null, null, null),
        )
        val builder = classDef(lambda, listOf(method(lambda, "invoke", emptyList(), "Ljava/lang/Object;", 15, static = false, body = """
            ${if (earlyExit) "const/4 v3, 0x0\nif-eqz p0, :end" else ""}
            ${if (outlinedList) "invoke-static {}, $outline->A0b()Ljava/util/ArrayList;\nmove-result-object v3"
                else "new-instance v3, Ljava/util/ArrayList;\ninvoke-direct { v3 }, Ljava/util/ArrayList;-><init>()V"}
            ${if (branchBeforeSplit) "goto :captured\n:captured" else ""}
            iget-object v13, p0, $lambda->helper:Ljava/lang/Object;
            check-cast v13, $helper
            ${if (helperFields == 2) "iget-object v4, p0, $lambda->helper2:Ljava/lang/Object;\ncheck-cast v4, $helper" else ""}
            iget-object v0, v13, $helper->rows:$state
            ${if (builderUsesMenu) "invoke-static { v13 }, $helper->A01($helper)$MEDIA\nmove-result-object v4"
                else "iget-object v4, p0, $lambda->post:$MEDIA"}
            invoke-static { v4 }, $mine
            move-result v1
            if-eqz v1, :others
            new-instance v12, $checked
            invoke-direct { v12, v4 }, $checked-><init>($MEDIA)V
            const/4 v2, 0x0
            invoke-virtual { v2, v2, v12 }, $check
            move-result v1
            if-eqz v1, ${if (lateJump) ":others" else ":mine"}
            $ownRows
            :others
            iget-object v1, v0, $state->other:Ljava/lang/Object;
            sget-object v6, $OPTION->REPORT:$OPTION
            const v5, 0x7f000001
            invoke-static { v6, v0, v3, v5 }, $state->A01($OPTION${state}Ljava/util/ArrayList;I)V
            ${if (earlyExit) ":end" else ""}
            return-object v3
        """)), lambdaFields)
        // The builder's state and its row adder, which makes the row as 455's does: the kind handed
        // to it or its default, Redex's static write right before the add, and logging after it.
        val builderState = classDef(state, listOf(
            method(state, "A00", listOf(kind, OPTION, state, logger, "Ljava/lang/CharSequence;", "Ljava/util/ArrayList;", "Z"), "V", 9,
                static = true, body = """
                    if-nez p0, :kind
                    sget-object p0, $kind->A05:$kind
                    :kind
                    new-instance v0, $rowType
                    invoke-direct { v0 }, Ljava/lang/Object;-><init>()V
                    iput-object p1, v0, $rowType->option:$OPTION
                    iput-object p4, v0, $rowType->label:Ljava/lang/CharSequence;
                    iput-object p0, v0, $rowType->kind:$kind
                    iput-boolean p6, v0, $rowType->flag:Z
                    ${if (fenceConstant) "const/4 v1, 0x0" else "move v1, p6"}
                    sput v1, $fence
                    invoke-virtual { p5, v0 }, $listAdd
                    invoke-virtual { p3 }, $logger->A00()V
                    return-void
                """),
        ), listOf(field(state, "context", contextType), field(state, "flagged", "Z"), field(state, "other", "Ljava/lang/Object;")))
        val row = ImmutableClassDef(
            rowType, if (rowPublic) AccessFlags.PUBLIC.value else AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null,
            listOf(field(rowType, "option", OPTION), field(rowType, "label", "Ljava/lang/CharSequence;"), field(rowType, "kind", kind), field(rowType, "flag", "Z")),
            emptyList(),
        )
        val statics = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
        val kinds = classDef(kind, emptyList(), listOf(ImmutableField(kind, "A05", kind, statics or AccessFlags.FINAL.value, null, null, null)))
        val fences = classDef(fenceType, emptyList(), listOf(ImmutableField(fenceType, "DUMMY_VOLATILE", "I", statics, null, null, null)))
        val eligible = classDef(util, listOf(
            method(util, "A08", listOf(session, checked), "Z", 4, static = false, body = """
                const/4 v0, 0x0
                return v0
            """),
            // The download flow, which asks the check, then the server.
            method(util, "A00", emptyList(), "V", 3, static = false, body = """
                const/4 v0, 0x0
                invoke-virtual { p0, v0, v0 }, $check
                move-result v1
                const-string v0, "$ELIGIBILITY_PATH"
                return-void
            """),
            // 456's share sheet check: no on a 0 flag, else the server's answer (here a yes).
            method(util, "A0B", listOf(session, "Z"), "Z", 3, static = true, body = """
                const/4 v0, ${if (sheetNoOnANo) "0x0" else "0x1"}
                if-eqz p1, :no
                const/4 v0, ${if (sheetNoOnANo) "0x1" else "0x0"}
                :no
                return v0
            """),
        ))
        val mediaGetters = listOf(
            "AAh" to ("video_versions" to "Ljava/util/List;"),
            "A8P" to ("video_dash_manifest" to "Ljava/lang/String;"),
            "A3Q" to ("user" to USER),
            "A6v" to ("taken_at" to "Ljava/lang/Long;"),
            "A8k" to ("carousel_media" to "Ljava/util/List;"),
            "A3F" to ("image_versions2" to IMAGE_INFO),
        ).map { (name, field) -> getter(MEDIA, name, field.first, field.second) } +
            method(MEDIA, "getId", emptyList(), "Ljava/lang/String;", 1, static = false, body = """
                const/4 v0, 0x0
                return-object v0
            """)
        val versionGetters = listOf("getUrl" to ("url" to "Ljava/lang/String;"), "DvO" to ("width" to "Ljava/lang/Integer;"),
            "CK7" to ("height" to "Ljava/lang/Integer;"))
        val imageGetters = listOf("Bd1" to ("candidates" to "Ljava/util/List;"))
        // The short menu's list of the options it keeps: made once, answered as it is on one arm and
        // made read-only on the other, where a jump goes to the return.
        val shortList = { listName: String ->
            method(shortMenu, listName, listOf("Z"), "Ljava/util/List;", shortListRegisters, static = true, body = """
                sget-object v1, $WHY_OPTION
                sget-object v0, $REPORT_OPTION
                filled-new-array { v1, v0 }, [$OPTION
                move-result-object v1
                invoke-static { v1 }, Ljava/util/Arrays;->asList([Ljava/lang/Object;)Ljava/util/List;
                move-result-object v1
                if-nez p0, :short
                return-object v1
                :short
                invoke-static { v1 }, Ljava/util/Collections;->unmodifiableList(Ljava/util/List;)Ljava/util/List;
                move-result-object v0
                if-eqz v0, :done
                :done
                return-object v0
            """)
        }
        val shortMenus = classDef(shortMenu, listOf("A01", "A02").take(shortLists).map(shortList) +
            // A static list of the same shape reading Report alone, which isn't the menu's.
            method(shortMenu, "A03", listOf("Z"), "Ljava/util/List;", 2, static = true, body = """
                sget-object v0, $REPORT_OPTION
                const/4 v0, 0x0
                return-object v0
            """))
        // The page lookup, which reads a carousel's pages, and one of the same shape that doesn't.
        val mediaExt = classDef(MEDIA_EXT, listOf(
            method(MEDIA_EXT, "A0Q", listOf(MEDIA, "I"), MEDIA, 3, static = true, body = """
                ${if (lookupReadsPages) "invoke-virtual { p0 }, $MEDIA->A8k()Ljava/util/List;" else "nop"}
                const/4 v0, 0x0
                return-object v0
            """),
            method(MEDIA_EXT, "A0R", listOf(MEDIA, "I"), MEDIA, 3, static = true, body = """
                const/4 v0, 0x0
                return-object v0
            """),
        ))
        // Calls to the lookup: the feed state's page, another of its ints read less often, an int on a
        // class the menu doesn't hold read most often of all, and a constant.
        fun call(number: Int, holder: String, field: String) =
            method(pager, "p$number", listOf(MEDIA, holder), MEDIA, 4, static = true, body = """
                iget v0, p1, $holder->$field:I
                invoke-static { p0, v0 }, $pageLookup
                move-result-object v1
                return-object v1
            """)
        val calls = (1..pageReads.first).map { call(it, itemState, "page") } +
            (1..pageReads.second).map { call(10 + it, itemState, "scroll") } +
            (1..5).map { call(20 + it, elsewhere, "index") } +
            method(pager, "constant", listOf(MEDIA), MEDIA, 3, static = true, body = """
                const/4 v0, 0x0
                invoke-static { p0, v0 }, $pageLookup
                move-result-object v1
                return-object v1
            """)
        // What R8 outlines `new ArrayList()` and a label's getString into, or methods of the same
        // shape that do something else.
        val outlines = classDef(outline, listOf(
            method(outline, "A0b", emptyList(), "Ljava/util/ArrayList;", 1, static = true, body = if (outlinesOnlyDoThat) """
                new-instance v0, Ljava/util/ArrayList;
                invoke-direct { v0 }, Ljava/util/ArrayList;-><init>()V
                return-object v0
            """ else """
                new-instance v0, Ljava/util/ArrayList;
                const/4 v0, 0x0
                return-object v0
            """),
            method(outline, "A0y", listOf("Landroid/content/res/Resources;", "I"), "Ljava/lang/String;", 3, static = true,
                body = if (outlinesOnlyDoThat) """
                    invoke-virtual { p0, p1 }, Landroid/content/res/Resources;->getString(I)Ljava/lang/String;
                    move-result-object v0
                    invoke-static { v0 }, Lfixture/Checks;->A0F(Ljava/lang/Object;)V
                    return-object v0
                """ else """
                    const-string v0, "Download"
                    return-object v0
                """),
        ))
        return listOf(
            menu, builder, builderState, row, kinds, fences, eligible, shortMenus, mediaExt, classDef(pager, calls), outlines,
            ImmutableClassDef(OPTION, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value or
                (if (optionEnum) AccessFlags.ENUM.value else 0),
                "Ljava/lang/Enum;", null, null, null, emptyList(), listOf(
                    method(OPTION, "<init>", listOf("Ljava/lang/String;", "I", "I"), "V", 4, static = false, body = """
                        invoke-direct { p0, p1, p2 }, Ljava/lang/Enum;-><init>(Ljava/lang/String;I)V
                        iput ${if (optionInitializesIcon) "p3" else "p2"}, p0, $OPTION->iconDrawable:I
                        return-void
                    """),
                    method(OPTION, "getIconDrawable", emptyList(), "I", 2, static = false, body = """
                        iget v0, p0, $OPTION->iconDrawable:I
                        return v0
                    """),
                )),
            classDef(MEDIA, mediaGetters),
            classDef(USER, listOf(getter(USER, "A89", "username", "Ljava/lang/String;"))),
            anInterface(VIDEO_VERSION, versionGetters.map { it.first to it.second.second }),
            classDef(PANDO_VIDEO_VERSION, versionGetters.map { (name, field) -> getter(PANDO_VIDEO_VERSION, name, field.first, field.second) }),
            anInterface(IMAGE_INFO, imageGetters.map { it.first to it.second.second }),
            classDef(PANDO_IMAGE_INFO, imageGetters.map { (name, field) -> getter(PANDO_IMAGE_INFO, name, field.first, field.second) }),
            anInterface(IMAGE_URL, listOf("getUrl" to "Ljava/lang/String;", "getWidth" to "I", "getHeight" to "I")),
            ExtensionDex.classDef(INSTAGRAM_MEDIA),
        )
    }

    private val blockSheet = "Lfixture/BlockSheet;"
    private val blockShape = "$contextType$activity$session${USER}Ljava/lang/String;Ljava/lang/String;"
    private val blockOpen = "$blockSheet->open($blockShape)V"
    private val feedSpeed = "Lfixture/FeedSpeed;"
    private val feedManager = "Lfixture/FeedManager;"
    private val feedPlayer = "Lfixture/FeedPlayer;"
    private val feedEngine = "Lfixture/FeedEngine;"
    private val feedRecord = "Lfixture/FeedRecord;"
    private val feedRecordBase = "Lfixture/FeedRecordBase;"
    private val functionZero = "Lkotlin/jvm/functions/Function0;"

    /** The menu's classes, the extension's rows, and what each row needs of Instagram. */
    private fun postRowClasses(
        menuSession: Boolean = true,
        sheet: Boolean = true,
        player: Boolean = true,
        beforeSet: String = "",
        loaded: String = "",
    ): List<ClassDef> =
        classes(menuSession = menuSession) + ExtensionDex.classDef(FEED_POST_ROWS) +
            (if (sheet) listOf(blockSheetClass()) else emptyList()) + (if (player) feedPlayerClasses(beforeSet, loaded) else emptyList())

    /** Instagram's block sheet helper: its one instance, and the method that opens the sheet. */
    private fun blockSheetClass(): ClassDef = classDef(
        blockSheet,
        listOf(
            method(blockSheet, "open", listOf(contextType, activity, session, USER, "Ljava/lang/String;", "Ljava/lang/String;"), "V", 7,
                static = false, body = "return-void"),
            method(blockSheet, "A00", emptyList(), "V", 1, static = true, body = """
                const-string v0, "$BLOCK_HELPER_ANCHOR"
                return-void
            """),
        ),
        listOf(ImmutableField(blockSheet, "INSTANCE", blockSheet, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, null)),
    )

    /**
     * The manager's own getter of the post it has loaded, as 458 has it (05dF.A0A on 386421780): it reads the player, the
     * record, and the record's post off the record's base class. [loaded] names what a case changes.
     */
    private fun loadedGetters(loaded: String): List<Method> {
        fun getter(name: String) = method(feedManager, name, emptyList(), MEDIA, 3, static = false, body = listOfNotNull(
            "iget-object v0, p0, $feedManager->player:$feedPlayer",
            "iget-object v0, p0, $feedManager->playback:$feedRecord",
            if (loaded == "two records") "iget-object v1, p0, $feedManager->next:$feedRecord" else null,
            if (loaded == "no post") null else "iget-object v0, v0, $feedRecordBase->post:Ljava/lang/Object;",
            "const/4 v0, 0x0",
            "return-object v0",
        ).joinToString("\n"))
        return when (loaded) {
            "no getter" -> emptyList()
            "two getters" -> listOf(getter("A0A"), getter("A0B"))
            else -> listOf(getter("A0A"))
        }
    }

    /**
     * The hold for 2x: its controller, which asks a function for the manager, and the player that takes the speed.
     * [beforeSet] goes in right ahead of the call that sets it, and [loaded] is for [loadedGetters].
     */
    private fun feedPlayerClasses(beforeSet: String = "", loaded: String = ""): List<ClassDef> = listOf(
        classDef(
            feedSpeed,
            listOf(
                method(feedSpeed, "<init>", listOf(contextType, session, functionZero), "V", 4, static = false, body = """
                    iput-object p3, p0, $feedSpeed->function:$functionZero
                    return-void
                """),
                method(feedSpeed, "A01", listOf(feedSpeed, "Z"), "Z", 4, static = true, body = """
                    iget-object v0, p0, $feedSpeed->function:$functionZero
                    invoke-interface { v0 }, $functionZero->invoke()Ljava/lang/Object;
                    move-result-object v0
                    check-cast v0, $feedManager
                    const/high16 v1, 0x3f800000
                    iget-object v0, v0, $feedManager->player:$feedPlayer
                    if-eqz v0, :done
                    iget-object v0, v0, $feedPlayer->engine:$feedEngine
                    if-eqz v0, :done
                    $beforeSet
                    invoke-virtual { v0, v1 }, $feedEngine->A0U(F)V
                    :done
                    const-string v0, "Error resetting playback speed"
                    const-string v1, "$SPEED_RESET_TAG"
                    const/4 v0, 0x1
                    return v0
                """),
            ),
            listOf(field(feedSpeed, "function", functionZero)),
        ),
        classDef(
            feedManager,
            loadedGetters(loaded),
            listOf(field(feedManager, "player", feedPlayer), field(feedManager, "playback", feedRecord), field(feedManager, "next", feedRecord)),
        ),
        ImmutableClassDef(feedRecord, AccessFlags.PUBLIC.value, feedRecordBase, null, null, null, emptyList<ImmutableField>(), emptyList<Method>()),
        classDef(feedRecordBase, emptyList(), listOf(field(feedRecordBase, "post", "Ljava/lang/Object;"))),
        classDef(feedPlayer, emptyList(), listOf(field(feedPlayer, "engine", feedEngine))),
        classDef(feedEngine, listOf(method(feedEngine, "A0U", listOf("F"), "V", 2, static = false, body = "return-void"))),
    )

    private fun anInterface(type: String, methods: List<Pair<String, String>>): ClassDef = ImmutableClassDef(
        type, AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value,
        "Ljava/lang/Object;", null, null, null, null,
        methods.map { (name, returns) ->
            ImmutableMethod(type, name, emptyList(), returns, AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, null, null, null)
        },
    )

    private fun getter(owner: String, name: String, field: String, returns: String) =
        method(owner, name, emptyList(), returns, 2, static = false, body = """
            const v0, ${field.hashCode()}
            const/4 v0, 0x0
            return-object v0
        """)

    /** The builder's own Download row: the option, the label read through the state's context, the kind, then the add. */
    private fun rowSmali(outlinedLabel: Boolean) = """
        sget-object v7, $DOWNLOAD
        iget-object v1, v0, $state->context:$contextType
        invoke-virtual { v1 }, Landroid/content/Context;->getResources()Landroid/content/res/Resources;
        move-result-object v2
        const v1, 0x7f131703
        ${if (outlinedLabel) "invoke-static { v2, v1 }, $outline->A0y(Landroid/content/res/Resources;I)Ljava/lang/String;"
            else "invoke-virtual { v2, v1 }, Landroid/content/res/Resources;->getString(I)Ljava/lang/String;"}
        move-result-object v10
        sget-object v6, $kind->A05:$kind
        move-object v8, v0
        const/4 v9, 0x0
        move-object v11, v3
        move v12, v5
        invoke-static/range { v6 .. v12 }, $adder
    """

    private fun method(owner: String, name: String, parameters: List<String>, returns: String, registers: Int, static: Boolean, body: String): Method {
        val flags = AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else 0)
        val mutable = MutableMethod(
            ImmutableMethod(
                owner, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                ImmutableMethodImplementation(registers, emptyList(), null, null),
            ),
        )
        mutable.addInstructions(0, body.trimIndent())
        return ImmutableMethod.of(mutable)
    }

    private fun field(owner: String, name: String, type: String) =
        ImmutableField(owner, name, type, AccessFlags.PUBLIC.value, null, null, null)

    private fun classDef(type: String, methods: List<Method>, fields: List<ImmutableField> = emptyList()): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, fields, methods)
}
