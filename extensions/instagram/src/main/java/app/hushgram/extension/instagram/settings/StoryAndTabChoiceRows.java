/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.preference.ListPreference;
import android.preference.Preference;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;

import androidx.annotation.Nullable;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;

import app.hushgram.extension.instagram.feed.OverlayLook;
import app.hushgram.extension.instagram.misc.HeaderText;
import app.hushgram.extension.instagram.misc.SpoofLocation;
import app.hushgram.extension.instagram.share.SharingDomain;
import app.hushgram.extension.instagram.stories.StoryBarThickness;
import app.hushgram.extension.instagram.stories.StoryRingColor;
import app.hushgram.extension.instagram.stories.StoryRingSize;
import app.hushgram.extension.instagram.stories.StoryRingThickness;
import app.hushgram.extension.instagram.stories.StoryMentionsLook;
import app.hushgram.extension.instagram.stories.StoryTimeMode;
import app.hushgram.extension.instagram.stories.TrayBadge;
import app.hushgram.extension.instagram.profile.FollowLabelPlace;
import app.hushgram.extension.instagram.misc.GlassTint;
import app.hushgram.extension.instagram.misc.AppProxy;
import app.hushgram.extension.instagram.misc.CustomAccent;
import app.hushgram.extension.instagram.misc.EmojiChoice;
import app.hushgram.extension.instagram.misc.EmojiFonts;
import app.hushgram.extension.instagram.misc.FontChoice;
import app.hushgram.extension.instagram.misc.HapticStyle;
import app.hushgram.extension.instagram.reels.HiddenBars;
import app.hushgram.extension.instagram.reels.StartTab;
import app.hushgram.extension.instagram.reels.TabBarLayoutChoice;
import app.hushgram.extension.instagram.download.HoldTime;
import app.hushgram.extension.instagram.download.SaveFolder;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.EnumSetting;
import app.hushgram.extension.shared.settings.StringSetting;

/**
 * Rows that pick one value for stories, tabs and text: story bars, tray badges, hold time, haptics, fonts
 * and emoji, the tab bar, follow labels, story time, mentions and rings, glass tints: a layer of {@link
 * HushgramPreferenceFragment}, which extends it through the layers below, so these members are still the
 * fragment's to every caller. Split from the fragment by topic; a member that a layer above uses sits up
 * there with it.
 */
@SuppressWarnings("deprecation")
abstract class StoryAndTabChoiceRows extends SettingsChoiceRows {
    /** What Tint color and its custom color say while they rest (#875): the Material look's switch when it's the one in the way. */
    static String glassTintNeeds() {
        return Settings.GLASS_TAB_BAR.savedValue()
                ? L10n.t("Turn off Material look to use this choice.")
                : L10n.t("Turn on Glass tab bar to use this choice.");
    }

    static EmojiChoice emojiChoice(@Nullable String value) {
        for (EmojiChoice candidate : EmojiChoice.values()) if (candidate.name().equals(value)) return candidate;
        return EmojiChoice.PHONE;
    }

    /** What the emoji list calls [choice]. The packs keep their makers' names. */
    static String emojiLabel(EmojiChoice choice) {
        switch (choice) {
            case TWEMOJI:
                return "Twemoji";
            case OPENMOJI:
                return "OpenMoji";
            case BLOBMOJI:
                return "Blobmoji";
            case FILE:
                return L10n.t("An emoji font file");
            default:
                return L10n.t("Your phone's emoji");
        }
    }

    /**
     * The sentence under the emoji row for [choice], told the truth when [hindrance] keeps it off
     * Instagram's text: no font kept (a settings backup leaves it out), or no system app to give
     * Instagram's EmojiCompat its font (#946). Without one, Instagram's own text views still draw the
     * choice ({@link EmojiFonts#viewText}), so that sentence says some text keeps the phone's emoji.
     */
    static String emojiSummary(EmojiChoice choice, EmojiFonts.Hindrance hindrance) {
        if (hindrance == EmojiFonts.Hindrance.NOT_KEPT) {
            return L10n.t("The emoji file isn't on this phone, so your phone's emoji show. Settings backups leave it out, "
                    + "so choose it again here.");
        }
        String chosen;
        switch (choice) {
            case PHONE:
                return L10n.t("Your phone's emoji, or Google's with the switch above on. You can also download a free "
                        + "emoji pack or pick a color emoji font file.");
            case FILE:
                chosen = L10n.t("Emoji draw from the emoji font file you picked. Pick it again to change the file. "
                        + "Restart Instagram to see a change.");
                break;
            default:
                chosen = L10n.f("Emoji draw as %1$s, downloaded from its maker. Restart Instagram to see a change.",
                        L10n.isolate(emojiLabel(choice)));
        }
        if (hindrance != EmojiFonts.Hindrance.NO_FONT_PROVIDER) return chosen;
        return chosen + " " + L10n.t("No system app on this phone gives Instagram its emoji font, so some text keeps "
                + "your phone's emoji. On most phones that app is Google Play services.");
    }

