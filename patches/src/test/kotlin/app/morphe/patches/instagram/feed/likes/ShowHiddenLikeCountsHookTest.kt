/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.likes

import app.morphe.ExtensionDex
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.util.namedRegisters
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction12x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction31i
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import app.morphe.patches.instagram.misc.extension.NAMED_MEDIA as POST_MODEL

class ShowHiddenLikeCountsHookTest {
    // Its switch starts off, so simple mode picks it (DefaultSelectionPolicyTest).
    @Test fun simpleModePicksThePatchSinceItsSwitchStartsOff() {
        assertTrue(showHiddenLikeCountsPatch.default)
    }

    @Test fun theKeysAreTheFieldNamesHashes() {
        assertEquals(-1301662067, LIKES_HIDDEN_KEY)
        assertEquals(-792455577, LIKE_COUNT_KEY)
        assertEquals("the extension reads the flag by the same key", LIKES_HIDDEN_KEY,
            ExtensionDex.intConstant(HIDDEN_LIKE_COUNTS, "LIKES_HIDDEN_KEY"))
    }

    @Test fun theFlagAndTheCountGoThroughTheExtensionAndNothingElseChanges() {
        val input = LikeFixture.classes()
        val context = PatchContexts.of(input)
        val before = input.associate { it.type to snapshot(it.methods) }
        context.applyHiddenLikeCounts(context.findHiddenLikeCounts())

        assertDecisionHook(context.mutableClassDefBy(LikeFixture.DECIDER).methods.single(), LikeFixture.decider().code())
        assertCountHook(context.mutableClassDefBy(LikeFixture.COUNTER).methods.single(), LikeFixture.counter().code(), 8, 2, 0)
        assertStub(context.mutableClassDefBy(HIDDEN_LIKE_COUNTS).methods.single { it.name == TREE_FLAG_STUB },
            "${LikeFixture.TREE}->CtD(I)Ljava/lang/Boolean;")
        assertStub(context.mutableClassDefBy(HIDDEN_LIKE_COUNTS).methods.single { it.name == TREE_COUNT_STUB },
            "${LikeFixture.TREE}->CtN(I)Ljava/lang/Integer;")
        assertStub(context.mutableClassDefBy(HIDDEN_LIKE_COUNTS).methods.single { it.name == TREE_CHILD_STUB },
            "${LikeFixture.TREE}->CtQ(I)${LikeFixture.TREE}")
        assertStub(context.mutableClassDefBy(HIDDEN_LIKE_COUNTS).methods.single { it.name == TREE_TEXT_STUB },
            "${LikeFixture.TREE}->DF9(I)Ljava/lang/String;")
        val rows = context.mutableClassDefBy(LikeFixture.ROWS).methods.sortedBy { it.name }
        assertEquals(3, rows.size)
        val originals = LikeFixture.rows().methods.sortedBy { it.name }
        rows.zip(originals).forEach { (row, original) -> assertRowHook(row, original.code(), 2, 2, 0) }
        for (candidate in input.filter {
            it.type != LikeFixture.DECIDER && it.type != LikeFixture.COUNTER && it.type != LikeFixture.ROWS && it.type != HIDDEN_LIKE_COUNTS
        }) {
            assertEquals("${candidate.type} changed", before[candidate.type], snapshot(context.mutableClassDefBy(candidate.type).methods))
        }
    }

    @Test fun everyRowIsHookedOnceWithItsOwnTreeAndFlag() {
        val context = PatchContexts.of(LikeFixture.classes())
        val anchors = context.findHiddenLikeCounts()
        assertEquals(3, anchors.rows.size)
        assertEquals(listOf(2), anchors.rows.map { it.at }.distinct())
        assertEquals("${LikeFixture.TREE}->CtN(I)Ljava/lang/Integer;", anchors.countRead.toString())
    }

    /** The facepile's way: the key loaded once at the top of the method, and the flag read much later. */
    @Test fun aFlagReadWithItsKeyLoadedEarlierIsAHookedRowToo() {
        val input = LikeFixture.classes() + LikeFixture.facepile()
        val context = PatchContexts.of(input)
        val anchors = context.findHiddenLikeCounts()
        assertEquals(4, anchors.rows.size)
        val row = anchors.rows.single { it.method.definingClass == LikeFixture.FACEPILE }
        val original = LikeFixture.facepile().methods.single().code()
        assertEquals(listOf(7, 3, 1), listOf(row.at, row.tree, row.flag))
        context.applyHiddenLikeCounts(anchors)
        assertRowHook(context.mutableClassDefBy(LikeFixture.FACEPILE).methods.single(), original, row.at, row.tree, row.flag)
    }

