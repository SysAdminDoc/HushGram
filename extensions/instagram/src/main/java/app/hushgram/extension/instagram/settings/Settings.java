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

import app.hushgram.extension.instagram.download.DownloadQuality;
import app.hushgram.extension.instagram.download.FileNameTemplate;
import app.hushgram.extension.instagram.download.HoldFingers;
import app.hushgram.extension.instagram.download.HoldTime;
import app.hushgram.extension.instagram.download.SaveFolder;
import app.hushgram.extension.instagram.feed.CaptionLines;
import app.hushgram.extension.instagram.feed.FeedSeekShape;
import app.hushgram.extension.instagram.feed.OverlayLook;
import app.hushgram.extension.instagram.feed.SeekShape;
import app.hushgram.extension.instagram.media.PlaybackQuality;
import app.hushgram.extension.instagram.media.TapToPlayScope;
import app.hushgram.extension.instagram.profile.ProfileTabs;
import app.hushgram.extension.instagram.stories.StoryBarThickness;
import app.hushgram.extension.instagram.stories.StoryButtonsPlace;
import app.hushgram.extension.instagram.stories.StoryMentionsLook;
import app.hushgram.extension.instagram.stories.StorySeekBarPosition;
import app.hushgram.extension.instagram.stories.StoryRingColor;
import app.hushgram.extension.instagram.stories.StoryRingSize;
import app.hushgram.extension.instagram.stories.StoryRingThickness;
import app.hushgram.extension.instagram.stories.StoryTimeMode;
import app.hushgram.extension.instagram.stories.TrayBadge;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.EnumSetting;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.LongSetting;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.StringSetting;

import java.util.Collections;
import java.util.List;

/**
 * The switches behind the hooks that ask before they act.
 *
 * <p>A switch's default is the second argument of its {@link BooleanSetting}. Morphe Manager's simple
 * mode picks nearly every patch, so a switch that changes what Instagram does starts off and the
 * reader turns it on here. The few that start on were in the default selection before that, and
 * kept their switches. While HushGram is paused, safe mode included
 * ({@link app.hushgram.extension.shared.settings.HushgramPause}), a switch answers off and the hook
 * behind it takes Instagram's own path.
 */
@SuppressWarnings("unused")
public class Settings extends BaseSettings {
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

    /**
     * Meta AI in the search bars: the Search tab's ("Search with Meta AI") and the one at the top of
     * your messages ("Search or ask Meta AI"), and the "Ask a follow-up…" bar under search results.
     */
    public static final BooleanSetting HIDE_META_AI_SEARCH =
            new BooleanSetting("hushgram_hide_meta_ai_search", TRUE, true);

    /** Meta AI's units in the home feed: Vibes videos, Meta AI chats and Imagine pictures. */
    public static final BooleanSetting HIDE_META_AI_POSTS =
            new BooleanSetting("hushgram_hide_meta_ai_posts", TRUE);

    /**
     * About this reel at the top of a reel's More menu, in Reels and in the feed: the generated
     * summary, its Sources and the Ask Meta AI box. The menu's other options stay. Off to start.
     */
    public static final BooleanSetting HIDE_ABOUT_THIS_REEL =
            new BooleanSetting("hushgram_hide_about_this_reel", FALSE);

    /** Only the Ask Meta AI box under About this reel's summary. Off to start. */
    public static final BooleanSetting HIDE_ASK_META_AI =
            new BooleanSetting("hushgram_hide_ask_meta_ai", FALSE);

    /**
     * Meta AI's target ("hatch", shown as Muse on some accounts) in the row at the bottom of the
     * share sheet, and its cell in the sheet's grid of people (#879). Both are built each time the
     * sheet opens, and the grid's cell again on each search. Off to start.
     */
    public static final BooleanSetting HIDE_META_AI_SHARE_TARGET =
            new BooleanSetting("hushgram_hide_meta_ai_share_target", FALSE);

    /**
     * The Meet Muse card (Try Muse button) among a profile's banners, built from the profile's data
     * each time the profile or Edit featured opens, and the same card as a quick promotion at the
     * top of Home's feed or your profile. Off to start, like every part added to Hide
     * Meta AI after its first two, so an update never takes the card away unasked.
     */
    public static final BooleanSetting HIDE_META_AI_PROFILE_BANNER =
            new BooleanSetting("hushgram_hide_meta_ai_profile_banner", FALSE);

    /**
     * The Muse button (the blue m) in your own profile's top bar, left out each time the bar is
     * built. Your username, the menu and the bar's other buttons stay. Off to start, like every part
     * added to Hide Meta AI after its first two.
     */
    public static final BooleanSetting HIDE_META_AI_PROFILE_BUTTON =
            new BooleanSetting("hushgram_hide_meta_ai_profile_button", FALSE);

    /**
     * The Blend invite button on a reel, in the Reels viewer and the clips viewer. Everything else
     * on the reel stays. Off to start, since Blend isn't Meta AI and the other switches here don't
     * ask for it.
     */
    public static final BooleanSetting HIDE_META_AI_BLEND =
            new BooleanSetting("hushgram_hide_meta_ai_blend", FALSE);

    /**
     * Meta AI's tool credit at the top of a story (Restyled with Meta AI and its Try it link, and the
     * like), one of the lines the story's header cycles through, and the restyle credit in a reel's
     * byline and pill row. Music, effects, the AI info label and its other lines stay. Off to start,
     * like every part added to Hide Meta AI after its first two. The key keeps its first name, so a
     * saved choice carries over.
     */
    public static final BooleanSetting HIDE_META_AI_STORY_CREDIT =
            new BooleanSetting("hushgram_hide_meta_ai_story_credit", FALSE);

    /** The grid of posts and reels under the Search tab's bar. Search and its results stay. Off to start. */
    public static final BooleanSetting HIDE_EXPLORE_GRID =
            new BooleanSetting("hushgram_hide_explore_grid", FALSE);

    /**
     * The tall reels, one tile wide and two rows high, that {@link app.hushgram.extension.instagram.explore.ExploreGrid}
     * leaves out of Explore's grid with the posts in their block (#880). Pages read after the
     * switch changes follow it. Off to start.
     */
    public static final BooleanSetting HIDE_EXPLORE_TALL_REELS =
            new BooleanSetting("hushgram_hide_explore_tall_reels", FALSE);

    /**
     * The wide videos, the whole grid's width or two tiles wide and a row tall, that
     * {@link app.hushgram.extension.instagram.explore.ExploreGrid} leaves out of Explore's grid
     * (#985), and the single landscape videos (not reels) among a grid section's square tiles.
     * Pages read after the switch changes follow it. Off to start.
     */
    public static final BooleanSetting HIDE_EXPLORE_WIDE_VIDEOS =
            new BooleanSetting("hushgram_hide_explore_wide_videos", FALSE);

    /**
     * The Suggested for you accounts {@link app.hushgram.extension.instagram.explore.SearchSuggestions}
     * leaves out of what shows when you tap the search bar. Recent searches stay. Off to start.
     */
    public static final BooleanSetting HIDE_SEARCH_SUGGESTIONS =
            new BooleanSetting("hushgram_hide_search_suggestions", FALSE);

    /**
     * The You may also like block {@link app.hushgram.extension.instagram.explore.SearchRecommendations}
     * leaves out of the end of search results. The results stay. Off to start.
     */
    public static final BooleanSetting HIDE_SEARCH_RECOMMENDATIONS =
            new BooleanSetting("hushgram_hide_search_recommendations", FALSE);

    /**
     * Search results keep only the posts Instagram dates from {@link #SEARCH_DATE_FROM} through
     * {@link #SEARCH_DATE_TO} ({@link app.hushgram.extension.instagram.explore.SearchDates}, #898).
     * It filters what Instagram sent back. Off to start.
     */
    public static final BooleanSetting FILTER_SEARCH_BY_DATE =
            new BooleanSetting("hushgram_filter_search_by_date", FALSE);

    /** The first day search results keep, saved as yyyy-MM-dd, or blank for today. */
    public static final StringSetting SEARCH_DATE_FROM =
            new StringSetting("hushgram_search_date_from", "", parent(FILTER_SEARCH_BY_DATE));

    /** The last day search results keep, saved as yyyy-MM-dd, or blank for today. */
    public static final StringSetting SEARCH_DATE_TO =
            new StringSetting("hushgram_search_date_to", "", parent(FILTER_SEARCH_BY_DATE));

    /**
     * A keyword search's results open on the Accounts tab where Instagram opens them on For you
     * ({@link app.hushgram.extension.instagram.explore.SearchTabs}, #1079). Read each time a results
     * screen opens. Off to start.
     */
    public static final BooleanSetting SEARCH_ACCOUNTS_FIRST =
            new BooleanSetting("hushgram_search_accounts_first", FALSE);

    /**
     * A calendar button on the top bar of search results that picks the {@link #SEARCH_DATE_FROM} and
     * {@link #SEARCH_DATE_TO} days and turns {@link #FILTER_SEARCH_BY_DATE} on, or off with Any date
     * ({@link app.hushgram.extension.instagram.explore.SearchDateButton}, #898). Read as the bar is
     * built. Off to start.
     */
    public static final BooleanSetting SEARCH_DATE_BUTTON =
            new BooleanSetting("hushgram_search_date_button", FALSE);

    /**
     * What you open from search stays out of Recent, in the app's cache and on Instagram's side
     * ({@link app.hushgram.extension.instagram.explore.RecentSearches}). Read at each save. Off to start.
     */
    public static final BooleanSetting DONT_SAVE_RECENT_SEARCHES =
            new BooleanSetting("hushgram_dont_save_recent_searches", FALSE);

    /**
     * Search doesn't ask Instagram for suggestions while you type, only shows results once you tap
     * search on the keyboard (#1198, {@link app.hushgram.extension.instagram.explore.RecentSearches#lookUp}).
     * Read at each fetch. Off to start.
     */
    public static final BooleanSetting SEARCH_ON_SUBMIT =
            new BooleanSetting("hushgram_search_on_submit", FALSE);

    /**
     * Search's empty screen lists every recent search instead of the first few, with See all still
     * there ({@link app.hushgram.extension.instagram.explore.RecentSearches#shown}). Read each time
     * the screen is built. Off to start.
     */
    public static final BooleanSetting SHOW_ALL_RECENT_SEARCHES =
            new BooleanSetting("hushgram_show_all_recent_searches", FALSE);

    /**
     * Search's empty screen leaves out its Recent group when Instagram draws it as a row of story
     * circles, header and all (#1014, {@link app.hushgram.extension.instagram.explore.RecentSearches#hidesStoryRow}).
     * Recent searches drawn as a list stay. Read each time the screen is built. Off to start.
     */
    public static final BooleanSetting HIDE_SEARCH_RECENT_STORIES =
            new BooleanSetting("hushgram_hide_search_recent_stories", FALSE);

    /**
     * Explore asks for the grid that isn't personalized each time it opens, on any account (#311),
     * and the ten-minute switch back is skipped. Instagram only promises that grid in the EU
     * ({@link app.hushgram.extension.instagram.explore.ExploreMenu}). Read each time Explore
     * resumes. Off to start.
     */
    public static final BooleanSetting EXPLORE_WITHOUT_PERSONALIZATION =
            new BooleanSetting("hushgram_explore_without_personalization", FALSE);

    /**
     * The menu button on Explore's top bar that picks the personalized or the other grid, where
     * Instagram shows one (the EU). Read as the bar is built. Off to start.
     */
    public static final BooleanSetting HIDE_EXPLORE_MENU =
            new BooleanSetting("hushgram_hide_explore_menu", FALSE);

    /**
     * A map button on the Search tab's top bar that opens Instagram's own map and its place search
     * (#953). Read as the bar is bound and when settings close. Off to start.
     */
    public static final BooleanSetting SEARCH_MAP_BUTTON =
            new BooleanSetting("hushgram_search_map_button", FALSE);

    /**
     * The search box on the Search tab's top bar in the middle of the bar, with room above it under the status bar
     * ({@link app.hushgram.extension.instagram.explore.SearchBoxRoom}, #1218). Read as the bar is bound, each time it
     * lays out anew and when settings close. Off to start.
     */
    public static final BooleanSetting SEARCH_BOX_ROOM =
            new BooleanSetting("hushgram_search_box_room", FALSE);

    /**
     * The row of notes at the top of your messages, its Map bubble included
     * ({@link app.hushgram.extension.instagram.direct.NotesRow}). Read each time Instagram works out
     * your messages again, so a change shows the next time they update. Off to start.
     */
    public static final BooleanSetting HIDE_NOTES_ROW =
            new BooleanSetting("hushgram_hide_notes_row", FALSE);

    /**
     * Only the Map bubble in the row of notes
     * ({@link app.hushgram.extension.instagram.direct.NotesRow#mapShown}). Read each time Instagram
     * works out the row's items again. Off to start.
     */
    public static final BooleanSetting HIDE_NOTES_MAP =
            new BooleanSetting("hushgram_hide_notes_map", FALSE);

    /**
     * Instagram's introduction to the map, which a fresh install shows on opening Messages or the map, counted as
     * already seen ({@link app.hushgram.extension.instagram.direct.NotesRow#mapIntroShown}, #995). Read each time
     * Instagram asks whether to show it. Off to start.
     */
    public static final BooleanSetting SKIP_MAP_INTRO =
            new BooleanSetting("hushgram_skip_map_intro", FALSE);

    /**
     * The top of your messages split into three stacks, Instants, Notes and Stories
     * ({@link app.hushgram.extension.instagram.direct.SplitNotesRow}). Instagram reads its test once
     * when your messages are first set up, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting SPLIT_NOTES_ROW =
            new BooleanSetting("hushgram_split_notes_row", FALSE, true);

    /**
     * The Primary and General tabs at the top of your messages, the ones professional accounts get
     * ({@link app.hushgram.extension.instagram.direct.InboxTabs}). Instagram reads its test when
     * your messages are first set up and when the app starts, so a change takes a restart. Off to
     * start.
     */
    public static final BooleanSetting INBOX_TABS =
            new BooleanSetting("hushgram_inbox_tabs", FALSE, true);

    /**
     * The search bar at the top of your messages, the Meta AI one included
     * ({@link app.hushgram.extension.instagram.direct.InboxSearchBar}). Read each time Instagram
     * works out your messages again, so a change shows the next time they update. Off to start.
     */
    public static final BooleanSetting HIDE_INBOX_SEARCH =
            new BooleanSetting("hushgram_hide_inbox_search", FALSE);

    /**
     * The Accounts to follow section under your chats
     * ({@link app.hushgram.extension.instagram.direct.InboxSuggestions}). Read each time your
     * messages build that section. Its row tells you to restart Instagram to see the change, so
     * the restart card comes up too. Off to start.
     */
    public static final BooleanSetting HIDE_INBOX_SUGGESTIONS =
            new BooleanSetting("hushgram_hide_inbox_suggestions", FALSE, true);

    /**
     * The New message button in the top bar of your messages
     * ({@link app.hushgram.extension.instagram.direct.NewMessageButton}, #762). Read each time the
     * bar binds its buttons. Off to start.
     */
    public static final BooleanSetting HIDE_NEW_MESSAGE_BUTTON =
            new BooleanSetting("hushgram_hide_new_message_button", FALSE);

    /**
     * The Suggested people on the New message screen and the new group picker
     * ({@link app.hushgram.extension.instagram.direct.NewMessageSuggestions}, #762). Read each
     * time a picker fills its rows, and a search still lists its matches. Off to start.
     */
    public static final BooleanSetting HIDE_NEW_MESSAGE_SUGGESTIONS =
            new BooleanSetting("hushgram_hide_new_message_suggestions", FALSE);

    /**
     * Instants, Instagram's no-edit camera for friends, everywhere Instagram offers it
     * ({@link app.hushgram.extension.instagram.direct.Instants}). Instagram settles what it shows when
     * it starts, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_INSTANTS =
            new BooleanSetting("hushgram_hide_instants", FALSE, true);

    /**
     * The "add Instants" card the stack of Instants in your messages shows while no friend has an
     * Instant for you ({@link app.hushgram.extension.instagram.direct.Instants#hideEmptyStack},
     * #1269). Read each time the stack gets a new state, and the stack holds the one it has until
     * it changes, so a change takes a restart. Instants stays. Off to start.
     */
    public static final BooleanSetting HIDE_EMPTY_INSTANTS =
            new BooleanSetting("hushgram_hide_empty_instants", FALSE, true);

    /**
     * Closing the Instants viewer after the last friend's Instant, where Instagram switches to its
     * camera and asks for the camera and microphone
     * ({@link app.hushgram.extension.instagram.direct.Instants#closeAtEnd}, #1269). Read each time
     * the viewer reaches the end. Off to start.
     */
    public static final BooleanSetting CLOSE_INSTANTS_AT_END =
            new BooleanSetting("hushgram_close_instants_at_end", FALSE);

    /**
     * The New group button beside the share sheet's search bar, whichever form Instagram gives it,
     * and the button that sends to the people you picked there as a group. Off to start.
     */
    public static final BooleanSetting HIDE_SHARE_SHEET_GROUP =
            new BooleanSetting("hushgram_hide_share_sheet_group", FALSE);

    /** The search bar at the top of the share sheet (#545). Off to start. */
    public static final BooleanSetting HIDE_SHARE_SHEET_SEARCH =
            new BooleanSetting("hushgram_hide_share_sheet_search", FALSE);

    /**
     * The people on the share sheet while its search bar is empty (#899,
     * {@link app.hushgram.extension.instagram.share.ShareSheet#people}): they show once you type.
     * With {@link #HIDE_SHARE_SHEET_SEARCH} on too they stay, since there's nowhere to type. Off to start.
     */
    public static final BooleanSetting HIDE_SHARE_SHEET_PEOPLE =
            new BooleanSetting("hushgram_hide_share_sheet_people", FALSE);

    /**
     * Under {@link #HIDE_SHARE_SHEET_PEOPLE} (#1074): once you've searched on a share sheet, its people
     * stay for the rest of that sheet, so the ones you ticked don't vanish when Instagram clears the
     * search. Off to start.
     */
    public static final BooleanSetting SHARE_SHEET_PEOPLE_AFTER_SEARCH =
            new BooleanSetting("hushgram_share_sheet_people_after_search", FALSE, parent(HIDE_SHARE_SHEET_PEOPLE));

    /**
     * The buttons the share sheet leaves out of its row of round buttons under the people, by the
     * name the sheet gives each, comma separated ({@link app.hushgram.extension.instagram.share.ShareSheetActions},
     * #252). Empty hides none, so every button shows to start.
     */
    public static final StringSetting HIDDEN_SHARE_SHEET_BUTTONS =
            new StringSetting("hushgram_hidden_share_sheet_buttons", "");

    /**
     * As many people as fit in the popup's box in the row a long press on Share opens, where
     * Instagram shows four (discussion #811, {@link app.hushgram.extension.instagram.share.QuickSend}).
     * Off to start.
     */
    public static final BooleanSetting MORE_QUICK_SEND_PEOPLE =
            new BooleanSetting("hushgram_more_quick_send_people", FALSE);

    /**
     * The row of people a long press on Share opens, for accounts Instagram's server test leaves it
     * off for (#889, {@link app.hushgram.extension.instagram.share.QuickSend#enabled}). Read each
     * time the Share button is set up or pressed. Off to start.
     */
    public static final BooleanSetting QUICK_SEND =
            new BooleanSetting("hushgram_quick_send", FALSE);

    /**
     * The Repost button under posts and beside reels, with its count: every post and reel reads as
     * one that can't be reposted ({@link app.hushgram.extension.instagram.share.RepostButton}).
     * Nothing Instagram stores is written, so off or paused, Repost is back on the next post drawn.
     * Off to start.
     */
    public static final BooleanSetting HIDE_REPOST_BUTTON =
            new BooleanSetting("hushgram_hide_repost_button", FALSE);

    /**
     * Feed's action rows and the reels leave out the Share button and its count
     * ({@link app.hushgram.extension.instagram.share.ShareButton}). Read as each row's state is
     * built and as each reel is drawn, so a post or reel already on screen changes the next time
     * it's drawn. Off to start.
     */
    public static final BooleanSetting HIDE_SHARE_BUTTON =
            new BooleanSetting("hushgram_hide_share_button", FALSE);

    /**
     * The space Instagram leaves under its tab bar for a navigation bar the phone says isn't there:
     * when the phone reports no bottom inset, Instagram's guess from the system's navigation bar
     * height becomes 0 ({@link app.hushgram.extension.instagram.misc.BottomSpace}). Read each time
     * Instagram lays out its window's insets. Off to start.
     */
    public static final BooleanSetting REMOVE_BOTTOM_SPACE =
            new BooleanSetting("hushgram_remove_bottom_space", FALSE, true);

    /**
     * Instagram's phone layout on a foldable or tablet, with the tab bar at the bottom: every window
     * sorts as narrow and the hinge sensor is left out
     * ({@link app.hushgram.extension.instagram.misc.PhoneLayout}). Instagram decides its layout as
     * it starts, so a change needs a restart. Off to start.
     */
    public static final BooleanSetting PHONE_LAYOUT =
            new BooleanSetting("hushgram_phone_layout", FALSE, true);

    /**
     * Under {@link #PHONE_LAYOUT}: on a big screen turned sideways, Instagram's main screen keeps a phone's width in
     * the middle, the page's color on each side ({@link app.hushgram.extension.instagram.misc.PhoneColumn}, #1219).
     * It follows the phone layout the Glass tab bar gives a tablet too. Read as the screen resumes, turns or gets the
     * focus back, so it needs no restart. Off to start.
     */
    public static final BooleanSetting PHONE_WIDTH_IN_LANDSCAPE =
            new BooleanSetting("hushgram_phone_width_in_landscape", FALSE, parent(PHONE_LAYOUT));

    /**
     * Instagram's tab bar is drawn as a floating, rounded glass pill
     * ({@link app.hushgram.extension.instagram.misc.GlassTabBar}). Instagram builds the bar as it
     * starts, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR =
            new BooleanSetting("hushgram_glass_tab_bar", FALSE, true);

    /**
     * The status bar and the navigation bar hide while Reels shows, in the Reels tab and in the full
     * screen viewer a reel opens from anywhere
     * ({@link app.hushgram.extension.instagram.reels.FullScreenBars}). A swipe from the edge brings them
     * back for a moment. Off to start.
     */
    public static final BooleanSetting FULL_SCREEN_REELS =
            new BooleanSetting("hushgram_full_screen_reels", FALSE);

    /**
     * Under {@link #FULL_SCREEN_REELS}: a reel whose shape is close to the screen's fills it, cut a
     * little at the sides, instead of fitting with black bars above and below (#288,
     * {@link app.hushgram.extension.instagram.reels.ReelFill}). Rests while {@link #FIT_REEL_SCREEN} is on,
     * which wins over it, so the two can't both look on (#755). Off to start.
     */
    public static final BooleanSetting FILL_REEL_SCREEN =
            new BooleanSetting("hushgram_fill_reel_screen", FALSE, new Setting.Availability() {
                @Override public boolean isAvailable() {
                    return FULL_SCREEN_REELS.savedValue() && FULL_SCREEN_REELS.isAvailable()
                            && !Settings.FIT_REEL_SCREEN.savedValue();
                }

                @Override public List<Setting<?>> getParentSettings() {
                    return Collections.singletonList(FULL_SCREEN_REELS);
                }
            });

    /**
     * Every reel fits inside the viewer, with bars where its shape differs from the screen's, so
     * nothing is cut at the sides (piko #2183,
     * {@link app.hushgram.extension.instagram.reels.ReelFill#fit}). Works without
     * {@link #FULL_SCREEN_REELS} and wins over {@link #FILL_REEL_SCREEN}. Off to start.
     */
    public static final BooleanSetting FIT_REEL_SCREEN =
            new BooleanSetting("hushgram_fit_reel_screen", FALSE);

    /**
     * A video reel stays black until its video starts instead of showing its cover picture first (#740,
     * {@link app.hushgram.extension.instagram.reels.ReelCover}). A cover Instagram puts on top stays, and so
     * does a photo's or a carousel's playing a song, since that picture is the whole reel (#1028). Read as
     * each reel binds, so no restart. Off to start.
     */
    public static final BooleanSetting HIDE_REEL_COVER =
            new BooleanSetting("hushgram_hide_reel_cover", FALSE);

    /** The same on Home, while its tab is selected and Reels isn't showing. Off to start. */
    public static final BooleanSetting FULL_SCREEN_HOME =
            new BooleanSetting("hushgram_full_screen_home", FALSE);

    /** The same on your messages and in a chat (#288). Off to start. */
    public static final BooleanSetting FULL_SCREEN_MESSAGES =
            new BooleanSetting("hushgram_full_screen_messages", FALSE);

    /** The same while a story shows, wherever it opened from (#187). Off to start. */
    public static final BooleanSetting FULL_SCREEN_STORIES =
            new BooleanSetting("hushgram_full_screen_stories", FALSE);

    /** The same on Explore, while its tab is selected and Reels isn't showing (#187). Off to start. */
    public static final BooleanSetting FULL_SCREEN_EXPLORE =
            new BooleanSetting("hushgram_full_screen_explore", FALSE);

    /** The same on your profile, while its tab is selected (#187). Off to start. */
    public static final BooleanSetting FULL_SCREEN_PROFILE =
            new BooleanSetting("hushgram_full_screen_profile", FALSE);

    /**
     * Home's feed runs up behind the status bar instead of stopping under a strip of its own color, with
     * Home's top bar kept clear of the clock (#919, {@link
     * app.hushgram.extension.instagram.reels.StatusBarRoom}). Every other screen keeps Instagram's room
     * for the bar. Read as the screen changes, so no restart. Off to start.
     */
    public static final BooleanSetting SEE_THROUGH_STATUS_BAR =
            new BooleanSetting("hushgram_see_through_status_bar", FALSE);

