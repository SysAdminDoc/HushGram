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

import app.hushgram.extension.instagram.feed.OverlayLook;
import app.hushgram.extension.instagram.stories.StoryBarThickness;
import app.hushgram.extension.instagram.stories.StorySeekBarPosition;
import app.hushgram.extension.instagram.stories.StoryRingColor;
import app.hushgram.extension.instagram.stories.StoryRingSize;
import app.hushgram.extension.instagram.stories.StoryRingThickness;
import app.hushgram.extension.instagram.stories.TrayBadge;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.EnumSetting;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.LongSetting;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.StringSetting;

import java.util.Collections;
import java.util.List;

/**
 * Ghost mode and seen receipts, locks, chats and calls, asking before acting, what Home leaves out, the
 * stories tray and rings, the story seek bar and speed, and Following: part of {@link Settings}, which
 * extends this through the other parts, so every field here is still {@code Settings.X} to its callers. The
 * parts keep the order the fields had in Settings, so a full initialization constructs them in that order.
 */
@SuppressWarnings("unused")
public class PrivacyMessagesTraySettings extends EntryStoryVideoSettings {
    /**
     * The stories you watch, which Instagram posts to media/seen/ to put you on their viewer lists.
     * Held back, you stay off them. Replies and reactions still show you. Off to start.
     */
    public static final BooleanSetting VIEW_STORIES_ANONYMOUSLY =
            new BooleanSetting("hushgram_view_stories_anonymously", FALSE);

    /**
     * The usernames whose stories never put you on their viewer lists, one per line, with
     * {@link #VIEW_STORIES_ANONYMOUSLY} off (#1217): their views come out of each batch and are
     * dropped ({@link app.hushgram.extension.instagram.stories.StoryViewsHidden}). Nothing is
     * looked up. A value control, not a switch. Empty to start.
     */
    public static final StringSetting STORY_VIEWS_HIDDEN_FROM =
            new StringSetting("hushgram_story_views_hidden_from", "");

    /**
     * The accounts on {@link #SWITCHER_HIDDEN_ACCOUNTS} leave Instagram's account switchers
     * ({@link app.hushgram.extension.instagram.profile.SwitcherAccounts}, #1277). They stay signed
     * in. Read each time a switcher lists the accounts, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_SWITCHER_ACCOUNTS =
            new BooleanSetting("hushgram_hide_switcher_accounts", FALSE);

    /**
     * The usernames {@link #HIDE_SWITCHER_ACCOUNTS} keeps out, one per line. Its row asks the PIN or
     * the phone's lock before it opens, since it names them, and a backup leaves it out like the
     * hidden chats. Empty to start.
     */
    public static final StringSetting SWITCHER_HIDDEN_ACCOUNTS = new StringSetting(
            "hushgram_switcher_hidden_accounts", "", false, false, null, parent(HIDE_SWITCHER_ACCOUNTS));

    /** A separate opt-in for the direct visual-media receipt. Ordinary chat receipts stay native. */
    public static final BooleanSetting VIEW_DM_MEDIA_ANONYMOUSLY =
            new BooleanSetting("hushgram_view_dm_media_anonymously", FALSE);

    /**
     * A fix from the phone answers {@link #SPOOF_LOCATION_PLACE} wherever Instagram reads its
     * latitude, longitude or distance ({@link app.hushgram.extension.instagram.misc.SpoofLocation}).
     * Read at each read. Off to start.
     */
    public static final BooleanSetting SPOOF_LOCATION =
            new BooleanSetting("hushgram_spoof_location", FALSE);

    /**
     * The place a fix answers, as "latitude, longitude" in degrees. Empty or unreadable answers 0, 0
     * while {@link #SPOOF_LOCATION} is on, never the phone's place. A value control, not a switch.
     */
    public static final StringSetting SPOOF_LOCATION_PLACE =
            new StringSetting("hushgram_spoof_location_place", "", parent(SPOOF_LOCATION));

    /**
     * Instagram's requests go through {@link #APP_PROXY_SERVER}, inside Instagram only
     * ({@link app.hushgram.extension.instagram.misc.AppProxy}). Its network stack reads the proxy
     * as it starts, so a change waits for a restart. Off to start.
     */
    public static final BooleanSetting APP_PROXY =
            new BooleanSetting("hushgram_app_proxy", FALSE, true);

    /**
     * The HTTP proxy server, as host:port. Empty sends Instagram out directly even while
     * {@link #APP_PROXY} is on. A value control, not a switch.
     */
    public static final StringSetting APP_PROXY_SERVER =
            new StringSetting("hushgram_app_proxy_server", "", true, parent(APP_PROXY));

    /**
     * The setup screens asking to sync contacts and turn on location services stay closed when the
     * server sends them at start (#295, #329, #421, {@link app.hushgram.extension.instagram.misc.SetupPopups}).
     * Read each time a screen opens. Off to start.
     */
    public static final BooleanSetting SKIP_SETUP_POPUPS =
            new BooleanSetting("hushgram_skip_setup_popups", FALSE);

    /**
     * Instagram's reminder to review whether it can process your data for ads stays closed when one
     * of its routes would bring it up by itself (#331, {@link app.hushgram.extension.instagram.misc.AdDataReminder}).
     * Read each time a route runs. Off to start.
     */
    public static final BooleanSetting SKIP_AD_DATA_REMINDER =
            new BooleanSetting("hushgram_skip_ad_data_reminder", FALSE);

    /**
     * Instagram can't read where the photos and videos in your gallery were taken: its image loader
     * gets them with the location taken out, and a gallery item or a file's EXIF answers no place
     * (#628, {@link app.hushgram.extension.instagram.misc.PhotoLocations}). Read each time. Off to start.
     */
    public static final BooleanSetting KEEP_PHOTO_LOCATIONS =
            new BooleanSetting("hushgram_keep_photo_locations", FALSE);

    /**
     * Photo picker in the new post gallery's album menu opens Android's photo picker, so Instagram
     * gets only the item picked ({@link app.hushgram.extension.instagram.misc.SystemPhotoPicker}).
     * Android 13 and up. Read each time the menu opens. Off to start.
     */
    public static final BooleanSetting SYSTEM_PHOTO_PICKER =
            new BooleanSetting("hushgram_system_photo_picker", FALSE);

    /**
     * A search box above the blocked accounts in Instagram's settings, which finds them by user name
     * or name and loads the rest of the list while there are words in it (#731,
     * {@link app.hushgram.extension.instagram.misc.BlockedSearch}). Read each time. Off to start.
     */
    public static final BooleanSetting BLOCKED_SEARCH =
            new BooleanSetting("hushgram_blocked_search", FALSE);

    /**
     * The seen receipt a chat sends when you open it, the one that puts Seen under the other
     * person's message ({@link app.hushgram.extension.instagram.direct.ThreadSeen}). Read each time
     * Instagram goes to send one, so a change applies to the next receipt. Off to start.
     */
    public static final BooleanSetting READ_WITHOUT_SEEN_RECEIPT =
            new BooleanSetting("hushgram_read_without_seen_receipt", FALSE);

    /**
     * An eye in a chat's header, beside the call buttons, that gives that chat on that account a
     * seen receipt choice of its own: follow {@link #READ_WITHOUT_SEEN_RECEIPT}, hold, or send (#13).
     * The choices themselves stay in their own file, never in an export. Read each time a receipt
     * is held or a chat comes to the front, so a change applies to the next one. Off to start, and
     * off, every chat follows the switch whatever it chose.
     */
    public static final BooleanSetting SEEN_PER_CHAT =
            new BooleanSetting("hushgram_seen_per_chat", FALSE);

    /**
     * Under {@link #READ_WITHOUT_SEEN_RECEIPT}: a chat opened while its receipt is held stays unread
     * in your messages until Mark as read lets that receipt go (#184). Read each time Instagram
     * records a chat seen, so a change applies the next time a chat opens. On to start, so a held
     * chat doesn't read as seen on this phone either. Off, a chat opened while its receipt is held
     * stays read here until a newer message comes in, even after the inbox refreshes (#186).
     */
    public static final BooleanSetting KEEP_CHATS_UNREAD =
            new BooleanSetting("hushgram_keep_chats_unread", TRUE, parentsAny(READ_WITHOUT_SEEN_RECEIPT, SEEN_PER_CHAT));

    /**
     * Under {@link #READ_WITHOUT_SEEN_RECEIPT}: sending a message in a chat whose receipt was held
     * lets that receipt go, so the other person sees Seen when you answer (#365). Read each time a
     * message is sent, so a change applies to the next one. Off to start.
     */
    public static final BooleanSetting MARK_SEEN_ON_REPLY =
            new BooleanSetting("hushgram_mark_seen_on_reply", FALSE, parentsAny(READ_WITHOUT_SEEN_RECEIPT, SEEN_PER_CHAT));