    /** The sentence under the row for [choice]. */
    static String fontSummary(FontChoice choice) {
        switch (choice) {
            case SYSTEM:
                return L10n.t("Instagram's text uses your phone's font. Restart Instagram to see a change.");
            case FILE:
                return L10n.t("Instagram's text uses the font file you picked. Pick it again to change the file. "
                        + "Restart Instagram to see a change.");
            default:
                return L10n.t("Instagram's own font. You can also pick your phone's font or a .ttf or .otf file. "
                        + "Restart Instagram to see a change.");
        }
    }

    /** What the list calls [thickness]. */
    static String storyBarLabel(StoryBarThickness thickness) {
        return thickness == StoryBarThickness.THREE_TIMES ? L10n.t("Three times as thick") : L10n.t("Twice as thick");
    }

    /** What the list calls [badge]. */
    static String trayBadgeLabel(TrayBadge badge) {
        return badge == TrayBadge.VERIFIED ? L10n.t("Only verified accounts") : L10n.t("Only accounts that aren't verified");
    }

    /** What the list calls [tab]. */
    static String startTabLabel(StartTab tab) {
        switch (tab) {
            case ALWAYS_HOME:
                return L10n.t("Always Home");
            case SEARCH:
                return L10n.t("Search");
            case MESSAGES:
                return L10n.t("Messages");
            case REELS:
                return L10n.t("Reels");
            case ACTIVITY:
                return L10n.t("Activity");
            case PROFILE:
                return L10n.t("Profile");
            default:
                return L10n.t("Home");
        }
    }

    /** What the choice of [tab] does, for the row's summary. */
    static String startTabSummary(StartTab tab) {
        if (tab == StartTab.HOME) {
            return L10n.t("Instagram opens the way it always has, which can be Reels if you left it there.");
        }
        if (tab == StartTab.ALWAYS_HOME) {
            return L10n.t("Instagram opens on Home when you start it from its icon, even if you left it on Reels. "
                    + "A notification or a link still opens what it's for. Restart Instagram to see the change.");
        }
        return L10n.f("Instagram opens on %1$s when you start it from its icon. A notification or a link still opens "
                + "what it's for. If that tab isn't on your bar, it opens on Home. Restart Instagram to see the change.",
                L10n.isolate(startTabLabel(tab)));
    }

    /** What the bar looks like with [choice], for the row's summary. */
    static String tabBarLayoutSummary(TabBarLayoutChoice choice) {
        switch (choice) {
            case SWIPE:
                return L10n.t("Keeps the newer bar, with Messages on it, and you can swipe sideways between every tab, even "
                        + "if Instagram moves your account back to the older one. Restart Instagram to see the change.");
            case CLASSIC:
                return L10n.t("Keeps the older bar, with Create on it and Messages at the top of Home. Swiping only moves "
                        + "between Home and the screens beside it. Restart Instagram to see the change.");
            default:
                return L10n.t("Instagram picks the tab bar for your account, and it can switch between the two on its own.");
        }
    }

    /** What the list calls [time]. */
    static String holdTimeLabel(HoldTime time) {
        switch (time) {
            case HALF_SECOND:
                return L10n.t("Half a second");
            case ONE_AND_A_HALF_SECONDS:
                return L10n.t("1.5 seconds");
            default:
                return L10n.t("1 second");
        }
    }

    /** What the list calls [style]. */
    static String hapticStyleLabel(HapticStyle style) {
        switch (style) {
            case SYSTEM:
                return L10n.t("System tick");
            case SOFT:
                return L10n.t("Soft tick");
            case FULL:
                return L10n.t("Full tick");
            default:
                return L10n.t("Short tick");
        }
    }

    /** What a story's header says with [mode], for the row's summary. */
    static String storyTimeModeSummary(StoryTimeMode mode) {
        switch (mode) {
            case TIME_LEFT:
                return L10n.t("How long until the story expires, like 18h 14m left. Older stories show the date and time.");
            case TIME_POSTED:
                return L10n.t("Only the time the story was posted, like 3:45 PM. Stories posted before today show the date and time.");
            default:
                return L10n.t("The date and time the story was posted, like Oct 2, 3:45 PM.");
        }
    }

