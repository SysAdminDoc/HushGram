/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.category;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.onFlip;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.skipLanguagesRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.toggle;

import android.content.Context;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;

import java.util.Set;

import app.hushgram.extension.instagram.feed.CommentBox;
import app.hushgram.extension.instagram.feed.CommentEmojiRow;
import app.hushgram.extension.instagram.feed.CommentGifs;
import app.hushgram.extension.instagram.feed.CommentSheetExtras;
import app.hushgram.extension.shared.L10n;

/** Builds the Comments category of HushGram settings. */
final class CommentsCategory {
    private CommentsCategory() { }

    static void add(HushgramPreferenceFragment page, PreferenceScreen screen, Context context, Set<PatchFamily> build) {
        if (build.contains(PatchFamily.COMMENT_COPY) || build.contains(PatchFamily.COMMENT_PHOTO)
                || build.contains(PatchFamily.HIDE_COMMENTS) || build.contains(PatchFamily.COMMENT_EMOJI_ROW)
                || build.contains(PatchFamily.COMMENT_KEYBOARD) || build.contains(PatchFamily.COMMENT_LINE_BREAKS)
                || build.contains(PatchFamily.COMMENT_GIFS)
                || build.contains(PatchFamily.COMMENT_SEARCH) || build.contains(PatchFamily.COMMENT_PHOTO_BACK)
                || build.contains(PatchFamily.COMMENT_TAP_REPLY) || build.contains(PatchFamily.COMMENT_GIF_FULL_SCREEN)
                || build.contains(PatchFamily.COMMENT_PHOTO_ZOOM) || build.contains(PatchFamily.COMMENT_TRANSLATE)) {
            PreferenceCategory comments = category(screen, L10n.t("Comments"), SettingsIcons.COMMENTS,
                    L10n.t("Copy, save or hide comments."));
            if (build.contains(PatchFamily.COMMENT_COPY)) {
                comments.addPreference(toggle(context, Settings.COPY_COMMENTS, L10n.t("Copy comment"),
                        L10n.t("Adds Copy to a selected comment's menu. Copies the original text, including line breaks.")));
                comments.addPreference(toggle(context, Settings.COPY_COMMENTS_WITHOUT_MENTIONS, L10n.t("Copy without the @names at the start"),
                        L10n.t("When a comment starts with @names, like most replies do, Copy leaves them out. The comment in Instagram stays the same.")));
                comments.addPreference(toggle(context, Settings.SELECT_TEXT, L10n.t("Select text to copy"),
                        L10n.t("Adds Select text to a selected comment's menu, a post's details and a profile's menu. It opens the text in a window where you can select part of it and copy it. Links work there.")));
                if (PatchFamily.commentAuthorInBuild()) {
                    comments.addPreference(toggle(context, Settings.COPY_COMMENT_AUTHORS, L10n.t("Copy the commenter's username"),
                            L10n.t("Adds Copy username to a selected comment's menu, for the account that wrote it.")));
                    comments.addPreference(toggle(context, Settings.COMMENT_MENU_PROFILE, L10n.t("View the commenter's profile"),
                            L10n.t("Adds View profile to a selected comment's menu, for the account that wrote it.")));
                    if (PatchFamily.commentSendInBuild()) {
                        comments.addPreference(toggle(context, Settings.COMMENT_MENU_SEND, L10n.t("Send a comment in a chat"),
                                L10n.t("Adds Send in a chat to a selected comment's menu. It opens the post's share sheet with the comment's text in the message box. Nothing is sent until you tap Send.")));
                    }
                    if (build.contains(PatchFamily.COMMENT_TRANSLATE)) {
                        comments.addPreference(toggle(context, Settings.COMMENT_MENU_TRANSLATE, L10n.t("Translate from a comment's menu"),
                                L10n.t("Adds Translate to a selected comment's menu while Instagram offers to translate it, as if you'd tapped See translation.")));
                    }
                    comments.addPreference(toggle(context, Settings.SAVE_COMMENTS, L10n.t("Save comments"),
                            L10n.t("Adds Save comment to a selected comment's menu. It keeps the text, who wrote it, a link to the post and when it went up, on your phone only.")));
                    comments.addPreference(HushgramPreferenceFragment.savedCommentsRow(context));
                }
            }
            if (build.contains(PatchFamily.COMMENT_PHOTO)) {
                comments.addPreference(toggle(context, Settings.SAVE_COMMENT_PHOTOS, L10n.t("Save comment photo"),
                        L10n.t("Press and hold a comment that has its own photo, GIF or sticker, and its menu gets Save. Saves the largest size Instagram sent.")));
                if (PatchFamily.commentGifReplyInBuild()) {
                    comments.addPreference(toggle(context, Settings.REPLY_WITH_COMMENT_GIFS, L10n.t("Reply with a comment's GIF"),
                            L10n.t("When a comment has a GIF, its menu gets a GIF reply that sends that same GIF back as your reply, animated.")));
                }
                if (PatchFamily.commentGifNameInBuild()) {
                    comments.addPreference(toggle(context, Settings.SHOW_COMMENT_GIF_NAMES, L10n.t("Show a comment GIF's name"),
                            L10n.t("When a comment has a GIF or sticker, its menu shows its name. Tap the name to copy it.")));
                }
                if (PatchFamily.commentGifPickInBuild()) {
                    comments.addPreference(toggle(context, Settings.SEND_SAVED_GIFS, L10n.t("Send saved GIFs as GIFs"),
                            L10n.t("A comment GIF you saved with Save comment photo, picked from your gallery in the comment box, goes up right away as the same GIF, animated. Other pictures go up as before.")));
                }
                if (PatchFamily.commentGifFavoritesInBuild()) {
                    comments.addPreference(toggle(context, Settings.FAVORITE_COMMENT_GIFS, L10n.t("Favorite comment GIFs"),
                            L10n.t("A comment GIF's menu can add it to your favorites, and any comment's menu gets Reply with a favorite GIF.")));
                    if (PatchFamily.commentGifInstagramInBuild()) {
                        comments.addPreference(HushgramPreferenceFragment.favoriteGifPlaceRow(context));
                    }
                }
            }
            if (build.contains(PatchFamily.COMMENT_COPY) || build.contains(PatchFamily.COMMENT_PHOTO)) {
                comments.addPreference(page.commentMenuItemsRow(context));
            }
            if (build.contains(PatchFamily.HIDE_COMMENTS)) {
                comments.addPreference(toggle(context, Settings.HIDE_COMMENTS, L10n.t("Hide comments"),
                        L10n.t("Takes the Comment button and the comment count off the posts in your feed.")));
                if (PatchFamily.commentReplyInBuild()) {
                    comments.addPreference(toggle(context, Settings.HIDE_COMMENT_REPLY, L10n.t("Hide Reply on comments"),
                            L10n.t("Takes Reply off each comment in a post's or reel's comments. View more replies stays, so you can still open them.")));
                }
                if (PatchFamily.commentLikesInBuild()) {
                    comments.addPreference(toggle(context, Settings.HIDE_COMMENT_LIKES, L10n.t("Hide likes on comments"),
                            L10n.t("Takes the heart and the like count off each comment in a post's or reel's comments.")));
                }
                if (PatchFamily.commentReplyInBuild() || PatchFamily.commentLikesInBuild()) {
                    comments.addPreference(toggle(context, Settings.COMMENT_KEEP_COUNTS, L10n.t("Keep the counts on comments"),
                            L10n.t("While Hide Reply on comments or Hide likes on comments is on, each comment keeps its "
                                    + "heart, like count and reply count, and tapping them does nothing.")));
                }
                if (PatchFamily.commentAiLabelInBuild()) {
                    comments.addPreference(toggle(context, Settings.HIDE_COMMENT_AI_LABELS, L10n.t("Hide AI labels on comments"),
                            L10n.t("Takes AI-generated profile and similar AI labels off the line with a commenter's name. The name and the time stay.")));
                }
                comments.addPreference(onFlip(toggle(context, Settings.HIDE_COMMENT_SEARCH_PROMPT, L10n.t("Hide search suggestions in comments"),
                        L10n.t("Takes the Meta AI search suggestion off the top of a post's or reel's comments. Not every post has one.")),
                        CommentSheetExtras::promptSwitchChanged));
                if (PatchFamily.commentAboutButtonInBuild()) {
                    comments.addPreference(toggle(context, Settings.HIDE_COMMENT_ABOUT_BUTTON, L10n.t("Hide the (i) button in comments"),
                            L10n.t("Takes the (i) button off the top right of a post's or reel's comments, and the row with an (i) that can sit above a reel's first comment. Not every post has them.")));
                }
                if (PatchFamily.commentFacebookRowInBuild()) {
                    comments.addPreference(toggle(context, Settings.HIDE_COMMENT_FACEBOOK_ROW, L10n.t("Hide comments from Facebook"),
                            L10n.t("Takes the row that opens a post's comments from Facebook, like 18 comments from Facebook, out of its comments. Not every post has one.")));
                }
                comments.addPreference(onFlip(toggle(context, Settings.HIDE_COMMENT_BOX, L10n.t("Hide the comment box"),
                        L10n.t("Takes the comment box, with your picture and Post, off the bottom of a post's or reel's comments. Turn it off when you want to comment.")),
                        CommentBox::switchChanged));
                comments.addPreference(onFlip(toggle(context, Settings.HIDE_COMMENT_GIFT_BUTTON, L10n.t("Hide the gift button"),
                        L10n.t("Takes the gift button off the right end of the comment box. The box itself stays.")),
                        CommentSheetExtras::giftSwitchChanged));
            }
            if (build.contains(PatchFamily.COMMENT_EMOJI_ROW)) {
                comments.addPreference(onFlip(toggle(context, Settings.HIDE_COMMENT_EMOJI_ROW, L10n.t("Hide the emoji row"),
                        L10n.t("Takes the row of quick emoji off above the comment box. The box itself stays.")),
                        CommentEmojiRow::switchChanged));
            }
            if (build.contains(PatchFamily.COMMENT_KEYBOARD)) {
                comments.addPreference(toggle(context, Settings.COMMENT_KEYBOARD_DOWN, L10n.t("Open comments without the keyboard"),
                        L10n.t("Comments open with the keyboard down. A tap in the comment box, or on Reply, still brings it up.")));
            }
            if (build.contains(PatchFamily.COMMENT_LINE_BREAKS)) {
                comments.addPreference(toggle(context, Settings.COMMENT_LINE_BREAKS, L10n.t("Line breaks in comments"),
                        L10n.t("The keyboard shows Return instead of Send while you write a comment, so you can start a new line. Post still sends it.")));
            }
            if (build.contains(PatchFamily.COMMENT_PHOTO_BACK)) {
                comments.addPreference(toggle(context, Settings.COMMENT_PHOTO_BACK, L10n.t("Back closes the comment photo"),
                        L10n.t("Back on a photo you opened from a comment closes the photo and leaves the comments open, instead of closing the comments under it.")));
            }
            if (build.contains(PatchFamily.COMMENT_TAP_REPLY)) {
                comments.addPreference(toggle(context, Settings.COMMENT_TAP_NO_REPLY, L10n.t("Don't reply on comment tap"),
                        L10n.t("Tapping a comment no longer opens the reply bar and the keyboard. Reply under the comment still does.")));
            }
            if (build.contains(PatchFamily.COMMENT_GIF_FULL_SCREEN)) {
                comments.addPreference(toggle(context, Settings.COMMENT_GIF_FULL_SCREEN, L10n.t("Open comment GIFs full screen"),
                        L10n.t("Tapping a GIF in a comment opens it full screen instead of starting a reply.")));
                comments.addPreference(toggle(context, Settings.SHOW_FULL_SCREEN_GIF_NAMES, L10n.t("Name on full screen GIFs"),
                        L10n.t("A GIF you open full screen shows its name under it, with Copy name.")));
            }
            if (build.contains(PatchFamily.COMMENT_PHOTO_ZOOM)) {
                comments.addPreference(toggle(context, Settings.ZOOM_COMMENT_PHOTOS, L10n.t("Zoom comment photos"),
                        L10n.t("Tapping a photo in a comment opens it full screen, where you can zoom in.")));
            }
            if (build.contains(PatchFamily.COMMENT_TRANSLATE)) {
                comments.addPreference(toggle(context, Settings.AUTO_TRANSLATE_COMMENTS, L10n.t("Translate comments automatically"),
                        L10n.t("Comments and post captions Instagram offers to translate are translated as they show, as if you'd tapped See translation, one a second.")));
                comments.addPreference(skipLanguagesRow(context));
            }
            if (build.contains(PatchFamily.COMMENT_GIFS)) {
                comments.addPreference(onFlip(toggle(context, Settings.HIDE_COMMENT_GIFS, L10n.t("Hide GIFs in comments"),
                        L10n.t("Takes GIFs and stickers out of comments, and the GIF button off the comment box. A comment with words keeps them. One that's only a GIF goes, along with its replies.")),
                        CommentGifs::switchChanged));
            }
            if (build.contains(PatchFamily.COMMENT_SEARCH)) {
                comments.addPreference(toggle(context, Settings.COMMENT_SEARCH, L10n.t("Search comments"),
                        L10n.t("Adds a search box above a post's comments. Type a word or a name and the comments scroll to the next one that has it. Replies you haven't opened aren't searched.")));
                comments.addPreference(toggle(context, Settings.COMMENT_KEEP_PLACE, L10n.t("Keep your place in comments"),
                        L10n.t("Opening the same post's or reel's comments again takes you back to where you left off in them.")));
                if (PatchFamily.commentSortInBuild()) {
                    comments.addPreference(toggle(context, Settings.COMMENT_SORT_LIKES, L10n.t("Sort comments by likes"),
                            L10n.t("The comments already loaded go in order of their likes, pinned ones first. Replies stay under their comment. No more comments are loaded for it.")));
                }
                if (PatchFamily.commentOddsInBuild()) {
                    comments.addPreference(toggle(context, Settings.COMMENT_GIVEAWAY_ODDS, L10n.t("Giveaway odds"),
                            L10n.t("A line over a post's comments says how many of the comments loaded are yours, as a share, and how many the post has. Replies don't count as entries. Scroll to load more.")));
                }
            }
        }
    }
}