    /**
     * Under {@link #READ_WITHOUT_SEEN_RECEIPT}: reacting to a message in a chat whose receipts are
     * held tells the other person you've seen up to that message, and no further (#772). Read each
     * time a reaction is sent, so a change applies to the next one. Off to start.
     */
    public static final BooleanSetting MARK_SEEN_ON_REACTION =
            new BooleanSetting("hushgram_mark_seen_on_reaction", FALSE, parentsAny(READ_WITHOUT_SEEN_RECEIPT, SEEN_PER_CHAT));

    /**
     * Under {@link #READ_WITHOUT_SEEN_RECEIPT}: a check mark in a chat's header, beside the call
     * buttons, while a receipt of that chat is held. Tapping it lets that receipt go, so the other
     * person sees Seen (#458). Read each time a chat comes to the front and each time a receipt is
     * held, so a change applies the next time a chat opens. On to start.
     */
    public static final BooleanSetting MARK_READ_IN_CHAT =
            new BooleanSetting("hushgram_mark_read_in_chat", TRUE, parentsAny(READ_WITHOUT_SEEN_RECEIPT, SEEN_PER_CHAT));

    /**
     * The typing indicator a chat shows the other person while you write
     * ({@link app.hushgram.extension.instagram.direct.TypingStatus}). Read each time you start
     * typing, so a change applies the next time. Off to start.
     */
    public static final BooleanSetting HIDE_TYPING = new BooleanSetting("hushgram_hide_typing", FALSE);

    /**
     * The Active status Instagram's presence service is sent while the app is in front
     * ({@link app.hushgram.extension.instagram.direct.ActiveStatus}). Read each time Instagram
     * writes your presence, which it does as the app opens and as it comes back to the front, so a
     * change shows from the next one. Off to start.
     */
    public static final BooleanSetting HIDE_ACTIVE_STATUS = new BooleanSetting("hushgram_hide_active_status", FALSE);

    /**
     * The exact time someone was last active in place of Instagram's "Active 3h ago", under their
     * name in your messages and in a chat's header
     * ({@link app.hushgram.extension.instagram.direct.LastActive}). Read each time Instagram writes
     * that text. Off to start.
     */
    public static final BooleanSetting SHOW_LAST_ACTIVE = new BooleanSetting("hushgram_show_last_active", FALSE);

    /**
     * Someone drops off Active now a minute after Instagram last saw them, as on the website,
     * instead of six and a half ({@link app.hushgram.extension.instagram.direct.ActiveNow}).
     * Instagram reads the limit once per process, so a change needs a restart. Off to start.
     */
    public static final BooleanSetting SHORT_ACTIVE_NOW = new BooleanSetting("hushgram_short_active_now", FALSE, true);

    /**
     * Your inbox and chats stay covered until the phone's lock says it's you, and message
     * notifications say only that a message came
     * ({@link app.hushgram.extension.instagram.direct.MessagesLock}). Off to start.
     */
    public static final BooleanSetting LOCK_MESSAGES = new BooleanSetting("hushgram_lock_messages", FALSE);

    /**
     * All of Instagram stays covered until the phone's lock says it's you, the messages too
     * ({@link app.hushgram.extension.instagram.direct.MessagesLock}). Off to start.
     */
    public static final BooleanSetting LOCK_APP = new BooleanSetting("hushgram_lock_app", FALSE);

    /**
     * Saved, its collections and its search stay covered until the phone's lock says it's you,
     * while the messages stay as Lock your messages leaves them
     * ({@link app.hushgram.extension.instagram.direct.MessagesLock}). Off to start.
     */
    public static final BooleanSetting LOCK_SAVED = new BooleanSetting("hushgram_lock_saved", FALSE);

    /**
     * Every chat you open asks again, and so does the inbox when you go back to it from a chat,
     * instead of one unlock opening everything until you leave Instagram
     * ({@link app.hushgram.extension.instagram.direct.MessagesLock}). Off to start.
     */
    public static final BooleanSetting LOCK_EACH_CHAT = new BooleanSetting("hushgram_lock_each_chat", FALSE);

    /**
     * How long after you leave Instagram the locks above lock again. It starts at right away,
     * which is what they did before the choice. It isn't a switch: the ones above are.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.direct.LockDelay> LOCK_AGAIN =
            new EnumSetting<>("hushgram_lock_again", app.hushgram.extension.instagram.direct.LockDelay.RIGHT_AWAY);

    /**
     * The chats that stay locked one at a time, each as the id of the account it was locked on, its
     * thread id and the name it had there ({@link app.hushgram.extension.instagram.direct.ChatLocks},
     * {@code ChatList}), a line for each. It isn't a switch, and a backup leaves it out, since the ids
     * are only good on this phone's accounts.
     */
    public static final StringSetting LOCKED_CHATS =
            new StringSetting("hushgram_locked_chats", "", false, false);

    /**
     * The Saved collections that stay locked one at a time (#678), each as the id of the account it
     * was locked on and the name its page shows
     * ({@link app.hushgram.extension.instagram.direct.CollectionLocks}), in the same lines as
     * {@link #LOCKED_CHATS}. It isn't a switch, and a backup leaves it out like the locked chats.
     */
    public static final StringSetting LOCKED_COLLECTIONS =
            new StringSetting("hushgram_locked_collections", "", false, false);

    /**
     * The ids Instagram gives the collections on {@link #LOCKED_COLLECTIONS}, each with its name
     * ({@link app.hushgram.extension.instagram.direct.LockedCollectionItems}), a line for each, so
     * Saved's grids know a locked collection's posts before its name has loaded. Only remembered, never
     * a switch, and a backup leaves it out like the list.
     */
    public static final StringSetting LOCKED_COLLECTION_IDS =
            new StringSetting("hushgram_locked_collection_ids", "", false, false);

    /**
     * The chats hidden one at a time ({@link app.hushgram.extension.instagram.direct.HiddenChats}),
     * in the same lines as {@link #LOCKED_CHATS}. A chat on the list is the switch. It isn't kept
     * while HushGram is paused, so a paused Instagram shows every chat again, and a backup leaves it
     * out like the locked chats.
     */
    public static final StringSetting HIDDEN_CHATS =
            new StringSetting("hushgram_hidden_chats", "", false, false);

    /**
     * The chats pinned to the top of the Messages inbox on this phone
     * ({@link app.hushgram.extension.instagram.direct.PinnedChats}, #345), in the same lines as
     * {@link #HIDDEN_CHATS}. A chat on the list is the switch, nothing is kept while HushGram is
     * paused, and a backup leaves it out like the hidden chats.
     */
    public static final StringSetting PINNED_CHATS =
            new StringSetting("hushgram_pinned_chats", "", false, false);

    /**
     * Two quick taps on Messages' button, on the tab bar or at the top of Home, show the hidden chats
     * by themselves in the inbox after the phone's lock or the PIN, and two more hide them again
     * ({@link app.hushgram.extension.instagram.direct.HiddenChatsTap}, #358, #661). It also puts Hide
     * chat and Unhide chat in a chat's long press menu
     * ({@link app.hushgram.extension.instagram.direct.HiddenChatsMenu}). Off to start.
     */
    public static final BooleanSetting DOUBLE_TAP_HIDDEN_CHATS =
            new BooleanSetting("hushgram_double_tap_hidden_chats", FALSE);

    /**
     * Groups of chats you name yourself, kept on the phone
     * ({@link app.hushgram.extension.instagram.direct.ChatGroups}, discussion #838): a chat's long
     * press menu files it in one, a chat in a group leaves the main inbox, and a long press on
     * Messages' button shows one group by itself. Off to start.
     */
    public static final BooleanSetting CHAT_GROUPS =
            new BooleanSetting("hushgram_chat_groups", FALSE);

    /**
     * The chats in {@link #CHAT_GROUPS}' groups, one line each. It isn't kept while HushGram is
     * paused, and a backup leaves it out like the hidden chats.
     */
    public static final StringSetting GROUPED_CHATS =
            new StringSetting("hushgram_grouped_chats", "", false, false);

    /**
     * What unlocks the messages: the phone's lock, a HushGram PIN
     * ({@link app.hushgram.extension.instagram.direct.PinLock}), or on Android 11 and up the
     * fingerprint or face alone. It isn't a switch, and a backup leaves it out, since a restored
     * choice of PIN would have no PIN behind it.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.direct.UnlockWith> UNLOCK_WITH =
            new EnumSetting<>("hushgram_unlock_with", app.hushgram.extension.instagram.direct.UnlockWith.PHONE_LOCK,
                    false, false);

    /**
     * The HushGram PIN as a salted hash, never the digits
     * ({@link app.hushgram.extension.instagram.direct.PinLock}). Empty until a PIN is set. A backup
     * leaves it out: a PIN never leaves the phone.
     */
    public static final StringSetting LOCK_PIN = new StringSetting("hushgram_lock_pin", "", false, false);

