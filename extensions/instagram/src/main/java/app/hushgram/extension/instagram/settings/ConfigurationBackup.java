/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.download.FileNameTemplate;
import app.hushgram.extension.instagram.download.ReelSpeedButton;
import app.hushgram.extension.instagram.download.SaveFolder;
import app.hushgram.extension.instagram.download.SavedProfiles;
import app.hushgram.extension.instagram.direct.HeaderMenu;
import app.hushgram.extension.instagram.comment.CommentMenuItems;
import app.hushgram.extension.instagram.comment.SavedComments;
import app.hushgram.extension.instagram.direct.MessageBox;
import app.hushgram.extension.instagram.explore.SearchDates;
import app.hushgram.extension.instagram.feed.HeaderLine;
import app.hushgram.extension.instagram.feed.MenuItems;
import app.hushgram.extension.instagram.feed.PeekItems;
import app.hushgram.extension.instagram.profile.NotificationKinds;
import app.hushgram.extension.instagram.profile.ProfileTabs;
import app.hushgram.extension.instagram.misc.GlassBlur;
import app.hushgram.extension.instagram.misc.GlassOpacity;
import app.hushgram.extension.instagram.misc.HeaderText;
import app.hushgram.extension.instagram.misc.NotificationGroups;
import app.hushgram.extension.instagram.misc.SettingsRows;
import app.hushgram.extension.instagram.misc.SpoofLocation;
import app.hushgram.extension.instagram.misc.AppProxy;
import app.hushgram.extension.instagram.misc.CustomAccent;
import app.hushgram.extension.instagram.reels.TabBadges;
import app.hushgram.extension.instagram.reels.TabOrder;
import app.hushgram.extension.instagram.share.ShareSheetActions;
import app.hushgram.extension.instagram.share.SharingDomain;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.SettingsJson;
import app.hushgram.extension.shared.settings.preference.AbstractPreferenceFragment;

/**
 * A portable, typed settings file. It never reads the host's preferences or private ledgers. Of
 * HushGram's own lists it carries only Saved profiles, under {@link #PROFILES}, and Saved comments,
 * under {@link #COMMENTS} (#1243), each only when something is saved, so a file without them still
 * opens in a build from before (#629).
 */
public final class ConfigurationBackup {
    /**
     * Room for a full Saved profiles list beside the settings. Saved comments take what's left, the
     * newest first, so a long list of long comments never makes an export fail.
     */
    public static final int MAX_BYTES = 1024 * 1024;
    /**
     * Bounds a file's entries, well past the settings a build with every patch has, which passed 512 as
     * the settings grew and made every export from such a build fail, and neared 1024 by 0.0.28.
     */
    public static final int MAX_ENTRIES = 2048;
    static final String PROFILES = "profiles";
    static final String COMMENTS = "comments";
    public static final long UNDO_WINDOW_MS = 10_000;
    /** The ordinary text bound. Selection and blocked-word lists have the larger bound below. */
    static final int MAX_TEXT = 256;
    /**
     * The bounded reader's longest string, also used by blocked words and native settings-row
     * selections. The current native row ids join to 2,953 characters.
     */
    public static final int MAX_WORDS_TEXT = 4096;
    /**
     * Four values for each setting, which takes three (its entry, type and value), and room for
     * every saved profile's fields and every saved comment's, a few more than this build writes. The
     * only arrays are the two lists and a profile's folders.
     */
    private static final SettingsJson.Limits LIMITS = new SettingsJson.Limits(4,
            4 * MAX_ENTRIES + 8 * SavedProfiles.MAX_PROFILES + 10 * SavedComments.MAX_COMMENTS, MAX_WORDS_TEXT,
            Math.max(SavedProfiles.MAX_PROFILES, SavedComments.MAX_COMMENTS), MAX_BYTES);
    /**
     * Guards the Undo state below. It's a lock of its own, never the class's: an import holds the class
     * lock from its validation through its disk commit, and the page reads whether Undo is on offer, and
     * its deadline, on the main thread, which mustn't wait on that.
     */
    private static final Object UNDO = new Object();
    private static Map<Setting<?>, Object> undoValues;
    private static Map<Setting<?>, Object> importedValues;
    private static Map<Setting<?>, Long> importedRevisions;
    private static SavedProfiles.Merged undoProfiles;
    private static SavedComments.Merged undoComments;
    private static long undoUntil;
    private static long undoId;
    /**
     * Settings per account (#1199): the account an import went onto, known once that account is left,
     * and whether the settings Undo puts back that aren't the same on every account sit in its copy now.
     */
    @Nullable private static String undoAccount;
    private static boolean undoAway;
    /** In place of a setting's revision: it changed after the import, so Undo keeps it as it is. */
    private static final long CHANGED = -1;

    private ConfigurationBackup() {}

    /** The suggested document name, with optional local time in safe, locale-independent digits. */
    static String fileName(Date when, boolean dated) {
        return "HushGram-settings" + (dated
                ? "-" + new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(when) : "") + ".json";
    }

    /** The page no longer permits a queued change. Nothing was written or consumed. */
    public static final class Held extends IOException {
        private Held() { super("The settings change is no longer permitted"); }
    }

    /** Counts are safe for feedback. Neither keys nor values reach a report. */
    public static final class Result {
        public final int applied;
        public final int skipped;
        /**
         * Lock switches the file (or Undo) would have changed but {@link #heldByLock} kept as they
         * are. They're known settings, so they aren't counted with the skipped ones.
         */
        public final int held;
        public final boolean restart;
        /**
         * Each setting this changed, with the value it held before, so the page can offer Restart
         * now for the ones that wait on a restart, as it does when their own rows are flipped.
         */
        public final Map<Setting<?>, Object> before;
        /** Saved profiles an import added to the list, or an Undo took back off it. */
        public final int profiles;
        /** Saved comments an import added to the list, or an Undo took back off it (#1243). */
        public final int comments;
        /** Settings the file didn't name that went back to their defaults (#1091). Not counted in {@link #applied}. */
        public final int reset;

        Result(int applied, int skipped, int held, boolean restart, Map<Setting<?>, Object> before, int profiles,
               int comments, int reset) {
            this.applied = applied;
            this.skipped = skipped;
            this.held = held;
            this.restart = restart;
            this.before = Collections.unmodifiableMap(before);
            this.profiles = profiles;
            this.comments = comments;
            this.reset = reset;
        }
    }

    /**
     * Settings a restore of a file that doesn't name them, Reset all settings and a page's Reset to
     * defaults all leave as they are: the locks and their PIN's choices, Pause and Debug, and the
     * choices that stand for a file on this phone (a font, an emoji file, a picture), plus how long
     * the viewing history keeps what it saved.
     */
    static boolean keptByReset(Setting<?> setting) {
        return setting == Settings.LOCK_MESSAGES || setting == Settings.LOCK_APP || setting == Settings.LOCK_SAVED
                || setting == Settings.LOCK_EACH_CHAT || setting == Settings.LOCK_AGAIN || setting == Settings.UNLOCK_WITH
                || setting.key.startsWith("hushgram_settings_lock") || setting == BaseSettings.PAUSED
                || setting == BaseSettings.DEBUG || setting == Settings.FONT || setting == Settings.EMOJI_FONT
                || setting == Settings.STORY_FONTS || setting == Settings.STORY_EMOJI || setting == Settings.IOS_SHARED_POST_FONT
                || setting == Settings.NOTO_EMOJI
                || setting == Settings.SETTINGS_HEADER_LOGO || setting == Settings.CHAT_BACKGROUND_PICTURE
                || setting == Settings.HEADER_PICTURE || setting == Settings.VIEWING_HISTORY_DAYS;
    }

