/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.preference.EditTextPreference;
import android.preference.ListPreference;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.text.NumberFormat;
import java.util.Date;
import java.util.function.Consumer;
import java.util.function.Function;

import app.hushgram.extension.instagram.direct.CallBlockMode;
import app.hushgram.extension.instagram.direct.ShortcutChat;
import app.hushgram.extension.instagram.download.DownloadQuality;
import app.hushgram.extension.instagram.feed.LikeAnimation;
import app.hushgram.extension.instagram.misc.HeaderText;
import app.hushgram.extension.instagram.misc.SpoofLocation;
import app.hushgram.extension.instagram.share.SharingDomain;
import app.hushgram.extension.instagram.misc.AppProxy;
import app.hushgram.extension.instagram.misc.CustomAccent;
import app.hushgram.extension.instagram.download.FileNameTemplate;
import app.hushgram.extension.instagram.download.PostDetails;
import app.hushgram.extension.instagram.download.SaveFolder;
import app.hushgram.extension.instagram.download.SaveTree;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.StringSetting;

/**
 * Rows that take a typed value: counts, folders, the header text and name, the sharing domain, the like
 * animation, accent colors, the proxy, places, file names and the ways into these settings: a layer of
 * {@link HushgramPreferenceFragment}, which extends it through the layers below, so these members are still
 * the fragment's to every caller. Split from the fragment by topic; a member that a layer above uses sits
 * up there with it.
 */
@SuppressWarnings("deprecation")
abstract class SettingsTypedRows extends SettingsListCore {
    /** What the settings page name row says: the name at the top of this page. */
    static String settingsNameSummary(String text) {
        String name = SettingsHeader.cleanName(text);
        return name.isEmpty()
                ? L10n.t("The top of HushGram's main page says HushGram.")
                : L10n.f("The top of HushGram's main page says %1$s.", L10n.isolate(name));
    }

    static String navigationLabel(NavigationTarget target) {
        switch (target) {
            case FEED: return L10n.t("Home");
            case SEARCH: return L10n.t("Search");
            case CLIPS: return L10n.t("Reels");
            case DIRECT: return L10n.t("Messages");
            case PROFILE: return L10n.t("Profile");
            case SHARE: return L10n.t("Create (+)");
            case CREATION: return L10n.t("Camera");
            case NEWS: return L10n.t("Activity");
            case PRODUCER_PROFILE_PANEL: return L10n.t("Creator tools");
            case FEED_SWITCHER: return L10n.t("Home feed picker");
            case DYNAMIC_TAB: return L10n.t("Custom tab");
            default: return L10n.t("Off");
        }
    }

    /**
     * What a save does with [quality], for the row's summary. A cap takes the best rendition at or
     * under it, and only a video with nothing that low goes above it ({@link DownloadQuality}), so
     * the sentence names both directions: "the closest quality" alone read as 1080p beating 240p
     * under a 720p cap, and the save picks 240p.
     */
    static String qualitySummary(DownloadQuality quality) {
        switch (quality) {
            case BEST:
                return L10n.t("Each video saves at the best quality Instagram offers for it.");
            case ABOVE_1080:
                return L10n.t("A public post or reel is also looked up on Instagram's website, which can have it sharper "
                        + "than the app does, in 1440p or more. Those saves start a moment later.");
            case SMALLEST:
                return L10n.t("Each video saves at its lowest quality, for the smallest file.");
            default:
                return L10n.f("Each video saves at %1$s or the closest quality below it. A video with nothing "
                        + "that low saves at the closest quality above.", L10n.isolate(quality.ceilingLabel()));
        }
    }

    /** What the proxy server row says: where Instagram goes out, or that it goes out directly. */
    static String proxyServerSummary(String text) {
        String server = AppProxy.normalize(text);
        return server == null || server.isEmpty()
                ? L10n.t("No server set. Until there is one, Instagram goes out directly.")
                : L10n.f("Instagram goes through %1$s.", L10n.isolate(server));
    }

    /** What the Home header text row says: the words at the top of Home, or that the logo stays. */
    static String headerTextSummary(String text) {
        String words = HeaderText.clean(text);
        return words.isEmpty()
                ? L10n.t("Instagram's logo stays at the top of Home.")
                : L10n.f("The top of Home says %1$s.", L10n.isolate(words));
    }

    /** What the Sharing domain row says: where links to instagram.com go out. */
    static String sharingDomainSummary(String text) {
        String domain = SharingDomain.normalize(text);
        return domain == null || domain.isEmpty()
                ? L10n.t("Links keep instagram.com.")
                : L10n.f("Links to instagram.com go out on %1$s.", L10n.isolate(domain));
    }

    /** What the like animation's row says: the animation the heart plays, or that none is picked. */
    static String likeAnimationSummary(@Nullable String name, @Nullable CharSequence[] names) {
        boolean known = false;
        if (name != null && names != null) {
            for (CharSequence candidate : names) known |= name.contentEquals(candidate);
        }
        return known
                ? L10n.f("The heart plays %1$s when you double tap a post.", L10n.isolate(LikeAnimation.label(name)))
                : L10n.t("Pick an animation. Until you do, the heart stays Instagram's.");
    }

