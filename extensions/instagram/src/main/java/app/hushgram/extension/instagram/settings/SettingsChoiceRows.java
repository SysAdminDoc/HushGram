/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.os.Build;
import android.preference.ListPreference;
import android.view.View;
import android.widget.Button;
import android.widget.ListView;

import androidx.annotation.Nullable;

import java.text.NumberFormat;

import app.hushgram.extension.instagram.direct.LockDelay;
import app.hushgram.extension.instagram.direct.UnlockWith;
import app.hushgram.extension.instagram.media.PlaybackQuality;
import app.hushgram.extension.instagram.media.TapToPlayScope;
import app.hushgram.extension.instagram.feed.AmbientSpeed;
import app.hushgram.extension.instagram.feed.AmbientSpread;
import app.hushgram.extension.instagram.feed.CornerSize;
import app.hushgram.extension.instagram.misc.GlassCorners;
import app.hushgram.extension.instagram.misc.GlassHeight;
import app.hushgram.extension.instagram.misc.GlassLift;
import app.hushgram.extension.instagram.misc.GlassReelsHide;
import app.hushgram.extension.instagram.misc.TabIconSize;
import app.hushgram.extension.instagram.misc.AccentHue;
import app.hushgram.extension.instagram.misc.MaterialYou;
import app.hushgram.extension.instagram.misc.AppIcon;
import app.hushgram.extension.instagram.misc.AppIconChoice;
import app.hushgram.extension.instagram.reels.BurnInMode;
import app.hushgram.extension.instagram.reels.BurnInWait;
import app.hushgram.extension.instagram.reels.ReelTapChoice;
import app.hushgram.extension.instagram.reels.ScrollBreakTime;
import app.hushgram.extension.instagram.feed.HomeSwipe;
import app.hushgram.extension.instagram.download.HoldFingers;
import app.hushgram.extension.shared.L10n;

/**
 * Rows that pick one value: qualities, tap to play, the burn-in guard, history days, scroll breaks,
 * language, the app icon, lock delays, accent hues, glass sizes, holds, corners and ambient light: a layer
 * of {@link HushgramPreferenceFragment}, which extends it through the layers below, so these members are
 * still the fragment's to every caller. Split from the fragment by topic; a member that a layer above uses
 * sits up there with it.
 */
@SuppressWarnings("deprecation")
abstract class SettingsChoiceRows extends SettingsTypedRows {
    /**
     * What a video does with [quality], for the row's summary. The rungs are the ones Instagram
     * offers for each video, so the summary says the video has to offer the quality rather than
     * promise it.
     */
    static String playbackQualitySummary(PlaybackQuality quality) {
        switch (quality) {
            case DATA_SAVER:
                return L10n.t("Videos play at the lowest quality Instagram offers for each.");
            case P480:
            case P720:
            case P1080:
            case P1440:
                return L10n.f("Videos play at the best quality up to %1$s that Instagram offers for each, or the closest above.",
                        L10n.isolate(quality.fileValue));
            case HIGHEST:
                return L10n.t("Videos play at the highest quality Instagram offers for each.");
            default:
                return L10n.t("Instagram picks the quality as each video plays, from your connection.");
        }
    }

    /**
     * What waits for a tap with [scope], for the row's summary. Reels in the feed go with the feed,
     * and a reel opened from Explore goes with Reels (#762).
     */
    static String tapToPlayScopeSummary(TapToPlayScope scope) {
        switch (scope) {
            case OUTSIDE_REELS:
                return L10n.t("Feed videos and stories wait for your tap. Reels play as you swipe to them.");
            case ONLY_REELS:
                return L10n.t("Reels wait for your tap. Feed videos and stories play as Instagram plays them.");
            case OUTSIDE_EXPLORE:
                return L10n.t("Feed videos, reels and stories wait for your tap. Videos in Explore play as Instagram plays them.");
            case ONLY_EXPLORE:
                return L10n.t("Videos in Explore wait for your tap. Feed videos, reels and stories play as Instagram plays them.");
            case REELS_AND_EXPLORE:
                return L10n.t("Reels and videos in Explore wait for your tap. Feed videos and stories play as Instagram plays them.");
            case OUTSIDE_REELS_AND_EXPLORE:
                return L10n.t("Feed videos and stories wait for your tap. Reels and videos in Explore play as Instagram plays them.");
            default:
                return L10n.t("Feed videos, reels and stories all wait for your tap.");
        }
    }