    /**
     * The same on Reels (discussion #1078): a reel runs up behind the clock under a soft dark shade that keeps
     * the clock readable, with the Reels top bar moved below it. Full screen Reels hides the bar instead, so it
     * wins while on. Off to start. Flipping it offers Restart now: the Reels viewer hears the status bar's
     * height once, as it's built, and HushGram can only tell it a new one later while a Full screen or
     * See-through switch was already on when it was built, so turned on from all off it showed nothing until
     * Instagram restarted (S22, 458).
     */
    public static final BooleanSetting SEE_THROUGH_STATUS_BAR_REELS =
            new BooleanSetting("hushgram_see_through_status_bar_reels", FALSE, true);

    /**
     * Light bars on Reels (#1173): in Instagram's light theme the Reels tab keeps the light status bar, tab bar
     * and navigation bar the other tabs wear, instead of turning them black
     * ({@link app.hushgram.extension.instagram.reels.ReelsLightBars}). See-through status bar on Reels wins
     * while on. Read each time the tab comes to the front, so no restart. Off to start.
     */
    public static final BooleanSetting REELS_LIGHT_BARS =
            new BooleanSetting("hushgram_reels_light_bars", FALSE);

    /**
     * Space above the tab bar (#1092): how many dp a reel and its name, caption, buttons and seek bar keep above the
     * tab bar, from a slider ({@link app.hushgram.extension.instagram.misc.ReelGap}). 0, the start, is where
     * Instagram puts them. Read as the screen is drawn, so no restart.
     */
    public static final IntegerSetting REEL_TAB_BAR_GAP =
            new IntegerSetting("hushgram_reel_tab_bar_gap", 0, false).withRange(0, 60);

    /**
     * Stories over the whole screen (#436): on a screen taller than 9:16 a story shows behind the
     * reply bar, the way it does on a shorter phone, instead of as a rounded card above it. It's laid
     * out that way as the story opens, and a reel shared to a story keeps its whole 9:16 frame across
     * the screen's width (#618). Off to start.
     */
    public static final BooleanSetting FILL_STORY_SCREEN =
            new BooleanSetting("hushgram_fill_story_screen", FALSE);

    /**
     * Which bars the full screen switches above hide (#231): both to start, or only the status bar or
     * only the navigation bar ({@link app.hushgram.extension.instagram.reels.HiddenBars}). Read each
     * time a screen hides them.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.reels.HiddenBars> FULL_SCREEN_HIDES =
            new EnumSetting<>("hushgram_full_screen_hides",
                    app.hushgram.extension.instagram.reels.HiddenBars.BOTH,
                    parentsAny(FULL_SCREEN_REELS, FULL_SCREEN_HOME, FULL_SCREEN_MESSAGES, FULL_SCREEN_STORIES,
                            FULL_SCREEN_EXPLORE, FULL_SCREEN_PROFILE));

    /**
     * Under {@link #GLASS_TAB_BAR}: the pill blurs what's behind it, on Android 12 and newer. Off, or
     * on an older Android, it's a frosted tint without the blur.
     */
    public static final BooleanSetting GLASS_TAB_BAR_BLUR =
            new BooleanSetting("hushgram_glass_tab_bar_blur", TRUE, true, parent(GLASS_TAB_BAR));

    /**
     * Reels keep Instagram's own choice of video view while the glass is on, so an HDR reel stays on the
     * SurfaceView that's the only view HDR renders on (#1209). The glass can't read that view, so over Reels
     * the pill takes the firmer frosted tint it has with the blur off. Feed and stories keep the live blur.
     * The switches that act on the reel itself (holding HDR back, the reel edges and bars' blur, ambient light)
     * still keep it on a TextureView ({@link app.hushgram.extension.instagram.media.VideoSurface}). Off to start.
     */
    public static final BooleanSetting GLASS_KEEP_REEL_HDR =
            new BooleanSetting("hushgram_glass_keep_reel_hdr", FALSE);

    /**
     * Under {@link #GLASS_TAB_BAR_BLUR}: how far the pill blurs what's behind it, in dp, from a slider
     * (#289, #391). Starts at {@link app.hushgram.extension.instagram.misc.GlassTabBar#BLUR_DP}. Read as each frame records the backdrop,
     * so a change shows on the bar without a restart.
     */
    public static final IntegerSetting GLASS_TAB_BAR_BLUR_RADIUS =
            new IntegerSetting("hushgram_glass_tab_bar_blur_radius",
                    app.hushgram.extension.instagram.misc.GlassTabBar.BLUR_DP, false, parent(GLASS_TAB_BAR_BLUR))
                    .withRange(2, 48);

    /**
     * Under {@link #GLASS_TAB_BAR}: Home and the other tabs run down behind the bar, so the glass has
     * the real content to blur and no strip of Instagram's own colour sits behind the pill. Reels keeps
     * its own controls above the pill. Off, the content stops above the bar.
     */
    public static final BooleanSetting GLASS_TAB_BAR_FLOAT =
            new BooleanSetting("hushgram_glass_tab_bar_float", TRUE, true, parent(GLASS_TAB_BAR));

    /**
     * The Reels tab's video runs full screen behind the tab bar, like Home, with the caption, buttons and seek
     * bar raised clear of it. With {@link #GLASS_TAB_BAR} on it's under {@link #GLASS_TAB_BAR_FLOAT} (#372): off,
     * the reel stops above the pill's slot, and it's read each frame, so a change shows without a restart. With
     * the glass off it's for Instagram's own floating bar, so it needs {@link #TAB_BAR_LAYOUT} left to Instagram
     * (#1187): off, Instagram's black band stays under the reel, and Instagram asks for its bar each time Reels
     * opens, so a change shows the next time you go there.
     */
    public static final BooleanSetting GLASS_TAB_BAR_REELS_BEHIND =
            new BooleanSetting("hushgram_glass_tab_bar_reels_behind", FALSE, new Setting.Availability() {
                @Override public boolean isAvailable() {
                    if (GLASS_TAB_BAR.savedValue()) return GLASS_TAB_BAR_FLOAT.savedValue() && GLASS_TAB_BAR_FLOAT.isAvailable();
                    return TAB_BAR_LAYOUT.savedValue() == app.hushgram.extension.instagram.reels.TabBarLayoutChoice.INSTAGRAM;
                }

                // With the glass off nothing above it is a switch to turn on.
                @Override public List<Setting<?>> getParentSettings() {
                    return GLASS_TAB_BAR.savedValue() ? Collections.singletonList(GLASS_TAB_BAR_FLOAT) : Collections.emptyList();
                }
            });

    /**
     * Under {@link #GLASS_TAB_BAR}: a light tick each time the highlight slides across a tab, so the
     * buzz follows the bar as it moves, whether you tapped a tab or swiped to another screen.
     */
    public static final BooleanSetting GLASS_TAB_BAR_HAPTICS =
            new BooleanSetting("hushgram_glass_tab_bar_haptics", TRUE, true, parent(GLASS_TAB_BAR));

    /**
     * Scrolling a list down slides the tab bar off the bottom of the screen, and scrolling up, reaching the
     * top, changing tab or pressing Back brings it back. The glass pill
     * ({@link app.hushgram.extension.instagram.misc.GlassTabBar}) or, with {@link #GLASS_TAB_BAR} off,
     * Instagram's own bar, whose room the screens take while it's away (#343), so it isn't under the glass
     * switch. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_HIDE_ON_SCROLL =
            new BooleanSetting("hushgram_glass_tab_bar_hide_on_scroll", FALSE, true);

    /**
     * A finger put on the tab bar and slid sideways carries a highlight, and lifting it opens the tab under
     * it ({@link app.hushgram.extension.instagram.misc.GlassTabSlide}, #136). On the glass pill or, with
     * {@link #GLASS_TAB_BAR} off, on Instagram's own bar (#201), so it isn't under the glass switch. Taps
     * and long presses on a tab stay Instagram's. Read as the bar is built, so a change asks for a restart.
     * Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_SLIDE =
            new BooleanSetting("hushgram_glass_tab_bar_slide", FALSE, true);

    /**
     * Under {@link #GLASS_TAB_BAR}: the liquid glass look (#65). The pill and its highlight are fully round,
     * Search sits in a glass circle of its own beside the pill, and with {@link #GLASS_TAB_BAR_HIDE_ON_SCROLL}
     * off, scrolling a list down shrinks the bar to the tab you're on and Search
     * ({@link app.hushgram.extension.instagram.misc.GlassTabBar}). Read as the bar is built, so a change asks
     * for a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_LIQUID =
            new BooleanSetting("hushgram_glass_tab_bar_liquid", FALSE, true, parent(GLASS_TAB_BAR));

    /**
     * Under {@link #GLASS_TAB_BAR_LIQUID}: scrolling a list down leaves the liquid pill full size rather than
     * shrinking it to the tab you're on and Search (#256). Hide the tab bar as you scroll and the Reels wait
     * still work as set. Read as the bar is built, so a change asks for a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_KEEP_SIZE =
            new BooleanSetting("hushgram_glass_tab_bar_keep_size", FALSE, true, parent(GLASS_TAB_BAR_LIQUID));

    /**
     * Under {@link #GLASS_TAB_BAR_LIQUID}: Search stays in the pill with the other tabs, where Instagram put it,
     * rather than in a glass circle of its own beside the pill (#875). The compact row then shrinks to whichever
     * tab you're on, Search too. Read as the bar is built, so a change asks for a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_SEARCH_IN_PILL =
            new BooleanSetting("hushgram_glass_tab_bar_search_in_pill", FALSE, true, parent(GLASS_TAB_BAR_LIQUID));

    /**
     * Under {@link #GLASS_TAB_BAR_LIQUID}: a finger held on the bubble, or sliding it across the tabs, swells it
     * and makes its lens bend what's behind it harder, the way glass does under a fingertip (#705). It eases back
     * once the finger lifts. The lens needs Blur behind the tab bar and Android 13 or newer, and without them the
     * bubble only swells ({@link app.hushgram.extension.instagram.misc.GlassTabBar}). Read as the bar is built,
     * so a change asks for a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_HOLD_LENS =
            new BooleanSetting("hushgram_glass_tab_bar_hold_lens", FALSE, true, parent(GLASS_TAB_BAR_LIQUID));

    /**
     * With {@link #GLASS_TAB_BAR_LIQUID} off: scrolling a list down makes the standard pill smaller, and
     * scrolling up or changing tab brings it back to full size (#638). Hide the tab bar as you scroll takes
     * over when it's on, and the choice rests while the liquid look is on. Read as the bar is built, so a
     * change asks for a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_SHRINK_ON_SCROLL =
            new BooleanSetting("hushgram_glass_tab_bar_shrink_on_scroll", FALSE, true, new Setting.Availability() {
                @Override public boolean isAvailable() {
                    return GLASS_TAB_BAR.savedValue() && !GLASS_TAB_BAR_LIQUID.savedValue();
                }

                @Override public List<Setting<?>> getParentSettings() {
                    return Collections.singletonList(GLASS_TAB_BAR);
                }
            });

    /**
     * With {@link #GLASS_TAB_BAR_LIQUID} off: the Material look (#720). The pill is drawn the way Material 3
     * Expressive's floating bars are, solid in the phone's own colors with fully round ends and a round marker
     * on the tab you're on, and no blur, sheen or rim ({@link app.hushgram.extension.instagram.misc.GlassTabBar#materialColors}).
     * Read as the bar is built, so a change asks for a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_MATERIAL =
            new BooleanSetting("hushgram_glass_tab_bar_material", FALSE, true, new Setting.Availability() {
                @Override public boolean isAvailable() {
                    return GLASS_TAB_BAR.savedValue() && !GLASS_TAB_BAR_LIQUID.savedValue();
                }

                @Override public List<Setting<?>> getParentSettings() {
                    return Collections.singletonList(GLASS_TAB_BAR);
                }
            });

    /**
     * Under {@link #GLASS_TAB_BAR_BLUR}: the pill's rim bends what's behind it the way the edge of real glass
     * does, so what passes under the edge shows mirrored and upside down (#369). The liquid pill and the
     * standard one both bend (#391), and only where the pill is blurred. Android 13 and newer, where the bar
     * can run a shader. Read as the bar is built, so a change asks for a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_REFRACT =
            new BooleanSetting("hushgram_glass_tab_bar_refract", FALSE, true, parent(GLASS_TAB_BAR_BLUR));

    /**
     * Under {@link #GLASS_TAB_BAR_HAPTICS}: which tick plays ({@link app.hushgram.extension.instagram.misc.HapticStyle}).
     * Starts on the phone's own click. A choice because only a hand can say which feels right.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.HapticStyle> GLASS_TAB_BAR_HAPTIC_STYLE =
            new EnumSetting<>("hushgram_glass_tab_bar_haptic_style",
                    app.hushgram.extension.instagram.misc.HapticStyle.SYSTEM, parent(GLASS_TAB_BAR_HAPTICS));

    /**
     * Under {@link #GLASS_TAB_BAR_HAPTICS}: how hard the tick is, in percent of the tick its style has always
     * played, from a slider (#640). A motor that runs at only one strength gets a longer tick above 100%
     * instead. Read at each tick, so a change shows without a restart.
     */
    public static final IntegerSetting GLASS_TAB_BAR_HAPTIC_STRENGTH =
            new IntegerSetting("hushgram_glass_tab_bar_haptic_strength_percent", 100, false, parent(GLASS_TAB_BAR_HAPTICS))
                    .withRange(25, 200);

    /**
     * Under {@link #GLASS_TAB_BAR}: the phone's key click each time the highlight moves to another tab (#640),
     * whether the phone's own touch sounds are on or not. Silent and vibrate mode keep it quiet. Read at each
     * tab change, so a change shows without a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_TAP_SOUND =
            new BooleanSetting("hushgram_glass_tab_bar_tap_sound", FALSE, false, parent(GLASS_TAB_BAR));

    /** Under {@link #GLASS_TAB_BAR_TAP_SOUND}: how loud the click is, in percent, from a slider (#640). */
    public static final IntegerSetting GLASS_TAB_BAR_TAP_SOUND_VOLUME =
            new IntegerSetting("hushgram_glass_tab_bar_tap_sound_volume_percent", 70, false, parent(GLASS_TAB_BAR_TAP_SOUND))
                    .withRange(10, 100);

    /**
     * Under {@link #GLASS_TAB_BAR}: how strong the pill's tint is, in percent of the look the bar has always
     * had, from a slider (#391). Lower is clearer, higher more frosted. Read as the pill draws, so a change
     * shows on the bar without a restart.
     */
    public static final IntegerSetting GLASS_TAB_BAR_OPACITY =
            new IntegerSetting("hushgram_glass_tab_bar_opacity_percent", 100, false, parent(GLASS_TAB_BAR))
                    .withRange(0, 150);

    /**
     * Under {@link #GLASS_TAB_BAR}: the color the pill's glass is tinted ({@link app.hushgram.extension.instagram.misc.GlassTint},
     * #875). Starts on Instagram's own colors, the glass the bar has always had. The Material look draws the pill in
     * its own colors, so the choice rests while that's on, unless the liquid look, which wins over it, is on too.
     * Read as the pill draws, so a change shows on the bar without a restart.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.GlassTint> GLASS_TAB_BAR_TINT =
            new EnumSetting<>("hushgram_glass_tab_bar_tint",
                    app.hushgram.extension.instagram.misc.GlassTint.INSTAGRAM, false, glassTintAvailability());

    /**
     * The color typed for Custom under {@link #GLASS_TAB_BAR_TINT} (#875), {@code #RRGGBB}. Empty to start, which
     * leaves Custom on Instagram's colors. Rests with the tint, and shows on the bar without a restart.
     */
    public static final StringSetting GLASS_TAB_BAR_TINT_CUSTOM =
            new StringSetting("hushgram_glass_tab_bar_tint_custom", "", false, glassTintAvailability());

    /** The glass tab bar on, and the pill not drawn by the Material look in its own colors (#875). */
    private static Setting.Availability glassTintAvailability() {
        return new Setting.Availability() {
            @Override public boolean isAvailable() {
                return GLASS_TAB_BAR.savedValue() && (GLASS_TAB_BAR_LIQUID.savedValue() || !GLASS_TAB_BAR_MATERIAL.savedValue());
            }

            @Override public List<Setting<?>> getParentSettings() {
                return Collections.singletonList(GLASS_TAB_BAR);
            }
        };
    }

    /**
     * Under {@link #GLASS_TAB_BAR_REFRACT}: how far the pill's rim bends what's behind it, in percent of the
     * bend it has always had, from a slider (#391). Zero leaves the backdrop straight, higher bends it harder.
     * Read as the pill draws, so a change shows on the bar without a restart.
     */
    public static final IntegerSetting GLASS_TAB_BAR_REFRACT_STRENGTH =
            new IntegerSetting("hushgram_glass_tab_bar_refract_strength_percent", 100, false, parent(GLASS_TAB_BAR_REFRACT))
                    .withRange(0, 200);

    /**
     * Under {@link #GLASS_TAB_BAR}: the thin rim round the pill and its highlight comes off (#875). Read as the
     * pill draws, so a change shows at once. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_HIDE_OUTLINE =
            new BooleanSetting("hushgram_glass_tab_bar_hide_outline", FALSE, parent(GLASS_TAB_BAR));

    /**
     * Under {@link #GLASS_TAB_BAR}: the highlight round the tab you're on is dark grey in place of light glass
     * ({@link app.hushgram.extension.instagram.misc.GlassTabBar#highlight}, #1257). Read as the pill draws, so a
     * change shows at once. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_DARK_BUBBLE =
            new BooleanSetting("hushgram_glass_tab_bar_dark_bubble", FALSE, parent(GLASS_TAB_BAR));

    /**
     * Under {@link #GLASS_TAB_BAR}: the room between the pill and the screen's sides, in percent of the room it has
     * always had, from a slider (#875). Zero runs the pill to the edges, and up to 500 pulls a pill of four tabs or
     * fewer in further (#1141). Read as the bar lays out, so a change shows without a restart.
     */
    public static final IntegerSetting GLASS_TAB_BAR_SIDE_MARGIN =
            new IntegerSetting("hushgram_glass_tab_bar_side_margin_percent", 100, false, parent(GLASS_TAB_BAR))
                    .withRange(0, 500);

    /**
     * Under {@link #GLASS_TAB_BAR}: where the pill sits across the screen (#1133). In the middle as it always has, or
     * against the left or the right side with the room Side margin gives both sides all on the other one
     * ({@link app.hushgram.extension.instagram.misc.GlassTabBar#pillSides}). Read as the bar lays out.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.GlassPillSide> GLASS_TAB_BAR_PILL_SIDE =
            new EnumSetting<>("hushgram_glass_tab_bar_pill_side", app.hushgram.extension.instagram.misc.GlassPillSide.MIDDLE,
                    false, parent(GLASS_TAB_BAR));

    /**
     * Under {@link #GLASS_TAB_BAR_BLUR}: how strong the colours of what's blurred behind the pill come through, in
     * percent, from a slider (#875). 100 keeps them as they are, 150 is the look it has always had, 0 is grey.
     * Read as each frame records the backdrop.
     */
    public static final IntegerSetting GLASS_TAB_BAR_SATURATION =
            new IntegerSetting("hushgram_glass_tab_bar_saturation_percent", 150, false, parent(GLASS_TAB_BAR_BLUR))
                    .withRange(0, 300);

    /**
     * Under {@link #GLASS_TAB_BAR_LIQUID}: the bubble stretches toward the tab it's sliding to and settles back
     * round it, like a drop of liquid (#912). Read each frame. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_STRETCH =
            new BooleanSetting("hushgram_glass_tab_bar_stretch", FALSE, parent(GLASS_TAB_BAR_LIQUID));

    /**
     * Home's header buttons, HushGram's own included, each sit on a round glass disc
     * ({@link app.hushgram.extension.instagram.misc.GlassScreens}, #912). Off to start.
     */
    public static final BooleanSetting GLASS_HOME_BUTTONS =
            new BooleanSetting("hushgram_glass_home_buttons", FALSE);

    /**
     * A story's bottom edge goes frosted, and its like and share buttons sit on glass discs
     * ({@link app.hushgram.extension.instagram.misc.GlassScreens}, #912). Off to start.
     */
    public static final BooleanSetting GLASS_STORY_EDGES =
            new BooleanSetting("hushgram_glass_story_edges", FALSE);

    /**
     * A reel's top and bottom edges blur softly over the video, which keeps its size, and the comment box under it
     * takes a glass pill ({@link app.hushgram.extension.instagram.misc.GlassScreens}, #912). Off to start.
     */
    public static final BooleanSetting GLASS_REEL_EDGES =
            new BooleanSetting("hushgram_glass_reel_edges", FALSE);

    /**
     * Home, Search and Explore get a frosted fade at the top and bottom of the screen, and Search's box takes a
     * glass pill ({@link app.hushgram.extension.instagram.misc.GlassScreens}, #912). Off to start.
     */
    public static final BooleanSetting GLASS_SCREEN_EDGES =
            new BooleanSetting("hushgram_glass_screen_edges", FALSE);

    /**
     * The share and comment sheets turn see-through with the screen behind them blurred, a playing reel
     * included ({@link app.hushgram.extension.instagram.misc.GlassScreens}, #912). Android 12 and newer blur;
     * older phones get the see-through sheet only. Off to start.
     */
    public static final BooleanSetting GLASS_SHEETS =
            new BooleanSetting("hushgram_glass_sheets", FALSE);

    /**
     * Activity, the screen the heart opens, gets the frosted fade under its top bar and over the tab bar
     * ({@link app.hushgram.extension.instagram.misc.GlassScreens}, #966). Off to start.
     */
    public static final BooleanSetting GLASS_ACTIVITY_EDGES =
            new BooleanSetting("hushgram_glass_activity_edges", FALSE);

    /**
     * HushGram's own pop-up menus open on a pane of glass over a blur
     * ({@link app.hushgram.extension.instagram.misc.GlassMenu}, #966). Off to start.
     */
    public static final BooleanSetting GLASS_MENUS =
            new BooleanSetting("hushgram_glass_menus", FALSE);

    /**
     * Under {@link #GLASS_MENUS}: a brighter rim a full dp wide round the glass menus, so a dark menu stands off a
     * black screen (D#966). Read as each menu opens. Off to start.
     */
    public static final BooleanSetting GLASS_MENU_RIM =
            new BooleanSetting("hushgram_glass_menu_rim", FALSE, parent(GLASS_MENUS));

    /**
     * Under {@link #GLASS_MENUS}: HushGram's own dialogs (Refresh this list?, Start a voice call? and the rest painted
     * by {@link ScreenColors#dialog}) open on the menus' glass pane (D#1075). Read as each dialog opens. Off to start.
     */
    public static final BooleanSetting GLASS_DIALOGS =
            new BooleanSetting("hushgram_glass_dialogs", FALSE, parent(GLASS_MENUS));

    /**
     * HushGram's own toasts show just above the tab bar in its look, glass on the glass pill and the bar's colors on
     * Instagram's own bar, in place of Android's toast spot ({@link app.hushgram.extension.instagram.misc.BarToast},
     * #1084). Screens with no tab bar keep Android's toasts, and Instagram's own messages are left alone. Off to start.
     */
    public static final BooleanSetting TOASTS_ABOVE_TAB_BAR =
            new BooleanSetting("hushgram_toasts_above_tab_bar", FALSE);

    /**
     * Under {@link #TOASTS_ABOVE_TAB_BAR}: Instagram's own toasts show there too, the words of each in the same look,
     * as the patch hands every toast Instagram makes and shows to
     * {@link app.hushgram.extension.instagram.misc.BarToast#offer} (#1084). Read as each toast shows. Off to start.
     */
    public static final BooleanSetting INSTAGRAM_TOASTS_ABOVE_TAB_BAR =
            new BooleanSetting("hushgram_instagram_toasts_above_tab_bar", FALSE, parent(TOASTS_ABOVE_TAB_BAR));

    /** Where the steps the blur and opacity had before their sliders were saved (#391). */
    static final String OLD_GLASS_BLUR_KEY = "hushgram_glass_tab_bar_blur_strength";
    static final String OLD_GLASS_OPACITY_KEY = "hushgram_glass_tab_bar_opacity";

    static {
        carryOverGlassSteps();
    }

    /**
     * A step an older build saved becomes the value it drew, once, unless the slider already moved, and
     * its key goes. A second process can't save, so it leaves the step for the main one.
     */
    static void carryOverGlassSteps() {
        String blur = Setting.preferences.getString(OLD_GLASS_BLUR_KEY, "");
        Integer blurDp = app.hushgram.extension.instagram.misc.GlassBlur.dpOf(blur);
        if (!blur.isEmpty() && (blurDp == null || carryOver(GLASS_TAB_BAR_BLUR_RADIUS, blurDp))) {
            Setting.preferences.removeKey(OLD_GLASS_BLUR_KEY);
        }
        String opacity = Setting.preferences.getString(OLD_GLASS_OPACITY_KEY, "");
        Integer percent = app.hushgram.extension.instagram.misc.GlassOpacity.percentOf(opacity);
        if (!opacity.isEmpty() && (percent == null || carryOver(GLASS_TAB_BAR_OPACITY, percent))) {
            Setting.preferences.removeKey(OLD_GLASS_OPACITY_KEY);
        }
    }

    private static boolean carryOver(IntegerSetting slider, int value) {
        if (!slider.savedValue().equals(slider.defaultValue)) return true;
        return slider.save(value);
    }