    /** Deliberate allowlist: installed switches, their value controls, shared save choices, Debug. */
    static Map<String, Setting<?>> eligible() {
        Map<String, Setting<?>> settings = new LinkedHashMap<>();
        for (PatchFamily family : PatchFamily.inThisBuild()) {
            for (Setting<?> setting : family.switches) settings.put(setting.key, setting);
        }
        for (RegisteredFamily family : RegisteredFamily.inThisBuild()) {
            for (Setting<?> setting : family.switches) settings.put(setting.key, setting);
        }
        if (PatchFamily.STORY_RING.inBuild()) {
            settings.put(Settings.STORY_RING_SCALE.key, Settings.STORY_RING_SCALE);
            settings.put(Settings.STORY_RING_COLOR.key, Settings.STORY_RING_COLOR);
            settings.put(Settings.STORY_RING_CUSTOM.key, Settings.STORY_RING_CUSTOM);
            settings.put(Settings.STORY_RING_CUSTOM_END.key, Settings.STORY_RING_CUSTOM_END);
            settings.put(Settings.STORY_RING_THICKNESS.key, Settings.STORY_RING_THICKNESS);
        }
        if (PatchFamily.STORY_UPLOAD_QUALITY.inBuild()) {
            settings.put(Settings.UPLOAD_QUALITY_APPLIES_TO.key, Settings.UPLOAD_QUALITY_APPLIES_TO);
            settings.put(Settings.UPLOAD_VIDEO_BITRATE.key, Settings.UPLOAD_VIDEO_BITRATE);
            settings.put(Settings.UPLOAD_VIDEO_RESOLUTION.key, Settings.UPLOAD_VIDEO_RESOLUTION);
            settings.put(Settings.UPLOAD_FRAME_RATE.key, Settings.UPLOAD_FRAME_RATE);
            settings.put(Settings.UPLOAD_PHOTO_QUALITY.key, Settings.UPLOAD_PHOTO_QUALITY);
            settings.put(Settings.UPLOAD_PHOTO_SIZE.key, Settings.UPLOAD_PHOTO_SIZE);
        }
        // Speed button on feed videos: its row shows only when the feed player's speed setter was found (#976).
        if (PatchFamily.feedSpeedButtonInBuild()) settings.put(Settings.FEED_SPEED_BUTTON.key, Settings.FEED_SPEED_BUTTON);
        if (PatchFamily.ROUNDED_POST_CORNERS.inBuild()) {
            settings.put(Settings.ROUNDED_CORNER_SIZE.key, Settings.ROUNDED_CORNER_SIZE);
            settings.put(Settings.INSET_ROUNDED_MEDIA.key, Settings.INSET_ROUNDED_MEDIA);
        }
        if (PatchFamily.PROFILE_REEL_SORT.inBuild()) settings.put(Settings.PROFILE_LOADED_ORDER.key, Settings.PROFILE_LOADED_ORDER);
        if (PatchFamily.AMBIENT_LIGHT.inBuild()) {
            settings.put(Settings.AMBIENT_LIGHT_SPREAD.key, Settings.AMBIENT_LIGHT_SPREAD);
            settings.put(Settings.AMBIENT_LIGHT_SPEED.key, Settings.AMBIENT_LIGHT_SPEED);
            settings.put(Settings.AMBIENT_LIGHT_BLEND.key, Settings.AMBIENT_LIGHT_BLEND);
        }
        if (PatchFamily.STORY_PROGRESS_BAR.inBuild()) settings.put(Settings.STORY_BAR_THICKNESS.key, Settings.STORY_BAR_THICKNESS);
        if (PatchFamily.STORIES_TRAY.inBuild()) settings.put(Settings.TRAY_BADGE.key, Settings.TRAY_BADGE);
        if (PatchFamily.SPOOF_LOCATION.inBuild()) settings.put(Settings.SPOOF_LOCATION_PLACE.key, Settings.SPOOF_LOCATION_PLACE);
        if (PatchFamily.EXPLORE_GRID.inBuild()) {
            settings.put(Settings.SEARCH_DATE_FROM.key, Settings.SEARCH_DATE_FROM);
            settings.put(Settings.SEARCH_DATE_TO.key, Settings.SEARCH_DATE_TO);
        }
        if (PatchFamily.APP_PROXY.inBuild()) settings.put(Settings.APP_PROXY_SERVER.key, Settings.APP_PROXY_SERVER);
        if (PatchFamily.MEDIA_CACHE.inBuild()) settings.put(Settings.MEDIA_CACHE_LIMIT_MB.key, Settings.MEDIA_CACHE_LIMIT_MB);
        if (PatchFamily.COMMENT_TRANSLATE.inBuild()) {
            settings.put(Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.key, Settings.AUTO_TRANSLATE_SKIP_LANGUAGES);
        }
        if (PatchFamily.CAPTION_WORD_REELS.inBuild()) {
            settings.put(Settings.REELS_BLOCKED_WORDS.key, Settings.REELS_BLOCKED_WORDS);
            settings.put(Settings.CAPTION_WORDS_AS_PATTERNS.key, Settings.CAPTION_WORDS_AS_PATTERNS);
            settings.put(Settings.REELS_KEPT_LANGUAGES.key, Settings.REELS_KEPT_LANGUAGES);
            settings.put(Settings.HIDE_CAPTION_WORD_COMMENTS.key, Settings.HIDE_CAPTION_WORD_COMMENTS);
            settings.put(Settings.HIDE_CAPTION_WORD_SEARCH.key, Settings.HIDE_CAPTION_WORD_SEARCH);
            // Also on Home, both of them: their rows show only with Home's reads in the build.
            if (PatchFamily.feedTypesInBuild()) {
                settings.put(Settings.HIDE_CAPTION_WORD_HOME.key, Settings.HIDE_CAPTION_WORD_HOME);
                settings.put(Settings.HIDE_OTHER_LANGUAGE_HOME.key, Settings.HIDE_OTHER_LANGUAGE_HOME);
            }
        }
        if (PatchFamily.LOW_VIEW_REELS.inBuild()) {
            settings.put(Settings.MIN_REEL_VIEWS.key, Settings.MIN_REEL_VIEWS);
            settings.put(Settings.MIN_REEL_LIKES.key, Settings.MIN_REEL_LIKES);
            settings.put(Settings.MAX_REEL_LIKES.key, Settings.MAX_REEL_LIKES);
            settings.put(Settings.MIN_REEL_COMMENTS.key, Settings.MIN_REEL_COMMENTS);
            settings.put(Settings.MAX_REEL_COMMENTS.key, Settings.MAX_REEL_COMMENTS);
            settings.put(Settings.MIN_REEL_SHARES.key, Settings.MIN_REEL_SHARES);
            settings.put(Settings.MAX_REEL_SHARES.key, Settings.MAX_REEL_SHARES);
            settings.put(Settings.MIN_REEL_SAVES.key, Settings.MIN_REEL_SAVES);
            settings.put(Settings.MAX_REEL_SAVES.key, Settings.MAX_REEL_SAVES);
            settings.put(Settings.MAX_REEL_VIEWS.key, Settings.MAX_REEL_VIEWS);
            settings.put(Settings.MIN_REEL_LIKES_PER_1000.key, Settings.MIN_REEL_LIKES_PER_1000);
            settings.put(Settings.MIN_REEL_COMMENTS_PER_1000.key, Settings.MIN_REEL_COMMENTS_PER_1000);
            settings.put(Settings.MIN_REEL_SECONDS.key, Settings.MIN_REEL_SECONDS);
            settings.put(Settings.MAX_REEL_SECONDS.key, Settings.MAX_REEL_SECONDS);
            settings.put(Settings.MAX_REEL_AGE_DAYS.key, Settings.MAX_REEL_AGE_DAYS);
            settings.put(Settings.REELS_NEWEST_FIRST.key, Settings.REELS_NEWEST_FIRST);
            // Also on Home: its row shows only with Home's reads in the build.
            if (PatchFamily.feedTypesInBuild()) settings.put(Settings.HIDE_LOW_VIEW_HOME.key, Settings.HIDE_LOW_VIEW_HOME);
        }
        if (PatchFamily.STORY_PRIORITY.inBuild()) settings.put(Settings.STORY_PRIORITY_ACCOUNTS.key, Settings.STORY_PRIORITY_ACCOUNTS);
        if (PatchFamily.POST_PRIORITY.inBuild()) settings.put(Settings.POST_PRIORITY_ACCOUNTS.key, Settings.POST_PRIORITY_ACCOUNTS);
        if (PatchFamily.STORY_DOWNLOAD.inBuild() && PatchFamily.FULL_SCREEN_BARS.inBuild()) {
            settings.put(Settings.WHOLE_STORY_IN_STORY_MENU.key, Settings.WHOLE_STORY_IN_STORY_MENU);
        }
        if (PatchFamily.VOICE_CHANGER.inBuild()) settings.put(Settings.VOICE_CHANGER_VOICE.key, Settings.VOICE_CHANGER_VOICE);
        if (PatchFamily.CALL_BLOCKER.inBuild()) {
            settings.put(Settings.CALL_BLOCK_MODE.key, Settings.CALL_BLOCK_MODE);
            settings.put(Settings.CALL_BLOCK_ACCOUNTS.key, Settings.CALL_BLOCK_ACCOUNTS);
            settings.put(Settings.CALL_BLOCK_DECLINE.key, Settings.CALL_BLOCK_DECLINE);
        }
        if (PatchFamily.SANITIZE_SHARING_LINKS.inBuild()) settings.put(Settings.SHARING_DOMAIN.key, Settings.SHARING_DOMAIN);
        if (PatchFamily.LIKE_ANIMATION.inBuild()) settings.put(Settings.LIKE_ANIMATION.key, Settings.LIKE_ANIMATION);
        if (PatchFamily.LIKE_ANIMATION.inBuild()) settings.put(Settings.GROW_LIKE_HEART.key, Settings.GROW_LIKE_HEART);
        if (PatchFamily.LIKE_ANIMATION.inBuild()) settings.put(Settings.FLY_LIKE_HEART.key, Settings.FLY_LIKE_HEART);
        if (PatchFamily.HEADER_TEXT.inBuild()) {
            settings.put(Settings.HEADER_TEXT.key, Settings.HEADER_TEXT);
            settings.put(Settings.HEADER_TEXT_FONT.key, Settings.HEADER_TEXT_FONT);
            settings.put(Settings.HEADER_TEXT_CENTER.key, Settings.HEADER_TEXT_CENTER);
        }
        if (PatchFamily.PROFILE_SUGGESTIONS.inBuild()) settings.put(Settings.HIDDEN_NOTIFICATION_KINDS.key, Settings.HIDDEN_NOTIFICATION_KINDS);
        if (PatchFamily.NOTIFICATION_GROUPS.inBuild()) {
            settings.put(Settings.GROUP_NOTIFICATIONS_BY_TYPE.key, Settings.GROUP_NOTIFICATIONS_BY_TYPE);
            settings.put(Settings.MUTED_NOTIFICATION_CHANNELS.key, Settings.MUTED_NOTIFICATION_CHANNELS);
        }
        if (PatchFamily.PLAYBACK_QUALITY.inBuild()) {
            settings.put(Settings.PLAYBACK_QUALITY.key, Settings.PLAYBACK_QUALITY);
            settings.put(Settings.PLAYBACK_QUALITY_STEPS_DOWN.key, Settings.PLAYBACK_QUALITY_STEPS_DOWN);
            settings.put(Settings.QUALITY_TAB_TARGET.key, Settings.QUALITY_TAB_TARGET);
        }
        if (PatchFamily.DATA_SAVER.inBuild()) {
            settings.put(Settings.DATA_SAVER_MOBILE_DATA_ONLY.key, Settings.DATA_SAVER_MOBILE_DATA_ONLY);
        }
        if (PatchFamily.TAP_TO_PLAY.inBuild()) {
            settings.put(Settings.TAP_TO_PLAY_SCOPE.key, Settings.TAP_TO_PLAY_SCOPE);
            settings.put(Settings.TAP_TO_PLAY_AUTO_SCROLL_WAITS.key, Settings.TAP_TO_PLAY_AUTO_SCROLL_WAITS);
        }
        if (PatchFamily.REEL_TAP_AND_VOLUME.inBuild()) settings.put(Settings.REEL_TAP_CHOICE.key, Settings.REEL_TAP_CHOICE);
        if (PatchFamily.REEL_SCROLLING.inBuild()) {
            settings.put(Settings.SCROLL_BREAK.key, Settings.SCROLL_BREAK);
            settings.put(Settings.SCROLL_BREAK_LENGTH.key, Settings.SCROLL_BREAK_LENGTH);
            settings.put(Settings.SCROLL_BREAK_DAILY.key, Settings.SCROLL_BREAK_DAILY);
            settings.put(Settings.REEL_CAP_COUNT.key, Settings.REEL_CAP_COUNT);
            settings.put(Settings.REEL_CAP_BREAK.key, Settings.REEL_CAP_BREAK);
        }
        if (PatchFamily.REEL_DECLUTTER.inBuild()) {
            settings.put(Settings.FRIENDS_TAB_PICKS.key, Settings.FRIENDS_TAB_PICKS);
            settings.put(Settings.REEL_ROW_LOWER.key, Settings.REEL_ROW_LOWER);
            settings.put(Settings.BURN_IN_GUARD.key, Settings.BURN_IN_GUARD);
            settings.put(Settings.BURN_IN_WAIT.key, Settings.BURN_IN_WAIT);
            settings.put(Settings.BURN_IN_STAY_DIM.key, Settings.BURN_IN_STAY_DIM);
            settings.put(Settings.BURN_IN_LIGHT_WHEN_PAUSED.key, Settings.BURN_IN_LIGHT_WHEN_PAUSED);
            settings.put(Settings.BURN_IN_STORIES.key, Settings.BURN_IN_STORIES);
            if (PatchFamily.LIKE_ANIMATION.inBuild()) settings.put(Settings.BURN_IN_DIM_HEART.key, Settings.BURN_IN_DIM_HEART);
            settings.put(Settings.START_REEL_CLEAR_MODE.key, Settings.START_REEL_CLEAR_MODE);
        }
        if (GhostMode.offered(GhostMode.switches(PatchFamily.inThisBuild()))) {
            settings.put(Settings.GHOST_MODE_PICKS.key, Settings.GHOST_MODE_PICKS);
            settings.put(Settings.GHOST_TAB_TARGET.key, Settings.GHOST_TAB_TARGET);
        }
        if (PatchFamily.PROFILE_PICTURE.inBuild()) {
            settings.put(Settings.SAVED_PROFILES_TAB_TARGET.key, Settings.SAVED_PROFILES_TAB_TARGET);
            settings.put(Settings.PROFILE_HISTORY_ACCOUNTS.key, Settings.PROFILE_HISTORY_ACCOUNTS);
        }
        if (PatchFamily.favoritesFeedInBuild()) settings.put(Settings.FAVORITES_TAB_TARGET.key, Settings.FAVORITES_TAB_TARGET);
        if (PatchFamily.MESSAGE_BOX.inBuild()) settings.put(Settings.HIDDEN_MESSAGE_BOX_BUTTONS.key, Settings.HIDDEN_MESSAGE_BOX_BUTTONS);
        if (PatchFamily.ASK_BEFORE_CALL.inBuild()) settings.put(Settings.CHAT_HEADER_MENU.key, Settings.CHAT_HEADER_MENU);
        if (PatchFamily.ASK_BEFORE_LIKE.inBuild()) settings.put(Settings.HIDDEN_PEEK_ITEMS.key, Settings.HIDDEN_PEEK_ITEMS);
        if (PatchFamily.COMMENT_COPY.inBuild() || PatchFamily.COMMENT_PHOTO.inBuild()) {
            settings.put(Settings.HIDDEN_COMMENT_MENU_ITEMS.key, Settings.HIDDEN_COMMENT_MENU_ITEMS);
        }
        // Its row shows only where Instagram's favorites can get the GIFs (#1136).
        if (PatchFamily.commentGifInstagramInBuild()) settings.put(Settings.FAVORITE_GIFS_PLACE.key, Settings.FAVORITE_GIFS_PLACE);
        if (PatchFamily.MENU_ITEMS.inBuild()) {
            settings.put(Settings.HIDDEN_MENU_ITEMS.key, Settings.HIDDEN_MENU_ITEMS);
            settings.put(Settings.MENU_ORDER.key, Settings.MENU_ORDER);
        }
        if (PatchFamily.PROFILE_TABS.inBuild()) {
            settings.put(Settings.HIDDEN_OWN_PROFILE_TABS.key, Settings.HIDDEN_OWN_PROFILE_TABS);
            settings.put(Settings.HIDDEN_PROFILE_TABS.key, Settings.HIDDEN_PROFILE_TABS);
        }
        if (PatchFamily.STORY_TIME.inBuild()) settings.put(Settings.STORY_TIME_MODE.key, Settings.STORY_TIME_MODE);
        if (PatchFamily.STORY_MENTIONS.inBuild()) settings.put(Settings.STORY_MENTIONS_LOOK.key, Settings.STORY_MENTIONS_LOOK);
        if (PatchFamily.STORY_SEEN.inBuild() && PatchFamily.STORY_DOWNLOAD.inBuild()) {
            settings.put(Settings.STORY_VIEWS_HIDDEN_FROM.key, Settings.STORY_VIEWS_HIDDEN_FROM);
        }
        if (PatchFamily.STORY_SEEN.inBuild() || PatchFamily.STORY_DOWNLOAD.inBuild()) {
            settings.put(Settings.STORY_BUTTONS_PLACE.key, Settings.STORY_BUTTONS_PLACE);
        }
        if (PatchFamily.STORY_REPLY_BOX.inBuild()) settings.put(Settings.STORY_COMMENT_LINE.key, Settings.STORY_COMMENT_LINE);
        if (PatchFamily.STORY_BUTTONS_ROOM.inBuild()) settings.put(Settings.STORY_CONTROLS_SPACING.key, Settings.STORY_CONTROLS_SPACING);
        if (PatchFamily.CAROUSEL_ARROWS.inBuild()) settings.put(Settings.CAROUSEL_PILL_LOOK.key, Settings.CAROUSEL_PILL_LOOK);
        if (PatchFamily.EXPAND_CAPTIONS.inBuild()) {
            settings.put(Settings.CAPTION_LINES.key, Settings.CAPTION_LINES);
            settings.put(Settings.REEL_CAPTION_LINES.key, Settings.REEL_CAPTION_LINES);
        }
        if (PatchFamily.FEED_HEADER_LINE.inBuild()) {
            settings.put(Settings.FEED_HEADER_LINE_HIDDEN.key, Settings.FEED_HEADER_LINE_HIDDEN);
            settings.put(Settings.REEL_HEADER_LINE_HIDDEN.key, Settings.REEL_HEADER_LINE_HIDDEN);
        }
        if (PatchFamily.FEED_SEEK_BAR.inBuild()) {
            settings.put(Settings.FEED_SEEK_BAR_LOOK.key, Settings.FEED_SEEK_BAR_LOOK);
            settings.put(Settings.SEEK_BAR_SHAPE.key, Settings.SEEK_BAR_SHAPE);
            settings.put(Settings.FEED_SEEK_SHAPE.key, Settings.FEED_SEEK_SHAPE);
            settings.put(Settings.FEED_DOUBLE_TAP_SKIP_SECONDS.key, Settings.FEED_DOUBLE_TAP_SKIP_SECONDS);
            settings.put(Settings.FEED_SEEK_TIME.key, Settings.FEED_SEEK_TIME);
            settings.put(Settings.FEED_SEEK_TIME_LEFT.key, Settings.FEED_SEEK_TIME_LEFT);
            settings.put(Settings.FEED_SEEK_TIME_UNDER_TAGS.key, Settings.FEED_SEEK_TIME_UNDER_TAGS);
            settings.put(Settings.FEED_SEEK_TIME_TOP.key, Settings.FEED_SEEK_TIME_TOP);
            settings.put(Settings.FEED_HIDE_COUNTDOWN.key, Settings.FEED_HIDE_COUNTDOWN);
            settings.put(Settings.FEED_SEEK_SKIP_MUSIC_PHOTOS.key, Settings.FEED_SEEK_SKIP_MUSIC_PHOTOS);
            settings.put(Settings.SEEK_PREVIEW.key, Settings.SEEK_PREVIEW);
            settings.put(Settings.FEED_SEEK_BAR_ON_EDGE.key, Settings.FEED_SEEK_BAR_ON_EDGE);
            settings.put(Settings.FEED_SKIP_ARROWS.key, Settings.FEED_SKIP_ARROWS);
        }
        if (PatchFamily.REEL_DOUBLE_TAP_SKIP.inBuild()) {
            settings.put(Settings.DOUBLE_TAP_SKIP_REELS_SECONDS.key, Settings.DOUBLE_TAP_SKIP_REELS_SECONDS);
        }
        if (PatchFamily.REEL_SEEK_BAR.inBuild()) {
            settings.put(Settings.REEL_SEEK_GESTURE_GAP.key, Settings.REEL_SEEK_GESTURE_GAP);
        }
        if (PatchFamily.STORY_SWIPE_REPLY.inBuild()) {
            settings.put(Settings.STORY_DOUBLE_TAP_SKIP_SECONDS.key, Settings.STORY_DOUBLE_TAP_SKIP_SECONDS);
        }
        if (PatchFamily.FEED_AUTO_SCROLL.inBuild()) {
            settings.put(Settings.FEED_AUTO_SCROLL_SECONDS.key, Settings.FEED_AUTO_SCROLL_SECONDS);
        }
        if (PatchFamily.homePostAgeInBuild()) settings.put(Settings.HOME_POST_MAX_DAYS.key, Settings.HOME_POST_MAX_DAYS);
        if (PatchFamily.STORY_SEEK_BAR.inBuild()) {
            settings.put(Settings.STORY_SEEK_BAR_LOOK.key, Settings.STORY_SEEK_BAR_LOOK);
            settings.put(Settings.STORY_SEEK_BAR_POSITION.key, Settings.STORY_SEEK_BAR_POSITION);
            settings.put(Settings.STORY_SEEK_TIME.key, Settings.STORY_SEEK_TIME);
            settings.put(Settings.STORY_SEEK_TIME_LEFT.key, Settings.STORY_SEEK_TIME_LEFT);
        }
        if (PatchFamily.FRIENDSHIP_STATUS.inBuild()) settings.put(Settings.FOLLOW_LABEL_PLACE.key, Settings.FOLLOW_LABEL_PLACE);
        if (PatchFamily.FULL_SCREEN_BARS.inBuild()) {
            settings.put(Settings.FULL_SCREEN_HIDES.key, Settings.FULL_SCREEN_HIDES);
            settings.put(Settings.REEL_TAB_BAR_GAP.key, Settings.REEL_TAB_BAR_GAP);
        }
        if (PatchFamily.TAB_BAR_LAYOUT.inBuild()) {
            settings.put(Settings.TAB_BAR_LAYOUT.key, Settings.TAB_BAR_LAYOUT);
            settings.put(Settings.DOCKED_TAB_BAR.key, Settings.DOCKED_TAB_BAR);
        }
        // The Saved long press sits on the Tab bar page, which these patches bring (discussion #988).
        if (PatchFamily.TAB_BAR_LAYOUT.inBuild() || PatchFamily.REELS_TAB.inBuild() || PatchFamily.GLASS_TAB_BAR.inBuild()) {
            settings.put(Settings.SAVED_TAB_TARGET.key, Settings.SAVED_TAB_TARGET);
            // The tab only: the chat it opens stays on this phone, out of every export.
            if (PatchFamily.MESSAGES_LOCK.inBuild()) {
                settings.put(Settings.SHORTCUT_CHAT_TAB_TARGET.key, Settings.SHORTCUT_CHAT_TAB_TARGET);
            }
        }
        if (PatchFamily.SWIPE_TO_CREATE.inBuild()) settings.put(Settings.HOME_SWIPE_OPENS.key, Settings.HOME_SWIPE_OPENS);
        if (PatchFamily.REELS_TAB.inBuild()) {
            settings.put(Settings.START_TAB.key, Settings.START_TAB);
            settings.put(Settings.TAB_ORDER.key, Settings.TAB_ORDER);
            settings.put(Settings.HIDDEN_TAB_BADGES.key, Settings.HIDDEN_TAB_BADGES);
            settings.put(Settings.TAB_ICON_SIZE.key, Settings.TAB_ICON_SIZE);
            settings.put(Settings.HOME_HEADER_BUTTONS_SIDE.key, Settings.HOME_HEADER_BUTTONS_SIDE);
        }
        if (PatchFamily.GLASS_TAB_BAR.inBuild()) {
            settings.put(Settings.GLASS_TAB_BAR_HAPTIC_STYLE.key, Settings.GLASS_TAB_BAR_HAPTIC_STYLE);
            settings.put(Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH.key, Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH);
            settings.put(Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME.key, Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME);
            settings.put(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key, Settings.GLASS_TAB_BAR_BLUR_RADIUS);
            settings.put(Settings.GLASS_TAB_BAR_OPACITY.key, Settings.GLASS_TAB_BAR_OPACITY);
            settings.put(Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.key, Settings.GLASS_TAB_BAR_REFRACT_STRENGTH);
            settings.put(Settings.GLASS_TAB_BAR_HEIGHT.key, Settings.GLASS_TAB_BAR_HEIGHT);
            settings.put(Settings.GLASS_TAB_BAR_CORNERS.key, Settings.GLASS_TAB_BAR_CORNERS);
            settings.put(Settings.GLASS_TAB_BAR_LIFT.key, Settings.GLASS_TAB_BAR_LIFT);
            settings.put(Settings.GLASS_TAB_BAR_REELS_HIDE.key, Settings.GLASS_TAB_BAR_REELS_HIDE);
            settings.put(Settings.GLASS_TAB_BAR_TINT.key, Settings.GLASS_TAB_BAR_TINT);
            settings.put(Settings.GLASS_TAB_BAR_TINT_CUSTOM.key, Settings.GLASS_TAB_BAR_TINT_CUSTOM);
            settings.put(Settings.GLASS_TAB_BAR_SIDE_MARGIN.key, Settings.GLASS_TAB_BAR_SIDE_MARGIN);
            settings.put(Settings.GLASS_TAB_BAR_PILL_SIDE.key, Settings.GLASS_TAB_BAR_PILL_SIDE);
            settings.put(Settings.GLASS_TAB_BAR_SATURATION.key, Settings.GLASS_TAB_BAR_SATURATION);
        }
        if (PatchFamily.SHARED_POST_LOOK.inBuild()) {
            settings.put(Settings.IOS_SHARED_POST_SHADOW.key, Settings.IOS_SHARED_POST_SHADOW);
            settings.put(Settings.IOS_SHARED_POST_NAME_SIZE.key, Settings.IOS_SHARED_POST_NAME_SIZE);
        }
        if (PatchFamily.GLASS_CHAT.inBuild()) {
            settings.put(Settings.GLASS_CHAT_TOP_BAR_OPACITY.key, Settings.GLASS_CHAT_TOP_BAR_OPACITY);
            settings.put(Settings.GLASS_CHAT_BOX_OPACITY.key, Settings.GLASS_CHAT_BOX_OPACITY);
        }
        if (PatchFamily.SHARE_SHEET.inBuild()) {
            settings.put(Settings.HIDDEN_SHARE_SHEET_BUTTONS.key, Settings.HIDDEN_SHARE_SHEET_BUTTONS);
        }
        if (PatchFamily.ACCENT_COLOR.inBuild()) {
            settings.put(Settings.ACCENT_HUE.key, Settings.ACCENT_HUE);
            settings.put(Settings.ACCENT_CUSTOM.key, Settings.ACCENT_CUSTOM);
            settings.put(Settings.ACCENT_TEXT_COLOR.key, Settings.ACCENT_TEXT_COLOR);
            settings.put(Settings.ACCENT_LINK_COLOR.key, Settings.ACCENT_LINK_COLOR);
            settings.put(Settings.ACCENT_DIVIDER_COLOR.key, Settings.ACCENT_DIVIDER_COLOR);
        }
        if (PatchFamily.FONT.inBuild()) {
            settings.put(Settings.FONT.key, Settings.FONT);
            settings.put(Settings.TEXT_SIZE.key, Settings.TEXT_SIZE);
        }
        if (PatchFamily.EMOJI_STYLE.inBuild()) settings.put(Settings.EMOJI_FONT.key, Settings.EMOJI_FONT);
        if (PatchFamily.APP_ICON.inBuild()) settings.put(Settings.APP_ICON.key, Settings.APP_ICON);
        if (PatchFamily.SETTINGS_ROWS.inBuild()) settings.put(Settings.HIDDEN_SETTINGS_ROWS.key, Settings.HIDDEN_SETTINGS_ROWS);
        if (PatchFamily.REEL_DOWNLOAD.inBuild()) {
            settings.put(Settings.DOWNLOAD_REEL_COVER.key, Settings.DOWNLOAD_REEL_COVER);
            settings.put(Settings.DOWNLOAD_REEL_AUDIO.key, Settings.DOWNLOAD_REEL_AUDIO);
            settings.put(Settings.DOWNLOAD_REEL_SONG.key, Settings.DOWNLOAD_REEL_SONG);
            settings.put(Settings.REEL_DOWNLOAD_BUTTON.key, Settings.REEL_DOWNLOAD_BUTTON);
            settings.put(Settings.REEL_DOWNLOAD_BUTTON_ASKS.key, Settings.REEL_DOWNLOAD_BUTTON_ASKS);
            settings.put(Settings.REEL_NOT_INTERESTED_BUTTON.key, Settings.REEL_NOT_INTERESTED_BUTTON);
            settings.put(Settings.REEL_INTERESTED_BUTTON.key, Settings.REEL_INTERESTED_BUTTON);
            settings.put(Settings.REEL_BLOCK_BUTTON.key, Settings.REEL_BLOCK_BUTTON);
            settings.put(Settings.HIDE_SOUND_REELS.key, Settings.HIDE_SOUND_REELS);
            // Also on Home: its row shows only with Home's reads in the build.
            if (PatchFamily.feedTypesInBuild()) settings.put(Settings.HIDE_SOUND_HOME.key, Settings.HIDE_SOUND_HOME);
            settings.put(Settings.TEXT_BUTTON_ON_REELS.key, Settings.TEXT_BUTTON_ON_REELS);
            settings.put(Settings.WHOLE_REEL_IN_REEL_MENU.key, Settings.WHOLE_REEL_IN_REEL_MENU);
            // Transcript in the reel menu: its row shows only when the player's loader of a caption file was found.
            if (PatchFamily.reelTranscriptInBuild()) settings.put(Settings.TRANSCRIPT_IN_REEL_MENU.key, Settings.TRANSCRIPT_IN_REEL_MENU);
            // Don't suggest in the reel menu: its row shows only when the sheet after Not interested was found.
            if (PatchFamily.reelDontSuggestInBuild()) settings.put(Settings.REEL_DONT_SUGGEST.key, Settings.REEL_DONT_SUGGEST);
            if (PatchFamily.KEEP_REEL_SPEED.inBuild()) {
                settings.put(Settings.SPEED_BUTTON_ON_REELS.key, Settings.SPEED_BUTTON_ON_REELS);
                settings.put(Settings.SPEED_IN_REEL_MENU.key, Settings.SPEED_IN_REEL_MENU);
                settings.put(Settings.SPEED_ON_BUTTON.key, Settings.SPEED_ON_BUTTON);
                settings.put(Settings.SPEED_BUTTON_STEPS.key, Settings.SPEED_BUTTON_STEPS);
                settings.put(Settings.SPEED_STEP_LIST.key, Settings.SPEED_STEP_LIST);
            }
            if (PatchFamily.REEL_AUTO_SCROLL.inBuild()) {
                settings.put(Settings.AUTO_SCROLL_IN_REEL_MENU.key, Settings.AUTO_SCROLL_IN_REEL_MENU);
            }
            if (PatchFamily.REEL_DECLUTTER.inBuild()) {
                settings.put(Settings.FULL_SCREEN_BUTTON_ON_REELS.key, Settings.FULL_SCREEN_BUTTON_ON_REELS);
            }
            if (PatchFamily.REEL_TAP_AND_VOLUME.inBuild()) {
                settings.put(Settings.MUTE_BUTTON_ON_REELS.key, Settings.MUTE_BUTTON_ON_REELS);
                settings.put(Settings.MUTE_BUTTON_IN_CLEAR_MODE.key, Settings.MUTE_BUTTON_IN_CLEAR_MODE);
                settings.put(Settings.PLAY_PAUSE_BUTTON_ON_REELS.key, Settings.PLAY_PAUSE_BUTTON_ON_REELS);
            }
        }
        if (PatchFamily.REEL_POST_TIME.inBuild()) {
            settings.put(Settings.REEL_POST_TIME_SECONDS.key, Settings.REEL_POST_TIME_SECONDS);
            settings.put(Settings.REEL_POST_TIME_AGO.key, Settings.REEL_POST_TIME_AGO);
        }
        if (PatchFamily.VIDEO_DOWNLOAD.inBuild()) settings.put(Settings.DOWNLOAD_FEED_COVER.key, Settings.DOWNLOAD_FEED_COVER);
        if (PatchFamily.VIDEO_DOWNLOAD.inBuild()) settings.put(Settings.MUSIC_PHOTOS_AS_PHOTOS.key, Settings.MUSIC_PHOTOS_AS_PHOTOS);
        if (PatchFamily.VIDEO_DOWNLOAD.inBuild()) settings.put(Settings.DOWNLOAD_CHOOSE_PAGES.key, Settings.DOWNLOAD_CHOOSE_PAGES);
        if (PatchFamily.VIDEO_DOWNLOAD.inBuild()) {
            settings.put(Settings.FEED_DOWNLOAD_BUTTON.key, Settings.FEED_DOWNLOAD_BUTTON);
            settings.put(Settings.FEED_DOWNLOAD_ALL_PAGES.key, Settings.FEED_DOWNLOAD_ALL_PAGES);
            settings.put(Settings.HOLD_TO_DOWNLOAD.key, Settings.HOLD_TO_DOWNLOAD);
            settings.put(Settings.HOLD_FINGERS.key, Settings.HOLD_FINGERS);
            settings.put(Settings.HOLD_TIME.key, Settings.HOLD_TIME);
        }
        if (PatchFamily.REEL_DOWNLOAD.inBuild() || PatchFamily.VIDEO_DOWNLOAD.inBuild()) {
            settings.put(Settings.OPEN_IN_PLAYER.key, Settings.OPEN_IN_PLAYER);
        }
        if (PatchFamily.REEL_DOWNLOAD.inBuild() || PatchFamily.STORY_DOWNLOAD.inBuild()
                || PatchFamily.VIDEO_DOWNLOAD.inBuild()) {
            settings.put(Settings.DOWNLOAD_COMPATIBLE.key, Settings.DOWNLOAD_COMPATIBLE);
            settings.put(Settings.DOWNLOAD_CONVERT.key, Settings.DOWNLOAD_CONVERT);
            settings.put(Settings.DOWNLOAD_NO_AV1.key, Settings.DOWNLOAD_NO_AV1);
            settings.put(Settings.DOWNLOAD_NO_HDR.key, Settings.DOWNLOAD_NO_HDR);
            settings.put(Settings.DOWNLOAD_ORIGINAL_SOUND.key, Settings.DOWNLOAD_ORIGINAL_SOUND);
            settings.put(Settings.SAVE_VIDEOS_AS_MKV.key, Settings.SAVE_VIDEOS_AS_MKV);
            // The switch only. What it remembered stays in DownloadHistory's own file, never exported.
            settings.put(Settings.DOWNLOAD_SKIP_SAVED.key, Settings.DOWNLOAD_SKIP_SAVED);
            settings.put(Settings.DOWNLOAD_SAVED_MARK.key, Settings.DOWNLOAD_SAVED_MARK);
            settings.put(Settings.DOWNLOAD_BUTTON_TICK.key, Settings.DOWNLOAD_BUTTON_TICK);
            settings.put(Settings.DOWNLOAD_PROGRESS_RING.key, Settings.DOWNLOAD_PROGRESS_RING);
            // The switch only, like the one above. The list itself stays on the phone and is never exported.
            settings.put(Settings.VIEWING_HISTORY.key, Settings.VIEWING_HISTORY);
            settings.put(Settings.VIEWING_HISTORY_DAYS.key, Settings.VIEWING_HISTORY_DAYS);
            settings.put(Settings.SEND_DOWNLOADS_TO_APP.key, Settings.SEND_DOWNLOADS_TO_APP);
            settings.put(Settings.DOWNLOAD_QUALITY.key, Settings.DOWNLOAD_QUALITY);
            settings.put(Settings.SAVE_FOLDER.key, Settings.SAVE_FOLDER);
            // Its row shows only with Save comment photo in the build (#959).
            if (PatchFamily.COMMENT_PHOTO.inBuild()) settings.put(Settings.COMMENT_SAVE_FOLDER.key, Settings.COMMENT_SAVE_FOLDER);
            settings.put(Settings.SAVE_FOLDER_PER_ACCOUNT.key, Settings.SAVE_FOLDER_PER_ACCOUNT);
            settings.put(Settings.SAVE_ONE_ALBUM.key, Settings.SAVE_ONE_ALBUM);
            settings.put(Settings.SAVE_NAME_BY_POST.key, Settings.SAVE_NAME_BY_POST);
            settings.put(Settings.SAVE_POST_DATE.key, Settings.SAVE_POST_DATE);
            settings.put(Settings.SAVE_PHOTO_METADATA.key, Settings.SAVE_PHOTO_METADATA);
            settings.put(Settings.SAVE_PHOTO_SCRUB.key, Settings.SAVE_PHOTO_SCRUB);
            settings.put(Settings.FILENAME_TEMPLATE.key, Settings.FILENAME_TEMPLATE);
        }
        // Its row shows with any download patch, as the Downloads section does (#1259).
        if (PatchFamily.REEL_DOWNLOAD.inBuild() || PatchFamily.STORY_DOWNLOAD.inBuild()
                || PatchFamily.VIDEO_DOWNLOAD.inBuild() || PatchFamily.PROFILE_PICTURE.inBuild()
                || PatchFamily.VOICE_MESSAGE.inBuild() || PatchFamily.DM_MEDIA.inBuild()) {
            settings.put(Settings.DOWNLOAD_QUIET.key, Settings.DOWNLOAD_QUIET);
        }
        settings.put(BaseSettings.DEBUG.key, BaseSettings.DEBUG);
        settings.put(Settings.NAVIGATION_SETTINGS_TARGET.key, Settings.NAVIGATION_SETTINGS_TARGET);
        settings.put(Settings.HIDE_MENU_ROW.key, Settings.HIDE_MENU_ROW);
        settings.put(Settings.PROFILE_MENU_LONG_PRESS.key, Settings.PROFILE_MENU_LONG_PRESS);
        // A backup with every way in off still leaves the menu row ({@link SettingsEntry#menuRowLeftOut}).
        settings.put(Settings.SETTINGS_SHORTCUT.key, Settings.SETTINGS_SHORTCUT);
        settings.put(Settings.SETTINGS_LOGO_PRESS.key, Settings.SETTINGS_LOGO_PRESS);
        settings.put(Settings.PAUSE_SHORTCUT.key, Settings.PAUSE_SHORTCUT);
        settings.put(Settings.CATEGORY_PAGES.key, Settings.CATEGORY_PAGES);
        settings.put(Settings.CATEGORY_OWN_PAGE.key, Settings.CATEGORY_OWN_PAGE);
        settings.put(Settings.CATEGORY_GRID.key, Settings.CATEGORY_GRID);
        settings.put(Settings.DESCRIPTIONS_BEHIND_INFO.key, Settings.DESCRIPTIONS_BEHIND_INFO);
        settings.put(Settings.SETTINGS_BLACK_LOOK.key, Settings.SETTINGS_BLACK_LOOK);
        settings.put(Settings.SETTINGS_LIGHT_LOOK.key, Settings.SETTINGS_LIGHT_LOOK);
        settings.put(Settings.SETTINGS_FOLLOW_DARK_MODE.key, Settings.SETTINGS_FOLLOW_DARK_MODE);
        settings.put(Settings.SETTINGS_INSTAGRAM_LOOK.key, Settings.SETTINGS_INSTAGRAM_LOOK);
        settings.put(Settings.SETTINGS_MATERIAL_SWITCHES.key, Settings.SETTINGS_MATERIAL_SWITCHES);
        // The name only. The logo can be a picture kept on this phone, so it stays here (#872).
        settings.put(Settings.SETTINGS_HEADER_NAME.key, Settings.SETTINGS_HEADER_NAME);
        settings.put(Settings.DATE_SETTINGS_EXPORT.key, Settings.DATE_SETTINGS_EXPORT);
        return settings;
    }

