/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Context;
import android.preference.SwitchPreference;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import app.hushgram.extension.instagram.direct.InboxSuggestions;
import app.hushgram.extension.instagram.direct.Instants;
import app.hushgram.extension.instagram.direct.MessagesLock;
import app.hushgram.extension.instagram.direct.InboxSearchBar;
import app.hushgram.extension.instagram.direct.NotesRow;
import app.hushgram.extension.instagram.profile.ProfileHighlights;
import app.hushgram.extension.instagram.feed.FullResolution;
import app.hushgram.extension.instagram.feed.HomeFeed;
import app.hushgram.extension.instagram.feed.SwipeToCreate;
import app.hushgram.extension.instagram.reels.ReelDeclutter;
import app.hushgram.extension.instagram.reels.ReelScrolling;
import app.hushgram.extension.instagram.stories.StoryRing;
import app.hushgram.extension.instagram.stories.StoryRingColor;
import app.hushgram.extension.instagram.stories.StoryRingSize;
import app.hushgram.extension.instagram.stories.StoryRingThickness;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.Setting;

/**
 * Manager's default selection picks nearly every patch, so each switch it picks up starts off, its
 * hooks answer as stock Instagram, and opening the settings never replaces a saved choice.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class NeutralDefaultsSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private BooleanSetting[] initiallyOff;

    /** Stands in for the inbox's section enum. */
    enum StockSection { SEARCH_BAR, TRAY }

    /** Stands in for where the reel viewer was opened from. */
    enum StockSource { REPOSTS_GRID, DIRECT }

    /** Stands in for the presence status enum. */
    enum StockPresence { OFFLINE, ACTIVE, IDLE }

    /** Stands in for the share type an upload is prepared for. */
    enum StockShareType { FEED, STORY }

    /** Stands in for someone else's posts tab, resumed with its grid. */
    public static final class StockPostsTab {
        private final android.os.Bundle arguments = new android.os.Bundle();

        StockPostsTab() {
            arguments.putString("ProfileMediaTabFragment.profile_tab_identifier", "profile_media_grid");
        }

        public android.os.Bundle getArguments() {
            return arguments;
        }

        public boolean isResumed() {
            return true;
        }
    }

    /** Stands in for a reel whose author's profile is opened, counting reads of its id. */
    public static final class StockReel {
        int reads;

        public String getId() {
            reads++;
            return "1_2";
        }
    }

    /** Stands in for Instagram's chat menu actions, with the debug row Preview borrows. */
    public enum StockMenu { THREAD_LEVEL_DEBUG }

    /** Stands in for the unit leading your messages' Accounts to follow section. */
    public static final class StockUnit {
        public String getName() { return "suggested_accounts_to_follow"; }
    }

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        initiallyOff = new BooleanSetting[]{Settings.ASK_BEFORE_CALL, Settings.ASK_BEFORE_VOICE, Settings.SWIPE_CHAT_MEDIA, Settings.HIDE_CALL_BUTTONS, Settings.HIDE_CHAT_BLEND, Settings.HIDE_CHAT_BACK_BUTTON, Settings.HIDE_REEL_COMMENT_BAR, Settings.HIDE_REEL_COMMENT_BAR_EVERYWHERE, Settings.HIDE_REEL_REPLY_BAR, Settings.HIDE_REELS_TOP_BAR, Settings.HIDE_REEL_SAVE_BUTTON, Settings.KEEP_REEL_CLEAR_MODE, Settings.QUIET_REEL_CLEAR_MODE, Settings.CLEAR_MODE_SEEK_BAR, Settings.PINCH_CLEAR_MODE, Settings.HIDE_CLEAR_MODE_EXIT_BUTTON, Settings.PHOTO_REEL_SEEK_BAR, Settings.HIDE_REEL_SEEK_BAR, Settings.SHOW_REELS_FRIENDS_TAB, Settings.PICK_FRIENDS_TAB, Settings.REELS_START_ON_FOLLOWING,Settings.HIDE_FEED_INTEREST, Settings.HIDE_REEL_INTEREST, Settings.HIDE_CAUGHT_UP_CARD, Settings.HIDE_CHANNEL_JOIN_BAR, Settings.COPY_COMMENTS, Settings.COPY_COMMENT_AUTHORS, Settings.SAVE_COMMENT_PHOTOS, Settings.REPLY_WITH_COMMENT_GIFS, Settings.SEND_SAVED_GIFS, Settings.FAVORITE_COMMENT_GIFS, Settings.COMMENT_GIF_FULL_SCREEN, Settings.SHOW_FULL_SCREEN_GIF_NAMES, Settings.ZOOM_COMMENT_PHOTOS,Settings.SAVE_PROFILE_PICTURES, Settings.VIEW_PROFILE_PICTURES, Settings.COPY_PROFILE_TEXT, Settings.PROFILE_EXTRAS_BUTTON, Settings.PROFILE_HISTORY, Settings.SAVED_PROFILES, Settings.HIDE_FEED_VIDEOS, Settings.HIDE_FEED_PHOTOS, Settings.HIDE_FEED_CAROUSELS, Settings.HIDE_FEED_LIKED, Settings.HIDE_FEED_PROFESSIONAL, Settings.HIDE_OLD_HOME_POSTS, Settings.DOWNLOAD_VOICE_MESSAGES, Settings.SAVE_DM_MEDIA, Settings.SAVE_VIDEOS_AS_MKV, Settings.HIDE_COMMENTS, Settings.HIDE_COMMENT_REPLY, Settings.HIDE_COMMENT_LIKES, Settings.COMMENT_KEEP_COUNTS, Settings.HIDE_COMMENT_AI_LABELS, Settings.HIDE_COMMENT_BOX, Settings.HIDE_COMMENT_SEARCH_PROMPT, Settings.HIDE_COMMENT_GIFT_BUTTON, Settings.HIDE_COMMENT_ABOUT_BUTTON, Settings.HIDE_COMMENT_FACEBOOK_ROW, Settings.HIDE_SHARE_BUTTON, Settings.CHANGE_LIKE_ANIMATION,
                Settings.ASK_BEFORE_LIKE, Settings.ASK_BEFORE_STICKER, Settings.ASK_BEFORE_REFRESH, Settings.ASK_BEFORE_FOLLOW, Settings.SKIP_FOLLOW_REVIEW, Settings.SENT_FOLLOW_REQUESTS, Settings.SKIP_COLLECTIONS_TRAY,
                Settings.HIDE_HIGHLIGHTS, Settings.HIDE_PROFILE_FOLLOW_COUNTS, Settings.HIDE_PROFILE_FOLLOW_BUTTONS, Settings.ACTIVITY_SELECT_ALL, Settings.HIDE_THREADS_BUTTON, Settings.HIDE_CREATE_BUTTON, Settings.HIDE_EMPTY_PROFILE_PROMPT, Settings.HIDE_SHARE_PROFILE_BUTTON, Settings.HIDE_SUBSCRIBE_PROFILE_BUTTON, Settings.HIDE_PROFILE_OVERFLOW_BUTTON, Settings.HIDE_PROFILE_NOTES,
                Settings.HIDE_PROFILE_THREADS_BADGE, Settings.HIDE_PROFILE_FACEBOOK_LINKS, Settings.HIDE_PROFILE_WHATSAPP_LINK, Settings.HIDE_PROFILE_SONG, Settings.HIDE_PROFILE_INTERESTS, Settings.HIDE_PROFILE_CHANNEL_BANNER, Settings.HIDE_OTHER_PROFILE_BANNERS, Settings.HIDE_PROFILE_LINKS,
                Settings.PROFILE_POSTS_LIST, Settings.PROFILE_GRID_JUMP, Settings.PROFILE_REEL_SORT, Settings.HIDE_NOTES_ROW, Settings.HIDE_NOTES_MAP, Settings.SKIP_MAP_INTRO, Settings.INBOX_TABS, Settings.HIDE_INBOX_SEARCH, Settings.HIDE_INBOX_SUGGESTIONS, Settings.HIDE_NEW_MESSAGE_BUTTON, Settings.HIDE_NEW_MESSAGE_SUGGESTIONS, Settings.HIDE_INSTANTS, Settings.HIDE_EMPTY_INSTANTS, Settings.CLOSE_INSTANTS_AT_END,
                Settings.STOP_SWIPE_TO_CREATE, Settings.STOP_SWIPE_TO_MESSAGES, Settings.SWIPE_LEFT_MESSAGES, Settings.STOP_REELS_SCROLLING, Settings.PLAY_ONE_REEL, Settings.REEL_CAP, Settings.REEL_SWIPE_TO_PROFILE, Settings.SWIPE_SAVED_REELS, Settings.SWIPE_LIKED_REELS, Settings.FIND_REEL_ORIGIN, Settings.FIND_REEL_ORIGIN_ON_TAP, Settings.FULL_RESOLUTION_PHOTOS, Settings.ASK_FOR_LARGER_PHOTOS, Settings.FULL_SIZE_COVERS,
                Settings.HIDE_HOME_FEED, Settings.STOP_TAB_SWIPING, Settings.TURN_OFF_HDR_BOOSTS, Settings.KEEP_HDR_ON_PHOTO_UPLOADS, Settings.KEEP_HDR_ON_VIDEO_UPLOADS, Settings.STOP_VIDEO_LOOPING, Settings.REPLAY_BUTTON, Settings.REEL_DONT_SUGGEST, Settings.KEEP_PLAYING_IN_BACKGROUND, Settings.REELS_PICTURE_IN_PICTURE, Settings.REELS_PIP_PLAY_BUTTON, Settings.REELS_PIP_SKIP_BUTTONS, Settings.REELS_PIP_STILLS, Settings.REELS_PIP_KEEP_PLAYING, Settings.STORIES_PICTURE_IN_PICTURE, Settings.KEEP_WINDOW_PLAYING_SCREEN_OFF, Settings.DONT_SAVE_RECENT_SEARCHES, Settings.DATA_SAVER, Settings.CLEAR_MEDIA_CACHE, Settings.GROUP_NOTIFICATIONS, Settings.CHAT_BUBBLES, Settings.CALL_RECORDER, Settings.VOICE_CHANGER,
                Settings.LOCK_MESSAGES, Settings.LOCK_APP, Settings.LOCK_SAVED, Settings.LOCK_EACH_CHAT,
                Settings.HIDE_SCREENSHOTS,
                Settings.HIDE_BLEND_VISITS,
                Settings.BLOCK_GHOST_ACTIONS,
                Settings.HIDE_KINDNESS_REMINDER, Settings.KEYBOARD_MEDIA,
                Settings.HIDE_ACTIVITY_BUBBLES,
                Settings.ALLOW_SCREENSHOTS,
                Settings.KEEP_IN_CHAT, Settings.MARK_VIEW_ONCE,
                Settings.VIEW_LIVE_ANONYMOUSLY, Settings.NOTO_EMOJI, Settings.ACCENT_COLOR, Settings.ACCENT_BADGES, Settings.ACCENT_ICONS, Settings.ACCENT_TEXT, Settings.ACCENT_SUBTEXT, Settings.ACCENT_REELS, Settings.ACCENT_REEL_TEXT, Settings.ACCENT_PILLS, Settings.ACCENT_RINGS, Settings.ACCENT_RINGS_SOLID, Settings.ACCENT_BACKGROUNDS, Settings.CLASSIC_COLORS, Settings.LAUNCH_SCREEN, Settings.LAUNCH_SCREEN_ACCENT,
                Settings.DONT_SEND_REEL_WATCH_HISTORY, Settings.DONT_SEND_FEED_VIEW_HISTORY, Settings.BLOCK_STORY_AUTO_ADVANCE, Settings.START_STORIES_WITH_SOUND, Settings.STOP_STORY_SWIPE_REPLY, Settings.STOP_STORY_SIDE_TAPS, Settings.STORY_MIDDLE_TAP_PAUSE, Settings.STORY_DOUBLE_TAP_SKIP, Settings.STORY_MOVE_BUTTONS, Settings.HIDE_STORY_REPLY_BOX, Settings.HIDE_STORY_LIKE_BUTTON, Settings.HIDE_STORY_COMMENT_BUTTON, Settings.HIDE_STORY_SHARE_BUTTON, Settings.HIDE_STORY_COMMENTS, Settings.SLIM_STORY_REPLY_BAR, Settings.UPLOAD_STORIES_AT_FULL_QUALITY, Settings.STORY_FONTS, Settings.STORY_EMOJI, Settings.STORY_FONT_STICKERS, Settings.IOS_SHARED_POST_LOOK, Settings.IOS_SHARED_POST_FONT, Settings.HIDE_SHARED_POST_AVATAR, Settings.START_FEED_VIDEOS_WITH_SOUND, Settings.TAP_FEED_VIDEO_TO_PAUSE, Settings.LONG_PRESS_TO_ZOOM, Settings.LONG_PRESS_FULL_SCREEN, Settings.ROUNDED_POST_CORNERS, Settings.CAROUSEL_ARROWS, Settings.CAROUSEL_DOTS_PILL, Settings.AMBIENT_LIGHT, Settings.AMBIENT_LIGHT_STORIES, Settings.FULL_SCREEN_REELS, Settings.FILL_REEL_SCREEN, Settings.FIT_REEL_SCREEN, Settings.FULL_SCREEN_HOME, Settings.FULL_SCREEN_MESSAGES, Settings.FULL_SCREEN_STORIES, Settings.FULL_SCREEN_EXPLORE, Settings.FULL_SCREEN_PROFILE, Settings.FILL_STORY_SCREEN, Settings.STORY_CONTROLS_OFF_STORY, Settings.STORY_PROGRESS_ABOVE_NAME, Settings.SHOW_STORY_TIME,
                Settings.SHOW_STORY_MENTIONS, Settings.HIDE_STORY_FOLLOW, Settings.HIDE_STORY_CAMERA_CREDIT, Settings.HIDE_STORY_APP_CREDIT, Settings.HIDE_STORY_TRANSLATION, Settings.SHOW_POST_TIME, Settings.SHOW_HIDDEN_LIKE_COUNTS, Settings.BACK_LEAVES_HOME, Settings.KEEP_HOME_PLACE, Settings.LOOP_STORIES, Settings.SMOOTH_STORY_OPEN, Settings.KEEP_STORIES_PLAYING_ON_ZOOM, Settings.SAVED_STORY_RINGS, Settings.VIEW_STORIES_ANONYMOUSLY,
                Settings.SPOOF_LOCATION, Settings.APP_PROXY, Settings.SKIP_SETUP_POPUPS, Settings.SKIP_AD_DATA_REMINDER, Settings.KEEP_PHOTO_LOCATIONS, Settings.BLOCKED_SEARCH, Settings.HIDE_SWITCHER_ACCOUNTS, Settings.SYSTEM_PHOTO_PICKER, Settings.READ_WITHOUT_SEEN_RECEIPT, Settings.HIDE_TYPING, Settings.HIDE_ACTIVE_STATUS, Settings.SHOW_LAST_ACTIVE, Settings.SHORT_ACTIVE_NOW, Settings.PREVIEW_CHATS, Settings.COPY_CHAT_BUTTON_LINKS,
                Settings.HIDE_FEED_REELS, Settings.START_ON_FOLLOWING, Settings.HIDE_EXPLORE_GRID, Settings.HIDE_EXPLORE_TALL_REELS, Settings.HIDE_EXPLORE_WIDE_VIDEOS, Settings.FILTER_SEARCH_BY_DATE, Settings.SEARCH_ACCOUNTS_FIRST, Settings.SEARCH_DATE_BUTTON, Settings.SEARCH_MAP_BUTTON, Settings.SEARCH_BOX_ROOM,
                Settings.HIDE_SHARE_SHEET_GROUP, Settings.HIDE_SHARE_SHEET_SEARCH, Settings.MORE_QUICK_SEND_PEOPLE, Settings.HIDE_REPOST_BUTTON, Settings.REMOVE_BOTTOM_SPACE, Settings.PHONE_LAYOUT,
                Settings.HIDE_PROFILE_SUGGESTIONS, Settings.HIDE_REELS_SUGGESTIONS, Settings.HIDE_REELS_STORIES, Settings.HIDE_REELS_THREADS, Settings.HIDE_PAID_PARTNERSHIP_REELS, Settings.HIDE_AI_LABELED_REELS, Settings.HIDE_AI_LABELED_POSTS, Settings.HIDE_CAPTION_WORD_REELS, Settings.HIDE_LOW_VIEW_REELS, Settings.HIDE_SEEN_REELS, Settings.STORY_PRIORITY, Settings.SHOW_REEL_POST_TIME, Settings.REEL_POST_TIME_SECONDS, Settings.REEL_POST_TIME_AGO, Settings.HIDE_REEL_FOLLOW_BUTTON, Settings.HIDE_REEL_AUTHOR_PHOTO,
                Settings.HIDE_REEL_CHIPS, Settings.HIDE_REEL_SEARCH_PILL, Settings.HIDE_REEL_PRODUCT_PILLS, Settings.HIDE_REEL_POLL_PILLS, Settings.HIDE_REEL_SOCIAL_FOOTER, Settings.TURN_OFF_DOUBLE_TAP_LIKE,
                Settings.HIDE_REELS_TAB, Settings.SHOW_REELS_TAB, Settings.SHOW_MESSAGES_TAB, Settings.HIDE_MESSAGES_TAB, Settings.HIDE_MESSAGES_BADGE, Settings.FULL_SIZE_REELS_ICON, Settings.SHOW_ACTIVITY_TAB, Settings.HIDE_HOME_TAB, Settings.HIDE_SEARCH_TAB, Settings.HIDE_CREATE_TAB, Settings.HIDE_PROFILE_TAB, Settings.HIDE_HOME_CREATE_BUTTON, Settings.HIDE_HOME_NOTIFICATIONS_BUTTON, Settings.SEARCH_BUTTON_ON_HOME, Settings.MESSAGES_BUTTON_ON_HOME, Settings.SETTINGS_BUTTON_ON_HOME, Settings.MENU_BUTTON_ON_HOME, Settings.HISTORY_BUTTON_ON_HOME, Settings.DOWNLOAD_BUTTON_ON_STORIES, Settings.TEXT_BUTTON_ON_STORIES, Settings.STORY_COPY_TEXT_IN_MENU, Settings.STORY_LINKS_IN_MENU, Settings.HIDE_HOME_MESSAGES_BUTTON, Settings.GHOST_BUTTON_ON_HOME, Settings.CENTER_HOME_LOGO, Settings.CENTER_PROFILE_NAME, Settings.CENTER_SCREEN_TITLES, Settings.TITLES_AT_START, Settings.REEL_SEEK_BAR, Settings.BLUR_REEL_BARS, Settings.KEEP_REEL_AUTO_SCROLL, Settings.REEL_AUTO_ADVANCE,
                Settings.DOWNLOAD_VIDEOS, Settings.DOWNLOAD_SKIP_SAVED, Settings.DOWNLOAD_BUTTON_TICK, Settings.VIEWING_HISTORY, Settings.HOLD_TO_DOWNLOAD, Settings.TAP_TO_PLAY, Settings.REEL_ABOVE_COMMENTS, Settings.SOUND_BUTTON_ON_REEL, Settings.COMMENTS_UNDER_REEL, Settings.REEL_ABOVE_SHEETS, Settings.REEL_SCREEN_SLEEP, Settings.KEEP_REELS_MUTED,
                Settings.HIDE_CAPTIONS, Settings.HIDE_REEL_CAPTIONS, Settings.REEL_CAPTION_IN_COMMENTS, Settings.EXPAND_CAPTIONS, Settings.EXPAND_REEL_CAPTIONS, Settings.HIDE_FEED_HASHTAGS, Settings.HIDE_REEL_HASHTAGS, Settings.FEED_CAPTION_IN_PLACE, Settings.REEL_CAPTION_IN_PLACE, Settings.KEEP_HOME_TOP_BAR, Settings.SEE_THROUGH_HOME_TOP_BAR, Settings.KEEP_REELS_TOP_BAR, Settings.GLASS_TAB_BAR, Settings.SAVED_ON_PROFILE, Settings.SAVED_FAST_SCROLL, Settings.FAST_SCROLL_HOME, Settings.FAST_SCROLL_CHATS, Settings.HIDE_SAVED_NEW_COLLECTION, Settings.HIDE_SAVED_REELS_TAB, Settings.HIDE_EXPLORE_SAVED, Settings.HIDE_COMMENT_EMOJI_ROW, Settings.COMMENT_KEYBOARD_DOWN, Settings.COMMENT_LINE_BREAKS, Settings.HIDE_COMMENT_GIFS,Settings.HIDE_FEED_FOLLOW, Settings.HIDE_FEED_SUBSCRIBE, Settings.HIDE_FEED_AUDIO_ICON, Settings.HIDE_FEED_TAG_ICON, Settings.FEED_AUTO_SCROLL, Settings.HIDE_BLOCKED_POSTS, Settings.STOP_HEARTBEAT, Settings.STOP_UPLOAD_ALARM,
                Settings.STOP_BACKGROUND_FETCH, Settings.STOP_GALLERY_SCAN, Settings.STOP_LEAVE_PREFETCH, Settings.ANSWER_ACCOUNT_CHECKS, Settings.STOP_BACKGROUND_HELPERS, Settings.HIDE_EDITS_LABEL, Settings.HIDE_FEED_HEADER_LINE, Settings.HIDE_REEL_HEADER_LINE, Settings.HIDE_AI_HEADER_LABELS, Settings.HOME_REELS_BELOW_NAME, Settings.SAVE_IN_POST_MENU, Settings.HIDE_FEED_SAVE_BUTTON, Settings.HIDE_FEED_LIKE_BUTTON, Settings.HIDE_FEED_COUNTS, Settings.HIDE_LIKED_BY,
                Settings.HIDE_REEL_LIKE_BUTTON, Settings.HIDE_REEL_COMMENT_BUTTON, Settings.HIDE_REEL_PAUSE_ICON, Settings.HIDE_LIVE_REELS, Settings.WATCH_AGAIN_IN_FEED, Settings.HIDE_WATCH_MORE_REELS, Settings.REEL_PROFILE_TAB_BAR, Settings.REEL_LINK_TAB_BAR, Settings.REEL_SEARCH_TAB_BAR,
                Settings.HIDE_REEL_LIKE_COUNT, Settings.HIDE_REEL_COMMENT_COUNT, Settings.HIDE_REEL_REPOST_COUNT, Settings.HIDE_REEL_SHARE_COUNT, Settings.HIDE_REEL_SAVE_COUNT,
                Settings.SPEED_ON_BUTTON, Settings.SPEED_BUTTON_STEPS, Settings.PLAY_PAUSE_BUTTON_ON_REELS,
                Settings.SLIDE_HOLD_SPEED};
        restoreDefaults();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.ASK_BEFORE_CALL, PatchFamily.KINDNESS_REMINDER, PatchFamily.KEYBOARD_MEDIA, PatchFamily.REEL_DECLUTTER, PatchFamily.COMMENT_COPY, PatchFamily.COMMENT_PHOTO, PatchFamily.COMMENT_GIF_FULL_SCREEN, PatchFamily.COMMENT_PHOTO_ZOOM, PatchFamily.PROFILE_PICTURE, PatchFamily.VOICE_MESSAGE, PatchFamily.DM_MEDIA, PatchFamily.HIDE_COMMENTS, PatchFamily.HIDE_SHARE_BUTTON, PatchFamily.LIKE_ANIMATION,
                PatchFamily.ASK_BEFORE_LIKE, PatchFamily.ASK_BEFORE_REFRESH, PatchFamily.ASK_BEFORE_FOLLOW, PatchFamily.SENT_FOLLOW_REQUESTS, PatchFamily.SAVE_TRAY,
                PatchFamily.PROFILE_HIGHLIGHTS, PatchFamily.PROFILE_FOLLOW_COUNTS, PatchFamily.ACTIVITY_SELECT_ALL, PatchFamily.THREADS_BUTTON, PatchFamily.PROFILE_NOTES, PatchFamily.PROFILE_BANNERS, PatchFamily.PROFILE_POSTS_LIST, PatchFamily.PROFILE_GRID_JUMP, PatchFamily.PROFILE_REEL_SORT, PatchFamily.NOTES_ROW, PatchFamily.INBOX_TABS, PatchFamily.INBOX_SEARCH, PatchFamily.INBOX_SUGGESTIONS, PatchFamily.NEW_MESSAGE, PatchFamily.INSTANTS, PatchFamily.SWIPE_TO_CREATE,
                PatchFamily.REEL_SCROLLING, PatchFamily.SWIPE_TO_PROFILE, PatchFamily.SAVED_REELS_SWIPE, PatchFamily.LIKED_REELS_SWIPE, PatchFamily.REEL_ORIGIN, PatchFamily.STORY_RING, PatchFamily.FULL_RESOLUTION, PatchFamily.HOME_FEED, PatchFamily.FEED_SUGGESTIONS,
                PatchFamily.TAB_SWIPE, PatchFamily.TAB_BAR_LAYOUT, PatchFamily.HDR_BOOST, PatchFamily.HDR_PHOTOS, PatchFamily.HDR_VIDEOS, PatchFamily.STOP_LOOPING, PatchFamily.BACKGROUND_PLAY, PatchFamily.RECENT_SEARCHES, PatchFamily.DATA_SAVER, PatchFamily.MEDIA_CACHE, PatchFamily.NOTIFICATION_GROUPS, PatchFamily.CHAT_BUBBLES, PatchFamily.CALL_RECORDER, PatchFamily.VOICE_CHANGER, PatchFamily.MESSAGES_LOCK, PatchFamily.SCREENSHOT_REPORTS, PatchFamily.BLEND_VISITS, PatchFamily.GHOST_ACTIONS, PatchFamily.SCREENSHOT_BLOCK, PatchFamily.KEEP_IN_CHAT, PatchFamily.VIEW_ONCE_MARK, PatchFamily.LIVE_SEEN,
                PatchFamily.EMOJI_STYLE, PatchFamily.ACCENT_COLOR, PatchFamily.LAUNCH_SCREEN, PatchFamily.FONT, PatchFamily.APP_ICON,
                PatchFamily.REEL_WATCH_HISTORY, PatchFamily.FEED_VIEW_HISTORY, PatchFamily.STORY_AUTO_ADVANCE, PatchFamily.STORY_SOUND, PatchFamily.STORY_SWIPE_REPLY, PatchFamily.STORY_SEEK_BAR, PatchFamily.STORY_REPLY_BOX, PatchFamily.STORY_UPLOAD_QUALITY, PatchFamily.STORY_FONTS, PatchFamily.SHARED_POST_LOOK, PatchFamily.FEED_SOUND, PatchFamily.FEED_TAP_PAUSE, PatchFamily.LONG_PRESS_ZOOM, PatchFamily.ROUNDED_POST_CORNERS, PatchFamily.CAROUSEL_ARROWS, PatchFamily.AMBIENT_LIGHT, PatchFamily.FULL_SCREEN_BARS, PatchFamily.STORY_BUTTONS_ROOM, PatchFamily.STORY_TIME, PatchFamily.STORY_MENTIONS, PatchFamily.STORY_FOLLOW, PatchFamily.STORY_DOWNLOAD,
                PatchFamily.POST_TIME, PatchFamily.HIDDEN_LIKE_COUNTS, PatchFamily.BACK_LEAVES_HOME, PatchFamily.HOME_PLACE, PatchFamily.STORY_LOOP, PatchFamily.SMOOTH_STORY_OPEN, PatchFamily.STORY_ZOOM_PLAY, PatchFamily.SAVED_STORY_RINGS, PatchFamily.STORY_SEEN, PatchFamily.SPOOF_LOCATION, PatchFamily.APP_PROXY, PatchFamily.SETUP_POPUPS, PatchFamily.AD_DATA_REMINDER, PatchFamily.PHOTO_LOCATIONS, PatchFamily.BLOCKED_SEARCH, PatchFamily.SWITCHER_ACCOUNTS, PatchFamily.SYSTEM_PHOTO_PICKER,
                PatchFamily.THREAD_SEEN, PatchFamily.TYPING, PatchFamily.ACTIVE_STATUS, PatchFamily.LAST_ACTIVE, PatchFamily.SHORT_ACTIVE_NOW, PatchFamily.PREVIEW_CHATS, PatchFamily.CHAT_BUTTON_LINKS, PatchFamily.CHAT_MEDIA_WALK,PatchFamily.FEED_REELS, PatchFamily.FOLLOWING_FEED,
                PatchFamily.EXPLORE_GRID, PatchFamily.SEARCH_MAP, PatchFamily.SHARE_SHEET, PatchFamily.REPOST_BUTTON, PatchFamily.BOTTOM_SPACE, PatchFamily.PHONE_LAYOUT,
                PatchFamily.PROFILE_SUGGESTIONS, PatchFamily.REELS_SUGGESTIONS, PatchFamily.PAID_PARTNERSHIP_REELS, PatchFamily.AI_LABELED_REELS, PatchFamily.CAPTION_WORD_REELS, PatchFamily.LOW_VIEW_REELS, PatchFamily.SEEN_REELS, PatchFamily.STORY_PRIORITY, PatchFamily.REEL_POST_TIME, PatchFamily.DOUBLE_TAP_LIKE,
                PatchFamily.REELS_TAB, PatchFamily.REEL_SEEK_BAR, PatchFamily.REEL_BLUR_BARS, PatchFamily.REEL_TAP_AND_VOLUME, PatchFamily.REEL_AUTO_SCROLL,
                PatchFamily.VIDEO_DOWNLOAD, PatchFamily.TAP_TO_PLAY, PatchFamily.REEL_ABOVE_COMMENTS, PatchFamily.REEL_SCREEN_SLEEP,
                PatchFamily.HIDE_CAPTIONS, PatchFamily.EXPAND_CAPTIONS, PatchFamily.HOME_TOP_BAR, PatchFamily.KEEP_REELS_TOP_BAR, PatchFamily.GLASS_TAB_BAR, PatchFamily.SAVED_ON_PROFILE, PatchFamily.COMMENT_EMOJI_ROW, PatchFamily.COMMENT_KEYBOARD, PatchFamily.COMMENT_LINE_BREAKS, PatchFamily.COMMENT_GIFS,PatchFamily.FEED_FOLLOW, PatchFamily.ACTIVITY_BUBBLES, PatchFamily.FEED_AUDIO_ICON, PatchFamily.FEED_AUTO_SCROLL, PatchFamily.BLOCKED_POSTS, PatchFamily.STOP_HEARTBEAT,
                PatchFamily.EDITS_LABEL, PatchFamily.FEED_HEADER_LINE, PatchFamily.HOME_REELS_BELOW_NAME, PatchFamily.FEED_SAVE, PatchFamily.LIVE_REELS, PatchFamily.WATCH_AGAIN, PatchFamily.REEL_PROFILE_TAB_BAR, PatchFamily.REEL_LINK_TAB_BAR,
                PatchFamily.REEL_DOWNLOAD, PatchFamily.KEEP_REEL_SPEED);
    }

    @After public void restore() throws Exception {
        restoreDefaults();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        PatchFamily.inBuildForTests = null;
        Utils.awaitBackgroundTasksForTests();
    }

    private void restoreDefaults() {
        for (BooleanSetting setting : initiallyOff) setting.resetToDefault();
        Settings.STORY_RING.resetToDefault();
        Settings.STORY_RING_SCALE.resetToDefault();
        Settings.STORY_RING_COLOR.resetToDefault();
        Settings.STORY_RING_CUSTOM.resetToDefault();
        Settings.STORY_RING_CUSTOM_END.resetToDefault();
        Settings.STORY_RING_THICKNESS.resetToDefault();
        Settings.FONT.resetToDefault();
        Settings.APP_ICON.resetToDefault();
        Settings.TAB_BAR_LAYOUT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    @Test public void expandedCatalogKeepsItsDeclaredInitialRuntimeValues() {
        for (BooleanSetting setting : initiallyOff) {
            assertEquals(setting.key, Boolean.FALSE, setting.defaultValue);
            assertFalse(setting.key, setting.get());
        }
        assertEquals(Boolean.TRUE, Settings.STORY_RING.defaultValue);
        assertEquals(StoryRingSize.INSTAGRAM, Settings.STORY_RING_SCALE.defaultValue);
        assertEquals(StoryRingColor.INSTAGRAM, Settings.STORY_RING_COLOR.defaultValue);
        assertEquals(StoryRingThickness.INSTAGRAM, Settings.STORY_RING_THICKNESS.defaultValue);
        assertEquals("Custom starts with no color typed", "", Settings.STORY_RING_CUSTOM.defaultValue);
        assertEquals("", Settings.STORY_RING_CUSTOM_END.defaultValue);
        assertEquals("the chat menu starts empty, every button on the bar", "", Settings.CHAT_HEADER_MENU.defaultValue);
        assertEquals("no tab's long press opens Saved to start", NavigationTarget.OFF, Settings.SAVED_TAB_TARGET.defaultValue);
        assertEquals("no tab's long press opens a chat to start", NavigationTarget.OFF,
                Settings.SHORTCUT_CHAT_TAB_TARGET.defaultValue);
        assertEquals("a tap on the speed icon steps through 1x, 1.5x and 2x to start", "1,1.5,2",
                Settings.SPEED_STEP_LIST.defaultValue);
        // #771: the line under names loses every group once its switch is on, and reel captions start whole.
        assertEquals("SONG,PLACE,SUGGESTED,OTHER", Settings.FEED_HEADER_LINE_HIDDEN.defaultValue);
        assertEquals("SONG,PLACE,SUGGESTED,OTHER", Settings.REEL_HEADER_LINE_HIDDEN.defaultValue);
        assertEquals(app.hushgram.extension.instagram.feed.CaptionLines.WHOLE, Settings.REEL_CAPTION_LINES.defaultValue);
        assertStockHooks();
    }

    /** View DM photos and videos anonymously stays out of the default selection, with its switch off. */
    @Test public void theOptInSwitchesKeepTheirDefaults() {
        assertEquals(Boolean.FALSE, Settings.VIEW_DM_MEDIA_ANONYMOUSLY.defaultValue);
        // Auto scroll's remembered choice starts off as well, so it adds nothing while the switch is off.
        assertEquals(Boolean.FALSE, Settings.REEL_AUTO_SCROLL_ON.defaultValue);
    }

    /**
     * Mark a story seen when you like or reply starts on (#876), yet changes nothing out of the box: it
     * acts only under View stories anonymously, which starts off.
     */
    @Test public void theLikeOrReplyMarkStartsOnUnderAnonymousViewingWhichStartsOff() {
        assertEquals(Boolean.TRUE, Settings.MARK_STORY_SEEN_ON_LIKE_OR_REPLY.defaultValue);
        assertEquals(Boolean.FALSE, Settings.VIEW_STORIES_ANONYMOUSLY.defaultValue);
        assertFalse(Settings.VIEW_STORIES_ANONYMOUSLY.get());
        assertFalse(Settings.MARK_STORY_SEEN_ON_LIKE_OR_REPLY.isAvailable());
    }

    @Test public void ringKeepsExactNativeBitsUntilASizeIsChosen() {
        for (int bits : new int[]{0, 0x80000000, 0x43870000, 0xbf800000, 0x7f800000, 0x7fc01234}) {
            assertEquals("initial Instagram choice", bits,
                    Float.floatToRawIntBits(StoryRing.size(Float.intBitsToFloat(bits))));
        }
        Settings.STORY_RING_SCALE.save(StoryRingSize.LARGEST);
        Settings.STORY_RING_COLOR.save(StoryRingColor.BLUE);
        assertEquals(351f, StoryRing.size(270f), 0.001f);
        Settings.STORY_RING.save(false);
        assertStockHooks();
        Settings.STORY_RING.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertStockHooks();
        assertEquals(StoryRingSize.LARGEST, Settings.STORY_RING_SCALE.savedValue());
        assertEquals(StoryRingColor.BLUE, Settings.STORY_RING_COLOR.savedValue());
        PauseForTests.resume();
        SettingsContextRule.withoutContext(this::assertStockHooks);
        SettingsContextRule.beforeThePauseIsDecided(this::assertStockHooks);
    }

    @Test public void openingTheExpandedSettingsNeverReplacesEitherSavedChoice() throws Exception {
        for (boolean chosen : new boolean[]{false, true}) {
            for (BooleanSetting setting : initiallyOff) setting.save(chosen);
            Settings.STORY_RING.save(chosen);
            Settings.STORY_RING_SCALE.save(chosen ? StoryRingSize.SMALLER : StoryRingSize.LARGER);
            Settings.STORY_RING_COLOR.save(chosen ? StoryRingColor.BLUE : StoryRingColor.GOLD);
            Settings.TAB_BAR_LAYOUT.save(chosen ? app.hushgram.extension.instagram.reels.TabBarLayoutChoice.CLASSIC
                    : app.hushgram.extension.instagram.reels.TabBarLayoutChoice.SWIPE);
            Map<String, Object> before = savedChoices();
            for (int opening = 0; opening < 2; opening++) {
                try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
                    var page = new HushgramPreferenceFragment();
                    controller.get().getFragmentManager().beginTransaction()
                            .add(android.R.id.content, page).commitNow();
                    Utils.awaitBackgroundTasksForTests();
                    for (BooleanSetting setting : initiallyOff) {
                        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(setting.key);
                        assertNotNull(setting.key, row);
                        assertEquals(setting.key, chosen, row.isChecked());
                    }
                    SwitchPreference ring = (SwitchPreference) page.getPreferenceScreen().findPreference(Settings.STORY_RING.key);
                    assertEquals(chosen, ring.isChecked());
                }
                assertEquals("binding and closing must not reset saved preferences", before, savedChoices());
            }
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertStockHooks(chosen);
            assertEquals("Pause must not rewrite saved choices", before, savedChoices());
            PauseForTests.resume();
        }
    }

    private Map<String, Object> savedChoices() {
        Map<String, ?> all = RuntimeEnvironment.getApplication()
                .getSharedPreferences(Setting.preferences.name, Context.MODE_PRIVATE).getAll();
        Map<String, Object> selected = new HashMap<>();
        for (BooleanSetting setting : initiallyOff) selected.put(setting.key, all.get(setting.key));
        selected.put(Settings.STORY_RING.key, all.get(Settings.STORY_RING.key));
        selected.put(Settings.STORY_RING_SCALE.key, all.get(Settings.STORY_RING_SCALE.key));
        selected.put(Settings.STORY_RING_COLOR.key, all.get(Settings.STORY_RING_COLOR.key));
        selected.put(Settings.TAB_BAR_LAYOUT.key, all.get(Settings.TAB_BAR_LAYOUT.key));
        return selected;
    }

    private void assertStockHooks() {
        assertStockHooks(false);
    }

    /**
     * Every hook answers as stock Instagram would. A lock that's on is the one exception: it keeps
     * locking while paused, so Pause can't be used to get around it.
     */
    private void assertStockHooks(boolean lockOn) {
        Object pager = new Object();
        assertEquals(1, ReelScrolling.pager(pager, null, null));
        for (int nativeValue : new int[]{0, 1, -7}) assertEquals(nativeValue, ReelScrolling.userInput(pager, nativeValue));
        assertEquals(1, ReelScrolling.pull(null));
        assertEquals(1, ProfileHighlights.keepTray());
        Object[] sections = {StockSection.SEARCH_BAR, StockSection.TRAY};
        assertSame(sections, NotesRow.sections(sections));
        assertSame(sections, InboxSearchBar.sections(sections));
        java.util.List<Object> units = java.util.Arrays.asList(new StockUnit(), new StockUnit());
        assertSame(units, InboxSuggestions.units(units));
        assertSame(units, app.hushgram.extension.instagram.reels.PaidPartnershipReels.page(units, "clips_viewer_clips_tab"));
        java.util.List<Object> titleParts = new java.util.ArrayList<>(units);
        app.hushgram.extension.instagram.reels.ReelPostTime.line(new Object(), titleParts);
        assertEquals("a reel's title gets no line", units, titleParts);
        assertFalse("a tap on a feed video stays Instagram's",
                app.hushgram.extension.instagram.feed.FeedTapPause.tapped(new Object(), new Object(), new Object(), new Object()));
        Object pagerReel = new Object();
        assertSame("clear mode gets the reel the pager is on", pagerReel,
                app.hushgram.extension.instagram.reels.ReelClearMode.current(pagerReel));
        assertFalse(Instants.hide());
        assertFalse("your messages keep Instagram's no to the tabs", app.hushgram.extension.instagram.direct.InboxTabs.tabs(0));
        assertTrue("a professional account keeps its tabs", app.hushgram.extension.instagram.direct.InboxTabs.tabs(1));
        assertFalse("a swipe on a reel keeps Instagram's answer", app.hushgram.extension.instagram.reels.SwipeToProfile.allow(0));
        assertTrue("the tab bar Instagram picked stays", app.hushgram.extension.instagram.reels.TabBarLayout.newTabBar(1));
        assertFalse("the classic bar Instagram picked stays", app.hushgram.extension.instagram.reels.TabBarLayout.newTabBar(0));
        assertTrue(app.hushgram.extension.instagram.feed.CommentsButton.feedState(1));
        assertFalse("a comment keeps its Reply", app.hushgram.extension.instagram.feed.CommentReply.hidden());
        assertFalse("a comment keeps its heart", app.hushgram.extension.instagram.feed.CommentLikes.hidden());
        assertEquals("a comment's photo opens Instagram's own view", 0,
                app.hushgram.extension.instagram.comment.CommentPhotoZoom.opening(new Activity(), new Object()));
        assertTrue(app.hushgram.extension.instagram.share.ShareButton.feedState(1));
        assertFalse(app.hushgram.extension.instagram.direct.CallConfirm.hold(new Object(), null, null, null, 0));
        assertSame("a held message keeps Instagram's menu", units,
                app.hushgram.extension.instagram.direct.ChatButtonLinks.rows(units, new Object()));
        assertFalse("Instagram's own menu rows stay Instagram's",
                app.hushgram.extension.instagram.direct.ChatButtonLinks.picked(null, new Object(), "copy"));
        assertSame(StockPresence.ACTIVE, app.hushgram.extension.instagram.direct.ActiveStatus.status(StockPresence.ACTIVE));
        StockPostsTab postsTab = new StockPostsTab();
        app.hushgram.extension.instagram.profile.PostsList.resumed(postsTab);
        assertFalse(postsTab.getArguments().containsKey("hushgram_posts_list_opened"));
        StockReel reel = new StockReel();
        app.hushgram.extension.instagram.reels.ReelOrigin.opening(reel);
        assertEquals("a reel's profile isn't remembered", 0, reel.reads);
        assertFalse(app.hushgram.extension.instagram.share.ShareButton.hideInReels());
        Object heart = new Object();
        assertSame(heart, app.hushgram.extension.instagram.feed.LikeAnimation.pick(heart));
        assertFalse(app.hushgram.extension.instagram.feed.LikeAnimation.allow(0));
        assertTrue(app.hushgram.extension.instagram.feed.HiddenLikeCounts.hidden("poster", 1));
        assertFalse(app.hushgram.extension.instagram.feed.HiddenLikeCounts.hidden("poster", 0));
        assertFalse(app.hushgram.extension.instagram.feed.LikeConfirm.hold(new Object(), null, null, null, null, 0));
        Object refreshListener = new Object();
        assertSame(refreshListener, app.hushgram.extension.instagram.feed.RefreshConfirm.listener(
                new android.view.View(RuntimeEnvironment.getApplication()), refreshListener, null));
        assertEquals(lockOn, MessagesLock.holdBanner());
        assertFalse(app.hushgram.extension.instagram.stories.LiveSeen.hold("17841400000000000"));
        assertEquals("once", app.hushgram.extension.instagram.direct.KeepInChat.viewMode("once", new Object()));
        assertFalse(app.hushgram.extension.instagram.direct.ScreenshotBlock.lift());
        assertFalse(app.hushgram.extension.instagram.direct.ScreenshotReports.hold());
        assertFalse(app.hushgram.extension.instagram.direct.BlendVisits.quiet(0));
        assertTrue(app.hushgram.extension.instagram.direct.BlendVisits.quiet(1));
        assertFalse(app.hushgram.extension.instagram.feed.ActivityBubbles.hide(0));
        assertTrue(app.hushgram.extension.instagram.feed.ActivityBubbles.hide(1));
        assertEquals(673, app.hushgram.extension.instagram.misc.PhoneLayout.width(673));
        assertTrue(app.hushgram.extension.instagram.misc.PhoneLayout.foldable(1));
        java.util.List<Object> menuRows = new java.util.ArrayList<>();
        app.hushgram.extension.instagram.direct.ChatPreview.offer(menuRows, StockMenu.class);
        assertTrue("the chat menu gets no Preview row", menuRows.isEmpty());
        assertFalse(app.hushgram.extension.instagram.direct.ChatPreview.open(StockMenu.THREAD_LEVEL_DEBUG, null, null));
        assertEquals(0, SwipeToCreate.enabled());
        assertEquals(0, SwipeToCreate.hold(-1f, 0f, "swipe"));
        assertEquals(0, app.hushgram.extension.instagram.feed.BackLeavesHome.leave());
        Object photo = new Object();
        assertSame(photo, FullResolution.photo(new Object(), photo));
        Object feedItem = new Object();
        assertSame(feedItem, HomeFeed.filter(feedItem));
        assertFalse(ReelDeclutter.hideCommentBar(StockSource.REPOSTS_GRID));
        assertFalse(ReelDeclutter.hideDirectReplyBar(StockSource.DIRECT, null));
        assertEquals(270f, StoryRing.size(270f), 0f);
        int[] storyRing = {0xFFFFD600, 0xFFFF7A00, 0xFFFF0069, 0xFFD300C5};
        assertSame(storyRing, StoryRing.colors(storyRing, new float[]{0.1435f, 0.3779f, 0.6071f, 0.831f}));
        assertEquals(0, app.hushgram.extension.instagram.misc.EmojiStyle.replaceStrategy(0));
        assertEquals(0xff0095f6, app.hushgram.extension.instagram.misc.AccentColor.color(0xff0095f6));
        assertEquals(app.hushgram.extension.instagram.misc.FontChoice.INSTAGRAM, Settings.FONT.get());
        assertEquals(app.hushgram.extension.instagram.misc.AppIconChoice.INSTAGRAM, Settings.APP_ICON.get());
        assertSame(android.graphics.Typeface.DEFAULT_BOLD,
                app.hushgram.extension.instagram.misc.Fonts.prismTypeface(android.graphics.Typeface.DEFAULT_BOLD));
        java.util.List<Object> profileButtons = java.util.Arrays.asList(new Object(), new Object());
        assertSame(profileButtons, app.hushgram.extension.instagram.profile.ThreadsButton.buttons(profileButtons));
        assertFalse(app.hushgram.extension.instagram.reels.ReelWatchHistory.holdBack());
        assertFalse(app.hushgram.extension.instagram.stories.StoryAdvance.hold());
        assertFalse(app.hushgram.extension.instagram.stories.StoryLoop.loop(0));
        assertTrue(app.hushgram.extension.instagram.stories.StorySwipeReply.keepsSwipe());
        java.util.List<Object> storyFormats = new java.util.ArrayList<>(units);
        app.hushgram.extension.instagram.stories.StoryFonts.formats(storyFormats);
        assertEquals("the story text editor keeps Instagram's fonts", units, storyFormats);
        assertEquals(-1, app.hushgram.extension.instagram.stories.StoryFonts.row("IMPORT_FONT", storyFormats));
        assertEquals("a shared post's card keeps Instagram's width", 0.8f,
                app.hushgram.extension.instagram.stories.SharedPostLook.cardWidth(0.8f), 0f);
        assertEquals(36f, app.hushgram.extension.instagram.stories.SharedPostLook.cornerRadius(36f), 0f);
        android.graphics.Paint sharedPostName = new android.graphics.Paint();
        app.hushgram.extension.instagram.stories.SharedPostLook.namePaint(sharedPostName);
        assertNull("and its name's face", sharedPostName.getTypeface());
        assertFalse(app.hushgram.extension.instagram.stories.StoryUploadQuality.fullQuality(StockShareType.STORY));
        Object batch = new Object();
        assertSame(batch, app.hushgram.extension.instagram.stories.StorySeen.toSend(null, batch));
        assertFalse(app.hushgram.extension.instagram.feed.FollowingFeed.flag(0));
        assertEquals("BLENDED_FOR_YOU", app.hushgram.extension.instagram.feed.FollowingFeed.saved("BLENDED_FOR_YOU"));
        assertFalse(app.hushgram.extension.instagram.explore.ExploreGrid.hide(java.util.Arrays.asList("section", "section")));
        assertFalse(app.hushgram.extension.instagram.share.ShareSheet.hideGroupButton());
        assertSame(Boolean.TRUE, app.hushgram.extension.instagram.share.RepostButton.eligible(Boolean.TRUE));
        assertEquals(135, app.hushgram.extension.instagram.misc.BottomSpace.navigationBarHeight(135));
        assertFalse(ReelDeclutter.hideChips());
        assertFalse(ReelDeclutter.hideFollowButton());
        assertFalse(app.hushgram.extension.instagram.reels.DoubleTapLike.holdBackPost());
        assertTrue(app.hushgram.extension.instagram.media.TapToPlay.autoplayAllowed(true));
        assertFalse("a save still opens Instagram's collections tray", app.hushgram.extension.instagram.feed.SaveTray.skip());
        assertFalse("a reel keeps Instagram's crop", app.hushgram.extension.instagram.reels.ReelFill.fit());
        assertFalse("a reel keeps Instagram's crop", app.hushgram.extension.instagram.reels.ReelFill.fill(null, 10f));
    }
}