    /** Wrong PINs in a row, kept so a restart doesn't reset the count. Left out of a backup. */
    public static final LongSetting LOCK_PIN_MISSES = new LongSetting("hushgram_lock_pin_misses", 0L, false, false);

    /** When the wait after too many wrong PINs ends, in wall clock milliseconds. Left out of a backup. */
    public static final LongSetting LOCK_PIN_WAIT_UNTIL = new LongSetting("hushgram_lock_pin_wait_until", 0L, false, false);

    /**
     * When Ghost mode turned on for a while turns itself off again
     * ({@link app.hushgram.extension.instagram.settings.GhostMode#onFor}): the phone's start count, the
     * time since that start it began at, its length and its end on the wall clock, or empty with no timer.
     * Left out of a backup.
     */
    public static final StringSetting GHOST_MODE_UNTIL = new StringSetting("hushgram_ghost_mode_until", "", false, false);

    static {
        // The locks keep answering what you chose while HushGram is paused or in safe mode, so
        // neither one, nor the marker file that pauses it from outside, gets around them.
        Setting.keepWhenPaused(LOCK_MESSAGES, LOCK_APP, LOCK_SAVED, LOCK_EACH_CHAT, LOCK_AGAIN, LOCKED_CHATS,
                LOCKED_COLLECTIONS, LOCKED_COLLECTION_IDS, UNLOCK_WITH, LOCK_PIN, LOCK_PIN_MISSES, LOCK_PIN_WAIT_UNTIL);
    }

    /**
     * Lock these settings (#301): the hours a change waits for, or 0 while the lock is off
     * ({@link SettingsLock}). A backup leaves it out, so a settings file can't take the lock off.
     */
    public static final IntegerSetting SETTINGS_LOCK_HOURS =
            new IntegerSetting("hushgram_settings_lock_hours", 0, false, false);

    /**
     * When Ask to unlock was tapped, as "time of day,time since the phone started,phone starts", or
     * empty while nobody asked ({@link SettingsLock}). One value, so a wait never starts half
     * written. Left out of a backup.
     */
    public static final StringSetting SETTINGS_LOCK_ASKED =
            new StringSetting("hushgram_settings_lock_asked", "", false, false);

    /**
     * How the settings lock opens (discussion #1085): 0 the wait, 1 the phone's lock (fingerprint,
     * face, or its PIN, pattern or password), 2 the HushGram PIN ({@link SettingsLock}). The wait to
     * start. Left out of a backup.
     */
    public static final IntegerSetting SETTINGS_LOCK_UNLOCK =
            new IntegerSetting("hushgram_settings_lock_unlock", 0, false, false);

    static {
        // Pause HushGram and safe mode keep the lock, or pausing would be the way around it.
        Setting.keepWhenPaused(SETTINGS_LOCK_HOURS, SETTINGS_LOCK_ASKED, SETTINGS_LOCK_UNLOCK);
    }

    /**
     * Instagram doesn't notice your screenshots, so nobody's told you took one of a disappearing
     * photo or video ({@link app.hushgram.extension.instagram.direct.ScreenshotReports}). Off to start.
     */
    public static final BooleanSetting HIDE_SCREENSHOTS = new BooleanSetting("hushgram_hide_screenshots", FALSE);

    /**
     * Opening a Blend doesn't tell its chat you visited it
     * ({@link app.hushgram.extension.instagram.direct.BlendVisits}). Off to start.
     */
    public static final BooleanSetting HIDE_BLEND_VISITS = new BooleanSetting("hushgram_hide_blend_visits", FALSE);

    /**
     * Screenshots and screen recordings work wherever Instagram blocks them, like disappearing
     * photos and videos ({@link app.hushgram.extension.instagram.direct.ScreenshotBlock}). Off to start.
     */
    public static final BooleanSetting ALLOW_SCREENSHOTS = new BooleanSetting("hushgram_allow_screenshots", FALSE);

    /**
     * View once and replayable photos and videos stay in the chat like ones sent with Keep in chat
     * ({@link app.hushgram.extension.instagram.direct.KeepInChat}). Off to start.
     */
    public static final BooleanSetting KEEP_IN_CHAT = new BooleanSetting("hushgram_keep_in_chat", FALSE);

    /**
     * A view once photo or video in a chat gets a border and Instagram's own view once icon before
     * it's opened ({@link app.hushgram.extension.instagram.direct.ViewOnceMark}, #165). Only the
     * chat's drawing changes. Off to start.
     */
    public static final BooleanSetting MARK_VIEW_ONCE = new BooleanSetting("hushgram_mark_view_once", FALSE);

    /**
     * Zoom view once photos (#1132): two fingers zoom into a view once or replayable photo you opened,
     * one drags it and a tap lets it go back ({@link app.hushgram.extension.instagram.direct.ViewOnceZoom}).
     * Only the viewer's drawing changes. Read at each pinch, so no restart. Off to start.
     */
    public static final BooleanSetting ZOOM_VIEW_ONCE = new BooleanSetting("hushgram_zoom_view_once", FALSE);

    /**
     * Swiping up on a reel opened from a chat goes to the next reel shared in that chat, by
     * Instagram's own chat reels test ({@link app.hushgram.extension.instagram.direct.ChatReels}, #350).
     * Off to start.
     */
    public static final BooleanSetting SWIPE_CHAT_REELS = new BooleanSetting("hushgram_swipe_chat_reels", FALSE);

    /**
     * Reels opened from a chat end after the chat's own shared reels, with no suggested reels after
     * them ({@link app.hushgram.extension.instagram.direct.ChatReels#stop()}, #390). Off to start.
     */
    public static final BooleanSetting STOP_AFTER_CHAT_REELS = new BooleanSetting("hushgram_stop_after_chat_reels", FALSE);

    /**
     * Swiping through a chat's reels leaves out the reels you sent in that chat, so the chain is only
     * what the other person shared ({@link app.hushgram.extension.instagram.direct.ChatReels#received(Object)},
     * #460). A child of Swipe through a chat's reels. Off to start.
     */
    public static final BooleanSetting ONLY_RECEIVED_CHAT_REELS =
            new BooleanSetting("hushgram_only_received_chat_reels", FALSE, parent(SWIPE_CHAT_REELS));

    /**
     * While swiping through a chat's reels, a banner says when the other person sent a message after the
     * reel on screen, and a tap on it goes back to the chat at that message
     * ({@link app.hushgram.extension.instagram.direct.ChatReelsNotice}, #489). A child of Swipe through a
     * chat's reels. Off to start.
     */
    public static final BooleanSetting MESSAGES_AFTER_CHAT_REELS =
            new BooleanSetting("hushgram_messages_after_chat_reels", FALSE, parent(SWIPE_CHAT_REELS));

    /**
     * A reel shared in a chat stays closed when it's tapped, while photos, videos and shared posts still
     * open ({@link app.hushgram.extension.instagram.direct.ChatReels#mayOpen(Object)}, #810). Off to start.
     */
    public static final BooleanSetting BLOCK_CHAT_REELS = new BooleanSetting("hushgram_block_chat_reels", FALSE);

    /**
     * A photo or video opened from a chat pages up and down through the chat's other photos, videos and
     * shared posts, in chat order ({@link app.hushgram.extension.instagram.direct.ChatMediaWalk}, #350).
     * Off to start.
     */
    public static final BooleanSetting SWIPE_CHAT_MEDIA = new BooleanSetting("hushgram_swipe_chat_media", FALSE);

    /**
     * Long pressing a chat's name offers to jump to its first message or to a date, paging back
     * through the chat on its own ({@link app.hushgram.extension.instagram.direct.ChatPager}, #246).
     * Off to start.
     */
    public static final BooleanSetting JUMP_IN_CHAT = new BooleanSetting("hushgram_jump_in_chat", FALSE);

    /**
     * Preview in a chat's long press menu, which shows the chat's newest messages from what the
     * phone keeps, with a reply box, without opening the chat
     * ({@link app.hushgram.extension.instagram.direct.ChatPreview}, #477). Read each time the menu
     * opens. Off to start.
     */
    public static final BooleanSetting PREVIEW_CHATS = new BooleanSetting("hushgram_preview_chats", FALSE);

    /**
     * Long pressing a chat's name offers Export chat, which loads the whole chat and saves it as a
     * text file in Downloads, HushGram folder ({@link app.hushgram.extension.instagram.direct.ChatExport}, #247).
     * Off to start.
     */
    public static final BooleanSetting EXPORT_CHAT = new BooleanSetting("hushgram_export_chat", FALSE);