    /**
     * Export saved choices even during Pause, never the neutral answers the hooks see, the saved
     * profiles while Saved profiles is in the build, and the saved comments while Save comments is.
     */
    public static synchronized byte[] export() throws IOException {
        return export(true);
    }

    /**
     * One account's copy for Settings per account (#1199): what {@link #export()} writes, on one
     * line, without the saved profiles and comments (one list each for every account) and without the settings
     * {@link #keptByReset} keeps, so the locks, Pause, Debug, fonts and pictures stay the same on
     * every account.
     */
    static synchronized byte[] accountCopy() throws IOException {
        return export(false);
    }

    private static byte[] export(boolean file) throws IOException {
        synchronized (Setting.class) {
            try {
                Map<String, Setting<?>> allowed = eligible();
                JSONObject values = new JSONObject();
                for (Setting<?> setting : allowed.values()) {
                    if (!file && keptByReset(setting)) continue;
                    values.put(setting.key, entry(setting.savedValue()));
                }
                JSONObject root = new JSONObject().put("project", "HushGram").put("schema", 1).put("settings", values);
                if (!file) {
                    byte[] bytes = root.toString().getBytes(StandardCharsets.UTF_8);
                    if (bytes.length > MAX_BYTES || values.length() > MAX_ENTRIES) throw invalid();
                    return bytes;
                }
                Context context = allowed.containsKey(Settings.SAVED_PROFILES.key) ? Utils.getContext() : null;
                JSONArray profiles = context == null ? new JSONArray() : SavedProfiles.backup(context, true);
                if (profiles.length() > 0) root.put(PROFILES, profiles);
                Context commented = allowed.containsKey(Settings.SAVE_COMMENTS.key) ? Utils.getContext() : null;
                JSONArray comments = commented == null ? new JSONArray() : SavedComments.backup(commented);
                if (comments.length() > 0) root.put(COMMENTS, comments);
                byte[] bytes = root.toString(2).getBytes(StandardCharsets.UTF_8);
                // Picture addresses are most of a long list, and Instagram stops answering them within days anyway.
                if (bytes.length > MAX_BYTES && profiles.length() > 0) {
                    bytes = root.put(PROFILES, SavedProfiles.backup(context, false)).toString(2).getBytes(StandardCharsets.UTF_8);
                }
                if (bytes.length > MAX_BYTES && comments.length() > 0) bytes = newestCommentsThatFit(root, comments);
                if (bytes.length > MAX_BYTES || values.length() > MAX_ENTRIES) throw invalid();
                return bytes;
            } catch (JSONException failure) {
                throw invalid();
            }
        }
    }

