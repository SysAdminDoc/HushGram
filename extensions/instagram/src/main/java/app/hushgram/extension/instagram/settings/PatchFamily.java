/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.instagram.download.FailedSaves;
import app.hushgram.extension.instagram.misc.BackgroundWork;
import app.hushgram.extension.instagram.misc.EmojiChoice;
import app.hushgram.extension.instagram.misc.EmojiFonts;
import app.hushgram.extension.instagram.misc.GlassTabBar;
import app.hushgram.extension.instagram.misc.HomeTopReport;
import app.hushgram.extension.instagram.misc.MicroG;
import app.hushgram.extension.instagram.misc.ScreenReport;
import app.hushgram.extension.instagram.misc.VersionCode;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * Every patch in this source, and what Pause does to it.
 *
 * <p>Pause and safe mode work through the switches: while either is on, every feature switch
 * answers off and the hook behind it takes Instagram's own path. The hook's code is still there,
 * only its answer changes, and Debug logging keeps its saved value. A patch with no switch works
 * entirely when you patch, so it stays in until you patch again, and it says what stays. A patch that is only a
 * choice, such as what a tap on a reel does, has no switch and answers Instagram's own while paused.
 *
 * <p>The settings screen and the diagnostic report read this list, so they can't disagree about
 * it. A family is found in this build by the name of its {@link SettingsStatus} method, the same
 * name the patch uses to switch that method on.
 */
