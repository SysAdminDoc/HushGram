/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Resources;
import android.graphics.drawable.ColorDrawable;
import android.os.Looper;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.DiagnosticRedactor;

/**
 * The [SCREEN] report section (#535): a page that's there but blank shows up as the view that's
 * hidden, faded, moved or missing its video surface, the tab bar names the selected tab, a hidden
 * page isn't walked into, and nothing in it is something the redactor would take out.
 */
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w360dp-h640dp")
public class ScreenReportTest {
    private static final int BAR_ID = 0x7f0b0301;
    private static final int HOME_TAB_ID = 0x7f0b0302;
    private static final int REELS_TAB_ID = 0x7f0b0303;
    private static final int HOME_PAGE_ID = 0x7f0b0304;
    private static final int HOME_LIST_ID = 0x7f0b0305;
    private static final int REELS_PAGE_ID = 0x7f0b0306;
    private static final int HEADER_ID = 0x7f0b0307;
    private static final int BUTTON_ID = 0x7f0b0308;
    private static final int LOWER_ID = 0x7f0b0309;

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @After public void tearDown() {
        GlassTabBar.idForTests(ScreenReport.TAB_BAR, null);
    }

    @Test public void namesTheBlankPageAndTheSelectedTab() {
        GlassScrollHideTest.Probe activity = Robolectric.buildActivity(GlassScrollHideTest.Probe.class).setup().get();
        Context named = new Named(activity);
        FrameLayout root = new FrameLayout(activity);

        FrameLayout homePage = new FrameLayout(named);
        homePage.setId(HOME_PAGE_ID);
        FrameLayout homeList = new FrameLayout(named);
        homeList.setId(HOME_LIST_ID);
        homePage.addView(homeList, full());
        root.addView(homePage, full());

        FrameLayout reelsPage = new FrameLayout(named);
        reelsPage.setId(REELS_PAGE_ID);
        reelsPage.setAlpha(0f);
        reelsPage.setTranslationY(100f);
        reelsPage.setBackground(new ColorDrawable(0xFF000000));
        reelsPage.addView(new TextureView(activity), full());
        root.addView(reelsPage, full());

        LinearLayout bar = new LinearLayout(named);
        bar.setId(BAR_ID);
        View homeTab = new View(named);
        homeTab.setId(HOME_TAB_ID);
        homeTab.setSelected(true);
        View reelsTab = new View(named);
        reelsTab.setId(REELS_TAB_ID);
        bar.addView(homeTab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        bar.addView(reelsTab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        root.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 60, Gravity.BOTTOM));

        activity.setContentView(root);
        GlassTabBar.idForTests(ScreenReport.TAB_BAR, BAR_ID);
        ShadowLooper.idleMainLooper();
        // A tab's page is laid out while it shows and keeps its size once another tab hides it.
        homePage.setVisibility(View.GONE);
        ShadowLooper.idleMainLooper();

        List<String> lines = ScreenReport.describe(activity);
        String text = String.join("\n", lines);

        assertTrue(text, lines.get(0).startsWith("activity: Probe"));
        assertTrue(text, lines.contains("tabs: feed_tab (selected), clips_tab"));
        assertFalse("a bar without the glass has no pill line (#987):\n" + text, text.contains("glass pill:"));
        String home = only(lines, " id home_page ");
        assertTrue(home, home.contains(" gone"));
        assertFalse("a hidden page was walked into:\n" + text, text.contains("home_list"));
        String reels = only(lines, " id reels_page ");
        assertTrue(reels, reels.contains(" alpha 0"));
        assertTrue(reels, reels.contains(" moved 0,100"));
        assertTrue(reels, reels.contains(" background FF000000"));
        assertTrue(reels, reels.contains(" children 1"));
        assertTrue(text, only(lines, " TextureView ").contains(" no surface"));
        assertFalse("the tab bar covers too little to be listed:\n" + text, text.contains(" id tab_bar "));
        for (String line : lines) assertEquals(line, DiagnosticRedactor.redact(line));
    }

    @Test public void saysSoWithNoActivity() {
        assertEquals(Collections.singletonList("activity: none"), ScreenReport.describe(null));
    }

    @Test public void stopsAtTheLineLimit() {
        GlassScrollHideTest.Probe activity = Robolectric.buildActivity(GlassScrollHideTest.Probe.class).setup().get();
        FrameLayout root = new FrameLayout(activity);
        for (int i = 0; i < ScreenReport.MAX_LINES * 2; i++) root.addView(new View(activity), full());
        activity.setContentView(root);
        ShadowLooper.idleMainLooper();

        List<String> lines = ScreenReport.describe(activity);

        assertEquals("more views left out", lines.get(lines.size() - 1));
        int heading = lines.indexOf("views covering most of the window, outermost first:");
        assertEquals(ScreenReport.MAX_LINES, lines.size() - heading - 2);
    }