    /**
     * [root] with as many of the newest of [comments] as fit {@link #MAX_BYTES}, found by halving, and
     * none when not even one does. Comments can run to thousands of characters, so a full list of long
     * ones is bigger than a file may be, and the oldest stay on the phone only.
     */
    private static byte[] newestCommentsThatFit(JSONObject root, JSONArray comments) throws JSONException {
        int fits = 0;
        int over = comments.length();
        byte[] best = null;
        while (fits < over) {
            int tried = (fits + over + 1) / 2;
            JSONArray newest = new JSONArray();
            for (int at = 0; at < tried; at++) newest.put(comments.get(at));
            byte[] bytes = root.put(COMMENTS, newest).toString(2).getBytes(StandardCharsets.UTF_8);
            if (bytes.length <= MAX_BYTES) {
                fits = tried;
                best = bytes;
            } else {
                over = tried - 1;
            }
        }
        if (best != null) return best;
        root.remove(COMMENTS);
        return root.toString(2).getBytes(StandardCharsets.UTF_8);
    }

    /** Read at most the bound plus one byte; a dishonest provider cannot grow an unbounded buffer. */
    public static byte[] read(InputStream input) throws IOException {
        if (input == null) throw invalid();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        while (true) {
            int count = input.read(buffer, 0, Math.min(buffer.length, MAX_BYTES + 1 - bytes.size()));
            if (count == -1) return bytes.toByteArray();
            if (count == 0) throw invalid();
            bytes.write(buffer, 0, count);
            if (bytes.size() > MAX_BYTES) throw invalid();
        }
    }

