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
import app.hushgram.extension.instagram.stories.StoryMentionsLook;
import app.hushgram.extension.instagram.stories.StoryTimeMode;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.EnumSetting;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.StringSetting;

import java.util.Collections;
import java.util.List;

/**
 * Ways into these settings and their look, ads and sharing links, stories (time, mentions, buttons, fonts,
 * uploads), and feed videos (sound, taps, holds, seek bar, corners, carousels, ambient light): part of
 * {@link Settings}, which extends this through the other parts, so every field here is still {@code
 * Settings.X} to its callers. The parts keep the order the fields had in Settings, so a full initialization
 * constructs them in that order.
 */
@SuppressWarnings("unused")
public class EntryStoryVideoSettings extends BaseSettings {
    /**
     * Navigation listeners are installed at native tab binding, and a change in settings puts the
     * choice on the tabs already built ({@link NavigationSettings#applyChoice}), so no restart (#82).
     */
    public static final EnumSetting<NavigationTarget> NAVIGATION_SETTINGS_TARGET =
            new EnumSetting<>("hushgram_navigation_settings_target", NavigationTarget.OFF, false);

    /**
     * The tab whose long press opens the Playback quality picker (#93). It rides the same tab hooks as
     * {@link #NAVIGATION_SETTINGS_TARGET}, so a change reaches the tabs already built, and when both
     * name one tab, opening HushGram wins. Off to start.
     */
    public static final EnumSetting<NavigationTarget> QUALITY_TAB_TARGET =
            new EnumSetting<>("hushgram_quality_tab_target", NavigationTarget.OFF, false);

    /**
     * The tab whose long press turns Ghost mode on or off (#255), the switches {@link GhostMode#picked}
     * names. It rides the same tab hooks as {@link #NAVIGATION_SETTINGS_TARGET}; when another choice
     * names the same tab, opening HushGram and then the quality picker come first. Off to start.
     */
    public static final EnumSetting<NavigationTarget> GHOST_TAB_TARGET =
            new EnumSetting<>("hushgram_ghost_tab_target", NavigationTarget.OFF, false);

    /**
     * The tab whose long press opens Your saved profiles (#629) while {@link #SAVED_PROFILES} is on.
     * It rides the same tab hooks as {@link #NAVIGATION_SETTINGS_TARGET}; when another choice names
     * the same tab, opening HushGram, the quality picker and Ghost mode come first. Off to start.
     */
    public static final EnumSetting<NavigationTarget> SAVED_PROFILES_TAB_TARGET =
            new EnumSetting<>("hushgram_saved_profiles_tab_target", NavigationTarget.OFF, false);

    /**
     * The tab whose long press opens Favorites (#643), through Home's own feed switch
     * ({@link app.hushgram.extension.instagram.feed.FavoritesFeed}). It rides the same tab hooks as
     * {@link #NAVIGATION_SETTINGS_TARGET}; when another choice names the same tab, those come first.
     * Off to start.
     */
    public static final EnumSetting<NavigationTarget> FAVORITES_TAB_TARGET =
            new EnumSetting<>("hushgram_favorites_tab_target", NavigationTarget.OFF, false);

    /**
     * The tab whose long press opens Instagram's Saved page (discussion #988), the way Saved tab on your
     * profile opens it ({@link app.hushgram.extension.instagram.misc.ProfileSaved#openFromTab}). It rides
     * the same tab hooks as {@link #NAVIGATION_SETTINGS_TARGET}; when another choice names the same tab,
     * those come first. Off to start.
     */
    public static final EnumSetting<NavigationTarget> SAVED_TAB_TARGET =
            new EnumSetting<>("hushgram_saved_tab_target", NavigationTarget.OFF, false);

    /**
     * The tab whose long press opens the shortcut chat (discussion #988), the one chat picked from its own long press
     * menu in the inbox ({@link app.hushgram.extension.instagram.direct.ShortcutChat}). It rides the same tab hooks as
     * {@link #NAVIGATION_SETTINGS_TARGET}; when another choice names the same tab, Saved included, those come first.
     * Until a chat is picked for the account in front, the tab keeps its own action. Off to start.
     */
    public static final EnumSetting<NavigationTarget> SHORTCUT_CHAT_TAB_TARGET =
            new EnumSetting<>("hushgram_shortcut_chat_tab_target", NavigationTarget.OFF, false);

    /**
     * Leaves the HushGram row out of Instagram's own settings menu while another way in works
     * ({@link SettingsEntry#menuRowLeftOut}): the launcher shortcut or the logo's long press with its
     * switch on, the chosen tab on a button Instagram built ({@link NavigationSettings#opensFromATab}),
     * or a profile menu button carrying the long press ({@link ProfileMenuPress#opensHushGram}). Off
     * to start. With every other way off, or paused, the row comes back, so there's always a way in.
     */
    public static final BooleanSetting HIDE_MENU_ROW =
            new BooleanSetting("hushgram_hide_menu_row", FALSE);

    /**
     * HushGram settings in the menu you get by holding Instagram's icon ({@link SettingsEntry}). On
     * to start. Off, the shortcut is taken out and neither a start nor Instagram's own shortcut calls
     * put it back; Instagram's own stay (HushFacebook#146).
     */
    public static final BooleanSetting SETTINGS_SHORTCUT =
            new BooleanSetting("hushgram_settings_shortcut", TRUE);

    /**
     * A long press on the Instagram logo at the top of Home opens HushGram
     * ({@link SettingsEntry#setLogoLongClickListener}). On to start. Off, the press is Instagram's
     * again. Read on every press, so no restart (HushFacebook#146).
     */
    public static final BooleanSetting SETTINGS_LOGO_PRESS =
            new BooleanSetting("hushgram_settings_logo_press", TRUE);

    /**
     * A second shortcut in the app icon's menu: Pause HushGram, or Turn HushGram back on while
     * it's paused, each restarting Instagram ({@link SettingsEntry#EXTRA_TOGGLE_PAUSE}, #1171).
     * Off to start, since a launcher shows only a few shortcuts and Instagram's own fill them.
     */
    public static final BooleanSetting PAUSE_SHORTCUT =
            new BooleanSetting("hushgram_pause_shortcut", FALSE);

    static {
        // All three are ways back to the switch that resumes HushGram, so a pause neither takes
        // them away nor brings them back. Here, after the fields, since a static block runs in order.
        Setting.keepWhenPaused(SETTINGS_SHORTCUT, SETTINGS_LOGO_PRESS, PAUSE_SHORTCUT);
    }

    /**
     * A long press on the menu button, the three lines at the top right of your own profile, opens
     * HushGram (#84). Off to start. Read through Pause, and only a button Instagram gave no long
     * press of its own gets one ({@link ProfileMenuPress}), so off, paused or not ready yet, the
     * button is Instagram's.
     */
    public static final BooleanSetting PROFILE_MENU_LONG_PRESS =
            new BooleanSetting("hushgram_profile_menu_long_press", FALSE);

    /**
     * Categories expand inline on the main settings screen. Off shows every setting in one list.
     * Keep the existing stored key and default for upgrades and backups. Read the saved value
     * because Pause doesn't change how settings are displayed.
     */
    public static final BooleanSetting CATEGORY_PAGES =
            new BooleanSetting("hushgram_category_pages", TRUE);

    /**
     * A tapped category opens on a page of its own instead of under its row, and Back returns to the
     * list (#525). Only means something while {@link #CATEGORY_PAGES} is on. On to start (#650). A
     * page-look choice, so Pause doesn't turn it off.
     */
    public static final BooleanSetting CATEGORY_OWN_PAGE =
            new BooleanSetting("hushgram_category_own_page", TRUE);

    /**
     * The categories as two-column tiles instead of rows (#494). A tile opens its section in place,
     * below the tiles, as a row does. Only means something while {@link #CATEGORY_PAGES} is on.
     * Off to start. A page-look choice, so Pause doesn't turn it off.
     */
    public static final BooleanSetting CATEGORY_GRID =
            new BooleanSetting("hushgram_settings_category_grid", FALSE);