    /**
     * 457's armeabi-v7a banner row: the read moved into a static helper comparing it with Boolean.TRUE,
     * the answer a boolean, which the hook boxes into a free local for the extension.
     */
    @Test fun aFlagReadOutlinedIntoAHelperIsBoxedForTheExtension() {
        val input = LikeFixture.classes() + LikeFixture.banner() + LikeFixture.helpers()
        val context = PatchContexts.of(input)
        val anchors = context.findHiddenLikeCounts()
        assertEquals(4, anchors.rows.size)
        val row = anchors.rows.single { it.method.definingClass == LikeFixture.BANNER }
        assertEquals("the kept answer, the tree, the boolean and the free local", listOf(5, 4, 3, 0), listOf(row.at, row.tree, row.flag, row.box))
        assertEquals("the other rows keep a Boolean", listOf(null), anchors.rows.filter { it !== row }.map { it.box }.distinct())
        val original = LikeFixture.banner().methods.single().code()
        context.applyHiddenLikeCounts(anchors)
        assertBoxedRowHook(context.mutableClassDefBy(LikeFixture.BANNER).methods.single(), original, row.at, row.tree, row.flag, row.box!!)
        assertEquals("the helper is Instagram's to keep", snapshot(LikeFixture.helpers().methods),
            snapshot(context.mutableClassDefBy(LikeFixture.HELPERS).methods))
    }

    /** A helper compared with anything but Boolean.TRUE, or doing more than the read, doesn't answer the flag. */
    @Test fun anOutlinedReadComparedWithFalseOrAHelperDoingMoreIsNoRow() {
        for (input in listOf(
            LikeFixture.classes() + LikeFixture.banner(comparand = 0) + LikeFixture.helpers(),
            LikeFixture.classes() + LikeFixture.banner() + LikeFixture.helpers(more = true),
        )) {
            assertEquals(3, PatchContexts.of(input).findHiddenLikeCounts().rows.size)
        }
    }

    /** 458's like row binder (03Ok.A01) asks the decider 74 instructions after its read, and is a row all the same. */
    @Test fun aRowAskingTheDeciderFarAfterItsReadIsHooked() {
        val input = LikeFixture.classes() + LikeFixture.binder()
        val context = PatchContexts.of(input)
        val anchors = context.findHiddenLikeCounts()
        assertEquals(4, anchors.rows.size)
        val row = anchors.rows.single { it.method.definingClass == LikeFixture.BINDER }
        assertEquals("the kept answer, the tree and the flag", listOf(2, 3, 1), listOf(row.at, row.tree, row.flag))
        val original = LikeFixture.binder().methods.single().code()
        context.applyHiddenLikeCounts(anchors)
        assertRowHook(context.mutableClassDefBy(LikeFixture.BINDER).methods.single(), original, row.at, row.tree, row.flag)
    }

    /** A decider call 100 instructions past the read is too far to be that read's answer. */
    @Test fun aDeciderCallOutOfReachIsNoRow() {
        assertEquals(3, PatchContexts.of(LikeFixture.classes() + LikeFixture.binder(gap = 100)).findHiddenLikeCounts().rows.size)
    }

    /**
     * 458's like count model (0D7V.A01): the read moved into a static (tree, int, boolean) helper
     * given the key and true (001N.A1Y), the answer a boolean, which the hook boxes for the extension.
     */
    @Test fun aFlagReadOutlinedIntoAKeyFirstHelperIsBoxedForTheExtension() {
        val input = LikeFixture.classes() + LikeFixture.countModel() + LikeFixture.outlined()
        val context = PatchContexts.of(input)
        val anchors = context.findHiddenLikeCounts()
        assertEquals(4, anchors.rows.size)
        val row = anchors.rows.single { it.method.definingClass == LikeFixture.COUNT_MODEL }
        assertEquals("the kept answer, the tree, the boolean and the free local", listOf(7, 4, 3, 0), listOf(row.at, row.tree, row.flag, row.box))
        val original = LikeFixture.countModel().methods.single().code()
        context.applyHiddenLikeCounts(anchors)
        assertBoxedRowHook(context.mutableClassDefBy(LikeFixture.COUNT_MODEL).methods.single(), original, row.at, row.tree, row.flag, row.box!!)
        assertEquals("the helper is Instagram's to keep", snapshot(LikeFixture.outlined().methods),
            snapshot(context.mutableClassDefBy(LikeFixture.OUTLINED).methods))
    }

    /**
     * 459's like count model (LX/0Ao7;->A02 on 386513489): the tree read out of a field into v1, the
     * flag kept over it in v1, so the hook reads the tree again into a free local for the extension.
     */
    @Test fun aRowKeepingTheFlagOverItsTreeReadsTheTreeAgain() {
        val input = LikeFixture.classes() + LikeFixture.ownTreeModel()
        val context = PatchContexts.of(input)
        val anchors = context.findHiddenLikeCounts()
        assertEquals(4, anchors.rows.size)
        val row = anchors.rows.single { it.method.definingClass == LikeFixture.OWN_TREE_MODEL }
        assertEquals("the kept answer, the free local and the flag", listOf(3, 0, 1), listOf(row.at, row.tree, row.flag))
        assertEquals("the tree's owner and field", 4 to "${LikeFixture.HOLDER}->A01:${LikeFixture.TREE}",
            row.treeField?.let { it.owner to it.field.toString() })
        assertEquals("the other rows keep their tree", listOf(null), anchors.rows.filter { it !== row }.map { it.treeField }.distinct())
        val original = LikeFixture.ownTreeModel().methods.single().code()
        context.applyHiddenLikeCounts(anchors)
        assertRowHook(context.mutableClassDefBy(LikeFixture.OWN_TREE_MODEL).methods.single(), original, row.at, row.tree, row.flag, row.treeField)
    }