    /**
     * Validate every entry before starting the only write transaction. A file whose shape is wrong
     * is refused whole. An entry this build can't take is skipped and counted: an unknown or
     * ineligible key, a value of another type than its setting's, an enum constant this build
     * doesn't have, or text its setting's own check refuses. A file from a newer HushGram can carry
     * any of these, and one of them no longer costs every other choice in it. A setting the file
     * doesn't name at all goes back to its default in the same save (#1091), but for the ones
     * {@link #keptByReset} keeps, so the result matches the file rather than what was there before.
     */
    public static synchronized Result restore(byte[] bytes) throws IOException {
        return restore(bytes, () -> true);
    }

    /** Rechecks the calling page's permission at the transaction boundary, after file validation. */
    public static synchronized Result restore(byte[] bytes, java.util.function.BooleanSupplier mayCommit) throws IOException {
        return restore(bytes, mayCommit, true);
    }

    /**
     * Puts an account's copy from {@link #accountCopy()} back (#1199) the way a restore does, but
     * with no Undo on offer and never a saved profile, and the settings {@link #keptByReset} keeps
     * stay as they are even when the copy names them.
     */
    static synchronized Result applyAccountCopy(byte[] bytes) throws IOException {
        return restore(bytes, () -> true, false);
    }

    private static Result restore(byte[] bytes, java.util.function.BooleanSupplier mayCommit, boolean file) throws IOException {
        final Map<Setting<?>, Object> updates = new LinkedHashMap<>();
        final Map<String, Setting<?>> allowed = eligible();
        final List<SavedProfiles.Profile> profiles = new ArrayList<>();
        final List<SavedComments.Saved> comments = new ArrayList<>();
        // Every setting the file has an entry for, taken or not: a skipped one stays as it is.
        final java.util.Set<Setting<?>> named = new java.util.HashSet<>();
        int skipped = 0;
        int held = 0;
        try {
            JSONObject root = SettingsJson.parseObject(bytes, LIMITS);
            boolean listed = root.has(PROFILES);
            boolean commented = root.has(COMMENTS);
            if (root.length() != 3 + (listed ? 1 : 0) + (commented ? 1 : 0) || !"HushGram".equals(root.get("project"))
                    || !(root.get("schema") instanceof Integer) || root.getInt("schema") != 1
                    || !(root.get("settings") instanceof JSONObject)
                    || listed && !(root.get(PROFILES) instanceof JSONArray)
                    || commented && !(root.get(COMMENTS) instanceof JSONArray)) throw invalid();
            JSONObject values = root.getJSONObject("settings");
            if (values.length() > MAX_ENTRIES) throw invalid();
            for (java.util.Iterator<String> keys = values.keys(); keys.hasNext();) {
                String key = keys.next();
                if (!key.matches("[A-Za-z0-9_.-]{1,128}") || !(values.get(key) instanceof JSONObject)) throw invalid();
                JSONObject entry = values.getJSONObject(key);
                if (entry.length() != 2 || !(entry.get("type") instanceof String) || !entry.has("value")) throw invalid();
                Setting<?> setting = allowed.get(key);
                if (setting != null) named.add(setting);
                Object value = setting == null ? null : accepted(setting, entry.getString("type"), entry.get("value"));
                if (setting == null) {
                    // An entry under an older key names the setting it became, even with a value this build
                    // can't take, so a skipped one leaves that setting as it is too (#1091).
                    Setting<?> became = oldKeyTarget(key, allowed);
                    if (became != null) named.add(became);
                    // A file from before the glass sliders carries a step, which comes back as the value it drew (#391).
                    Map.Entry<Setting<?>, Object> step = oldGlassStep(key, entry.getString("type"), entry.get("value"), allowed);
                    // A file from before the pick under Hide the line under names carries Keep the place (#771).
                    if (step == null) step = oldKeptPlace(key, entry.getString("type"), entry.get("value"), allowed);
                    if (step != null) {
                        setting = step.getKey();
                        value = step.getValue();
                        // A file with both the step and the slider is a hand-made one; the slider wins.
                        if (values.has(setting.key)) {
                            skipped++;
                            continue;
                        }
                    }
                }
                if (value == null || !setting.includeWithImportExport) {
                    skipped++;
                    continue;
                }
                if (!file && keptByReset(setting)) continue;
                if (heldByLock(setting)) {
                    // Counted only when the file asked for a change: one matching what's saved changed nothing.
                    if (!value.equals(setting.savedValue())) held++;
                    continue;
                }
                updates.put(setting, value);
            }
            // A file from before the Reels switch had one switch for both questions, and every later
            // export writes the Reels one, so a file without it gives Reels the Home answer (#769).
            Object home = updates.get(Settings.HIDE_FEED_INTEREST);
            if (home != null && allowed.get(Settings.HIDE_REEL_INTEREST.key) == Settings.HIDE_REEL_INTEREST
                    && !values.has(Settings.HIDE_REEL_INTEREST.key)) updates.put(Settings.HIDE_REEL_INTEREST, home);
            // That one switch named both, so a Home entry this build skips or a lock holds leaves Reels as it is.
            if (values.has(Settings.HIDE_FEED_INTEREST.key) && !values.has(Settings.HIDE_REEL_INTEREST.key)
                    && allowed.get(Settings.HIDE_REEL_INTEREST.key) == Settings.HIDE_REEL_INTEREST) named.add(Settings.HIDE_REEL_INTEREST);
            if (listed) {
                // An entry that isn't an account is a file of the wrong shape. One the list couldn't
                // have saved is left out, and so is the whole list without Saved profiles in the build.
                JSONArray entries = root.getJSONArray(PROFILES);
                boolean taken = file && allowed.containsKey(Settings.SAVED_PROFILES.key);
                for (int at = 0; at < entries.length(); at++) {
                    if (!(entries.get(at) instanceof JSONObject)) throw invalid();
                    SavedProfiles.Profile profile = taken ? SavedProfiles.fromBackup(entries.getJSONObject(at)) : null;
                    if (profile != null) profiles.add(profile);
                }
            }
            if (commented) {
                // The same for the comments, without Save comments in the build (#1243).
                JSONArray entries = root.getJSONArray(COMMENTS);
                boolean taken = file && allowed.containsKey(Settings.SAVE_COMMENTS.key);
                for (int at = 0; at < entries.length(); at++) {
                    if (!(entries.get(at) instanceof JSONObject)) throw invalid();
                    SavedComments.Saved saved = taken ? SavedComments.fromBackup(entries.getJSONObject(at)) : null;
                    if (saved != null) comments.add(saved);
                }
            }
        } catch (JSONException | IllegalArgumentException failure) {
            throw invalid();
        }
        return commit(updates, allowed, named, profiles, comments, skipped, held, mayCommit, file);
    }

