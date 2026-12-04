/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for the Expand captions patch (#771). Instagram cuts a feed post's caption after one or two
 * lines and puts "more" at the end. It builds the caption's text in one place for every surface, the
 * feeds, Reels, stories and shopping, and hands a helper the line count to cut at, which it picks by
 * the surface the post shows on. The patch asks {@link #maxLines} for that count just before the cut,
 * with the surface beside it.
 *
 * <p>The surface is an enum whose constants keep Instagram's own names (MAIN_FEED, EXPLORE_FEED,
 * CLIPS_VIEWER, STORY_VIEWER and so on). The feeds in {@link #FEEDS} get the pick. Reels
 * ({@link #REELS}) go by a switch of their own (#752) and a pick of their own (#771), the whole caption
 * to start. Stories and the full screen viewers keep Instagram's count, and each caption a pick leaves
 * alone is counted in Diagnostics by why, with a debug line naming its surface. A count of zero or less means Instagram doesn't cut there at all,
 * and it stays that way. So does a count past {@link #MOST_PICKED}: Instagram's own counts are one,
 * two or five lines, and a bigger one is a caption it has opened up, which a smaller pick must never
 * close again.
 */
public final class CaptionLength {
    /** The surfaces that show posts in a scrolling feed, by Instagram's names. */
    static final Set<String> FEEDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "MAIN_FEED", "EXPLORE_FEED", "EXPLORE_VIDEO_FEED", "HASHTAG_PAGE", "LOCATION_PAGE", "SAVE_FEED",
            "SAVE_HOME", "SERP", "SINGLE_MEDIA_FEED", "LIKED_FEED", "MEDIA_CONTEXTUAL_FEED")));

    /** The surfaces that play reels, the Reels tab and a reel opened anywhere else, by Instagram's names. */
    static final Set<String> REELS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "CLIPS_VIEWER", "CLIPS_REMIX_ATTRIBUTION_FEED")));

    /** The most lines a numbered pick shows; Instagram counts above it are left alone. */
    static final int MOST_PICKED = CaptionLines.TEN.lines;

    static final String HOOK = "caption lines";
    static final String COUNT_CHANGED = "captions lengthened";
    static final String REEL_COUNT_CHANGED = "reel captions lengthened";
    static final String REEL_OPENED = "reel captions opened";
    static final String COUNT_OTHER_SURFACE = "captions on a surface the picks leave alone";
    static final String COUNT_KEPT_COUNT = "caption counts kept since Instagram doesn't cut there";
    static final String COUNT_NO_SURFACE = "captions with no surface to read";

    private CaptionLength() {
    }

    /**
     * The line count to cut a caption on [surface] at, where Instagram picked [instagram]. With the
     * feed switch on and a feed surface it's the count picked in HushGram settings, and
     * {@link Integer#MAX_VALUE} for the whole caption. With the reels switch on and a reel surface
     * it's the count picked for reels, the whole caption to start (#771). Anything else, or anything
     * that throws, is [instagram]. Never throws.
     */
    public static int maxLines(@Nullable Object surface, int instagram) {
        return maxLines(surface, instagram, CaptionLength::wanted, Settings.CAPTION_LINES::get, CaptionLength::reelsWanted,
                Settings.REEL_CAPTION_LINES::get);
    }

    static int maxLines(@Nullable Object surface, int instagram, BooleanSupplier on, Supplier<CaptionLines> choice) {
        return maxLines(surface, instagram, on, choice, CaptionLength::reelsWanted, Settings.REEL_CAPTION_LINES::get);
    }

    static int maxLines(@Nullable Object surface, int instagram, BooleanSupplier on, Supplier<CaptionLines> choice,
                        BooleanSupplier reelsOn) {
        return maxLines(surface, instagram, on, choice, reelsOn, () -> CaptionLines.WHOLE);
    }

    static int maxLines(@Nullable Object surface, int instagram, BooleanSupplier on, Supplier<CaptionLines> choice,
                        BooleanSupplier reelsOn, Supplier<CaptionLines> reelChoice) {
        try {
            HookStatus.invoked(FamilyNames.EXPAND_CAPTIONS);
            if (!(surface instanceof Enum)) {
                HookStatus.counted(FamilyNames.EXPAND_CAPTIONS, COUNT_NO_SURFACE);
                Logger.printDebug(() -> "Caption with no surface to read (" + surface + "), Instagram's " + instagram + " lines kept");
                return instagram;
            }
            String name = ((Enum<?>) surface).name();
            if (instagram < 1 || instagram > MOST_PICKED) {
                HookStatus.counted(FamilyNames.EXPAND_CAPTIONS, COUNT_KEPT_COUNT);
                Logger.printDebug(() -> "Caption on " + name + ": Instagram's count " + instagram + " kept");
                return instagram;
            }
            boolean reel = REELS.contains(name);
            if (!reel && !FEEDS.contains(name)) {
                HookStatus.counted(FamilyNames.EXPAND_CAPTIONS, COUNT_OTHER_SURFACE);
                Logger.printDebug(() -> "Caption on " + name + ", which the picks leave alone: " + instagram + " lines");
                return instagram;
            }
            if (!(reel ? reelsOn : on).getAsBoolean()) return instagram;
            int lines = lines((reel ? reelChoice : choice).get());
            if (lines != instagram) HookStatus.counted(FamilyNames.EXPAND_CAPTIONS, reel ? REEL_COUNT_CHANGED : COUNT_CHANGED);
            Logger.printDebug(() -> "Caption on " + name + ": " + instagram + " lines became " + lines);
            return lines;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPAND_CAPTIONS, HOOK, failure);
            return instagram;
        }
    }

    /** The line count [picked] stands for, the whole caption when nothing is picked. */
    private static int lines(@Nullable CaptionLines picked) {
        return picked == null ? CaptionLines.WHOLE.lines : picked.lines;
    }

    /**
     * The line count for the Reels tab's own caption render, where Instagram picked [instagram] (#821).
     * Instagram 456 draws that caption without the builder {@link #maxLines} sits in, so it asks here where
     * it settles its count: the count picked for reels with the reels switch on, the same as {@link #maxLines}
     * gives a reel surface, and Instagram's count otherwise. An open caption (a count past
     * {@link #MOST_PICKED}) and zero or less stay as they are. Never throws.
     */
    public static int reelLines(int instagram) {
        return reelLines(instagram, CaptionLength::reelsWanted, Settings.REEL_CAPTION_LINES::get);
    }

    static int reelLines(int instagram, BooleanSupplier reelsOn) {
        return reelLines(instagram, reelsOn, () -> CaptionLines.WHOLE);
    }

    static int reelLines(int instagram, BooleanSupplier reelsOn, Supplier<CaptionLines> reelChoice) {
        try {
            HookStatus.invoked(FamilyNames.EXPAND_CAPTIONS);
            if (instagram < 1 || instagram > MOST_PICKED || !reelsOn.getAsBoolean()) return instagram;
            int lines = lines(reelChoice.get());
            if (lines != instagram) HookStatus.counted(FamilyNames.EXPAND_CAPTIONS, REEL_COUNT_CHANGED);
            Logger.printDebug(() -> "Reels tab caption: " + instagram + " lines became " + lines);
            return lines;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPAND_CAPTIONS, HOOK, failure);
            return instagram;
        }
    }

    /**
     * Whether a Reels caption render draws the caption open, where Instagram's own open flag is [instagram],
     * non-zero for open (#821). Instagram 456 keeps a reel's caption cut short and opens it in the caption and
     * comments sheet on a tap of its "...", so a longer line count alone still left the "...". With the reels
     * switch on and the whole caption picked for reels, the render reads its caption as open everywhere it
     * asks, and draws it the way it draws a caption opened in place on the reel. A number of lines picked
     * leaves the caption closed, so it's cut there with its "..." (#771). Otherwise, or if anything throws,
     * Instagram's own flag. Never throws.
     */
    public static boolean reelCaptionOpen(int instagram) {
        return reelCaptionOpen(instagram, CaptionLength::reelsWanted, Settings.REEL_CAPTION_LINES::get);
    }

    static boolean reelCaptionOpen(int instagram, BooleanSupplier reelsOn) {
        return reelCaptionOpen(instagram, reelsOn, () -> CaptionLines.WHOLE);
    }

    static boolean reelCaptionOpen(int instagram, BooleanSupplier reelsOn, Supplier<CaptionLines> reelChoice) {
        try {
            HookStatus.invoked(FamilyNames.EXPAND_CAPTIONS);
            if (instagram != 0 || !reelsOn.getAsBoolean()) return instagram != 0;
            if (lines(reelChoice.get()) != CaptionLines.WHOLE.lines) return false;
            HookStatus.counted(FamilyNames.EXPAND_CAPTIONS, REEL_OPENED);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPAND_CAPTIONS, HOOK, failure);
            return instagram != 0;
        }
    }

    static boolean wanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.EXPAND_CAPTIONS.get();
    }

    static boolean reelsWanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.EXPAND_REEL_CAPTIONS.get();
    }
}
