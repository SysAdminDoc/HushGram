/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.feed.comments

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.instagram.feed.FeedStateWrite
import app.morphe.patches.instagram.feed.feedRowState
import app.morphe.patches.instagram.feed.flagWrites
import app.morphe.patches.instagram.feed.isToString
import app.morphe.patches.instagram.feed.prepareFlagWrites
import app.morphe.patches.instagram.feed.printedFlag
import app.morphe.patches.instagram.feed.sameAs
import app.morphe.patches.instagram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.instagram.misc.extension.enableStatus
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.misc.extension.requireStatusMethod
import app.morphe.patches.instagram.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val PATCH = "Hide comments"
internal const val COMMENTS_FEED_STATE = "$EXTENSION_PACKAGE/feed/CommentsButton;->feedState(I)Z"

/**
 * The labels Feed's action-row state prints its comment flags under in its toString: whether the
 * row shows the Comment button, and whether it shows the comment count.
 */
internal const val COMMENTS_ENABLED_LABEL = ", isCommentsEnabled="
internal const val COMMENT_COUNT_LABEL = ", shouldShowCommentCountInUfi="

/**
 * Takes the Comment button and the comment count off the action row of posts in Feed and, with
 * switches of their own, Reply (#619) and the heart with its like count (#762) off each comment in
 * a comment sheet, AI labels like "AI-generated profile" off each comment's name line (#787), and
 * the comment box off the bottom of it (#762). In simple mode with every switch off, so nothing
 * changes until one is turned on. Reply comes off both comment lines the app has, the composable
 * one and the component row a post's comments sheet draws on 454. When neither matches, the patch
 * goes in without the Reply part and settings leave its switch out, and the same goes for the
 * heart when the row's like column doesn't match, for the AI label when the name line's read
 * of it doesn't, and for the row of comments from Facebook (#869) when the comment list's adds of
 * it don't. On the view comment sheet the comment box changes no code: the extension sets its row
 * gone while a screen shows it. The Meta AI search suggestion goes the same way, and from 460 the
 * runnable making it asks first (#1170), so the list's scroll-away header never slides the comments
 * for a hidden one. 457's Compose sheet (#850) has no view to set gone, so the box's
 * two hosts there ask the extension before composing it, when both are found. With Keep the counts
 * on (#1082), the reply icon, which shows how many replies a comment has, stays on the line, and
 * each place the Reply button starts a reply asks the extension first, so a tap on it does nothing.
 */