    /**
     * Reset all settings (#1091): every setting a backup carries goes back to how HushGram comes, as
     * a restore of a file that names none of them would, in one save with Undo. The ones
     * {@link #keptByReset} keeps stay as they are, and so do saved profiles and comments.
     */
    public static synchronized Result resetAll(java.util.function.BooleanSupplier mayCommit) throws IOException {
        return commit(new LinkedHashMap<>(), eligible(), Collections.emptySet(), Collections.emptyList(),
                Collections.emptyList(), 0, 0, mayCommit, true);
    }

    /**
     * Saves [updates] and, in the same batch, the default of every other setting in [allowed] that
     * [named] doesn't hold, then offers Undo for all of it when it's [undoable].
     */
    private static Result commit(Map<Setting<?>, Object> updates, Map<String, Setting<?>> allowed,
                                 java.util.Set<Setting<?>> named, List<SavedProfiles.Profile> profiles,
                                 List<SavedComments.Saved> comments,
                                 int skipped, int held, java.util.function.BooleanSupplier mayCommit,
                                 boolean undoable) throws IOException {
        Context context = Utils.getContext();
        synchronized (Setting.class) {
            requirePermission(mayCommit);
            // Authentication can change while a file is being validated. Hold lock switches at
            // the same boundary as the writes, even when the calling page itself stays open.
            for (var entries = updates.entrySet().iterator(); entries.hasNext();) {
                var entry = entries.next();
                if (heldByLock(entry.getKey())) {
                    if (!entry.getValue().equals(entry.getKey().savedValue())) held++;
                    entries.remove();
                }
            }
            int reset = 0;
            for (Setting<?> setting : allowed.values()) {
                if (named.contains(setting) || updates.containsKey(setting) || !setting.includeWithImportExport
                        || keptByReset(setting) || heldByLock(setting)
                        || java.util.Objects.equals(setting.defaultValue, setting.savedValue())) continue;
                updates.put(setting, setting.defaultValue);
                reset++;
            }
            Map<Setting<?>, Object> before = new LinkedHashMap<>();
            boolean restart = false;
            for (var entry : updates.entrySet()) {
                Setting<?> setting = entry.getKey();
                if (!entry.getValue().equals(setting.savedValue())) {
                    before.put(setting, setting.savedValue());
                    restart |= setting.rebootApp;
                }
            }
            if (!before.isEmpty()) {
                // An account's copy coming back keeps an import's Undo, which goes with its own account (#1199).
                if (undoable) forgetUndo();
                for (var changed : before.entrySet()) AbstractPreferenceFragment.noteRunningValue(changed.getKey(), changed.getValue());
                try {
                    Setting.saveAll(updates);
                } catch (Setting.BatchFailed failure) {
                    if (!failure.restored && undoable) offerUndo(before, new SavedProfiles.Merged(), new SavedComments.Merged());
                    throw failure;
                }
            }
            // The accounts and comments go on their lists once the settings are saved, so a save that fails adds none.
            SavedProfiles.Merged merged = profiles.isEmpty() || context == null
                    ? new SavedProfiles.Merged() : SavedProfiles.merge(context, profiles);
            SavedComments.Merged kept = comments.isEmpty() || context == null
                    ? new SavedComments.Merged() : SavedComments.merge(context, comments);
            if (undoable && (!before.isEmpty() || !merged.isEmpty() || !kept.isEmpty())) offerUndo(before, merged, kept);
            return new Result(updates.size() - reset, skipped, held, restart, before, merged.added.size(),
                    kept.added.size(), reset);
        }
    }

    /**
     * [value] as [setting] would save it, declared as [declared], or null when this build can't take
     * it: another type than the setting's, an enum constant it doesn't have, text over
     * {@link #MAX_TEXT} characters ({@link #MAX_WORDS_TEXT} for blocked words, settings rows and muted
     * notification types) or text {@link #textAllowed} refuses.
     */
    @Nullable
    static Object accepted(Setting<?> setting, String declared, Object value) {
        Object fallback = setting.defaultValue;
        if (fallback instanceof Boolean) return "boolean".equals(declared) && value instanceof Boolean ? value : null;
        // A slider's whole number, inside the range its row offers.
        if (setting instanceof IntegerSetting) {
            IntegerSetting number = (IntegerSetting) setting;
            if (!"integer".equals(declared) || !(value instanceof Integer)) return null;
            int given = (Integer) value;
            return given < number.minimum() || given > number.maximum() ? null : value;
        }
        int longest = setting == Settings.REELS_BLOCKED_WORDS || setting == Settings.REELS_KEPT_LANGUAGES
                || setting == Settings.AUTO_TRANSLATE_SKIP_LANGUAGES || setting == Settings.STORY_PRIORITY_ACCOUNTS || setting == Settings.FRIENDS_TAB_PICKS
                || setting == Settings.POST_PRIORITY_ACCOUNTS
                || setting == Settings.CALL_BLOCK_ACCOUNTS || setting == Settings.PROFILE_HISTORY_ACCOUNTS
                || setting == Settings.STORY_VIEWS_HIDDEN_FROM
                || setting == Settings.HIDDEN_SETTINGS_ROWS
                || setting == Settings.MUTED_NOTIFICATION_CHANNELS || setting == Settings.HIDDEN_NOTIFICATION_KINDS
                ? MAX_WORDS_TEXT : MAX_TEXT;
        if (!(value instanceof String) || ((String) value).length() > longest) return null;
        if (fallback instanceof Enum) {
            if (!"enum".equals(declared)) return null;
            for (Object choice : ((Enum<?>) fallback).getDeclaringClass().getEnumConstants()) {
                if (((Enum<?>) choice).name().equals(value)) return choice;
            }
            return null;
        }
        if (fallback instanceof String) return "string".equals(declared) && textAllowed(setting, (String) value) ? value : null;
        return null;
    }