    /** What [mode] does, for the row's summary. */
    static String burnInSummary(BurnInMode mode) {
        switch (mode) {
            case DIM:
                return L10n.t("On the Reels screen, the buttons, caption and bars fade when you leave them alone. "
                        + "Touching one of them brings them back.");
            case DIM_AND_SHIFT:
                return L10n.t("On the Reels screen, the buttons, caption and bars fade when you leave them alone, "
                        + "and the screen moves a step every 2 minutes. Touching one of them brings them back.");
            default:
                return L10n.t("Off. It can fade a reel's buttons while the screen sits untouched, so they don't burn into "
                        + "an OLED screen.");
        }
    }

    /** What the list calls [wait]. */
    static String burnInWaitLabel(BurnInWait wait) {
        return wait == BurnInWait.AT_ONCE ? L10n.t("At once") : L10n.f("After %1$d seconds", wait.millis / 1000);
    }

    /** [wait], then what doesn't count as a touch, for the row's summary. */
    static String burnInWaitSummary(BurnInWait wait) {
        return burnInWaitLabel(wait) + ". " + L10n.t("Tapping the video, double-tapping it to like, and Save and "
                + "Download don't count as a touch, so the buttons stay faded.");
    }

    /** [time], then what it does for the break length on the slider under it (#297), for the row's summary. */
    static String scrollBreakSummary(ScrollBreakTime time) {
        if (time == ScrollBreakTime.OFF) {
            return L10n.t("Off. It can cover the Home, Reels and Explore tabs for a break after you've spent a "
                    + "while on them.");
        }
        return L10n.f("After %1$d minutes on the Home, Reels and Explore tabs, a break screen covers them for %2$d "
                + "minutes. Messages, your profile and the tab bar still work.", time.minutes,
                Settings.SCROLL_BREAK_LENGTH.savedValue());
    }

    /** What the list calls [icon]. HushGram's own name isn't translated. */
    static String appIconLabel(AppIconChoice icon) {
        switch (icon) {
            case HUSHGRAM: return "HushGram";
            case DARK: return L10n.t("Instagram on black");
            case PLUM: return L10n.t("Instagram on plum");
            case LIGHT: return L10n.t("Instagram in black on white");
            case SKETCH: return L10n.t("Hand-drawn Instagram");
            case GRADIENT: return L10n.t("Instagram gradient on dark");
            case RETRO: return L10n.t("Retro Instagram");
            case PINK: return L10n.t("Instagram in pink");
            case GLASS: return L10n.t("Instagram in glass");
            default: return L10n.t("Instagram's own");
        }
    }

    /** [icon], then when it shows, for the row's summary. */
    static String appIconSummary(AppIconChoice icon) {
        if (icon == AppIconChoice.INSTAGRAM) {
            return L10n.t("Instagram's own. Pick another to change the icon on your home screen and in the app drawer.");
        }
        return L10n.f("%1$s. It shows once you leave Instagram. If the icon is gone from your home screen, add it "
                + "again from the app drawer.", appIconLabel(icon));
    }

    /** What a tap does with [choice], for the row's summary. */
    static String reelTapChoiceSummary(ReelTapChoice choice) {
        switch (choice) {
            case PAUSE:
                return L10n.t("A tap on a reel pauses it, and another tap plays it again.");
            case MUTE:
                return L10n.t("A tap on a playing reel turns its sound off or on and keeps it playing. "
                        + "A reel that's paused still plays on a tap.");
            case KEEP_PLAYING:
                return L10n.t("A tap on a playing reel does nothing, so a stray touch doesn't stop it. "
                        + "A tap right on the play icon still pauses it, and a paused reel plays on a tap.");
            default:
                return L10n.t("A tap on a reel does what Instagram does.");
        }
    }

