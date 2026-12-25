/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.RectF;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.instagram.reels.ReelFill;
import app.hushgram.extension.instagram.reels.StoryWhole;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * The story layout switches on short screens and with three-button navigation (#1076): Show the whole
 * story, Keep story buttons below the story, Where story buttons sit, Move story controls off the story
 * and Story controls spacing, each alone and all five together, on a 720x1640 and a 720x1600 screen at
 * the Galaxy S22's density (420 dpi, as under `wm size 720x1640`) and at the Infinix Hot 10 Play's
 * (xhdpi), with gesture navigation (16 dp) and three-button navigation (48 dp) under a 24 dp status bar.
 *
 * <p>The story page is laid out the way Instagram lays it out: a 9:16 card as wide as the screen with
 * the header at its top (an empty 8 dp strip, a 2 dp progress bar, then a 48 dp name row 6 dp under
 * it) and a 64 dp reply row under the card, the black left over split above the card and under the
 * row, or with Stories fill the screen on the story over the whole page with the header padded for the
 * status bar. The page either ends at the navigation bar, or runs behind it with the reply row padded
 * by its height. In every case the progress bar, the name row, the reply box and the story buttons
 * must show whole between the status bar and the navigation bar, none over another, and none over the
 * story where a switch on says they leave it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37)