    /**
     * The setting an entry under a key an older build exported stands for now, whatever its value, or
     * null for any other key or with that setting left out of this build (#391, #771, #1091).
     */
    @Nullable
    static Setting<?> oldKeyTarget(String key, Map<String, Setting<?>> allowed) {
        Setting<?> now = Settings.OLD_GLASS_BLUR_KEY.equals(key) ? Settings.GLASS_TAB_BAR_BLUR_RADIUS
                : Settings.OLD_GLASS_OPACITY_KEY.equals(key) ? Settings.GLASS_TAB_BAR_OPACITY
                : Settings.KEEP_FEED_HEADER_PLACE_KEY.equals(key) ? Settings.FEED_HEADER_LINE_HIDDEN : null;
        return now != null && allowed.get(now.key) == now ? now : null;
    }

    /**
     * The slider and its value for an entry under the key a glass step had before its slider, from a file
     * an older build exported, or null for any other entry or a step this build never had (#391).
     */
    @Nullable
    static Map.Entry<Setting<?>, Object> oldGlassStep(String key, String declared, Object value,
                                                       Map<String, Setting<?>> allowed) {
        if (!"enum".equals(declared) || !(value instanceof String)) return null;
        IntegerSetting slider = null;
        Integer drawn = null;
        if (Settings.OLD_GLASS_BLUR_KEY.equals(key)) {
            slider = Settings.GLASS_TAB_BAR_BLUR_RADIUS;
            drawn = GlassBlur.dpOf((String) value);
        } else if (Settings.OLD_GLASS_OPACITY_KEY.equals(key)) {
            slider = Settings.GLASS_TAB_BAR_OPACITY;
            drawn = GlassOpacity.percentOf((String) value);
        }
        if (slider == null || drawn == null || allowed.get(slider.key) != slider) return null;
        return new AbstractMap.SimpleImmutableEntry<>(slider, drawn);
    }

    /**
     * The pick under Hide the line under names and its value for an entry under the key Keep the place had,
     * from a file an older build exported: every group, or every group but the place when it was on (#771).
     * Null for any other entry, or with the line's patch left out of this build.
     */
    @Nullable
    static Map.Entry<Setting<?>, Object> oldKeptPlace(String key, String declared, Object value,
                                                       Map<String, Setting<?>> allowed) {
        if (!Settings.KEEP_FEED_HEADER_PLACE_KEY.equals(key) || !"boolean".equals(declared) || !(value instanceof Boolean)
                || allowed.get(Settings.FEED_HEADER_LINE_HIDDEN.key) != Settings.FEED_HEADER_LINE_HIDDEN) return null;
        String picked = (Boolean) value ? Settings.withoutPlace() : HeaderLine.ALL;
        return new AbstractMap.SimpleImmutableEntry<>(Settings.FEED_HEADER_LINE_HIDDEN, picked);
    }

    /** Whether [text] is a list of blocked words its row could have saved: no control characters but line breaks. */
    static boolean blockedWordsAllowed(String text) {
        for (int at = 0; at < text.length(); at++) {
            char character = text.charAt(at);
            if (Character.isISOControl(character) && character != '\n' && character != '\r') return false;
        }
        return true;
    }

    /**
     * Whether [text] may be saved as [setting], by the same rule that setting's own reader or row
     * uses. A text setting with no check here isn't taken from a file at all.
     */
    static boolean textAllowed(Setting<?> setting, String text) {
        if (setting == Settings.SAVE_FOLDER) return SaveFolder.isImportable(text);
        // Blank keeps comment media with the other saves, so a file holds it blank or as a clean name.
        if (setting == Settings.COMMENT_SAVE_FOLDER) return text.isEmpty() || SaveFolder.isImportable(text);
        if (setting == Settings.FILENAME_TEMPLATE) return FileNameTemplate.isImportable(text);
        if (setting == Settings.SHARING_DOMAIN) return SharingDomain.normalize(text) != null;
        // The row saves the header text cleaned, so a file holds it that way or blank.
        if (setting == Settings.HEADER_TEXT) return text.equals(HeaderText.clean(text));
        // The settings page name saves the same way, a little shorter (#872).
        if (setting == Settings.SETTINGS_HEADER_NAME) return text.equals(SettingsHeader.cleanName(text));
        // The Place row keeps what was typed, spaces too, and takes blank as no place.
        if (setting == Settings.SPOOF_LOCATION_PLACE) return text.trim().isEmpty() || SpoofLocation.parse(text) != null;
        // The From and To rows save a day as yyyy-MM-dd, or blank for today (#898).
        if (setting == Settings.SEARCH_DATE_FROM || setting == Settings.SEARCH_DATE_TO) return SearchDates.isDay(text);
        // The row saves the server as host:port, so a file holds it that way or blank.
        if (setting == Settings.APP_PROXY_SERVER) return text.equals(AppProxy.normalize(text));
        // The row saves the custom color as #RRGGBB, so a file holds it that way or blank.
        if (setting == Settings.ACCENT_CUSTOM) return text.isEmpty() || text.equals(CustomAccent.normalize(text));
        // The Text, Link and Divider color rows save the same way (#1223).
        if (setting == Settings.ACCENT_TEXT_COLOR || setting == Settings.ACCENT_LINK_COLOR || setting == Settings.ACCENT_DIVIDER_COLOR) {
            return text.isEmpty() || text.equals(CustomAccent.normalize(text));
        }
        // The Custom ring color rows save the same way (#696).
        if (setting == Settings.STORY_RING_CUSTOM || setting == Settings.STORY_RING_CUSTOM_END) {
            return text.isEmpty() || text.equals(CustomAccent.normalize(text));
        }
        // And the glass tab bar's custom tint (#875).
        if (setting == Settings.GLASS_TAB_BAR_TINT_CUSTOM) return text.isEmpty() || text.equals(CustomAccent.normalize(text));
        if (setting == Settings.TAB_ORDER) return text.equals(TabOrder.join(TabOrder.parse(text)));
        // The tabs whose badge stays off, as the tab enum's names with commas between.
        if (setting == Settings.HIDDEN_TAB_BADGES) return text.equals(TabBadges.join(TabBadges.parse(text)));
        // The share sheet buttons to leave out, as Instagram's names for them with commas between.
        if (setting == Settings.HIDDEN_SHARE_SHEET_BUTTONS) {
            return text.equals(ShareSheetActions.join(ShareSheetActions.hidden(text)));
        }
        // The message box buttons left off, as the names of Instagram's enum with commas between, in the order the dialog lists them.
        if (setting == Settings.HIDDEN_MESSAGE_BOX_BUTTONS) return text.equals(MessageBox.join(MessageBox.parse(text)));
        // The speeds a tap on the speed icon steps through, in the menu's order, at least two of them (#990).
        if (setting == Settings.SPEED_STEP_LIST) {
            List<Float> speeds = ReelSpeedButton.parse(text);
            return speeds.size() >= 2 && text.equals(ReelSpeedButton.join(speeds));
        }
        // What the line under names hides, as the groups its list offers with commas between, in its order (#771).
        if (setting == Settings.FEED_HEADER_LINE_HIDDEN || setting == Settings.REEL_HEADER_LINE_HIDDEN) {
            return text.equals(HeaderLine.join(HeaderLine.parse(text)));
        }
        // The chat's top bar buttons in its three-dot menu, by the names the list keeps them by, in the menu's order (#966).
        if (setting == Settings.CHAT_HEADER_MENU) return text.equals(HeaderMenu.join(HeaderMenu.parse(text)));
        // The three-dot menu items left out, as the names the list keeps them by with commas between, in the order it lists them.
        if (setting == Settings.HIDDEN_MENU_ITEMS) return text.equals(MenuItems.join(MenuItems.parse(text)));
        // The comment menu items left out (#1114), by the names its list keeps them by, in the order it lists them.
        if (setting == Settings.HIDDEN_COMMENT_MENU_ITEMS) return text.equals(CommentMenuItems.join(CommentMenuItems.parse(text)));
        // The items left out when you hold a grid post (#603), by the names its list keeps them by, in its order.
        if (setting == Settings.HIDDEN_PEEK_ITEMS) return text.equals(PeekItems.join(PeekItems.parse(text)));
        // Menu order: the posts' and reels' items by those names, then the story menu's each marked story:, in the user's order (#1016).
        if (setting == Settings.MENU_ORDER) {
            return text.equals(MenuItems.joinOrder(MenuItems.postOrder(text), MenuItems.storyOrder(text)));
        }
        // The rows of Instagram's settings left off, as the names of Instagram's row ids with commas between, in name order.
        if (setting == Settings.HIDDEN_SETTINGS_ROWS) return text.equals(SettingsRows.join(SettingsRows.parse(text)));
        // The notification channels muted, as Instagram's channel ids with commas between, in id order.
        if (setting == Settings.MUTED_NOTIFICATION_CHANNELS) {
            return text.equals(NotificationGroups.joinChannels(NotificationGroups.mutedChannels(text)));
        }
        // The notification kinds hidden, as the server's names for them with commas between, in name order.
        if (setting == Settings.HIDDEN_NOTIFICATION_KINDS) return text.equals(NotificationKinds.join(NotificationKinds.parse(text)));
        // The profile tabs left off, as Instagram's keys with commas between, in the order the dialog lists them.
        if (setting == Settings.HIDDEN_PROFILE_TABS) return text.equals(ProfileTabs.join(ProfileTabs.parse(text)));
        // The same for your own profile, or the mark that it still follows other profiles.
        if (setting == Settings.HIDDEN_OWN_PROFILE_TABS) {
            return text.equals(ProfileTabs.SAME_AS_OTHERS) || text.equals(ProfileTabs.join(ProfileTabs.parse(text)));
        }
        // The words Hide reels by caption words looks for: any text without control characters but line breaks.
        if (setting == Settings.REELS_BLOCKED_WORDS || setting == Settings.REELS_KEPT_LANGUAGES
                || setting == Settings.AUTO_TRANSLATE_SKIP_LANGUAGES
                || setting == Settings.STORY_PRIORITY_ACCOUNTS || setting == Settings.FRIENDS_TAB_PICKS
                || setting == Settings.POST_PRIORITY_ACCOUNTS
                || setting == Settings.CALL_BLOCK_ACCOUNTS || setting == Settings.PROFILE_HISTORY_ACCOUNTS
                || setting == Settings.STORY_VIEWS_HIDDEN_FROM) {
            return blockedWordsAllowed(text);
        }
        // An enum constant name of Instagram's; a name this Instagram lacks keeps its heart.
        if (setting == Settings.LIKE_ANIMATION) return text.matches("[A-Za-z0-9_$]{0,64}");
        // The ghost switches Ghost mode turns, as their keys with commas between; blank means all of them.
        if (setting == Settings.GHOST_MODE_PICKS) return text.matches("[a-z0-9_,]{0,2048}");
        return false;
    }

    /**
     * With a HushGram PIN behind the locks, a file (or an Undo) can't switch Lock your messages,
     * Lock all of Instagram, Lock Saved or Ask for each chat, so a backup can't be a way round the
     * PIN. With the phone's lock behind them, it can't while they're locked either: settings left
     * open from before the lock came back ask for a new unlock first, and this holds at the write itself.
     */
    private static boolean heldByLock(Setting<?> setting) {
        return (setting == Settings.LOCK_MESSAGES || setting == Settings.LOCK_APP || setting == Settings.LOCK_SAVED
                || setting == Settings.LOCK_EACH_CHAT)
                && (app.hushgram.extension.instagram.direct.PinLock.protects()
                        || app.hushgram.extension.instagram.direct.MessagesLock.locked());
    }

