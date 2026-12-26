/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.category;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.mark;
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
                L10n.t("How you open HushGram and lay out settings."));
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
        SwitchPreference pauseShortcut = toggle(context, Settings.PAUSE_SHORTCUT, L10n.t("Pause shortcut on the app icon"),
                L10n.t("Adds Pause HushGram to the menu you get by holding Instagram's icon. A tap pauses HushGram and restarts Instagram. While it's paused, the same shortcut turns it back on."));
        pauseShortcut.setOnPreferenceChangeListener((preference, value) -> {
            // Posted, so the shortcut follows the value this change saves.
            Utils.runOnMainThread(() -> SettingsEntry.shortcutSwitchChanged(context));
            return true;
        });
        entry.addPreference(pauseShortcut);
        entry.addPreference(toggle(context, Settings.SETTINGS_LOGO_PRESS, L10n.t("Open settings from the logo"),
                wayInSummary(Settings.SETTINGS_LOGO_PRESS)));
        entry.addPreference(toggle(context, Settings.HIDE_MENU_ROW, L10n.t("Hide the HushGram row in Instagram's menu"),
                wayInSummary(Settings.HIDE_MENU_ROW)));
        entry.addPreference(toggle(context, Settings.CATEGORY_PAGES, L10n.t("Expandable categories"),
                L10n.t("Tap a category to show or hide its settings on this page.")));
        SwitchPreference ownPage = toggle(context, Settings.CATEGORY_OWN_PAGE, L10n.t("Categories on their own page"),
                L10n.t("With Expandable categories on, a tap opens a category on a page of its own. Back takes you to the list."));
        ownPage.setOnPreferenceChangeListener((preference, value) -> {
            // Posted, so the page follows the value this change saves.
            Utils.runOnMainThread(() -> page.ownPagesChanged(entry));
            return true;
        });
        entry.addPreference(ownPage);
        SwitchPreference descriptions = toggle(context, Settings.DESCRIPTIONS_BEHIND_INFO,
                L10n.t("Descriptions behind an info button"),
                L10n.t("Shows each switch by its name alone. Tap the ? next to a name to read what it does."));
        descriptions.setOnPreferenceChangeListener((preference, value) -> {
            // Posted, so the rows bind with the value this change saves.
            Utils.runOnMainThread(page::rebindRows);
            return true;
        });
        entry.addPreference(descriptions);
        SwitchPreference black = toggle(context, Settings.SETTINGS_BLACK_LOOK, L10n.t("Black settings page"),
                L10n.t("Black rows and dialogs, with HushGram's name at the top."));
        black.setOnPreferenceChangeListener((preference, value) -> {
            // Posted, so the page redraws with the value this change saves.
            Utils.runOnMainThread(page::applyLook);
            return true;
        });
        entry.addPreference(black);
        SwitchPreference light = toggle(context, Settings.SETTINGS_LIGHT_LOOK, L10n.t("Light settings page"),
                L10n.t("White rows and dialogs, with HushGram's name at the top. Takes the place of Black settings page while it's on."));
        light.setOnPreferenceChangeListener((preference, value) -> {
            // Posted, so the page redraws with the value this change saves.
            Utils.runOnMainThread(page::applyLook);
            return true;
        });
        entry.addPreference(light);
        SwitchPreference follow = toggle(context, Settings.SETTINGS_FOLLOW_DARK_MODE, L10n.t("Settings page follows dark mode"),
                L10n.t("White while Instagram is light and dark while it's dark. Takes the place of Light settings page while it's on."));
        follow.setOnPreferenceChangeListener((preference, value) -> {
            // Posted, so the page redraws with the value this change saves.
            Utils.runOnMainThread(page::applyLook);
            return true;
        });
        entry.addPreference(follow);
        SwitchPreference instagram = toggle(context, Settings.SETTINGS_INSTAGRAM_LOOK, L10n.t("Instagram settings page"),
                L10n.t("Plain rows, switches and colors like Instagram's own settings, dark or light as Instagram is. Takes the place of Black settings page and Light settings page while it's on."));
        instagram.setOnPreferenceChangeListener((preference, value) -> {
            // Posted, so the page redraws with the value this change saves.
            Utils.runOnMainThread(page::applyLook);
            return true;
        });
        entry.addPreference(instagram);
        SwitchPreference material = toggle(context, Settings.SETTINGS_MATERIAL_SWITCHES, L10n.t("Material 3 switches"),
                L10n.t("Android's Material 3 switches on this page. They're outlined with a small handle when off, and filled with a bigger handle when on."));
        material.setOnPreferenceChangeListener((preference, value) -> {
            // Posted, so the rows redraw with the value this change saves.
            Utils.runOnMainThread(page::applyLook);
            return true;
        });
        entry.addPreference(material);
        // The header those pages put at the top: its logo and name can be your own (#872).
        entry.addPreference(mark(page.settingsLogoRow(context), SettingsIcons.STORIES));
        entry.addPreference(mark(page.settingsNameRow(context), SettingsIcons.WRITING));
        entry.addPreference(mark(page.resetSettingsHeaderRow(context), SettingsIcons.APPEARANCE));
    }
}