    /**
     * Under {@link #GLASS_TAB_BAR}: how tall the pill is ({@link app.hushgram.extension.instagram.misc.GlassHeight}).
     * Starts on the height the bar has always had. A change shows after a restart, so it asks for one.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.GlassHeight> GLASS_TAB_BAR_HEIGHT =
            new EnumSetting<>("hushgram_glass_tab_bar_height",
                    app.hushgram.extension.instagram.misc.GlassHeight.STANDARD, true, parent(GLASS_TAB_BAR));

    /**
     * Under {@link #GLASS_TAB_BAR}: how round the pill is ({@link app.hushgram.extension.instagram.misc.GlassCorners},
     * #144). Starts on the corners the bar has always had. {@link #GLASS_TAB_BAR_LIQUID} is fully round whatever
     * is picked, so the choice rests while that's on. A change shows after a restart, so it asks for one.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.GlassCorners> GLASS_TAB_BAR_CORNERS =
            new EnumSetting<>("hushgram_glass_tab_bar_corners",
                    app.hushgram.extension.instagram.misc.GlassCorners.STANDARD, true, new Setting.Availability() {
                        @Override public boolean isAvailable() {
                            return GLASS_TAB_BAR.savedValue() && !GLASS_TAB_BAR_LIQUID.savedValue();
                        }

                        @Override public List<Setting<?>> getParentSettings() {
                            return Collections.singletonList(GLASS_TAB_BAR);
                        }
                    });

    /**
     * Under {@link #GLASS_TAB_BAR_FLOAT}: how much room a floating pill leaves under itself
     * ({@link app.hushgram.extension.instagram.misc.GlassLift}, #87). Starts where the pill has always sat.
     * A change shows after a restart, so it asks for one.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.GlassLift> GLASS_TAB_BAR_LIFT =
            new EnumSetting<>("hushgram_glass_tab_bar_lift",
                    app.hushgram.extension.instagram.misc.GlassLift.STANDARD, true, parent(GLASS_TAB_BAR_FLOAT));

    /**
     * On the Reels screen the tab bar slides away once the screen has gone this long without a touch
     * ({@link app.hushgram.extension.instagram.misc.GlassReelsHide}, #170). The glass pill or, with
     * {@link #GLASS_TAB_BAR} off, Instagram's own bar, whose room the reel takes while it's away (#343), so
     * it isn't under the glass switch. A tap where the bar sits, a tab change or Back brings it back. A drag
     * there is the reel's seek bar's (#221). It has nothing to do with
     * {@link #GLASS_TAB_BAR_HIDE_ON_SCROLL}, which leaves the bar alone on every reel. Starts on never. Read
     * as the bar is built, so a change asks for a restart.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.GlassReelsHide> GLASS_TAB_BAR_REELS_HIDE =
            new EnumSetting<>("hushgram_glass_tab_bar_reels_hide",
                    app.hushgram.extension.instagram.misc.GlassReelsHide.NEVER, true);

    /**
     * Your own profile's tabs get one more, a bookmark, that opens Saved
     * ({@link app.hushgram.extension.instagram.misc.ProfileSaved}). The tabs are built as the profile
     * opens, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting SAVED_ON_PROFILE =
            new BooleanSetting("hushgram_saved_on_profile", FALSE, true);

    /**
     * A handle at the right edge of Saved and its collections while they scroll, to drag through them
     * ({@link app.hushgram.extension.instagram.misc.SavedFastScroll}, #644). Read on every scroll, so it
     * takes no restart. Off to start.
     */
    public static final BooleanSetting SAVED_FAST_SCROLL = new BooleanSetting("hushgram_saved_fast_scroll", FALSE);

    /**
     * The same handle at the right edge of Home's feed while it scrolls
     * ({@link app.hushgram.extension.instagram.misc.SavedFastScroll}, #826). Read on every scroll, so it
     * takes no restart. Off to start.
     */
    public static final BooleanSetting FAST_SCROLL_HOME = new BooleanSetting("hushgram_fast_scroll_home", FALSE);

    /**
     * The same handle at the right edge of a chat's messages while they scroll
     * ({@link app.hushgram.extension.instagram.misc.SavedFastScroll}, #826). Read on every scroll, so it
     * takes no restart. Off to start.
     */
    public static final BooleanSetting FAST_SCROLL_CHATS = new BooleanSetting("hushgram_fast_scroll_chats", FALSE);

    /**
     * Leaves the + for a new collection off the top of both Saved screens
     * ({@link app.hushgram.extension.instagram.misc.SavedHome}, #762). Your collections stay. Read each
     * time a Saved screen sets up its top bar, so it takes no restart. Off to start.
     */
    public static final BooleanSetting HIDE_SAVED_NEW_COLLECTION =
            new BooleanSetting("hushgram_hide_saved_new_collection", FALSE);

    /**
     * Leaves the Reels tab out of the tabbed Saved screen
     * ({@link app.hushgram.extension.instagram.misc.SavedHome}, #810). Saved reels stay saved and still
     * show under All. Read each time Saved lists its tabs, so it takes no restart. Off to start.
     */
    public static final BooleanSetting HIDE_SAVED_REELS_TAB =
            new BooleanSetting("hushgram_hide_saved_reels_tab", FALSE);

    /**
     * Leaves the Saved bookmark off the top of the Search tab
     * ({@link app.hushgram.extension.instagram.misc.SavedHome}, #810). The Search tab's top bar is built
     * once, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_EXPLORE_SAVED =
            new BooleanSetting("hushgram_hide_explore_saved", FALSE, true);

    /**
     * A Likes row at the top of Settings and activity, the screen your profile's menu opens, that opens
     * the Likes screen Your activity does ({@link app.hushgram.extension.instagram.misc.LikesShortcut},
     * #1030). Read each time that screen opens, so it takes no restart. Off to start.
     */
    public static final BooleanSetting LIKES_SHORTCUT = new BooleanSetting("hushgram_likes_shortcut", FALSE);

    /**
     * A Likes feed row at the top of Settings and activity that opens Instagram's own liked feed, your
     * liked posts and reels in one feed, newest first, paging on as you scroll
     * ({@link app.hushgram.extension.instagram.misc.LikedFeed}, #1120). Read each time that screen
     * opens, so it takes no restart. Off to start.
     */
    public static final BooleanSetting LIKED_FEED = new BooleanSetting("hushgram_liked_feed", FALSE);

    /**
     * A bookmark in the corner of each post in Saved, All and every collection, that unsaves that one
     * post with a tap and saves it again with the next ({@link app.hushgram.extension.instagram.misc.SavedUnsave},
     * #1142). One post a tap, never a batch. Read each time a tile binds, so it takes no restart. Off to start.
     */
    public static final BooleanSetting SAVED_TILE_UNSAVE = new BooleanSetting("hushgram_saved_tile_unsave", FALSE);

    /**
     * Instagram stops waking itself with an alarm every minute or two to note that it is still running
     * ({@link app.hushgram.extension.instagram.misc.Heartbeat}). Read each time the next alarm would be set.
     * Off to start.
     */
    public static final BooleanSetting STOP_HEARTBEAT =
            new BooleanSetting("hushgram_stop_heartbeat", FALSE);

    /**
     * Instagram stops setting the alarm that wakes the phone five minutes on to upload its usage events
     * ({@link app.hushgram.extension.instagram.misc.Heartbeat#setUploadAlarm}). Read each time the alarm would be
     * set. Off to start.
     */
    public static final BooleanSetting STOP_UPLOAD_ALARM =
            new BooleanSetting("hushgram_stop_upload_alarm", FALSE);

    /**
     * Instagram stops queueing the job that wakes the phone about every half hour to download the feed ahead
     * of time, cancels the ones it queued, and ends any that still starts
     * ({@link app.hushgram.extension.instagram.misc.Heartbeat#stopBackgroundFetch}). Read each time a job would
     * be queued or start. Off to start.
     */
    public static final BooleanSetting STOP_BACKGROUND_FETCH =
            new BooleanSetting("hushgram_stop_background_fetch", FALSE);

    /**
     * Instagram stops queueing the scan of the phone's photos it runs ten minutes after you leave it, cancels
     * one it queued, and ends any that still starts
     * ({@link app.hushgram.extension.instagram.misc.Heartbeat#stopGalleryScan}, #341). Read each time a scan
     * would be queued or start. Off to start.
     */
    public static final BooleanSetting STOP_GALLERY_SCAN =
            new BooleanSetting("hushgram_stop_gallery_scan", FALSE);

    /**
     * Instagram stops queueing the feed download it runs while you're away each time you leave it, cancels one
     * it queued, and ends any that still starts
     * ({@link app.hushgram.extension.instagram.misc.Heartbeat#stopLeavePrefetch}, #341). Read each time a
     * download would be queued or start. Off to start.
     */
    public static final BooleanSetting STOP_LEAVE_PREFETCH =
            new BooleanSetting("hushgram_stop_leave_prefetch", FALSE);

    /**
     * Instagram's account authenticator answers Android's account feature checks at once, so Android's
     * account service lets go of it instead of keeping it running for up to 15 minutes
     * ({@link app.hushgram.extension.instagram.misc.Heartbeat#answerAccountFeatures}, #341). Read each time
     * Android asks. Off to start.
     */
    public static final BooleanSetting ANSWER_ACCOUNT_CHECKS =
            new BooleanSetting("hushgram_answer_account_checks", FALSE);

    /**
     * Two of Instagram's own components that keep its process running after you leave it are turned off
     * through Android's package manager, and turned back on with the switch off
     * ({@link app.hushgram.extension.instagram.misc.BackgroundHelpers}, #341). Read as Instagram starts, so a
     * change takes a restart. Off to start.
     */
    public static final BooleanSetting STOP_BACKGROUND_HELPERS =
            new BooleanSetting("hushgram_stop_background_helpers", FALSE, true);

    /**
     * Instagram's windows ask Android for the display's fastest mode at the resolution it runs at
     * ({@link app.hushgram.extension.instagram.misc.RefreshRate}), and on Android 15 and up a playing
     * video's view asks for that rate too (#868). Read as each activity resumes, so no restart. Off to
     * start.
     */
    public static final BooleanSetting HIGHEST_REFRESH_RATE =
            new BooleanSetting("hushgram_highest_refresh_rate", FALSE);

    /**
     * A playing video's view asks Android for the video's own frame rate, Android 15 and up (#868,
     * {@link app.hushgram.extension.instagram.misc.VideoFrameRate}), and its window for a refresh rate
     * that frame rate divides into. While {@link #HIGHEST_REFRESH_RATE} is on, the window gets the
     * fastest mode the video fits and the view asks for that mode's rate. Works on its own, with no
     * parent switch. Read before each frame, so no restart. Off to start.
     */
    public static final BooleanSetting MATCH_VIDEO_FRAME_RATE =
            new BooleanSetting("hushgram_match_video_frame_rate", FALSE);

    /**
     * Reels and feed videos play on Instagram's SurfaceView, a layer of its own that the screen composes
     * and times, instead of a TextureView, which shows the newest frame it has whenever the window draws
     * and drops or repeats a frame when two land in one refresh (#868,
     * {@link app.hushgram.extension.instagram.media.VideoSurface#surfaceOnly}). A switch that needs the
     * video on a TextureView wins over it. Read as each player is made, so no restart. Off to start.
     */
    public static final BooleanSetting SMOOTH_VIDEO_PLAYBACK =
            new BooleanSetting("hushgram_smooth_video_playback", FALSE);

    /**
     * Every emoji draws in Google's style: EmojiCompat is asked to replace every emoji it knows
     * from the font it loads from Google Play services, not only the ones the phone lacks
     * ({@link app.hushgram.extension.instagram.misc.EmojiStyle}). Read for each piece of text, but
     * text already drawn keeps its style, so a change shows fully after a restart. Off to start.
     */
    public static final BooleanSetting NOTO_EMOJI =
            new BooleanSetting("hushgram_noto_emoji", FALSE, true);

    /**
     * Where Instagram's emoji draw from: the phone's, a free emoji pack HushGram downloads, or an
     * emoji font file picked in settings ({@link app.hushgram.extension.instagram.misc.EmojiFonts}).
     * Any but the phone's goes ahead of {@link #NOTO_EMOJI}. Read once per process, so a change shows
     * after a restart. Starts on the phone's.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.EmojiChoice> EMOJI_FONT =
            new EnumSetting<>("hushgram_emoji_font", app.hushgram.extension.instagram.misc.EmojiChoice.PHONE, true);

    /**
     * Instagram's blue turns into the color picked in {@link #ACCENT_HUE} wherever it's read from the
     * theme ({@link app.hushgram.extension.instagram.misc.AccentColor}). Colors already on screen keep
     * theirs, so a change shows after a restart. Off to start.
     */
    public static final BooleanSetting ACCENT_COLOR =
            new BooleanSetting("hushgram_accent_color", FALSE, true);

    /**
     * Under {@link #ACCENT_COLOR}: the color ({@link app.hushgram.extension.instagram.misc.AccentHue}).
     * Starts on purple, and Instagram blue keeps the stock color. Material You (#187) takes the
     * wallpaper's colors on Android 12 and newer, and Custom (#520) the color in {@link #ACCENT_CUSTOM}.
     * A change shows after a restart.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.AccentHue> ACCENT_HUE =
            new EnumSetting<>("hushgram_accent_hue",
                    app.hushgram.extension.instagram.misc.AccentHue.PURPLE, true, parent(ACCENT_COLOR));

    /**
     * Under {@link #ACCENT_COLOR}: the color typed for Custom (#520), {@code #RRGGBB}
     * ({@link app.hushgram.extension.instagram.misc.CustomAccent}). Empty to start, which leaves Custom
     * on Instagram's blue. A change shows after a restart.
     */
    public static final StringSetting ACCENT_CUSTOM =
            new StringSetting("hushgram_accent_custom", "", true, parent(ACCENT_COLOR));

    /**
     * Under {@link #ACCENT_COLOR}: Instagram's red badges, the dots and counts on its icons, take the
     * picked color too (#315, {@link app.hushgram.extension.instagram.misc.AccentTheme}). A change shows
     * after a restart. Off to start.
     */
    public static final BooleanSetting ACCENT_BADGES =
            new BooleanSetting("hushgram_accent_badges", FALSE, true, parent(ACCENT_COLOR));

    /**
     * Under {@link #ACCENT_COLOR}: Instagram's icons, the top bar's, the tab bar's and a post's
     * buttons among them, take the picked color too (#8, {@link app.hushgram.extension.instagram.misc.AccentTheme}).
     * Text keeps its color. A change shows after a restart. Off to start.
     */
    public static final BooleanSetting ACCENT_ICONS =
            new BooleanSetting("hushgram_accent_icons", FALSE, true, parent(ACCENT_COLOR));

    /**
     * Under {@link #ACCENT_ICONS}: Instagram's primary text, names, captions and titles, takes the
     * icons' shade of the picked color too (#187, {@link app.hushgram.extension.instagram.misc.AccentTheme}).
     * Secondary text stays gray. A change shows after a restart. Off to start.
     */
    public static final BooleanSetting ACCENT_TEXT =
            new BooleanSetting("hushgram_accent_text", FALSE, true, parent(ACCENT_ICONS));

    /**
     * Under {@link #ACCENT_TEXT}: Instagram's gray text, times, labels and second lines, takes a softer
     * shade of the picked color too (#8, {@link app.hushgram.extension.instagram.misc.AccentTheme}).
     * A change shows after a restart. Off to start.
     */
    public static final BooleanSetting ACCENT_SUBTEXT =
            new BooleanSetting("hushgram_accent_subtext", FALSE, true, parent(ACCENT_TEXT));

    /**
     * Under {@link #ACCENT_TEXT}: a color typed for text (#1223,
     * {@link app.hushgram.extension.instagram.misc.AccentParts}), saved as #RRGGBB, or empty for none.
     * Text in the accent color's text takes it in place of the icons' shade, and gray text takes it at
     * 70% with Gray text on. Empty to start. A change shows after a restart.
     */
    public static final StringSetting ACCENT_TEXT_COLOR =
            new StringSetting("hushgram_accent_text_color", "", true, parent(ACCENT_TEXT));

    /**
     * Under {@link #ACCENT_COLOR}: a color typed for links (#1223), saved as #RRGGBB, or empty for none.
     * The links that take the picked color take it instead. Empty to start. A change shows after a restart.
     */
    public static final StringSetting ACCENT_LINK_COLOR =
            new StringSetting("hushgram_accent_link_color", "", true, parent(ACCENT_COLOR));

    /**
     * Under {@link #ACCENT_COLOR}: a color typed for Instagram's divider lines (#1223), saved as #RRGGBB,
     * or empty for none, on each screen the accent color goes onto. Empty to start. A change shows after
     * a restart.
     */
    public static final StringSetting ACCENT_DIVIDER_COLOR =
            new StringSetting("hushgram_accent_divider_color", "", true, parent(ACCENT_COLOR));

    /**
     * Under {@link #ACCENT_COLOR}: the buttons beside a reel and their counts, white over the video,
     * take the picked color too (#187, {@link app.hushgram.extension.instagram.misc.AccentTheme#reelButtons(int)}).
     * A change shows after a restart. Off to start.
     */
    public static final BooleanSetting ACCENT_REELS =
            new BooleanSetting("hushgram_accent_reels", FALSE, true, parent(ACCENT_COLOR));

    /**
     * Under {@link #ACCENT_COLOR}: a reel's author name and caption, white over the video, take the
     * picked color too, Custom included (#1005, {@link app.hushgram.extension.instagram.misc.AccentTheme#reelText(int)}).
     * A change shows after a restart. Off to start.
     */
    public static final BooleanSetting ACCENT_REEL_TEXT =
            new BooleanSetting("hushgram_accent_reel_text", FALSE, true, parent(ACCENT_COLOR));

    /**
     * Under {@link #ACCENT_COLOR}: Saved's filters take the picked color, a border and title on the
     * others and a fill on the one you're on (#187,
     * {@link app.hushgram.extension.instagram.misc.AccentTheme#savedFilter}). Off to start.
     */
    public static final BooleanSetting ACCENT_PILLS =
            new BooleanSetting("hushgram_accent_pills", FALSE, true, parent(ACCENT_COLOR));

    /**
     * Under {@link #ACCENT_COLOR}: the gradient on story rings runs through the picked color instead
     * of Instagram's (#187, {@link app.hushgram.extension.instagram.misc.AccentTheme}). A few other
     * things read that gradient and change with it. A change shows after a restart. Off to start.
     */
    public static final BooleanSetting ACCENT_RINGS =
            new BooleanSetting("hushgram_accent_rings", FALSE, true, parent(ACCENT_COLOR));

    /**
     * Under {@link #ACCENT_RINGS}: story rings take one shade of the picked color, the fill, instead
     * of running light to deep (#519, {@link app.hushgram.extension.instagram.misc.AccentTheme}). A
     * change shows after a restart. Off to start.
     */
    public static final BooleanSetting ACCENT_RINGS_SOLID =
            new BooleanSetting("hushgram_accent_rings_solid", FALSE, true, parent(ACCENT_RINGS));

    /**
     * Under {@link #ACCENT_COLOR}: screens, panels, cards and menus take a very dark or very light
     * shade of the picked color (#187, {@link app.hushgram.extension.instagram.misc.AccentTheme}).
     * Story and reel viewers keep theirs. A change shows after a restart. Off to start.
     */
    public static final BooleanSetting ACCENT_BACKGROUNDS =
            new BooleanSetting("hushgram_accent_backgrounds", FALSE, true, parent(ACCENT_COLOR));

    /**
     * Instagram's older look (#639, {@link app.hushgram.extension.instagram.misc.AccentTheme}): dark mode
     * turns navy with charcoal panels, light mode off-white. Story and reel viewers keep theirs. Works
     * with Accent color on or off and wins over its backgrounds and Pure black. A change shows after a
     * restart. Off to start.
     */
    public static final BooleanSetting CLASSIC_COLORS =
            new BooleanSetting("hushgram_classic_colors", FALSE, true);

    /**
     * HushGram's logo on the screen Android shows while Instagram starts, on Android 13 and newer
     * ({@link app.hushgram.extension.instagram.misc.LaunchScreen}). Android keeps the answer, so a
     * change shows from the next start. Off to start.
     */
    public static final BooleanSetting LAUNCH_SCREEN =
            new BooleanSetting("hushgram_launch_screen", FALSE, true);

    /**
     * That screen filled with the accent color, or Instagram's blue while Accent color is off (#528).
     * A typed color shows as the nearest fixed one, since Android draws the screen from the theme
     * alone. Shows from the next start. Off to start.
     */
    public static final BooleanSetting LAUNCH_SCREEN_ACCENT =
            new BooleanSetting("hushgram_launch_screen_accent", FALSE, true, parent(LAUNCH_SCREEN));

    /**
     * Words of your own at the top of Home in place of Instagram's logo, with the Home header text
     * patch in the build ({@link app.hushgram.extension.instagram.misc.HeaderText}, #454). Blank
     * keeps the logo, and so does a paused Instagram. The header reads it before each draw, so a
     * change shows without a restart. Not a switch.
     */
    public static final StringSetting HEADER_TEXT = new StringSetting("hushgram_header_text", "");

    /**
     * The name of a picture of your own for the top of Home, which takes the place of
     * {@link #HEADER_TEXT}'s words and Instagram's logo ({@link
     * app.hushgram.extension.instagram.misc.HeaderPicture}, #454). Empty keeps the words or the logo,
     * and so does a paused Instagram. Only the settings screen writes it, after the shrunk copy has
     * been written to Instagram's files. It isn't a switch, and a settings file leaves it out: the
     * picture can't travel in one, and the name alone would point at nothing on another phone.
     */
    public static final StringSetting HEADER_PICTURE =
            new StringSetting("hushgram_header_picture", "", false, false);

    /**
     * Puts {@link #HEADER_TEXT}'s words, or the picture, in the middle of the top of Home instead of
     * where Instagram puts its logo (#688). Read before each draw, so a change shows without a
     * restart. Off to start.
     */
    public static final BooleanSetting HEADER_TEXT_CENTER = new BooleanSetting("hushgram_header_text_center", FALSE);

    /**
     * The font {@link #HEADER_TEXT}'s words draw in (#688). Read before each draw, so a change shows
     * without a restart. Starts on the bold font the words always had.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.HeaderText.Font> HEADER_TEXT_FONT =
            new EnumSetting<>("hushgram_header_text_font", app.hushgram.extension.instagram.misc.HeaderText.Font.BOLD);

    /**
     * The font Instagram's text draws in: Instagram's own, the phone's, or a font file picked in
     * settings ({@link app.hushgram.extension.instagram.misc.Fonts}). Instagram keeps its fonts once
     * loaded, so a change shows after a restart. Starts on Instagram's own.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.FontChoice> FONT =
            new EnumSetting<>("hushgram_font", app.hushgram.extension.instagram.misc.FontChoice.INSTAGRAM, true);

    /**
     * How big Instagram's text draws, in percent of the size the phone's own font size setting gives
     * it, with the Change the font patch in the build ({@link
     * app.hushgram.extension.instagram.misc.TextSize}, #682). Any font, Instagram's own included.
     * Shows after a restart. Starts at 100, which changes nothing.
     */
    public static final IntegerSetting TEXT_SIZE =
            new IntegerSetting("hushgram_text_size_percent", 100, true).withRange(70, 200);

    /**
     * The icon on the home screen and in the app drawer: Instagram's own, HushGram's, or Instagram's
     * glyph on black, on plum or in black on white ({@link app.hushgram.extension.instagram.misc.AppIcon},
     * #284, #353). It
     * changes when Instagram next goes to the background. Starts on Instagram's own.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.AppIconChoice> APP_ICON =
            new EnumSetting<>("hushgram_app_icon", app.hushgram.extension.instagram.misc.AppIconChoice.INSTAGRAM);

    static {
        // Changing the icon can take it off the home screen, so a pause leaves the pick where it is.
        Setting.keepWhenPaused(APP_ICON);
    }

    /**
     * The rows Instagram's own Settings and activity screen leaves out, as the names of Instagram's
     * row ids with commas between ({@link app.hushgram.extension.instagram.misc.SettingsRows}, #235):
     * ARCHIVE, CLOSE_FRIENDS and the like. Nothing named is the start, so every row shows. Read as
     * the screen makes each row, so a change shows the next time it opens.
     */
    public static final StringSetting HIDDEN_SETTINGS_ROWS =
            new StringSetting("hushgram_hidden_settings_rows", "");

    /**
     * The rows Instagram's settings screen has shown on this phone, a line each: the row's id name, a
     * tab and its title as Instagram showed it. Fills in as that screen opens, so the list of rows to
     * hide offers what this phone has. Not a switch, and left out of a backup.
     */
    public static final StringSetting SEEN_SETTINGS_ROWS =
            new StringSetting("hushgram_seen_settings_rows", "", false, false);

    /**
     * Every notification Instagram posts joins one group with a count
     * ({@link app.hushgram.extension.instagram.misc.NotificationGroups}). Read at each post. Off to
     * start.
     */
    public static final BooleanSetting GROUP_NOTIFICATIONS =
            new BooleanSetting("hushgram_group_notifications", FALSE);

    /** With {@link #GROUP_NOTIFICATIONS} on, a group per notification channel in place of one. */
    public static final BooleanSetting GROUP_NOTIFICATIONS_BY_TYPE =
            new BooleanSetting("hushgram_group_notifications_by_type", FALSE, parent(GROUP_NOTIFICATIONS));

    /**
     * The notification channels whose posts never reach the shade, as Instagram's channel ids with
     * commas between ({@link app.hushgram.extension.instagram.misc.NotificationGroups#mutedChannels}).
     * Nothing named is the start, so every notification posts. Read at each post, with or without
     * {@link #GROUP_NOTIFICATIONS}.
     */
    public static final StringSetting MUTED_NOTIFICATION_CHANNELS =
            new StringSetting("hushgram_muted_notification_channels", "");

    /**
     * The push for a reaction or a like on your message in a chat stays out of the shade
     * ({@link app.hushgram.extension.instagram.misc.ReactionPushes}, #1248). The chat and its line in
     * the chat list still show the reaction. Read at each push. Off to start.
     */
    public static final BooleanSetting MUTE_REACTION_PUSHES =
            new BooleanSetting("hushgram_mute_reaction_pushes", FALSE);

    /**
     * Each time Instagram goes to the background with more than {@link #MEDIA_CACHE_LIMIT_MB} in its
     * cache folders, they're emptied ({@link app.hushgram.extension.instagram.misc.MediaCache}). Off
     * to start.
     */
    public static final BooleanSetting CLEAR_MEDIA_CACHE =
            new BooleanSetting("hushgram_clear_media_cache", FALSE);

    /**
     * How many megabytes Instagram's saved photos and videos may take before Clear the media cache
     * empties them, from a slider under it (#713). 500, the size it always had, to start.
     */
    public static final IntegerSetting MEDIA_CACHE_LIMIT_MB =
            new IntegerSetting("hushgram_media_cache_limit_mb", 500, false, parent(CLEAR_MEDIA_CACHE))
                    .withRange(100, 4000);

