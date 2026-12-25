/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.profile.friendship

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.FixtureDex
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.namedRegisters
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import app.morphe.patches.instagram.misc.extension.IS_LOADING
import app.morphe.patches.instagram.misc.extension.NAMED_USER as USER

class FollowingListHookTest {
    @Test
    fun theHookAndStubsAreInTheExtension() {
        val declared = ExtensionDex.classDef(FOLLOWING_LIST).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        val wanted = listOf(
            FOLLOWING_ROW.substringAfter("->"),
            "listKind(Ljava/lang/Object;)Ljava/lang/Object;",
            "listOwnerId(Ljava/lang/Object;)Ljava/lang/String;",
            "viewerId(Ljava/lang/Object;)Ljava/lang/String;",
            "subtitle(Ljava/lang/Object;)Landroid/widget/TextView;",
            KNOWN.substringAfter("->"),
            ANSWERED.substringAfter("->"),
            ORDERED.substringAfter("->"),
            "orderBinder(Ljava/lang/Object;)Ljava/lang/Object;",
            "rebuildRows(Ljava/lang/Object;ZZ)V",
            "fetchKind(Ljava/lang/Object;)Ljava/lang/Object;",
            "fetchOwnerId(Ljava/lang/Object;)Ljava/lang/Object;",
            "fetchViewerId(Ljava/lang/Object;)Ljava/lang/Object;",
            "statusFollowedBy(Ljava/lang/Object;)Ljava/lang/Boolean;",
            "sessionUserId(Ljava/lang/Object;)Ljava/lang/String;",
        )
        for (method in wanted) assertTrue("$method is not in the extension: $declared", method in declared)
    }

    @Test
    fun theHookGoesRightAfterTheRowIsFilledIn() {
        val context = PatchContexts.of(standIns())

        val found = context.findFollowRow()
        assertEquals(HOLDER, found.holder)
        assertEquals("$HOLDER->name:$TEXT_VIEW", found.subtitle.toString())
        assertEquals("$BINDER->config:$CONFIG", found.config.toString())
        assertEquals("$CONFIG->data:$FOLLOW_LIST_DATA", found.data.toString())
        assertEquals("$FOLLOW_LIST_DATA->kind:$KIND", found.kind.toString())
        assertEquals("$FOLLOW_LIST_DATA->owner:$STRING", found.owner.toString())
        assertEquals("$BINDER->session:$USER_SESSION", found.session.toString())
        context.markFollowRow(found)

        assertHooked("stand-in", context.mutableClassDefBy(BINDER).methods.single { it.name == "bindView" })
    }

    /**
     * A filler that writes no line itself is followed into the static of its class it hands the
     * holder and the user, with the row state too as on 458 (`LX/0bmQ;->A01` to `A02`) or without it.
     */
    @Test
    fun aFillerHandingTheRowOnIsFollowed() {
        for (takes in listOf(listOf(USER, ROW_STATE, HOLDER), listOf(USER, HOLDER))) {
            val context = PatchContexts.of(standIns(handsOn = takes))
            val found = context.findFollowRow()
            assertEquals("$takes", "$HOLDER->name:$TEXT_VIEW", found.subtitle.toString())
            context.markFollowRow(found)
            assertHooked("$takes", context.mutableClassDefBy(BINDER).methods.single { it.name == "bindView" })
        }
    }

    /**
     * 459's filler hands on the tree it asks the user for, not the user (`LX/0fzy;->A01` to `A02`
     * on 386513489), and the static it hands it to reads the name off the tree by its key's hash.
     */
    @Test
    fun aFillerHandingOnTheUsersTreeIsFollowed() {
        val context = PatchContexts.of(standIns(treeFrom = USER))
        val found = context.findFollowRow()
        assertEquals("$HOLDER->name:$TEXT_VIEW", found.subtitle.toString())
        context.markFollowRow(found)
        assertHooked("tree", context.mutableClassDefBy(BINDER).methods.single { it.name == "bindView" })
    }

    /**
     * 459's binder fills the checkbox row in straight through the static the plain row's filler
     * hands the user's tree to (`LX/0Zwh;->bindView` calling `LX/0fzy;->A02` on 386513489), which
     * takes the tree and no user, so a hook goes after that call too.
     */
    @Test
    fun aCheckboxRowFilledThroughTheHandedOnStaticIsHookedToo() {
        val context = PatchContexts.of(standIns(treeFrom = USER, checkbox = CHECKBOX_APART))
        val found = context.findFollowRow()
        assertEquals("a hook for each way through", 2, found.at.size)
        assertEquals("$HOLDER->name:$TEXT_VIEW", found.subtitle.toString())
        context.markFollowRow(found)
        assertHooked("checkbox", context.mutableClassDefBy(BINDER).methods.single { it.name == "bindView" }, 2, context = context)
    }

    /** A static taking the row state and the holder that no filler hands the user on to fills no row in. */
    @Test
    fun aStaticNoFillerHandsTheUserToIsNotHooked() {
        val context = PatchContexts.of(standIns(treeFrom = USER, checkbox = CHECKBOX_ELSEWHERE))
        val found = context.findFollowRow()
        assertEquals("only the plain row's filler", 1, found.at.size)
        context.markFollowRow(found)
        assertHooked("elsewhere", context.mutableClassDefBy(BINDER).methods.single { it.name == "bindView" }, context = context)
    }

    /** The checkbox row's static on the way to the plain row's filler would mark one row twice. */
    @Test
    fun aCheckboxFillOnTheWayToThePlainOneFailsThePatch() =
        assertRefused(standIns(treeFrom = USER, checkbox = CHECKBOX_THROUGH), "fills a row in twice")

    /** A static handed the holder but not the user, or a tree asked of something else, isn't taken for the row's name line. */
    @Test
    fun aFillerHandingTheRowOnWithoutTheUserFailsThePatch() {
        assertRefused(standIns(handsOn = listOf(ROW_STATE, HOLDER)), "TextView a user's name, found 0")
        assertRefused(standIns(treeFrom = ROW_STATE), "TextView a user's name, found 0")
    }

    /** #40: your own list asks about every row, and each answer is handed on. */
    @Test
    fun theAnswerHooksGoWhereInstagramAsksAndHears() {
        val context = PatchContexts.of(standIns())

        val found = context.findFollowAnswers()
        assertEquals("$FETCH->invoke", found.fetch.toString())
        assertEquals("$PARSER->parse", found.parser.toString())
        assertEquals(LIST_STATE, found.listType)
        assertEquals("$LIST_STATE->data:$FOLLOW_LIST_DATA", found.listData.toString())
        assertEquals("$LIST_STATE->session:$USER_SESSION", found.listSession.toString())
        assertEquals("$STATUS->followedBy:Ljava/lang/Boolean;", found.followedBy.toString())
        context.askFollowAnswers(found)

        assertAsked("stand-in", context, found)
    }

    /**
     * 457's fetch is a merged lambda keeping the list as an Object and casting it right after the read,
     * as LX/0ijX;->invoke does on 386314341. The cast's register is the list handed on.
     */
    @Test
    fun theAnswerHookTakesAListCastFromAnObject() {
        val context = PatchContexts.of(standIns(listAsObject = true))
        val found = context.findFollowAnswers()
        assertEquals(LIST_STATE, found.listType)
        assertEquals("$LIST_STATE->data:$FOLLOW_LIST_DATA", found.listData.toString())
        context.askFollowAnswers(found)

        assertAsked("cast stand-in", context, found)
    }

    /**
     * 454 inlines the lookup past the parse, as LX/0P0J;->A00 does on 386014758: the session's
     * UserCache is asked for the account's entry, the entry is checked, and the account is made from it.
     */
    @Test
    fun theAnswerHookFollowsAnInlinedLookup() {
        val context = PatchContexts.of(standIns(inlinedLookup = true))
        val found = context.findFollowAnswers()
        assertEquals("$PARSER->parse", found.parser.toString())
        assertEquals("$STATUS->followedBy:Ljava/lang/Boolean;", found.followedBy.toString())
        context.askFollowAnswers(found)

        assertAsked("inlined stand-in", context, found)
    }

