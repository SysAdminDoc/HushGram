/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.savemenu

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.download.MEDIA
import app.morphe.patches.instagram.download.reel.OPTION
import app.morphe.patches.instagram.download.reel.code
import app.morphe.patches.instagram.download.video.FeedMenu
import app.morphe.patches.instagram.download.video.downloadRow
import app.morphe.patches.instagram.download.video.findFeedMenu
import app.morphe.patches.instagram.download.video.helperAt
import app.morphe.patches.instagram.download.video.mutable
import app.morphe.patches.instagram.download.video.postBridge
import app.morphe.patches.instagram.feed.FeedStateWrite
import app.morphe.patches.instagram.feed.back.enumConstantName
import app.morphe.patches.instagram.feed.confirm.staticStub
import app.morphe.patches.instagram.feed.comments.COMMENT_COUNT_LABEL
import app.morphe.patches.instagram.feed.feedRowState
import app.morphe.patches.instagram.feed.flagWrites
import app.morphe.patches.instagram.feed.headerline.branchesOnto
import app.morphe.patches.instagram.feed.holdsString
import app.morphe.patches.instagram.feed.isToString
import app.morphe.patches.instagram.feed.prepareFlagWrites
import app.morphe.patches.instagram.feed.printedFlag
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.classesHolding
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.classesReadingBooleans
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.classesReadingType
import app.morphe.patches.instagram.misc.extension.classesTouching
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.filterReturnAt
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.patchLog
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.extension.stringLoadedAt
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.instagram.share.REPOST_COUNT_LABEL
import app.morphe.patches.instagram.share.SHARE_COUNT_LABEL
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.cloneMutable
import app.morphe.util.reachingWrites
import app.morphe.util.returnEarly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

