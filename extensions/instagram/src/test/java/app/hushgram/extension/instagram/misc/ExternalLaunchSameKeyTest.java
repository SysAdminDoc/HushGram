/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Process;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowSigningInfo;

import java.util.List;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * #941: the external app launcher's same-key answer. A link in a chat that an app patched with
 * this build's key can open goes to that app, as on Meta's build, and every other answer stays
 * Instagram's.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ExternalLaunchSameKeyTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private static final Signature OUR_KEY = new Signature("308201a0b1c2d3");
    private static final int APP_UID = 10234;
    private static final String SPOTIFY = "com.spotify.music";

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        InstagramSignature.ownSigners = null;
        HookStatus.clear();
    }

    @After
    public void tearDown() {
        InstagramSignature.ownSigners = null;
        HookStatus.clear();
    }

    private static ApplicationInfo app(String packageName, int uid) {
        ApplicationInfo app = new ApplicationInfo();
        app.packageName = packageName;
        app.uid = uid;
        return app;
    }

    private boolean sameKey(ApplicationInfo target) {
        return InstagramSignature.externalLaunchSameKey(context, target, 1);
    }

    private static String trustLine() {
        for (String line : HookStatus.report()) {
            if (line.startsWith(FamilyNames.RESTORE_TRUST + ":")) return line;
        }
        return null;
    }

    /** Instagram's original certificates, as the signer reader answers them for this app. */
    private List<Signature> instagram() {
        PackageInfo self = new PackageInfo();
        self.packageName = context.getPackageName();
        self.applicationInfo = app(context.getPackageName(), Process.myUid());
        List<Signature> signers = InstagramSignature.originalSigners(self);
        InstagramSignature.ownSigners = null;
        HookStatus.clear();
        return signers;
    }

    /** The report: Spotify patched with this build's key dropped from a chat's link, Brave opened instead. */
    @Test
    public void anAppPatchedWithThisBuildsKeyCountsAsAnotherApp() {
        InstagramSignature.ownSigners = new Signature[]{OUR_KEY};
        for (String name : new String[]{SPOTIFY, "app.morphe.android.youtube", "com.reddit.frontpage", "com.instagramx"}) {
            assertFalse(name, sameKey(app(name, APP_UID)));
        }
        String line = trustLine();
        assertTrue(line, line != null && line.contains("same-key app opened from a link 4"));
    }

    /** This build's key read from PackageManager, before Instagram's signer reader ran. */
    @Test
    public void aBuildWhoseKeyIsOnlyInPackageManagerStillCounts() {
        PackageInfo self = new PackageInfo();
        self.packageName = OwnPackage.name();
        self.applicationInfo = app(OwnPackage.name(), Process.myUid());
        SigningInfo signing = new SigningInfo();
        ShadowSigningInfo shadow = Shadow.extract(signing);
        shadow.setSignatures(new Signature[]{OUR_KEY});
        self.signingInfo = signing;
        shadowOf(context.getPackageManager()).installPackage(self);

        assertFalse(sameKey(app(SPOTIFY, APP_UID)));
    }

    /** No hook context and no settings yet, as on a cold start: the answer reads neither. */
    @Test
    public void itReadsNoSetting() {
        InstagramSignature.ownSigners = new Signature[]{OUR_KEY};
        SettingsContextRule.withoutContext(() -> {
            assertFalse(Utils.settingsReady());
            assertFalse(sameKey(app(SPOTIFY, APP_UID)));
        });
        SettingsContextRule.beforeThePauseIsDecided(() -> assertFalse(sameKey(app(SPOTIFY, APP_UID))));
    }

    /** Another key is always another key, whatever the app. */
    @Test
    public void anotherKeyStaysAnotherKey() {
        InstagramSignature.ownSigners = new Signature[]{OUR_KEY};
        for (ApplicationInfo target : new ApplicationInfo[]{app(SPOTIFY, APP_UID), app(InstagramSignature.THREADS, APP_UID),
                app(context.getPackageName(), Process.myUid()), null}) {
            assertFalse(InstagramSignature.externalLaunchSameKey(context, target, 0));
            assertFalse(InstagramSignature.externalLaunchSameKey(null, target, 0));
        }
        assertNull("nothing counted", trustLine());
    }

    /** This app's own activities and every Meta app stay with Instagram's answer. */
    @Test
    public void thisAppAndMetaAppsKeepInstagramsAnswer() {
        InstagramSignature.ownSigners = new Signature[]{OUR_KEY};
        assertTrue("this app", sameKey(app(SPOTIFY, Process.myUid())));
        assertTrue("this app", sameKey(app(context.getPackageName(), Process.myUid())));
        for (String name : new String[]{InstagramSignature.THREADS, InstagramSignature.FACEBOOK, InstagramSignature.MESSENGER,
                "com.instagram.android", "com.instagram.android.hush", "com.instagram.lite", "com.facebook.lite",
                "com.whatsapp", "com.whatsapp.w4b", "com.meta.ar", "com.oculus.twilight", "", null}) {
            assertTrue(String.valueOf(name), sameKey(app(name, APP_UID)));
        }
        assertNull("nothing counted", trustLine());
    }

    /** A build still on one of Instagram's Meta certificates, like a Root Mount install, steps aside. */
    @Test
    public void aMetaSignedBuildKeepsInstagramsAnswer() {
        for (Signature meta : instagram()) {
            InstagramSignature.ownSigners = new Signature[]{meta};
            assertTrue(sameKey(app(SPOTIFY, APP_UID)));
        }
        assertNull("nothing counted", trustLine());
    }

    /** Nothing to go on keeps Instagram's answer, and a failure is reported under the patch. */
    @Test
    public void whatCantBeReadKeepsInstagramsAnswer() {
        InstagramSignature.ownSigners = new Signature[]{OUR_KEY};
        assertTrue("no context", InstagramSignature.externalLaunchSameKey(null, app(SPOTIFY, APP_UID), 1));
        assertTrue("no app", sameKey(null));

        // This build isn't in PackageManager and its signer reader hasn't run.
        InstagramSignature.ownSigners = null;
        HookStatus.clear();
        assertTrue(sameKey(app(SPOTIFY, APP_UID)));
        List<String> missing = HookStatus.missing(FamilyNames.RESTORE_TRUST);
        assertEquals(missing.toString(), 1, missing.size());
        assertTrue(missing.toString(), missing.get(0).contains("external app launch"));
    }
}