    @Test
    fun anInlinedLookupNotCheckingTheEntryFailsTheAnswers() =
        assertAnswersRefused(standIns(inlinedLookup = true, checksAccount = false), "doesn't check the account is cached")

    @Test
    fun aBranchLandingAfterAnInlinedLookupFailsTheAnswers() =
        assertAnswersRefused(standIns(inlinedLookup = true, jumpsPastCheck = true), "only the check leads to")

    @Test
    fun aStatusWrittenOverBeforeAnInlinedLookupFailsTheAnswers() =
        assertAnswersRefused(standIns(inlinedLookup = true, statusAgain = "const/4 v1, 0x0"), "may not hold the status")

    /**
     * 455 hands the parsed status to the parser's own lookup past the parse, as LX/0MNv;->A00 does on
     * 386113969 with LX/0MNv;->A01: the session's cache is asked for the account's entry there, and
     * the account it answers is checked. The hook goes right after that check, with the session from
     * the call's second register, not its receiver.
     */
    @Test
    fun theAnswerHookFollowsALookupTakingTheStatus() {
        val context = PatchContexts.of(standIns(statusLookup = true))
        val found = context.findFollowAnswers()
        assertEquals("$PARSER->parse", found.parser.toString())
        assertEquals("$STATUS->followedBy:Ljava/lang/Boolean;", found.followedBy.toString())
        context.askFollowAnswers(found)

        assertAsked("status lookup stand-in", context, found)
        val parser = context.mutableClassDefBy(PARSER).methods.single { it.name == "parse" }.implementation!!.instructions.toList()
        val answered = parser.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == ANSWERED }
        val lookup = parser.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.name == "lookup" }
        assertTrue("the hook goes past the lookup", lookup in 0 until answered)
        // The stand-in keeps the account in v2, the status in v1 and the session in v5; the lookup's receiver is v4.
        assertEquals("the account, the status and the session", listOf(2, 1, 5), parser[answered].namedRegisters())
    }

    @Test
    fun aLookupTakingTheStatusNotCheckingTheAccountFailsTheAnswers() =
        assertAnswersRefused(standIns(statusLookup = true, checksAccount = false), "doesn't check the account is cached")

    @Test
    fun aBranchLandingAfterALookupTakingTheStatusFailsTheAnswers() =
        assertAnswersRefused(standIns(statusLookup = true, jumpsPastCheck = true), "only the check leads to")

    @Test
    fun aStatusWrittenOverBeforeALookupTakingItFailsTheAnswers() =
        assertAnswersRefused(standIns(statusLookup = true, statusAgain = "const/4 v1, 0x0"), "may not hold the status")

    @Test
    fun aLookupTakingTheStatusThatNeverAsksTheCacheFailsTheAnswers() =
        assertAnswersRefused(standIns(statusLookup = true, lookupAsksCache = false), "doesn't ask the session's cache")

    /** #40: the rows are built from the loaded accounts, and the hook puts them in order right before the loop walks them. */
    @Test
    fun theOrderHookGoesWhereTheRowsAreBuilt() {
        val context = PatchContexts.of(standIns())
        val found = context.findFollowOrder(context.findFollowRow())
        assertEquals("$ORDER_STATE->build", "${found.type}->${found.name}")
        assertEquals("$ORDER_STATE->binder:$BINDER", found.binder.toString())
        context.orderFollowRows(found)

        assertOrdered("stand-in", context, found)
    }

    @Test
    fun theOrderStubsReachTheBinderAndTheBuilder() {
        val context = PatchContexts.of(standIns())
        val stubs = context.followingStubs()
        stubs.fillOrder(context.findFollowOrder(context.findFollowRow()))

        val extension = context.mutableClassDefBy(FOLLOWING_LIST).methods
        fun reads(stub: String) = extension.single { it.name == stub }.implementation!!.instructions
            .mapNotNull { (it as? ReferenceInstruction)?.reference?.toString() }
        assertTrue("$ORDER_STATE->binder:$BINDER" in reads("orderBinder"))
        assertTrue("$ORDER_STATE->build(ZZ)V" in reads("rebuildRows"))
    }

    @Test
    fun noBuilderFailsTheOrder() = assertOrderRefused(standIns(orderTrace = "something_else"), "expected one method loading")

    @Test
    fun twoBuildersFailTheOrder() =
        assertOrderRefused(standIns() + copyOf(standIns().single { it.type == ORDER_STATE }, "Lfixture/SecondBuilder;"), "found 2")

    /** A jump past the read to the iterator call would skip the hook for some rebuilds, and the accounts wouldn't be the read's. */
    @Test
    fun aBranchSkippingTheReadFailsTheOrder() = assertOrderRefused(standIns(orderJump = true), "found 0")

    /** The accounts written again between the read and the emptiness check could be anything by then. */
    @Test
    fun aListWrittenOverFailsTheOrder() = assertOrderRefused(standIns(orderListAgain = "const/4 v0, 0x0"), "found 0")

    @Test
    fun aBuilderWithoutTheBinderFailsTheOrder() = assertOrderRefused(standIns(orderBinderField = false), "to keep one public")

    /**
     * 459's arm64 386513489 keeps the builder's `this` past v15, where a plain call can't name it: the
     * hook copies the accounts and `this` into the first two locals side by side that nothing reads
     * from there on (v1 and v2 here, with v0 holding the accounts), and a range call takes them.
     */
    @Test
    fun theOrderHookCopiesThisPastV15IntoTwoFreeLocals() {
        val context = PatchContexts.of(standIns(orderLocals = 20))
        val found = context.findFollowOrder(context.findFollowRow())
        assertEquals("this", 20, found.self)
        assertEquals("the free pair", 1, found.scratch)
        context.orderFollowRows(found)

        assertOrdered("this past v15", context, found)
    }

    /**
     * With `this` past v15 and a local of every pair still read after the hook, there's nowhere to copy
     * them to. v15 is left unused, for the copy of `this` the stand-in's own field read needs.
     */
    @Test
    fun thisPastV15WithNoFreePairFailsTheOrder() = assertOrderRefused(
        standIns(orderLocals = 16, orderListAgain = "invoke-static/range { v2 .. v14 }, Lfixture/Log;->locals(IIIIIIIIIIIII)V"),
        "has no two locals side by side free",
    )

    @Test
    fun theStubsReachTheListTheAccountAndTheNameLine() {
        val context = PatchContexts.of(standIns())
        val found = context.findFollowRow()
        val answers = context.findFollowAnswers()
        context.followingStubs().fill(found, answers)

        val extension = context.mutableClassDefBy(FOLLOWING_LIST).methods
        fun reads(stub: String) = extension.single { it.name == stub }.implementation!!.instructions
            .mapNotNull { (it as? ReferenceInstruction)?.reference?.toString() }
        assertTrue(reads("listKind").containsAll(listOf("$BINDER->config:$CONFIG", "$CONFIG->data:$FOLLOW_LIST_DATA", "$FOLLOW_LIST_DATA->kind:$KIND")))
        assertTrue(reads("listOwnerId").containsAll(listOf("$BINDER->config:$CONFIG", "$CONFIG->data:$FOLLOW_LIST_DATA", "$FOLLOW_LIST_DATA->owner:$STRING")))
        assertTrue(reads("viewerId").containsAll(listOf("$BINDER->session:$USER_SESSION", "$USER_SESSION->getUserId()$STRING")))
        assertTrue("$HOLDER->name:$TEXT_VIEW" in reads("subtitle"))
        assertTrue(reads("fetchKind").containsAll(listOf("$LIST_STATE->data:$FOLLOW_LIST_DATA", "$FOLLOW_LIST_DATA->kind:$KIND")))
        assertTrue(reads("fetchOwnerId").containsAll(listOf("$LIST_STATE->data:$FOLLOW_LIST_DATA", "$FOLLOW_LIST_DATA->owner:$STRING")))
        assertTrue(reads("fetchViewerId").containsAll(listOf("$LIST_STATE->session:$USER_SESSION", "$USER_SESSION->getUserId()$STRING")))
        assertTrue("$STATUS->followedBy:Ljava/lang/Boolean;" in reads("statusFollowedBy"))
        assertTrue("$USER_SESSION->getUserId()$STRING" in reads("sessionUserId"))
    }

    @Test
    fun theListReaderDoesNotUseTheProfileFallback() {
        val reader = ExtensionDex.classDef(FOLLOWING_LIST.replace(";", "\$1;"))
        val followedBy = reader.methods.single {
            it.name == "followedBy" &&
                it.parameterTypes.map(CharSequence::toString) == listOf(OBJECT) &&
                it.returnType == "Ljava/lang/Boolean;"
        }
        val calls = followedBy.implementation!!.instructions
            .mapNotNull { (it as? ReferenceInstruction)?.reference?.toString() }
        assertTrue(
            "Following-list rows must read Instagram's friendship status for the row account: $calls",
            "$FRIENDSHIP_STATUS->friendshipFollowedBy($OBJECT)Ljava/lang/Boolean;" in calls,
        )
        assertFalse(
            "Following-list rows must not trust the profile user field before the profile refreshes: $calls",
            "$FRIENDSHIP_STATUS->followedBy($OBJECT)Ljava/lang/Boolean;" in calls,
        )
    }

    /** A filled stub answering something narrower than Object returns on each way out by itself (see FriendshipStatusHookTest). */
    @Test
    fun noNarrowStubJoinsTwoWaysAtOneReturn() {
        val context = PatchContexts.of(standIns())
        context.followingStubs().fill(context.findFollowRow(), context.findFollowAnswers())

        val narrowStubs = setOf("listOwnerId", "viewerId", "subtitle", "statusFollowedBy", "sessionUserId")
        val narrow = context.mutableClassDefBy(FOLLOWING_LIST).methods.filter { it.name in narrowStubs }
        assertEquals(5, narrow.size)
        for (stub in narrow) {
            val code = stub.implementation!!.instructions.toList()
            val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
            val targets = code.withIndex().filter { it.value is OffsetInstruction }
                .map { addresses[it.index] + (it.value as OffsetInstruction).codeOffset }.toSet()
            code.withIndex().filter { it.value.opcode == Opcode.RETURN_OBJECT }.forEach { (at, _) ->
                assertTrue("${stub.name}: a branch lands on the return at $at", addresses[at] !in targets)
            }
        }
    }

    @Test
    fun noBinderFailsThePatch() = assertRefused(standIns(rowState = "null cannot be cast to non-null type Something"), "expected one method loading")

    @Test
    fun twoBindersFailThePatch() = assertRefused(standIns() + copyOf(standIns().single { it.type == BINDER }, "Lfixture/SecondBinder;"), "found 2")

    /** A binder whose second parameter isn't a View isn't the row binder this patch knows. */
    @Test
    fun aBinderOfAnotherShapeFailsThePatch() = assertRefused(standIns(parameters = listOf("I", OBJECT, OBJECT, OBJECT)), "isn't an instance method")

    /** Code put where a branch lands is skipped by the branch, so the hook would miss some rows. */
    @Test
    fun aBranchLandingAfterTheCallFailsThePatch() = assertRefused(standIns(branchAfter = true), "only that call leads to")

    /** A fill call answering something has its move-result right after it, where the hook would go. */
    @Test
    fun aFillCallAnsweringSomethingFailsThePatch() = assertRefused(standIns(fillAnswers = OBJECT), "answering $OBJECT, not void")

    @Test
    fun anItemNotCastToAUserFailsThePatch() = assertRefused(standIns(castsUser = false), "to cast one value to $USER")

    @Test
    fun aRowFilledWithoutTheNameFailsThePatch() = assertRefused(standIns(nameKey = "username"), "TextView a user's name")

    /** Without Instagram's own check of whose list it is, there's no telling the owner's ID apart. */
    @Test
    fun aListNeverCheckedAgainstTheAccountFailsThePatch() = assertRefused(standIns(checksOwner = false), "against $SESSION_USER_ID")

    @Test
    fun aListKindWithoutFollowingFailsThePatch() = assertRefused(standIns(kinds = listOf("FOLLOWERS", "MUTUAL")), "list kind naming $FOLLOWING_KIND")

    /** The hook hands on the row's view in its own register; written over first, it'd hand on something else. */
    @Test
    fun aViewWrittenOverBeforeTheHookFailsThePatch() = assertRefused(standIns(overwrite = "move-object p2, v0"), "writes over parameter 1")

    @Test
    fun aHolderTheExtensionCantReachFailsThePatch() = assertRefused(standIns(holderPublic = false), "$HOLDER isn't public")

    /** A list that skips rows with no friendship, rather than asking about them, isn't the place to ask. */
    @Test
    fun aFetchNotAskingAboutUnknownRowsFailsTheAnswers() = assertAnswersRefused(standIns(addsUnknown = false), "to ask about rows with no")

    /** The fetch's list is read once before the rows; written again in the loop, the hook could hand on something else. */
    @Test
    fun aListWrittenOverInTheLoopFailsTheAnswers() = assertAnswersRefused(standIns(listAgain = "const/4 v5, 0x0"), "to hold one follow list")

    @Test
    fun aParserWithoutFollowedByFailsTheAnswers() = assertAnswersRefused(standIns(parsedKey = "blocking"), "to parse each status's $FOLLOWED_BY, found 0")

    @Test
    fun aParserNotCheckingTheAccountFailsTheAnswers() = assertAnswersRefused(standIns(checksAccount = false), "doesn't check the account is cached")

    /** A jump to right after the check would skip the hook for some answers. */
    @Test
    fun aBranchLandingAfterTheCheckFailsTheAnswers() = assertAnswersRefused(standIns(jumpsPastCheck = true), "only the check leads to")

    /** The status is written again between parsing and the check, so the hook could read another one. */
    @Test
    fun aStatusWrittenOverBeforeTheCheckFailsTheAnswers() =
        assertAnswersRefused(standIns(statusAgain = "const/4 v1, 0x0"), "may not hold the status")

    /**
     * On each declared build the hook lands right after the row binder's call, the stubs fill, and
     * the same classes with the binder copied, or without the list's data class, are refused untouched.
     */
    @Test
    fun eachDeclaredBuildMarksTheFollowingList() {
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

    /** The same checks on every other build of the version, each compiled on its own. */
    @Test
    fun eachOtherBuildMarksTheFollowingListToo() {
        for (base in Fixtures.otherBuilds()) builds(base, base.parentFile.name)
    }

    private fun builds(bundle: File, label: String) {
        val classes = fixtureClasses(bundle)
        val context = PatchContexts.of(classes)

        val found = context.findFollowRow()
        val answers = context.findFollowAnswers()
        assertEquals("$label: the name line", TEXT_VIEW, found.subtitle.type)
        assertEquals("$label: the owner", FOLLOW_LIST_DATA, found.owner.definingClass)
        assertEquals("$label: the account signed in", USER_SESSION, found.session.type)
        val kind = classes.single { it.type == found.kind.type }
        assertTrue("$label: the list kind is an enum", AccessFlags.ENUM.isSet(kind.accessFlags))
        assertEquals("$label: the list's data", FOLLOW_LIST_DATA, answers.listData.type)
        assertEquals("$label: the list's account", USER_SESSION, answers.listSession.type)
        assertEquals("$label: followed_by", "Ljava/lang/Boolean;", answers.followedBy.type)
        context.markFollowRow(found)
        context.askFollowAnswers(answers)
        context.followingStubs().fill(found, answers)
        val method = context.mutableClassDefBy(found.type).methods.single {
            it.name == found.name && it.parameterTypes.map(CharSequence::toString) == found.parameters
        }
        assertTrue("$label: a place filling a row in", found.at.isNotEmpty())
        assertHooked("$label ${found.type}->${found.name}", method, found.at.size, FixtureDex.models(bundle).user, context)
        assertAsked(label, context, answers)

        val order = context.findFollowOrder(found)
        assertEquals("$label: the builder keeps the binder", found.type, order.binder.type)
        context.orderFollowRows(order)
        context.followingStubs().fillOrder(order)
        assertOrdered(label, context, order)

        blocks(label, bundle, classes, context, found)

        val binder = classes.single { it.type == found.type }
        assertRefused(classes + copyOf(binder, "Lfixture/SecondBinder;"), "found 2")
        assertRefused(classes.filter { it.type != FOLLOW_LIST_DATA }, "$FOLLOW_LIST_DATA isn't in this build")
    }

    /**
     * The block sheet a profile's menu opens is found, its opener takes the binder's account and a
     * user, and openBlock calls it once on the sheet's own instance. Without the sheet's class the
     * follow list still goes in, without the button.
     */
    private fun blocks(label: String, bundle: File, classes: List<ClassDef>, context: BytecodePatchContext, found: FollowRow) {
        val sheet = context.findBlockSheet(found)
        val opener = sheet.open.parameterTypes.map(CharSequence::toString)
        assertEquals("$label: the block sheet's account", USER_SESSION, opener[2])
        assertEquals("$label: the block sheet's user", FixtureDex.models(bundle).user, opener[3])
        assertEquals("$label: the block sheet's own instance", sheet.open.definingClass, sheet.instance.type)
        assertEquals("$label: the binder's activity", "Landroid/app/Activity;", sheet.activity.type)
        assertEquals("$label: the binder's module", found.type, sheet.module.definingClass)
        context.fillFollowListBlock(found, sheet)
        val openBlock = context.mutableClassDefBy(FOLLOW_LIST_BLOCK).methods.single { it.name == "openBlock" }
        val calls = openBlock.implementation!!.instructions.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        assertEquals("$label: openBlock opens the sheet once", 1, calls.count { it.definingClass == sheet.open.definingClass && it.name == sheet.open.name })
        assertTrue("$label: openBlock reads the module's name", calls.any { it.definingClass == sheet.moduleType && it.name == "getModuleName" })

        val without = PatchContexts.of(classes.filter { it.type != sheet.open.definingClass })
        assertTrue("$label: no block sheet, no button", without.blockSheetOrWarn(found) == null)
    }

    /**
     * The binder, the page fetch and the answer parser, and everything they read to
     * get to the list, the row, the status and the account, in three passes over the bundle.
     */
    private fun fixtureClasses(bundle: java.io.File): List<ClassDef> {
        val USER = FixtureDex.models(bundle).user
        val anchors = listOf(FOLLOW_ROW_STATE, NON_RECIP_FOLLOWERS, FRIENDSHIP_STATUSES, FOLLOW_LIST_ADDED)
        val binders = anchors.flatMap { FixtureDex.classesLoading(bundle, it) }.distinctBy { it.type }
        val wanted = mutableSetOf(USER, USER_SESSION, FOLLOW_LIST_DATA, RELATIONSHIP)
        for (classDef in binders) {
            classDef.fields.forEach { wanted += it.type }
            // A class asking a string pool for its anchor holds none, so each of its methods counts.
            val anchored = classDef.methods.filter { method -> anchors.any { method.loads(it) } }
            anchored.ifEmpty { classDef.methods.toList() }.forEach { wanted += it.referencedTypes() }
        }
        val first = FixtureDex.classes(bundle, wanted)
        // The list's data holds the list kind, and the config's methods call Instagram's check of whose list it is.
        // A row filler can ask another class's static for the name, as 459's LX/0fzy;->A02 asks LX/0222;->A0q.
        val callees = binders.flatMap { it.methods }.flatMap { it.staticCalls() }.map { it.definingClass }.toSet()
        val nameHelpers = first.values.filter { it.type in callees }.flatMap { it.methods }.flatMap { it.staticCalls() }
            .filter { it.returnType == "Ljava/lang/String;" }.map { it.definingClass }
        val more = first.values.filter { classDef -> classDef.type == FOLLOW_LIST_DATA || classDef.fields.any { it.type == FOLLOW_LIST_DATA } }
            .flatMap { classDef -> classDef.fields.map { it.type } + classDef.methods.flatMap { it.referencedTypes() } }
            .toSet() + nameHelpers - wanted
        val second = FixtureDex.classes(bundle, more)
        // The block sheet a profile's menu opens, for the Block button on each row.
        val sheet = FixtureDex.classesLoading(bundle, BLOCK_SHEET_MARK)
        return (binders + first.values + second.values + sheet + ExtensionDex.classDef(FOLLOWING_LIST) + ExtensionDex.classDef(FOLLOW_LIST_BLOCK))
            .map { ImmutableClassDef.of(it) }.distinctBy { it.type }
    }

    private fun Method.referencedTypes(): Set<String> = implementation?.instructions?.toList().orEmpty().flatMap { instruction ->
        when (val reference = (instruction as? ReferenceInstruction)?.reference) {
            is MethodReference -> listOf(reference.definingClass) + reference.parameterTypes.map(CharSequence::toString)
            is FieldReference -> listOf(reference.definingClass, reference.type)
            is TypeReference -> listOf(reference.type)
            else -> emptyList()
        }
    }.filter { it.startsWith("L") }.toSet()

    private fun Method.staticCalls(): List<MethodReference> = implementation?.instructions?.toList().orEmpty()
        .filter { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }
        .mapNotNull { (it as ReferenceInstruction).reference as? MethodReference }

    private fun Method.loads(value: String) = implementation?.instructions?.any {
        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == value
    } == true

    /** The patch refuses [classes] saying [why], and nothing in them calls the hook or has a filled stub. */
    private fun assertRefused(classes: List<ClassDef>, why: String) {
        val context = PatchContexts.of(classes)
        val refusal = assertThrows(PatchException::class.java) { context.findFollowRow() }
        assertTrue(refusal.message, refusal.message!!.startsWith("$PATCH: ") && why in refusal.message!!)
        assertUntouched(context)
    }

    /** [assertRefused] for the place the list's rows are built from its accounts. */
    private fun assertOrderRefused(classes: List<ClassDef>, why: String) {
        val context = PatchContexts.of(classes)
        val row = context.findFollowRow()
        val refusal = assertThrows(PatchException::class.java) { context.findFollowOrder(row) }
        assertTrue(refusal.message, refusal.message!!.startsWith("$PATCH: ") && why in refusal.message!!)
        assertUntouched(context)
    }

    /** [assertRefused] for the places the list's answers come from. */
    private fun assertAnswersRefused(classes: List<ClassDef>, why: String) {
        val context = PatchContexts.of(classes)
        context.findFollowRow()
        val refusal = assertThrows(PatchException::class.java) { context.findFollowAnswers() }
        assertTrue(refusal.message, refusal.message!!.startsWith("$PATCH: ") && why in refusal.message!!)
        assertUntouched(context)
    }

    private fun assertUntouched(context: BytecodePatchContext) {
        val hooks = setOf(FOLLOWING_ROW, KNOWN, ANSWERED, ORDERED)
        context.classDefForEach { classDef ->
            classDef.methods.forEach { method ->
                val calls = method.implementation?.instructions?.toList().orEmpty()
                    .count { (it as? ReferenceInstruction)?.reference?.toString() in hooks }
                assertEquals("${classDef.type}->${method.name} calls a hook", 0, calls)
            }
        }
        fun Method.key() = "$name(${parameterTypes.joinToString("")})$returnType"
        val stock = ExtensionDex.classDef(FOLLOWING_LIST).methods.associate { it.key() to it.implementation?.instructions?.count() }
        context.classDefByOrNull(FOLLOWING_LIST)!!.methods.forEach {
            assertEquals("${it.key()} was filled", stock[it.key()], it.implementation?.instructions?.count())
        }
    }

    /**
     * The hook [count] times, once per call filling a row in: a range call on `this` and the next
     * three registers, the binder's own `this`, position, view and item, right after a static call
     * that fills the row in with a user ([user], the build's own type for one). No branch lands on
     * one, so every row the binder fills in runs one.
     */
    /**
     * [count] hooks in [method], each right after a static call filling a row in with a [user], or
     * with what such a call hands the row on to (459's checkbox row, `LX/0fzy;->A02` on 386513489),
     * which [context] has the bodies of.
     */
    private fun assertHooked(what: String, method: Method, count: Int = 1, user: String = USER, context: BytecodePatchContext? = null) {
        val code = method.implementation!!.instructions.toList()
        val locals = method.implementation!!.registerCount - method.parameterTypes.size - 1
        val calls = code.withIndex().filter { (it.value as? ReferenceInstruction)?.reference?.toString() == FOLLOWING_ROW }
        assertEquals("$what: calls of the hook", count, calls.size)
        val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        val fills = calls.map { (at, _) -> (code[at - 1] as ReferenceInstruction).reference as MethodReference }
        val userFills = fills.filter { user in it.parameterTypes.map(CharSequence::toString) }
        fun handsOn(filler: MethodReference, filled: MethodReference) = context?.classDefByOrNull(filler.definingClass)?.methods?.any { body ->
            body.name == filler.name && body.parameterTypes.map(CharSequence::toString) == filler.parameterTypes.map(CharSequence::toString) &&
                body.implementation?.instructions?.any { (it as? ReferenceInstruction)?.reference?.toString() == filled.toString() } == true
        } == true
        for ((at, call) in calls) {
            val range = call as RegisterRangeInstruction
            assertEquals("$what: the hook takes this and three parameters", 4, range.registerCount)
            assertEquals("$what: starting at this", locals, range.startRegister)

            val filled = (code[at - 1] as ReferenceInstruction).reference as MethodReference
            assertTrue("$what: a static call fills the row in right before", code[at - 1].opcode in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE))
            assertTrue(
                "$what: with a user, or to what a filler taking one hands the row on to",
                filled in userFills || userFills.any { handsOn(it, filled) },
            )

            for ((index, instruction) in code.withIndex()) {
                if (instruction !is OffsetInstruction) continue
                val target = addresses[index] + instruction.codeOffset
                assertTrue("$what: the branch at $index lands on the hook", target != addresses[at])
            }
        }
    }

    /**
     * The two answer hooks, each once and nowhere else: the row's friendship handed with the list to
     * [KNOWN] right after the getter answers it and cast back before the branch on it, and the
     * account, status and session handed to [ANSWERED] right after the parser's check of the
     * account, where no branch lands.
     */
    private fun assertAsked(what: String, context: BytecodePatchContext, found: FollowAnswers) {
        fun code(site: Site) = context.mutableClassDefBy(site.type).methods.single {
            it.name == site.name && it.parameterTypes.map(CharSequence::toString) == site.parameters
        }.implementation!!.instructions.toList()
        var total = 0
        context.classDefForEach { classDef ->
            classDef.methods.forEach { method ->
                total += method.implementation?.instructions?.count {
                    (it as? ReferenceInstruction)?.reference?.toString() in setOf(KNOWN, ANSWERED)
                } ?: 0
            }
        }
        assertEquals("$what: calls of the answer hooks", 2, total)

        val fetch = code(found.fetch)
        val known = fetch.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == KNOWN }
        if (fetch[known - 1].opcode == Opcode.IGET_OBJECT) {
            // 458 reads the one the account holds straight (LX/0kah;->invoke on 386421780): its holder, then the field.
            val value = (fetch[known - 1] as ReferenceInstruction).reference as FieldReference
            assertEquals("$what: right after reading the account's friendship", RELATIONSHIP, value.type)
            assertEquals("$what: off the account's holder", Opcode.IGET_OBJECT, fetch[known - 2].opcode)
            assertEquals("$what: the holder read right before", (fetch[known - 2] as TwoRegisterInstruction).registerA,
                (fetch[known - 1] as TwoRegisterInstruction).registerB)
        } else {
            assertEquals("$what: right after the getter's answer", Opcode.MOVE_RESULT_OBJECT, fetch[known - 1].opcode)
            assertEquals("$what: asked of the getter", RELATIONSHIP, (fetch[known - 2] as ReferenceInstruction).reference.let { (it as MethodReference).returnType })
        }
        assertEquals("$what: kept", Opcode.MOVE_RESULT_OBJECT, fetch[known + 1].opcode)
        assertEquals("$what: cast back", Opcode.CHECK_CAST, fetch[known + 2].opcode)
        assertEquals("$what: and branched on", Opcode.IF_EQZ, fetch[known + 3].opcode)
        assertNoBranchLands(what, fetch, known)

        val parser = code(found.parser)
        val answered = parser.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == ANSWERED }
        if (parser[answered - 1].opcode == Opcode.MOVE_RESULT_OBJECT) {
            // 454 inlines the lookup: LX/0P0J;->A00 on 386014758 checks the UserCache entry, then makes the account from it.
            assertEquals("$what: right after the account is made", found.user, (parser[answered - 1] as OneRegisterInstruction).registerA)
            assertEquals("$what: made as an account", USER, ((parser[answered - 2] as ReferenceInstruction).reference as MethodReference).returnType)
            val asked = parser.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.returnType == CACHE }
            assertTrue("$what: from the session's cache", asked in 0 until answered - 2)
            assertTrue("$what: once its entry is checked", (asked + 1 until answered - 2).any { parser[it].opcode == Opcode.IF_EQZ })
        } else {
            assertEquals("$what: right after the check of the account", Opcode.IF_EQZ, parser[answered - 1].opcode)
            assertEquals("$what: of the account", found.user, (parser[answered - 1] as OneRegisterInstruction).registerA)
        }
        assertNoBranchLands(what, parser, answered)
    }

    /**
     * The order hook once and nowhere else: handed the loaded accounts and `this` right after the
     * builder reads the accounts, answered into the same register, typed back to a List before the
     * iterator is asked for, and with no branch landing on it.
     */
    private fun assertOrdered(what: String, context: BytecodePatchContext, found: FollowOrder) {
        var total = 0
        context.classDefForEach { classDef ->
            classDef.methods.forEach { method ->
                total += method.implementation?.instructions?.count { (it as? ReferenceInstruction)?.reference?.toString() == ORDERED } ?: 0
            }
        }
        assertEquals("$what: calls of the order hook", 1, total)

        val code = context.mutableClassDefBy(found.type).methods.single {
            it.name == found.name && it.parameterTypes.map(CharSequence::toString) == found.parameters
        }.implementation!!.instructions.toList()
        val hook = code.indexOfFirst { (it as? ReferenceInstruction)?.reference?.toString() == ORDERED }
        val scratch = found.scratch
        // Past v15, the accounts and `this` go into two free locals side by side first, and a range call takes those.
        val first = if (scratch == null) hook else hook - 2
        if (scratch == null) {
            assertEquals("$what: the accounts and this", listOf(found.users, found.self), code[hook].namedRegisters())
        } else {
            for ((copy, from) in listOf(found.users, found.self).withIndex()) {
                val move = code[first + copy] as TwoRegisterInstruction
                assertEquals("$what: copy $copy", Opcode.MOVE_OBJECT_FROM16, move.opcode)
                assertEquals("$what: copy $copy into", scratch + copy, move.registerA)
                assertEquals("$what: copy $copy from", from, move.registerB)
            }
            val call = code[hook] as RegisterRangeInstruction
            assertEquals("$what: a range call", Opcode.INVOKE_STATIC_RANGE, call.opcode)
            assertEquals("$what: over both copies", scratch to 2, call.startRegister to call.registerCount)
        }
        assertEquals("$what: right after the read", Opcode.IGET_OBJECT, code[first - 1].opcode)
        assertEquals("$what: of the accounts", found.users, (code[first - 1] as OneRegisterInstruction).registerA)
        assertEquals("$what: answered into the same register", found.users, (code[hook + 1] as OneRegisterInstruction).registerA)
        assertEquals("$what: kept", Opcode.MOVE_RESULT_OBJECT, code[hook + 1].opcode)
        assertEquals("$what: typed back", Opcode.CHECK_CAST, code[hook + 2].opcode)
        assertEquals("$what: as a list", "Ljava/util/List;", ((code[hook + 2] as ReferenceInstruction).reference as TypeReference).type)
        assertEquals("$what: before the iterator", "iterator", ((code[hook + 3] as ReferenceInstruction).reference as MethodReference).name)
        assertNoBranchLands(what, code, first)
    }

    private fun assertNoBranchLands(what: String, code: List<com.android.tools.smali.dexlib2.iface.instruction.Instruction>, at: Int) {
        val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
        for ((index, instruction) in code.withIndex()) {
            if (instruction !is OffsetInstruction) continue
            assertTrue("$what: the branch at $index lands on the hook", addresses[index] + instruction.codeOffset != addresses[at])
        }
    }

    internal companion object {
        const val BINDER = "Lfixture/RowBinder;"
        const val FILLER = "Lfixture/RowFiller;"
        const val HOLDER = "Lfixture/RowHolder;"
        const val ROW_STATE = "Lfixture/RowState;"
        const val TREE = "Lfixture/UserTree;"
        const val CONFIG = "Lfixture/ListConfig;"
        const val KIND = "Lfixture/ListKind;"
        const val IDS = "Lfixture/Ids;"
        const val CHECKS = "Lfixture/Checks;"
        const val FETCH = "Lfixture/FetchPage;"
        const val LIST_STATE = "Lfixture/ListState;"
        const val ROWS = "Lfixture/Rows;"
        const val PARSER = "Lfixture/StatusParser;"
        const val STATUS_FIELDS = "Lfixture/StatusFields;"
        const val STATUS = "Lfixture/Status;"
        const val JSON = "Lfixture/Json;"
        const val USERS = "Lfixture/Users;"
        const val ORDER_STATE = "Lfixture/ListBuilder;"
        const val PAGER = "Lfixture/Pager;"
        const val CACHE = "Lcom/instagram/user/model/UserCache;"
        const val CACHE_ENTRY = "Lfixture/CacheEntry;"

        /** The binder fills a checkbox row in through [FILLER]'s `named` on a way of its own, as on 459. */
        const val CHECKBOX_APART = "apart"

        /** The same call, falling on to the plain row's filler after it. */
        const val CHECKBOX_THROUGH = "through"

        /** A way of its own through a static of [FILLER]'s that the plain row's filler never calls. */
        const val CHECKBOX_ELSEWHERE = "elsewhere"

        /**
         * The classes the patch reads, shaped as on 449: an instance `bindView(int, View, Object,
         * Object)` that loads [rowState], casts the item to a user and the row's tag to the holder,
         * and hands both to a static call that gives the holder's name line the user's name.
         */
        fun standIns(
            rowState: String = FOLLOW_ROW_STATE,
            parameters: List<String> = listOf("I", VIEW, OBJECT, OBJECT),
            branchAfter: Boolean = false,
            castsUser: Boolean = true,
            nameKey: String = "full_name",
            checksOwner: Boolean = true,
            kinds: List<String> = listOf("FOLLOWERS", FOLLOWING_KIND, "MUTUAL"),
            overwrite: String = "",
            holderPublic: Boolean = true,
            fillAnswers: String = "V",
            addsUnknown: Boolean = true,
            listAgain: String = "",
            parsedKey: String = FOLLOWED_BY,
            checksAccount: Boolean = true,
            jumpsPastCheck: Boolean = false,
            statusAgain: String = "",
            inlinedLookup: Boolean = false,
            statusLookup: Boolean = false,
            lookupAsksCache: Boolean = true,
            orderTrace: String = FOLLOW_LIST_ADDED,
            orderJump: Boolean = false,
            orderListAgain: String = "",
            orderBinderField: Boolean = true,
            /** The builder's locals; from 16 on, `this` is past v15 as on 459's arm64 386513489. */
            orderLocals: Int = 5,
            pagerParts: Boolean = true,
            listAsObject: Boolean = false,
            handsOn: List<String>? = null,
            treeFrom: String? = null,
            /** [CHECKBOX_APART], [CHECKBOX_THROUGH] or [CHECKBOX_ELSEWHERE], with [treeFrom]. */
            checkbox: String? = null,
        ): List<ClassDef> {
            // As on 459 (LX/0fzy;->A02 on 386513489), the static the filler hands the tree to takes the
            // row state too, and the binder fills a checkbox row in through it straight, with a tree
            // it asks the user for, on a way of its own unless [CHECKBOX_THROUGH].
            val namedTakes = if (checkbox != null) listOf(TREE, ROW_STATE, HOLDER) else listOf(TREE, HOLDER)
            val checkboxFill = when (checkbox) {
                null -> ""
                else -> """
                    if-nez p1, :plain
                    invoke-virtual { v0 }, $USER->tree()$TREE
                    move-result-object v2
                    invoke-static { v2, v3, v4 }, $FILLER->${if (checkbox == CHECKBOX_ELSEWHERE) "boxed" else "named"}(${namedTakes.joinToString("")})V
                    ${if (checkbox == CHECKBOX_THROUGH) "nop" else "return-void"}
                    :plain
                """
            }
            val bind = method(
                BINDER, "bindView", parameters, "V", 10,
                """
                    move-object v0, p3
                    move-object v1, p2
                    ${if (castsUser) "check-cast v0, $USER" else ""}
                    const-string v2, "$rowState"
                    move-object v3, p4
                    invoke-static { v3, v2 }, $CHECKS->notNull($OBJECT$STRING)V
                    check-cast v3, $ROW_STATE
                    invoke-virtual { v1 }, $VIEW->getTag()$OBJECT
                    move-result-object v4
                    if-eqz v4, :missing
                    check-cast v4, $HOLDER
                    ${if (branchAfter) "if-eqz v3, :after" else ""}
                    $overwrite
                    $checkboxFill
                    invoke-static { v0, v3, v4 }, $FILLER->fill($USER$ROW_STATE$HOLDER)$fillAnswers
                    ${if (fillAnswers == "V") "" else "move-result-object v5"}
                    :after
                    return-void
                    :missing
                    return-void
                """,
                static = false,
            )
            // The lines filled from the user in [user] and the holder in [holder].
            fun lines(user: String, holder: String) = """
                invoke-virtual { $user }, $USER->handle()$STRING
                move-result-object v0
                iget-object v1, $holder, $HOLDER->username:$TEXT_VIEW
                invoke-virtual { v1, v0 }, $TEXT_VIEW->setText(Ljava/lang/CharSequence;)V
                invoke-virtual { $user }, $USER->fullName()$STRING
                move-result-object v0
                iget-object v1, $holder, $HOLDER->name:$TEXT_VIEW
                invoke-virtual { v1, v0 }, $TEXT_VIEW->setText(Ljava/lang/CharSequence;)V
                return-void
            """
            val filled = listOf(USER, ROW_STATE, HOLDER)
            val fill = method(
                FILLER, "fill", filled, "V", 5,
                when {
                    treeFrom != null -> """
                        invoke-virtual { p${filled.indexOf(treeFrom)} }, $treeFrom->tree()$TREE
                        move-result-object v0
                        invoke-static { ${if (checkbox != null) "v0, p1, p2" else "v0, p2"} }, $FILLER->named(${namedTakes.joinToString("")})V
                        return-void
                    """
                    handsOn != null -> """
                        invoke-static { ${handsOn.joinToString { "p${filled.indexOf(it)}" }} }, $FILLER->named(${handsOn.joinToString("")})V
                        return-void
                    """
                    else -> lines("p0", "p2")
                },
            )
            // As on 458 (LX/0bmQ;->A01 handing its row to A02 on 386421780): the filler hands the row
            // on to another static of its class, which fills the lines in. Handed no user, it reads
            // one from nowhere. With [treeFrom], as on 459 (LX/0fzy;->A01 to A02 on 386513489), it
            // hands on a tree asked of the user (or of the row state), and the static reads the name
            // off the tree by the Java hash of its key.
            val named = when {
                treeFrom != null -> method(
                    FILLER, "named", namedTakes, "V", 2 + namedTakes.size,
                    """
                        const v0, 0x${"extra_display_name".hashCode().toString(16)}
                        invoke-interface { p0, v0 }, $TREE->name(I)$STRING
                        move-result-object v0
                        iget-object v1, p${namedTakes.indexOf(HOLDER)}, $HOLDER->name:$TEXT_VIEW
                        invoke-virtual { v1, v0 }, $TEXT_VIEW->setText(Ljava/lang/CharSequence;)V
                        return-void
                    """,
                )
                handsOn != null -> {
                    val user = if (USER in handsOn) "p${handsOn.indexOf(USER)}" else "v0"
                    method(
                        FILLER, "named", handsOn, "V", 2 + handsOn.size,
                        (if (USER in handsOn) "" else "const/4 v0, 0x0\n") + lines(user, "p${handsOn.indexOf(HOLDER)}").trimIndent(),
                    )
                }
                else -> null
            }
            val handle = getter(USER, "handle", "username")
            val fullName = getter(USER, "fullName", nameKey)
            val own = method(
                CONFIG, "own", emptyList(), "Z", 3,
                """
                    iget-object v0, p0, $CONFIG->session:$USER_SESSION
                    iget-object v1, p0, $CONFIG->data:$FOLLOW_LIST_DATA
                    iget-object v1, v1, $FOLLOW_LIST_DATA->owner:$STRING
                    invoke-static { v0, v1 }, $IDS->isSelf($USER_SESSION$STRING)Z
                    move-result v0
                    return v0
                """,
                static = false,
            )
            val isSelf = method(
                IDS, "isSelf", listOf(USER_SESSION, STRING), "Z", 3,
                """
                    ${if (checksOwner) "iget-object v0, p0, $SESSION_USER_ID" else "const/4 v0, 0x0"}
                    const/4 v0, 0x0
                    return v0
                """,
            )
            val notNull = method(CHECKS, "notNull", listOf(OBJECT, STRING), "V", 2, "return-void")
            val names = method(KIND, "<clinit>", emptyList(), "V", 1, kinds.joinToString("\n") { "const-string v0, \"$it\"" } + "\nreturn-void")
            val getUserId = method(
                USER_SESSION, "getUserId", emptyList(), STRING, 1,
                """
                    iget-object v0, p0, $SESSION_USER_ID
                    return-object v0
                """,
                static = false,
            )
            // Shaped as on 450: a page fetch asking about the rows with no cached friendship, and the
            // parser of the answer handing each status to a field parser.
            val fetch = method(
                FETCH, "invoke", emptyList(), OBJECT, 7,
                """
                    ${if (listAsObject) "iget-object v5, p0, $FETCH->list:$OBJECT\ncheck-cast v5, $LIST_STATE" else "iget-object v5, p0, $FETCH->list:$LIST_STATE"}
                    const-string v4, "$NON_RECIP_FOLLOWERS"
                    new-instance v3, Ljava/util/ArrayList;
                    invoke-direct { v3 }, Ljava/util/ArrayList;-><init>()V
                    :next
                    invoke-static { v5 }, $ROWS->next($OBJECT)$USER
                    move-result-object v1
                    if-eqz v1, :done
                    invoke-virtual { v1 }, $USER->friendship()$RELATIONSHIP
                    move-result-object v0
                    if-eqz v0, :ask
                    $listAgain
                    goto :next
                    :ask
                    ${if (addsUnknown) "invoke-virtual { v3, v1 }, Ljava/util/ArrayList;->add($OBJECT)Z" else "nop"}
                    goto :next
                    :done
                    return-object v3
                """,
                static = false,
            )
            // Shaped as on 455 (LX/0MNv;->A00 on 386113969): the status parsed first, then handed
            // with the session and the ID to the parser's own lookup, and the account it answers checked.
            val parse = if (statusLookup) method(
                PARSER, "parse", listOf(JSON, USER_SESSION, "Z"), OBJECT, 9,
                """
                    const-string v0, "$FRIENDSHIP_STATUSES"
                    move-object v5, p1
                    :next
                    invoke-static { p0 }, $JSON->key($JSON)$STRING
                    move-result-object v0
                    if-eqz v0, :done
                    iget-object v1, p0, $JSON->status:$OBJECT
                    check-cast v1, $STATUS
                    invoke-static { p0, v1, v0 }, $STATUS_FIELDS->parse($JSON$STATUS$STRING)V
                    $statusAgain
                    ${if (jumpsPastCheck) "if-nez v0, :answered" else ""}
                    sget-object v4, $PARSER->instance:$PARSER
                    invoke-virtual { v4, v5, v1, v0 }, $PARSER->lookup($USER_SESSION$STATUS$STRING)$USER
                    move-result-object v2
                    ${if (checksAccount) "if-eqz v2, :next" else ""}
                    :answered
                    invoke-static { v2, v5 }, $USERS->keep($USER$USER_SESSION)V
                    goto :next
                    :done
                    const/4 v0, 0x0
                    return-object v0
                """,
            ) else if (inlinedLookup) method(
                // Shaped as on 454: the status parsed first, then the session's cache asked for the
                // account's entry, the entry checked, and the account made from it.
                PARSER, "parse", listOf(JSON, USER_SESSION, "Z"), OBJECT, 9,
                """
                    const-string v0, "$FRIENDSHIP_STATUSES"
                    move-object v5, p1
                    :next
                    invoke-static { p0 }, $JSON->key($JSON)$STRING
                    move-result-object v0
                    if-eqz v0, :done
                    iget-object v1, p0, $JSON->status:$OBJECT
                    check-cast v1, $STATUS
                    invoke-static { p0, v1, v0 }, $STATUS_FIELDS->parse($JSON$STATUS$STRING)V
                    $statusAgain
                    invoke-static { v5 }, $CACHE->of($USER_SESSION)$CACHE
                    move-result-object v3
                    invoke-virtual { v3, v0 }, $CACHE->entry($STRING)$OBJECT
                    move-result-object v3
                    ${if (jumpsPastCheck) "if-nez v0, :answered" else ""}
                    ${if (checksAccount) "if-eqz v3, :next" else ""}
                    invoke-static { v3 }, $CACHE_ENTRY->user($OBJECT)$USER
                    move-result-object v2
                    :answered
                    invoke-static { v2, v5 }, $USERS->keep($USER$USER_SESSION)V
                    goto :next
                    :done
                    const/4 v0, 0x0
                    return-object v0
                """,
            ) else method(
                PARSER, "parse", listOf(JSON, USER_SESSION, "Z"), OBJECT, 9,
                """
                    const-string v0, "$FRIENDSHIP_STATUSES"
                    move-object v5, p1
                    :next
                    invoke-static { p0 }, $JSON->key($JSON)$STRING
                    move-result-object v0
                    if-eqz v0, :done
                    invoke-static { v5, v0 }, $USERS->lookup($USER_SESSION$STRING)$USER
                    move-result-object v2
                    ${if (jumpsPastCheck) "if-nez v0, :answered" else ""}
                    iget-object v1, p0, $JSON->status:$OBJECT
                    check-cast v1, $STATUS
                    invoke-static { p0, v1, v0 }, $STATUS_FIELDS->parse($JSON$STATUS$STRING)V
                    $statusAgain
                    ${if (checksAccount) "if-eqz v2, :next" else ""}
                    :answered
                    invoke-static { v2, v5 }, $USERS->keep($USER$USER_SESSION)V
                    goto :next
                    :done
                    const/4 v0, 0x0
                    return-object v0
                """,
            )
            val parseField = method(
                STATUS_FIELDS, "parse", listOf(JSON, STATUS, STRING), "V", 4,
                """
                    const-string v0, "$parsedKey"
                    invoke-virtual { p2, v0 }, $STRING->equals($OBJECT)Z
                    move-result v0
                    if-eqz v0, :other
                    invoke-static { p0 }, $JSON->bool($JSON)Ljava/lang/Boolean;
                    move-result-object v0
                    iput-object v0, p1, $STATUS->followedBy:Ljava/lang/Boolean;
                    return-void
                    :other
                    const-string v0, "following"
                    invoke-virtual { p2, v0 }, $STRING->equals($OBJECT)Z
                    return-void
                """,
            )
            // As LX/0MNv;->A01 on 386113969: the session's cache asked for the account's entry,
            // null when there's none, otherwise the status applied and the account made from it.
            val lookup = method(
                PARSER, "lookup", listOf(USER_SESSION, STATUS, STRING), USER, 5,
                """
                    ${if (lookupAsksCache) "invoke-static { p1 }, $CACHE->of($USER_SESSION)$CACHE" else "invoke-static { p1 }, $USERS->cache($USER_SESSION)$CACHE"}
                    move-result-object v0
                    invoke-virtual { v0, p3 }, $CACHE->entry($STRING)$OBJECT
                    move-result-object v0
                    if-eqz v0, :none
                    invoke-static { v0, p2 }, $CACHE_ENTRY->apply($OBJECT$STATUS)V
                    invoke-static { v0 }, $CACHE_ENTRY->user($OBJECT)$USER
                    move-result-object v0
                    :none
                    return-object v0
                """,
                static = false,
            )
            // Shaped as on 450: the state holder's row builder walks the accounts it has loaded, adding a row
            // for each, and names its trace once they are on screen.
            val build = method(
                ORDER_STATE, "build", listOf("Z", "Z"), "V", orderLocals + 3,
                """
                    const/4 v4, 0x0
                    ${if (orderJump) "if-nez v4, :iterate" else ""}
                    iget-object v0, p0, $ORDER_STATE->users:Ljava/util/List;
                    :iterate
                    invoke-interface { v0 }, Ljava/util/List;->iterator()Ljava/util/Iterator;
                    move-result-object v1
                    $orderListAgain
                    :each
                    invoke-interface { v1 }, Ljava/util/Iterator;->hasNext()Z
                    move-result v2
                    if-eqz v2, :done
                    invoke-interface { v1 }, Ljava/util/Iterator;->next()Ljava/lang/Object;
                    move-result-object v3
                    goto :each
                    :done
                    invoke-interface { v0 }, Ljava/util/List;->isEmpty()Z
                    move-result v2
                    if-nez v2, :skip
                    const-string v3, "$orderTrace"
                    :skip
                    ${if (pagerParts) "iget-object v4, p0, $ORDER_STATE->pager:$PAGER" else ""}
                    ${if (pagerParts) "invoke-interface { v4 }, $PAGER->hasMore()Z" else ""}
                    return-void
                """,
                static = false,
            )
            // Recent unfollowers (#208): the builder's pager and owner, and the user's count and username by their keys' hashes.
            val pagerMethods = listOf(IS_LOADING, "hasMore").map {
                ImmutableMethod(PAGER, it, emptyList(), "Z", AccessFlags.PUBLIC.value or AccessFlags.ABSTRACT.value, null, null, null)
            }
            fun keyed(name: String, key: String, returns: String) = method(
                USER, name, emptyList(), returns, 2,
                """
                    const v0, ${key.hashCode()}
                    const/4 v0, 0x0
                    return-object v0
                """,
                static = false,
            )
            return listOf(
                classOf(
                    ORDER_STATE,
                    listOf(field(ORDER_STATE, "users", "Ljava/util/List;")) +
                        (if (orderBinderField) listOf(field(ORDER_STATE, "binder", BINDER)) else emptyList()) +
                        (if (pagerParts) listOf(field(ORDER_STATE, "pager", PAGER), field(ORDER_STATE, "owner", USER)) else emptyList()),
                    listOf(build),
                ),
                ImmutableClassDef(
                    PAGER, AccessFlags.PUBLIC.value or AccessFlags.INTERFACE.value or AccessFlags.ABSTRACT.value, OBJECT,
                    null, null, null, null, pagerMethods,
                ),
                classOf(FETCH, listOf(field(FETCH, "list", if (listAsObject) OBJECT else LIST_STATE)), listOf(fetch)),
                classOf(LIST_STATE, listOf(field(LIST_STATE, "data", FOLLOW_LIST_DATA), field(LIST_STATE, "session", USER_SESSION)), emptyList()),
                classOf(
                    PARSER,
                    listOf(ImmutableField(PARSER, "instance", PARSER, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value, null, null, null)),
                    listOf(parse, lookup),
                ),
                classOf(STATUS_FIELDS, emptyList(), listOf(parseField)),
                classOf(STATUS, listOf(field(STATUS, "followedBy", "Ljava/lang/Boolean;"), field(STATUS, "following", "Z")), emptyList()),
                classOf(BINDER, listOf(field(BINDER, "config", CONFIG), field(BINDER, "session", USER_SESSION), field(BINDER, "position", "I")), listOf(bind)),
                classOf(FILLER, emptyList(), listOfNotNull(fill, named)),
                classOf(HOLDER, listOf(field(HOLDER, "username", TEXT_VIEW), field(HOLDER, "name", TEXT_VIEW)), emptyList(), public = holderPublic),
                classOf(ROW_STATE, emptyList(), emptyList()),
                classOf(CONFIG, listOf(field(CONFIG, "data", FOLLOW_LIST_DATA), field(CONFIG, "session", USER_SESSION)), listOf(own)),
                classOf(
                    FOLLOW_LIST_DATA,
                    listOf(field(FOLLOW_LIST_DATA, "kind", KIND), field(FOLLOW_LIST_DATA, "owner", STRING), field(FOLLOW_LIST_DATA, "group", STRING)),
                    emptyList(),
                ),
                ImmutableClassDef(
                    KIND, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value or AccessFlags.ENUM.value, "Ljava/lang/Enum;",
                    null, null, null, null, listOf(names),
                ),
                classOf(IDS, emptyList(), listOf(isSelf)),
                classOf(CHECKS, emptyList(), listOf(notNull)),
                classOf(
                    USER, emptyList(),
                    listOf(
                        handle, fullName, keyed("count", FOLLOWER_COUNT, "Ljava/lang/Integer;"), keyed("login", USERNAME, STRING),
                        keyed("following", FOLLOWING_COUNT, "Ljava/lang/Integer;"), keyed("locked", IS_PRIVATE, "Ljava/lang/Boolean;"),
                    ),
                ),
                classOf(USER_SESSION, listOf(field(USER_SESSION, "userId", STRING)), listOf(getUserId)),
                ExtensionDex.classDef(FOLLOWING_LIST),
                ExtensionDex.classDef(UNFOLLOWERS),
            )
        }

        /** [classDef] under another name, its members moved with it. */
        fun copyOf(classDef: ClassDef, type: String): ClassDef = ImmutableClassDef(
            type, classDef.accessFlags, classDef.superclass, classDef.interfaces, null, null,
            classDef.fields.map { ImmutableField(type, it.name, it.type, it.accessFlags, null, null, null) },
            classDef.methods.map {
                ImmutableMethod(type, it.name, it.parameters, it.returnType, it.accessFlags, null, null, it.implementation)
            },
        )

        private fun getter(type: String, name: String, key: String) = method(
            type, name, emptyList(), STRING, 2,
            """
                const-string v0, "$key"
                const/4 v0, 0x0
                return-object v0
            """,
            static = false,
        )

        private fun method(
            type: String, name: String, parameters: List<String>, returns: String, registers: Int, body: String,
            static: Boolean = true,
        ): Method {
            val flags = AccessFlags.PUBLIC.value or (if (static) AccessFlags.STATIC.value else AccessFlags.FINAL.value)
            return ImmutableMethod.of(
                MutableMethod(
                    ImmutableMethod(
                        type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
                        ImmutableMethodImplementation(registers, emptyList(), null, null),
                    ),
                ).apply { addInstructionsWithLabels(0, body.trimIndent()) },
            )
        }

        private fun field(type: String, name: String, of: String) =
            ImmutableField(type, name, of, AccessFlags.PUBLIC.value, null, null, null)

        private fun classOf(type: String, fields: List<ImmutableField>, methods: List<Method>, public: Boolean = true): ClassDef = ImmutableClassDef(
            type, (if (public) AccessFlags.PUBLIC.value else 0) or AccessFlags.FINAL.value, "Ljava/lang/Object;",
            null, null, null, fields, methods,
        )
    }
}
