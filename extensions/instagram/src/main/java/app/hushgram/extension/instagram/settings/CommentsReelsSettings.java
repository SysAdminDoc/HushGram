/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static java.lang.Boolean.FALSE;
import static java.lang.Boolean.TRUE;
import static app.hushgram.extension.shared.settings.Setting.parent;
import static app.hushgram.extension.shared.settings.Setting.parentsAny;

import app.hushgram.extension.instagram.feed.CaptionLines;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.EnumSetting;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.LongSetting;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.StringSetting;

/**
 * Comments, saving from profiles and chats, the lines and captions of posts, and the buttons, clear mode,
 * burn-in guard and likes of reels: part of {@link Settings}, which extends this through the other parts,
 * so every field here is still {@code Settings.X} to its callers. The parts keep the order the fields had
 * in Settings, so a full initialization constructs them in that order.
 */
@SuppressWarnings("unused")
public class CommentsReelsSettings extends LookProfileSettings {
    /** An explicit Copy action for original comment text. Off until enabled. */
    public static final BooleanSetting COPY_COMMENTS =
            new BooleanSetting("hushgram_copy_comments", FALSE);

    /**
     * Copy comment leaves out the @names a comment starts with, the way a reply begins (#270).
     * The comment in Instagram is untouched. Off until enabled.
     */
    public static final BooleanSetting COPY_COMMENTS_WITHOUT_MENTIONS =
            new BooleanSetting("hushgram_copy_comments_without_mentions", FALSE, parent(COPY_COMMENTS));

    /**
     * A selected comment's menu gets Copy username, for the account that wrote it
     * ({@link app.hushgram.extension.instagram.comment.CommentAuthor}). Off until enabled.
     */
    public static final BooleanSetting COPY_COMMENT_AUTHORS =
            new BooleanSetting("hushgram_copy_comment_authors", FALSE);

    /**
     * Select text to copy (#492): a comment's menu, a post's details and a profile's menu get a Select text row
     * ({@link app.hushgram.extension.instagram.comment.SelectText}). Off until enabled.
     */
    public static final BooleanSetting SELECT_TEXT =
            new BooleanSetting("hushgram_select_text", FALSE);

    /**
     * Items in the comment menu (#1114): the rows left out of the menu you get holding a comment, with
     * commas between, any of {@link app.hushgram.extension.instagram.comment.CommentMenuItems#OFFERED}.
     * Nothing named is the start, so every row shows. Read each time the menu opens.
     */
    public static final StringSetting HIDDEN_COMMENT_MENU_ITEMS =
            new StringSetting("hushgram_hidden_comment_menu_items", "");

    /**
     * Items when you hold a grid post (#603): the items left out of the menu under a post held up from
     * a grid, with commas between, any of {@link app.hushgram.extension.instagram.feed.PeekItems#OFFERED}.
     * Nothing named is the start, so every item shows. Read each time the menu opens.
     */
    public static final StringSetting HIDDEN_PEEK_ITEMS = new StringSetting("hushgram_hidden_peek_items", "");

    /**
     * View profile in a selected comment's menu (#944), for the account that wrote it
     * ({@link app.hushgram.extension.instagram.comment.CommentProfile}). Off until enabled.
     */
    public static final BooleanSetting COMMENT_MENU_PROFILE =
            new BooleanSetting("hushgram_comment_menu_profile", FALSE);

    /**
     * Translate in a selected comment's menu while Instagram offers to translate it (#944), asked the
     * way See translation asks ({@link app.hushgram.extension.instagram.comment.CommentTranslate}).
     * Off until enabled.
     */
    public static final BooleanSetting COMMENT_MENU_TRANSLATE =
            new BooleanSetting("hushgram_comment_menu_translate", FALSE);

    /**
     * Send in a chat in a selected comment's menu (#1244): the post's share sheet with the comment's
     * text in the message box ({@link app.hushgram.extension.instagram.comment.CommentSend}). Nothing
     * is sent until you tap Send. Off until enabled.
     */
    public static final BooleanSetting COMMENT_MENU_SEND =
            new BooleanSetting("hushgram_comment_menu_send", FALSE);

    /**
     * Save comment in a selected comment's menu (#1243): keeps the comment's text, who wrote it, its
     * post's link and its time on a list on the phone
     * ({@link app.hushgram.extension.instagram.comment.SavedComments}). Off until enabled.
     */
    public static final BooleanSetting SAVE_COMMENTS =
            new BooleanSetting("hushgram_save_comments", FALSE);

    /** An explicit Save action for a photo, GIF or sticker the comment itself carries. Off until enabled. */
    public static final BooleanSetting SAVE_COMMENT_PHOTOS =
            new BooleanSetting("hushgram_save_comment_photos", FALSE);

    /** A GIF reply for a comment carrying a GIF, sending that same GIF back (#402). Off until enabled. */
    public static final BooleanSetting REPLY_WITH_COMMENT_GIFS =
            new BooleanSetting("hushgram_reply_with_comment_gifs", FALSE);

    /** A comment's GIF or sticker shows its name in the comment's menu (#502). Off until enabled. */
    public static final BooleanSetting SHOW_COMMENT_GIF_NAMES =
            new BooleanSetting("hushgram_show_comment_gif_names", FALSE);

    /**
     * A comment's GIF that Save comment photo put in the gallery, picked there in the comment box,
     * goes up as that GIF, animated, and not as a still of it (#402). Off until enabled.
     */
    public static final BooleanSetting SEND_SAVED_GIFS =
            new BooleanSetting("hushgram_send_saved_gifs", FALSE);

    /**
     * A comment GIF's menu can keep it in HushGram's favorite GIFs, and any comment's menu gets
     * Reply with a favorite GIF once there are some
     * ({@link app.hushgram.extension.instagram.comment.CommentGifFavorites}, #931). Read at each
     * menu, so it needs no restart. Off to start.
     */
    public static final BooleanSetting FAVORITE_COMMENT_GIFS =
            new BooleanSetting("hushgram_favorite_comment_gifs", FALSE);

    /**
     * Where {@link #FAVORITE_COMMENT_GIFS} puts a GIF you add (#1136): HushGram's list alone, or that
     * list and the favorites in Instagram's own GIF picker, through the save Instagram runs for a GIF
     * in a chat ({@link app.hushgram.extension.instagram.comment.CommentGifInstagram}). Read at each
     * tap. Starts on HushGram's list.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.comment.FavoriteGifPlace> FAVORITE_GIFS_PLACE =
            new EnumSetting<>("hushgram_favorite_comment_gifs_place",
                    app.hushgram.extension.instagram.comment.FavoriteGifPlace.HUSHGRAM, parent(FAVORITE_COMMENT_GIFS));

    /**
     * The menu on someone's profile gets Save profile picture
     * ({@link app.hushgram.extension.instagram.download.ProfilePicture}). Off until enabled.
     */
    public static final BooleanSetting SAVE_PROFILE_PICTURES =
            new BooleanSetting("hushgram_save_profile_pictures", FALSE);

    /**
     * The menu on someone's profile gets View profile picture, which opens their picture full
     * screen ({@link app.hushgram.extension.instagram.download.ProfilePicture}). Off until enabled.
     */
    public static final BooleanSetting VIEW_PROFILE_PICTURES =
            new BooleanSetting("hushgram_view_profile_pictures", FALSE);

    /**
     * The menu on someone's profile gets Copy username and Copy bio
     * ({@link app.hushgram.extension.instagram.download.ProfilePicture}). Off until enabled.
     */
    public static final BooleanSetting COPY_PROFILE_TEXT =
            new BooleanSetting("hushgram_copy_profile_text", FALSE);

    /**
     * The menu on someone's profile gets Save profile, or Remove from saved once it's saved, and
     * the Saved profiles page lists those accounts to open again (#629). The list stays on this
     * phone, apart from Instagram's Favorites and Following, and out of settings backups and the
     * diagnostic report ({@link app.hushgram.extension.instagram.download.SavedProfiles}). Starts off.
     */
    public static final BooleanSetting SAVED_PROFILES =
            new BooleanSetting("hushgram_saved_profiles", FALSE);