    /**
     * Got it on the risk notice at the top of the settings (Matt, 2026-12-03): the notice stays off
     * the page from then on, and If your account gets suspended, near the bottom, still says what to
     * do. Off to start. Nothing Pause changes.
     */
    public static final BooleanSetting RISK_NOTICE_DISMISSED =
            new BooleanSetting("hushgram_risk_notice_dismissed", FALSE);

    /**
     * Each switch's description behind an "i" at the end of its title, for a shorter page (#130).
     * On to start (#650). A settings-page choice, read saved even during Pause ({@link DescriptionInfo}).
     */
    public static final BooleanSetting DESCRIPTIONS_BEHIND_INFO =
            new BooleanSetting("hushgram_descriptions_behind_info", TRUE);

    /**
     * The black look for HushGram's page (#455): black rows and dialogs, with HushGram's name at the
     * top. On to start (the reporter asked for it as the default). A settings-page choice, read
     * saved even during Pause.
     */
    public static final BooleanSetting SETTINGS_BLACK_LOOK =
            new BooleanSetting("hushgram_settings_black_look", TRUE);

    /**
     * The white look for HushGram's page (#762): white rows and dialogs while the settings show,
     * with HushGram's name at the top. It takes the place of the black look while it's on, and the
     * dialogs over Instagram's own screens keep theirs. Off to start. A settings-page choice, read
     * saved even during Pause.
     */
    public static final BooleanSetting SETTINGS_LIGHT_LOOK =
            new BooleanSetting("hushgram_settings_light_look", FALSE);

    /**
     * HushGram's page in Instagram's own dark mode (#930): the white look while Instagram is light,
     * and the dark one while it's dark (black with Black settings page on, else charcoal). It takes
     * the place of the light look while it's on, and the Instagram look takes the place of both.
     * Off to start. A settings-page choice, read saved even during Pause.
     */
    public static final BooleanSetting SETTINGS_FOLLOW_DARK_MODE =
            new BooleanSetting("hushgram_settings_follow_dark_mode", FALSE);

    /**
     * Instagram's own look for HushGram's page (#797): flat rows, plain section names and
     * Instagram's switch, in its colours, dark or light as Instagram is. It takes the place of the
     * black and light looks while it's on. Off to start. A settings-page choice, read saved even
     * during Pause.
     */
    public static final BooleanSetting SETTINGS_INSTAGRAM_LOOK =
            new BooleanSetting("hushgram_settings_instagram_look", FALSE);

    /**
     * Material 3's switch on HushGram's page (#923): an outlined track with a small handle while off,
     * filled with a full size handle while on, in the colours of whichever look is on. Off to start.
     * A settings-page choice, read saved even during Pause.
     */
    public static final BooleanSetting SETTINGS_MATERIAL_SWITCHES =
            new BooleanSetting("hushgram_settings_material_switches", FALSE);

    /**
     * A name of your own at the top of HushGram's page and on its bar, in place of HushGram (#872).
     * The row saves it cleaned, one line of at most {@link SettingsHeader#MAX_NAME} characters, and
     * blank shows HushGram. A settings-page choice, read saved even during Pause.
     */
    public static final StringSetting SETTINGS_HEADER_NAME = new StringSetting("hushgram_settings_header_name", "");

    /**
     * What sits over that name (#872): HushGram's logo, Instagram's icon, or a picture of your own
     * that the settings screen keeps in Instagram's files ({@link SettingsHeader#pictureFile}). A
     * picture that's gone or won't decode shows HushGram's logo. A settings-page choice, read saved
     * even during Pause. A settings file leaves it out: the picture can't travel in one.
     */
    public static final EnumSetting<SettingsHeader.Logo> SETTINGS_HEADER_LOGO =
            new EnumSetting<>("hushgram_settings_header_logo", SettingsHeader.Logo.HUSHGRAM, false, false);

    /** A settings-page choice, read saved even during Pause. Existing backup names stay the default. */
    public static final BooleanSetting DATE_SETTINGS_EXPORT =
            new BooleanSetting("hushgram_date_settings_export", FALSE);

    /**
     * Settings per account (#1199): each account that comes to the front gets its own copy of the
     * settings back ({@link AccountSettings}). Off to start. A settings file leaves it out, and so
     * does each account's copy, so a restore never turns it on or off.
     */
    public static final BooleanSetting SETTINGS_PER_ACCOUNT =
            new BooleanSetting("hushgram_settings_per_account", FALSE, false, false);

    /** Sponsored posts, reels and stories: the ad injector is told no ad went in. */
    public static final BooleanSetting HIDE_ADS =
            new BooleanSetting("hushgram_hide_ads", TRUE);

    /**
     * Instagram Plus offers in chats, stories and menus: the check each one asks first is told no
     * ({@link app.hushgram.extension.instagram.ads.PlusUpsell}). Nothing Plus gives is turned on.
     * Off to start (#559).
     */
    public static final BooleanSetting HIDE_PLUS_UPSELL =
            new BooleanSetting("hushgram_hide_plus_upsell", FALSE);

    /** igsh, igshid, utm_source and the other tracking keys come off links that leave Instagram. */
    public static final BooleanSetting SANITIZE_SHARING_LINKS =
            new BooleanSetting("hushgram_sanitize_sharing_links", TRUE);

    /**
     * The domain links to instagram.com go out on when you copy or share them
     * ({@link app.hushgram.extension.instagram.share.SharingDomain}). Blank to start, which keeps
     * instagram.com. Used only while {@link #SANITIZE_SHARING_LINKS} is on.
     */
    public static final StringSetting SHARING_DOMAIN =
            new StringSetting("hushgram_sharing_domain", "", parent(SANITIZE_SHARING_LINKS));

    /**
     * A web link tapped in Instagram opens in the phone's default browser, without Instagram's
     * click tracker. Instagram and other Meta pages, and ads, stay in the in-app browser.
     */
    public static final BooleanSetting OPEN_LINKS_EXTERNALLY =
            new BooleanSetting("hushgram_open_links_externally", TRUE);

    /**
     * The screen an old build shows to push an update, which a patched build can't install from
     * the Play Store. Instagram checks when its main screen opens.
     */
    public static final BooleanSetting REMOVE_BUILD_EXPIRED_POPUP =
            new BooleanSetting("hushgram_remove_build_expired_popup", TRUE);

    /**
     * The reels you watch, and how far into each you got, which Instagram posts to
     * clips/write_seen_state/ to rank your Reels. Nobody else sees it. Held back, reels you've
     * watched may come back. Off to start.
     */
    public static final BooleanSetting DONT_SEND_REEL_WATCH_HISTORY =
            new BooleanSetting("hushgram_dont_send_reel_watch_history", FALSE);

    /**
     * The posts you looked at in Home, and for how long, which Instagram sends with each Home page
     * it asks feed/timeline/ for (feed_view_info) to rank Home. Nobody else sees it. Held back,
     * posts you've seen may come back. Off to start. Ghost mode turns it too (#664).
     */
    public static final BooleanSetting DONT_SEND_FEED_VIEW_HISTORY =
            new BooleanSetting("hushgram_dont_send_feed_view_history", FALSE);

    /**
     * A story whose photo timer ran out or whose video ended stays on screen until you tap or
     * swipe, instead of the viewer moving on by itself. Off to start.
     */
    public static final BooleanSetting BLOCK_STORY_AUTO_ADVANCE =
            new BooleanSetting("hushgram_block_story_auto_advance", FALSE);

    /**
     * A story's header shows when it was posted the way {@link #STORY_TIME_MODE} says, in the
     * phone's language and 12 or 24-hour setting, instead of how long ago
     * ({@link app.hushgram.extension.instagram.stories.StoryTime}). Read as each header is drawn,
     * so a change shows from the next story. Off to start.
     */
    public static final BooleanSetting SHOW_STORY_TIME =
            new BooleanSetting("hushgram_show_story_time", FALSE);

    /**
     * How {@link #SHOW_STORY_TIME} writes the time: the date and time it was posted, the time left
     * before the story expires, or only the time of day it was posted. It starts as the date and
     * time, which is what the switch showed before the choice, so no one's header changes until
     * they pick. It isn't a switch: the switch above it is.
     */
    public static final EnumSetting<StoryTimeMode> STORY_TIME_MODE =
            new EnumSetting<>("hushgram_story_time_mode", StoryTimeMode.DATE_AND_TIME, parent(SHOW_STORY_TIME));

