/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Keep your place in comments (#895). Instagram opens a post's or reel's comments at the top each
 * time, so a sheet closed by accident means scrolling all the way back down. The comments list
 * tells its scroll listener how far each scroll moved it, so each sheet adds those up, and the
 * total is kept with the post's id. Opening the same post's comments again scrolls the new list
 * that far once its comments are in, loading more as it goes. Opening another post's comments
 * starts over, so one place is kept. It rides on Search comments' call from each comments screen.
 */
public final class CommentPlace {
    static final String HOOK = "comment place";
    static final String COUNT_KEPT = "comment sheets opened where you left off";

    /** The comments sheet's argument naming the post, a key Instagram keeps. */
    static final String MEDIA_ID = "media_id";

    /** Set when the sheet opens on one comment, which Instagram scrolls to itself. */
    static final String TARGET_COMMENT_ID = "target_comment_id";

    /** androidx Fragment's arguments, a field whose name Instagram keeps. */
    private static final String ARGUMENTS = "mArguments";

    /** A reopened sheet stops trying once this long goes by without getting any closer. */
    static final long GIVE_UP_MILLIS = 3000;

    static final long STEP_MILLIS = 16;
    static final long WAIT_MILLIS = 120;

    /** How many tries a screen gets to show its comments list before it's left alone. */
    static final int LIST_TRIES = 20;

    /**
     * Two followers made this close together are one sheet's two calls. A follower made earlier is
     * from a sheet that closed, whose list Instagram kept for the post and shows again (feed posts).
     */
    static final long SAME_SHEET_MILLIS = 1000;

    @Nullable
    private static String media;
    private static int place;

    @Nullable
    private static Field arguments;

    /**
     * The sheet following each comments list. Instagram's call comes twice as one sheet opens (seen
     * on 457) and a list takes one scroll listener, so a second follower of the same post's list
     * would take the first one's place and the first would scroll on past the place. A feed post's
     * list comes back when its comments open again, so only a follower of this same sheet counts.
     */
    private static final Map<View, WeakReference<Sheet>> SHEETS = new WeakHashMap<>();

    private CommentPlace() {
    }

    /** Whether the switch is on and HushGram isn't paused. Never throws. */
    public static boolean on() {
        try {
            return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.COMMENT_KEEP_PLACE.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_SEARCH, HOOK, failure);
            return false;
        }
    }

    /**
     * Handed each comments screen and its view as the screen finishes making the view. Follows its
     * list's scrolling, and when it shows the post whose place is kept, scrolls back there. Never throws.
     */
    static void shown(Object screen, ViewGroup root) {
        try {
            Bundle bundle = arguments(screen);
            String id = bundle == null ? null : bundle.getString(MEDIA_ID);
            if (id == null || id.isEmpty()) return;
            String target = bundle.getString(TARGET_COMMENT_ID);
            boolean same = id.equals(media);
            int back = same && (target == null || target.isEmpty()) ? place : 0;
            if (!same) {
                media = id;
                place = 0;
            }
            Logger.printDebug(() -> "Comments place: post " + id + (back > 0 ? ", back to " + back + " px" : ", from the top"));
            new Sheet(id, root, back).find(LIST_TRIES);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_SEARCH, HOOK, failure);
        }
    }

    /** The screen's arguments, read from androidx Fragment's field. */
    @Nullable
    static Bundle arguments(Object screen) throws IllegalAccessException {
        Field field = arguments;
        if (field == null) {
            for (Class<?> type = screen.getClass(); type != null && field == null; type = type.getSuperclass()) {
                try {
                    field = type.getDeclaredField(ARGUMENTS);
                } catch (NoSuchFieldException ignored) {
                    // On up to its parent.
                }
            }
            if (field == null || field.getType() != Bundle.class) return null;
            field.setAccessible(true);
            arguments = field;
        }
        if (!field.getDeclaringClass().isInstance(screen)) return null;
        return (Bundle) field.get(screen);
    }

    /** One comments sheet's list: how far it's been scrolled, and the place it's going back to. */
    static final class Sheet implements View.OnScrollChangeListener {
        private final String id;
        private final ViewGroup root;
        private final int target;
        private final long made = SystemClock.uptimeMillis();
        @Nullable
        private ViewGroup list;
        private int total;
        private boolean restoring;
        private boolean stepping;
        private long stuckSince;

        Sheet(String id, ViewGroup root, int target) {
            this.id = id;
            this.root = root;
            this.target = target;
            this.restoring = target > 0;
        }

        /** Whether [other] follows the same post's list for this same sheet opening. */
        private boolean twinOf(Sheet other) {
            return other.id.equals(id) && Math.abs(made - other.made) < SAME_SHEET_MILLIS;
        }

        /** Finds the comments list, or tries again a frame later, [tries] more times. */
        void find(int tries) {
            ViewGroup found = CommentSearch.list(root);
            if (found == null) {
                if (tries > 0) root.postDelayed(() -> guarded(() -> find(tries - 1)), STEP_MILLIS);
                return;
            }
            WeakReference<Sheet> ref = SHEETS.get(found);
            Sheet owner = ref == null ? null : ref.get();
            if (owner != null && owner != this && twinOf(owner)) return;
            if (owner != null) owner.list = null;
            SHEETS.put(found, new WeakReference<>(this));
            list = found;
            found.setOnScrollChangeListener(this);
            if (restoring) {
                stuckSince = SystemClock.uptimeMillis();
                found.postDelayed(() -> guarded(this::step), WAIT_MILLIS);
            }
        }

        /** The list moved by the difference of [y] and [oldY]: a step of the way back, or the person scrolling. */
        @Override
        public void onScrollChange(View view, int x, int y, int oldX, int oldY) {
            guarded(() -> {
                int moved = y - oldY;
                if (moved == 0) return;
                total = Math.max(0, total + moved);
                if (restoring && !stepping) {
                    restoring = false;
                    Logger.printDebug(() -> "Comments place: you scrolled, so it stops going back");
                }
                if (!restoring && id.equals(media)) place = total;
            });
        }

        /** Scrolls the next bit of the way back, waiting while the comments load, and gives up when stuck. */
        void step() {
            ViewGroup now = list;
            if (!restoring || now == null) return;
            int left = target - total;
            if (left <= 0) {
                restoring = false;
                if (id.equals(media)) place = total;
                HookStatus.counted(FamilyNames.COMMENT_SEARCH, COUNT_KEPT);
                Logger.printDebug(() -> "Comments place: back at " + total + " px");
                return;
            }
            long time = SystemClock.uptimeMillis();
            int before = total;
            if (now.isAttachedToWindow() && now.isLaidOut() && now.canScrollVertically(1)) {
                stepping = true;
                try {
                    now.scrollBy(0, Math.min(left, Math.max(1, now.getHeight())));
                } finally {
                    stepping = false;
                }
            }
            if (total != before) {
                stuckSince = time;
            } else if (time - stuckSince > GIVE_UP_MILLIS) {
                restoring = false;
                Logger.printDebug(() -> "Comments place: stopped " + (target - total) + " px short");
                return;
            }
            now.postDelayed(() -> guarded(this::step), total != before ? STEP_MILLIS : WAIT_MILLIS);
        }

        int totalForTests() {
            return total;
        }
    }

    private static void guarded(Runnable step) {
        try {
            step.run();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_SEARCH, HOOK, failure);
        }
    }

    static void resetForTests() {
        media = null;
        place = 0;
        SHEETS.clear();
    }

    static int placeForTests() {
        return place;
    }
}