    /** A row keeping the flag over a tree it didn't just read out of a field has no tree left to hand on. */
    @Test fun aRowKeepingTheFlagOverATreeItWasHandedIsRefused() = refuses("reads the flag over its own data tree",
        LikeFixture.classes() + LikeFixture.ownTreeModel(fromField = false))

    /** Nor does one whose field's owner is written again before the flag's read. */
    @Test fun aRowWritingTheTreesOwnerBeforeTheFlagIsRefused() = refuses("reads the flag over its own data tree",
        LikeFixture.classes() + LikeFixture.ownTreeModel(ownerSpoiled = true))

    /** The key-first helper given false, or doing more than the read, doesn't answer the flag. */
    @Test fun aKeyFirstHelperGivenFalseOrDoingMoreIsNoRow() {
        for (input in listOf(
            LikeFixture.classes() + LikeFixture.countModel(comparand = 0) + LikeFixture.outlined(),
            LikeFixture.classes() + LikeFixture.countModel() + LikeFixture.outlined(more = true),
        )) {
            assertEquals(3, PatchContexts.of(input).findHiddenLikeCounts().rows.size)
        }
    }

    /** A key register written twice is no proof of which key the read uses, so the read is not a row. */
    @Test fun aKeyRegisterWrittenAgainIsNotAFlagRead() {
        val anchors = PatchContexts.of(LikeFixture.classes() + LikeFixture.facepile(rewritten = true)).findHiddenLikeCounts()
        assertEquals(3, anchors.rows.size)
    }

    @Test fun thePosterIsReadWithTheRowsOwnCallsAndTheDeciderTakesItsId() {
        val anchors = PatchContexts.of(LikeFixture.classes()).findHiddenLikeCounts()
        assertEquals("${LikeFixture.TREE}->CtQ(I)${LikeFixture.TREE}", anchors.childRead.toString())
        assertEquals("${LikeFixture.TREE}->DF9(I)Ljava/lang/String;", anchors.textRead.toString())
        assertEquals("the poster's id, then the flag", listOf(3, 4), listOf(anchors.poster, anchors.flag))
        assertEquals("user".hashCode(), POSTER_KEY)
        assertEquals("id".hashCode(), ID_KEY)
        assertEquals("the extension reads the poster by the same key", POSTER_KEY, ExtensionDex.intConstant(HIDDEN_LIKE_COUNTS, "USER_KEY"))
        assertEquals("the extension reads the id by the same key", ID_KEY, ExtensionDex.intConstant(HIDDEN_LIKE_COUNTS, "ID_KEY"))
    }

    @Test fun noPosterReadIsRefused() = refuses("read a post's poster with one call on ${LikeFixture.TREE}, found 0",
        LikeFixture.classes().map { if (it.type == LikeFixture.POSTERS) LikeFixture.posters(poster = false) else it })
    @Test fun noPosterIdReadIsRefused() = refuses("read a poster's id with one call on ${LikeFixture.TREE}, found 0",
        LikeFixture.classes().map { if (it.type == LikeFixture.POSTERS) LikeFixture.posters(id = false) else it })
    @Test fun twoPosterReadsAreRefusedRatherThanGuessed() = refuses("read a post's poster with one call on ${LikeFixture.TREE}, found 2",
        LikeFixture.classes().map { if (it.type == LikeFixture.POSTERS) LikeFixture.posters(otherPoster = true) else it })
    @Test fun aMissingExtensionIsRefused() = refuses("the extension has no $HIDDEN_LIKE_COUNTS",
        LikeFixture.classes().filter { it.type != HIDDEN_LIKE_COUNTS })
    @Test fun aPostModelWithoutTheCountGetterIsRefused() = refuses("for $LIKE_COUNT_FIELD",
        LikeFixture.classes().map { if (it.type == POST_MODEL) LikeFixture.post(countGetter = false) else it })
    @Test fun noLikeCountReaderIsRefused() = refuses("found none",
        LikeFixture.classes().map { if (it.type == POST_MODEL) LikeFixture.post(callsCounter = false) else it })
    @Test fun tooFewRowsAreRefused() = refuses("only 2 like rows ask",
        LikeFixture.classes().map { if (it.type == LikeFixture.ROWS) LikeFixture.rows(count = 2) else it })
    @Test fun rowsAskingTwoDecidersAreRefused() = refuses("ask one method whether to hide the count, found 2",
        LikeFixture.classes().map { if (it.type == LikeFixture.ROWS) LikeFixture.rows(otherDecider = true) else it })
    @Test fun aDeciderTestingSomethingElseFirstIsRefused() = refuses("doesn't test the flag",
        LikeFixture.classes().map { if (it.type == LikeFixture.DECIDER) LikeFixture.deciderClass(tested = 3) else it })
    @Test fun aDeciderAnsweringShownForTheFlagIsRefused() = refuses("doesn't answer hidden at once",
        LikeFixture.classes().map { if (it.type == LikeFixture.DECIDER) LikeFixture.deciderClass(answer = 0) else it })
    @Test fun aBranchLandingAfterTheCountReadIsRefused() = refuses("lands right after its like count read",
        LikeFixture.classes().map { if (it.type == LikeFixture.COUNTER) LikeFixture.counterClass(branchAfterRead = true) else it })
    @Test fun aBranchLandingAfterARowsFlagReadIsRefused() = refuses("lands right after its flag read",
        LikeFixture.classes().map { if (it.type == LikeFixture.ROWS) LikeFixture.rows(branchAfterRead = true) else it })
    @Test fun aCounterWithoutABooleanReadIsRefused() = refuses("makes 0 kinds of boolean read",
        LikeFixture.classes().map { if (it.type == LikeFixture.COUNTER) LikeFixture.counterClass(flagRead = false) else it })

