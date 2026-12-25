/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Sort comments by likes (#994): the loaded threads go in order of likes, pinned first, replies under their comment. */
public class CommentSortTest {
    /** A comment as the fake reader sees it. */
    private static final class Comment {
        final String pk;
        final Integer likes;
        final Boolean pinned;
        final String parent;

        Comment(String pk, Integer likes, Boolean pinned, String parent) {
            this.pk = pk;
            this.likes = likes;
            this.pinned = pinned;
            this.parent = parent;
        }
    }

    /** A row of the list, keyed as Instagram keys it. */
    private static final class Row {
        final String key;

        Row(String key) {
            this.key = key;
        }

        @Override public String toString() {
            return key;
        }
    }

    private static final CommentSort.Reader READER = new CommentSort.Reader() {
        public String pk(Object comment) { return comment instanceof Comment ? ((Comment) comment).pk : null; }
        public Integer likes(Object comment) { return ((Comment) comment).likes; }
        public Boolean pinned(Object comment) { return ((Comment) comment).pinned; }
        public String parent(Object comment) { return ((Comment) comment).parent; }
        public String key(Object row) { return row instanceof Row ? ((Row) row).key : null; }
    };

    private final Map<String, Row> rows = new HashMap<>();

    @Before @After public void reset() {
        CommentSort.resetForTests();
    }

    private void comment(String pk, int likes) {
        CommentSort.remember(new Comment(pk, likes, false, null), READER);
    }

    private Row row(String key) {
        return rows.computeIfAbsent(key, Row::new);
    }

    private List<Object> list(String... keys) {
        List<Object> list = new ArrayList<>();
        for (String key : keys) list.add(row(key));
        return list;
    }

    private static String keys(List<?> rows) {
        StringBuilder text = new StringBuilder();
        for (Object row : rows) text.append(text.length() == 0 ? "" : " ").append(row);
        return text.toString();
    }

    @Test public void theMostLikedComeFirst() {
        comment("1", 3);
        comment("2", 40);
        comment("3", 0);
        comment("4", 12);
        assertEquals("2 4 1 3", keys(CommentSort.sorted(list("1", "2", "3", "4"), READER)));
    }

    @Test public void pinnedCommentsStayAheadOfMoreLikedOnes() {
        CommentSort.remember(new Comment("p", 1, true, null), READER);
        comment("a", 500);
        comment("b", 2);
        assertEquals("p a b", keys(CommentSort.sorted(list("a", "p", "b"), READER)));
    }

    @Test public void repliesAndTheirViewRepliesLineGoWithTheirComment() {
        comment("1", 1);
        comment("2", 9);
        CommentSort.remember(new Comment("1r", 100, false, "1"), READER);
        CommentSort.remember(new Comment("2r", 0, false, "2"), READER);
        List<?> sorted = CommentSort.sorted(list("1", "1r", "1_A02_cursor", "2", "2r", "2_A03_"), READER);
        assertEquals("2 2r 2_A03_ 1 1r 1_A02_cursor", keys(sorted));
    }

    @Test public void otherRowsStayPutAndThreadsSortOnEachSideOfThem() {
        comment("1", 1);
        comment("2", 9);
        comment("3", 5);
        comment("4", 50);
        List<?> sorted = CommentSort.sorted(list("caption", "1", "2", "header", "3", "4", "loading"), READER);
        assertEquals("caption 2 1 header 4 3 loading", keys(sorted));
    }

    @Test public void equalLikesKeepInstagramsOrder() {
        comment("1", 4);
        comment("2", 4);
        comment("3", 7);
        comment("4", 4);
        assertEquals("3 1 2 4", keys(CommentSort.sorted(list("1", "2", "3", "4"), READER)));
    }

    @Test public void anUnknownRowSuchAsOneJustPostedStaysWhereItIs() {
        comment("1", 1);
        comment("2", 9);
        assertEquals("pending 2 1", keys(CommentSort.sorted(list("pending", "1", "2"), READER)));
    }

    @Test public void aListAlreadyInOrderComesBackItself() {
        comment("1", 9);
        comment("2", 1);
        List<Object> list = list("caption", "1", "2");
        assertSame(list, CommentSort.sorted(list, READER));
    }

    @Test public void aReplyWhoseCommentIsntOpenStaysPut() {
        comment("1", 1);
        comment("2", 9);
        CommentSort.remember(new Comment("x", 0, false, "elsewhere"), READER);
        assertEquals("1 x 2", keys(CommentSort.sorted(list("1", "x", "2"), READER)));
    }

    @Test public void missingLikesCountAsNone() {
        CommentSort.remember(new Comment("1", null, null, ""), READER);
        comment("2", 1);
        assertEquals("2 1", keys(CommentSort.sorted(list("1", "2"), READER)));
    }

    @Test public void commentsWithoutAnIdAreNotKept() {
        CommentSort.remember(new Comment("", 5, false, null), READER);
        CommentSort.remember(new Comment(null, 5, false, null), READER);
        assertEquals(0, CommentSort.keptForTests());
    }

    @Test public void onlyTheNewestFactsAreKept() {
        for (int i = 0; i < CommentSort.KEPT + 10; i++) comment("c" + i, i);
        assertEquals(CommentSort.KEPT, CommentSort.keptForTests());
        List<Object> list = new ArrayList<>(Arrays.asList(row("c0"), row("c" + (CommentSort.KEPT + 9))));
        assertEquals("c0 c" + (CommentSort.KEPT + 9), keys(CommentSort.sorted(list, READER)));
    }
}