    /**
     * Holding a chat message with link buttons, the kind automated accounts send under a text or a
     * card, offers Copy link, which copies where a button goes without opening it
     * ({@link app.hushgram.extension.instagram.direct.ChatButtonLinks}, #852). Read each time a
     * message is held. Off to start.
     */
    public static final BooleanSetting COPY_CHAT_BUTTON_LINKS = new BooleanSetting("hushgram_copy_chat_button_links", FALSE);

    /**
     * A call started from a chat waits for a question first
     * ({@link app.hushgram.extension.instagram.direct.CallConfirm}). Off to start.
     */
    public static final BooleanSetting ASK_BEFORE_CALL = new BooleanSetting("hushgram_ask_before_call", FALSE);

    /**
     * A finished voice message waits for a question before it goes to the chat
     * ({@link app.hushgram.extension.instagram.direct.VoiceConfirm}). Off to start.
     */
    public static final BooleanSetting ASK_BEFORE_VOICE = new BooleanSetting("hushgram_ask_before_voice", FALSE);

    /**
     * The plus menu of a chat's message bar leaves off its Saved, AI images and Draw rows
     * ({@link app.hushgram.extension.instagram.direct.PlusMenu}, #448). Each off to start.
     */
    public static final BooleanSetting HIDE_PLUS_SAVED = new BooleanSetting("hushgram_hide_plus_saved", FALSE);
    public static final BooleanSetting HIDE_PLUS_AI_IMAGES = new BooleanSetting("hushgram_hide_plus_ai_images", FALSE);
    public static final BooleanSetting HIDE_PLUS_DRAW = new BooleanSetting("hushgram_hide_plus_draw", FALSE);

    /**
     * A chat's header shows the glass of the See-through top bar, and its buttons sit on glass discs
     * ({@link app.hushgram.extension.instagram.direct.GlassChat}, #449). Off to start.
     */
    public static final BooleanSetting GLASS_CHAT = new BooleanSetting("hushgram_glass_chat", FALSE);
    /**
     * With Glass in chats on, the chat's top bar takes the frosted glass too. Off leaves the top bar as
     * Instagram draws it while the round buttons and the message bar keep theirs (#670). On to start.
     */
    public static final BooleanSetting GLASS_CHAT_TOP_BAR =
            new BooleanSetting("hushgram_glass_chat_top_bar", TRUE, parent(GLASS_CHAT));
    /**
     * Under {@link #GLASS_CHAT_TOP_BAR}: how strong the tint of a chat's top bar glass is, in percent of the
     * look it has always had, from a slider (#688). Lower is clearer and shows more of the chat's theme. It
     * goes over the glass tab bar's Tint intensity, which every glass follows. Read as the glass draws, so a
     * change shows at once.
     */
    public static final IntegerSetting GLASS_CHAT_TOP_BAR_OPACITY =
            new IntegerSetting("hushgram_glass_chat_top_bar_opacity_percent", 100, false, parent(GLASS_CHAT_TOP_BAR))
                    .withRange(0, 150);
    /** Under {@link #GLASS_CHAT}: the same for a chat's message bar (#688). */
    public static final IntegerSetting GLASS_CHAT_BOX_OPACITY =
            new IntegerSetting("hushgram_glass_chat_box_opacity_percent", 100, false, parent(GLASS_CHAT))
                    .withRange(0, 150);
    /**
     * Under {@link #GLASS_CHAT}: a clear rim round a chat's message bar in place of its hairline, so the bar stands out
     * over a busy chat (D#966). Read as it draws. Off to start.
     */
    public static final BooleanSetting GLASS_CHAT_BOX_RIM =
            new BooleanSetting("hushgram_glass_chat_box_rim", FALSE, parent(GLASS_CHAT));
    /**
     * Under {@link #GLASS_CHAT}: the round glass behind a chat's top bar buttons. Off leaves a plain blur, the way
     * Instagram's own design draws it (#684). On to start.
     */
    public static final BooleanSetting GLASS_CHAT_BUTTONS =
            new BooleanSetting("hushgram_glass_chat_buttons", TRUE, parent(GLASS_CHAT));
    /**
     * Under {@link #GLASS_CHAT_TOP_BAR}: a soft shadow behind the chat's name and the line under it, so they stay
     * easy to read over the messages passing under the glass (#966). Off to start.
     */
    public static final BooleanSetting GLASS_CHAT_NAME_SHADOW =
            new BooleanSetting("hushgram_glass_chat_name_shadow", FALSE, parent(GLASS_CHAT_TOP_BAR));
    /**
     * Holding a message blurs the rest of the chat behind it and its reactions, with or without the glass
     * ({@link app.hushgram.extension.instagram.direct.HeldMessageBlur}, #684). Off to start.
     */
    public static final BooleanSetting HELD_MESSAGE_BLUR = new BooleanSetting("hushgram_held_message_blur", FALSE);
    /**
     * A picture or GIF of your own shows behind a chat's messages, with or without the glass
     * ({@link app.hushgram.extension.instagram.direct.ChatBackground}, #949). Off to start.
     */
    public static final BooleanSetting CHAT_BACKGROUND = new BooleanSetting("hushgram_chat_background", FALSE);
    /**
     * Under {@link #CHAT_BACKGROUND}: the name of the picture shown behind every chat's messages, empty
     * for none. Only the settings screen writes it, after the file's copy is in Instagram's files. A
     * settings file leaves it out: the picture can't travel in one.
     */
    public static final StringSetting CHAT_BACKGROUND_PICTURE =
            new StringSetting("hushgram_chat_background_picture", "", false, false, null, parent(CHAT_BACKGROUND));
    /**
     * Under {@link #CHAT_BACKGROUND}: the chats given a picture of their own, kept as the locked chats
     * are (each chat's account, thread id and name). A chat's own shows there in place of the one for
     * every chat. A settings file leaves it out with the pictures.
     */
    public static final StringSetting CHAT_BACKGROUND_CHATS =
            new StringSetting("hushgram_chat_background_chats", "", false, false, null, parent(CHAT_BACKGROUND));
    /** The Send message box on other people's stories takes the same glass, as a pill (#391). Off to start. */
    public static final BooleanSetting GLASS_STORY_REPLY_BOX = new BooleanSetting("hushgram_glass_story_reply_box", FALSE);
    /**
     * A chat's name and username sit in the middle of its top bar, or as near it as the call buttons leave
     * room for ({@link app.hushgram.extension.instagram.direct.CenterChatName}, #779). Off to start.
     */
    public static final BooleanSetting CENTER_CHAT_NAME = new BooleanSetting("hushgram_center_chat_name", FALSE);

    /** The message bar's gallery and microphone buttons move into the plus menu. Off to start. */
    public static final BooleanSetting MOVE_TO_PLUS_MENU = new BooleanSetting("hushgram_move_to_plus_menu", FALSE);

    /**
     * The buttons the message box of a chat leaves off, as the names of Instagram's button enum with
     * commas between ({@link app.hushgram.extension.instagram.direct.MessageBox}, #217): any of
     * GALLERY, STICKER and VOICE_MESSAGE. Nothing named is the start, so every button shows. The text
     * box and Send are never offered. Read each time Instagram shows or hides a button and when a
     * chat's message box is made, so a change shows the next time a chat opens.
     */
    public static final StringSetting HIDDEN_MESSAGE_BOX_BUTTONS =
            new StringSetting("hushgram_hidden_message_box_buttons", "");

    /**
     * The voice and video call buttons at the top of a chat are taken off the chat's header
     * ({@link app.hushgram.extension.instagram.direct.CallButtons}, #217). Off to start.
     */
    public static final BooleanSetting HIDE_CALL_BUTTONS = new BooleanSetting("hushgram_hide_call_buttons", FALSE);

    /**
     * The Blend buttons at the top of a chat are taken off the chat's header
     * ({@link app.hushgram.extension.instagram.direct.CallButtons}, #688). Off to start.
     */
    public static final BooleanSetting HIDE_CHAT_BLEND = new BooleanSetting("hushgram_hide_chat_blend", FALSE);

    /**
     * The back arrow at the top left of a chat is left out, and the picture and the name move into
     * its room ({@link app.hushgram.extension.instagram.direct.CallButtons}, #688). Swiping back and
     * the phone's back button still leave the chat. Read as a chat's header is made, so a change
     * shows the next time a chat opens. Off to start.
     */
    public static final BooleanSetting HIDE_CHAT_BACK_BUTTON = new BooleanSetting("hushgram_hide_chat_back_button", FALSE);

    /**
     * The buttons at the top of a chat that go into one three-dot menu, in the menu's order
     * ({@link app.hushgram.extension.instagram.direct.HeaderMenu}, #966): the names of
     * {@link app.hushgram.extension.instagram.direct.HeaderMenu#ACTIONS} with commas between. The rest
     * stay on the bar. Read as a chat's header is made, so a change shows the next time a chat opens.
     * Empty to start: every button stays on the bar.
     */
    public static final StringSetting CHAT_HEADER_MENU = new StringSetting("hushgram_chat_header_menu", "");