    /** Refused for [reason], with every class as it was. */
    private fun refuses(reason: String, input: List<ClassDef>) {
        val context = PatchContexts.of(input)
        val before = input.associate { it.type to snapshot(it.methods) }
        val refusal = assertThrows(PatchException::class.java) { context.applyHiddenLikeCounts(context.findHiddenLikeCounts()) }
        assertTrue(refusal.message, refusal.message!!.startsWith("$HIDDEN_LIKE_COUNTS_PATCH: ") && reason in refusal.message!!)
        input.forEach { assertEquals("${it.type} was edited before refusal", before[it.type], snapshot(context.mutableClassDefBy(it.type).methods)) }
    }

    companion object {
        /** The flag goes through the extension as an int and comes back in its own register, then [original] runs as it was. */
        internal fun assertDecisionHook(method: Method, original: List<Instruction>, flag: Int = method.implementation!!.registerCount - 1) {
            val code = method.code()
            assertEquals(1, code.count { it.reference() == HIDDEN_DECISION })
            assertEquals(listOf(Opcode.INVOKE_STATIC_RANGE, Opcode.MOVE_RESULT), code.take(2).map { it.opcode })
            assertEquals(HIDDEN_DECISION, code[0].reference())
            assertEquals("the hook reads the poster's id and the flag", listOf(flag - 1, flag), code[0].namedRegisters())
            assertEquals("the answer goes back in the flag", listOf(flag), code[1].namedRegisters())
            assertEquals("two instructions come in front, nothing else", original.size + 2, code.size)
            assertEquals(original.map { it.shape() }, code.drop(2).map { it.shape() })
        }

        private fun List<Instruction>.withoutNops() = filter { it.opcode != Opcode.NOP }

        /**
         * The reader hands its tree and the count it read to the extension right after the read, at
         * [countAt] + 1, and nothing else changes.
         */
        internal fun assertCountHook(method: Method, original: List<Instruction>, countAt: Int, tree: Int, count: Int) {
            val code = method.code()
            assertEquals(1, code.count { it.reference() == SAW_LIKE_COUNT })
            assertEquals(Opcode.MOVE_RESULT_OBJECT, code[countAt].opcode)
            assertEquals(listOf(count), code[countAt].namedRegisters())
            assertEquals(LIKE_COUNT_KEY, (code[countAt - 2] as NarrowLiteralInstruction).narrowLiteral)
            assertEquals(Opcode.INVOKE_STATIC, code[countAt + 1].opcode)
            assertEquals(SAW_LIKE_COUNT, code[countAt + 1].reference())
            assertEquals("the tree and the count", listOf(tree, count), code[countAt + 1].namedRegisters())
            // Dex alignment may add or drop a nop around a switch payload when an odd-sized call goes in.
            assertEquals(original.withoutNops().size + 1, code.withoutNops().size)
            assertEquals(original.withoutNops().map { it.shape() }, (code.take(countAt + 1) + code.drop(countAt + 2)).withoutNops().map { it.shape() })
        }

        /**
         * The row hands its tree and the flag it just read to the extension right after keeping it,
         * at [flagAt] + 1, and nothing else changes. With [treeField] it reads the tree out of that
         * field into [tree] first.
         */
        internal fun assertRowHook(method: Method, original: List<Instruction>, flagAt: Int, tree: Int, flag: Int, treeField: TreeField? = null) {
            val code = method.code()
            val added = if (treeField == null) 1 else 2
            assertEquals(1, code.count { it.reference() == ROW_READ })
            assertEquals(Opcode.MOVE_RESULT_OBJECT, code[flagAt].opcode)
            assertEquals(listOf(flag), code[flagAt].namedRegisters())
            if (treeField != null) {
                assertEquals(Opcode.IGET_OBJECT, code[flagAt + 1].opcode)
                assertEquals("the tree read again", listOf(tree, treeField.owner), code[flagAt + 1].namedRegisters())
                assertEquals(treeField.field.toString(), code[flagAt + 1].reference())
            }
            assertEquals(Opcode.INVOKE_STATIC, code[flagAt + added].opcode)
            assertEquals(ROW_READ, code[flagAt + added].reference())
            assertEquals("the tree and the flag", listOf(tree, flag), code[flagAt + added].namedRegisters())
            // Dex alignment may add or drop a nop around a switch payload when an odd-sized call goes in.
            assertEquals(original.withoutNops().size + added, code.withoutNops().size)
            assertEquals(original.withoutNops().map { it.shape() }, (code.take(flagAt + 1) + code.drop(flagAt + 1 + added)).withoutNops().map { it.shape() })
        }

        /**
         * The outlined row boxes the boolean it kept at [flagAt] into [box], then hands its tree and
         * that to the extension, and nothing else changes.
         */
        internal fun assertBoxedRowHook(method: Method, original: List<Instruction>, flagAt: Int, tree: Int, flag: Int, box: Int) {
            val code = method.code()
            assertEquals(1, code.count { it.reference() == ROW_READ })
            assertEquals(Opcode.MOVE_RESULT, code[flagAt].opcode)
            assertEquals(listOf(flag), code[flagAt].namedRegisters())
            assertEquals(listOf(Opcode.INVOKE_STATIC_RANGE, Opcode.MOVE_RESULT_OBJECT, Opcode.INVOKE_STATIC),
                code.subList(flagAt + 1, flagAt + 4).map { it.opcode })
            assertEquals(BOX_BOOLEAN, code[flagAt + 1].reference())
            assertEquals("the boolean is boxed", listOf(flag), code[flagAt + 1].namedRegisters())
            assertEquals("into the free local", listOf(box), code[flagAt + 2].namedRegisters())
            assertEquals(ROW_READ, code[flagAt + 3].reference())
            assertEquals("the tree and the boxed flag", listOf(tree, box), code[flagAt + 3].namedRegisters())
            assertEquals(original.withoutNops().size + 3, code.withoutNops().size)
            assertEquals(original.withoutNops().map { it.shape() }, (code.take(flagAt + 1) + code.drop(flagAt + 4)).withoutNops().map { it.shape() })
        }

        /** The stub reads the flag off the tree it's given, by the key it's given, with [read]. */
        internal fun assertStub(method: Method, read: String) {
            val code = method.code()
            assertEquals(listOf(Opcode.CHECK_CAST, Opcode.INVOKE_INTERFACE, Opcode.MOVE_RESULT_OBJECT, Opcode.RETURN_OBJECT),
                code.take(4).map { it.opcode })
            val p0 = method.implementation!!.registerCount - 2
            assertEquals(read.substringBefore("->"), code[0].reference())
            assertEquals(listOf(p0), code[0].namedRegisters())
            assertEquals(read, code[1].reference())
            assertEquals("the tree and the key", listOf(p0, p0 + 1), code[1].namedRegisters())
            assertEquals(listOf(p0), code[2].namedRegisters())
            assertEquals(listOf(p0), code[3].namedRegisters())
        }

        internal fun snapshot(methods: Iterable<Method>) = methods.map { method -> method.toString() to method.code().map { it.shape() } }

        internal fun Method.code() = implementation?.instructions?.toList().orEmpty()
        internal fun Instruction.reference() = (this as? ReferenceInstruction)?.reference?.toString()
        private fun Instruction.shape() = Triple(opcode, reference(), namedRegisters())
    }
}