    /**
     * Under {@link #SHOW_STORY_TIME}: the time goes on its own line above the name instead of beside
     * it ({@link app.hushgram.extension.instagram.stories.StoryTime#placeTime}, #1052). Instagram picks
     * how it draws the name and the time once a session, so it takes a restart to change. Off to start.
     */
    public static final BooleanSetting STORY_TIME_ABOVE_NAME =
            new BooleanSetting("hushgram_story_time_above_name", FALSE, parent(SHOW_STORY_TIME));

    /**
     * A story's header gets a pill under the name saying how many accounts the story mentions, and
     * a tap on it lists them ({@link app.hushgram.extension.instagram.stories.StoryMentions}). Read
     * at each story's bind. Off to start.
     */
    public static final BooleanSetting SHOW_STORY_MENTIONS =
            new BooleanSetting("hushgram_show_story_mentions", FALSE);

    /**
     * Under {@link #SHOW_STORY_MENTIONS}: the mention pill's text is drawn in Instagram's red
     * (#FF3040) instead of white, over the same dim backing
     * ({@link app.hushgram.extension.instagram.stories.StoryMentions}, #459). Read each time a story's
     * pill is bound, so a change shows on the next story. Off to start.
     */
    public static final BooleanSetting RED_STORY_MENTIONS =
            new BooleanSetting("hushgram_red_story_mentions", FALSE, parent(SHOW_STORY_MENTIONS));

    /**
     * Where {@link #SHOW_STORY_MENTIONS} puts the pill and what it says (#468): under the name, or
     * in the top bar next to the menu with an @ in front, written out or as the count alone. It
     * starts under the name, which is where the pill was before the choice, so no one's header
     * changes until they pick. Read at each story's bind. It isn't a switch: the switch above it is.
     */
    public static final EnumSetting<StoryMentionsLook> STORY_MENTIONS_LOOK =
            new EnumSetting<>("hushgram_story_mentions_look", StoryMentionsLook.UNDER_NAME, parent(SHOW_STORY_MENTIONS));

    /**
     * A story's header leaves out the Follow button Instagram shows for an account you don't follow
     * ({@link app.hushgram.extension.instagram.stories.StoryFollowButton}). Read before each frame
     * of a story header. Off to start.
     */
    public static final BooleanSetting HIDE_STORY_FOLLOW =
            new BooleanSetting("hushgram_hide_story_follow", FALSE);

    /**
     * The line under a story's name crediting the camera tool or effect it was made with, like Layout
     * or Boomerang, is left out ({@link app.hushgram.extension.instagram.stories.StoryHeaderLines}).
     * Read as each story's header lines are picked. Off to start (#866).
     */
    public static final BooleanSetting HIDE_STORY_CAMERA_CREDIT =
            new BooleanSetting("hushgram_hide_story_camera_credit", FALSE);

    /**
     * The line on a story crediting the app it was made with, like Made with Edits, is left out
     * ({@link app.hushgram.extension.instagram.stories.StoryHeaderLines}). Read as each story's header
     * lines are picked. Off to start (#570).
     */
    public static final BooleanSetting HIDE_STORY_APP_CREDIT =
            new BooleanSetting("hushgram_hide_story_app_credit", FALSE);

    /**
     * The See translation line under a story's name is left out
     * ({@link app.hushgram.extension.instagram.stories.StoryHeaderLines}). Read as each story's header
     * lines are picked. Off to start (#866).
     */
    public static final BooleanSetting HIDE_STORY_TRANSLATION =
            new BooleanSetting("hushgram_hide_story_translation", FALSE);

    /**
     * A feed post's footer and each comment show the date and time they went up instead of how
     * long ago ({@link app.hushgram.extension.instagram.feed.PostTime}), the way a story's exact
     * time writes it. Read as each time is written, so a change shows on posts and comments loaded
     * after it. Off to start.
     */
    public static final BooleanSetting SHOW_POST_TIME = new BooleanSetting("hushgram_show_post_time", FALSE);

    /**
     * A post or reel whose poster hid its like count shows the count, when Instagram's server still
     * sends it ({@link app.hushgram.extension.instagram.feed.HiddenLikeCounts}). Read each time a like
     * row is drawn, so a change shows on posts loaded after it. Off to start.
     */
    public static final BooleanSetting SHOW_HIDDEN_LIKE_COUNTS =
            new BooleanSetting("hushgram_show_hidden_like_counts", FALSE);

    /**
     * Back on Home leaves as it is, instead of first scrolling the feed to the top and reloading it
     * ({@link app.hushgram.extension.instagram.feed.BackLeavesHome}). Read at each Back press on Home,
     * so a change applies at once. Off to start.
     */
    public static final BooleanSetting BACK_LEAVES_HOME =
            new BooleanSetting("hushgram_back_leaves_home", FALSE);

    /**
     * Coming back to Instagram leaves Home where it was, however long you were away, instead of
     * reloading the feed and scrolling to the top after 30 seconds
     * ({@link app.hushgram.extension.instagram.feed.HomePlace}). The Stories tray then stays in the feed on a
     * return instead of floating over the kept post (#1163,
     * {@link app.hushgram.extension.instagram.stories.StoriesTray#keepTrayOutOfOverlay}). Off to start.
     */
    public static final BooleanSetting KEEP_HOME_PLACE =
            new BooleanSetting("hushgram_keep_home_position", FALSE);

    /**
     * A story plays again from the start when it ends, instead of the viewer moving on
     * ({@link app.hushgram.extension.instagram.stories.StoryLoop}). While it's on it wins over
     * {@link #BLOCK_STORY_AUTO_ADVANCE}. Off to start.
     */
    public static final BooleanSetting LOOP_STORIES =
            new BooleanSetting("hushgram_loop_stories", FALSE);

    /**
     * A story tapped in the stories row grows out of its ring on a slower spring with no bounce
     * ({@link app.hushgram.extension.instagram.stories.SmoothStoryOpen}). The story viewer builds
     * its spring once, so a change waits for a restart. Off to start.
     */
    public static final BooleanSetting SMOOTH_STORY_OPEN =
            new BooleanSetting("hushgram_smooth_story_open", FALSE, true);

    /**
     * A story keeps playing while two fingers pinch it, instead of pausing for the zoom
     * ({@link app.hushgram.extension.instagram.stories.StoryZoomPlay}). A story held still first
     * stays paused. Off to start.
     */
    public static final BooleanSetting KEEP_STORIES_PLAYING_ON_ZOOM =
            new BooleanSetting("hushgram_keep_stories_playing_on_zoom", FALSE);

    /**
     * A post you saved shows the ring around its author's picture while they have a story up, and a
     * tap on it opens the story, the way Home does
     * ({@link app.hushgram.extension.instagram.stories.SavedStoryRings}). It only uses the stories
     * Instagram already holds. Read as each post's top row is drawn, so it needs no restart. Off to
     * start (#790).
     */
    public static final BooleanSetting SAVED_STORY_RINGS =
            new BooleanSetting("hushgram_saved_story_rings", FALSE);

    /**
     * Accounts on {@link #STORY_PRIORITY_ACCOUNTS} that have a story not watched yet go first in the
     * stories row at the top of Home, in the list's order
     * ({@link app.hushgram.extension.instagram.stories.StoryPriority}). Off to start (#451).
     */
    public static final BooleanSetting STORY_PRIORITY =
            new BooleanSetting("hushgram_story_priority", FALSE);

    /**
     * The usernames {@link #STORY_PRIORITY} puts first, one per line, the first line first, or by the
     * number from 1 to 10 after a name, lower first, a name without one counting as 5 (#1188). A value
     * control, not a switch. Empty to start.
     */
    public static final StringSetting STORY_PRIORITY_ACCOUNTS =
            new StringSetting("hushgram_story_priority_accounts", "", parent(STORY_PRIORITY));

    /**
     * A new post from an account on {@link #POST_PRIORITY_ACCOUNTS} moves to the top of the page of Home it
     * comes in, in the list's order ({@link app.hushgram.extension.instagram.feed.PostPriority}). New means
     * posted within the last day, not liked and not moved up before. Off to start (#1279).
     */
    public static final BooleanSetting POST_PRIORITY =
            new BooleanSetting("hushgram_post_priority", FALSE);

