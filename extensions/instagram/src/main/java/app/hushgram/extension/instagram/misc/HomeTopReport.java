/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * The [HOME TOP] section of the diagnostic report (#1010): what HushGram did to the room at the top of
 * Home, and how the top of the screen behind the settings is laid out. An empty band at the top of Home
 * that shows on one account and not another is room something kept for a view that isn't there, and
 * which one can't be told from the switches.
 *
 * <p>Each part of HushGram that sets a top padding, margin or height on Home, or answers Instagram's
 * room for the status bar, notes it here with {@link #note}: who, which view, and what it set. The
 * newest note for each part and view is kept, so a height given back replaces the one it set. Then
 * each view starting in the top fifth of the window and running across most of it is listed,
 * outermost first, with its size, place, margins and top padding. A list's rows get a line each but
 * aren't walked into. No text, no images and nothing about an account is read.
 */
public final class HomeTopReport {
    /** The most notes kept, the oldest going first. */
    static final int MAX_NOTES = 24;
    /** The most lines the views take, so a strange tree can't make a long report. */
    static final int MAX_LINES = 60;
    /** How deep the walk goes. */
    static final int MAX_DEPTH = 80;
    /** A view starting above this share of the window's height gets a line. */
    static final float TOP_SHARE = 0.2f;
    /** A view as wide as this share of the window's width gets a line. */
    static final float ACROSS = 0.9f;

    /** Each part's newest note for each view, oldest first. Any thread. */
    private static final LinkedHashMap<String, String> NOTES = new LinkedHashMap<>();
    private static int noted;

    /** The section, registered with the others when the settings open. */
    public static final LogBufferManager.ReportSection SECTION = new LogBufferManager.ReportSection() {
        @Override
        public String title() {
            return "HOME TOP";
        }

        @Override
        public List<String> lines() {
            List<String> lines = notes();
            lines.addAll(ScreenReport.onMainThread(() -> describe(Utils.getActivity())));
            return lines;
        }
    };

    private HomeTopReport() {
    }

    /**
     * Notes that [who], the part of HushGram named as its switch is, did [what] to [view] (null for
     * Instagram's own number, like its room for the status bar). Replaces that part's last note for the
     * same view. Never throws.
     */
    public static void note(String who, @Nullable View view, String what) {
        try {
            String key = who + '|' + (view == null ? "" : Integer.toHexString(System.identityHashCode(view)));
            String line = who + ": " + (view == null ? "" : name(view) + " ") + what;
            synchronized (NOTES) {
                NOTES.remove(key);
                NOTES.put(key, "#" + (++noted) + ' ' + line);
                Iterator<String> oldest = NOTES.keySet().iterator();
                while (NOTES.size() > MAX_NOTES && oldest.hasNext()) {
                    oldest.next();
                    oldest.remove();
                }
            }
        } catch (Throwable ignored) {
            // A note is for the report only.
        }
    }

    /** The notes, oldest first, under their heading. */
    static List<String> notes() {
        List<String> lines = new ArrayList<>();
        synchronized (NOTES) {
            lines.add(NOTES.isEmpty() ? "set by HushGram: nothing" : "set by HushGram, newest per part and view last:");
            for (Map.Entry<String, String> entry : NOTES.entrySet()) lines.add(entry.getValue());
        }
        return lines;
    }

    /** Forgets every note, for tests. */
    static void forgetForTests() {
        synchronized (NOTES) {
            NOTES.clear();
            noted = 0;
        }
    }

    /** The views at the top of [activity]'s window, or a line saying there are none. */
    static List<String> describe(@Nullable Activity activity) {
        List<String> lines = new ArrayList<>();
        Window window = activity == null ? null : activity.getWindow();
        View decor = window == null ? null : window.peekDecorView();
        if (decor == null) {
            lines.add("top of the window: no views");
            return lines;
        }
        lines.add("views starting in the top fifth of the window, outermost first:");
        int before = lines.size();
        walk(decor, 0, decor.getWidth(), decor.getHeight(), false, lines, before + MAX_LINES);
        if (lines.size() >= before + MAX_LINES) lines.add("more views left out");
        return lines;
    }

    /** Adds a line for [view] when it starts near the window's top and runs across it, then walks its children. */
    private static void walk(View view, int depth, int width, int height, boolean row, List<String> lines, int limit) {
        if (lines.size() >= limit || depth > MAX_DEPTH) return;
        int[] at = new int[2];
        view.getLocationInWindow(at);
        if (at[1] >= TOP_SHARE * height || view.getWidth() < ACROSS * width) return;
        StringBuilder line = new StringBuilder(ScreenReport.line(view, depth));
        if (view.getPaddingTop() != 0) line.append(" padding top ").append(view.getPaddingTop());
        if (view instanceof ViewGroup && view.getPaddingTop() > 0 && !((ViewGroup) view).getClipToPadding()) {
            line.append(" draws in its padding");
        }
        lines.add(line.toString());
        // A list's rows get a line each, but not their own views.
        if (row || view.getVisibility() != View.VISIBLE || !(view instanceof ViewGroup)) return;
        boolean list = isRecycler(view);
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            walk(group.getChildAt(i), depth + 1, width, height, list, lines, limit);
        }
    }

    private static boolean isRecycler(View view) {
        for (Class<?> type = view.getClass(); type != null; type = type.getSuperclass()) {
            if (type.getSimpleName().equals("RecyclerView")) return true;
        }
        return false;
    }

    /** [view]'s class, id and size, for a note. */
    private static String name(View view) {
        String id = ScreenReport.idName(view);
        return ScreenReport.name(view.getClass()) + (id == null ? "" : " id " + id)
                + ' ' + view.getWidth() + 'x' + view.getHeight();
    }
}