/**
 * Stand-ins in 450's shapes: the post model's getters, three like rows asking the decider after
 * reading the flag, the decider, and the like count reader. The extension is the real one.
 */
internal object LikeFixture {
    const val TREE = "Lfixture/Tree;"
    const val ROWS = "Lfixture/LikeRows;"
    const val DECIDER = "Lfixture/LikeDecider;"
    const val COUNTER = "Lfixture/LikeCounter;"
    const val POSTERS = "Lfixture/LikePosters;"
    const val FACEPILE = "Lfixture/LikeFacepile;"
    const val BANNER = "Lfixture/LikeBanner;"
    const val HELPERS = "Lfixture/LikeHelpers;"
    const val BINDER = "Lfixture/LikeBinder;"
    const val COUNT_MODEL = "Lfixture/LikeCountModel;"
    const val OUTLINED = "Lfixture/Outlined;"
    const val OWN_TREE_MODEL = "Lfixture/OwnTreeModel;"
    const val HOLDER = "Lfixture/Holder;"
    private const val SELF = "Lfixture/Self;"
    private const val OBJECT = "Ljava/lang/Object;"
    private const val BOOLEAN = "Ljava/lang/Boolean;"
    private const val INTEGER = "Ljava/lang/Integer;"
    private const val SESSION = "Lcom/instagram/common/session/UserSession;"
    private const val STRING = "Ljava/lang/String;"
    private val DECIDE = listOf(SESSION, STRING, "Z")
    private val flagRead = ImmutableMethodReference(TREE, "CtD", listOf("I"), BOOLEAN)
    private val countRead = ImmutableMethodReference(TREE, "CtN", listOf("I"), INTEGER)

    fun classes(): List<ClassDef> = listOf(post(), rows(), deciderClass(), counterClass(), posters(), ExtensionDex.classDef(HIDDEN_LIKE_COUNTS))

