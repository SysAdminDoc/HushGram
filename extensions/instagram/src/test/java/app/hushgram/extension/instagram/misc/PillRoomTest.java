/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * The room a floating pill keeps at a screen's foot (D#838, D#966, #1057), on both of Instagram's tab bars: the
 * older one, 48 dp, and the newer one, 64 dp, which pads itself for the navigation bar. Under a floating pill each
 * bar is as tall as its own part and the navigation bar's room, and runs to the window's foot. The numbers are a
 * 1080 px wide screen at 450 dpi over three-button navigation (135 px) and gestures (68 px).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "en-rUS-w384dp-h832dp-450dpi")
public class PillRoomTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final int WIDTH = 1080;
    private static final int HEIGHT = 2000;
    /** Instagram's older bar and its newer one at 450 dpi, without the navigation bar's room. */
    private static final int OLD_BAR = 135;
    private static final int NEW_BAR = 181;
    private static final int[] NAVS = {135, 68};
    private static final int FOOTER_ID = 0x7f0b0131;
    private static final int STACK_ID = 0x7f0b0135;
    /** The gap Instagram keeps between the stack of Instants and its own bar. */
    private static final int STACK_GAP = 36;

    private ActivityController<Activity> controller;
    private Activity activity;
    private FrameLayout holder;
    private View bar;
    /** How far down the bar the pill is drawn from its top: at its top, unless a test says otherwise. */
    private int pillAt;
    private long now;

    @Before
    public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        GlassTabBar.idForTests(PillRoom.FOOTERS[0], FOOTER_ID);
        GlassTabBar.idForTests(PillRoom.FOOTERS[1], 0);
        GlassTabBar.idForTests(PillRoom.INSTANTS_STACK, STACK_ID);
        GlassTabBar.idForTests(PillRoom.MESSAGES_BUTTON, 0);
        GlassTabBar.idForTests(GlassTabBar.REELS_ROOT, 0x7f0b0132);
        GlassTabBar.idForTests(GlassTabBar.STORY_ROOT, 0x7f0b0133);
        GlassTabBar.idForTests(GlassTabBar.CHAT_ROOT, 0x7f0b0134);
        now = 10_000L;
    }

    @After
    public void restore() {
        for (String name : PillRoom.FOOTERS) GlassTabBar.idForTests(name, null);
        for (String name : PillRoom.FLOATERS) GlassTabBar.idForTests(name, null);
        GlassTabBar.idForTests(GlassTabBar.REELS_ROOT, null);
        GlassTabBar.idForTests(GlassTabBar.STORY_ROOT, null);
        GlassTabBar.idForTests(GlassTabBar.CHAT_ROOT, null);
        controller.pause().stop().destroy();
    }

    /** The holder of [screens], then a bar of [barPx] at its foot, as Instagram's main screen holds them. */
    private void screen(int barPx, boolean padded, View... screens) {
        holder = new FrameLayout(activity);
        int full = ViewGroup.LayoutParams.MATCH_PARENT;
        for (View each : screens) holder.addView(each, new FrameLayout.LayoutParams(full, full));
        LinearLayout row = new LinearLayout(activity);
        // The newer bar keeps room above its tabs and sets them at its foot, the older one centers them.
        row.setGravity(padded ? Gravity.BOTTOM : Gravity.CENTER_VERTICAL);
        if (padded) row.setPadding(0, NEW_BAR - OLD_BAR, 0, 0);
        bar = row;
        holder.addView(bar, new FrameLayout.LayoutParams(full, barPx, Gravity.BOTTOM));
        activity.setContentView(holder);
        layout();
    }

    private void layout() {
        ShadowLooper.idleMainLooper();
        holder.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        holder.layout(0, 0, WIDTH, HEIGHT);
    }

    /** One look a second later, so the lists and footers are looked for again, and the layout it asks for. */
    private boolean frame(PillRoom room, boolean floating) {
        now += 1000L;
        boolean moved = room.keep(bar, floating, pillAt, now);
        layout();
        return moved;
    }

    private static int[] bars(int nav) {
        return new int[] {OLD_BAR + nav, NEW_BAR + nav};
    }

    /**
     * A list running to the window's foot behind the pill gets the whole bar as room under its own padding, the
     * navigation bar's room in it, on either bar and either navigation, and draws into it. A docked bar's list, and
     * one whose pill went, has its own padding and clipping back.
     */
    @Test
    public void aListBehindThePillGetsTheBarsHeightOnBothBars() {
        for (int nav : NAVS) {
            for (int barPx : bars(nav)) {
                String where = "bar " + barPx + " px, navigation bar " + nav;
                RecyclerView list = new RecyclerView(activity);
                list.setPadding(0, 0, 0, 24);
                screen(barPx, barPx > OLD_BAR + nav, list);
                PillRoom room = new PillRoom();
                assertTrue(where + ": the padding changed", frame(room, true));
                assertEquals(where + ": its own padding and the bar's height", 24 + barPx, list.getPaddingBottom());
                assertFalse(where + ": the rows pass behind the glass", list.getClipToPadding());
                assertFalse(where + ": nothing more the next frame", frame(room, true));

                assertTrue(where + ": the pill went", frame(room, false));
                assertEquals(where + ": Instagram's padding back", 24, list.getPaddingBottom());
                assertTrue(where + ": and its clipping", list.getClipToPadding());
            }
        }
    }

    /** A list that stops partway into the bar gets only the part of it that's behind the pill. */
    @Test
    public void aListThatStopsInsideTheBarGetsOnlyWhatIsBehindIt() {
        for (int nav : NAVS) {
            for (int barPx : bars(nav)) {
                RecyclerView list = new RecyclerView(activity);
                screen(barPx, barPx > OLD_BAR + nav, list);
                FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) list.getLayoutParams();
                params.bottomMargin = nav;
                list.setLayoutParams(params);
                layout();
                PillRoom room = new PillRoom();
                frame(room, true);
                assertEquals("bar " + barPx + " px over a " + nav + " px navigation bar", barPx - nav,
                        list.getPaddingBottom());
            }
        }
    }

    /**
     * Messages' selection bar, at its screen's foot, stops at the bar's top on either bar, over Instagram's own margin,
     * and goes back down once the pill doesn't show.
     */
    @Test
    public void theSelectionBarStopsAtTheBarsTopOnBothBars() {
        for (int nav : NAVS) {
            for (int barPx : bars(nav)) {
                String where = "bar " + barPx + " px, navigation bar " + nav;
                LinearLayout inbox = new LinearLayout(activity);
                inbox.setOrientation(LinearLayout.VERTICAL);
                inbox.addView(new View(activity), new LinearLayout.LayoutParams(WIDTH, 0, 1f));
                View footer = new View(activity);
                footer.setId(FOOTER_ID);
                LinearLayout.LayoutParams own = new LinearLayout.LayoutParams(WIDTH, 60);
                own.bottomMargin = 6;
                inbox.addView(footer, own);
                screen(barPx, barPx > OLD_BAR + nav, inbox);
                PillRoom room = new PillRoom();
                assertTrue(where + ": lifted", frame(room, true));
                assertEquals(where + ": its own margin under the bar's room", barPx, margin(footer));
                assertEquals(where + ": its foot at the bar's top", bar.getTop(), footer.getBottom());
                frame(room, true);
                assertEquals(where + ": kept", barPx, margin(footer));
                assertTrue(where + ": the pill went", frame(room, false));
                assertEquals(where + ": Instagram's margin back", 6, margin(footer));
            }
        }
    }

    /**
     * The stack of Instants in the corner of Messages sat behind the pill, where Instagram keeps it above its own bar
     * (#1274). Instagram inflates it into a box at the inbox's foot, or into a box that fills the inbox with the stack
     * at its foot. Either way the stack now stops its own gap above the pill, on either bar and either navigation,
     * beside the thread list and the selection bar. While Instagram hides it, as Hide Instants when there are none
     * (#1269) has it do, it stays hidden, and once the pill goes it has Instagram's own margin back.
     */
    @Test
    public void theInstantsStackStopsItsOwnGapAboveThePillOnBothBars() {
        for (boolean fills : new boolean[] {false, true}) {
            for (int nav : NAVS) {
                for (int barPx : bars(nav)) {
                    String where = (fills ? "a box filling the inbox" : "a box at the inbox's foot") + ", bar " + barPx
                            + " px, navigation bar " + nav;
                    FrameLayout inbox = new FrameLayout(activity);
                    int full = ViewGroup.LayoutParams.MATCH_PARENT;
                    RecyclerView threads = new RecyclerView(activity);
                    inbox.addView(threads, new FrameLayout.LayoutParams(full, full));
                    View footer = new View(activity);
                    footer.setId(FOOTER_ID);
                    inbox.addView(footer, new FrameLayout.LayoutParams(full, 60, Gravity.BOTTOM));
                    FrameLayout box = new FrameLayout(activity);
                    FrameLayout stack = new FrameLayout(activity);
                    stack.setId(STACK_ID);
                    FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(300, 400, Gravity.BOTTOM | Gravity.END);
                    if (fills) {
                        corner.bottomMargin = STACK_GAP;
                        box.addView(stack, corner);
                        inbox.addView(box, new FrameLayout.LayoutParams(full, full));
                    } else {
                        box.addView(stack, new FrameLayout.LayoutParams(300, 400));
                        FrameLayout.LayoutParams boxAt = new FrameLayout.LayoutParams(300, 400, Gravity.BOTTOM | Gravity.END);
                        boxAt.bottomMargin = STACK_GAP;
                        inbox.addView(box, boxAt);
                    }
                    View raised = fills ? stack : box;
                    screen(barPx, barPx > OLD_BAR + nav, inbox);
                    assertEquals(where + ": the stack starts under the bar", topOf(bar) + barPx - STACK_GAP, bottomOf(stack));
                    PillRoom room = new PillRoom();
                    assertTrue(where + ": moved", frame(room, true));
                    // A box beside the footer waits for the layout the footer's new margin asked for.
                    frame(room, true);
                    assertEquals(where + ": its own gap over the bar's room", STACK_GAP + barPx, margin(raised));
                    assertEquals(where + ": its own gap above the pill", topOf(bar) - STACK_GAP, bottomOf(stack));
                    assertEquals(where + ": the selection bar at the bar's top", barPx, margin(footer));
                    assertEquals(where + ": the thread list given room", barPx, threads.getPaddingBottom());
                    assertFalse(where + ": nothing more the next frame", frame(room, true));
                    List<String> lines = new ArrayList<>();
                    room.report(lines);
                    assertTrue(where + ": " + lines, lines.contains("Instants stack: FrameLayout raised " + barPx
                            + " px over its own " + STACK_GAP + " px margin"));

                    box.setVisibility(View.GONE);
                    assertFalse(where + ": nothing moves while Instagram hides it", frame(room, true));
                    assertEquals(where + ": still hidden", View.GONE, box.getVisibility());
                    box.setVisibility(View.VISIBLE);
                    assertFalse(where + ": shown again where it was", frame(room, true));
                    assertEquals(where, topOf(bar) - STACK_GAP, bottomOf(stack));

                    assertTrue(where + ": the pill went", frame(room, false));
                    assertEquals(where + ": Instagram's margin back", STACK_GAP, margin(raised));
                    assertEquals(where + ": and its place", topOf(bar) + barPx - STACK_GAP, bottomOf(stack));
                }
            }
        }
    }

    /**
     * Where Instagram's own tab bar floats, as some accounts have it, the stack's own margin already keeps it over that
     * bar and over the pill as drawn, below the room the newer bar keeps above its tabs. The room on top stood it about
     * 300 px over the pill (#1274). It's left where Instagram put it now, its margin and place as they were.
     */
    @Test
    public void aStackWhoseOwnMarginClearsThePillStaysWhereItIs() {
        int barPx = NEW_BAR + NAVS[1];
        pillAt = NEW_BAR - OLD_BAR;
        // Instagram's floating bar has the stack's foot 8 px over the pill, as it stood on the screen it was seen on.
        int own = barPx - pillAt + 8;
        FrameLayout inbox = new FrameLayout(activity);
        FrameLayout stack = new FrameLayout(activity);
        stack.setId(STACK_ID);
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(300, 400, Gravity.BOTTOM | Gravity.END);
        corner.bottomMargin = own;
        inbox.addView(stack, corner);
        screen(barPx, true, inbox);
        int foot = bottomOf(stack);
        assertEquals("the stack starts over the pill", topOf(bar) + pillAt - 8, foot);
        PillRoom room = new PillRoom();
        assertFalse("nothing moves", frame(room, true));
        assertFalse("nor the next frame", frame(room, true));
        assertEquals("its own margin", own, margin(stack));
        assertEquals("its place", foot, bottomOf(stack));
        List<String> lines = new ArrayList<>();
        room.report(lines);
        assertTrue(lines.toString(), lines.contains("Instants stack: FrameLayout left where it is, its own " + own
                + " px margin keeps it over the pill"));
    }

    /** A stack Instagram put anywhere but its screen's foot, and one with no screen around it, stay where they are. */
    @Test
    public void aStackAwayFromItsScreensFootStaysWhereItIs() {
        int barPx = NEW_BAR + NAVS[1];
        FrameLayout inbox = new FrameLayout(activity);
        FrameLayout stack = new FrameLayout(activity);
        stack.setId(STACK_ID);
        FrameLayout.LayoutParams top = new FrameLayout.LayoutParams(300, 400, Gravity.TOP | Gravity.END);
        top.bottomMargin = STACK_GAP;
        inbox.addView(stack, top);
        screen(barPx, true, inbox);
        PillRoom room = new PillRoom();
        frame(room, true);
        assertEquals("a stack at the top", STACK_GAP, margin(stack));
        List<String> lines = new ArrayList<>();
        room.report(lines);
        assertTrue(lines.toString(), lines.contains("Instants stack: FrameLayout left where it is"));

        FrameLayout page = new FrameLayout(activity);
        View tall = new View(activity);
        page.addView(tall, new FrameLayout.LayoutParams(WIDTH, HEIGHT - 100, Gravity.BOTTOM));
        screen(barPx, true, page);
        assertNull("a stack as tall as a screen", PillRoom.standing(tall, holder));
        assertNull("a view right in the holder is a screen", PillRoom.standing(page, holder));
    }

    /**
     * What gets no room: Home's feed (#1057), a pager whose page fills it (its page's own list is looked into
     * instead), a short sideways row, the Reels viewer, and anything while the bar is hidden or paused.
     */
    @Test
    public void homesFeedPagersShortRowsAndReelsGetNoRoom() {
        int barPx = NEW_BAR + NAVS[1];
        MainFeedRecyclerView feed = new MainFeedRecyclerView(activity);
        RecyclerView pager = new RecyclerView(activity);
        RecyclerView inPage = new RecyclerView(activity);
        FrameLayout page = new FrameLayout(activity);
        page.addView(inPage, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        pager.addView(page, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        FrameLayout reels = new FrameLayout(activity);
        reels.setId(0x7f0b0132);
        RecyclerView reelList = new RecyclerView(activity);
        reels.addView(reelList, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        screen(barPx, true, feed, pager, reels);
        RecyclerView tray = new RecyclerView(activity);
        holder.addView(tray, 0, new FrameLayout.LayoutParams(WIDTH, 90, Gravity.BOTTOM));
        layout();
        PillRoom room = new PillRoom();
        frame(room, true);
        assertEquals("Home's feed", 0, feed.getPaddingBottom());
        assertEquals("the pager", 0, pager.getPaddingBottom());
        assertEquals("the list in its page", barPx, inPage.getPaddingBottom());
        assertEquals("a short row", 0, tray.getPaddingBottom());
        assertEquals("a list in the Reels viewer", 0, reelList.getPaddingBottom());
        List<String> lines = new ArrayList<>();
        room.report(lines);
        assertTrue(lines.toString(), lines.contains("Home's feed behind the pill: left as it is"));

        bar.setVisibility(View.INVISIBLE);
        frame(room, true);
        assertEquals("a hidden bar keeps no room", 0, inPage.getPaddingBottom());
        bar.setVisibility(View.VISIBLE);
        frame(room, true);
        assertEquals(barPx, inPage.getPaddingBottom());
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        try {
            frame(room, true);
            assertEquals("paused, nothing kept", 0, inPage.getPaddingBottom());
        } finally {
            PauseForTests.resume();
        }
    }

    /**
     * A list with one row taller than what the room leaves of it is still a list, judged on its own padding, and a
     * row that fills it all makes it a pager (#1057).
     */
    @Test
    public void aPagerIsToldByARowThatFillsItWithoutTheRoom() {
        RecyclerView list = new RecyclerView(activity);
        View row = new View(activity);
        list.addView(row, new FrameLayout.LayoutParams(WIDTH, HEIGHT - 100));
        screen(OLD_BAR + NAVS[0], false, list);
        assertFalse("a tall row", PillRoom.pages(list, 0));
        assertTrue("a tall row over the room given, read as the list's own", PillRoom.pages(list, 200));
        row.setLayoutParams(new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layout();
        assertTrue("a row that fills it", PillRoom.pages(list, 0));
        assertTrue(PillRoom.isList(list));
        assertTrue(PillRoom.isList(new MainFeedRecyclerView(activity)));
        assertFalse(PillRoom.isList(new FrameLayout(activity)));
        assertTrue(PillRoom.named(new MainFeedRecyclerView(activity), PillRoom.HOME_FEED));
    }

    /**
     * An empty own profile's grid holds one row that fills it, its Create your first post, and no list of its own.
     * It read as a pager and got no room, so the button sat under the pill. It gets the room now, on either bar and
     * either navigation, and the button sits clear of the bar. A list showing one tall row that still scrolls on, as
     * a feed with one tall reel, and a pager that scrolls across its pages, still get none.
     */
    @Test
    public void anEmptyProfilesGridGetsTheRoomAndItsButtonSitsClear() {
        for (int nav : NAVS) {
            for (int barPx : bars(nav)) {
                String where = "bar " + barPx + " px, navigation bar " + nav;
                RecyclerView grid = new RecyclerView(activity);
                FrameLayout empty = new FrameLayout(activity);
                View button = new View(activity);
                FrameLayout.LayoutParams under = new FrameLayout.LayoutParams(600, 120, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                under.bottomMargin = 48;
                empty.addView(button, under);
                int full = ViewGroup.LayoutParams.MATCH_PARENT;
                grid.addView(empty, new FrameLayout.LayoutParams(full, full));
                screen(barPx, barPx > OLD_BAR + nav, grid);
                assertTrue(where + ": the button starts under the bar", bottomOf(button) > topOf(bar));
                PillRoom room = new PillRoom();
                assertTrue(where + ": the padding changed", frame(room, true));
                assertEquals(where + ": the bar's height", barPx, grid.getPaddingBottom());
                assertTrue(where + ": the button sits clear of the bar", bottomOf(button) <= topOf(bar));
                assertFalse(where + ": nothing more the next frame", frame(room, true));
                assertTrue(where + ": the pill went", frame(room, false));
                assertEquals(where + ": its own padding back", 0, grid.getPaddingBottom());
            }
        }
        int barPx = NEW_BAR + NAVS[1];
        Scrolling feed = new Scrolling(activity, true);
        feed.addView(new FrameLayout(activity), new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        Scrolling pager = new Scrolling(activity, false);
        pager.addView(new FrameLayout(activity), new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        screen(barPx, true, feed, pager);
        PillRoom room = new PillRoom();
        frame(room, true);
        assertEquals("a feed showing one tall row", 0, feed.getPaddingBottom());
        assertEquals("a pager with more pages", 0, pager.getPaddingBottom());
    }

    /** Where [view]'s foot is in its window. */
    private static int bottomOf(View view) {
        return topOf(view) + view.getHeight();
    }

    /** Where [view]'s top is in its window. */
    private static int topOf(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return at[1];
    }

    /** A list that scrolls on down, or across to more pages. */
    private static final class Scrolling extends RecyclerView {
        private final boolean down;

        Scrolling(Context context, boolean down) {
            super(context);
            this.down = down;
        }

        @Override public boolean canScrollVertically(int direction) {
            return down && direction > 0;
        }

        @Override public boolean canScrollHorizontally(int direction) {
            return !down && direction > 0;
        }
    }

    private static int margin(View view) {
        return ((ViewGroup.MarginLayoutParams) view.getLayoutParams()).bottomMargin;
    }

    /** A list as the pill's room knows one: by a class named RecyclerView, whatever Instagram calls its own. */
    private static class RecyclerView extends FrameLayout {
        RecyclerView(Context context) {
            super(context);
        }
    }

    /** Home's feed, by the name Instagram gives it. */
    private static final class MainFeedRecyclerView extends RecyclerView {
        MainFeedRecyclerView(Context context) {
            super(context);
        }
    }
}