    /** Where the pill shows with [look] and how its list opens, for the row's summary. */
    static String storyMentionsLookSummary(StoryMentionsLook look) {
        switch (look) {
            case TOP_BAR:
                return L10n.t("The pill sits in the top bar next to the menu and reads like @1 mention. Its list opens from the bottom of the screen.");
            case TOP_BAR_SHORT:
                return L10n.t("The pill sits in the top bar next to the menu and shows only the count, like @1. Its list opens from the bottom of the screen.");
            case MENU:
                return L10n.t("The pill leaves the story. Its count is the first row of the story's three-dot menu, like @1 mention, and its list opens from the bottom of the screen. A story that mentions no one gets no row.");
            default:
                return L10n.t("The pill sits under the story's name and reads like 1 mention. Its list opens over the story.");
        }
    }

    /** Where the chip goes with [place], for the row's summary. */
    static String followLabelPlaceSummary(FollowLabelPlace place) {
        return place == FollowLabelPlace.UNDER_PICTURE
                ? L10n.t("A smaller chip, centered under the profile picture. A profile with no room there gets the small chip under the counts.")
                : L10n.t("The chip sits under the posts, followers and following counts.");
    }

    /** What full screen hides with [bars], for the row's summary. */
    static String hiddenBarsSummary(HiddenBars bars) {
        if (bars == HiddenBars.STATUS_BAR) {
            return L10n.t("Full screen Reels and Home hide only the status bar at the top. The navigation bar stays.");
        }
        if (bars == HiddenBars.NAVIGATION_BAR) {
            return L10n.t("Full screen Reels and Home hide only the navigation bar at the bottom. The status bar stays.");
        }
        return L10n.t("Full screen Reels and Home hide the status bar and the navigation bar.");
    }

    /** What the rings look like at [size], for the row's summary, with its share in Instagram's language's percent format. */
    static String storyRingSummary(StoryRingSize size) {
        if (size == StoryRingSize.INSTAGRAM) return L10n.t("The rings are the size Instagram picks for your screen.");
        return L10n.f("The rings are %1$s of the size Instagram picks for your screen.",
                L10n.isolate(NumberFormat.getPercentInstance(L10n.locale()).format(size.percent() / 100.0)));
    }

    /** What the list calls [color]. */
    static String storyRingColorLabel(StoryRingColor color) {
        switch (color) {
            case BLUE:
                return L10n.t("Blue");
            case TEAL:
                return L10n.t("Teal");
            case PURPLE:
                return L10n.t("Purple");
            case RED:
                return L10n.t("Red");
            case ORANGE:
                return L10n.t("Orange");
            case GOLD:
                return L10n.t("Gold");
            case CUSTOM:
                return L10n.t("Custom");
            default:
                return L10n.t("Instagram's colors");
        }
    }

    /** What the list calls [thickness]: its share in Instagram's language's percent format, or Instagram's own. */
    static String storyRingThicknessLabel(StoryRingThickness thickness) {
        if (thickness == StoryRingThickness.INSTAGRAM) return L10n.t("Instagram's thickness");
        return NumberFormat.getPercentInstance(L10n.locale()).format(thickness.percent() / 100.0);
    }

    /**
     * Which switch a greyed-out slider waits on: "Turn on Glass tab bar to use this slider." The switch
     * named is the one resting, found by walking up from the slider's own parent while that parent is
     * itself held by one above it, and it's named by its row's title on this page. Null when no row on
     * the page can name it, and the slider's summary keeps showing its value.
     */
    @Nullable
    String sliderReason(Setting<?> setting) {
        for (Setting<?> parent : setting.getParentSettings()) {
            boolean on = parent instanceof BooleanSetting && ((BooleanSetting) parent).savedValue();
            if (on && parent.isAvailable()) continue;
            if (!parent.isAvailable()) {
                // A greyed-out switch can't be turned on, so it's never the one named. When nothing
                // above it has a row here either, the next parent gets its turn.
                String above = sliderReason(parent);
                if (above != null) return above;
                continue;
            }
            Preference row = findPreference(parent.key);
            CharSequence title = row == null ? null : row.getTitle();
            if (title != null && title.length() > 0) return L10n.f("Turn on %1$s to use this slider.", title);
        }
        return null;
    }