public enum PatchFamily {
    HIDE_ADS(FamilyNames.HIDE_ADS, "hideAds", null, Settings.HIDE_ADS),
    HIDE_PLUS_UPSELL(FamilyNames.HIDE_PLUS_UPSELL, "hidePlusUpsell", null, Settings.HIDE_PLUS_UPSELL),
    SANITIZE_SHARING_LINKS(FamilyNames.SANITIZE_SHARING_LINKS, "sanitizeSharingLinks", null,
            Settings.SANITIZE_SHARING_LINKS),
    EXTERNAL_BROWSER(FamilyNames.EXTERNAL_BROWSER, "externalBrowser", null, Settings.OPEN_LINKS_EXTERNALLY),
    BUILD_EXPIRED_POPUP(FamilyNames.BUILD_EXPIRED_POPUP, "buildExpiredPopup", null,
            Settings.REMOVE_BUILD_EXPIRED_POPUP),
    RESTORE_TRUST(FamilyNames.RESTORE_TRUST, "restoreTrust", "the re-signed build fix"),
    WITHOUT_PLAY_SERVICES(FamilyNames.WITHOUT_PLAY_SERVICES, "withoutPlayServices", "the Play services crash fix"),
    GMS_CORE_SUPPORT(FamilyNames.GMS_CORE_SUPPORT, "gmsCoreSupport", "the microG-RE route"),
    REMOVE_AD_ID(FamilyNames.REMOVE_AD_ID, "removeAdId", "the removed advertising ID permissions"),
    REEL_WATCH_HISTORY(FamilyNames.REEL_WATCH_HISTORY, "reelWatchHistory", null,
            Settings.DONT_SEND_REEL_WATCH_HISTORY),
    FEED_VIEW_HISTORY(FamilyNames.FEED_VIEW_HISTORY, "feedViewHistory", null,
            Settings.DONT_SEND_FEED_VIEW_HISTORY),
    STORY_AUTO_ADVANCE(FamilyNames.STORY_AUTO_ADVANCE, "storyAutoAdvance", null,
            Settings.BLOCK_STORY_AUTO_ADVANCE),
    STORY_TIME(FamilyNames.STORY_TIME, "storyTime", null, Settings.SHOW_STORY_TIME, Settings.STORY_TIME_ABOVE_NAME),
    STORY_MENTIONS(FamilyNames.STORY_MENTIONS, "storyMentions", null,
            Settings.SHOW_STORY_MENTIONS, Settings.RED_STORY_MENTIONS),
    STORY_FOLLOW(FamilyNames.STORY_FOLLOW, "storyFollow", null, Settings.HIDE_STORY_FOLLOW,
            Settings.HIDE_STORY_CAMERA_CREDIT, Settings.HIDE_STORY_APP_CREDIT, Settings.HIDE_STORY_TRANSLATION),
    POST_TIME(FamilyNames.POST_TIME, "postTime", null, Settings.SHOW_POST_TIME),
    HIDDEN_LIKE_COUNTS(FamilyNames.HIDDEN_LIKE_COUNTS, "hiddenLikeCounts", null, Settings.SHOW_HIDDEN_LIKE_COUNTS),
    BACK_LEAVES_HOME(FamilyNames.BACK_LEAVES_HOME, "backLeavesHome", null, Settings.BACK_LEAVES_HOME),
    HOME_PLACE(FamilyNames.HOME_PLACE, "homePlace", null, Settings.KEEP_HOME_PLACE),
    STORY_LOOP(FamilyNames.STORY_LOOP, "storyLoop", null, Settings.LOOP_STORIES),
    SMOOTH_STORY_OPEN(FamilyNames.SMOOTH_STORY_OPEN, "smoothStoryOpen", null, Settings.SMOOTH_STORY_OPEN),
    STORY_ZOOM_PLAY(FamilyNames.STORY_ZOOM_PLAY, "storyZoomPlay", null, Settings.KEEP_STORIES_PLAYING_ON_ZOOM),
    STORY_PRIORITY(FamilyNames.STORY_PRIORITY, "storyPriority", null, Settings.STORY_PRIORITY),
    POST_PRIORITY(FamilyNames.POST_PRIORITY, "postPriority", null, Settings.POST_PRIORITY),
    STORY_SOUND(FamilyNames.STORY_SOUND, "storySound", null, Settings.START_STORIES_WITH_SOUND,
            Settings.START_STORIES_ON_SILENT, Settings.SOUND_BUTTON_ON_STORIES),
    STORY_SWIPE_REPLY(FamilyNames.STORY_SWIPE_REPLY, "storySwipeReply", null, Settings.STOP_STORY_SWIPE_REPLY,
            Settings.STOP_STORY_SIDE_TAPS, Settings.STORY_MIDDLE_TAP_PAUSE, Settings.STORY_REEL_SHARE_PAUSE,
            Settings.STORY_DOUBLE_TAP_SKIP, Settings.STORY_MOVE_BUTTONS, Settings.STORY_FULL_REEL_MENU),
    STORY_REPLY_BOX(FamilyNames.STORY_REPLY_BOX, "storyReplyBox", null, Settings.HIDE_STORY_REPLY_BOX,
            Settings.HIDE_STORY_LIKE_BUTTON, Settings.HIDE_STORY_COMMENT_BUTTON, Settings.HIDE_STORY_SHARE_BUTTON,
            Settings.HIDE_STORY_COMMENTS, Settings.SLIM_STORY_REPLY_BAR),
    STORY_BUTTONS_ROOM(FamilyNames.STORY_BUTTONS_ROOM, "storyButtonsRoom", null, Settings.KEEP_STORY_BUTTONS_BELOW,
            Settings.STORY_CONTROLS_OFF_STORY, Settings.STORY_PROGRESS_ABOVE_NAME),
    STORY_FONTS(FamilyNames.STORY_FONTS, "storyFonts", null, Settings.STORY_FONTS, Settings.STORY_EMOJI,
            Settings.STORY_FONT_STICKERS),
    SHARED_POST_LOOK(FamilyNames.SHARED_POST_LOOK, "sharedPostLook", null, Settings.IOS_SHARED_POST_LOOK,
            Settings.IOS_SHARED_POST_FONT, Settings.HIDE_SHARED_POST_AVATAR),
    STORY_UPLOAD_QUALITY(FamilyNames.STORY_UPLOAD_QUALITY, "storyUploadQuality", null, Settings.UPLOAD_STORIES_AT_FULL_QUALITY),
    FEED_SOUND(FamilyNames.FEED_SOUND, "feedSound", null, Settings.START_FEED_VIDEOS_WITH_SOUND,
            Settings.START_FEED_VIDEOS_ON_SILENT, Settings.START_FEED_VIDEOS_MUTED),
    FEED_TAP_PAUSE(FamilyNames.FEED_TAP_PAUSE, "feedTapPause", null, Settings.TAP_FEED_VIDEO_TO_PAUSE,
            Settings.FEED_TAPS_STAY_IN_FEED, Settings.FEED_TAP_MIDDLE_ONLY, Settings.FEED_TAP_BUTTON_FIRST),
    FEED_HOLD_FAST(FamilyNames.FEED_HOLD_FAST, "feedHoldFast", null, Settings.HOLD_FEED_VIDEO_FAST, Settings.HOLD_FEED_VIDEO_KEEP,
            Settings.HOLD_FEED_VIDEO_KEEP_LONG, Settings.HOLD_FEED_VIDEO_KEEP_BADGE, Settings.HOLD_FEED_VIDEO_KEEP_NAME,
            Settings.HOLD_FEED_VIDEO_MIDDLE_PAUSES),
    FEED_SEEK_BAR(FamilyNames.FEED_SEEK_BAR, "feedSeekBar", null, Settings.FEED_SEEK_BAR, Settings.FEED_SEEK_BUTTON,
            Settings.FEED_DOUBLE_TAP_SKIP),
    LONG_PRESS_ZOOM(FamilyNames.LONG_PRESS_ZOOM, "longPressZoom", null, Settings.LONG_PRESS_TO_ZOOM,
            Settings.LONG_PRESS_ZOOM_STAYS_OPEN, Settings.LONG_PRESS_FULL_SCREEN),
    ROUNDED_POST_CORNERS(FamilyNames.ROUNDED_POST_CORNERS, "roundedPostCorners", null, Settings.ROUNDED_POST_CORNERS,
            Settings.ROUNDED_REEL_CORNERS, Settings.ROUNDED_STORY_CORNERS, Settings.PEEK_CAROUSEL_PAGES),
    CAROUSEL_ARROWS(FamilyNames.CAROUSEL_ARROWS, "carouselArrows", null, Settings.CAROUSEL_ARROWS,
            Settings.CAROUSEL_ARROWS_SWAPPED, Settings.CAROUSEL_DOTS_PILL, Settings.CAROUSEL_HIDE_NUMBER,
            Settings.CAROUSEL_ENDLESS),
    AMBIENT_LIGHT(FamilyNames.AMBIENT_LIGHT, "ambientLight", null, Settings.AMBIENT_LIGHT, Settings.AMBIENT_LIGHT_STORIES),
    STORY_SEEN(FamilyNames.STORY_SEEN, "storySeen", null, Settings.VIEW_STORIES_ANONYMOUSLY,
            Settings.MARK_STORIES_SEEN, Settings.MARK_STORY_SEEN_ON_LIKE_OR_REPLY, Settings.GRAY_OUT_WATCHED_STORIES),
    LIVE_SEEN(FamilyNames.LIVE_SEEN, "liveSeen", null, Settings.VIEW_LIVE_ANONYMOUSLY, Settings.MARK_LIVE_SEEN),
    DM_MEDIA_SEEN(FamilyNames.DM_MEDIA_SEEN, "visualSeen", null, Settings.VIEW_DM_MEDIA_ANONYMOUSLY),
    SPOOF_LOCATION(FamilyNames.SPOOF_LOCATION, "spoofLocation", null, Settings.SPOOF_LOCATION),
    APP_PROXY(FamilyNames.APP_PROXY, "appProxy", null, Settings.APP_PROXY),
    SETUP_POPUPS(FamilyNames.SETUP_POPUPS, "setupPopups", null, Settings.SKIP_SETUP_POPUPS),
    AD_DATA_REMINDER(FamilyNames.AD_DATA_REMINDER, "adDataReminder", null, Settings.SKIP_AD_DATA_REMINDER),
    PHOTO_LOCATIONS(FamilyNames.PHOTO_LOCATIONS, "photoLocations", null, Settings.KEEP_PHOTO_LOCATIONS),
    BLOCKED_SEARCH(FamilyNames.BLOCKED_SEARCH, "blockedSearch", null, Settings.BLOCKED_SEARCH),
    SWITCHER_ACCOUNTS(FamilyNames.SWITCHER_ACCOUNTS, "switcherAccounts", null, Settings.HIDE_SWITCHER_ACCOUNTS),
    SYSTEM_PHOTO_PICKER(FamilyNames.SYSTEM_PHOTO_PICKER, "systemPhotoPicker", null, Settings.SYSTEM_PHOTO_PICKER),
    THREAD_SEEN(FamilyNames.THREAD_SEEN, "threadSeen", null, Settings.READ_WITHOUT_SEEN_RECEIPT,
            Settings.KEEP_CHATS_UNREAD, Settings.MARK_SEEN_ON_REPLY, Settings.MARK_SEEN_ON_REACTION, Settings.MARK_READ_IN_CHAT,
            Settings.SEEN_PER_CHAT),
    TYPING(FamilyNames.TYPING, "typing", null, Settings.HIDE_TYPING),
    ACTIVE_STATUS(FamilyNames.ACTIVE_STATUS, "activeStatus", null, Settings.HIDE_ACTIVE_STATUS),
    LAST_ACTIVE(FamilyNames.LAST_ACTIVE, "lastActive", null, Settings.SHOW_LAST_ACTIVE),
    SHORT_ACTIVE_NOW(FamilyNames.SHORT_ACTIVE_NOW, "shortActiveNow", null, Settings.SHORT_ACTIVE_NOW),
    MESSAGES_LOCK(FamilyNames.MESSAGES_LOCK, "messagesLock", null, Settings.LOCK_MESSAGES, Settings.LOCK_APP,
            Settings.LOCK_SAVED, Settings.LOCK_EACH_CHAT, Settings.DOUBLE_TAP_HIDDEN_CHATS, Settings.CHAT_GROUPS),
    SCREENSHOT_REPORTS(FamilyNames.SCREENSHOT_REPORTS, "screenshotReports", null, Settings.HIDE_SCREENSHOTS),
    BLEND_VISITS(FamilyNames.BLEND_VISITS, "blendVisits", null, Settings.HIDE_BLEND_VISITS),
    GHOST_ACTIONS(FamilyNames.GHOST_ACTIONS, "ghostActions", null, Settings.BLOCK_GHOST_ACTIONS),
    SCREENSHOT_BLOCK(FamilyNames.SCREENSHOT_BLOCK, "screenshotBlock", null, Settings.ALLOW_SCREENSHOTS),
    KEEP_IN_CHAT(FamilyNames.KEEP_IN_CHAT, "keepInChat", null, Settings.KEEP_IN_CHAT),
    VIEW_ONCE_MARK(FamilyNames.VIEW_ONCE_MARK, "viewOnceMark", null, Settings.MARK_VIEW_ONCE, Settings.ZOOM_VIEW_ONCE),
    CHAT_REELS(FamilyNames.CHAT_REELS, "chatReels", null, Settings.SWIPE_CHAT_REELS, Settings.STOP_AFTER_CHAT_REELS,
            Settings.ONLY_RECEIVED_CHAT_REELS, Settings.MESSAGES_AFTER_CHAT_REELS, Settings.BLOCK_CHAT_REELS),
    CHAT_MEDIA_WALK(FamilyNames.CHAT_MEDIA_WALK, "chatMediaWalk", null, Settings.SWIPE_CHAT_MEDIA),
    CHAT_HISTORY(FamilyNames.CHAT_HISTORY, "chatHistory", null, Settings.JUMP_IN_CHAT, Settings.EXPORT_CHAT),
    CHAT_BUTTON_LINKS(FamilyNames.CHAT_BUTTON_LINKS, "chatButtonLinks", null, Settings.COPY_CHAT_BUTTON_LINKS),
    PREVIEW_CHATS(FamilyNames.PREVIEW_CHATS, "previewChats", null, Settings.PREVIEW_CHATS),
    ASK_BEFORE_CALL(FamilyNames.ASK_BEFORE_CALL, "askBeforeCall", null, Settings.ASK_BEFORE_CALL,
            Settings.ASK_BEFORE_VOICE, Settings.HIDE_CALL_BUTTONS, Settings.HIDE_CHAT_BLEND, Settings.HIDE_CHAT_BACK_BUTTON),
    CALL_BLOCKER(FamilyNames.CALL_BLOCKER, "callBlocker", null),
    CALL_RECORDER(FamilyNames.CALL_RECORDER, "callRecorder", null, Settings.CALL_RECORDER),
    VOICE_CHANGER(FamilyNames.VOICE_CHANGER, "voiceChanger", null, Settings.VOICE_CHANGER),
    KINDNESS_REMINDER(FamilyNames.KINDNESS_REMINDER, "kindnessReminder", null, Settings.HIDE_KINDNESS_REMINDER),
    MESSAGE_BOX(FamilyNames.MESSAGE_BOX, "messageBox", null),
    KEYBOARD_MEDIA(FamilyNames.KEYBOARD_MEDIA, "keyboardMedia", null, Settings.KEYBOARD_MEDIA),
    PLUS_MENU(FamilyNames.PLUS_MENU, "plusMenu", null, Settings.HIDE_PLUS_SAVED, Settings.HIDE_PLUS_AI_IMAGES,
            Settings.HIDE_PLUS_DRAW, Settings.MOVE_TO_PLUS_MENU),
    GLASS_CHAT(FamilyNames.GLASS_CHAT, "glassChat", null, Settings.GLASS_CHAT, Settings.GLASS_CHAT_TOP_BAR,
            Settings.GLASS_STORY_REPLY_BOX, Settings.GLASS_CHAT_BUTTONS, Settings.HELD_MESSAGE_BLUR,
            Settings.CHAT_BACKGROUND, Settings.GLASS_SOFT_FADE, Settings.GLASS_CHAT_NAME_SHADOW, Settings.GLASS_CHAT_BOX_RIM),
    CENTER_CHAT_NAME(FamilyNames.CENTER_CHAT_NAME, "centerChatName", null, Settings.CENTER_CHAT_NAME),
    CHAT_BUBBLES(FamilyNames.CHAT_BUBBLES, "chatBubbles", null, Settings.CHAT_BUBBLES),
    ASK_BEFORE_LIKE(FamilyNames.ASK_BEFORE_LIKE, "askBeforeLike", null, Settings.ASK_BEFORE_LIKE, Settings.ASK_BEFORE_STICKER),
    ASK_BEFORE_REFRESH(FamilyNames.ASK_BEFORE_REFRESH, "askBeforeRefresh", null, Settings.ASK_BEFORE_REFRESH),
    ASK_BEFORE_FOLLOW(FamilyNames.ASK_BEFORE_FOLLOW, "askBeforeFollow", null, Settings.ASK_BEFORE_FOLLOW,
            Settings.SKIP_FOLLOW_REVIEW),
    SENT_FOLLOW_REQUESTS(FamilyNames.SENT_FOLLOW_REQUESTS, "sentRequests", null, Settings.SENT_FOLLOW_REQUESTS),
    SAVE_TRAY(FamilyNames.SAVE_TRAY, "saveTray", null, Settings.SKIP_COLLECTIONS_TRAY),
    STORIES_TRAY(FamilyNames.STORIES_TRAY, "storiesTray", null, Settings.HIDE_SUGGESTED_STORIES,
            Settings.HIDE_STORY_REWINDS, Settings.HIDE_STORY_RECAPS, Settings.HIDE_TRAY_LIVE, Settings.HIDE_WATCHED_STORIES,
            Settings.HIDE_MUTED_STORIES, Settings.HIDE_PAGE_STORIES, Settings.STOP_LOADING_STORIES,
            Settings.HIDE_STORIES_TRAY, Settings.KEEP_TRAY_IN_FEED, Settings.HIDE_MUSIC_CARD, Settings.HIDE_STORY_SUGGESTIONS,
            Settings.HIDE_ADD_YOURS_CARDS, Settings.FILTER_TRAY_BY_BADGE),
    STORY_RING(FamilyNames.STORY_RING, "storyRingSize", null, Settings.STORY_RING, Settings.HIDE_OTHER_STORY_RINGS,
            Settings.HIDE_HIGHLIGHT_RINGS),
    STORY_PROGRESS_BAR(FamilyNames.STORY_PROGRESS_BAR, "storyProgressBar", null, Settings.THICKER_STORY_BAR),
    STORY_SEEK_BAR(FamilyNames.STORY_SEEK_BAR, "storySeekBar", null, Settings.STORY_SEEK_BAR, Settings.STORY_SCRUBBER),
    STORY_SPEED(FamilyNames.STORY_SPEED, "storySpeed", null, Settings.STORY_SPEED_BUTTON, Settings.STORY_SPEED_IN_MENU,
            Settings.HOLD_STORY_FAST, Settings.HOLD_STORY_FAST_SIDES),
    FEED_REELS(FamilyNames.FEED_REELS, "feedReels", null, Settings.HIDE_FEED_REELS),
    FEED_SUGGESTIONS(FamilyNames.FEED_SUGGESTIONS, "feedSuggestions", null, Settings.HIDE_SUGGESTED_ACCOUNTS,
            Settings.HIDE_SUGGESTED_POSTS, Settings.HIDE_THREADS_POSTS, Settings.HIDE_FEED_SURVEYS,
            Settings.HIDE_FEED_STORY_ROWS, Settings.HIDE_FEED_SHOPPING, Settings.HIDE_FEED_INTEREST, Settings.HIDE_REEL_INTEREST, Settings.HIDE_CAUGHT_UP_CARD, Settings.HIDE_CHANNEL_JOIN_BAR, Settings.HIDE_FEED_VIDEOS,
            Settings.HIDE_FEED_PHOTOS, Settings.HIDE_FEED_CAROUSELS, Settings.HIDE_FEED_LIKED, Settings.HIDE_FEED_PROFESSIONAL,
            Settings.HIDE_OLD_HOME_POSTS, Settings.HIDDEN_IN_FAVORITES, Settings.HIDDEN_KEEP_REELS, Settings.HIDDEN_KEEP_POSTS),
    HOME_FEED(FamilyNames.HOME_FEED, "homeFeed", null, Settings.HIDE_HOME_FEED),
    FOLLOWING_FEED(FamilyNames.FOLLOWING_FEED, "followingFeed", null, Settings.START_ON_FOLLOWING,
            Settings.START_ON_FAVORITES, Settings.ONLY_FOLLOWING, Settings.LOGO_ON_FOLLOWING, Settings.FOLLOWING_FALLBACK, Settings.FOLLOWING_MIX, Settings.FAVORITES_TAB_BAR),
    SWIPE_TO_CREATE(FamilyNames.SWIPE_TO_CREATE, "swipeToCreate", null, Settings.STOP_SWIPE_TO_CREATE, Settings.STOP_SWIPE_TO_MESSAGES, Settings.SWIPE_LEFT_MESSAGES),
    TAB_SWIPE(FamilyNames.TAB_SWIPE, "tabSwipe", null, Settings.STOP_TAB_SWIPING),
    TAB_BAR_LAYOUT(FamilyNames.TAB_BAR_LAYOUT, "tabBarLayout", null, Settings.DOCKED_TAB_BAR),
    FULL_RESOLUTION(FamilyNames.FULL_RESOLUTION, "fullResolution", null, Settings.FULL_RESOLUTION_PHOTOS,
            Settings.ASK_FOR_LARGER_PHOTOS, Settings.FULL_SIZE_COVERS, Settings.SAVE_PHOTOS_AT_FULL_SIZE),
    META_AI(FamilyNames.META_AI, "metaAi", null, Settings.HIDE_META_AI_SEARCH, Settings.HIDE_META_AI_POSTS,
            Settings.HIDE_ABOUT_THIS_REEL, Settings.HIDE_ASK_META_AI, Settings.HIDE_META_AI_SHARE_TARGET,
            Settings.HIDE_META_AI_PROFILE_BANNER, Settings.HIDE_META_AI_PROFILE_BUTTON, Settings.HIDE_META_AI_BLEND,
            Settings.HIDE_META_AI_STORY_CREDIT),
    EXPLORE_GRID(FamilyNames.EXPLORE_GRID, "exploreGrid", null, Settings.HIDE_EXPLORE_GRID,
            Settings.HIDE_SEARCH_SUGGESTIONS, Settings.HIDE_SEARCH_RECOMMENDATIONS, Settings.HIDE_EXPLORE_TALL_REELS,
            Settings.HIDE_EXPLORE_WIDE_VIDEOS, Settings.FILTER_SEARCH_BY_DATE, Settings.SEARCH_ACCOUNTS_FIRST,
            Settings.SEARCH_DATE_BUTTON),
    RECENT_SEARCHES(FamilyNames.RECENT_SEARCHES, "recentSearches", null, Settings.DONT_SAVE_RECENT_SEARCHES,
            Settings.SEARCH_ON_SUBMIT),
    ALL_RECENT_SEARCHES(FamilyNames.ALL_RECENT_SEARCHES, "allRecentSearches", null, Settings.SHOW_ALL_RECENT_SEARCHES,
            Settings.HIDE_SEARCH_RECENT_STORIES),
    EXPLORE_MENU(FamilyNames.EXPLORE_MENU, "exploreMenu", null,
            Settings.EXPLORE_WITHOUT_PERSONALIZATION, Settings.HIDE_EXPLORE_MENU),
    SEARCH_MAP(FamilyNames.SEARCH_MAP, "searchMap", null, Settings.SEARCH_MAP_BUTTON, Settings.SEARCH_BOX_ROOM),
    NOTES_ROW(FamilyNames.NOTES_ROW, "notesRow", null, Settings.HIDE_NOTES_ROW, Settings.HIDE_NOTES_MAP,
            Settings.SKIP_MAP_INTRO),
    SPLIT_NOTES_ROW(FamilyNames.SPLIT_NOTES_ROW, "splitNotesRow", null, Settings.SPLIT_NOTES_ROW),
    INBOX_TABS(FamilyNames.INBOX_TABS, "inboxTabs", null, Settings.INBOX_TABS),
    INBOX_SEARCH(FamilyNames.INBOX_SEARCH, "inboxSearch", null, Settings.HIDE_INBOX_SEARCH),
    INBOX_SUGGESTIONS(FamilyNames.INBOX_SUGGESTIONS, "inboxSuggestions", null, Settings.HIDE_INBOX_SUGGESTIONS),
    NEW_MESSAGE(FamilyNames.NEW_MESSAGE, "newMessage", null, Settings.HIDE_NEW_MESSAGE_BUTTON,
            Settings.HIDE_NEW_MESSAGE_SUGGESTIONS),
    INSTANTS(FamilyNames.INSTANTS, "instants", null, Settings.HIDE_INSTANTS, Settings.HIDE_EMPTY_INSTANTS,
            Settings.CLOSE_INSTANTS_AT_END),
    SHARE_SHEET(FamilyNames.SHARE_SHEET, "shareSheet", null, Settings.HIDE_SHARE_SHEET_GROUP, Settings.HIDE_SHARE_SHEET_SEARCH,
            Settings.HIDE_SHARE_SHEET_PEOPLE, Settings.SHARE_SHEET_PEOPLE_AFTER_SEARCH, Settings.QUICK_SEND,
            Settings.MORE_QUICK_SEND_PEOPLE),
    REPOST_BUTTON(FamilyNames.REPOST_BUTTON, "repostButton", null, Settings.HIDE_REPOST_BUTTON),
    HIDE_SHARE_BUTTON(FamilyNames.HIDE_SHARE_BUTTON, "hideShareButton", null, Settings.HIDE_SHARE_BUTTON),
    BOTTOM_SPACE(FamilyNames.BOTTOM_SPACE, "bottomSpace", null, Settings.REMOVE_BOTTOM_SPACE),
    PHONE_LAYOUT(FamilyNames.PHONE_LAYOUT, "phoneLayout", null, Settings.PHONE_LAYOUT, Settings.PHONE_WIDTH_IN_LANDSCAPE),
    GLASS_TAB_BAR(FamilyNames.GLASS_TAB_BAR, "glassTabBar", null, Settings.GLASS_TAB_BAR,
            Settings.GLASS_TAB_BAR_BLUR, Settings.GLASS_TAB_BAR_FLOAT, Settings.GLASS_TAB_BAR_HAPTICS,
            Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL, Settings.GLASS_TAB_BAR_SLIDE, Settings.GLASS_TAB_BAR_LIQUID,
            Settings.GLASS_TAB_BAR_KEEP_SIZE, Settings.GLASS_TAB_BAR_SEARCH_IN_PILL, Settings.GLASS_TAB_BAR_HOLD_LENS,
            Settings.GLASS_TAB_BAR_SHRINK_ON_SCROLL,
            Settings.GLASS_TAB_BAR_MATERIAL, Settings.GLASS_TAB_BAR_REFRACT,
            Settings.GLASS_TAB_BAR_REELS_BEHIND, Settings.GLASS_TAB_BAR_TAP_SOUND, Settings.GLASS_TAB_BAR_HIDE_OUTLINE,
            Settings.GLASS_TAB_BAR_STRETCH, Settings.GLASS_HOME_BUTTONS, Settings.GLASS_STORY_EDGES,
            Settings.GLASS_REEL_EDGES, Settings.GLASS_SCREEN_EDGES, Settings.GLASS_SHEETS, Settings.GLASS_ACTIVITY_EDGES,
            Settings.GLASS_SCREEN_TOP_BARS, Settings.GLASS_MENUS, Settings.GLASS_MENU_RIM, Settings.GLASS_DIALOGS, Settings.TOASTS_ABOVE_TAB_BAR,
            Settings.INSTAGRAM_TOASTS_ABOVE_TAB_BAR, Settings.GLASS_KEEP_REEL_HDR, Settings.GLASS_TAB_BAR_DARK_BUBBLE),
    FULL_SCREEN_BARS(FamilyNames.FULL_SCREEN_BARS, "fullScreenBars", null, Settings.FULL_SCREEN_REELS,
            Settings.FILL_REEL_SCREEN, Settings.FIT_REEL_SCREEN, Settings.HIDE_REEL_COVER, Settings.FULL_SCREEN_HOME,
            Settings.FULL_SCREEN_MESSAGES,
            Settings.FILL_STORY_SCREEN, Settings.FULL_SCREEN_STORIES, Settings.FULL_SCREEN_EXPLORE,
            Settings.FULL_SCREEN_PROFILE, Settings.SEE_THROUGH_STATUS_BAR, Settings.SEE_THROUGH_STATUS_BAR_REELS,
            Settings.REELS_LIGHT_BARS),
    SAVED_ON_PROFILE(FamilyNames.SAVED_ON_PROFILE, "savedOnProfile", null, Settings.SAVED_ON_PROFILE,
            Settings.SAVED_FAST_SCROLL, Settings.FAST_SCROLL_HOME, Settings.FAST_SCROLL_CHATS,
            Settings.HIDE_SAVED_NEW_COLLECTION, Settings.HIDE_SAVED_REELS_TAB, Settings.HIDE_EXPLORE_SAVED,
            Settings.LIKES_SHORTCUT, Settings.LIKED_FEED, Settings.SAVED_TILE_UNSAVE),
    STOP_HEARTBEAT(FamilyNames.STOP_HEARTBEAT, "stopHeartbeat", null, Settings.STOP_HEARTBEAT,
            Settings.STOP_UPLOAD_ALARM, Settings.STOP_BACKGROUND_FETCH, Settings.STOP_GALLERY_SCAN,
            Settings.STOP_LEAVE_PREFETCH, Settings.ANSWER_ACCOUNT_CHECKS, Settings.STOP_BACKGROUND_HELPERS),
    REFRESH_RATE(FamilyNames.REFRESH_RATE, "refreshRate", null, Settings.HIGHEST_REFRESH_RATE, Settings.MATCH_VIDEO_FRAME_RATE,
            Settings.SMOOTH_VIDEO_PLAYBACK),
    EMOJI_STYLE(FamilyNames.EMOJI_STYLE, "emojiStyle", null, Settings.NOTO_EMOJI),
    ACCENT_COLOR(FamilyNames.ACCENT_COLOR, "accentColor", null, Settings.ACCENT_COLOR, Settings.ACCENT_BADGES,
            Settings.ACCENT_ICONS, Settings.ACCENT_TEXT, Settings.ACCENT_SUBTEXT, Settings.ACCENT_REELS, Settings.ACCENT_REEL_TEXT, Settings.ACCENT_PILLS, Settings.ACCENT_RINGS,
            Settings.ACCENT_RINGS_SOLID,
            Settings.ACCENT_BACKGROUNDS, Settings.CLASSIC_COLORS),
    LAUNCH_SCREEN(FamilyNames.LAUNCH_SCREEN, "launchScreen", null, Settings.LAUNCH_SCREEN, Settings.LAUNCH_SCREEN_ACCENT),
    HEADER_TEXT(FamilyNames.HEADER_TEXT, "headerText", null),
    APP_ICON(FamilyNames.APP_ICON, "appIcon", "the home screen icon you picked"),
    SETTINGS_ROWS(FamilyNames.SETTINGS_ROWS, "settingsRows", null),
    FONT(FamilyNames.FONT, "font", null),
    NOTIFICATION_GROUPS(FamilyNames.NOTIFICATION_GROUPS, "notificationGroups", null, Settings.GROUP_NOTIFICATIONS,
            Settings.MUTE_REACTION_PUSHES),
    HDR_BOOST(FamilyNames.HDR_BOOST, "hdrBoost", null, Settings.TURN_OFF_HDR_BOOSTS),
    HDR_PHOTOS(FamilyNames.HDR_PHOTOS, "hdrPhotos", null, Settings.KEEP_HDR_ON_PHOTO_UPLOADS),
    HDR_VIDEOS(FamilyNames.HDR_VIDEOS, "hdrVideos", null, Settings.KEEP_HDR_ON_VIDEO_UPLOADS),
    STOP_LOOPING(FamilyNames.STOP_LOOPING, "stopLooping", null, Settings.STOP_VIDEO_LOOPING, Settings.REPLAY_BUTTON),
    BACKGROUND_PLAY(FamilyNames.BACKGROUND_PLAY, "backgroundPlay", null, Settings.KEEP_PLAYING_IN_BACKGROUND,
            Settings.REELS_PICTURE_IN_PICTURE, Settings.REELS_PIP_PLAY_BUTTON, Settings.REELS_PIP_SKIP_BUTTONS,
            Settings.REELS_PIP_STILLS, Settings.REELS_PIP_KEEP_PLAYING, Settings.STORIES_PICTURE_IN_PICTURE,
            Settings.KEEP_WINDOW_PLAYING_SCREEN_OFF),
    MEDIA_CACHE(FamilyNames.MEDIA_CACHE, "mediaCache", null, Settings.CLEAR_MEDIA_CACHE),
    FRIENDSHIP_STATUS(FamilyNames.FRIENDSHIP_STATUS, "friendshipStatus", null, Settings.SHOW_FRIENDSHIP_STATUS,
            Settings.MARK_FOLLOWING_LIST, Settings.FOLLOW_MARK_ON_PICTURE, Settings.FRIENDSHIP_STATUS_CHIP,
            Settings.FOLLOW_ICON_AT_TOP, Settings.FOLLOWING_NOT_BACK_FIRST,
            Settings.TRACK_UNFOLLOWERS, Settings.NOTIFY_UNFOLLOWS, Settings.FOLLOW_LIST_FILTER, Settings.FOLLOW_DATES,
            Settings.HIDE_FOLLOWING_MESSAGE, Settings.BLOCK_BUTTON_ON_FOLLOW_LISTS),
    PROFILE_SUGGESTIONS(FamilyNames.PROFILE_SUGGESTIONS, "profileSuggestions", null, Settings.HIDE_PROFILE_SUGGESTIONS,
            Settings.HIDE_FOLLOW_LIST_SUGGESTIONS, Settings.HIDE_PROFILE_COMPLETION, Settings.HIDE_FOLLOW_BACK_SUGGESTIONS,
            Settings.HIDE_NOTIFICATION_SUGGESTIONS, Settings.HIDE_NOTIFICATION_CHANNEL_INVITES, Settings.HIDE_NOTIFICATION_FEATURED,
            Settings.HIDE_FEATURED_DOT, Settings.HIDE_HEART_BADGE, Settings.CLEAR_NOTIFICATIONS),
    PROFILE_HIGHLIGHTS(FamilyNames.PROFILE_HIGHLIGHTS, "profileHighlights", null, Settings.HIDE_HIGHLIGHTS),
    PROFILE_TABS(FamilyNames.PROFILE_TABS, "profileTabs", null),
    THREADS_BUTTON(FamilyNames.THREADS_BUTTON, "threadsButton", null, Settings.HIDE_THREADS_BUTTON,
            Settings.HIDE_CREATE_BUTTON, Settings.HIDE_SHARE_PROFILE_BUTTON, Settings.HIDE_SUBSCRIBE_PROFILE_BUTTON,
            Settings.HIDE_PROFILE_OVERFLOW_BUTTON, Settings.HIDE_EMPTY_PROFILE_PROMPT),
    PROFILE_NOTES(FamilyNames.PROFILE_NOTES, "profileNotes", null, Settings.HIDE_PROFILE_NOTES),
    PROFILE_BANNERS(FamilyNames.PROFILE_BANNERS, "profileBanners", null, Settings.HIDE_PROFILE_THREADS_BADGE,
            Settings.HIDE_PROFILE_FACEBOOK_LINKS, Settings.HIDE_PROFILE_WHATSAPP_LINK, Settings.HIDE_PROFILE_SONG,
            Settings.HIDE_PROFILE_INTERESTS, Settings.HIDE_PROFILE_CHANNEL_BANNER, Settings.HIDE_OTHER_PROFILE_BANNERS,
            Settings.HIDE_PROFILE_LINKS),
    PROFILE_POSTS_LIST(FamilyNames.PROFILE_POSTS_LIST, "profilePostsList", null, Settings.PROFILE_POSTS_LIST),
    PROFILE_GRID_JUMP(FamilyNames.PROFILE_GRID_JUMP, "profileGridJump", null, Settings.PROFILE_GRID_JUMP),
    PROFILE_REEL_SORT(FamilyNames.PROFILE_REEL_SORT, "profileReelSort", null, Settings.PROFILE_REEL_SORT,
            Settings.PROFILE_LOADED_SEARCH, Settings.SAVED_LOADED_SEARCH),
    PROFILE_FOLLOW_COUNTS(FamilyNames.PROFILE_FOLLOW_COUNTS, "profileFollowCounts", null,
            Settings.HIDE_PROFILE_FOLLOW_COUNTS, Settings.HIDE_PROFILE_FOLLOW_BUTTONS),
    ACTIVITY_SELECT_ALL(FamilyNames.ACTIVITY_SELECT_ALL, "activitySelectAll", null, Settings.ACTIVITY_SELECT_ALL),
    COMMENT_COPY(FamilyNames.COMMENT_COPY, "commentCopy", null, Settings.COPY_COMMENTS, Settings.COPY_COMMENT_AUTHORS,
            Settings.COPY_COMMENTS_WITHOUT_MENTIONS, Settings.SELECT_TEXT, Settings.COMMENT_MENU_PROFILE,
            Settings.COMMENT_MENU_TRANSLATE, Settings.COMMENT_MENU_SEND, Settings.SAVE_COMMENTS),
    COMMENT_PHOTO(FamilyNames.COMMENT_PHOTO, "commentPhoto", null, Settings.SAVE_COMMENT_PHOTOS,
            Settings.REPLY_WITH_COMMENT_GIFS, Settings.SHOW_COMMENT_GIF_NAMES, Settings.SEND_SAVED_GIFS,
            Settings.FAVORITE_COMMENT_GIFS),
    PROFILE_PICTURE(FamilyNames.PROFILE_PICTURE, "profilePicture", null, Settings.SAVE_PROFILE_PICTURES,
            Settings.VIEW_PROFILE_PICTURES, Settings.COPY_PROFILE_TEXT, Settings.PROFILE_EXTRAS_BUTTON,
            Settings.ABOUT_ACCOUNT_BUTTON, Settings.PROFILE_HISTORY, Settings.PROFILE_HISTORY_SAVE_PICTURES,
            Settings.SAVED_PROFILES, Settings.PROFILE_PICTURE_LONG_PRESS, Settings.RING_TAP_OPENS_STORY),
    VOICE_MESSAGE(FamilyNames.VOICE_MESSAGE, "voiceMessage", null, Settings.DOWNLOAD_VOICE_MESSAGES),
    DM_MEDIA(FamilyNames.DM_MEDIA, "dmMediaSave", null, Settings.SAVE_DM_MEDIA),
    HIDE_COMMENTS(FamilyNames.HIDE_COMMENTS, "hideComments", null, Settings.HIDE_COMMENTS, Settings.HIDE_COMMENT_REPLY,
            Settings.HIDE_COMMENT_LIKES, Settings.COMMENT_KEEP_COUNTS, Settings.HIDE_COMMENT_AI_LABELS, Settings.HIDE_COMMENT_BOX,
            Settings.HIDE_COMMENT_SEARCH_PROMPT, Settings.HIDE_COMMENT_GIFT_BUTTON, Settings.HIDE_COMMENT_ABOUT_BUTTON,
            Settings.HIDE_COMMENT_FACEBOOK_ROW),
    COMMENT_EMOJI_ROW(FamilyNames.COMMENT_EMOJI_ROW, "commentEmojiRow", null, Settings.HIDE_COMMENT_EMOJI_ROW),
    COMMENT_KEYBOARD(FamilyNames.COMMENT_KEYBOARD, "commentKeyboard", null, Settings.COMMENT_KEYBOARD_DOWN),
    COMMENT_LINE_BREAKS(FamilyNames.COMMENT_LINE_BREAKS, "commentLineBreaks", null, Settings.COMMENT_LINE_BREAKS),
    COMMENT_PHOTO_BACK(FamilyNames.COMMENT_PHOTO_BACK, "commentPhotoBack", null, Settings.COMMENT_PHOTO_BACK),
    COMMENT_TAP_REPLY(FamilyNames.COMMENT_TAP_REPLY, "commentTapReply", null, Settings.COMMENT_TAP_NO_REPLY),
    COMMENT_GIF_FULL_SCREEN(FamilyNames.COMMENT_GIF_FULL_SCREEN, "commentGifFullScreen", null, Settings.COMMENT_GIF_FULL_SCREEN,
            Settings.SHOW_FULL_SCREEN_GIF_NAMES),
    COMMENT_PHOTO_ZOOM(FamilyNames.COMMENT_PHOTO_ZOOM, "commentPhotoZoom", null, Settings.ZOOM_COMMENT_PHOTOS),
    COMMENT_TRANSLATE(FamilyNames.COMMENT_TRANSLATE, "autoTranslateComments", null, Settings.AUTO_TRANSLATE_COMMENTS),
    COMMENT_GIFS(FamilyNames.COMMENT_GIFS, "commentGifs", null, Settings.HIDE_COMMENT_GIFS),
    COMMENT_SEARCH(FamilyNames.COMMENT_SEARCH, "commentSearch", null, Settings.COMMENT_SEARCH, Settings.COMMENT_KEEP_PLACE,
            Settings.COMMENT_SORT_LIKES, Settings.COMMENT_GIVEAWAY_ODDS),
    FEED_FOLLOW(FamilyNames.FEED_FOLLOW, "feedFollow", null, Settings.HIDE_FEED_FOLLOW, Settings.HIDE_FEED_SUBSCRIBE),
    EDITS_LABEL(FamilyNames.EDITS_LABEL, "editsLabel", null, Settings.HIDE_EDITS_LABEL),
    FEED_HEADER_LINE(FamilyNames.FEED_HEADER_LINE, "feedHeaderLine", null, Settings.HIDE_FEED_HEADER_LINE,
            Settings.HIDE_REEL_HEADER_LINE, Settings.HIDE_AI_HEADER_LABELS),
    HOME_REELS_BELOW_NAME(FamilyNames.HOME_REELS_BELOW_NAME, "homeReelsBelowName", null, Settings.HOME_REELS_BELOW_NAME),
    FEED_SAVE(FamilyNames.FEED_SAVE, "feedSave", null, Settings.SAVE_IN_POST_MENU, Settings.HIDE_FEED_SAVE_BUTTON,
            Settings.HIDE_FEED_LIKE_BUTTON, Settings.HIDE_FEED_COUNTS, Settings.HIDE_LIKED_BY),
    MENU_ITEMS(FamilyNames.MENU_ITEMS, "menuItems", null, Settings.INTERESTED_EVERYWHERE),
    WATCH_AGAIN(FamilyNames.WATCH_AGAIN, "watchAgain", null, Settings.WATCH_AGAIN_IN_FEED, Settings.HIDE_WATCH_MORE_REELS),
    ACTIVITY_BUBBLES(FamilyNames.ACTIVITY_BUBBLES, "activityBubbles", null, Settings.HIDE_ACTIVITY_BUBBLES),
    HIDE_CAPTIONS(FamilyNames.HIDE_CAPTIONS, "hideCaptions", null, Settings.HIDE_CAPTIONS, Settings.HIDE_REEL_CAPTIONS,
            Settings.REEL_CAPTION_IN_COMMENTS),
    EXPAND_CAPTIONS(FamilyNames.EXPAND_CAPTIONS, "expandCaptions", null, Settings.EXPAND_CAPTIONS, Settings.EXPAND_REEL_CAPTIONS,
            Settings.HIDE_FEED_HASHTAGS, Settings.HIDE_REEL_HASHTAGS, Settings.FEED_CAPTION_IN_PLACE,
            Settings.REEL_CAPTION_IN_PLACE),
    FEED_AUDIO_ICON(FamilyNames.FEED_AUDIO_ICON, "feedAudioIcon", null, Settings.HIDE_FEED_AUDIO_ICON,
            Settings.HIDE_FEED_TAG_ICON),
    FEED_AUTO_SCROLL(FamilyNames.FEED_AUTO_SCROLL, "feedAutoScroll", null, Settings.FEED_AUTO_SCROLL),
    BLOCKED_POSTS(FamilyNames.BLOCKED_POSTS, "blockedPosts", null, Settings.HIDE_BLOCKED_POSTS,
            Settings.SKIP_BLOCK_MESSAGE),
    HOME_TOP_BAR(FamilyNames.HOME_TOP_BAR, "homeTopBar", null, Settings.KEEP_HOME_TOP_BAR,
            Settings.SEE_THROUGH_HOME_TOP_BAR, Settings.GLASS_SOFT_FADE),
    REEL_DECLUTTER(FamilyNames.REEL_DECLUTTER, "reelDeclutter", null, Settings.HIDE_REEL_FOLLOW_BUTTON,
            Settings.HIDE_REEL_CHIPS, Settings.HIDE_REEL_SEARCH_PILL, Settings.HIDE_REEL_PRODUCT_PILLS,
            Settings.HIDE_REEL_POLL_PILLS, Settings.HIDE_REEL_SOCIAL_FOOTER, Settings.HIDE_REEL_COMMENT_BAR,
            Settings.HIDE_REEL_COMMENT_BAR_EVERYWHERE, Settings.KEEP_REEL_COMMENT_BAR_SPACE, Settings.HIDE_REEL_REPLY_BAR,
            Settings.HIDE_REELS_TOP_BAR, Settings.HIDE_OTHER_REELS_TOP_BAR,
            Settings.HIDE_REELS_CREATE_BUTTON, Settings.HIDE_SAVED_REELS_CREATE_BUTTON,
            Settings.HIDE_REELS_YOUR_ALGORITHM, Settings.HIDE_REELS_FRIENDS_TAB,
            Settings.HIDE_REEL_LIKE_BUTTON, Settings.HIDE_REEL_COMMENT_BUTTON, Settings.HIDE_REEL_MORE_BUTTON,
            Settings.REEL_BUTTONS_IN_A_ROW, Settings.REEL_NAME_SHADOW,
            Settings.HIDE_REEL_SAVE_BUTTON, Settings.HIDE_REEL_LIKE_COUNT, Settings.HIDE_REEL_COMMENT_COUNT,
            Settings.HIDE_REEL_REPOST_COUNT, Settings.HIDE_REEL_SHARE_COUNT, Settings.HIDE_REEL_SAVE_COUNT,
            Settings.SHOW_REEL_VIEW_COUNT, Settings.HIDE_REEL_PAUSE_ICON, Settings.HIDE_REEL_AUTHOR_PHOTO, Settings.KEEP_REEL_CLEAR_MODE, Settings.QUIET_REEL_CLEAR_MODE,
            Settings.CLEAR_MODE_SEEK_BAR, Settings.PINCH_CLEAR_MODE, Settings.HIDE_CLEAR_MODE_EXIT_BUTTON,
            Settings.SHOW_REELS_FRIENDS_TAB, Settings.PICK_FRIENDS_TAB, Settings.REELS_START_ON_FOLLOWING),
    KEEP_REELS_TOP_BAR(FamilyNames.KEEP_REELS_TOP_BAR, "keepReelsTopBar", null, Settings.KEEP_REELS_TOP_BAR),
    REEL_DOWNLOAD(FamilyNames.REEL_DOWNLOAD, "reelDownload", null, Settings.DOWNLOAD_REELS),
    VP9_VIDEO(FamilyNames.VP9_VIDEO, "vp9Video", null, Settings.ASK_FOR_VP9),
    ONLINE_HISTORY(FamilyNames.ONLINE_HISTORY, "onlineHistory", null, Settings.ONLINE_HISTORY),
    STORY_VIEWERS(FamilyNames.STORY_VIEWERS, "storyViewers", null, Settings.STORY_VIEWERS, Settings.STORY_VIEWERS_SEARCH),
    DOUBLE_TAP_LIKE(FamilyNames.DOUBLE_TAP_LIKE, "doubleTapLike", null, Settings.TURN_OFF_DOUBLE_TAP_LIKE,
            Settings.TURN_OFF_DOUBLE_TAP_LIKE_ON_POSTS, Settings.TURN_OFF_DOUBLE_TAP_LIKE_ON_REELS,
            Settings.TURN_OFF_DOUBLE_TAP_LIKE_ON_COMMENTS, Settings.TURN_OFF_DOUBLE_TAP_LIKE_ON_MESSAGES),
    LIKE_ANIMATION(FamilyNames.LIKE_ANIMATION, "likeAnimation", null, Settings.CHANGE_LIKE_ANIMATION,
            Settings.GROW_LIKE_HEART, Settings.FLY_LIKE_HEART),
    REELS_TAB(FamilyNames.REELS_TAB, "reelsTab", null, Settings.HIDE_REELS_TAB, Settings.HIDE_SEARCH_TAB,
            Settings.HIDE_CREATE_TAB, Settings.HIDE_PROFILE_TAB, Settings.HIDE_HOME_CREATE_BUTTON,
            Settings.HIDE_HOME_NOTIFICATIONS_BUTTON, Settings.HEART_COUNT, Settings.SEARCH_BUTTON_ON_HOME, Settings.GHOST_BUTTON_ON_HOME,
            Settings.CENTER_HOME_LOGO, Settings.CENTER_PROFILE_NAME, Settings.CENTER_SCREEN_TITLES,
            Settings.TITLES_AT_START, Settings.SHOW_REELS_TAB, Settings.FAVORITES_ON_REELS_TAB,
            Settings.SHOW_MESSAGES_TAB, Settings.MESSAGES_BUTTON_ON_HOME, Settings.SETTINGS_BUTTON_ON_HOME, Settings.MENU_BUTTON_ON_HOME, Settings.LOGOUT_IN_HOME_MENU, Settings.HISTORY_BUTTON_ON_HOME, Settings.HIDE_HOME_MESSAGES_BUTTON,
            Settings.SHOW_ACTIVITY_TAB, Settings.HIDE_HOME_TAB, Settings.HIDE_MESSAGES_TAB, Settings.HIDE_MESSAGES_BADGE,
            Settings.HIDE_LONE_TAB_BAR, Settings.FULL_SIZE_REELS_ICON, Settings.TAB_NAMES),
    REELS_SUGGESTIONS(FamilyNames.REELS_SUGGESTIONS, "reelsSuggestions", null, Settings.HIDE_REELS_SUGGESTIONS,
            Settings.HIDE_REELS_STORIES, Settings.HIDE_REELS_THREADS),
    PAID_PARTNERSHIP_REELS(FamilyNames.PAID_PARTNERSHIP_REELS, "paidPartnershipReels", null,
            Settings.HIDE_PAID_PARTNERSHIP_REELS),
    LIVE_REELS(FamilyNames.LIVE_REELS, "liveReels", null, Settings.HIDE_LIVE_REELS),
    AI_LABELED_REELS(FamilyNames.AI_LABELED_REELS, "aiLabeledReels", null, Settings.HIDE_AI_LABELED_REELS, Settings.HIDE_AI_LABELED_POSTS),
    CAPTION_WORD_REELS(FamilyNames.CAPTION_WORD_REELS, "captionWordReels", null, Settings.HIDE_CAPTION_WORD_REELS,
            Settings.HIDE_OTHER_LANGUAGE_REELS),
    LOW_VIEW_REELS(FamilyNames.LOW_VIEW_REELS, "lowViewReels", null, Settings.HIDE_LOW_VIEW_REELS),
    SEEN_REELS(FamilyNames.SEEN_REELS, "seenReels", null, Settings.HIDE_SEEN_REELS),
    SAVED_STORY_RINGS(FamilyNames.SAVED_STORY_RINGS, "savedStoryRings", null, Settings.SAVED_STORY_RINGS),
    KEEP_REEL_SPEED(FamilyNames.KEEP_REEL_SPEED, "keepReelSpeed", null, Settings.KEEP_REEL_SPEED,
            Settings.SLIDE_HOLD_SPEED),
    REEL_ABOVE_COMMENTS(FamilyNames.REEL_ABOVE_COMMENTS, "reelAboveComments", null, Settings.REEL_ABOVE_COMMENTS,
            Settings.SOUND_BUTTON_ON_REEL, Settings.COMMENTS_UNDER_REEL, Settings.REEL_ABOVE_SHEETS),
    REEL_LINKS(FamilyNames.REEL_LINKS, "reelLinks", null, Settings.OPEN_REEL_LINKS_FIRST, Settings.HIDE_LINK_SHARER),
    REEL_SCREEN_SLEEP(FamilyNames.REEL_SCREEN_SLEEP, "reelScreenSleep", null, Settings.REEL_SCREEN_SLEEP),
    REEL_POST_TIME(FamilyNames.REEL_POST_TIME, "reelPostTime", null, Settings.SHOW_REEL_POST_TIME),
    REEL_SEEK_BAR(FamilyNames.REEL_SEEK_BAR, "reelSeekBar", null, Settings.REEL_SEEK_BAR, Settings.REEL_SEEK_THUMB, Settings.BIG_REEL_SEEK_BAR,
            Settings.DM_REEL_SEEK_BAR, Settings.REEL_SEEK_LINE_UP, Settings.PHOTO_REEL_SEEK_BAR, Settings.REEL_SEEK_ON_GESTURE_LINE,
            Settings.HIDE_REEL_SEEK_BAR),
    REEL_BLUR_BARS(FamilyNames.REEL_BLUR_BARS, "reelBlurBars", null, Settings.BLUR_REEL_BARS),
    REEL_TAP_AND_VOLUME(FamilyNames.REEL_TAP_AND_VOLUME, "reelTapAndVolume", null, Settings.KEEP_REELS_MUTED,
            Settings.REEL_TAP_BUTTON_FIRST, Settings.REEL_HOLD_TO_PAUSE, Settings.REEL_LONG_PRESS_BUTTONS,
            Settings.REEL_NO_LONG_PRESS_MENU, Settings.REEL_LONG_PRESS_SLIDE, Settings.REEL_CAPTIONS_WHEN_MUTED),
    REEL_SOUND(FamilyNames.REEL_SOUND, "reelSound", null, Settings.START_REELS_WITH_SOUND,
            Settings.START_REELS_MUTED),
    REEL_ZOOM(FamilyNames.REEL_ZOOM, "reelZoom", null, Settings.PINCH_ZOOM_REELS, Settings.REEL_ZOOM_STAYS),
    REEL_DOUBLE_TAP_SKIP(FamilyNames.REEL_DOUBLE_TAP_SKIP, "reelDoubleTapSkip", null, Settings.DOUBLE_TAP_SKIP_REELS,
            Settings.REEL_SKIP_ARROWS),
    HIDE_REEL_2X_POPUP(FamilyNames.HIDE_REEL_2X_POPUP, "reelFastLabel", null, Settings.HIDE_REEL_2X_POPUP,
            Settings.HIDE_REEL_LOCK_MESSAGE),
    REEL_AUTO_SCROLL(FamilyNames.REEL_AUTO_SCROLL, "reelAutoScroll", null, Settings.KEEP_REEL_AUTO_SCROLL,
            Settings.REEL_AUTO_ADVANCE),
    REEL_SCROLLING(FamilyNames.REEL_SCROLLING, "reelScrolling", null, Settings.STOP_REELS_SCROLLING,
            Settings.REEL_SCROLL_FROM_PROFILE, Settings.REEL_SCROLL_FROM_SEARCH, Settings.REEL_SCROLL_FROM_AUDIO,
            Settings.PLAY_ONE_REEL, Settings.REEL_CAP),
    SAVED_REELS_SWIPE(FamilyNames.SAVED_REELS_SWIPE, "savedReelsSwipe", null, Settings.SWIPE_SAVED_REELS),
    LIKED_REELS_SWIPE(FamilyNames.LIKED_REELS_SWIPE, "likedReelsSwipe", null, Settings.SWIPE_LIKED_REELS),
    SWIPE_TO_PROFILE(FamilyNames.SWIPE_TO_PROFILE, "swipeToProfile", null, Settings.REEL_SWIPE_TO_PROFILE),
    REEL_PROFILE_TAB_BAR(FamilyNames.REEL_PROFILE_TAB_BAR, "reelProfileTabBar", null, Settings.REEL_PROFILE_TAB_BAR),
    REEL_LINK_TAB_BAR(FamilyNames.REEL_LINK_TAB_BAR, "reelLinkTabBar", null, Settings.REEL_LINK_TAB_BAR,
            Settings.REEL_SEARCH_TAB_BAR),
    REEL_ORIGIN(FamilyNames.REEL_ORIGIN, "reelOrigin", null, Settings.FIND_REEL_ORIGIN,
            Settings.FIND_REEL_ORIGIN_ON_TAP),
    STORY_DOWNLOAD(FamilyNames.STORY_DOWNLOAD, "storyDownload", null, Settings.DOWNLOAD_STORIES,
            Settings.DOWNLOAD_BUTTON_ON_STORIES, Settings.STORY_HIGHLIGHT_COVER, Settings.TEXT_BUTTON_ON_STORIES,
            Settings.STORY_COPY_TEXT_IN_MENU, Settings.STORY_LINKS_IN_MENU, Settings.STORY_SONG_SAVE),
    VIDEO_DOWNLOAD(FamilyNames.VIDEO_DOWNLOAD, "videoDownload", null, Settings.DOWNLOAD_VIDEOS, Settings.DOWNLOAD_PHOTOS,
            Settings.POST_DETAILS, Settings.POST_MENU_BLOCK, Settings.POST_MENU_SPEED, Settings.POST_MENU_COPY_TEXT,
            Settings.DOWNLOAD_SKIP_SAVED, Settings.VIEWING_HISTORY),
    TAP_TO_PLAY(FamilyNames.TAP_TO_PLAY, "tapToPlay", null, Settings.TAP_TO_PLAY),
    RESUME_LONG_VIDEOS(FamilyNames.RESUME_LONG_VIDEOS, "resumeLongVideos", null, Settings.RESUME_LONG_VIDEOS,
            Settings.RESUME_FEED_VIDEOS, Settings.RESUME_REELS),
    PLAYBACK_QUALITY(FamilyNames.PLAYBACK_QUALITY, "defaultPlaybackQuality", null,
            Settings.DEFAULT_PLAYBACK_QUALITY),
    DATA_SAVER(FamilyNames.DATA_SAVER, "dataSaver", null, Settings.DATA_SAVER),
    TRANSLATED_START(FamilyNames.TRANSLATED_START, "translatedStart", "the start-up fix for x86 devices"),
    PURE_BLACK(FamilyNames.PURE_BLACK, "pureBlack", "the pure black dark mode"),
    VERSION_CODE(FamilyNames.VERSION_CODE, "versionCode", "the raised version code");