    /**
     * A like row's way to the poster's id, as 450's rows read it: the flag of the post's data, then
     * its `user` through the interface's tree call and that tree's `id` through its string call.
     * Asks no decider, so it isn't a row of its own. [otherPoster] adds a second, different call
     * for the poster.
     */
    fun posters(poster: Boolean = true, id: Boolean = true, otherPoster: Boolean = false): ClassDef {
        val child = ImmutableMethodReference(TREE, "CtQ", listOf("I"), TREE)
        val otherChild = ImmutableMethodReference(TREE, "GgL", listOf("I"), TREE)
        val text = ImmutableMethodReference(TREE, "DF9", listOf("I"), STRING)
        val code = mutableListOf<Instruction>(
            ImmutableInstruction31i(Opcode.CONST, 0, LIKES_HIDDEN_KEY),
            ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 3, 0, 0, 0, 0, flagRead),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
            ImmutableInstruction31i(Opcode.CONST, 0, POSTER_KEY),
            ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 3, 0, 0, 0, 0, if (poster) child else flagRead),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
        )
        if (otherPoster) code += listOf(
            ImmutableInstruction31i(Opcode.CONST, 0, POSTER_KEY),
            ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 3, 0, 0, 0, 0, otherChild),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
        )
        code += listOf(
            ImmutableInstruction31i(Opcode.CONST, 0, ID_KEY),
            ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 1, 0, 0, 0, 0, if (id) text else countRead),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
        )
        return clazz(POSTERS, listOf(method(POSTERS, "posterId", listOf(TREE), OBJECT, 4, code, AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)))
    }

    /** The post model: a getter for each field, holding its key, and the like count getter calling the reader. */
    fun post(countGetter: Boolean = true, callsCounter: Boolean = true): ClassDef {
        fun getter(name: String, key: Int, read: ImmutableMethodReference, returns: String) = method(POST_MODEL, name, emptyList(), returns, 2, listOf(
            ImmutableInstruction31i(Opcode.CONST, 0, key),
            ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 1, 0, 0, 0, 0, read),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
        ), AccessFlags.PUBLIC.value)
        val methods = mutableListOf(getter("A4G", LIKES_HIDDEN_KEY, flagRead, BOOLEAN))
        if (countGetter) methods += getter("A6J", LIKE_COUNT_KEY, countRead, INTEGER)
        methods += method(POST_MODEL, "A0B", emptyList(), "I", 2, if (callsCounter) listOf(
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 1, 0, 0, 0, 0, ImmutableMethodReference(COUNTER, "A00", listOf(HOLDER), "I")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
            ImmutableInstruction11x(Opcode.RETURN, 0),
        ) else listOf(
            ImmutableInstruction11n(Opcode.CONST_4, 0, 0),
            ImmutableInstruction11x(Opcode.RETURN, 0),
        ), AccessFlags.PUBLIC.value)
        return clazz(POST_MODEL, methods)
    }

    /** [count] like rows, each reading the flag off the tree it's given and asking the decider with it. */
    fun rows(count: Int = 3, otherDecider: Boolean = false, branchAfterRead: Boolean = false): ClassDef = clazz(ROWS, (0 until count).map { index ->
        val decider = if (otherDecider && index == 0) "Lfixture/OtherDecider;" else DECIDER
        method(ROWS, "row$index", listOf(TREE, SESSION, STRING), "Z", 5, (if (branchAfterRead && index == 0) listOf(
            ImmutableInstruction21t(Opcode.IF_EQZ, 3, 9),
        ) else emptyList()) + listOf(
            ImmutableInstruction31i(Opcode.CONST, 0, LIKES_HIDDEN_KEY),
            ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 2, 0, 0, 0, 0, flagRead),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 0, 0, 0, 0, 0, ImmutableMethodReference(BOOLEAN, "booleanValue", emptyList(), "Z")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 4, 1, 3, 4, 0, 0, ImmutableMethodReference(decider, "A06", DECIDE, "Z")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
            ImmutableInstruction11x(Opcode.RETURN, 0),
        ), AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)
    })

    /**
     * A like row that loads the flag's key once at the top and reads the flag after other work, as
     * the facepile's reader does. [rewritten] loads another value into the key's register in between.
     */
    fun facepile(rewritten: Boolean = false): ClassDef {
        val code = listOf<Instruction>(
            ImmutableInstruction31i(Opcode.CONST, 0, LIKES_HIDDEN_KEY),
            ImmutableInstruction11n(Opcode.CONST_4, 1, 0),
            ImmutableInstruction11n(Opcode.CONST_4, 2, 1),
            ImmutableInstruction11n(Opcode.CONST_4, 1, 2),
            ImmutableInstruction11n(Opcode.CONST_4, 2, 3),
            if (rewritten) ImmutableInstruction31i(Opcode.CONST, 0, 77) else ImmutableInstruction11n(Opcode.CONST_4, 1, 4),
            ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 3, 0, 0, 0, 0, flagRead),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 1, 0, 0, 0, 0, ImmutableMethodReference(BOOLEAN, "booleanValue", emptyList(), "Z")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 1),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 4, 2, 4, 5, 1, 0, ImmutableMethodReference(DECIDER, "A06", DECIDE, "Z")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
            ImmutableInstruction11x(Opcode.RETURN, 0),
        )
        return clazz(FACEPILE, listOf(method(FACEPILE, "facepile", listOf(TREE, SESSION, STRING), "Z", 6, code,
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)))
    }

    /**
     * 457's armeabi-v7a banner row: Boolean.valueOf([comparand]) into v2, the key into v0, the tree
     * (p0, v4) handed to [HELPERS]' A0m, its boolean kept in v3 at instruction 5, then the decider.
     */
    fun banner(comparand: Int = 1): ClassDef = clazz(BANNER, listOf(method(BANNER, "banner", listOf(TREE, SESSION, STRING), "Z", 7, listOf(
        ImmutableInstruction11n(Opcode.CONST_4, 1, comparand),
        ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 1, 0, 0, 0, 0, ImmutableMethodReference(BOOLEAN, "valueOf", listOf("Z"), BOOLEAN)),
        ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 2),
        ImmutableInstruction31i(Opcode.CONST, 0, LIKES_HIDDEN_KEY),
        ImmutableInstruction35c(Opcode.INVOKE_STATIC, 3, 4, 2, 0, 0, 0, ImmutableMethodReference(HELPERS, "A0m", listOf(TREE, OBJECT, "I"), "Z")),
        ImmutableInstruction11x(Opcode.MOVE_RESULT, 3),
        ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 4, 4, 5, 6, 3, 0, ImmutableMethodReference(DECIDER, "A06", DECIDE, "Z")),
        ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
        ImmutableInstruction11x(Opcode.RETURN, 0),
    ), AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)))

    /**
     * 457's armeabi-v7a 0124.A0m: reads its int's key off the tree and answers whether its object
     * equals that. [more] makes it read the key twice.
     */
    fun helpers(more: Boolean = false): ClassDef {
        val read = listOf(
            ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 0, 2, 0, 0, 0, flagRead),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
        )
        return clazz(HELPERS, listOf(method(HELPERS, "A0m", listOf(TREE, OBJECT, "I"), "Z", 3, (if (more) read else emptyList()) + listOf(
            ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 0, 2, 0, 0, 0, flagRead),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 1, 0, 0, 0, 0, ImmutableMethodReference(OBJECT, "equals", listOf(OBJECT), "Z")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
            ImmutableInstruction11x(Opcode.RETURN, 0),
        ), AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)))
    }

    /**
     * 458's like row binder (03Ok.A01): the tree in p0 (v3), the flag read at instruction 1 and kept in
     * v1 at 2, then other work until the decider call sits [gap] instructions past the read.
     */
    fun binder(gap: Int = 74): ClassDef {
        val code = mutableListOf<Instruction>(
            ImmutableInstruction31i(Opcode.CONST, 0, LIKES_HIDDEN_KEY),
            ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 3, 0, 0, 0, 0, flagRead),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 1, 0, 0, 0, 0, ImmutableMethodReference(BOOLEAN, "booleanValue", emptyList(), "Z")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 1),
        )
        while (code.size < 1 + gap) code += ImmutableInstruction11n(Opcode.CONST_4, 2, 0)
        code += listOf(
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 4, 2, 4, 5, 1, 0, ImmutableMethodReference(DECIDER, "A06", DECIDE, "Z")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
            ImmutableInstruction11x(Opcode.RETURN, 0),
        )
        return clazz(BINDER, listOf(method(BINDER, "binder", listOf(TREE, SESSION, STRING), "Z", 6, code,
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)))
    }

    /**
     * 458's like count model (0D7V.A01): [comparand] loaded into v1 once at the top, the key into v0,
     * the tree (p0, v4) handed to [OUTLINED]'s A1Y with both, its boolean kept in v3 at instruction 7,
     * then the decider.
     */
    fun countModel(comparand: Int = 1): ClassDef = clazz(COUNT_MODEL, listOf(method(COUNT_MODEL, "model", listOf(TREE, SESSION, STRING), "Z", 7, listOf(
        ImmutableInstruction11n(Opcode.CONST_4, 1, comparand),
        ImmutableInstruction11n(Opcode.CONST_4, 2, 0),
        ImmutableInstruction11n(Opcode.CONST_4, 2, 1),
        ImmutableInstruction11n(Opcode.CONST_4, 2, 2),
        ImmutableInstruction11n(Opcode.CONST_4, 2, 3),
        ImmutableInstruction31i(Opcode.CONST, 0, LIKES_HIDDEN_KEY),
        ImmutableInstruction35c(Opcode.INVOKE_STATIC, 3, 4, 0, 1, 0, 0, ImmutableMethodReference(OUTLINED, "A1Y", listOf(TREE, "I", "Z"), "Z")),
        ImmutableInstruction11x(Opcode.MOVE_RESULT, 3),
        ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 4, 4, 5, 6, 3, 0, ImmutableMethodReference(DECIDER, "A06", DECIDE, "Z")),
        ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
        ImmutableInstruction11x(Opcode.RETURN, 0),
    ), AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)))

    /**
     * 459's like count model (LX/0Ao7;->A02): the holder in p0 (v4), its tree read out of A01 into v1
     * (or, unless [fromField], moved there from a tree parameter), the flag read off it at instruction
     * 2 and kept over it in v1 at 3, unboxed into v3, then the decider. [ownerSpoiled] writes the
     * holder's register between the field read and the flag's.
     */
    fun ownTreeModel(fromField: Boolean = true, ownerSpoiled: Boolean = false): ClassDef = clazz(OWN_TREE_MODEL, listOf(method(OWN_TREE_MODEL, "model",
        listOf(if (fromField) HOLDER else TREE, SESSION, STRING), "Z", 7, listOfNotNull(
            if (fromField) ImmutableInstruction22c(Opcode.IGET_OBJECT, 1, 4, ImmutableFieldReference(HOLDER, "A01", TREE))
            else ImmutableInstruction12x(Opcode.MOVE_OBJECT, 1, 4),
            if (ownerSpoiled) ImmutableInstruction11n(Opcode.CONST_4, 4, 0) else null,
            ImmutableInstruction31i(Opcode.CONST, 0, LIKES_HIDDEN_KEY),
            ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 1, 0, 0, 0, 0, flagRead),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 1, 0, 0, 0, 0, ImmutableMethodReference(BOOLEAN, "booleanValue", emptyList(), "Z")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 3),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 4, 2, 5, 6, 3, 0, ImmutableMethodReference(DECIDER, "A06", DECIDE, "Z")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
            ImmutableInstruction11x(Opcode.RETURN, 0),
        ), AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)))

    /**
     * 458's 001N.A1Y: reads its int's key off the tree, boxes its boolean and answers whether that
     * equals the read. [more] makes it read the key twice.
     */
    fun outlined(more: Boolean = false): ClassDef {
        val read = listOf(
            ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 0, 1, 0, 0, 0, flagRead),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
        )
        return clazz(OUTLINED, listOf(method(OUTLINED, "A1Y", listOf(TREE, "I", "Z"), "Z", 3, (if (more) read else emptyList()) + read + listOf(
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 2, 0, 0, 0, 0, ImmutableMethodReference(BOOLEAN, "valueOf", listOf("Z"), BOOLEAN)),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 0, 1, 0, 0, 0, ImmutableMethodReference(OBJECT, "equals", listOf(OBJECT), "Z")),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
            ImmutableInstruction11x(Opcode.RETURN, 0),
        ), AccessFlags.PUBLIC.value or AccessFlags.STATIC.value)))
    }

    /**
     * 450's decider: hidden at once when the flag ([tested]) is set, shown when the post is yours,
     * hidden otherwise. One local, this in v1, the session, the id and the flag in v2 to v4.
     */
    fun decider(tested: Int = 4, answer: Int = 1): Method = method(DECIDER, "A06", DECIDE, "Z", 5, listOf(
        ImmutableInstruction21t(Opcode.IF_NEZ, tested, 8),
        ImmutableInstruction35c(Opcode.INVOKE_STATIC, 2, 2, 3, 0, 0, 0, ImmutableMethodReference(SELF, "A05", listOf(SESSION, STRING), "Z")),
        ImmutableInstruction11x(Opcode.MOVE_RESULT, 0),
        ImmutableInstruction21t(Opcode.IF_NEZ, 0, 4),
        ImmutableInstruction11n(Opcode.CONST_4, 0, answer),
        ImmutableInstruction11x(Opcode.RETURN, 0),
        ImmutableInstruction11n(Opcode.CONST_4, 0, 1 - answer),
        ImmutableInstruction11x(Opcode.RETURN, 0),
    ), AccessFlags.PUBLIC.value or AccessFlags.FINAL.value)

    fun deciderClass(tested: Int = 4, answer: Int = 1): ClassDef = clazz(DECIDER, listOf(decider(tested, answer)))

    /**
     * 450's like count reader: the tree in v2, a boolean read of its own on it, then `like_count`
     * read into v0 at instruction 7 and kept at 8, its null test at 9, the count answered from v3.
     */
    fun counter(branchAfterRead: Boolean = false, flagRead: Boolean = true): Method = method(COUNTER, "A00", listOf(HOLDER), "I", 5, listOf(
        ImmutableInstruction11n(Opcode.CONST_4, 3, 0),
        ImmutableInstruction22c(Opcode.IGET_OBJECT, 2, 4, ImmutableFieldReference(HOLDER, "A01", TREE)),
        ImmutableInstruction31i(Opcode.CONST, 0, -539271266),
        if (flagRead) ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 2, 0, 0, 0, 0, this.flagRead)
        else ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 2, 0, 0, 0, 0, ImmutableMethodReference(HOLDER, "lightweight", listOf("I"), BOOLEAN)),
        ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
        ImmutableInstruction21t(Opcode.IF_NEZ, 1, if (branchAfterRead) 9 else 15),
        ImmutableInstruction31i(Opcode.CONST, 0, LIKE_COUNT_KEY),
        ImmutableInstruction35c(Opcode.INVOKE_INTERFACE, 2, 2, 0, 0, 0, 0, countRead),
        ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
        ImmutableInstruction21t(Opcode.IF_EQZ, 0, 6),
        ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 0, 0, 0, 0, 0, ImmutableMethodReference("Ljava/lang/Number;", "intValue", emptyList(), "I")),
        ImmutableInstruction11x(Opcode.MOVE_RESULT, 3),
        ImmutableInstruction11x(Opcode.RETURN, 3),
    ), AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value)

    fun counterClass(branchAfterRead: Boolean = false, flagRead: Boolean = true): ClassDef =
        clazz(COUNTER, listOf(counter(branchAfterRead, flagRead)))

    private fun clazz(type: String, methods: List<Method>): ClassDef =
        ImmutableClassDef(type, AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, OBJECT, null, null, null, null, methods)

    private fun method(type: String, name: String, parameters: List<String>, returns: String, registers: Int, code: List<Instruction>, flags: Int): Method =
        ImmutableMethod(type, name, parameters.map { ImmutableMethodParameter(it, null, null) }, returns, flags, null, null,
            ImmutableMethodImplementation(registers, code, null, null))
}
