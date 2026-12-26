/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import android.app.Activity;
import android.graphics.Color;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;

/**
 * Giveaway odds (#1053): your comments among the ones loaded, replies left out, and the line saying
 * so with the post's count when Instagram keeps it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class CommentOddsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final String ME = "1001";

    /** A comment as the fake reader sees it. */
    private static final class Comment {
        final String pk;
        final String parent;
        final String author;
        final String post;

        Comment(String pk, String parent, String author, String post) {
            this.pk = pk;
            this.parent = parent;
            this.author = author;
            this.post = post;
        }
    }

    /** A row of the list, keyed by its comment's id as Instagram keys it. */
    private static final class Row {
        final String key;

        Row(String key) {
            this.key = key;
        }
    }

    private static final CommentOdds.Reader READER = new CommentOdds.Reader() {
        public String pk(Object comment) { return comment instanceof Comment ? ((Comment) comment).pk : null; }
        public String parent(Object comment) { return ((Comment) comment).parent; }
        public String author(Object comment) { return ((Comment) comment).author; }
        public String post(Object comment) { return ((Comment) comment).post; }
        public String key(Object row) { return row instanceof Row ? ((Row) row).key : null; }
    };

    private final Map<String, Row> rows = new HashMap<>();

    @Before @After public void reset() {
        CommentOdds.resetForTests();
    }

    private void comment(String pk, String author) {
        CommentOdds.remember(new Comment(pk, null, author, "77_9"), READER);
    }

    private void reply(String pk, String parent, String author) {
        CommentOdds.remember(new Comment(pk, parent, author, "77_9"), READER);
    }

    private List<Object> list(String... keys) {
        List<Object> list = new ArrayList<>();
        for (String key : keys) list.add(rows.computeIfAbsent(key, Row::new));
        return list;
    }

    @Test
    public void repliesAreNotEntriesYoursIncluded() {
        comment("1", ME);
        comment("2", "2002");
        comment("3", "3003");
        reply("4", "2", ME);
        reply("5", "1", "2002");
        CommentOdds.Counted counted = CommentOdds.count(list("1", "4", "5", "2", "3"), READER);
        assertEquals(3, counted.tally.loaded);
        assertEquals(1, counted.tally.mine(ME));
        assertEquals("the post, without its owner", "77", counted.post);
    }

    @Test
    public void aCommentWhoseParentIsItselfIsNotAReply() {
        CommentOdds.remember(new Comment("8", "8", ME, "77"), READER);
        CommentOdds.Counted counted = CommentOdds.count(list("8"), READER);
        assertEquals(1, counted.tally.loaded);
        assertEquals(1, counted.tally.mine(ME));
    }

    @Test
    public void eachCommentCountsOnceAndRowsWithoutOneAreSkipped() {
        comment("1", ME);
        comment("2", "2002");
        List<Object> list = list("1", "1", "2", "header");
        list.add(null);
        list.add("not a row");
        CommentOdds.Counted counted = CommentOdds.count(list, READER);
        assertEquals(2, counted.tally.loaded);
        assertEquals(1, counted.tally.mine(ME));
    }

    @Test
    public void aCommentWhoseWriterCantBeReadCountsAsSomeoneElses() {
        comment("1", null);
        comment("2", "");
        comment("3", ME);
        CommentOdds.Tally tally = CommentOdds.count(list("1", "2", "3"), READER).tally;
        assertEquals(3, tally.loaded);
        assertEquals(1, tally.mine(ME));
        assertEquals("an unreadable account has none", 0, tally.mine(null));
        assertEquals(0, tally.mine(""));
    }

    @Test
    public void noneLoaded() {
        CommentOdds.Counted counted = CommentOdds.count(new ArrayList<>(), READER);
        assertEquals(0, counted.tally.loaded);
        assertEquals(0, counted.tally.mine(ME));
        assertNull(counted.post);
        assertEquals("No comments loaded yet.", CommentOdds.text(0, 0, null, Locale.US));
        assertEquals("No comments loaded yet. Comments on the post: 12.", CommentOdds.text(0, 0, 12, Locale.US));
    }

    @Test
    public void theLineWithThePostsCountUnknownAndKnown() {
        assertEquals("Your comments: 1 of the 4 loaded (25%).", CommentOdds.text(1, 4, null, Locale.US));
        assertEquals("Your comments: 3 of the 120 loaded (2.5%). Comments on the post: 4,512.",
                CommentOdds.text(3, 120, 4512, Locale.US));
        assertEquals("Your comments: 0 of the 7 loaded (0%). Comments on the post: 0.", CommentOdds.text(0, 7, 0, Locale.US));
        assertEquals("a count Instagram doesn't have", "Your comments: 2 of the 2 loaded (100%).", CommentOdds.text(2, 2, -1, Locale.US));
        assertEquals("33.3%", CommentOdds.share(1, 3, Locale.US));
        assertEquals("0%", CommentOdds.share(0, 0, Locale.US));
    }

    @Test
    public void aTallyIsKeptForItsPostAndAnEmptyListDoesntWipeIt() {
        comment("1", ME);
        comment("2", "2002");
        assertEquals("77", CommentOdds.keep(CommentOdds.count(list("1", "2"), READER), null));
        assertEquals(2, CommentOdds.tallyFor("77").loaded);
        // A sheet starts with an empty list before its first page: it says no post, so the showing one is used.
        assertEquals("77", CommentOdds.keep(CommentOdds.count(new ArrayList<>(), READER), "77"));
        assertEquals("the empty list left the count", 2, CommentOdds.tallyFor("77").loaded);
        assertEquals("88", CommentOdds.keep(CommentOdds.count(new ArrayList<>(), READER), "88"));
        assertEquals("a first empty list is kept", 0, CommentOdds.tallyFor("88").loaded);
        assertNull("no post to keep it for", CommentOdds.keep(CommentOdds.count(new ArrayList<>(), READER), null));
        comment("3", ME);
        CommentOdds.keep(CommentOdds.count(list("1", "2", "3"), READER), null);
        assertEquals("more loaded take its place", 2, CommentOdds.tallyFor("77").mine(ME));
    }

    @Test
    public void aPostsIdLosesItsOwner() {
        assertEquals("123", CommentOdds.postId("123_456"));
        assertEquals("123", CommentOdds.postId("123"));
        assertNull(CommentOdds.postId("_456"));
        assertNull(CommentOdds.postId(""));
        assertNull(CommentOdds.postId(null));
    }

    @Test
    public void theLineFollowsItsPostsTally() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            // Sheet holds the line through a WeakReference, so the test keeps its own.
            TextView line = new TextView(controller.get());
            CommentOdds.Sheet sheet = new CommentOdds.Sheet(line, "77", ME, 4512);
            CommentOdds.show(sheet);
            assertEquals(View.VISIBLE, line.getVisibility());
            assertEquals("No comments loaded yet. Comments on the post: 4,512.", line.getText().toString());

            comment("1", ME);
            comment("2", "2002");
            reply("3", "1", ME);
            CommentOdds.keep(CommentOdds.count(list("1", "3", "2"), READER), "77");
            CommentOdds.show(sheet);
            assertEquals("Your comments: 1 of the 2 loaded (50%). Comments on the post: 4,512.", line.getText().toString());

            CommentOdds.Sheet unknown = new CommentOdds.Sheet(line, "77", null, 4512);
            CommentOdds.show(unknown);
            assertEquals("no line without the signed-in account", View.GONE, line.getVisibility());
        }
    }

    @Test
    public void aScreensLineIsForItsPostAndHiddenWithoutTheAccount() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            CommentPlaceTest.Screen screen = new CommentPlaceTest.Screen("55_66", null);
            TextView line = CommentOdds.line(controller.get(), screen, Color.WHITE);
            assertEquals(CommentOdds.TAG, line.getTag());
            CommentOdds.Sheet sheet = CommentOdds.sheetForTests();
            assertEquals("55", sheet.post);
            assertSame(line, sheet.line.get());
            // The extension's stubs answer null here, as an unpatched build's would.
            assertNull(sheet.viewer);
            assertNull(sheet.total);
            assertEquals(View.GONE, line.getVisibility());
        }
    }

    @Test
    public void theLineGoesUnderTheBoxOrAlone() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            CommentPlaceTest.Screen screen = new CommentPlaceTest.Screen("55", null);
            View list = new View(activity);
            LinearLayout both = (LinearLayout) CommentSearch.header(activity, list, true, screen);
            assertEquals(CommentSearch.TAG, both.getTag());
            assertEquals(2, both.getChildCount());
            assertNull("the box gives its mark to the column", both.getChildAt(0).getTag());
            assertEquals(CommentOdds.TAG, both.getChildAt(1).getTag());

            LinearLayout alone = (LinearLayout) CommentSearch.header(activity, list, false, screen);
            assertEquals(CommentSearch.TAG, alone.getTag());
            assertEquals(1, alone.getChildCount());
            assertEquals(CommentOdds.TAG, alone.getChildAt(0).getTag());

            assertEquals("the box alone, as before", CommentSearch.TAG, CommentSearch.header(activity, list, true, null).getTag());
            assertNull("nothing on", CommentSearch.header(activity, list, false, null));
        }
    }

    @Test
    public void theHooksNeverThrowOnWhatTheyCantRead() {
        Settings.COMMENT_GIVEAWAY_ODDS.save(true);
        try {
            CommentOdds.comment(new Object());
            CommentOdds.comment(null);
            CommentOdds.rows(Arrays.asList(new Object(), null));
            CommentOdds.rows(null);
            CommentSort.comment(new Object());
            CommentSort.rows(Arrays.asList(new Object(), new Object()));
        } finally {
            Settings.COMMENT_GIVEAWAY_ODDS.save(false);
        }
    }

    @Test
    public void theSwitchStartsOff() {
        assertEquals(Boolean.FALSE, Settings.COMMENT_GIVEAWAY_ODDS.defaultValue);
    }
}