internal const val FEED_SAVE_STATUS = "feedSave"
internal const val SAVE_ROW = "$EXTENSION_PACKAGE/feed/FeedSaveRow;"
internal const val OFFER_SAVE = "$SAVE_ROW->offer(Ljava/lang/Object;Ljava/util/ArrayList;)V"
internal const val ALLOW_SAVE = "$SAVE_ROW->allow(Ljava/util/List;)Ljava/util/List;"
internal const val SETTLE_SAVE = "$SAVE_ROW->settle(Ljava/lang/Object;)V"
internal const val LIKE_COUNT_STATE = "$SAVE_ROW->likeCountState(I)Z"
internal const val COUNT_STATE = "$SAVE_ROW->countState(I)Z"
internal const val LIKES_ROW = "$SAVE_ROW->likesRow(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val LIKE_BUTTON = "$SAVE_ROW->likeButton(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val SAVE_BUTTON = "$SAVE_ROW->saveButton(Ljava/lang/Object;)Ljava/lang/Object;"
internal const val COMMENT_SPACING = "$SAVE_ROW->commentSpacing(I)I"

/** The extension's stub the patch fills with the dimen the Like button is built with (D#877). */
internal const val HEART_SPACING = "heartSpacing"

/**
 * Strings only the builder of a feed post's row of buttons loads, both of them, as the names of the
 * lambdas it hands the Comment and Share buttons (D#877).
 */
internal const val COMMENT_COMPONENT = "getCommentComponent"
internal const val SHARE_COMPONENT = "getShareComponent"

/** The name of the click area Instagram wraps the Like button in, a constant of its click areas' enum. */
internal const val LIKE_CLICK_AREA = "LIKE_LINK"

/** The label Feed's action-row state prints whether the row shows the like count under (#668). */
internal const val LIKE_COUNT_LABEL = ", shouldShowLikeCountInUfi="

/**
 * The labels the same state prints whether the row shows the comment, share and repost counts
 * under (#762), with what each is called in a warning.
 */
internal val OTHER_COUNT_LABELS = listOf(
    COMMENT_COUNT_LABEL to "comment count",
    SHARE_COUNT_LABEL to "share count",
    REPOST_COUNT_LABEL to "repost count",
)

/** The label a feed post's media state prints the likes row's own state under, "Liked by" and all (#762). */
internal const val LIKES_ROW_LABEL = ", likesRowUiState="

/** Instagram's own Save and Unsave options, which its feed menu handles a tap on itself. */
internal const val SAVE_OPTION = "$OPTION->SAVE:$OPTION"
internal const val UNSAVE_OPTION = "$OPTION->UNSAVE:$OPTION"

private const val PATCH = "Save in the post menu"
private const val ARRAY_LIST = "Ljava/util/ArrayList;"
private const val CHAR_SEQUENCE = "Ljava/lang/CharSequence;"
private const val OBJECT = "Ljava/lang/Object;"

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/**
 * How Instagram asks whether a post is saved: [lookup], a static (Media) method answering the post's
 * saved state, and [test], a static method of that state answering yes when it's saved. Without that
 * method in the app, [lookup] is the post's own read of a part of itself, handed [part] and [reader],
 * and [state] the constructor of the saved state around what it answers.
 */
internal class SavedCheck(
    val lookup: MethodReference,
    val test: MethodReference,
    val part: Int = 0,
    val reader: String = "",
    val state: MethodReference? = null,
)

/**
 * Finds [SavedCheck] where Instagram's older post menu picks Unsave over Save: the lookup and the test
 * run back to back and a no from the test jumps past the Unsave it loads. Every such pick in the app
 * has to agree, and both methods have to be public so the extension can call them.
 *
 * 459 looks the state up with `LX/0Fcl;->A00`, which reads the post's part -0x6b827af0 for "itas-android"
 * and wraps it. 460 has the same three steps in place of each call (`LX/0S24;->invoke` on 386614099),
 * so there the check is read off them ([inlinedSavedCheck]).
 */
internal fun BytecodePatchContext.findSavedCheck(): SavedCheck {
    val found = LinkedHashMap<String, SavedCheck>()
    for (classDef in classesTouching(OPTION, "UNSAVE")) {
        for (method in classDef.methods) {
            val code = method.code()
            for (at in 5 until code.size) {
                if (code[at].opcode != Opcode.SGET_OBJECT || code[at].referenceText() != UNSAVE_OPTION) continue
                inlinedSavedCheck(method, code, at)?.let { found["${it.lookup} ${it.part} ${it.reader} ${it.state} ${it.test}"] = it }
                val start = at - 5
                val lookup = code[start].staticCall() ?: continue
                val test = code[start + 2].staticCall() ?: continue
                if (lookup.parameterTypes.map(Any::toString) != listOf(MEDIA) || !lookup.returnType.startsWith("L")) continue
                if (test.parameterTypes.map(Any::toString) != listOf(lookup.returnType) || test.returnType != "Z") continue
                if (code[start + 1].opcode != Opcode.MOVE_RESULT_OBJECT || code[start + 3].opcode != Opcode.MOVE_RESULT ||
                    code[start + 4].opcode != Opcode.IF_EQZ
                ) continue
                val state = (code[start + 1] as OneRegisterInstruction).registerA
                val answer = (code[start + 3] as OneRegisterInstruction).registerA
                if (code[start + 2].firstArgument() != state || (code[start + 4] as OneRegisterInstruction).registerA != answer) continue
                found["$lookup $test"] = SavedCheck(lookup, test)
            }
        }
    }
    val check = found.values.singleOrNull() ?: refuse(
        if (found.isEmpty()) "found no place Instagram picks Unsave for a saved post"
        else "the places Instagram picks Unsave disagree on how a saved post is told: ${found.keys}",
    )
    for (call in listOfNotNull(check.lookup, check.test, check.state)) {
        val owner = classDefByOrNull(call.definingClass) ?: refuse("${call.definingClass} isn't in the app")
        val target = owner.methods.firstOrNull {
            it.name == call.name && it.returnType == call.returnType && it.parameterTypes.map(Any::toString) == call.parameterTypes.map(Any::toString)
        } ?: refuse("$call isn't in the app")
        val asked = if (check.state != null && call != check.test) "" else "static "
        if (!AccessFlags.PUBLIC.isSet(owner.accessFlags) || !AccessFlags.PUBLIC.isSet(target.accessFlags) ||
            AccessFlags.STATIC.isSet(target.accessFlags) != asked.isNotEmpty()
        ) refuse("$call isn't a public ${asked}method the extension can call")
    }
    return check
}

/**
 * The [SavedCheck] whose steps run right before the Unsave [method] loads at [at]: the post's read of
 * a part of itself, the state made around the answer, and the test a no from which jumps away.
 */
private fun BytecodePatchContext.inlinedSavedCheck(method: Method, code: List<Instruction>, at: Int): SavedCheck? {
    val start = at - 8
    if (start < 0) return null
    val steps = listOf(
        Opcode.CONST, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.NEW_INSTANCE,
        Opcode.INVOKE_DIRECT, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ,
    )
    if (steps.indices.any { code[start + it].opcode != steps[it] }) return null
    fun call(index: Int) = (code[index] as ReferenceInstruction).reference as MethodReference
    fun held(index: Int) = (code[index] as OneRegisterInstruction).registerA
    val read = code[start + 1] as FiveRegisterInstruction
    val lookup = call(start + 1)
    if (lookup.definingClass != MEDIA || lookup.parameterTypes.map(Any::toString) != listOf("I", "Ljava/lang/String;")) return null
    val make = code[start + 4] as FiveRegisterInstruction
    val state = call(start + 4)
    val test = call(start + 5)
    if (state.name != "<init>" || state.parameterTypes.size != 1 || state.definingClass != code[start + 3].referenceText()) return null
    if (test.parameterTypes.map(Any::toString) != listOf(state.definingClass) || test.returnType != "Z") return null
    if (read.registerD != held(start) || make.registerC != held(start + 3) || make.registerD != held(start + 2)) return null
    if (code[start + 5].firstArgument() != make.registerC || held(start + 7) != held(start + 6)) return null
    val reader = reachingWrites(method, code, read.registerE, start + 1)
        // A string from a pool is written by the move-result after its call.
        .map { stringLoadedAt(code, it) ?: stringLoadedAt(code, it - 1) }.distinct().singleOrNull() ?: return null
    return SavedCheck(lookup, test, (code[start] as NarrowLiteralInstruction).narrowLiteral, reader, state)
}

/**
 * Save in the post menu's hooks, found: the feed menu Download any video adds its rows to (found by
 * the same finders, so it shows with Download left out), its short menu's list of kept options,
 * the saved check and the row's stubs in the extension's FeedSaveRow. Nothing is changed until
 * [write]. The builder adds Instagram's own Save or Unsave to some posts after anyone else's rows,
 * so a settle call before each of its returns takes the added row out again where that happened.
 */
internal class FeedSaveRowHooks(
    private val context: BytecodePatchContext,
    private val menu: FeedMenu,
    private val kept: Method,
    private val check: SavedCheck,
    private val row: MutableClass,
    private val postOf: MutableMethod,
    private val adder: MutableMethod,
    private val saveOf: MutableMethod,
    private val unsaveOf: MutableMethod,
    private val savedOf: MutableMethod,
) {
    fun write() = with(context) {
        val others = menu.others
        // The short list's last return first, so the ones before it stay where they were.
        val short = mutable(kept)
        val code = short.code()
        for (index in code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }.reversed()) {
            val list = (code[index] as OneRegisterInstruction).registerA
            short.addInstructionsAtControlFlowLabel(
                index,
                """
                    invoke-static { v$list }, $ALLOW_SAVE
                    move-result-object v$list
                """,
            )
        }
        val builder = mutable(menu.builder)
        val built = builder.code()
        val inserts = built.indices.filter { built[it].opcode == Opcode.RETURN_OBJECT }.map { index ->
            val rows = (built[index] as OneRegisterInstruction).registerA
            index to { "invoke-static/range { v$rows .. v$rows }, $SETTLE_SAVE" }
        } + (others.at to {
            // The menu's helper, read off the builder's lambda into a register free there by then.
            val (held, load) = menu.helperAt(builder, others.at, listOf(others.rows))
            "$load\ninvoke-static { v$held, v${others.rows} }, $OFFER_SAVE"
        })
        // The highest index first, so the ones below it stay where they were.
        for ((index, call) in inserts.sortedByDescending { it.first }) {
            builder.addInstructionsAtControlFlowLabel(index, call())
        }
        menu.postBridge(postOf)
        saveOf.addInstructions(0, "sget-object v0, $SAVE_OPTION\nreturn-object v0")
        unsaveOf.addInstructions(0, "sget-object v0, $UNSAVE_OPTION\nreturn-object v0")
        val state = check.state
        if (state != null) {
            val stub = savedOf.cloneMutable(additionalRegisters = (3 - savedOf.implementation!!.registerCount).coerceAtLeast(0))
            row.methods.remove(savedOf)
            row.methods.add(stub)
            stub.addInstructions(
                0,
                """
                    check-cast p0, ${check.lookup.definingClass}
                    const v0, ${check.part}
                    const-string v1, "${check.reader}"
                    invoke-virtual { p0, v0, v1 }, ${check.lookup}
                    move-result-object v1
                    new-instance v0, ${state.definingClass}
                    invoke-direct { v0, v1 }, $state
                    invoke-static { v0 }, ${check.test}
                    move-result v0
                    return v0
                """,
            )
        } else savedOf.addInstructions(
            0,
            """
                check-cast p0, ${check.lookup.parameterTypes[0]}
                invoke-static { p0 }, ${check.lookup}
                move-result-object p0
                invoke-static { p0 }, ${check.test}
                move-result p0
                return p0
            """,
        )
        row.methods.remove(adder)
        row.methods.add(downloadRow(adder, menu, all = true))
    }
}

