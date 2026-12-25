/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import org.example.pinch.PinchListenerStandIn;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.DiagnosticRedactor;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * The reels viewer and pinch listener an account has, as the screen report and the pinch rows say
 * them (#1183, #1206, #1234): the names the app has at runtime, what the listener heard, what
 * Instagram answered for its own zoom, and a line on both rows when the viewer never hands the
 * listener a touch.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class ReelPinchReportTest {
    private static final int PAGER_ID = 0x7f0b0401;
    private static final String NOTE =
            "This account's reels player didn't pass any touch to HushGram, so pinching can't work here yet.";

    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** Instagram's pager, by a class of its own so its name shows. */
    static final class ReelsPager extends FrameLayout {
        ReelsPager(Context context) {
            super(context);
        }
    }

    /** A reel's view, by a class of its own. */
    static final class ReelSurface extends View {
        ReelSurface(Context context) {
            super(context);
        }
    }

    @Before
    public void start() throws Exception {
        ReelPinchReport.clearForTests();
        ReelPinchReport.pagerIdForTests(PAGER_ID);
        Settings.PINCH_CLEAR_MODE.resetToDefault();
        Settings.PINCH_ZOOM_REELS.resetToDefault();
        HookStatus.clear();
        build(EnumSet.of(PatchFamily.REEL_DECLUTTER, PatchFamily.REEL_ZOOM));
    }

    @After
    public void restore() throws Exception {
        ReelPinchReport.clearForTests();
        ReelClearMode.forget();
        Settings.PINCH_CLEAR_MODE.resetToDefault();
        Settings.PINCH_ZOOM_REELS.resetToDefault();
        HookStatus.clear();
        build(null);
    }

    private static void build(Set<PatchFamily> families) throws Exception {
        Field forced = PatchFamily.class.getDeclaredField("inBuildForTests");
        forced.setAccessible(true);
        forced.set(null, families);
    }

    private static MotionEvent event(int action) {
        return MotionEvent.obtain(0, 10, action, 100f, 200f, 0);
    }

    @Test
    public void namesTheViewerAndTheListenerAsTheAppHasThem() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout decor = new FrameLayout(context);
        ReelsPager pager = new ReelsPager(context);
        pager.setId(PAGER_ID);
        FrameLayout page = new FrameLayout(context);
        ReelSurface reel = new ReelSurface(context);
        page.addView(reel);
        pager.addView(page);
        decor.addView(pager);

        PinchListenerStandIn listener = new PinchListenerStandIn();
        listener.touch(reel, event(MotionEvent.ACTION_DOWN));
        listener.touch(reel, event(MotionEvent.ACTION_MOVE));
        listener.touch(reel, event(MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT)));
        listener.onScaleEnd();
        listener.touch(reel, event(MotionEvent.ACTION_DOWN));
        ReelClearMode.paged();
        assertTrue("Instagram's own zoom answered", ReelZoom.zoom(1));

        List<String> lines = ReelPinchReport.lines(decor);
        String text = String.join("\n", lines);
        assertEquals(text, 3, lines.size());
        assertTrue(text, lines.get(0).startsWith("reels viewer: " + ReelsPager.class.getName() + " id "
                + ReelPinchReport.PAGER + ", "));
        assertTrue(text, lines.get(0).endsWith(", 1 reels landed on"));
        assertEquals("reels pinch listener: " + PinchListenerStandIn.class.getName() + " on " + ReelSurface.class.getName()
                + ", 2 touches, 1 with a second finger, 1 pinch ends", lines.get(1));
        assertEquals("reels zoom flags: Instagram answered yes, HushGram yes", lines.get(2));
        assertEquals("nothing in it is taken out", text, DiagnosticRedactor.redact(text));
        assertNull("the listener heard it, so the rows say nothing more", ReelPinchReport.rowNote());

        // Pinch for clear mode wins over Instagram's zoom, which the flags line shows.
        Settings.PINCH_CLEAR_MODE.save(true);
        ReelZoom.zoom(1);
        assertEquals("reels zoom flags: Instagram answered yes, HushGram no", ReelPinchReport.lines(null).get(2));

        // With the viewer gone from the window, the one the listener's reel was in is named.
        assertTrue(ReelPinchReport.lines(null).get(0),
                ReelPinchReport.lines(null).get(0).startsWith("reels viewer: " + ReelsPager.class.getName() + ", seen earlier"));
    }

    /** A viewer that lands on reels while the listener hears no touch gets the rows' line and says so in the report. */
    @Test
    public void aViewerTheListenerNeverHearsIsOnTheRowsAndInTheReport() {
        ReelClearMode.settled(new ReelsPager(RuntimeEnvironment.getApplication()), null);
        for (int i = 1; i < ReelPinchReport.PAGES_WITHOUT_A_TOUCH; i++) ReelClearMode.paged();
        assertNull("one reel can play on by itself before a touch", ReelPinchReport.rowNote());
        assertEquals("reels pinch listener: none heard a touch on a reel since Instagram started",
                ReelPinchReport.lines(null).get(1));

        ReelClearMode.paged();
        assertEquals(NOTE, ReelPinchReport.rowNote());
        List<String> lines = ReelPinchReport.lines(null);
        assertEquals("reels viewer: " + ReelsPager.class.getName() + ", seen earlier, "
                + ReelPinchReport.PAGES_WITHOUT_A_TOUCH + " reels landed on", lines.get(0));
        assertEquals("reels pinch listener: none heard a touch on a reel since Instagram started, so Pinch to zoom "
                + "on Reels and Pinch for clear mode can't work on this reels viewer", lines.get(1));
        assertEquals("reels zoom flags: not read since Instagram started", lines.get(2));

        // A touch the listener hears takes the line away again.
        new PinchListenerStandIn().touch(new ReelSurface(RuntimeEnvironment.getApplication()), event(MotionEvent.ACTION_DOWN));
        assertNull(ReelPinchReport.rowNote());
    }

    @Test
    public void saysNothingWithoutEitherPinchPatch() throws Exception {
        build(EnumSet.noneOf(PatchFamily.class));
        assertTrue(ReelPinchReport.lines(null).isEmpty());
        build(EnumSet.of(PatchFamily.REEL_ZOOM));
        List<String> lines = ReelPinchReport.lines(null);
        assertEquals(String.join("\n", lines), 3, lines.size());
        assertEquals("reels viewer: none seen since Instagram started", lines.get(0));
        assertEquals("reels pinch listener: not watched, Clean up Reels isn't in this build", lines.get(1));
    }
}