    /**
     * A button next to the three dots on a profile opens a menu of the profile actions switched on
     * above ({@link app.hushgram.extension.instagram.download.ProfileExtras}). The three-dot menu
     * keeps its rows. Off until enabled, and greyed until one of those actions is on.
     */
    public static final BooleanSetting PROFILE_EXTRAS_BUTTON =
            new BooleanSetting("hushgram_profile_extras_button", FALSE,
                    parentsAny(SAVE_PROFILE_PICTURES, VIEW_PROFILE_PICTURES, COPY_PROFILE_TEXT, SAVED_PROFILES));

    /**
     * An (i) on a profile, next to the three dots, opens Instagram's About this account for that
     * account ({@link app.hushgram.extension.instagram.download.ProfileExtras}). Instagram dropped
     * its own. Off until enabled.
     */
    public static final BooleanSetting ABOUT_ACCOUNT_BUTTON =
            new BooleanSetting("hushgram_about_account_button", FALSE);

    /**
     * A long press on the picture at the top of a profile opens the whole square picture full size,
     * with Save, in place of Instagram's own preview (#737,
     * {@link app.hushgram.extension.instagram.download.ProfilePictureHold}). A tap stays Instagram's.
     * Off until enabled.
     */
    public static final BooleanSetting PROFILE_PICTURE_LONG_PRESS =
            new BooleanSetting("hushgram_profile_picture_long_press", FALSE);

    /**
     * A tap on the picture at the top of a profile with a story ring opens the story whenever
     * Instagram has it, where Instagram sometimes opens the picture instead (#823,
     * {@link app.hushgram.extension.instagram.download.ProfileRingTap}). Off until enabled.
     */
    public static final BooleanSetting RING_TAP_OPENS_STORY =
            new BooleanSetting("hushgram_ring_tap_opens_story", FALSE);

    /**
     * A voice message's menu in a chat gets Save
     * ({@link app.hushgram.extension.instagram.download.VoiceMessage}). Off until enabled.
     */
    public static final BooleanSetting DOWNLOAD_VOICE_MESSAGES =
            new BooleanSetting("hushgram_download_voice_messages", FALSE);

    /**
     * A plain photo or video's menu in a chat gets Save
     * ({@link app.hushgram.extension.instagram.download.DmMediaSave}). One sent to be viewed once
     * or replayed never gets it, whatever this or any other switch says. Off to start.
     */
    public static final BooleanSetting SAVE_DM_MEDIA =
            new BooleanSetting("hushgram_save_dm_media", FALSE);

    /**
     * Feed's action rows leave out the Comment button and the comment count
     * ({@link app.hushgram.extension.instagram.feed.CommentsButton}). Read as each row's state is
     * built, so a post already drawn changes the next time Feed draws it. Off to start.
     */
    public static final BooleanSetting HIDE_COMMENTS =
            new BooleanSetting("hushgram_hide_comments", FALSE);

    /**
     * A comment in a post's or reel's comments leaves Reply out of the line under its text, while
     * View more replies stays (#619, {@link app.hushgram.extension.instagram.feed.CommentReply}).
     * Read as each comment is drawn, so comments already on screen change the next time they're
     * drawn. Off to start.
     */
    public static final BooleanSetting HIDE_COMMENT_REPLY =
            new BooleanSetting("hushgram_hide_comment_reply", FALSE);

    /**
     * A comment in a post's or reel's comments leaves out the heart and the like count beside its
     * text (#762, {@link app.hushgram.extension.instagram.feed.CommentLikes}). Read as each comment
     * row is built, so comments already on screen change the next time they're built. Off to start.
     */
    public static final BooleanSetting HIDE_COMMENT_LIKES =
            new BooleanSetting("hushgram_hide_comment_likes", FALSE);

    /**
     * With {@link #HIDE_COMMENT_REPLY} or {@link #HIDE_COMMENT_LIKES} on, a comment keeps what it
     * shows and loses only what a tap does (#1082): the heart and its like count stay and a tap or a
     * double tap likes nothing, and the reply icon with its reply count stays and a tap starts no
     * reply. The Reply text button still goes. Off to start.
     */
    public static final BooleanSetting COMMENT_KEEP_COUNTS =
            new BooleanSetting("hushgram_comment_keep_counts", FALSE);

    /**
     * A comment in a post's or reel's comments leaves the AI label, "AI-generated profile" or "AI
     * creator", out of the line with its name, and the dot before it (#787,
     * {@link app.hushgram.extension.instagram.feed.CommentAiLabel}). Read as each comment row is
     * built, so comments already on screen change the next time they're built. Off to start.
     */
    public static final BooleanSetting HIDE_COMMENT_AI_LABELS =
            new BooleanSetting("hushgram_hide_comment_ai_labels", FALSE);

    /**
     * A post's or reel's comments leave out the comment box at the bottom (#762,
     * {@link app.hushgram.extension.instagram.feed.CommentBox}). Read before each frame of a resumed
     * screen, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_COMMENT_BOX =
            new BooleanSetting("hushgram_hide_comment_box", FALSE);

    /**
     * A post's or reel's comments leave out the Meta AI search prompt some sheets show above the
     * comments (#869, {@link app.hushgram.extension.instagram.feed.CommentSheetExtras}). Read before
     * each frame of a resumed screen, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_COMMENT_SEARCH_PROMPT =
            new BooleanSetting("hushgram_hide_comment_search_prompt", FALSE);

    /**
     * The comment box leaves out the gift button at its right end (#869,
     * {@link app.hushgram.extension.instagram.feed.CommentSheetExtras}). Read before each frame of a
     * resumed screen, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_COMMENT_GIFT_BUTTON =
            new BooleanSetting("hushgram_hide_comment_gift_button", FALSE);

    /**
     * The row above a post's or reel's comments leaves out the (i) button some sheets draw at its
     * right end (#869, {@link app.hushgram.extension.instagram.feed.CommentAboutButton}). Read as the
     * row is built, so the next comments opened change. Off to start.
     */
    public static final BooleanSetting HIDE_COMMENT_ABOUT_BUTTON =
            new BooleanSetting("hushgram_hide_comment_about_button", FALSE);

    /**
     * A post's or reel's comments leave out the row that opens its comments from Facebook, "18
     * comments from Facebook" in English (#869, {@link app.hushgram.extension.instagram.feed.CommentFacebookRow}).
     * Read as the comment list is built, so the next comments opened change. Off to start.
     */
    public static final BooleanSetting HIDE_COMMENT_FACEBOOK_ROW =
            new BooleanSetting("hushgram_hide_comment_facebook_row", FALSE);

    /**
     * The comment sheet leaves out the row of quick emoji above the comment box
     * ({@link app.hushgram.extension.instagram.feed.CommentEmojiRow}). Read before each frame of a
     * resumed screen, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_COMMENT_EMOJI_ROW =
            new BooleanSetting("hushgram_hide_comment_emoji_row", FALSE);

    /**
     * Comments lose their GIFs and stickers and the comment box its GIF button
     * ({@link app.hushgram.extension.instagram.feed.CommentGifs}). Read as each comment's row is
     * built and each frame of a resumed screen, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_COMMENT_GIFS =
            new BooleanSetting("hushgram_hide_comment_gifs", FALSE);

    /**
     * A search box above a post's comments that scrolls to the comments holding what's typed
     * ({@link app.hushgram.extension.instagram.comment.CommentSearch}). Read as each comments sheet
     * opens, so it needs no restart. Off to start (#560).
     */
    public static final BooleanSetting COMMENT_SEARCH =
            new BooleanSetting("hushgram_comment_search", FALSE);