/** Finds [FeedSaveRowHooks], or stops the patch saying what moved. Nothing is changed here. */
internal fun BytecodePatchContext.findFeedSaveRow(): FeedSaveRowHooks {
    val menu = try {
        findFeedMenu().also { it.helperAt(mutable(it.builder), it.others.at, listOf(it.others.rows)) }
    } catch (moved: PatchException) {
        throw PatchException(moved.message.orEmpty().replace("Download any video:", "$PATCH:"))
    }
    val shortList = menu.shortLists.singleOrNull() ?: refuse(
        "expected one list of the options the short feed menu keeps, found " +
            if (menu.shortLists.isEmpty()) "none" else menu.shortLists.joinToString { "${it.definingClass}->${it.name}" },
    )
    if (menu.builder.code().none { it.opcode == Opcode.RETURN_OBJECT }) {
        refuse("${menu.builder.definingClass}->${menu.builder.name}, the feed menu's builder, never hands back its rows")
    }
    val returns = shortList.code().filter { it.opcode == Opcode.RETURN_OBJECT }
    if (returns.isEmpty()) refuse("${shortList.definingClass}->${shortList.name} never returns its list")
    returns.map { (it as OneRegisterInstruction).registerA }.firstOrNull { it > 15 }?.let {
        refuse("${shortList.definingClass}->${shortList.name} returns its list in v$it, out of an invoke's reach")
    }
    for (option in listOf("SAVE", "UNSAVE")) {
        if (classDefBy(OPTION).fields.none { it.name == option && it.type == OPTION && AccessFlags.STATIC.isSet(it.accessFlags) }) {
            refuse("$OPTION has no $option option")
        }
    }
    val check = findSavedCheck()
    val row = mutableClassDefBy(SAVE_ROW)
    fun stub(name: String, returns: String, vararg parameters: String) = row.methods.singleOrNull {
        it.name == name && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == returns &&
            it.parameterTypes.map(Any::toString) == parameters.toList()
    } ?: refuse("$SAVE_ROW has no static $returns $name(${parameters.joinToString()})")
    return FeedSaveRowHooks(
        this, menu, shortList, check, row,
        stub("menuMedia", OBJECT, OBJECT),
        stub("addRow", "V", OBJECT, ARRAY_LIST, OBJECT, CHAR_SEQUENCE),
        stub("saveOption", OBJECT),
        stub("unsaveOption", OBJECT),
        stub("saved", "I", OBJECT),
    )
}

/**
 * Feed's action-row state prints whether the row shows the like count after [LIKE_COUNT_LABEL], a
 * final boolean of its own its constructors set, and the like button's component draws no count
 * when it's false. Every write of it, found here and changed only when the answer is called, goes
 * through [LIKE_COUNT_STATE], so a state built while Hide the Like button is on lays the row out
 * with no count at all (#668). Hidden as a view instead, the count left its space and its tap.
 */
internal fun BytecodePatchContext.findFeedLikeCount(): FeedLikeCount =
    findFeedCount(LIKE_COUNT_LABEL, "like count", LIKE_COUNT_STATE)

/**
 * The flag Feed's action-row state prints after [label], every write of it found, and [hook] put
 * right before each when [FeedLikeCount.write] is called. [what] names the flag in a refusal.
 */
internal fun BytecodePatchContext.findFeedCount(label: String, what: String, hook: String): FeedLikeCount {
    val state = feedRowState(PATCH, label)
    val flag = state.methods.single { it.isToString() }.printedFlag(PATCH, state.type, label)
    val writes = flagWrites(PATCH, mutableClassDefBy(state.type), flag).ifEmpty {
        refuse("${state.type}'s constructor never sets what it prints as \"$label\"")
    }
    return FeedLikeCount(state.type, writes, prepareFlagWrites(PATCH, state.type, what, writes, hook))
}

/**
 * Hide counts on posts (#762): the comment, share and repost count flags of the same state, each
 * passed through [COUNT_STATE] right before the constructor stores it, so a state built while the
 * switch is on lays the row out with the buttons and no numbers. The like count goes through
 * [LIKE_COUNT_STATE], which answers for this switch too. Hide comments, Hide the Share button and
 * Hide the Repost button may have hooked the same writes already, and the hook goes in after theirs.
 * Each flag is found right before it's hooked, since a hook in the constructor moves the writes
 * after it, and one that moved only leaves its own count showing, with a warning. Answers how many
 * of the three were hooked.
 */
internal fun BytecodePatchContext.hideFeedCounts(): Int = OTHER_COUNT_LABELS.count { (label, what) ->
    try {
        findFeedCount(label, what, COUNT_STATE).write()
        true
    } catch (refusal: PatchException) {
        patchLog.warning("${refusal.message}. $PATCH goes in leaving the $what on feed posts.")
        false
    }
}

/**
 * The likes row under a feed post, "Liked by" someone "and others" or a number of likes (#762): the
 * render method of each component that draws it from a state of its own, found by that state's
 * type, which a post's media state prints after [LIKES_ROW_LABEL]. On 456 that's the row with
 * Instagram's likes test tag and the newer one with friends' pictures beside the line. Each
 * component's class keeps the state in a field and its render method, the one taking one argument
 * and answering a type the class is, reads it. Nothing is changed until [LikesRows.write].
 */