    /**
     * The banner reminding you to be respectful stays off the bottom of a chat
     * ({@link app.hushgram.extension.instagram.direct.KindnessReminder}, #588). Off to start.
     */
    public static final BooleanSetting HIDE_KINDNESS_REMINDER = new BooleanSetting("hushgram_hide_kindness_reminder", FALSE);

    /**
     * A GIF or sticker picked in the keyboard while writing in a chat goes to it: a GIF with a Tenor
     * or Giphy address as Instagram's own GIF message, anything else as a short video message, with
     * Instagram's send screen only when that can't be done
     * ({@link app.hushgram.extension.instagram.direct.KeyboardMedia}, #643).
     * Read each time the message box asks for the keyboard, so it needs no restart. Off to start.
     */
    public static final BooleanSetting KEYBOARD_MEDIA = new BooleanSetting("hushgram_keyboard_media", FALSE);

    /**
     * Who can ring your phone with an Instagram call
     * ({@link app.hushgram.extension.instagram.direct.CallBlocker}, #578). Everyone to start.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.direct.CallBlockMode> CALL_BLOCK_MODE =
            new EnumSetting<>("hushgram_call_block_mode", app.hushgram.extension.instagram.direct.CallBlockMode.EVERYONE);

    /**
     * The people {@link #CALL_BLOCK_MODE} reads, one to a line. A control, not a switch. Empty to
     * start, and only in use for the two choices that read a list.
     */
    public static final StringSetting CALL_BLOCK_ACCOUNTS =
            new StringSetting("hushgram_call_block_accounts", "", new Setting.Availability() {
                @Override public boolean isAvailable() {
                    return CALL_BLOCK_MODE.savedValue().usesList();
                }

                @Override public List<Setting<?>> getParentSettings() {
                    return Collections.singletonList(CALL_BLOCK_MODE);
                }
            });

    /**
     * A call {@link #CALL_BLOCK_MODE} keeps from ringing is declined too, through Instagram's own
     * Decline, instead of being left unanswered (#578). Off to start, and only in use for a choice
     * other than Everyone.
     */
    public static final BooleanSetting CALL_BLOCK_DECLINE =
            new BooleanSetting("hushgram_call_block_decline", FALSE, new Setting.Availability() {
                @Override public boolean isAvailable() {
                    return CALL_BLOCK_MODE.savedValue() != app.hushgram.extension.instagram.direct.CallBlockMode.EVERYONE;
                }

                @Override public List<Setting<?>> getParentSettings() {
                    return Collections.singletonList(CALL_BLOCK_MODE);
                }
            });

    /**
     * The Like button under a post, on a reel or beside a comment asks before it likes or unlikes
     * ({@link app.hushgram.extension.instagram.feed.LikeConfirm}). A double tap isn't asked about.
     * Off to start.
     */
    public static final BooleanSetting ASK_BEFORE_LIKE = new BooleanSetting("hushgram_ask_before_like", FALSE);

    /**
     * An answer on a story's or reel's quiz, slider or poll sticker asks before it goes
     * ({@link app.hushgram.extension.instagram.stories.StickerConfirm}). Off to start.
     */
    public static final BooleanSetting ASK_BEFORE_STICKER = new BooleanSetting("hushgram_ask_before_sticker", FALSE);

    /**
     * Pulling down to refresh a list asks before the list reloads
     * ({@link app.hushgram.extension.instagram.feed.RefreshConfirm}). Off to start.
     */
    public static final BooleanSetting ASK_BEFORE_REFRESH = new BooleanSetting("hushgram_ask_before_refresh", FALSE);

    /**
     * A Follow or Follow back button asks before it follows someone or sends them a request
     * ({@link app.hushgram.extension.instagram.profile.FollowConfirm}). Off to start (#631).
     */
    public static final BooleanSetting ASK_BEFORE_FOLLOW = new BooleanSetting("hushgram_ask_before_follow", FALSE);

    /**
     * A follow that would open Instagram's "Review this account before following" sheet follows at
     * once, as the sheet's Follow button would ({@link app.hushgram.extension.instagram.profile.FollowReview}).
     * Off to start (#867).
     */
    public static final BooleanSetting SKIP_FOLLOW_REVIEW = new BooleanSetting("hushgram_skip_follow_review", FALSE);

    /**
     * Keeps the follow requests a follow button shows as Requested, for the Sent follow requests page
     * ({@link app.hushgram.extension.instagram.profile.SentRequests}, #690). Read at each status, so no
     * restart. Off to start.
     */
    public static final BooleanSetting SENT_FOLLOW_REQUESTS = new BooleanSetting("hushgram_sent_follow_requests", FALSE);

    /**
     * Gives a chat's message notification Android's bubble on the chat's own shortcut
     * ({@link app.hushgram.extension.instagram.direct.ChatBubbles}, #747). Read for each push, so no
     * restart. Off to start.
     */
    public static final BooleanSetting CHAT_BUBBLES = new BooleanSetting("hushgram_chat_bubbles", FALSE);

    /**
     * Puts a Record button on the call screen that saves both sides of the call
     * ({@link app.hushgram.extension.instagram.download.CallRecorder}, #732). Read each time the call
     * screen shows, so no restart. Off to start.
     */
    public static final BooleanSetting CALL_RECORDER = new BooleanSetting("hushgram_record_calls", FALSE);

    /**
     * Changes how your voice sounds to the other person on a call
     * ({@link app.hushgram.extension.instagram.direct.VoiceChanger}, #733). Read when a call starts
     * recording, so it takes effect on the next call. Off to start.
     */
    public static final BooleanSetting VOICE_CHANGER = new BooleanSetting("hushgram_voice_changer", FALSE);

    /** The voice {@link #VOICE_CHANGER} gives you. Deeper to start. */
    public static final EnumSetting<app.hushgram.extension.instagram.direct.CallVoice> VOICE_CHANGER_VOICE =
            new EnumSetting<>("hushgram_voice_changer_voice", app.hushgram.extension.instagram.direct.CallVoice.DEEPER,
                    parent(VOICE_CHANGER));

    /**
     * Saving a post or reel shows the Saved message instead of the tray that asks you to start a
     * collection, which Instagram shows some accounts on every save (piko #2210,
     * {@link app.hushgram.extension.instagram.feed.SaveTray}). Off to start.
     */
    public static final BooleanSetting SKIP_COLLECTIONS_TRAY =
            new BooleanSetting("hushgram_skip_collections_tray", FALSE);

    /**
     * The Mark as seen button in the story viewer's header
     * ({@link app.hushgram.extension.instagram.stories.StorySeenButton}). Off to start. A story you
     * tap it on is sent as seen while the rest stay held back. Read each time a story is shown and
     * each time a batch of views goes to be sent.
     */
    public static final BooleanSetting MARK_STORIES_SEEN =
            new BooleanSetting("hushgram_mark_stories_seen", FALSE);

    /**
     * Under {@link #VIEW_STORIES_ANONYMOUSLY}: liking a story whose view is held back, replying to it
     * or sending it a quick reaction lets that story's view go first, as Mark as seen would, so the
     * like or reply doesn't come from someone Instagram never saw watch it
     * ({@link app.hushgram.extension.instagram.stories.StoryAnswerSeen}, #876). Read each time a
     * like, reply or reaction goes and each time a batch of views goes to be sent, so a change
     * applies to the next one. On to start, so turning on anonymous viewing never lets a like or reply
     * go from someone Instagram didn't see watch; it does nothing while views aren't held back.
     */
    public static final BooleanSetting MARK_STORY_SEEN_ON_LIKE_OR_REPLY =
            new BooleanSetting("hushgram_mark_story_seen_on_like_or_reply", TRUE, parent(VIEW_STORIES_ANONYMOUSLY));

    /**
     * Stories you watch while views are held back still turn gray on this phone
     * ({@link app.hushgram.extension.instagram.stories.StorySeenRings}). Off to start, so a watched
     * story keeps its colored ring and its place (#92). On, Instagram writes the story's seen time
     * on the phone as it would, and the view itself stays held back (#113). Read each time a story
     * is watched.
     */
    public static final BooleanSetting GRAY_OUT_WATCHED_STORIES =
            new BooleanSetting("hushgram_gray_out_watched_stories", FALSE);

    /**
     * Lives you watch don't list you as a viewer
     * ({@link app.hushgram.extension.instagram.stories.LiveSeen}). Off to start. Read before each
     * heartbeat a live you watch would send.
     */
    public static final BooleanSetting VIEW_LIVE_ANONYMOUSLY = new BooleanSetting("hushgram_view_live_anonymously", FALSE);