    /**
     * Opening the same post's or reel's comments again scrolls back to where you were in them
     * ({@link app.hushgram.extension.instagram.comment.CommentPlace}), riding on Search comments' call
     * from each comments screen. Read as each comments sheet opens. Off to start (#895).
     */
    public static final BooleanSetting COMMENT_KEEP_PLACE =
            new BooleanSetting("hushgram_comment_keep_place", FALSE);

    /**
     * The comments a sheet has loaded go in order of their likes, pinned ones first, each reply
     * staying under its comment ({@link app.hushgram.extension.instagram.comment.CommentSort}).
     * Nothing more is loaded. Read each time the list changes. Off to start (#994).
     */
    public static final BooleanSetting COMMENT_SORT_LIKES =
            new BooleanSetting("hushgram_comment_sort_likes", FALSE);

    /**
     * A line under a post's comments search box saying how many of the comments loaded are yours,
     * out of how many, and how many the post has, as rough giveaway odds
     * ({@link app.hushgram.extension.instagram.comment.CommentOdds}). Replies don't count. Nothing
     * more is loaded. Read as each comments sheet opens and each time its list changes. Off to start (#1053).
     */
    public static final BooleanSetting COMMENT_GIVEAWAY_ODDS =
            new BooleanSetting("hushgram_comment_giveaway_odds", FALSE);

    /**
     * The comment sheet opens without bringing the keyboard up on its own
     * ({@link app.hushgram.extension.instagram.feed.CommentKeyboard}). A tap in the box still brings
     * it up. Read each time a sheet opens, so it needs no restart. Off to start.
     */
    public static final BooleanSetting COMMENT_KEYBOARD_DOWN =
            new BooleanSetting("hushgram_comment_keyboard_down", FALSE);

    /**
     * The comment box's keyboard shows Return instead of Send, so a comment can have line breaks
     * ({@link app.hushgram.extension.instagram.feed.CommentLineBreaks}, #1189). Read each time the
     * box takes focus, so it needs no restart. Off to start.
     */
    public static final BooleanSetting COMMENT_LINE_BREAKS =
            new BooleanSetting("hushgram_comment_line_breaks", FALSE);

    /**
     * Back on a photo opened from a comment closes the photo and leaves the comments sheet open
     * ({@link app.hushgram.extension.instagram.comment.CommentPhotoBack}), instead of closing the
     * sheet under the photo (#916). Read at each Back, so it needs no restart. On to start.
     */
    public static final BooleanSetting COMMENT_PHOTO_BACK =
            new BooleanSetting("hushgram_comment_photo_back", TRUE);

    /**
     * A tap on a comment's body leaves the reply bar and the keyboard closed
     * ({@link app.hushgram.extension.instagram.comment.CommentTapReply}). Reply under the comment
     * still opens one (#917). Read at each tap, so it needs no restart. Off to start.
     */
    public static final BooleanSetting COMMENT_TAP_NO_REPLY =
            new BooleanSetting("hushgram_comment_tap_no_reply", FALSE);

    /**
     * A tap on a comment's GIF or sticker opens it full screen
     * ({@link app.hushgram.extension.instagram.comment.CommentGifFullScreen}) instead of starting a
     * reply (#918). Read at each tap, so it needs no restart. Off to start.
     */
    public static final BooleanSetting COMMENT_GIF_FULL_SCREEN =
            new BooleanSetting("hushgram_comment_gif_full_screen", FALSE);

    /**
     * A GIF opened full screen shows its name under it, with Copy name (#931). Read each time the
     * screen opens, so it needs no restart. Off to start.
     */
    public static final BooleanSetting SHOW_FULL_SCREEN_GIF_NAMES =
            new BooleanSetting("hushgram_show_full_screen_gif_names", FALSE);

    /**
     * A tap on a comment's photo opens it full screen with zoom
     * ({@link app.hushgram.extension.instagram.comment.CommentPhotoZoom}) instead of Instagram's
     * own view of it (#932). Read at each tap, so it needs no restart. Off to start.
     */
    public static final BooleanSetting ZOOM_COMMENT_PHOTOS =
            new BooleanSetting("hushgram_zoom_comment_photos", FALSE);

    /**
     * Comments and post captions Instagram offers to translate are translated as they show, one a
     * second, as if See translation had been tapped
     * ({@link app.hushgram.extension.instagram.comment.AutoTranslate}). Read as each one shows, so
     * it needs no restart. Off to start (#920).
     */
    public static final BooleanSetting AUTO_TRANSLATE_COMMENTS =
            new BooleanSetting("hushgram_auto_translate_comments", FALSE);

    /**
     * The languages {@link #AUTO_TRANSLATE_COMMENTS} leaves alone: codes or names split at commas
     * and new lines, read like {@link #REELS_KEPT_LANGUAGES}. Empty means none. A value control, not
     * a switch.
     */
    public static final StringSetting AUTO_TRANSLATE_SKIP_LANGUAGES =
            new StringSetting("hushgram_auto_translate_skip_languages", "", parent(AUTO_TRANSLATE_COMMENTS));

    /**
     * The Follow and Subscribe buttons beside the author's name on a feed post
     * ({@link app.hushgram.extension.instagram.feed.FeedFollowButton}). Read before each frame of a
     * resumed screen, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_FEED_FOLLOW =
            new BooleanSetting("hushgram_hide_feed_follow", FALSE);

    /**
     * Only the Subscribe button beside the author's name on a feed post, so Follow stays (#622,
     * {@link app.hushgram.extension.instagram.feed.FeedFollowButton}). Read before each frame of a
     * resumed screen, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_FEED_SUBSCRIBE =
            new BooleanSetting("hushgram_hide_feed_subscribe", FALSE);

    /**
     * "Made with Edits" in the line under a feed post's author (#570,
     * {@link app.hushgram.extension.instagram.feed.EditsLabel}). Read as each post's header is built,
     * so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_EDITS_LABEL =
            new BooleanSetting("hushgram_hide_edits_label", FALSE);

    /**
     * The line under a feed post's author: the song, the place and the other labels
     * taking turns there (#771, {@link app.hushgram.extension.instagram.feed.HeaderLine}). Sponsored and
     * Paid partnership stay. Read as each post's header is built, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_FEED_HEADER_LINE =
            new BooleanSetting("hushgram_hide_feed_header_line", FALSE);

    /**
     * What {@link #HIDE_FEED_HEADER_LINE} takes off, as the groups
     * {@link app.hushgram.extension.instagram.feed.HeaderLine#OFFERED} names with commas between: the
     * song, the place, the suggestion lines and the other labels, all of them to start (#771). Of the
     * labels left alone only the first shows, so it stays put. Read as each post's header is built.
     */
    public static final StringSetting FEED_HEADER_LINE_HIDDEN = new StringSetting("hushgram_feed_header_line_hidden",
            app.hushgram.extension.instagram.feed.HeaderLine.ALL, parent(HIDE_FEED_HEADER_LINE));

    /**
     * Where Keep the place saved itself before the pick under Hide the line under names took its
     * place (#771). Read once to carry it over ({@link #carryOverKeptPlace}) and from old backups.
     */
    static final String KEEP_FEED_HEADER_PLACE_KEY = "hushgram_keep_feed_header_place";

    static {
        carryOverKeptPlace();
    }

    /**
     * Once, in the main process: a saved Keep the place that was on leaves the place out of
     * {@link #FEED_HEADER_LINE_HIDDEN}, unless that pick was already changed, and the old key goes. A
     * second process can't save, so it leaves this for the main one.
     */
    static void carryOverKeptPlace() {
        if (!Utils.isMainProcess()) return;
        try {
            if (Setting.preferences.getBoolean(KEEP_FEED_HEADER_PLACE_KEY, false)
                    && FEED_HEADER_LINE_HIDDEN.savedValue().equals(FEED_HEADER_LINE_HIDDEN.defaultValue)
                    && !FEED_HEADER_LINE_HIDDEN.save(withoutPlace())) return;
            Setting.preferences.removeKey(KEEP_FEED_HEADER_PLACE_KEY);
        } catch (IllegalStateException failure) {
            Logger.printInfo(() -> "Could not carry Keep the place over", failure);
        }
    }

