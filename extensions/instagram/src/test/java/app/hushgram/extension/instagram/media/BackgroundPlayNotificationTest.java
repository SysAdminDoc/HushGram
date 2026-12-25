/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;
import android.os.Looper;
import android.os.SystemClock;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** The background playback notification: its buttons, its tap, and the service ending (#497). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class BackgroundPlayNotificationTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final Object player = new Object();
    private final Set<Object> playing = new HashSet<>();
    private final List<String> calls = new ArrayList<>();
    private ServiceController<BackgroundPlayService> service;

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.KEEP_PLAYING_IN_BACKGROUND.save(true);
        HookStatus.clear();
        BackgroundPlay.resetForTests();
        BackgroundPlay.serviceForTests = true;
        BackgroundPlay.controlForTests = new BackgroundPlay.Control() {
            @Override
            public boolean playing(Object video) {
                return playing.contains(video);
            }

            @Override
            public void pause(Object video) {
                playing.remove(video);
                calls.add("pause");
            }

            @Override
            public void play(Object video) {
                playing.add(video);
                calls.add("play");
            }
        };
    }

    @After
    public void restore() {
        if (service != null) service.destroy();
        BackgroundPlayService.finish();
        BackgroundPlay.resetForTests();
        Settings.KEEP_PLAYING_IN_BACKGROUND.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** The service goes into the foreground with Pause and Stop, and a tap opens Instagram. */
    @Test
    public void showsPauseAndStop() {
        Application app = RuntimeEnvironment.getApplication();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app.getPackageName());
        ResolveInfo launcher = new ResolveInfo();
        launcher.activityInfo = new ActivityInfo();
        launcher.activityInfo.packageName = app.getPackageName();
        launcher.activityInfo.name = "com.instagram.mainactivity.InstagramMainActivity";
        shadowOf(app.getPackageManager()).addResolveInfoForIntent(main, launcher);
        background();

        start(BackgroundPlayService.ACTION_SHOW, 1);

        Notification shown = shadowOf(service.get()).getLastForegroundNotification();
        assertNotNull("in the foreground", shown);
        assertEquals(BackgroundPlayService.NOTIFICATION_ID, shadowOf(service.get()).getLastForegroundNotificationId());
        assertEquals(BackgroundPlayService.CHANNEL, shown.getChannelId());
        assertEquals("Playing in the background", text(shown));
        assertEquals(List.of("Pause", "Stop"), titles(shown));
        assertNotNull("tapping it opens Instagram", shown.contentIntent);
        assertTrue(shadowOf(shown.contentIntent).isActivityIntent());
        assertEquals(app.getPackageName(), shadowOf(shown.contentIntent).getSavedIntent().getPackage());
        assertNotNull("swiping it away stops it", shown.deleteIntent);
        assertFalse(shadowOf(service.get()).isStoppedBySelf());
    }

    /** Pause pauses the video and the notification offers Play, which plays it again. */
    @Test
    public void pauseThenPlay() {
        background();
        start(BackgroundPlayService.ACTION_SHOW, 1);

        start(BackgroundPlayService.ACTION_PAUSE, 2);
        assertEquals(List.of("pause"), calls);
        Notification paused = posted();
        assertEquals("Paused in the background", text(paused));
        assertEquals(List.of("Play", "Stop"), titles(paused));
        assertFalse("a paused one can be swiped away", (paused.flags & Notification.FLAG_ONGOING_EVENT) != 0);

        start(BackgroundPlayService.ACTION_PLAY, 3);
        assertEquals(List.of("pause", "play"), calls);
        assertEquals(List.of("Pause", "Stop"), titles(posted()));
        assertFalse(shadowOf(service.get()).isStoppedBySelf());
    }

    /** Stop pauses the video, ends the session and takes the notification down. */
    @Test
    public void stopEndsEverything() {
        background();
        start(BackgroundPlayService.ACTION_SHOW, 1);

        start(BackgroundPlayService.ACTION_STOP, 2);

        assertEquals(List.of("pause"), calls);
        assertFalse(BackgroundPlay.active());
        assertTrue(shadowOf(service.get()).isForegroundStopped());
        assertTrue(shadowOf(service.get()).isStoppedBySelf());
    }

    /**
     * Started as the screen pauses, before it stops, as Android 17 needs, the service stays up while
     * Instagram is still leaving, and goes once Instagram comes back.
     */
    @Test
    public void aServiceStartedAsTheScreenPausesStaysUpWhileLeaving() {
        BackgroundPlay.watch(RuntimeEnvironment.getApplication());
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        BackgroundPlay.started(player);
        BackgroundPlay.volume(player, 1f);
        playing.add(player);
        BackgroundPlay.interactiveForTests = true;
        BackgroundPlay.leaving(controller.get());
        controller.pause();
        assertEquals(1, BackgroundPlay.serviceStartsForTests);

        start(BackgroundPlayService.ACTION_SHOW, 1);
        assertFalse("up while Instagram still leaves", shadowOf(service.get()).isStoppedBySelf());
        assertEquals("Playing in the background", text(shadowOf(service.get()).getLastForegroundNotification()));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(BackgroundPlayService.TICK_MS));
        assertFalse("its check keeps it up", shadowOf(service.get()).isStoppedBySelf());

        controller.resume();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(BackgroundPlayService.TICK_MS));
        assertTrue("Instagram came back, so it goes", shadowOf(service.get()).isStoppedBySelf());
        assertTrue("nothing was paused", calls.isEmpty());
    }

    /** Started with no session left, it stops at once. */
    @Test
    public void noSessionNoService() {
        start(BackgroundPlayService.ACTION_SHOW, 1);

        assertTrue(shadowOf(service.get()).isStoppedBySelf());
        assertTrue(calls.isEmpty());
    }

    /** The regular check ends a session left paused too long. */
    @Test
    public void theTickEndsALongPause() {
        background();
        start(BackgroundPlayService.ACTION_SHOW, 1);
        start(BackgroundPlayService.ACTION_PAUSE, 2);

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(BackgroundPlayService.TICK_MS));
        assertTrue(BackgroundPlay.active());
        BackgroundPlay.pausedSinceForTests(SystemClock.uptimeMillis() - BackgroundPlay.PAUSED_LIMIT_MS);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(BackgroundPlayService.TICK_MS));

        assertFalse(BackgroundPlay.active());
        assertTrue(shadowOf(service.get()).isStoppedBySelf());
    }

    /** Swiping Instagram away from recents, or the service dying, ends the session with the video paused. */
    @Test
    public void swipedAwayOrDestroyedEndsIt() {
        background();
        start(BackgroundPlayService.ACTION_SHOW, 1);
        service.get().onTaskRemoved(new Intent());
        assertFalse(BackgroundPlay.active());

        background();
        service.destroy();
        service = null;
        assertFalse(BackgroundPlay.active());
        assertEquals(List.of("pause", "pause"), calls);
    }

    /**
     * A Root Mount install keeps Meta's manifest, so the service's start comes back null: the app shows
     * the notification itself, swipeable, and its buttons still pause, play and stop (#349).
     */
    @Test
    public void withoutTheServiceTheAppShowsIt() {
        Application app = RuntimeEnvironment.getApplication();
        Context noService = new ContextWrapper(app) {
            @Override
            public ComponentName startForegroundService(Intent intent) {
                return null;
            }
        };
        background();

        BackgroundPlayService.start(noService);

        Notification shown = posted();
        assertEquals("Playing in the background", text(shown));
        assertEquals(List.of("Pause", "Stop"), titles(shown));
        assertTrue(shadowOf(shown.actions[0].actionIntent).isBroadcastIntent());
        assertFalse("it can be swiped away while it plays", (shown.flags & Notification.FLAG_ONGOING_EVENT) != 0);
        assertEquals(BackgroundPlayService.ACTION_STOP, shadowOf(shown.deleteIntent).getSavedIntent().getAction());

        press(shown, 0);
        assertEquals(List.of("pause"), calls);
        Notification paused = posted();
        assertEquals("Paused in the background", text(paused));
        assertEquals(List.of("Play", "Stop"), titles(paused));

        press(paused, 0);
        assertEquals(List.of("pause", "play"), calls);
        Notification again = posted();
        assertEquals(List.of("Pause", "Stop"), titles(again));

        press(again, 1);
        assertEquals(List.of("pause", "play", "pause"), calls);
        assertFalse(BackgroundPlay.active());
        NotificationManager manager = app.getSystemService(NotificationManager.class);
        assertNull("Stop takes it down", shadowOf(manager).getNotification(BackgroundPlayService.NOTIFICATION_ID));

        app.sendBroadcast(shadowOf(again.deleteIntent).getSavedIntent());
        shadowOf(Looper.getMainLooper()).idle();
        assertNull("nothing listens once it's down", shadowOf(manager).getNotification(BackgroundPlayService.NOTIFICATION_ID));
    }

    private static void press(Notification notification, int button) {
        Intent sent = shadowOf(notification.actions[button].actionIntent).getSavedIntent();
        RuntimeEnvironment.getApplication().sendBroadcast(sent);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void background() {
        Activity screen = Robolectric.buildActivity(Activity.class).setup().get();
        BackgroundPlay.started(player);
        BackgroundPlay.volume(player, 1f);
        playing.add(player);
        BackgroundPlay.leaving(screen);
        BackgroundPlay.stopped(screen);
        assertTrue(BackgroundPlay.active());
    }

    private void start(String action, int startId) {
        Intent intent = new Intent(RuntimeEnvironment.getApplication(), BackgroundPlayService.class).setAction(action);
        if (service == null) service = Robolectric.buildService(BackgroundPlayService.class, intent).create();
        else service.withIntent(intent);
        service.startCommand(0, startId);
    }

    private Notification posted() {
        NotificationManager manager = RuntimeEnvironment.getApplication().getSystemService(NotificationManager.class);
        Notification notification = shadowOf(manager).getNotification(BackgroundPlayService.NOTIFICATION_ID);
        assertNotNull(notification);
        return notification;
    }

    private static String text(Notification notification) {
        CharSequence text = notification.extras.getCharSequence(Notification.EXTRA_TEXT);
        return text == null ? null : text.toString();
    }

    private static List<String> titles(Notification notification) {
        List<String> titles = new ArrayList<>();
        if (notification.actions != null) {
            for (Notification.Action action : notification.actions) titles.add(action.title.toString());
        }
        return titles;
    }
}
