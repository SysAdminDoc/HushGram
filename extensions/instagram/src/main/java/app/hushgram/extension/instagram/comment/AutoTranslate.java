/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import app.hushgram.extension.instagram.reels.CaptionLanguage;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the Translate comments automatically patch (#920): a comment Instagram offers to
 * translate is translated as it shows, as if See translation had been tapped.
 *
 * <p>Instagram decides which comments can be translated. The server marks a comment whose language
 * isn't yours, and only then does a row show See translation. The patch hands each comment row to
 * {@link #shown} as Instagram builds it, which happens as the row comes on screen and again when the
 * comment changes. The header with the post's caption at the top of the comments goes the same way:
 * its caption is one more item on the line, asked for through the header's own See translation. So
 * does a post's caption in the feed: the patch hands over its See translation link each time
 * Instagram draws it, and the line asks through the link's own tap, keyed by the post. A comment
 * still showing as written goes on a short line, and the line asks for one translation at a time
 * through the row's own translate call, the same one its See translation
 * makes: never a second while one is out, never sooner than {@link #GAP_MILLIS} after the last, and
 * never twice for one comment. A comment that already shows a translation, or had one asked for, by
 * a tap or by this, is never asked for again, so See original stays put.
 *
 * <p>With languages listed under Languages to leave alone, each comment's text is first read by
 * Android's own text classifier off the main thread ({@link CaptionLanguage#writtenIn}), and one it
 * is sure is in a listed language keeps its text. A comment too short to tell is translated.
 *
 * <p>Only what has shown waits: the line holds the {@link #MAX_WAITING} comments shown last, the
 * oldest first, and drops one that showed more than {@link #STALE_MILLIS} ago. Nothing is noted or
 * asked while the switch is off, HushGram is paused or the settings aren't read yet, and anything
 * thrown leaves the comment as Instagram shows it.
 */
public final class AutoTranslate {
    static final String SHOWN = "comment shown";
    static final String ASK = "comment translate";
    static final String COUNT_ASKED = "comments translated";
    static final String COUNT_LEFT = "comments left in their language";
    static final String COUNT_NOT_ASKED = "comments the row didn't ask for";

    /** The least time between two asks. */
    static final long GAP_MILLIS = 1000;
    /** How long an ask counts as out when its comment never shows its answer. */
    static final long WAIT_MILLIS = 10_000;
    /** How long after it last showed a comment still waits. */
    static final long STALE_MILLIS = 30_000;
    /** How many comments wait at once; past that the one shown first goes. */
    static final int MAX_WAITING = 12;
    /** How many comments are remembered as asked for or seen translated. */
    static final int MAX_DONE = 5000;

    static final String ORIGINAL = "SHOW_ORIGINAL";
    static final String TRANSLATION = "SHOW_TRANSLATION";
    static final String RETRY = "RETRY_TRANSLATION";
    /**
     * A comment's states in their order, which is the number a build keeping the state as a boxed
     * number (459) gives each. The patch checks the build numbers them this way.
     */
    private static final String[] NUMBERED = {ORIGINAL, "LOADING", TRANSLATION, RETRY};

    /** The names of a feed caption's translation states that the line reads as a comment's. */
    static final String CAPTION_ORIGINAL = "Original";
    static final String CAPTION_TRANSLATED = "Translated";
    static final String CAPTION_PARTLY_TRANSLATED = "PartiallyTranslated";

    /** Between a comment's two IDs in its key: no ID holds it. */
    private static final String SEPARATOR = String.valueOf((char) 0);

    /** Instagram's side, the patch's bridges. A seam for tests. */
    interface Reads {
        Object comment(Object row);
        Object state(Object comment);
        String first(Object comment);
        String second(Object comment);
        String text(Object comment);
        int translate(Object row);
    }

    static final Reads NATIVE = new Reads() {
        @Override public Object comment(Object row) { return AutoTranslateNative.comment(row); }
        @Override public Object state(Object comment) { return AutoTranslateNative.state(comment); }
        @Override public String first(Object comment) { return AutoTranslateNative.first(comment); }
        @Override public String second(Object comment) { return AutoTranslateNative.second(comment); }
        @Override public String text(Object comment) { return AutoTranslateNative.text(comment); }
        @Override public int translate(Object row) { return AutoTranslateNative.translate(row); }
    };

    /** Whether a comment's text stays as written. Off the main thread. A seam for tests. */
    interface Languages {
        boolean leave(String text, String listed);
    }

    static volatile Reads reads = NATIVE;
    static volatile Languages languages = CaptionLanguage::writtenIn;

    /** A comment waiting to be asked for. */
    static final class Waiting {
        final String key;
        final WeakReference<Object> row;
        final String text;
        final long shownAt;

        Waiting(String key, Object row, String text, long shownAt) {
            this.key = key;
            this.row = new WeakReference<>(row);
            this.text = text;
            this.shownAt = shownAt;
        }
    }

    /**
     * The comments waiting, the one out, and the ones done with. Every method is called with the
     * line's own lock held. Times are {@link SystemClock#uptimeMillis}.
     */
    static final class Line {
        final LinkedHashMap<String, Waiting> waiting = new LinkedHashMap<>();
        final LinkedHashMap<String, Boolean> done = new LinkedHashMap<String, Boolean>(64, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                return size() > MAX_DONE;
            }
        };
        String out;
        long outAt;
        long lastAsk = Long.MIN_VALUE / 2;
        long lastAskBefore = Long.MIN_VALUE / 2;
        /** Whether a run of the line is scheduled or going. */
        boolean pumping;

        /**
         * Notes a comment shown with its [state]'s name. Answers whether the line may have something
         * new to do: a comment joined it, or the one out showed its answer.
         */
        boolean seen(String key, String state, Object row, String text, long now) {
            if (!ORIGINAL.equals(state)) {
                waiting.remove(key);
                done.put(key, Boolean.TRUE);
                if (key.equals(out) && (TRANSLATION.equals(state) || RETRY.equals(state))) {
                    out = null;
                    return true;
                }
                return false;
            }
            if (done.containsKey(key) || key.equals(out)) return false;
            boolean fresh = waiting.remove(key) == null;
            waiting.put(key, new Waiting(key, row, text, now));
            while (waiting.size() > MAX_WAITING) {
                Iterator<String> first = waiting.keySet().iterator();
                first.next();
                first.remove();
            }
            return fresh;
        }

        /**
         * The comment to ask for now, taken off the line and counted done, or null when none is due:
         * the line is empty, one is out, or the last ask was too recent.
         */
        Waiting next(long now) {
            dropStale(now);
            if (out != null && now - outAt < WAIT_MILLIS) return null;
            out = null;
            if (now - lastAsk < GAP_MILLIS) return null;
            Iterator<Waiting> first = waiting.values().iterator();
            if (!first.hasNext()) return null;
            Waiting next = first.next();
            first.remove();
            done.put(next.key, Boolean.TRUE);
            out = next.key;
            outAt = now;
            lastAskBefore = lastAsk;
            lastAsk = now;
            return next;
        }

        /** [key], taken by {@link #next}, wasn't asked for after all: the next one needn't wait. */
        void notAsked(String key) {
            if (!key.equals(out)) return;
            out = null;
            lastAsk = lastAskBefore;
        }

        /** How long from [now] until {@link #next} may answer something, or -1 when nothing waits. */
        long delay(long now) {
            dropStale(now);
            if (waiting.isEmpty()) return -1;
            long at = Math.max(lastAsk + GAP_MILLIS, out != null ? Math.min(outAt + WAIT_MILLIS, now + GAP_MILLIS) : now);
            return Math.max(0, at - now);
        }

        void clear() {
            waiting.clear();
            out = null;
        }

        private void dropStale(long now) {
            waiting.values().removeIf(entry -> now - entry.shownAt > STALE_MILLIS);
        }
    }

    static final Line LINE = new Line();

    private AutoTranslate() {
    }

    /**
     * Injected first in a comment row's or caption header's render, with the row, and first in the
     * composables of a comments sheet drawn with Compose, with the list item's actions (#920). Notes
     * the comment or caption when Instagram offers to translate it and starts the line when it's due.
     * Any thread. Never throws.
     */
    public static void shown(Object row) {
        try {
            HookStatus.invoked(FamilyNames.COMMENT_TRANSLATE);
            // Translate in a comment's menu finds its row here, with this switch on or off (#944).
            CommentTranslate.noted(row);
            if (!switchedOn()) return;
            Reads host = reads;
            Object comment = host.comment(row);
            if (comment == null) return;
            String name = nameOf(host.state(comment));
            if (name == null) return;
            String key = keyOf(host.first(comment), host.second(comment));
            if (key == null) return;
            String text = null;
            if (ORIGINAL.equals(name)) {
                synchronized (LINE) {
                    if (LINE.done.containsKey(key) || key.equals(LINE.out)) return;
                }
                text = host.text(comment);
            }
            long now = SystemClock.uptimeMillis();
            boolean start;
            synchronized (LINE) {
                start = LINE.seen(key, name, row, text, now) && !LINE.pumping;
                if (start) LINE.pumping = true;
            }
            if (start) Utils.runOnMainThread(AutoTranslate::pump);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_TRANSLATE, SHOWN, failure);
        }
    }

    /**
     * A state's name as the line reads it: a feed caption's Original, Translated and
     * PartiallyTranslated read as a comment's {@link #ORIGINAL} and {@link #TRANSLATION}, and
     * every other name as it is.
     */
    static String stateName(String name) {
        if (CAPTION_ORIGINAL.equals(name)) return ORIGINAL;
        if (CAPTION_TRANSLATED.equals(name) || CAPTION_PARTLY_TRANSLATED.equals(name)) return TRANSLATION;
        return name;
    }

    /**
     * The name the line reads for a state the bridges hand over: an enum's by {@link #stateName},
     * a boxed number's from its place in a comment's states. Null for null or anything else.
     */
    static String nameOf(Object state) {
        if (state instanceof Enum) return stateName(((Enum<?>) state).name());
        if (state instanceof Integer) {
            int number = (Integer) state;
            return number >= 0 && number < NUMBERED.length ? NUMBERED[number] : null;
        }
        return null;
    }

    /** A comment's key from the two IDs its tap hands over, or null without the first. */
    static String keyOf(String first, String second) {
        if (first == null || first.isEmpty()) return null;
        return second == null ? first : first + SEPARATOR + second;
    }

    /**
     * What the log says for a key: its hash, the same for one comment or caption every time. A
     * caption's key holds its text, which stays out of the log.
     */
    static String tag(String key) {
        return Integer.toHexString(key.hashCode());
    }

    /** One run of the line, on the main thread: asks for the next comment due, then comes back. */
    static void pump() {
        try {
            if (!switchedOn()) {
                synchronized (LINE) {
                    LINE.clear();
                    LINE.pumping = false;
                }
                return;
            }
            long now = SystemClock.uptimeMillis();
            Waiting next;
            synchronized (LINE) {
                next = LINE.next(now);
                if (next == null) {
                    long delay = LINE.delay(now);
                    if (delay < 0) {
                        LINE.pumping = false;
                        return;
                    }
                    Utils.runOnMainThreadDelayed(AutoTranslate::pump, delay);
                    return;
                }
            }
            Object row = next.row.get();
            String listed = Settings.AUTO_TRANSLATE_SKIP_LANGUAGES.get();
            if (row == null) {
                release(next, 0);
            } else if (listed == null || listed.trim().isEmpty() || next.text == null) {
                ask(next, row);
            } else {
                Waiting checked = next;
                boolean queued = Utils.runOnBackgroundThread(() -> {
                    boolean leave = false;
                    try {
                        leave = languages.leave(checked.text, listed);
                    } catch (Throwable failure) {
                        HookStatus.threw(FamilyNames.COMMENT_TRANSLATE, ASK, failure);
                    }
                    boolean kept = leave;
                    Utils.runOnMainThread(() -> afterLanguage(checked, kept));
                });
                if (!queued) release(next, GAP_MILLIS);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_TRANSLATE, ASK, failure);
            synchronized (LINE) {
                LINE.pumping = false;
            }
        }
    }

    private static void afterLanguage(Waiting next, boolean leave) {
        try {
            Object row = next.row.get();
            if (leave || row == null || !switchedOn()) {
                if (leave) {
                    HookStatus.counted(FamilyNames.COMMENT_TRANSLATE, COUNT_LEFT);
                    Logger.printDebug(() -> "Translate comments: left " + tag(next.key) + " in its language");
                }
                release(next, 0);
                return;
            }
            ask(next, row);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_TRANSLATE, ASK, failure);
            release(next, GAP_MILLIS);
        }
    }

    /** Asks for [next]'s translation through its row, on the main thread, then runs the line again. */
    private static void ask(Waiting next, Object row) {
        int asked = 0;
        try {
            asked = reads.translate(row);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_TRANSLATE, ASK, failure);
        }
        if (asked != 0) {
            HookStatus.counted(FamilyNames.COMMENT_TRANSLATE, COUNT_ASKED);
            Logger.printDebug(() -> "Translate comments: asked for " + tag(next.key));
            Utils.runOnMainThreadDelayed(AutoTranslate::pump, GAP_MILLIS);
        } else {
            HookStatus.counted(FamilyNames.COMMENT_TRANSLATE, COUNT_NOT_ASKED);
            release(next, 0);
        }
    }

    /** [next] wasn't asked for: frees the line and runs it again after [delay]. */
    private static void release(Waiting next, long delay) {
        synchronized (LINE) {
            LINE.notAsked(next.key);
        }
        Utils.runOnMainThreadDelayed(AutoTranslate::pump, delay);
    }

    private static boolean switchedOn() {
        return Utils.settingsReady() && Settings.AUTO_TRANSLATE_COMMENTS.get();
    }

    /** Empties the line and forgets every comment. For tests. */
    static void resetForTests() {
        synchronized (LINE) {
            LINE.clear();
            LINE.done.clear();
            LINE.lastAsk = Long.MIN_VALUE / 2;
            LINE.lastAskBefore = Long.MIN_VALUE / 2;
            LINE.pumping = false;
        }
        reads = NATIVE;
        languages = CaptionLanguage::writtenIn;
    }
}