    /**
     * The usernames {@link #POST_PRIORITY} puts first, typed the way {@link #STORY_PRIORITY_ACCOUNTS} is: one per
     * line, the first line first, or by the number from 1 to 10 after a name. A value control, not a switch.
     * Empty to start.
     */
    public static final StringSetting POST_PRIORITY_ACCOUNTS =
            new StringSetting("hushgram_post_priority_accounts", "", parent(POST_PRIORITY));

    /**
     * Stories open with their sound on, through Instagram's own audio state, when the phone's ringer
     * is on and its volume is up ({@link app.hushgram.extension.instagram.stories.StorySound}). Off
     * to start.
     */
    public static final BooleanSetting START_STORIES_WITH_SOUND =
            new BooleanSetting("hushgram_start_stories_with_sound", FALSE);

    /**
     * {@link #START_STORIES_WITH_SOUND} leaves the phone's ringer out of it: on silent or vibrate a story
     * still opens with its sound, as long as the media volume is up
     * ({@link app.hushgram.extension.instagram.stories.StorySound}). Off to start (#907).
     */
    public static final BooleanSetting START_STORIES_ON_SILENT =
            new BooleanSetting("hushgram_start_stories_on_silent", FALSE, parent(START_STORIES_WITH_SOUND));

    /**
     * A speaker button on each story that mutes or unmutes the story playing (discussion #1278)
     * ({@link app.hushgram.extension.instagram.stories.StorySoundButton}). Read at each story's bind
     * and tap. Off to start.
     */
    public static final BooleanSetting SOUND_BUTTON_ON_STORIES =
            new BooleanSetting("hushgram_sound_button_on_stories", FALSE);

    /**
     * A swipe up on someone's story leaves the reply box closed
     * ({@link app.hushgram.extension.instagram.stories.StorySwipeReply}). Read at each swipe, so a
     * change applies at once. Off to start.
     */
    public static final BooleanSetting STOP_STORY_SWIPE_REPLY =
            new BooleanSetting("hushgram_stop_story_swipe_reply", FALSE);

    /**
     * A tap on the left or right of a story no longer moves to the story before or after
     * ({@link app.hushgram.extension.instagram.stories.StoryTaps}, #887). Read at each tap, so a
     * change applies at once. Off to start.
     */
    public static final BooleanSetting STOP_STORY_SIDE_TAPS =
            new BooleanSetting("hushgram_stop_story_side_taps", FALSE);

    /**
     * A tap in the middle third of a story pauses it, and another plays it on, with a mark that
     * says which ({@link app.hushgram.extension.instagram.stories.StoryTaps}, #887). Read at each
     * tap. Off to start.
     */
    public static final BooleanSetting STORY_MIDDLE_TAP_PAUSE =
            new BooleanSetting("hushgram_story_middle_tap_pause", FALSE);

    /**
     * A tap on a reel shared in a story pauses the story the way a tap in the middle does, instead
     * of opening the reel, and another plays it on
     * ({@link app.hushgram.extension.instagram.stories.StoryReelShare}, #1067). Read at each tap.
     * Off to start.
     */
    public static final BooleanSetting STORY_REEL_SHARE_PAUSE =
            new BooleanSetting("hushgram_story_reel_share_pause", FALSE);

    /**
     * A story that shares a reel loses its Watch full reel line under the name, and its three-dot
     * menu gets a Watch full reel row that opens the reel the same way
     * ({@link app.hushgram.extension.instagram.stories.StoryFullReel}, #1067). Read at each bind of
     * a story's header. Off to start.
     */
    public static final BooleanSetting STORY_FULL_REEL_MENU =
            new BooleanSetting("hushgram_story_full_reel_menu", FALSE);

    /**
     * A double tap on the left or right of a video story moves it back or ahead by
     * {@link #STORY_DOUBLE_TAP_SKIP_SECONDS} ({@link app.hushgram.extension.instagram.stories.StoryTaps},
     * #887). Read at each tap. Off to start.
     */
    public static final BooleanSetting STORY_DOUBLE_TAP_SKIP =
            new BooleanSetting("hushgram_story_double_tap_skip", FALSE);

    /** How far a double tap moves a video story, in seconds (#887): 1 to 30, 10 to start. */
    public static final IntegerSetting STORY_DOUBLE_TAP_SKIP_SECONDS =
            new IntegerSetting("hushgram_story_double_tap_skip_seconds", 10, false, parent(STORY_DOUBLE_TAP_SKIP))
                    .withRange(1, 30);

    /**
     * A button on the left and right edges of a story moves to the story before or after
     * ({@link app.hushgram.extension.instagram.stories.StoryMoveButtons}, #887). Read each time the
     * story viewer comes on screen. Off to start.
     */
    public static final BooleanSetting STORY_MOVE_BUTTONS =
            new BooleanSetting("hushgram_story_move_buttons", FALSE);

    /**
     * The Send message box stays off the bottom of other people's stories
     * ({@link app.hushgram.extension.instagram.stories.StoryReplyBox}). Read before each frame, and
     * a viewer opened with it on puts the box back the next time it opens with it off. Off to start.
     */
    public static final BooleanSetting HIDE_STORY_REPLY_BOX =
            new BooleanSetting("hushgram_hide_story_reply_box", FALSE);

    /**
     * The Send message box at the bottom of other people's stories loses its outline, its words get a
     * little bigger and grayer, and a message icon goes in front of them (#1145,
     * {@link app.hushgram.extension.instagram.stories.StorySlimReply}). Read before each frame. Off
     * to start.
     */
    public static final BooleanSetting SLIM_STORY_REPLY_BAR =
            new BooleanSetting("hushgram_slim_story_reply_bar", FALSE);

    /**
     * The Like button, the heart, stays off the bottom of other people's stories, and the buttons
     * beside it close up ({@link app.hushgram.extension.instagram.stories.StoryReplyBox}). Nothing is
     * liked or unliked. Read before each frame. Off to start.
     */
    public static final BooleanSetting HIDE_STORY_LIKE_BUTTON =
            new BooleanSetting("hushgram_hide_story_like_button", FALSE);

    /**
     * The Comment button stays off the bottom of other people's stories that show one
     * ({@link app.hushgram.extension.instagram.stories.StoryReplyBox}). Read before each frame. Off
     * to start.
     */
    public static final BooleanSetting HIDE_STORY_COMMENT_BUTTON =
            new BooleanSetting("hushgram_hide_story_comment_button", FALSE);

    /**
     * The Share button, the paper plane, stays off the bottom of other people's stories
     * ({@link app.hushgram.extension.instagram.stories.StoryReplyBox}). Read before each frame. Off
     * to start.
     */
    public static final BooleanSetting HIDE_STORY_SHARE_BUTTON =
            new BooleanSetting("hushgram_hide_story_share_button", FALSE);

    /**
     * The comments that float over a story, the faces of the people who wrote them and the preview
     * of the newest stay off it (#826, {@link app.hushgram.extension.instagram.stories.StoryReplyBox}).
     * Read before each frame. Off to start.
     */
    public static final BooleanSetting HIDE_STORY_COMMENTS =
            new BooleanSetting("hushgram_hide_story_comments", FALSE);

    /**
     * How high the line a story shows for writing a comment sits (#826,
     * {@link app.hushgram.extension.instagram.stories.StoryCommentLine}). Starts where Instagram puts
     * it. Read before each frame.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.stories.StoryCommentLine> STORY_COMMENT_LINE =
            new EnumSetting<>("hushgram_story_comment_line",
                    app.hushgram.extension.instagram.stories.StoryCommentLine.INSTAGRAM);

    /**
     * The row along a story's bottom moves down off the story when a large font or display size makes
     * it cover the story ({@link app.hushgram.extension.instagram.stories.StoryButtonsRoom}). Read before
     * each frame, and the row goes back the frame after it turns off. On to start.
     */
    public static final BooleanSetting KEEP_STORY_BUTTONS_BELOW =
            new BooleanSetting("hushgram_keep_story_buttons_below", TRUE);

