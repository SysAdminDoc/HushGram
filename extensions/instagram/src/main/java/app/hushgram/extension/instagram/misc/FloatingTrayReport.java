/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.stories.StoryRingSize;
import app.hushgram.extension.shared.Utils;

/**
 * The [HOME TOP] report's look at the Stories tray Instagram floats over Home (#1163). One phone showed the
 * floating tray as a "Your story" label over a reel, with no rings or pictures and the reel running up
 * behind the header, and the switches alone can't tell why: a look that moved Home's top bar or feed and
 * not the tray, or a tray whose stories never loaded.
 *
 * <p>So each time the tray is let float the report says which of HushGram's looks at the top of Home were on
 * ({@link #looks}), and a moment later, once the tray has had time to load its pictures, {@link #soon} looks
 * at it once: where it sits against the foot of Home's top bar, how many stories its list holds and lays
 * out, and how many of its pictures have one to show. Counts only: no text, no images and nothing about an
 * account is read.
 */
public final class FloatingTrayReport {
    /** Who the [HOME TOP] report says looked at the floating tray. */
    static final String WHO = "Stories tray, floating";
    /** How long after the tray is let float it's looked at, so its pictures have had time to load. */
    static final long DELAY_MS = 2000;
    /** The view Instagram floats the tray in, and Home's top bar, by the names Instagram gives them. */
    static final String OVERLAY = "overlay_stories_tray_container";
    static final String BAR = "main_feed_action_bar";
    /** The most views looked at in the tray, so a strange tree can't make a long walk. */
    static final int MAX_VIEWS = 600;

    private static final AtomicBoolean PENDING = new AtomicBoolean();

    private FloatingTrayReport() {
    }

    /** The looks at the top of Home that are on now, by their titles, for the report. Never throws. */
    public static String looks() {
        try {
            List<String> on = new ArrayList<>();
            if (Settings.SEE_THROUGH_STATUS_BAR.get()) on.add("See-through status bar");
            if (Settings.SEE_THROUGH_HOME_TOP_BAR.get()) on.add("See-through top bar");
            if (Settings.FULL_SCREEN_HOME.get()) on.add("Full screen Home");
            if (Settings.GLASS_TAB_BAR.get()) on.add("Glass tab bar");
            if (Settings.KEEP_HOME_PLACE.get()) on.add("Keep your place in Home");
            if (Settings.STORY_RING.get()) {
                StoryRingSize size = Settings.STORY_RING_SCALE.get();
                if (size != null && size != StoryRingSize.INSTAGRAM) on.add("Story ring size " + size.percent() + "%");
                if (Settings.HIDE_OTHER_STORY_RINGS.get()) on.add("Hide rings outside the stories row");
            }
            return on.isEmpty() ? "no Home looks on" : "looks on: " + String.join(", ", on);
        } catch (Throwable failure) {
            return "looks unknown";
        }
    }

    /** Looks at the floating tray once, {@link #DELAY_MS} from now, however often it's asked meanwhile. Never throws. */
    public static void soon() {
        try {
            if (!PENDING.compareAndSet(false, true)) return;
            Utils.runOnMainThreadDelayed(() -> {
                PENDING.set(false);
                look(Utils.getActivity());
            }, DELAY_MS);
        } catch (Throwable failure) {
            PENDING.set(false);
        }
    }

    /** Notes what [activity]'s window shows of the floating tray. Main thread only. Never throws. */
    static void look(@Nullable Activity activity) {
        try {
            Window window = activity == null ? null : activity.getWindow();
            View decor = window == null ? null : window.peekDecorView();
            if (decor == null) return;
            HomeTopReport.note(WHO, null, describe(find(decor, OVERLAY), find(decor, BAR)));
        } catch (Throwable ignored) {
            // A note is for the report only.
        }
    }

    @Nullable
    private static View find(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", Utils.resourcePackage(root.getContext()));
        return id == 0 ? null : root.findViewById(id);
    }