    /**
     * #1010: the [HOME TOP] section lists the views running across the top of the window with their top
     * padding, leaves out what's narrow or lower down, and keeps the newest note of each part for each view.
     */
    @Test public void homeTopNamesTheRoomAtTheTopAndWhoSetIt() {
        // Other classes' tests in this run may have left notes.
        HomeTopReport.forgetForTests();
        try {
            GlassScrollHideTest.Probe activity = Robolectric.buildActivity(GlassScrollHideTest.Probe.class).setup().get();
            Context named = new Named(activity);
            FrameLayout root = new FrameLayout(activity);
            FrameLayout list = new FrameLayout(named);
            list.setId(HOME_LIST_ID);
            list.setPadding(0, 24, 0, 0);
            list.setClipToPadding(false);
            root.addView(list, full());
            FrameLayout header = new FrameLayout(named);
            header.setId(HEADER_ID);
            header.setPadding(0, 24, 0, 0);
            View button = new View(named);
            button.setId(BUTTON_ID);
            header.addView(button, new FrameLayout.LayoutParams(40, 40));
            root.addView(header, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 74));
            View lower = new View(named);
            lower.setId(LOWER_ID);
            FrameLayout.LayoutParams down = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 50);
            down.topMargin = 400;
            root.addView(lower, down);
            activity.setContentView(root);
            ShadowLooper.idleMainLooper();

            List<String> lines = HomeTopReport.describe(activity);
            String text = String.join("\n", lines);
            assertEquals(text, "views starting in the top fifth of the window, outermost first:", lines.get(0));
            assertTrue(text, only(lines, " id main_feed_action_bar ").endsWith(" padding top 24"));
            assertTrue(text, only(lines, " id home_list ").endsWith(" padding top 24 draws in its padding"));
            assertFalse("a narrow view gets no line:\n" + text, text.contains(" id action_button "));
            assertFalse("a view lower down gets no line:\n" + text, text.contains(" id lower_row "));

            assertEquals(Collections.singletonList("set by HushGram: nothing"), HomeTopReport.notes());
            HomeTopReport.note("See-through status bar", header, "lowered by 24");
            HomeTopReport.note("Full screen", null, "answered 0 of 24");
            HomeTopReport.note("See-through status bar", header, "gave back its room");
            List<String> notes = HomeTopReport.notes();
            assertEquals(String.join("\n", notes), 3, notes.size());
            assertEquals("set by HushGram, newest per part and view last:", notes.get(0));
            assertEquals("#2 Full screen: answered 0 of 24", notes.get(1));
            assertTrue(notes.get(2), notes.get(2).startsWith("#3 See-through status bar: FrameLayout id main_feed_action_bar "));
            assertTrue(notes.get(2), notes.get(2).endsWith(" gave back its room"));
            for (String line : lines) assertEquals(line, DiagnosticRedactor.redact(line));
            for (String line : notes) assertEquals(line, DiagnosticRedactor.redact(line));

            for (int i = 0; i < HomeTopReport.MAX_NOTES + 5; i++) HomeTopReport.note("part " + i, null, "set");
            notes = HomeTopReport.notes();
            assertEquals(HomeTopReport.MAX_NOTES + 1, notes.size());
            assertTrue("the oldest go first:\n" + String.join("\n", notes), notes.get(1).endsWith(" part 5: set"));
            assertEquals(Collections.singletonList("top of the window: no views"), HomeTopReport.describe(null));
        } finally {
            HomeTopReport.forgetForTests();
        }
    }

    @Test public void readsTheViewsOnTheMainThread() throws Exception {
        AtomicBoolean onMain = new AtomicBoolean();
        AtomicReference<List<String>> answer = new AtomicReference<>();
        Thread export = new Thread(() -> answer.set(ScreenReport.onMainThread(() -> {
            onMain.set(Looper.myLooper() == Looper.getMainLooper());
            return new ArrayList<>(Collections.singletonList("read"));
        })));
        export.start();
        long deadline = System.currentTimeMillis() + 5_000;
        while (export.isAlive() && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper();
            Thread.sleep(5);
        }
        export.join(1_000);

        assertTrue(onMain.get());
        assertEquals(Collections.singletonList("read"), answer.get());
    }

    private static FrameLayout.LayoutParams full() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private static String only(List<String> lines, String part) {
        String found = null;
        for (String line : lines) {
            if (!line.contains(part)) continue;
            assertEquals("more than one line holds" + part + ":\n" + String.join("\n", lines), null, found);
            found = line;
        }
        assertTrue("no line holds" + part + ":\n" + String.join("\n", lines), found != null);
        return found;
    }

    /** A context whose resources name the test's ids the way Instagram's name its own. */
    private static final class Named extends ContextWrapper {
        private static final Map<Integer, String> NAMES = new HashMap<>();

        static {
            NAMES.put(BAR_ID, "tab_bar");
            NAMES.put(HOME_TAB_ID, "feed_tab");
            NAMES.put(REELS_TAB_ID, "clips_tab");
            NAMES.put(HOME_PAGE_ID, "home_page");
            NAMES.put(HOME_LIST_ID, "home_list");
            NAMES.put(REELS_PAGE_ID, "reels_page");
            NAMES.put(HEADER_ID, "main_feed_action_bar");
            NAMES.put(BUTTON_ID, "action_button");
            NAMES.put(LOWER_ID, "lower_row");
        }

        private final Resources resources;

        @SuppressWarnings("deprecation")
        Named(Context base) {
            super(base);
            Resources real = base.getResources();
            resources = new Resources(real.getAssets(), real.getDisplayMetrics(), real.getConfiguration()) {
                @Override
                public String getResourceEntryName(int id) {
                    String name = NAMES.get(id);
                    return name != null ? name : super.getResourceEntryName(id);
                }
            };
        }

        @Override
        public Resources getResources() {
            return resources;
        }
    }
}
