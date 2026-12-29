/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.category;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.mark;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.toggle;

import android.content.Context;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;

import java.util.Set;

import app.hushgram.extension.instagram.direct.ChatAccounts;
import app.hushgram.extension.instagram.settings.SettingsRowBasics.Row;
import app.hushgram.extension.shared.L10n;

/** Builds the Settings backup category of HushGram settings. */
final class BackupCategory {
    private BackupCategory() { }

    static void add(HushgramPreferenceFragment page, PreferenceScreen screen, Context context, Set<PatchFamily> build) {
        PreferenceCategory backup = category(screen, L10n.t("Settings backup"), SettingsIcons.TOOLS,
                L10n.t("Save your HushGram choices to a file, or bring them back."));
        // Export and Import sit on the home page, at the bottom (#984, #970), and the category's own
        // page and a search show them here. These orders keep this page's order.
        page.exportConfiguration = new Row(context);
        page.exportConfiguration.setKey(HushgramPreferenceFragment.EXPORT_ROW_KEY);
        page.exportConfiguration.setOrder(HushgramPreferenceFragment.EXPORT_ORDER);
        page.exportConfiguration.setPersistent(false);
        page.exportConfiguration.setTitle(L10n.t("Export HushGram settings"));
        // With the profile picture patch in, the file carries the saved profiles too, and with Save
        // comments in, the saved comments (#1243).
        boolean profiles = build.contains(PatchFamily.PROFILE_PICTURE);
        boolean comments = build.contains(PatchFamily.COMMENT_COPY) && PatchFamily.commentAuthorInBuild();
        page.exportConfiguration.setSummary(profiles && comments
                ? L10n.t("Choose a file for your installed patches' settings, saved profiles and saved comments. Your "
                        + "login and history stay on this device.")
                : profiles ? L10n.t("Choose a file for your installed patches' settings and saved profiles. Your login "
                        + "and history stay on this device.")
                : comments ? L10n.t("Choose a file for your installed patches' settings and saved comments. Your login "
                        + "and history stay on this device.")
                : L10n.t("Choose a file for your installed patches' settings. Accounts and history stay on this device."));
        page.exportConfiguration.explained = page.exportConfiguration.getSummary();
        page.exportConfiguration.setOnPreferenceClickListener(p -> { page.pickConfiguration(false); return true; });
        backup.addPreference(mark(page.exportConfiguration, SettingsIcons.EXPORT));
        Preference dated = toggle(context, Settings.DATE_SETTINGS_EXPORT, L10n.t("Date in backup file names"),
                L10n.t("Add the current date and time when exporting settings. Off keeps HushGram-settings.json."));
        dated.setOrder(HushgramPreferenceFragment.DATE_IN_NAME_ORDER);
        backup.addPreference(dated);
        page.importConfiguration = new Row(context);
        page.importConfiguration.setKey(HushgramPreferenceFragment.IMPORT_ROW_KEY);
        page.importConfiguration.setOrder(HushgramPreferenceFragment.IMPORT_ORDER);
        page.importConfiguration.setPersistent(false);
        page.importConfiguration.setTitle(L10n.t("Import HushGram settings"));
        page.importConfiguration.setSummary(L10n.t("Choose a settings file. All valid choices apply together, and ones "
                + "this version doesn't know are skipped. The Undo row shows how long you can undo."));
        page.importConfiguration.explained = page.importConfiguration.getSummary();
        page.importConfiguration.setOnPreferenceClickListener(p -> { page.pickConfiguration(true); return true; });
        // A settings file comes in, so the download arrow, where it used to wear Export's own mark.
        backup.addPreference(mark(page.importConfiguration, SettingsIcons.DOWNLOADS));
        page.undoConfiguration = new Row(context);
        page.undoConfiguration.setKey("hushgram_undo_configuration");
        page.undoConfiguration.setOrder(HushgramPreferenceFragment.UNDO_ORDER);
        page.undoConfiguration.setPersistent(false);
        page.undoConfiguration.setTitle(L10n.t("Undo settings import"));
        // Undo puts the earlier settings back for a while, which the history clock says better than a bin.
        backup.addPreference(mark(page.undoConfiguration, SettingsIcons.UPDATES));
        // Every setting back to how HushGram comes, at once and without a question; Undo shows under
        // the page, and the Undo row above takes it back too (#1091).
        Row resetAll = new Row(context);
        resetAll.setKey(HushgramPreferenceFragment.RESET_ALL_ROW_KEY);
        resetAll.setOrder(HushgramPreferenceFragment.RESET_ALL_ORDER);
        resetAll.setPersistent(false);
        resetAll.actsAtOnce = true;
        resetAll.setTitle(L10n.t("Reset all settings"));
        resetAll.setSummary(L10n.t("Puts every setting back to how HushGram comes. The locks, Pause, fonts and pictures "
                + "stay as they are, and so do saved profiles."));
        resetAll.setOnPreferenceClickListener(p -> { page.resetAllSettings(); return true; });
        backup.addPreference(mark(resetAll, SettingsIcons.SETTINGS));
        page.resetAllConfiguration = resetAll;
        // Which account is in front comes from Lock your messages' screen hook (#1199).
        if (build.contains(PatchFamily.MESSAGES_LOCK)) {
            Preference perAccount = toggle(context, Settings.SETTINGS_PER_ACCOUNT, L10n.t("Settings per account"),
                    L10n.t("Each account you switch to keeps its own HushGram settings, starting from the ones you have "
                            + "now. The locks, Pause, fonts and pictures stay the same on every account."));
            perAccount.setOrder(HushgramPreferenceFragment.PER_ACCOUNT_ORDER);
            perAccount.setOnPreferenceChangeListener((preference, value) -> {
                AccountSettings.flipped(Boolean.TRUE.equals(value), ChatAccounts.active());
                return true;
            });
            backup.addPreference(perAccount);
        }
        page.showConfiguration();
    }
}