    /** The name Morphe Manager lists the patch under. */
    public final String patchName;

    /** The {@link SettingsStatus} method the patch switches on. */
    final String statusMethod;

    /**
     * What of this patch stays in while HushGram is paused, in English, or null when a pause turns
     * all of it off. The English is also a key of {@link L10n}: the screen shows it translated, and
     * the report keeps it in English.
     */
    @Nullable
    public final String staysWhilePaused;

    /** The switches Pause turns off for this patch. Empty when it has none. */
    public final List<BooleanSetting> switches;

    /** The families a test says this build carries, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Set<PatchFamily> inBuildForTests;

    PatchFamily(String patchName, String statusMethod, @Nullable String staysWhilePaused,
                BooleanSetting... switches) {
        this.patchName = patchName;
        this.statusMethod = statusMethod;
        this.staysWhilePaused = staysWhilePaused;
        this.switches = Collections.unmodifiableList(Arrays.asList(switches));
    }

    /** Whether this patch was selected for this build. */
    public boolean inBuild() {
        Set<PatchFamily> forced = inBuildForTests;
        if (forced != null) return forced.contains(this);
        try {
            return Boolean.TRUE.equals(SettingsStatus.class.getMethod(statusMethod).invoke(null));
        } catch (ReflectiveOperationException | RuntimeException failure) {
            Logger.printException(() -> "Could not ask whether " + patchName + " is in this build", failure);
            return false;
        }
    }