internal fun BytecodePatchContext.findLikesRows(): LikesRows {
    val state = likesRowState()
    val renders = classesReadingType(state).mapNotNull { classDef ->
        val own = classDef.fields.filter { it.type == state && !AccessFlags.STATIC.isSet(it.accessFlags) }.map { it.name }
        if (own.isEmpty()) return@mapNotNull null
        val ancestors = ancestorsOf(classDef)
        classDef.methods.singleOrNull { method ->
            !AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.size == 1 &&
                method.returnType in ancestors && method.readsOwnField(classDef.type, state, own)
        }?.let { classDef.type to it }
    }
    if (renders.isEmpty()) refuse("no component draws the likes row from its own $state")
    val methods = renders.map { (type, method) ->
        mutableClassDefBy(type).methods.single {
            it.name == method.name && it.returnType == method.returnType &&
                it.parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString)
        }
    }
    for (method in methods) {
        if (method.implementation?.instructions?.none { it.opcode == Opcode.RETURN_OBJECT } != false) {
            refuse("${method.definingClass}->${method.name}, a likes row's render method, never hands back its row")
        }
    }
    return LikesRows(methods)
}

/** The type of the likes row's state: what the one media state printing [LIKES_ROW_LABEL] prints after it. */
internal fun BytecodePatchContext.likesRowState(): String {
    val holders = classesHolding(LIKES_ROW_LABEL).filter { classDef ->
        classDef.methods.any { it.isToString() && it.holdsString(LIKES_ROW_LABEL) }
    }
    val holder = holders.singleOrNull()
        ?: refuse("expected one media state printing \"$LIKES_ROW_LABEL\", found ${holders.size}")
    return printedObjectType(holder, LIKES_ROW_LABEL)
}

/** The likes rows' render methods, each of whose returns passes through [LIKES_ROW] when [write] is called. */
internal class LikesRows(val methods: List<MutableMethod>) {
    fun write() {
        for (method in methods) {
            val code = method.implementation!!.instructions
            // Locations follow their instruction as code goes in ahead of it, so they're taken first.
            val returns = code.filter { it.opcode == Opcode.RETURN_OBJECT }.map { it.location }
            for (location in returns.asReversed()) method.filterReturnAt(PATCH, location.index, LIKES_ROW, method.returnType)
        }
    }
}

/** [findLikesRows], or null with a warning, so Save and the other switches still go in. */
internal fun BytecodePatchContext.findLikesRowsOrWarn(): LikesRows? = try {
    findLikesRows()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in leaving the \"Liked by\" line under feed posts.")
    null
}

/**
 * Where the builder of a feed post's row of buttons adds the Like button (D#877). The builder is the
 * one method loading both [COMMENT_COMPONENT] and [SHARE_COMPONENT]. In it the Like button is the
 * component handed to a static wrapper along with the [LIKE_CLICK_AREA] constant of Instagram's click
 * areas, and the wrapper's answer is checked for null and added to the row's left-hand buttons, the
 * comment and share ones after it. [at] is that null check, which nothing else jumps to, and
 * [register] holds the answer, of [type]. From 459 the builder makes the Like button whole, a class
 * of its own ([heart]) whose render wraps itself with the click area, and adds it with no check:
 * there [at] is the add, which nothing jumps to and whose answer nothing reads, [register] holds the
 * button and [type] is [heart]. Nothing is changed until [FeedLikeButton.write].
 */
internal class FeedLikeButton(val method: MutableMethod, val at: Int, val register: Int, val type: String, val heart: String? = null) {
    /**
     * Hands the wrapped Like button through [LIKE_BUTTON] right before Instagram's own null check, so a
     * null answer skips the add and the comment button takes its place. With no check of Instagram's
     * own (459), the hook's null check skips the add itself.
     */
    fun write() {
        if (heart == null) {
            method.addInstructions(at, """
                invoke-static/range { v$register .. v$register }, $LIKE_BUTTON
                move-result-object v$register
                check-cast v$register, $type
            """.trimIndent())
            return
        }
        method.addInstructionsWithLabels(at, """
            invoke-static/range { v$register .. v$register }, $LIKE_BUTTON
            move-result-object v$register
            check-cast v$register, $type
            if-eqz v$register, :skip_like
        """.trimIndent(), ExternalLabel("skip_like", method.getInstruction(at + 1)))
    }
}

internal fun BytecodePatchContext.findFeedLikeButton(): FeedLikeButton {
    val builders = classesLoadingString(COMMENT_COMPONENT).flatMap { owner ->
        owner.methods.filter { loadsString(it, COMMENT_COMPONENT) && loadsString(it, SHARE_COMPONENT) }.map { owner to it }
    }
    val (owner, builder) = builders.singleOrNull()
        ?: refuse("expected one method loading \"$COMMENT_COMPONENT\" and \"$SHARE_COMPONENT\", found ${builders.size}")
    val code = builder.code()
    val wrapped = code.indices.mapNotNull { likeAddAt(code, it) }
    val made = code.indices.mapNotNull { madeLikeAddAt(code, it) }
    val sites: List<Pair<Triple<Int, Int, String>, String?>> = wrapped.map { it to null } + made.map { it to it.third }
    val (site, heart) = sites.singleOrNull()
        ?: refuse("${owner.type}->${builder.name} adds the $LIKE_CLICK_AREA button to its row ${sites.size} times")
    val (at, register, type) = site
    branchesOnto(code, at).takeIf { it.isNotEmpty() }?.let {
        refuse("${owner.type}->${builder.name} jumps onto the Like button's ${if (heart == null) "null check" else "add"} from $it")
    }
    val method = mutableClassDefBy(owner.type).methods.single {
        it.name == builder.name && it.returnType == builder.returnType &&
            it.parameterTypes.map(CharSequence::toString) == builder.parameterTypes.map(CharSequence::toString)
    }
    return FeedLikeButton(method, at, register, type, heart)
}

/**
 * The add, register and class of a Like button made whole at [made] (459): a `new-instance` of a class
 * whose own code hands the click areas' [LIKE_CLICK_AREA] constant first to a static wrapper, its
 * constructor called within [MADE_REACH] (386513489's `LX/01Ob.A0o` copies eight arguments in first),
 * and the button added to a collection within [WRAP_REACH] after that, the register untouched and
 * nothing landing in between, the add's answer unread, the register within a result's reach. The
 * heart is `LX/01Qb` there. Null for anything else.
 */