    /**
     * Where a story card leaves black space above and below it, the header with the progress bar moves
     * up into it and the row along the story's bottom moves down to the bottom
     * ({@link app.hushgram.extension.instagram.stories.StoryButtonsRoom}, #902). Read before each frame,
     * and both go back the frame after it turns off. Off to start.
     */
    public static final BooleanSetting STORY_CONTROLS_OFF_STORY =
            new BooleanSetting("hushgram_story_controls_off_story", FALSE);

    /**
     * Under {@link #STORY_CONTROLS_OFF_STORY}: with the whole header up above the story, the progress
     * bar stays on top with the name row under it, the order Instagram draws them in, instead of the
     * name row going on top ({@link app.hushgram.extension.instagram.stories.StoryButtonsRoom}, #902).
     * Read before each frame. Off to start.
     */
    public static final BooleanSetting STORY_PROGRESS_ABOVE_NAME =
            new BooleanSetting("hushgram_story_progress_above_name", FALSE, parent(STORY_CONTROLS_OFF_STORY));

    /**
     * Under {@link #STORY_CONTROLS_OFF_STORY}: how what it moves is spaced
     * ({@link app.hushgram.extension.instagram.stories.StoryControlsSpacing}). Starts with Instagram's
     * spacing; centered in the black above the story (#948) or an even gap between every part (#957)
     * are the choices. Read before each frame.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.stories.StoryControlsSpacing> STORY_CONTROLS_SPACING =
            new EnumSetting<>("hushgram_story_controls_spacing",
                    app.hushgram.extension.instagram.stories.StoryControlsSpacing.INSTAGRAM, parent(STORY_CONTROLS_OFF_STORY));

    /**
     * The font files picked in settings show up in the story text editor alongside Instagram's own fonts
     * ({@link app.hushgram.extension.instagram.stories.StoryFonts}). Read each time the editor lists
     * its fonts. Off to start, and turned on when a font is added.
     */
    public static final BooleanSetting STORY_FONTS =
            new BooleanSetting("hushgram_story_fonts", FALSE);

    /**
     * Emoji in story text draw from an emoji font file picked in settings
     * ({@link app.hushgram.extension.instagram.stories.StoryEmoji}). Read each time the story text
     * changes. Off to start, and turned on only once a picked file loads as a font.
     */
    public static final BooleanSetting STORY_EMOJI =
            new BooleanSetting("hushgram_story_emoji", FALSE);

    /**
     * Location, mention and hashtag stickers draw their text in the first of the story fonts picked in
     * settings ({@link app.hushgram.extension.instagram.stories.StoryFonts#stickerText}, #275). Read
     * each time the story composer makes one of those stickers. Off to start.
     */
    public static final BooleanSetting STORY_FONT_STICKERS =
            new BooleanSetting("hushgram_story_font_stickers", FALSE, parent(STORY_FONTS));

    /**
     * A post shared to your story gets the card the iPhone app draws for it: a wider card, a soft
     * shadow and a semibold name ({@link app.hushgram.extension.instagram.stories.SharedPostLook}).
     * Read each time the story composer builds or draws the sticker. Off to start.
     */
    public static final BooleanSetting IOS_SHARED_POST_LOOK =
            new BooleanSetting("hushgram_ios_shared_post_look", FALSE);

    /**
     * Under {@link #IOS_SHARED_POST_LOOK}: how dark the shadows under a shared post's card and its name are,
     * in percent of the iOS look, from a slider (#968). Read each time the sticker is built or drawn.
     */
    public static final IntegerSetting IOS_SHARED_POST_SHADOW =
            new IntegerSetting("hushgram_ios_shared_post_shadow_percent", 100, false, parent(IOS_SHARED_POST_LOOK))
                    .withRange(0, 300);

    /**
     * Under {@link #IOS_SHARED_POST_LOOK}: how big the name on a shared post's card is, in percent of the iOS look's
     * size, from a slider (#1284). Read as each sticker is built, so a change shows on the next one.
     */
    public static final IntegerSetting IOS_SHARED_POST_NAME_SIZE =
            new IntegerSetting("hushgram_ios_shared_post_name_size_percent", 100, false, parent(IOS_SHARED_POST_LOOK))
                    .withRange(50, 150);

    /**
     * Under {@link #IOS_SHARED_POST_LOOK}: the name on a shared post's card is drawn in a font file picked for it,
     * at the look's semibold weight, or in the first of the story fonts until one is picked (#968). Read each time
     * the story composer builds the sticker. Off to start, and turned on only once a picked file loads as a font.
     */
    public static final BooleanSetting IOS_SHARED_POST_FONT =
            new BooleanSetting("hushgram_ios_shared_post_font", FALSE, parent(IOS_SHARED_POST_LOOK));

    /**
     * A post shared to your story leaves out the profile picture and the ring around it beside the name
     * on its card (#1064, {@link app.hushgram.extension.instagram.stories.SharedPostLook#avatar}). The
     * name stays where it was. Read each time the story composer draws the sticker, with or without the
     * iOS look. Off to start.
     */
    public static final BooleanSetting HIDE_SHARED_POST_AVATAR =
            new BooleanSetting("hushgram_hide_shared_post_avatar", FALSE);

    /**
     * A video story is prepared the way Instagram prepares it with its own "Upload at highest quality"
     * setting on, at 1080p and 9 Mbps ({@link app.hushgram.extension.instagram.stories.StoryUploadQuality}). The server still
     * keeps story videos at 720p.
     * Read as each upload is prepared, so a change applies to the next story posted. Off to start.
     */
    public static final BooleanSetting UPLOAD_STORIES_AT_FULL_QUALITY =
            new BooleanSetting("hushgram_upload_stories_at_full_quality", FALSE);

    /**
     * Under {@link #UPLOAD_STORIES_AT_FULL_QUALITY}: whether it covers only video stories or every
     * video upload, posts and reels too (#37). Stories to start, as the switch has always worked.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.stories.UploadScope> UPLOAD_QUALITY_APPLIES_TO =
            new EnumSetting<>("hushgram_upload_quality_applies_to", app.hushgram.extension.instagram.stories.UploadScope.STORIES,
                    parent(UPLOAD_STORIES_AT_FULL_QUALITY));

    /**
     * Under {@link #UPLOAD_STORIES_AT_FULL_QUALITY}: the least video bitrate an upload it covers is
     * prepared at (#37). Instagram's own to start, which leaves the bitrate it works out.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.stories.UploadBitrate> UPLOAD_VIDEO_BITRATE =
            new EnumSetting<>("hushgram_upload_video_bitrate", app.hushgram.extension.instagram.stories.UploadBitrate.INSTAGRAM,
                    parent(UPLOAD_STORIES_AT_FULL_QUALITY));

    /** Under {@link #UPLOAD_STORIES_AT_FULL_QUALITY}: the least video width an upload it covers asks for (#37). */
    public static final EnumSetting<app.hushgram.extension.instagram.stories.UploadResolution> UPLOAD_VIDEO_RESOLUTION =
            new EnumSetting<>("hushgram_upload_video_resolution", app.hushgram.extension.instagram.stories.UploadResolution.INSTAGRAM,
                    parent(UPLOAD_STORIES_AT_FULL_QUALITY));

    /** Under {@link #UPLOAD_STORIES_AT_FULL_QUALITY}: the least frame rate an upload it covers is encoded at (#37). */
    public static final EnumSetting<app.hushgram.extension.instagram.stories.UploadFrameRate> UPLOAD_FRAME_RATE =
            new EnumSetting<>("hushgram_upload_frame_rate", app.hushgram.extension.instagram.stories.UploadFrameRate.INSTAGRAM,
                    parent(UPLOAD_STORIES_AT_FULL_QUALITY));

    /** Under {@link #UPLOAD_STORIES_AT_FULL_QUALITY}: the least JPEG quality a photo being prepared gets (#37). */
    public static final EnumSetting<app.hushgram.extension.instagram.stories.UploadPhotoQuality> UPLOAD_PHOTO_QUALITY =
            new EnumSetting<>("hushgram_upload_photo_quality", app.hushgram.extension.instagram.stories.UploadPhotoQuality.INSTAGRAM,
                    parent(UPLOAD_STORIES_AT_FULL_QUALITY));