    /**
     * Follows you or Doesn't follow you beside the name on someone's profile
     * ({@link app.hushgram.extension.instagram.profile.FriendshipStatus}). Read each time Instagram
     * binds a profile's name.
     */
    public static final BooleanSetting SHOW_FRIENDSHIP_STATUS =
            new BooleanSetting("hushgram_show_friendship_status", TRUE);

    /**
     * Show if a profile follows you as a chip under the profile's counts, which also says Following
     * each other ({@link app.hushgram.extension.instagram.profile.FriendshipStatus}), instead of the
     * gray label by the name. Off to start, and greyed while {@link #SHOW_FRIENDSHIP_STATUS} is off,
     * since no chip shows then. Read each time Instagram binds a profile's name.
     */
    public static final BooleanSetting FRIENDSHIP_STATUS_CHIP =
            new BooleanSetting("hushgram_friendship_status_chip", FALSE, parent(SHOW_FRIENDSHIP_STATUS));

    /**
     * Where the chip goes and how big it is (#157): under the counts at its usual size, or small and
     * centered under the profile picture. Needs {@link #FRIENDSHIP_STATUS_CHIP}. Read each time
     * Instagram binds a profile's name. Under the counts to start.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.profile.FollowLabelPlace> FOLLOW_LABEL_PLACE =
            new EnumSetting<>("hushgram_follow_label_place",
                    app.hushgram.extension.instagram.profile.FollowLabelPlace.UNDER_COUNTS, parent(FRIENDSHIP_STATUS_CHIP));

    /**
     * Show if a profile follows you as an icon in the profile's top bar, just before its menu (#842):
     * a green check when the account follows you and a red cross when it doesn't, instead of the label
     * by the name or the chip. Off to start, and greyed while {@link #SHOW_FRIENDSHIP_STATUS} is off.
     * Read each time Instagram binds a profile's name.
     */
    public static final BooleanSetting FOLLOW_ICON_AT_TOP =
            new BooleanSetting("hushgram_follow_icon_at_top", FALSE, parent(SHOW_FRIENDSHIP_STATUS));

    /**
     * Doesn't follow you on the rows of your own Following list
     * ({@link app.hushgram.extension.instagram.profile.FollowingList}). Off to start. Read each time
     * Instagram binds a row of a follow list.
     */
    public static final BooleanSetting MARK_FOLLOWING_LIST =
            new BooleanSetting("hushgram_mark_following_list", FALSE);

    /**
     * The Following list mark as a badge on each profile picture instead of words: a green check for
     * an account that follows you back, a red cross for one that doesn't (#572)
     * ({@link app.hushgram.extension.instagram.profile.FollowBadge}). Off to start. Read each time
     * Instagram binds a row of a follow list.
     */
    public static final BooleanSetting FOLLOW_MARK_ON_PICTURE =
            new BooleanSetting("hushgram_follow_mark_on_picture", FALSE, parent(MARK_FOLLOWING_LIST));

    /**
     * Your own Following list with the accounts that don't follow you back first
     * ({@link app.hushgram.extension.instagram.profile.FollowingList}). Off to start. Read each time
     * Instagram rebuilds the rows of a follow list.
     */
    public static final BooleanSetting FOLLOWING_NOT_BACK_FIRST =
            new BooleanSetting("hushgram_following_not_back_first", FALSE);

    /**
     * Your own Following list without the Message button at the end of each account you follow
     * (#1254, #826) ({@link app.hushgram.extension.instagram.profile.FollowingMessage}). Off to start.
     * Read each time Instagram binds a row of a follow list.
     */
    public static final BooleanSetting HIDE_FOLLOWING_MESSAGE =
            new BooleanSetting("hushgram_hide_following_message", FALSE);

    /**
     * A Block button on each row of a Followers or Following list (#613, #723) that opens Instagram's
     * own block sheet for that account ({@link app.hushgram.extension.instagram.profile.FollowListBlock}).
     * Off to start. Read each time Instagram binds a row of a follow list.
     */
    public static final BooleanSetting BLOCK_BUTTON_ON_FOLLOW_LISTS =
            new BooleanSetting("hushgram_block_button_on_follow_lists", FALSE);

    /**
     * Recent unfollowers ({@link app.hushgram.extension.instagram.profile.Unfollowers}): your own
     * Followers list compared each time it has loaded to the end. Off to start. Read each time
     * Instagram rebuilds the rows of a follow list.
     */
    public static final BooleanSetting TRACK_UNFOLLOWERS =
            new BooleanSetting("hushgram_track_unfollowers", FALSE);

    /**
     * Under {@link #TRACK_UNFOLLOWERS}, Notify me of unfollowers (#492): a notification when a Followers
     * list you scrolled to the end is missing people the one before had
     * ({@link app.hushgram.extension.instagram.profile.FollowerAlert}). Only Recent unfollowers compares
     * the lists, so it rests while that's off. Off to start.
     */
    public static final BooleanSetting NOTIFY_UNFOLLOWS =
            new BooleanSetting("hushgram_notify_unfollows", FALSE, parent(TRACK_UNFOLLOWERS));

    /**
     * Hold a tab at the top of a Followers or Following list to show everyone, only public accounts or
     * only private accounts in it (#847) ({@link app.hushgram.extension.instagram.profile.FollowListFilter}).
     * Off to start. Read each time Instagram binds a row or rebuilds the rows of a follow list.
     */
    public static final BooleanSetting FOLLOW_LIST_FILTER =
            new BooleanSetting("hushgram_follow_list_filter", FALSE);

    /**
     * Since when each account on your own Followers and Following lists has followed you, or you them,
     * counted from the first time HushGram saw the whole list (#847)
     * ({@link app.hushgram.extension.instagram.profile.FollowDates}). Off to start. Read each time
     * Instagram binds a row or rebuilds the rows of a follow list.
     */
    public static final BooleanSetting FOLLOW_DATES =
            new BooleanSetting("hushgram_follow_dates", FALSE);

    /**
     * Suggested for you and the Discover people button on profiles
     * ({@link app.hushgram.extension.instagram.profile.ProfileSuggestions}). Read each time Instagram
     * builds or binds a profile's header, so off or paused, the suggestions are back on the next one.
     * Off to start.
     */
    public static final BooleanSetting HIDE_PROFILE_SUGGESTIONS =
            new BooleanSetting("hushgram_hide_profile_suggestions", FALSE);

    /**
     * The Suggested for you section under the followers and following lists
     * ({@link app.hushgram.extension.instagram.profile.ProfileSuggestions#followList}), the Suggested
     * tab on other people's follow lists and the section under their mutual followers (#302). Read as
     * a list opens or draws, so off or paused, they're back on the next list. Off to start.
     */
    public static final BooleanSetting HIDE_FOLLOW_LIST_SUGGESTIONS =
            new BooleanSetting("hushgram_hide_follow_list_suggestions", FALSE);

    /**
     * The Complete your profile cards on your own profile, like Add bio and Find people to follow
     * ({@link app.hushgram.extension.instagram.profile.ProfileSuggestions#hideCompletionCards}). Read
     * each time your profile's posts are laid out, so off or paused, the cards are back on the next
     * one. Off to start (#159).
     */
    public static final BooleanSetting HIDE_PROFILE_COMPLETION =
            new BooleanSetting("hushgram_hide_profile_completion", FALSE);

    /**
     * The People you don't follow back section under your notifications, accounts that follow you
     * with a Follow back button on each
     * ({@link app.hushgram.extension.instagram.profile.ProfileSuggestions#followBacks} and
     * {@link app.hushgram.extension.instagram.profile.ProfileSuggestions#hidesSuggestionSection}). Read each
     * time the notifications load, so off or paused, the section is back on the next load. Follow
     * notifications stay either way. Off to start (#161).
     */
    public static final BooleanSetting HIDE_FOLLOW_BACK_SUGGESTIONS =
            new BooleanSetting("hushgram_hide_follow_back_suggestions", FALSE);

    /**
     * Notification rows that only suggest something, a thread from an account you don't follow or
     * someone you might know
     * ({@link app.hushgram.extension.instagram.profile.ProfileSuggestions#keepNotification}), and the
     * account sections that only suggest people, such as Suggested for you
     * ({@link app.hushgram.extension.instagram.profile.ProfileSuggestions#hidesSuggestionSection}, #112).
     * Read each time the notifications load, so off or paused, they're back on the next load. Likes,
     * comments, mentions, new followers and follow requests stay either way. Off to start (#181).
     */
    public static final BooleanSetting HIDE_NOTIFICATION_SUGGESTIONS =
            new BooleanSetting("hushgram_hide_notification_suggestions", FALSE);

    /**
     * Notification rows inviting you to join someone's channel, one at a time or as a roundup
     * ({@link app.hushgram.extension.instagram.profile.ProfileSuggestions#isChannelInvite}, #259). Read
     * each time the notifications load, so off or paused, they're back on the next load. Off to start.
     */
    public static final BooleanSetting HIDE_NOTIFICATION_CHANNEL_INVITES =
            new BooleanSetting("hushgram_hide_notification_channel_invites", FALSE);

    /**
     * The Featured section at the top of your notifications, header and rows: posts and threads the
     * server picks to show you there
     * ({@link app.hushgram.extension.instagram.profile.ProfileSuggestions#featuredRows}, #259). Read
     * each time the notifications load, so off or paused, it's back on the next load. Off to start.
     */
    public static final BooleanSetting HIDE_NOTIFICATION_FEATURED =
            new BooleanSetting("hushgram_hide_notification_featured", FALSE);

    /**
     * The kinds of notification row taken off your notifications, as the server's names for them with
     * commas between ({@link app.hushgram.extension.instagram.profile.NotificationKinds#parse}, #756). The
     * list offers the kinds this phone has seen. Nothing named is the start. Read as each row is parsed, so
     * a change shows on the next load, and paused, every row is back.
     */
    public static final StringSetting HIDDEN_NOTIFICATION_KINDS =
            new StringSetting("hushgram_hidden_notification_kinds", "");

    /**
     * The red dot on the heart when nothing but Featured is behind it: the badge's dot count is
     * answered 0 while no like, comment, follow or tag is counted
     * ({@link app.hushgram.extension.instagram.profile.ProfileSuggestions#featuredDot}, #189). Read
     * each time the badge counts are built, so off or paused, it's back with the next one. Off to start.
     */
    public static final BooleanSetting HIDE_FEATURED_DOT =
            new BooleanSetting("hushgram_hide_featured_dot", FALSE);

    /**
     * The heart's whole badge at the top of Home, its red dot and its popup with numbers: every count
     * under the heart is answered 0
     * ({@link app.hushgram.extension.instagram.profile.ProfileSuggestions#heartCounts}, #908). Your
     * messages' badge is another one and stays. Read each time the badge counts are built, so off or
     * paused, it's back with the next one. Off to start.
     */
    public static final BooleanSetting HIDE_HEART_BADGE =
            new BooleanSetting("hushgram_hide_heart_badge", FALSE);

    /**
     * The row of story highlights on profiles
     * ({@link app.hushgram.extension.instagram.profile.ProfileHighlights}). Read each time Instagram
     * lays out a profile's header, so a change shows on the next profile opened. Off to start.
     */
    public static final BooleanSetting HIDE_HIGHLIGHTS =
            new BooleanSetting("hushgram_hide_highlights", FALSE);

    /**
     * The numbers on Followers and Following at the top of profiles, so only the words stay (#771,
     * {@link app.hushgram.extension.instagram.feed.ProfileFollowCounts}). Read before each frame of a
     * resumed screen, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_PROFILE_FOLLOW_COUNTS =
            new BooleanSetting("hushgram_hide_profile_follow_counts", FALSE);

    /**
     * The Followers and Following buttons at the top of profiles, with no gap left (#771,
     * {@link app.hushgram.extension.instagram.feed.ProfileFollowCounts}). Read before each frame of a
     * resumed screen, so it needs no restart. Off to start.
     */
    public static final BooleanSetting HIDE_PROFILE_FOLLOW_BUTTONS =
            new BooleanSetting("hushgram_hide_profile_follow_buttons", FALSE);

    /**
     * Select all beside Select on Your activity's photo and video grids (#762,
     * {@link app.hushgram.extension.instagram.profile.ActivitySelectAll}). Read each time a screen lays
     * out, so it needs no restart. Off to start.
     */
    public static final BooleanSetting ACTIVITY_SELECT_ALL =
            new BooleanSetting("hushgram_activity_select_all", FALSE);

    /**
     * The tabs Instagram leaves off other people's profiles, as Instagram's tab keys with commas between ({@link app.hushgram.extension.instagram.profile.ProfileTabs}):
     * any of profile_fan_club_grid (Subscriptions, #721), profile_clips, profile_reposts and profile_tagged_media_photos_of_you. Nothing named is the start, so every tab shows. The grid is
     * never offered. Read each time Instagram builds a profile's tabs, so it shows on the next profile opened. Before #296 it covered your own
     * profile too, so {@link #HIDDEN_OWN_PROFILE_TABS} follows it until that's saved.
     */
    public static final StringSetting HIDDEN_PROFILE_TABS =
            new StringSetting("hushgram_hidden_profile_tabs", "");

    /**
     * The tabs Instagram leaves off your own profile (#296), the same keys as {@link #HIDDEN_PROFILE_TABS}. Starts as
     * {@link ProfileTabs#SAME_AS_OTHERS}, which means it was never saved and your profile follows the other-profiles value, so a pick
     * made before the split keeps covering both. Saving either row writes a real value here.
     */
    public static final StringSetting HIDDEN_OWN_PROFILE_TABS =
            new StringSetting("hushgram_hidden_own_profile_tabs", ProfileTabs.SAME_AS_OTHERS);

    /**
     * The Threads button on profiles' top bar
     * ({@link app.hushgram.extension.instagram.profile.ThreadsButton}). Read each time Instagram
     * builds a profile's top bar, so a change shows on the next profile opened. Off to start.
     */
    public static final BooleanSetting HIDE_THREADS_BUTTON =
            new BooleanSetting("hushgram_hide_threads_button", FALSE);

    /**
     * The Create button, the plus at the top of your own profile
     * ({@link app.hushgram.extension.instagram.profile.ThreadsButton}, #254). Read each time Instagram
     * builds a profile's top bar, so a change shows on the next profile opened. Off to start.
     */
    public static final BooleanSetting HIDE_CREATE_BUTTON =
            new BooleanSetting("hushgram_hide_create_button", FALSE);

    /**
     * The "Create your first post" prompt filling your own profile's grid while it has no posts, with
     * its picture and Create button ({@link app.hushgram.extension.instagram.profile.ThreadsButton},
     * #762). Read each time the grid decides whether to show it, so a change shows on the next profile
     * opened. Other people's empty profiles keep theirs. Off to start.
     */
    public static final BooleanSetting HIDE_EMPTY_PROFILE_PROMPT =
            new BooleanSetting("hushgram_hide_empty_profile_prompt", FALSE);

    /**
     * The Share profile button in your profile's row of action buttons, with Edit profile taking its
     * space ({@link app.hushgram.extension.instagram.profile.ShareProfileButton}, #253). Read each time
     * Instagram builds the row, so a change shows on the next profile opened. Off to start.
     */
    public static final BooleanSetting HIDE_SHARE_PROFILE_BUTTON =
            new BooleanSetting("hushgram_hide_share_profile_button", FALSE);

    /**
     * The Subscribe button in a creator's row of action buttons, with Following and Message taking
     * its space ({@link app.hushgram.extension.instagram.profile.ShareProfileButton}, #248). Read each
     * time Instagram builds the row, so a change shows on the next profile opened. Off to start.
     */
    public static final BooleanSetting HIDE_SUBSCRIBE_PROFILE_BUTTON =
            new BooleanSetting("hushgram_hide_subscribe_profile_button", FALSE);

    /**
     * The arrow at the end of a profile's row of action buttons, which opens a menu of the buttons
     * that didn't fit ({@link app.hushgram.extension.instagram.profile.ShareProfileButton}, #248).
     * Read each time Instagram builds the row. Off to start.
     */
    public static final BooleanSetting HIDE_PROFILE_OVERFLOW_BUTTON =
            new BooleanSetting("hushgram_hide_profile_overflow_button", FALSE);

    /**
     * The Notes bubble on profile pictures, yours included
     * ({@link app.hushgram.extension.instagram.profile.ProfileNotes}). Read each time Instagram opens
     * a profile, so a change shows on the next profile opened. Off to start.
     */
    public static final BooleanSetting HIDE_PROFILE_NOTES =
            new BooleanSetting("hushgram_hide_profile_notes", FALSE);

    /**
     * The Threads badge in the row of banners under the bio on other people's profiles, yours kept
     * ({@link app.hushgram.extension.instagram.profile.ProfileBanners}, #627). Read each time
     * Instagram builds a profile's header, so a change shows on the next profile opened. Off to start.
     */
    public static final BooleanSetting HIDE_PROFILE_THREADS_BADGE =
            new BooleanSetting("hushgram_hide_profile_threads_badge", FALSE);

    /**
     * The links to a Facebook profile, page or group in the row of banners under the bio on other
     * people's profiles, yours kept ({@link app.hushgram.extension.instagram.profile.ProfileBanners},
     * #627). Read each time Instagram builds a profile's header. Off to start.
     */
    public static final BooleanSetting HIDE_PROFILE_FACEBOOK_LINKS =
            new BooleanSetting("hushgram_hide_profile_facebook_links", FALSE);

    /**
     * The WhatsApp link in the row of banners under the bio on other people's profiles, yours kept
     * ({@link app.hushgram.extension.instagram.profile.ProfileBanners}, #627). Read each time
     * Instagram builds a profile's header. Off to start.
     */
    public static final BooleanSetting HIDE_PROFILE_WHATSAPP_LINK =
            new BooleanSetting("hushgram_hide_profile_whatsapp_link", FALSE);

    /**
     * The song someone picked for their profile, in the row of banners under the bio on other
     * people's profiles, yours kept ({@link app.hushgram.extension.instagram.profile.ProfileBanners},
     * #627). Read each time Instagram builds a profile's header. Off to start.
     */
    public static final BooleanSetting HIDE_PROFILE_SONG =
            new BooleanSetting("hushgram_hide_profile_song", FALSE);

    /**
     * The interests someone added to their profile, in the row of banners under the bio on other
     * people's profiles, yours kept ({@link app.hushgram.extension.instagram.profile.ProfileBanners},
     * #627). Read each time Instagram builds a profile's header. Off to start.
     */
    public static final BooleanSetting HIDE_PROFILE_INTERESTS =
            new BooleanSetting("hushgram_hide_profile_interests", FALSE);

    /**
     * The invite to someone's broadcast channel in the row of banners under the bio on other
     * people's profiles, yours kept ({@link app.hushgram.extension.instagram.profile.ProfileBanners},
     * #627). Read each time Instagram builds a profile's header. Off to start.
     */
    public static final BooleanSetting HIDE_PROFILE_CHANNEL_BANNER =
            new BooleanSetting("hushgram_hide_profile_channel_banner", FALSE);

    /**
     * Every other kind in the row of banners under the bio on other people's profiles (events,
     * fundraisers, schools, business hours and kinds Instagram adds later), yours kept and the Muse
     * banner left to Hide Meta AI ({@link app.hushgram.extension.instagram.profile.ProfileBanners},
     * #627). Read each time Instagram builds a profile's header. Off to start.
     */
    public static final BooleanSetting HIDE_OTHER_PROFILE_BANNERS =
            new BooleanSetting("hushgram_hide_other_profile_banners", FALSE);

    /**
     * The row of links under the bio on other people's profiles (a website, or a business's links),
     * yours kept ({@link app.hushgram.extension.instagram.profile.ProfileBanners#links}, #627). Read
     * each time Instagram draws a profile's header. Off to start.
     */
    public static final BooleanSetting HIDE_PROFILE_LINKS =
            new BooleanSetting("hushgram_hide_profile_links", FALSE);

    /**
     * Opening someone's profile goes on to their posts as a scrolling list, the one Instagram opens for a
     * tapped post, with the grid one Back away ({@link app.hushgram.extension.instagram.profile.PostsList}).
     * Read each time a posts tab comes up, so a change shows on the next profile opened. Off to start.
     */
    public static final BooleanSetting PROFILE_POSTS_LIST =
            new BooleanSetting("hushgram_profile_posts_list", FALSE);

    /**
     * A calendar on a profile's top bar that takes the posts grid back to a day
     * ({@link app.hushgram.extension.instagram.profile.GridJump}). Read each time the bar is bound and
     * at each tap, so a change shows on the next profile opened. Off to start.
     */
    public static final BooleanSetting PROFILE_GRID_JUMP =
            new BooleanSetting("hushgram_profile_grid_jump", FALSE);

    /**
     * The arrow next to Reels on a profile, with Latest and Most viewed, on profiles Instagram doesn't
     * offer it for (#679, {@link app.hushgram.extension.instagram.profile.ReelSort}). Read each time the
     * Reels tab comes up or its title is tapped, so no restart. Off to start.
     */
    public static final BooleanSetting PROFILE_REEL_SORT =
            new BooleanSetting("hushgram_profile_reel_sort", FALSE);

    /**
     * Order of loaded posts on profiles (#1096): the order a profile's posts grid and Reels tab show what
     * they have loaded in, Instagram's own or oldest, most liked or most commented first
     * ({@link app.hushgram.extension.instagram.profile.LoadedPosts}). Read each time a grid builds its rows,
     * so no restart. Instagram's order to start.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.profile.LoadedOrder> PROFILE_LOADED_ORDER =
            new EnumSetting<>("hushgram_profile_loaded_order", app.hushgram.extension.instagram.profile.LoadedOrder.INSTAGRAM, false);

    /**
     * Search loaded posts (#1095): a row in the menu on a profile that shows only the loaded posts and
     * reels whose caption, hashtags or alt text hold the words typed
     * ({@link app.hushgram.extension.instagram.profile.LoadedSearch}). Read when the menu opens and as
     * each grid builds its rows, so no restart. Off to start.
     */
    public static final BooleanSetting PROFILE_LOADED_SEARCH =
            new BooleanSetting("hushgram_profile_loaded_search", FALSE);

    /**
     * Search in Saved (#1098): a row in the options of Saved and of each collection that shows only
     * the loaded posts whose caption, hashtags or @username hold the words typed
     * ({@link app.hushgram.extension.instagram.profile.SavedSearch}). Read when the options open and
     * as the grid makes its rows, so no restart. Off to start.
     */
    public static final BooleanSetting SAVED_LOADED_SEARCH =
            new BooleanSetting("hushgram_saved_loaded_search", FALSE);

    /**
     * A sideways swipe on Home that would open the camera
     * ({@link app.hushgram.extension.instagram.feed.SwipeToCreate}). Read at each step of a swipe,
     * so a change shows on the next one. Off to start.
     */
    public static final BooleanSetting STOP_SWIPE_TO_CREATE =
            new BooleanSetting("hushgram_stop_swipe_to_create", FALSE);

    /**
     * A swipe left on Home that would open Messages, the inbox Instagram slides in past Home on the
     * classic tab bar, and Swipe left for Messages' own swipe (#770). Read at each step of a swipe,
     * so a change shows on the next one. Off to start.
     */
    public static final BooleanSetting STOP_SWIPE_TO_MESSAGES =
            new BooleanSetting("hushgram_stop_swipe_to_messages", FALSE);

    /**
     * What a swipe right on Home opens ({@link app.hushgram.extension.instagram.feed.HomeSwipe}), the camera
     * to start. Read at each step of a swipe, so a change shows on the next one.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.feed.HomeSwipe> HOME_SWIPE_OPENS =
            new EnumSetting<>("hushgram_home_swipe_opens", app.hushgram.extension.instagram.feed.HomeSwipe.CAMERA);

    /**
     * A swipe left on Home opening Messages, as Instagram used to
     * ({@link app.hushgram.extension.instagram.feed.HomeLeftSwipe}, #639). Read as each touch goes
     * down, so a change shows on the next swipe. Off to start.
     */
    public static final BooleanSetting SWIPE_LEFT_MESSAGES =
            new BooleanSetting("hushgram_swipe_left_messages", FALSE);

    /**
     * A sideways swipe between the main tabs
     * ({@link app.hushgram.extension.instagram.feed.TabSwipe}). Read at each touch, so a change
     * shows on the next swipe. Off to start.
     */
    public static final BooleanSetting STOP_TAB_SWIPING =
            new BooleanSetting("hushgram_stop_tab_swiping", FALSE);

    /**
     * The cards of accounts and creators to follow that Instagram puts between reels
     * ({@link app.hushgram.extension.instagram.reels.ReelsSuggestions}). Read as each page of
     * reels arrives, so a change shows from the next page. Off to start.
     */
    public static final BooleanSetting HIDE_REELS_SUGGESTIONS =
            new BooleanSetting("hushgram_hide_reels_suggestions", FALSE);

    /**
     * The pages of friends' stories Instagram puts between reels, titled "Catch up with friends"
     * ({@link app.hushgram.extension.instagram.reels.ReelsSuggestions}, #730). Read as each page of
     * reels arrives, so a change shows from the next page. Off to start.
     */
    public static final BooleanSetting HIDE_REELS_STORIES =
            new BooleanSetting("hushgram_hide_reels_stories", FALSE);

    /**
     * The cards Instagram puts between reels to bring people over to Threads
     * ({@link app.hushgram.extension.instagram.reels.ReelsSuggestions}, #765). Read as each page of
     * reels arrives, so a change shows from the next page. Off to start.
     */
    public static final BooleanSetting HIDE_REELS_THREADS =
            new BooleanSetting("hushgram_hide_reels_threads", FALSE);

    /**
     * Reels whose post Instagram marks as a paid partnership, or as boosted
     * ({@link app.hushgram.extension.instagram.reels.PaidPartnershipReels}). Read as each page of
     * reels arrives, so a change shows from the next page. Off to start.
     */
    public static final BooleanSetting HIDE_PAID_PARTNERSHIP_REELS =
            new BooleanSetting("hushgram_hide_paid_partnership_reels", FALSE);

    /**
     * Previews of live broadcasts Instagram puts between reels in the Reels tab and in Explore's
     * swiping (#566, {@link app.hushgram.extension.instagram.reels.LiveReels}). Read as each page of
     * reels arrives, so a change shows from the next page. Off to start.
     */
    public static final BooleanSetting HIDE_LIVE_REELS =
            new BooleanSetting("hushgram_hide_reel_lives", FALSE);

