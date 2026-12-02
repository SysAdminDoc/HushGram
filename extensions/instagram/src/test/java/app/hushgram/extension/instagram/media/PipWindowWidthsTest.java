/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.view.View;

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

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Instagram keeps the window's width per Configuration, and a trip through picture in picture can
 * leave the full screen's with the window's width, so captions wrap after a word or two (#909). A
 * screen back from the window has the widths emptied at once and again as it first lays out at a
 * new width; nothing else does.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class PipWindowWidthsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final FakeScreens screens = new FakeScreens();
    private ActivityController<Activity> controller;
    private Activity screen;

    @Before
    public void start() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        PipWindowWidths.resetForTests();
        BackgroundPlay.resetForTests();
        PipWindowWidths.screensForTests = screens;
        controller = Robolectric.buildActivity(Activity.class).setup();
        screen = controller.get();
    }

    @After
    public void restore() {
        PipWindowWidths.resetForTests();
        BackgroundPlay.resetForTests();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @Test
    public void aScreenBackFromTheWindowForgetsTheWidths() {
        View decor = screen.getWindow().getDecorView();
        screens.windowed = true;
        decor.layout(0, 0, 200, 300);
        PipWindowWidths.screenLeft(screen);
        assertEquals("nothing while it's in the window", 0, screens.forgets);

        screens.windowed = false;
        PipWindowWidths.screenResumed(screen);
        assertEquals("back on the full screen", 1, screens.forgets);
        decor.layout(0, 0, 1080, 2000);
        assertEquals("laid out at the full width", 2, screens.forgets);
        decor.layout(0, 0, 720, 2000);
        assertEquals("only the first new width", 2, screens.forgets);
        PipWindowWidths.screenResumed(screen);
        assertEquals("a later resume with no trip", 2, screens.forgets);
    }

    @Test
    public void aScreenNeverInTheWindowForgetsNothing() {
        View decor = screen.getWindow().getDecorView();
        PipWindowWidths.screenLeft(screen);
        PipWindowWidths.screenResumed(screen);
        decor.layout(0, 0, 200, 300);
        decor.layout(0, 0, 1080, 2000);
        assertEquals(0, screens.forgets);
    }

    @Test
    public void aScreenResumedInTheWindowWaitsForTheFullScreen() {
        screens.windowed = true;
        PipWindowWidths.screenLeft(screen);
        PipWindowWidths.screenResumed(screen);
        assertEquals("still in the window", 0, screens.forgets);
        screens.windowed = false;
        PipWindowWidths.screenResumed(screen);
        assertEquals("then back", 1, screens.forgets);
    }

    @Test
    public void pausedForgetsNothing() {
        View decor = screen.getWindow().getDecorView();
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        screens.windowed = true;
        PipWindowWidths.screenLeft(screen);
        screens.windowed = false;
        PipWindowWidths.screenResumed(screen);
        decor.layout(0, 0, 200, 300);
        decor.layout(0, 0, 1080, 2000);
        assertEquals(0, screens.forgets);
    }

    /** Keep playing in the background's activity watch tells it each pause and resume. */
    @Test
    public void theActivityWatchTellsIt() {
        BackgroundPlay.watch(RuntimeEnvironment.getApplication());
        ActivityController<Activity> watched = Robolectric.buildActivity(Activity.class).setup();
        screens.windowed = true;
        watched.pause();
        screens.windowed = false;
        watched.resume();
        assertEquals(1, screens.forgets);
    }

    private static final class FakeScreens implements PipWindowWidths.Screens {
        boolean windowed;
        int forgets;

        @Override
        public boolean showing(Activity screen) {
            return windowed;
        }

        @Override
        public void forget() {
            forgets++;
        }
    }
}
