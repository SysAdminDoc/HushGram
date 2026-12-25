/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import app.hushgram.extension.instagram.misc.MicroG;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;

/**
 * GmsCore support (#748) has no switch, so its row under Set when you patched says where Instagram's
 * Play services requests go, whether microG-RE is there to answer them and which microG-RE package
 * the build was patched for, 8's app.morphe.android.gms or 7's app.revanced.android.gms, and the
 * report says the same.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class GmsCoreSupportSettingsTest {
    private static final String TITLE = "Google services go through microG-RE";
    private static final String MICROG_8 = "app.morphe.android.gms";
    private static final String MICROG_7 = "app.revanced.android.gms";
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        MicroG.vendorForTests = null;
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(EnumSet<PatchFamily> build) throws Exception {
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();
    }
    private void reopen(EnumSet<PatchFamily> build) throws Exception {
        controller.close();
        controller = null;
        PatchFamily.inBuildForTests = null;
        open(build);
    }
    private static void installMicroG(boolean enabled) {
        installMicroG(MicroG.packageName(), enabled);
    }
    private static void installMicroG(String name, boolean enabled) {
        PackageInfo info = new PackageInfo();
        info.packageName = name;
        ApplicationInfo app = new ApplicationInfo();
        app.packageName = name;
        app.enabled = true;
        info.applicationInfo = app;
        PackageManager packages = RuntimeEnvironment.getApplication().getPackageManager();
        shadowOf(packages).installPackage(info);
        if (!enabled) {
            packages.setApplicationEnabledSetting(name, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0);
        }
    }
    private static String patchedFor(String name) {
        return "\nThis build was patched for " + name + ".";
    }
    private static List<Preference> rows(PreferenceGroup group) {
        List<Preference> result = new ArrayList<>();
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference row = group.getPreference(i);
            result.add(row);
            if (row instanceof PreferenceGroup) result.addAll(rows((PreferenceGroup) row));
        }
        return result;
    }
    private Preference titled(String title) {
        for (Preference row : rows(page.getPreferenceScreen())) {
            if (row.getTitle() != null && title.equals(row.getTitle().toString())) return row;
        }
        return null;
    }

    @Test public void aBuildWithoutThePatchHasNoRow() throws Exception {
        open(EnumSet.of(PatchFamily.ACCENT_COLOR));
        assertNull(titled(TITLE));
    }
    @Test public void theRowSitsUnderSetWhenYouPatchedAndSaysMicroGIsMissing() throws Exception {
        open(EnumSet.of(PatchFamily.GMS_CORE_SUPPORT));
        Preference row = titled(TITLE);
        assertNotNull(row);
        assertEquals("Set when you patched", row.getParent().getTitle().toString());
        assertEquals("Push notifications and Instagram's other requests for Google Play services go to microG-RE. "
                + "It isn't installed, so push notifications may not arrive until you install it." + patchedFor(MICROG_8),
                row.getSummary().toString());
        assertFalse(row.isSelectable());
        assertFalse(row.isPersistent());
    }
    @Test public void theRowSaysWhetherMicroGIsOn() throws Exception {
        installMicroG(true);
        open(EnumSet.of(PatchFamily.GMS_CORE_SUPPORT));
        assertEquals("Push notifications and Instagram's other requests for Google Play services go to microG-RE, "
                + "which is installed and turned on." + patchedFor(MICROG_8), titled(TITLE).getSummary().toString());
        RuntimeEnvironment.getApplication().getPackageManager().setApplicationEnabledSetting(
                MicroG.packageName(), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0);
        reopen(EnumSet.of(PatchFamily.GMS_CORE_SUPPORT));
        assertEquals("Push notifications and Instagram's other requests for Google Play services go to microG-RE. "
                + "It's turned off, so push notifications may not arrive until you turn it back on." + patchedFor(MICROG_8),
                titled(TITLE).getSummary().toString());
    }
    /** microG-RE 8 installs beside 7 under its own name, so only the one the build was patched for counts. */
    @Test public void theRowNamesThePackageTheBuildWasPatchedFor() throws Exception {
        installMicroG(MICROG_7, true);
        open(EnumSet.of(PatchFamily.GMS_CORE_SUPPORT));
        assertEquals("a build for 8 doesn't count 7", "Push notifications and Instagram's other requests for Google "
                + "Play services go to microG-RE. It isn't installed, so push notifications may not arrive until you "
                + "install it." + patchedFor(MICROG_8), titled(TITLE).getSummary().toString());
        MicroG.vendorForTests = MicroG.MICROG_7_VENDOR;
        reopen(EnumSet.of(PatchFamily.GMS_CORE_SUPPORT));
        assertEquals("Push notifications and Instagram's other requests for Google Play services go to microG-RE, "
                + "which is installed and turned on." + patchedFor(MICROG_7), titled(TITLE).getSummary().toString());
    }
    @Test public void searchFindsTheRowByItsPatchAndMicroG() throws Exception {
        open(EnumSet.of(PatchFamily.ACCENT_COLOR, PatchFamily.GMS_CORE_SUPPORT));
        page.searchSettings("gmscore");
        assertNotNull(titled(TITLE));
        assertNull(titled("Accent color"));
        reopen(EnumSet.of(PatchFamily.ACCENT_COLOR, PatchFamily.GMS_CORE_SUPPORT));
        page.searchSettings("microg");
        assertNotNull(titled(TITLE));
        assertNull(titled("Accent color"));
    }
    @Test public void theReportSaysWhatStaysAndWhetherMicroGIsThere() {
        List<String> report = PatchFamily.reportLines(EnumSet.of(PatchFamily.GMS_CORE_SUPPORT), false);
        assertEquals("GmsCore support: no switch, stays in while paused: the microG-RE route", report.get(0));
        assertEquals("  microG-RE (app.morphe.android.gms) not installed", report.get(1));
        installMicroG(false);
        assertEquals("  microG-RE (app.morphe.android.gms) installed but turned off",
                PatchFamily.reportLines(EnumSet.of(PatchFamily.GMS_CORE_SUPPORT), false).get(1));
        RuntimeEnvironment.getApplication().getPackageManager().setApplicationEnabledSetting(
                MicroG.packageName(), PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, 0);
        assertEquals("  microG-RE (app.morphe.android.gms) installed and on",
                PatchFamily.reportLines(EnumSet.of(PatchFamily.GMS_CORE_SUPPORT), false).get(1));
    }
    @Test public void theReportNamesMicroG7WhenTheBuildWasPatchedForIt() {
        MicroG.vendorForTests = MicroG.MICROG_7_VENDOR;
        assertEquals(MICROG_7, MicroG.packageName());
        assertEquals("  microG-RE (app.revanced.android.gms) not installed",
                PatchFamily.reportLines(EnumSet.of(PatchFamily.GMS_CORE_SUPPORT), false).get(1));
        installMicroG(MICROG_8, true);
        assertEquals("8 beside it isn't the one asked", "  microG-RE (app.revanced.android.gms) not installed",
                PatchFamily.reportLines(EnumSet.of(PatchFamily.GMS_CORE_SUPPORT), false).get(1));
        installMicroG(MICROG_7, true);
        assertEquals("  microG-RE (app.revanced.android.gms) installed and on",
                PatchFamily.reportLines(EnumSet.of(PatchFamily.GMS_CORE_SUPPORT), false).get(1));
    }
    /** Unpatched, the stub answers microG-RE 8, the patch's default, and the package comes from the vendor. */
    @Test public void anUnpatchedBuildNamesMicroG8() {
        assertEquals(MicroG.MICROG_8_VENDOR, MicroG.patchedVendor());
        assertEquals(MICROG_8, MicroG.packageName());
    }
}
