/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.category;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.toggle;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.instagram.misc.NotificationGroups;
import app.hushgram.extension.instagram.settings.SettingsRowBasics.Row;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;

/**
 * Builds the Notifications category of HushGram settings: Instagram's notifications in the shade, and
 * what its Notifications page lists.
 */
final class NotificationsCategory {
    private NotificationsCategory() { }

    static void add(HushgramPreferenceFragment page, PreferenceScreen screen, Context context, Set<PatchFamily> build) {
        boolean groups = build.contains(PatchFamily.NOTIFICATION_GROUPS);
        boolean suggestions = build.contains(PatchFamily.PROFILE_SUGGESTIONS);
        boolean bubbles = build.contains(PatchFamily.CHAT_BUBBLES);
        if (!groups && !suggestions && !bubbles) return;
        PreferenceCategory notifications = category(screen, L10n.t("Notifications"), SettingsIcons.NOTIFICATIONS,
                groups && suggestions
                        ? L10n.t("Group or mute Instagram's notifications, and take suggestions off the Notifications page.")
                        : groups ? L10n.t("Group or mute Instagram's notifications so they don't pile up.")
                        : suggestions ? L10n.t("Take suggestions and Featured off the Notifications page.")
                        : L10n.t("Let a chat's notifications open as a bubble over other apps."));
        if (groups) {
            SwitchPreference grouping = toggle(context, Settings.GROUP_NOTIFICATIONS, L10n.t("Group notifications"),
                    L10n.t("Puts every notification from Instagram in one group that shows how many it holds, so they "
                            + "don't fill your notification shade. Tapping one still opens it."));
            // Turned off, HushGram's summaries come down at once. The notifications under them stay.
            grouping.setOnPreferenceChangeListener((row, value) -> {
                if (Boolean.FALSE.equals(value)) NotificationGroups.switchedOff(row.getContext());
                return true;
            });
            notifications.addPreference(grouping);
            notifications.addPreference(toggle(context, Settings.GROUP_NOTIFICATIONS_BY_TYPE, L10n.t("Group by type"),
                    L10n.t("A group for each kind of notification, such as comments or messages, in place of one group.")));
            // Muting works with grouping off, so this row doesn't hang under the switch.
            notifications.addPreference(page.mutedChannelsRow(context));
            // A reaction's push alone, which no channel tells apart from a message's (#1248).
            if (PatchFamily.reactionPushesInBuild()) {
                notifications.addPreference(toggle(context, Settings.MUTE_REACTION_PUSHES,
                        L10n.t("Mute reaction notifications"),
                        L10n.t("No notification when someone reacts to or likes your message in a chat. "
                                + "The reaction still shows in the chat. Other message notifications stay.")));
            }
        }
        if (bubbles) {
            notifications.addPreference(toggle(context, Settings.CHAT_BUBBLES, L10n.t("Chat bubbles"),
                    L10n.t("A chat's message notification gets Android's bubble button, so the chat can float over "
                            + "other apps. Hidden and locked chats never get one. Needs Android 11 or newer.")));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) notifications.addPreference(bubbleSettingsRow(context));
        }
        // Hide suggested people's switches for the Notifications page. They sat under Profiles,
        // with the family's other rows, and a search for Profiles still finds them.
        if (suggestions) {
            notifications.addPreference(toggle(context, Settings.HIDE_FOLLOW_BACK_SUGGESTIONS,
                    L10n.t("Hide People you don't follow back"),
                    L10n.t("Takes the People you don't follow back section off the bottom of your notifications. "
                            + "Notifications about new followers stay.")));
            notifications.addPreference(toggle(context, Settings.HIDE_NOTIFICATION_SUGGESTIONS,
                    L10n.t("Hide suggestions in notifications"),
                    L10n.t("Takes rows that only suggest something off your notifications, like a thread from an "
                            + "account you don't follow or someone you might know. Likes, comments, mentions and "
                            + "new followers stay.")));
            notifications.addPreference(toggle(context, Settings.HIDE_NOTIFICATION_CHANNEL_INVITES,
                    L10n.t("Hide channel invites in notifications"),
                    L10n.t("Takes invites to join someone's channel off your notifications. Everything else stays.")));
            notifications.addPreference(toggle(context, Settings.HIDE_NOTIFICATION_FEATURED,
                    L10n.t("Hide Featured in notifications"),
                    L10n.t("Takes the Featured section off the top of your notifications, the posts and threads "
                            + "Instagram picks to show you there. Everything under it stays.")));
            // The kinds the switches above don't name, picked one by one from what this phone has seen (#756).
            notifications.addPreference(page.hiddenKindsRow(context));
            notifications.addPreference(toggle(context, Settings.HIDE_FEATURED_DOT,
                    L10n.t("Keep Featured off the heart's dot"),
                    L10n.t("Stops the red dot on the heart from showing up for Featured alone. Likes, comments and "
                            + "new followers still light it.")));
            notifications.addPreference(toggle(context, Settings.HIDE_HEART_BADGE,
                    L10n.t("Hide the heart's badge"),
                    L10n.t("The red dot and the popup with numbers on the heart don't show, so likes, comments and "
                            + "replies wait until you open it. Messages keep their badge.")));
            // A local Clear all on the page (#1291), offered once its hooks went in.
            if (PatchFamily.clearNotificationsInBuild()) {
                notifications.addPreference(toggle(context, Settings.CLEAR_NOTIFICATIONS,
                        L10n.t("Clear all button in notifications"),
                        L10n.t("Puts a Clear all button on your notifications. A tap hides every notification there "
                                + "now, on this phone only, and new ones still show up. Hold the button to bring the "
                                + "cleared ones back. Instagram isn't told.")));
            }
        }
    }

    /**
     * The row that opens Android's bubble page for Instagram (#1072). Android shows a chat's bubble
     * only once bubbles are allowed there, and some phones tuck that page away.
     */
    private static Row bubbleSettingsRow(Context context) {
        Row row = new Row(context);
        row.setKey(BUBBLE_SETTINGS_KEY);
        row.setPersistent(false);
        row.setTitle(L10n.t("Android bubble settings"));
        row.setSummary(L10n.t("Opens Android's bubble page for Instagram. A chat's bubble shows only once bubbles are allowed there."));
        row.setOnPreferenceClickListener(tapped -> {
            openBubbleSettings(tapped.getContext());
            return true;
        });
        return row;
    }

    static final String BUBBLE_SETTINGS_KEY = "hushgram_android_bubble_settings";

    /**
     * Android's pages for Instagram's bubbles, the closest first: its bubble page, its notification
     * page, then its app info. Each in a task of its own: Samsung's settings can otherwise reuse a
     * screen it had open for another deep link.
     */
    static List<Intent> bubbleSettingsPages(String packageName) {
        List<Intent> pages = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pages.add(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName));
        }
        pages.add(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName));
        pages.add(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)));
        for (Intent page : pages) page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        return pages;
    }

    /** Opens the first of {@link #bubbleSettingsPages} this phone has, or says it couldn't. */
    static boolean openBubbleSettings(Context context) {
        PackageManager packages = context.getPackageManager();
        for (Intent page : bubbleSettingsPages(context.getPackageName())) {
            try {
                if (packages.resolveActivity(page, 0) == null) continue;
                context.startActivity(page);
                return true;
            } catch (ActivityNotFoundException | SecurityException missing) {
                Logger.printInfo(() -> "Android's page " + page.getAction() + " didn't open");
            }
        }
        Utils.showToastShort(L10n.t("Couldn't open that one."));
        return false;
    }

    /** The rows that moved here from Profiles, which a search for that word still finds. */
    static boolean movedFromProfiles(String key) {
        return Settings.HIDE_FOLLOW_BACK_SUGGESTIONS.key.equals(key)
                || Settings.HIDE_NOTIFICATION_SUGGESTIONS.key.equals(key)
                || Settings.HIDE_NOTIFICATION_FEATURED.key.equals(key)
                || Settings.HIDE_FEATURED_DOT.key.equals(key)
                || Settings.HIDE_HEART_BADGE.key.equals(key);
    }
}
