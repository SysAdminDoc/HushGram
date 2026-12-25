/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.content.Context;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for Watch full reel in the menu, a switch of the "Stop swipe up to reply" patch (#1067).
 *
 * <p>A story that shares a reel gets a Watch full reel line in its header, under the name. Its
 * listener is made for the line it goes on, and the patch hands each new one to {@link #line} with
 * what kind of tap it is, the story it was made for and the header's subtitle component. With the
 * switch on, a listener that opens the full reel has its line hidden and kept, and the story's
 * three-dot menu gets a Watch full reel row ({@link #menuLabel}) whose tap runs that same listener
 * ({@link #fromMenu}), so the reel opens the way the line opens it. Nothing opens without that tap.
 *
 * <p>A header's component is used again for the next story, so each bind of it first shows the lines
 * this hid on it again ({@link #bind}), and only a line that opens the full reel is hidden anew.
 *
 * <p>The row needs the story menu of Download stories, so with that patch left out of the build the
 * line stays. Fails open: with the switch off, HushGram paused, the settings not read yet or anything
 * thrown, the line shows as Instagram has it and the menu gets no row.
 */
public final class StoryFullReel {
    static final String LINE = "watch full reel line";
    static final String ROW = "watch full reel row";

    /** How many stories' lines it keeps for the menu, the story on screen and its neighbours. */
    static final int KEPT = 6;

    /** What it reads off Instagram's objects, through the patch's stub and InstagramMedia; tests stand in. */
    interface Reader {
        @Nullable View line(Object component, int kind);
        @Nullable Object media(@Nullable Object item);
        @Nullable String mediaId(@Nullable Object media);
    }

    static final Reader PATCHED = new Reader() {
        @Override public View line(Object component, int kind) { return StoryFullReelReader.line(component, kind); }
        @Override public Object media(Object item) { return item == null ? null : InstagramMedia.storyItemMedia(item); }
        @Override public String mediaId(Object media) { return media == null ? null : InstagramMedia.mediaId(media); }
    };

    private static Reader reader = PATCHED;

    /** A Watch full reel line it hid: the listener Instagram made for it, the line and the story. */
    private static final class Kept {
        final WeakReference<View.OnClickListener> listener;
        final WeakReference<View> view;
        final WeakReference<Object> item;

        Kept(View.OnClickListener listener, View view, Object item) {
            this.listener = new WeakReference<>(listener);
            this.view = new WeakReference<>(view);
            this.item = new WeakReference<>(item);
        }
    }

    /** A line it hid on a component, and the visibility it had. */
    private static final class Hidden {
        final WeakReference<View> view;
        final int was;

        Hidden(View view, int was) {
            this.view = new WeakReference<>(view);
            this.was = was;
        }
    }

    /** The lines kept for the menu, newest first. */
    private static final LinkedList<Kept> kept = new LinkedList<>();

    /** The lines hidden on each header component, until its next bind. */
    private static final Map<Object, List<Hidden>> hidden = new WeakHashMap<>();

    private StoryFullReel() {
    }

    /** Whether the switch is on in a build whose story menu can take the row. */
    static boolean on() {
        return Utils.settingsReady() && Settings.STORY_FULL_REEL_MENU.get() && SettingsStatus.storyDownload();
    }

    /**
     * Injected first in the bind of [component], the subtitle component of a story's header: shows
     * the lines this hid on it for the story it showed before. Never throws.
     */
    public static void bind(@Nullable Object component) {
        try {
            if (component == null) return;
            List<Hidden> lines;
            synchronized (hidden) {
                lines = hidden.remove(component);
            }
            if (lines == null) return;
            for (Hidden line : lines) {
                View view = line.view.get();
                if (view != null) view.setVisibility(line.was);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SWIPE_REPLY, LINE, failure);
        }
    }

    /**
     * Injected at the end of the constructor of a header line's listener, with the listener, [item],
     * the story the header is bound to, [component], the subtitle component the listener goes on, and
     * its [kind]. With the switch on, a listener that opens the full reel has its line hidden
     * and kept for the story's menu. Never throws.
     */
    public static void line(@Nullable View.OnClickListener listener, @Nullable Object item, @Nullable Object component, int kind) {
        try {
            HookStatus.invoked(FamilyNames.STORY_SWIPE_REPLY);
            if (listener == null || item == null || component == null || !on()) return;
            View view = reader.line(component, kind);
            if (view == null) return;
            synchronized (hidden) {
                List<Hidden> lines = hidden.get(component);
                if (lines == null) {
                    lines = new ArrayList<>(2);
                    hidden.put(component, lines);
                }
                if (view.getVisibility() != View.GONE) lines.add(new Hidden(view, view.getVisibility()));
            }
            view.setVisibility(View.GONE);
            synchronized (kept) {
                for (Iterator<Kept> each = kept.iterator(); each.hasNext(); ) {
                    Kept one = each.next();
                    Object was = one.item.get();
                    if (was == null || was == item || one.view.get() == null) each.remove();
                }
                kept.addFirst(new Kept(listener, view, item));
                while (kept.size() > KEPT) kept.removeLast();
            }
            Logger.printDebug(() -> "Watch full reel: moved the line of kind " + kind + " to the menu");
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SWIPE_REPLY, LINE, failure);
        }
    }

    /**
     * Watch full reel, for the menu of the story whose Media is [media], or null when the switch is
     * off or that story's header has no Watch full reel line it kept. Never throws.
     */
    @Nullable
    public static String menuLabel(@Nullable Object media) {
        try {
            if (media == null || !on() || keptFor(media) == null) return null;
            return label();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SWIPE_REPLY, ROW, failure);
            return null;
        }
    }

    /** Whether [label] is Watch full reel, however the menu styled it. */
    public static boolean isMenuLabel(@Nullable CharSequence label) {
        return label != null && label().contentEquals(label);
    }

    /**
     * Opens the full reel of the story whose Media is [media] with the listener of the line this
     * kept for it, after the menu has closed, and answers whether the tap was this row's. A row
     * whose line went away says so. Never throws.
     */
    public static boolean fromMenu(@Nullable Object media) {
        try {
            if (!on()) return false;
            Kept line = media == null ? null : keptFor(media);
            View.OnClickListener listener = line == null ? null : line.listener.get();
            View view = line == null ? null : line.view.get();
            if (listener == null || view == null) {
                Utils.showToastShort(L10n.t(Utils.getContext(), "Couldn't open the reel"));
                return true;
            }
            HookStatus.counted(FamilyNames.STORY_SWIPE_REPLY, ROW);
            Utils.runOnMainThread(() -> open(listener, view));
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SWIPE_REPLY, ROW, failure);
            return false;
        }
    }

    private static void open(View.OnClickListener listener, View view) {
        try {
            listener.onClick(view);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SWIPE_REPLY, ROW, failure);
            Utils.showToastShort(L10n.t(Utils.getContext(), "Couldn't open the reel"));
        }
    }

    /** The newest line kept for the story whose Media is [media], by the Media or its ID. */
    @Nullable
    private static Kept keptFor(Object media) {
        String id = reader.mediaId(media);
        synchronized (kept) {
            for (Kept one : kept) {
                Object storyMedia = reader.media(one.item.get());
                if (storyMedia == null || one.view.get() == null) continue;
                if (storyMedia == media || (id != null && Objects.equals(id, reader.mediaId(storyMedia)))) return one;
            }
        }
        return null;
    }

    private static String label() {
        Context context = Utils.getContext();
        return L10n.t(context, "Watch full reel");
    }

    @VisibleForTesting
    static void readerForTests(@Nullable Reader stand) {
        reader = stand == null ? PATCHED : stand;
        synchronized (kept) {
            kept.clear();
        }
        synchronized (hidden) {
            hidden.clear();
        }
    }
}