private fun BytecodePatchContext.madeLikeAddAt(code: List<Instruction>, made: Int): Triple<Int, Int, String>? {
    if (code[made].opcode != Opcode.NEW_INSTANCE) return null
    val type = ((code[made] as ReferenceInstruction).reference as TypeReference).type
    val register = (code[made] as OneRegisterInstruction).registerA
    if (register > 255) return null
    // Redex copies the button into a range of registers for its constructor, so the first may be a copy.
    fun holdsMade(held: Int, before: Int): Boolean = held == register ||
        (before - 1 downTo made + 1).firstOrNull { code[it].writesRegister(held) }?.let { copy ->
            code[copy].opcode in OBJECT_COPIES && (code[copy] as TwoRegisterInstruction).registerB == register
        } == true
    val init = (made + 1..minOf(code.size - 1, made + MADE_REACH)).firstOrNull { at ->
        val call = (code[at] as? ReferenceInstruction)?.reference as? MethodReference
        (code[at].opcode == Opcode.INVOKE_DIRECT || code[at].opcode == Opcode.INVOKE_DIRECT_RANGE) &&
            call?.name == "<init>" && call.definingClass == type && code[at].firstArgument()?.let { holdsMade(it, at) } == true
    } ?: return null
    val add = (init + 1..minOf(code.size - 2, init + WRAP_REACH)).firstOrNull { at ->
        val call = (code[at] as? ReferenceInstruction)?.reference as? MethodReference
        (code[at].opcode == Opcode.INVOKE_VIRTUAL || code[at].opcode == Opcode.INVOKE_INTERFACE) && call?.name == "add" &&
            call.parameterTypes.map(CharSequence::toString) == listOf(OBJECT) && (code[at] as? FiveRegisterInstruction)
            ?.let { it.registerCount == 2 && it.registerD == register } == true
    } ?: return null
    if ((made + 1 until add).any { code[it].writesRegister(register) || branchesOnto(code, it).isNotEmpty() }) return null
    if (code[add + 1].opcode == Opcode.MOVE_RESULT) return null
    val heart = classDefByOrNull(type) ?: return null
    val wraps = heart.methods.any { method ->
        val body = method.implementation?.instructions?.toList() ?: return@any false
        body.indices.any { load -> wrapsLikeAt(body, load) }
    }
    return if (wraps) Triple(add, register, type) else null
}

/**
 * Whether [load] loads the click areas' [LIKE_CLICK_AREA] constant and a static call within [WRAP_REACH]
 * takes it first (386513489's `LX/01Qb.A0o` hands it to `LX/07oD.A00` eight instructions on).
 */
private fun BytecodePatchContext.wrapsLikeAt(code: List<Instruction>, load: Int): Boolean {
    val area = code[load]
    if (area.opcode != Opcode.SGET_OBJECT) return false
    val field = (area as ReferenceInstruction).reference as com.android.tools.smali.dexlib2.iface.reference.FieldReference
    if (field.type != field.definingClass) return false
    val enum = classDefByOrNull(field.definingClass) ?: return false
    if (enumConstantName(enum, field) != LIKE_CLICK_AREA) return false
    val loaded = (area as OneRegisterInstruction).registerA
    return (load + 1..minOf(code.size - 1, load + WRAP_REACH)).any { at -> code[at].staticCall() != null && code[at].firstArgument() == loaded }
}

private val OBJECT_COPIES = setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)

/**
 * The null check, answer register and type of a Like button added at [load]: a load of the click areas'
 * [LIKE_CLICK_AREA] constant handed first to a static call within a few instructions, its object
 * answer moved into a register, checked for null with the check jumping past the very next
 * instruction, and that instruction adding the answer to a collection. Null for anything else.
 */
private fun BytecodePatchContext.likeAddAt(code: List<Instruction>, load: Int): Triple<Int, Int, String>? {
    val area = code[load]
    if (area.opcode != Opcode.SGET_OBJECT) return null
    val field = (area as ReferenceInstruction).reference as com.android.tools.smali.dexlib2.iface.reference.FieldReference
    if (field.type != field.definingClass) return null
    val enum = classDefByOrNull(field.definingClass) ?: return null
    if (enumConstantName(enum, field) != LIKE_CLICK_AREA) return null
    val loaded = (area as OneRegisterInstruction).registerA
    val wrap = (load + 1..minOf(code.size - 1, load + WRAP_REACH)).firstOrNull { at ->
        code[at].staticCall() != null && code[at].firstArgument() == loaded
    } ?: return null
    val wrapper = code[wrap].staticCall()!!
    if (!wrapper.returnType.startsWith("L")) return null
    val answer = code.getOrNull(wrap + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } ?: return null
    val register = (answer as OneRegisterInstruction).registerA
    val check = code.getOrNull(wrap + 2)?.takeIf { it.opcode == Opcode.IF_EQZ } ?: return null
    if ((check as OneRegisterInstruction).registerA != register) return null
    val add = code.getOrNull(wrap + 3) ?: return null
    val added = (add as? ReferenceInstruction)?.reference as? MethodReference ?: return null
    if (add.opcode != Opcode.INVOKE_VIRTUAL && add.opcode != Opcode.INVOKE_INTERFACE) return null
    if (added.name != "add" || added.parameterTypes.map(CharSequence::toString) != listOf(OBJECT)) return null
    val item = when (add) {
        is FiveRegisterInstruction -> add.registerD.takeIf { add.registerCount == 2 }
        is RegisterRangeInstruction -> (add.startRegister + 1).takeIf { add.registerCount == 2 }
        else -> null
    }
    if (item != register) return null
    if (branchesOnto(code, wrap + 4).none { it == wrap + 2 }) return null
    return Triple(wrap + 2, register, wrapper.returnType)
}

/** How many instructions after the click area's load the wrapper's call may come, its arguments copied in between. */
private const val WRAP_REACH = 8

/** How many instructions after a made Like button's `new-instance` its constructor may come, its arguments copied in between. */
private const val MADE_REACH = 32

/**
 * The newer, Compose look of a feed post's row of buttons (#1138), which some accounts get in place of
 * the one [findFeedLikeButton] hooks, so the heart and Save stayed there with their switches on. A
 * static render taking Feed's action-row state (the class printing [LIKE_COUNT_LABEL]) makes the five
 * buttons, Like, Comment, Share, Repost and Save in that order, as one class ([type]) and hands them to
 * one static call that lays the row out, at [at] (`LX/05Bx->A00` calling `LX/05Cf->A03` on 460's
 * 386614099). That call leaves out any button handed over as null, the way it does a Repost button a
 * post doesn't offer. The Like button is in register [like] there and Save in [save]. Nothing is
 * changed until [write].
 */
