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
import app.hushgram.extension.instagram.media.PlaybackQuality;
import app.hushgram.extension.instagram.media.TapToPlayScope;
import app.hushgram.extension.instagram.stories.StoryButtonsPlace;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.EnumSetting;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.StringSetting;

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
public class Settings extends TabBarReelPlaySettings {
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
     * Save stories with their song (#1112,
     * {@link app.hushgram.extension.instagram.download.StorySongSave}): a photo story with a music
     * sticker, saved from the story editor before it's posted, gets a second copy in the gallery
     * with the song's clip as its sound. It rides on Download any story's editor hooks. Off to start.
     */
    public static final BooleanSetting STORY_SONG_SAVE =
            new BooleanSetting("hushgram_story_song_save", FALSE);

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
     * A View transcript row in the menu a reel's three dots open, on a reel with captions, which shows
     * the words of the caption file Instagram's player already loaded, with Copy all (#993, {@link
     * app.hushgram.extension.instagram.reels.ReelTranscript}). Starts off, so the menu stays
     * Instagram's own.
     */
    public static final BooleanSetting TRANSCRIPT_IN_REEL_MENU = new BooleanSetting("hushgram_transcript_in_reel_menu", FALSE);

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
    /** A ring round a Download icon fills while its save runs (#792). */
    public static final BooleanSetting DOWNLOAD_PROGRESS_RING =
            new BooleanSetting("hushgram_download_progress_ring", FALSE);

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

    /**
     * Builds every setting, as the first read of any of them did while Settings was one class. A
     * field read builds only the part that declares the field and the parts above it (JVMS 5.5);
     * calling a method declared here builds Settings and so every part, in their order.
     * {@link app.hushgram.extension.shared.settings.Setting#getSettingFromPath} finds only settings
     * already built, so the families registered from their own folders ({@link RegisteredFamily}) are
     * built here too.
     */
    public static void buildAll() {
        RegisteredFamily.all();
    }
}