    /** Under {@link #UPLOAD_STORIES_AT_FULL_QUALITY}: the longest side a photo being prepared may keep (#37). */
    public static final EnumSetting<app.hushgram.extension.instagram.stories.UploadPhotoSize> UPLOAD_PHOTO_SIZE =
            new EnumSetting<>("hushgram_upload_photo_size", app.hushgram.extension.instagram.stories.UploadPhotoSize.INSTAGRAM,
                    parent(UPLOAD_STORIES_AT_FULL_QUALITY));

    /**
     * The first feed video of a Home session starts with its sound on, through the video's own sound
     * flag, when the phone's ringer is on and its volume is up
     * ({@link app.hushgram.extension.instagram.feed.FeedSound}). Off to start.
     */
    public static final BooleanSetting START_FEED_VIDEOS_WITH_SOUND =
            new BooleanSetting("hushgram_start_feed_videos_with_sound", FALSE);

    /**
     * {@link #START_FEED_VIDEOS_WITH_SOUND} leaves the phone's ringer out of it: on silent or vibrate the
     * first feed video still starts with its sound, as long as the media volume is up
     * ({@link app.hushgram.extension.instagram.feed.FeedSound}). Off to start (#762).
     */
    public static final BooleanSetting START_FEED_VIDEOS_ON_SILENT =
            new BooleanSetting("hushgram_start_feed_videos_on_silent", FALSE, parent(START_FEED_VIDEOS_WITH_SOUND));

    /**
     * Every feed video starts with its sound off, even with the account's audio state on, which Reels
     * share, so reels keep their sound and the feed stays quiet. The account's state is left alone.
     * Wins over {@link #START_FEED_VIDEOS_WITH_SOUND} when both are on. Off to start (#718).
     */
    public static final BooleanSetting START_FEED_VIDEOS_MUTED =
            new BooleanSetting("hushgram_start_feed_videos_muted", FALSE);

    /**
     * A tap on the video playing in a feed pauses it in place of Instagram's own tap there, which
     * opens some videos in Reels. It also plays a paused video again when it still can, though the
     * feed can reclaim a paused video's player first
     * ({@link app.hushgram.extension.instagram.feed.FeedTapPause}). Off to start.
     */
    public static final BooleanSetting TAP_FEED_VIDEO_TO_PAUSE =
            new BooleanSetting("hushgram_tap_feed_video_to_pause", FALSE);

    /**
     * A tap on a feed video, or on the end screen a finished feed reel shows, no longer opens it in Reels
     * (#706, {@link app.hushgram.extension.instagram.feed.FeedTapPause}). With {@link #TAP_FEED_VIDEO_TO_PAUSE}
     * on, a tap on the playing video still pauses it, and the end screen's buttons still go where they say.
     * Off to start.
     */
    public static final BooleanSetting FEED_TAPS_STAY_IN_FEED =
            new BooleanSetting("hushgram_feed_taps_stay_in_feed", FALSE);

    /**
     * With {@link #TAP_FEED_VIDEO_TO_PAUSE} on, only a tap in the middle of a feed video, where Instagram draws its play
     * button, pauses or plays it, and a tap anywhere else goes to Instagram, which opens Reels unless
     * {@link #FEED_TAPS_STAY_IN_FEED} keeps it in the feed (#706,
     * {@link app.hushgram.extension.instagram.feed.FeedTapPause}). Off to start.
     */
    public static final BooleanSetting FEED_TAP_MIDDLE_ONLY =
            new BooleanSetting("hushgram_feed_tap_middle_only", FALSE, parent(TAP_FEED_VIDEO_TO_PAUSE));

    /**
     * With {@link #TAP_FEED_VIDEO_TO_PAUSE} on, a tap on the playing feed video shows a pause button in its middle
     * while it keeps playing, a tap on that button pauses it, and a tap anywhere else while it shows goes to
     * Instagram, which opens Reels unless {@link #FEED_TAPS_STAY_IN_FEED} keeps it in the feed (#706,
     * {@link app.hushgram.extension.instagram.feed.FeedTapPause}). Off to start.
     */
    public static final BooleanSetting FEED_TAP_BUTTON_FIRST =
            new BooleanSetting("hushgram_feed_tap_button_first", FALSE, parent(TAP_FEED_VIDEO_TO_PAUSE));

    /**
     * A speed button beside the sound button on the video playing in a feed, whose tap picks a speed from 0.5x to 3x
     * for that video alone (#976, {@link app.hushgram.extension.instagram.feed.FeedSpeedButton}). Rides on the Hold
     * for 2x on feed videos patch, with its own switch. Read on every progress, so it needs no restart. Off to start.
     */
    public static final BooleanSetting FEED_SPEED_BUTTON = new BooleanSetting("hushgram_feed_speed_button", FALSE);

    /**
     * A press held on a video in a feed plays it at 2x until the finger lifts, with Instagram's own
     * speed-up ({@link app.hushgram.extension.instagram.feed.FeedHoldSpeed}). Off to start.
     */
    public static final BooleanSetting HOLD_FEED_VIDEO_FAST =
            new BooleanSetting("hushgram_hold_feed_video_fast", FALSE);

    /**
     * A feed video held for 2x under {@link #HOLD_FEED_VIDEO_FAST} stays at 2x when the finger lifts,
     * until the next hold's lift ({@link app.hushgram.extension.instagram.feed.FeedHoldSpeed#lifted}).
     * Read on every lift, so it needs no restart. Off to start (#552).
     */
    public static final BooleanSetting HOLD_FEED_VIDEO_KEEP =
            new BooleanSetting("hushgram_hold_feed_video_keep", FALSE, parent(HOLD_FEED_VIDEO_FAST));

    /**
     * With {@link #HOLD_FEED_VIDEO_KEEP} on, only a hold of about 3 seconds keeps 2x, and a shorter one
     * goes back to normal speed when the finger lifts
     * ({@link app.hushgram.extension.instagram.feed.FeedHoldSpeed#LONG_HOLD_MS}). Read on every lift,
     * so it needs no restart. Off to start (#552).
     */
    public static final BooleanSetting HOLD_FEED_VIDEO_KEEP_LONG =
            new BooleanSetting("hushgram_hold_feed_video_keep_long", FALSE, parent(HOLD_FEED_VIDEO_KEEP));

    /**
     * A feed video {@link #HOLD_FEED_VIDEO_KEEP} keeps at 2x after the lift wears HushGram's 2x label across its top,
     * and keeps the look it has while held, until its speed goes back to normal
     * ({@link app.hushgram.extension.instagram.feed.FeedHoldSpeed#keptLabel},
     * {@link app.hushgram.extension.instagram.feed.FeedHoldSpeed#showsKept}). Read on every lift, so it needs no
     * restart. Off to start (#860).
     */
    public static final BooleanSetting HOLD_FEED_VIDEO_KEEP_BADGE =
            new BooleanSetting("hushgram_hold_feed_video_keep_badge", FALSE, parent(HOLD_FEED_VIDEO_KEEP));

    /**
     * A feed video held for 2x under {@link #HOLD_FEED_VIDEO_FAST} keeps its look: the name over it
     * stays, and Instagram's 2x and time labels don't come up
     * ({@link app.hushgram.extension.instagram.feed.FeedHoldSpeed#keepsLook}). Read on every press, so
     * it needs no restart. Off to start (#552).
     */
    public static final BooleanSetting HOLD_FEED_VIDEO_KEEP_NAME =
            new BooleanSetting("hushgram_hold_feed_video_keep_name", FALSE, parent(HOLD_FEED_VIDEO_FAST));

    /**
     * With {@link #HOLD_FEED_VIDEO_FAST} on, a hold on the middle third of a feed video pauses it until the finger
     * lifts, and only a hold on its left or right third plays it at 2x (#639,
     * {@link app.hushgram.extension.instagram.feed.FeedHoldSpeed#middlePauses}). Read on every press, so it needs no
     * restart. Off to start.
     */
    public static final BooleanSetting HOLD_FEED_VIDEO_MIDDLE_PAUSES =
            new BooleanSetting("hushgram_hold_feed_video_middle_pauses", FALSE, parent(HOLD_FEED_VIDEO_FAST));

