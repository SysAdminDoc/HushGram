/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Part of "Restore trust on re-signed builds": where Instagram sets up Play's feature download
 * service, the one it asks for a feature module or language pack it doesn't have yet.
 *
 * <p>Before it connects to the service, the Play Core library checks that the Play Store is
 * installed, turned on and signed by Google. On a re-signed build it connects, asks for the
 * download, and Play answers that it needs the user to confirm, since the app on the phone isn't
 * the one Play installed. Instagram then shows Play's "Download features for Instagram" dialog,
 * every day or so (#876). Play's parts are signed with Meta's key, so a re-signed build can never
 * take them, and confirming only brings the dialog back.
 *
 * <p>On a re-signed build the check is told the Play Store is turned off. Play Core then never
 * connects, and every call answers Play Core's own "Play Store not found" error at once, the same
 * as on a phone without the Play Store, which Instagram already handles. A build that still
 * carries Meta's key, and any build whose key can't be read, gets the system's answer. Like the
 * rest of the patch, this reads no setting, so Pause doesn't change it.
 */
public final class PlayFeatureDownloads {

    private PlayFeatureDownloads() {}

    /** The Play Store, the one package this answers for. */
    static final String PLAY_STORE = "com.android.vending";

    /** The name Hook status counts a skipped connection under. */
    static final String SKIPPED = "play feature downloads skipped";

    /**
     * Stands in for {@code packages.getApplicationInfo(name, flags)} where Play Core checks the
     * Play Store before connecting to its feature download service: on a re-signed build a copy of
     * the Play Store's info marked turned off, the system's answer otherwise. A missing package
     * throws as it always did.
     */
    public static ApplicationInfo applicationInfo(PackageManager packages, String name, int flags)
            throws PackageManager.NameNotFoundException {
        ApplicationInfo info = packages.getApplicationInfo(name, flags);
        try {
            if (info != null && info.enabled && PLAY_STORE.equals(name) && InstagramSignature.isReSigned(packages)) {
                ApplicationInfo off = new ApplicationInfo(info);
                off.enabled = false;
                HookStatus.counted(FamilyNames.RESTORE_TRUST, SKIPPED);
                return off;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.RESTORE_TRUST, "play feature downloads", failure);
        }
        return info;
    }
}