    /** What the icons look like at [size], for the row's summary. */
    static String tabIconSizeSummary(TabIconSize size) {
        if (size == TabIconSize.INSTAGRAM) return L10n.t("The icons on the tab bar are the size Instagram gives them.");
        return L10n.f("The icons on the tab bar are %1$s of the size Instagram gives them.",
                L10n.isolate(NumberFormat.getPercentInstance(L10n.locale()).format(size.percent() / 100.0)));
    }

    /** What [delay] does and how the bar comes back, for the row's summary. */
    static String glassReelsHideSummary(GlassReelsHide delay) {
        if (delay == GlassReelsHide.NEVER) {
            return L10n.t("Never. Pick a time and the tab bar slides away once a reel has played that long without a "
                    + "touch. Restart Instagram after changing it.");
        }
        return L10n.f("On Reels, the tab bar slides away after %1$d seconds without a touch. Tap the bottom edge of the "
                + "screen, change tab or press Back to bring it back. Restart Instagram after changing it.",
                delay.millis / 1000);
    }

    /** What the list calls [size]. */
    static String cornerSizeLabel(CornerSize size) {
        return size == CornerSize.LARGE ? L10n.t("Large") : L10n.t("Small");
    }

    /** What the list calls [spread]. */
    static String ambientSpreadLabel(AmbientSpread spread) {
        if (spread == AmbientSpread.NARROW) return L10n.t("Narrow");
        return spread == AmbientSpread.WIDE ? L10n.t("Wide") : L10n.t("Medium");
    }

    /** What the list calls [speed]. */
    static String ambientSpeedLabel(AmbientSpeed speed) {
        if (speed == AmbientSpeed.SLOW) return L10n.t("Slow");
        return speed == AmbientSpeed.FAST ? L10n.t("Fast") : L10n.t("Medium");
    }

    /** What the list calls [choice]. */
    static String homeSwipeLabel(HomeSwipe choice) {
        switch (choice) {
            case SEARCH:
                return L10n.t("Search");
            case REELS:
                return L10n.t("Reels");
            case MESSAGES:
                return L10n.t("Messages");
            case PROFILE:
                return L10n.t("Profile");
            default:
                return L10n.t("Camera");
        }
    }

    /** What [choice] does, for the row's summary. */
    static String homeSwipeSummary(HomeSwipe choice) {
        if (choice == HomeSwipe.CAMERA) {
            return L10n.t("The camera, as Instagram has it. Pick a tab and the same swipe opens that tab instead.");
        }
        return L10n.f("A swipe right on Home opens %1$s. The + button still opens the camera.", homeSwipeLabel(choice));
    }

    /** What the list calls [hue]. */
    static String accentHueLabel(AccentHue hue) {
        switch (hue) {
            case PURPLE:
                return L10n.t("Purple");
            case PINK:
                return L10n.t("Pink");
            case RED:
                return L10n.t("Red");
            case ORANGE:
                return L10n.t("Orange");
            case GREEN:
                return L10n.t("Green");
            case TEAL:
                return L10n.t("Teal");
            case DUSK:
                return L10n.t("Dusk blue");
            case PINE:
                return L10n.t("Pine");
            case SLATE:
                return L10n.t("Slate");
            case WALLPAPER:
                return L10n.t("Material You");
            case CUSTOM:
                return L10n.t("Custom");
            default:
                return L10n.t("Instagram blue");
        }
    }

    /** What the list calls [step]. */
    static String glassLiftLabel(GlassLift step) {
        switch (step) {
            case MORE:
                return L10n.t("A little more");
            case MOST:
                return L10n.t("More");
            default:
                return L10n.t("Standard");
        }
    }

    /** What the list calls [step]. */
    static String glassCornersLabel(GlassCorners step) {
        switch (step) {
            case ROUNDER:
                return L10n.t("Rounder");
            case ROUND:
                return L10n.t("Fully round");
            default:
                return L10n.t("Standard");
        }
    }

