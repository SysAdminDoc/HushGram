/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.category;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.navigationRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.profileMenuRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.settingsLanguageRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.toggle;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.wayInSummary;

import android.content.Context;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;

import java.util.Set;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;

/** Builds the Settings entry category of HushGram settings. */
final class EntryCategory {
    private EntryCategory() { }

    static void add(HushgramPreferenceFragment page, PreferenceScreen screen, Context context, Set<PatchFamily> build) {
        PreferenceCategory entry = category(screen, L10n.t("Settings entry"), SettingsIcons.SETTINGS,
                L10n.t("Ways to open HushGram, description controls and how this page looks."));
        // Every build has it: the language these screens and HushGram's messages come out in (#947).
        entry.addPreference(settingsLanguageRow(context));
        entry.addPreference(navigationRow(context));
        entry.addPreference(profileMenuRow(context));
        // Each way in has a switch, and the last one still on stays on (HushFacebook#146).
        SwitchPreference shortcut = toggle(context, Settings.SETTINGS_SHORTCUT,
                L10n.t("Settings shortcut on the app icon"), wayInSummary(Settings.SETTINGS_SHORTCUT));
        shortcut.setOnPreferenceChangeListener((preference, value) -> {
            // Posted, so the shortcut follows the value this change saves.
            Utils.runOnMainThread(() -> SettingsEntry.shortcutSwitchChanged(context));
            return true;
        });
        entry.addPreference(shortcut);
        entry.addPreference(toggle(context, Settings.SETTINGS_LOGO_PRESS, L10n.t("Open settings from the logo"),
                wayInSummary(Settings.SETTINGS_LOGO_PRESS)));
        entry.addPreference(toggle(context, Settings.HIDE_MENU_ROW, L10n.t("Hide the HushGram row in Instagram's menu"),
                wayInSummary(Settings.HIDE_MENU_ROW)));
        SwitchPreference descriptions = toggle(context, Settings.DESCRIPTIONS_BEHIND_INFO,
                L10n.t("Patch descriptions behind a question mark"),
                L10n.t("Shows patch and setting descriptions only when you tap the ? icon next to a title."));
        descriptions.setOnPreferenceChangeListener((preference, value) -> {
            // Posted, so the rows bind with the value this change saves.
            Utils.runOnMainThread(page::rebindRows);
            return true;
        });
        entry.addPreference(descriptions);
        SwitchPreference follow = toggle(context, Settings.SETTINGS_FOLLOW_DARK_MODE, L10n.t("Settings page follows dark mode"),
                L10n.t("White while Instagram is light and dark while it's dark. Off keeps the page dark."));
        follow.setOnPreferenceChangeListener((preference, value) -> {
            // Posted, so the page redraws with the value this change saves.
            Utils.runOnMainThread(page::applyLook);
            return true;
        });
        entry.addPreference(follow);
        SwitchPreference material = toggle(context, Settings.SETTINGS_MATERIAL_SWITCHES, L10n.t("Material 3 switches"),
                L10n.t("Android's Material 3 switches on this page. They're outlined with a small handle when off, and filled with a bigger handle when on."));
        material.setOnPreferenceChangeListener((preference, value) -> {
            // Posted, so the rows redraw with the value this change saves.
            Utils.runOnMainThread(page::applyLook);
            return true;
        });
        entry.addPreference(material);
    }
}