    /**
     * The folder every save goes to. What's typed is cleaned before it's kept, so the row, the
     * setting and the next save all show the one folder name the save will use.
     */
    static FolderRow folderRow(Context context) {
        FolderRow row = new FolderRow(context);
        row.setKey(Settings.SAVE_FOLDER.key);
        row.setTitle(L10n.t("Save folder"));
        row.setDialogTitle(L10n.t("Save folder"));
        row.setDialogMessage(L10n.f("Choose a folder name under Movies and Pictures. Invalid characters become "
                + "underscores. Leave it blank to use the default folder, %1$s. For an SD card or anywhere else, "
                + "use Choose a folder.", L10n.isolate(SaveFolder.DEFAULT)));
        row.setPositiveButtonText(L10n.t("Save"));
        // Unset, Android fills in its own Cancel in the activity's language, which can differ
        // from Instagram's, and the dialog read "Speichern" next to "Cancel".
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setSingleLine(true);
        field.setHint(L10n.t("Folder name"));
        row.setText(Settings.SAVE_FOLDER.savedValue());
        row.setOnPreferenceChangeListener((preference, typed) -> {
            String raw = typed == null ? "" : typed.toString();
            if (raw.indexOf('/') >= 0 || raw.indexOf('\\') >= 0) {
                // This row only takes a name. Cleaned, a card's path would become a folder named
                // after it on internal storage, so the folder stays as it was.
                Utils.showToastShort(L10n.t("Use Choose a folder for a path or an SD card."));
                return false;
            }
            String clean = SaveFolder.sanitize(raw);
            if (clean.equals(raw)) return true;
            // Keeps the clean name in place of what was typed. The store changes, and the shared
            // page reads the setting from the row as it does for any change.
            ((FolderRow) preference).setText(clean);
            Utils.showToastShort(L10n.f("Folder set to %1$s.", L10n.isolate(clean)));
            return false;
        });
        return row;
    }

    /**
     * The folder media saved from a comment goes to in place of the save folder (#959), cleaned
     * the way the save folder is. Blank, the default, keeps it with every other save.
     */
    static FolderRow commentFolderRow(Context context) {
        FolderRow row = new CommentFolderRow(context);
        row.setKey(Settings.COMMENT_SAVE_FOLDER.key);
        row.setTitle(L10n.t("Comment media folder"));
        row.setDialogTitle(L10n.t("Comment media folder"));
        row.setDialogMessage(L10n.t("Photos, GIFs and videos you save from comments go to this folder, under Movies "
                + "and Pictures or inside the folder you picked. Invalid characters become underscores. Leave it "
                + "blank to keep them with your other saves."));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setSingleLine(true);
        field.setHint(L10n.t("Folder name"));
        row.setText(Settings.COMMENT_SAVE_FOLDER.savedValue());
        row.setOnPreferenceChangeListener((preference, typed) -> {
            String raw = typed == null ? "" : typed.toString();
            if (raw.indexOf('/') >= 0 || raw.indexOf('\\') >= 0) {
                Utils.showToastShort(L10n.t("Use Choose a comment media folder for a path."));
                return false;
            }
            String clean = SaveFolder.cleanName(raw);
            if (clean.equals(raw)) return true;
            ((FolderRow) preference).setText(clean);
            if (!clean.isEmpty()) Utils.showToastShort(L10n.f("Folder set to %1$s.", L10n.isolate(clean)));
            return false;
        });
        return row;
    }

    /**
     * The name every saved video gets, next to the folder it goes to. What's typed is cleaned the
     * way the folder is, and held to the gallery's naming, so the row, the setting and the next
     * save all show the one template the save will use.
     */
    /**
     * The place Spoof location reports, typed as a latitude and a longitude. Anything else is
     * refused with a toast and the place stays as it was.
     */
    static PlaceRow placeRow(Context context) {
        PlaceRow row = new PlaceRow(context);
        row.setKey(Settings.SPOOF_LOCATION_PLACE.key);
        row.setTitle(L10n.t("Place"));
        row.setDialogTitle(L10n.t("Place"));
        row.setDialogMessage(L10n.t("The latitude and the longitude in degrees, with a comma between them, "
                + "like 40.758, -73.9855. North and east are positive, south and west negative. A map app shows "
                + "both when you press and hold a spot."));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setSingleLine(true);
        field.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        field.setTextDirection(View.TEXT_DIRECTION_LTR);
        field.setHint("40.758, -73.9855");
        row.setText(Settings.SPOOF_LOCATION_PLACE.savedValue());
        row.setOnPreferenceChangeListener((preference, typed) -> {
            String text = typed == null ? "" : typed.toString().trim();
            if (text.isEmpty() || SpoofLocation.parse(text) != null) return true;
            Utils.showToastShort(L10n.t("That isn't a place. Type latitude, longitude."));
            return false;
        });
        return row;
    }

