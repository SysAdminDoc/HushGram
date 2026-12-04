/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import android.os.PowerManager;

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

import java.time.Duration;
import java.util.Collections;
import java.util.List;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.DiagnosticRedactor;

/**
 * Whether Instagram is in front, for HushGram's repeating work (#890): in front while one of its
 * activities is resumed, behind once every one is paused and stopped, the screen going off included.
 * A loop asking behind stops there and runs again once an activity resumes. Only runs behind are
 * counted, and the counts last across a restart in a file of their own.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class BackgroundWorkTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private Context context;
    private ActivityController<Activity> controller;

    /** A loop's next run, noting how often it ran. */
    private static final class Step implements Runnable {
        int runs;

        @Override
        public void run() {
            runs++;
        }
    }

    @Before
    public void prepare() {
        BackgroundWork.forgetForTests();
        context = RuntimeEnvironment.getApplication();
        saved().edit().clear().commit();
        batterySaved().edit().clear().commit();
        BackgroundWork.install(context);
        controller = Robolectric.buildActivity(Activity.class).setup();
    }

    @After
    public void restore() {
        BackgroundWork.forgetForTests();
        controller.close();
        saved().edit().clear().commit();
        batterySaved().edit().clear().commit();
    }

    private SharedPreferences saved() {
        return context.getSharedPreferences(BackgroundWork.FILE, Context.MODE_PRIVATE);
    }

    private SharedPreferences batterySaved() {
        return context.getSharedPreferences(BackgroundWork.BATTERY_FILE, Context.MODE_PRIVATE);
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void behind() {
        controller.pause().stop();
    }

    @Test
    public void inFrontBeforeAnyActivitySays() {
        BackgroundWork.forgetForTests();
        assertTrue(BackgroundWork.inFront());
        Step step = new Step();
        assertTrue(BackgroundWork.mayRun(BackgroundWork.FEED_SEEK_BAR, step));
        BackgroundWork.ran(BackgroundWork.SAVES);
        assertEquals(0, BackgroundWork.parkedForTests());
        assertEquals(0L, BackgroundWork.countForTests(BackgroundWork.FEED_SEEK_BAR));
        assertEquals(0L, BackgroundWork.countForTests(BackgroundWork.SAVES));
    }

    @Test
    public void aResumedActivityIsInFrontAndNothingIsCounted() {
        assertTrue(BackgroundWork.inFront());
        Step step = new Step();
        assertTrue(BackgroundWork.mayRun(BackgroundWork.FEED_SEEK_BAR, step));
        BackgroundWork.ran(BackgroundWork.CALL_RECORDING);
        assertEquals(0, BackgroundWork.parkedForTests());
        for (BackgroundWork.Source source : BackgroundWork.SOURCES) {
            assertEquals(source.name, 0L, BackgroundWork.countForTests(source));
        }
        assertEquals(Collections.singletonList("nothing has run with Instagram in the background"), BackgroundWork.report());
    }

    /** Every activity paused and stopped, the loop stops where it asks, once, and the stop is counted. */
    @Test
    public void behindALoopStopsWhereItAsks() {
        behind();
        assertFalse(BackgroundWork.inFront());
        Step step = new Step();
        assertFalse(BackgroundWork.mayRun(BackgroundWork.FEED_SEEK_BAR, step));
        assertFalse("asked again, it waits once", BackgroundWork.mayRun(BackgroundWork.FEED_SEEK_BAR, step));
        assertEquals(1, BackgroundWork.parkedForTests());
        assertEquals(2L, BackgroundWork.countForTests(BackgroundWork.FEED_SEEK_BAR));
        idle();
        assertEquals("nothing runs it behind", 0, step.runs);
    }

    /** The screen going off pauses and stops Instagram's activity too. */
    @Test
    public void screenOffIsBehind() {
        PowerManager power = context.getSystemService(PowerManager.class);
        shadowOf(power).setIsInteractive(false);
        try {
            behind();
            assertFalse(BackgroundWork.inFront());
            assertFalse(BackgroundWork.mayRun(BackgroundWork.SELECT_ALL, new Step()));
            assertEquals(1L, BackgroundWork.countForTests(BackgroundWork.SELECT_ALL));
        } finally {
            shadowOf(power).setIsInteractive(true);
        }
    }

    /** As an activity resumes, each stopped loop runs once, on the main thread, and nothing waits after. */
    @Test
    public void resumingRunsTheStoppedLoopsOnce() {
        behind();
        Step first = new Step();
        Step second = new Step();
        BackgroundWork.mayRun(BackgroundWork.FEED_SEEK_BAR, first);
        BackgroundWork.mayRun(BackgroundWork.BLOCKED_SEARCH, second);
        assertEquals(2, BackgroundWork.parkedForTests());

        controller.start().resume();
        assertTrue(BackgroundWork.inFront());
        idle();
        assertEquals(1, first.runs);
        assertEquals(1, second.runs);
        assertEquals(0, BackgroundWork.parkedForTests());
        idle();
        assertEquals("once only", 1, first.runs);
        assertTrue(BackgroundWork.mayRun(BackgroundWork.FEED_SEEK_BAR, first));
    }

    /** One Instagram screen opening over another keeps Instagram in front; the last one going leaves it behind. */
    @Test
    public void anotherInstagramScreenKeepsItInFront() {
        ActivityController<Activity> other = Robolectric.buildActivity(Activity.class).setup();
        try {
            behind();
            assertTrue("the other screen is resumed", BackgroundWork.inFront());
            other.pause().stop();
            assertFalse(BackgroundWork.inFront());
            other.start().resume();
            assertTrue(BackgroundWork.inFront());
        } finally {
            other.close();
        }
    }

    /** Work that goes on behind is counted only behind, and a source the report doesn't name never is. */
    @Test
    public void onlyRunsBehindAreCounted() {
        BackgroundWork.ran(BackgroundWork.SAVES);
        assertEquals("in front", 0L, BackgroundWork.countForTests(BackgroundWork.SAVES));

        behind();
        BackgroundWork.ran(BackgroundWork.SAVES);
        BackgroundWork.ran(new BackgroundWork.Source("other", "Other", false));
        assertEquals(1L, BackgroundWork.countForTests(BackgroundWork.SAVES));
        assertEquals(0, BackgroundWork.parkedForTests());

        controller.start().resume();
        BackgroundWork.ran(BackgroundWork.SAVES);
        assertEquals("in front again", 1L, BackgroundWork.countForTests(BackgroundWork.SAVES));
    }

    /** The counts are written a minute after a count, to their own file, one count and one time per source. */
    @Test
    public void theCountsAreWrittenAMinuteLater() {
        behind();
        BackgroundWork.ran(BackgroundWork.SAVES);
        assertEquals("not yet", 0L, saved().getLong("saves.count", 0L));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(BackgroundWork.FLUSH_MS));
        assertEquals(1L, saved().getLong("saves.count", 0L));
        assertTrue(saved().getLong("saves.last", 0L) > 0L);
        assertEquals("since, then a count and a time per source", 1 + 2 * BackgroundWork.SOURCES.length, saved().getAll().size());
    }

    /** What an earlier process counted is added to the new one's, and the report reads it back. */
    @Test
    public void theCountsLastAcrossARestart() {
        behind();
        BackgroundWork.ran(BackgroundWork.SAVES);
        BackgroundWork.ran(BackgroundWork.SAVES);
        BackgroundWork.mayRun(BackgroundWork.SELECT_ALL, new Step());
        BackgroundWork.flush();
        idle();

        BackgroundWork.forgetForTests();
        List<String> lines = BackgroundWork.report();
        assertEquals(lines.toString(), 3, lines.size());
        assertTrue(lines.get(0), lines.get(0).matches("counted since \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"));
        assertTrue(lines.get(1), lines.get(1).matches(
                "Select all in Your activity: stopped 1 time with Instagram behind, last \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"));
        assertTrue(lines.get(2), lines.get(2).matches(
                "Saves: ran 2 times with Instagram behind, last \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"));
        assertEquals(2L, BackgroundWork.countForTests(BackgroundWork.SAVES));
    }

    /** The report's part has its title, and its lines come through the diagnostic redaction whole. */
    @Test
    public void theReportPartSurvivesRedaction() {
        behind();
        BackgroundWork.ran(BackgroundWork.MEDIA_CACHE);
        assertEquals("BACKGROUND WORK", BackgroundWork.SECTION.title());
        BackgroundWork.acted(BackgroundWork.PHOTO_SCAN);
        List<String> lines = BackgroundWork.SECTION.lines();
        assertTrue(lines.toString(), lines.size() > 5);
        for (String line : lines) assertEquals(line, DiagnosticRedactor.redact(line));
        assertTrue(lines.get(1), lines.get(1).startsWith("Media cache trim: ran 1 time with Instagram behind, last "));
        assertTrue(lines.get(2), lines.get(2).startsWith("Battery switches, counted since "));
        assertTrue(lines.get(3), lines.get(3).startsWith("  Background photo scan: stopped 1 time, last "));
        assertTrue(lines.get(4), lines.get(4).startsWith("Background helpers (Battery: Stop Instagram's background helpers, "));
        assertTrue("then this run", lines.get(5).startsWith("This run of Instagram: started "));
    }

    /**
     * What the Battery switches stopped is counted in front and behind alike (#341), in a file of its
     * own, one count and one time per hook, and the report reads it back after a restart.
     */
    @Test
    public void batteryCountsLastAcrossARestart() {
        BackgroundWork.acted(BackgroundWork.HEARTBEAT_ALARM);
        BackgroundWork.acted(BackgroundWork.HEARTBEAT_ALARM);
        behind();
        BackgroundWork.acted(BackgroundWork.ACCOUNT_CHECK);
        BackgroundWork.acted(new BackgroundWork.Source("other", "Other", true));
        assertEquals(Collections.singletonList("nothing has run with Instagram in the background"), BackgroundWork.report());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(BackgroundWork.FLUSH_MS));
        assertEquals(2L, batterySaved().getLong("heartbeat_alarm.count", 0L));
        assertEquals("since, then a count and a time per hook", 1 + 2 * BackgroundWork.BATTERY.length,
                batterySaved().getAll().size());

        BackgroundWork.forgetForTests();
        List<String> lines = BackgroundWork.batteryReport();
        assertEquals(lines.toString(), 3, lines.size());
        assertTrue(lines.get(0), lines.get(0).matches("Battery switches, counted since \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:"));
        assertTrue(lines.get(1), lines.get(1).matches(
                "  Heartbeat alarm: stopped 2 times, last \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"));
        assertTrue(lines.get(2), lines.get(2).matches(
                "  Account check: answered 1 time, last \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}"));
    }

    /**
     * Clear diagnostic data empties both files' counts, and its Undo puts them back beside what was
     * counted since. With nothing counted there's nothing to clear.
     */
    @Test
    public void clearEmptiesTheCountsAndUndoPutsThemBack() {
        assertNull("nothing counted", BackgroundWork.SECTION.clear());

        BackgroundWork.acted(BackgroundWork.HEARTBEAT_ALARM);
        BackgroundWork.acted(BackgroundWork.HEARTBEAT_ALARM);
        behind();
        BackgroundWork.ran(BackgroundWork.SAVES);
        BackgroundWork.flush();
        idle();

        Object cleared = BackgroundWork.SECTION.clear();
        assertNotNull(cleared);
        idle();
        assertEquals(Collections.singletonList("nothing has run with Instagram in the background"), BackgroundWork.report());
        assertEquals(Collections.singletonList("Battery switches: nothing stopped yet"), BackgroundWork.batteryReport());
        assertEquals(0L, batterySaved().getLong("heartbeat_alarm.count", -1L));
        assertEquals(0L, saved().getLong("saves.count", -1L));
        BackgroundWork.forgetForTests();
        assertEquals("the files were emptied too", 0L, BackgroundWork.countForTests(BackgroundWork.HEARTBEAT_ALARM));
        assertEquals(Collections.singletonList("Battery switches: nothing stopped yet"), BackgroundWork.batteryReport());

        BackgroundWork.acted(BackgroundWork.UPLOAD_ALARM);
        BackgroundWork.SECTION.restore(cleared);
        idle();
        assertEquals(2L, BackgroundWork.countForTests(BackgroundWork.HEARTBEAT_ALARM));
        assertEquals("counted since the clear", 1L, BackgroundWork.countForTests(BackgroundWork.UPLOAD_ALARM));
        assertEquals(1L, BackgroundWork.countForTests(BackgroundWork.SAVES));
        assertEquals(2L, batterySaved().getLong("heartbeat_alarm.count", 0L));
        assertEquals(1L, saved().getLong("saves.count", 0L));
    }
}