    /** Whether a test says this build marks your own Following list, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean followingListMarkForTests;

    /**
     * Whether this build marks your own Following list. Show if a profile follows you goes in without
     * it when Instagram's follow list has moved, so its second switch isn't offered then.
     */
    public static boolean followingListMarkInBuild() {
        Boolean forced = followingListMarkForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(FRIENDSHIP_STATUS);
        return FRIENDSHIP_STATUS.inBuild() && SettingsStatus.followingListMark();
    }

    /** Whether a test says this build hides a profile's links, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean profileLinksForTests;

    /**
     * Whether this build hides the row of links on a profile. Hide profile banners goes in without it
     * when the header's links row has moved, so its switch isn't offered then.
     */
    public static boolean profileLinksInBuild() {
        Boolean forced = profileLinksForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(PROFILE_BANNERS);
        return PROFILE_BANNERS.inBuild() && SettingsStatus.profileLinks();
    }

    /** Whether a test says this build keeps Recent unfollowers, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean unfollowersForTests;

    /**
     * Whether this build keeps Recent unfollowers. It goes in only with the Following list switches,
     * and without them or when Instagram's follow list pager has moved, it isn't offered.
     */
    public static boolean unfollowersInBuild() {
        Boolean forced = unfollowersForTests;
        if (forced != null) return forced;
        if (!followingListMarkInBuild()) return false;
        return inBuildForTests != null || SettingsStatus.unfollowers();
    }

