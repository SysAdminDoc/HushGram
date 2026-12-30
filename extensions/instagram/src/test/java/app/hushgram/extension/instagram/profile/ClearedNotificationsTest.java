/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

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

import java.util.concurrent.TimeUnit;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** #1291: Clear all on the Notifications page hides the rows there now for that account alone, new ones show, and Undo brings them back. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ClearedNotificationsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private Context context;
    private ActivityController<Activity> controller;

    /** Shaped like Instagram 460's notification row: one public method answering the server's time as a double, and others that don't. */
    static final class Row {
        private final double time;
        Row(double time) {
            this.time = time;
        }
        public double A00() {
            return time;
        }
        public String A01() {
            return "comment_like";
        }
        public int A02() {
            return 1;
        }
    }

    /** A row whose class has two times, which can't be told apart. */
    static final class TwoTimes {
        public double A00() {
            return 100;
        }
        public double A01() {
            return 100;
        }
    }

    /** Stands in for the page, whose base class answers getSession(). */
    public static final class Page {
        public Object getSession() {
            return null;
        }
    }

    @Before
    public void clean() {
        context = RuntimeEnvironment.getApplication();
        reset();
        Settings.CLEAR_NOTIFICATIONS.save(true);
    }

    @After
    public void restore() {
        if (controller != null) controller.close();
        reset();
    }

    private void reset() {
        context.getSharedPreferences(ClearedNotifications.STORE, Context.MODE_PRIVATE).edit().clear().commit();
        ClearedNotifications.forgetForTests();
        Settings.CLEAR_NOTIFICATIONS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    /** What the list builder would draw for [account] from rows with these times: the rows not skipped. */
    private static String drawn(String account, double... times) {
        ClearedNotifications.buildingFor(account);
        StringBuilder kept = new StringBuilder();
        for (double time : times) {
            if (ClearedNotifications.skipsClearedRow(new Row(time))) continue;
            if (kept.length() > 0) kept.append(' ');
            kept.append((long) time);
        }
        return kept.toString();
    }

    @Test
    public void aClearHidesTheRowsThereAndNewOnesShowForThatAccountAlone() {
        assertEquals("nothing cleared, all show", "300 200 100", drawn("111", 300, 200, 100));
        assertEquals("another account's list", "250 150", drawn("222", 250, 150));
        assertEquals("nothing cleared yet answers no line", ClearedNotifications.NONE, ClearedNotifications.clear(context, "111"), 0);
        assertEquals(300, ClearedNotifications.line(context, "111"), 0);
        assertEquals("the cleared rows are gone, from a page or the saved copy alike", "", drawn("111", 300, 200, 100));
        assertEquals("a newer one shows", "301", drawn("111", 301, 300, 200));
        assertEquals("the other account keeps its rows", "250 150", drawn("222", 250, 150));
        assertEquals(ClearedNotifications.NONE, ClearedNotifications.clear(context, "222"), 0);
        assertNull("nothing newer than its line is there, so nothing to clear", ClearedNotifications.clear(context, "222"));
        assertEquals("the other account's clear is its own", "", drawn("222", 250, 150));
        assertEquals("the first account's newer row still shows", "301", drawn("111", 301));

        // The line is kept on the phone and read back after Instagram starts again.
        ClearedNotifications.forgetForTests();
        assertEquals("301", drawn("111", 301, 300));
        assertEquals("", drawn("222", 250));
    }

    @Test
    public void undoAndShowClearedBringThemBackAndOffOrPausedHidesNothing() {
        drawn("111", 300, 200);
        double before = ClearedNotifications.clear(context, "111");
        assertEquals("", drawn("111", 300, 200));
        ClearedNotifications.undo(context, "111", before);
        assertNull(ClearedNotifications.line(context, "111"));
        assertEquals("Undo brings them back", "300 200", drawn("111", 300, 200));

        // A second clear keeps the first line for its Undo.
        ClearedNotifications.clear(context, "111");
        drawn("111", 400, 300);
        double first = ClearedNotifications.clear(context, "111");
        assertEquals(300, first, 0);
        ClearedNotifications.undo(context, "111", first);
        assertEquals("Undo goes back to the first clear", "400", drawn("111", 400, 300, 200));

        Settings.CLEAR_NOTIFICATIONS.save(false);
        assertEquals("off, everything shows", "400 300 200", drawn("111", 400, 300, 200));
        Settings.CLEAR_NOTIFICATIONS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused, everything shows", "400 300 200", drawn("111", 400, 300, 200));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        assertTrue(ClearedNotifications.showCleared(context, "111"));
        assertFalse("nothing left to bring back", ClearedNotifications.showCleared(context, "111"));
        assertEquals("shown again", "400 300 200", drawn("111", 400, 300, 200));

        // A row whose time can't be told is never hidden.
        ClearedNotifications.clear(context, "111");
        ClearedNotifications.buildingFor("111");
        assertFalse(ClearedNotifications.skipsClearedRow(new TwoTimes()));
        assertFalse(ClearedNotifications.skipsClearedRow(new Object()));
        assertFalse(ClearedNotifications.skipsClearedRow(null));
    }

    /**
     * S22 pass 7: after a clear the list ended on Instagram's loading row, whose spinner asked for page after page
     * of cleared rows and never stopped. A pass whose last row was cleared now answers no more pages; a newer row
     * last, a new pass, the switch off or paused, and Instagram's own no all keep Instagram's answer.
     */
    @Test
    public void aListEndingOnClearedRowsAsksForNoMorePages() {
        HookStatus.clear();
        assertEquals("300 200", drawn("111", 300, 200));
        assertTrue("nothing cleared, Instagram's answer", ClearedNotifications.morePages(1));
        ClearedNotifications.clear(context, "111");

        assertEquals("", drawn("111", 300, 200));
        assertFalse("every older page is cleared too", ClearedNotifications.morePages(1));
        assertFalse("Instagram's own no stays", ClearedNotifications.morePages(0));
        assertEquals(1, HookStatus.count(FamilyNames.PROFILE_SUGGESTIONS, ClearedNotifications.NO_MORE_PAGES));

        assertEquals("a newer row first, the cleared ones last", "301", drawn("111", 301, 300));
        assertFalse(ClearedNotifications.morePages(1));
        assertEquals("only newer rows so far", "303 302", drawn("111", 303, 302));
        assertTrue("the next page may hold newer rows", ClearedNotifications.morePages(1));
        ClearedNotifications.buildingFor("111");
        assertTrue("a new pass starts with nothing cleared seen", ClearedNotifications.morePages(1));

        drawn("111", 300);
        Settings.CLEAR_NOTIFICATIONS.save(false);
        assertTrue("off", ClearedNotifications.morePages(1));
        Settings.CLEAR_NOTIFICATIONS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue("paused", ClearedNotifications.morePages(1));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    /** On the page: the button sits over it, a tap covers it until the list is built again, and Undo on the cover puts the line back. */
    @Test
    public void theButtonCoversThePageUntilTheListIsBuiltAgainAndUndoPutsTheLineBack() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        ViewGroup content = activity.findViewById(android.R.id.content);
        FrameLayout page = new FrameLayout(activity);
        content.addView(page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        drawn("", 300, 200);
        ClearedNotifications.pageShown(new Page(), page);
        settle(page);
        TextView button = content.findViewWithTag(ClearAllButton.TAG);
        assertNotNull("the button is over the page", button);
        assertEquals("Clear all", button.getText().toString());
        assertEquals(View.VISIBLE, button.getVisibility());

        assertTrue(button.performClick());
        settle(page);
        View cover = content.findViewWithTag(ClearAllButton.COVER_TAG);
        assertNotNull("a tap covers the page", cover);
        assertEquals("the button steps aside under the cover", View.GONE, button.getVisibility());
        assertEquals(300, ClearedNotifications.line(context, ""), 0);
        TextView undo = findText((ViewGroup) cover, "Undo");
        assertNotNull(undo);
        assertTrue(undo.performClick());
        settle(page);
        assertNull("Undo takes the cover off", content.findViewWithTag(ClearAllButton.COVER_TAG));
        assertNull("and puts the line back", ClearedNotifications.line(context, ""));
        assertEquals(View.VISIBLE, button.getVisibility());

        assertTrue(button.performClick());
        settle(page);
        assertNotNull(content.findViewWithTag(ClearAllButton.COVER_TAG));
        assertEquals("the next list leaves the cleared rows out", "", drawn("", 300, 200));
        ShadowLooper.idleMainLooper(ClearAllButton.COVER_LINGER_MS + 50, TimeUnit.MILLISECONDS);
        settle(page);
        assertNull("the cover comes off once the list is built again", content.findViewWithTag(ClearAllButton.COVER_TAG));
        assertEquals(300, ClearedNotifications.line(context, ""), 0);

        content.removeView(page);
        ShadowLooper.idleMainLooper();
        assertNull("the button goes with the page", content.findViewWithTag(ClearAllButton.TAG));
    }

    /** Lays the window out at a phone's size and draws a frame, which places the button and the cover. */
    private static void settle(View page) {
        ShadowLooper.idleMainLooper();
        View root = page.getRootView();
        root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 320, 480);
        page.getViewTreeObserver().dispatchOnPreDraw();
        ShadowLooper.idleMainLooper();
    }

    private static TextView findText(ViewGroup group, String text) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof TextView && text.contentEquals(((TextView) child).getText())) return (TextView) child;
            if (child instanceof ViewGroup) {
                TextView found = findText((ViewGroup) child, text);
                if (found != null) return found;
            }
        }
        return null;
    }
}
