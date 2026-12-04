/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.text.NumberFormat;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Show view counts on reels (#936): how many times a reel was played, under its comment count in the
 * column beside the reel, with a play sign in front.
 *
 * <p>The patch adds a copy of the clips UFI's comment count builder that asks {@link #state} for the
 * count's state with the UFI's model in place of the model's own comment count, and adds what the
 * copy builds right after each comment count. The copy is the comment count's own, so the number
 * looks and sits like it, and a tap on it opens the comments the way a tap on the comment count does.
 * Instagram's own number formatting writes the text, {@link #label} puts the play sign in front, and
 * {@link #description} is what a screen reader says.
 *
 * <p>The count is the reel's play count, else its Instagram play count, else its view count, read
 * off the reel's Media the way Hide reels with few views reads them. Instagram sends none of them
 * with many reels on the Reels tab, and a reel whose poster hid its like and view counts shows none
 * either. With no count, the switch off, HushGram paused, the settings not read yet or anything
 * thrown, {@link #state} answers null and the copy builds nothing, as Instagram's builder does for a
 * reel with comments off.
 */
public final class ReelViewCount {
    /** The steps a failure is reported under. */
    static final String STATE = "view count";
    static final String DESCRIPTION = "view count description";

    /**
     * Counted for each view count built and each reel shown without one (no number sent, or its
     * poster hid counts). Clean up Reels shares its family's named counts with many hooks, so there are only two.
     */
    static final String SHOWN = "view counts shown";
    static final String NO_COUNT = "reels without a view count";

    /** What goes in front of the number: a play sign drawn as text, and a space the line won't break at. */
    static final String PLAY_SIGN = String.valueOf((char) 0x25B6) + (char) 0xFE0E + (char) 0x00A0;

    /** How many descriptions are kept so Reel buttons in a row can tell a view count by its own. */
    static final int KEPT_DESCRIPTIONS = 64;

    /** Reads off Instagram's model and Media, the patch's stubs on a phone. */
    interface Reader {
        @Nullable Object media(Object model);
        @Nullable Integer playCount(Object media);
        @Nullable Integer igPlayCount(Object media);
        @Nullable Integer viewCount(Object media);
        @Nullable Boolean countsHidden(Object media);
        @Nullable Object countState(int count);
    }

    private static final Reader PATCHED = new Reader() {
        @Override public Object media(Object model) { return ReelViewCount.media(model); }
        @Override public Integer playCount(Object media) { return ReelViewCount.playCount(media); }
        @Override public Integer igPlayCount(Object media) { return ReelViewCount.igPlayCount(media); }
        @Override public Integer viewCount(Object media) { return ReelViewCount.viewCount(media); }
        @Override public Boolean countsHidden(Object media) { return ReelViewCount.countsHidden(media); }
        @Override public Object countState(int count) { return ReelViewCount.countState(count); }
    };

    private static final Set<String> described = new LinkedHashSet<>();
    private static volatile boolean logged;

    private ReelViewCount() {
    }

    /**
     * Replaces the comment count's state in the view count's builder, with the clips UFI's model:
     * Instagram's count state holding the reel's play count, or null for none. Never throws.
     */
    public static Object state(Object model) {
        return stateFor(model, PATCHED, ReelViewCount::switchedOn);
    }

    @VisibleForTesting
    static Object stateFor(Object model, Reader reader, BooleanSupplier on) {
        HookStatus.invoked(FamilyNames.REEL_DECLUTTER);
        try {
            if (model == null || !on.getAsBoolean()) return null;
            Object media = reader.media(model);
            if (media == null) {
                HookStatus.counted(FamilyNames.REEL_DECLUTTER, NO_COUNT);
                return null;
            }
            if (Boolean.TRUE.equals(reader.countsHidden(media))) {
                HookStatus.counted(FamilyNames.REEL_DECLUTTER, NO_COUNT);
                return null;
            }
            Integer plays = reader.playCount(media);
            if (plays == null) plays = reader.igPlayCount(media);
            if (plays == null) plays = reader.viewCount(media);
            if (plays == null || plays <= 0) {
                HookStatus.counted(FamilyNames.REEL_DECLUTTER, NO_COUNT);
                return null;
            }
            HookStatus.counted(FamilyNames.REEL_DECLUTTER, SHOWN);
            if (!logged) {
                logged = true;
                Logger.printDebug(() -> "Reels: showed a view count");
            }
            return reader.countState(plays);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, STATE, failure);
            return null;
        }
    }

    private static boolean switchedOn() {
        return Utils.settingsReady() && Settings.SHOW_REEL_VIEW_COUNT.get();
    }

    /** The view count's text: Instagram's own short form of the number with the play sign in front. Never throws. */
    public static String label(String text) {
        return text == null ? null : PLAY_SIGN + text;
    }

    /**
     * What a screen reader says for the view count, in place of the comment count's words, from the
     * count the builder describes. Kept for a while so {@link #isViewCount} knows it. Never throws.
     */
    public static String description(Object count) {
        try {
            long plays = count instanceof Number ? ((Number) count).longValue() : 0L;
            String number = NumberFormat.getIntegerInstance(L10n.locale()).format(plays);
            String said = L10n.quantity(plays, "%1$s view", "%1$s views", number);
            synchronized (described) {
                described.remove(said);
                described.add(said);
                Iterator<String> oldest = described.iterator();
                while (described.size() > KEPT_DESCRIPTIONS && oldest.hasNext()) {
                    oldest.next();
                    oldest.remove();
                }
            }
            return said;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, DESCRIPTION, failure);
            return String.valueOf(count);
        }
    }

    /** Whether [description] is one {@link #description} gave a view count lately, so the view it's on is one. */
    static boolean isViewCount(@Nullable CharSequence description) {
        if (description == null || description.length() == 0) return false;
        synchronized (described) {
            return described.contains(description.toString());
        }
    }

    @VisibleForTesting
    static void forgetForTests() {
        synchronized (described) {
            described.clear();
        }
        logged = false;
    }

    /** The reel's Media, read off the clips UFI's model. The patch writes the body. Null as built. */
    public static Object media(Object model) {
        return null;
    }

    /** A post's play count. The patch writes the body. Null as built, and for a post with none. */
    public static Integer playCount(Object media) {
        return null;
    }

    /** A post's Instagram-side play count, the first fallback. Null as built. */
    public static Integer igPlayCount(Object media) {
        return null;
    }

    /** A post's view count, the last fallback. Null as built. */
    public static Integer viewCount(Object media) {
        return null;
    }

    /** Whether the post's poster hid its like and view counts. Null as built. */
    public static Boolean countsHidden(Object media) {
        return null;
    }

    /** Instagram's count state holding [count], which the comment count's builder draws. Null as built. */
    public static Object countState(int count) {
        return null;
    }
}