    /**
     * What [overlay], the view the tray floats in, shows of it: the tray's line, how far its top is under the
     * foot of Home's top bar [bar], the stories in its list and its pictures.
     */
    static String describe(@Nullable View overlay, @Nullable View bar) {
        if (overlay == null) return "no floating tray on screen";
        View tray = overlay instanceof ViewGroup && ((ViewGroup) overlay).getChildCount() > 0
                ? ((ViewGroup) overlay).getChildAt(0) : null;
        if (tray == null) return "nothing floating, the overlay is empty";
        StringBuilder text = new StringBuilder("tray ").append(ScreenReport.line(tray, 1));
        int top = top(tray);
        if (bar != null && bar.isShown()) {
            int foot = top(bar) + bar.getHeight();
            text.append(", top bar's foot at ").append(foot);
            if (top < foot) text.append(", its top ").append(foot - top).append(" under the bar");
        } else {
            text.append(", no top bar showing");
        }
        Counts counts = new Counts();
        counts.walk(tray);
        if (counts.lists == 0) {
            text.append(", no list");
        } else {
            text.append(", ").append(counts.rows).append(" stories laid out");
            if (counts.items >= 0) text.append(" of ").append(counts.items);
        }
        text.append(", pictures ").append(counts.pictures).append(", with one to show ").append(counts.loaded)
                .append(", shown ").append(counts.shown).append(", labels ").append(counts.labels);
        if (counts.litho) text.append(", drawn by Litho");
        return text.toString();
    }

    /** How far [view]'s top is below the top of the view at the root of its tree, translations counted. */
    static int top(View view) {
        float y = 0f;
        View at = view;
        for (int depth = 0; at != null && depth < 128; depth++) {
            y += at.getTop() + at.getTranslationY();
            ViewParent up = at.getParent();
            if (!(up instanceof View)) break;
            at = (View) up;
            y -= at.getScrollY();
        }
        return Math.round(y);
    }

    /** What's in a floating tray, counted. */
    private static final class Counts {
        int lists;
        int rows;
        int items = -1;
        int pictures;
        int loaded;
        int shown;
        int labels;
        boolean litho;

        void walk(View tray) {
            ArrayDeque<View> pending = new ArrayDeque<>();
            pending.add(tray);
            int seen = 0;
            while (!pending.isEmpty() && seen++ < MAX_VIEWS) {
                View view = pending.poll();
                if (named(view, "LithoView")) litho = true;
                if (named(view, "RecyclerView") && lists++ == 0) {
                    rows = ((ViewGroup) view).getChildCount();
                    items = itemCount(view);
                }
                if (view instanceof ImageView) {
                    pictures++;
                    Drawable picture = ((ImageView) view).getDrawable();
                    if (picture != null && !(picture instanceof ColorDrawable)) {
                        loaded++;
                        if (view.isShown() && view.getAlpha() > 0f && view.getWidth() > 0 && view.getHeight() > 0) shown++;
                    }
                }
                if (view instanceof TextView && ((TextView) view).length() > 0 && view.isShown()) labels++;
                if (view instanceof ViewGroup) {
                    ViewGroup group = (ViewGroup) view;
                    for (int i = 0; i < group.getChildCount(); i++) pending.add(group.getChildAt(i));
                }
            }
        }
    }

    /** How many items [list]'s adapter holds, -1 when it can't be told. */
    private static int itemCount(View list) {
        try {
            Method getAdapter = list.getClass().getMethod("getAdapter");
            getAdapter.setAccessible(true);
            Object adapter = getAdapter.invoke(list);
            if (adapter == null) return 0;
            Method getItemCount = adapter.getClass().getMethod("getItemCount");
            getItemCount.setAccessible(true);
            Object count = getItemCount.invoke(adapter);
            return count instanceof Integer ? (Integer) count : -1;
        } catch (Throwable unknown) {
            return -1;
        }
    }

    private static boolean named(View view, String name) {
        for (Class<?> type = view.getClass(); type != null && type != View.class; type = type.getSuperclass()) {
            if (type.getSimpleName().equals(name)) return true;
        }
        return false;
    }
}