    /** What the place row says: the place, or that there's none and what a fix answers then. */
    static String placeSummary(String text) {
        double[] place = SpoofLocation.parse(text);
        return place == null
                ? L10n.t("No place set. Until there is one, Instagram is told 0, 0 while Spoof location is on.")
                : L10n.f("Tells Instagram your phone is at %1$s.", L10n.isolate(SpoofLocation.describe(place)));
    }

    /** The current template's media types, with the default photo name when it doesn't opt photos in. */
    static String fileNameSummary(String template) {
        return fileNameSummary(template, Settings.SAVE_NAME_BY_POST.savedValue());
    }

    /** [byPost]: Name saves by account and post time is on, and these names are only what it falls back on. */
    static String fileNameSummary(String template, boolean byPost) {
        String names = FileNameTemplate.usesShortcode(template)
                ? L10n.f("Videos and photos use %1$s. Unknown codes are left out.", L10n.isolate(template))
                : FileNameTemplate.usesCaption(template)
                ? L10n.f("Videos and photos use %1$s. A post without a caption leaves it out.", L10n.isolate(template))
                : FileNameTemplate.namesPhotos(template)
                ? L10n.f("Videos and photos use %1$s.", L10n.isolate(template))
                : L10n.f("Videos are named %1$s. Photos are named %2$s followed by the date and time.",
                        L10n.isolate(template), L10n.isolate(FileNameTemplate.PHOTO_PREFIX));
        return byPost ? names + " " + L10n.t("With Name saves by account and post time on, only a save that "
                + "doesn't know who posted or when is named this way.") : names;
    }