    /**
     * The Mark as seen button in the live viewer's header
     * ({@link app.hushgram.extension.instagram.stories.LiveSeenButton}, #412). Off to start. A live
     * you tap it on lists you as a viewer while the rest stay hidden. Read each time a live opens.
     */
    public static final BooleanSetting MARK_LIVE_SEEN = new BooleanSetting("hushgram_mark_live_seen", FALSE);

    /**
     * The rows of suggested reels between posts in the home feed, and the other feed units that
     * open the Reels viewer. A reel someone you follow posts is a post and stays. Off to start.
     */
    public static final BooleanSetting HIDE_FEED_REELS =
            new BooleanSetting("hushgram_hide_feed_reels", FALSE);

    /**
     * The rows in the home feed of accounts, shops and hashtags Instagram suggests you follow, and
     * its other units of suggestions.
     */
    public static final BooleanSetting HIDE_SUGGESTED_ACCOUNTS =
            new BooleanSetting("hushgram_hide_suggested_accounts", TRUE);

    /**
     * The single posts and reels in the home feed from accounts you don't follow, which Instagram
     * labels "Suggested for you" or "Suggested Reel".
     */
    public static final BooleanSetting HIDE_SUGGESTED_POSTS =
            new BooleanSetting("hushgram_hide_suggested_posts", TRUE);

    /**
     * Threads' units in the home feed: its posts, and the accounts, communities, live chats and game
     * threads it suggests.
     */
    public static final BooleanSetting HIDE_THREADS_POSTS =
            new BooleanSetting("hushgram_hide_threads_posts", TRUE);

    /** The surveys in the home feed that ask you to rate what you saw. */
    public static final BooleanSetting HIDE_FEED_SURVEYS =
            new BooleanSetting("hushgram_hide_feed_surveys", TRUE);

    /**
     * The rows of stories Instagram puts between posts in the home feed, like Expiring Stories, the
     * stories of accounts you follow that are about to run out (#557). Off to start.
     */
    public static final BooleanSetting HIDE_FEED_STORY_ROWS =
            new BooleanSetting("hushgram_hide_feed_story_rows", FALSE);

    /**
     * The "Are you interested in this post?" bubble with Not interested and Interested buttons that
     * Instagram adds under a post in Home's feed (#131). Left out, never answered. Off to start. Reels
     * have their own switch, {@link #HIDE_REEL_INTEREST}.
     */
    public static final BooleanSetting HIDE_FEED_INTEREST =
            new BooleanSetting("hushgram_hide_feed_interest", FALSE);

    /**
     * The Not interested and Interested buttons Instagram shows at the bottom of a reel, the question
     * Home asks in a bubble (#769). Left out, never answered. Off to start. Builds before this switch
     * hid them with {@link #HIDE_FEED_INTEREST}, so that switch carries over once
     * ({@link #carryOverReelInterest}).
     */
    public static final BooleanSetting HIDE_REEL_INTEREST =
            new BooleanSetting("hushgram_hide_reel_interest", FALSE);

    /** Saved once {@link #HIDE_FEED_INTEREST} has been carried over to {@link #HIDE_REEL_INTEREST}. */
    static final String REEL_INTEREST_CARRIED_KEY = "hushgram_reel_interest_carried";

    static {
        carryOverReelInterest();
    }

    /**
     * Once, in the main process: when Home's switch was on, the reels switch comes on too, so a reel's
     * buttons stay hidden for whoever hid them before Reels had a switch of its own. After that the two
     * are apart, and turning the reels switch off stays off. A second process can't save, so it leaves
     * this for the main one.
     */
    static void carryOverReelInterest() {
        if (!Utils.isMainProcess() || Setting.preferences.getBoolean(REEL_INTEREST_CARRIED_KEY, false)) return;
        try {
            if (HIDE_FEED_INTEREST.savedValue() && !HIDE_REEL_INTEREST.save(true)) return;
            Setting.preferences.saveBoolean(REEL_INTEREST_CARRIED_KEY, true);
        } catch (IllegalStateException failure) {
            Logger.printInfo(() -> "Could not carry Hide 'Are you interested?' over to Reels", failure);
        }
    }

    /** The rows of products and live shopping in the home feed. */
    public static final BooleanSetting HIDE_FEED_SHOPPING =
            new BooleanSetting("hushgram_hide_feed_shopping", TRUE);

    /**
     * The "You've seen the latest posts from accounts you follow" card Home puts after the followed
     * posts, folded away with its Older posts link (#307). A card at the top of Home, when there are
     * no new posts at all, stays. Off to start.
     */
    public static final BooleanSetting HIDE_CAUGHT_UP_CARD =
            new BooleanSetting("hushgram_hide_caught_up_card", FALSE);

    /**
     * The bar under a post asking you to join its account's broadcast channel
     * ({@link app.hushgram.extension.instagram.feed.ChannelJoinBar}, #625). The post stays. Off to start.
     */
    public static final BooleanSetting HIDE_CHANNEL_JOIN_BAR =
            new BooleanSetting("hushgram_hide_channel_join_bar", FALSE);

    /** Posts in Home that are one video, reels among them. Off until enabled. */
    public static final BooleanSetting HIDE_FEED_VIDEOS =
            new BooleanSetting("hushgram_hide_feed_videos", FALSE);

    /** Posts in Home that are one photo. Off until enabled. */
    public static final BooleanSetting HIDE_FEED_PHOTOS =
            new BooleanSetting("hushgram_hide_feed_photos", FALSE);

    /** Posts in Home with more than one photo or video. Off until enabled. */
    public static final BooleanSetting HIDE_FEED_CAROUSELS =
            new BooleanSetting("hushgram_hide_feed_carousels", FALSE);

    /** Posts in Home you've already liked, by the post's has_liked. Off until enabled. */
    public static final BooleanSetting HIDE_FEED_LIKED =
            new BooleanSetting("hushgram_hide_feed_liked", FALSE);

    /** Posts in Home from business and creator accounts, by the author's account type (#579). Off until enabled. */
    public static final BooleanSetting HIDE_FEED_PROFESSIONAL =
            new BooleanSetting("hushgram_hide_feed_professional", FALSE);

    /**
     * Hide older posts (#1047): Home and Following leave out a post posted more than
     * {@link #HOME_POST_MAX_DAYS} days ago, by its taken_at, in Home's own post filter. Ads stay as
     * Hide ads leaves them. Off until enabled.
     */
    public static final BooleanSetting HIDE_OLD_HOME_POSTS =
            new BooleanSetting("hushgram_hide_old_home_posts", FALSE);

    /** Under {@link #HIDE_OLD_HOME_POSTS}: how many days old a post can be, from a slider (#1047). Read at each post. */
    public static final IntegerSetting HOME_POST_MAX_DAYS =
            new IntegerSetting("hushgram_home_post_max_days", 7, false, parent(HIDE_OLD_HOME_POSTS))
                    .withRange(1, 30);

    /**
     * The accounts whose posts Home leaves out ({@link app.hushgram.extension.instagram.feed.HiddenAccounts}),
     * a line for each: the id of the signed-in account it was hidden for, a tab, and the username.
     * Empty to start. A name on the list is the switch. It reads empty while HushGram is paused, and
     * a backup leaves it out, since the ids are only good on this phone's accounts.
     */
    public static final StringSetting HIDDEN_ACCOUNTS =
            new StringSetting("hushgram_hidden_accounts", "", false, false);

    /**
     * Posts from {@link #HIDDEN_ACCOUNTS} still show in the Favorites feed, read from the paging
     * source of Home's request (#601). Off to start.
     */
    public static final BooleanSetting HIDDEN_IN_FAVORITES =
            new BooleanSetting("hushgram_hidden_in_favorites", FALSE);

    /**
     * Reels and videos from {@link #HIDDEN_ACCOUNTS} still show in Home, so the list takes out only
     * their photos and carousels (#1056). Off to start.
     */
    public static final BooleanSetting HIDDEN_KEEP_REELS =
            new BooleanSetting("hushgram_hidden_keep_reels", FALSE);

    /**
     * Photos and carousels from {@link #HIDDEN_ACCOUNTS} still show in Home, so the list takes out
     * only their reels and videos (#1056). Off to start.
     */
    public static final BooleanSetting HIDDEN_KEEP_POSTS =
            new BooleanSetting("hushgram_hidden_keep_posts", FALSE);

    /**
     * The id of the account Home was last set up for, so a restart that opens settings before Home
     * still shows that account's hidden accounts. Not a switch, and left out of a backup.
     */
    public static final StringSetting FEED_ACCOUNT =
            new StringSetting("hushgram_feed_account", "", false, false);