    /**
     * Whether this build keeps Block button on follow lists. It goes in with the Following list
     * switches' row hook, and only when the patch found Instagram's block sheet as well.
     */
    public static boolean followListBlockInBuild() {
        if (!followingListMarkInBuild()) return false;
        return inBuildForTests != null || followingListMarkForTests != null
                || app.hushgram.extension.instagram.profile.FollowListBlock.ready();
    }

    /** Whether a test says this build copies a commenter's username, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean commentAuthorForTests;

    /**
     * Whether this build copies a commenter's username. Copy comment goes in without it when the
     * comment menu's label or the comment's author have moved, so its second switch isn't offered then.
     */
    public static boolean commentAuthorInBuild() {
        Boolean forced = commentAuthorForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(COMMENT_COPY);
        return COMMENT_COPY.inBuild() && SettingsStatus.commentAuthor();
    }

    static volatile Boolean commentSendForTests;

    /**
     * Whether this build adds Send in a chat to a comment's menu (#1244). Copy comment goes in without
     * it when the menu's Share or the share sheet's arguments or message box have moved.
     */
    public static boolean commentSendInBuild() {
        Boolean forced = commentSendForTests;
        if (forced != null) return forced;
        if (!commentAuthorInBuild()) return false;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(COMMENT_COPY);
        return SettingsStatus.commentSend();
    }

    /** Whether a test says this build opens Messages on a left swipe, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean homeLeftSwipeForTests;

    /**
     * Whether this build opens Messages on a left swipe across Home. Stop swipe to create goes in
     * without it when the screens' touch dispatch has moved, so its second switch isn't offered then.
     */
    public static boolean homeLeftSwipeInBuild() {
        Boolean forced = homeLeftSwipeForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(SWIPE_TO_CREATE);
        return SWIPE_TO_CREATE.inBuild() && SettingsStatus.homeLeftSwipe();
    }

    /** Whether a test says this build replies with a comment's GIF, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean commentGifReplyForTests;

    /**
     * Whether this build replies with a comment's GIF. Save comment photo goes in without it when the
     * comment screen's Reply or its GIF send have moved, so its second switch isn't offered then.
     */
    public static boolean commentGifReplyInBuild() {
        Boolean forced = commentGifReplyForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(COMMENT_PHOTO);
        return COMMENT_PHOTO.inBuild() && SettingsStatus.commentGifReply();
    }

    /** Whether a test says this build sends saved GIFs as GIFs, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean commentGifPickForTests;

    /**
     * Whether a saved comment GIF picked from the gallery goes up as a GIF. It sends through the GIF
     * reply's send and takes the comment box's gallery pick, so its switch isn't offered without both.
     */
    public static boolean commentGifPickInBuild() {
        Boolean forced = commentGifPickForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(COMMENT_PHOTO);
        return COMMENT_PHOTO.inBuild() && SettingsStatus.commentGifReply() && SettingsStatus.commentGifPick();
    }

    /** Whether a test says this build shows a comment GIF's name, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean commentGifNameForTests;

    /**
     * Whether this build shows a comment GIF's name. It takes the GIF's title from Save comment photo
     * and its row and label from Copy username, so its switch isn't offered without both.
     */
    public static boolean commentGifNameInBuild() {
        Boolean forced = commentGifNameForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(COMMENT_PHOTO) && families.contains(COMMENT_COPY);
        return COMMENT_PHOTO.inBuild() && SettingsStatus.commentGifName() && commentAuthorInBuild();
    }

    /** Whether a test says this build keeps favorite comment GIFs, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean commentGifFavoritesForTests;

    /**
     * Whether this build keeps favorite comment GIFs (#931). They're sent through the GIF reply's
     * Reply and send and their rows and labels come from Copy username, so the switch isn't
     * offered without both.
     */
    public static boolean commentGifFavoritesInBuild() {
        Boolean forced = commentGifFavoritesForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(COMMENT_PHOTO) && families.contains(COMMENT_COPY);
        return COMMENT_PHOTO.inBuild() && SettingsStatus.commentGifReply() && commentAuthorInBuild();
    }

    /** Whether a test says this build hands favorite GIFs to Instagram's favorites, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean commentGifInstagramForTests;

    /**
     * Whether this build can put a favorite comment GIF in Instagram's own favorites too (#1136):
     * favorite comment GIFs are in it, and so are Instagram's save of a GIF to its favorites and the
     * GIF's id, username and sizes that save takes. Where favorite GIFs go isn't offered without it.
     */
    public static boolean commentGifInstagramInBuild() {
        Boolean forced = commentGifInstagramForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return commentGifFavoritesInBuild();
        return commentGifFavoritesInBuild() && SettingsStatus.commentGifInstagram();
    }

    /** Whether a test says this build puts the caption at the top of reel comments, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean reelCaptionInCommentsForTests;

    /**
     * Whether this build can start a reel's comments with its caption (#893). Hide captions goes in
     * without it when the comments sheet's arguments have moved, so that switch isn't offered then.
     */
    public static boolean reelCaptionInCommentsInBuild() {
        Boolean forced = reelCaptionInCommentsForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(HIDE_CAPTIONS);
        return HIDE_CAPTIONS.inBuild() && SettingsStatus.reelCaptionInComments();
    }

    /** Whether a test says this build opens captions on the post, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean captionInPlaceForTests;

    /**
     * Whether this build can open a feed caption on the post when you tap "more" (discussion #1168).
     * Expand captions goes in without it when the caption tap's method has moved, so that switch isn't
     * offered then.
     */
    public static boolean captionInPlaceInBuild() {
        Boolean forced = captionInPlaceForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(EXPAND_CAPTIONS);
        return EXPAND_CAPTIONS.inBuild() && SettingsStatus.captionInPlace();
    }

    /** Whether a test says this build opens captions on the reel, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean reelCaptionInPlaceForTests;

    /**
     * Whether this build can open a reel's caption on the reel when you tap "more" (discussion #1168).
     * Expand captions goes in without it when the reel caption tap's method has moved, so that switch
     * isn't offered then.
     */
    public static boolean reelCaptionInPlaceInBuild() {
        Boolean forced = reelCaptionInPlaceForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(EXPAND_CAPTIONS);
        return EXPAND_CAPTIONS.inBuild() && SettingsStatus.reelCaptionInPlace();
    }

    /** Whether a test says this build takes Reply off comments, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean commentReplyForTests;

    /**
     * Whether this build takes Reply off each comment in a post's or reel's comments. Hide comments
     * goes in without it when the line under a comment has moved, so that switch isn't offered then.
     */
    public static boolean commentReplyInBuild() {
        Boolean forced = commentReplyForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(HIDE_COMMENTS);
        return HIDE_COMMENTS.inBuild() && SettingsStatus.commentReply();
    }

    /** Whether a test says this build takes the heart off comments, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean commentLikesForTests;

    /**
     * Whether this build takes the heart and like count off each comment in a comment sheet. Hide
     * comments goes in without it when the comment row's like column has moved, so that switch isn't
     * offered then.
     */
    public static boolean commentLikesInBuild() {
        Boolean forced = commentLikesForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(HIDE_COMMENTS);
        return HIDE_COMMENTS.inBuild() && SettingsStatus.commentLikes();
    }

    /**
     * Whether this build can leave items out of the menu under a post held up from a grid (#603). Ask
     * before a like goes in without it when that menu has moved, so its list isn't offered then.
     */
    public static boolean peekItemsInBuild() {
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(ASK_BEFORE_LIKE);
        return ASK_BEFORE_LIKE.inBuild() && SettingsStatus.peekItems();
    }

    /**
     * Whether this build can put a sheet's loaded comments in order of their likes (#994). Search
     * comments goes in without it when the comment rows or the sheet's list of them have moved, so
     * that switch isn't offered then.
     */
    public static boolean commentSortInBuild() {
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(COMMENT_SEARCH);
        return COMMENT_SEARCH.inBuild() && SettingsStatus.commentSort();
    }

    /**
     * Whether this build can count your share of a sheet's loaded comments (#1053). Search comments
     * goes in without it when the sort's places, a comment's writer, the comments screens' session or
     * the posts Instagram keeps have moved, so that switch isn't offered then.
     */
    public static boolean commentOddsInBuild() {
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(COMMENT_SEARCH);
        return COMMENT_SEARCH.inBuild() && SettingsStatus.commentOdds();
    }

    /**
     * Whether this build can keep a reaction's push out of the shade (#1248). Group Instagram's
     * notifications goes in without it when Instagram's check of a push has moved, so that switch
     * isn't offered then.
     */
    public static boolean reactionPushesInBuild() {
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(NOTIFICATION_GROUPS);
        return NOTIFICATION_GROUPS.inBuild() && SettingsStatus.reactionPushes();
    }

    /**
     * Whether this build has Clear all on the Notifications page (#1291). Hide suggested people on profiles
     * goes in without it when the list builder, its rows' time or the page has moved, so that switch isn't
     * offered then.
     */
    public static boolean clearNotificationsInBuild() {
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(PROFILE_SUGGESTIONS);
        return PROFILE_SUGGESTIONS.inBuild() && SettingsStatus.clearNotifications();
    }

    /**
     * Whether this build saves a story with its song from the story editor (#1112). Download any story goes
     * in without it when the editor's save or its music stickers have moved, so that switch isn't offered then.
     */
    public static boolean storySongSaveInBuild() {
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(STORY_DOWNLOAD);
        return STORY_DOWNLOAD.inBuild() && SettingsStatus.storySongSave();
    }

    /** Whether a test says this build takes the AI label off comments, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean commentAiLabelForTests;

    /**
     * Whether this build takes the AI label off the line with a comment's name. Hide comments goes in
     * without it when that line's label has moved, so that switch isn't offered then.
     */
    public static boolean commentAiLabelInBuild() {
        Boolean forced = commentAiLabelForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(HIDE_COMMENTS);
        return HIDE_COMMENTS.inBuild() && SettingsStatus.commentAiLabel();
    }

    /** Whether a test says this build takes the (i) off comment sheets, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean commentAboutButtonForTests;

    /**
     * Whether this build takes the (i) off the row above a comment sheet's comments. Hide comments
     * goes in without it when that row has moved, so that switch isn't offered then.
     */
    public static boolean commentAboutButtonInBuild() {
        Boolean forced = commentAboutButtonForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(HIDE_COMMENTS);
        return HIDE_COMMENTS.inBuild() && SettingsStatus.commentAboutButton();
    }

