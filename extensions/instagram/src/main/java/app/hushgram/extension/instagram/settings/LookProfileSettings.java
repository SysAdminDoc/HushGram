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

import app.hushgram.extension.instagram.profile.ProfileTabs;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.EnumSetting;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.StringSetting;

/**
 * Saved posts, battery, colors, fonts and the app icon, notifications, profiles and follow lists, swipes,
 * and which reels show: part of {@link Settings}, which extends this through the other parts, so every
 * field here is still {@code Settings.X} to its callers. The parts keep the order the fields had in
 * Settings, so a full initialization constructs them in that order.
 */
@SuppressWarnings("unused")
public class LookProfileSettings extends ExploreLayoutSettings {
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
     * A Clear all button on Instagram's Notifications page
     * ({@link app.hushgram.extension.instagram.profile.ClearedNotifications}, #1291). A tap hides every
     * notification there now on this phone, for that account, and newer ones still show; a long press brings
     * the cleared ones back. Nothing goes to Instagram. Read each time the list is built, so off or paused,
     * everything cleared is back with the next one. Off to start.
     */
    public static final BooleanSetting CLEAR_NOTIFICATIONS =
            new BooleanSetting("hushgram_clear_notifications", FALSE);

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
}
