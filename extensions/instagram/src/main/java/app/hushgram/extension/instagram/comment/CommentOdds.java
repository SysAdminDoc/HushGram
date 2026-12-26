/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import android.content.Context;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.text.NumberFormat;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Giveaway odds (#1053). In a giveaway where each comment is one entry, your chance is roughly your
 * share of the comments. With the switch on, a line under a post's comments search box says how many
 * of the comments the sheet has loaded are yours, out of how many, and what share that is, and how
 * many comments Instagram counts on the post: "Your comments: 3 of the 120 loaded (2.5%). Comments
 * on the post: 4,512." Scrolling loads more comments, and the line follows.
 *
 * <p>Nothing is fetched for it and nothing is paged through. The comments are the ones Instagram
 * hands {@link CommentSort#comment} as it makes their rows, kept by id with who wrote each, whether
 * it's a reply and the post it's on. Each time the sheet's list of rows changes,
 * {@link CommentSort#rows} hands it here and the comments in it are added up for their post. The
 * post's own count is what the post Instagram already keeps for the sheet's session says, and is
 * left out when Instagram keeps no such post.
 *
 * <p>Replies don't count as entries: only comments made on the post itself are counted, yours and
 * everyone's, so opening a thread of replies doesn't move the share. A comment whose writer can't be
 * read counts as someone else's. Instagram's count for the post takes in replies, which the line
 * passes on as it is. No hook here throws.
 */
public final class CommentOdds {
    static final String HOOK = "comment odds";
    static final String COUNT_SHOWN = "comment odds lines shown";

    /** Marks the line, so a screen whose view is made again finds its line again. */
    static final String TAG = "hushgram_comment_odds";

    /** How many comments' facts are kept, the oldest read first going when there are more. */
    static final int KEPT = 20000;

    /** How many posts' tallies are kept. */
    static final int POSTS = 8;

    private CommentOdds() {}

    /** What the odds read off Instagram's objects. */
    interface Reader {
        @Nullable String pk(Object comment);

        @Nullable String parent(Object comment);

        @Nullable String author(Object comment);

        @Nullable String post(Object comment);

        @Nullable String key(Object row);
    }

    private static final Reader NATIVE = new Reader() {
        public String pk(Object comment) { return CommentSortNative.pk(comment); }
        public String parent(Object comment) { return CommentSortNative.parent(comment); }
        public String author(Object comment) { return CommentOddsNative.author(comment); }
        public String post(Object comment) { return CommentOddsNative.post(comment); }
        public String key(Object row) { return CommentSortNative.key(row); }
    };

    /** What the odds know of one comment. */
    static final class Facts {
        @Nullable final String author;
        final boolean reply;
        @Nullable final String post;

        Facts(@Nullable String author, boolean reply, @Nullable String post) {
            this.author = author;
            this.reply = reply;
            this.post = post;
        }
    }

    /** One post's loaded comments added up, replies left out: how many, and how many each account wrote. */
    static final class Tally {
        final int loaded;
        private final Map<String, Integer> byAuthor;

        Tally(int loaded, Map<String, Integer> byAuthor) {
            this.loaded = loaded;
            this.byAuthor = byAuthor;
        }

        /** How many of the comments [viewer] wrote; none for an account that can't be read. */
        int mine(@Nullable String viewer) {
            Integer count = viewer == null || viewer.isEmpty() ? null : byAuthor.get(viewer);
            return count == null ? 0 : count;
        }
    }

    /** A tally and the post it's for, null when the rows didn't say. */
    static final class Counted {
        @Nullable final String post;
        final Tally tally;

        Counted(@Nullable String post, Tally tally) {
            this.post = post;
            this.tally = tally;
        }
    }

    /** The comments sheet showing: its line, its post's id, the signed-in account and the post's count. */
    static final class Sheet {
        final WeakReference<TextView> line;
        final String post;
        @Nullable final String viewer;
        @Nullable final Integer total;

        Sheet(TextView line, String post, @Nullable String viewer, @Nullable Integer total) {
            this.line = new WeakReference<>(line);
            this.post = post;
            this.viewer = viewer;
            this.total = total;
        }
    }

    private static final Map<String, Facts> FACTS = new LinkedHashMap<String, Facts>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Facts> eldest) {
            return size() > KEPT;
        }
    };

    private static final Map<String, Tally> TALLIES = new LinkedHashMap<String, Tally>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Tally> eldest) {
            return size() > POSTS;
        }
    };

    @Nullable
    private static volatile Sheet sheet;

    /** Whether the switch is on and HushGram isn't paused. Never throws. */
    static boolean on() {
        try {
            return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.COMMENT_GIVEAWAY_ODDS.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_SEARCH, HOOK, failure);
            return false;
        }
    }

    /** Handed each comment as Instagram makes its row, through {@link CommentSort#comment}. Never throws. */
    static void comment(Object comment) {
        try {
            if (comment != null && on()) remember(comment, NATIVE);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_SEARCH, HOOK, failure);
        }
    }

    /** Handed a comments sheet's rows before the sheet keeps them, through {@link CommentSort#rows}. Never throws. */
    static void rows(List<?> rows) {
        try {
            if (rows == null || !on()) return;
            Sheet showing = sheet;
            String post = keep(count(rows, NATIVE), showing == null ? null : showing.post);
            if (showing != null && showing.post.equals(post)) Utils.runOnMainThread(() -> show(showing));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_SEARCH, HOOK, failure);
        }
    }

    static void remember(Object comment, Reader reader) {
        String pk = reader.pk(comment);
        if (pk == null || pk.isEmpty()) return;
        String parent = reader.parent(comment);
        boolean reply = parent != null && !parent.isEmpty() && !parent.equals(pk);
        Facts facts = new Facts(reader.author(comment), reply, postId(reader.post(comment)));
        synchronized (FACTS) {
            FACTS.put(pk, facts);
        }
    }

    /**
     * Adds up the comments among [rows]: each comment's row once, replies left out. The post is the
     * one the first counted comment says it's on.
     */
    static Counted count(List<?> rows, Reader reader) {
        Set<String> seen = new HashSet<>();
        Map<String, Integer> byAuthor = new HashMap<>();
        String post = null;
        int loaded = 0;
        for (Object row : rows) {
            String key = row == null ? null : reader.key(row);
            if (key == null || !seen.add(key)) continue;
            Facts facts = factsOf(key);
            if (facts == null || facts.reply) continue;
            loaded++;
            if (post == null) post = facts.post;
            if (facts.author != null && !facts.author.isEmpty()) {
                Integer before = byAuthor.get(facts.author);
                byAuthor.put(facts.author, before == null ? 1 : before + 1);
            }
        }
        return new Counted(post, new Tally(loaded, byAuthor));
    }

    /**
     * Keeps [counted] for its post, or for [showing], the post of the sheet showing, when its rows
     * didn't say. A list with no comments in it doesn't take the place of one that had some: a sheet
     * starts with an empty list before its first page comes. Answers the post it was kept for.
     */
    @Nullable
    static String keep(Counted counted, @Nullable String showing) {
        String post = counted.post != null ? counted.post : showing;
        if (post == null) return null;
        synchronized (TALLIES) {
            Tally before = TALLIES.get(post);
            if (counted.tally.loaded > 0 || before == null) TALLIES.put(post, counted.tally);
        }
        return post;
    }

    @Nullable
    static Tally tallyFor(String post) {
        synchronized (TALLIES) {
            return TALLIES.get(post);
        }
    }

    /**
     * The line for the comments [screen], hidden until it has something to say. The screen's
     * arguments name its post, its session the signed-in account and, when Instagram keeps the
     * post, how many comments the post has.
     */
    static TextView line(Context context, Object screen, int ink) {
        TextView line = new TextView(context);
        line.setTag(TAG);
        line.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        line.setTextColor(CommentSearch.withAlpha(ink, 0xA6));
        line.setPadding(dp(context, 16), dp(context, 2), dp(context, 16), dp(context, 6));
        line.setVisibility(View.GONE);
        attach(line, screen);
        return line;
    }

    /** Makes [line] the one the counts go to, for [screen]'s post. Never throws. */
    static void attach(TextView line, Object screen) {
        try {
            Bundle arguments = CommentPlace.arguments(screen);
            String media = arguments == null ? null : arguments.getString(CommentPlace.MEDIA_ID);
            String post = postId(media);
            if (post == null) {
                line.setVisibility(View.GONE);
                return;
            }
            Sheet showing = new Sheet(line, post, CommentOddsNative.viewer(screen), CommentOddsNative.comments(screen, media));
            sheet = showing;
            show(showing);
            HookStatus.counted(FamilyNames.COMMENT_SEARCH, COUNT_SHOWN);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_SEARCH, HOOK, failure);
        }
    }

    /** Writes [showing]'s line from its post's tally; hidden when the signed-in account can't be read. */
    static void show(Sheet showing) {
        TextView line = showing.line.get();
        if (line == null) return;
        if (showing.viewer == null || showing.viewer.isEmpty()) {
            line.setVisibility(View.GONE);
            return;
        }
        Tally tally = tallyFor(showing.post);
        line.setText(text(tally == null ? 0 : tally.mine(showing.viewer), tally == null ? 0 : tally.loaded, showing.total,
                L10n.locale(line.getContext())));
        line.setVisibility(View.VISIBLE);
    }

    /**
     * The line: your [mine] comments of the [loaded] comments loaded and their share, then the
     * post's [total] when it's known. Numbers are written the way [locale] writes them.
     */
    static String text(int mine, int loaded, @Nullable Integer total, Locale locale) {
        NumberFormat number = NumberFormat.getIntegerInstance(locale);
        StringBuilder line = new StringBuilder();
        if (loaded <= 0) {
            line.append(L10n.t("No comments loaded yet."));
        } else {
            line.append(L10n.f("Your comments: %1$s of the %2$s loaded (%3$s).",
                    number.format(mine), number.format(loaded), share(mine, loaded, locale)));
        }
        if (total != null && total >= 0) {
            line.append(' ').append(L10n.f("Comments on the post: %1$s.", number.format(total)));
        }
        return line.toString();
    }

    /** [mine] out of [loaded] as a percentage, to a tenth at most. */
    static String share(int mine, int loaded, Locale locale) {
        NumberFormat percent = NumberFormat.getPercentInstance(locale);
        percent.setMaximumFractionDigits(1);
        return percent.format(loaded <= 0 ? 0d : mine / (double) loaded);
    }

    /** A post's id without the owner's id Instagram sometimes puts after it, as comments say it. */
    @Nullable
    static String postId(@Nullable String id) {
        if (id == null || id.isEmpty()) return null;
        int owner = id.indexOf('_');
        return owner > 0 ? id.substring(0, owner) : owner == 0 ? null : id;
    }

    @Nullable
    private static Facts factsOf(String key) {
        synchronized (FACTS) {
            return FACTS.get(key);
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static void resetForTests() {
        synchronized (FACTS) {
            FACTS.clear();
        }
        synchronized (TALLIES) {
            TALLIES.clear();
        }
        sheet = null;
    }

    @Nullable
    static Sheet sheetForTests() {
        return sheet;
    }
}