@Suppress("unused")
val hideCommentsPatch = bytecodePatch(
    name = "Hide comments",
    description = "Takes the Comment button and the comment count off posts in your feed. Other switches take " +
        "Reply, the heart and like count, or AI labels off each comment, and the comment box, its gift button, " +
        "the Meta AI search suggestion, the (i) button or the row of comments from Facebook off the comments. " +
        "All start off. Turn them on in HushGram settings > Comments.",
    default = true,
) {
    category("Comments")
    dependsOn(settingsPatch, instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    execute {
        requireStatusMethod("hideComments")
        requireStatusMethod(COMMENT_REPLY_STATUS)
        requireStatusMethod(COMMENT_LIKES_STATUS)
        requireStatusMethod(COMMENT_AI_LABEL_STATUS)
        requireStatusMethod(COMMENT_ABOUT_BUTTON_STATUS)
        requireStatusMethod(COMMENT_FACEBOOK_ROW_STATUS)
        val state = findFeedCommentState()
        val reply = findCommentReplyOrWarn()
        val rowReply = findCommentRowReplyOrWarn()
        val replyTaps = findReplyTapsOrWarn()
        val rowLikes = findCommentRowLikesOrWarn()
        val composedLikes = findComposedRowLikesOrWarn()
        val actionRowLikes = findComposedActionRowLikesOrWarn()
        val composedBox = findComposedCommentBoxOrWarn()
        val aiLabel = findCommentAiLabelOrWarn()
        val about = findCommentAboutOrWarn()
        val aboutRow = findCommentAboutRowOrWarn()
        val facebookRow = findCommentFacebookRowOrWarn()
        val searchPrompt = findCommentSearchPromptOrWarn()
        prepareFeedComments(state)()
        reply?.let { hideCommentReply(it) }
        rowReply?.let { hideCommentRowReply(it) }
        replyTaps?.let { leaveReplyTapsOut(it) }
        rowLikes?.let { hideCommentRowLikes(it) }
        composedLikes?.let { hideComposedRowLikes(it) }
        actionRowLikes?.let { hideComposedActionRowLikes(it) }
        composedBox?.let { hideComposedCommentBox(it) }
        aiLabel?.let { hideCommentAiLabel(it) }
        about?.let { hideCommentAbout(it) }
        aboutRow?.let { hideCommentAboutRow(it) }
        facebookRow?.let { hideCommentFacebookRow(it) }
        searchPrompt?.write()
        if (reply != null || rowReply != null) enableStatus(COMMENT_REPLY_STATUS)
        if (rowLikes != null || composedLikes != null || actionRowLikes != null) enableStatus(COMMENT_LIKES_STATUS)
        if (aiLabel != null) enableStatus(COMMENT_AI_LABEL_STATUS)
        if (about != null || aboutRow != null) enableStatus(COMMENT_ABOUT_BUTTON_STATUS)
        if (facebookRow != null) enableStatus(COMMENT_FACEBOOK_ROW_STATUS)
        enableStatus("hideComments")
    }
}

private fun refuse(detail: String): Nothing = throw PatchException("$PATCH: $detail")

/** Feed's action-row state, its two comment flags, and every constructor write of them. */
internal class FeedCommentState(val type: String, val flags: List<FieldReference>, val writes: List<FeedStateWrite>)

/**
 * Feed draws each post's action row from an immutable state whose toString prints whether the row
 * shows the Comment button after [COMMENTS_ENABLED_LABEL], and whether it shows the comment count
 * after [COMMENT_COUNT_LABEL]. Each is a final boolean field of the state's own, set only by its
 * constructors, and on 450 the action row's binders skip the button and the count when it's false.
 * Its writes are read as the constructor is now, so one Hide the Repost button has already hooked
 * is found where it sits.
 *
 * Fails before any change when no class prints the label or more than one does, when either label
 * isn't followed by such a flag, when both name the same one, when a method other than a
 * constructor sets one or none sets it, or when a write has no register for the answer.
 */
internal fun BytecodePatchContext.findFeedCommentState(): FeedCommentState {
    val state = feedRowState(PATCH, COMMENTS_ENABLED_LABEL)
    val toString = state.methods.single { it.isToString() }
    val flags = listOf(COMMENTS_ENABLED_LABEL, COMMENT_COUNT_LABEL).map { toString.printedFlag(PATCH, state.type, it) }
    if (flags[0].sameAs(flags[1])) refuse("${state.type}->toString prints one flag for both the button and the count")
    val stored = mutableClassDefBy(state.type)
    val writes = flags.zip(listOf(COMMENTS_ENABLED_LABEL, COMMENT_COUNT_LABEL)).flatMap { (flag, label) ->
        flagWrites(PATCH, stored, flag).ifEmpty {
            refuse("${state.type}'s constructor never sets what it prints as \"$label\"")
        }
    }
    return FeedCommentState(state.type, flags, writes)
}

/**
 * Checks every write and answers the change, made only when called: right before each constructor
 * write of a comment flag, the value goes through [COMMENTS_FEED_STATE], so a state built while the
 * switch is on keeps the button and its count off however often Feed draws the row from it.
 */
internal fun BytecodePatchContext.prepareFeedComments(found: FeedCommentState) =
    prepareFlagWrites(PATCH, found.type, "comment", found.writes, COMMENTS_FEED_STATE)