    /** The only profiles Keep profile history keeps, one to a line, or none for every profile you open (#966). */
    static AccountsRow profileHistoryAccountsRow(Context context) {
        AccountsRow row = new AccountsRow(context);
        row.whenEmpty = L10n.t("Every profile you open");
        row.setKey(Settings.PROFILE_HISTORY_ACCOUNTS.key);
        row.setTitle(L10n.t("Only these profiles"));
        row.setDialogTitle(L10n.t("Only these profiles"));
        row.setDialogMessage(L10n.t("Usernames, one on each line. Leave it empty to keep every profile you open. "
                + "A leading @ and capital letters don't matter."));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setMaxLines(8);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ConfigurationBackup.MAX_WORDS_TEXT)});
        row.setText(Settings.PROFILE_HISTORY_ACCOUNTS.savedValue());
        return row;
    }

    /** Who can ring your phone with a call (#578). Its summary says what the choice does. */
    static CallBlockModeRow callBlockModeRow(Context context) {
        CallBlockModeRow row = new CallBlockModeRow(context);
        row.setKey(Settings.CALL_BLOCK_MODE.key);
        row.setTitle(L10n.t("Who can call you"));
        row.setDialogTitle(L10n.t("Who can call you"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        CallBlockMode[] modes = CallBlockMode.values();
        CharSequence[] entries = new CharSequence[modes.length];
        CharSequence[] values = new CharSequence[modes.length];
        for (int i = 0; i < modes.length; i++) {
            entries[i] = callBlockModeLabel(modes[i]);
            values[i] = modes[i].name();
        }
        row.setEntries(entries);
        row.setEntryValues(values);
        row.setValue(Settings.CALL_BLOCK_MODE.savedValue().name());
        return row;
    }

    /** What the list calls [mode]. */
    static String callBlockModeLabel(CallBlockMode mode) {
        switch (mode) {
            case NOBODY:
                return L10n.t("Nobody");
            case ONLY_LIST:
                return L10n.t("Only people on your list");
            case EXCEPT_LIST:
                return L10n.t("Everyone except your list");
            default:
                return L10n.t("Everyone");
        }
    }

    /** What [mode] does, for the row's summary. */
    static String callBlockModeSummary(CallBlockMode mode) {
        switch (mode) {
            case NOBODY:
                return L10n.t("No call rings your phone. Callers just get no answer.");
            case ONLY_LIST:
                return L10n.t("Only people on your list ring your phone. Anyone else gets no answer.");
            case EXCEPT_LIST:
                return L10n.t("People on your list don't ring your phone. Everyone else still does.");
            default:
                return L10n.t("Everyone can ring your phone, as usual.");
        }
    }

    /** Call blocker's choice. Its summary follows the value, whoever sets it. */
    static final class CallBlockModeRow extends ListPreference {
        CallBlockModeRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            CallBlockMode mode = CallBlockMode.EVERYONE;
            for (CallBlockMode candidate : CallBlockMode.values()) {
                if (candidate.name().equals(getValue())) mode = candidate;
            }
            setSummary(callBlockModeSummary(mode));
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

    /** The view count Hide reels with few views keeps a reel at, typed as a number, 0 leaving views alone (#444, #780). */
    static MinCountRow minViewsRow(Context context) {
        return minCountRow(context, Settings.MIN_REEL_VIEWS, L10n.t("Minimum views"),
                L10n.t("Reels with fewer views than this are left out. Type a whole number, or 0 to not look at views."));
    }

    /** The like count it keeps a reel at, typed as a number, 0 leaving likes alone (#444). */
    static MinCountRow minLikesRow(Context context) {
        return minCountRow(context, Settings.MIN_REEL_LIKES, L10n.t("Minimum likes"),
                L10n.t("Reels with fewer likes than this are left out. Type a whole number, or 0 to not look at likes."));
    }

    /** The most likes a reel can have and stay, 0 for no maximum (#780). */
    static MinCountRow maxLikesRow(Context context) {
        return minCountRow(context, Settings.MAX_REEL_LIKES, L10n.t("Maximum likes"),
                L10n.t("Reels with more likes than this are left out. Type a whole number, or 0 for no maximum."));
    }

    /** The comments a reel needs to stay, 0 leaving comments alone (#780). */
    static MinCountRow minCommentsRow(Context context) {
        return minCountRow(context, Settings.MIN_REEL_COMMENTS, L10n.t("Minimum comments"),
                L10n.t("Reels with fewer comments than this are left out. Type a whole number, or 0 to not look at comments."));
    }

    /** The most comments a reel can have and stay, 0 for no maximum (#780). */
    static MinCountRow maxCommentsRow(Context context) {
        return minCountRow(context, Settings.MAX_REEL_COMMENTS, L10n.t("Maximum comments"),
                L10n.t("Reels with more comments than this are left out. Type a whole number, or 0 for no maximum."));
    }

    /** The shares a reel needs to stay, 0 leaving shares alone (#780). */
    static MinCountRow minSharesRow(Context context) {
        return minCountRow(context, Settings.MIN_REEL_SHARES, L10n.t("Minimum shares"),
                L10n.t("Reels with fewer shares than this are left out. Type a whole number, or 0 to not look at shares."));
    }

    /** The most shares a reel can have and stay, 0 for no maximum (#780). */
    static MinCountRow maxSharesRow(Context context) {
        return minCountRow(context, Settings.MAX_REEL_SHARES, L10n.t("Maximum shares"),
                L10n.t("Reels with more shares than this are left out. Type a whole number, or 0 for no maximum."));
    }

    /** The saves a reel needs to stay, 0 leaving saves alone (#780). */
    static MinCountRow minSavesRow(Context context) {
        return minCountRow(context, Settings.MIN_REEL_SAVES, L10n.t("Minimum saves"),
                L10n.t("Reels with fewer saves than this are left out. Type a whole number, or 0 to not look at saves."));
    }

    /** The most saves a reel can have and stay, 0 for no maximum (#780). */
    static MinCountRow maxSavesRow(Context context) {
        return minCountRow(context, Settings.MAX_REEL_SAVES, L10n.t("Maximum saves"),
                L10n.t("Reels with more saves than this are left out. Type a whole number, or 0 for no maximum."));
    }

    /** The most views a reel can have and stay, 0 for no maximum (#780). */
    static MinCountRow maxViewsRow(Context context) {
        return minCountRow(context, Settings.MAX_REEL_VIEWS, L10n.t("Maximum views"),
                L10n.t("Reels with more views than this are left out. Type a whole number, or 0 for no maximum."));
    }

    /** The likes a reel needs for each 1,000 views, 0 leaving it alone (#780). */
    static MinCountRow likesPerThousandRow(Context context) {
        return minCountRow(context, Settings.MIN_REEL_LIKES_PER_1000, L10n.t("Likes per 1,000 views"),
                L10n.t("Reels with fewer likes than this for every 1,000 views are left out. Only reels that show "
                        + "their views are checked. Type a whole number, or 0 to not look at it."));
    }

    /** The comments a reel needs for each 1,000 views, 0 leaving it alone (#780). */
    static MinCountRow commentsPerThousandRow(Context context) {
        return minCountRow(context, Settings.MIN_REEL_COMMENTS_PER_1000, L10n.t("Comments per 1,000 views"),
                L10n.t("Reels with fewer comments than this for every 1,000 views are left out. Only reels that show "
                        + "their views are checked. Type a whole number, or 0 to not look at it."));
    }

    /** The shortest video a reel can be, in seconds, 0 for no shortest (#780). */
    static MinCountRow shortestReelRow(Context context) {
        return minCountRow(context, Settings.MIN_REEL_SECONDS, L10n.t("Shortest video"),
                L10n.t("Reels shorter than this many seconds are left out. Type a whole number, or 0 for no shortest."));
    }

    /** The longest video a reel can be, in seconds, 0 for no longest (#780). */
    static MinCountRow longestReelRow(Context context) {
        return minCountRow(context, Settings.MAX_REEL_SECONDS, L10n.t("Longest video"),
                L10n.t("Reels longer than this many seconds are left out. Type a whole number, or 0 for no longest."));
    }

    /** The most days since a reel went up, 0 for any age (#780). */
    static MinCountRow oldestReelRow(Context context) {
        return minCountRow(context, Settings.MAX_REEL_AGE_DAYS, L10n.t("Oldest post"),
                L10n.t("Reels posted more than this many days ago are left out. Type a whole number, or 0 for any age."));
    }

    private static MinCountRow minCountRow(Context context, IntegerSetting setting, String title, String message) {
        MinCountRow row = new MinCountRow(context, setting);
        row.setKey(setting.key);
        row.setTitle(title);
        row.setDialogTitle(title);
        row.setDialogMessage(message);
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setSingleLine(true);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(9)});
        row.setText(String.valueOf(setting.savedValue()));
        return row;
    }

    /** What a count row says under its title, the count written in Instagram's language, and what 0 means. */
    static String minCountSummary(IntegerSetting setting, String stored) {
        int count = MinCountRow.valueOf(setting, stored);
        String number = java.text.NumberFormat.getIntegerInstance(L10n.locale()).format(count);
        if (setting == Settings.MIN_REEL_LIKES) {
            return count == 0 ? L10n.t("Likes aren't looked at") : L10n.f("Fewer than %1$s likes", number);
        }
        if (setting == Settings.MAX_REEL_VIEWS) {
            return count == 0 ? L10n.t("No maximum") : L10n.f("More than %1$s views", number);
        }
        if (setting == Settings.MAX_REEL_LIKES) {
            return count == 0 ? L10n.t("No maximum") : L10n.f("More than %1$s likes", number);
        }
        if (setting == Settings.MIN_REEL_COMMENTS) {
            return count == 0 ? L10n.t("Comments aren't looked at") : L10n.f("Fewer than %1$s comments", number);
        }
        if (setting == Settings.MAX_REEL_COMMENTS) {
            return count == 0 ? L10n.t("No maximum") : L10n.f("More than %1$s comments", number);
        }
        if (setting == Settings.MIN_REEL_SHARES) {
            return count == 0 ? L10n.t("Shares aren't looked at") : L10n.f("Fewer than %1$s shares", number);
        }
        if (setting == Settings.MAX_REEL_SHARES) {
            return count == 0 ? L10n.t("No maximum") : L10n.f("More than %1$s shares", number);
        }
        if (setting == Settings.MIN_REEL_SAVES) {
            return count == 0 ? L10n.t("Saves aren't looked at") : L10n.f("Fewer than %1$s saves", number);
        }
        if (setting == Settings.MAX_REEL_SAVES) {
            return count == 0 ? L10n.t("No maximum") : L10n.f("More than %1$s saves", number);
        }
        if (setting == Settings.MIN_REEL_LIKES_PER_1000) {
            return count == 0 ? L10n.t("Not looked at") : L10n.f("Fewer than %1$s likes per 1,000 views", number);
        }
        if (setting == Settings.MIN_REEL_COMMENTS_PER_1000) {
            return count == 0 ? L10n.t("Not looked at") : L10n.f("Fewer than %1$s comments per 1,000 views", number);
        }
        if (setting == Settings.MIN_REEL_SECONDS) {
            return count == 0 ? L10n.t("No shortest")
                    : L10n.quantity(count, "Shorter than %1$s second", "Shorter than %1$s seconds", number);
        }
        if (setting == Settings.MAX_REEL_SECONDS) {
            return count == 0 ? L10n.t("No longest")
                    : L10n.quantity(count, "Longer than %1$s second", "Longer than %1$s seconds", number);
        }
        if (setting == Settings.MAX_REEL_AGE_DAYS) {
            return count == 0 ? L10n.t("Any age")
                    : L10n.quantity(count, "Posted more than %1$s day ago", "Posted more than %1$s days ago", number);
        }
        return count == 0 ? L10n.t("Views aren't looked at") : L10n.f("Fewer than %1$s views", number);
    }

    /**
     * A count row (views, likes, length or age), a number typed in a dialog. Its text is always a
     * whole number inside its setting's range, and its summary follows it, whoever sets it.
     */
    static final class MinCountRow extends EditTextPreference {
        final IntegerSetting setting;

        MinCountRow(Context context, IntegerSetting setting) {
            super(context);
            this.setting = setting;
        }

        /** [text] as a count inside [setting]'s range, or its default when it isn't a number. */
        static int valueOf(IntegerSetting setting, @Nullable String text) {
            try {
                long value = Long.parseLong(text == null ? "" : text.trim());
                return (int) Math.max(setting.minimum(), Math.min(setting.maximum(), value));
            } catch (NumberFormatException notANumber) {
                return setting.defaultValue;
            }
        }

        @Override protected View onCreateDialogView() { return editDialogBody(this); }

        @Override protected void onBindDialogView(View view) {
            getEditText().setText(getText());
        }

        @Override
        protected void onDialogClosed(boolean positiveResult) {
            // What was typed is brought inside the range first, so the setting never takes an empty or huge count.
            if (positiveResult) getEditText().setText(String.valueOf(valueOf(setting, getEditText().getText().toString())));
            super.onDialogClosed(positiveResult);
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            // The field is set once the preference itself is made.
            if (setting != null) setSummary(minCountSummary(setting, text));
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        /** Its edit dialog takes the screen's colours and shrinks to fit above the keyboard, as the other rows' dialogs do. */
        @Override
        protected void showDialog(Bundle state) {
            super.showDialog(state);
            if (getDialog() instanceof AlertDialog) ScreenColors.dialog((AlertDialog) getDialog());
            fitAboveKeyboard(getDialog());
        }
    }

    /**
     * The comment media folder's row (#959): blank keeps comment media with the other saves, and a
     * name is a folder of its own next to the save folder, or inside the folder that's picked.
     */
    static final class CommentFolderRow extends FolderRow {
        CommentFolderRow(Context context) {
            super(context);
        }

        @Override
        void showWhere() {
            String name = SaveFolder.cleanName(getText());
            if (SaveTree.reachable(getContext(), Settings.COMMENT_SAVE_TREE)) {
                setSummary(L10n.t("Not used while you've picked a folder. Saves go there."));
            } else if (name.isEmpty()) {
                setSummary(L10n.t("Photos, GIFs and videos you save from comments go with your other saves."));
            } else if (SaveTree.reachable(getContext())) {
                setSummary(L10n.f("Photos, GIFs and videos you save from comments go to %1$s inside the folder you picked.",
                        L10n.isolate(name)));
            } else {
                setSummary(folderSummary(name));
            }
        }
    }

    /** The Home header text row. Its summary follows its text, whoever sets it: the person or an import. */
    static final class HeaderTextRow extends ValidatedEditRow {
        HeaderTextRow(Context context) {
            super(context);
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            setSummary(headerTextSummary(text));
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        /** Any text cleans to something the header can show, blank included, so nothing is refused. */
        @Override String validatedValue(String typed) {
            return HeaderText.clean(typed);
        }

        @Override String validationError() {
            return "";
        }
    }

    /** The settings page name row (#872). Its summary follows its text, whoever sets it: the person, Reset or an import. */
    static final class SettingsNameRow extends ValidatedEditRow {
        SettingsNameRow(Context context) {
            super(context);
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            setSummary(settingsNameSummary(text));
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        /** Any text cleans to a name the header can show, blank included, so nothing is refused. */
        @Override String validatedValue(String typed) {
            return SettingsHeader.cleanName(typed);
        }

        @Override String validationError() {
            return "";
        }
    }

    /**
     * The video file name's row. Its summary follows its text, whoever sets it: the person, the
     * shared page syncing it from the setting, or an import. Its dialog shows what the typed
     * template names a video, as it's typed.
     */
    static final class SharingDomainRow extends ValidatedEditRow {
        SharingDomainRow(Context context) {
            super(context);
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            setSummary(sharingDomainSummary(text));
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        @Override String validatedValue(String typed) {
            return SharingDomain.normalize(typed);
        }

        @Override String validationError() {
            return L10n.t("That isn't a domain. Try one like example.com.");
        }
    }

    /**
     * The like animation's row. Its summary follows its value, and it answers it itself, as the ring
     * size's does. With Instagram's hearts to hand, its list shows and plays the one tapped under it,
     * and OK saves the choice, so each can be seen before it's picked (#299).
     */
    static final class LikeAnimationRow extends ListPreference {
        /** How tall the heart under the list is, in dp. */
        static final int PREVIEW_DP = 160;

        @Nullable
        private String summary;
        /** The heart for an animation's name and what plays one: Instagram's, unless a test swaps them. */
        Function<String, Drawable> hearts = name -> LikeAnimation.preview(getContext(), name);
        Consumer<Drawable> player = LikeAnimation::playPreview;
        /** The choice the list shows checked, which OK saves. */
        private int picked = -1;
        /** The heart under the list while it's open with one, else null. */
        @Nullable
        ImageView preview;

        LikeAnimationRow(Context context) {
            super(context);
        }

        @Override
        protected void onPrepareDialogBuilder(AlertDialog.Builder builder) {
            super.onPrepareDialogBuilder(builder);
            preview = null;
            CharSequence[] entries = getEntries();
            CharSequence[] values = getEntryValues();
            if (entries == null || values == null || values.length == 0) return;
            picked = findIndexOfValue(getValue());
            Drawable heart = hearts.apply(values[Math.max(picked, 0)].toString());
            if (heart == null) return;
            int height = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, PREVIEW_DP,
                    getContext().getResources().getDisplayMetrics()));
            ImageView image = new ImageView(getContext());
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setAdjustViewBounds(true);
            image.setMinimumHeight(height);
            image.setMaxHeight(height);
            image.setPadding(height / 12, height / 12, height / 12, height / 12);
            image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (picked >= 0) image.setImageDrawable(heart);
            preview = image;
            builder.setView(image);
            builder.setSingleChoiceItems(entries, picked, (dialog, which) -> show(which));
            builder.setPositiveButton(android.R.string.ok, this);
            builder.setNegativeButton(getNegativeButtonText(), this);
        }

        /** A tap on a choice: it's checked, and its heart shows and plays under the list. */
        private void show(int which) {
            picked = which;
            CharSequence[] values = getEntryValues();
            ImageView image = preview;
            if (image == null || values == null || which < 0 || which >= values.length) return;
            Drawable heart = hearts.apply(values[which].toString());
            image.setImageDrawable(heart);
            if (heart != null) player.accept(heart);
        }

        @Override
        protected void onDialogClosed(boolean positiveResult) {
            if (preview == null) {
                super.onDialogClosed(positiveResult);
                return;
            }
            preview = null;
            CharSequence[] values = getEntryValues();
            if (!positiveResult || values == null || picked < 0 || picked >= values.length) return;
            String value = values[picked].toString();
            if (callChangeListener(value)) setValue(value);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            summary = Settings.LIKE_ANIMATION.isAvailable()
                    ? likeAnimationSummary(getValue(), getEntryValues())
                    : L10n.t("Turn on Change the like animation to use this choice.");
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

        /** Its list takes the screen's colours, as the other rows' dialogs do, and the picked heart plays as it opens. */
        @Override
        protected void showDialog(Bundle state) {
            super.showDialog(state);
            if (getDialog() instanceof AlertDialog) {
                AlertDialog dialog = (AlertDialog) getDialog();
                ScreenColors.dialog(dialog);
                if (preview != null) letListGiveWay(dialog);
            }
            Drawable heart = preview == null ? null : preview.getDrawable();
            if (heart != null) player.accept(heart);
        }

        /**
         * With a list and a view under it, the dialog lays its parts out top to bottom, and dozens of
         * animations took all the height: the heart and the buttons got none. The list's panel takes
         * only what's left after them.
         */
        private static void letListGiveWay(AlertDialog dialog) {
            ListView list = dialog.getListView();
            if (list == null || !(list.getParent() instanceof View)) return;
            View panel = (View) list.getParent();
            if (!(panel.getParent() instanceof LinearLayout)) return;
            panel.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        }
    }

    /** Save and the keyboard's Done share validation, leaving a rejected value ready to correct. */
    static abstract class ValidatedEditRow extends EditTextPreference {
        ValidatedEditRow(Context context) {
            super(context);
            getEditText().setImeOptions(EditorInfo.IME_ACTION_DONE);
            getEditText().addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                    getEditText().setError(null);
                }
                @Override public void afterTextChanged(Editable text) { }
            });
        }

        @Nullable abstract String validatedValue(String typed);
        abstract String validationError();

        @Override protected View onCreateDialogView() { return editDialogBody(this); }

        @Override protected void onBindDialogView(View view) {
            getEditText().setText(getText());
        }

        @Override protected void showDialog(Bundle state) {
            super.showDialog(state);
            Dialog shown = getDialog();
            if (!(shown instanceof AlertDialog)) return;
            AlertDialog dialog = (AlertDialog) shown;
            ScreenColors.dialog(dialog);
            fitAboveKeyboard(dialog);
            getEditText().setError(null);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> saveEditor(dialog));
            getEditText().setOnEditorActionListener((view, action, key) -> {
                boolean done = action == EditorInfo.IME_ACTION_DONE;
                boolean enter = key != null && key.getKeyCode() == KeyEvent.KEYCODE_ENTER;
                if (!done && !enter) return false;
                if (done || key.getAction() == KeyEvent.ACTION_UP) saveEditor(dialog);
                return true;
            });
        }

        private void saveEditor(AlertDialog dialog) {
            if (dialog != getDialog() || !dialog.isShowing() || !isEnabled()) return;
            EditText field = getEditText();
            String value = validatedValue(field.getText().toString());
            if (value == null) {
                field.setError(validationError());
                field.requestFocus();
                return;
            }
            if (!callChangeListener(value)) return;
            setText(value);
            dialog.dismiss();
        }
    }

    static final class AccentCustomRow extends ValidatedEditRow {
        AccentCustomRow(Context context) {
            super(context);
        }

        /** The summary is the color saved, or that none is yet. */
        @Override
        public void setText(String text) {
            super.setText(text);
            String color = CustomAccent.normalize(text);
            setSummary(color == null ? L10n.t("None yet. Custom stays Instagram's blue until you type one.") : color);
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        /** A blank field takes the color back to none typed. */
        @Override String validatedValue(String typed) {
            if (typed == null || typed.trim().isEmpty()) return "";
            return CustomAccent.normalize(typed);
        }

        @Override String validationError() {
            return L10n.t("That isn't a color. Try #4A6B82.");
        }
    }

    /** A color typed for a part of the theme (#1223). Its summary is the color saved, or what's used while none is. */
    static final class AccentPartRow extends ValidatedEditRow {
        @Nullable
        private final StringSetting setting;
        private final String none;

        AccentPartRow(Context context, StringSetting setting, String none) {
            super(context);
            this.setting = setting;
            this.none = none;
            setKey(setting.key);
            setPositiveButtonText(L10n.t("Save"));
            setNegativeButtonText(L10n.t("Cancel"));
            EditText field = getEditText();
            field.setSingleLine(true);
            field.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            field.setTextDirection(View.TEXT_DIRECTION_LTR);
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
            field.setHint("#4A6B82");
            setText(setting.savedValue());
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            // The constructor above Android's sets the text before this row's fields are.
            if (setting == null) return;
            String color = CustomAccent.normalize(text);
            setSummary(color != null ? color : none);
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        /** A blank field takes the part back to none. */
        @Override String validatedValue(String typed) {
            if (typed == null || typed.trim().isEmpty()) return "";
            return CustomAccent.normalize(typed);
        }

        @Override String validationError() {
            return L10n.t("That isn't a color. Try #4A6B82.");
        }
    }

    static final class ProxyServerRow extends ValidatedEditRow {
        ProxyServerRow(Context context) {
            super(context);
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            setSummary(proxyServerSummary(text));
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        @Override String validatedValue(String typed) {
            return AppProxy.normalize(typed);
        }

        @Override String validationError() {
            return L10n.t("That isn't a proxy server. Try 10.0.0.2:8080.");
        }
    }

    static final class PlaceRow extends ValidatedEditRow {
        PlaceRow(Context context) {
            super(context);
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            setSummary(placeSummary(text));
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        @Override String validatedValue(String typed) {
            return typed.trim().isEmpty() || SpoofLocation.parse(typed) != null ? typed : null;
        }

        @Override String validationError() {
            return L10n.t("That isn't a place. Type latitude, longitude.");
        }
    }

    static final class FileNameRow extends EditTextPreference {
        @Nullable private TextView preview;
        private java.util.Date previewDate;

        FileNameRow(Context context) {
            super(context);
            getEditText().addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                    if (preview != null) preview.setText(previewName(text.toString(), previewDate));
                }
                @Override public void afterTextChanged(android.text.Editable text) { }
            });
        }

        /** The name a video of a made-up post gets, with something for every token to fill in (#1213). */
        static String previewName(String text, java.util.Date when) {
            return FileNameTemplate.videoName(FileNameTemplate.sanitize(text), when,
                    PostDetails.of("123456", "username", when).withPostId("123456")
                            .withCaption(L10n.t("Post caption") + " #hashtag")
                            .withDisplayName(L10n.t("Full name"))) + ".mp4";
        }

        @Override protected View onCreateDialogView() {
            Context context = getContext();
            ScreenColors colors = ScreenColors.current();
            int pad = Math.round(20 * context.getResources().getDisplayMetrics().density);
            android.widget.LinearLayout content = new android.widget.LinearLayout(context);
            content.setOrientation(android.widget.LinearLayout.VERTICAL);
            content.setPadding(pad, pad / 2, pad, pad);
            EditText field = getEditText();
            if (field.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) field.getParent()).removeView(field);
            content.addView(field, new android.widget.LinearLayout.LayoutParams(-1, -2));
            TextView label = new TextView(context);
            label.setText(L10n.t("Example file name"));
            label.setTextSize(12);
            label.setTextColor(colors.summary);
            label.setPadding(0, pad, 0, pad / 4);
            content.addView(label);
            previewDate = new java.util.Date();
            preview = new TextView(context);
            preview.setTextSize(14);
            preview.setTextColor(colors.title);
            preview.setText(previewName(getText(), previewDate));
            content.addView(preview);
            TextView help = new TextView(context);
            help.setId(android.R.id.message);
            help.setText(getDialogMessage());
            help.setTextSize(14);
            help.setTextColor(colors.summary);
            help.setPadding(0, pad, 0, 0);
            content.addView(help);
            ScrollView scroll = new ScrollView(context);
            scroll.addView(content);
            return scroll;
        }

        @Override protected void onBindDialogView(View view) {
            // The input is already in the custom scroll container, before its explanatory text.
            getEditText().setText(getText());
        }

        @Override protected void onDialogClosed(boolean positive) {
            super.onDialogClosed(positive);
            preview = null;
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            setSummary(fileNameSummary(FileNameTemplate.sanitize(text)));
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        /** Its edit dialog takes the screen's colours, as the folder's does. */
        @Override
        protected void showDialog(Bundle state) {
            super.showDialog(state);
            if (getDialog() instanceof AlertDialog) ScreenColors.dialog((AlertDialog) getDialog());
            fitAboveKeyboard(getDialog());
        }
    }

    /**
     * The download quality's row. Its summary follows its value, whoever sets it: the person, the
     * shared page syncing it from the setting, or an import.
     */
    static final class NavigationRow extends ListPreference {
        /**
         * What the chosen tab's long press does: open HushGram, the quality picker (#93), Ghost mode
         * (#255), Saved profiles (#629), Favorites (#643), Saved or the shortcut chat (discussion #988).
         */
        enum Use { SETTINGS, QUALITY, GHOST, SAVED_PROFILES, FAVORITES, SAVED, SHORTCUT_CHAT }
        private String summary;
        private final Use use;
        NavigationRow(Context context) { this(context, Use.SETTINGS); }
        NavigationRow(Context context, Use use) {
            super(context);
            this.use = use;
        }
        /** The tabs take the choice once the setting has it, after this change's own sync (#82). */
        @Override public void setValue(String value) {
            super.setValue(value);
            showSummary();
            Utils.runOnMainThread(NavigationSettings::applyChoice);
        }
        void showSummary() {
            NavigationTarget target = NavigationTarget.OFF;
            for (NavigationTarget candidate : NavigationTarget.values()) {
                if (candidate.name().equals(getValue())) target = candidate;
            }
            if (use == Use.GHOST) {
                summary = target == NavigationTarget.OFF
                        ? L10n.t("Tab long presses keep Instagram's own action. Choose one to turn Ghost mode on or off instead.")
                        : L10n.f("Long press %1$s to turn Ghost mode on or off instead of that tab's usual action, and a "
                                + "toast says which way it went. Normal taps and other tabs stay the same. If the same tab "
                                + "opens HushGram or picks the playback quality, that comes first.", navigationLabel(target));
                setSummary(summary);
                return;
            }
            if (use == Use.SAVED_PROFILES) {
                summary = target == NavigationTarget.OFF
                        ? L10n.t("Tab long presses keep Instagram's own action. Choose one to open Saved profiles instead.")
                        : L10n.f("Long press %1$s to open Your saved profiles instead of that tab's usual action. "
                                + "Normal taps and other tabs stay the same. Needs Saved profiles on. If the same tab "
                                + "opens HushGram, picks the playback quality or turns Ghost mode on or off, that comes "
                                + "first.",
                                navigationLabel(target));
                setSummary(summary);
                return;
            }
            if (use == Use.FAVORITES) {
                summary = target == NavigationTarget.OFF
                        ? L10n.t("Tab long presses keep Instagram's own action. Choose one to open Favorites instead.")
                        : L10n.f("Long press %1$s to open Favorites instead of that tab's usual action. Normal taps and "
                                + "other tabs stay the same. If the same tab opens HushGram, picks the playback quality, "
                                + "turns Ghost mode on or off, or opens Saved profiles, that comes first.",
                                navigationLabel(target));
                setSummary(summary);
                return;
            }
            if (use == Use.SAVED) {
                summary = target == NavigationTarget.OFF
                        ? L10n.t("Tab long presses keep Instagram's own action. Choose one to open your Saved posts and reels instead.")
                        : L10n.f("Long press %1$s to open your Saved posts and reels instead of that tab's usual action. "
                                + "Normal taps and other tabs stay the same. If the same tab opens HushGram, picks the "
                                + "playback quality, turns Ghost mode on or off, or opens Saved profiles or Favorites, "
                                + "that comes first.",
                                navigationLabel(target));
                setSummary(summary);
                return;
            }
            if (use == Use.SHORTCUT_CHAT) {
                summary = !ShortcutChat.isSet()
                        ? L10n.t("Pick a chat first. Long press it in your inbox and tap Shortcut.")
                        : target == NavigationTarget.OFF
                        ? L10n.t("Tab long presses keep Instagram's own action. Choose one to open your shortcut chat instead.")
                        : L10n.f("Long press %1$s to open your shortcut chat instead of that tab's usual action. Normal "
                                + "taps and other tabs stay the same. If the same tab opens HushGram, picks the playback "
                                + "quality, turns Ghost mode on or off, or opens Saved profiles, Favorites or Saved, "
                                + "that comes first.",
                                navigationLabel(target));
                setSummary(summary);
                return;
            }
            if (use == Use.QUALITY) {
                summary = target == NavigationTarget.OFF
                        ? L10n.t("Tab long presses keep Instagram's own action. Choose one to pick the playback quality instead.")
                        : L10n.f("Long press %1$s to pick the playback quality instead of that tab's usual action. "
                                + "Normal taps and other tabs stay the same. Needs Default playback quality on. "
                                + "If the same tab opens HushGram, that comes first.", navigationLabel(target));
                setSummary(summary);
                return;
            }
            summary = target == NavigationTarget.OFF
                    ? L10n.t("Tab long presses keep Instagram's own action. Choose one to open HushGram instead.")
                    : L10n.f("Long press %1$s to open HushGram instead of that tab's usual action. "
                            + "Normal taps and other tabs stay the same. Only tabs your account shows can be used.",
                            navigationLabel(target));
            setSummary(summary);
        }
        @Override public CharSequence getSummary() { return summary != null ? summary : super.getSummary(); }
        @Override protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }
        @Override protected void showDialog(Bundle state) {
            super.showDialog(state);
            if (getDialog() instanceof AlertDialog) ScreenColors.dialog((AlertDialog) getDialog());
        }
    }

    static final class QualityRow extends ListPreference {
        QualityRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            DownloadQuality quality = DownloadQuality.BEST;
            for (DownloadQuality candidate : DownloadQuality.values()) {
                if (candidate.name().equals(getValue())) quality = candidate;
            }
            // Holding a Download button picks another quality for one save (#1135).
            setSummary(qualitySummary(quality) + " " + L10n.t("Hold a Download button to pick the quality for one save."));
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