    /** Every group of the line under names but the place: what Keep the place left on the line. */
    static String withoutPlace() {
        java.util.Set<String> picked = app.hushgram.extension.instagram.feed.HeaderLine.parse(
                app.hushgram.extension.instagram.feed.HeaderLine.ALL);
        picked.remove(app.hushgram.extension.instagram.feed.HeaderLine.PLACE);
        return app.hushgram.extension.instagram.feed.HeaderLine.join(picked);
    }

    /**
     * The line under a reel's author: the song, the place and the other labels taking turns there
     * (#771, {@link app.hushgram.extension.instagram.feed.HeaderLine#reelLine}). Sponsored and Paid
     * partnership stay. Read as each reel's author row is built, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_REEL_HEADER_LINE =
            new BooleanSetting("hushgram_hide_reel_header_line", FALSE);

    /**
     * What {@link #HIDE_REEL_HEADER_LINE} takes off, the same groups as {@link #FEED_HEADER_LINE_HIDDEN},
     * all of them to start (#771). A reel's label left alone stays on its own. Read as each reel's
     * author row is built.
     */
    public static final StringSetting REEL_HEADER_LINE_HIDDEN = new StringSetting("hushgram_reel_header_line_hidden",
            app.hushgram.extension.instagram.feed.HeaderLine.ALL, parent(HIDE_REEL_HEADER_LINE));

    /**
     * Only the AI labels off the line under names, on reels and posts: AI info, the AI-generated
     * profile label, Translated with AI and Meta AI's credits (#787,
     * {@link app.hushgram.extension.instagram.feed.HeaderLine#withoutAi}). Read as each header and
     * reel author row is built, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_AI_HEADER_LABELS =
            new BooleanSetting("hushgram_hide_ai_header_labels", FALSE);

    /**
     * Reels on Home laid out like other posts, the name and the three-dot menu above the video
     * instead of on top of it (#788, {@link app.hushgram.extension.instagram.feed.HomeReelHeader}).
     * Read as each row of Home is laid out, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HOME_REELS_BELOW_NAME =
            new BooleanSetting("hushgram_home_reels_below_name", FALSE);

    /**
     * How many reels, Home posts and comments Blocked words has hidden in all (#807,
     * {@link app.hushgram.extension.instagram.reels.CaptionWordStats}). Kept out of exported
     * configurations.
     */
    public static final LongSetting CAPTION_WORD_HIDDEN_TOTAL =
            new LongSetting("hushgram_caption_word_hidden_total", 0L, false, false);

    /**
     * The last 24 hours of {@link #CAPTION_WORD_HIDDEN_TOTAL}, a count per hour as "hour:count" pairs
     * between commas (#807). Kept out of exported configurations.
     */
    public static final StringSetting CAPTION_WORD_HIDDEN_HOURS =
            new StringSetting("hushgram_caption_word_hidden_hours", "", false, false);

    static {
        // The counts are a record, not a switch: Pause HushGram still shows them as they were.
        Setting.keepWhenPaused(CAPTION_WORD_HIDDEN_TOTAL, CAPTION_WORD_HIDDEN_HOURS);
    }

    /**
     * A Save row in a feed post's menu, or Remove from saved on a saved post (#569,
     * {@link app.hushgram.extension.instagram.feed.FeedSaveRow}). Read as the menu opens. Off to start.
     */
    public static final BooleanSetting SAVE_IN_POST_MENU =
            new BooleanSetting("hushgram_save_in_post_menu", FALSE);

    /**
     * The Save button under a feed post (#569, {@link app.hushgram.extension.instagram.feed.FeedSaveRow}).
     * Read before each frame of a resumed screen, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_FEED_SAVE_BUTTON =
            new BooleanSetting("hushgram_hide_feed_save_button", FALSE);

    /**
     * The Like button and the like count under a feed post (#668,
     * {@link app.hushgram.extension.instagram.feed.FeedSaveRow}). The button is read before each frame
     * of a resumed screen and the count as Feed builds a post's row, so it needs no restart. Off to
     * start.
     */
    public static final BooleanSetting HIDE_FEED_LIKE_BUTTON =
            new BooleanSetting("hushgram_hide_feed_like_button", FALSE);

    /**
     * The like, comment, share and repost counts beside the buttons under a feed post, the buttons
     * kept (#762, {@link app.hushgram.extension.instagram.feed.FeedSaveRow}). Read as Feed builds a
     * post's row, so posts already built change when they load again. Off to start.
     */
    public static final BooleanSetting HIDE_FEED_COUNTS =
            new BooleanSetting("hushgram_hide_feed_counts", FALSE);

    /**
     * The likes row under a feed post, "Liked by" someone "and others" or a number of likes (#762,
     * {@link app.hushgram.extension.instagram.feed.FeedSaveRow}). Read as the row is drawn. Off to
     * start.
     */
    public static final BooleanSetting HIDE_LIKED_BY =
            new BooleanSetting("hushgram_hide_liked_by", FALSE);

    /**
     * The items left out of the menus behind the three dots on posts, reels and stories
     * ({@link app.hushgram.extension.instagram.feed.MenuItems}, #697, #707), with commas between: any
     * of {@link app.hushgram.extension.instagram.feed.MenuItems#OFFERED}, HushGram's own rows among them. Nothing
     * named is the start, so every item shows. Read each time a menu is built, so a change shows the
     * next time one opens. Of Instagram's story rows only Report and Mute can be told apart; every row
     * HushGram adds to a story's menu, Copy username and Copy text among them (#1017), can go.
     */
    public static final StringSetting HIDDEN_MENU_ITEMS =
            new StringSetting("hushgram_hidden_menu_items", "");

    /**
     * Menu order (#1016): the items of the menus behind the three dots that come first, in the user's
     * order, with commas between. The posts' and reels' items come first, any of {@link
     * app.hushgram.extension.instagram.feed.MenuItems#POST_ORDER}, then the story menu's, any of
     * {@link app.hushgram.extension.instagram.feed.MenuItems#STORY_ORDER}, each marked "story:", since
     * that menu is built apart. Every row not named follows in Instagram's order. Nothing named is the
     * start, so every menu keeps Instagram's order. Read each time a menu is built.
     */
    public static final StringSetting MENU_ORDER =
            new StringSetting("hushgram_menu_order", "");

    /**
     * Interested shows in the three-dot menu of reels from accounts you follow and of posts Instagram
     * leaves it off (#815, {@link app.hushgram.extension.instagram.feed.InterestedEverywhere}). Read as
     * each menu opens, so it needs no restart. Off to start.
     */
    public static final BooleanSetting INTERESTED_EVERYWHERE =
            new BooleanSetting("hushgram_interested_everywhere", FALSE);

    /**
     * "Watch again" on a feed reel's end card replays the reel in the feed instead of opening Reels
     * (#568, {@link app.hushgram.extension.instagram.feed.WatchAgain}). Read as each end card is set
     * up, so it needs no restart. Off to start.
     */
    public static final BooleanSetting WATCH_AGAIN_IN_FEED =
            new BooleanSetting("hushgram_watch_again_in_feed", FALSE);

    /**
     * Takes "Watch more reels" off a feed reel's end card, leaving "Watch again" (#652,
     * {@link app.hushgram.extension.instagram.feed.WatchAgain}). Read as each end card is shown, so it
     * needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_WATCH_MORE_REELS =
            new BooleanSetting("hushgram_hide_watch_more_reels", FALSE);

    /**
     * The little round pictures on posts and reels showing a friend liked, commented on or reshared
     * them ({@link app.hushgram.extension.instagram.feed.ActivityBubbles}). Read as each post is
     * built, so posts already on screen change when they load again. Off to start.
     */
    public static final BooleanSetting HIDE_ACTIVITY_BUBBLES =
            new BooleanSetting("hushgram_hide_activity_bubbles", FALSE);