    /** Whether a test says this build can leave the comments from Facebook row out, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean commentFacebookRowForTests;

    /**
     * Whether this build can leave the row opening a post's comments from Facebook out of its comments.
     * Hide comments goes in without it when the comment list's adds of that row have moved, so that
     * switch isn't offered then.
     */
    public static boolean commentFacebookRowInBuild() {
        Boolean forced = commentFacebookRowForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(HIDE_COMMENTS);
        return HIDE_COMMENTS.inBuild() && SettingsStatus.commentFacebookRow();
    }

    /** Whether a test says this build can hide Search's Recent row of story circles, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean searchRecentStoriesForTests;

    /**
     * Whether this build can hide Search's Recent row of story circles (#1014). Show all recent
     * searches goes in without it when the Recent group's flag has moved, so that switch isn't offered then.
     */
    public static boolean searchRecentStoriesInBuild() {
        Boolean forced = searchRecentStoriesForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(ALL_RECENT_SEARCHES);
        return ALL_RECENT_SEARCHES.inBuild() && SettingsStatus.searchRecentStories();
    }

    /** Whether a test says this build can put the date button on search results, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean searchDateButtonForTests;

    /**
     * Whether this build can put a calendar button on the top bar of search results (#898). Hide the
     * Explore grid goes in without it when that bar has moved, so the switch isn't offered then.
     */
    public static boolean searchDateButtonInBuild() {
        Boolean forced = searchDateButtonForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(EXPLORE_GRID);
        return EXPLORE_GRID.inBuild() && SettingsStatus.searchDateButton();
    }

    /** Whether a test says this build can put a replay button on ended videos, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean replayButtonForTests;

    /**
     * Whether this build can put a replay button on a video that played to its end (#1071). Stop
     * videos looping goes in without it when the player's end callback or its view getter has moved,
     * so the switch isn't offered then.
     */
    public static boolean replayButtonInBuild() {
        Boolean forced = replayButtonForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(STOP_LOOPING);
        return STOP_LOOPING.inBuild() && SettingsStatus.replayButton();
    }

    /** Whether a test says this build can put a speed button on feed videos, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean feedSpeedButtonForTests;

    /**
     * Whether this build can put a speed button on feed videos (#976). Hold for 2x on feed videos goes in without it
     * when the feed player's speed setter or its video has moved, so the switch isn't offered then.
     */
    public static boolean feedSpeedButtonInBuild() {
        Boolean forced = feedSpeedButtonForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(FEED_HOLD_FAST);
        return FEED_HOLD_FAST.inBuild() && SettingsStatus.feedSpeedButton();
    }

    /** Whether a test says this build can put Don't suggest in the reel menu, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean reelDontSuggestForTests;

    /**
     * Whether this build can put Don't suggest posts from this account in a reel's menu (#1077).
     * Download any reel goes in without it when the sheet that follows Not interested has moved, so
     * the switch isn't offered then.
     */
    public static boolean reelDontSuggestInBuild() {
        Boolean forced = reelDontSuggestForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(REEL_DOWNLOAD);
        return REEL_DOWNLOAD.inBuild() && SettingsStatus.reelDontSuggest();
    }

    /** Whether a test says this build can put View transcript in the reel menu, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean reelTranscriptForTests;

    /**
     * Whether this build can put View transcript in a reel's menu (#993). Download any reel goes in
     * without it when the player's loader of a caption file has moved, so the switch isn't offered then.
     */
    public static boolean reelTranscriptInBuild() {
        Boolean forced = reelTranscriptForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(REEL_DOWNLOAD);
        return REEL_DOWNLOAD.inBuild() && SettingsStatus.reelTranscript();
    }

    /** Whether a test says this build can offer Interested everywhere, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean interestedEverywhereForTests;

    /**
     * Whether this build can put Interested in every post's and reel's menu. Three-dot menu items goes
     * in without it when either menu's decision has moved, so that switch isn't offered then.
     */
    public static boolean interestedEverywhereInBuild() {
        Boolean forced = interestedEverywhereForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(MENU_ITEMS);
        return MENU_ITEMS.inBuild() && SettingsStatus.interestedEverywhere();
    }

    /** Whether a test says this build filters Home by a post's type, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean feedTypesForTests;

    /**
     * Whether this build filters Home by a post's type, whether you've liked it and who posted it.
     * Hide suggested posts goes in without it when Home's reads or a post's fields have moved, so
     * those switches and Hidden accounts aren't offered then.
     */
    public static boolean feedTypesInBuild() {
        Boolean forced = feedTypesForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(FEED_SUGGESTIONS);
        return FEED_SUGGESTIONS.inBuild() && SettingsStatus.feedTypes();
    }

    /** Whether a test says this build tells which feed Home asks for, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean favoritesSourceForTests;

    /**
     * Whether this build tells a page of Favorites from one of For you or Following, which Keep
     * hidden accounts in Favorites needs. Hide suggested posts goes in without it when the
     * parameters of Home's requests have moved, so that switch isn't offered then.
     */
    public static boolean favoritesSourceInBuild() {
        Boolean forced = favoritesSourceForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(FEED_SUGGESTIONS);
        return feedTypesInBuild() && SettingsStatus.favoritesSource();
    }

    /** Whether a test says this build reads an account's type, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean professionalForTests;

    /**
     * Whether this build reads whether a post's author is a business or creator account, which Hide
     * posts from business and creator accounts needs. Hide suggested posts goes in without it when
     * an account's type has moved, so that switch isn't offered then.
     */
    public static boolean professionalInBuild() {
        Boolean forced = professionalForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(FEED_SUGGESTIONS);
        return feedTypesInBuild() && SettingsStatus.feedProfessional();
    }

    /** Whether a test says this build reads when a post was posted, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean homePostAgeForTests;

    /**
     * Whether this build reads when a post was posted, which Hide older posts needs (#1047). Hide
     * suggested posts goes in without it when a post's taken_at has moved, so that switch isn't offered then.
     */
    public static boolean homePostAgeInBuild() {
        Boolean forced = homePostAgeForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(FEED_SUGGESTIONS);
        return feedTypesInBuild() && SettingsStatus.homePostAge();
    }

    /** Whether a test says this build mixes Following into For you, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean followingMixForTests;

    /**
     * Whether this build mixes posts from Following into For you. Start Home on Following goes in
     * without it when Home's paging has moved, so its Mix in Following switch isn't offered then.
     */
    public static boolean followingMixInBuild() {
        Boolean forced = followingMixForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(FOLLOWING_FEED);
        return FOLLOWING_FEED.inBuild() && SettingsStatus.followingMix();
    }

    /** Whether a test says this build has Favorites from the tab bar, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean favoritesFeedForTests;

    /**
     * Whether this build keeps the tab bar on Favorites and opens it from a tab (#643). Start Home on
     * Following goes in without it when Home's feed switch or the tab bar has moved, so its rows
     * aren't offered then.
     */
    public static boolean favoritesFeedInBuild() {
        Boolean forced = favoritesFeedForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(FOLLOWING_FEED);
        return FOLLOWING_FEED.inBuild() && SettingsStatus.favoritesFeed();
    }

    /** Whether a test says this build hides the + in Saved, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean savedNewCollectionForTests;

    /**
     * Whether this build can leave the + for a new collection off Saved's top bar (#762). Saved on your
     * profile goes in without it when neither Saved screen's top bar matched, so its switch isn't
     * offered then.
     */
    public static boolean savedNewCollectionInBuild() {
        Boolean forced = savedNewCollectionForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(SAVED_ON_PROFILE);
        return SAVED_ON_PROFILE.inBuild() && SettingsStatus.savedNewCollection();
    }

    /** Whether a test says this build hides Saved's Reels tab, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean savedReelsTabForTests;

    /**
     * Whether this build can leave the Reels tab out of the tabbed Saved screen (#810). Saved on your
     * profile goes in without it when the tabbed screen's tab list didn't match, so its switch isn't
     * offered then.
     */
    public static boolean savedReelsTabInBuild() {
        Boolean forced = savedReelsTabForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(SAVED_ON_PROFILE);
        return SAVED_ON_PROFILE.inBuild() && SettingsStatus.savedReelsTab();
    }

    /** Whether a test says this build hides the Search tab's Saved, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean exploreSavedForTests;

    /**
     * Whether this build can leave the Saved bookmark off the top of the Search tab (#810). Saved on
     * your profile goes in without it when the Search tab's top bar didn't match, so its switch isn't
     * offered then.
     */
    public static boolean exploreSavedInBuild() {
        Boolean forced = exploreSavedForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(SAVED_ON_PROFILE);
        return SAVED_ON_PROFILE.inBuild() && SettingsStatus.exploreSaved();
    }

    /** Whether a test says this build can open Likes, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean likesShortcutForTests;

    /**
     * Whether this build can open the Likes screen from a row (#1030). Saved on your profile goes in
     * without it when the screen launch Instagram's Bloks links use didn't match, so its switch isn't
     * offered then.
     */
    public static boolean likesShortcutInBuild() {
        Boolean forced = likesShortcutForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(SAVED_ON_PROFILE);
        return SAVED_ON_PROFILE.inBuild() && SettingsStatus.likesShortcut();
    }

    /** Whether a test says this build can open the liked feed, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean likedFeedForTests;

    /**
     * Whether this build can open Instagram's liked feed from a row (#1120). Saved on your profile goes
     * in without it when the feed's maker, its arguments or its registry name didn't match, so its
     * switch isn't offered then.
     */
    public static boolean likedFeedInBuild() {
        Boolean forced = likedFeedForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(SAVED_ON_PROFILE);
        return SAVED_ON_PROFILE.inBuild() && SettingsStatus.likedFeed();
    }

    /** Whether a test says this build can put the unsave button on Saved's posts, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean savedTileUnsaveForTests;

    /**
     * Whether this build hands Saved's tiles to the unsave button (#1142). Saved on your profile goes in
     * without it when Instagram's save call or Saved's tile binds didn't match, so its switch isn't
     * offered then.
     */
    public static boolean savedTileUnsaveInBuild() {
        Boolean forced = savedTileUnsaveForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(SAVED_ON_PROFILE);
        return SAVED_ON_PROFILE.inBuild() && SettingsStatus.savedTileUnsave();
    }

    /** Whether a test says this build keeps the Reels tab's bars light, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean reelsLightBarsForTests;

    /**
     * Whether this build keeps the Reels tab's bars light (#1173). Full screen Reels and Home goes in without it
     * when Instagram's dark look for the window has moved, so its switch isn't offered then.
     */
    public static boolean reelsLightBarsInBuild() {
        Boolean forced = reelsLightBarsForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(FULL_SCREEN_BARS);
        return FULL_SCREEN_BARS.inBuild() && SettingsStatus.reelsLightBars();
    }

    /** Whether a test says this build changes a reel's hold speed with a slide, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean reelHoldSlideForTests;

    /**
     * Whether this build changes a reel's hold speed with a slide (#990). Keep the reel speed goes in
     * without it when the reel hold's handler has moved, so its switch isn't offered then.
     */
    public static boolean reelHoldSlideInBuild() {
        Boolean forced = reelHoldSlideForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(KEEP_REEL_SPEED);
        return KEEP_REEL_SPEED.inBuild() && SettingsStatus.reelHoldSlide();
    }

    /** Whether a test says this build keeps a reel's zoom after a lift, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean reelZoomStaysForTests;

    /**
     * Whether this build keeps a reel's zoom after the fingers lift (#1233). Pinch to zoom on Reels goes in
     * without it when the zoom's touch handler has moved, so its switch isn't offered then.
     */
    public static boolean reelZoomStaysInBuild() {
        Boolean forced = reelZoomStaysForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(REEL_ZOOM);
        return REEL_ZOOM.inBuild() && SettingsStatus.reelZoomStays();
    }

    /** Whether a test says this build orders a profile's loaded posts, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean loadedOrderForTests;

    /**
     * Whether this build puts a profile's loaded posts and reels in another order (#1096). Sort reels on
     * profiles goes in without it when either profile grid's list has moved, so its row isn't offered then.
     */
    public static boolean loadedOrderInBuild() {
        Boolean forced = loadedOrderForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(PROFILE_REEL_SORT);
        return PROFILE_REEL_SORT.inBuild() && SettingsStatus.profileLoadedOrder();
    }

    /** Whether a test says this build searches a profile's loaded posts, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean loadedSearchForTests;

    /**
     * Whether this build can search a profile's loaded posts (#1095). Sort reels on profiles goes in
     * without it when the profile's load more or the Reels tab's fetch has moved, and its row sits in the
     * profile menu Save profile picture fills, so it's offered only with both.
     */
    public static boolean loadedSearchInBuild() {
        Boolean forced = loadedSearchForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(PROFILE_REEL_SORT) && families.contains(PROFILE_PICTURE);
        return PROFILE_REEL_SORT.inBuild() && SettingsStatus.profileLoadedSearch() && PROFILE_PICTURE.inBuild();
    }

    /** Whether a test says this build searches Saved, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean savedSearchForTests;

    /**
     * Whether this build can search Saved's loaded posts (#1098). Sort reels on profiles goes in
     * without it when Saved's grid, its fetch or its options sheet has moved.
     */
    public static boolean savedSearchInBuild() {
        Boolean forced = savedSearchForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(PROFILE_REEL_SORT);
        return PROFILE_REEL_SORT.inBuild() && SettingsStatus.savedLoadedSearch();
    }

    /** Whether a test says this build zooms view once photos, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean viewOnceZoomForTests;

    /**
     * Whether this build zooms a view once photo with two fingers (#1132). Mark one-time photos and videos
     * goes in without it when the activity's touch dispatch has moved, so its switch isn't offered then.
     */
    public static boolean viewOnceZoomInBuild() {
        Boolean forced = viewOnceZoomForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(VIEW_ONCE_MARK);
        return VIEW_ONCE_MARK.inBuild() && SettingsStatus.viewOnceZoom();
    }

    /** Whether a test says this build plays a held video story at 2x, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean storyHoldSpeedForTests;

    /**
     * Whether this build can play a held video story at 2x (#967). Speed button on stories goes in
     * without it when the story viewer's hold handler has moved, so its switch isn't offered then.
     */
    public static boolean storyHoldSpeedInBuild() {
        Boolean forced = storyHoldSpeedForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(STORY_SPEED);
        return STORY_SPEED.inBuild() && SettingsStatus.storyHoldSpeed();
    }

    /** Whether a test says this build can put a story's time above the name, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean storyTimeAboveNameForTests;

    /**
     * Whether this build can put a story's time above the name (#1052). Show a story's exact time goes
     * in without it when the story header's views or its config have moved, so its switch isn't
     * offered then.
     */
    public static boolean storyTimeAboveNameInBuild() {
        Boolean forced = storyTimeAboveNameForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(STORY_TIME);
        return STORY_TIME.inBuild() && SettingsStatus.storyTimeAboveName();
    }