    /**
     * A seek bar along the bottom of the video playing in a feed, which moves the video to where a
     * drag lets go ({@link app.hushgram.extension.instagram.feed.FeedSeekBar}). Off to start.
     */
    public static final BooleanSetting FEED_SEEK_BAR =
            new BooleanSetting("hushgram_feed_seek_bar", FALSE);

    /**
     * A small button on the bottom start of a feed video that shows or hides its seek bar with one tap
     * (#437, {@link app.hushgram.extension.instagram.feed.FeedSeekBar}). A tap flips {@link #FEED_SEEK_BAR}.
     * Off to start.
     */
    public static final BooleanSetting FEED_SEEK_BUTTON =
            new BooleanSetting("hushgram_feed_seek_button", FALSE);

    /**
     * No seek bar, toggle button or time on a feed post that isn't a video but plays a song, a photo or a
     * carousel of photos (#912, {@link app.hushgram.extension.instagram.feed.FeedSeekBar}). Videos keep theirs.
     * Read as the bar updates. Off to start.
     */
    public static final BooleanSetting FEED_SEEK_SKIP_MUSIC_PHOTOS =
            new BooleanSetting("hushgram_feed_seek_bar_skip_music_photos", FALSE, parentsAny(FEED_SEEK_BAR, FEED_SEEK_BUTTON));

    /**
     * How the seek bar on feed videos looks (#471, {@link app.hushgram.extension.instagram.feed.GlassSeekBar}):
     * solid white, as it always was, see-through, or white on frosted glass that blurs the video under it.
     * Starts solid. Read as the bar updates. Either switch above it gives it a bar to dress, since
     * {@link #FEED_SEEK_BUTTON} shows the bar with {@link #FEED_SEEK_BAR} off.
     */
    public static final EnumSetting<OverlayLook> FEED_SEEK_BAR_LOOK =
            new EnumSetting<>("hushgram_feed_seek_bar_look", OverlayLook.SOLID, parentsAny(FEED_SEEK_BAR, FEED_SEEK_BUTTON));

    /**
     * The seek bar on feed videos sits right on the video's bottom edge instead of a little above it
     * (#567, {@link app.hushgram.extension.instagram.feed.FeedSeekBar}). Read as the bar updates. Off to start.
     */
    public static final BooleanSetting FEED_SEEK_BAR_ON_EDGE =
            new BooleanSetting("hushgram_feed_seek_bar_on_edge", FALSE, parentsAny(FEED_SEEK_BAR, FEED_SEEK_BUTTON));

    /**
     * The time played and the video's length over the middle of the seek bar on feed videos, "0:12 / 0:45"
     * (#711, {@link app.hushgram.extension.instagram.feed.FeedSeekBar}). Read as the bar updates. Off to start.
     */
    public static final BooleanSetting FEED_SEEK_TIME =
            new BooleanSetting("hushgram_feed_seek_bar_time", FALSE, parentsAny(FEED_SEEK_BAR, FEED_SEEK_BUTTON));

    /**
     * The time over the feed seek bar counts down what's left, "-0:33 / 0:45" (#711). A tap on the time
     * flips it. Off to start.
     */
    public static final BooleanSetting FEED_SEEK_TIME_LEFT =
            new BooleanSetting("hushgram_feed_seek_bar_time_left", FALSE, parent(FEED_SEEK_TIME));

    /**
     * The time over the feed seek bar sits in the bottom start corner, under Instagram's tags button,
     * instead of over the bar's middle (#711). Read as the bar updates. Off to start.
     */
    public static final BooleanSetting FEED_SEEK_TIME_UNDER_TAGS =
            new BooleanSetting("hushgram_feed_seek_bar_time_under_tags", FALSE, parent(FEED_SEEK_TIME));

    /**
     * The time over the feed seek bar sits in the video's top end corner instead, under anything
     * Instagram shows there, like its countdown or a carousel's count (#788). Rests while
     * {@link #FEED_SEEK_TIME_UNDER_TAGS} is on, which wins over it, so the two can't both look on.
     * Read as the bar updates. Off to start.
     */
    public static final BooleanSetting FEED_SEEK_TIME_TOP =
            new BooleanSetting("hushgram_feed_seek_bar_time_top", FALSE, new Setting.Availability() {
                @Override public boolean isAvailable() {
                    return FEED_SEEK_TIME.savedValue() && FEED_SEEK_TIME.isAvailable()
                            && !FEED_SEEK_TIME_UNDER_TAGS.savedValue();
                }

                @Override public List<Setting<?>> getParentSettings() {
                    return Collections.singletonList(FEED_SEEK_TIME);
                }
            });

    /**
     * Instagram's countdown of the time left in a feed video's top corner stays hidden (#788,
     * {@link app.hushgram.extension.instagram.feed.FeedSeekBar#countdown}). Read each time Instagram
     * shows or hides it. Off to start.
     */
    public static final BooleanSetting FEED_HIDE_COUNTDOWN =
            new BooleanSetting("hushgram_feed_hide_countdown", FALSE);

    /**
     * A double tap on the left or right third of the video playing in a feed moves it back or ahead
     * {@link #FEED_DOUBLE_TAP_SKIP_SECONDS} instead of liking the post (#562,
     * {@link app.hushgram.extension.instagram.feed.FeedDoubleTapSkip}). Off to start.
     */
    public static final BooleanSetting FEED_DOUBLE_TAP_SKIP =
            new BooleanSetting("hushgram_feed_double_tap_skip", FALSE);

    /**
     * Under {@link #FEED_DOUBLE_TAP_SKIP}: how many seconds a double tap moves a feed video, from a slider
     * (#645). Read at each double tap, so a change shows without a restart.
     */
    public static final IntegerSetting FEED_DOUBLE_TAP_SKIP_SECONDS =
            new IntegerSetting("hushgram_feed_double_tap_skip_seconds", 10, false, parent(FEED_DOUBLE_TAP_SKIP))
                    .withRange(5, 30);

    /**
     * Under {@link #FEED_DOUBLE_TAP_SKIP}: a pair of arrows flashes on the side a double tap skipped to,
     * with the seconds under them. On to start, off keeps the skip without the flash (#562).
     */
    public static final BooleanSetting FEED_SKIP_ARROWS =
            new BooleanSetting("hushgram_feed_double_tap_skip_arrows", TRUE, parent(FEED_DOUBLE_TAP_SKIP));

    /**
     * Home moves on to the next post by itself: a video post when its video starts over or ends, any
     * other post after {@link #FEED_AUTO_SCROLL_SECONDS}, and a touch holds it (#660,
     * {@link app.hushgram.extension.instagram.feed.FeedAutoScroll}). Off to start.
     */
    public static final BooleanSetting FEED_AUTO_SCROLL =
            new BooleanSetting("hushgram_feed_auto_scroll", FALSE);

    /**
     * Under {@link #FEED_AUTO_SCROLL}: how many seconds a photo or carousel stays before Home moves on,
     * from a slider (#660). Read at each post, so a change shows without a restart.
     */
    public static final IntegerSetting FEED_AUTO_SCROLL_SECONDS =
            new IntegerSetting("hushgram_feed_auto_scroll_seconds", 6, false, parent(FEED_AUTO_SCROLL))
                    .withRange(3, 30);

    /**
     * Blocking someone takes their posts out of Home as soon as the block goes through, instead of
     * after Home is refreshed (#861, {@link app.hushgram.extension.instagram.feed.BlockedPosts}). Off to start.
     */
    public static final BooleanSetting HIDE_BLOCKED_POSTS =
            new BooleanSetting("hushgram_hide_blocked_posts", FALSE);

    /**
     * The message Instagram shows at the bottom of the screen once a block is sent doesn't show (#888,
     * {@link app.hushgram.extension.instagram.feed.BlockedPosts#skipsMessage}). The block itself goes
     * through as always. Off to start.
     */
    public static final BooleanSetting SKIP_BLOCK_MESSAGE =
            new BooleanSetting("hushgram_skip_block_message", FALSE);

    /**
     * A long press on a feed photo shows it zoomed in around the finger until the finger lifts, in
     * place of Instagram's own long press there ({@link app.hushgram.extension.instagram.feed.LongPressZoom}).
     * Off to start.
     */
    public static final BooleanSetting LONG_PRESS_TO_ZOOM =
            new BooleanSetting("hushgram_long_press_to_zoom", FALSE);