    /**
     * The caption on feed posts and in the Reels viewer
     * ({@link app.hushgram.extension.instagram.feed.HideCaptions}). Read before each frame of a
     * resumed screen, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_CAPTIONS =
            new BooleanSetting("hushgram_hide_captions", FALSE);

    /**
     * The caption in the Reels viewer alone, leaving feed posts' captions (#893,
     * {@link app.hushgram.extension.instagram.feed.HideCaptions}). Read like {@link #HIDE_CAPTIONS},
     * so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_REEL_CAPTIONS =
            new BooleanSetting("hushgram_hide_reel_captions", FALSE);

    /**
     * A reel's comments, opened from the Reels viewer, start with the reel's caption the way a post's
     * comments do (#893, {@link app.hushgram.extension.instagram.feed.HideCaptions}). Read as the sheet
     * opens. Off to start.
     */
    public static final BooleanSetting REEL_CAPTION_IN_COMMENTS =
            new BooleanSetting("hushgram_reel_caption_in_comments", FALSE);

    /**
     * More of a feed post's caption before Instagram's "more" (#771,
     * {@link app.hushgram.extension.instagram.feed.CaptionLength}): as much as {@link #CAPTION_LINES}
     * says, in Home, Explore and the other feeds. Reels and stories keep Instagram's count. Instagram
     * keeps captions it has laid out, so it takes a restart. Off to start.
     */
    public static final BooleanSetting EXPAND_CAPTIONS =
            new BooleanSetting("hushgram_expand_captions", FALSE, true);

    /**
     * How much of the caption {@link #EXPAND_CAPTIONS} shows: the whole caption to start, or a number
     * of lines with "more" after them. Read as each caption is built, so it takes a restart too.
     */
    public static final EnumSetting<CaptionLines> CAPTION_LINES =
            new EnumSetting<>("hushgram_caption_lines", CaptionLines.WHOLE, true, parent(EXPAND_CAPTIONS));

    /**
     * The hashtags out of the captions of posts in Home, Explore and the other feeds (#771,
     * {@link app.hushgram.extension.instagram.feed.CaptionHashtags}). Mentions and links stay, and
     * copying or sharing a post is the same. Instagram keeps captions it has laid out, so it takes a
     * restart. Off to start.
     */
    public static final BooleanSetting HIDE_FEED_HASHTAGS =
            new BooleanSetting("hushgram_hide_feed_hashtags", FALSE, true);

    /**
     * Tapping "more" on a cut caption in Home, Explore and the other feeds, or the caption's text, opens
     * the whole caption on the post instead of the comments sheet, the way Instagram opens the captions
     * its server marks for it (discussion #1168,
     * {@link app.hushgram.extension.instagram.feed.CaptionInPlace}). Read at each tap, so it needs no
     * restart. Off to start.
     */
    public static final BooleanSetting FEED_CAPTION_IN_PLACE =
            new BooleanSetting("hushgram_feed_caption_in_place", FALSE);

    /**
     * Tapping "more" on a reel's cut caption, or the caption's text, opens the whole caption on the reel
     * instead of the caption and comments sheet, and a second tap shortens it again (discussion #1168,
     * {@link app.hushgram.extension.instagram.feed.CaptionInPlace#reelDelegate}). Read at each tap, so it
     * needs no restart. Off to start.
     */
    public static final BooleanSetting REEL_CAPTION_IN_PLACE =
            new BooleanSetting("hushgram_reel_caption_in_place", FALSE);

    /**
     * The whole caption on reels, in the Reels tab and wherever else a reel plays (#752,
     * {@link app.hushgram.extension.instagram.feed.CaptionLength}), on a switch apart from the feeds'.
     * Instagram keeps captions it has laid out, so it takes a restart. Off to start.
     */
    public static final BooleanSetting EXPAND_REEL_CAPTIONS =
            new BooleanSetting("hushgram_expand_reel_captions", FALSE, true);

    /**
     * How much of a reel's caption {@link #EXPAND_REEL_CAPTIONS} shows (#771): the whole caption to
     * start, or a number of lines with "..." after them. Read as each caption is built, so it takes a
     * restart too.
     */
    public static final EnumSetting<CaptionLines> REEL_CAPTION_LINES =
            new EnumSetting<>("hushgram_reel_caption_lines", CaptionLines.WHOLE, true, parent(EXPAND_REEL_CAPTIONS));

    /**
     * The hashtags out of reels' captions (#771,
     * {@link app.hushgram.extension.instagram.feed.CaptionHashtags}), on a switch apart from the feeds'.
     * Instagram keeps captions it has laid out, so it takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_REEL_HASHTAGS =
            new BooleanSetting("hushgram_hide_reel_hashtags", FALSE, true);

    /**
     * The small speaker icon in the corner of a feed video
     * ({@link app.hushgram.extension.instagram.feed.FeedAudioIcon}). Read as each post's state is
     * built, so a post already on screen changes when Instagram builds it again. Off to start.
     */
    public static final BooleanSetting HIDE_FEED_AUDIO_ICON =
            new BooleanSetting("hushgram_hide_feed_audio_icon", FALSE);

    /**
     * The small person icon in the corner of a post with people tagged in it (#762,
     * {@link app.hushgram.extension.instagram.feed.FeedAudioIcon#tagIndicator}). Read as the icon is
     * bound, so a post already on screen changes when Instagram draws it again. Off to start.
     */
    public static final BooleanSetting HIDE_FEED_TAG_ICON =
            new BooleanSetting("hushgram_hide_feed_tag_icon", FALSE);

    /**
     * Home's header staying in place while the feed scrolls
     * ({@link app.hushgram.extension.instagram.feed.HomeTopBar}). Home hands its header to the
     * scroll controller as it opens, so the restart card comes up. Off to start.
     */
    public static final BooleanSetting KEEP_HOME_TOP_BAR =
            new BooleanSetting("hushgram_keep_home_top_bar", FALSE, true);

    /**
     * Home's header showing the feed blurred under it, like frosted glass (#418,
     * {@link app.hushgram.extension.instagram.feed.GlassTopBar}). It takes the header as Home hands
     * it over, so the restart card comes up. With {@link #GLASS_TAB_BAR} on it takes the pill's sheen and
     * rim too (#513). With the glass tab bar's patch in, the Messages inbox and profiles get a frosted edge just under
     * their top bars as well ({@link app.hushgram.extension.instagram.misc.GlassScreens}, #1070). Search's bar is left
     * to {@link #GLASS_SCREEN_EDGES} (#1000). Off to start.
     */
    public static final BooleanSetting SEE_THROUGH_HOME_TOP_BAR =
            new BooleanSetting("hushgram_see_through_home_top_bar", FALSE, true);

    /**
     * Home's see-through top bar and a chat's glass top bar fade out softly over a longer, eased stretch with no
     * hairline, so no edge shows where the bar ends ({@link app.hushgram.extension.instagram.feed.GlassTopBar},
     * #912). Read as the glass draws. Off to start.
     */
    public static final BooleanSetting GLASS_SOFT_FADE =
            new BooleanSetting("hushgram_glass_soft_fade", FALSE, parentsAny(SEE_THROUGH_HOME_TOP_BAR, GLASS_CHAT));

    /** The Follow button beside a reel's author in the Reels viewer. Off to start. */
    public static final BooleanSetting HIDE_REEL_FOLLOW_BUTTON =
            new BooleanSetting("hushgram_hide_reel_follow_button", FALSE);

    /**
     * The author's profile photo beside their name on a reel (#927). The name and the lines under it
     * move into its place, and with {@link #REEL_POST_TIME_AGO} on the time and how long ago share
     * one line. Off to start.
     */
    public static final BooleanSetting HIDE_REEL_AUTHOR_PHOTO =
            new BooleanSetting("hushgram_hide_reel_author_photo", FALSE);

