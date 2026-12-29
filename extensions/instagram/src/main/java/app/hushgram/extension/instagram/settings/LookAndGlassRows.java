/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.SwitchPreference;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;

import java.io.File;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.hushgram.extension.instagram.media.TapToPlayScope;
import app.hushgram.extension.instagram.feed.AmbientSpeed;
import app.hushgram.extension.instagram.feed.AmbientSpread;
import app.hushgram.extension.instagram.feed.CornerSize;
import app.hushgram.extension.instagram.feed.LikeAnimation;
import app.hushgram.extension.instagram.misc.HeaderText;
import app.hushgram.extension.instagram.stories.StoryBarThickness;
import app.hushgram.extension.instagram.stories.UploadBitrate;
import app.hushgram.extension.instagram.stories.UploadScope;
import app.hushgram.extension.instagram.stories.TrayBadge;
import app.hushgram.extension.instagram.misc.GlassCorners;
import app.hushgram.extension.instagram.misc.GlassHeight;
import app.hushgram.extension.instagram.misc.GlassLift;
import app.hushgram.extension.instagram.misc.GlassPillSide;
import app.hushgram.extension.instagram.profile.LoadedOrder;
import app.hushgram.extension.instagram.misc.GlassReelsHide;
import app.hushgram.extension.instagram.misc.GlassTint;
import app.hushgram.extension.instagram.misc.TabIconSize;
import app.hushgram.extension.instagram.misc.AccentHue;
import app.hushgram.extension.instagram.misc.CustomAccent;
import app.hushgram.extension.instagram.misc.MaterialYou;
import app.hushgram.extension.instagram.misc.AppIconChoice;
import app.hushgram.extension.instagram.misc.FontChoice;
import app.hushgram.extension.instagram.misc.HapticStyle;
import app.hushgram.extension.instagram.reels.BurnInMode;
import app.hushgram.extension.instagram.reels.BurnInWait;
import app.hushgram.extension.instagram.reels.ReelTapChoice;
import app.hushgram.extension.instagram.reels.ScrollBreakTime;
import app.hushgram.extension.instagram.download.FileNameTemplate;
import app.hushgram.extension.instagram.download.HoldFingers;
import app.hushgram.extension.instagram.download.HoldTime;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.L10nLanguages;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.EnumSetting;
import app.hushgram.extension.shared.settings.StringSetting;

/**
 * Builders for the like animation, uploads, the burn-in guard, scroll breaks, the app icon, haptics, skip
 * lengths and the liquid glass sliders: a layer of {@link HushgramPreferenceFragment}, which extends it
 * through the layers below, so these members are still the fragment's to every caller. Split from the
 * fragment by topic; a member that a layer above uses sits up there with it.
 */
@SuppressWarnings("deprecation")
abstract class LookAndGlassRows extends StoryAndTabChoiceRows {
    static SwitchPreference toggle(Context context, BooleanSetting setting, String title, String summary) {
        SwitchPreference preference = new Toggle(context);
        preference.setKey(setting.key);
        preference.setTitle(title);
        preference.setSummary(summary);
        return preference;
    }

