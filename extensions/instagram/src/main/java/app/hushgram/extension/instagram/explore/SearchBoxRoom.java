/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Room above the search bar (#1218): the search box on the Search tab's top bar in the middle of the bar, not at its
 * top.
 *
 * <p>Instagram lays the box out at the top of its bar, right under the status bar, and leaves the rest of the bar empty
 * under it: on an S22 the bar runs 158 px and the box 100 px from its top, with 58 px under it. A tap opens the search
 * screen, whose bar is as tall and holds its box in the middle, so the box jumps down. With the switch on the box, the
 * Saved button beside it included, gets the top margin that puts it in the middle. A bottom margin it has shrinks by as
 * much, so a bar that wraps the box keeps its height.
 *
 * <p>{@link SearchMapButton#bind} hands the bar here after Instagram binds it, and settings closing does too. The box is
 * put in the middle again each time it or the bar lays out anew, from the bar's height as laid out. The margins
 * Instagram gave it are kept and put back with the switch off or HushGram paused. Only a box laid out from the top of
 * a frame is moved. Main thread. Nothing in here throws.
 */
public final class SearchBoxRoom {
    private SearchBoxRoom() { }

    static final String ROUTE = FamilyNames.SEARCH_MAP;
    static final String CENTERED = "Search box put in the middle of its bar";
    static final String GIVEN_BACK = "Search box put back at the top of its bar";
    /** The box on the bar: the search field and the buttons beside it. */
    static final String BOX = "explore_action_bar_container";

    /** A stand in for the box's id in tests, or 0 for the real one. */
    static volatile int boxForTests;

    /** The top and bottom margins Instagram gave each box moved here, held weakly. */
    private static final Map<View, int[]> GIVEN = new WeakHashMap<>();
    /** The bars and boxes watched for a new layout. */
    private static final Map<View, Boolean> WATCHED = new WeakHashMap<>();

    /** Whether Room above the search bar is on: off while HushGram is paused or its settings aren't read yet. */
    static boolean wanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.SEARCH_BOX_ROOM.get();
    }

    /**
     * The top margin that puts a box [boxHeight] tall in the middle of a bar with [barHeight] of room, when the box
     * sits [boxTop] from the top of that room with a top margin of [margin]. [margin] when the bar isn't laid out yet
     * or the box fills it.
     */
    static int middleMargin(int barHeight, int boxHeight, int boxTop, int margin) {
        if (barHeight <= 0 || boxHeight <= 0 || boxHeight >= barHeight) return margin;
        int middle = (barHeight - boxHeight) / 2;
        return Math.max(0, Math.min(barHeight - boxHeight, margin + middle - boxTop));
    }

    /** Puts the box on [bar] in the bar's middle, or back where Instagram put it, as the switch says. Never throws. */
    static void place(@Nullable View bar) {
        try {
            if (bar == null) return;
            View box = box(bar);
            if (box == null) return;
            watch(bar, box);
            if (wanted()) center(bar, box);
            else giveBack(box);
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "search box room", failure);
        }
    }

    @Nullable
    private static View box(View bar) {
        int id = boxForTests;
        if (id == 0) id = bar.getResources().getIdentifier(BOX, "id", Utils.resourcePackage(bar.getContext()));
        return id == 0 ? null : bar.findViewById(id);
    }

    /** Places the box again whenever it or [bar] moves or changes height. */
    private static void watch(View bar, View box) {
        View.OnLayoutChangeListener again = (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (top != oldTop || bottom - top != oldBottom - oldTop) bar.post(() -> place(bar));
        };
        for (View view : new View[] {bar, box}) {
            synchronized (WATCHED) {
                if (WATCHED.containsKey(view)) continue;
                WATCHED.put(view, Boolean.TRUE);
            }
            view.addOnLayoutChangeListener(again);
        }
    }

    private static void center(View bar, View box) {
        if (!(box.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) box.getLayoutParams();
        int gravity = params.gravity == FrameLayout.LayoutParams.UNSPECIFIED_GRAVITY ? Gravity.TOP : params.gravity;
        int vertical = gravity & Gravity.VERTICAL_GRAVITY_MASK;
        if (vertical != Gravity.TOP && vertical != 0) return;
        int room = bar.getHeight() - bar.getPaddingTop() - bar.getPaddingBottom();
        int top = box.getTop() - bar.getPaddingTop() + Math.round(box.getTranslationY());
        int wantedTop = middleMargin(room, box.getHeight(), top, params.topMargin);
        if (wantedTop == params.topMargin) return;
        int[] given;
        synchronized (GIVEN) {
            given = GIVEN.get(box);
            if (given == null) {
                given = new int[] {params.topMargin, params.bottomMargin};
                GIVEN.put(box, given);
            }
        }
        params.topMargin = wantedTop;
        params.bottomMargin = Math.max(0, given[1] - Math.max(0, wantedTop - given[0]));
        box.setLayoutParams(params);
        HookStatus.counted(ROUTE, CENTERED);
    }

    private static void giveBack(View box) {
        int[] given;
        synchronized (GIVEN) {
            given = GIVEN.remove(box);
        }
        if (given == null || !(box.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return;
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) box.getLayoutParams();
        params.topMargin = given[0];
        params.bottomMargin = given[1];
        box.setLayoutParams(params);
        HookStatus.counted(ROUTE, GIVEN_BACK);
    }
}