    /**
     * Every post in Home's feed, on purpose, leaving the stories row
     * ({@link app.hushgram.extension.instagram.feed.HomeFeed}). Read as each page arrives, so a
     * change shows on the next pull to refresh. Off to start.
     */
    public static final BooleanSetting HIDE_HOME_FEED =
            new BooleanSetting("hushgram_hide_home_feed", FALSE);

    /** Stories in the tray at the top of Home from accounts you don't follow, and accounts it suggests. */
    public static final BooleanSetting HIDE_SUGGESTED_STORIES =
            new BooleanSetting("hushgram_hide_suggested_stories", TRUE);

    /** Rewind cards in the stories tray at the top of Home, which bring back old highlights. Off to start. */
    public static final BooleanSetting HIDE_STORY_REWINDS =
            new BooleanSetting("hushgram_hide_story_rewinds", FALSE);

    /**
     * The memories, recaps, follow anniversaries and birthday cards Instagram makes for the stories
     * tray at the top of Home. Off to start.
     */
    public static final BooleanSetting HIDE_STORY_RECAPS =
            new BooleanSetting("hushgram_hide_story_recaps", FALSE);

    /**
     * Accounts that are live right now, left out of the stories tray at the top of Home as the tray's
     * response is read (#886). Off to start.
     */
    public static final BooleanSetting HIDE_TRAY_LIVE =
            new BooleanSetting("hushgram_hide_tray_live", FALSE);

    /**
     * Accounts whose stories you've all watched, left out of the stories tray at the top of Home and
     * the story viewer it opens ({@link app.hushgram.extension.instagram.stories.WatchedStories},
     * #940). Off to start. Read each time the tray hands out its reels.
     */
    public static final BooleanSetting HIDE_WATCHED_STORIES =
            new BooleanSetting("hushgram_hide_watched_stories", FALSE);

    /**
     * Accounts you've muted, left out of the stories tray at the top of Home and the story viewer it
     * opens ({@link app.hushgram.extension.instagram.stories.TrayAccounts}, #977). Off to start.
     */
    public static final BooleanSetting HIDE_MUTED_STORIES =
            new BooleanSetting("hushgram_hide_muted_stories", FALSE);

    /**
     * Business and creator accounts, left out of the stories tray at the top of Home and the story
     * viewer it opens ({@link app.hushgram.extension.instagram.stories.TrayAccounts}, #940). Off to start.
     */
    public static final BooleanSetting HIDE_PAGE_STORIES =
            new BooleanSetting("hushgram_hide_page_stories", FALSE);

    /**
     * Nothing in the stories tray at the top of Home loads: its items and the reels it fetches after
     * them are dropped as the tray's response is read. Off to start.
     */
    public static final BooleanSetting STOP_LOADING_STORIES =
            new BooleanSetting("hushgram_stop_loading_stories", FALSE);

    /** The whole row of stories at the top of Home, Your story included. Off until you turn it on. */
    public static final BooleanSetting HIDE_STORIES_TRAY =
            new BooleanSetting("hushgram_hide_stories_tray", FALSE);

    /**
     * The row of stories stays in the feed instead of floating over it when you come back to Home
     * mid-feed ({@link app.hushgram.extension.instagram.stories.StoriesTray#keepTrayOutOfOverlay}).
     * Off to start.
     */
    public static final BooleanSetting KEEP_TRAY_IN_FEED =
            new BooleanSetting("hushgram_keep_tray_in_feed", FALSE);

    /**
     * The Music for you card Instagram puts between stories in the viewer
     * ({@link app.hushgram.extension.instagram.stories.StoriesTray#musicCard}). Off to start.
     */
    public static final BooleanSetting HIDE_MUSIC_CARD =
            new BooleanSetting("hushgram_hide_music_card", FALSE);

    /**
     * The Suggested for you cards of accounts to follow between the stories you tap through: the
     * netegos {@link app.hushgram.extension.instagram.stories.StoriesTray#netego} leaves out and the
     * empty story state reel {@link app.hushgram.extension.instagram.stories.StoriesTray#filter}
     * drops. Off to start.
     */
    public static final BooleanSetting HIDE_STORY_SUGGESTIONS =
            new BooleanSetting("hushgram_hide_story_suggestions", FALSE);

    /**
     * The Add Yours cards between the stories you tap through, Popular Add Yours and Join a
     * trending Add Yours among them: the midcards
     * {@link app.hushgram.extension.instagram.stories.StoriesTray#midcard} and the netegos
     * {@link app.hushgram.extension.instagram.stories.StoriesTray#netego} leave out. Off to start.
     */
    public static final BooleanSetting HIDE_ADD_YOURS_CARDS =
            new BooleanSetting("hushgram_hide_add_yours_cards", FALSE);

    /**
     * The row of stories at the top of Home keeps only the stories {@link #TRAY_BADGE} names, by
     * the owner's verified badge ({@link app.hushgram.extension.instagram.stories.StoriesTray#filter},
     * #340). Your own story stays. Off to start, which is every story.
     */
    public static final BooleanSetting FILTER_TRAY_BY_BADGE =
            new BooleanSetting("hushgram_filter_tray_by_badge", FALSE);

    /** Under {@link #FILTER_TRAY_BY_BADGE}: which stories stay. Accounts without the badge to start. */
    public static final EnumSetting<TrayBadge> TRAY_BADGE =
            new EnumSetting<>("hushgram_tray_badge", TrayBadge.UNVERIFIED, parent(FILTER_TRAY_BY_BADGE));

    /**
     * The rings in the stories row at the top of Home are drawn at the size in
     * {@link #STORY_RING_SCALE}, and the ring of a story that hasn't been watched in the color in
     * {@link #STORY_RING_COLOR} ({@link app.hushgram.extension.instagram.stories.StoryRing}), and
     * story rings as thick as {@link #STORY_RING_THICKNESS} says. The switch starts on, and every
     * choice starts as Instagram's own, so nothing changes until one is
     * picked. Nothing Instagram stores is written, so off or paused, the rings are Instagram's
     * again once Home is built anew.
     */
    public static final BooleanSetting STORY_RING =
            new BooleanSetting("hushgram_story_ring", TRUE, true);

    /**
     * The size the rings are drawn at while {@link #STORY_RING} is on, as a share of Instagram's.
     * It starts as Instagram's own, so picking the patch changes nothing until a size is chosen. It
     * isn't a switch: the switch above it is.
     */
    public static final EnumSetting<StoryRingSize> STORY_RING_SCALE =
            new EnumSetting<>("hushgram_story_ring_size", StoryRingSize.INSTAGRAM, true, parent(STORY_RING));

    /**
     * The color the ring of a story that hasn't been watched is drawn in while {@link #STORY_RING}
     * is on. It starts as Instagram's own gradient, and it is a choice of its own: the size above
     * doesn't change it, and it doesn't change the size.
     */
    public static final EnumSetting<StoryRingColor> STORY_RING_COLOR =
            new EnumSetting<>("hushgram_story_ring_color", StoryRingColor.INSTAGRAM, true, parent(STORY_RING));

    /**
     * While {@link #STORY_RING} is on, the ring around a profile picture is drawn only in the stories
     * row at the top of Home, and nowhere else: a post's header, comments, reels, profiles (#719,
     * {@link app.hushgram.extension.instagram.stories.StoryRing#hides}). The pictures stay. Read as
     * each ring draws, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_OTHER_STORY_RINGS =
            new BooleanSetting("hushgram_hide_other_story_rings", FALSE, parent(STORY_RING));

    /**
     * While {@link #STORY_RING} is on, the highlights on a profile are drawn without their ring
     * (#1036): the colored one a new story in the highlight gives it and the grey one alike
     * ({@link app.hushgram.extension.instagram.stories.StoryRing#hides}). The covers stay. Read as
     * each ring draws, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_HIGHLIGHT_RINGS =
            new BooleanSetting("hushgram_hide_highlight_rings", FALSE, parent(STORY_RING));

    /**
     * The color typed for Custom under {@link #STORY_RING_COLOR} (#696), {@code #RRGGBB}. Empty to
     * start, which leaves Custom on Instagram's colors. A change shows after a restart.
     */
    public static final StringSetting STORY_RING_CUSTOM =
            new StringSetting("hushgram_story_ring_custom", "", true, parent(STORY_RING));

    /**
     * The color Custom's ring fades into from {@link #STORY_RING_CUSTOM} (#696), {@code #RRGGBB}.
     * Empty to start, which draws the ring in the one color. A change shows after a restart.
     */
    public static final StringSetting STORY_RING_CUSTOM_END =
            new StringSetting("hushgram_story_ring_custom_end", "", true, parent(STORY_RING));