internal class ComposeFeedButtons(val method: MutableMethod, val at: Int, val like: Int, val save: Int, val type: String) {
    /** Hands the Like and Save buttons through [LIKE_BUTTON] and [SAVE_BUTTON] right before the row is laid out. */
    fun write() {
        method.addInstructions(at, """
            invoke-static/range { v$like .. v$like }, $LIKE_BUTTON
            move-result-object v$like
            check-cast v$like, $type
            invoke-static/range { v$save .. v$save }, $SAVE_BUTTON
            move-result-object v$save
            check-cast v$save, $type
        """.trimIndent())
    }
}

/** How many buttons the Compose row's layout call takes, Like first and Save last. */
private const val COMPOSE_BUTTONS = 5

internal fun BytecodePatchContext.findComposeFeedButtons(): ComposeFeedButtons {
    val state = feedRowState(PATCH, LIKE_COUNT_LABEL).type
    val renders = classesReadingBooleans(state).flatMap { owner ->
        owner.methods.filter { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                method.parameterTypes.any { it.toString() == state }
        }.mapNotNull { method -> composeRowCall(method)?.let { Triple(owner, method, it) } }
    }
    val (owner, render, call) = renders.singleOrNull()
        ?: refuse("expected one Compose render of $state handing $COMPOSE_BUTTONS buttons to its row, found ${renders.size}")
    val (at, like, type) = call
    val save = like + COMPOSE_BUTTONS - 1
    val where = "${owner.type}->${render.name}"
    if (save > 255) refuse("$where keeps its Save button in v$save, past what the hook can write back")
    branchesOnto(render.code(), at).takeIf { it.isNotEmpty() }?.let { refuse("$where jumps onto its row's layout call from $it") }
    val method = mutableClassDefBy(owner.type).methods.single {
        it.name == render.name && it.returnType == render.returnType &&
            it.parameterTypes.map(CharSequence::toString) == render.parameterTypes.map(CharSequence::toString)
    }
    return ComposeFeedButtons(method, at, like, save, type)
}

/**
 * The one static range call in [method] taking [COMPOSE_BUTTONS] arguments of one class in a row, a
 * class [method] makes at least that many times: the call's index, the first button's register and
 * the class. Null for anything else.
 */
private fun composeRowCall(method: Method): Triple<Int, Int, String>? {
    val code = method.implementation?.instructions?.toList() ?: return null
    val made = code.mapNotNull { instruction ->
        if (instruction.opcode != Opcode.NEW_INSTANCE) null else ((instruction as ReferenceInstruction).reference as TypeReference).type
    }
    val sites = code.indices.mapNotNull { at ->
        val call = code[at]
        if (call.opcode != Opcode.INVOKE_STATIC_RANGE) return@mapNotNull null
        val reference = (call as ReferenceInstruction).reference as MethodReference
        if (reference.returnType != "V") return@mapNotNull null
        val parameters = reference.parameterTypes.map(CharSequence::toString)
        val starts = (0..parameters.size - COMPOSE_BUTTONS).filter { start ->
            val type = parameters[start]
            type.startsWith("L") && (start until start + COMPOSE_BUTTONS).all { parameters[it] == type } &&
                parameters.getOrNull(start - 1) != type && parameters.getOrNull(start + COMPOSE_BUTTONS) != type &&
                made.count { it == type } >= COMPOSE_BUTTONS
        }
        val start = starts.singleOrNull() ?: return@mapNotNull null
        // A static call takes no this, and a wide argument before the buttons takes two registers.
        val offset = parameters.take(start).sumOf { if (it == "J" || it == "D") 2L else 1L }.toInt()
        Triple(at, (call as RegisterRangeInstruction).startRegister + offset, parameters[start])
    }
    return sites.singleOrNull()
}

/** [findComposeFeedButtons], or null with a warning, so the older row and the other switches still go in. */
internal fun BytecodePatchContext.findComposeFeedButtonsOrWarn(): ComposeFeedButtons? = try {
    findComposeFeedButtons()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in leaving the Like and Save buttons on posts drawn in the newer look.")
    null
}

/** [findFeedLikeButton], or null with a warning, so Save and the other switches still go in. */
internal fun BytecodePatchContext.findFeedLikeButtonOrWarn(): FeedLikeButton? = try {
    findFeedLikeButton()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in leaving a gap where a hidden Like button was.")
    null
}

/**
 * The Comment button's gap in the builder of a feed post's row of buttons (D#877). The Like and
 * Comment buttons are one component class, built with the dimen of the gap before the button: the
 * Like button's own class builds its component with no gap, and the builder builds the comment's
 * with the gap that follows the heart. With the heart left out, that gap kept the comment off the
 * line the date below starts on. [constructor] is the component's constructor, called once between
 * the builder's [COMMENT_COMPONENT] and [SHARE_COMPONENT] loads with the gap's dimen in [register],
 * and [heart] is the dimen the Like button's class builds its component with. Nothing is changed
 * until [write].
 */
internal class FeedCommentSpacing(
    val method: MutableMethod,
    val constructor: String,
    val register: Int,
    val heart: Int,
    private val stub: MutableMethod,
) {
    /**
     * Fills [HEART_SPACING] with [heart], and hands the comment's dimen through [COMMENT_SPACING]
     * right before its constructor, which is found again here, so a hook written into the builder
     * since can't have moved it.
     */
    fun write() {
        val code = method.implementation!!.instructions.toList()
        val at = commentConstructions(code, constructor).singleOrNull()
            ?: refuse("${method.definingClass}->${method.name} no longer builds one Comment button")
        if (at in method.jumpTargets()) refuse("${method.definingClass}->${method.name} jumps onto the Comment button's constructor")
        stub.returnEarly(heart)
        method.addInstructions(at, """
            invoke-static/range { v$register .. v$register }, $COMMENT_SPACING
            move-result v$register
        """.trimIndent())
    }
}

/**
 * [FeedCommentSpacing] for the row [like] was found in. The Like button's class is the one whose
 * object its wrapper takes beside the click area, followed back to where the builder made it. Of
 * the constructors that class calls with one int loaded from a resource id, the comment's is the
 * one the builder calls again between its Comment and Share names.
 */
