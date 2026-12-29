/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.reels.cleanup

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.instagram.direct.reels.VIEWER_CONFIG
import app.morphe.patches.instagram.direct.reels.ViewerConfigPath
import app.morphe.patches.instagram.misc.extension.PURGE_MARKER
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.markers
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
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanUpReelsHookTest {
    /** What a render takes and answers on 460 (06iv and 07j1 on 386614099). */
    private val scope = "Lfixture/ComponentScope;"
    private val component = "Lfixture/Component;"

    /** What the clips UFI's and the pause component's builders take on 460 (15yV on 386614099). */
    private val builderScope = "Lfixture/BuilderScope;"
    private val productDetails = "Lcom/instagram/user/model/ProductDetailsProductItemDictIntf;"

    /** The hooks the patch writes are in the ReelDeclutter the bundle ships, public and static. */
    @Test
    fun theHooksAreInTheExtension() {
        for (hook in listOf(
            HIDE_FOLLOW_BUTTON, HIDE_CHIPS, HIDE_SOCIAL_FOOTER, HIDE_SOCIAL_CONTEXT, HIDE_COMMENT_BAR, HIDE_EVERY_COMMENT_BAR,
            HIDE_SAVE_BUTTON, HIDE_SAVE_COUNT, HIDE_DIRECT_REPLY_BAR, KEEP_COMMENT_BAR_SPACE,
            HIDE_LIKE_BUTTON, HIDE_LIKE_COUNT, HIDE_COMMENT_BUTTON, HIDE_COMMENT_COUNT, HIDE_PAUSE_ICON, HIDE_PAUSE_SOUND_BUTTON,
            HIDE_REPOST_COUNT, SHARE_COUNT, HIDE_MORE_BUTTON, HIDE_ATTRIBUTION,
        )) {
            val declared = ExtensionDex.classDef(hook.substringBefore("->")).methods
                .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
                .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
            assertTrue("$hook is not in the extension: $declared", hook.substringAfter("->") in declared)
        }
    }

    /** Each part's method asks its hook first. */
    @Test
    fun eachPartAsksItsHookFirst() {
        val context = PatchContexts.of(classes())

        hideReelParts()

        REEL_PARTS.forEach { part ->
            val method = context.mutableClassDefBy(owner(part.marker)).methods.single()
            assertGuardFirst(part.marker, part, method)
        }
        val ufi = context.mutableClassDefBy(UFI).methods
        assertEquals(setOf("A0p", "A0M", "A0D", "A0K", "A02", "A0J", "A0E", "A0C", "A0G", "A0H"), ufi.map { it.name }.toSet())
        SAVE_PARTS.zip(listOf("A0M", "A0D")).forEach { (part, name) -> assertGuardFirst(part.marker, part, ufi.single { it.name == name }) }
        // The Like and Comment buttons and their counts (#668), the repost count (#719) and the More
        // button's two builders (#647); the Comment button's render stays as it was.
        (LIKE_PARTS + COMMENT_BUTTON + COMMENT_COUNT + REPOST_COUNT + MORE_PARTS)
            .zip(listOf("A0K", "A02", "A0J", "A0E", "A0C", "A0G", "A0H")).forEach { (part, name) ->
            assertGuardFirst(part.hook, part, ufi.single { it.name == name })
        }
        // The share count (#719): handed to the hook right before its add, which the branch with no
        // count reaches through the hook too.
        assertShareCountHooked("stand-in", ufi.single { it.name == "A0p" }, 1, component, reached = true)
        assertEquals("the Comment button's render was touched", 3,
            context.mutableClassDefBy(owner(COMMENT_BUTTON_RENDER)).methods.single().instructions().size)
        // The reel CTA's render is asked right where it starts building the product button, after its three checks.
        assertGuardFirst(PRODUCT_CTA.marker, PRODUCT_CTA, context.mutableClassDefBy(owner(PRODUCT_CTA.marker)).methods.single(), at = 10)
        // A paused reel's big pause icon and sound button (#686); the component's render stays as it was.
        val pause = context.mutableClassDefBy(PAUSE).methods
        PAUSE_PARTS.zip(listOf("A01", "A0A")).forEach { (part, name) -> assertGuardFirst(part.marker, part, pause.single { it.name == name }) }
        assertEquals("the pause component's render was touched", 2, pause.single { it.name == "A0p" }.instructions().size)
        assertBubblesGuarded("stand-in", context.mutableClassDefBy(BUBBLES).methods.single(), "$NO_BUBBLES->A00:$NO_BUBBLES")
        assertLineGuarded("stand-in", context.mutableClassDefBy(VIEW_UTIL).methods.single(), 1, 2, 1)
        val bar = context.mutableClassDefBy(BAR)
        assertCommentBarGuarded("stand-in", bar.methods.single { it.name == "A1Q" }, bar.methods.single { it.name == "onViewCreated" },
            "$BAR->source:$CLIPS_VIEWER_SOURCE", "$BAR->A1O()V", "$BAR->bar:$VIEW", 0)
        assertSpaceKept("stand-in", bar.methods.single { it.name == "A1O" }, "$BAR->bar:$VIEW", "$BAR->source:$CLIPS_VIEWER_SOURCE", 1)
        val back = context.mutableClassDefBy(UNVANISH).methods.single()
        assertUnVanishGuarded("stand-in", back, 5, 2, "$BAR->source:$CLIPS_VIEWER_SOURCE", "$BAR->A1O()V", 0)
        val show = context.mutableClassDefBy(REPLY_BASE).methods.single { it.name == "A1R" }
        val created = context.mutableClassDefBy(REPLY).methods.single { it.name == "onViewCreated" }
        val before = classes()
        fun stock(type: String, name: String) = before.single { it.type == type }.methods.single { it.name == name }.instructions()
        assertEquals("the show grows by the copy of the controller and the guard", stock(REPLY_BASE, "A1R").size + 5, show.instructions().size)
        assertEquals("onViewCreated grows by the guard", stock(REPLY, "onViewCreated").size + 4, created.instructions().size)
        assertReplyBarGuarded("stand-in", show, created, "$REPLY->hidden:Z", "$REPLY->source:$CLIPS_VIEWER_SOURCE", "A1Q")
        assertReplyBarBridge("stand-in", context, REPLY, STAND_IN_CONFIG)
        // The flag's registers, as the stand-in wrote them: v0 over the controller it cast, and v0 off p0, v5.
        val shown = show.instructions().first { it.opcode == Opcode.IGET_BOOLEAN } as TwoRegisterInstruction
        assertEquals(0 to 0, shown.registerA to shown.registerB)
        val made = created.instructions().last { it.opcode == Opcode.IGET_BOOLEAN } as TwoRegisterInstruction
        assertEquals(0 to 5, made.registerA to made.registerB)
        // Instagram's hide, with the Spotlight reply bar's branch merged in, is as it was.
        assertEquals(stock(REPLY_BASE, "A1Q").map { it.opcode }, context.mutableClassDefBy(REPLY_BASE).methods.single { it.name == "A1Q" }
            .instructions().map { it.opcode })
    }

    /**
     * 460's show reads the hidden flag over the controller it cast, on all four builds (0UM3.A1R on
     * 386614099). The controller is copied into a local nothing reads there first, and the guard
     * reads the viewer's source off the copy.
     */
    @Test
    fun aShowReadingTheFlagOverTheControllerKeepsTheController() {
        val context = PatchContexts.of(classes())

        hideReelParts()

        val show = context.mutableClassDefBy(REPLY_BASE).methods.single { it.name == "A1R" }
        val created = context.mutableClassDefBy(REPLY).methods.single { it.name == "onViewCreated" }
        assertReplyBarGuarded("over the controller", show, created, "$REPLY->hidden:Z", "$REPLY->source:$CLIPS_VIEWER_SOURCE", "A1Q")
        val code = show.instructions()
        val read = code.indexOfFirst { it.opcode == Opcode.IGET_BOOLEAN }
        assertEquals("the controller is kept in the one free local", 1, (code[read - 1] as TwoRegisterInstruction).registerA)
    }

    /**
     * A reel tapped in a chat that has a Blend opens as the Blend's (#804), so the extension reads the
     * viewer's config off the controller the hook hands it, through a bridge written here. A controller
     * with no one public way to it keeps the stub, which answers none, and hides the bar by the source
     * alone, its guard the same. A config set later, like the audio player's, is no way to it.
     */
    @Test
    fun aControllerWithoutOneWayToItsConfigHidesByTheSourceAlone() {
        for (case in listOf(
            "no state", "two states", "private config", "config set later", "private state", "private state class", "private controller",
        )) {
            val context = PatchContexts.of(classes(replyBar = case))

            hideReelParts()

            val show = context.mutableClassDefBy(REPLY_BASE).methods.single { it.name == "A1R" }
            val created = context.mutableClassDefBy(REPLY).methods.single { it.name == "onViewCreated" }
            assertReplyBarGuarded(case, show, created, "$REPLY->hidden:Z", "$REPLY->source:$CLIPS_VIEWER_SOURCE", "A1Q")
            assertReplyBarBridge(case, context, REPLY, null)
            val before = classes(replyBar = case).single { it.type == REPLY_BASE }.methods.single { it.name == "A1R" }.instructions().size
            assertEquals("$case: the show grows by the copy of the controller and the guard alone", before + 5, show.instructions().size)
        }
    }

    /**
     * A reply bar controller without the viewer's source, or whose hidden flag can't be told, or
     * read where a hook right after it would be skipped or lose the controller, fails the patch,
     * and so does a viewer's source that doesn't name a chat.
     */
    @Test
    fun aReplyBarControllerItCantReadFailsThePatch() {
        for (case in listOf(
            "no source", "two flags", "over the controller", "jumped", "read twice", "no hide", "hide on another register",
            "show elsewhere", "no chat source", "hide overridden",
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes(replyBar = case)).let { _ -> hideReelParts() } }
            assertTrue("$case: ${failure.message}", failure.message!!.contains("direct reply bar"))
        }
    }

    /** A controller that doesn't keep where its viewer was opened from, or keeps its bar twice, fails the patch. */
    @Test
    fun aCommentBarControllerItCantReadFailsThePatch() {
        for ((case, classes) in listOf(
            "no source" to classes(barSource = false),
            "stored twice" to classes(barStores = 2),
            "this reused" to classes(barThisReused = true),
            "unVanish hiding twice" to classes(unVanish = "twice"),
            "unVanish not reading the controller after its trace" to classes(unVanish = "no read"),
            "unVanish jumping past the hook" to classes(unVanish = "jumped"),
            "unVanish without a trace" to classes(unVanish = "no trace"),
            "unVanish's hide reading what's written after the trace" to classes(unVanish = "rewritten"),
            "a hide with one local" to classes(barHide = "one local"),
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes).let { _ -> hideReelParts() } }
            assertTrue("$case: ${failure.message}", failure.message!!.contains("comment bar"))
        }
    }

    /**
     * Only a write on the way from the hook to the hide stops the patch. The shown branch writing
     * what the hidden branch answers never reaches the hide, so the hook's jump skips nothing.
     */
    @Test
    fun onlyAWriteOnTheWayToTheHideFailsThePatch() {
        val context = PatchContexts.of(classes(unVanish = "shown rewrites"))
        hideReelParts()
        assertUnVanishGuarded("shown rewrites", context.mutableClassDefBy(UNVANISH).methods.single(), 5, 2,
            "$BAR->source:$CLIPS_VIEWER_SOURCE", "$BAR->A1O()V", 0)

        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(classes(unVanish = "rewritten")).let { _ -> hideReelParts() } }
        assertTrue(failure.message!!, failure.message!!.contains("writes v1 between its trace and the hide"))
    }

    @Test
    fun aBubblesUseCaseWithoutItsOwnNoneStateFailsThePatch() {
        val context = PatchContexts.of(classes(noneOfItsOwn = false))
        val failure = assertThrows(PatchException::class.java) { hideReelParts() }
        assertTrue(failure.message!!, failure.message!!.contains(FLOATING_BUBBLES))
    }

    /**
     * 459 dropped the floating bubbles use case's toString as well as its marker, so no class names
     * it. The use case is then the final class keeping the session alone whose method takes the
     * viewer's config, an enum and a Function0, reads the config's source and answers its
     * no-bubbles state first, and it's guarded the same way.
     */
    @Test
    fun aBubblesUseCaseNamedNowhereIsFoundByItsShape() {
        val context = PatchContexts.of(classes(bubblesShape = "unnamed"))

        hideReelParts()

        assertBubblesGuarded("unnamed", context.mutableClassDefBy(BUBBLES).methods.single(), "$NO_BUBBLES->A00:$NO_BUBBLES")
    }

    /** Two such use cases, or one keeping more than the session, taking no enum or never reading the source, fail the patch. */
    @Test
    fun anUnnamedBubblesUseCaseItCantTellFailsThePatch() {
        for (case in listOf("unnamed twice", "unnamed keeping more", "unnamed without its enum", "unnamed without the source")) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes(bubblesShape = case)).let { _ -> hideReelParts() } }
            assertTrue("$case: ${failure.message}", failure.message!!.contains(FLOATING_BUBBLES))
        }
    }

    /** A check whose type names neither Followed by nor Liked by isn't the social context line's. */
    @Test
    fun aLineTypeNamingNeitherFailsThePatch() {
        val context = PatchContexts.of(classes(typeNames = listOf("FOLLOWER_COUNT")))
        val failure = assertThrows(PatchException::class.java) { hideReelParts() }
        assertTrue(failure.message!!, failure.message!!.contains("FOLLOWED_BY"))
    }

    /**
     * The check is handed the line and answers whether to leave it out, so its callers skip the line
     * on yes (#1013): the hook answers 1.
     */
    @Test
    fun aCheckHandedTheLineAnswersYesToLeaveItOut() {
        val context = PatchContexts.of(classes())

        hideReelParts()

        assertLineGuarded("handed", context.mutableClassDefBy(VIEW_UTIL).methods.single(), 1, 2, 1)
    }

    /** A check that makes the line itself rather than being handed it isn't the one the patch knows. */
    @Test
    fun aCheckMakingTheLineItselfFailsThePatch() {
        val context = PatchContexts.of(classes(handsLine = false))
        val failure = assertThrows(PatchException::class.java) { hideReelParts() }
        assertTrue(failure.message!!, failure.message!!.contains("expected it to read the type of the line it's handed"))
    }

    @Test
    fun aMissingPartFailsThePatch() {
        val context = PatchContexts.of(classes(leaveOut = "ClipsMetaAiPillComponent_render"))
        val failure = assertThrows(PatchException::class.java) { hideReelParts() }
        assertTrue(failure.message!!, failure.message!!.contains("ClipsMetaAiPillComponent_render"))
    }

    /** The Save button's builder has to be an instance method of a scope and two longs, and each of the two has to be found. */
    @Test
    fun aSaveBuilderItCantReadFailsThePatch() {
        for ((case, classes) in listOf(
            "static" to classes(saveShape = "static"),
            "other parameters" to classes(saveShape = "parameters"),
            "returning a boolean" to classes(saveShape = "boolean"),
            "no save button" to classes(leaveOut = SAVE_PARTS[0].marker),
            "no save count" to classes(leaveOut = SAVE_PARTS[1].marker),
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes).let { _ -> hideReelParts() } }
            assertTrue("$case: ${failure.message}", failure.message!!.contains("maybeCreateSave"))
        }
    }

    /** One method found for both, a Save button's builder loading save_count, would be guarded twice, so it fails the patch. */
    @Test
    fun aSingleMethodBuildingBothSavePartsFailsThePatch() {
        val both = classes(saveShape = "both")
        val failure = assertThrows(PatchException::class.java) { PatchContexts.of(both).let { _ -> hideReelParts() } }
        assertTrue(failure.message!!, failure.message!!.contains("held by one method"))
    }

    /**
     * The Like builders have to be instance builders of the clips UFI, and the Comment button's
     * builder and the comment count's each found once there (#668).
     */
    @Test
    fun aLikeOrCommentBuilderItCantFindFailsThePatch() {
        for ((case, classes, expected) in listOf(
            Triple("static like", classes(ufiShape = "static like"), LIKE_PARTS[0].marker),
            Triple("no like count", classes(leaveOut = LIKE_PARTS[1].marker), LIKE_PARTS[1].marker),
            Triple("no comment button", classes(ufiShape = "no comment button"), "Comment button"),
            Triple("two comment counts", classes(ufiShape = "two counts"), UFI_COUNT),
            // The repost and share counts (#719).
            Triple("two repost counts", classes(ufiShape = "two repost counts"), "for the repost count"),
            Triple("no share count", classes(ufiShape = "no share count"), "no call of the UFI's own"),
            Triple("share count read later", classes(ufiShape = "share count read later"), "read again after the add"),
            // The More button's builders (#647).
            Triple("no More button", classes(leaveOut = MORE_BUTTON_NAME), "loading \"$MORE_BUTTON_NAME\""),
            Triple("no paged More button", classes(leaveOut = PAGED_MORE), "loading \"$PAGED_MORE\""),
            Triple("instance More button", classes(ufiShape = "instance more"), "is not a static builder"),
            Triple("paged More on its own", classes(ufiShape = "paged more alone"), "doesn't call A0G"),
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes).let { _ -> hideReelParts() } }
            assertTrue("$case: ${failure.message}", failure.message!!.contains(expected))
        }
    }

    /**
     * The pause icon's and the sound button's builders have to be found once each, as instance
     * builders of one component taking the same scope first (#686).
     */
    @Test
    fun aPausedReelBuilderItCantFindFailsThePatch() {
        for ((case, classes, expected) in listOf(
            Triple("no pause icon", classes(leaveOut = PAUSE_PARTS[0].marker), PAUSE_PARTS[0].marker),
            Triple("static pause icon", classes(pauseShape = "static icon"), "is not an instance builder"),
            Triple("sound button elsewhere", classes(pauseShape = "apart"), "not in the same component"),
            Triple("another scope", classes(pauseShape = "scope"), "same component scope"),
        )) {
            val failure = assertThrows(case, PatchException::class.java) { PatchContexts.of(classes).let { _ -> hideReelParts() } }
            assertTrue("$case: ${failure.message}", failure.message!!.contains(expected))
        }
    }

    @Test
    fun aMarkerInTwoMethodsFailsThePatch() {
        val copy = render("Lfixture/Copy;", marker("ClipsRelatedAdsPivotComponent_render"))
        val context = PatchContexts.of(classes() + copy)
        val failure = assertThrows(PatchException::class.java) { hideReelParts() }
        assertTrue(failure.message!!, failure.message!!.contains("expected one method holding the ClipsRelatedAdsPivotComponent_render marker"))
    }

    @Test
    fun aRenderOfAnotherShapeFailsThePatch() {
        val context = PatchContexts.of(classes(staticRender = "ClipsRelatedAdsPivotComponent_render"))
        val failure = assertThrows(PatchException::class.java) { hideReelParts() }
        assertTrue(failure.message!!, failure.message!!.contains("is not a render taking one scope"))
    }

    /**
     * 460's x86 build keeps the poll's count in a static of the component's own class, which its
     * render calls (0Rab.A00 on 386614100). A class with only the static, not a render, is no part.
     */
    @Test
    fun aRenderAskingAStaticOfItsOwnForItsIdIsFound() {
        val marker = "PollCTAComponent_render"
        val poll = "Lfixture/OutlinedPoll;"
        val count = "0x${RENDER_LITERALS.getValue(marker).toString(16)}"
        val counts = { type: String ->
            method(type, "A00", listOf("Lfixture/Votes;", "I"), "Ljava/lang/String;", 4, """
                const v0, $count
                const/4 v0, 0x0
                return-object v0
            """)
        }
        val outlined = classOf(
            poll, "Lfixture/KComponent;", counts(poll),
            method(poll, "A0p", listOf(scope), component, 4, """
                const/4 v0, 0x0
                invoke-static { v0, v0 }, $poll->A00(Lfixture/Votes;I)Ljava/lang/String;
                invoke-static { v0, v0 }, $poll->A00(Lfixture/Votes;I)Ljava/lang/String;
                return-object v0
            """, static = false),
        )
        val other = "Lfixture/PollVotes;"
        val context = PatchContexts.of(classes(leaveOut = marker) + outlined + classOf(other, "Ljava/lang/Object;", counts(other)))
        val found = findReelParts().renders.entries.single { it.key.marker == marker }.value
        assertEquals("the outlined poll's render", "$poll->A0p", "${found.definingClass}->${found.name}")
    }

    /** Both kinds of suggestion pill answer to the one switch, the shopping routes to the other (#332). */
    @Test
    fun theRelatedAdsPivotAndTheShopRoutesAnswerToTheirSwitches() {
        assertEquals(
            setOf("ClipsContentDeepDiveComponent_render", "ClipsRelatedAdsPivotComponent_render"),
            REEL_PARTS.filter { it.hook == HIDE_SEARCH_PILL }.map { it.marker }.toSet(),
        )
        assertEquals(HIDE_PRODUCT_PILLS, PRODUCT_CTA.hook)
        assertEquals(HIDE_PRODUCT_PILLS, REEL_PARTS.single { it.marker == "ShopLensCtaComponent_render" }.hook)
    }

    /** A CTA render that doesn't check its label before building the product button isn't the one the patch knows. */
    @Test
    fun aProductButtonOfAnotherShapeFailsThePatch() {
        val context = PatchContexts.of(classes(productCtaShape = "no label check"))
        val failure = assertThrows(PatchException::class.java) { hideReelParts() }
        assertTrue(failure.message!!, failure.message!!.contains("${PRODUCT_CTA.marker} part, and its anchor names none"))
    }

    @Test
    fun aCheckThatIsNotABooleanFailsThePatch() {
        val context = PatchContexts.of(classes(checkReturns = "I"))
        assertThrows(PatchException::class.java) { hideReelParts() }
    }

    /**
     * In each declared build every part is one method of its shape, and each gets its hook first,
     * and so do the floating bubbles use case and the social context check.
     */
    @Test
    fun eachDeclaredBuildHidesEveryPart() {
        val versions = AppCompatibilities.instagram().single().targets.mapNotNull { it.version }.toSet()
        val checked = mutableSetOf<String>()
        for (version in versions) {
            for (bundle in Fixtures.files { it.extension == "apks" && it.name.contains("-$version-") }) {
                hidesEveryPart(bundle, bundle.name)
                checked += version
            }
        }
        assertEquals("a declared build has no fixture", versions, checked)
    }

    /**
     * The same in the other builds of each declared version, which are compiled on their own and
     * name every class differently. The Reels tab's own comment bar, the in-viewer component's
     * render, is one method of a render's shape in each of them too (#119).
     */
    @Test
    fun eachOtherBuildHidesEveryPart() {
        val builds = Fixtures.otherBuilds()
        for (apk in builds) hidesEveryPart(apk, apk.parentFile.name)
        assertEquals("other builds of ${Fixtures.VERSION}", Fixtures.OTHER_BUILDS, builds.size)
    }

    private fun hidesEveryPart(bundle: File, label: String) {
        val markers = CLEANUP_MARKERS.toSet()
        // The classes holding a marker or loading what a part's anchor looks for, with the string
        // pools they ask; 460 holds nine of the markers, and the anchors find the other parts. And every
        // final class keeping the session alone with a method taking what the floating bubbles use
        // case does, which names itself nowhere from 459 on.
        val sliced = FixtureDex.classesLoadingAny(bundle, ANCHOR_STRINGS) { classDef ->
            AccessFlags.FINAL.isSet(classDef.accessFlags) &&
                classDef.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.type } == listOf(BUBBLES_SESSION) &&
                classDef.methods.any { it.parameterTypes.map(Any::toString).containsAll(BUBBLES_TAKES) } ||
                classDef.methods.any { method ->
                method.implementation?.instructions?.any { instruction ->
                    val string = ((instruction as? ReferenceInstruction)?.reference as? StringReference)?.string
                    if (string != null) {
                        string.startsWith("android_purge_") && PURGE_MARKER.find(string)?.groupValues?.get(1) in markers
                    } else {
                        instruction.opcode in LITERAL_LOADS && (instruction as WideLiteralInstruction).wideLiteral in ANCHOR_LITERALS
                    }
                } == true
            }
        }
        val slicedTypes = sliced.associateBy { it.type }
        fun classesLoading(string: String) = sliced.filter { classDef -> classDef.methods.any { FixtureDex.loads(it, string, slicedTypes) } }
        fun Method.holds(marker: String) = marker in markers()
        val lineHolder = sliced.flatMap { it.methods }.single { it.holds(SOCIAL_CONTEXT_CHECK) }
        // And the classes the anchors and checks read off those: the viewer's source, the types the
        // social context's method reads, the components the author info builds, the Subscribe
        // button's among them, and the classes the info overlay's render calls, the floating bubbles
        // check's among them.
        val more = mutableSetOf(CLIPS_VIEWER_SOURCE)
        // And the enum the floating bubbles use case is handed right before its Function0.
        more += sliced.flatMap { it.methods }.map { it.parameterTypes.map(Any::toString) }.filter { it.containsAll(BUBBLES_TAKES) }
            .mapNotNull { it.getOrNull(it.indexOf(BUBBLES_TAKES.last()) - 1) }.filter { it.startsWith("LX/") }
        more += lineHolder.instructions().filter { it.opcode == Opcode.IGET_OBJECT }.map { ((it as ReferenceInstruction).reference as FieldReference).type }
        more += classesLoading(AUTHOR_INFO).flatMap { it.methods }.map { it.returnType }.filter { it.startsWith("L") }
        more += classesLoading(INFO_OVERLAY).flatMap { it.methods }.flatMap { it.instructions() }
            .filter { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }
            .map { ((it as ReferenceInstruction).reference as MethodReference).definingClass }
        val first = FixtureDex.withStringPools(
            bundle, sliced + FixtureDex.classes(bundle, more - slicedTypes.keys).values.map { ImmutableClassDef.of(it) } +
                ImmutableClassDef.of(ExtensionDex.classDef(DECLUTTER)),
        ).distinctBy { it.type }
        // And the classes of the reply bar controller's fields, one of them the viewer's state holding its
        // config (#804). The controller holds no marker on 460, so a first look finds it.
        val replyController = PatchContexts.of(first).let { _ -> findReelParts() }.replyBar.created.definingClass
        val stateTypes = first.single { it.type == replyController }.fields
            .filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type.startsWith("L") }.map { it.type }.toSet() - first.map { it.type }.toSet()
        val classes = first + FixtureDex.classes(bundle, stateTypes).values.map { ImmutableClassDef.of(it) }
        val byType = classes.associateBy { it.type }
        val context = PatchContexts.of(classes)

        val sites = findReelParts()
        hideReelParts(sites)

        fun after(before: Method) = context.mutableClassDefBy(before.definingClass).methods.single {
            it.name == before.name && it.parameterTypes.map(Any::toString) == before.parameterTypes.map(Any::toString)
        }
        fun signature(method: Method) = "${method.definingClass}->${method.name}(${method.parameterTypes.joinToString("")})${method.returnType}"
        fun holders(marker: String) = classes.flatMap { it.methods }.filter { it.holds(marker) }
        // A part whose marker is still held is the method holding it.
        fun assertHolder(marker: String, found: Method) = holders(marker).forEach {
            assertEquals("$label: $marker's holder", signature(it), signature(found))
        }
        // The components whose render, a one-scope instance method, loads [name].
        fun componentsLoading(name: String) = classes.flatMap { it.methods }.filter { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.size == 1 && FixtureDex.loads(method, name, byType)
        }.map { it.definingClass }.toSet()
        REEL_PARTS.forEach { part ->
            val before = sites.renders.getValue(part)
            assertHolder(part.marker, before)
            val after = after(before)
            assertEquals("$label: ${part.marker} size", before.instructions().size + 5, after.instructions().size)
            assertGuardFirst("$label: ${part.marker}", part, after)
        }
        // The Save button and the save count: one method each, an instance builder of a scope and two
        // longs, guarded first. No other method of the build asks either hook, a feed post's included.
        SAVE_PARTS.forEach { part ->
            val before = sites.saves.getValue(part)
            assertFalse("$label: ${part.marker} is static", AccessFlags.STATIC.isSet(before.accessFlags))
            assertEquals("$label: ${part.marker} parameters", listOf("J", "J"), before.parameterTypes.drop(1).map { it.toString() })
            val after = after(before)
            assertEquals("$label: ${part.marker} size", before.instructions().size + 5, after.instructions().size)
            assertGuardFirst("$label: ${part.marker}", part, after)
            val askers = classes.flatMap { classDef -> context.mutableClassDefBy(classDef.type).methods.map { classDef.type to it } }
                .filter { (_, method) -> method.instructions().any { (it as? ReferenceInstruction)?.reference?.toString() == part.hook } }
            assertEquals("$label: who asks ${part.hook}", listOf("${before.definingClass}->${before.name}"),
                askers.map { (type, method) -> "$type->${method.name}" })
        }
        assertTrue("$label: the Save button's builder answers the Save button",
            sites.saves.getValue(SAVE_PARTS[0]).returnType in componentsLoading(SAVE_BUTTON))
        assertTrue("$label: the save count's builder loads $SAVE_COUNT",
            FixtureDex.loads(sites.saves.getValue(SAVE_PARTS[1]), SAVE_COUNT, byType))
        // The Like button, the like count, the Comment button and the comment count (#668): each hook
        // is asked by one instance method of the clips UFI, first thing, and by nothing else. The Like
        // button's builder answers the component whose render loads like_button, the like count's
        // loads ufi_count, the Comment button's answers the component whose render loads
        // comment_button, and the comment count's takes the same parameters and loads ufi_count.
        val ufiType = sites.ufiParts.getValue(LIKE_PARTS[0]).definingClass
        val hooked = (LIKE_PARTS + COMMENT_BUTTON + COMMENT_COUNT + REPOST_COUNT).associateWith { part ->
            val askers = classes.flatMap { context.mutableClassDefBy(it.type).methods.toList() }
                .filter { method -> method.instructions().any { (it as? ReferenceInstruction)?.reference?.toString() == part.hook } }
            assertEquals("$label: who asks ${part.hook}", listOf(ufiType), askers.map { it.definingClass })
            val after = askers.single()
            val before = classes.single { it.type == ufiType }.methods.single {
                it.name == after.name && it.parameterTypes.map(Any::toString) == after.parameterTypes.map(Any::toString)
            }
            assertFalse("$label: ${part.hook}'s builder is static", AccessFlags.STATIC.isSet(before.accessFlags))
            assertEquals("$label: ${part.hook}'s builder size", before.instructions().size + 5, after.instructions().size)
            assertGuardFirst("$label: ${part.hook}", part, after)
            before
        }
        assertTrue("$label: the Like button's builder answers the Like button",
            hooked.getValue(LIKE_PARTS[0]).returnType in componentsLoading(LIKE_BUTTON))
        assertTrue("$label: the like count loads $UFI_COUNT", FixtureDex.loads(hooked.getValue(LIKE_PARTS[1]), UFI_COUNT, byType))
        assertTrue("$label: the Comment button's builder answers the Comment button",
            hooked.getValue(COMMENT_BUTTON).returnType in componentsLoading(COMMENT_BUTTON_NAME))
        val commentCount = hooked.getValue(COMMENT_COUNT)
        assertEquals("$label: the comment count's parameters", hooked.getValue(COMMENT_BUTTON).parameterTypes.map(Any::toString),
            commentCount.parameterTypes.map(Any::toString))
        assertTrue("$label: the comment count loads $UFI_COUNT", commentCount.instructions().any {
            ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == UFI_COUNT
        })
        // The repost count (#719): its builder holds no marker, takes the Save builders' scope and two
        // colors and loads ufi_count.
        val repostCount = hooked.getValue(REPOST_COUNT)
        assertEquals("$label: the repost count's markers", emptyList<String>(), repostCount.markers())
        assertEquals("$label: the repost count's parameters", listOf("J", "J"), repostCount.parameterTypes.drop(1).map { it.toString() })
        assertTrue("$label: the repost count loads $UFI_COUNT", repostCount.instructions().any {
            ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == UFI_COUNT
        })
        // The More button (#647): its static builder in the UFI, loading more_button, and a paged card's
        // instance builder calling it, both guarded first, growing by the guard alone, and the only two
        // methods asking the hook. The column's render calls both.
        val moreBuilders = MORE_PARTS.map { part -> sites.ufiParts.getValue(part) }
        val (moreButton, pagedMoreButton) = moreBuilders
        assertEquals("$label: the More builders' class", listOf(ufiType, ufiType), moreBuilders.map { it.definingClass })
        assertTrue("$label: the More button's builder is static", AccessFlags.STATIC.isSet(moreButton.accessFlags))
        assertFalse("$label: the paged card's More builder is static", AccessFlags.STATIC.isSet(pagedMoreButton.accessFlags))
        assertTrue("$label: the More button's builder loads $MORE_BUTTON_NAME", FixtureDex.loads(moreButton, MORE_BUTTON_NAME, byType))
        assertTrue("$label: the paged card's More builder loads $PAGED_MORE", FixtureDex.loads(pagedMoreButton, PAGED_MORE, byType))
        assertEquals("$label: the More builders answer one thing", moreButton.returnType, pagedMoreButton.returnType)
        fun calls(caller: Method, callee: Method) = caller.instructions().any { instruction ->
            ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.let {
                signature(callee) == "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}"
            } == true
        }
        assertTrue("$label: the paged card's More builder calls the More button's", calls(pagedMoreButton, moreButton))
        val column = classes.single { it.type == ufiType }.methods.filter { calls(it, moreButton) && calls(it, pagedMoreButton) }
        assertEquals("$label: the renders calling both More builders", 1, column.size)
        MORE_PARTS.zip(moreBuilders).forEach { (part, before) ->
            val moreAfter = after(before)
            assertEquals("$label: ${part.marker} size", before.instructions().size + 5, moreAfter.instructions().size)
            assertGuardFirst("$label: ${part.marker}", part, moreAfter)
        }
        val moreAskers = classes.flatMap { context.mutableClassDefBy(it.type).methods.toList() }
            .filter { method -> method.instructions().any { (it as? ReferenceInstruction)?.reference?.toString() == HIDE_MORE_BUTTON } }
        assertEquals("$label: who asks $HIDE_MORE_BUTTON", moreBuilders.map { signature(it) }.toSet(), moreAskers.map { signature(it) }.toSet())
        // The share count (#719): the UFI's render builds it with the UFI's text builder and hands it to
        // the hook right before the add, where the branches that went to the add now land.
        val shareBefore = sites.shareCount.render
        assertTrue("$label: the share count's render loads the UFI's id", shareBefore.instructions().any { it.loadsLiteral(UFI_ID) })
        assertEquals("$label: the share count's render", ufiType, shareBefore.definingClass)
        val shareAfter = after(shareBefore)
        val hook = shareAfter.instructions().indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == SHARE_COUNT }
        assertTrue("$label: the share count's hook is after its build", hook >= 2)
        val stock = shareBefore.instructions()
        val built = (stock[hook - 2] as ReferenceInstruction).reference as MethodReference
        assertEquals("$label: the share count's builder", ufiType to commentCount.returnType, built.definingClass to built.returnType)
        val count = (stock[hook - 1] as OneRegisterInstruction).registerA
        val type = ((stock[hook] as ReferenceInstruction).reference as MethodReference).parameterTypes.single().toString()
        assertShareCountHooked(label, shareAfter, count, type, reached = hook in shareBefore.jumpTargets())
        assertEquals("$label: the render grows by the hook", stock.count { it.opcode != Opcode.NOP } + 3,
            shareAfter.instructions().count { it.opcode != Opcode.NOP })
        // The reel CTA's product button: the CTA's render builds it itself, and the guard goes in right
        // where the render found a product and a label, growing it by the guard alone.
        val productBefore = sites.productCta
        assertTrue("$label: the CTA's render loads $PAUSE_CTA", FixtureDex.loads(productBefore, PAUSE_CTA, byType) ||
            classes.single { it.type == productBefore.definingClass }.methods.any { FixtureDex.loads(it, PAUSE_CTA, byType) })
        val productAfter = after(productBefore)
        assertEquals("$label: ${PRODUCT_CTA.marker} size", productBefore.instructions().size + 5, productAfter.instructions().size)
        assertGuardFirst("$label: ${PRODUCT_CTA.marker}", PRODUCT_CTA, productAfter, sites.productCtaAt)
        assertTrue("$label: the guard comes after the render's checks", sites.productCtaAt >= 7)
        val asked = productBefore.instructions().subList(sites.productCtaAt - 7, sites.productCtaAt)
        assertEquals("$label: the product the render asks for", productDetails,
            ((asked.first() as ReferenceInstruction).reference as MethodReference).returnType)
        assertEquals("$label: the label's check", Opcode.IF_LEZ, asked.last().opcode)
        // A paused reel's big pause icon and sound button (#686): one instance builder each in one
        // component, guarded first, growing by the guard alone, and asked by nothing else.
        val pauseBuilders = PAUSE_PARTS.map { part -> sites.pauses.getValue(part) }
        assertEquals("$label: the paused reel builders' component", 1, pauseBuilders.map { it.definingClass }.toSet().size)
        PAUSE_PARTS.zip(pauseBuilders).forEach { (part, before) ->
            assertFalse("$label: ${part.marker} is static", AccessFlags.STATIC.isSet(before.accessFlags))
            val pauseAfter = after(before)
            assertEquals("$label: ${part.marker} size", before.instructions().size + 5, pauseAfter.instructions().size)
            assertGuardFirst("$label: ${part.marker}", part, pauseAfter)
            val askers = classes.flatMap { context.mutableClassDefBy(it.type).methods.toList() }
                .filter { method -> method.instructions().any { (it as? ReferenceInstruction)?.reference?.toString() == part.hook } }
            assertEquals("$label: who asks ${part.hook}", listOf("${before.definingClass}->${before.name}"),
                askers.map { "${it.definingClass}->${it.name}" })
        }
        // The in-viewer comment bar's render is guarded by the switch for all reels, nothing else.
        val inViewer = after(sites.renders.getValue(COMMENT_BAR_PARTS.single()))
        assertEquals("$label: the in-viewer bar's hook", HIDE_EVERY_COMMENT_BAR, (inViewer.instructions()[0] as ReferenceInstruction).reference.toString())
        assertEquals("$label: the in-viewer bar asks once", 1, inViewer.instructions().count {
            (it as? ReferenceInstruction)?.reference?.toString()?.startsWith(HIDE_EVERY_COMMENT_BAR.substringBefore("->")) == true
        })
        val bubbles = sites.bubbles
        // The use case names itself nowhere and keeps the session alone.
        val useCase = classes.single { it.type == bubbles.definingClass }
        assertEquals("$label: the bubbles use case's toString", null, useCase.methods.singleOrNull { it.name == "toString" })
        assertEquals("$label: what the bubbles use case keeps", listOf(BUBBLES_SESSION),
            useCase.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.type })
        val none = bubbles.instructions().zipWithNext().first { (read, answer) ->
            read.opcode == Opcode.SGET_OBJECT && answer.opcode == Opcode.RETURN_OBJECT
        }.first
        assertEquals("$label: bubbles size", bubbles.instructions().size + 5, after(bubbles).instructions().size)
        assertBubblesGuarded("$label: bubbles", after(bubbles), (none as ReferenceInstruction).reference.toString())
        // The social context line: the hook goes in right after the method holding the marker reads
        // the line's type, an enum naming Followed by and Liked by.
        val check = sites.line.method
        assertEquals("$label: the social context's method", signature(lineHolder), signature(check))
        val read = sites.line.at - 1
        val typeRead = check.instructions()[read]
        val typeField = (typeRead as ReferenceInstruction).reference as FieldReference
        val named = byType.getValue(typeField.type).methods.single { it.name == "<clinit>" }.instructions()
            .mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }
        assertTrue("$label: the line's type ${typeField.type} names $SOCIAL_CONTEXT_TYPES", named.containsAll(SOCIAL_CONTEXT_TYPES))
        assertEquals("$label: line check size", check.instructions().size + 5, after(check).instructions().size)
        // 460 hands the check the line and skips it on yes, so leaving it out is a 1 there (#1013).
        assertLineGuarded("$label: line check", after(check), read, (typeRead as TwoRegisterInstruction).registerA, 1)
        // The comment bar: guarded where it's shown and right after onViewCreated keeps it.
        val show = sites.bar.show
        val hide = sites.bar.hide
        val created = sites.bar.created
        val source = classes.single { it.type == show.definingClass }.fields.single { it.type == CLIPS_VIEWER_SOURCE }
        val bar = hide.instructions().mapNotNull { ((it as? ReferenceInstruction)?.reference as? FieldReference) }
            .single { it.type == VIEW }
        assertEquals("$label: show size", show.instructions().size + 6, after(show).instructions().size)
        assertEquals("$label: onViewCreated size", created.instructions().size + 5, after(created).instructions().size)
        assertCommentBarGuarded("$label: comment bar", after(show), after(created),
            "${source.definingClass}->${source.name}:${source.type}", "${hide.definingClass}->${hide.name}()V",
            "${bar.definingClass}->${bar.name}:${bar.type}", null)
        // Where the hide returns, the bar and the source go to the space hook (#523).
        val returns = hide.instructions().count { it.opcode == Opcode.RETURN_VOID }
        assertEquals("$label: hide size", hide.instructions().size + 3 * returns, after(hide).instructions().size)
        assertSpaceKept("$label: hide", after(hide), "${bar.definingClass}->${bar.name}:${bar.type}",
            "${source.definingClass}->${source.name}:${source.type}", returns)
        // And in unVanish, right after the marker's trace, on the register the hide is called on.
        val unVanish = sites.bar.unVanish.method
        assertHolder(COMMENT_BAR_UNVANISH, unVanish)
        val unVanishCode = unVanish.instructions()
        val traced = unVanishCode.indexOfFirst {
            ((it as? ReferenceInstruction)?.reference as? StringReference)?.string?.endsWith(COMMENT_BAR_UNVANISH) == true
        } + 2
        val hideCall = unVanishCode.single {
            it.opcode == Opcode.INVOKE_VIRTUAL && (it as ReferenceInstruction).reference.toString() == "${hide.definingClass}->${hide.name}()V"
        } as FiveRegisterInstruction
        assertEquals("$label: unVanish size", unVanishCode.size + 4, after(unVanish).instructions().size)
        assertUnVanishGuarded("$label: unVanish", after(unVanish), traced, hideCall.registerC,
            "${source.definingClass}->${source.name}:${source.type}", "${hide.definingClass}->${hide.name}()V", null)
        // The reply bar of a reel from a chat (#177): the controller its onViewCreated names keeps the
        // viewer's source in one field, its show reads one flag of it, and that flag gets the hook's
        // answer where the show and onViewCreated read it. Nothing else in the build asks the hook.
        // On 460 the show and the hide, shared with the Spotlight reply bar, keep only its markers, in
        // the class the controller extends.
        val replyShow = sites.replyBar.show
        val replyCreated = sites.replyBar.created
        val replyHide = holders(SPOTLIGHT_REPLY_BAR_HIDE).single()
        assertHolder(SPOTLIGHT_REPLY_BAR_SHOW, replyShow)
        val parents = generateSequence(byType[replyCreated.definingClass]?.superclass) { byType[it]?.superclass }.toList()
        assertTrue("$label: the show is in a class the controller extends", replyShow.definingClass in parents)
        assertTrue("$label: the hide is in a class the controller extends", replyHide.definingClass in parents)
        val controller = classes.single { it.type == replyCreated.definingClass }
        val replySource = controller.fields.single { it.type == CLIPS_VIEWER_SOURCE }
        val hidden = replyShow.instructions().filter { it.opcode == Opcode.IGET_BOOLEAN }
            .map { (it as ReferenceInstruction).reference as FieldReference }.single { it.definingClass == controller.type }
        // A read putting the flag over the controller keeps the controller in a free local first.
        fun kept(read: FlagRead) = if (read.kept == null) 4 else 5
        assertEquals("$label: the reply bar's show size", replyShow.instructions().size + kept(sites.replyBar.shown), after(replyShow).instructions().size)
        assertEquals("$label: the reply bar's onViewCreated size", replyCreated.instructions().size + kept(sites.replyBar.made), after(replyCreated).instructions().size)
        assertReplyBarGuarded("$label: reply bar", after(replyShow), after(replyCreated), hidden.toString(),
            "${replySource.definingClass}->${replySource.name}:${replySource.type}", replyHide.name)
        // The viewer's config (#804), in the viewer's state the controller's constructor stores, the one
        // field of the controller whose class holds a ClipsViewerConfig (0UL9.A18, an 0CbZ, on 386614099).
        val path = sites.replyBar.config
        assertTrue("$label: the reply bar finds the viewer's config", path != null)
        val holder = controller.fields.single { "${it.definingClass}->${it.name}:${it.type}" == path!!.holder }
        val stored = controller.methods.filter { it.name == "<init>" }.flatMap { it.instructions() }.any {
            it.opcode == Opcode.IPUT_OBJECT && (it as ReferenceInstruction).reference.toString() == path!!.holder
        }
        assertTrue("$label: the controller's constructor stores ${path!!.holder}", stored)
        val config = classes.single { it.type == holder.type }.fields.single { "${it.definingClass}->${it.name}:${it.type}" == path.config }
        assertEquals("$label: the state's config", VIEWER_CONFIG, config.type)
        assertReplyBarBridge("$label: reply bar", context, controller.type, path)
        val askers = classes.flatMap { classDef -> context.mutableClassDefBy(classDef.type).methods.map { classDef.type to it } }
            .filter { (_, method) -> method.instructions().any { (it as? ReferenceInstruction)?.reference?.toString() == HIDE_DIRECT_REPLY_BAR } }
        assertEquals("$label: who asks $HIDE_DIRECT_REPLY_BAR",
            setOf("${replyShow.definingClass}->${replyShow.name}", "${replyCreated.definingClass}->${replyCreated.name}"),
            askers.map { (type, method) -> "$type->${method.name}" }.toSet())
        aChatHandsItsReelsTheDirectSource(bundle, label)
    }

    /**
     * A reel opened from a chat is told by its source: the viewer's source enum names DIRECT in the
     * build, and a method of the build makes the reply bar's data with that constant.
     */
    private fun aChatHandsItsReelsTheDirectSource(bundle: File, label: String) {
        val source = FixtureDex.classes(bundle, setOf(CLIPS_VIEWER_SOURCE)).getValue(CLIPS_VIEWER_SOURCE)
        val initializer = source.methods.single { it.name == "<clinit>" }.instructions()
        val named = initializer.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == CHAT_SOURCE }
        assertTrue("$label: the viewer's source names $CHAT_SOURCE", named >= 0)
        val constant = initializer.drop(named).first {
            it.opcode == Opcode.SPUT_OBJECT && ((it as ReferenceInstruction).reference as FieldReference).type == CLIPS_VIEWER_SOURCE
        }.let { (it as ReferenceInstruction).reference.toString() }
        val builders = FixtureDex.methodsWhere(bundle, { dex -> dex.stringSection.any { it == REPLY_BAR_DATA } }) { method ->
            val code = method.implementation?.instructions
            code != null &&
                code.any { it.opcode == Opcode.NEW_INSTANCE && (it as ReferenceInstruction).reference.toString() == REPLY_BAR_DATA } &&
                code.any { it.opcode == Opcode.SGET_OBJECT && (it as ReferenceInstruction).reference.toString() == constant }
        }
        assertTrue("$label: nothing makes the reply bar's data with $constant", builders.isNotEmpty())
    }

    /**
     * Right after each read of the hidden flag, a flag that's clear becomes the hook's answer for
     * the source read off the same controller and the controller itself, and a flag that's set skips
     * the hook. The show goes on to its own next instruction, and onViewCreated to its own check and
     * Instagram's [hide].
     */
    private fun assertReplyBarGuarded(what: String, show: Method, created: Method, flag: String, source: String, hide: String) {
        fun Method.flagRead() = instructions().indexOfFirst {
            it.opcode == Opcode.IGET_BOOLEAN && (it as ReferenceInstruction).reference.toString() == flag
        }
        for ((where, method) in listOf("show" to show, "onViewCreated" to created)) {
            val code = method.instructions()
            val read = method.flagRead()
            assertTrue("$what: the $where reads the flag", read >= 0)
            val registers = code[read] as TwoRegisterInstruction
            val guard = code.subList(read + 1, read + 5)
            assertEquals(
                "$what: the $where's guard",
                listOf(Opcode.IF_NEZ, Opcode.IGET_OBJECT, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT),
                guard.map { it.opcode },
            )
            assertEquals("$what: the $where checks the flag", registers.registerA, (guard[0] as OneRegisterInstruction).registerA)
            // Read over the controller, the flag's read is right after a copy of the controller into a
            // local of its own, which the guard reads the source off.
            val controller = if (registers.registerA != registers.registerB) registers.registerB else {
                val copy = code[read - 1]
                assertEquals("$what: the $where keeps the controller", Opcode.MOVE_OBJECT_FROM16, copy.opcode)
                assertEquals("$what: the $where copies the controller", registers.registerB, (copy as TwoRegisterInstruction).registerB)
                assertNotEquals("$what: the $where keeps it apart from the flag", registers.registerA, copy.registerA)
                copy.registerA
            }
            assertEquals("$what: the $where reads the source off the controller", controller, (guard[1] as TwoRegisterInstruction).registerB)
            assertEquals("$what: the $where reads the source over the flag", registers.registerA, (guard[1] as TwoRegisterInstruction).registerA)
            assertEquals("$what: the $where's source", source, (guard[1] as ReferenceInstruction).reference.toString())
            assertEquals("$what: the $where's hook", HIDE_DIRECT_REPLY_BAR, (guard[2] as ReferenceInstruction).reference.toString())
            val asked = guard[2] as FiveRegisterInstruction
            assertEquals("$what: the $where hands the source and the controller over", listOf(registers.registerA, controller),
                listOf(asked.registerC, asked.registerD).take(asked.registerCount))
            assertEquals("$what: the $where's answer is the flag", registers.registerA, (guard[3] as OneRegisterInstruction).registerA)
            assertEquals("$what: a set flag skips the hook in the $where", guard.sumOf { it.codeUnits }, (guard[0] as OffsetInstruction).codeOffset)
            assertEquals("$what: the $where asks once", 1, code.count { (it as? ReferenceInstruction)?.reference?.toString() == HIDE_DIRECT_REPLY_BAR })
            assertEquals("$what: the $where reads the flag once", 1, code.count {
                it.opcode == Opcode.IGET_BOOLEAN && (it as ReferenceInstruction).reference.toString() == flag
            })
        }
        val made = created.instructions()
        val read = created.flagRead()
        val registers = made[read] as TwoRegisterInstruction
        val check = made[read + 5]
        assertEquals("$what: onViewCreated's own check follows the guard", Opcode.IF_EQZ, check.opcode)
        assertEquals("$what: the check reads the answer", registers.registerA, (check as OneRegisterInstruction).registerA)
        val call = made[read + 6]
        assertEquals("$what: Instagram's hide follows the check", Opcode.INVOKE_VIRTUAL, call.opcode)
        assertEquals("$what: Instagram's hide", hide, ((call as ReferenceInstruction).reference as MethodReference).name)
        assertEquals("$what: the hide on the controller", registers.registerB, (call as FiveRegisterInstruction).registerC)
    }

    /**
     * The extension's reply bar config bridge: along [config], the controller of type [controller]'s
     * state and that state's config, a missing state answering null, or, without [config], the stub
     * as the extension has it.
     */
    private fun assertReplyBarBridge(what: String, context: BytecodePatchContext, controller: String, config: ViewerConfigPath?) {
        fun Method.isBridge() = name == REPLY_BAR_CONFIG && parameterTypes.map(Any::toString) == listOf("Ljava/lang/Object;") &&
            returnType == "Ljava/lang/Object;" && AccessFlags.STATIC.isSet(accessFlags)
        val bridge = context.mutableClassDefBy(DECLUTTER).methods.single { it.isBridge() }.instructions()
        val stub = ExtensionDex.classDef(DECLUTTER).methods.single { it.isBridge() }.instructions()
        if (config == null) {
            assertEquals("$what: the stub stays", stub.map { it.opcode }, bridge.map { it.opcode })
            return
        }
        assertEquals(
            "$what: the bridge",
            listOf(
                Opcode.CHECK_CAST, Opcode.IGET_OBJECT, Opcode.IF_NEZ, Opcode.CONST_4, Opcode.RETURN_OBJECT, Opcode.IGET_OBJECT,
                Opcode.RETURN_OBJECT,
            ),
            bridge.map { it.opcode },
        )
        assertEquals(
            "$what: what the bridge reads",
            listOf(controller, config.holder, null, null, null, config.config, null),
            bridge.map { (it as? ReferenceInstruction)?.reference?.toString() },
        )
        val address = IntArray(bridge.size + 1)
        bridge.forEachIndexed { index, instruction -> address[index + 1] = address[index] + instruction.codeUnits }
        assertEquals("$what: a state goes on to its config", 5, address.indexOf(address[2] + (bridge[2] as OffsetInstruction).codeOffset))
    }

    /** The no-bubbles state answered first, when the hook says to hide, before the use case's own code. */
    private fun assertBubblesGuarded(what: String, method: Method, none: String) {
        val code = method.instructions()
        assertEquals(
            "$what: the guard's opcodes",
            listOf(Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.SGET_OBJECT, Opcode.RETURN_OBJECT),
            code.take(5).map { it.opcode },
        )
        assertEquals("$what: the hook called", HIDE_SOCIAL_FOOTER, (code[0] as ReferenceInstruction).reference.toString())
        assertEquals("$what: the state answered", none, (code[3] as ReferenceInstruction).reference.toString())
        val jump = code[2] as OffsetInstruction
        assertEquals("$what: the branch lands on the method's own code", code.subList(2, 5).sumOf { it.codeUnits }, jump.codeOffset)
    }

    /**
     * Right after the method reads the line's type into v[type] at instruction [read], the type is
     * handed to the hook and [leaveOut], the method's answer for leaving the line out, answered when
     * the hook says so. The branch lands on the method's own next instruction.
     */
    private fun assertLineGuarded(what: String, method: Method, read: Int, type: Int, leaveOut: Int) {
        val code = method.instructions()
        assertEquals("$what: the type read", Opcode.IGET_OBJECT, code[read].opcode)
        assertEquals("$what: the type's register", type, (code[read] as TwoRegisterInstruction).registerA)
        assertEquals(
            "$what: the guard's opcodes",
            listOf(Opcode.INVOKE_STATIC_RANGE, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.CONST_4, Opcode.RETURN),
            code.subList(read + 1, read + 6).map { it.opcode },
        )
        val call = code[read + 1] as RegisterRangeInstruction
        assertEquals("$what: the type handed over", type to 1, call.startRegister to call.registerCount)
        assertEquals("$what: the hook called", HIDE_SOCIAL_CONTEXT, (call as ReferenceInstruction).reference.toString())
        val answer = (code[read + 2] as OneRegisterInstruction).registerA
        assertTrue("$what: the answer goes over the type", answer != type)
        assertEquals("$what: the answer checked", answer, (code[read + 3] as OneRegisterInstruction).registerA)
        assertEquals("$what: leave it out answered", answer to leaveOut, (code[read + 4] as OneRegisterInstruction).registerA to (code[read + 4] as NarrowLiteralInstruction).narrowLiteral)
        assertEquals("$what: the answer returned", answer, (code[read + 5] as OneRegisterInstruction).registerA)
        val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        assertEquals("$what: the branch lands on the method's own next instruction", addresses[read + 6],
            addresses[read + 3] + (code[read + 3] as OffsetInstruction).codeOffset)
    }

    /**
     * The show asks the hook with the controller's source first and hides with Instagram's own hide
     * when it says so; onViewCreated does the same right after it keeps the bar, and goes on to its
     * own next instruction either way. [free] is the local the stand-in's guard borrows, when known.
     */
    private fun assertCommentBarGuarded(what: String, show: Method, created: Method, source: String, hide: String, bar: String, free: Int?) {
        val code = show.instructions()
        assertEquals(
            "$what: the show's guard",
            listOf(Opcode.IGET_OBJECT, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.INVOKE_VIRTUAL, Opcode.RETURN_VOID),
            code.take(6).map { it.opcode },
        )
        val self = show.implementation!!.registerCount - 1
        assertEquals("$what: the source read off the controller", self, (code[0] as TwoRegisterInstruction).registerB)
        assertEquals("$what: the source", source, (code[0] as ReferenceInstruction).reference.toString())
        assertEquals("$what: the hook", HIDE_COMMENT_BAR, (code[1] as ReferenceInstruction).reference.toString())
        assertEquals("$what: Instagram's hide", hide, (code[4] as ReferenceInstruction).reference.toString())
        assertEquals("$what: the show's own code", code.subList(3, 6).sumOf { it.codeUnits }, (code[3] as OffsetInstruction).codeOffset)

        val made = created.instructions()
        val stored = made.indexOfFirst { it.opcode == Opcode.IPUT_OBJECT && (it as ReferenceInstruction).reference.toString() == bar }
        val guard = made.subList(stored + 1, stored + 6)
        assertEquals(
            "$what: onViewCreated's guard",
            listOf(Opcode.IGET_OBJECT, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.INVOKE_VIRTUAL),
            guard.map { it.opcode },
        )
        val thisRegister = created.implementation!!.registerCount - 1 - created.parameterTypes.size
        assertEquals("$what: the bar stored on the controller", thisRegister, (made[stored] as TwoRegisterInstruction).registerB)
        assertEquals("$what: the source read off the controller", thisRegister, (guard[0] as TwoRegisterInstruction).registerB)
        assertEquals("$what: the source", source, (guard[0] as ReferenceInstruction).reference.toString())
        free?.let { assertEquals("$what: the borrowed local", it, (guard[0] as TwoRegisterInstruction).registerA) }
        assertEquals("$what: the hook", HIDE_COMMENT_BAR, (guard[1] as ReferenceInstruction).reference.toString())
        assertEquals("$what: Instagram's hide", hide, (guard[4] as ReferenceInstruction).reference.toString())
        assertEquals("$what: past the hide", guard.subList(3, 5).sumOf { it.codeUnits }, (guard[3] as OffsetInstruction).codeOffset)
    }

    /**
     * Each of the hide's [returns] returns is right after the bar and the source, both read off the
     * controller, go to the space hook, and every branch of the hide that went to a return lands on
     * that hook instead, so no way out of the hide skips it.
     */
    private fun assertSpaceKept(what: String, hide: Method, bar: String, source: String, returns: Int) {
        val code = hide.instructions()
        val self = hide.implementation!!.registerCount - 1
        val ends = code.indices.filter { code[it].opcode == Opcode.RETURN_VOID }
        assertEquals("$what: its returns", returns, ends.size)
        for (end in ends) {
            val hook = code.subList(end - 3, end)
            assertEquals("$what: the hook before v$end", listOf(Opcode.IGET_OBJECT, Opcode.IGET_OBJECT, Opcode.INVOKE_STATIC), hook.map { it.opcode })
            assertEquals("$what: the bar", bar, (hook[0] as ReferenceInstruction).reference.toString())
            assertEquals("$what: the source", source, (hook[1] as ReferenceInstruction).reference.toString())
            assertEquals("$what: both off the controller", listOf(self, self), hook.take(2).map { (it as TwoRegisterInstruction).registerB })
            val call = hook[2] as FiveRegisterInstruction
            assertEquals("$what: the hook", KEEP_COMMENT_BAR_SPACE, (call as ReferenceInstruction).reference.toString())
            assertEquals("$what: handed the bar and the source", hook.take(2).map { (it as TwoRegisterInstruction).registerA },
                listOf(call.registerC, call.registerD))
        }
        val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        code.indices.filter { code[it] is OffsetInstruction }.forEach { at ->
            val landed = addresses.indexOf(addresses[at] + (code[at] as OffsetInstruction).codeOffset)
            assertFalse("$what: the branch at $at skips the hook", landed in ends)
        }
    }

    /**
     * unVanish asks the hook with the source read off the controller in [controller] at [at], right
     * after its trace, and goes to its own call of Instagram's hide when it says so, or on to its
     * own next instruction.
     */
    private fun assertUnVanishGuarded(what: String, method: Method, at: Int, controller: Int, source: String, hide: String, free: Int?) {
        val code = method.instructions()
        val guard = code.subList(at, at + 4)
        assertEquals(
            "$what: the guard",
            listOf(Opcode.IGET_OBJECT, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_NEZ),
            guard.map { it.opcode },
        )
        assertEquals("$what: the trace just ahead", Opcode.INVOKE_STATIC, code[at - 1].opcode)
        assertEquals("$what: the source read off the controller", controller, (guard[0] as TwoRegisterInstruction).registerB)
        assertEquals("$what: the source", source, (guard[0] as ReferenceInstruction).reference.toString())
        free?.let { assertEquals("$what: the borrowed local", it, (guard[0] as TwoRegisterInstruction).registerA) }
        assertEquals("$what: the hook", HIDE_COMMENT_BAR, (guard[1] as ReferenceInstruction).reference.toString())
        val asked = (guard[0] as TwoRegisterInstruction).registerA
        assertEquals("$what: the answer read", asked, (guard[2] as OneRegisterInstruction).registerA)
        assertEquals("$what: the answer checked", asked, (guard[3] as OneRegisterInstruction).registerA)
        val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        val landed = addresses.indexOf(addresses[at + 3] + (guard[3] as OffsetInstruction).codeOffset)
        assertEquals("$what: the branch lands on Instagram's hide", hide, (code[landed] as ReferenceInstruction).reference.toString())
        assertEquals("$what: the hide on the controller", controller, (code[landed] as FiveRegisterInstruction).registerC)
        assertEquals("$what: one hide", 1, code.count { (it as? ReferenceInstruction)?.reference?.toString() == hide })
    }

    private fun assertGuardFirst(what: String, part: ReelPart, method: Method, at: Int = 0) {
        val code = method.instructions().drop(at)
        val answer = if (part.check) Opcode.RETURN else Opcode.RETURN_OBJECT
        assertEquals(
            "$what: the guard's opcodes",
            listOf(Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.CONST_4, answer),
            code.take(5).map { it.opcode },
        )
        assertEquals("$what: the hook called", part.hook, (code[0] as ReferenceInstruction).reference.toString())
        val jump = code[2] as OffsetInstruction
        assertEquals("$what: the branch lands on the method's own code", code.subList(2, 5).sumOf { it.codeUnits }, jump.codeOffset)
    }

    /**
     * The share count's hook (#719): the one call of it in [method], right before the add, handed the
     * count in v[count], keeping it there and casting it back to the add's [type]. No branch skips the
     * hook onto the add, and when [reached] the branches that went to the add land on the hook.
     */
    private fun assertShareCountHooked(what: String, method: Method, count: Int, type: String, reached: Boolean) {
        val code = method.instructions()
        val calls = code.indices.filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == SHARE_COUNT }
        assertEquals("$what: the share count's hooks", 1, calls.size)
        val at = calls.single()
        assertEquals("$what: the hook's opcodes", listOf(Opcode.INVOKE_STATIC_RANGE, Opcode.MOVE_RESULT_OBJECT, Opcode.CHECK_CAST),
            code.subList(at, at + 3).map { it.opcode })
        val call = code[at] as RegisterRangeInstruction
        assertEquals("$what: the hook is handed the count", count to 1, call.startRegister to call.registerCount)
        assertEquals("$what: the answer is kept", count, (code[at + 1] as OneRegisterInstruction).registerA)
        assertEquals("$what: the answer is cast", count, (code[at + 2] as OneRegisterInstruction).registerA)
        assertEquals("$what: the cast", type, ((code[at + 2] as ReferenceInstruction).reference as TypeReference).type)
        val add = code[at + 3]
        assertEquals("$what: the add's parameter", listOf(type),
            ((add as ReferenceInstruction).reference as MethodReference).parameterTypes.map { it.toString() })
        val added = when (add) {
            is FiveRegisterInstruction -> add.registerD
            is RegisterRangeInstruction -> add.startRegister + 1
            else -> -1
        }
        assertEquals("$what: the add is handed the answer", count, added)
        val targets = method.jumpTargets()
        assertFalse("$what: a branch skips the hook onto the add", at + 3 in targets)
        if (reached) assertTrue("$what: the branches to the add land on the hook", at in targets)
    }

    private fun owner(marker: String) = "Lfixture/${marker.substringBefore('_')};"

    /**
     * Stand-ins shaped like Instagram 460's: a render per part, the one method of its class, loading
     * the marker 460 still holds for it or what its anchor looks for, the components and builders
     * the anchors read, the bubbles check, a static method taking three objects that the info
     * overlay's render calls, the bubbles use case answering its no-bubbles state or another, and the
     * social context check asking its line's type for its ordinal.
     */
    private fun classes(
        leaveOut: String? = null,
        staticRender: String? = null,
        checkReturns: String = "Z",
        noneOfItsOwn: Boolean = true,
        typeNames: List<String> = listOf("FOLLOWED_BY", "LIKED_BY", "FOLLOWER_COUNT"),
        handsLine: Boolean = true,
        saveShape: String = "ok",
        barSource: Boolean = true,
        barStores: Int = 1,
        barThisReused: Boolean = false,
        barHide: String = "ok",
        unVanish: String = "ok",
        replyBar: String = "ok",
        productCtaShape: String = "ok",
        ufiShape: String = "ok",
        pauseShape: String = "ok",
        bubblesShape: String = "unnamed",
    ): List<ClassDef> {
        val renders = REEL_PARTS.filter { !it.check && it.marker != leaveOut }.map { part ->
            val fields = if (part.marker == "ShoppingCtaComponent_render") SHOPPING_FIELDS else 0
            render(owner(part.marker), loads(part.marker), static = part.marker == staticRender, fields = fields)
        }
        val saves = SAVE_PARTS.filter { it.marker != leaveOut && (saveShape != "both" || it === SAVE_PARTS[0]) }
            .map { save(it, saveShape) }
        val ufi = listOf(classOf(UFI, "Lfixture/KComponent;", *(saves + ufiBuilders(ufiShape, leaveOut)).toTypedArray()))
        val checks = REEL_PARTS.filter { it.check && it.marker != leaveOut }.map { check(owner(it.marker), checkReturns) }
        val none = if (noneOfItsOwn) "$NO_BUBBLES->A00:$NO_BUBBLES" else "$BUBBLES->none:$NO_BUBBLES"
        val bubbles = unnamedBubbles(bubblesShape, none)
        // Shaped like 460's (LX/01D3;->A08 on 386614099), handed the line and answering whether to leave it out.
        val handed = method(
            VIEW_UTIL, "A06", listOf(LINE, "Ljava/lang/String;"), "Z", 6,
            """
                const-string v0, "android_purge_26_q3_$SOCIAL_CONTEXT_CHECK"
                iget-object v2, p1, $LINE->type:$LINE_TYPE
                sget-object v0, $LINE_TYPE->A00:$LINE_TYPE
                if-ne v2, v0, :skip
                invoke-virtual { v2 }, Ljava/lang/Enum;->ordinal()I
                move-result v0
                if-eqz v0, :keep
                :skip
                const/4 v0, 0x1
                return v0
                :keep
                const/4 v0, 0x0
                return v0
            """,
            static = false,
        )
        // Without [handsLine] the check makes the line itself, which no 460 build does.
        val lineCheck = if (handsLine) classOf(VIEW_UTIL, "Ljava/lang/Object;", handed) else classOf(
            VIEW_UTIL, "Ljava/lang/Object;",
            method(
                VIEW_UTIL, "A06", listOf("Lfixture/Item;", "Ljava/lang/String;"), "Z", 6,
                """
                    const-string v0, "android_purge_26_q3_$SOCIAL_CONTEXT_CHECK"
                    invoke-virtual { p0, p1 }, $VIEW_UTIL->A05(Lfixture/Item;)$LINE
                    move-result-object v1
                    iget-object v2, v1, $LINE->type:$LINE_TYPE
                    sget-object v0, $LINE_TYPE->A00:$LINE_TYPE
                    if-ne v2, v0, :show
                    invoke-virtual { v2 }, Ljava/lang/Enum;->ordinal()I
                    move-result v0
                    if-eqz v0, :keep
                    :show
                    const/4 v0, 0x1
                    return v0
                    :keep
                    const/4 v0, 0x0
                    return v0
                """,
                static = false,
            ),
        )
        val names = typeNames.joinToString("\n") { "const-string v0, \"$it\"" }
        val lineType = classOf(
            LINE_TYPE, "Ljava/lang/Enum;",
            method(LINE_TYPE, "<clinit>", emptyList(), "V", 1, "$names\nreturn-void", constructor = true),
        )
        val line = ImmutableClassDef(
            LINE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null,
            listOf(ImmutableField(LINE, "type", LINE_TYPE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null)),
            null,
        )
        // The reel CTA shaped like 460's (0R45.A0p on 386614099): its render names its views with the
        // pause CTA's prefix, asks the reel for its product and label, and builds the product button
        // itself once neither is missing. [productCtaShape] breaks the label's check.
        val labelCheck = if (productCtaShape == "no label check") "if-eqz v1, :none" else "if-lez v1, :none"
        val productCta = classOf(
            owner(PRODUCT_CTA.marker), "Lfixture/KComponent;",
            method(
                owner(PRODUCT_CTA.marker), "A0p", listOf(scope), component, 6,
                """
                    const-string v3, "$PAUSE_CTA"
                    invoke-virtual { p1 }, $scope->label()Ljava/lang/String;
                    move-result-object v2
                    invoke-virtual { p1 }, $scope->product()$productDetails
                    move-result-object v0
                    if-eqz v0, :none
                    if-eqz v2, :none
                    invoke-virtual { v2 }, Ljava/lang/String;->length()I
                    move-result v1
                    $labelCheck
                    new-instance v1, Lfixture/ProductClick;
                    invoke-direct { v1, v2 }, Lfixture/ProductClick;-><init>(Ljava/lang/String;)V
                    invoke-static { v1 }, Lfixture/ProductButton;->A00(Ljava/lang/Object;)$component
                    move-result-object v1
                    return-object v1
                    :none
                    const/4 v1, 0x0
                    return-object v1
                """,
                static = false,
            ),
        )
        return renders + anchors(checkReturns) + ufi + checks + productCta + pauseComponent(pauseShape, leaveOut) + bubbles +
            lineCheck + lineType + line + commentBar(barSource, barStores, barThisReused, barHide) + unVanish(unVanish) + replyBar(replyBar) +
            ImmutableClassDef.of(ExtensionDex.classDef(DECLUTTER))
    }

    /** What the render of the part holding [marker] loads first: its marker, when 460 holds it, or what its anchor looks for. */
    private fun loads(marker: String): String {
        if (marker in CLEANUP_MARKERS) return marker(marker)
        RENDER_STRINGS[marker]?.let { string ->
            // 460's product tag loads the affiliate pill's icon too, and reads no affiliate info.
            val icon = if (marker == "ProductTagCTAComponent_render") "\nconst v1, 0x${AFFILIATE_ICON.toString(16)}" else ""
            return "const-string v0, \"$string\"$icon"
        }
        RENDER_LITERALS[marker]?.let { literal ->
            return if (literal > Int.MAX_VALUE) "const-wide v0, 0x${literal.toString(16)}L" else "const v0, 0x${literal.toString(16)}"
        }
        return when (marker) {
            "MetaAffiliateCTAComponent_render" ->
                "const v0, 0x${AFFILIATE_ICON.toString(16)}\niget-object v1, p1, $scope->affiliate:$AFFILIATE_INFO"
            "ShoppingCtaComponent_render" -> "const-string v0, \"$DWELL_CTA\""
            // Found through the author info, which builds it.
            "SubscriptionCtaButtonComponent_render" -> "const/4 v1, 0x0"
            else -> error("no stand-in for $marker")
        }
    }

    private fun marker(name: String) = "const-string v0, \"android_purge_26_q3_$name\""

    /**
     * The other classes the anchors read on 460: the buttons the clips UFI builds, each a component
     * whose render loads its name; the dwell CTA's other component, keeping more fields than the
     * shopping CTA's; the author info, building the Subscribe button in a method of its own; and the
     * info overlay, whose render calls the floating bubbles check.
     */
    private fun anchors(checkReturns: String): List<ClassDef> {
        val buttons = listOf(LIKE_BUTTON_COMPONENT to LIKE_BUTTON, SAVE_BUTTON_COMPONENT to SAVE_BUTTON, owner(COMMENT_BUTTON_RENDER) to COMMENT_BUTTON_NAME)
            .map { (type, name) -> render(type, "const-string v0, \"$name\"") }
        val dwell = render("Lfixture/DwellCtaComponent;", "const-string v0, \"$DWELL_CTA\"", fields = SHOPPING_FIELDS + 3)
        val subscribe = owner("SubscriptionCtaButtonComponent_render")
        val author = classOf(
            "Lfixture/ClipsAuthorInfoComponent;", "Lfixture/KComponent;",
            renderMethod("Lfixture/ClipsAuthorInfoComponent;", "const-string v0, \"$AUTHOR_INFO\""),
            method("Lfixture/ClipsAuthorInfoComponent;", "A01", listOf(builderScope), subscribe, 3, """
                new-instance v0, $subscribe
                return-object v0
            """, static = false),
        )
        val overlay = renderMethod("Lfixture/ClipsInfoOverlayComponent;", """
            const-string v0, "$INFO_OVERLAY"
            const/4 v0, 0x0
            invoke-static { v0, v0, v0 }, ${owner(INFO_CHECK)}->A01(Lfixture/A;Lfixture/B;Lfixture/C;)$checkReturns
        """.trimIndent())
        return buttons + dwell + author + classOf("Lfixture/ClipsInfoOverlayComponent;", "Lfixture/KComponent;", overlay)
    }

    /**
     * The floating bubbles use case shaped like 460's (0BWN on 386614099), with no toString and no
     * marker: a final class keeping the session alone, whose method takes the viewer's config, an
     * enum and a Function0, answers its no-bubbles state [none] when the reel isn't shown, and reads
     * the config's source after. [shape] breaks it or makes two.
     */
    private fun unnamedBubbles(shape: String, none: String): List<ClassDef> {
        val enum = if (shape == "unnamed without its enum") "Ljava/lang/Integer;" else LINE_TYPE
        val read = if (shape == "unnamed without the source") "" else "iget-object v0, p2, $VIEWER_CONFIG->source:$CLIPS_VIEWER_SOURCE"
        fun useCase(type: String): ClassDef {
            val fields = listOf("session" to BUBBLES_SESSION) + if (shape == "unnamed keeping more") listOf("flags" to "I") else emptyList()
            return ImmutableClassDef(
                type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null,
                fields.map { (name, kind) -> ImmutableField(type, name, kind, AccessFlags.PUBLIC.value, null, null, null) },
                listOf(
                    method(
                        type, "A00", listOf("Lfixture/Item;", VIEWER_CONFIG, "Lfixture/Item;", enum, "Lkotlin/jvm/functions/Function0;", "Z"),
                        BUBBLES_STATE, 8,
                        """
                            if-nez p6, :shown
                            sget-object v0, $none
                            return-object v0
                            :shown
                            $read
                            const/4 v0, 0x0
                            return-object v0
                        """,
                        static = false,
                    ),
                ),
            )
        }
        return listOf(useCase(BUBBLES)) + if (shape == "unnamed twice") listOf(useCase("Lfixture/OtherBubblesUseCase;")) else emptyList()
    }

    /**
     * The pause-and-mute component shaped like Instagram 460's (01R6 on 386614099, #686): the pause
     * icon's builder taking the builders' scope, the sound button's taking it and a flag, each an
     * instance method loading its view's name, and the render. [shape] breaks one of them.
     */
    private fun pauseComponent(shape: String, leaveOut: String?): List<ClassDef> {
        fun builder(type: String, name: String, parameters: List<String>, loads: String, static: Boolean = false) =
            method(type, name, parameters, ICON, 6, "const-string v0, \"$loads\"\nconst/4 v0, 0x0\nreturn-object v0", static = static)
        val icon = builder(
            PAUSE, "A01", listOf(if (shape == "scope") "Lfixture/OtherScope;" else builderScope), PAUSE_ICON, static = shape == "static icon",
        )
        val sound = builder(if (shape == "apart") "Lfixture/MuteButton;" else PAUSE, "A0A", listOf(builderScope, "Z"), PAUSE_SOUND)
        val render = renderMethod(PAUSE, "")
        val own = listOfNotNull(icon.takeIf { PAUSE_PARTS[0].marker != leaveOut }, sound.takeIf { shape != "apart" }, render)
        val apart = if (shape == "apart") listOf(classOf("Lfixture/MuteButton;", "Ljava/lang/Object;", sound)) else emptyList()
        return listOf(classOf(PAUSE, "Lfixture/KComponent;", *own.toTypedArray())) + apart
    }

    /**
     * A direct reply bar controller shaped like Instagram 460's (0UL9 under 0UM3 on 386614099): its
     * show and hide merged with the Spotlight reply bar's into the class it extends, which keeps the
     * Spotlight one's markers, the show reaching its code through an instance check and turning the
     * hidden flag, read over the controller it cast, into the bar's visibility, and its onViewCreated
     * naming the bar and calling the hide when the flag is already set, with the viewer's source in a
     * field of its own, an enum naming DIRECT, and its config in the viewer's state, as 0UL9.A18 holds
     * 0CbZ, whose A0e is the config. It also holds the audio player, whose config field is set later,
     * as 0UL9.A0r holds 0AWt, whose A0G isn't final. [shape] breaks one part of that.
     */
    private fun replyBar(shape: String): List<ClassDef> {
        val publicFinal = AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        val privateFinal = AccessFlags.PRIVATE.value or AccessFlags.FINAL.value
        val fields = listOfNotNull(
            ImmutableField(REPLY, "bar", VIEW, AccessFlags.PUBLIC.value, null, null, null),
            ImmutableField(REPLY, "hidden", "Z", AccessFlags.PUBLIC.value, null, null, null),
            ImmutableField(REPLY, "typing", "Z", AccessFlags.PUBLIC.value, null, null, null),
            if (shape == "no source") null else ImmutableField(REPLY, "source", CLIPS_VIEWER_SOURCE, publicFinal, null, null, null),
            if (shape == "no state") null else ImmutableField(REPLY, "state", REPLY_STATE, if (shape == "private state") privateFinal else publicFinal, null, null, null),
            if (shape == "two states") ImmutableField(REPLY, "other", REPLY_STATE, publicFinal, null, null, null) else null,
            ImmutableField(REPLY, "player", REPLY_PLAYER, publicFinal, null, null, null),
        )
        val configFlags = when (shape) {
            "private config" -> privateFinal
            "config set later" -> AccessFlags.PUBLIC.value
            else -> publicFinal
        }
        val state = ImmutableClassDef(
            REPLY_STATE, if (shape == "private state class") AccessFlags.FINAL.value else publicFinal, "Ljava/lang/Object;", null, null, null,
            listOf(ImmutableField(REPLY_STATE, "config", VIEWER_CONFIG, configFlags, null, null, null)),
            null,
        )
        val player = ImmutableClassDef(
            REPLY_PLAYER, publicFinal, "Ljava/lang/Object;", null, null, null,
            listOf(ImmutableField(REPLY_PLAYER, "config", VIEWER_CONFIG, AccessFlags.PUBLIC.value, null, null, null)),
            null,
        )
        val jump = if (shape == "jumped") "if-eqz v0, :visibility" else ""
        val landing = if (shape == "jumped") ":visibility" else ""
        // The flag goes over the controller, and the visibility in v1, which the controller is kept
        // in. "over the controller" keeps the bar in v1, so no local is free to.
        val (bar, visibility) = if (shape == "over the controller") 1 to 0 else 2 to 1
        val other = if (shape == "two flags") "iget-boolean v$visibility, v0, $REPLY->typing:Z" else ""
        val show = method(REPLY_BASE, "A1R", emptyList(), "V", bar + 2, """
            instance-of v0, p0, $REPLY
            if-eqz v0, :spotlight
            move-object v0, p0
            check-cast v0, $REPLY
            iget-object v$bar, v0, $REPLY->bar:$VIEW
            if-eqz v$bar, :done
            $other
            $jump
            iget-boolean v0, v0, $REPLY->hidden:Z
            $landing
            invoke-static { v0 }, Lfixture/Visibility;->A00(Z)I
            move-result v$visibility
            invoke-virtual { v$bar, v$visibility }, Landroid/view/View;->setVisibility(I)V
            :done
            return-void
            :spotlight
            ${marker(SPOTLIGHT_REPLY_BAR_SHOW)}
            invoke-static { v0 }, Lfixture/Trace;->A00(Ljava/lang/String;)V
            return-void
        """, static = false)
        val hide = method(REPLY_BASE, "A1Q", emptyList(), "V", 2, """
            instance-of v0, p0, $REPLY
            if-eqz v0, :spotlight
            invoke-virtual { p0 }, $REPLY_BASE->A1P()V
            return-void
            :spotlight
            ${marker(SPOTLIGHT_REPLY_BAR_HIDE)}
            invoke-static { v0 }, Lfixture/Trace;->A00(Ljava/lang/String;)V
            return-void
        """, static = false)
        val own = if (shape == "hide overridden") method(REPLY, "A1Q", emptyList(), "V", 1, "return-void", static = false) else null
        val again = if (shape == "read twice") "iget-boolean v0, p0, $REPLY->hidden:Z" else ""
        val hidden = when (shape) {
            "no hide" -> "const/4 v1, 0x0"
            "hide on another register" -> "invoke-virtual { v1 }, $REPLY_BASE->A1Q()V"
            else -> "invoke-virtual { p0 }, $REPLY_BASE->A1Q()V"
        }
        // It names the bar, and something jumps to the flag's read.
        val created = method(REPLY, "onViewCreated", listOf(VIEW, "Landroid/os/Bundle;"), "V", 8, """
            const-string v0, "$DIRECT_REPLY_BAR_NAME"
            iput-object p1, p0, $REPLY->bar:$VIEW
            iget-boolean v0, p0, $REPLY->typing:Z
            if-eqz v0, :flag
            const/4 v1, 0x0
            :flag
            iget-boolean v0, p0, $REPLY->hidden:Z
            $again
            if-eqz v0, :done
            $hidden
            :done
            return-void
        """, static = false)
        val controller = ImmutableClassDef(
            REPLY, if (shape == "private controller") AccessFlags.FINAL.value else publicFinal,
            if (shape == "show elsewhere") "Ljava/lang/Object;" else REPLY_BASE,
            null, null, null, fields, listOfNotNull(created, own),
        )
        val name = if (shape == "no chat source") "DIRECT_SEARCH" else CHAT_SOURCE
        val source = classOf(
            CLIPS_VIEWER_SOURCE, "Ljava/lang/Enum;",
            method(CLIPS_VIEWER_SOURCE, "<clinit>", emptyList(), "V", 1, "const-string v0, \"direct\"\nconst-string v0, \"$name\"\nreturn-void", constructor = true),
        )
        return listOf(classOf(REPLY_BASE, "Ljava/lang/Object;", show, hide), controller, source, state, player)
    }

    /**
     * unVanish shaped like Instagram 460's lambda (0MF0.A01 on 386614099): it reads the controller
     * into v2 over its own parameter, traces its marker, reads a field of the controller, asks the
     * check the show asks and, on its hidden branch, calls the controller's hide and goes to the
     * shared return. [shape] breaks one part of that.
     */
    private fun unVanish(shape: String): ClassDef {
        val trace = if (shape == "no trace") "" else "invoke-static { v0 }, Lfixture/Trace;->A00(Ljava/lang/String;)V"
        val read = if (shape == "no read") "const/4 v0, 0x0" else "iget-object v0, v2, $BAR->item:$ITEM"
        val again = if (shape == "jumped") "if-nez v1, :again" else ""
        val twice = if (shape == "twice") "invoke-virtual { v2 }, $BAR->A1O()V" else ""
        // The hidden branch answers v1. "rewritten" writes it after the trace on the way to the hide,
        // which the hook's jump would skip; "shown rewrites" leaves only the shown branch writing it.
        val rewrite = if (shape == "rewritten") "iget-object v1, v2, $BAR->bar:$VIEW" else ""
        val hiddenEnd = if (shape == "rewritten" || shape == "shown rewrites") "return-object v1" else "goto :done"
        return classOf(
            UNVANISH, "Ljava/lang/Object;",
            method(UNVANISH, "A01", listOf(UNVANISH), "Ljava/lang/Object;", 3, """
                iget-object v2, p0, $UNVANISH->controller:$BAR
                if-eqz v2, :done
                const/4 v1, 0x0
                ${marker(COMMENT_BAR_UNVANISH)}
                $trace
                :again
                $read
                $rewrite
                invoke-static { v0, v2 }, $BAR_CHECK
                move-result v0
                if-nez v0, :hide
                iget-object v1, v2, $BAR->bar:$VIEW
                $again
                :done
                const/4 v0, 0x0
                return-object v0
                :hide
                $twice
                invoke-virtual { v2 }, $BAR->A1O()V
                $hiddenEnd
            """),
        )
    }

    /**
     * A comment bar controller shaped like Instagram 460's (0Tf8 on 386614099): a show and a hide
     * taking nothing, the show asking the static check unVanish asks, the hide skipping to its return
     * when the bar is gone already or missing and reading the bar, and onViewCreated keeping the bar
     * it inflates, with the viewer's source in a field of its own and the layout warning in a block
     * of its own. [hide] "one local" keeps the bar in its only local.
     */
    private fun commentBar(source: Boolean, stores: Int, thisReused: Boolean, hide: String = "ok"): ClassDef {
        val fields = listOfNotNull(
            ImmutableField(BAR, "bar", VIEW, AccessFlags.PUBLIC.value, null, null, null),
            ImmutableField(BAR, "gone", "Z", AccessFlags.PUBLIC.value, null, null, null),
            ImmutableField(BAR, "item", ITEM, AccessFlags.PUBLIC.value, null, null, null),
            if (source) ImmutableField(BAR, "source", CLIPS_VIEWER_SOURCE, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null) else null,
        )
        val store = (1..stores).joinToString("\n") { "iput-object v1, p0, $BAR->bar:$VIEW" }
        val reuse = if (thisReused) "move-object p0, v1" else ""
        val methods = listOf(
            method(BAR, "A04", listOf(ITEM, BAR), "Z", 3, "const/4 v0, 0x0\nreturn v0"),
            method(BAR, "A1Q", emptyList(), "V", 2, """
                iget-object v0, p0, $BAR->item:$ITEM
                invoke-static { v0, p0 }, $BAR_CHECK
                move-result v0
                if-nez v0, :done
                iget-object v0, p0, $BAR->bar:$VIEW
                invoke-static { v0 }, Lfixture/Views;->A01($VIEW)V
                :done
                return-void
            """, static = false),
            if (hide == "one local") {
                method(BAR, "A1O", emptyList(), "V", 2, """
                    iget-object v0, p0, $BAR->bar:$VIEW
                    return-void
                """, static = false)
            } else {
                method(BAR, "A1O", emptyList(), "V", 3, """
                    iget-boolean v0, p0, $BAR->gone:Z
                    if-nez v0, :done
                    iget-object v1, p0, $BAR->bar:$VIEW
                    if-eqz v1, :done
                    invoke-static { v1 }, Lfixture/Views;->A00($VIEW)V
                    :done
                    return-void
                """, static = false)
            },
            method(BAR, "onViewCreated", listOf(VIEW, "Landroid/os/Bundle;"), "V", 5, """
                if-eqz p1, :missing
                $reuse
                move-object v1, p1
                $store
                const/4 v0, 0x0
                return-void
                :missing
                const-string v0, "$COMMENT_BAR_LAYOUT"
                invoke-static { v0 }, Lfixture/Log;->A00(Ljava/lang/String;)V
                return-void
            """, static = false),
        )
        return ImmutableClassDef(BAR, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Ljava/lang/Object;", null, null, null, fields, methods)
    }

    private fun method(
        type: String, name: String, parameters: List<String>, returns: String, registers: Int, body: String,
        static: Boolean = true, constructor: Boolean = false,
    ): Method {
        val flags = AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else AccessFlags.FINAL.value) or
            (if (constructor) AccessFlags.CONSTRUCTOR.value else 0)
        return ImmutableMethod.of(
            MutableMethod(
                ImmutableMethod(
                    type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                    ImmutableMethodImplementation(registers, emptyList(), null, null),
                ),
            ).apply { addInstructions(0, body.trimIndent()) },
        )
    }

    private fun classOf(type: String, superclass: String, vararg methods: Method): ClassDef = ImmutableClassDef(
        type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, superclass, null, null, null, null, methods.toList(),
    )

    /**
     * A component of type [type] keeping [fields] instance fields whose one method is its render,
     * shaped like 460's (A0p, taking 06iv and answering 07j1 on 386614099): it loads [loads] first
     * and answers nothing.
     */
    private fun render(type: String, loads: String, static: Boolean = false, fields: Int = 0): ClassDef = ImmutableClassDef(
        type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, "Lfixture/KComponent;", null, null, null,
        (1..fields).map { ImmutableField(type, "f$it", "Ljava/lang/Object;", AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null) },
        listOf(renderMethod(type, loads, static)),
    )

    private fun renderMethod(type: String, loads: String, static: Boolean = false): Method = method(
        type, "A0p", listOf(scope), component, 4,
        listOf(loads, "const/4 v0, 0x0", "return-object v0").filter { it.isNotEmpty() }.joinToString("\n"), static = static,
    )

    /**
     * The Save button's builder and the save count's, shaped like 460's (01VO.A0M and 01VO.A0D on
     * 386614099): instance methods taking the builders' scope and two longs, the Save button's
     * answering its component and the save count's a text component, loading save_count.
     */
    private fun save(part: ReelPart, shape: String): Method {
        val button = part === SAVE_PARTS[0]
        val parameters = if (shape == "parameters") listOf(builderScope, "I", "J") else listOf(builderScope, "J", "J")
        val returns = when {
            shape == "boolean" -> "Z"
            button -> SAVE_BUTTON_COMPONENT
            else -> TEXT
        }
        val loads = if (!button || shape == "both") "const-string v1, \"$SAVE_COUNT\"\n" else ""
        return method(
            UFI, if (button) "A0M" else "A0D", parameters, returns, 8,
            "${loads}const/4 v0, 0x0\nreturn${if (shape == "boolean") "" else "-object"} v0",
            static = shape == "static",
        )
    }

    /**
     * The clips UFI's other builders, shaped like 460's (01VO on 386614099, #668): the Like button's,
     * answering its component, and the like count's, answering a component and loading ufi_count; the
     * Comment button's, answering its component, and the comment count's, taking the same parameters
     * and loading ufi_count; the repost count's, loading ufi_count with the Save builders' parameters
     * (#719); the render building the share count after loading the UFI's id and adding it to the
     * column, where the branch with no count joins it; and the More button's (#647). [shape] breaks
     * one of them.
     */
    private fun ufiBuilders(shape: String, leaveOut: String?): List<Method> {
        val nothing = "const/4 v0, 0x0\nreturn-object v0"
        val function1 = "Lkotlin/jvm/functions/Function1;"
        val likes = listOfNotNull(
            method(
                UFI, "A0K", listOf(builderScope, function1, function1, function1, "J", "J", "Z"), LIKE_BUTTON_COMPONENT, 12, nothing,
                static = shape == "static like",
            ).takeIf { LIKE_PARTS[0].marker != leaveOut },
            method(
                UFI, "A02", listOf("Lfixture/LikeState;", builderScope, "Lfixture/LikeCounts;", function1, "J", "J"), component, 11,
                "const-string v1, \"$UFI_COUNT\"\n$nothing", static = false,
            ).takeIf { LIKE_PARTS[1].marker != leaveOut },
        )
        val commentParameters = listOf(builderScope, "Lkotlin/jvm/functions/Function0;", "J", "J")
        fun counter(name: String, parameters: List<String>) =
            method(UFI, name, parameters, TEXT, 9, "const-string v1, \"$UFI_COUNT\"\n$nothing", static = false)
        val button = if (shape == "no comment button") emptyList() else listOf(
            method(UFI, "A0J", commentParameters, owner(COMMENT_BUTTON_RENDER), 9, nothing, static = false),
        )
        val counts = listOf(counter("A0E", commentParameters)) + if (shape == "two counts") listOf(counter("A0F", commentParameters)) else emptyList()
        val reposts = listOf(counter("A0C", listOf(builderScope, "J", "J"))) +
            if (shape == "two repost counts") listOf(counter("A0I", listOf(builderScope, "J", "J"))) else emptyList()
        val later = if (shape == "share count read later") "invoke-virtual { v2, v1 }, $LIST->A00($component)V" else ""
        val built = if (shape == "no share count") "const/4 v1, 0x0" else "invoke-direct/range { p0 .. p1 }, $UFI->A0B($scope)$TEXT\nmove-result-object v1"
        val share = method(
            UFI, "A0p", listOf(scope), component, 6,
            """
                const v0, 0x${UFI_ID.toString(16)}
                const/4 v2, 0x0
                if-eqz v0, :none
                $built
                :add
                invoke-virtual { v2, v1 }, $LIST->A00($component)V
                $later
                const/4 v1, 0x0
                return-object v1
                :none
                const/4 v1, 0x0
                goto :add
            """,
            static = false,
        )
        // The More button (#647): a static builder loading its view name and a paged card's instance
        // builder calling it with the scope, the card's index, the name it loads and two colors.
        val moreParameters = listOf(builderScope, UFI, "Ljava/lang/Integer;", "Ljava/lang/String;", function1, "J", "J", "Z", "Z")
        val moreCall = "$UFI->A0G(${moreParameters.joinToString("")})$MORE"
        val more = if (leaveOut == MORE_BUTTON_NAME) emptyList() else listOf(
            method(UFI, "A0G", moreParameters, MORE, 13, "const-string v0, \"$MORE_BUTTON_NAME\"\n$nothing",
                static = shape != "instance more"),
        )
        val pagedCall = if (shape == "paged more alone") nothing else "invoke-static/range { v0 .. v10 }, $moreCall\nmove-result-object v0\nreturn-object v0"
        val paged = if (leaveOut == PAGED_MORE) emptyList() else listOf(
            method(UFI, "A0H", listOf(builderScope, "Ljava/lang/Integer;", "J", "J"), MORE, 20,
                "const-string v11, \"$PAGED_MORE\"\n$pagedCall", static = false),
        )
        return likes + button + counts + reposts + share + more + paged
    }

    /**
     * The floating bubbles check shaped like 460's: a static method taking three objects and
     * answering [returns], comparing its first with a constant of that first one's type.
     */
    private fun check(type: String, returns: String): ClassDef = classOf(
        type, "Ljava/lang/Object;",
        method(type, "A01", listOf("Lfixture/A;", "Lfixture/B;", "Lfixture/C;"), returns, 4, """
            sget-object v0, Lfixture/A;->A00:Lfixture/A;
            if-ne p0, v0, :other
            const/4 v0, 0x1
            return v0
            :other
            const/4 v0, 0x0
            return v0
        """),
    )

    private fun Method.instructions(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

    private companion object {
        const val UFI = "Lfixture/ClipsUfiComponent;"
        const val LIST = "Lfixture/ComponentList;"

        /** What the clips UFI's counts answer (00eI on 386614099), and its More builders (07rI there). */
        const val TEXT = "Lfixture/TextComponent;"
        const val MORE = "Lfixture/MoreButton;"
        const val LIKE_BUTTON_COMPONENT = "Lfixture/ClipsLikeButtonComponent;"
        const val SAVE_BUTTON_COMPONENT = "Lfixture/ClipsSaveButtonComponent;"
        const val PAUSE = "Lfixture/PauseAndMuteComponent;"

        /** What the pause component's builders answer (07iP on 386614099). */
        const val ICON = "Lfixture/IconComponent;"

        /** The fields the shopping CTA keeps, which the other component loading the dwell CTA's text outnumbers. */
        const val SHOPPING_FIELDS = 4
        const val INFO_CHECK = "ClipsInfoOverlayUseCase_shouldShowFloatingBubblesAboveUsername"
        const val BUBBLES = "Lfixture/FloatingBubblesUseCase;"
        const val BUBBLES_STATE = "Lfixture/BubblesState;"
        const val NO_BUBBLES = "Lfixture/NoBubbles;"
        const val VIEW_UTIL = "Lfixture/MediaSocialContextViewUtil;"
        const val LINE = "Lfixture/SocialContext;"
        const val LINE_TYPE = "Lfixture/SocialContextType;"
        const val BAR = "Lfixture/ClipsViewerCommentBarController;"
        const val ITEM = "Lfixture/Item;"

        /** The static check the comment bar's show and unVanish both ask (0Tf8.A04 on 386614099). */
        const val BAR_CHECK = "$BAR->A04($ITEM$BAR)Z"
        const val UNVANISH = "Lfixture/CommentBarLambda;"
        const val REPLY_BASE = "Lfixture/ClipsViewerReplyBarController;"
        const val REPLY = "Lfixture/ClipsViewerDirectReplyBarController;"
        const val REPLY_STATE = "Lfixture/ClipsViewerState;"
        const val REPLY_PLAYER = "Lfixture/ClipsAudioPlayer;"

        /** The stand-in reply bar's way to its viewer's config: the controller's state, then the state's config. */
        val STAND_IN_CONFIG = ViewerConfigPath("$REPLY->state:$REPLY_STATE", "$REPLY_STATE->config:$VIEWER_CONFIG")
        const val REPLY_BAR_DATA = "Lcom/instagram/clips/model/ClipsReplyBarData;"
        const val VIEW = "Landroid/view/View;"
    }
}