    /**
     * The server App-only proxy sends Instagram through. What's typed is saved as host:port (no
     * scheme, no closing slash), and what isn't a server is refused with a toast.
     */
    static ProxyServerRow proxyServerRow(Context context) {
        ProxyServerRow row = new ProxyServerRow(context);
        row.setKey(Settings.APP_PROXY_SERVER.key);
        row.setTitle(L10n.t("Proxy server"));
        row.setDialogTitle(L10n.t("Proxy server"));
        row.setDialogMessage(L10n.t("An HTTP proxy's address and port, with a colon between them, like "
                + "192.168.1.10:8080. Proxies that need a password, and SOCKS proxies, don't work here. "
                + "Instagram needs a restart to use it."));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setSingleLine(true);
        field.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        field.setTextDirection(View.TEXT_DIRECTION_LTR);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        field.setHint("192.168.1.10:8080");
        row.setText(Settings.APP_PROXY_SERVER.savedValue());
        row.setOnPreferenceChangeListener((preference, typed) -> {
            String raw = typed == null ? "" : typed.toString();
            String server = AppProxy.normalize(raw);
            if (server == null) {
                Utils.showToastShort(L10n.t("That isn't a proxy server. Try 10.0.0.2:8080."));
                return false;
            }
            if (server.equals(raw)) return true;
            // Keeps the plain host:port in place of what was typed, as the sharing domain row does.
            ((ProxyServerRow) preference).setText(server);
            return false;
        });
        return row;
    }

    /**
     * The domain Sanitize sharing links moves links to instagram.com to. What's typed is saved
     * bare (no scheme, no closing slash), and what isn't a domain is refused with a toast.
     */
    static SharingDomainRow sharingDomainRow(Context context) {
        SharingDomainRow row = new SharingDomainRow(context);
        row.setKey(Settings.SHARING_DOMAIN.key);
        row.setTitle(L10n.t("Sharing domain"));
        row.setDialogTitle(L10n.t("Sharing domain"));
        row.setDialogMessage(L10n.t("Links to instagram.com that you copy or share go out on this domain "
                + "instead, for a site that shows Instagram posts and reels in chat apps. Type the domain alone, "
                + "like example.com. Leave it blank to keep instagram.com."));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setSingleLine(true);
        field.setHint("example.com");
        row.setText(Settings.SHARING_DOMAIN.savedValue());
        row.setOnPreferenceChangeListener((preference, typed) -> {
            String raw = typed == null ? "" : typed.toString();
            String domain = SharingDomain.normalize(raw);
            if (domain == null) {
                Utils.showToastShort(L10n.t("That isn't a domain. Try one like example.com."));
                return false;
            }
            if (domain.equals(raw)) return true;
            // Keeps the bare domain in place of what was typed, as the file name row does.
            ((SharingDomainRow) preference).setText(domain);
            return false;
        });
        return row;
    }

