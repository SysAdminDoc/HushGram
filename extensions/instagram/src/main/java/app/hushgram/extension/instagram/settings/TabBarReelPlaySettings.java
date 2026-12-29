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

import app.hushgram.extension.instagram.feed.FeedSeekShape;
import app.hushgram.extension.instagram.feed.SeekShape;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.EnumSetting;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.StringSetting;

import java.util.Collections;
import java.util.List;

/**
 * The tabs and Home's buttons, and how reels play, seek and scroll: part of {@link Settings}, which extends
 * this through the other parts, so every field here is still {@code Settings.X} to its callers. The parts
 * keep the order the fields had in Settings, so a full initialization constructs them in that order.
 */
@SuppressWarnings("unused")
public class TabBarReelPlaySettings extends CommentsReelsSettings {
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
     * and {@link #HIDE_REELS_TAB} takes the tab away. Read at each tap, so no restart. Off to start.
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
     * The tabs whose dot or count stays off the tab bar, as the tab enum's names, comma separated
     * ({@link app.hushgram.extension.instagram.reels.TabBadges}). The tab button's count update and the
     * toasting badge Home, Profile and Activity use both ask before they show a badge. Notifications
     * still come. The badges are read again as Instagram starts, so a change takes a restart. Empty,
     * nothing picked, to start.
     */
    public static final StringSetting HIDDEN_TAB_BADGES = new StringSetting("hushgram_hidden_tab_badges", "", true);

    /**
     * The whole tab bar goes away once the tab switches leave one button on it (a Messages-only bar, say):
     * Instagram's main activity is handed GONE for its bar, so it lays its screens out to the bottom as for
     * a screen without the bar, and the glass pill goes with the bar. Back works as before. The tab list is
     * built as Instagram starts, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_LONE_TAB_BAR =
            new BooleanSetting("hushgram_hide_lone_tab_bar", FALSE, true);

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
}
