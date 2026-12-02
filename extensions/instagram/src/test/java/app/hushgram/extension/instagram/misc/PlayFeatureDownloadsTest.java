/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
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
 * #876: where Play Core checks the Play Store before it connects to Play's feature download
 * service. A re-signed build is told the Play Store is turned off, so Play Core never connects and
 * Play's "Download features" dialog never comes. A Meta-signed build, one whose key can't be read,
 * and any other package get the system's answer.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class PlayFeatureDownloadsTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private static final Signature OUR_KEY = new Signature("308201a0b1c2d3");
    private static final String PLAY_SERVICES = "com.google.android.gms";

    private PackageManager packages;
    private ShadowPackageManager shadowPackages;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        packages = context.getPackageManager();
        shadowPackages = shadowOf(packages);
        InstagramSignature.ownSigners = null;
        HookStatus.clear();
        install(PlayFeatureDownloads.PLAY_STORE);
        install(PLAY_SERVICES);
    }

    @After
    public void tearDown() {
        InstagramSignature.ownSigners = null;
        HookStatus.clear();
    }

    /** Installs [name], turned on, the way the Play Store is on the reporter's phone. */
    private void install(String name) {
        PackageInfo info = new PackageInfo();
        info.packageName = name;
        ApplicationInfo app = new ApplicationInfo();
        app.packageName = name;
        app.enabled = true;
        info.applicationInfo = app;
        shadowPackages.installPackage(info);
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

    private static List<Signature> metaCertificates() {
        PackageInfo self = new PackageInfo();
        self.packageName = OwnPackage.name();
        List<Signature> meta = InstagramSignature.originalSigners(self);
        assertNotNull(meta);
        return meta;
    }

    private static String trustLine() {
        for (String line : HookStatus.report()) {
            if (line.startsWith(FamilyNames.RESTORE_TRUST + ":")) return line;
        }
        return "";
    }

    private ApplicationInfo playStore() throws Exception {
        return PlayFeatureDownloads.applicationInfo(packages, PlayFeatureDownloads.PLAY_STORE, 0);
    }

    @Test
    public void aReSignedBuildIsToldThePlayStoreIsOff() throws Exception {
        installInstagram(OUR_KEY);
        ApplicationInfo answer = playStore();
        assertEquals(PlayFeatureDownloads.PLAY_STORE, answer.packageName);
        assertFalse("Play Core takes this as no Play Store and never connects", answer.enabled);
        assertTrue("the system's own record is left alone",
                packages.getApplicationInfo(PlayFeatureDownloads.PLAY_STORE, 0).enabled);
        assertTrue(trustLine(), trustLine().contains(PlayFeatureDownloads.SKIPPED + " 1"));
    }

    /** The signers the reader kept for this app decide it before PackageManager is asked. */
    @Test
    public void keptSignersDecideToo() throws Exception {
        InstagramSignature.ownSigners = new Signature[]{OUR_KEY};
        assertFalse(playStore().enabled);
    }

    @Test
    public void aReSignedBuildStillSeesOtherPackagesAsTheyAre() throws Exception {
        installInstagram(OUR_KEY);
        assertTrue(PlayFeatureDownloads.applicationInfo(packages, PLAY_SERVICES, 0).enabled);
        assertTrue(trustLine(), !trustLine().contains(PlayFeatureDownloads.SKIPPED));
    }

    @Test
    public void aMetaSignedBuildStillConnectsToPlay() throws Exception {
        for (Signature meta : metaCertificates()) {
            InstagramSignature.ownSigners = new Signature[]{meta};
            assertTrue(playStore().enabled);
        }
        assertTrue(trustLine(), !trustLine().contains(PlayFeatureDownloads.SKIPPED));
    }

    /** Nothing readable about this build's key: Instagram's own check, and no throw into it. */
    @Test
    public void anUnreadableKeyKeepsPlayCoresCheck() throws Exception {
        assertTrue(playStore().enabled);
        assertTrue(trustLine(), !trustLine().contains(PlayFeatureDownloads.SKIPPED));
    }

    /** No Play Store at all throws as the system does, which Play Core already catches. */
    @Test
    public void noPlayStoreThrowsAsBefore() {
        shadowPackages.deletePackage(PlayFeatureDownloads.PLAY_STORE);
        installInstagram(OUR_KEY);
        assertThrows(PackageManager.NameNotFoundException.class, this::playStore);
    }
}