    /**
     * Home header text (#454): words of your own at the top of Home in place of Instagram's logo.
     * What's typed is saved cleaned (one line, at most {@link HeaderText#MAX_LENGTH} characters), and
     * blank keeps the logo.
     */
    static HeaderTextRow headerTextRow(Context context) {
        HeaderTextRow row = new HeaderTextRow(context);
        row.setKey(Settings.HEADER_TEXT.key);
        row.setTitle(L10n.t("Home header text"));
        row.setDialogTitle(L10n.t("Home header text"));
        row.setDialogMessage(L10n.f("Words of your own at the top of Home, in place of Instagram's logo. Up to %1$d "
                + "characters. Leave it blank to keep the logo.", HeaderText.MAX_LENGTH));
        row.setPositiveButtonText(L10n.t("Save"));
        row.setNegativeButtonText(L10n.t("Cancel"));
        EditText field = row.getEditText();
        field.setSingleLine(true);
        field.setHint(L10n.t("Your words"));
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(HeaderText.MAX_LENGTH * 2)});
        row.setText(Settings.HEADER_TEXT.savedValue());
        return row;
    }

    static final class StoryBarRow extends ListPreference {
        StoryBarRow(Context context) {
            super(context);
        }

        /** The summary is the thickness chosen. */
        @Override
        public void setValue(String value) {
            super.setValue(value);
            StoryBarThickness thickness = StoryBarThickness.TWICE;
            for (StoryBarThickness candidate : StoryBarThickness.values()) {
                if (candidate.name().equals(value)) thickness = candidate;
            }
            setSummary(storyBarLabel(thickness));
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

    static final class TrayBadgeRow extends ListPreference {
        TrayBadgeRow(Context context) {
            super(context);
        }

        /** The summary is the choice. */
        @Override
        public void setValue(String value) {
            super.setValue(value);
            TrayBadge badge = TrayBadge.UNVERIFIED;
            for (TrayBadge candidate : TrayBadge.values()) {
                if (candidate.name().equals(value)) badge = candidate;
            }
            setSummary(trayBadgeLabel(badge));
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

    static final class HoldTimeRow extends ListPreference {
        HoldTimeRow(Context context) {
            super(context);
        }

        /** The summary is the time chosen. */
        @Override
        public void setValue(String value) {
            super.setValue(value);
            HoldTime time = HoldTime.ONE_SECOND;
            for (HoldTime candidate : HoldTime.values()) {
                if (candidate.name().equals(value)) time = candidate;
            }
            setSummary(holdTimeLabel(time));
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

    static final class HapticStyleRow extends ListPreference {
        HapticStyleRow(Context context) {
            super(context);
        }

        /** The summary is the tick chosen. */
        @Override
        public void setValue(String value) {
            super.setValue(value);
            HapticStyle style = HapticStyle.SYSTEM;
            for (HapticStyle candidate : HapticStyle.values()) {
                if (candidate.name().equals(value)) style = candidate;
            }
            setSummary(hapticStyleLabel(style));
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

    static final class FontRow extends ListPreference {
        FontRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        /** The summary is the sentence for the font chosen, not the entry. */
        void showSummary() {
            FontChoice choice = FontChoice.INSTAGRAM;
            for (FontChoice candidate : FontChoice.values()) {
                if (candidate.name().equals(getValue())) choice = candidate;
            }
            setSummary(fontSummary(choice));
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

    static final class EmojiRow extends ListPreference {
        EmojiRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        /** The summary is the sentence for the emoji chosen, not the entry. */
        void showSummary() {
            EmojiChoice choice = emojiChoice(getValue());
            setSummary(emojiSummary(choice, EmojiFonts.hindrance(getContext(), choice)));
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

    static final class TabBarLayoutRow extends ListPreference {
        TabBarLayoutRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        /** The summary is the sentence for the bar chosen, not the entry. */
        void showSummary() {
            TabBarLayoutChoice choice = TabBarLayoutChoice.INSTAGRAM;
            for (TabBarLayoutChoice candidate : TabBarLayoutChoice.values()) {
                if (candidate.name().equals(getValue())) choice = candidate;
            }
            setSummary(tabBarLayoutSummary(choice));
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

    static final class StartTabRow extends ListPreference {
        StartTabRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        /** The summary is the sentence for the tab chosen, not the entry. */
        void showSummary() {
            StartTab tab = StartTab.HOME;
            for (StartTab candidate : StartTab.values()) {
                if (candidate.name().equals(getValue())) tab = candidate;
            }
            setSummary(startTabSummary(tab));
        }

        /**
         * Lists the tabs to choose from. Activity is on the bar only while Show the Activity tab puts
         * it there, so it's listed then, or while it's the tab chosen, and the switch sits on the same
         * page, so the list is made again each time it opens.
         */
        void listChoices() {
            boolean activity = Settings.SHOW_ACTIVITY_TAB.savedValue() || StartTab.ACTIVITY.name().equals(getValue());
            List<CharSequence> entries = new ArrayList<>();
            List<CharSequence> values = new ArrayList<>();
            for (StartTab tab : StartTab.values()) {
                if (tab == StartTab.ACTIVITY && !activity) continue;
                entries.add(startTabLabel(tab));
                values.add(tab.name());
            }
            setEntries(entries.toArray(new CharSequence[0]));
            setEntryValues(values.toArray(new CharSequence[0]));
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
            listChoices();
            super.showDialog(state);
            if (getDialog() instanceof AlertDialog) ScreenColors.dialog((AlertDialog) getDialog());
        }
    }

    static final class FollowLabelPlaceRow extends ListPreference {
        FollowLabelPlaceRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            FollowLabelPlace place = FollowLabelPlace.UNDER_COUNTS;
            for (FollowLabelPlace candidate : FollowLabelPlace.values()) {
                if (candidate.name().equals(getValue())) place = candidate;
            }
            // Greyed, it names the switch to turn on first: the label's while that's off, since the
            // chip row rests with it then and can't be turned on.
            setSummary(Settings.FOLLOW_LABEL_PLACE.isAvailable()
                    ? followLabelPlaceSummary(place)
                    : !Settings.SHOW_FRIENDSHIP_STATUS.savedValue()
                            ? L10n.t("Turn on Show if a profile follows you to use this choice.")
                            : L10n.t("Turn on Show it as a chip to use this choice."));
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

    static final class HiddenBarsRow extends ListPreference {
        HiddenBarsRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            HiddenBars bars = HiddenBars.BOTH;
            for (HiddenBars candidate : HiddenBars.values()) {
                if (candidate.name().equals(getValue())) bars = candidate;
            }
            setSummary(Settings.FULL_SCREEN_HIDES.isAvailable()
                    ? hiddenBarsSummary(bars)
                    : L10n.t("Turn on Full screen Reels, Full screen Home or Full screen Messages to use this choice."));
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

    static final class OverlayLookRow extends ChoiceRow<OverlayLook> {
        OverlayLookRow(Context context, EnumSetting<OverlayLook> setting, OverlayLook[] looks, String[] summaries,
                String needs) {
            super(context, setting, looks, summaries, needs);
        }
    }

    /** A list of [choices] for an enum [setting], [summaries] saying what each one is, and [needs] while its switch is off. */
    static class ChoiceRow<E extends Enum<E>> extends ListPreference {
        private final EnumSetting<E> setting;
        private final E[] choices;
        private final String[] summaries;
        private final String needs;

        ChoiceRow(Context context, EnumSetting<E> setting, E[] choices, String[] summaries, String needs) {
            super(context);
            this.setting = setting;
            this.choices = choices;
            this.summaries = summaries;
            this.needs = needs;
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            if (setting == null) return;
            E chosen = choices[0];
            for (E candidate : choices) {
                if (candidate.name().equals(getValue())) chosen = candidate;
            }
            setSummary(setting.isAvailable() ? summaries[chosen.ordinal()] : needs);
        }

        /** Every choice's name over what it does, for the row's "?" (#1146), or null when the row has no lines. */
        @Nullable
        String choicesHelp() {
            CharSequence[] labels = getEntries();
            if (summaries == null || labels == null || labels.length != choices.length) return null;
            StringBuilder help = new StringBuilder();
            for (int i = 0; i < choices.length; i++) {
                int at = choices[i].ordinal();
                if (at >= summaries.length || TextUtils.isEmpty(summaries[at])) continue;
                if (help.length() > 0) help.append("\n\n");
                help.append(labels[i]).append('\n').append(summaries[at]);
            }
            return help.length() == 0 ? null : help.toString();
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

    static final class StoryMentionsLookRow extends ListPreference {
        StoryMentionsLookRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            StoryMentionsLook look = StoryMentionsLook.UNDER_NAME;
            for (StoryMentionsLook candidate : StoryMentionsLook.values()) {
                if (candidate.name().equals(getValue())) look = candidate;
            }
            setSummary(Settings.STORY_MENTIONS_LOOK.isAvailable()
                    ? storyMentionsLookSummary(look)
                    : L10n.t("Turn on See who a story mentions to use this choice."));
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

    static final class StoryTimeModeRow extends ListPreference {
        StoryTimeModeRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            StoryTimeMode mode = StoryTimeMode.DATE_AND_TIME;
            for (StoryTimeMode candidate : StoryTimeMode.values()) {
                if (candidate.name().equals(getValue())) mode = candidate;
            }
            setSummary(Settings.STORY_TIME_MODE.isAvailable()
                    ? storyTimeModeSummary(mode)
                    : L10n.t("Turn on Show a story's exact time to use this choice."));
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
     * The story ring size's row. Its summary follows its value, as the playback quality's does, and
     * it answers that summary itself: ListPreference runs its summary through String.format, and a
     * share such as "130%" is no format.
     */
    static final class StoryRingRow extends ListPreference {
        @Nullable
        private String summary;

        StoryRingRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            StoryRingSize size = StoryRingSize.INSTAGRAM;
            for (StoryRingSize candidate : StoryRingSize.values()) {
                if (candidate.name().equals(getValue())) size = candidate;
            }
            summary = Settings.STORY_RING_SCALE.isAvailable()
                    ? storyRingSummary(size)
                    : L10n.t("Turn on Story ring size to use this choice.");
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

    /**
     * The story ring color's row. Its summary is the color chosen, or what to turn on while the
     * switch above it is off, and it answers that summary itself as the ring size's row does.
     */
    static final class StoryRingColorRow extends ListPreference {
        @Nullable
        private String summary;

        StoryRingColorRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            StoryRingColor color = StoryRingColor.INSTAGRAM;
            for (StoryRingColor candidate : StoryRingColor.values()) {
                if (candidate.name().equals(getValue())) color = candidate;
            }
            summary = Settings.STORY_RING_COLOR.isAvailable()
                    ? storyRingColorLabel(color)
                    : L10n.t("Turn on Story ring size to use this choice.");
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

    /**
     * The story ring thickness's row. Its summary is the thickness chosen, or what to turn on while
     * the switch above it is off, and it answers that summary itself as the ring size's row does.
     */
    static final class StoryRingThicknessRow extends ListPreference {
        @Nullable
        private String summary;

        StoryRingThicknessRow(Context context) {
            super(context);
        }

        @Override
        public void setValue(String value) {
            super.setValue(value);
            showSummary();
        }

        void showSummary() {
            StoryRingThickness thickness = StoryRingThickness.INSTAGRAM;
            for (StoryRingThickness candidate : StoryRingThickness.values()) {
                if (candidate.name().equals(getValue())) thickness = candidate;
            }
            summary = Settings.STORY_RING_THICKNESS.isAvailable()
                    ? storyRingThicknessLabel(thickness)
                    : L10n.t("Turn on Story ring size to use this choice.");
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

    /**
     * A color typed for Custom under Ring color (#696): the one the ring starts from, or the one it
     * fades into. Its summary is the color saved, that none is yet, or what to turn on while the
     * switch above it is off. Only the end color may be left empty.
     */
    static final class StoryRingCustomRow extends ValidatedEditRow {
        private final StringSetting setting;

        StoryRingCustomRow(Context context, StringSetting setting, String hint) {
            super(context);
            this.setting = setting;
            setKey(setting.key);
            setPositiveButtonText(L10n.t("Save"));
            setNegativeButtonText(L10n.t("Cancel"));
            EditText field = getEditText();
            field.setSingleLine(true);
            field.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            field.setTextDirection(View.TEXT_DIRECTION_LTR);
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
            field.setHint(hint);
            setText(setting.savedValue());
        }

        private boolean end() {
            return setting == Settings.STORY_RING_CUSTOM_END;
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            showSummary();
        }

        void showSummary() {
            if (setting == null) return;
            String color = CustomAccent.normalize(getText());
            if (!setting.isAvailable()) setSummary(L10n.t("Turn on Story ring size to use this choice."));
            else if (color != null) setSummary(color);
            else if (end()) setSummary(L10n.t("None. The ring is one solid color."));
            else setSummary(L10n.t("None yet. Custom keeps Instagram's colors until you type one."));
        }

        @Override
        protected void onBindView(View view) {
            super.onBindView(view);
            showAllText(view);
            ScreenColors.row(view, this);
            view.setAccessibilityDelegate(new RowSemantics(this, Button.class));
        }

        @Override String validatedValue(String typed) {
            if (end() && (typed == null || typed.trim().isEmpty())) return "";
            return CustomAccent.normalize(typed);
        }

        @Override String validationError() {
            return L10n.t("That isn't a color. Try #4A6B82.");
        }
    }

    /** Tint color (#875), whose summary names the switch in the way while it rests. */
    static final class GlassTintRow extends ChoiceRow<GlassTint> {
        GlassTintRow(Context context, String[] summaries) {
            super(context, Settings.GLASS_TAB_BAR_TINT, GlassTint.values(), summaries, null);
        }

        @Override
        void showSummary() {
            super.showSummary();
            if (!Settings.GLASS_TAB_BAR_TINT.isAvailable()) setSummary(glassTintNeeds());
        }
    }

    /**
     * The color typed for Custom under Tint color (#875). Its summary is the color saved, that none is yet, or
     * which switch to change while the tint rests.
     */
    static final class GlassTintCustomRow extends ValidatedEditRow {
        GlassTintCustomRow(Context context) {
            super(context);
            setKey(Settings.GLASS_TAB_BAR_TINT_CUSTOM.key);
            setPositiveButtonText(L10n.t("Save"));
            setNegativeButtonText(L10n.t("Cancel"));
            EditText field = getEditText();
            field.setSingleLine(true);
            field.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            field.setTextDirection(View.TEXT_DIRECTION_LTR);
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
            field.setHint("#4A6B82");
            setText(Settings.GLASS_TAB_BAR_TINT_CUSTOM.savedValue());
        }

        @Override
        public void setText(String text) {
            super.setText(text);
            showSummary();
        }

        void showSummary() {
            String color = CustomAccent.normalize(getText());
            if (!Settings.GLASS_TAB_BAR_TINT_CUSTOM.isAvailable()) setSummary(glassTintNeeds());
            else if (color != null) setSummary(color);
            else setSummary(L10n.t("None yet. Custom keeps Instagram's colors until you type one."));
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
}