    /**
     * Under {@link #LONG_PRESS_TO_ZOOM}: the zoom stays up after the finger lifts, to drag and pinch,
     * until a tap or Back closes it (#149). Off to start, so a lift closes it.
     */
    public static final BooleanSetting LONG_PRESS_ZOOM_STAYS_OPEN =
            new BooleanSetting("hushgram_long_press_zoom_stays_open", FALSE, parent(LONG_PRESS_TO_ZOOM));

    /**
     * A long press on a post in a feed opens the photo or video showing full screen, a video with a
     * slider ({@link app.hushgram.extension.instagram.download.PostFullScreen}, #505). Off to start. It
     * works without {@link #LONG_PRESS_TO_ZOOM} and goes first when both are on.
     */
    public static final BooleanSetting LONG_PRESS_FULL_SCREEN =
            new BooleanSetting("hushgram_long_press_full_screen", FALSE);

    /**
     * The picture, video and carousel pages of a post in Home and Following are cut at rounded corners
     * ({@link app.hushgram.extension.instagram.feed.RoundedCorners}). Stories, the profile grid, Explore
     * and the Reels tab stay as Instagram draws them. Off to start, so no frame is touched.
     */
    public static final BooleanSetting ROUNDED_POST_CORNERS =
            new BooleanSetting("hushgram_rounded_post_corners", FALSE);

    /**
     * A reel's video in the Reels tab and wherever a reel opens full screen is cut at rounded corners
     * ({@link app.hushgram.extension.instagram.feed.ReelCorners}, #362), with the seek bar, captions and
     * buttons left whole. Part of the Rounded post corners patch. Off to start.
     */
    public static final BooleanSetting ROUNDED_REEL_CORNERS =
            new BooleanSetting("hushgram_rounded_reel_corners", FALSE);

    /**
     * A story's photo or video, wherever stories open, is cut at rounded corners
     * ({@link app.hushgram.extension.instagram.feed.StoryCorners}, #363, #368), with the progress bar,
     * header and stickers left whole. Part of the Rounded post corners patch. Off to start.
     */
    public static final BooleanSetting ROUNDED_STORY_CORNERS =
            new BooleanSetting("hushgram_rounded_story_corners", FALSE);

    /**
     * Under {@link #ROUNDED_POST_CORNERS}, {@link #ROUNDED_REEL_CORNERS} and {@link #ROUNDED_STORY_CORNERS}:
     * how round the corners are. Small to start.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.feed.CornerSize> ROUNDED_CORNER_SIZE =
            new EnumSetting<>("hushgram_rounded_corner_size", app.hushgram.extension.instagram.feed.CornerSize.SMALL,
                    parentsAny(ROUNDED_POST_CORNERS, ROUNDED_REEL_CORNERS, ROUNDED_STORY_CORNERS));

    /**
     * Under the three rounded corners switches: each rounded post, reel and story is drawn a little smaller
     * about its middle, with a gap as wide as the corner on its left and right, so the rounded shape sits
     * centered rather than against the screen's sides ({@link app.hushgram.extension.instagram.feed.InsetFrames},
     * #1003). Off to start.
     */
    public static final BooleanSetting INSET_ROUNDED_MEDIA =
            new BooleanSetting("hushgram_inset_rounded_media", FALSE,
                    parentsAny(ROUNDED_POST_CORNERS, ROUNDED_REEL_CORNERS, ROUNDED_STORY_CORNERS));

    /**
     * A feed carousel's page sits inset with the next page's edge showing at the right
     * ({@link app.hushgram.extension.instagram.feed.CarouselPeek}, #361). Part of the Rounded post
     * corners patch. Off to start.
     */
    public static final BooleanSetting PEEK_CAROUSEL_PAGES =
            new BooleanSetting("hushgram_peek_carousel_pages", FALSE);

    /**
     * A back and a next arrow over each feed carousel ({@link app.hushgram.extension.instagram.feed.CarouselArrows},
     * #417). Off to start.
     */
    public static final BooleanSetting CAROUSEL_ARROWS =
            new BooleanSetting("hushgram_carousel_arrows", FALSE);

    /**
     * Puts {@link #CAROUSEL_ARROWS}' next arrow over a carousel's left edge and its back arrow over the
     * right (#981), for a left thumb. Each arrow keeps its look and the way it moves. Read each time the
     * arrows are placed. Off to start.
     */
    public static final BooleanSetting CAROUSEL_ARROWS_SWAPPED =
            new BooleanSetting("hushgram_carousel_arrows_swapped", FALSE, parent(CAROUSEL_ARROWS));

    /**
     * A feed carousel's page dots on a round pill over the bottom of its photo, in place of Instagram's own dots
     * under it ({@link app.hushgram.extension.instagram.feed.CarouselArrows}, #419). Off to start.
     */
    public static final BooleanSetting CAROUSEL_DOTS_PILL =
            new BooleanSetting("hushgram_carousel_dots_pill", FALSE);

    /** Takes Instagram's own page number, like 3/5, off a carousel post (#581). Off to start. */
    public static final BooleanSetting CAROUSEL_HIDE_NUMBER =
            new BooleanSetting("hushgram_carousel_hide_number", FALSE);

    /**
     * A swipe past a carousel post's last page slides back to its first, and one back from the first
     * slides on to the last ({@link app.hushgram.extension.instagram.feed.CarouselEndless}, #1009).
     * Read at the end of each swipe. Off to start.
     */
    public static final BooleanSetting CAROUSEL_ENDLESS =
            new BooleanSetting("hushgram_carousel_endless", FALSE);

    /**
     * How {@link #CAROUSEL_DOTS_PILL}'s pill looks (#471): solid, as it always was, see-through, or frosted
     * glass that blurs the page under it. Starts solid, so no one's pill changes until they pick. Read as
     * each frame is about to draw. It isn't a switch: the switch above it is.
     */
    public static final EnumSetting<OverlayLook> CAROUSEL_PILL_LOOK =
            new EnumSetting<>("hushgram_carousel_pill_look", OverlayLook.SOLID, parent(CAROUSEL_DOTS_PILL));

    /**
     * A soft glow in a post's or a reel's own colors around it ({@link app.hushgram.extension.instagram.feed.AmbientLight},
     * #416). Only a stage's background is wrapped, so off or paused, every stage has its own back at once. Off to start.
     */
    public static final BooleanSetting AMBIENT_LIGHT =
            new BooleanSetting("hushgram_ambient_light", FALSE);

    /**
     * The same glow in the bands around a story that doesn't fill the screen (#420), part of the Ambient light patch.
     * Shares the spread and the speed. Off to start.
     */
    public static final BooleanSetting AMBIENT_LIGHT_STORIES =
            new BooleanSetting("hushgram_ambient_light_stories", FALSE);

    /** Under {@link #AMBIENT_LIGHT} or {@link #AMBIENT_LIGHT_STORIES}: how far the glow reaches. Medium to start. */
    public static final EnumSetting<app.hushgram.extension.instagram.feed.AmbientSpread> AMBIENT_LIGHT_SPREAD =
            new EnumSetting<>("hushgram_ambient_light_spread", app.hushgram.extension.instagram.feed.AmbientSpread.MEDIUM,
                    parentsAny(AMBIENT_LIGHT, AMBIENT_LIGHT_STORIES));

    /** Under {@link #AMBIENT_LIGHT} or {@link #AMBIENT_LIGHT_STORIES}: how quickly the glow follows a video. Medium to start. */
    public static final EnumSetting<app.hushgram.extension.instagram.feed.AmbientSpeed> AMBIENT_LIGHT_SPEED =
            new EnumSetting<>("hushgram_ambient_light_speed", app.hushgram.extension.instagram.feed.AmbientSpeed.MEDIUM,
                    parentsAny(AMBIENT_LIGHT, AMBIENT_LIGHT_STORIES));

    /** Under {@link #AMBIENT_LIGHT}: fades a post's picture into its glow at the edges (#510). Off to start. */
    public static final BooleanSetting AMBIENT_LIGHT_BLEND =
            new BooleanSetting("hushgram_ambient_light_blend", FALSE, parent(AMBIENT_LIGHT));
}
