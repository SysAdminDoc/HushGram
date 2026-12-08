/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.StoryTimeSettingsTest.sectionOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.net.Uri;
import android.os.Looper;
import android.preference.Preference;
import android.preference.SwitchPreference;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
import org.robolectric.shadows.ShadowToast;

import app.hushgram.extension.instagram.misc.LikesShortcut;
import app.hushgram.extension.instagram.misc.LikesShortcutForTests;
import app.hushgram.extension.instagram.misc.ProfileSaved;
import app.hushgram.extension.instagram.misc.ProfileSavedTest;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Likes in the profile menu (#1030): its switch under Profiles, and the Likes row it puts on Settings and activity,
 * the screen the three lines on your profile open. The row shows only with the switch on in a build whose patch
 * wrote the launch, and its tap hands Instagram's Bloks launch a link naming the Likes screen and nothing else.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class LikesShortcutSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;
    private final List<Object[]> asks = new ArrayList<>();

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        reset();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.SAVED_ON_PROFILE);
    }

    @After public void close() throws Exception {
        if (controller != null) controller.close();
        SettingsEntry.onClosedByUser();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        reset();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }

    private static void reset() {
        Settings.LIKES_SHORTCUT.resetToDefault();
        Settings.HIDE_EXPLORE_SAVED.resetToDefault();
        Settings.HIDE_MENU_ROW.resetToDefault();
        Settings.SETTINGS_SHORTCUT.resetToDefault();
        Settings.SETTINGS_LOGO_PRESS.resetToDefault();
        Settings.NAVIGATION_SETTINGS_TARGET.resetToDefault();
        Settings.PROFILE_MENU_LONG_PRESS.resetToDefault();
        PatchFamily.likesShortcutForTests = null;
        PatchFamily.exploreSavedForTests = null;
        LikesShortcutForTests.reset();
        HookStatus.clear();
        ShadowToast.reset();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    private void open(PatchFamily... families) throws Exception {
        PatchFamily.inBuildForTests = families.length == 0 ? EnumSet.noneOf(PatchFamily.class) : EnumSet.copyOf(Arrays.asList(families));
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }

    private Preference row(String key) {
        return page.getPreferenceScreen().findPreference(key);
    }

    @Test public void theSwitchStartsOffLastUnderProfilesAndIsBackedUp() throws Exception {
        open(PatchFamily.SAVED_ON_PROFILE);
        SwitchPreference explore = (SwitchPreference) row(Settings.HIDE_EXPLORE_SAVED.key);
        SwitchPreference likes = (SwitchPreference) row(Settings.LIKES_SHORTCUT.key);
        assertNotNull(likes);
        assertEquals("Likes in the profile menu", String.valueOf(likes.getTitle()));
        assertEquals("Adds Likes to the top of the screen the three lines on your profile open. It opens the posts "
                + "and reels you liked, the same screen Your activity shows.", String.valueOf(likes.getSummary()));
        assertEquals("Profiles", String.valueOf(sectionOf(page.getPreferenceScreen(), likes).getTitle()));
        assertSame(sectionOf(page.getPreferenceScreen(), explore), sectionOf(page.getPreferenceScreen(), likes));
        assertEquals(explore.getOrder() + 1, likes.getOrder());
        assertFalse(likes.isChecked());
        assertFalse(Settings.LIKES_SHORTCUT.get());
        assertFalse("the row comes and goes without a restart", Settings.LIKES_SHORTCUT.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.LIKES_SHORTCUT.key));
    }

    /** A build whose link handler didn't match keeps the rest of Saved on your profile, without this switch. */
    @Test public void withoutTheLaunchTheSwitchIsLeftOut() throws Exception {
        PatchFamily.likesShortcutForTests = false;
        open(PatchFamily.SAVED_ON_PROFILE);
        assertNotNull(row(Settings.SAVED_ON_PROFILE.key));
        assertNotNull(row(Settings.HIDE_EXPLORE_SAVED.key));
        assertNull(row(Settings.LIKES_SHORTCUT.key));
    }

    @Test public void withoutThePatchTheSwitchIsLeftOutAndNotBackedUp() throws Exception {
        open();
        assertNull(row(Settings.LIKES_SHORTCUT.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.LIKES_SHORTCUT.key));
    }

    @Test public void switchedOffTheMenuKeepsOnlyHushGramsRow() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ViewGroup column = column(activity);
        assertEquals(3, column.getChildCount());
        assertEquals(SettingsScreenRow.TAG, column.getChildAt(0).getTag());
        assertNull(column.findViewWithTag(SettingsScreenRow.LIKES_TAG));
    }

    @Test public void switchedOnLikesSitsUnderHushGramsRowAboveInstagramsScreen() {
        Settings.LIKES_SHORTCUT.save(true);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        View screen = new FrameLayout(activity);
        ViewGroup column = (ViewGroup) SettingsEntry.withSettingsRow(SettingsScreenRowTest.mainScreen(), screen);

        assertEquals(5, column.getChildCount());
        assertEquals(SettingsScreenRow.TAG, column.getChildAt(0).getTag());
        View likes = column.getChildAt(2);
        assertEquals(SettingsScreenRow.LIKES_TAG, likes.getTag());
        assertTrue("the Likes row doesn't take taps", likes.isClickable());
        assertEquals("Likes", ((TextView) ((ViewGroup) likes).getChildAt(1)).getText().toString());
        assertSame("Instagram's screen isn't last", screen, column.getChildAt(4));
        assertEquals(1f, ((LinearLayout.LayoutParams) screen.getLayoutParams()).weight, 0f);
    }

    /** With another way into HushGram the menu leaves HushGram's row out, and Likes stands alone at the top. */
    @Test public void withHushGramsRowLeftOutLikesStandsAlone() {
        Settings.LIKES_SHORTCUT.save(true);
        Settings.HIDE_MENU_ROW.save(true);
        Settings.SETTINGS_LOGO_PRESS.save(true);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ViewGroup column = column(activity);
        assertEquals(3, column.getChildCount());
        assertEquals(SettingsScreenRow.LIKES_TAG, column.getChildAt(0).getTag());
        assertNull(column.findViewWithTag(SettingsScreenRow.TAG));
    }

    /** Pause, a build the patch couldn't fit, or settings not read yet: no Likes row, and HushGram's row stays. */
    @Test public void pauseOrAMissingLaunchTakesTheLikesRowAway() {
        Settings.LIKES_SHORTCUT.save(true);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        assertNotNull(column(activity).findViewWithTag(SettingsScreenRow.LIKES_TAG));

        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertNull("Pause kept the Likes row", column(activity).findViewWithTag(SettingsScreenRow.LIKES_TAG));
        assertNotNull(column(activity).findViewWithTag(SettingsScreenRow.TAG));
        PauseForTests.resume();

        PatchFamily.likesShortcutForTests = false;
        assertNull("a build without the launch got the row", column(activity).findViewWithTag(SettingsScreenRow.LIKES_TAG));
        PatchFamily.likesShortcutForTests = null;

        PatchFamily.inBuildForTests = EnumSet.noneOf(PatchFamily.class);
        assertNull("a build without the patch got the row", column(activity).findViewWithTag(SettingsScreenRow.LIKES_TAG));
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.SAVED_ON_PROFILE);

        SettingsContextRule.beforeThePauseIsDecided(() -> assertFalse("the row came before the settings were read", LikesShortcut.rowOn()));
        assertTrue(LikesShortcut.rowOn());
    }

    @Test public void aTapAsksInstagramForTheLikesScreenWithTheScreensSession() {
        Settings.LIKES_SHORTCUT.save(true);
        LikesShortcutForTests.openWith(asks, true);
        Activity activity = Robolectric.buildActivity(ProfileSavedTest.SignedIn.class).setup().get();

        likesRow(activity).performClick();

        assertEquals(1, asks.size());
        assertSame("not the screen the row sits on", activity, asks.get(0)[0]);
        Uri link = (Uri) asks.get(0)[1];
        assertEquals("instagram", link.getScheme());
        assertEquals("bloks", link.getHost());
        assertEquals("the link carries more than the screen's id", Collections.singleton("app_id"), link.getQueryParameterNames());
        assertEquals("com.instagram.privacy.activity_center.liked_media_screen", link.getQueryParameter("app_id"));
        assertEquals(LikesShortcut.APP_ID, link.getQueryParameter("app_id"));
        assertNotNull(ProfileSaved.userSession(activity));
        assertSame("not the screen's own session", ProfileSaved.userSession(activity), asks.get(0)[2]);
        assertNull("a toast over the Likes screen", toast());
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains("likes opened"));
    }

    /** No session, a build the patch couldn't fit, or Instagram's launch failing: a short toast and nothing opened. */
    @Test public void whenLikesCantOpenAToastSaysSo() {
        Settings.LIKES_SHORTCUT.save(true);
        LikesShortcutForTests.openWith(asks, true);
        likesRow(Robolectric.buildActivity(Activity.class).setup().get()).performClick();
        assertTrue("Instagram was asked with no session", asks.isEmpty());
        assertEquals("Couldn't open Likes.", toast());

        ShadowToast.reset();
        Activity signedIn = Robolectric.buildActivity(ProfileSavedTest.SignedIn.class).setup().get();
        LikesShortcutForTests.reset();
        likesRow(signedIn).performClick();
        assertEquals("the unpatched launch said nothing", "Couldn't open Likes.", toast());

        ShadowToast.reset();
        LikesShortcutForTests.openThrowing(new IllegalStateException("moved"));
        likesRow(signedIn).performClick();
        assertEquals("Couldn't open Likes.", toast());
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains("likes couldn't open"));
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains("threw"));
    }

    private static ViewGroup column(Activity activity) {
        View shown = SettingsEntry.withSettingsRow(SettingsScreenRowTest.mainScreen(), new FrameLayout(activity));
        assertTrue("no column around the screen", shown instanceof LinearLayout);
        return (ViewGroup) shown;
    }

    private static View likesRow(Activity activity) {
        View likes = column(activity).findViewWithTag(SettingsScreenRow.LIKES_TAG);
        assertNotNull("no Likes row", likes);
        return likes;
    }

    private static String toast() {
        shadowOf(Looper.getMainLooper()).idle();
        CharSequence text = ShadowToast.getTextOfLatestToast();
        return text == null ? null : text.toString();
    }
}
