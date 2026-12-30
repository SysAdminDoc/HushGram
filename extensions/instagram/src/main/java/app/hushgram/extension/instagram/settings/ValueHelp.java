/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.preference.DialogPreference;
import android.preference.Preference;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.settings.BaseSettings;

/**
 * What a row that holds a value changes, for the "?" at the end of its title (#1146). A switch says what it
 * does under its title or behind its "?", but a slider, a row of choices or a text row shows its value
 * there, so its explanation had nowhere to go.
 *
 * <p>A row of choices gives each choice's name over the line it already shows for that choice. A text row
 * gives the message its dialog already shows. Sliders and the other rows of choices take a line from the
 * table below, keyed by their setting.
 */
final class ValueHelp {
    private static volatile Map<String, Supplier<String>> table;

    private ValueHelp() {
    }

    /** What [row] changes, in the settings' language, or null for a row with nothing to say. */
    @Nullable
    static CharSequence of(Preference row) {
        String key = row.getKey();
        Supplier<String> line = key == null ? null : table().get(key);
        if (line != null) return line.get();
        if (row instanceof HushgramPreferenceFragment.ChoiceRow) {
            return ((HushgramPreferenceFragment.ChoiceRow<?>) row).choicesHelp();
        }
        if (row instanceof DialogPreference) {
            CharSequence message = ((DialogPreference) row).getDialogMessage();
            if (!TextUtils.isEmpty(message)) return message;
        }
        return null;
    }

