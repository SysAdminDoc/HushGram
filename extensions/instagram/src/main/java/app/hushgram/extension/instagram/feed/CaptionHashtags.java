/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import androidx.annotation.Nullable;

import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for Hide hashtags in captions (#771), a part of the Expand captions patch. Instagram builds
 * a caption's text for every surface in one place: it reads the caption, or the translation it shows
 * after "See translation", out of the comment the post holds, wraps it for the reading direction, and
 * only then finds the hashtags, mentions and links in it and makes each one tappable. The patch hands
 * the caption over right where that place reads it, with the surface the post shows on, so the tags
 * are gone before anything is laid out, cut short or made tappable. What's
 * left keeps working as it did, and the post itself still holds its whole caption, so copying or
 * sharing it is the same as before.
 *
 * <p>The feeds ({@link CaptionLength#FEEDS}) go by one switch and reels ({@link CaptionLength#REELS})
 * by another. A tag is a {@code #} at the start of the caption or of a word, followed by letters,
 * digits or underscores with at least one that isn't a digit, the way Instagram links them. A tag
 * inside a sentence goes with the spaces before it, a line holding nothing but tags goes whole, and so
 * does a block of them at the end. A {@code #} inside a link or a word isn't a tag, and mentions stay.
 */
public final class CaptionHashtags {
    static final String HOOK = "caption hashtags";
    static final String COUNT_STRIPPED = "captions shown without hashtags";
    static final String COUNT_EMPTIED = "captions of nothing but hashtags";

    private CaptionHashtags() {
    }

    /** The caption [text] to show on [surface]: without its hashtags while that surface's switch is on. Never throws. */
    @Nullable
    public static String caption(@Nullable Object surface, @Nullable String text) {
        return captionWith(surface, text, CaptionHashtags::feedWanted, CaptionHashtags::reelsWanted);
    }

    /** {@link #caption} with the two switches read from [feeds] and [reels]; its own name, since the patch finds the hook by name. */
    @Nullable
    static String captionWith(@Nullable Object surface, @Nullable String text, BooleanSupplier feeds, BooleanSupplier reels) {
        if (text == null || text.indexOf('#') < 0 || !(surface instanceof Enum)) return text;
        try {
            HookStatus.invoked(FamilyNames.EXPAND_CAPTIONS);
            String name = ((Enum<?>) surface).name();
            boolean on = CaptionLength.REELS.contains(name) ? reels.getAsBoolean()
                    : CaptionLength.FEEDS.contains(name) && feeds.getAsBoolean();
            if (!on) return text;
            String shown = strip(text);
            if (shown.equals(text)) return text;
            HookStatus.counted(FamilyNames.EXPAND_CAPTIONS, shown.isEmpty() ? COUNT_EMPTIED : COUNT_STRIPPED);
            Logger.printDebug(() -> "Caption on " + name + ": " + (text.length() - shown.length()) + " characters of hashtags taken out");
            return shown;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPAND_CAPTIONS, HOOK, failure);
            return text;
        }
    }

    /**
     * [text] without its hashtags: each goes with the spaces or tabs before it, a tag that starts a line
     * with the ones after it, and a line left with nothing but spaces goes whole with its line break.
     * Space at the very start and end is trimmed once something went. The same string when there's no tag.
     */
    static String strip(String text) {
        StringBuilder out = new StringBuilder(text.length());
        boolean changed = false;
        int start = 0;
        while (start <= text.length()) {
            int end = text.indexOf('\n', start);
            boolean last = end < 0;
            if (last) end = text.length();
            String line = text.substring(start, end);
            String kept = stripLine(line);
            if (kept != null) {
                changed = true;
                // A line that only held tags leaves no blank line behind.
                if (kept.trim().isEmpty()) {
                    start = end + 1;
                    if (last) break;
                    continue;
                }
                line = kept;
            }
            out.append(line);
            if (last) break;
            out.append('\n');
            start = end + 1;
        }
        if (!changed) return text;
        return out.toString().trim();
    }

    /** [line] without its tags, or null when it has none. */
    @Nullable
    private static String stripLine(String line) {
        StringBuilder out = null;
        int copied = 0;
        int at = 0;
        while (at < line.length()) {
            // A tag right after one just taken out (#one#two) is a tag too, the way Instagram links it.
            boolean starts = startsWord(line, at) || (out != null && at == copied);
            int end = line.charAt(at) == '#' && starts ? tagEnd(line, at) : -1;
            if (end < 0) {
                at++;
                continue;
            }
            if (out == null) out = new StringBuilder(line.length());
            // The spaces before the tag go with it; at the start of the line, the ones after it do.
            int from = at;
            while (from > copied && isGap(line.charAt(from - 1))) from--;
            out.append(line, copied, from);
            int to = end;
            if (out.length() == 0 || out.toString().trim().isEmpty()) {
                while (to < line.length() && isGap(line.charAt(to))) to++;
            }
            copied = to;
            at = to;
        }
        if (out == null) return null;
        out.append(line, copied, line.length());
        return out.toString();
    }

    /** Whether the {@code #} at [at] starts a word: the line's start, or after a space, a no-break one too. */
    private static boolean startsWord(String line, int at) {
        return at == 0 || Character.isWhitespace(line.charAt(at - 1)) || isGap(line.charAt(at - 1));
    }

    /** Where the tag whose {@code #} is at [at] ends, or -1 when what follows isn't a tag. */
    private static int tagEnd(String line, int at) {
        int end = at + 1;
        boolean letter = false;
        while (end < line.length()) {
            int point = line.codePointAt(end);
            if (Character.isLetter(point)) letter = true;
            else if (point == '_') letter = true;
            else if (!Character.isDigit(point) && !isMark(point)) break;
            end += Character.charCount(point);
        }
        return letter ? end : -1;
    }

    /** A combining mark, part of the letter before it in many scripts. */
    private static boolean isMark(int point) {
        int type = Character.getType(point);
        return type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK;
    }

    /** The no-break space and the wide space CJK text uses, by number so the source stays plain. */
    private static final char NO_BREAK_SPACE = (char) 0x00A0;
    private static final char WIDE_SPACE = (char) 0x3000;

    private static boolean isGap(char character) {
        return character == ' ' || character == '\t' || character == NO_BREAK_SPACE || character == WIDE_SPACE;
    }

    static boolean feedWanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.HIDE_FEED_HASHTAGS.get();
    }

    static boolean reelsWanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.HIDE_REEL_HASHTAGS.get();
    }
}
