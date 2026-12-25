/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowSigningInfo;

import java.util.List;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * #1191: where Instagram's Spotify sign-ins ask whether the Spotify app is installed. A re-signed
 * build is told it isn't, so linking Spotify from a note's music signs in on Instagram's own page
 * instead of through a Spotify app that refuses the build. A Meta-signed build and one whose key
 * can't be read keep the check's answer.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class SpotifyAppLoginTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private static final Signature OUR_KEY = new Signature("308201a0b1c2d3");

    private PackageManager packages;
    private ShadowPackageManager shadowPackages;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        packages = context.getPackageManager();
        shadowPackages = shadowOf(packages);
        InstagramSignature.ownSigners = null;
        HookStatus.clear();
    }

    @After
    public void tearDown() {
        InstagramSignature.ownSigners = null;
        HookStatus.clear();
    }

    /** Installs Instagram under its own package, currently signed with [current]. */
    private void installInstagram(Signature... current) {
        PackageInfo info = new PackageInfo();
        info.packageName = OwnPackage.name();
        SigningInfo signing = new SigningInfo();
        ShadowSigningInfo shadow = Shadow.extract(signing);
        shadow.setSignatures(current);
        info.signingInfo = signing;
        ApplicationInfo app = new ApplicationInfo();
        app.packageName = OwnPackage.name();
        info.applicationInfo = app;
        shadowPackages.installPackage(info);
    }

    private static String trustLine() {
        for (String line : HookStatus.report()) {
            if (line.startsWith(FamilyNames.RESTORE_TRUST + ":")) return line;
        }
        return "";
    }

    @Test
    public void aReSignedBuildIsToldSpotifyIsNotInstalled() {
        installInstagram(OUR_KEY);
        assertFalse(SpotifyAppLogin.spotifyInstalled(packages, 1));
        assertTrue(trustLine(), trustLine().contains(SpotifyAppLogin.SKIPPED + " 1"));
    }

    /** The signers the reader kept for this app decide it before PackageManager is asked. */
    @Test
    public void keptSignersDecideToo() {
        InstagramSignature.ownSigners = new Signature[]{OUR_KEY};
        assertFalse(SpotifyAppLogin.spotifyInstalled(packages, 1));
    }

    /** Each sign-in that skips the Spotify app shows in Hook status. */
    @Test
    public void everySkippedHandOffIsCounted() {
        InstagramSignature.ownSigners = new Signature[]{OUR_KEY};
        assertFalse(SpotifyAppLogin.spotifyInstalled(packages, 1));
        assertFalse(SpotifyAppLogin.spotifyInstalled(packages, 1));
        assertTrue(trustLine(), trustLine().contains(SpotifyAppLogin.SKIPPED + " 2"));
    }

    @Test
    public void spotifyNotInstalledStaysNotInstalled() {
        InstagramSignature.ownSigners = new Signature[]{OUR_KEY};
        assertFalse(SpotifyAppLogin.spotifyInstalled(packages, 0));
        assertFalse(trustLine(), trustLine().contains(SpotifyAppLogin.SKIPPED));
    }

    @Test
    public void aMetaSignedBuildStillSignsInThroughSpotify() {
        PackageInfo self = new PackageInfo();
        self.packageName = OwnPackage.name();
        List<Signature> meta = InstagramSignature.originalSigners(self);
        assertNotNull(meta);
        for (Signature key : meta) {
            InstagramSignature.ownSigners = new Signature[]{key};
            assertTrue(SpotifyAppLogin.spotifyInstalled(packages, 1));
        }
        assertFalse(trustLine(), trustLine().contains(SpotifyAppLogin.SKIPPED));
    }

    /** Nothing readable about this build's key: Instagram's own answer, and no throw into it. */
    @Test
    public void anUnreadableKeyKeepsInstagramsAnswer() {
        assertTrue(SpotifyAppLogin.spotifyInstalled(packages, 1));
        assertTrue(SpotifyAppLogin.spotifyInstalled(null, 1));
        assertFalse(trustLine(), trustLine().contains(SpotifyAppLogin.SKIPPED));
    }
}
