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
import android.content.Intent;
import android.os.Bundle;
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

import app.hushgram.extension.instagram.misc.LikedFeed;
import app.hushgram.extension.instagram.misc.LikedFeedForTests;
import app.hushgram.extension.instagram.misc.LikesShortcutForTests;
import app.hushgram.extension.instagram.misc.ProfileSavedTest;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Likes feed in the profile menu (#1120): its switch under Profiles, and the Likes feed row it puts on Settings and
 * activity. The row shows only with the switch on in a build whose patch found Instagram's liked feed, and its tap
 * starts Instagram's ModalActivity on that feed with the screen's session and an empty list of posts, so the feed
 * loads from the newest like.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class LikedFeedSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;
    private final List<Object[]> starts = new ArrayList<>();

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
        Settings.LIKED_FEED.resetToDefault();
        Settings.LIKES_SHORTCUT.resetToDefault();
        Settings.HIDE_MENU_ROW.resetToDefault();
        Settings.SETTINGS_SHORTCUT.resetToDefault();
        Settings.SETTINGS_LOGO_PRESS.resetToDefault();
        Settings.NAVIGATION_SETTINGS_TARGET.resetToDefault();
        Settings.PROFILE_MENU_LONG_PRESS.resetToDefault();
        PatchFamily.likedFeedForTests = null;
        PatchFamily.likesShortcutForTests = null;
        LikedFeedForTests.reset();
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

    @Test public void theSwitchStartsOffUnderLikesInTheProfileMenuAndIsBackedUp() throws Exception {
        open(PatchFamily.SAVED_ON_PROFILE);
        SwitchPreference likes = (SwitchPreference) row(Settings.LIKES_SHORTCUT.key);
        SwitchPreference feed = (SwitchPreference) row(Settings.LIKED_FEED.key);
        assertNotNull(feed);
        assertEquals("Likes feed in the profile menu", String.valueOf(feed.getTitle()));
        assertEquals("Adds Likes feed to the top of the screen the three lines on your profile open. It opens the "
                + "posts and reels you liked as one feed, newest first, and older likes load as you scroll.",
                String.valueOf(feed.getSummary()));
        assertEquals("Profiles", String.valueOf(sectionOf(page.getPreferenceScreen(), feed).getTitle()));
        assertSame(sectionOf(page.getPreferenceScreen(), likes), sectionOf(page.getPreferenceScreen(), feed));
        assertEquals(likes.getOrder() + 1, feed.getOrder());
        assertFalse(feed.isChecked());
        assertFalse(Settings.LIKED_FEED.get());
        assertFalse("the row comes and goes without a restart", Settings.LIKED_FEED.rebootApp);
        assertTrue(ConfigurationBackup.eligible().containsKey(Settings.LIKED_FEED.key));
    }

    /** A build whose liked feed didn't match keeps the rest of Saved on your profile, without this switch. */
    @Test public void withoutTheLikedFeedTheSwitchIsLeftOut() throws Exception {
        PatchFamily.likedFeedForTests = false;
        open(PatchFamily.SAVED_ON_PROFILE);
        assertNotNull(row(Settings.SAVED_ON_PROFILE.key));
        assertNotNull(row(Settings.LIKES_SHORTCUT.key));
        assertNull(row(Settings.LIKED_FEED.key));
    }

    @Test public void withoutThePatchTheSwitchIsLeftOutAndNotBackedUp() throws Exception {
        open();
        assertNull(row(Settings.LIKED_FEED.key));
        assertFalse(ConfigurationBackup.eligible().containsKey(Settings.LIKED_FEED.key));
    }

    @Test public void switchedOffTheMenuGetsNoLikesFeedRow() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ViewGroup column = column(activity);
        assertEquals(3, column.getChildCount());
        assertNull(column.findViewWithTag(SettingsScreenRow.LIKED_FEED_TAG));
    }

    @Test public void switchedOnTheLikesFeedRowSitsUnderHushGramsRowAboveInstagramsScreen() {
        Settings.LIKED_FEED.save(true);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        View screen = new FrameLayout(activity);
        ViewGroup column = (ViewGroup) SettingsEntry.withSettingsRow(SettingsScreenRowTest.mainScreen(), screen);

        assertEquals(5, column.getChildCount());
        assertEquals(SettingsScreenRow.TAG, column.getChildAt(0).getTag());
        View feed = column.getChildAt(2);
        assertEquals(SettingsScreenRow.LIKED_FEED_TAG, feed.getTag());
        assertTrue("the Likes feed row doesn't take taps", feed.isClickable());
        assertEquals("Likes feed", ((TextView) ((ViewGroup) feed).getChildAt(1)).getText().toString());
        assertSame("Instagram's screen isn't last", screen, column.getChildAt(4));
        assertEquals(1f, ((LinearLayout.LayoutParams) screen.getLayoutParams()).weight, 0f);
    }

    /** With Likes in the profile menu on too, the Likes feed row goes under the Likes row. */
    @Test public void withTheLikesRowTheLikesFeedRowGoesUnderIt() {
        Settings.LIKES_SHORTCUT.save(true);
        Settings.LIKED_FEED.save(true);
        ViewGroup column = column(Robolectric.buildActivity(Activity.class).setup().get());
        assertEquals(7, column.getChildCount());
        assertEquals(SettingsScreenRow.TAG, column.getChildAt(0).getTag());
        assertEquals(SettingsScreenRow.LIKES_TAG, column.getChildAt(2).getTag());
        assertEquals(SettingsScreenRow.LIKED_FEED_TAG, column.getChildAt(4).getTag());
    }

    /** With another way into HushGram the menu leaves HushGram's row out, and the Likes feed row stands alone. */
    @Test public void withHushGramsRowLeftOutTheLikesFeedRowStandsAlone() {
        Settings.LIKED_FEED.save(true);
        Settings.HIDE_MENU_ROW.save(true);
        Settings.SETTINGS_LOGO_PRESS.save(true);
        ViewGroup column = column(Robolectric.buildActivity(Activity.class).setup().get());
        assertEquals(3, column.getChildCount());
        assertEquals(SettingsScreenRow.LIKED_FEED_TAG, column.getChildAt(0).getTag());
        assertNull(column.findViewWithTag(SettingsScreenRow.TAG));
    }

    /** Pause, a build whose liked feed didn't match, or settings not read yet: no Likes feed row. */
    @Test public void pauseOrAMissingFeedTakesTheRowAway() {
        Settings.LIKED_FEED.save(true);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        assertNotNull(column(activity).findViewWithTag(SettingsScreenRow.LIKED_FEED_TAG));

        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertNull("Pause kept the row", column(activity).findViewWithTag(SettingsScreenRow.LIKED_FEED_TAG));
        assertNotNull(column(activity).findViewWithTag(SettingsScreenRow.TAG));
        PauseForTests.resume();

        PatchFamily.likedFeedForTests = false;
        assertNull("a build without the feed got the row", column(activity).findViewWithTag(SettingsScreenRow.LIKED_FEED_TAG));
        PatchFamily.likedFeedForTests = null;

        PatchFamily.inBuildForTests = EnumSet.noneOf(PatchFamily.class);
        assertNull("a build without the patch got the row", column(activity).findViewWithTag(SettingsScreenRow.LIKED_FEED_TAG));
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.SAVED_ON_PROFILE);

        SettingsContextRule.beforeThePauseIsDecided(() -> assertFalse("the row came before the settings were read", LikedFeed.rowOn()));
        assertTrue(LikedFeed.rowOn());
    }

    @Test public void aTapStartsTheLikedFeedWithTheScreensSessionAndNoPosts() {
        Settings.LIKED_FEED.save(true);
        LikedFeedForTests.startWith(starts);
        Activity activity = Robolectric.buildActivity(ProfileSavedTest.SignedIn.class).setup().get();

        feedRow(activity).performClick();

        assertEquals(1, starts.size());
        assertSame("not the screen the row sits on", activity, starts.get(0)[0]);
        Intent intent = (Intent) starts.get(0)[1];
        assertEquals(activity.getPackageName(), intent.getComponent().getPackageName());
        assertEquals("com.instagram.modal.ModalActivity", intent.getComponent().getClassName());
        assertEquals(LikedFeedForTests.MODAL_SCREEN, intent.getComponent().getClassName());
        assertEquals("liked_feed", intent.getStringExtra(LikedFeedForTests.SCREEN_NAME));
        Bundle arguments = intent.getBundleExtra(LikedFeedForTests.SCREEN_ARGUMENTS);
        assertNotNull("no arguments for the feed", arguments);
        assertEquals("not the screen's own session", "token-1", arguments.getString(LikedFeedForTests.SESSION_TOKEN));
        assertEquals("posts were handed over", new ArrayList<String>(),
                arguments.getStringArrayList(LikedFeedForTests.MEDIA_IDS));
        assertEquals("", arguments.getString(LikedFeedForTests.START));
        assertEquals("", arguments.getString(LikedFeedForTests.USERNAME));
        assertEquals("the feed is handed more than it requires", 4, arguments.size());
        assertNull("a toast over the feed", toast());
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains("likes feed opened"));
    }

    /** No session, or the start failing: a short toast and nothing opened. */
    @Test public void whenTheFeedCantOpenAToastSaysSo() {
        Settings.LIKED_FEED.save(true);
        LikedFeedForTests.startWith(starts);
        feedRow(Robolectric.buildActivity(Activity.class).setup().get()).performClick();
        assertTrue("started with no session", starts.isEmpty());
        assertEquals("Couldn't open Likes feed.", toast());
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains("likes feed couldn't open"));

        ShadowToast.reset();
        LikedFeedForTests.startThrowing(new IllegalStateException("no such activity"));
        feedRow(Robolectric.buildActivity(ProfileSavedTest.SignedIn.class).setup().get()).performClick();
        assertEquals("Couldn't open Likes feed.", toast());
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains("threw"));

        ShadowToast.reset();
        LikedFeed.open(null);
        assertEquals("Couldn't open Likes feed.", toast());
    }

    private static ViewGroup column(Activity activity) {
        View shown = SettingsEntry.withSettingsRow(SettingsScreenRowTest.mainScreen(), new FrameLayout(activity));
        assertTrue("no column around the screen", shown instanceof LinearLayout);
        return (ViewGroup) shown;
    }

    private static View feedRow(Activity activity) {
        View feed = column(activity).findViewWithTag(SettingsScreenRow.LIKED_FEED_TAG);
        assertNotNull("no Likes feed row", feed);
        return feed;
    }

    private static String toast() {
        shadowOf(Looper.getMainLooper()).idle();
        CharSequence text = ShadowToast.getTextOfLatestToast();
        return text == null ? null : text.toString();
    }
}