    static TapToPlayScopeRow tapToPlayScopeRow(Context context) {
        TapToPlayScopeRow row = new TapToPlayScopeRow(context);
        row.setKey(Settings.TAP_TO_PLAY_SCOPE.key);
        row.setTitle(L10n.t("Where videos wait"));
        row.setDialogTitle(L10n.t("Where videos wait"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        TapToPlayScope[] scopes = TapToPlayScope.values();
        CharSequence[] entries = new CharSequence[scopes.length];
        CharSequence[] values = new CharSequence[scopes.length];
        for (int i = 0; i < scopes.length; i++) {
            entries[i] = tapToPlayScopeLabel(scopes[i]);
            values[i] = scopes[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.TAP_TO_PLAY_SCOPE.savedValue().name());
        return row;
    }

    /** Which uploads Upload stories at full quality covers (#37). The list shows the chosen entry as its summary. */
    static UploadChoiceRow uploadScopeRow(Context context) {
        UploadChoiceRow row = new UploadChoiceRow(context);
        row.setKey(Settings.UPLOAD_QUALITY_APPLIES_TO.key);
        row.setTitle(L10n.t("Upload quality applies to"));
        row.setDialogTitle(L10n.t("Upload quality applies to"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        UploadScope[] scopes = UploadScope.values();
        CharSequence[] entries = new CharSequence[scopes.length];
        CharSequence[] values = new CharSequence[scopes.length];
        for (int i = 0; i < scopes.length; i++) {
            entries[i] = scopes[i] == UploadScope.ALL ? L10n.t("Stories, posts and reels") : L10n.t("Stories only");
            values[i] = scopes[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.UPLOAD_QUALITY_APPLIES_TO.savedValue().name());
        row.setSummary(row.getEntry());
        return row;
    }

    /** The least video bitrate an upload is prepared at (#37). */
    static UploadChoiceRow uploadBitrateRow(Context context) {
        UploadChoiceRow row = new UploadChoiceRow(context);
        row.setKey(Settings.UPLOAD_VIDEO_BITRATE.key);
        row.setTitle(L10n.t("Video bitrate"));
        row.setDialogTitle(L10n.t("Video bitrate"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        UploadBitrate[] rates = UploadBitrate.values();
        CharSequence[] entries = new CharSequence[rates.length];
        CharSequence[] values = new CharSequence[rates.length];
        for (int i = 0; i < rates.length; i++) {
            entries[i] = rates[i] == UploadBitrate.INSTAGRAM ? L10n.t("Instagram's own")
                    : L10n.f("%1$s Mbps", java.text.NumberFormat.getIntegerInstance(L10n.locale()).format(rates[i].megabits));
            values[i] = rates[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.UPLOAD_VIDEO_BITRATE.savedValue().name());
        row.setSummary(row.getEntry());
        return row;
    }

    /** The least video width an upload asks for (#37). */
    static UploadChoiceRow uploadResolutionRow(Context context) {
        app.hushgram.extension.instagram.stories.UploadResolution[] widths = app.hushgram.extension.instagram.stories.UploadResolution.values();
        CharSequence[] entries = new CharSequence[widths.length];
        CharSequence[] values = new CharSequence[widths.length];
        for (int i = 0; i < widths.length; i++) {
            entries[i] = widths[i].width == 0 ? L10n.t("Instagram's own") : widths[i].width + "p";
            values[i] = widths[i].name();
        }
        return uploadChoiceRow(context, Settings.UPLOAD_VIDEO_RESOLUTION.key, L10n.t("Video resolution"), entries, values,
                Settings.UPLOAD_VIDEO_RESOLUTION.savedValue().name());
    }

    /** The least frame rate an upload is encoded at (#37). */
    static UploadChoiceRow uploadFrameRateRow(Context context) {
        app.hushgram.extension.instagram.stories.UploadFrameRate[] rates = app.hushgram.extension.instagram.stories.UploadFrameRate.values();
        CharSequence[] entries = new CharSequence[rates.length];
        CharSequence[] values = new CharSequence[rates.length];
        for (int i = 0; i < rates.length; i++) {
            entries[i] = rates[i].fps == 0 ? L10n.t("Instagram's own") : rates[i].fps + " fps";
            values[i] = rates[i].name();
        }
        return uploadChoiceRow(context, Settings.UPLOAD_FRAME_RATE.key, L10n.t("Video frame rate"), entries, values,
                Settings.UPLOAD_FRAME_RATE.savedValue().name());
    }

    /** The least JPEG quality a photo being prepared gets (#37). */
    static UploadChoiceRow uploadPhotoQualityRow(Context context) {
        app.hushgram.extension.instagram.stories.UploadPhotoQuality[] qualities = app.hushgram.extension.instagram.stories.UploadPhotoQuality.values();
        CharSequence[] entries = new CharSequence[qualities.length];
        CharSequence[] values = new CharSequence[qualities.length];
        for (int i = 0; i < qualities.length; i++) {
            entries[i] = qualities[i].percent == 0 ? L10n.t("Instagram's own")
                    : java.text.NumberFormat.getPercentInstance(L10n.locale()).format(qualities[i].percent / 100.0);
            values[i] = qualities[i].name();
        }
        return uploadChoiceRow(context, Settings.UPLOAD_PHOTO_QUALITY.key, L10n.t("Photo quality"), entries, values,
                Settings.UPLOAD_PHOTO_QUALITY.savedValue().name());
    }

    /** The longest side a photo being prepared may keep (#37). */
    static UploadChoiceRow uploadPhotoSizeRow(Context context) {
        app.hushgram.extension.instagram.stories.UploadPhotoSize[] sizes = app.hushgram.extension.instagram.stories.UploadPhotoSize.values();
        CharSequence[] entries = new CharSequence[sizes.length];
        CharSequence[] values = new CharSequence[sizes.length];
        for (int i = 0; i < sizes.length; i++) {
            entries[i] = sizes[i].edge == 0 ? L10n.t("Instagram's own") : sizes[i].edge + " px";
            values[i] = sizes[i].name();
        }
        return uploadChoiceRow(context, Settings.UPLOAD_PHOTO_SIZE.key, L10n.t("Photo size"), entries, values,
                Settings.UPLOAD_PHOTO_SIZE.savedValue().name());
    }

    private static UploadChoiceRow uploadChoiceRow(Context context, String key, String title, CharSequence[] entries, CharSequence[] values, String value) {
        UploadChoiceRow row = new UploadChoiceRow(context);
        row.setKey(key);
        row.setTitle(title);
        row.setDialogTitle(title);
        row.setNegativeButtonText(L10n.t("Cancel"));
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(value);
        row.setSummary(row.getEntry());
        return row;
    }

    /** A plain choice row for the upload quality settings. Its summary is the chosen entry. */
    static final class UploadChoiceRow extends ListPreference {
        UploadChoiceRow(Context context) {
            super(context);
        }

        /**
         * The chosen entry as written. ListPreference's own summary runs through String.format, and
         * a Photo quality entry such as "100%" ends in a bare %, which threw and kept the whole page
         * from opening once a percent was picked.
         */
        @Override
        public CharSequence getSummary() {
            CharSequence entry = getEntry();
            return entry != null ? entry : getValue();
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        /** Its list takes the screen's colours, as the other rows' dialogs do. */
        @Override
        protected void showDialog(Bundle state) {
            super.showDialog(state);
            if (getDialog() instanceof AlertDialog) ScreenColors.dialog((AlertDialog) getDialog());
        }
    }

    /** What the list calls [scope]. */
    static String tapToPlayScopeLabel(TapToPlayScope scope) {
        switch (scope) {
            case OUTSIDE_REELS:
                return L10n.t("Everywhere but Reels");
            case ONLY_REELS:
                return L10n.t("Only in Reels");
            case OUTSIDE_EXPLORE:
                return L10n.t("Everywhere but Explore");
            case ONLY_EXPLORE:
                return L10n.t("Only in Explore");
            case REELS_AND_EXPLORE:
                return L10n.t("Reels and Explore");
            case OUTSIDE_REELS_AND_EXPLORE:
                return L10n.t("Everywhere but Reels and Explore");
            default:
                return L10n.t("Everywhere");
        }
    }

    /** Burn-in guard on the Reels screen. Its summary says what the choice does. */
    static BurnInGuardRow burnInGuardRow(Context context) {
        BurnInGuardRow row = new BurnInGuardRow(context);
        row.setKey(Settings.BURN_IN_GUARD.key);
        row.setTitle(L10n.t("Burn-in guard"));
        row.setDialogTitle(L10n.t("Burn-in guard"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        BurnInMode[] modes = BurnInMode.values();
        CharSequence[] entries = new CharSequence[modes.length];
        CharSequence[] values = new CharSequence[modes.length];
        for (int i = 0; i < modes.length; i++) {
            entries[i] = burnInLabel(modes[i]);
            values[i] = modes[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.BURN_IN_GUARD.savedValue().name());
        return row;
    }

    /** What the list calls [mode]. */
    static String burnInLabel(BurnInMode mode) {
        switch (mode) {
            case DIM:
                return L10n.t("Dim when idle");
            case DIM_AND_SHIFT:
                return L10n.t("Dim when idle and shift");
            default:
                return L10n.t("Off");
        }
    }

    /** How long Burn-in guard waits before it dims (#162). Its summary says the choice and what counts as a touch. */
    static BurnInWaitRow burnInWaitRow(Context context) {
        BurnInWaitRow row = new BurnInWaitRow(context);
        row.setKey(Settings.BURN_IN_WAIT.key);
        row.setTitle(L10n.t("Dim after"));
        row.setDialogTitle(L10n.t("Dim after"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        BurnInWait[] waits = BurnInWait.values();
        CharSequence[] entries = new CharSequence[waits.length];
        CharSequence[] values = new CharSequence[waits.length];
        for (int i = 0; i < waits.length; i++) {
            entries[i] = burnInWaitLabel(waits[i]);
            values[i] = waits[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.BURN_IN_WAIT.savedValue().name());
        return row;
    }

    /** Scroll break (#297): how long the Home, Reels and Explore tabs stay open before a break. Its summary says the choice. */
    static ScrollBreakRow scrollBreakRow(Context context) {
        ScrollBreakRow row = new ScrollBreakRow(context);
        row.setKey(Settings.SCROLL_BREAK.key);
        row.setTitle(L10n.t("Take a scroll break"));
        row.setDialogTitle(L10n.t("Take a scroll break"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        ScrollBreakTime[] times = ScrollBreakTime.values();
        CharSequence[] entries = new CharSequence[times.length];
        CharSequence[] values = new CharSequence[times.length];
        for (int i = 0; i < times.length; i++) {
            entries[i] = scrollBreakLabel(times[i]);
            values[i] = times[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.SCROLL_BREAK.savedValue().name());
        return row;
    }

    /** What the list calls [time]. */
    static String scrollBreakLabel(ScrollBreakTime time) {
        return time == ScrollBreakTime.OFF ? L10n.t("Off") : L10n.f("After %1$d minutes", time.minutes);
    }

    /** How long the scroll break lasts, from a slider under Take a scroll break (#297). */
    static SliderRow scrollBreakLengthRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.SCROLL_BREAK_LENGTH, 5, L10n.t("%1$d minutes"));
        row.setTitle(L10n.t("Break length"));
        row.setText(String.valueOf(Settings.SCROLL_BREAK_LENGTH.savedValue()));
        return row;
    }

    /** The most time a day on the Home, Reels and Explore tabs, from a slider under Break length. 0 is no limit. */
    static SliderRow scrollBreakDailyRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.SCROLL_BREAK_DAILY, 15, L10n.t("%1$d minutes a day"));
        row.zero = L10n.t("No daily limit");
        row.setTitle(L10n.t("Daily limit"));
        row.setText(String.valueOf(Settings.SCROLL_BREAK_DAILY.savedValue()));
        return row;
    }

    /** The home screen icon (#284). Its summary says the choice. */
    static AppIconRow appIconRow(Context context) {
        AppIconRow row = new AppIconRow(context);
        row.setKey(Settings.APP_ICON.key);
        row.setTitle(L10n.t("App icon"));
        row.setDialogTitle(L10n.t("App icon"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        AppIconChoice[] icons = AppIconChoice.values();
        CharSequence[] entries = new CharSequence[icons.length];
        CharSequence[] values = new CharSequence[icons.length];
        for (int i = 0; i < icons.length; i++) {
            entries[i] = appIconLabel(icons[i]);
            values[i] = icons[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.APP_ICON.savedValue().name());
        return row;
    }

    /**
     * Settings language (#947): the language Instagram runs in first, then English and every table,
     * each named in itself, so the way back reads whatever was picked. A pick owes a restart.
     */
    static SettingsLanguageRow settingsLanguageRow(Context context) {
        SettingsLanguageRow row = new SettingsLanguageRow(context);
        row.setKey(BaseSettings.SETTINGS_LANGUAGE.key);
        row.setTitle(L10n.t("Settings language"));
        row.setDialogTitle(L10n.t("Settings language"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        List<String> tags = L10nLanguages.tags();
        CharSequence[] entries = new CharSequence[tags.size() + 1];
        CharSequence[] values = new CharSequence[tags.size() + 1];
        entries[0] = L10n.t("Same as Instagram");
        values[0] = "";
        for (int i = 0; i < tags.size(); i++) {
            // Each language's own name, never translated, so it reads the same way round in any layout.
            entries[i + 1] = L10n.isolate(L10nLanguages.name(tags.get(i)));
            values[i + 1] = tags.get(i);
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(BaseSettings.SETTINGS_LANGUAGE.savedValue());
        return row;
    }

    /** What a single tap on a reel does. Its summary says what the choice does. */
    static ReelTapChoiceRow reelTapChoiceRow(Context context) {
        ReelTapChoiceRow row = new ReelTapChoiceRow(context);
        row.setKey(Settings.REEL_TAP_CHOICE.key);
        row.setTitle(L10n.t("A tap on a reel"));
        row.setDialogTitle(L10n.t("A tap on a reel"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        ReelTapChoice[] choices = ReelTapChoice.values();
        CharSequence[] entries = new CharSequence[choices.length];
        CharSequence[] values = new CharSequence[choices.length];
        for (int i = 0; i < choices.length; i++) {
            entries[i] = reelTapChoiceLabel(choices[i]);
            values[i] = choices[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.REEL_TAP_CHOICE.savedValue().name());
        return row;
    }

    /** What the list calls [choice]. */
    static String reelTapChoiceLabel(ReelTapChoice choice) {
        switch (choice) {
            case PAUSE:
                return L10n.t("Pause");
            case MUTE:
                return L10n.t("Mute");
            case KEEP_PLAYING:
                return L10n.t("Keep playing");
            default:
                return L10n.t("Instagram's default");
        }
    }

    /** The tick the glass tab bar plays. Its summary is the entry chosen, so there are no sentences to keep in step. */
    static HapticStyleRow hapticStyleRow(Context context) {
        HapticStyleRow row = new HapticStyleRow(context);
        row.setKey(Settings.GLASS_TAB_BAR_HAPTIC_STYLE.key);
        row.setTitle(L10n.t("Haptic style"));
        row.setDialogTitle(L10n.t("Haptic style"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        HapticStyle[] styles = HapticStyle.values();
        CharSequence[] entries = new CharSequence[styles.length];
        CharSequence[] values = new CharSequence[styles.length];
        for (int i = 0; i < styles.length; i++) {
            entries[i] = hapticStyleLabel(styles[i]);
            values[i] = styles[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.GLASS_TAB_BAR_HAPTIC_STYLE.savedValue().name());
        return row;
    }

    /** How hard the glass tab bar's tick is, from a slider in percent of its style's own tick (#640). */
    static SliderRow hapticStrengthRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH, 25, L10n.t("%1$d%%"));
        row.setTitle(L10n.t("Haptic strength"));
        row.setText(String.valueOf(Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH.savedValue()));
        return row;
    }

    /** How loud the glass tab bar's click is, from a slider in percent (#640). */
    static SliderRow tapSoundVolumeRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME, 10, L10n.t("%1$d%%"));
        row.setTitle(L10n.t("Tap sound volume"));
        row.setText(String.valueOf(Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME.savedValue()));
        return row;
    }

    /** How far a double tap moves a feed video, from a slider in seconds under Double tap to skip on feed videos (#645). */
    static SliderRow feedSkipLengthRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.FEED_DOUBLE_TAP_SKIP_SECONDS, 5, L10n.t("%1$d seconds"));
        row.setTitle(L10n.t("Skip length"));
        row.setText(String.valueOf(Settings.FEED_DOUBLE_TAP_SKIP_SECONDS.savedValue()));
        return row;
    }

    /** How many days old a post in Home can be, from a slider under Hide older posts (#1047). */
    static SliderRow homePostAgeRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.HOME_POST_MAX_DAYS, 1, L10n.t("%1$d days"));
        row.setTitle(L10n.t("Oldest post"));
        row.setText(String.valueOf(Settings.HOME_POST_MAX_DAYS.savedValue()));
        return row;
    }

    /** How long a photo or carousel stays before Home moves on, from a slider in seconds under Auto scroll in Home (#660). */
    static SliderRow feedAutoScrollTimeRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.FEED_AUTO_SCROLL_SECONDS, 1, L10n.t("%1$d seconds"));
        row.setTitle(L10n.t("Time on each post"));
        row.setText(String.valueOf(Settings.FEED_AUTO_SCROLL_SECONDS.savedValue()));
        return row;
    }

    /** How far a double tap moves a reel, from a slider in seconds under Double tap to skip (#645). */
    static SliderRow reelSkipLengthRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.DOUBLE_TAP_SKIP_REELS_SECONDS, 5, L10n.t("%1$d seconds"));
        row.setTitle(L10n.t("Skip length"));
        row.setText(String.valueOf(Settings.DOUBLE_TAP_SKIP_REELS_SECONDS.savedValue()));
        return row;
    }

    /** How far the seek bar keeps above the gesture line, from a slider in dp under Seek bar right above the gesture line (#956). */
    static SliderRow reelSeekGapRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.REEL_SEEK_GESTURE_GAP, 2, L10n.t("%1$d dp"));
        row.setTitle(L10n.t("Gap above the gesture line"));
        row.setText(String.valueOf(Settings.REEL_SEEK_GESTURE_GAP.savedValue()));
        return row;
    }

    /** How much lower the reel buttons in a row sit, from a slider in dp under Reel buttons in a row (#1157). */
    static SliderRow reelRowLowerRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.REEL_ROW_LOWER, 2, L10n.t("%1$d dp"));
        row.setTitle(L10n.t("Lower the button row"));
        row.setText(String.valueOf(Settings.REEL_ROW_LOWER.savedValue()));
        return row;
    }

    /** How far a reel and its buttons keep above the tab bar, from a slider in dp, Space above the tab bar (#1092). */
    static SliderRow reelTabBarGapRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.REEL_TAB_BAR_GAP, 2, L10n.t("%1$d dp"));
        row.setTitle(L10n.t("Space above the tab bar"));
        row.setText(String.valueOf(Settings.REEL_TAB_BAR_GAP.savedValue()));
        return row;
    }

    /** How far a double tap moves a video story, from a slider in seconds under Double tap to skip on stories (#887). */
    static SliderRow storySkipLengthRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.STORY_DOUBLE_TAP_SKIP_SECONDS, 1, L10n.t("%1$d seconds"));
        row.setTitle(L10n.t("Skip length"));
        row.setText(String.valueOf(Settings.STORY_DOUBLE_TAP_SKIP_SECONDS.savedValue()));
        return row;
    }

    /** How far the glass tab bar blurs what's behind it, from a slider in dp (#289, #391). */
    static SliderRow glassBlurRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.GLASS_TAB_BAR_BLUR_RADIUS, 1, L10n.t("%1$d dp"));
        row.setTitle(L10n.t("Blur strength"));
        row.setText(String.valueOf(Settings.GLASS_TAB_BAR_BLUR_RADIUS.savedValue()));
        return row;
    }

    /** How strong the glass tab bar's tint is, from a slider in percent of the bar's own look (#391). */
    static SliderRow glassOpacityRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.GLASS_TAB_BAR_OPACITY, 5, L10n.t("%1$d%%"));
        row.setTitle(L10n.t("Tint intensity"));
        row.setText(String.valueOf(Settings.GLASS_TAB_BAR_OPACITY.savedValue()));
        return row;
    }

    /**
     * The color the glass tab bar's pill is tinted (#875): Instagram's own, light, dark, AMOLED black (frosted white in
     * Instagram's light theme, #1001), the phone's Material You accent, or a custom color typed in the row under it.
     * Its values are the tints' own names.
     */
    static GlassTintRow glassTintRow(Context context) {
        GlassTintRow row = new GlassTintRow(context, new String[] {
                L10n.t("The glass takes Instagram's own colors, dark or light with its theme."),
                L10n.t("Frosted white glass whatever Instagram's theme, with the tab icons dark on it."),
                L10n.t("Dark gray glass whatever Instagram's theme, with the tab icons white on it."),
                L10n.t("A black pill with no sheen, for AMOLED screens. In Instagram's light theme it turns frosted white. "
                        + "A lower Tint intensity lets what's behind it show through."),
                L10n.t("The glass takes the accent color Android picks from your wallpaper. Android 12 and newer. "
                        + "Older phones keep Instagram's colors."),
                L10n.t("The glass takes the color you type under Custom tint color."),
        });
        fill(row, Settings.GLASS_TAB_BAR_TINT, GlassTint.values(), new String[] {
                L10n.t("Instagram's colors"),
                L10n.t("Light"),
                L10n.t("Dark"),
                L10n.t("AMOLED black"),
                L10n.t("Material You"),
                L10n.t("Custom"),
        }, L10n.t("Tint color"));
        return row;
    }

    /**
     * The color typed for Custom under Tint color (#875), saved as #RRGGBB. What isn't a color is refused under
     * the field. Saving one picks Custom in the Tint color list too, so it takes one step. Saving the field
     * blank takes the color back to none typed and leaves Tint color's pick alone.
     */
    static GlassTintCustomRow glassTintCustomRow(Context context) {
        GlassTintCustomRow row = new GlassTintCustomRow(context);
        row.setTitle(L10n.t("Custom tint color"));
        row.setDialogTitle(L10n.t("Custom tint color"));
        row.setDialogMessage(L10n.t("A color as six hex digits, like #4A6B82. Saving it picks Custom under Tint color."));
        row.setOnPreferenceChangeListener((preference, typed) -> {
            String text = typed == null ? "" : typed.toString();
            if (text.trim().isEmpty()) return true;
            if (CustomAccent.normalize(text) == null) return false;
            Preference tint = preference.getPreferenceManager() == null ? null
                    : preference.getPreferenceManager().findPreference(Settings.GLASS_TAB_BAR_TINT.key);
            if (tint instanceof GlassTintRow) ((GlassTintRow) tint).setValue(GlassTint.CUSTOM.name());
            else Settings.GLASS_TAB_BAR_TINT.save(GlassTint.CUSTOM);
            return true;
        });
        return row;
    }

    /** How strong the tint of a chat's glass top bar or message bar is, from a slider in percent of its own look (#688). */
    static SliderRow chatGlassTintRow(Context context, IntegerSetting setting, String title) {
        SliderRow row = new SliderRow(context, setting, 5, L10n.t("%1$d%%"));
        row.setTitle(title);
        row.setText(String.valueOf(setting.savedValue()));
        return row;
    }

    /** How dark the shadows of a post shared to your story are, from a slider in percent of the iOS look (#968). */
    static SliderRow sharedPostShadowRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.IOS_SHARED_POST_SHADOW, 10, L10n.t("%1$d%%"));
        row.setTitle(L10n.t("Shadow strength"));
        row.setText(String.valueOf(Settings.IOS_SHARED_POST_SHADOW.savedValue()));
        return row;
    }

    /** How big the name on a post shared to your story is, from a slider in percent of the iOS look's size (#1284). */
    static SliderRow sharedPostNameSizeRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.IOS_SHARED_POST_NAME_SIZE, 5, L10n.t("%1$d%%"));
        row.setTitle(L10n.t("Name size"));
        row.setText(String.valueOf(Settings.IOS_SHARED_POST_NAME_SIZE.savedValue()));
        return row;
    }

    /** How hard the pill bends what's behind its edge, liquid or not, from a slider in percent of the standard bend (#391). */
    static SliderRow glassRefractRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.GLASS_TAB_BAR_REFRACT_STRENGTH, 10, L10n.t("%1$d%%"));
        row.setTitle(L10n.t("Refraction intensity"));
        row.setText(String.valueOf(Settings.GLASS_TAB_BAR_REFRACT_STRENGTH.savedValue()));
        return row;
    }

    /** How strong the colors behind the glass come through, from a slider in percent (#875). */
    static SliderRow glassSaturationRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.GLASS_TAB_BAR_SATURATION, 10, L10n.t("%1$d%%"));
        row.setTitle(L10n.t("Color saturation"));
        row.setText(String.valueOf(Settings.GLASS_TAB_BAR_SATURATION.savedValue()));
        return row;
    }

    /** How much room the pill leaves at the screen's sides, from a slider in percent of the room it always had (#875). */
    static SliderRow glassSideMarginRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.GLASS_TAB_BAR_SIDE_MARGIN, 10, L10n.t("%1$d%%"));
        row.setTitle(L10n.t("Side margin"));
        row.setText(String.valueOf(Settings.GLASS_TAB_BAR_SIDE_MARGIN.savedValue()));
        return row;
    }

    /** The order a profile's loaded posts and reels show in (#1096). Its values are the orders' own names. */
    static ChoiceRow<LoadedOrder> loadedOrderRow(Context context) {
        ChoiceRow<LoadedOrder> row = new ChoiceRow<>(context, Settings.PROFILE_LOADED_ORDER,
                LoadedOrder.values(), new String[] {
                        L10n.t("A profile's posts and reels show in Instagram's own order."),
                        L10n.t("A profile's loaded posts and reels show oldest first. Scroll down to load more."),
                        L10n.t("A profile's loaded posts and reels show the most liked first. Scroll down to load more."),
                        L10n.t("A profile's loaded posts and reels show the most commented first. Scroll down to load more."),
                }, null);
        fill(row, Settings.PROFILE_LOADED_ORDER, LoadedOrder.values(), new String[] {
                L10n.t("Instagram's order"),
                L10n.t("Oldest first"),
                L10n.t("Most liked"),
                L10n.t("Most commented"),
        }, L10n.t("Order of loaded posts on profiles"));
        return row;
    }

    /**
     * Where Favorite comment GIFs puts a GIF you add (#1136). Its values are the places' own names.
     * Instagram's favorites are on Meta's servers, so the row carries the red mark.
     */
    static ChoiceRow<app.hushgram.extension.instagram.comment.FavoriteGifPlace> favoriteGifPlaceRow(Context context) {
        app.hushgram.extension.instagram.comment.FavoriteGifPlace[] places =
                app.hushgram.extension.instagram.comment.FavoriteGifPlace.values();
        ChoiceRow<app.hushgram.extension.instagram.comment.FavoriteGifPlace> row = new ChoiceRow<>(context,
                Settings.FAVORITE_GIFS_PLACE, places, new String[] {
                        L10n.t("A GIF you add stays in HushGram's list on your phone."),
                        L10n.t("A GIF you add also goes to the favorites in Instagram's GIF picker, saved the way Instagram saves a GIF from a chat. Taking it off HushGram's list leaves it there."),
                }, L10n.t("Turn on Favorite comment GIFs to use this choice."));
        fill(row, Settings.FAVORITE_GIFS_PLACE, places, new String[] {
                L10n.t("HushGram's list"),
                L10n.t("HushGram's list and Instagram's"),
        }, L10n.t("Where favorite GIFs go"));
        return row;
    }

    /** Where the pill sits across the screen (#1133). Its values are the places' own names. */
    static ChoiceRow<GlassPillSide> glassPillSideRow(Context context) {
        ChoiceRow<GlassPillSide> row = new ChoiceRow<>(context, Settings.GLASS_TAB_BAR_PILL_SIDE,
                GlassPillSide.values(), new String[] {
                        L10n.t("The pill sits in the middle of the screen, as it always has."),
                        L10n.t("The pill sits against the left side, with the room from Side margin on its right. Raise Side margin to make the pill narrower."),
                        L10n.t("The pill sits against the right side, with the room from Side margin on its left. Raise Side margin to make the pill narrower."),
                }, null);
        fill(row, Settings.GLASS_TAB_BAR_PILL_SIDE, GlassPillSide.values(), new String[] {
                L10n.t("Middle"),
                L10n.t("Left"),
                L10n.t("Right"),
        }, L10n.t("Pill position"));
        return row;
    }

    /** How many reels play before Stop after a set number of reels stops the swiping, from a slider (#405). */
    static SliderRow reelCapCountRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.REEL_CAP_COUNT, 5, L10n.t("%1$d reels"));
        row.setTitle(L10n.t("Reels before swiping stops"));
        row.setText(String.valueOf(Settings.REEL_CAP_COUNT.savedValue()));
        return row;
    }

    /** How long Instagram stays in the background before the swiping comes back, from a slider (#405). */
    static SliderRow reelCapBreakRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.REEL_CAP_BREAK, 5, L10n.t("%1$d minutes in the background"));
        row.setTitle(L10n.t("Time away before swiping comes back"));
        row.setText(String.valueOf(Settings.REEL_CAP_BREAK.savedValue()));
        return row;
    }

    /** How big Instagram's text draws, from a slider in percent of the phone's own text size (#682). */
    static SliderRow textSizeRow(Context context) {
        SliderRow row = new SliderRow(context, Settings.TEXT_SIZE, 5, L10n.t("%1$d%%"));
        row.setTitle(L10n.t("Text size"));
        row.setText(String.valueOf(Settings.TEXT_SIZE.savedValue()));
        return row;
    }

    /** What the list calls [choice]. */
    static String fontLabel(FontChoice choice) {
        switch (choice) {
            case SYSTEM:
                return L10n.t("Your phone's font");
            case FILE:
                return L10n.t("A font file");
            default:
                return L10n.t("Instagram's font");
        }
    }

    /**
     * The color Instagram's blue turns into. Its summary is the color chosen. Material You is offered
     * on Android 12 and newer, which have a wallpaper palette.
     */
    static AccentHueRow accentHueRow(Context context) {
        AccentHueRow row = new AccentHueRow(context);
        row.setKey(Settings.ACCENT_HUE.key);
        row.setTitle(L10n.t("Color"));
        row.setDialogTitle(L10n.t("Accent color"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        List<AccentHue> hues = new ArrayList<>(Arrays.asList(AccentHue.values()));
        CharSequence[] entries = new CharSequence[hues.size()];
        CharSequence[] values = new CharSequence[hues.size()];
        for (int i = 0; i < hues.size(); i++) {
            // Material You stays in the list on Android 11 and older, greyed out with its reason.
            entries[i] = hues.get(i) == AccentHue.WALLPAPER && !MaterialYou.available()
                    ? L10n.t("Material You needs Android 12 or newer, so Instagram's blue stays.")
                    : accentHueLabel(hues.get(i));
            values[i] = hues.get(i).name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.ACCENT_HUE.savedValue().name());
        return row;
    }

    /**
     * The color typed for Custom (#520), saved as #RRGGBB. What isn't a color is refused under the
     * field. Saving one picks Custom in the Color list too, so it takes one step. Saving the field
     * blank takes the color back to none typed and leaves the Color list's pick alone.
     */
    static AccentCustomRow accentCustomRow(Context context) {
        AccentCustomRow row = new AccentCustomRow(context);
        row.setKey(Settings.ACCENT_CUSTOM.key);
        row.setTitle(L10n.t("Custom color"));
        row.setDialogTitle(L10n.t("Custom color"));
        row.setDialogMessage(L10n.t("A color as six hex digits, like #4A6B82. HushGram makes it darker or "
                + "lighter where text needs it. Restart Instagram to see it."));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setSingleLine(true);
        field.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        field.setTextDirection(View.TEXT_DIRECTION_LTR);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        field.setHint("#4A6B82");
        row.setText(Settings.ACCENT_CUSTOM.savedValue());
        row.setOnPreferenceChangeListener((preference, typed) -> {
            String text = typed == null ? "" : typed.toString();
            if (text.trim().isEmpty()) return true;
            String color = CustomAccent.normalize(text);
            if (color == null) return false;
            Preference hue = preference.getPreferenceManager() == null ? null
                    : preference.getPreferenceManager().findPreference(Settings.ACCENT_HUE.key);
            if (hue instanceof AccentHueRow) ((AccentHueRow) hue).setValue(AccentHue.CUSTOM.name());
            else Settings.ACCENT_HUE.save(AccentHue.CUSTOM);
            return true;
        });
        return row;
    }

    /**
     * A color typed for a part of the theme (#1223): Text color, Link color or Divider color, saved as
     * #RRGGBB or empty. What isn't a color is refused under the field, and a blank one takes the part
     * back to none. Its summary is the color saved, or [none].
     */
    static AccentPartRow accentPartRow(Context context, StringSetting setting, String title, String message, String none) {
        AccentPartRow row = new AccentPartRow(context, setting, none);
        row.setTitle(title);
        row.setDialogTitle(title);
        row.setDialogMessage(message);
        return row;
    }

    /** How tall the glass tab bar's pill is. Its summary is the step chosen. */
    static GlassHeightRow glassHeightRow(Context context) {
        GlassHeightRow row = new GlassHeightRow(context);
        row.setKey(Settings.GLASS_TAB_BAR_HEIGHT.key);
        row.setTitle(L10n.t("Tab bar height"));
        row.setDialogTitle(L10n.t("Tab bar height"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        GlassHeight[] steps = GlassHeight.values();
        CharSequence[] entries = new CharSequence[steps.length];
        CharSequence[] values = new CharSequence[steps.length];
        for (int i = 0; i < steps.length; i++) {
            entries[i] = glassHeightLabel(steps[i]);
            values[i] = steps[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.GLASS_TAB_BAR_HEIGHT.savedValue().name());
        return row;
    }

    /** How round the glass tab bar's pill is (#144). Its summary is the step chosen. */
    static GlassCornersRow glassCornersRow(Context context) {
        GlassCornersRow row = new GlassCornersRow(context);
        row.setKey(Settings.GLASS_TAB_BAR_CORNERS.key);
        row.setTitle(L10n.t("Tab bar corners"));
        row.setDialogTitle(L10n.t("Tab bar corners"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        GlassCorners[] steps = GlassCorners.values();
        CharSequence[] entries = new CharSequence[steps.length];
        CharSequence[] values = new CharSequence[steps.length];
        for (int i = 0; i < steps.length; i++) {
            entries[i] = glassCornersLabel(steps[i]);
            values[i] = steps[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.GLASS_TAB_BAR_CORNERS.savedValue().name());
        return row;
    }

    /** How big the tab bar's icons are drawn (#541). Its summary says what the choice does. */
    static TabIconSizeRow tabIconSizeRow(Context context) {
        TabIconSizeRow row = new TabIconSizeRow(context);
        row.setKey(Settings.TAB_ICON_SIZE.key);
        row.setTitle(L10n.t("Tab icon size"));
        row.setDialogTitle(L10n.t("Tab icon size"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        TabIconSize[] sizes = TabIconSize.values();
        CharSequence[] entries = new CharSequence[sizes.length];
        CharSequence[] values = new CharSequence[sizes.length];
        for (int i = 0; i < sizes.length; i++) {
            entries[i] = tabIconSizeLabel(sizes[i]);
            values[i] = sizes[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.TAB_ICON_SIZE.savedValue().name());
        return row;
    }

    /** What the list calls [size]: its share in Instagram's language's percent format, or Instagram's size. */
    static String tabIconSizeLabel(TabIconSize size) {
        if (size == TabIconSize.INSTAGRAM) return L10n.t("Instagram's size");
        return NumberFormat.getPercentInstance(L10n.locale()).format(size.percent() / 100.0);
    }

    /** How much room a floating glass pill leaves under itself. Its summary is the step chosen. */
    static GlassLiftRow glassLiftRow(Context context) {
        GlassLiftRow row = new GlassLiftRow(context);
        row.setKey(Settings.GLASS_TAB_BAR_LIFT.key);
        row.setTitle(L10n.t("Space under the tab bar"));
        row.setDialogTitle(L10n.t("Space under the tab bar"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        GlassLift[] steps = GlassLift.values();
        CharSequence[] entries = new CharSequence[steps.length];
        CharSequence[] values = new CharSequence[steps.length];
        for (int i = 0; i < steps.length; i++) {
            entries[i] = glassLiftLabel(steps[i]);
            values[i] = steps[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.GLASS_TAB_BAR_LIFT.savedValue().name());
        return row;
    }

    /** How long a reel plays untouched before the glass tab bar slides away (#170). Its summary says what the choice does. */
    static GlassReelsHideRow glassReelsHideRow(Context context) {
        GlassReelsHideRow row = new GlassReelsHideRow(context);
        row.setKey(Settings.GLASS_TAB_BAR_REELS_HIDE.key);
        row.setTitle(L10n.t("Hide the tab bar on Reels"));
        row.setDialogTitle(L10n.t("Hide the tab bar on Reels"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        GlassReelsHide[] delays = GlassReelsHide.values();
        CharSequence[] entries = new CharSequence[delays.length];
        CharSequence[] values = new CharSequence[delays.length];
        for (int i = 0; i < delays.length; i++) {
            entries[i] = glassReelsHideLabel(delays[i]);
            values[i] = delays[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.GLASS_TAB_BAR_REELS_HIDE.savedValue().name());
        return row;
    }

    /** What the list calls [delay]. */
    static String glassReelsHideLabel(GlassReelsHide delay) {
        return delay == GlassReelsHide.NEVER ? L10n.t("Never") : L10n.f("After %1$d seconds", delay.millis / 1000);
    }

    /** The Download icon beside a reel (#178), under Downloads next to the feed post one. */
    static SwitchPreference reelDownloadButtonRow(Context context) {
        return toggle(context, Settings.REEL_DOWNLOAD_BUTTON, L10n.t("Download button on reels"),
                L10n.t("Puts a download icon under Save beside a reel, so one tap saves it the way Download in its "
                        + "menu does. Press and hold it to pick the reel, its cover or its sound. Needs Download on "
                        + "reels."));
    }

    /** Whether a tap on that icon asks what to save first (#524), right under it. */
    static SwitchPreference reelDownloadAsksRow(Context context) {
        return toggle(context, Settings.REEL_DOWNLOAD_BUTTON_ASKS, L10n.t("Ask what to save"),
                L10n.t("A tap on the download icon beside a reel lets you pick the reel, its cover or its sound, "
                        + "whichever it has."));
    }

    /** How many fingers Hold to download waits for. Its summary is the count chosen. */
    static HoldFingersRow holdFingersRow(Context context) {
        HoldFingersRow row = new HoldFingersRow(context);
        row.setKey(Settings.HOLD_FINGERS.key);
        row.setTitle(L10n.t("Fingers"));
        row.setDialogTitle(L10n.t("Fingers"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        HoldFingers[] counts = HoldFingers.values();
        CharSequence[] entries = new CharSequence[counts.length];
        CharSequence[] values = new CharSequence[counts.length];
        for (int i = 0; i < counts.length; i++) {
            entries[i] = holdFingersLabel(counts[i]);
            values[i] = counts[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.HOLD_FINGERS.savedValue().name());
        return row;
    }

    /** How round Rounded corners on posts and on Reels cut their corners. Its summary is the size chosen. */
    static CornerSizeRow cornerSizeRow(Context context) {
        CornerSizeRow row = new CornerSizeRow(context);
        row.setKey(Settings.ROUNDED_CORNER_SIZE.key);
        row.setTitle(L10n.t("Corner size"));
        row.setDialogTitle(L10n.t("Corner size"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        CornerSize[] sizes = CornerSize.values();
        CharSequence[] entries = new CharSequence[sizes.length];
        CharSequence[] values = new CharSequence[sizes.length];
        for (int i = 0; i < sizes.length; i++) {
            entries[i] = cornerSizeLabel(sizes[i]);
            values[i] = sizes[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.ROUNDED_CORNER_SIZE.savedValue().name());
        return row;
    }

    /** How far Ambient light's glow reaches. Its summary is the choice. */
    static AmbientSpreadRow ambientSpreadRow(Context context) {
        AmbientSpreadRow row = new AmbientSpreadRow(context);
        row.setKey(Settings.AMBIENT_LIGHT_SPREAD.key);
        row.setTitle(L10n.t("Glow spread"));
        row.setDialogTitle(L10n.t("Glow spread"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        AmbientSpread[] choices = AmbientSpread.values();
        CharSequence[] entries = new CharSequence[choices.length];
        CharSequence[] values = new CharSequence[choices.length];
        for (int i = 0; i < choices.length; i++) {
            entries[i] = ambientSpreadLabel(choices[i]);
            values[i] = choices[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.AMBIENT_LIGHT_SPREAD.savedValue().name());
        return row;
    }

    /** How quickly Ambient light's glow follows a video. Its summary is the choice. */
    static AmbientSpeedRow ambientSpeedRow(Context context) {
        AmbientSpeedRow row = new AmbientSpeedRow(context);
        row.setKey(Settings.AMBIENT_LIGHT_SPEED.key);
        row.setTitle(L10n.t("Glow speed"));
        row.setDialogTitle(L10n.t("Glow speed"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        AmbientSpeed[] choices = AmbientSpeed.values();
        CharSequence[] entries = new CharSequence[choices.length];
        CharSequence[] values = new CharSequence[choices.length];
        for (int i = 0; i < choices.length; i++) {
            entries[i] = ambientSpeedLabel(choices[i]);
            values[i] = choices[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.AMBIENT_LIGHT_SPEED.savedValue().name());
        return row;
    }

    /** How much thicker Thicker story progress bar draws the bar. Its summary is the choice. */
    static StoryBarRow storyBarRow(Context context) {
        StoryBarRow row = new StoryBarRow(context);
        row.setKey(Settings.STORY_BAR_THICKNESS.key);
        row.setTitle(L10n.t("Thickness"));
        row.setDialogTitle(L10n.t("Thickness"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        StoryBarThickness[] choices = StoryBarThickness.values();
        CharSequence[] entries = new CharSequence[choices.length];
        CharSequence[] values = new CharSequence[choices.length];
        for (int i = 0; i < choices.length; i++) {
            entries[i] = storyBarLabel(choices[i]);
            values[i] = choices[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.STORY_BAR_THICKNESS.savedValue().name());
        return row;
    }

    /** Which stories Filter the Stories tray by verified accounts keeps (#340). Its summary is the choice. */
    static TrayBadgeRow trayBadgeRow(Context context) {
        TrayBadgeRow row = new TrayBadgeRow(context);
        row.setKey(Settings.TRAY_BADGE.key);
        row.setTitle(L10n.t("Stories to keep"));
        row.setDialogTitle(L10n.t("Stories to keep"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        TrayBadge[] choices = TrayBadge.values();
        CharSequence[] entries = new CharSequence[choices.length];
        CharSequence[] values = new CharSequence[choices.length];
        for (int i = 0; i < choices.length; i++) {
            entries[i] = trayBadgeLabel(choices[i]);
            values[i] = choices[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.TRAY_BADGE.savedValue().name());
        return row;
    }

    /** How long Hold to download's fingers stay down. Its summary is the time chosen. */
    static HoldTimeRow holdTimeRow(Context context) {
        HoldTimeRow row = new HoldTimeRow(context);
        row.setKey(Settings.HOLD_TIME.key);
        row.setTitle(L10n.t("Hold time"));
        row.setDialogTitle(L10n.t("Hold time"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        HoldTime[] times = HoldTime.values();
        CharSequence[] entries = new CharSequence[times.length];
        CharSequence[] values = new CharSequence[times.length];
        for (int i = 0; i < times.length; i++) {
            entries[i] = holdTimeLabel(times[i]);
            values[i] = times[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.HOLD_TIME.savedValue().name());
        return row;
    }

    /** Sets [row] up to choose among [choices], called [labels] in the list, with their own names as its values. */
    static <E extends Enum<E>> void fill(ChoiceRow<E> row, EnumSetting<E> setting, E[] choices, String[] labels, String title) {
        row.setKey(setting.key);
        row.setTitle(title);
        row.setDialogTitle(title);
        row.setNegativeButtonText(L10n.t("Cancel"));
        CharSequence[] values = new CharSequence[choices.length];
        for (int i = 0; i < choices.length; i++) values[i] = choices[i].name();
        row.setEntries(labels);
        row.setEntryValues(values);
        row.setValue(setting.savedValue().name());
    }

    /**
     * The font the Home header's words draw in (#688). Its values are the fonts' own names. Your font
     * is offered only with the Change the font patch in the build, which picks it.
     */
    static ChoiceRow<HeaderText.Font> headerFontRow(Context context, boolean yourFont) {
        HeaderText.Font[] all = HeaderText.Font.values();
        HeaderText.Font[] fonts = yourFont ? all : Arrays.copyOf(all, all.length - 1);
        String[] summaries = {
                L10n.t("The bold font the words have always had."),
                L10n.t("The phone's font at its regular weight."),
                L10n.t("A bold font with serifs, like a newspaper's."),
                L10n.t("Joined-up handwriting."),
                L10n.t("Every letter the same width, like a typewriter."),
                L10n.t("The font picked under Font, in bold. Bold while Instagram's own is picked there."),
        };
        String[] labels = {
                L10n.t("Bold"),
                L10n.t("Regular"),
                L10n.t("Serif"),
                L10n.t("Script"),
                L10n.t("Monospace"),
                L10n.t("Your font"),
        };
        ChoiceRow<HeaderText.Font> row = new ChoiceRow<>(context, Settings.HEADER_TEXT_FONT, fonts, summaries, null);
        fill(row, Settings.HEADER_TEXT_FONT, fonts, Arrays.copyOf(labels, fonts.length), L10n.t("Header text font"));
        return row;
    }

    /**
     * Which of Instagram's like animations the heart plays. Its values are the animations' own names,
     * read from Instagram as the screen is built, and its summary says which one plays.
     */
    static LikeAnimationRow likeAnimationRow(Context context) {
        return likeAnimationRow(context, LikeAnimation.names());
    }

    static LikeAnimationRow likeAnimationRow(Context context, List<String> names) {
        LikeAnimationRow row = new LikeAnimationRow(context);
        row.setKey(Settings.LIKE_ANIMATION.key);
        row.setTitle(L10n.t("Like animation"));
        row.setDialogTitle(L10n.t("Like animation"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        CharSequence[] entries = new CharSequence[names.size()];
        CharSequence[] values = new CharSequence[names.size()];
        for (int i = 0; i < names.size(); i++) {
            entries[i] = LikeAnimation.label(names.get(i));
            values[i] = names.get(i);
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.LIKE_ANIMATION.savedValue());
        return row;
    }

    static FileNameRow fileNameRow(Context context) {
        FileNameRow row = new FileNameRow(context);
        row.setKey(Settings.FILENAME_TEMPLATE.key);
        row.setTitle(L10n.t("Download file name"));
        row.setDialogTitle(L10n.t("Download file name"));
        row.setDialogMessage(L10n.f("%1$s becomes the date and time of the save, %2$s the video's number on "
                        + "Instagram, %3$s who posted it and %4$s the day it was posted. What a save doesn't know is "
                        + "left out, and a name with none of these gets the date added. When the name is already in "
                        + "the folder, the time of the save goes on the end. Invalid characters become underscores. "
                        + "Leave it blank to use the default, %5$s.",
                L10n.isolate(FileNameTemplate.DATE), L10n.isolate(FileNameTemplate.VIDEO_ID),
                L10n.isolate(FileNameTemplate.OWNER), L10n.isolate(FileNameTemplate.POSTED),
                L10n.isolate(FileNameTemplate.DEFAULT)) + " "
                + L10n.f("%1$s is the post's shortcode. Stories and unknown posts leave it out.",
                L10n.isolate(FileNameTemplate.SHORTCODE)) + " "
                + L10n.f("%1$s is the post's caption on one line, shortened to fit, and %2$s is the same without "
                        + "hashtags. A story gives the words Instagram reads in it.",
                L10n.isolate(FileNameTemplate.CAPTION), L10n.isolate(FileNameTemplate.CAPTION_NO_HASHTAGS)) + " "
                + L10n.f("Photos take the name too when it uses %1$s, %2$s, the shortcode or a caption.",
                L10n.isolate(FileNameTemplate.OWNER), L10n.isolate(FileNameTemplate.POSTED)) + " "
                + L10n.f("%1$s is the name the poster's profile shows, or the account name when there's none. "
                        + "Photos take it too.", L10n.isolate(FileNameTemplate.DISPLAY_NAME)));
        row.setPositiveButtonText(L10n.t("Save"));
        // Android's own Cancel follows the activity's language, as the folder row's did.
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setSingleLine(true);
        field.setHint(L10n.t("File name"));
        row.setText(Settings.FILENAME_TEMPLATE.savedValue());
        row.setOnPreferenceChangeListener((preference, typed) -> {
            String raw = typed == null ? "" : typed.toString();
            String clean = FileNameTemplate.sanitize(raw);
            if (clean.equals(raw)) return true;
            // Keeps the clean template in place of what was typed, as the folder row does.
            ((FileNameRow) preference).setText(clean);
            Utils.showToastShort(L10n.f("File name set to %1$s.", L10n.isolate(clean)));
            return false;
        });
        return row;
    }
}