    /**
     * The pills on a reel that prompt you to make something (Edits, a template, a creative tool)
     * or promote something (Meta AI, Ray-Ban Meta glasses, an affiliate link). A live badge, a
     * state-controlled media label and the other labels there stay. Off to start.
     */
    public static final BooleanSetting HIDE_REEL_CHIPS =
            new BooleanSetting("hushgram_hide_reel_chips", FALSE);

    /** The suggested search terms near a reel's author. Off to start. */
    public static final BooleanSetting HIDE_REEL_SEARCH_PILL =
            new BooleanSetting("hushgram_hide_reel_search_pill", FALSE);

    /** The product tag and shopping buttons near a reel's author. Off to start. */
    public static final BooleanSetting HIDE_REEL_PRODUCT_PILLS =
            new BooleanSetting("hushgram_hide_reel_product_pills", FALSE);

    /** The poll and vote prompts near a reel's author. Off to start. */
    public static final BooleanSetting HIDE_REEL_POLL_PILLS =
            new BooleanSetting("hushgram_hide_reel_poll_pills", FALSE);

    /**
     * What friends did with a reel, shown over it: the bubbles above the author of friends who
     * liked, commented or follow them, the comment Instagram previews and the row of friends who
     * saw it. Off to start.
     */
    public static final BooleanSetting HIDE_REEL_SOCIAL_FOOTER =
            new BooleanSetting("hushgram_hide_reel_social_footer", FALSE);

    /**
     * The Add comment bar under a reel opened from a profile's reposts. The reel's comment button
     * still opens its comments. Off to start.
     */
    public static final BooleanSetting HIDE_REEL_COMMENT_BAR =
            new BooleanSetting("hushgram_hide_reel_comment_bar", FALSE);

    /**
     * The Add comment bar under every reel, in the Reels tab too (#119). The reel's comment button
     * still opens its comments. Off to start.
     */
    public static final BooleanSetting HIDE_REEL_COMMENT_BAR_EVERYWHERE =
            new BooleanSetting("hushgram_hide_reel_comment_bar_everywhere", FALSE);

    /**
     * Leaves the room of a hidden comment bar empty under a reel outside the Reels tab, from Explore,
     * a post or a profile, so the reel, its buttons and the seek bar stay where they'd be with the bar
     * (#523). The room shows as a black band, and its row says so, so someone who sees the band can
     * find it by searching for black (#680). The Reels tab's own bar keeps no room. Off to start.
     */
    public static final BooleanSetting KEEP_REEL_COMMENT_BAR_SPACE =
            new BooleanSetting("hushgram_keep_reel_comment_bar_space", FALSE,
                    parentsAny(HIDE_REEL_COMMENT_BAR, HIDE_REEL_COMMENT_BAR_EVERYWHERE));

    /**
     * The reply bar under a reel opened from a chat (#177): the Reply to field, the quick reactions
     * and the plus button. The chat's own message box is another view and stays. Off to start.
     */
    public static final BooleanSetting HIDE_REEL_REPLY_BAR =
            new BooleanSetting("hushgram_hide_reel_reply_bar", FALSE);

    /**
     * The top bar of the Reels tab, with the Reels title and the camera button (#14). A reel opened
     * from anywhere else keeps its bar
     * ({@link app.hushgram.extension.instagram.reels.ReelsTopBar}). Off to start.
     */
    public static final BooleanSetting HIDE_REELS_TOP_BAR =
            new BooleanSetting("hushgram_hide_reels_top_bar", FALSE);

    /**
     * The top bar of every other reel viewer, with its back arrow and its title: Explore's, a
     * profile's, a post's, Saved's and a chat's (#680). The Reels tab's answers to
     * {@link #HIDE_REELS_TOP_BAR} ({@link app.hushgram.extension.instagram.reels.ReelsTopBar}). Off to start.
     */
    public static final BooleanSetting HIDE_OTHER_REELS_TOP_BAR =
            new BooleanSetting("hushgram_hide_other_reels_top_bar", FALSE);

    /**
     * The Create (+) button in the top bar of every reel viewer, the Reels tab's and the others,
     * which opens the camera (#177). The rest of the bar stays
     * ({@link app.hushgram.extension.instagram.reels.ReelsTopBar}). Off to start.
     */
    public static final BooleanSetting HIDE_REELS_CREATE_BUTTON =
            new BooleanSetting("hushgram_hide_reels_create_button", FALSE);

    /**
     * The Create (+) button in the top bar of reels opened from Saved, the Reels grid and any
     * collection (#620), leaving it on the Reels tab and everywhere else
     * ({@link app.hushgram.extension.instagram.reels.ReelsTopBar}). Off to start.
     */
    public static final BooleanSetting HIDE_SAVED_REELS_CREATE_BUTTON =
            new BooleanSetting("hushgram_hide_saved_reels_create_button", FALSE);

    /**
     * The Your algorithm button in the top bar of the Reels tab (#217). The rest of the bar stays
     * ({@link app.hushgram.extension.instagram.reels.ReelsTopBar}). Off to start.
     */
    public static final BooleanSetting HIDE_REELS_YOUR_ALGORITHM =
            new BooleanSetting("hushgram_hide_reels_your_algorithm", FALSE);

    /**
     * The Friends tab beside Reels at the top of the Reels tab, the lane of reels the people you
     * follow shared (#300). The Reels title stays
     * ({@link app.hushgram.extension.instagram.reels.ReelsTopBar}). Off to start.
     */
    public static final BooleanSetting HIDE_REELS_FRIENDS_TAB =
            new BooleanSetting("hushgram_hide_reels_friends_tab", FALSE);

    /**
     * Gives the Reels tab its Reels and Friends tabs on an account Instagram didn't give them to
     * (#499), decided as the viewer is built, so it takes a restart. Off to start.
     */
    public static final BooleanSetting SHOW_REELS_FRIENDS_TAB =
            new BooleanSetting("hushgram_show_reels_friends_tab", FALSE, true);

    /**
     * The Reels tab opens on its Following lane, the way Instagram opens it for an account it
     * remembers picking Following, once a tap on Following has shown this account is offered that
     * lane ({@link app.hushgram.extension.instagram.reels.ReelsFollowingStart}, #1055). Decided as the
     * tab is built, so it takes a restart. Off to start.
     */
    public static final BooleanSetting REELS_START_ON_FOLLOWING =
            new BooleanSetting("hushgram_reels_start_on_following", FALSE, true);

    /**
     * Holding the Friends tab on Reels lists the friends it has named, and the tab then keeps the
     * reels the ones picked are on ({@link app.hushgram.extension.instagram.reels.FriendLanePicks},
     * #503). Read as the tab is held and as each page arrives. Off to start.
     */
    public static final BooleanSetting PICK_FRIENDS_TAB =
            new BooleanSetting("hushgram_pick_friends_tab", FALSE);

    /**
     * The usernames picked under {@link #PICK_FRIENDS_TAB}, one per line. A value control, not a
     * switch, set from the list the hold opens. Empty to start.
     */
    public static final StringSetting FRIENDS_TAB_PICKS =
            new StringSetting("hushgram_friends_tab_picks", "", parent(PICK_FRIENDS_TAB));

    /**
     * The friends the Friends tab has named, one per line, kept so the list the hold opens has them
     * right after a restart, before a page of reels has loaded (#503). Never shown or backed up.
     */
    public static final StringSetting FRIENDS_TAB_SEEN =
            new StringSetting("hushgram_friends_tab_seen", "", parent(PICK_FRIENDS_TAB));

    /**
     * The Save (bookmark) button in the right-hand column of a reel, and the save count under it
     * when Instagram draws one. Feed posts keep theirs. Off to start.
     */
    public static final BooleanSetting HIDE_REEL_SAVE_BUTTON =
            new BooleanSetting("hushgram_hide_reel_save_button", FALSE);