    /**
     * How thick story rings are drawn while {@link #STORY_RING} is on, as a share of Instagram's
     * width (#528). It starts as Instagram's own, and like the color it is a choice of its own.
     */
    public static final EnumSetting<StoryRingThickness> STORY_RING_THICKNESS =
            new EnumSetting<>("hushgram_story_ring_thickness", StoryRingThickness.INSTAGRAM, true, parent(STORY_RING));

    /**
     * The progress bar along the top of a story is drawn {@link #STORY_BAR_THICKNESS} times as thick
     * ({@link app.hushgram.extension.instagram.stories.StoryProgressBar}, #360). Nothing Instagram
     * stores is written, so off or paused, the bar is Instagram's again at once. Off to start.
     */
    public static final BooleanSetting THICKER_STORY_BAR =
            new BooleanSetting("hushgram_thicker_story_bar", FALSE);

    /** Under {@link #THICKER_STORY_BAR}: how much thicker the bar is. Twice to start. */
    public static final EnumSetting<StoryBarThickness> STORY_BAR_THICKNESS =
            new EnumSetting<>("hushgram_story_bar_thickness", StoryBarThickness.TWICE, parent(THICKER_STORY_BAR));

    /**
     * A seek bar over the bottom of a video story, which moves the video when dragged
     * ({@link app.hushgram.extension.instagram.stories.StorySeekBar}, #355). Nothing Instagram stores
     * is written, so off or paused, the bar hides at once. Off to start.
     */
    public static final BooleanSetting STORY_SEEK_BAR =
            new BooleanSetting("hushgram_story_seek_bar", FALSE);

    /**
     * How {@link #STORY_SEEK_BAR}'s bar looks (#471, {@link app.hushgram.extension.instagram.feed.GlassSeekBar}):
     * solid white, as it always was, see-through, or white on frosted glass that blurs the story under it.
     * Starts solid. Read as the bar updates. It isn't a switch: the switch above it is.
     */
    public static final EnumSetting<OverlayLook> STORY_SEEK_BAR_LOOK =
            new EnumSetting<>("hushgram_story_seek_bar_look", OverlayLook.SOLID, parent(STORY_SEEK_BAR));

    /**
     * Where {@link #STORY_SEEK_BAR}'s bar sits (#636): just above the Send message box, as it always did,
     * or in the space under it, where there's room. Starts above. Read as the bar updates.
     */
    public static final EnumSetting<StorySeekBarPosition> STORY_SEEK_BAR_POSITION =
            new EnumSetting<>("hushgram_story_seek_bar_position", StorySeekBarPosition.ABOVE, parent(STORY_SEEK_BAR));

    /**
     * The time played and the story's length at the start of {@link #STORY_SEEK_BAR}'s bar, "0:03 / 0:15"
     * (#784, {@link app.hushgram.extension.instagram.stories.StorySeekBar}). Read as the bar updates. Off to start.
     */
    public static final BooleanSetting STORY_SEEK_TIME =
            new BooleanSetting("hushgram_story_seek_bar_time", FALSE, parent(STORY_SEEK_BAR));

    /**
     * The time on the story seek bar counts down what's left, "-0:12 / 0:15" (#784). A tap on the time
     * flips it. Off to start.
     */
    public static final BooleanSetting STORY_SEEK_TIME_LEFT =
            new BooleanSetting("hushgram_story_seek_bar_time_left", FALSE, parent(STORY_SEEK_TIME));

    /**
     * Instagram's own scrubber along the bottom of a story, the one highlights get, offered for every
     * story the viewer opens (#1000, {@link app.hushgram.extension.instagram.stories.StoryScrubber}).
     * Rides on the Seek bar on stories patch but stands apart from its bar. Read as each viewer opens.
     * Off to start.
     */
    public static final BooleanSetting STORY_SCRUBBER =
            new BooleanSetting("hushgram_story_scrubber", FALSE);

    /**
     * A speed button in a video story's header that plays it at 1x, 1.5x or 2x, kept for the next
     * video stories until Instagram restarts
     * ({@link app.hushgram.extension.instagram.stories.StorySpeed}, #469). The speed lives in memory
     * only, so off or paused, it's forgotten and the next story plays at normal speed. Off to start.
     */
    public static final BooleanSetting STORY_SPEED_BUTTON =
            new BooleanSetting("hushgram_story_speed_button", FALSE);

    /**
     * Playback speed in a video story's three-dot menu (#621): the same 1x, 1.5x and 2x, picked from
     * a list and kept for the next video stories like the button's
     * ({@link app.hushgram.extension.instagram.stories.StorySpeed}). The speed button follows its own
     * switch, so with both on the two share one speed (#976). The row rides on Download any story's
     * menu hooks. Off to start.
     */
    public static final BooleanSetting STORY_SPEED_IN_MENU =
            new BooleanSetting("hushgram_story_speed_in_menu", FALSE);

    /**
     * A press and hold on a video story plays it at 2x for as long as it's held, instead of pausing
     * it, and letting go puts its speed back (#967,
     * {@link app.hushgram.extension.instagram.stories.StoryHoldSpeed}). Photos and ads still pause.
     * Rides on the Speed button on stories patch, through the same player speed setter. Off to start.
     */
    public static final BooleanSetting HOLD_STORY_FAST =
            new BooleanSetting("hushgram_hold_story_fast", FALSE);

    /**
     * With {@link #HOLD_STORY_FAST} on, only a hold that starts on the left or right third of a video
     * story plays it at 2x, and a hold on the middle third pauses it as Instagram does (#967,
     * {@link app.hushgram.extension.instagram.stories.StoryHoldSpeed#sidesOnly}). Read on every hold,
     * so it needs no restart. Off to start.
     */
    public static final BooleanSetting HOLD_STORY_FAST_SIDES =
            new BooleanSetting("hushgram_hold_story_fast_sides", FALSE, parent(HOLD_STORY_FAST));

    /**
     * Home opening on the Following feed, with Instagram's For you and Following picker at its top,
     * while you haven't picked a feed there. Instagram remembers a pick from then on. Off to start.
     */
    public static final BooleanSetting START_ON_FOLLOWING =
            new BooleanSetting("hushgram_start_on_following", FALSE, true);

    /**
     * Home opening on Favorites in place, its stories row kept, each time Instagram starts (#643).
     * A feed picked at the top of Home since the start holds until the next one. Goes before
     * {@link #START_ON_FOLLOWING}. Off to start.
     */
    public static final BooleanSetting START_ON_FAVORITES =
            new BooleanSetting("hushgram_start_on_favorites", FALSE, true);

    /**
     * Home keeps to accounts you follow, with or without {@link #START_ON_FOLLOWING} (#925): For you
     * leaves the feed picker, a remembered For you opens Following, and a post whose author you
     * don't follow, nor any coauthor, leaves Home (#952). Off to start, so For you stays a tap away
     * until you choose this.
     */
    public static final BooleanSetting ONLY_FOLLOWING =
            new BooleanSetting("hushgram_only_following", FALSE, true);

    /**
     * Instagram's logo stays at the top of Home where the picked feed's name (Following, or Home once
     * you scroll down) would show, with or without {@link #START_ON_FOLLOWING}. Its arrow still opens
     * the feed picker. Off to start, so the name shows until you choose this.
     */
    public static final BooleanSetting LOGO_ON_FOLLOWING =
            new BooleanSetting("hushgram_logo_on_following", FALSE, true);

    /**
     * An account whose For you brings page after page of nothing but suggested posts opens Home on
     * Following, while no feed is picked for it (#308, {@link app.hushgram.extension.instagram.feed.ForYouFallback}).
     * Works without Start Home on Following. Off to start.
     */
    public static final BooleanSetting FOLLOWING_FALLBACK =
            new BooleanSetting("hushgram_following_fallback", FALSE, true);

    /**
     * For you shows a page of posts from accounts you follow after each page of its own, until
     * Following runs out (#438, {@link app.hushgram.extension.instagram.feed.FollowingMix}). Works
     * without Start Home on Following. Off to start.
     */
    public static final BooleanSetting FOLLOWING_MIX =
            new BooleanSetting("hushgram_following_mix", FALSE, true);

    /**
     * The tab bar stays under Favorites (#643, {@link app.hushgram.extension.instagram.feed.FavoritesFeed}),
     * so Search and Messages are a tap away there. Instagram hides it for any page pushed on a tab.
     * Asked each time the tab bar is decided, so no restart. Off to start.
     */
    public static final BooleanSetting FAVORITES_TAB_BAR =
            new BooleanSetting("hushgram_favorites_tab_bar", FALSE);

    /**
     * The ids of the accounts {@link #FOLLOWING_FALLBACK} moved to Following, a line each. Not a
     * switch, and left out of a backup, since the ids are only good on this phone's accounts.
     */
    public static final StringSetting FOLLOWING_FALLBACK_ACCOUNTS =
            new StringSetting("hushgram_following_fallback_accounts", "", false, false);
}
