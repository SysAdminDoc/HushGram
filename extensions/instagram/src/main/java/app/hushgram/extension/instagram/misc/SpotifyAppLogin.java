/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.content.pm.PackageManager;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Part of "Restore trust on re-signed builds": where Instagram's Spotify sign-ins ask whether the
 * Spotify app is installed.
 *
 * <p>Linking Spotify from a note's music, Instagram signs in through the Spotify app when it's on
 * the phone. The Spotify app checks who signed the app asking, and it turns a re-signed Instagram
 * away, so the link never finishes (#1191). Without the Spotify app, Instagram opens its own
 * Spotify sign-in page instead, which doesn't care about the key. Meta's third party sign-in helper
 * makes the same choice between the Spotify app and the in-app browser.
 *
 * <p>On a re-signed build the check answers that Spotify isn't installed, so Instagram takes the
 * way it takes on a phone without it. A build that still carries Meta's key, and any build whose
 * key can't be read, get the check's own answer. The patch puts this only after checks for the
 * Spotify app. Like the rest of the patch, this reads no setting, so Pause doesn't change it.
 */
public final class SpotifyAppLogin {

    private SpotifyAppLogin() {}

    /** The name Hook status counts a skipped hand-off under. */
    static final String SKIPPED = "spotify app login skipped";

    /**
     * Instagram's answer to whether the Spotify app is installed, read right after its check: false
     * on a re-signed build, the answer as it was otherwise.
     */
    public static boolean spotifyInstalled(@Nullable PackageManager packages, int installed) {
        if (installed == 0) return false;
        try {
            if (InstagramSignature.isReSigned(packages)) {
                HookStatus.counted(FamilyNames.RESTORE_TRUST, SKIPPED);
                return false;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.RESTORE_TRUST, "spotify app login", failure);
        }
        return true;
    }
}