    /**
     * The Like (heart) button in the right-hand column of a reel, and the like count under it.
     * Double tap still likes a reel. Off to start (#668).
     */
    public static final BooleanSetting HIDE_REEL_LIKE_BUTTON =
            new BooleanSetting("hushgram_hide_reel_like_button", FALSE);

    /**
     * The Comment button in the right-hand column of a reel, and the comment count under it. Off
     * to start (#668).
     */
    public static final BooleanSetting HIDE_REEL_COMMENT_BUTTON =
            new BooleanSetting("hushgram_hide_reel_comment_button", FALSE);

    /**
     * The More (three dots) button at the bottom of the right-hand column of a reel, a paged card's
     * one included. Its menu goes with it. Off to start (#647).
     */
    public static final BooleanSetting HIDE_REEL_MORE_BUTTON =
            new BooleanSetting("hushgram_hide_reel_more_button", FALSE);

    /**
     * The column of buttons beside a reel shows as a row next to the author's name
     * ({@link app.hushgram.extension.instagram.reels.ReelButtonRow}, #904). Read before each frame.
     * Off to start.
     */
    public static final BooleanSetting REEL_BUTTONS_IN_A_ROW =
            new BooleanSetting("hushgram_reel_buttons_in_a_row", FALSE);

    /**
     * Lower the button row (#1157): how many dp the row beside the author's name sits lower than where
     * {@link app.hushgram.extension.instagram.reels.ReelButtonRow} puts it, from a slider, never past the bottom of
     * the author's block, so it can sit under the name but not over the caption. 0, the start, changes nothing.
     * Read before each frame, so no restart.
     */
    public static final IntegerSetting REEL_ROW_LOWER =
            new IntegerSetting("hushgram_reel_row_lower", 0, false, parent(REEL_BUTTONS_IN_A_ROW)).withRange(0, 48);

    /**
     * Shadow behind the reel's name (#1113): a soft dark shadow round the author's name and the lines under
     * it at the bottom of a reel, so white text stays readable on a white reel
     * ({@link app.hushgram.extension.instagram.reels.ReelNameShadow}). Read before each frame. Off to start.
     */
    public static final BooleanSetting REEL_NAME_SHADOW =
            new BooleanSetting("hushgram_reel_name_shadow", FALSE);

    /**
     * The number under each button in the right-hand column of a reel, one switch per button, with
     * the button itself kept. The Like, Comment and Save button switches take their count too. Off to
     * start (#719).
     */
    public static final BooleanSetting HIDE_REEL_LIKE_COUNT =
            new BooleanSetting("hushgram_hide_reel_like_count", FALSE);
    public static final BooleanSetting HIDE_REEL_COMMENT_COUNT =
            new BooleanSetting("hushgram_hide_reel_comment_count", FALSE);
    public static final BooleanSetting HIDE_REEL_REPOST_COUNT =
            new BooleanSetting("hushgram_hide_reel_repost_count", FALSE);
    public static final BooleanSetting HIDE_REEL_SHARE_COUNT =
            new BooleanSetting("hushgram_hide_reel_share_count", FALSE);
    public static final BooleanSetting HIDE_REEL_SAVE_COUNT =
            new BooleanSetting("hushgram_hide_reel_save_count", FALSE);

    /**
     * How many times a reel was played, under its comment count in the column beside it, when
     * Instagram sent the number with the reel and its poster didn't hide counts. Off to start (#936).
     */
    public static final BooleanSetting SHOW_REEL_VIEW_COUNT =
            new BooleanSetting("hushgram_show_reel_view_count", FALSE);

    /**
     * The big pause icon a paused reel shows in its middle, and the sound button beside it. The
     * paused reel shows just its frame, and a tap still plays it. Off to start (#686).
     */
    public static final BooleanSetting HIDE_REEL_PAUSE_ICON =
            new BooleanSetting("hushgram_hide_reel_pause_icon", FALSE);

    /**
     * Instagram's clear mode, once you turn it on for a reel, stays on for the next reels you swipe
     * to, until you leave it yourself (#138,
     * {@link app.hushgram.extension.instagram.reels.ReelClearMode}). Read at each turn-on and each
     * swipe, so a change needs no restart. Off to start.
     */
    public static final BooleanSetting KEEP_REEL_CLEAR_MODE =
            new BooleanSetting("hushgram_keep_reel_clear_mode", FALSE);

    /**
     * With {@link #KEEP_REEL_CLEAR_MODE} on, Reels starts in clear mode with no tap, until you leave
     * it yourself (#138, {@link app.hushgram.extension.instagram.reels.ReelClearMode}). Read when the
     * Reels viewer is set up and at each try, so a change needs no restart. Off to start.
     */
    public static final BooleanSetting START_REEL_CLEAR_MODE =
            new BooleanSetting("hushgram_start_reel_clear_mode", FALSE, parent(KEEP_REEL_CLEAR_MODE));

    /**
     * No vibration when a reel opens in clear mode. Instagram buzzes each time it draws a reel's
     * exit button, which Keep clear mode on brings on every swipe (#480,
     * {@link app.hushgram.extension.instagram.reels.ReelClearMode#quiet}). Read each time, so a
     * change needs no restart. Off to start.
     */
    public static final BooleanSetting QUIET_REEL_CLEAR_MODE =
            new BooleanSetting("hushgram_quiet_reel_clear_mode", FALSE);

    /**
     * The seek bar stays on a reel in clear mode, where {@link #KEEP_REEL_CLEAR_MODE} otherwise takes
     * it away (#277), and short reels get one too, in or out of clear mode (#480,
     * {@link app.hushgram.extension.instagram.reels.ReelClearMode#scrubber},
     * {@link app.hushgram.extension.instagram.reels.ReelSeekBar#everyReel}). Decided as each reel is
     * shown, so a change shows from the next reels with no restart. Off to start.
     */
    public static final BooleanSetting CLEAR_MODE_SEEK_BAR =
            new BooleanSetting("hushgram_clear_mode_seek_bar", FALSE);

    /**
     * Two fingers on a reel turn Instagram's clear mode on, and two fingers again turn it off, as the
     * Reels viewer's pinch listener hears them lift (#744,
     * {@link app.hushgram.extension.instagram.reels.ReelPinchClearMode#scaled}). Read at each pinch, so
     * a change needs no restart. Off to start.
     */
    public static final BooleanSetting PINCH_CLEAR_MODE =
            new BooleanSetting("hushgram_pinch_clear_mode", FALSE);

    /**
     * With {@link #PINCH_CLEAR_MODE} on, a reel in clear mode draws no exit button and takes no tap
     * where it was, so a pinch is how you leave it, unless Pinch to zoom takes the pinch (#744,
     * {@link app.hushgram.extension.instagram.reels.ReelPinchClearMode#exitIcon}). Read as each button
     * is drawn, so a change needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_CLEAR_MODE_EXIT_BUTTON =
            new BooleanSetting("hushgram_hide_clear_mode_exit_button", FALSE, parent(PINCH_CLEAR_MODE));

    /**
     * The top bar of a reels viewer staying in place while you swipe through reels (#411,
     * {@link app.hushgram.extension.instagram.reels.ReelsTopBarScroll}). Read at each scroll, so a
     * change needs no restart. Off to start.
     */
    public static final BooleanSetting KEEP_REELS_TOP_BAR =
            new BooleanSetting("hushgram_keep_reels_top_bar", FALSE);

    /**
     * Burn-in guard on the Reels screen (#162): dims a reel's controls after a few seconds without a
     * touch, and can also move the screen a step every few minutes
     * ({@link app.hushgram.extension.instagram.reels.BurnInGuard}). Off to start.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.reels.BurnInMode> BURN_IN_GUARD =
            new EnumSetting<>("hushgram_burn_in_guard", app.hushgram.extension.instagram.reels.BurnInMode.OFF);

    /** How long Burn-in guard waits before it dims (#162). 5 seconds to start, as before the choice. */
    public static final EnumSetting<app.hushgram.extension.instagram.reels.BurnInWait> BURN_IN_WAIT =
            new EnumSetting<>("hushgram_burn_in_wait", app.hushgram.extension.instagram.reels.BurnInWait.FIVE_SECONDS);