    /**
     * Reels whose post carries Instagram's own AI label
     * ({@link app.hushgram.extension.instagram.reels.AiLabeledReels}). Read as each page of reels
     * arrives, so a change shows from the next page. Off to start.
     */
    public static final BooleanSetting HIDE_AI_LABELED_REELS =
            new BooleanSetting("hushgram_hide_ai_labeled_reels", FALSE);

    /**
     * With {@link #HIDE_AI_LABELED_REELS}, the posts carrying the same label leave Home and the chain
     * of posts Explore opens too, read as Instagram reads each post of a page
     * ({@link app.hushgram.extension.instagram.reels.AiLabeledReels#feedItem}), and the stories
     * carrying it leave an account's stories ({@link app.hushgram.extension.instagram.reels.AiLabeledReels#story}),
     * and the posts Explore's grid sections ({@link app.hushgram.extension.instagram.explore.ExploreGrid}). Off to start.
     */
    public static final BooleanSetting HIDE_AI_LABELED_POSTS =
            new BooleanSetting("hushgram_hide_ai_labeled_posts", FALSE, parent(HIDE_AI_LABELED_REELS));

    /**
     * Reels whose caption holds one of {@link #REELS_BLOCKED_WORDS}
     * ({@link app.hushgram.extension.instagram.reels.CaptionWordReels}). Read as each page of reels
     * arrives, so a change shows from the next page. Off to start (#192).
     */
    public static final BooleanSetting HIDE_CAPTION_WORD_REELS =
            new BooleanSetting("hushgram_hide_caption_word_reels", FALSE);

    /**
     * The words and phrases {@link #HIDE_CAPTION_WORD_REELS} looks for in a reel's caption, split at
     * commas and new lines. A value control, not a switch. Empty to start.
     */
    public static final StringSetting REELS_BLOCKED_WORDS =
            new StringSetting("hushgram_reels_blocked_words", "", parent(HIDE_CAPTION_WORD_REELS));

    /**
     * {@link #REELS_BLOCKED_WORDS} read as regular expressions (#883): each entry is matched as a
     * case-insensitive pattern, and one that isn't valid or could keep the matcher busy as plain
     * words. Only shows with {@link #HIDE_CAPTION_WORD_REELS}, and is off to start.
     */
    public static final BooleanSetting CAPTION_WORDS_AS_PATTERNS =
            new BooleanSetting("hushgram_caption_words_regex", FALSE, parent(HIDE_CAPTION_WORD_REELS));

    /**
     * {@link #REELS_BLOCKED_WORDS} on Home too: a post there whose caption holds one goes
     * ({@link app.hushgram.extension.instagram.feed.FeedSuggestions#homeItem}). Waits for
     * {@link #HIDE_CAPTION_WORD_REELS}, and is off to start (#192).
     */
    public static final BooleanSetting HIDE_CAPTION_WORD_HOME =
            new BooleanSetting("hushgram_hide_caption_word_home", FALSE, parent(HIDE_CAPTION_WORD_REELS));

    /**
     * {@link #REELS_BLOCKED_WORDS} in a post's comments too (#807): a comment whose words hold one,
     * or whose author the list names with an @name, gets no row, and its replies go with it
     * ({@link app.hushgram.extension.instagram.reels.CaptionWordReels#dropsComment}). Waits for
     * {@link #HIDE_CAPTION_WORD_REELS}, and is off to start.
     */
    public static final BooleanSetting HIDE_CAPTION_WORD_COMMENTS =
            new BooleanSetting("hushgram_hide_caption_word_comments", FALSE, parent(HIDE_CAPTION_WORD_REELS));

    /**
     * {@link #REELS_BLOCKED_WORDS} in the Search tab's Explore grid and under search results too
     * (#807): a row of the grid holding a post whose caption holds one, or whose author the list
     * names with an @name, leaves the grid
     * ({@link app.hushgram.extension.instagram.reels.CaptionWordSearch}). Waits for
     * {@link #HIDE_CAPTION_WORD_REELS}, and is off to start.
     */
    public static final BooleanSetting HIDE_CAPTION_WORD_SEARCH =
            new BooleanSetting("hushgram_hide_caption_word_search", FALSE, parent(HIDE_CAPTION_WORD_REELS));

    /**
     * Reels whose caption is in a language not listed in {@link #REELS_KEPT_LANGUAGES}
     * ({@link app.hushgram.extension.instagram.reels.CaptionLanguage}). Read as each page of reels
     * arrives. Off to start (#495).
     */
    public static final BooleanSetting HIDE_OTHER_LANGUAGE_REELS =
            new BooleanSetting("hushgram_hide_other_language_reels", FALSE);

    /**
     * The languages {@link #HIDE_OTHER_LANGUAGE_REELS} keeps: codes or names split at commas and
     * new lines. Empty means the phone's own languages. A value control, not a switch.
     */
    public static final StringSetting REELS_KEPT_LANGUAGES =
            new StringSetting("hushgram_reels_kept_languages", "", parent(HIDE_OTHER_LANGUAGE_REELS));

    /** {@link #HIDE_OTHER_LANGUAGE_REELS} on Home's posts too. Off to start (#495). */
    public static final BooleanSetting HIDE_OTHER_LANGUAGE_HOME =
            new BooleanSetting("hushgram_hide_other_language_home", FALSE, parent(HIDE_OTHER_LANGUAGE_REELS));

    /**
     * Reels in the Reels tab outside the numbers under it (views, likes, likes and comments for
     * each 1,000 views, video length, age), unless their author is followed
     * ({@link app.hushgram.extension.instagram.reels.LowViewReels}). Read as each page of
     * reels arrives, so a change shows from the next page. Off to start (#444, #780).
     */
    public static final BooleanSetting HIDE_LOW_VIEW_REELS =
            new BooleanSetting("hushgram_hide_low_view_reels", FALSE);