public class StoryScreensTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** The five switches. */
    enum Switch {
        WHOLE,
        BELOW,
        PLACE,
        OFF,
        SPACING
    }

    private static final int WIDE = 720;
    private static final int[] TALL = {1640, 1600};
    private static final int STATUS_DP = 24;
    private static final int GESTURES_DP = 16;
    private static final int BUTTONS_DP = 48;

    private ActivityController<Activity> controller;
    private FrameLayout content;
    private final int[] ids = new int[8];

    // The case being laid out.
    private float density;
    private FrameLayout screen;
    private FrameLayout viewerView;
    private FrameLayout media;
    private View frame;
    private View progress;
    private View row;
    private View box;
    private final List<View> buttons = new ArrayList<>();
    private Object viewer;

    @Before
    public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        controller = Robolectric.buildActivity(Activity.class);
        controller.get().setTheme(android.R.style.Theme_Material_NoActionBar);
        controller.setup().visible();
        content = new FrameLayout(controller.get());
        controller.get().setContentView(content, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        for (int i = 0; i < ids.length; i++) ids[i] = View.generateViewId();
        density = controller.get().getResources().getDisplayMetrics().density;
    }

    @After
    public void restore() {
        StoryButtonsRoom.resetForTests();
        resetSwitches();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    private static void resetSwitches() {
        Settings.FILL_STORY_SCREEN.resetToDefault();
        Settings.WHOLE_STORY_IN_STORY_MENU.resetToDefault();
        Settings.KEEP_STORY_BUTTONS_BELOW.resetToDefault();
        Settings.STORY_BUTTONS_PLACE.resetToDefault();
        Settings.STORY_CONTROLS_OFF_STORY.resetToDefault();
        Settings.STORY_CONTROLS_SPACING.resetToDefault();
        Settings.STORY_PROGRESS_ABOVE_NAME.resetToDefault();
        Settings.HIDE_STORY_REPLY_BOX.resetToDefault();
        Settings.STORY_SEEK_BAR.resetToDefault();
    }

    /** The Galaxy S22's 420 dpi, as on its own screen shrunk with `wm size`. */
    @Test
    @Config(qualifiers = "w300dp-h700dp-420dpi")
    public void atTheGalaxyS22sDensity() {
        everyCase("S22 420dpi");
    }

    /** The Infinix Hot 10 Play's xhdpi (#1076). */
    @Test
    @Config(qualifiers = "w400dp-h900dp-xhdpi")
    public void atTheInfinixsDensity() {
        everyCase("Infinix xhdpi");
    }

    /** Each switch alone and all five together, on both screens, both kinds of navigation and both page ends. */
    private void everyCase(String phone) {
        List<Set<Switch>> sets = new ArrayList<>();
        for (Switch each : Switch.values()) sets.add(EnumSet.of(each));
        sets.add(EnumSet.allOf(Switch.class));
        List<String> failures = new ArrayList<>();
        int cases = 0;
        for (int tall : TALL) {
            for (int navDp : new int[] {GESTURES_DP, BUTTONS_DP}) {
                for (boolean behind : new boolean[] {false, true}) {
                    for (Set<Switch> on : sets) {
                        cases++;
                        String name = phone + " " + WIDE + "x" + tall + (navDp == BUTTONS_DP ? " buttons" : " gestures")
                                + (behind ? " page behind the bar" : " page above the bar") + " " + on;
                        lay(name, tall, dp(navDp), behind, on, failures);
                    }
                }
            }
        }
        assertTrue(cases + " cases, " + failures.size() + " failed:\n" + String.join("\n", failures), failures.isEmpty());
    }

    private int dp(int value) {
        return Math.round(value * density);
    }

    private void switches(Set<Switch> on) {
        resetSwitches();
        boolean whole = on.contains(Switch.WHOLE);
        Settings.FILL_STORY_SCREEN.save(whole);
        Settings.WHOLE_STORY_IN_STORY_MENU.save(whole);
        Settings.KEEP_STORY_BUTTONS_BELOW.save(on.contains(Switch.BELOW));
        Settings.STORY_BUTTONS_PLACE.save(on.contains(Switch.PLACE) ? StoryButtonsPlace.THUMB : StoryButtonsPlace.HEADER);
        Settings.STORY_CONTROLS_OFF_STORY.save(on.contains(Switch.OFF));
        Settings.STORY_CONTROLS_SPACING.save(on.contains(Switch.SPACING) ? StoryControlsSpacing.GAP_8
                : StoryControlsSpacing.INSTAGRAM);
    }

    /** Lays one case out, plays its first frames and checks where everything ended up. */
    private void lay(String name, int tall, int nav, boolean behind, Set<Switch> on, List<String> failures) {
        Activity activity = controller.get();
        switches(on);
        StoryButtonsRoom.resetForTests();
        String[] names = {StoryButtonsRoom.PAGE, StoryButtonsRoom.MEDIA, StoryButtonsRoom.TOOLBAR, StoryButtonsRoom.FOOTER,
                StoryButtonsRoom.HEADER, StoryButtonsRoom.PROGRESS, StoryButtonsRoom.HEADER_ROW};
        for (int i = 0; i < names.length; i++) StoryButtonsRoom.putIdForTests(activity, names[i], ids[i]);
        boolean fill = on.contains(Switch.WHOLE);
        boolean thumb = on.contains(Switch.PLACE);
        build(tall, nav, behind, fill, thumb);
        idle();
        int[] at = new int[2];
        screen.getLocationInWindow(at);
        int window = screen.getRootView().getHeight();
        int status = dp(STATUS_DP);
        StoryButtonsRoom.barsForTests(at[1] + status, window - (at[1] + tall - nav));
        if (fill) {
            Object holder = new Object();
            ReelFill.storyBound(holder, 0);
            frame.setLayoutParams(new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            ReelFill.storyFrame(holder, frame);
            idle();
            StoryWhole.Offer offer = StoryWhole.toggle(activity);
            if (offer != StoryWhole.Offer.WHOLE) failures.add(name + ": Show the whole story answered " + offer);
        }
        viewer = new Object();
        StoryButtonsRoom.readerForTests(of -> of == viewer ? viewerView : null);
        StoryButtonsRoom.resumed(viewer);
        for (int i = 0; i < 4; i++) {
            idle();
            frame();
        }
        check(name, tall, status, nav, on, failures);
    }

    /** The story page of the case, on a screen [tall] pixels high at the window's top left. */
    private void build(int tall, int nav, boolean behind, boolean fill, boolean thumb) {
        Activity activity = controller.get();
        content.removeAllViews();
        buttons.clear();
        screen = new FrameLayout(activity);
        content.addView(screen, new FrameLayout.LayoutParams(WIDE, tall, Gravity.TOP | Gravity.LEFT));
        viewerView = new FrameLayout(activity);
        screen.addView(viewerView, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        int status = dp(STATUS_DP);
        int card = Math.round(WIDE * 16f / 9f);
        int footerHeight = dp(64);
        int pageTop;
        int pageHeight;
        int toolbarHeight;
        if (fill) {
            pageTop = 0;
            pageHeight = behind ? tall : tall - nav;
            toolbarHeight = MATCH_PARENT;
        } else {
            int room = tall - status - nav;
            int spare = room - card - footerHeight;
            int black = Math.max(0, spare / 2);
            pageTop = status + black;
            pageHeight = (behind ? tall : tall - nav) - pageTop;
            toolbarHeight = spare >= 0 ? card + footerHeight + (behind ? nav : 0) : pageHeight;
        }
        FrameLayout page = new FrameLayout(activity);
        page.setId(ids[0]);
        FrameLayout.LayoutParams placed = new FrameLayout.LayoutParams(WIDE, pageHeight, Gravity.TOP);
        placed.topMargin = pageTop;
        viewerView.addView(page, placed);

        media = new FrameLayout(activity);
        media.setId(ids[1]);
        page.addView(media, new FrameLayout.LayoutParams(WIDE, fill ? MATCH_PARENT : card, Gravity.TOP));
        if (fill) {
            FrameLayout room = new FrameLayout(activity);
            frame = new FrameLayout(activity);
            room.addView(frame, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            media.addView(room, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        } else {
            frame = media;
        }
        LinearLayout header = new LinearLayout(activity);
        header.setId(ids[4]);
        header.setOrientation(LinearLayout.VERTICAL);
        if (fill) header.setPadding(0, status, 0, 0);
        progress = new View(activity);
        progress.setId(ids[5]);
        progress.setBackgroundColor(Color.WHITE);
        LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(MATCH_PARENT, dp(2));
        bar.topMargin = dp(8);
        header.addView(progress, bar);
        FrameLayout name = new FrameLayout(activity);
        name.setId(ids[6]);
        name.setBackgroundColor(Color.DKGRAY);
        row = name;
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(MATCH_PARENT, dp(48));
        line.topMargin = dp(6);
        header.addView(name, line);
        if (!thumb) addButtons(name, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0);
        media.addView(header, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP));

        FrameLayout toolbar = new FrameLayout(activity);
        toolbar.setId(ids[2]);
        FrameLayout footer = new FrameLayout(activity);
        footer.setId(ids[3]);
        footer.setPadding(0, dp(8), 0, dp(8) + (behind ? nav : 0));
        box = new View(activity);
        box.setBackgroundColor(Color.GRAY);
        int boxWide = WIDE - dp(32) - (thumb ? dp(96) : 0);
        FrameLayout.LayoutParams boxAt = new FrameLayout.LayoutParams(boxWide, dp(48), Gravity.BOTTOM | Gravity.LEFT);
        boxAt.leftMargin = dp(16);
        footer.addView(box, boxAt);
        if (thumb) addButtons(footer, Gravity.RIGHT | Gravity.BOTTOM, dp(4));
        toolbar.addView(footer, new FrameLayout.LayoutParams(MATCH_PARENT, footerHeight + (behind ? nav : 0), Gravity.BOTTOM));
        page.addView(toolbar, new FrameLayout.LayoutParams(MATCH_PARENT, toolbarHeight, Gravity.TOP));
    }

    /** Mark as seen and Download, two 40 dp buttons at [gravity] in [group]. */
    private void addButtons(FrameLayout group, int gravity, int bottom) {
        for (int i = 0; i < 2; i++) {
            View button = new View(group.getContext());
            button.setBackgroundColor(Color.WHITE);
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(40), dp(40), gravity);
            params.rightMargin = dp(8) + i * dp(44);
            params.bottomMargin = bottom;
            group.addView(button, params);
            buttons.add(button);
        }
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    /** One frame: the layout pass's listeners, then the pre-draw's. */
    private void frame() {
        ViewTreeObserver tree = viewerView.getViewTreeObserver();
        tree.dispatchOnGlobalLayout();
        tree.dispatchOnPreDraw();
    }

    /** Checks the case's parts: whole on screen, none over another, none over the story the switches take them off. */
    private void check(String name, int tall, int status, int nav, Set<Switch> on, List<String> failures) {
        RectF story = drawn(frame);
        RectF bar = drawn(progress);
        RectF line = drawn(row);
        RectF reply = drawn(box);
        List<RectF> pressed = new ArrayList<>();
        for (View button : buttons) pressed.add(drawn(button));
        boolean thumb = on.contains(Switch.PLACE);
        String where = name + " [story " + story + ", bar " + bar + ", name " + line + ", reply " + reply + "]";
        float top = status;
        float bottom = tall - nav;
        List<RectF> parts = new ArrayList<>(Arrays.asList(bar, line, reply));
        parts.addAll(pressed);
        String[] labels = {"progress bar", "name row", "reply box", "a story button", "a story button"};
        for (int i = 0; i < parts.size(); i++) {
            RectF part = parts.get(i);
            if (part.top < top - 0.5f || part.bottom > bottom + 0.5f) {
                failures.add(where + ": the " + labels[i] + " " + part + " is not between " + top + " and " + bottom);
            }
        }
        overlap(failures, where, "the progress bar and the name row", bar, line);
        overlap(failures, where, "the progress bar and the reply box", bar, reply);
        overlap(failures, where, "the name row and the reply box", line, reply);
        if (thumb) {
            for (RectF button : pressed) overlap(failures, where, "a story button and the reply box", button, reply);
        }
        boolean headerOff = on.contains(Switch.OFF) || on.contains(Switch.WHOLE);
        boolean rowOff = headerOff || on.contains(Switch.BELOW);
        if (headerOff) {
            overlap(failures, where, "the progress bar and the story", bar, story);
            overlap(failures, where, "the name row and the story", line, story);
        }
        if (rowOff) {
            overlap(failures, where, "the reply box and the story", reply, story);
            if (thumb) {
                for (RectF button : pressed) overlap(failures, where, "a story button and the story", button, story);
            }
        }
    }

    private static void overlap(List<String> failures, String where, String what, RectF one, RectF two) {
        float tolerance = 0.5f;
        if (one.left < two.right - tolerance && two.left < one.right - tolerance
                && one.top < two.bottom - tolerance && two.top < one.bottom - tolerance) {
            failures.add(where + ": " + what + " overlap by " + (Math.min(one.bottom, two.bottom) - Math.max(one.top, two.top))
                    + " px");
        }
    }

    /** Where [view] draws on the screen: its box, with every move and scale between it and the screen. */
    private RectF drawn(View view) {
        float left = 0;
        float top = 0;
        float right = view.getWidth();
        float bottom = view.getHeight();
        for (View at = view; at != screen; at = (View) at.getParent()) {
            float pivotX = at.getPivotX();
            float pivotY = at.getPivotY();
            float x = at.getLeft() + at.getTranslationX();
            float y = at.getTop() + at.getTranslationY();
            left = x + pivotX + (left - pivotX) * at.getScaleX();
            right = x + pivotX + (right - pivotX) * at.getScaleX();
            top = y + pivotY + (top - pivotY) * at.getScaleY();
            bottom = y + pivotY + (bottom - pivotY) * at.getScaleY();
            ViewGroup parent = (ViewGroup) at.getParent();
            left -= parent.getScrollX();
            right -= parent.getScrollX();
            top -= parent.getScrollY();
            bottom -= parent.getScrollY();
        }
        return new RectF(left, top, right, bottom);
    }
}