    /** Whether a test says this build can hide a shared post's picture, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean sharedPostAvatarForTests;

    /**
     * Whether this build can leave the picture off a post shared to your story (#1064). iOS look for
     * shared posts goes in without it when the sticker's picture draws have moved, so its switch isn't
     * offered then.
     */
    public static boolean sharedPostAvatarInBuild() {
        Boolean forced = sharedPostAvatarForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(SHARED_POST_LOOK);
        return SHARED_POST_LOOK.inBuild() && SettingsStatus.sharedPostAvatar();
    }

    /** Whether a test says this build reads a reel's muted flag, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean trayMutedForTests;

    /**
     * Whether this build can tell a muted account's stories in the tray (#977). Hide suggested
     * stories goes in without it when the reel's muted flag has moved, so its switch isn't offered then.
     */
    public static boolean trayMutedInBuild() {
        Boolean forced = trayMutedForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(STORIES_TRAY);
        return STORIES_TRAY.inBuild() && SettingsStatus.trayMuted();
    }

    /** Whether a test says this build reads a story owner's account type, instead of asking {@link SettingsStatus}. */
    @Nullable
    static volatile Boolean trayPagesForTests;

    /**
     * Whether this build can tell a business or creator account's stories in the tray (#940). Hide
     * suggested stories goes in without it when the owner's account type has moved, so its switch
     * isn't offered then.
     */
    public static boolean trayPagesInBuild() {
        Boolean forced = trayPagesForTests;
        if (forced != null) return forced;
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(STORIES_TRAY);
        return STORIES_TRAY.inBuild() && SettingsStatus.trayPages();
    }

    /** Whether this build's Saved bookmark opens the tabbed Saved on All, instead of the collections grid. */
    public static boolean savedOnAllInBuild() {
        Set<PatchFamily> families = inBuildForTests;
        if (families != null) return families.contains(SAVED_ON_PROFILE);
        return SAVED_ON_PROFILE.inBuild() && SettingsStatus.savedOnAll();
    }

    /** The families this build carries, in declaration order. */
    public static Set<PatchFamily> inThisBuild() {
        Set<PatchFamily> found = EnumSet.noneOf(PatchFamily.class);
        for (PatchFamily family : values()) {
            if (family.inBuild()) found.add(family);
        }
        return found;
    }

    /**
     * What of these families stays in while HushGram is paused, as a sentence in the phone's
     * language, or null when a pause turns every one of them off. Each item is followed by its
     * patch's name in brackets, the name Morphe Manager lists it under.
     */
    @Nullable
    static String staysWhilePausedSummary(Set<PatchFamily> inBuild) {
        List<String> parts = new ArrayList<>();
        for (PatchFamily family : values()) {
            if (inBuild.contains(family) && family.staysWhilePaused != null) {
                parts.add(L10n.t(family.staysWhilePaused) + " (" + L10n.isolate(family.patchName) + ")");
            }
        }
        if (parts.isEmpty()) return null;
        return L10n.capitalize(L10n.quantity(parts.size(),
                "%1$s. It was set when you patched, so Pause can't turn it off. To rule it out, patch again "
                        + "and leave out that patch.",
                "%1$s. They were set when you patched, so Pause can't turn them off. To rule one out, patch "
                        + "again and leave out the patch in brackets after it.",
                L10n.join(parts)));
    }

    /**
     * One line per family in this build, saying whether a switch runs it, what the switch is set
     * to and what stays in while paused, then the families this build doesn't carry.
     */
    static List<String> reportLines(Set<PatchFamily> inBuild, boolean paused) {
        List<String> lines = new ArrayList<>();
        List<String> absent = new ArrayList<>();
        for (PatchFamily family : values()) {
            if (inBuild.contains(family)) {
                lines.add(family.reportLine(paused));
                for (String part : missingParts(family)) lines.add("  " + part);
                if (family == VERSION_CODE) lines.add("  " + VersionCode.reportLine());
                if (family == GMS_CORE_SUPPORT) lines.add("  " + MicroG.reportLine());
                if (family == EMOJI_STYLE) lines.add("  " + EmojiFonts.reportLine());
                if (family == SANITIZE_SHARING_LINKS || family == TRANSLATED_START) {
                    try {
                        String encoded = (String) SettingsStatus.class.getMethod(family.statusMethod + "Coverage").invoke(null);
                        lines.add("  " + coverageLine(encoded));
                    } catch (ReflectiveOperationException | RuntimeException failure) {
                        lines.add("  patch target coverage unavailable");
                    }
                }
            }
            else absent.add(family.patchName);
        }
        for (RegisteredFamily family : RegisteredFamily.all()) {
            if (family.inBuild()) lines.add(registeredLine(family, paused));
            else absent.add(family.patchName);
        }
        if (!absent.isEmpty()) lines.add("not in this build: " + String.join(", ", absent));
        return lines;
    }

    /** [family]'s report line, written as an enum family with the same switches and no choice gets its. */
    static String registeredLine(RegisteredFamily family, boolean paused) {
        StringBuilder line = new StringBuilder(family.patchName).append(": ");
        boolean anyOn = false;
        boolean othersOn = false;
        for (BooleanSetting setting : family.switches) {
            boolean acts = setting.savedValue() && reachable(setting);
            anyOn |= acts;
            othersOn |= acts && setting != family.switches.get(0);
        }
        boolean throughOthers = othersOn && !family.switches.get(0).savedValue();
        return switchesPart(line, family.switches, paused, anyOn, throughOthers, "", null);
    }

    /**
     * What of [family] went in without its anchor when you patched, a sentence each in English, as the
     * report and Patch health's copy write them. Empty when all of it went in.
     */
    static List<String> missingParts(PatchFamily family) {
        List<String> parts = new ArrayList<>();
        if (family == FEED_SUGGESTIONS && !feedTypesInBuild()) {
            parts.add("Hide videos, Hide photos, Hide carousels, Hide posts you've liked, Hide posts from business "
                    + "and creator accounts and Hidden accounts: not in this build (Home's feed or a post's details didn't match)");
        } else if (family == FEED_SUGGESTIONS) {
            if (!favoritesSourceInBuild()) {
                parts.add("Keep hidden accounts in Favorites: not in this build (Home's requests didn't match)");
            }
            if (!professionalInBuild()) {
                parts.add("Hide posts from business and creator accounts: not in this build (an account's type didn't match)");
            }
            if (!homePostAgeInBuild()) {
                parts.add("Hide older posts: not in this build (a post's date didn't match)");
            }
        }
        if (family == EXPAND_CAPTIONS && !captionInPlaceInBuild()) {
            parts.add("Open captions on the post: not in this build (the caption tap didn't match)");
        }
        if (family == EXPAND_CAPTIONS && !reelCaptionInPlaceInBuild()) {
            parts.add("Open captions on the reel: not in this build (the reel caption tap didn't match)");
        }
        if (family == HIDE_CAPTIONS && !reelCaptionInCommentsInBuild()) {
            parts.add("Caption at the top of reel comments: not in this build (the comments sheet's arguments didn't match)");
        }
        if (family == COMMENT_COPY && !commentAuthorInBuild()) {
            parts.add("Copy the commenter's username: not in this build (the comment menu's label or the comment's author didn't match)");
            parts.add("View the commenter's profile and Translate from a comment's menu: not in this build "
                    + "(the comment menu's label or the comment's author didn't match)");
            parts.add("Save comments: not in this build (the comment menu's label or the comment's author didn't match)");
        } else if (family == COMMENT_COPY && !commentSendInBuild()) {
            parts.add("Send a comment in a chat: not in this build (the comment menu's Share or the share sheet didn't match)");
        }
        if (family == ASK_BEFORE_LIKE && !peekItemsInBuild()) {
            parts.add("Items when you hold a grid post: not in this build (the menu of a post held up from a grid didn't match)");
        }
        if (family == PROFILE_SUGGESTIONS && !clearNotificationsInBuild()) {
            parts.add("Clear all button in notifications: not in this build (the notifications' list builder or page didn't match)");
        }
        if (family == STORY_DOWNLOAD && !storySongSaveInBuild()) {
            parts.add("Save stories with their song: not in this build (the story editor's save or its music sticker didn't match)");
        }
        if (family == NOTIFICATION_GROUPS && !reactionPushesInBuild()) {
            parts.add("Mute reaction notifications: not in this build (Instagram's check of a push didn't match)");
        }
        if (family == COMMENT_SEARCH && !commentSortInBuild()) {
            parts.add("Sort comments by likes: not in this build (the comment rows or the comments list didn't match)");
        }
        if (family == COMMENT_SEARCH && !commentOddsInBuild()) {
            parts.add("Giveaway odds: not in this build (the comment rows, the comment's writer or the post's count didn't match)");
        }
        if (family == HIDE_COMMENTS && !commentReplyInBuild()) {
            parts.add("Hide Reply on comments: not in this build (the line under a comment didn't match)");
        }
        if (family == HIDE_COMMENTS && !commentLikesInBuild()) {
            parts.add("Hide likes on comments: not in this build (the comment row's heart didn't match)");
        }
        if (family == HIDE_COMMENTS && !commentAiLabelInBuild()) {
            parts.add("Hide AI labels on comments: not in this build (the AI label on a comment's name line didn't match)");
        }
        if (family == HIDE_COMMENTS && !commentAboutButtonInBuild()) {
            parts.add("Hide the (i) button in comments: not in this build (the row above a sheet's comments didn't match)");
        }
        if (family == HIDE_COMMENTS && !commentFacebookRowInBuild()) {
            parts.add("Hide comments from Facebook: not in this build (the comment list's row from Facebook didn't match)");
        }
        if (family == EXPLORE_GRID && !searchDateButtonInBuild()) {
            parts.add("Date button on search results: not in this build (the top bar of search results didn't match)");
        }
        if (family == STOP_LOOPING && !replayButtonInBuild()) {
            parts.add("Replay button at the end: not in this build (the player's end callback or its view didn't match)");
        }
        if (family == FEED_HOLD_FAST && !feedSpeedButtonInBuild()) {
            parts.add("Speed button on feed videos: not in this build (the feed player's speed setter or its video didn't match)");
        }
        if (family == REEL_DOWNLOAD && !reelDontSuggestInBuild()) {
            parts.add("Don't suggest in the reel menu: not in this build (the sheet after Not interested didn't match)");
        }
        if (family == REEL_DOWNLOAD && !reelTranscriptInBuild()) {
            parts.add("Transcript in the reel menu: not in this build (the player's loader of a caption file didn't match)");
        }
        if (family == ALL_RECENT_SEARCHES && !searchRecentStoriesInBuild()) {
            parts.add("Hide Recent stories in Search: not in this build (the Recent group's row-of-circles flag didn't match)");
        }
        if (family == MENU_ITEMS && !interestedEverywhereInBuild()) {
            parts.add("Interested on every post and reel: not in this build (the reel menu's follow test or the post menu's flags didn't match)");
        }
        if (family == FOLLOWING_FEED && !followingMixInBuild()) {
            parts.add("Mix in Following: not in this build (Home's paging didn't match)");
        }
        if (family == SAVED_ON_PROFILE && !savedOnAllInBuild()) {
            parts.add("Open Saved on All: not in this build (the Saved link's screen didn't match), so the bookmark opens the collections grid");
        }
        if (family == SAVED_ON_PROFILE && !savedNewCollectionInBuild()) {
            parts.add("Hide the New collection button: not in this build (neither Saved screen's top bar matched)");
        }
        if (family == SAVED_ON_PROFILE && !savedReelsTabInBuild()) {
            parts.add("Hide the Reels tab in Saved: not in this build (Saved's tab list didn't match)");
        }
        if (family == SAVED_ON_PROFILE && !exploreSavedInBuild()) {
            parts.add("Hide Saved on the Search tab: not in this build (the Search tab's top bar didn't match)");
        }
        if (family == SAVED_ON_PROFILE && !likesShortcutInBuild()) {
            parts.add("Likes in the profile menu: not in this build (the launch Bloks links use didn't match)");
        }
        if (family == SAVED_ON_PROFILE && !likedFeedInBuild()) {
            parts.add("Likes feed in the profile menu: not in this build (Instagram's liked feed didn't match)");
        }
        if (family == SAVED_ON_PROFILE && !savedTileUnsaveInBuild()) {
            parts.add("Unsave button in Saved: not in this build (the save call or Saved's tile binds didn't match)");
        }
        if (family == FOLLOWING_FEED && !favoritesFeedInBuild()) {
            parts.add("Favorites from the tab bar: not in this build (Home's feed switch or the tab bar didn't match)");
        }
        if (family == SWIPE_TO_CREATE && !homeLeftSwipeInBuild()) {
            parts.add("Swipe left for Messages: not in this build (the screens' touch dispatch didn't match)");
        }
        if (family == COMMENT_PHOTO && !commentGifReplyInBuild()) {
            parts.add("Reply with a comment's GIF: not in this build (the comment screen's Reply or GIF send didn't match)");
        }
        if (family == COMMENT_PHOTO && !commentGifNameInBuild()) {
            parts.add("Show a comment GIF's name: not in this build (the GIF's title or Copy username's row didn't match)");
        }
        if (family == COMMENT_PHOTO && !commentGifPickInBuild()) {
            parts.add("Send saved GIFs as GIFs: not in this build (the GIF send or the comment box's gallery pick didn't match)");
        }
        if (family == COMMENT_PHOTO && !commentGifFavoritesInBuild()) {
            parts.add("Favorite comment GIFs: not in this build (the comment screen's Reply or GIF send, or Copy username's row, didn't match)");
        } else if (family == COMMENT_PHOTO && !commentGifInstagramInBuild()) {
            parts.add("Where favorite GIFs go: HushGram's list only in this build (Instagram's GIF favorite save or the GIF's id, username or sizes didn't match)");
        }
        if (family == PROFILE_BANNERS && !profileLinksInBuild()) {
            parts.add("Hide links: not in this build (the profile header's links row didn't match)");
        }
        if (family == FULL_SCREEN_BARS && !reelsLightBarsInBuild()) {
            parts.add("Light bars on Reels: not in this build (Instagram's dark look for the window didn't match)");
        }
        if (family == PROFILE_REEL_SORT && !loadedOrderInBuild()) {
            parts.add("Order of loaded posts on profiles: not in this build (a profile grid's list didn't match)");
        }
        if (family == PROFILE_REEL_SORT && !loadedSearchInBuild()) {
            parts.add("Search loaded posts: not in this build (a profile's load more or the profile menu didn't match)");
        }
        if (family == PROFILE_REEL_SORT && !savedSearchInBuild()) {
            parts.add("Search in Saved: not in this build (Saved's grid, its loads or its options didn't match)");
        }
        if (family == VIEW_ONCE_MARK && !viewOnceZoomInBuild()) {
            parts.add("Zoom view once photos: not in this build (the activity's touch dispatch didn't match)");
        }
        if (family == REEL_ZOOM && !reelZoomStaysInBuild()) {
            parts.add("Keep the zoom: not in this build (the zoom's touch handler didn't match)");
        }
        if (family == KEEP_REEL_SPEED && !reelHoldSlideInBuild()) {
            parts.add("Slide to change the hold speed: not in this build (the reel hold's handler didn't match)");
        }
        if (family == STORY_TIME && !storyTimeAboveNameInBuild()) {
            parts.add("Time above the name: not in this build (the story header's name and time didn't match)");
        }
        if (family == SHARED_POST_LOOK && !sharedPostAvatarInBuild()) {
            parts.add("Hide the picture on shared posts: not in this build (the sticker's picture didn't match)");
        }
        if (family == STORY_SPEED && !storyHoldSpeedInBuild()) {
            parts.add("Hold for 2x on video stories: not in this build (the story viewer's hold didn't match)");
        }
        if (family == STORIES_TRAY && !trayMutedInBuild()) {
            parts.add("Hide stories you've muted: not in this build (the tray's muted flag didn't match)");
        }
        if (family == STORIES_TRAY && !trayPagesInBuild()) {
            parts.add("Hide stories from business and creator accounts: not in this build (a story owner's account type didn't match)");
        }
        if (family == FRIENDSHIP_STATUS && !followingListMarkInBuild()) {
            parts.add("Mark who doesn't follow you back: not in this build (Instagram's follow list didn't match)");
        } else if (family == FRIENDSHIP_STATUS && !unfollowersInBuild()) {
            parts.add("Recent unfollowers: not in this build (Instagram's follow list pager didn't match)");
        }
        return parts;
    }

