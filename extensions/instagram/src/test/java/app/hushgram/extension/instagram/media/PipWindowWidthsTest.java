/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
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

    /**
     * The S22 still broke captions a few letters in after the map was emptied: each account's caption
     * builders were made at the window's width. Every holder Instagram made has them made again at the
     * screen's width, with the screen that came back, at both moments the map is emptied.
     */
    @Test
    public void aScreenBackFromTheWindowRemakesEachAccountsCaptions() {
        Object first = new Object();
        Object second = new Object();
        PipWindowWidths.captionsMade(first);
        PipWindowWidths.captionsMade(second);
        PipWindowWidths.captionsMade(first);
        View decor = screen.getWindow().getDecorView();
        screens.windowed = true;
        decor.layout(0, 0, 200, 300);
        PipWindowWidths.screenLeft(screen);
        assertEquals("nothing while it's in the window", 0, screens.remade.size());

        screens.windowed = false;
        PipWindowWidths.screenResumed(screen);
        assertEquals("each holder once, back on the full screen", 2, screens.remade.size());
        assertTrue(screens.remade.contains(first));
        assertTrue(screens.remade.contains(second));
        assertEquals("with the screen that came back", Collections.singleton(screen), new HashSet<>(screens.on));
        decor.layout(0, 0, 1080, 2000);
        assertEquals("and again at the full width", 4, screens.remade.size());
        assertEquals(Collections.singleton(screen), new HashSet<>(screens.on));
        String report = String.valueOf(HookStatus.report());
        assertTrue(report, report.contains(PipWindowWidths.CAPTIONS_REMADE + " 4"));
        assertTrue(report, report.contains(PipWindowWidths.CAPTIONS_KEPT + " 3"));

        PipWindowWidths.screenResumed(screen);
        assertEquals("a later resume with no trip", 4, screens.remade.size());
    }

    @Test
    public void noTripRemakesNoCaptions() {
        PipWindowWidths.captionsMade(new Object());
        PipWindowWidths.captionsMade(null);
        PipWindowWidths.screenLeft(screen);
        PipWindowWidths.screenResumed(screen);
        assertEquals(0, screens.remade.size());
    }

    @Test
    public void pausedRemakesNoCaptions() {
        PipWindowWidths.captionsMade(new Object());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        screens.windowed = true;
        PipWindowWidths.screenLeft(screen);
        screens.windowed = false;
        PipWindowWidths.screenResumed(screen);
        assertEquals(0, screens.remade.size());
    }

    /** One holder that throws leaves the next one made again, and nothing reaches Instagram. */
    @Test
    public void aHolderThatThrowsLeavesTheRest() {
        Object first = new Object();
        Object second = new Object();
        PipWindowWidths.captionsMade(first);
        PipWindowWidths.captionsMade(second);
        screens.throwing = first;
        screens.windowed = true;
        PipWindowWidths.screenLeft(screen);
        screens.windowed = false;
        PipWindowWidths.screenResumed(screen);
        assertEquals(Collections.singletonList(second), screens.remade);
        assertEquals(1, screens.forgets);
    }

    private static final class FakeScreens implements PipWindowWidths.Screens {
        boolean windowed;
        int forgets;
        Object throwing;
        final List<Object> remade = new ArrayList<>();
        final List<Activity> on = new ArrayList<>();

        @Override
        public boolean showing(Activity screen) {
            return windowed;
        }

        @Override
        public void forget() {
            forgets++;
        }

        @Override
        public void remake(Object captions, Activity screen) {
            if (captions == throwing) throw new IllegalStateException("test");
            remade.add(captions);
            on.add(screen);
        }
    }
}