    /**
     * Burn-in guard's Stay dim when I tap (#162): once dimmed, the controls stay dimmed on the Reels screen
     * whatever you tap or swipe, the next reel included, and come back when you leave Reels. Read at each
     * touch, so a change needs no restart. Off to start.
     */
    public static final BooleanSetting BURN_IN_STAY_DIM =
            new BooleanSetting("hushgram_burn_in_stay_dim", FALSE);

    /**
     * Burn-in guard's Light when paused (#457): pausing a reel brings the controls to full brightness and keeps
     * them there while it's paused. Playing it again, or swiping on, starts the wait from zero. Read at each
     * pause, so a change needs no restart. Off to start.
     */
    public static final BooleanSetting BURN_IN_LIGHT_WHEN_PAUSED =
            new BooleanSetting("hushgram_burn_in_light_when_paused", FALSE);

    /**
     * Burn-in guard's Dim stories too (#479): the story viewer's header, progress bar and reply bar dim
     * as a reel's controls do, HushGram's own header buttons with them. Read at each look, so a change
     * needs no restart. On to start, so turning Burn-in guard on covers stories as Hushfacebook's does.
     */
    public static final BooleanSetting BURN_IN_STORIES =
            new BooleanSetting("hushgram_burn_in_stories", TRUE);

    /**
     * Burn-in guard's Dim the like animation too (#937): a double tap's heart, or the picture Change the like
     * animation puts in its place, fades with the dimmed controls instead of lifting them to full brightness
     * while it plays. Read at each double tap, so a change needs no restart. Off to start.
     */
    public static final BooleanSetting BURN_IN_DIM_HEART =
            new BooleanSetting("hushgram_burn_in_dim_heart", FALSE);

    /**
     * Download in every reel's more menu, saving the reel through the save pipeline below instead
     * of Instagram's own save, which only some reels offer and which stamps a watermark on.
     */
    public static final BooleanSetting DOWNLOAD_REELS =
            new BooleanSetting("hushgram_download_reels", TRUE);

    /**
     * A reel with a video gets Download cover under Download in its menu, saving the still picture
     * Instagram shows before the reel plays (#48). Starts off, so the menu stays as it was.
     */
    public static final BooleanSetting DOWNLOAD_REEL_COVER =
            new BooleanSetting("hushgram_download_reel_cover", FALSE, parent(DOWNLOAD_REELS));

    /**
     * A reel that streams its sound as a track of its own gets Download audio under Download in
     * its menu, saving that track as an audio file (#216). Starts off, so the menu stays as it was.
     */
    public static final BooleanSetting DOWNLOAD_REEL_AUDIO =
            new BooleanSetting("hushgram_download_reel_audio", FALSE, parent(DOWNLOAD_REELS));

    /**
     * A reel playing a song from Instagram's music gets Download full song under Download in its
     * menu, saving the whole song from the song's own file, not only the part the reel plays
     * (#735). Starts off, so the menu stays as it was.
     */
    public static final BooleanSetting DOWNLOAD_REEL_SONG =
            new BooleanSetting("hushgram_download_reel_song", FALSE, parent(DOWNLOAD_REELS));

    /**
     * A double tap on a post in the feed or on a reel doesn't like it, where the two switches under
     * it say so. Off to start. The posts and reels switches under it start on, so turning this one on
     * covers both until you pick.
     */
    public static final BooleanSetting TURN_OFF_DOUBLE_TAP_LIKE =
            new BooleanSetting("hushgram_turn_off_double_tap_like", FALSE);

    /** Under {@link #TURN_OFF_DOUBLE_TAP_LIKE}: a double tap on a post in the feed doesn't like it. */
    public static final BooleanSetting TURN_OFF_DOUBLE_TAP_LIKE_ON_POSTS =
            new BooleanSetting("hushgram_turn_off_double_tap_like_on_posts", TRUE, parent(TURN_OFF_DOUBLE_TAP_LIKE));

    /** Under {@link #TURN_OFF_DOUBLE_TAP_LIKE}: a double tap on a reel doesn't like it. */
    public static final BooleanSetting TURN_OFF_DOUBLE_TAP_LIKE_ON_REELS =
            new BooleanSetting("hushgram_turn_off_double_tap_like_on_reels", TRUE, parent(TURN_OFF_DOUBLE_TAP_LIKE));

    /** Under {@link #TURN_OFF_DOUBLE_TAP_LIKE}: a double tap on a comment doesn't like it. Off to start. */
    public static final BooleanSetting TURN_OFF_DOUBLE_TAP_LIKE_ON_COMMENTS =
            new BooleanSetting("hushgram_turn_off_double_tap_like_on_comments", FALSE, parent(TURN_OFF_DOUBLE_TAP_LIKE));

    /**
     * Under {@link #TURN_OFF_DOUBLE_TAP_LIKE}: a double tap on a message in a chat doesn't react to
     * it. Off to start. A long press still offers the reactions.
     */
    public static final BooleanSetting TURN_OFF_DOUBLE_TAP_LIKE_ON_MESSAGES =
            new BooleanSetting("hushgram_turn_off_double_tap_like_on_messages", FALSE, parent(TURN_OFF_DOUBLE_TAP_LIKE));

    /**
     * The heart that pops up when you double tap a post plays {@link #LIKE_ANIMATION}
     * ({@link app.hushgram.extension.instagram.feed.LikeAnimation}). Read as each post's heart is set
     * up, so one already on screen changes the next time it's set up. Off to start.
     */
    public static final BooleanSetting CHANGE_LIKE_ANIMATION =
            new BooleanSetting("hushgram_change_like_animation", FALSE);

    /**
     * Grow the heart (#461): each double tap on the same post within about a second and a half of the last
     * draws the heart bigger, up to 1.75 times, and the first tap after that starts small again. Read at each
     * double tap and each frame of the heart, so a change needs no restart. Off to start.
     */
    public static final BooleanSetting GROW_LIKE_HEART =
            new BooleanSetting("hushgram_grow_like_heart", FALSE, parent(CHANGE_LIKE_ANIMATION));

    /**
     * Fly the heart to the Like button (#1280): once the double tap heart has popped, it flies to the post's or
     * reel's Like button and shrinks into it, the way Instagram does on iPhone. Read at each double tap and each
     * frame of the heart, so a change needs no restart. Off to start.
     */
    public static final BooleanSetting FLY_LIKE_HEART =
            new BooleanSetting("hushgram_fly_like_heart", FALSE, parent(CHANGE_LIKE_ANIMATION));

    /**
     * The name of the animation {@link #CHANGE_LIKE_ANIMATION} plays, one of Instagram's own. Blank
     * to start, which keeps Instagram's heart until one is picked, as a name this Instagram doesn't
     * have does.
     */
    public static final StringSetting LIKE_ANIMATION =
            new StringSetting("hushgram_like_animation", "", parent(CHANGE_LIKE_ANIMATION));

    /**
     * The name of a picture or GIF of your own that pops up in place of the heart while
     * {@link #CHANGE_LIKE_ANIMATION} is on (#937, {@link app.hushgram.extension.instagram.feed.LikePicture}).
     * It wins over {@link #LIKE_ANIMATION}. Empty to start, which keeps the heart as it was, and so
     * does a paused Instagram. Only the settings screen writes it, after the file's copy is in
     * Instagram's files. A settings file leaves it out: the picture can't travel in one.
     */
    public static final StringSetting LIKE_PICTURE =
            new StringSetting("hushgram_like_picture", "", false, false, null, parent(CHANGE_LIKE_ANIMATION));
}