    /** What the list calls [step]. */
    static String glassHeightLabel(GlassHeight step) {
        switch (step) {
            case SLIM:
                return L10n.t("Slim");
            case COMPACT:
                return L10n.t("Compact");
            case TALL:
                return L10n.t("Tall");
            case EXTRA_TALL:
                return L10n.t("Extra tall");
            default:
                return L10n.t("Standard");
        }
    }

    /** What the list calls [count]. */
    static String holdFingersLabel(HoldFingers count) {
        return count == HoldFingers.THREE ? L10n.t("Three fingers") : L10n.t("Two fingers");
    }

    /**
     * The playback quality's row. Its summary follows its value, whoever sets it: the person or the
     * shared page syncing it from the setting.
     */
    static final class PlaybackQualityRow extends ListPreference {
        PlaybackQualityRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            PlaybackQuality quality = PlaybackQuality.AUTO;
            for (PlaybackQuality candidate : PlaybackQuality.values()) {
                if (candidate.name().equals(getValue())) quality = candidate;
            }
            setSummary(Settings.PLAYBACK_QUALITY.isAvailable()
                    ? playbackQualitySummary(quality)
                    : L10n.t("Turn on Default playback quality to use this choice."));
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

    /** Tap to play's choice of where. Its summary follows its value, as the playback quality's does. */
    static final class TapToPlayScopeRow extends ListPreference {
        TapToPlayScopeRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            TapToPlayScope scope = TapToPlayScope.EVERYWHERE;
            for (TapToPlayScope candidate : TapToPlayScope.values()) {
                if (candidate.name().equals(getValue())) scope = candidate;
            }
            setSummary(Settings.TAP_TO_PLAY_SCOPE.isAvailable()
                    ? tapToPlayScopeSummary(scope)
                    : L10n.t("Turn on Tap to play to use this choice."));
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

    /** The Burn-in guard choice (#162). Its summary says what the choice does, as the reel tap choice's does. */
    static final class BurnInGuardRow extends ListPreference {
        BurnInGuardRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            BurnInMode mode = BurnInMode.OFF;
            for (BurnInMode candidate : BurnInMode.values()) {
                if (candidate.name().equals(getValue())) mode = candidate;
            }
            setSummary(burnInSummary(mode));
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

    /** The Burn-in guard wait (#162). Its summary says the choice, as the Burn-in guard row's does. */
    static final class BurnInWaitRow extends ListPreference {
        BurnInWaitRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            BurnInWait wait = BurnInWait.FIVE_SECONDS;
            for (BurnInWait candidate : BurnInWait.values()) {
                if (candidate.name().equals(getValue())) wait = candidate;
            }
            setSummary(burnInWaitSummary(wait));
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

    /**
     * Keep history for (#228). Its value is the days as a number, 0 for the newest 500, the count below
     * zero for the newest 1,000 or 2,000, and a number of days that isn't one of the list's shows as Custom.
     */
    static final class HistoryDaysRow extends ListPreference {
        /** The list's choices: 0 first for the newest 500, the newest 1,000 and 2,000, then days. */
        static final int[] PRESETS = {0, -1000, -2000, 3, 7, 15, 30};

        /** The value of the list's Custom entry, never saved: picking it asks for a number instead. */
        static final String CUSTOM = "custom";

        HistoryDaysRow(Context context) {
            super(context);
        }

        /** [text] as Custom's days, 1 to 365 (a bigger number is brought down), or 0 when it isn't a whole number above 0. */
        static int customDays(@Nullable String text) {
            try {
                long days = Long.parseLong(text == null ? "" : text.trim());
                return days < 1 ? 0 : (int) Math.min(365, days);
            } catch (NumberFormatException notANumber) {
                return 0;
            }
        }

        /** The days a value names, 0 for one that isn't a number or keeps a number of rows instead. */
        static int daysOf(@Nullable String value) {
            return Math.max(0, valueOf(value));
        }