    /** Coverage metadata that read back whole: how many targets the patch found, and which it didn't. */
    static final class Coverage {
        final int matched;
        final int expected;
        final List<String> missing;

        private Coverage(int matched, int expected, List<String> missing) {
            this.matched = matched;
            this.expected = expected;
            this.missing = missing;
        }
    }

    /** The same fixed-label metadata the fixture tools read from this APK's DEX, or null if it's malformed. */
    static Coverage coverage(String encoded) {
        if (encoded == null || encoded.isEmpty() || encoded.length() > 32768) return null;
        try {
            String[] parts = encoded.split("\\|", -1);
            if (parts.length != 5 || !parts[0].equals("1")) return null;
            int matched = Integer.parseInt(parts[1]);
            int expected = Integer.parseInt(parts[2]);
            List<String> targets = Arrays.asList(parts[3].split(",", -1));
            List<String> missing = parts[4].isEmpty() ? Collections.emptyList() : Arrays.asList(parts[4].split(",", -1));
            if (matched < 1 || expected < matched || expected > 256 || targets.size() != expected
                    || missing.size() != expected - matched || new HashSet<>(targets).size() != expected
                    || new HashSet<>(missing).size() != missing.size() || !targets.containsAll(missing)) {
                return null;
            }
            for (String label : targets) {
                if (!label.matches("[a-z][a-z0-9 -]{0,63}")) return null;
            }
            return new Coverage(matched, expected, missing);
        } catch (IllegalArgumentException failure) {
            return null;
        }
    }

    static String coverageLine(String encoded) {
        Coverage found = coverage(encoded);
        if (found == null) return "patch target coverage unavailable";
        return "patch targets matched " + found.matched + "/" + found.expected
                + (found.missing.isEmpty() ? " (complete)" : " (partial); missing: " + String.join(", ", found.missing))
                + ". Patch-time matches do not prove live endpoint suppression.";
    }

    /**
     * The sentence a privacy switch's row adds when this build has only part of what the patch works
     * on, so an on switch can't read as full protection (audit A03). Empty when it has all of it or
     * the metadata can't be read.
     */
    static String partialCoverageNote(String encoded) {
        Coverage found = coverage(encoded);
        if (found == null || found.missing.isEmpty()) return "";
        return L10n.f("On this Instagram build it covers %1$d of %2$d routes. The diagnostic report lists the rest.",
                found.matched, found.expected);
    }

    /**
     * "on", "on through its other switches", "disabled by its switch" or "disabled while paused", then
     * the saved switches.
     */
    private String reportLine(boolean paused) {
        StringBuilder line = new StringBuilder(patchName).append(": ");
        if (switches.isEmpty() && staysWhilePaused == null) {
            // A choice, not a switch: paused, it answers Instagram's own.
            line.append(paused ? "disabled while paused" : "a choice, not a switch");
            String chosen = choiceText();
            if (!chosen.isEmpty()) line.append(" (").append(chosen).append(')');
            return line.toString();
        }
        if (switches.isEmpty()) {
            return line.append("no switch, stays in while paused: ").append(staysWhilePaused).toString();
        }
        boolean anyOn = false;
        // One under a switch that's off does nothing, whatever it holds. Turn off double tap to like
        // acts only through the places under it, while every other switch with switches under it
        // acts on its own and those only change how.
        Set<Object> parents = new HashSet<>();
        if (this == DOUBLE_TAP_LIKE) {
            for (BooleanSetting setting : switches) parents.addAll(setting.getParentSettings());
        }
        boolean othersOn = false;
        for (BooleanSetting setting : switches) {
            boolean acts = setting.savedValue() && reachable(setting) && !parents.contains(setting);
            anyOn |= acts;
            othersOn |= acts && setting != switches.get(0);
        }
        // A family is named after its first switch, so with that one off and another acting, a bare "on"
        // read as the first switch being on (#979).
        boolean throughOthers = othersOn && !switches.get(0).savedValue();
        // What a tap on a reel does is a choice beside the switch, and a saved Pause or Mute counts as on.
        anyOn |= this == REEL_TAP_AND_VOLUME
                && Settings.REEL_TAP_CHOICE.savedValue() != app.hushgram.extension.instagram.reels.ReelTapChoice.DEFAULT;
        // Share sheet buttons picked to hide act with the group switch off (#252).
        anyOn |= this == SHARE_SHEET && !Settings.HIDDEN_SHARE_SHEET_BUTTONS.savedValue().trim().isEmpty();
        // Muted notification types act with the group switch off.
        anyOn |= this == NOTIFICATION_GROUPS && !Settings.MUTED_NOTIFICATION_CHANNELS.savedValue().trim().isEmpty();
        // Notification kinds picked to hide act with every switch of the family off (#756).
        anyOn |= this == PROFILE_SUGGESTIONS && !Settings.HIDDEN_NOTIFICATION_KINDS.savedValue().trim().isEmpty();
        // Tabs picked to lose their badge act with every switch of the family off.
        anyOn |= this == REELS_TAB && !Settings.HIDDEN_TAB_BADGES.savedValue().trim().isEmpty();
        // A picked tab bar acts with Docked tab bar off (#1134).
        anyOn |= this == TAB_BAR_LAYOUT
                && Settings.TAB_BAR_LAYOUT.savedValue() != app.hushgram.extension.instagram.reels.TabBarLayoutChoice.INSTAGRAM;
        // A chosen emoji pack or file draws with Google's style switch off (#946).
        anyOn |= this == EMOJI_STYLE && Settings.EMOJI_FONT.savedValue() != EmojiChoice.PHONE;
        return switchesPart(line, switches, paused, anyOn, throughOthers, choiceText(), staysWhilePaused);
    }

    /** The rest of a report line after the patch's name: how its switches stand, then any choice. */
    private static String switchesPart(StringBuilder line, List<BooleanSetting> switches, boolean paused, boolean anyOn,
                                       boolean throughOthers, String chosen, @Nullable String staysWhilePaused) {
        line.append(paused ? "disabled while paused (saved " : !anyOn ? "disabled by its switch ("
                : throughOthers ? "on through its other switches (" : "on (");
        for (int i = 0; i < switches.size(); i++) {
            if (i > 0) line.append(", ");
            BooleanSetting setting = switches.get(i);
            line.append(setting.key).append(setting.savedValue() ? "=on" : "=off");
        }
        if (!chosen.isEmpty()) line.append(", ").append(chosen);
        line.append(')');
        if (staysWhilePaused != null) line.append("; stays in while paused: ").append(staysWhilePaused);
        return line.toString();
    }

    /**
     * Whether a switch is reachable all the way up. {@code parent()} walks the chain itself now, but
     * a hand-written availability (Tab bar corners) may name a parent without asking whether that
     * parent is reachable, so the report still climbs the listed parents.
     */
    private static boolean reachable(Setting<?> setting) {
        if (!setting.isAvailable()) return false;
        List<Setting<?>> above = setting.getParentSettings();
        if (above.isEmpty()) return true;
        for (Setting<?> parent : above) {
            boolean on = !(parent instanceof BooleanSetting) || ((BooleanSetting) parent).savedValue();
            if (on && reachable(parent)) return true;
        }
        return false;
    }

    /**
     * The choices a report prints beside the switches, so it shows what a switch that's on picked
     * (#85 needed the playback quality and the report left it out).
     */
    List<Setting<?>> choices() {
        switch (this) {
            case FONT:
                return Arrays.asList(Settings.FONT, Settings.TEXT_SIZE);
            case EMOJI_STYLE:
                return Collections.singletonList(Settings.EMOJI_FONT);
            case EXPAND_CAPTIONS:
                // #771: the line counts picked, so a report shows why a caption cut where it did.
                return Arrays.asList(Settings.CAPTION_LINES, Settings.REEL_CAPTION_LINES);
            case FEED_HEADER_LINE:
                // #771: what each line under names loses, so a report shows why a label stayed.
                return Arrays.asList(Settings.FEED_HEADER_LINE_HIDDEN, Settings.REEL_HEADER_LINE_HIDDEN);
            case MESSAGE_BOX:
                return Collections.singletonList(Settings.HIDDEN_MESSAGE_BOX_BUTTONS);
            case MENU_ITEMS:
                return Arrays.asList(Settings.HIDDEN_MENU_ITEMS, Settings.MENU_ORDER);
            case COMMENT_COPY:
                return Collections.singletonList(Settings.HIDDEN_COMMENT_MENU_ITEMS);
            case ASK_BEFORE_LIKE:
                return Collections.singletonList(Settings.HIDDEN_PEEK_ITEMS);
            case NOTIFICATION_GROUPS:
                return Collections.singletonList(Settings.MUTED_NOTIFICATION_CHANNELS);
            case PROFILE_SUGGESTIONS:
                return Collections.singletonList(Settings.HIDDEN_NOTIFICATION_KINDS);
            case PROFILE_TABS:
                return Arrays.asList(Settings.HIDDEN_OWN_PROFILE_TABS, Settings.HIDDEN_PROFILE_TABS);
            case PLAYBACK_QUALITY:
                return Collections.singletonList(Settings.PLAYBACK_QUALITY);
            case SHARE_SHEET:
                return Collections.singletonList(Settings.HIDDEN_SHARE_SHEET_BUTTONS);
            case SETTINGS_ROWS:
                return Collections.singletonList(Settings.HIDDEN_SETTINGS_ROWS);
            case REEL_TAP_AND_VOLUME:
                return Collections.singletonList(Settings.REEL_TAP_CHOICE);
            case TAB_BAR_LAYOUT:
                return Collections.singletonList(Settings.TAB_BAR_LAYOUT);
            default:
                return Collections.emptyList();
        }
    }

    private String choiceText() {
        StringBuilder text = new StringBuilder();
        for (Setting<?> choice : choices()) {
            if (text.length() > 0) text.append(", ");
            text.append(choice.key).append('=').append(choice.savedValue());
        }
        return text.toString();
    }

    /**
     * Registers the [PATCHES], [SCREEN], [HOME TOP], [TAB BAR], [BACKGROUND WORK] and [FAILED SAVES] report sections,
     * and tells Hook status which families no pause reaches, so a paused export marks only the ones a switch runs.
     * Registering twice keeps one.
     */
    public static void registerDiagnostics() {
        LogBufferManager.registerReportSection(REPORT);
        LogBufferManager.registerReportSection(ScreenReport.SECTION);
        LogBufferManager.registerReportSection(HomeTopReport.SECTION);
        LogBufferManager.registerReportSection(GlassTabBar.TAB_BAR_SECTION);
        LogBufferManager.registerReportSection(BackgroundWork.SECTION);
        LogBufferManager.registerReportSection(FailedSaves.SECTION);
        for (PatchFamily family : values()) {
            if (family.switches.isEmpty() && family.staysWhilePaused != null) HookStatus.runsWhilePaused(family.patchName);
        }
    }

    /**
     * The first line of [PATCHES]: the key of each switch with the red ! that acts, in {@link MetaSees}'
     * order, or none (#1208, #1252). Keys only, no values, so a report sent after an account check
     * says what Meta could see in one place. A switch acts when it's on, everything above it is on and
     * its patch is in [inBuild]. A choice acts once it's off its first value, the one that sends
     * nothing (#1136), as Turn all of these off reads it.
     */
    static String metaSeesLine(Set<PatchFamily> inBuild, boolean paused) {
        List<String> on = new ArrayList<>();
        for (Setting<?> setting : MetaSees.SETTINGS) {
            boolean set = setting instanceof BooleanSetting ? ((BooleanSetting) setting).savedValue()
                    : !setting.defaultValue.equals(setting.savedValue());
            PatchFamily family = owning(setting);
            if (set && reachable(setting) && (family == null || inBuild.contains(family))) on.add(setting.key);
        }
        for (RegisteredFamily family : RegisteredFamily.all()) {
            for (Setting<?> setting : family.metaSees()) {
                boolean set = setting instanceof BooleanSetting ? ((BooleanSetting) setting).savedValue()
                        : !setting.defaultValue.equals(setting.savedValue());
                if (set && reachable(setting) && family.inBuild()) on.add(setting.key);
            }
        }
        String line = "red ! switches on: " + (on.isEmpty() ? "none" : String.join(", ", on));
        return paused && !on.isEmpty() ? line + " (disabled while paused)" : line;
    }

    /** The family whose switches hold [setting] or the nearest setting above it, or null when none does. */
    @Nullable
    private static PatchFamily owning(Setting<?> setting) {
        for (PatchFamily family : values()) {
            if (family.switches.contains(setting)) return family;
        }
        for (Setting<?> parent : setting.getParentSettings()) {
            PatchFamily found = owning(parent);
            if (found != null) return found;
        }
        return null;
    }

    /** The [PATCHES] section of the diagnostic report, the switches Meta can see first. */
    static final LogBufferManager.ReportSection REPORT = new LogBufferManager.ReportSection() {
        @Override
        public String title() {
            return "PATCHES";
        }

        @Override
        public List<String> lines() {
            Set<PatchFamily> inBuild = inThisBuild();
            boolean paused = HushgramPause.isPaused();
            List<String> lines = new ArrayList<>();
            lines.add(metaSeesLine(inBuild, paused));
            lines.addAll(reportLines(inBuild, paused));
            return lines;
        }
    };
}