internal fun BytecodePatchContext.findFeedCommentSpacing(like: FeedLikeButton): FeedCommentSpacing {
    val code = like.method.implementation!!.instructions.toList()
    val where = "${like.method.definingClass}->${like.method.name}"
    val heartType = like.heart ?: run {
        val component = when (val wrap = code[like.at - 2]) {
            is RegisterRangeInstruction -> (wrap.startRegister + 1).takeIf { wrap.registerCount >= 2 }
            is FiveRegisterInstruction -> wrap.registerD.takeIf { wrap.registerCount >= 2 }
            else -> null
        } ?: refuse("$where wraps the Like button without a component beside the click area")
        madeType(code, like.at - 2, component) ?: refuse("$where doesn't make the Like button itself")
    }
    val heartClass = classDefByOrNull(heartType) ?: refuse("$where makes the Like button from $heartType, which isn't there")
    val hearts = heartClass.methods.flatMap { method ->
        val body = method.code()
        body.indices.mapNotNull { dimenCallAt(body, it) }
    }
    val comments = commentWindow(code).mapNotNull { dimenCallAt(code, it) }
        .filter { call -> hearts.any { it.constructor == call.constructor } }
    val comment = comments.singleOrNull()
        ?: refuse("$where builds ${comments.size} buttons with the Like button's component and a dimen")
    val heart = hearts.filter { it.constructor == comment.constructor }.map { it.dimen }.distinct().singleOrNull()
        ?: refuse("$heartType builds its component with more than one dimen")
    if (heart ushr 16 != comment.dimen ushr 16) {
        refuse("$heartType's spacing 0x${heart.toString(16)} isn't the comment's kind of resource")
    }
    if (comment.register > 255) refuse("$where holds the Comment button's gap in v${comment.register}, out of a result's reach")
    val stub = mutableClassDefBy(SAVE_ROW).staticStub(HEART_SPACING, emptyList(), "I", 1)
        ?: refuse("$SAVE_ROW has no static $HEART_SPACING()I to fill")
    return FeedCommentSpacing(like.method, comment.constructor, comment.register, heart, stub)
}

/** [findFeedCommentSpacing] for [like], or null with a warning, so the heart still goes. Null without [like]. */
internal fun BytecodePatchContext.findFeedCommentSpacingOrWarn(like: FeedLikeButton?): FeedCommentSpacing? = like?.let {
    try {
        findFeedCommentSpacing(it)
    } catch (refusal: PatchException) {
        patchLog.warning("${refusal.message}. $PATCH goes in leaving the Comment button's gap when the Like button is hidden.")
        null
    }
}

/** A constructor taking one int, with the register it's handed in and the resource id a `const` loads there. */
private class DimenCall(val constructor: String, val register: Int, val dimen: Int)

/**
 * The [DimenCall] at [at]: a direct call of a constructor with one int and nothing wide, whose int
 * was last written by a `const` of a resource id, with nothing landing between the two. Null for
 * anything else.
 */
private fun dimenCallAt(code: List<Instruction>, at: Int): DimenCall? {
    val call = code[at]
    if (call.opcode != Opcode.INVOKE_DIRECT && call.opcode != Opcode.INVOKE_DIRECT_RANGE) return null
    val constructor = (call as ReferenceInstruction).reference as? MethodReference ?: return null
    if (constructor.name != "<init>") return null
    val parameters = constructor.parameterTypes.map(CharSequence::toString)
    if (parameters.count { it == "I" } != 1 || parameters.any { it == "J" || it == "D" }) return null
    val slot = 1 + parameters.indexOf("I")
    val register = when (call) {
        is RegisterRangeInstruction -> call.startRegister + slot
        is FiveRegisterInstruction -> listOf(call.registerC, call.registerD, call.registerE, call.registerF, call.registerG)
            .take(call.registerCount).getOrNull(slot)
        else -> null
    } ?: return null
    val write = (at - 1 downTo 0).firstOrNull { back ->
        val written = code[back]
        written.opcode.setsRegister() && (written as? OneRegisterInstruction)?.registerA.let {
            it == register || written.opcode.setsWideRegister() && it == register - 1
        }
    } ?: return null
    val load = code[write]
    if (load.opcode !in setOf(Opcode.CONST, Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST_HIGH16)) return null
    val dimen = (load as NarrowLiteralInstruction).narrowLiteral
    if (dimen ushr 24 != 0x7f || (load as OneRegisterInstruction).registerA != register) return null
    if ((write + 1..at).any { branchesOnto(code, it).isNotEmpty() }) return null
    return DimenCall(constructor.toString(), register, dimen)
}

/** The type the object in [register] at [at] was made as with `new-instance`, followed back through plain moves. */
private fun madeType(code: List<Instruction>, at: Int, register: Int): String? {
    var wanted = register
    for (back in at - 1 downTo 0) {
        val written = code[back]
        if (!written.opcode.setsRegister() || (written as? OneRegisterInstruction)?.registerA != wanted) continue
        when (written.opcode) {
            Opcode.NEW_INSTANCE -> return ((written as ReferenceInstruction).reference as TypeReference).type
            Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16 -> wanted = (written as TwoRegisterInstruction).registerB
            else -> return null
        }
    }
    return null
}

/** The indexes between the builder's [COMMENT_COMPONENT] and [SHARE_COMPONENT] loads, empty without both in that order. */
private fun commentWindow(code: List<Instruction>): IntRange {
    fun loadOf(text: String) = code.indexOfFirst {
        (it.opcode == Opcode.CONST_STRING || it.opcode == Opcode.CONST_STRING_JUMBO) &&
            ((it as ReferenceInstruction).reference as StringReference).string == text
    }
    val from = loadOf(COMMENT_COMPONENT)
    val share = loadOf(SHARE_COMPONENT)
    return if (from < 0 || share < from) IntRange.EMPTY else from + 1 until share
}

/** The indexes in [commentWindow] calling [constructor]. */
private fun commentConstructions(code: List<Instruction>, constructor: String): List<Int> =
    commentWindow(code).filter { (code[it] as? ReferenceInstruction)?.reference?.toString() == constructor }

/**
 * The type of the object [holder]'s toString prints after [label]: the field of its own whose value
 * the next `append(Object)` hands over. 456 reads every field into a register at the top and copies
 * it back right before appending it, so the value is followed back through those copies.
 */
