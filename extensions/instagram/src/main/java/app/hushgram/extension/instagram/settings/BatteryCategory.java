/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.category;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.toggle;

import android.content.Context;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;

import java.util.Set;

import app.hushgram.extension.shared.L10n;

/** Builds the Battery category of HushGram settings. */
final class BatteryCategory {
    private BatteryCategory() { }

    static void add(HushgramPreferenceFragment page, PreferenceScreen screen, Context context, Set<PatchFamily> build) {
        if (build.contains(PatchFamily.STOP_HEARTBEAT)) {
            PreferenceCategory battery = category(screen, L10n.t("Battery"), SettingsIcons.BATTERY,
                    L10n.t("Stop background work Instagram doesn't need."));
            battery.addPreference(toggle(context, Settings.STOP_HEARTBEAT, L10n.t("Stop the background heartbeat"),
                    L10n.t("Instagram wakes your phone every minute or two, screen off included, only to note that it "
                            + "is still running. This stops that. Messages, notifications and everything you see are "
                            + "unaffected.")));
            battery.addPreference(toggle(context, Settings.STOP_UPLOAD_ALARM, L10n.t("Skip the upload wake-up"),
                    L10n.t("Instagram sets an alarm that wakes your phone five minutes later to send its usage events. "
                            + "This skips that wake-up only. Instagram still sends the same events the next time you use the app.")));
            battery.addPreference(toggle(context, Settings.STOP_BACKGROUND_FETCH, L10n.t("Stop background feed refresh"),
                    L10n.t("About every half hour, Instagram wakes your phone to download your feed ahead of time. "
                            + "This stops that. The feed loads when you open the app instead, and messages and "
                            + "notifications still arrive.")));
            battery.addPreference(toggle(context, Settings.STOP_GALLERY_SCAN, L10n.t("Stop background photo scans"),
                    L10n.t("About 10 minutes after you leave Instagram, it scans the photos on your phone for its "
                            + "camera roll suggestions. This stops that. Picking photos to post works as before.")));
            battery.addPreference(toggle(context, Settings.STOP_LEAVE_PREFETCH, L10n.t("Stop feed downloads after you leave"),
                    L10n.t("Each time you leave Instagram, it queues a job that downloads your feed before you come "
                            + "back. This stops that. The feed loads when you open the app instead.")));
            battery.addPreference(toggle(context, Settings.ANSWER_ACCOUNT_CHECKS, L10n.t("Let Instagram close after account checks"),
                    L10n.t("When your phone checks its accounts, as it does at startup and when an account changes, "
                            + "Instagram never answers. Android then keeps it running for up to 15 minutes, even after "
                            + "you swipe it away. This answers right away so Instagram can close. Your login is "
                            + "unaffected.")));
            battery.addPreference(toggle(context, Settings.STOP_BACKGROUND_HELPERS, L10n.t("Stop Instagram's background helpers"),
                    L10n.t("Turns off two helpers Instagram uses to keep running after you leave it. Android can then "
                            + "close it sooner. Instagram may open a little slower after a while away, and "
                            + "notifications still arrive.")));
        }
    }
}