    /**
     * Reels already watched, left out of the Reels tab when Instagram shows them again
     * ({@link app.hushgram.extension.instagram.reels.SeenReels}). Reels are only remembered while
     * it's on. Read as each reel is reached and each page of reels arrives, so it needs no restart.
     * Off to start (#830).
     */
    public static final BooleanSetting HIDE_SEEN_REELS =
            new BooleanSetting("hushgram_hide_seen_reels", FALSE);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: the view count a reel needs to stay, typed as a number,
     * and 0 to leave views alone. Starts at 1,000. A value control, not a switch.
     */
    public static final IntegerSetting MIN_REEL_VIEWS =
            new IntegerSetting("hushgram_min_reel_views", 1000, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 100_000_000);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: the most views a reel can have and stay, and 0 for no
     * maximum, the start (#780). A value control, not a switch.
     */
    public static final IntegerSetting MAX_REEL_VIEWS =
            new IntegerSetting("hushgram_max_reel_views", 0, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 999_999_999);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: the like count a reel needs to stay, typed as a number, and
     * 0 to leave likes alone. Starts at 10, since Instagram 453 sends most Reels tab reels with their
     * likes but no view count (#444). A value control, not a switch.
     */
    public static final IntegerSetting MIN_REEL_LIKES =
            new IntegerSetting("hushgram_min_reel_likes", 10, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 100_000_000);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: the most likes a reel can have and stay, and 0 for no
     * maximum, the start (#780). A value control, not a switch.
     */
    public static final IntegerSetting MAX_REEL_LIKES =
            new IntegerSetting("hushgram_max_reel_likes", 0, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 999_999_999);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: the comments a reel needs to stay, and 0 to leave
     * comments alone, the start (#780). A value control, not a switch.
     */
    public static final IntegerSetting MIN_REEL_COMMENTS =
            new IntegerSetting("hushgram_min_reel_comments", 0, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 100_000_000);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: the most comments a reel can have and stay, and 0 for no
     * maximum, the start (#780). A value control, not a switch.
     */
    public static final IntegerSetting MAX_REEL_COMMENTS =
            new IntegerSetting("hushgram_max_reel_comments", 0, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 999_999_999);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: how many times a reel needs to have been shared to stay,
     * and 0 to leave shares alone, the start (#780). A value control, not a switch.
     */
    public static final IntegerSetting MIN_REEL_SHARES =
            new IntegerSetting("hushgram_min_reel_shares", 0, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 100_000_000);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: the most times a reel can have been shared and stay, and 0
     * for no maximum, the start (#780). A value control, not a switch.
     */
    public static final IntegerSetting MAX_REEL_SHARES =
            new IntegerSetting("hushgram_max_reel_shares", 0, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 999_999_999);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: how many times a reel needs to have been saved to stay,
     * and 0 to leave saves alone, the start (#780). A value control, not a switch.
     */
    public static final IntegerSetting MIN_REEL_SAVES =
            new IntegerSetting("hushgram_min_reel_saves", 0, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 100_000_000);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: the most times a reel can have been saved and stay, and 0
     * for no maximum, the start (#780). A value control, not a switch.
     */
    public static final IntegerSetting MAX_REEL_SAVES =
            new IntegerSetting("hushgram_max_reel_saves", 0, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 999_999_999);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: the likes a reel needs for each 1,000 of its views, and 0
     * to leave this alone, the start. Only reels that carry a view count are judged by it (#780).
     */
    public static final IntegerSetting MIN_REEL_LIKES_PER_1000 =
            new IntegerSetting("hushgram_min_reel_likes_per_1000", 0, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 1000);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: the comments a reel needs for each 1,000 of its views, and
     * 0 to leave this alone, the start. Only reels that carry a view count are judged by it (#780).
     */
    public static final IntegerSetting MIN_REEL_COMMENTS_PER_1000 =
            new IntegerSetting("hushgram_min_reel_comments_per_1000", 0, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 1000);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: the shortest video, in seconds, a reel can be and stay,
     * and 0 for no shortest, the start (#780).
     */
    public static final IntegerSetting MIN_REEL_SECONDS =
            new IntegerSetting("hushgram_min_reel_seconds", 0, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 86_400);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: the longest video, in seconds, a reel can be and stay,
     * and 0 for no longest, the start (#780).
     */
    public static final IntegerSetting MAX_REEL_SECONDS =
            new IntegerSetting("hushgram_max_reel_seconds", 0, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 86_400);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: the most days since a reel went up for it to stay, and 0
     * for any age, the start (#780).
     */
    public static final IntegerSetting MAX_REEL_AGE_DAYS =
            new IntegerSetting("hushgram_max_reel_age_days", 0, false, parent(HIDE_LOW_VIEW_REELS))
                    .withRange(0, 3650);

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: each Reels tab page's reels in the order they went up,
     * newest first. Off to start (#780).
     */
    public static final BooleanSetting REELS_NEWEST_FIRST =
            new BooleanSetting("hushgram_reels_newest_first", FALSE, parent(HIDE_LOW_VIEW_REELS));

    /**
     * Under {@link #HIDE_LOW_VIEW_REELS}: the same numbers for the suggested posts on Home. Off to
     * start (#780).
     */
    public static final BooleanSetting HIDE_LOW_VIEW_HOME =
            new BooleanSetting("hushgram_hide_low_view_home", FALSE, parent(HIDE_LOW_VIEW_REELS));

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

    /**
     * Reels is off the tab bar, and a start or a switch meant for it lands on Home. Instagram builds
     * its tab list as it starts, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_REELS_TAB =
            new BooleanSetting("hushgram_hide_reels_tab", FALSE, true);

    /**
     * Reels is put on the tab bar when Instagram's tab list leaves it out (#120). Hide the Reels tab
     * wins when both are on. The list is built as Instagram starts, so a change takes a restart.
     * Off to start.
     */
    public static final BooleanSetting SHOW_REELS_TAB =
            new BooleanSetting("hushgram_show_reels_tab", FALSE, true);

    /**
     * A tap on the Reels tab opens Favorites on Home in place of Reels (#643), through Home's own feed
     * switch ({@link app.hushgram.extension.instagram.feed.FavoritesFeed}). The tab keeps Reels' icon,
     * and {@link #HIDE_REELS_TAB} takes the tab away. Read at each switch. Off to start.
     */
    public static final BooleanSetting FAVORITES_ON_REELS_TAB =
            new BooleanSetting("hushgram_favorites_on_reels_tab", FALSE);

    /**
     * Messages is put on the tab bar, before Profile, when Instagram's tab list leaves it out (#160).
     * Tab order can move it like any tab. The list is built as Instagram starts, so a change takes a
     * restart. Off to start.
     */
    public static final BooleanSetting SHOW_MESSAGES_TAB =
            new BooleanSetting("hushgram_show_messages_tab", FALSE, true);

    /**
     * Messages' button is off the tab bar, and Messages stays one of Instagram's tabs, so the Messages
     * button on Home's header, notifications and shared chats still open it (#298). Only the button
     * folds, as each screen comes back, so no restart. Off to start.
     */
    public static final BooleanSetting HIDE_MESSAGES_TAB =
            new BooleanSetting("hushgram_hide_messages_tab", FALSE);

    /**
     * The unread count stays off the Messages button of the tab bar (#734). Instagram's tab badge
     * controller is handed 0 in place of the count and takes the badge away as it does with nothing
     * unread. Chats still show as unread in the inbox, and notifications still come. Instagram reads
     * the count again as it starts and as messages come in, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_MESSAGES_BADGE =
            new BooleanSetting("hushgram_hide_messages_badge", FALSE, true);

    /**
     * Activity (Instagram's notifications screen, the one the heart on Home's header opens) is put on
     * the tab bar, before Profile, when Instagram's tab list leaves it out (#156). Tab order can move
     * it like any tab. The list is built as Instagram starts, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting SHOW_ACTIVITY_TAB =
            new BooleanSetting("hushgram_show_activity_tab", FALSE, true);

    /**
     * Home is off the tab bar, and the Start tab takes its place wherever Instagram would open Home:
     * the first tab, Back, links, notifications and a restored back stack (#90). Needs a Start tab
     * other than Home that is still on the bar, and keeps Home without one. Built into the same tab
     * list as {@link #HIDE_REELS_TAB}, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_HOME_TAB =
            new BooleanSetting("hushgram_hide_home_tab", FALSE, true);

    /**
     * Search is off the tab bar, and a switch meant for it lands on Home. Built into the same tab
     * list as {@link #HIDE_REELS_TAB}, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_SEARCH_TAB =
            new BooleanSetting("hushgram_hide_search_tab", FALSE, true);

    /**
     * Create is off the tab bar, and the bar closes up around it. A change takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_CREATE_TAB =
            new BooleanSetting("hushgram_hide_create_tab", FALSE, true);

    /**
     * Profile is off the tab bar, and a switch meant for it lands on Home. Your profile still opens from
     * your picture elsewhere in the app. A change takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_PROFILE_TAB =
            new BooleanSetting("hushgram_hide_profile_tab", FALSE, true);

    /**
     * The Create (plus) button is off Home's header. The header is built without it, so no gap is left.
     * Instagram's own Create tab and the swipe to create are not touched. A change takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_HOME_CREATE_BUTTON =
            new BooleanSetting("hushgram_hide_home_create_button", FALSE, true);

    /**
     * The notifications heart is off Home's header. The header is built without it, so no gap is left.
     * Notifications still arrive and can be opened from their alerts. A change takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_HOME_NOTIFICATIONS_BUTTON =
            new BooleanSetting("hushgram_hide_home_notifications_button", FALSE, true);

    /**
     * A ghost button on Home's header, beside the Messages button, that turns Ghost mode on or off. The
     * header builds it as it draws, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting GHOST_BUTTON_ON_HOME =
            new BooleanSetting("hushgram_ghost_button_on_home", FALSE, true);

    /**
     * Count on the heart (#541): the heart on Home's header shows a number in place of its red dot
     * ({@link app.hushgram.extension.instagram.reels.HeartCount}). Given as the header draws, and
     * a heart already showing one keeps it, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting HEART_COUNT =
            new BooleanSetting("hushgram_heart_count", FALSE, true);

    /**
     * The ghost switches Ghost mode turns, as their keys with a comma between (#251): its settings row,
     * the button on Home's header and the long presses all flip only these, and the others keep what you
     * set. Empty, or naming none of the switches in the build, means all of them, which is how it starts.
     * Read at each flip, so a change needs no restart.
     */
    public static final StringSetting GHOST_MODE_PICKS =
            new StringSetting("hushgram_ghost_mode_picks", "");

    /**
     * While Ghost mode is on, a like or a story reply does nothing and a toast says why (#876): a post's
     * Like button and double tap, a story's heart and super like, a typed story reply and a quick
     * reaction. It reads Ghost mode at each tap, so a change needs no restart. Off to start.
     */
    public static final BooleanSetting BLOCK_GHOST_ACTIONS =
            new BooleanSetting("hushgram_block_ghost_actions", FALSE);

    /**
     * A Search button on Home's header that opens Instagram's own Search tab, or with Hide the Search tab
     * on where the tabs swipe, Instagram's search screen ({@link app.hushgram.extension.instagram.reels.SearchHeaderButton}).
     * The header builds it as it draws, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting SEARCH_BUTTON_ON_HOME =
            new BooleanSetting("hushgram_search_button_on_home", FALSE, true);

    /**
     * A Messages button on Home's header when the header has no Messages button of its own, because
     * Instagram put Messages on the tab bar (#156). It opens the Messages tab the way Instagram's own
     * header button does ({@link app.hushgram.extension.instagram.reels.MessagesHeaderButton}). The
     * header builds it as it draws, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting MESSAGES_BUTTON_ON_HOME =
            new BooleanSetting("hushgram_messages_button_on_home", FALSE, true);

    /**
     * A gear on Home's header that opens HushGram settings (#404,
     * {@link app.hushgram.extension.instagram.reels.SettingsHeaderButton}). The header builds it as it
     * draws, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting SETTINGS_BUTTON_ON_HOME =
            new BooleanSetting("hushgram_settings_button_on_home", FALSE, true);

    /**
     * A menu button at the end of Home's header with the viewing history, Ghost mode and HushGram settings
     * (#437, {@link app.hushgram.extension.instagram.settings.HomeMenuButton}). The header builds it as it
     * draws, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting MENU_BUTTON_ON_HOME =
            new BooleanSetting("hushgram_menu_button_on_home", FALSE, true);

    /**
     * Log out last in the list of the menu button on Home's header (#850,
     * {@link app.hushgram.extension.instagram.settings.HomeLogout}), which starts Instagram's own Log out.
     * Read each time the list opens. Off to start.
     */
    public static final BooleanSetting LOGOUT_IN_HOME_MENU =
            new BooleanSetting("hushgram_logout_in_home_menu", FALSE);

    /**
     * A clock on Home's header that opens the viewing history in one tap (#228,
     * {@link app.hushgram.extension.instagram.settings.HistoryHeaderButton}). The header builds it as it
     * draws, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting HISTORY_BUTTON_ON_HOME =
            new BooleanSetting("hushgram_history_button_on_home", FALSE, true);

    /**
     * Instagram's own Messages button is off Home's header, for accounts that still have it there and
     * put Messages on the tab bar with Show the Messages tab (#210). Each header draw hides it, and
     * no Messages button of HushGram's goes in ({@link app.hushgram.extension.instagram.reels.MessagesHeaderButton}).
     * A change takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_HOME_MESSAGES_BUTTON =
            new BooleanSetting("hushgram_hide_home_messages_button", FALSE, true);

    /**
     * Instagram's logo sits in the middle of Home's header, with the buttons on each side, as
     * Instagram's newer header has it ({@link app.hushgram.extension.instagram.reels.HomeLogo}). The
     * header centers it as it draws, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting CENTER_HOME_LOGO =
            new BooleanSetting("hushgram_center_home_logo", FALSE, true);

    /**
     * Under {@link #CENTER_HOME_LOGO}: which side of the centered logo Home's header buttons sit on, both sides as
     * Instagram has them, or all together on the left or the right ({@link app.hushgram.extension.instagram.reels.HomeLogo},
     * #912). Set as the header lays out; a restart makes sure it's there from the first draw.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.reels.HomeButtonsSide> HOME_HEADER_BUTTONS_SIDE =
            new EnumSetting<>("hushgram_home_header_buttons_side",
                    app.hushgram.extension.instagram.reels.HomeButtonsSide.BOTH_SIDES, true, parent(CENTER_HOME_LOGO));

    /**
     * The username at the top of a profile sits in the middle of the bar, with the buttons where they
     * are ({@link app.hushgram.extension.instagram.profile.ProfileTitle}, #140). It's moved after each
     * layout, so a change shows without a restart. Off to start.
     */
    public static final BooleanSetting CENTER_PROFILE_NAME =
            new BooleanSetting("hushgram_center_profile_name", FALSE);

    /**
     * The title of every other screen with Instagram's shared top bar, like notifications, sits in the
     * middle of the bar as far as the buttons beside it allow
     * ({@link app.hushgram.extension.instagram.profile.ProfileTitle}, #161). Home and profiles keep
     * their own switches. It's moved after each layout, so a change shows without a restart. Off to
     * start.
     */
    public static final BooleanSetting CENTER_SCREEN_TITLES =
            new BooleanSetting("hushgram_center_screen_titles", FALSE);

    /**
     * Instagram's logo on Home, the name on profiles and the titles of other screens sit at the start
     * of their bars, for accounts whose newer layout centers them (#310). It wins over the three
     * centering switches above. Home's part is set as the header draws
     * ({@link app.hushgram.extension.instagram.reels.HomeLogo}), so a change takes a restart; the
     * names and titles move after each layout
     * ({@link app.hushgram.extension.instagram.profile.ProfileTitle}). Off to start.
     */
    public static final BooleanSetting TITLES_AT_START =
            new BooleanSetting("hushgram_titles_at_start", FALSE, true);

    /**
     * The order the tab bar shows its tabs in, as the tab enum's names, comma separated, first tab
     * first ({@link app.hushgram.extension.instagram.reels.TabOrder}). Empty keeps Instagram's order.
     * The bar is built as Instagram starts, so a change takes a restart.
     */
    public static final StringSetting TAB_ORDER = new StringSetting("hushgram_tab_order", "", true);

    /**
     * The tab Instagram opens on when it's started from its icon ({@link app.hushgram.extension.instagram.reels.TabStart}).
     * Home leaves Instagram's own start alone. A tab that's hidden or isn't on the bar opens Home.
     * Read once, as Instagram starts, so a change takes a restart.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.reels.StartTab> START_TAB =
            new EnumSetting<>("hushgram_start_tab", app.hushgram.extension.instagram.reels.StartTab.HOME, true);

    /**
     * The tabs the bar was last built with, as the tab enum's names, comma separated. Not a choice:
     * {@link app.hushgram.extension.instagram.reels.TabStart} keeps it so a start's first ask, which
     * comes before that start's list, knows whether Messages is on the bar (#534). Left out of backups.
     */
    public static final StringSetting TAB_BAR_SEEN = new StringSetting("hushgram_tab_bar_seen", "", false, false);

    /**
     * Which tab bar Instagram draws ({@link app.hushgram.extension.instagram.reels.TabBarLayout}, #356):
     * the one Instagram picks for the account, the newer swipe bar or the classic one. The tab host
     * lays itself out once, as Instagram starts, so a change takes a restart. Starts on Instagram's.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.reels.TabBarLayoutChoice> TAB_BAR_LAYOUT =
            new EnumSetting<>("hushgram_tab_bar_layout", app.hushgram.extension.instagram.reels.TabBarLayoutChoice.INSTAGRAM, true);

    /**
     * Instagram's own tab bar stays docked along the bottom in place of the floating one
     * ({@link app.hushgram.extension.instagram.reels.TabBarLayout#floatingTabBar}, #1134). Instagram picks the style
     * once, as it starts, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting DOCKED_TAB_BAR = new BooleanSetting("hushgram_docked_tab_bar", FALSE, true);

    /**
     * How big the tab bar's icons are drawn ({@link app.hushgram.extension.instagram.misc.TabIcons}, #541),
     * as a share of Instagram's size. It takes effect on the next frame. Starts on Instagram's size.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.TabIconSize> TAB_ICON_SIZE =
            new EnumSetting<>("hushgram_tab_icon_size", app.hushgram.extension.instagram.misc.TabIconSize.INSTAGRAM);

    /**
     * Draws the Reels tab's icon a bit bigger than Instagram does ({@link app.hushgram.extension.instagram.misc.TabIcons},
     * #793), since its narrow glyph looks smaller than the icons beside it. Tab icon size scales it on top.
     * It takes effect on the next frame. Starts off.
     */
    public static final BooleanSetting FULL_SIZE_REELS_ICON =
            new BooleanSetting("hushgram_full_size_reels_icon", FALSE);

    /**
     * Writes each tab's name under its icon, the name Instagram gives the tab in its own language
     * ({@link app.hushgram.extension.instagram.misc.TabNames}, #1038). It takes effect on the next frame. Starts off.
     */
    public static final BooleanSetting TAB_NAMES = new BooleanSetting("hushgram_tab_names", FALSE);

    /**
     * The speed locked with Instagram's own 2x lock on a reel stays for the next reels, until the
     * lock is slid off, a hold at the edge is let go of, or Instagram restarts.
     */
    public static final BooleanSetting KEEP_REEL_SPEED =
            new BooleanSetting("hushgram_keep_reel_speed", TRUE);

    /**
     * While a reel's edge is held at 2x, sliding away from Instagram's lock steps the speed up to 3x
     * and sliding back steps it down to 1.25x; a slide toward the lock still locks 2x, and letting go
     * plays at normal speed (#990, {@link app.hushgram.extension.instagram.reels.ReelHoldSlide}).
     * Read on each move. Off to start.
     */
    public static final BooleanSetting SLIDE_HOLD_SPEED =
            new BooleanSetting("hushgram_slide_hold_speed", FALSE);

    /**
     * With a reel's comments open, a tap on the reel above them pauses or plays it and a hold plays it
     * at 2x while held, and the comments stay open (#665, {@link app.hushgram.extension.instagram.reels.ReelAboveComments}).
     * Read each time. Off to start.
     */
    public static final BooleanSetting REEL_ABOVE_COMMENTS =
            new BooleanSetting("hushgram_reel_above_comments", FALSE);

    /**
     * With a reel's comments open, Instagram's sound button sits on the reel's bottom right corner, as
     * on a feed video, instead of at the screen's edge on top of the comments (#928,
     * {@link app.hushgram.extension.instagram.reels.ReelAboveComments}). Read on each layout of the
     * reel above the comments. Off to start.
     */
    public static final BooleanSetting SOUND_BUTTON_ON_REEL =
            new BooleanSetting("hushgram_sound_button_on_reel", FALSE);

    /**
     * With a landscape reel's comments open, the comments sheet moves up to the bottom of the video
     * instead of leaving a gap under it (#928,
     * {@link app.hushgram.extension.instagram.reels.ReelAboveComments}). Read once the sheet sits
     * still after each layout of the reel above it. Off to start.
     */
    public static final BooleanSetting COMMENTS_UNDER_REEL =
            new BooleanSetting("hushgram_comments_under_reel", FALSE);

    /**
     * A reel's Likes and plays list, Share sheet and More menu open part way up the way its comments
     * do, with the reel shrunk above them and still playing (#939,
     * {@link app.hushgram.extension.instagram.reels.ReelAboveSheets}). Read as each sheet opens. Off
     * to start.
     */
    public static final BooleanSetting REEL_ABOVE_SHEETS =
            new BooleanSetting("hushgram_reel_above_sheets", FALSE);

    /**
     * A Reels viewer opened from a link skips the reels Instagram kept on the phone, so the linked
     * reel is the first one it shows (#606, {@link app.hushgram.extension.instagram.reels.ReelLinks}).
     * Read as each viewer sets up. Starts on.
     */
    public static final BooleanSetting OPEN_REEL_LINKS_FIRST =
            new BooleanSetting("hushgram_open_reel_links_first", TRUE);

    /**
     * A reel or post opened from a link someone shared skips Instagram's lookup of who sent it, so no
     * card with their name and a Follow button shows over it (#935,
     * {@link app.hushgram.extension.instagram.reels.ReelLinks#hidesLinkSharer()}). Read as each lookup
     * would be sent. Off to start.
     */
    public static final BooleanSetting HIDE_LINK_SHARER =
            new BooleanSetting("hushgram_hide_link_sharer", FALSE);

    /**
     * The Reels viewer stops keeping the screen on while no video plays, so a paused or stuck reel
     * lets the phone's own screen timeout run (#777,
     * {@link app.hushgram.extension.instagram.reels.ReelScreenSleep}). Read every couple of seconds
     * while the viewer is open. Off to start.
     */
    public static final BooleanSetting REEL_SCREEN_SLEEP =
            new BooleanSetting("hushgram_reel_screen_sleep", FALSE);

    /**
     * Instagram's seek bar stays under every ordinary reel, short ones too, with the time played
     * and the reel's length above it
     * ({@link app.hushgram.extension.instagram.reels.ReelSeekBar}). The bar is decided as each reel
     * is shown, so a change shows from the next reels; the time follows the switch at once. Off to
     * start.
     */
    public static final BooleanSetting REEL_SEEK_BAR =
            new BooleanSetting("hushgram_reel_seek_bar", FALSE);

    /** A visible thumb on the native ordinary-Reel scrubber, independent of keeping its bar shown. */
    public static final BooleanSetting REEL_SEEK_THUMB =
            new BooleanSetting("hushgram_reel_seek_thumb", FALSE);

    /**
     * A thicker seek bar on every ordinary reel, with a round white thumb, the time label and a soft
     * dark fade behind it, drawn on Instagram's own bar
     * ({@link app.hushgram.extension.instagram.reels.ReelSeekBar}). Also keeps the bar on short reels.
     * Off to start.
     */
    public static final BooleanSetting BIG_REEL_SEEK_BAR =
            new BooleanSetting("hushgram_big_reel_seek_bar", FALSE);

    /**
     * The seek bar of a video opened in a chat on every ordinary reel (#10): Instagram's thin gray
     * line that turns white as it plays and its big round white thumb, with the time label and no
     * fade, drawn on Instagram's own bar ({@link app.hushgram.extension.instagram.reels.ReelSeekBar}).
     * Takes over from {@link #BIG_REEL_SEEK_BAR} when both are on. Also keeps the bar on short reels.
     * Off to start.
     */
    public static final BooleanSetting DM_REEL_SEEK_BAR =
            new BooleanSetting("hushgram_dm_reel_seek_bar", FALSE);

    /**
     * A reel's seek bar gets rounded ends and the same gap on each side, starting where the reel's name
     * and caption start, and the time label moves to its right end with it (#914,
     * {@link app.hushgram.extension.instagram.reels.ReelSeekLineUp}). Read as the bar updates, so no
     * restart. Off to start.
     */
    public static final BooleanSetting REEL_SEEK_LINE_UP =
            new BooleanSetting("hushgram_reel_seek_line_up", FALSE);

    /**
     * A reel that's a photo with a song gets the seek bar and the time label of a video reel (#10),
     * sized from the song's player ({@link app.hushgram.extension.instagram.reels.ReelSeekBar}). On its
     * own switch since it asks nothing of video reels. Decided as each reel shows, so no restart. Off to start.
     */
    public static final BooleanSetting PHOTO_REEL_SEEK_BAR =
            new BooleanSetting("hushgram_photo_reel_seek_bar", FALSE);

    /**
     * A reel's seek bar at the window's foot is kept out of the navigation bar alone, so it sits right on
     * the gesture line, rather than out of the taller area the system keeps for its gestures (#903,
     * {@link app.hushgram.extension.instagram.reels.ReelSeekRoom#strip(int, int, int)}). The lowest pixels
     * of the bar are then in that area, where a drag can go home. Read each time the bar is measured, so
     * no restart. Off to start.
     */
    public static final BooleanSetting REEL_SEEK_ON_GESTURE_LINE =
            new BooleanSetting("hushgram_reel_seek_on_gesture_line", FALSE);

    /**
     * Under {@link #REEL_SEEK_ON_GESTURE_LINE}: how many dp the seek bar keeps between itself and the gesture
     * line, from a slider (#956). 0, the start, is right on the line as before. Read each time the bar is
     * measured, so no restart.
     */
    public static final IntegerSetting REEL_SEEK_GESTURE_GAP =
            new IntegerSetting("hushgram_reel_seek_gesture_gap", 0, false, parent(REEL_SEEK_ON_GESTURE_LINE))
                    .withRange(0, 24);

    /**
     * Instagram's seek bar stays hidden on every ordinary reel until you drag sideways across it (#680): no reel
     * counts as long enough for the bar that always shows, each gets the kind that drag brings up
     * ({@link app.hushgram.extension.instagram.reels.ReelSeekBar#hidden}), and the drag is on for every reel
     * ({@link app.hushgram.extension.instagram.reels.ReelSeekBar#passThrough}). A switch above that keeps the bar
     * wins. Instagram reads whether the drag is on once a session, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_REEL_SEEK_BAR =
            new BooleanSetting("hushgram_hide_reel_seek_bar", FALSE, true);

    /**
     * The shape of the seek bars on feed videos, stories and reels (#586, #592), one choice for all
     * of them, and of Instagram's own story progress segments and the seek bar of a video opened
     * from a chat (#630), and of the bar Instagram itself puts under a long reel (#689). Those need
     * no seek bar switch on. {@link SeekShape#STANDARD} to start, which leaves each bar as it's always been.
     */
    public static final EnumSetting<SeekShape> SEEK_BAR_SHAPE =
            new EnumSetting<>("hushgram_seek_bar_shape", SeekShape.STANDARD);

    /**
     * The shape of the seek bar on feed videos alone (#567): {@link FeedSeekShape#SAME} follows
     * {@link #SEEK_BAR_SHAPE}, and any other choice gives feed videos their own, so the feed can draw
     * the thin line while reels keep the standard bar. Read as the bar updates.
     */
    public static final EnumSetting<FeedSeekShape> FEED_SEEK_SHAPE =
            new EnumSetting<>("hushgram_feed_seek_bar_shape", FeedSeekShape.SAME, parentsAny(FEED_SEEK_BAR, FEED_SEEK_BUTTON));

    /**
     * A card above the finger while a seek bar on a feed video, story or reel is dragged (#567, #592):
     * the time, and a picture of that moment from the strip Instagram sends with a video, fetched only
     * when a drag gets to it. Off to start.
     */
    public static final BooleanSetting SEEK_PREVIEW =
            new BooleanSetting("hushgram_seek_preview", FALSE,
                    parentsAny(FEED_SEEK_BAR, FEED_SEEK_BUTTON, STORY_SEEK_BAR, REEL_SEEK_BAR, BIG_REEL_SEEK_BAR, DM_REEL_SEEK_BAR));

    /**
     * A reel shows the date and time it was posted on a line under its author's name
     * ({@link app.hushgram.extension.instagram.reels.ReelPostTime}), the way a post's exact time
     * writes it (#172). Read as each reel's title is drawn, so a change shows from the next reel.
     * Off to start.
     */
    public static final BooleanSetting SHOW_REEL_POST_TIME =
            new BooleanSetting("hushgram_show_reel_post_time", FALSE);

    /**
     * {@link #SHOW_REEL_POST_TIME} writes the seconds too, like Oct 2, 3:45:30 PM. Off to start, so
     * a reel's time has the precision a post's has until someone asks for more.
     */
    public static final BooleanSetting REEL_POST_TIME_SECONDS =
            new BooleanSetting("hushgram_reel_post_time_seconds", FALSE, parent(SHOW_REEL_POST_TIME));

    /**
     * {@link #SHOW_REEL_POST_TIME} adds how long ago the reel went up, in days, hours and minutes,
     * like Oct 2, 3:45 PM · 1d 2h 5m ago (#195). Worked out as the reel comes up. Off to start.
     */
    public static final BooleanSetting REEL_POST_TIME_AGO =
            new BooleanSetting("hushgram_reel_post_time_ago", FALSE, parent(SHOW_REEL_POST_TIME));

    /**
     * A reel that doesn't fill the screen shows a blurred copy of itself in the bars above and below
     * it, or beside it, instead of black ({@link app.hushgram.extension.instagram.reels.ReelBlurBars}),
     * and the strip under the tab bar below any reel shows the reel blurred too (#197).
     * Looked at when the Reels viewer opens and then as pages settle, so a change shows the next time
     * Reels is opened; turning it off puts the black back within a second. Off to start.
     */
    public static final BooleanSetting BLUR_REEL_BARS =
            new BooleanSetting("hushgram_blur_reel_bars", FALSE);

    /**
     * Instagram's auto scroll in Reels stays the way you last set it after a restart and after
     * you leave Reels ({@link app.hushgram.extension.instagram.reels.ReelAutoScroll}). Read each
     * time Instagram asks whether auto scroll is on, so a change shows from the next reel. Off to
     * start. The last choice is still noted while it's off, so turning it on keeps the one you made.
     */
    public static final BooleanSetting KEEP_REEL_AUTO_SCROLL =
            new BooleanSetting("hushgram_keep_reel_auto_scroll", FALSE);

    /**
     * A reel that ends moves on to the next one instead of playing again, through Instagram's own
     * Reels auto scroller ({@link app.hushgram.extension.instagram.reels.ReelAutoScroll}), on an
     * account Instagram doesn't offer auto scroll to as well (#175). The Reels viewer builds its
     * scroller as it opens, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting REEL_AUTO_ADVANCE =
            new BooleanSetting("hushgram_reel_auto_advance", FALSE, true);

    /**
     * A Turn on auto scroll or Turn off auto scroll row in the menu a reel's three dots open, whose
     * tap changes auto scroll in Reels from the next reel on (#768), on an account Instagram doesn't
     * offer auto scroll to as well ({@link app.hushgram.extension.instagram.reels.ReelAutoScroll}).
     * The Reels viewer builds its scroller as it opens, so a change takes a restart. Off to start, so
     * the menu stays Instagram's own.
     */
    public static final BooleanSetting AUTO_SCROLL_IN_REEL_MENU =
            new BooleanSetting("hushgram_auto_scroll_in_reel_menu", FALSE, true);

    /**
     * A finger can't move the Reels viewer on to the next reel, and a pull down doesn't load new
     * ones ({@link app.hushgram.extension.instagram.reels.ReelScrolling}). A viewer turns its pager
     * off as it opens, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting STOP_REELS_SCROLLING =
            new BooleanSetting("hushgram_stop_reels_scrolling", FALSE, true);

    /**
     * Under {@link #STOP_REELS_SCROLLING}: reels opened from a profile still scroll (#508). Read as
     * each viewer opens, so a change reaches the next one with no restart. Off to start.
     */
    public static final BooleanSetting REEL_SCROLL_FROM_PROFILE =
            new BooleanSetting("hushgram_reel_scroll_from_profile", FALSE, parent(STOP_REELS_SCROLLING));

    /** Under {@link #STOP_REELS_SCROLLING}: reels opened from Search and Explore still scroll (#508). Off to start. */
    public static final BooleanSetting REEL_SCROLL_FROM_SEARCH =
            new BooleanSetting("hushgram_reel_scroll_from_search", FALSE, parent(STOP_REELS_SCROLLING));

    /** Under {@link #STOP_REELS_SCROLLING}: reels opened from a song or audio page still scroll (#508). Off to start. */
    public static final BooleanSetting REEL_SCROLL_FROM_AUDIO =
            new BooleanSetting("hushgram_reel_scroll_from_audio", FALSE, parent(STOP_REELS_SCROLLING));

    /**
     * A reel opened from a post on Home, a chat or a suggested reels unit on Home plays alone: no
     * swipe, pull or auto scroll moves that viewer on, while the Reels tab scrolls as before (#656,
     * {@link app.hushgram.extension.instagram.reels.ReelScrolling}). A chat's viewer keeps its swipe
     * while {@link #SWIPE_CHAT_REELS} is on. Read as each viewer opens and at each auto scroll check,
     * so no restart. Off to start.
     */
    public static final BooleanSetting PLAY_ONE_REEL =
            new BooleanSetting("hushgram_play_one_reel", FALSE);

    /**
     * A reel opened in the Reels viewer from the feed of your saved posts (All posts or a
     * collection's Saved posts), by Watch more reels or a tap, opens as the Saved reels tab's viewer
     * on that reel, so swipes go through the reels saved there and stop at the last one (#983,
     * {@link app.hushgram.extension.instagram.reels.SavedReels}). Read as each viewer is built, so it
     * needs no restart. Off to start.
     */
    public static final BooleanSetting SWIPE_SAVED_REELS =
            new BooleanSetting("hushgram_swipe_saved_reels", FALSE);

    /**
     * A reel opened from Your activity > Likes opens in the viewer Instagram pages a fixed list of
     * reels with, on that reel, with the reels the Likes grid has loaded after it in the grid's order,
     * so swipes go through them and stop at the last one (#1143,
     * {@link app.hushgram.extension.instagram.reels.LikedReels}). Photos and carousels open as before.
     * Read as each reel is opened, so it needs no restart. Off to start.
     */
    public static final BooleanSetting SWIPE_LIKED_REELS =
            new BooleanSetting("hushgram_swipe_liked_reels", FALSE);

    /**
     * A left swipe on a reel opens its creator's profile ({@link app.hushgram.extension.instagram.reels.SwipeToProfile}),
     * as older Instagram builds did. The swipe setup reads it once to build the profile panel, so a
     * change takes a restart. Off to start.
     */
    public static final BooleanSetting REEL_SWIPE_TO_PROFILE =
            new BooleanSetting("hushgram_reel_swipe_to_profile", FALSE, true);

    /**
     * A profile opened from a reel stays on the tab, with the tab bar under it (#385,
     * {@link app.hushgram.extension.instagram.reels.ReelProfileTabBar}). Read at each tap, so it needs
     * no restart. Off to start.
     */
    public static final BooleanSetting REEL_PROFILE_TAB_BAR =
            new BooleanSetting("hushgram_reel_profile_tab_bar", FALSE);

    /**
     * A reel link opened from another app plays on the tab you were on, with the tab bar under it
     * (#385, {@link app.hushgram.extension.instagram.reels.ReelLinkTabBar}). Read at each link, so
     * it needs no restart. Off to start.
     */
    public static final BooleanSetting REEL_LINK_TAB_BAR =
            new BooleanSetting("hushgram_reel_link_tab_bar", FALSE);

    /**
     * A reel opened from Search or Explore keeps the tab bar under it on accounts whose tab host hides
     * the bar for anything pushed on a tab (#385, {@link app.hushgram.extension.instagram.reels.ReelLinkTabBar}).
     * Read each time the host decides on the bar, so it needs no restart. Off to start.
     */
    public static final BooleanSetting REEL_SEARCH_TAB_BAR =
            new BooleanSetting("hushgram_reel_search_tab_bar", FALSE);

    /**
     * After {@link #REEL_CAP_COUNT} reels in a session, swiping in Reels stops until Instagram has been
     * in the background for {@link #REEL_CAP_BREAK} minutes
     * ({@link app.hushgram.extension.instagram.reels.ReelScrolling}). Read at each new reel. Off to start.
     */
    public static final BooleanSetting REEL_CAP =
            new BooleanSetting("hushgram_reel_cap", FALSE);

    /**
     * Under {@link #REEL_CAP}: how many reels a session plays before swiping stops, from a slider (#405).
     * Starts on the 20 it has always been. Read as each reel is counted, so no restart.
     */
    public static final IntegerSetting REEL_CAP_COUNT =
            new IntegerSetting("hushgram_reel_cap_count", app.hushgram.extension.instagram.reels.ReelScrolling.CAP,
                    false, parent(REEL_CAP)).withRange(5, 100);

    /**
     * Under {@link #REEL_CAP}: how many minutes Instagram stays in the background before swiping comes
     * back, from a slider (#405). Starts on the 15 it has always been. Read as Instagram comes back.
     */
    public static final IntegerSetting REEL_CAP_BREAK =
            new IntegerSetting("hushgram_reel_cap_break",
                    app.hushgram.extension.instagram.reels.ReelScrolling.BREAK_MINUTES, false, parent(REEL_CAP))
                    .withRange(5, 120);

    /**
     * After this long on Home's feed, Reels and Explore, a break screen covers them for
     * {@link #SCROLL_BREAK_LENGTH} ({@link app.hushgram.extension.instagram.reels.ScrollBreak}, #297).
     * Read each second, so a change shows at once. Off to start.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.reels.ScrollBreakTime> SCROLL_BREAK =
            new EnumSetting<>("hushgram_scroll_break", app.hushgram.extension.instagram.reels.ScrollBreakTime.OFF);

    /**
     * Under {@link #SCROLL_BREAK}: how many minutes the break screen stays, and how long in the background
     * counts as a break, from a slider (#297). Starts on the 5 minutes it's always been, and is only offered
     * while a time is picked.
     */
    public static final IntegerSetting SCROLL_BREAK_LENGTH =
            new IntegerSetting("hushgram_scroll_break_length",
                    app.hushgram.extension.instagram.reels.ScrollBreak.BREAK_MINUTES, false, new Setting.Availability() {
                        @Override public boolean isAvailable() {
                            return SCROLL_BREAK.savedValue() != app.hushgram.extension.instagram.reels.ScrollBreakTime.OFF;
                        }

                        @Override public List<Setting<?>> getParentSettings() {
                            return Collections.singletonList(SCROLL_BREAK);
                        }
                    }).withRange(5, 120);

    /**
     * Under {@link #SCROLL_BREAK_LENGTH}: the most minutes a day on Home's feed, Reels and Explore, after
     * which a screen covers them until the next day ({@link app.hushgram.extension.instagram.reels.ScrollBreak}).
     * The day is read from the clock since the phone started, so setting the phone's clock doesn't hand
     * the time back. 0, no limit, to start, and only offered while a break time is picked.
     */
    public static final IntegerSetting SCROLL_BREAK_DAILY =
            new IntegerSetting("hushgram_scroll_break_daily", 0, false, new Setting.Availability() {
                        @Override public boolean isAvailable() {
                            return SCROLL_BREAK.savedValue() != app.hushgram.extension.instagram.reels.ScrollBreakTime.OFF;
                        }

                        @Override public List<Setting<?>> getParentSettings() {
                            return Collections.singletonList(SCROLL_BREAK);
                        }
                    }).withRange(0, 240);

    /**
     * A profile opened from a reel scrolls its Reels tab to that reel, or its posts grid for a photo
     * reel, and labels its tile You just watched for a few seconds ({@link app.hushgram.extension.instagram.reels.ReelOrigin}).
     * Read as the profile opens and each time its Reels tab or posts grid comes up, so a change shows on
     * the next profile opened. Off to start.
     */
    public static final BooleanSetting FIND_REEL_ORIGIN =
            new BooleanSetting("hushgram_find_reel_origin", FALSE);

    /**
     * With Find the reel you came from on, a reel past the first screen of the Reels tab or posts grid
     * is looked for only once its Find the reel button is tapped, instead of right away
     * ({@link app.hushgram.extension.instagram.reels.ReelOrigin}). Read each time the grid comes up. Off
     * to start.
     */
    public static final BooleanSetting FIND_REEL_ORIGIN_ON_TAP =
            new BooleanSetting("hushgram_find_reel_origin_on_tap", FALSE);

    /**
     * Whether auto scroll in Reels was last left on, as
     * {@link app.hushgram.extension.instagram.reels.ReelAutoScroll} last saw it. It isn't a switch:
     * a pause doesn't change it, and a settings backup leaves it out.
     */
    public static final BooleanSetting REEL_AUTO_SCROLL_ON =
            new BooleanSetting("hushgram_reel_auto_scroll_on", FALSE, false, false);

    /**
     * Whether auto scroll in Reels was turned off from the reel menu and stays off, even where
     * Instagram's own switch says on, until auto scroll is turned on again from either menu
     * ({@link app.hushgram.extension.instagram.reels.ReelAutoScroll}). It isn't a switch: a pause
     * doesn't change it, and a settings backup leaves it out.
     */
    public static final BooleanSetting REEL_AUTO_SCROLL_HELD_OFF =
            new BooleanSetting("hushgram_reel_auto_scroll_held_off", FALSE, false, false);

    /**
     * Download in the menu of anyone's story, photo or video, saving it through the save pipeline
     * below. Instagram's own menu offers a save only on your own stories.
     */
    public static final BooleanSetting DOWNLOAD_STORIES =
            new BooleanSetting("hushgram_download_stories", TRUE);

    /**
     * A Download button in the story viewer's header, beside the three dots, that saves the story in
     * front the way the menu's Download row does (#400). Off to start. It works with Download on
     * stories off too.
     */
    public static final BooleanSetting DOWNLOAD_BUTTON_ON_STORIES =
            new BooleanSetting("hushgram_download_button_on_stories", FALSE);

    /**
     * Highlight cover and details (#1035, {@link app.hushgram.extension.instagram.stories.StoryHighlight}):
     * on a highlight, the Download button's press and hold list adds View the cover and greyed lines
     * of what Instagram sent with the highlight. Rides on the Download button. Off to start.
     */
    public static final BooleanSetting STORY_HIGHLIGHT_COVER =
            new BooleanSetting("hushgram_story_highlight_cover", FALSE, parent(DOWNLOAD_BUTTON_ON_STORIES));

    /**
     * A Lens button in the story viewer's header, beside the three dots, that sends what the story
     * shows to Google Lens so its text can be copied (#303). Off to start.
     */
    public static final BooleanSetting TEXT_BUTTON_ON_STORIES =
            new BooleanSetting("hushgram_text_button_on_stories", FALSE);

    /**
     * Copy text in the menu a story's three dots open (#789,
     * {@link app.hushgram.extension.instagram.stories.StoryCopyText}): it copies the words Instagram
     * read in the story's picture, and opens Google Lens on the story when it read none. The row
     * rides on Download any story's menu hooks. Off to start.
     */
    public static final BooleanSetting STORY_COPY_TEXT_IN_MENU =
            new BooleanSetting("hushgram_story_copy_text_in_menu", FALSE);

    /**
     * Links in the menu a story's three dots open
     * ({@link app.hushgram.extension.instagram.stories.StoryLinks}): on a story with a link sticker,
     * it lists each link with its tracking keys taken off, to open with a tap or copy with a press
     * and hold. The row rides on Download any story's menu hooks. Off to start.
     */
    public static final BooleanSetting STORY_LINKS_IN_MENU =
            new BooleanSetting("hushgram_story_links_in_menu", FALSE);

    /**
     * Story buttons at the bottom, the switch that put the Mark as seen and Download buttons in the
     * row with Like and Share (#647) before {@link #STORY_BUTTONS_PLACE} was a choice. Nothing reads
     * it but the carry-over below and a backup file from before the choice
     * ({@link ConfigurationBackup}), so its key stays. Off to start.
     */
    public static final BooleanSetting STORY_BUTTONS_BY_THUMB =
            new BooleanSetting("hushgram_story_buttons_by_thumb", FALSE, parentsAny(MARK_STORIES_SEEN, DOWNLOAD_BUTTON_ON_STORIES));

    /**
     * Where the Mark as seen and Download buttons sit on someone else's story: the header, the
     * bottom row by Like and Share (#647), or the story's three-dot menu (#1012,
     * {@link StoryButtonsPlace}). Read on each story's bind and each story menu. The header to start.
     */
    public static final EnumSetting<StoryButtonsPlace> STORY_BUTTONS_PLACE =
            new EnumSetting<>("hushgram_story_buttons_place", StoryButtonsPlace.HEADER,
                    parentsAny(MARK_STORIES_SEEN, DOWNLOAD_BUTTON_ON_STORIES));

    static {
        carryOverStoryButtonsPlace();
    }

    /**
     * Once, in the main process: Story buttons at the bottom left on carries over to By your thumb,
     * unless a place was picked already, and the old switch goes off so it can't carry over again.
     * A second process can't save, so it leaves this for the main one.
     */
    static void carryOverStoryButtonsPlace() {
        if (!Utils.isMainProcess() || !STORY_BUTTONS_BY_THUMB.savedValue()) return;
        try {
            if (STORY_BUTTONS_PLACE.isSetToDefault() && !STORY_BUTTONS_PLACE.save(StoryButtonsPlace.THUMB)) return;
            STORY_BUTTONS_BY_THUMB.save(false);
        } catch (IllegalStateException failure) {
            Logger.printInfo(() -> "Could not carry Story buttons at the bottom over to Where story buttons sit", failure);
        }
    }

    /**
     * Download in the menu of anyone else's feed post with a video, saving it through the save
     * pipeline below. Instagram's own row is there only on your own posts, where Instagram's
     * server lets it show, and a tap on it saves the same way. Off to start.
     */
    public static final BooleanSetting DOWNLOAD_VIDEOS =
            new BooleanSetting("hushgram_download_videos", FALSE);

    /**
     * The same Download for a photo: someone else's photo post, and a carousel on a photo page,
     * saved at the largest size Instagram lists. Off to start.
     */
    public static final BooleanSetting DOWNLOAD_PHOTOS =
            new BooleanSetting("hushgram_download_photos", FALSE);

    /**
     * While Download feed photos is on, Instagram reports a screen 2560 pixels on its shorter side,
     * so the server lists each post photo's original and Download saves it whole (#500,
     * {@link app.hushgram.extension.instagram.feed.LargerPhotos}). The reported screen changes after
     * a restart, so the restart card comes up. On to start, under Download feed photos.
     */
    public static final BooleanSetting SAVE_PHOTOS_AT_FULL_SIZE =
            new BooleanSetting("hushgram_save_photos_at_full_size", TRUE, true, parent(DOWNLOAD_PHOTOS));

    /**
     * Download on a photo with music saves the photo without asking Download as video or Download as
     * photo first (D#980): the menu's Download, the feed's Download icon, Hold to download and a tap on
     * the Download icon beside a reel. A press and hold on that icon still asks. Off to start, so the
     * question stays, under Download feed photos.
     */
    public static final BooleanSetting MUSIC_PHOTOS_AS_PHOTOS =
            new BooleanSetting("hushgram_music_photos_as_photos", FALSE, parent(DOWNLOAD_PHOTOS));

    /**
     * A feed post with a video, and a carousel showing one, gets Download cover in its menu, saving
     * the still picture Instagram shows before the video plays, as a reel's Download cover does
     * (#94). Under Download feed videos, which it needs. Starts off, so the menu stays as it was.
     */
    public static final BooleanSetting DOWNLOAD_FEED_COVER =
            new BooleanSetting("hushgram_download_feed_cover", FALSE, parent(DOWNLOAD_VIDEOS));

    /**
     * A carousel's menu gets Choose pages after Save all, and the feed's download icon offers it
     * too: a list of the pages with a box each, saving only the ticked ones in order through Save
     * all's batch ({@link app.hushgram.extension.instagram.download.CarouselPages}). It waits for the
     * video or the photo switch, as Save all does. Starts off, so the menu stays as it was.
     */
    public static final BooleanSetting DOWNLOAD_CHOOSE_PAGES =
            new BooleanSetting("hushgram_download_choose_pages", FALSE, parentsAny(DOWNLOAD_VIDEOS, DOWNLOAD_PHOTOS));

    /**
     * A Download icon in the action row of a feed post, just left of Save, so a tap saves the post
     * without opening its menu (#97). It uses the same save as the menu's Download, and a carousel asks
     * for this page or all of them ({@link app.hushgram.extension.instagram.download.FeedDownloadButton}).
     * It waits for the video or the photo switch, since a tap saves only what they allow. Starts off,
     * so the row stays Instagram's own.
     */
    public static final BooleanSetting FEED_DOWNLOAD_BUTTON =
            new BooleanSetting("hushgram_feed_download_button", FALSE, parentsAny(DOWNLOAD_VIDEOS, DOWNLOAD_PHOTOS));

    /**
     * A Download icon in the column beside a reel, under Save, so a tap saves the reel without
     * opening its menu (#178). It saves what Download in the reel's menu saves, through the same call
     * ({@link app.hushgram.extension.instagram.download.ReelDownloadButton}), so it waits for Download
     * on reels. Starts off, so the column stays Instagram's own.
     */
    public static final BooleanSetting REEL_DOWNLOAD_BUTTON =
            new BooleanSetting("hushgram_reel_download_button", FALSE, parent(DOWNLOAD_REELS));

    /**
     * Under either Download icon: a tap on a carousel saves every page at once, as Save all does,
     * instead of asking (#190), beside a feed post and in the Reels viewer that Explore and Search
     * open carousels in. A post with one page saves as it always did. Starts off, so the icons keep
     * asking.
     */
    public static final BooleanSetting FEED_DOWNLOAD_ALL_PAGES =
            new BooleanSetting("hushgram_feed_download_all_pages", FALSE, parentsAny(FEED_DOWNLOAD_BUTTON, REEL_DOWNLOAD_BUTTON));

    /**
     * With it on, a tap on that Download icon asks what to save first: the reel, its cover or its
     * sound, whichever the reel has (#524). Off, a tap saves the reel at once. Starts off.
     */
    public static final BooleanSetting REEL_DOWNLOAD_BUTTON_ASKS =
            new BooleanSetting("hushgram_reel_download_button_asks", FALSE, parent(REEL_DOWNLOAD_BUTTON));

    /**
     * A Not interested icon in the column beside a reel (#191), so one tap runs Instagram's own Not
     * interested for that reel without opening its menu. Starts off, so the column stays Instagram's own.
     */
    public static final BooleanSetting REEL_NOT_INTERESTED_BUTTON =
            new BooleanSetting("hushgram_reel_not_interested_button", FALSE);

    /**
     * An Interested icon in the column beside a reel, just above Not interested (#1002), so one tap
     * runs what Interested in the reel's menu runs. Starts off, so the column stays Instagram's own.
     */
    public static final BooleanSetting REEL_INTERESTED_BUTTON = new BooleanSetting("hushgram_reel_interested_button", FALSE);

    /**
     * A Block icon in the column beside a reel (#191). A tap opens Instagram's own block sheet for
     * the reel's owner, confirm included, so nothing is blocked by the tap alone. Starts off, so the
     * column stays Instagram's own.
     */
    public static final BooleanSetting REEL_BLOCK_BUTTON = new BooleanSetting("hushgram_reel_block_button", FALSE);

    /**
     * Hide reels by sound (#191): a sound icon in the column beside a reel, whose tap hides that
     * reel's sound, and the Reels tab leaving out the reels using a hidden sound
     * ({@link app.hushgram.extension.instagram.reels.HiddenSounds}). Starts off, so the column and
     * the tab stay Instagram's own.
     */
    public static final BooleanSetting HIDE_SOUND_REELS = new BooleanSetting("hushgram_hide_sound_reels", FALSE);

    /**
     * Under {@link #HIDE_SOUND_REELS}: Home's posts using a hidden sound go too, through the same
     * per-item filter as the post type switches (#822). Off to start.
     */
    public static final BooleanSetting HIDE_SOUND_HOME =
            new BooleanSetting("hushgram_hide_sound_home", FALSE, parent(HIDE_SOUND_REELS));

    /**
     * A Lens icon in the column beside a reel that sends what the reel shows to Google Lens, so its
     * text can be copied (#303). Starts off, so the column stays Instagram's own.
     */
    public static final BooleanSetting TEXT_BUTTON_ON_REELS = new BooleanSetting("hushgram_text_button_on_reels", FALSE);

    /**
     * A speed icon in the column beside a reel whose tap picks the reel's speed from 0.5x to 3x
     * (#480), kept for the next reels with Keep the reel speed on. Starts off, so the column stays
     * Instagram's own.
     */
    public static final BooleanSetting SPEED_BUTTON_ON_REELS = new BooleanSetting("hushgram_speed_button_on_reels", FALSE);

    /**
     * The speed icon shows the speed the reel plays at as text, 1x or 1.5x, in place of its glyph
     * (#990). Starts off, so the icon stays Instagram's speed glyph.
     */
    public static final BooleanSetting SPEED_ON_BUTTON =
            new BooleanSetting("hushgram_speed_on_button", FALSE, parent(SPEED_BUTTON_ON_REELS));

    /**
     * A tap on the speed icon steps to the next speed in {@link #SPEED_STEP_LIST}, and a long press
     * opens the menu of speeds (#990). Starts off, so a tap opens the menu.
     */
    public static final BooleanSetting SPEED_BUTTON_STEPS =
            new BooleanSetting("hushgram_speed_button_steps", FALSE, parent(SPEED_BUTTON_ON_REELS));

    /**
     * The speeds a tap on the speed icon steps through, from the menu's, as "1,1.5,2" (#990). At
     * least two stay picked.
     */
    public static final StringSetting SPEED_STEP_LIST =
            new StringSetting("hushgram_speed_step_list", "1,1.5,2", parent(SPEED_BUTTON_STEPS));

    /**
     * A Playback speed row in the menu a reel's three dots open, whose tap picks the reel's speed
     * from the same list as the speed icon (#553), so the icon can stay off. Starts off, so the menu
     * stays Instagram's own.
     */
    public static final BooleanSetting SPEED_IN_REEL_MENU = new BooleanSetting("hushgram_speed_in_reel_menu", FALSE);

    /**
     * A Show the whole reel row in the menu a reel's three dots open, whose tap fits that one reel
     * inside the screen until it's swiped away, and Fill the screen there crops it again (#845,
     * {@link app.hushgram.extension.instagram.reels.ReelWhole}). Starts off, so the menu stays
     * Instagram's own.
     */
    public static final BooleanSetting WHOLE_REEL_IN_REEL_MENU = new BooleanSetting("hushgram_whole_reel_in_reel_menu", FALSE);

    /**
     * A Don't suggest posts from this account row right before Not interested in the menu a reel's
     * three dots open (#1077), whose tap runs Not interested and answers the sheet that follows
     * with Instagram's own option for the account ({@link
     * app.hushgram.extension.instagram.download.ReelDontSuggest}). Starts off, so the menu stays
     * Instagram's own.
     */
    public static final BooleanSetting REEL_DONT_SUGGEST = new BooleanSetting("hushgram_reel_dont_suggest", FALSE);

    /**
     * A Show the whole story row in the menu a story's three dots open while Stories fill the screen is
     * on, whose tap fits that one story inside the screen until the next story, and Fill the screen
     * there fills it again (#845, {@link app.hushgram.extension.instagram.reels.StoryWhole}). Starts off,
     * so the menu stays Instagram's own.
     */
    public static final BooleanSetting WHOLE_STORY_IN_STORY_MENU = new BooleanSetting("hushgram_whole_story_in_story_menu", FALSE);

    /**
     * A Full screen icon in the column beside a reel whose tap turns on Instagram's own Full screen,
     * its clear mode, for that reel (#480). Starts off, so the column stays Instagram's own.
     */
    public static final BooleanSetting FULL_SCREEN_BUTTON_ON_REELS = new BooleanSetting("hushgram_full_screen_button_on_reels", FALSE);

    /**
     * A speaker icon in the column beside a reel whose tap turns the reel's sound off or on while it
     * keeps playing (#608). Starts off, so the column stays Instagram's own.
     */
    public static final BooleanSetting MUTE_BUTTON_ON_REELS = new BooleanSetting("hushgram_mute_button_on_reels", FALSE);

    /**
     * The same speaker beside clear mode's exit button, so it stays in reach once the column is gone
     * (#608). Starts off, so clear mode stays Instagram's own.
     */
    public static final BooleanSetting MUTE_BUTTON_IN_CLEAR_MODE =
            new BooleanSetting("hushgram_mute_button_in_clear_mode", FALSE, parent(MUTE_BUTTON_ON_REELS));

    /**
     * A pause icon in the column beside a reel whose tap pauses the reel or plays it again, drawn as
     * play while it's paused (#990). With Show view counts on reels on, the view count sits under it.
     * Starts off, so the column stays Instagram's own.
     */
    public static final BooleanSetting PLAY_PAUSE_BUTTON_ON_REELS =
            new BooleanSetting("hushgram_play_pause_button_on_reels", FALSE);

    /**
     * The sounds Hide reels by sound hides, a line for each: the sound's id, a tab, its title, a tab
     * and who made it. Empty to start. It reads empty while HushGram is paused, and a backup leaves it
     * out, like Hidden accounts.
     */
    public static final StringSetting HIDDEN_SOUNDS = new StringSetting("hushgram_hidden_sounds", "", false, false);

    /**
     * Hold to download: two fingers (or three) held still on a feed post's picture or video, or on a reel,
     * save what's under them with the same save as Download in the menu
     * ({@link app.hushgram.extension.instagram.download.HoldDownload}). Instagram's one-finger long press
     * stays its own. It waits for the video or the photo switch, as the feed's Download button does, and
     * a reel also needs Download on reels. Starts off, so no touch is watched.
     */
    public static final BooleanSetting HOLD_TO_DOWNLOAD =
            new BooleanSetting("hushgram_hold_to_download", FALSE, parentsAny(DOWNLOAD_VIDEOS, DOWNLOAD_PHOTOS));

    /** Under {@link #HOLD_TO_DOWNLOAD}: how many fingers it waits for. Two to start. */
    public static final EnumSetting<HoldFingers> HOLD_FINGERS =
            new EnumSetting<>("hushgram_hold_fingers", HoldFingers.TWO, parent(HOLD_TO_DOWNLOAD));

    /** Under {@link #HOLD_TO_DOWNLOAD}: how long the fingers stay down before it saves. A second to start. */
    public static final EnumSetting<HoldTime> HOLD_TIME =
            new EnumSetting<>("hushgram_hold_time", HoldTime.ONE_SECOND, parent(HOLD_TO_DOWNLOAD));

    /**
     * Videos, reels and stories start only after a tap: a player's start goes ahead when a tap has
     * just ended, and Instagram's own autoplay check answers no
     * ({@link app.hushgram.extension.instagram.media.TapToPlay}). Nothing Instagram stores is
     * written, so off or paused, Instagram plays as it did. Off to start.
     */
    public static final BooleanSetting TAP_TO_PLAY =
            new BooleanSetting("hushgram_tap_to_play", FALSE);

    /**
     * Where {@link #TAP_TO_PLAY} holds starts: everywhere, everywhere but the Reels viewer, or only
     * there (#39). It starts as everywhere, which is what the switch did before the choice, so no
     * one's Tap to play changes until they pick. It isn't a switch: the switch above it is.
     */
    public static final EnumSetting<TapToPlayScope> TAP_TO_PLAY_SCOPE =
            new EnumSetting<>("hushgram_tap_to_play_scope", TapToPlayScope.EVERYWHERE, parent(TAP_TO_PLAY));

    /**
     * Under {@link #TAP_TO_PLAY}: a reel Instagram's auto scroller moves to waits for a tap too
     * (#175). Off to start, which keeps 784c0d17's chain for #21: the move counts as a tap on the
     * next reel, so auto scroll plays reel after reel. It takes effect at the next move.
     */
    public static final BooleanSetting TAP_TO_PLAY_AUTO_SCROLL_WAITS =
            new BooleanSetting("hushgram_tap_to_play_auto_scroll_waits", FALSE, parent(TAP_TO_PLAY));

    /**
     * What a single tap on a reel does ({@link app.hushgram.extension.instagram.reels.ReelTapAndVolume}):
     * Instagram's own tap, pause, mute, or keep playing, where a tap on a playing reel does nothing
     * (#554). It starts as Instagram's own, so nothing changes until a choice is made. Paused, it
     * answers Instagram's own like every setting. A reel you paused still resumes on a tap, and a
     * double tap and a long press are untouched.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.reels.ReelTapChoice> REEL_TAP_CHOICE =
            new EnumSetting<>("hushgram_reel_tap_choice", app.hushgram.extension.instagram.reels.ReelTapChoice.DEFAULT);

    /**
     * A press of a volume key doesn't turn a muted reel's sound back on
     * ({@link app.hushgram.extension.instagram.reels.ReelTapAndVolume#keepMuted}). The key isn't
     * swallowed: the phone's volume still goes up, and only Instagram's unmute of the reel is
     * skipped. Volume down and every other path are Instagram's own. Off to start.
     */
    public static final BooleanSetting KEEP_REELS_MUTED =
            new BooleanSetting("hushgram_keep_reels_muted", FALSE);

    /**
     * A tap on a playing reel shows a pause button in its middle while it keeps playing, a tap on that button pauses
     * it, and a tap anywhere else while it shows takes it away (#706,
     * {@link app.hushgram.extension.instagram.reels.ReelTapAndVolume}). With {@link #REEL_TAP_CHOICE} at Mute a tap
     * mutes as before. Off to start.
     */
    public static final BooleanSetting REEL_TAP_BUTTON_FIRST =
            new BooleanSetting("hushgram_reel_tap_button_first", FALSE);

    /**
     * Holding a playing reel pauses it until the finger lifts, whatever Instagram's own long press does in this
     * build or account ({@link app.hushgram.extension.instagram.reels.ReelLongPress}). The hold takes the place of
     * Instagram's long press, so no menu and no 2x come up on a playing reel. A paused reel's long press is
     * Instagram's as before. Off to start.
     */
    public static final BooleanSetting REEL_HOLD_TO_PAUSE =
            new BooleanSetting("hushgram_reel_hold_to_pause", FALSE);

    /**
     * A long press on a reel shows the rows of Instagram's long press sheet as round buttons around the finger, and a
     * tap off them or Back closes them (#943, {@link app.hushgram.extension.instagram.reels.LongPressButtons}). The
     * finger can also slide onto one and lift to pick it, or lift off them to close them (#1061). The reel holds still
     * while they show, its pause and mute icons hidden, and plays again when they close, unless it was paused before.
     * A sheet with more than the buttons can show opens as before. Off to start.
     */
    public static final BooleanSetting REEL_LONG_PRESS_BUTTONS =
            new BooleanSetting("hushgram_reel_long_press_buttons", FALSE);

    /**
     * A long press on a reel no longer opens Instagram's long press sheet (#187,
     * {@link app.hushgram.extension.instagram.reels.LongPressButtons}). Holding a reel's edge still plays it at 2x,
     * and with {@link #REEL_LONG_PRESS_BUTTONS} on its buttons still come up. A sheet opened any other way opens as
     * before. Off to start.
     */
    public static final BooleanSetting REEL_NO_LONG_PRESS_MENU =
            new BooleanSetting("hushgram_reel_no_long_press_menu", FALSE);

    /**
     * The finger that long pressed a reel can stay down when Instagram's long press menu comes up, slide onto one of
     * its rows and lift there to pick it, the way a tap on the row does (#1126,
     * {@link app.hushgram.extension.instagram.reels.LongPressSheetSlide}). Lifted with no slide or off the rows, the
     * menu stays for a tap as before. Off to start.
     */
    public static final BooleanSetting REEL_LONG_PRESS_SLIDE =
            new BooleanSetting("hushgram_reel_long_press_slide", FALSE);

    /**
     * Instagram's own Captions setting reads on while the reel on screen plays with its sound off, so a
     * muted reel shows its captions (#1185, {@link app.hushgram.extension.instagram.reels.MutedCaptions}). With
     * the sound on, the setting's own answer stands. Instagram reads it as it lays a reel out. A feed video starting
     * muted gets its captions turned on through its player, and off again when its sound comes on. Off to start.
     */
    public static final BooleanSetting REEL_CAPTIONS_WHEN_MUTED =
            new BooleanSetting("hushgram_reel_captions_when_muted", FALSE);

    /**
     * A reel opened from a post on Home starts with its sound on, through Instagram's own audio
     * state, when the phone's ringer is on and its volume is up, and Home is muted again on the way
     * back ({@link app.hushgram.extension.instagram.reels.ReelSound}). Off to start.
     */
    public static final BooleanSetting START_REELS_WITH_SOUND =
            new BooleanSetting("hushgram_start_reels_with_sound", FALSE);

    /**
     * Every reel starts muted, whichever screen opened it, through the same audio state. The volume
     * keys and the speaker icon unmute it. Wins over {@link #START_REELS_WITH_SOUND} when both are on.
     * Off to start (#342).
     */
    public static final BooleanSetting START_REELS_MUTED =
            new BooleanSetting("hushgram_start_reels_muted", FALSE);

    /**
     * Two fingers zoom into a playing reel, through Instagram's own Reels zoom and its two server
     * flags ({@link app.hushgram.extension.instagram.reels.ReelZoom}). Instagram reads them once a
     * session, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting PINCH_ZOOM_REELS =
            new BooleanSetting("hushgram_pinch_zoom_reels", FALSE, true);

    /**
     * Keep the zoom (#1233): a reel zoomed with two fingers stays zoomed when they lift, one finger moves
     * around it and a tap lets it go back ({@link app.hushgram.extension.instagram.reels.ReelZoomStays}).
     * Reels only. Read at each lift, so no restart. Off to start.
     */
    public static final BooleanSetting REEL_ZOOM_STAYS =
            new BooleanSetting("hushgram_reel_zoom_stays", FALSE);

    /**
     * A double tap along the left edge of a reel goes back {@link #DOUBLE_TAP_SKIP_REELS_SECONDS} and one
     * along the right edge goes ahead as far, through Instagram's own double tap to skip and its server
     * flags ({@link app.hushgram.extension.instagram.reels.ReelSkip}). A double tap in the middle stays
     * Instagram's like. Off to start (#554).
     */
    public static final BooleanSetting DOUBLE_TAP_SKIP_REELS =
            new BooleanSetting("hushgram_double_tap_skip_reels", FALSE);

    /**
     * Under {@link #DOUBLE_TAP_SKIP_REELS}: how many seconds a double tap moves a reel, from a slider (#645).
     * Instagram skips no reel that isn't longer than this.
     */
    public static final IntegerSetting DOUBLE_TAP_SKIP_REELS_SECONDS =
            new IntegerSetting("hushgram_double_tap_skip_reels_seconds", 10, false, parent(DOUBLE_TAP_SKIP_REELS))
                    .withRange(5, 30);

    /**
     * Under {@link #DOUBLE_TAP_SKIP_REELS}: a pair of arrows flashes on the side a double tap skipped
     * to, with the seconds under them, the way feed videos show it. On to start (#691).
     */
    public static final BooleanSetting REEL_SKIP_ARROWS =
            new BooleanSetting("hushgram_double_tap_skip_reels_arrows", TRUE, parent(DOUBLE_TAP_SKIP_REELS));

    /**
     * Keeps the "2x" label off a reel while a held finger plays it faster
     * ({@link app.hushgram.extension.instagram.reels.FastPlayLabel}). The speed-up still works.
     * Off to start (#552).
     */
    public static final BooleanSetting HIDE_REEL_2X_POPUP =
            new BooleanSetting("hushgram_hide_reel_2x_popup", FALSE);

    /**
     * Keeps Instagram's "Locked at 2x speed" message off the screen when a reel's speed is locked, and
     * the one it shows when the lock ends ({@link app.hushgram.extension.instagram.reels.FastPlayLabel#lockToast}).
     * The lock still works. Its own switch beside {@link #HIDE_REEL_2X_POPUP}. Off to start (#702, #552).
     */
    public static final BooleanSetting HIDE_REEL_LOCK_MESSAGE =
            new BooleanSetting("hushgram_hide_reel_lock_message", FALSE);

    /**
     * A video or reel over two minutes left partway picks up there the next time a player starts
     * it ({@link app.hushgram.extension.instagram.media.ResumePlayback}). Starts off: it keeps the
     * IDs of the videos you left partway, for 30 days, in the app's own storage.
     */
    public static final BooleanSetting RESUME_LONG_VIDEOS =
            new BooleanSetting("hushgram_resume_long_videos", FALSE);

    /**
     * A feed video of any length you scroll away from picks up where you left it when you scroll
     * back to it, while Instagram stays open ({@link app.hushgram.extension.instagram.media.ResumePlayback},
     * #874). Reels in the Reels viewer, live videos and ads start as Instagram starts them. The
     * places stay in memory and nothing is written. Read at each start. Off to start.
     */
    public static final BooleanSetting RESUME_FEED_VIDEOS =
            new BooleanSetting("hushgram_resume_feed_videos", FALSE);

    /**
     * A reel you swipe away from in the Reels viewer picks up where you left it when you swipe back
     * to it, while Instagram stays open ({@link app.hushgram.extension.instagram.media.ResumePlayback},
     * #56). Its loop forgets the place. Live videos and ads start as Instagram starts them. The
     * places stay in memory with the feed's and nothing is written. Read at each start. Off to start.
     */
    public static final BooleanSetting RESUME_REELS =
            new BooleanSetting("hushgram_resume_reels", FALSE);

    /**
     * HDR photos and reels don't brighten the screen: every headroom Instagram asks Android for is
     * none, HDR color mode is the default one, the screen's HDR/SDR ratio reads as none, the screen
     * reads as one without HDR outside the camera's recording helper, and Instagram's extended range
     * video layer is plain sRGB ({@link app.hushgram.extension.instagram.media.HdrBoost}). Read at
     * each request. Off to start.
     */
    public static final BooleanSetting TURN_OFF_HDR_BOOSTS =
            new BooleanSetting("hushgram_turn_off_hdr_boosts", FALSE);

    /**
     * An Ultra HDR photo you post keeps its gain map: Instagram's check for keeping HDR on photos,
     * which the server answers for each account, answers yes on Android 14 and newer
     * ({@link app.hushgram.extension.instagram.media.HdrPhotos}, #532). Read as each photo is
     * opened in the editor and rendered. Off to start: experimental.
     */
    public static final BooleanSetting KEEP_HDR_ON_PHOTO_UPLOADS =
            new BooleanSetting("hushgram_keep_hdr_on_photo_uploads", FALSE);

    /**
     * An HDR video you post is encoded in HDR: Instagram's encoder search marks a 10-bit HEVC
     * encoder as keeping HLG on Android 13 and newer even when the encoder doesn't list P010
     * ({@link app.hushgram.extension.instagram.media.HdrVideos}, #532). Read as each video is
     * encoded for upload. Off to start: experimental.
     */
    public static final BooleanSetting KEEP_HDR_ON_VIDEO_UPLOADS =
            new BooleanSetting("hushgram_keep_hdr_on_video_uploads", FALSE);

    /**
     * Feed videos and reels stop on their last frame instead of playing again
     * ({@link app.hushgram.extension.instagram.media.StopLooping}). A reel in the Reels viewer still
     * loops while auto scroll or Move on when a reel ends is moving Reels on. Read each time a video
     * starts, so a change shows from the next one. Off to start.
     */
    public static final BooleanSetting STOP_VIDEO_LOOPING =
            new BooleanSetting("hushgram_stop_video_looping", FALSE);

    /**
     * A feed video or reel that played to its end gets a round replay button over its middle, which
     * plays it again from the start ({@link app.hushgram.extension.instagram.media.StopLooping}, #1071).
     * Waits for {@link #STOP_VIDEO_LOOPING}, since a looping video never ends. Read each time a video
     * ends. Off to start.
     */
    public static final BooleanSetting REPLAY_BUTTON =
            new BooleanSetting("hushgram_replay_button", FALSE, parent(STOP_VIDEO_LOOPING));

    /**
     * A feed video or reel playing with sound keeps playing when you leave Instagram or turn the
     * screen off, with a media notification to pause or stop it
     * ({@link app.hushgram.extension.instagram.media.BackgroundPlay}). Read as you leave, so a
     * change counts from the next time. Off to start.
     */
    public static final BooleanSetting KEEP_PLAYING_IN_BACKGROUND =
            new BooleanSetting("hushgram_keep_playing_in_background", FALSE);

    /**
     * A reel or story playing in a picture in picture window keeps playing when the screen goes off
     * with the window up, with the same media notification (#497,
     * {@link app.hushgram.extension.instagram.media.BackgroundPlay#armWindow}). Works without
     * {@link #KEEP_PLAYING_IN_BACKGROUND}. Read as the screen goes off. Off to start.
     */
    public static final BooleanSetting KEEP_WINDOW_PLAYING_SCREEN_OFF =
            new BooleanSetting("hushgram_keep_window_playing_screen_off", FALSE);

    /**
     * Turns on Instagram's own picture in picture window for reels, which a server flag keeps off
     * (#572, {@link app.hushgram.extension.instagram.media.ReelsPip}). Read as the Reels viewer opens
     * and as you leave it. Off to start.
     */
    public static final BooleanSetting REELS_PICTURE_IN_PICTURE =
            new BooleanSetting("hushgram_reels_picture_in_picture", FALSE);

    /**
     * Adds Pause and Play to Instagram's picture in picture window for reels (#873,
     * {@link app.hushgram.extension.instagram.media.ReelsPipButtons}). Read each time Instagram sets
     * the window up. Off to start.
     */
    public static final BooleanSetting REELS_PIP_PLAY_BUTTON =
            new BooleanSetting("hushgram_reels_pip_play_button", FALSE);

    /**
     * Gives Instagram's picture in picture window for reels Instagram's own Previous and Next buttons,
     * which go a reel back or on to the next one (#873,
     * {@link app.hushgram.extension.instagram.media.ReelsPipButtons}). Read each time Instagram opens
     * the window. Off to start.
     */
    public static final BooleanSetting REELS_PIP_SKIP_BUTTONS =
            new BooleanSetting("hushgram_reels_pip_skip_buttons", FALSE);

    /**
     * Lets photo and carousel reels into Instagram's picture in picture window for reels, which
     * otherwise takes video reels only (#873,
     * {@link app.hushgram.extension.instagram.media.ReelsPipStills}). Read each time Instagram asks
     * whether a reel can go in the window. Off to start.
     */
    public static final BooleanSetting REELS_PIP_STILLS =
            new BooleanSetting("hushgram_reels_pip_stills", FALSE);

    /**
     * Keeps a reel that plays in Instagram's picture in picture window for reels playing as the
     * window opens full screen again, where Instagram leaves it paused (#1089,
     * {@link app.hushgram.extension.instagram.media.ReelsPipExpand}). Read as the window goes. Off to
     * start.
     */
    public static final BooleanSetting REELS_PIP_KEEP_PLAYING =
            new BooleanSetting("hushgram_reels_pip_keep_playing", FALSE);

    /**
     * Leaving Instagram while a story plays shrinks it into a picture in picture window that keeps
     * going through the stories (#572, {@link app.hushgram.extension.instagram.media.StoriesPip}).
     * Read as you leave. Off to start.
     */
    public static final BooleanSetting STORIES_PICTURE_IN_PICTURE =
            new BooleanSetting("hushgram_stories_picture_in_picture", FALSE);

    /**
     * Videos, reels and video stories start at the quality in {@link #PLAYBACK_QUALITY}, through
     * the custom-quality setter of Instagram's DASH format evaluator
     * ({@link app.hushgram.extension.instagram.media.QualityChoice}). The switch starts on, and the
     * quality starts at Instagram's own choice, so nothing changes until one is picked. Nothing
     * Instagram stores is written, so off or paused, Instagram picks the quality as it did.
     */
    public static final BooleanSetting DEFAULT_PLAYBACK_QUALITY =
            new BooleanSetting("hushgram_default_playback_quality", TRUE);

    /**
     * The quality videos start at while {@link #DEFAULT_PLAYBACK_QUALITY} is on: Instagram's own
     * choice, the lowest, a ceiling, or the highest. It starts as Instagram's own, so picking the
     * patch changes nothing until a quality is chosen. It isn't a switch: the switch above it is.
     */
    public static final EnumSetting<PlaybackQuality> PLAYBACK_QUALITY =
            new EnumSetting<>("hushgram_playback_quality", PlaybackQuality.AUTO, parent(DEFAULT_PLAYBACK_QUALITY));

    /**
     * While {@link #DEFAULT_PLAYBACK_QUALITY} keeps a video to the chosen quality, a video that keeps
     * loading slower than it plays drops a rung, and new videos start no higher for two minutes
     * (#599, {@link app.hushgram.extension.instagram.media.QualityChoice}). Off, the chosen quality
     * stays whatever the connection does (#761). Read as each video starts. On to start, so a slow
     * connection doesn't stall.
     */
    public static final BooleanSetting PLAYBACK_QUALITY_STEPS_DOWN =
            new BooleanSetting("hushgram_playback_quality_steps_down", TRUE, parent(DEFAULT_PLAYBACK_QUALITY));

    /**
     * Photos in the feed, carousels and posts opened from a profile load at the largest size the
     * server sent instead of the one Instagram picks for the screen
     * ({@link app.hushgram.extension.instagram.feed.FullResolution}). Read as each photo is bound,
     * so a change shows from the next photo. Off to start: a larger photo can take more data and
     * memory.
     */
    public static final BooleanSetting FULL_RESOLUTION_PHOTOS =
            new BooleanSetting("hushgram_full_resolution_photos", FALSE);

    /**
     * On a phone under 1440 pixels wide, Instagram reports a screen 1440 pixels on its shorter side
     * and asks for photos shown across the screen at that width
     * ({@link app.hushgram.extension.instagram.feed.LargerPhotos}). The reported screen changes
     * after a restart, the asked width from the next photo, so the restart card comes up. Off to
     * start: it takes more data.
     */
    public static final BooleanSetting ASK_FOR_LARGER_PHOTOS =
            new BooleanSetting("hushgram_ask_for_larger_photos", FALSE, true);

    /**
     * Instagram reports a screen 4320 pixels on its shorter side, so the reel covers and grid
     * pictures the server sizes to a third of that width come at full size, and Download cover
     * saves a picked cover that way (#214, {@link app.hushgram.extension.instagram.feed.LargerPhotos}).
     * The reported screen changes after a restart, so the restart card comes up. Off to start:
     * every grid picture loads larger.
     */
    public static final BooleanSetting FULL_SIZE_COVERS =
            new BooleanSetting("hushgram_full_size_covers", FALSE, true);

    /**
     * Photos shown across the screen are asked for at a smaller width, and videos start at the
     * lowest quality, through Full resolution photos' and Default playback quality's hooks
     * ({@link app.hushgram.extension.instagram.media.DataSaver}). Wins over both while it's saving.
     * Off to start.
     */
    public static final BooleanSetting DATA_SAVER =
            new BooleanSetting("hushgram_data_saver", FALSE);

    /**
     * Data saver saves only while the phone is on mobile data. It picks where, not whether, so it
     * isn't a switch Pause turns off: Data saver is. Starts on, so Wi-Fi stays as it is.
     */
    public static final BooleanSetting DATA_SAVER_MOBILE_DATA_ONLY =
            new BooleanSetting("hushgram_data_saver_mobile_data_only", TRUE, parent(DATA_SAVER));

    // ---- Downloads -------------------------------------------------------------------------
    // What every save reads when it starts (app.hushgram.extension.instagram.download), ported
    // with the save pipeline from Hushfacebook 3a473639 with the same types and defaults, keyed
    // hushgram_ and with Instagram's folder name. None of them is a switch: the patch that saves
    // brings its own switch and its settings rows.

    /**
     * The folder every save goes to, under Movies for a video and Pictures for a photo. The
     * settings row and an import keep it clean, and {@link SaveFolder#sanitize} cleans it again
     * wherever it's read, so whatever wrote the store, a save lands in one folder under each.
     * It isn't a switch, and a paused Instagram makes no HushGram saves for it to steer.
     */
    public static final StringSetting SAVE_FOLDER =
            new StringSetting("hushgram_save_folder", SaveFolder.DEFAULT);

    /**
     * The folder a photo, GIF or video saved from a comment goes to in place of {@link #SAVE_FOLDER},
     * under Movies and Pictures the same way, or inside a folder picked with {@link #SAVE_TREE}
     * (#959). Empty, the default, sends it where every other save goes.
     * {@link SaveFolder#comments} cleans it wherever it's read.
     */
    public static final StringSetting COMMENT_SAVE_FOLDER =
            new StringSetting("hushgram_comment_save_folder", "");

    /**
     * A save goes into a folder named for the account that posted, inside {@link #SAVE_FOLDER},
     * when the save knows who posted. Starts off, so saves land where they always have.
     */
    public static final BooleanSetting SAVE_FOLDER_PER_ACCOUNT =
            new BooleanSetting("hushgram_save_folder_per_account", FALSE);

    /**
     * Videos go under Pictures with the photos, in {@link #SAVE_FOLDER}, so a gallery shows one
     * album for both where Movies and Pictures make two of the same name. Starts off, so videos
     * stay under Movies. A folder picked with {@link #SAVE_TREE} holds both kinds either way.
     */
    public static final BooleanSetting SAVE_ONE_ALBUM =
            new BooleanSetting("hushgram_save_one_album", FALSE);

    /**
     * The folder picked with Android's folder picker that every save goes to in place of Movies
     * and Pictures, as the picker's tree address, or empty for none (#333).
     * {@link app.hushgram.extension.instagram.download.SaveTree} keeps
     * the grant that goes with it, which is this phone's alone, so a settings export leaves it out.
     */
    public static final StringSetting SAVE_TREE = new StringSetting("hushgram_save_tree", "");

    /**
     * As {@link #SAVE_TREE}, for media saved from a comment alone (#959), or empty while it goes with
     * the other saves. It outranks {@link #COMMENT_SAVE_FOLDER}, and a settings export leaves it out too.
     */
    public static final StringSetting COMMENT_SAVE_TREE = new StringSetting("hushgram_comment_save_tree", "");

    /**
     * As {@link #SAVE_TREE}, for photos saved from a chat alone (#1264), or empty while they go where
     * they always have. A settings export leaves it out too, and so for the two below.
     */
    public static final StringSetting CHAT_PHOTO_SAVE_TREE = new StringSetting("hushgram_chat_photo_save_tree", "");

    /** As {@link #CHAT_PHOTO_SAVE_TREE}, for videos saved from a chat (#1264). */
    public static final StringSetting CHAT_VIDEO_SAVE_TREE = new StringSetting("hushgram_chat_video_save_tree", "");

    /** As {@link #CHAT_PHOTO_SAVE_TREE}, for voice messages (#1264). */
    public static final StringSetting CHAT_VOICE_SAVE_TREE = new StringSetting("hushgram_chat_voice_save_tree", "");

    /**
     * Every save, photo or video, is named for the account that posted it and when it was posted,
     * with a carousel page's number on the end, when the save knows both (#20). It takes the place
     * of the {@code IG_IMG_} name and of {@link #FILENAME_TEMPLATE}. Starts off, so saves keep the
     * names they always had.
     */
    public static final BooleanSetting SAVE_NAME_BY_POST =
            new BooleanSetting("hushgram_save_name_by_post", FALSE);

    /**
     * Every save, photo or video, is dated by when its post went up rather than when it was saved
     * (#792): the date taken Android's gallery reads out of the file (a JPEG's EXIF dates, an MP4's
     * movie and track times, an MKV's DateUTC) and the file's modified time. Only when the save
     * knows the post time. Starts off, so saves keep the time they were saved.
     */
    public static final BooleanSetting SAVE_POST_DATE =
            new BooleanSetting("hushgram_save_post_date", FALSE);

    /**
     * A saved photo carries where it came from in its EXIF: the account that posted it, when the
     * post went up and a link to the post. Written only into a JPEG, after the file is saved, and
     * only what the save knows, so a profile picture carries just the account. The picture's pixels
     * are untouched. Starts off, so a save adds nothing to the file.
     */
    public static final BooleanSetting SAVE_PHOTO_METADATA =
            new BooleanSetting("hushgram_save_photo_metadata", FALSE);

    /**
     * A saved photo loses its hidden data right after the save (#699): Meta's FBMD tag in the IPTC
     * block, any EXIF or XMP, and comments. The picture and its color profile stay as they were,
     * and the source tags above still go in after. JPEG only. Starts off.
     */
    public static final BooleanSetting SAVE_PHOTO_SCRUB =
            new BooleanSetting("hushgram_save_photo_scrub", FALSE);

    /**
     * The quality a video save asks for: the best the player streams, a ceiling, or the smallest
     * file. Every video save reads it when it starts, and one that finds nothing at or under a
     * ceiling takes the nearest above it. Photos always save whole. Like the folder, it isn't a
     * switch.
     */
    public static final EnumSetting<DownloadQuality> DOWNLOAD_QUALITY =
            new EnumSetting<>("hushgram_download_quality", DownloadQuality.BEST);

    /**
     * Download on a reel, a feed post or a story hands the item's link to an app picked from the
     * share sheet, a downloader such as Seal, instead of saving it here. Starts off.
     */
    public static final BooleanSetting SEND_DOWNLOADS_TO_APP =
            new BooleanSetting("hushgram_send_downloads_to_app", FALSE);

    /**
     * A reel's menu and a feed video's menu get Open in another player, which hands the video's
     * address to a player picked from Android's chooser. Starts off.
     */
    public static final BooleanSetting OPEN_IN_PLAYER =
            new BooleanSetting("hushgram_open_in_player", FALSE);

    /**
     * A feed post's menu gets Details: when it went up, who posted it, its media ID and the size a
     * Download would save, with buttons that copy the file's direct link, the username and the caption.
     * Starts off.
     */
    public static final BooleanSetting POST_DETAILS =
            new BooleanSetting("hushgram_post_details", FALSE);

    /**
     * Someone else's feed post gets Block in its menu, which opens Instagram's own block sheet, so
     * nothing happens until it's confirmed there. Starts off.
     */
    public static final BooleanSetting POST_MENU_BLOCK =
            new BooleanSetting("hushgram_post_menu_block", FALSE);

    /** A feed video that's playing gets Playback speed in its menu. Starts off. */
    public static final BooleanSetting POST_MENU_SPEED =
            new BooleanSetting("hushgram_post_menu_speed", FALSE);

    /**
     * Copy text in the three-dot menu of posts and reels (#1119), as the story menu has it: the words
     * Instagram found in the picture go to the clipboard, or Google Lens opens on the screen when it
     * found none ({@link app.hushgram.extension.instagram.stories.StoryCopyText}). Starts off.
     */
    public static final BooleanSetting POST_MENU_COPY_TEXT =
            new BooleanSetting("hushgram_post_menu_copy_text", FALSE);

    /**
     * Video saves keep to what other apps open: H.264 video with AAC-LC or HE-AAC sound, within
     * {@link #DOWNLOAD_QUALITY}, or the app's single MP4 file when the manifest has no such pair.
     * The sharpest version Meta streams is often AV1 with xHE-AAC sound, which Gallery and VLC play
     * and WhatsApp turns down. Off by default, so a save keeps the sharpest.
     */
    public static final BooleanSetting DOWNLOAD_COMPATIBLE =
            new BooleanSetting("hushgram_download_compatible", FALSE);

    /**
     * Saves what {@link #DOWNLOAD_COMPATIBLE} saves, whether that's on or not, and a video whose full
     * size Instagram has only as VP9 or AV1 is converted to H.264 on the phone rather than saved at
     * the smaller H.264 size (#236). Slower, and a picture over three minutes, or in HDR the phone's
     * decoder can't give back in standard range (#1093), keeps the smaller H.264. Starts off.
     */
    public static final BooleanSetting DOWNLOAD_CONVERT =
            new BooleanSetting("hushgram_download_convert", FALSE);

    /**
     * Passes AV1 tracks over, for a phone that plays AV1 badly (#379): a video Instagram has at
     * full size only as AV1 is saved as VP9 when it has that size as VP9, or at its largest H.264
     * size, and {@link #DOWNLOAD_CONVERT} converts only VP9. Starts off.
     */
    public static final BooleanSetting DOWNLOAD_NO_AV1 =
            new BooleanSetting("hushgram_download_no_av1", FALSE);

    /**
     * Instagram's device status says the phone has no AV1 hardware decoder
     * ({@link app.hushgram.extension.instagram.download.Vp9Video}), so reels and stories come as
     * VP9 or H.264, to watch and to save (#546). The status is built once a run, so a change takes a
     * restart. Off to start.
     */
    public static final BooleanSetting ASK_FOR_VP9 =
            new BooleanSetting("hushgram_ask_for_vp9", FALSE, true);

    /**
     * Passes HDR tracks over (#352), 10-bit ones included: a video Instagram has at full size only
     * in HDR is saved at its largest standard range size, so an app that plays HDR as SDR with a
     * yellow or green cast, Messenger among them, shows the save as the reel looked. A cover frame
     * is taken from a standard range picture too. Starts off.
     */
    public static final BooleanSetting DOWNLOAD_NO_HDR =
            new BooleanSetting("hushgram_download_no_hdr", FALSE);

    /**
     * Video saves and Download audio take the sound with the highest bitrate whatever its AAC
     * profile, as PR #1058 had them, which on Instagram is xHE-AAC: not AAC-LC or HE-AAC first
     * (#14), and not a single file's sound beside a manifest that has only xHE-AAC (#242). Some
     * players and galleries can't play xHE-AAC. {@link #DOWNLOAD_COMPATIBLE} and
     * {@link #DOWNLOAD_CONVERT} still keep to AAC. Starts off.
     */
    public static final BooleanSetting DOWNLOAD_ORIGINAL_SOUND =
            new BooleanSetting("hushgram_download_original_sound", FALSE);

    /**
     * Saves a video HushGram joins from a picture track and a sound track as a Matroska file (.mkv)
     * instead of an MP4 (#547). The samples are copied as they are, so nothing is re-encoded. A
     * track the MKV writer can't take is saved as an MP4, as before. Starts off.
     */
    public static final BooleanSetting SAVE_VIDEOS_AS_MKV =
            new BooleanSetting("hushgram_save_videos_as_mkv", FALSE);

    /**
     * A save remembers what reached the gallery, and the same post, carousel page, reel, story,
     * cover or recording isn't saved again while its file is still where the save put it (#150).
     * Save all saves only the pages not saved before. Asked again within 30 seconds of being
     * told, it saves anyway. The list stays in HushGram's private files, out of settings backups
     * and the diagnostic report. Starts off, so every tap saves the way it always has.
     */
    public static final BooleanSetting DOWNLOAD_SKIP_SAVED =
            new BooleanSetting("hushgram_download_skip_saved", FALSE);

    /**
     * A small green dot on the Download icon beside a reel when something of it was saved before,
     * from what Skip what's already saved remembers
     * ({@link app.hushgram.extension.instagram.download.SavedDot}, #792). Starts off.
     */
    public static final BooleanSetting DOWNLOAD_SAVED_MARK =
            new BooleanSetting("hushgram_download_saved_mark", FALSE, parent(DOWNLOAD_SKIP_SAVED));

    /**
     * A tap on one of HushGram's Download icons (beside a post, a reel, on a story and on a song's
     * page) plays a short tick, the one a key press plays, so the phone's own touch feedback
     * setting can still silence it (#792). Starts off.
     */
    public static final BooleanSetting DOWNLOAD_BUTTON_TICK =
            new BooleanSetting("hushgram_download_button_tick", FALSE);

    /**
     * Save quietly: a save says nothing when it starts, waits its turn or ends well, so no Saving,
     * Queued or Saved toast (#1259). One that fails, comes out in lower quality, was saved before
     * or is canceled still says so, and the save's notification still shows while it runs.
     * Starts off.
     */
    public static final BooleanSetting DOWNLOAD_QUIET =
            new BooleanSetting("hushgram_download_quiet", FALSE);

    /**
     * A list, kept only on this phone, of the posts, reels, stories and profiles that came up on
     * screen, newest first, the newest 500 rows or the days {@link #VIEWING_HISTORY_DAYS} picks (#228).
     * It reads what Instagram already loaded, sends nothing and reads nothing about other accounts.
     * Turning it off stops recording at once, and Clear history wipes the list. The list stays out
     * of settings backups and the diagnostic report. Starts off.
     */
    public static final BooleanSetting VIEWING_HISTORY =
            new BooleanSetting("hushgram_viewing_history", FALSE);

    /**
     * Under {@link #VIEWING_HISTORY}: how many days a row stays in the viewing history (#228). 0, the
     * start, keeps the newest 500 whatever their age, as the history always did, and -1000 or -2000 the
     * newest 1,000 or 2,000. A number of days drops each row once it's that old instead and keeps at most
     * 2000, so the list and its pictures stay small.
     */
    public static final IntegerSetting VIEWING_HISTORY_DAYS =
            new IntegerSetting("hushgram_viewing_history_days", 0, false, parent(VIEWING_HISTORY))
                    .withRange(-2000, 365);

    /**
     * Whether the viewing history page shows its rows as a grid of big pictures, from the button
     * on the page (#773). Not a control of its own, so it stays out of backups.
     */
    public static final BooleanSetting VIEWING_HISTORY_GRID =
            new BooleanSetting("hushgram_viewing_history_grid", FALSE, false, false);

    /**
     * Remembers, only on this phone, the username, bio and profile picture of each profile opened,
     * and says so when one changed since the last visit (#590, #611). It reads what Instagram
     * already loaded for the profile screen and fetches nothing but the picture shown. Old values
     * stay listed on the Profile changes page until Clear profile history. The list stays out of
     * settings backups and the diagnostic report. Starts off.
     */
    public static final BooleanSetting PROFILE_HISTORY =
            new BooleanSetting("hushgram_profile_history", FALSE);

    /**
     * Notes, only on this phone, when people in your messages come online and go offline (#590),
     * from the active status Instagram already receives for its Active now dots. Nothing is asked
     * for or sent. The list stays out of settings backups and the diagnostic report, and Clear
     * online history forgets it. Starts off.
     */
    public static final BooleanSetting ONLINE_HISTORY =
            new BooleanSetting("hushgram_online_history", FALSE);

    /**
     * The order the Online history page lists the changes in, by its Order's name: newest first,
     * oldest first or by username (#966). Remembered for the page, never in a settings file.
     */
    public static final StringSetting ONLINE_HISTORY_ORDER =
            new StringSetting("hushgram_online_history_order", "NEWEST", false, false);

    /**
     * The id of the one account the Online history page shows, empty for everyone (#966).
     * Remembered for the page, never in a settings file.
     */
    public static final StringSetting ONLINE_HISTORY_ACCOUNT =
            new StringSetting("hushgram_online_history_account", "", false, false);

    /**
     * With Keep profile history on, a profile whose picture changed since the last visit puts the
     * old picture's kept copy and the new one in the gallery, each once, named like a Save profile
     * picture (#715). Only pictures of profiles you open, and only when they change. Starts off.
     */
    public static final BooleanSetting PROFILE_HISTORY_SAVE_PICTURES =
            new BooleanSetting("hushgram_profile_history_save_pictures", FALSE, parent(PROFILE_HISTORY));

    /**
     * The usernames {@link #PROFILE_HISTORY} keeps, one per line, or empty for every profile you
     * open (#966). Checked when you open a profile, against its username then or one it had when it
     * was kept, so a listed account that renames stays kept. Nothing else is looked up. A value
     * control, not a switch. Empty to start.
     */
    public static final StringSetting PROFILE_HISTORY_ACCOUNTS =
            new StringSetting("hushgram_profile_history_accounts", "", parent(PROFILE_HISTORY));

    /**
     * Keeps, only on this phone, who Instagram listed as viewers of your stories each time you open
     * a story's viewer list (#710), and sets them beside your last Followers list. Nothing is asked
     * for or sent. The lists stay out of settings backups and the diagnostic report, and Clear story
     * viewers forgets them. Starts off.
     */
    public static final BooleanSetting STORY_VIEWERS =
            new BooleanSetting("hushgram_story_viewers", FALSE);

    /**
     * Under {@link #STORY_VIEWERS}: the list of who viewed one of your stories gets a Search viewers
     * bar at its top (#833), as Instagram's own list had before its search asked for a subscription.
     * It searches the viewers kept on this phone. Off to start.
     */
    public static final BooleanSetting STORY_VIEWERS_SEARCH =
            new BooleanSetting("hushgram_story_viewers_search", FALSE, parent(STORY_VIEWERS));

    /**
     * The name a saved video gets: {date} and the other tokens {@link FileNameTemplate} lists fill in
     * per save, each but the date only when the save knows it, and the default is IG_VID_ and the
     * date and time. Photos keep their IG_IMG_ names unless it asks for something of the post
     * ({@link FileNameTemplate#namesPhotos}). Cleaned like the folder wherever it's read
     * ({@link FileNameTemplate#sanitize}), and like the folder, it isn't a switch.
     */
    public static final StringSetting FILENAME_TEMPLATE =
            new StringSetting("hushgram_filename_template", FileNameTemplate.DEFAULT);

}