    private static Map<String, Supplier<String>> table() {
        Map<String, Supplier<String>> built = table;
        if (built != null) return built;
        Map<String, Supplier<String>> t = new HashMap<>();
        // Sliders.
        t.put(Settings.MEDIA_CACHE_LIMIT_MB.key, () -> L10n.t("How much room Instagram's saved photos and videos can take on your phone before they're cleared."));
        t.put(Settings.SCROLL_BREAK_LENGTH.key, () -> L10n.t("How many minutes the break screen stays. Time with Instagram in the background counts toward it."));
        t.put(Settings.SCROLL_BREAK_DAILY.key, () -> L10n.t("The most time a day on the Home, Reels and Explore tabs. Once it's used they stay covered until tomorrow, and changing the phone's clock doesn't give it back."));
        t.put(Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH.key, () -> L10n.t("How strong the tick feels each time the highlight moves to another tab."));
        t.put(Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME.key, () -> L10n.t("How loud the click is each time the highlight moves to another tab."));
        t.put(Settings.FEED_DOUBLE_TAP_SKIP_SECONDS.key, () -> L10n.t("How far a double tap on a feed video goes back or ahead."));
        t.put(Settings.HOME_POST_MAX_DAYS.key, () -> L10n.t("How many days old a post in Home can be before it goes."));
        t.put(Settings.FEED_AUTO_SCROLL_SECONDS.key, () -> L10n.t("How long a photo or carousel stays before Home moves on. A video moves on when it ends."));
        t.put(Settings.DOUBLE_TAP_SKIP_REELS_SECONDS.key, () -> L10n.t("How far a double tap on a reel goes back or ahead."));
        t.put(Settings.STORY_DOUBLE_TAP_SKIP_SECONDS.key, () -> L10n.t("How far a double tap on a video story goes back or ahead."));
        t.put(Settings.REEL_SEEK_GESTURE_GAP.key, () -> L10n.t("How much room a reel's seek bar keeps above the gesture line at the bottom of the screen."));
        t.put(Settings.REEL_TAB_BAR_GAP.key, () -> L10n.t("How much room a reel's name, caption, buttons and seek bar keep above the tab bar. At 0 they sit where Instagram puts them."));
        t.put(Settings.GLASS_TAB_BAR_BLUR_RADIUS.key, () -> L10n.t("How much the glass blurs what's behind the tab bar."));
        t.put(Settings.GLASS_TAB_BAR_OPACITY.key, () -> L10n.t("How strong the tint on the glass tab bar is. Lower lets more of what's behind it show through."));
        t.put(Settings.GLASS_CHAT_TOP_BAR_OPACITY.key, () -> L10n.t("How strong the frosted tint behind a chat's top bar is."));
        t.put(Settings.GLASS_CHAT_BOX_OPACITY.key, () -> L10n.t("How strong the frosted tint behind a chat's message bar is."));
        t.put(Settings.IOS_SHARED_POST_SHADOW.key, () -> L10n.t("How dark the soft shadow under a shared post's card is."));
        t.put(Settings.IOS_SHARED_POST_NAME_SIZE.key, () -> L10n.t("How big the name on a shared post's card is. At the standard setting it's the size the iPhone app draws it. A change shows on the next post you share."));
        t.put(Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.key, () -> L10n.t("How much the glass rim bends what passes under its edge."));
        t.put(Settings.GLASS_TAB_BAR_SATURATION.key, () -> L10n.t("How vivid the colors behind the glass look through it."));
        t.put(Settings.GLASS_TAB_BAR_SIDE_MARGIN.key, () -> L10n.t("How much room the tab bar leaves at the sides of the screen. At 0 it runs to the edges."));
        t.put(Settings.REEL_CAP_COUNT.key, () -> L10n.t("How many reels you can swipe through before swiping stops."));
        t.put(Settings.REEL_CAP_BREAK.key, () -> L10n.t("How long Instagram has to stay in the background before swiping in Reels works again."));
        t.put(Settings.REEL_ROW_LOWER.key, () -> L10n.t("How far down the row of buttons beside the name sits. It never goes past the lines under the name."));
        t.put(Settings.TEXT_SIZE.key, () -> L10n.t("How big Instagram's text is, next to the size your phone's font setting gives it. Restart Instagram to see a change."));
        // Rows of choices.
        t.put(Settings.LOCK_AGAIN.key, () -> L10n.t("How long after you leave Instagram your chats lock again."));
        t.put(Settings.UNLOCK_WITH.key, () -> L10n.t("What opens your locked chats: your phone's lock, a HushGram PIN, or your fingerprint or face alone."));
        Supplier<String> tab = () -> L10n.t("The tab you press and hold for this. A normal tap on that tab still opens it.");
        t.put(Settings.NAVIGATION_SETTINGS_TARGET.key, tab);
        t.put(Settings.QUALITY_TAB_TARGET.key, tab);
        t.put(Settings.GHOST_TAB_TARGET.key, tab);
        t.put(Settings.SAVED_PROFILES_TAB_TARGET.key, tab);
        t.put(Settings.FAVORITES_TAB_TARGET.key, tab);
        t.put(Settings.SAVED_TAB_TARGET.key, tab);
        t.put(Settings.SHORTCUT_CHAT_TAB_TARGET.key, tab);
        t.put(Settings.DOWNLOAD_QUALITY.key, () -> L10n.t("The video quality a download asks for. Photos always save whole."));
        t.put(Settings.PLAYBACK_QUALITY.key, () -> L10n.t("The quality videos, reels and stories start playing at."));
        t.put(Settings.VIEWING_HISTORY_DAYS.key, () -> L10n.t("How long your viewing history keeps what you saw."));
        t.put(Settings.TAP_TO_PLAY_SCOPE.key, () -> L10n.t("Where videos wait for your tap before they play."));
        t.put(Settings.UPLOAD_QUALITY_APPLIES_TO.key, () -> L10n.t("Which of your uploads get the quality choices below."));
        t.put(Settings.UPLOAD_VIDEO_BITRATE.key, () -> L10n.t("The least bitrate a video you post is prepared at. Higher keeps more detail and takes longer to upload."));
        t.put(Settings.UPLOAD_VIDEO_RESOLUTION.key, () -> L10n.t("The size a video you post is prepared at."));
        t.put(Settings.UPLOAD_FRAME_RATE.key, () -> L10n.t("The frame rate a video you post is prepared at."));
        t.put(Settings.UPLOAD_PHOTO_QUALITY.key, () -> L10n.t("The least JPEG quality a photo you post is prepared at."));
        t.put(Settings.UPLOAD_PHOTO_SIZE.key, () -> L10n.t("The longest side a photo you post can keep."));
        t.put(Settings.BURN_IN_GUARD.key, () -> L10n.t("Dims a reel's buttons after a few seconds without a touch, and can also move the screen a little every few minutes."));
        t.put(Settings.BURN_IN_WAIT.key, () -> L10n.t("How long Burn-in guard waits without a touch before it dims a reel's buttons."));
        t.put(Settings.SCROLL_BREAK.key, () -> L10n.t("How long you can scroll Home, Reels and Explore before a break screen covers them."));
        t.put(Settings.APP_ICON.key, () -> L10n.t("The icon on your home screen and in the app drawer. It changes the next time Instagram goes to the background."));
        t.put(BaseSettings.SETTINGS_LANGUAGE.key, () -> L10n.t("The language these settings show in."));
        t.put(Settings.REEL_TAP_CHOICE.key, () -> L10n.t("What a single tap on a reel does."));
        t.put(Settings.GLASS_TAB_BAR_HAPTIC_STYLE.key, () -> L10n.t("Which tick plays as the highlight moves between tabs."));
        t.put(Settings.FONT.key, () -> L10n.t("The font Instagram's text is drawn in. Restart Instagram to see a change."));
        t.put(Settings.EMOJI_FONT.key, () -> L10n.t("Where Instagram's emoji come from: your phone, an emoji pack HushGram downloads, or a font file you pick. Restart Instagram to see a change."));
        t.put(Settings.ACCENT_HUE.key, () -> L10n.t("The color that takes the place of Instagram's blue on buttons and links."));
        t.put(Settings.GLASS_TAB_BAR_HEIGHT.key, () -> L10n.t("How tall the tab bar is. Restart Instagram to see a change."));
        t.put(Settings.GLASS_TAB_BAR_CORNERS.key, () -> L10n.t("How round the tab bar's corners are."));
        t.put(Settings.TAB_ICON_SIZE.key, () -> L10n.t("How big the tab bar's icons are, next to Instagram's size."));
        t.put(Settings.GLASS_TAB_BAR_LIFT.key, () -> L10n.t("How much room a floating tab bar leaves under itself. Restart Instagram to see a change."));
        t.put(Settings.GLASS_TAB_BAR_REELS_HIDE.key, () -> L10n.t("How long Reels goes without a touch before the tab bar slides out of the way."));
        t.put(Settings.HOLD_FINGERS.key, () -> L10n.t("How many fingers you hold down on a post or reel to save it."));
        t.put(Settings.HOLD_TIME.key, () -> L10n.t("How long your fingers stay down before the save starts."));
        t.put(Settings.ROUNDED_CORNER_SIZE.key, () -> L10n.t("How round the rounded corners are."));
        t.put(Settings.AMBIENT_LIGHT_SPREAD.key, () -> L10n.t("How far the glow reaches out from a post's photo or video."));
        t.put(Settings.AMBIENT_LIGHT_SPEED.key, () -> L10n.t("How quickly the glow follows the colors of a playing video. Fast uses the most battery."));
        t.put(Settings.STORY_BAR_THICKNESS.key, () -> L10n.t("How thick the progress bar along the top of a story is."));
        t.put(Settings.TRAY_BADGE.key, () -> L10n.t("Which accounts stay in the stories row at the top of Home, by Instagram's verified badge."));
        t.put(Settings.HOME_SWIPE_OPENS.key, () -> L10n.t("What a swipe right on Home opens."));
        t.put(Settings.START_TAB.key, () -> L10n.t("The tab Instagram opens on when you start it from its icon. Restart Instagram to see a change."));
        t.put(Settings.TAB_BAR_LAYOUT.key, () -> L10n.t("Which tab bar Instagram draws: the one it picks for your account, the newer swipe bar or the classic one. Restart Instagram to see a change."));
        t.put(Settings.STORY_TIME_MODE.key, () -> L10n.t("How a story's header shows when it was posted."));
        t.put(Settings.STORY_MENTIONS_LOOK.key, () -> L10n.t("Where the mention pill sits on a story and what it says."));
        t.put(Settings.FOLLOW_LABEL_PLACE.key, () -> L10n.t("Where the follow chip sits on a profile and how big it is."));
        t.put(Settings.FULL_SCREEN_HIDES.key, () -> L10n.t("Which bars Full screen Reels hides."));
        t.put(Settings.STORY_RING_SCALE.key, () -> L10n.t("How big the rings are in the stories row at the top of Home."));
        t.put(Settings.STORY_RING_COLOR.key, () -> L10n.t("The color of the rings around stories you haven't watched yet."));
        t.put(Settings.STORY_RING_THICKNESS.key, () -> L10n.t("How thick the story rings are."));
        t.put(Settings.LIKE_ANIMATION.key, () -> L10n.t("Which of Instagram's own animations plays when you like something."));
        t.put(Settings.CALL_BLOCK_MODE.key, () -> L10n.t("Who can ring your phone with an Instagram call."));
        table = t;
        return t;
    }
}
