/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLog;

import java.util.Arrays;
import java.util.List;

import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.PatchFamilyForTests;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.DiagnosticRedactor;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Stop Instagram's background helpers (#341): with the switch on, Instagram's KeepWarmReceiver and
 * TaskLifeDetectingService are turned off through the package manager at the main process's start,
 * and with it off, put back to how Instagram shipped them. Only a state that differs gets a call, a
 * helper missing from a newer Instagram is skipped, and Instagram's component manager turning them on
 * again after an update is undone.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class BackgroundHelpersTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final String KEEP_WARM = "com.instagram.util.startup.appwarmer.KeepWarmReceiver";
    private static final String TASK_LIFE = "com.instagram.util.startup.tracking.TaskLifeDetectingService";

    private Application context;
    private PackageManager manager;

    /** The real package manager, counting what the switch asks of it. */
    private static final class Counting implements BackgroundHelpers.Components {
        final BackgroundHelpers.Components real;
        int asked;
        int sets;

        Counting(Context context) {
            real = BackgroundHelpers.real(context);
        }

        @Override
        public boolean has(BackgroundHelpers.Helper helper, ComponentName component) {
            asked++;
            return real.has(helper, component);
        }

        @Override
        public int state(ComponentName component) {
            asked++;
            return real.state(component);
        }

        @Override
        public void set(ComponentName component, int state) {
            sets++;
            real.set(component, state);
        }
    }

    @Before
    public void prepare() {
        context = RuntimeEnvironment.getApplication();
        manager = context.getPackageManager();
        restore();
        PatchFamilyForTests.carry(PatchFamily.STOP_HEARTBEAT);
    }

    @After
    public void restore() {
        Settings.STOP_BACKGROUND_HELPERS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        PatchFamilyForTests.reset();
        BackgroundHelpers.forgetForTests();
        saved().edit().clear().commit();
    }

    private SharedPreferences saved() {
        return context.getSharedPreferences(BackgroundHelpers.FILE, Context.MODE_PRIVATE);
    }

    private ComponentName component(String className) {
        return new ComponentName(context.getPackageName(), className);
    }

    /** Instagram's manifest: the receiver and the service, both in the main process. */
    private void shipBoth() {
        shipReceiver();
        shipService();
    }

    private void shipReceiver() {
        ActivityInfo receiver = new ActivityInfo();
        receiver.packageName = context.getPackageName();
        receiver.name = KEEP_WARM;
        receiver.applicationInfo = context.getApplicationInfo();
        shadowOf(manager).addOrUpdateReceiver(receiver);
    }

    private void shipService() {
        ServiceInfo service = new ServiceInfo();
        service.packageName = context.getPackageName();
        service.name = TASK_LIFE;
        service.applicationInfo = context.getApplicationInfo();
        shadowOf(manager).addOrUpdateService(service);
    }

    private int state(String className) {
        return manager.getComponentEnabledSetting(component(className));
    }

    private static int loggedCount(String text) {
        int count = 0;
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.contains(text)) count++;
        }
        return count;
    }

    @Test
    public void theSwitchStartsOffAndTakesARestart() {
        assertFalse(Settings.STOP_BACKGROUND_HELPERS.defaultValue);
        assertTrue("read as Instagram starts", Settings.STOP_BACKGROUND_HELPERS.rebootApp);
        assertTrue(PatchFamily.STOP_HEARTBEAT.switches.contains(Settings.STOP_BACKGROUND_HELPERS));
    }

    @Test
    public void onTurnsBothHelpersOffAndASecondStartAsksNothingMore() {
        shipBoth();
        Settings.STOP_BACKGROUND_HELPERS.save(true);
        Counting first = new Counting(context);
        assertTrue(BackgroundHelpers.applyWith(context, first));
        assertEquals(2, first.sets);
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(KEEP_WARM));
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(TASK_LIFE));
        assertEquals(KEEP_WARM + "," + TASK_LIFE, saved().getString(BackgroundHelpers.HELD, null));

        Counting second = new Counting(context);
        assertTrue(BackgroundHelpers.applyWith(context, second));
        assertEquals("both already off", 0, second.sets);
    }

    @Test
    public void offPutsBackOnlyWhatTheSwitchTurnedOff() {
        shipBoth();
        // Instagram turned its service off itself before the switch went on.
        manager.setComponentEnabledSetting(component(TASK_LIFE), PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
        Settings.STOP_BACKGROUND_HELPERS.save(true);
        Counting on = new Counting(context);
        BackgroundHelpers.applyWith(context, on);
        assertEquals("only the receiver was still on", 1, on.sets);
        assertEquals(KEEP_WARM, saved().getString(BackgroundHelpers.HELD, null));

        Settings.STOP_BACKGROUND_HELPERS.save(false);
        Counting off = new Counting(context);
        assertFalse(BackgroundHelpers.applyWith(context, off));
        assertEquals(1, off.sets);
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state(KEEP_WARM));
        assertEquals("Instagram's own choice stays", PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(TASK_LIFE));
        assertEquals("", saved().getString(BackgroundHelpers.HELD, null));

        Counting again = new Counting(context);
        BackgroundHelpers.applyWith(context, again);
        assertEquals("nothing held, nothing asked", 0, again.asked);
    }

    @Test
    public void offFromTheStartAsksNothing() {
        shipBoth();
        Counting off = new Counting(context);
        assertFalse(BackgroundHelpers.applyWith(context, off));
        assertEquals(0, off.asked);
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state(KEEP_WARM));
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state(TASK_LIFE));
    }

    @Test
    public void pausedOrLeftOutOfTheBuildReadsAsOff() {
        shipBoth();
        Settings.STOP_BACKGROUND_HELPERS.save(true);
        BackgroundHelpers.applyWith(context, new Counting(context));
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(KEEP_WARM));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(BackgroundHelpers.applyWith(context, new Counting(context)));
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state(KEEP_WARM));
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state(TASK_LIFE));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        BackgroundHelpers.applyWith(context, new Counting(context));
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(TASK_LIFE));
        PatchFamilyForTests.reset();
        assertFalse(BackgroundHelpers.applyWith(context, new Counting(context)));
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state(KEEP_WARM));
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state(TASK_LIFE));
    }

    @Test
    public void aHelperMissingFromThisInstagramIsSkippedWithOneLine() {
        shipService();
        Settings.STOP_BACKGROUND_HELPERS.save(true);
        ShadowLog.reset();
        Counting on = new Counting(context);
        assertTrue(BackgroundHelpers.applyWith(context, on));
        assertEquals(1, on.sets);
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(TASK_LIFE));
        assertEquals(1, loggedCount("Background helpers: KeepWarmReceiver isn't in this Instagram, skipped"));
        assertEquals(TASK_LIFE, saved().getString(BackgroundHelpers.HELD, null));

        // A newer Instagram drops the service the switch turned off: off forgets it without a call.
        shadowOf(manager).removeService(component(TASK_LIFE));
        Settings.STOP_BACKGROUND_HELPERS.save(false);
        Counting off = new Counting(context);
        BackgroundHelpers.applyWith(context, off);
        assertEquals(0, off.sets);
        assertEquals("", saved().getString(BackgroundHelpers.HELD, null));
    }

    @Test
    public void installWaitsForSettings() {
        shipBoth();
        Settings.STOP_BACKGROUND_HELPERS.save(true);
        SettingsContextRule.beforeThePauseIsDecided(() -> {
            BackgroundHelpers.install(context);
            assertEquals("not before the pause is decided", PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    state(KEEP_WARM));
        });
        BackgroundHelpers.install(context);
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(KEEP_WARM));
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(TASK_LIFE));
    }

    @Test
    public void theComponentManagerTurningThemOnAgainIsUndone() {
        shipBoth();
        Settings.STOP_BACKGROUND_HELPERS.save(true);
        BackgroundHelpers.install(context);
        BackgroundHelpers.install(context);
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(KEEP_WARM));

        // After an update Instagram's component manager turns components on, then tells itself so.
        manager.setComponentEnabledSetting(component(KEEP_WARM), PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP);
        manager.setComponentEnabledSetting(component(TASK_LIFE), PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP);
        context.sendBroadcast(new Intent(BackgroundHelpers.COMPONENTS_ENABLED).setPackage(context.getPackageName()));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(KEEP_WARM));
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(TASK_LIFE));
        assertEquals("one listener for the process", 1, listeners());
    }

    @Test
    public void offListensForNothing() {
        shipBoth();
        BackgroundHelpers.install(context);
        assertEquals(0, listeners());
    }

    private int listeners() {
        int count = 0;
        for (org.robolectric.shadows.ShadowApplication.Wrapper wrapper
                : shadowOf(context).getRegisteredReceivers()) {
            if (wrapper.getIntentFilter().hasAction(BackgroundHelpers.COMPONENTS_ENABLED)) count++;
        }
        return count;
    }

    @Test
    public void theDiagnosticsLineNamesTheSwitchAndEachHelper() {
        shipBoth();
        List<String> before = BackgroundHelpers.lines();
        assertEquals(Arrays.asList("Background helpers (Battery: Stop Instagram's background helpers, off): "
                + "KeepWarmReceiver as shipped, TaskLifeDetectingService as shipped"), before);

        Settings.STOP_BACKGROUND_HELPERS.save(true);
        BackgroundHelpers.applyWith(context, new Counting(context));
        List<String> lines = BackgroundHelpers.lines();
        assertEquals(Arrays.asList("Background helpers (Battery: Stop Instagram's background helpers, on): "
                + "KeepWarmReceiver off, TaskLifeDetectingService off"), lines);
        assertEquals(lines.get(0), DiagnosticRedactor.redact(lines.get(0)));

        PatchFamilyForTests.reset();
        assertTrue(BackgroundHelpers.lines().get(0).startsWith(
                "Background helpers (Battery: Stop Instagram's background helpers, not in this build): "));
    }

    /**
     * The list keeps to helpers nothing a person sees depends on: never push, never Instagram
     * downloading parts of itself, and never a job service an existing Battery switch already stops.
     */
    @Test
    public void theListLeavesPushDownloadsAndOtherSwitchesAlone() {
        List<String> never = Arrays.asList(
                "com.facebook.rti.push.service.FbnsService",
                "com.facebook.rti.pushv2.inapp.InappFbnsService",
                "com.instagram.lazyload.download.ModuleDownloadJobService",
                "com.instagram.notifications.push.fcm.GetFCMTokenAndRegisterWithServerLollipopService",
                "com.instagram.notifications.push.GCMJobService",
                "com.facebook.pushlite.PushLiteFallbackJobService",
                "com.facebook.pushlite.PushLiteLollipopJobService",
                "com.facebook.pushlite.PushLiteGCMJobService",
                "com.instagram.push.FbnsInitBroadcastReceiver");
        assertEquals(2, BackgroundHelpers.HELPERS.size());
        for (BackgroundHelpers.Helper helper : BackgroundHelpers.HELPERS) {
            String name = helper.className.toLowerCase(java.util.Locale.ROOT);
            assertFalse(helper.className, never.contains(helper.className));
            assertFalse(helper.className, name.contains("push") || name.contains("fbns") || name.contains("mqtt")
                    || name.contains("fcm") || name.contains("download") || name.contains("analytics"));
            for (ProcessHistory.Cover cover : ProcessHistory.COVERS) {
                assertFalse(helper.className, cover.service.equals(helper.className));
            }
        }
        assertEquals(Arrays.asList(KEEP_WARM, TASK_LIFE), Arrays.asList(
                BackgroundHelpers.HELPERS.get(0).className, BackgroundHelpers.HELPERS.get(1).className));
        assertTrue(BackgroundHelpers.HELPERS.get(0).receiver);
        assertFalse(BackgroundHelpers.HELPERS.get(1).receiver);
    }
}