    /** Expiry and process lifetime bound the snapshot; there is no disk copy of Undo. */
    public static boolean canUndo() {
        synchronized (UNDO) {
            if (undoValues != null && SystemClock.elapsedRealtime() >= undoUntil) forgetUndo();
            return undoValues != null;
        }
    }

    /** Consumed before a commit, including a failed Undo. The caller reports rollback explicitly. */
    public static synchronized Result undo() throws IOException {
        return undo(undoToken());
    }

    public static long undoToken() {
        synchronized (UNDO) {
            return canUndo() ? undoId : 0;
        }
    }

    public static long undoDeadline(long token) {
        synchronized (UNDO) {
            return token != 0 && token == undoToken() ? undoUntil : 0;
        }
    }

    /** A queued action belongs to the import it offered, never a later restore point. */
    public static synchronized Result undo(long token) throws IOException {
        return undo(token, () -> true);
    }

    /** A refused page keeps its still-valid Undo token and deadline. */
    public static synchronized Result undo(long token, java.util.function.BooleanSupplier mayCommit) throws IOException {
        if (undoDeadline(token) == 0) return null;
        synchronized (Setting.class) {
            requirePermission(mayCommit);
            Map<Setting<?>, Object> values;
            Map<Setting<?>, Object> expected;
            Map<Setting<?>, Long> revisions;
            SavedProfiles.Merged profiles;
            SavedComments.Merged comments;
            String away;
            synchronized (UNDO) {
                // The deadline can pass while the page's permission is checked.
                if (undoDeadline(token) == 0) return null;
                values = undoValues;
                expected = importedValues;
                revisions = importedRevisions;
                profiles = undoProfiles;
                comments = undoComments;
                away = undoAway ? undoAccount : null;
                forgetUndo();
            }
            Map<Setting<?>, Object> before = new LinkedHashMap<>();
            Map<Setting<?>, Object> copied = new LinkedHashMap<>();
            boolean restart = false;
            int skipped = 0;
            int held = 0;
            for (var entries = values.entrySet().iterator(); entries.hasNext();) {
                var entry = entries.next();
                Setting<?> setting = entry.getKey();
                if (heldByLock(setting)) {
                    entries.remove();
                    if (!entry.getValue().equals(setting.savedValue())) held++;
                } else if (away != null && !keptByReset(setting)) {
                    // It went with the account the file was imported onto, so it goes back in that account's copy.
                    entries.remove();
                    if (revisions.get(setting) == CHANGED) skipped++;
                    else copied.put(setting, entry.getValue());
                } else if (revisions.get(setting) != setting.savedRevision()
                        || !expected.get(setting).equals(setting.savedValue())) {
                    entries.remove();
                    skipped++;
                } else if (!entry.getValue().equals(setting.savedValue())) {
                    before.put(setting, setting.savedValue());
                    restart |= setting.rebootApp;
                }
            }
            // First, so a copy that can't be saved leaves the settings in use as they are.
            int inCopy = copied.isEmpty() ? 0 : undoInCopy(away, copied, expected);
            skipped += copied.size() - inCopy;
            for (var changed : before.entrySet()) AbstractPreferenceFragment.noteRunningValue(changed.getKey(), changed.getValue());
            Setting.saveAll(values);
            Context context = Utils.getContext();
            int gone = profiles.isEmpty() || context == null ? 0 : SavedProfiles.takeBack(context, profiles);
            int unsaved = comments.isEmpty() || context == null ? 0 : SavedComments.takeBack(context, comments);
            return new Result(values.size() + inCopy, skipped, held, restart, before, gone, unsaved, 0);
        }
    }

    /**
     * Puts [values] back in [account]'s copy (#1199), each only while the copy still holds what the
     * import saved, and answers how many went back. Nothing in use changes, so nothing waits on a restart.
     */
    private static int undoInCopy(String account, Map<Setting<?>, Object> values, Map<Setting<?>, Object> expected)
            throws IOException {
        String copy = AccountSettings.copyOf(account);
        if (copy == null) return 0;
        JSONObject root;
        JSONObject settings;
        try {
            root = SettingsJson.parseObject(copy, LIMITS);
            settings = root.getJSONObject("settings");
        } catch (IOException | JSONException unreadable) {
            // Its account drops a copy this build can't read when it comes back, so there's nothing to put back.
            return 0;
        }
        int restored = 0;
        try {
            for (var undone : values.entrySet()) {
                Setting<?> setting = undone.getKey();
                JSONObject saved = settings.optJSONObject(setting.key);
                // One the copy doesn't name goes back to its default when the account comes back.
                Object now = saved == null ? setting.defaultValue
                        : accepted(setting, saved.optString("type"), saved.opt("value"));
                if (!expected.get(setting).equals(now)) continue;
                settings.put(setting.key, entry(undone.getValue()));
                restored++;
            }
        } catch (JSONException failure) {
            throw invalid();
        }
        if (restored > 0 && !AccountSettings.keepCopy(account, root.toString())) {
            throw new IOException("Couldn't save the account's settings");
        }
        return restored;
    }

    /**
     * Settings per account (#1199) has kept the settings in use as [left]'s copy and is about to put
     * another account's back. An import's Undo goes with the account it went onto: what it puts back
     * that isn't the same on every account now sits in that copy, and one changed since the import
     * stays as it is.
     */
    static void accountLeft(String left) {
        synchronized (Setting.class) {
            synchronized (UNDO) {
                if (!canUndo() || undoAway) return;
                undoAccount = left;
                undoAway = true;
                for (Setting<?> setting : undoValues.keySet()) {
                    if (keptByReset(setting)) continue;
                    if (importedRevisions.get(setting) != setting.savedRevision()
                            || !importedValues.get(setting).equals(setting.savedValue())) importedRevisions.put(setting, CHANGED);
                }
            }
        }
    }

    /**
     * [came]'s copy is in use now (#1199). When the import's Undo went with that account, Undo works on
     * the settings in use again, counting changes from here, since putting the copy back saved them anew.
     */
    static void accountCame(String came) {
        synchronized (Setting.class) {
            synchronized (UNDO) {
                if (!canUndo() || !undoAway || !came.equals(undoAccount)) return;
                undoAway = false;
                for (Setting<?> setting : undoValues.keySet()) {
                    if (keptByReset(setting) || importedRevisions.get(setting) == CHANGED) continue;
                    importedRevisions.put(setting, importedValues.get(setting).equals(setting.savedValue())
                            ? setting.savedRevision() : CHANGED);
                }
            }
        }
    }

    private static void offerUndo(Map<Setting<?>, Object> values, SavedProfiles.Merged profiles,
                                  SavedComments.Merged comments) {
        Map<Setting<?>, Object> imported = new LinkedHashMap<>();
        Map<Setting<?>, Long> revisions = new LinkedHashMap<>();
        for (Setting<?> setting : values.keySet()) {
            imported.put(setting, setting.savedValue());
            revisions.put(setting, setting.savedRevision());
        }
        int timeout = (int) UNDO_WINDOW_MS;
        Context context = Utils.getContext();
        if (Build.VERSION.SDK_INT >= 29 && context != null) {
            AccessibilityManager accessibility = context.getSystemService(AccessibilityManager.class);
            if (accessibility != null) timeout = accessibility.getRecommendedTimeoutMillis(timeout,
                    AccessibilityManager.FLAG_CONTENT_TEXT | AccessibilityManager.FLAG_CONTENT_CONTROLS);
        }
        synchronized (UNDO) {
            undoValues = values;
            importedValues = imported;
            importedRevisions = revisions;
            undoProfiles = profiles;
            undoComments = comments;
            undoAccount = null;
            undoAway = false;
            undoId++;
            undoUntil = SystemClock.elapsedRealtime() + timeout;
        }
        Utils.runOnMainThreadDelayed(ConfigurationBackup::canUndo, timeout);
    }

    static void forgetUndo() {
        synchronized (UNDO) {
            undoValues = null;
            importedValues = null;
            importedRevisions = null;
            undoProfiles = null;
            undoComments = null;
            undoAccount = null;
            undoAway = false;
            undoUntil = 0;
        }
    }

    /** The root key of Instagram's own mc_overrides.json that holds its experiment overrides. */
    private static final String EXPERIMENTS = "_qe_overrides_";
    /** A root key of that file naming one config: its number, a colon and its name, which can be empty. */
    private static final String CONFIG_LABEL = "[1-9][0-9]{0,6}:[^:]*";
    /** Room for a whole flags file, which nests one level deeper than a settings file and holds far more. */
    private static final SettingsJson.Limits FLAGS_LIMITS = new SettingsJson.Limits(5, 65536, 10000, 16384, MAX_BYTES);

    /**
     * Whether [bytes] is a file of Instagram's flags rather than a settings file, so the settings import
     * can say so (#825): an override export from HushGram 0.0.13 or older, whose project is
     * HushGram-overrides, or Instagram's own mc_overrides.json, which holds a list under each config's
     * label and maybe the experiments' list. HushGram imports neither since its developer options left
     * in 0.0.14. Never throws.
     */
    static boolean isFlagsFile(@Nullable byte[] bytes) {
        if (bytes == null) return false;
        try {
            JSONObject root = SettingsJson.parseObject(bytes, FLAGS_LIMITS);
            if (root.has("project")) return "HushGram-overrides".equals(root.opt("project"));
            boolean config = false;
            for (java.util.Iterator<String> keys = root.keys(); keys.hasNext();) {
                String label = keys.next();
                if (!(root.get(label) instanceof JSONArray)) return false;
                if (label.matches(CONFIG_LABEL)) config = true;
                else if (!EXPERIMENTS.equals(label)) return false;
            }
            return config;
        } catch (Exception notFlags) {
            return false;
        }
    }

    /** One setting's entry in a file or an account's copy. */
    private static JSONObject entry(Object value) throws IOException, JSONException {
        return new JSONObject().put("type", type(value)).put("value", value instanceof Enum ? ((Enum<?>) value).name() : value);
    }

    private static String type(Object value) throws IOException {
        if (value instanceof Boolean) return "boolean";
        if (value instanceof Integer) return "integer";
        if (value instanceof Enum) return "enum";
        if (value instanceof String) return "string";
        throw invalid();
    }

    private static IOException invalid() {
        // Parser causes can carry input values. Keep untrusted content out of diagnostic logs.
        return new IOException("Invalid HushGram configuration file");
    }

    private static void requirePermission(java.util.function.BooleanSupplier mayCommit) throws Held {
        try {
            if (mayCommit != null && mayCommit.getAsBoolean()) return;
        } catch (RuntimeException unavailable) {
            // Unreadable authorization must never grant a queued write.
        }
        throw new Held();
    }
}