private fun printedObjectType(holder: com.android.tools.smali.dexlib2.iface.ClassDef, label: String): String {
    val code = holder.methods.single { it.isToString() }.code()
    val loads = code.indices.filter {
        (code[it].opcode == Opcode.CONST_STRING || code[it].opcode == Opcode.CONST_STRING_JUMBO) &&
            ((code[it] as ReferenceInstruction).reference as com.android.tools.smali.dexlib2.iface.reference.StringReference).string == label
    }
    val load = loads.singleOrNull() ?: refuse("${holder.type}->toString loads \"$label\" ${loads.size} times")
    // The label's own append, then the value's.
    val appends = (load + 1 until minOf(code.size, load + 5)).filter { code[it].appendedObject() != null }
    val append = appends.firstOrNull { code[it].appendedObject()!!.second == "Ljava/lang/Object;" }
        ?: refuse("${holder.type}->toString prints something other than an object after \"$label\"")
    var register = code[append].appendedObject()!!.first
    var at = append
    repeat(COPY_REACH) {
        val writer = (at - 1 downTo 0).firstOrNull { code[it].writesRegister(register) }
            ?: refuse("${holder.type}->toString prints \"$label\" from a value it never loads")
        val write = code[writer]
        when (write.opcode) {
            Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16 -> {
                register = (write as com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction).registerB
                at = writer
            }
            Opcode.IGET_OBJECT -> {
                val field = (write as ReferenceInstruction).reference as com.android.tools.smali.dexlib2.iface.reference.FieldReference
                if (field.definingClass != holder.type || !field.type.startsWith("L")) {
                    refuse("${holder.type}->toString prints \"$label\" from something other than an object field of its own")
                }
                return field.type
            }
            else -> refuse("${holder.type}->toString prints \"$label\" from something other than a field")
        }
    }
    refuse("${holder.type}->toString copies what it prints as \"$label\" more than $COPY_REACH times")
}

private const val COPY_REACH = 4
private const val STRING_BUILDER = "Ljava/lang/StringBuilder;"

/** The register and parameter type this hands to `StringBuilder.append`, or null when it's no such call. */
private fun Instruction.appendedObject(): Pair<Int, String>? {
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE) return null
    val called = (this as ReferenceInstruction).reference as MethodReference
    if (called.definingClass != STRING_BUILDER || called.name != "append" || called.parameterTypes.size != 1) return null
    val register = when (this) {
        is FiveRegisterInstruction -> registerD
        is RegisterRangeInstruction -> startRegister + 1
        else -> return null
    }
    return register to called.parameterTypes.single().toString()
}

private fun Instruction.writesRegister(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val destination = (this as? OneRegisterInstruction)?.registerA ?: return false
    return destination == register || (opcode.setsWideRegister() && destination + 1 == register)
}

/** [classDef]'s type and every superclass's the app holds. */
private fun BytecodePatchContext.ancestorsOf(classDef: com.android.tools.smali.dexlib2.iface.ClassDef): Set<String> {
    val types = linkedSetOf(classDef.type)
    var superclass = classDef.superclass
    while (superclass != null && types.add(superclass)) superclass = classDefByOrNull(superclass)?.superclass
    return types
}

/** Whether this reads one of [owner]'s fields [names] holding a [type]. */
private fun Method.readsOwnField(owner: String, type: String, names: List<String>): Boolean =
    implementation?.instructions?.any { instruction ->
        val field = (instruction as? ReferenceInstruction)?.reference as? com.android.tools.smali.dexlib2.iface.reference.FieldReference
        instruction.opcode == Opcode.IGET_OBJECT && field != null && field.definingClass == owner && field.type == type &&
            field.name in names
    } == true

/** The like count flag's writes in Feed's action-row state of [type], hooked when [write] is called. */
internal class FeedLikeCount(val type: String, val writes: List<FeedStateWrite>, private val change: () -> Unit) {
    fun write() = change()
}

/** [findFeedLikeCount], or null with a warning, so Save and the Like button's switch still go in. */
internal fun BytecodePatchContext.findFeedLikeCountOrWarn(): FeedLikeCount? = try {
    findFeedLikeCount()
} catch (refusal: PatchException) {
    patchLog.warning("${refusal.message}. $PATCH goes in leaving the like count beside a hidden Like button.")
    null
}

private fun Instruction.referenceText(): String? = (this as? ReferenceInstruction)?.reference?.toString()

private fun Instruction.staticCall(): MethodReference? =
    takeIf { it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE }
        ?.let { (it as? ReferenceInstruction)?.reference as? MethodReference }

private fun Instruction.firstArgument(): Int? = when (this) {
    is RegisterRangeInstruction -> startRegister
    is FiveRegisterInstruction -> registerC
    else -> null
}

/**
 * Save, or Remove from saved on a post you saved, in the menu behind a feed post's three dots (#569):
 * Instagram's own options, which its menu already handles, added where anyone else's rows start and
 * kept by the short menu. The same patch lets the extension take the Save button off feed posts,
 * and the Like button with its count (#668), the count through the row's own state and the button
 * through the row's builder (D#877), so the row is laid out without them, and the newer, Compose look
 * of the row leaves both out the same way (#1138). Hide counts on posts takes the like, comment, share and repost counts off
 * with the buttons kept, and Hide Liked by the likes row under a post (#762). In the default
 * selection with every switch off.
 */
@Suppress("unused")
val saveInPostMenuPatch = bytecodePatch(
    name = "Save in the post menu",
    description = "Adds Save to the menu behind the three dots on posts in your feed, and switches that take the " +
        "Save button, the Like button, the counts or the \"Liked by\" line off them. Starts off. Turn them on in " +
        "HushGram settings > Feed.",
) {
    category("Fixes")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod(FEED_SAVE_STATUS)
        val row = findFeedSaveRow()
        val likeCount = findFeedLikeCountOrWarn()
        val likesRows = findLikesRowsOrWarn()
        val likeButton = findFeedLikeButtonOrWarn()
        val commentSpacing = findFeedCommentSpacingOrWarn(likeButton)
        val composeButtons = findComposeFeedButtonsOrWarn()
        row.write()
        likeCount?.write()
        // The comment comes after the heart in the builder, so its hook goes in first.
        commentSpacing?.write()
        likeButton?.write()
        composeButtons?.write()
        hideFeedCounts()
        likesRows?.write()
        enableStatus(FEED_SAVE_STATUS)
    }
}