        /** The number a value holds, below zero for a count of rows, 0 for one that isn't a number. */
        static int valueOf(@Nullable String value) {
            try {
                return Integer.parseInt(value == null ? "" : value.trim());
            } catch (NumberFormatException notANumber) {
                return 0;
            }
        }

        /** A saved number of days the list has no entry for is Custom's, so the list marks Custom. */
        @Override
        public int findIndexOfValue(String value) {
            int found = super.findIndexOfValue(value);
            if (found >= 0 || daysOf(value) <= 0) return found;
            return super.findIndexOfValue(CUSTOM);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            int value = valueOf(getValue());
            int days = Math.max(0, value);
            if (value < 0) setSummary(L10n.f("The newest %1$s stay, however old they are.",
                    NumberFormat.getIntegerInstance(L10n.locale()).format(-value)));
            else if (days == 0) setSummary(L10n.t("The newest 500 stay, however old they are."));
            else if (days == 1) setSummary(L10n.t("Anything seen more than a day ago goes. At most 2000 stay."));
            else setSummary(L10n.f("Anything seen more than %1$s days ago goes. At most 2000 stay.",
                    NumberFormat.getIntegerInstance(L10n.locale()).format(days)));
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

    /** Scroll break's time (#297). Its summary says the choice, as Dim after's does. */
    static final class ScrollBreakRow extends ListPreference {
        ScrollBreakRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            ScrollBreakTime time = ScrollBreakTime.OFF;
            for (ScrollBreakTime candidate : ScrollBreakTime.values()) {
                if (candidate.name().equals(getValue())) time = candidate;
            }
            setSummary(scrollBreakSummary(time));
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

    /** Settings language (#947), with the picked language's name under the title. */
    static final class SettingsLanguageRow extends ListPreference {
        SettingsLanguageRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            CharSequence chosen = getEntry();
            setSummary(chosen == null ? L10n.t("Same as Instagram") : chosen);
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

    /** The home screen icon (#284). Its summary says the choice, as Scroll break's does. */
    static final class AppIconRow extends ListPreference {
        AppIconRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            AppIconChoice icon = AppIconChoice.INSTAGRAM;
            for (AppIconChoice candidate : AppIconChoice.values()) {
                if (candidate.name().equals(getValue())) icon = candidate;
            }
            String summary = appIconSummary(icon);
            // An icon theme keeps its own icon on the home screen whatever is picked (#951).
            if (AppIcon.iconThemed(getContext())) {
                summary += " " + L10n.t("Your phone's icon theme draws its own icon for Instagram, so the home "
                        + "screen keeps showing that one. Custom app icon still works.");
            }
            setSummary(summary);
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
            if (getDialog() instanceof AlertDialog) {
                AlertDialog dialog = (AlertDialog) getDialog();
                ListView choices = dialog.getListView();
                if (choices != null && choices.getAdapter() != null) {
                    // Each choice shows its actual icon before its name (#321, #327).
                    DialogChoices.swap(choices, new IconChoices(getContext(), choices.getAdapter(), AppIconChoice.values()));
                }
                ScreenColors.dialog(dialog);
            }
        }
    }

    static final class ReelTapChoiceRow extends ListPreference {
        ReelTapChoiceRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            ReelTapChoice choice = ReelTapChoice.DEFAULT;
            for (ReelTapChoice candidate : ReelTapChoice.values()) {
                if (candidate.name().equals(getValue())) choice = candidate;
            }
            setSummary(reelTapChoiceSummary(choice));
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

    /** Show a story's exact time's choice of how. Its summary follows its value, as Tap to play's choice does. */
    static final class LockDelayRow extends ListPreference {
        LockDelayRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        /** The delay a value of the list names, Right away for one it doesn't. */
        static LockDelay delayOf(@Nullable Object value) {
            for (LockDelay candidate : LockDelay.values()) {
                if (candidate.name().equals(value)) return candidate;
            }
            return LockDelay.RIGHT_AWAY;
        }

        void showSummary() {
            LockDelay delay = delayOf(getValue());
            setSummary(delay == LockDelay.RIGHT_AWAY
                    ? L10n.t("Instagram locks as soon as you leave it or the screen turns off.")
                    : L10n.f("Instagram locks once you've been away from it for %1$s.", lockDelayAway(delay)));
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        @Override
        protected void showDialog(Bundle state) {
            super.showDialog(state);
            if (getDialog() instanceof AlertDialog) ScreenColors.dialog((AlertDialog) getDialog());
        }
    }

    /** What unlocks the messages; its summary says what the choice does. */
    static final class UnlockWithRow extends ListPreference {
        UnlockWithRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            // Before Android 11 the phone's lock asks whatever was saved, so the row says so.
            super.setValue(Build.VERSION.SDK_INT < 30 && UnlockWith.BIOMETRICS.name().equals(value) ? UnlockWith.PHONE_LOCK.name() : value);
            showSummary();
        }

        void showSummary() {
            setSummary(UnlockWith.PIN.name().equals(getValue())
                    ? L10n.t("A PIN you set here unlocks your messages, in place of your screen lock. It can't be recovered, only cleared by clearing Instagram's storage.")
                    : UnlockWith.BIOMETRICS.name().equals(getValue())
                    ? L10n.t("Only your fingerprint or face unlocks your messages. If the phone has none set up, your screen lock does.")
                    : L10n.t("Your fingerprint, face or screen lock unlocks your messages."));
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        @Override
        protected void showDialog(Bundle state) {
            super.showDialog(state);
            if (getDialog() instanceof AlertDialog) ScreenColors.dialog((AlertDialog) getDialog());
        }
    }

    /** How long away [delay] waits, for the row's summary. */
    static String lockDelayAway(LockDelay delay) {
        switch (delay) {
            case ONE_MINUTE: return L10n.t("1 minute");
            case FIVE_MINUTES: return L10n.t("5 minutes");
            case FIFTEEN_MINUTES: return L10n.t("15 minutes");
            default: return L10n.t("1 hour");
        }
    }

    static final class AccentHueRow extends ListPreference {
        AccentHueRow(Context context) {
            super(context);
        }

        /** The summary is the color chosen, or why Material You can't be, on Android 11 and older. */
        @Override
        public void setValue(String value) {
            super.setValue(value);
            AccentHue hue = Settings.ACCENT_HUE.defaultValue;
            for (AccentHue candidate : AccentHue.values()) {
                if (candidate.name().equals(value)) hue = candidate;
            }
            setSummary(hue == AccentHue.WALLPAPER && !MaterialYou.available()
                    ? L10n.t("Material You needs Android 12 or newer, so Instagram's blue stays.")
                    : accentHueLabel(hue));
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
            if (getDialog() instanceof AlertDialog) {
                AlertDialog dialog = (AlertDialog) getDialog();
                ListView choices = dialog.getListView();
                CharSequence[] values = getEntryValues();
                if (!MaterialYou.available() && choices != null && choices.getAdapter() != null && values != null) {
                    boolean[] off = new boolean[values.length];
                    for (int i = 0; i < values.length; i++) off[i] = AccentHue.WALLPAPER.name().contentEquals(values[i]);
                    DialogChoices.swap(choices, new DisabledChoices(choices.getAdapter(), off));
                }
                ScreenColors.dialog(dialog);
            }
        }
    }

    static final class GlassLiftRow extends ListPreference {
        GlassLiftRow(Context context) {
            super(context);
        }

        /** The summary is the step chosen. */
        @Override
        public void setValue(String value) {
            super.setValue(value);
            GlassLift step = GlassLift.STANDARD;
            for (GlassLift candidate : GlassLift.values()) {
                if (candidate.name().equals(value)) step = candidate;
            }
            setSummary(glassLiftLabel(step));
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

    /** Hide the tab bar on Reels' choice of how long (#170). Its summary says what the choice does, as Burn-in guard's does. */
    static final class HomeSwipeRow extends ListPreference {
        HomeSwipeRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            HomeSwipe choice = HomeSwipe.CAMERA;
            for (HomeSwipe candidate : HomeSwipe.values()) {
                if (candidate.name().equals(getValue())) choice = candidate;
            }
            setSummary(homeSwipeSummary(choice));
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

    static final class GlassReelsHideRow extends ListPreference {
        GlassReelsHideRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            GlassReelsHide delay = GlassReelsHide.NEVER;
            for (GlassReelsHide candidate : GlassReelsHide.values()) {
                if (candidate.name().equals(getValue())) delay = candidate;
            }
            setSummary(glassReelsHideSummary(delay));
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

    static final class GlassCornersRow extends ListPreference {
        GlassCornersRow(Context context) {
            super(context);
        }

        /** The summary is the step chosen. */
        @Override
        public void setValue(String value) {
            super.setValue(value);
            GlassCorners step = GlassCorners.STANDARD;
            for (GlassCorners candidate : GlassCorners.values()) {
                if (candidate.name().equals(value)) step = candidate;
            }
            setSummary(glassCornersLabel(step));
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

    static final class GlassHeightRow extends ListPreference {
        GlassHeightRow(Context context) {
            super(context);
        }

        /** The summary is the step chosen. */
        @Override
        public void setValue(String value) {
            super.setValue(value);
            GlassHeight step = GlassHeight.STANDARD;
            for (GlassHeight candidate : GlassHeight.values()) {
                if (candidate.name().equals(value)) step = candidate;
            }
            setSummary(glassHeightLabel(step));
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

    /**
     * The tab icon size's row (#541). Like the ring size's, it answers its summary itself, since
     * ListPreference runs a summary through String.format and a share such as "120%" is no format.
     */
    static final class TabIconSizeRow extends ListPreference {
        @Nullable
        private String summary;

        TabIconSizeRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            TabIconSize size = TabIconSize.INSTAGRAM;
            for (TabIconSize candidate : TabIconSize.values()) {
                if (candidate.name().equals(value)) size = candidate;
            }
            summary = tabIconSizeSummary(size);
            setSummary(summary);
        }

        @Override
        public CharSequence getSummary() {
            return summary != null ? summary : super.getSummary();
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

    static final class HoldFingersRow extends ListPreference {
        HoldFingersRow(Context context) {
            super(context);
        }

        /** The summary is the count chosen. */
        @Override
        public void setValue(String value) {
            super.setValue(value);
            HoldFingers count = HoldFingers.TWO;
            for (HoldFingers candidate : HoldFingers.values()) {
                if (candidate.name().equals(value)) count = candidate;
            }
            setSummary(holdFingersLabel(count));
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

    static final class CornerSizeRow extends ListPreference {
        CornerSizeRow(Context context) {
            super(context);
        }

        /** The summary is the size chosen. */
        @Override
        public void setValue(String value) {
            super.setValue(value);
            CornerSize size = CornerSize.SMALL;
            for (CornerSize candidate : CornerSize.values()) {
                if (candidate.name().equals(value)) size = candidate;
            }
            setSummary(cornerSizeLabel(size));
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

    static final class AmbientSpreadRow extends ListPreference {
        AmbientSpreadRow(Context context) {
            super(context);
        }

        /** The summary is the spread chosen. */
        @Override
        public void setValue(String value) {
            super.setValue(value);
            AmbientSpread spread = AmbientSpread.MEDIUM;
            for (AmbientSpread candidate : AmbientSpread.values()) {
                if (candidate.name().equals(value)) spread = candidate;
            }
            setSummary(ambientSpreadLabel(spread));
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

    static final class AmbientSpeedRow extends ListPreference {
        AmbientSpeedRow(Context context) {
            super(context);
        }

        /** The summary is the speed chosen. */
        @Override
        public void setValue(String value) {
            super.setValue(value);
            AmbientSpeed speed = AmbientSpeed.MEDIUM;
            for (AmbientSpeed candidate : AmbientSpeed.values()) {
                if (candidate.name().equals(value)) speed = candidate;
            }
            setSummary(ambientSpeedLabel(speed));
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
}
