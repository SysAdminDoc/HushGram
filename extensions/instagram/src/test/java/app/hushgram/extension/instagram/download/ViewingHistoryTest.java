/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

import app.hushgram.extension.instagram.download.ViewingHistory.Kind;
import app.hushgram.extension.instagram.settings.ClearedFiles;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;

/**
 * The viewing history (#228): off until switched on, newest first, no repeats within a minute,
 * about 500 rows, kept in one file on the phone, and cleared on request.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class ViewingHistoryTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private Context context;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        ViewingHistory.forgetForTests();
        ViewingHistory.clear(context);
    }

    @After public void tearDown() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        Settings.VIEWING_HISTORY.resetToDefault();
        Settings.VIEWING_HISTORY_DAYS.resetToDefault();
        ViewingHistory.clear(context);
        ViewingHistory.forgetForTests();
    }

    @Test public void itIsOffUntilSwitchedOnAndRecordsNothingMeanwhile() {
        assertFalse(Settings.VIEWING_HISTORY.get());
        assertFalse(ViewingHistory.on());
        ViewingHistory.profile(new Object());
        ViewingHistory.post(new Object());
        ViewingHistory.reel(new Object());
        ViewingHistory.story(new Object());
        assertEquals(0, ViewingHistory.count(context));
        Settings.VIEWING_HISTORY.save(true);
        assertTrue(ViewingHistory.on());
        Settings.VIEWING_HISTORY.save(false);
        assertFalse(ViewingHistory.on());
    }

    @Test public void rowsComeNewestFirstAndTheSameThingWithinAMinuteIsOneRow() {
        ViewingHistory.add(context, Kind.POST, "1_9", "ann", 1_000L);
        ViewingHistory.add(context, Kind.REEL, "2_9", "bob", 2_000L);
        ViewingHistory.add(context, Kind.REEL, "2_9", "bob", 3_000L);
        List<ViewingHistory.Row> rows = ViewingHistory.entries(context);
        assertEquals(2, rows.size());
        assertEquals("2_9", rows.get(0).id);
        assertEquals(Kind.REEL, rows.get(0).kind);
        assertEquals("1_9", rows.get(1).id);
    }

    @Test public void theSameThingSeenMuchLaterMovesUpInsteadOfRepeating() {
        ViewingHistory.add(context, Kind.STORY, "5_1", "cy", 1_000L);
        ViewingHistory.add(context, Kind.PROFILE, "dee", "dee", 2_000L);
        ViewingHistory.add(context, Kind.STORY, "5_1", "cy", 2_000L + 5 * 60_000L);
        List<ViewingHistory.Row> rows = ViewingHistory.entries(context);
        assertEquals(2, rows.size());
        assertEquals("5_1", rows.get(0).id);
        assertEquals("dee", rows.get(1).id);
    }

    /**
     * Undo on Clear viewing history puts every row and its kept picture back; once it's dropped by a
     * leave, or Instagram stopped before either, the clear is final.
     */
    @Test public void aClearKeptForUndoComesBackWholeOrGoesForGood() throws Exception {
        ViewingHistory.add(context, Kind.POST, "1_9", "ann", 1_000L);
        ViewingHistory.add(context, Kind.REEL, "2_9", "bob", 2_000L);
        File picture = ViewingHistory.pictureFile(context, ViewingHistory.entries(context).get(0));
        assertTrue(picture.getParentFile().mkdirs() || picture.getParentFile().isDirectory());
        Files.write(picture.toPath(), new byte[]{1, 2, 3});
        File aside = new File(ViewingHistory.pictures(context).getParentFile(), ViewingHistory.pictures(context).getName() + ".cleared");

        ClearedFiles held = ViewingHistory.clearForUndo(context);
        assertNotNull(held);
        Utils.awaitBackgroundTasksForTests();
        assertEquals(0, ViewingHistory.count(context));
        assertFalse(picture.exists());
        assertTrue(ViewingHistory.putBack(context, held));
        List<ViewingHistory.Row> rows = ViewingHistory.entries(context);
        assertEquals(2, rows.size());
        assertEquals("2_9", rows.get(0).id);
        assertEquals("1_9", rows.get(1).id);
        assertTrue("its picture came back", picture.isFile());
        assertFalse(aside.exists());
        assertFalse("an Undo is used once", ViewingHistory.putBack(context, held));
        ViewingHistory.forgetForTests();
        assertEquals("back on disk too", 2, ViewingHistory.count(context));

        // Clear, then leave the page.
        held = ViewingHistory.clearForUndo(context);
        assertNotNull(held);
        assertTrue(aside.isDirectory());
        held.drop();
        assertFalse(ViewingHistory.putBack(context, held));
        assertEquals(0, ViewingHistory.count(context));
        assertFalse(picture.exists());
        assertFalse(aside.exists());

        // What a run that stopped before Undo or a leave set aside goes at the next start.
        assertTrue(aside.mkdirs());
        Files.write(new File(aside, picture.getName()).toPath(), new byte[]{1});
        ViewingHistory.forgetForTests();
        assertEquals(0, ViewingHistory.count(context));
        assertFalse(aside.exists());
    }

    @Test public void thePostAndTheReelWithTheSameIdAreDifferentRows() {
        ViewingHistory.add(context, Kind.POST, "7_7", "eve", 1_000L);
        ViewingHistory.add(context, Kind.REEL, "7_7", "eve", 1_500L);
        assertEquals(2, ViewingHistory.count(context));
    }

    @Test public void onlyTheNewestFiveHundredAreKept() {
        for (int i = 0; i < ViewingHistory.MAX_ENTRIES + 25; i++) {
            ViewingHistory.add(context, Kind.POST, i + "_1", "ann", 1_000L * (i + 1));
        }
        List<ViewingHistory.Row> rows = ViewingHistory.entries(context);
        assertEquals(ViewingHistory.MAX_ENTRIES, rows.size());
        assertEquals((ViewingHistory.MAX_ENTRIES + 24) + "_1", rows.get(0).id);
        assertEquals("25_1", rows.get(rows.size() - 1).id);
    }

    /**
     * #228: under Keep history for's days, a row goes once it's older than them, on an add or a read,
     * the file and its picture with it, and more than 500 stay.
     */
    @Test public void aTimeLimitDropsWhatsOlderAndKeepsMoreThanFiveHundred() throws Exception {
        Settings.VIEWING_HISTORY_DAYS.save(7);
        long now = 100 * ViewingHistory.DAY;
        ViewingHistory.add(context, Kind.POST, "old_1", "ann", now - 8 * ViewingHistory.DAY);
        ViewingHistory.add(context, Kind.STORY, "edge_1", "ann", now - 7 * ViewingHistory.DAY + 5_000L);
        Utils.awaitBackgroundTasksForTests();
        File picture = ViewingHistory.pictureFile(context, ViewingHistory.entries(context, now - ViewingHistory.DAY).get(1));
        assertEquals("old_1", picture.getName().replace("post-", "").replace(".jpg", ""));
        assertTrue(picture.getParentFile().isDirectory() || picture.getParentFile().mkdirs());
        java.nio.file.Files.write(picture.toPath(), new byte[]{1});
        for (int i = 0; i < ViewingHistory.MAX_ENTRIES + 100; i++) {
            ViewingHistory.add(context, Kind.REEL, i + "_1", "bob", now - 4_000L + i);
        }
        List<ViewingHistory.Row> rows = ViewingHistory.entries(context, now);
        assertEquals("more than 500 stay under a time limit", ViewingHistory.MAX_ENTRIES + 101, rows.size());
        assertEquals((ViewingHistory.MAX_ENTRIES + 99) + "_1", rows.get(0).id);
        assertEquals("edge_1", rows.get(rows.size() - 1).id);
        for (ViewingHistory.Row row : rows) assertFalse("older than 7 days goes", row.id.equals("old_1"));
        Utils.awaitBackgroundTasksForTests();
        assertFalse("its picture goes with it", picture.exists());

        List<ViewingHistory.Row> later = ViewingHistory.entries(context, now + 6_000L);
        assertEquals("a read alone ages the list", ViewingHistory.MAX_ENTRIES + 100, later.size());
        assertEquals("0_1", later.get(later.size() - 1).id);
        Utils.awaitBackgroundTasksForTests();
        ViewingHistory.forgetForTests();
        assertEquals("the file was written without it", ViewingHistory.MAX_ENTRIES + 100,
                ViewingHistory.entries(context, now + 6_000L).size());

        Settings.VIEWING_HISTORY_DAYS.save(0);
        List<ViewingHistory.Row> back = ViewingHistory.entries(context, now + 6_000L);
        assertEquals("back on the newest 500", ViewingHistory.MAX_ENTRIES, back.size());
        assertEquals((ViewingHistory.MAX_ENTRIES + 99) + "_1", back.get(0).id);
    }

    /** #228: under a time limit at most 2000 stay, the oldest going first, and the file reads back that many. */
    @Test public void aTimeLimitStillKeepsAtMostTheCeiling() throws Exception {
        Settings.VIEWING_HISTORY_DAYS.save(30);
        long now = 100 * ViewingHistory.DAY;
        File file = new File(new File(context.getFilesDir(), "hushgram-viewing"), "history.tsv");
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
        StringBuilder text = new StringBuilder();
        for (int i = ViewingHistory.CEILING + 50; i > 0; i--) {
            text.append(now - 60_000L * (ViewingHistory.CEILING + 60 - i)).append("\tPOST\t").append(i).append("_9\tann\t\n");
        }
        java.nio.file.Files.write(file.toPath(), text.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ViewingHistory.forgetForTests();
        List<ViewingHistory.Row> read = ViewingHistory.entries(context, now);
        assertEquals(ViewingHistory.CEILING, read.size());
        assertEquals((ViewingHistory.CEILING + 50) + "_9", read.get(0).id);

        ViewingHistory.add(context, Kind.REEL, "new_9", "bob", now);
        List<ViewingHistory.Row> rows = ViewingHistory.entries(context, now);
        assertEquals(ViewingHistory.CEILING, rows.size());
        assertEquals("new_9", rows.get(0).id);
        assertEquals("the oldest went", "52_9", rows.get(rows.size() - 1).id);
    }

    /** #228: Newest 1,000 keeps that many whatever their age, and a count past the ceiling keeps the ceiling. */
    @Test public void aCountInsteadOfDaysKeepsThatManyOfTheNewest() throws Exception {
        Settings.VIEWING_HISTORY_DAYS.save(-1000);
        long now = 100 * ViewingHistory.DAY;
        File file = new File(new File(context.getFilesDir(), "hushgram-viewing"), "history.tsv");
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
        StringBuilder text = new StringBuilder();
        for (int i = 1003; i > 0; i--) {
            text.append(now - 90 * ViewingHistory.DAY - 60_000L * (1013 - i)).append("\tPOST\t").append(i).append("_7\tann\t\n");
        }
        java.nio.file.Files.write(file.toPath(), text.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ViewingHistory.forgetForTests();
        List<ViewingHistory.Row> rows = ViewingHistory.entries(context, now);
        assertEquals("however old they are", 1000, rows.size());
        assertEquals("the newest first", "1003_7", rows.get(0).id);
        assertEquals("the oldest went", "4_7", rows.get(rows.size() - 1).id);
        assertEquals(1000, ViewingHistory.keptRows());
        Settings.VIEWING_HISTORY_DAYS.save(-2000);
        assertEquals(2000, ViewingHistory.keptRows());
        Settings.VIEWING_HISTORY_DAYS.save(0);
        assertEquals(ViewingHistory.MAX_ENTRIES, ViewingHistory.keptRows());
    }

    /** #228: while the settings can't be read, nothing goes for its age and the ceiling still holds. */
    @Test public void unreadableSettingsDropNothingForAge() {
        Settings.VIEWING_HISTORY_DAYS.save(3);
        long now = 100 * ViewingHistory.DAY;
        ViewingHistory.add(context, Kind.POST, "old_2", "ann", now - 10 * ViewingHistory.DAY);
        SettingsContextRule.withoutContext(() -> {
            assertEquals(-1, ViewingHistory.keptDays());
            assertEquals(1, ViewingHistory.entries(context, now).size());
        });
        assertEquals(3, ViewingHistory.keptDays());
        assertEquals(0, ViewingHistory.entries(context, now).size());
    }

    @Test public void theListSurvivesAProcessRestartAndClearWipesItAndTheFile() throws Exception {
        ViewingHistory.add(context, Kind.PROFILE, "fay", "fay", 1_000L);
        ViewingHistory.add(context, Kind.POST, "3_3", "gus\twith tab", 2_000L);
        Utils.awaitBackgroundTasksForTests();
        File file = new File(new File(context.getFilesDir(), "hushgram-viewing"), "history.tsv");
        assertTrue(file.isFile());

        ViewingHistory.forgetForTests();
        List<ViewingHistory.Row> back = ViewingHistory.entries(context);
        assertEquals(2, back.size());
        assertEquals("3_3", back.get(0).id);
        assertEquals("gus with tab", back.get(0).owner);

        assertTrue(ViewingHistory.clear(context));
        assertEquals(0, ViewingHistory.count(context));
        assertFalse(file.exists());
        ViewingHistory.forgetForTests();
        assertEquals(0, ViewingHistory.count(context));
    }

    /** One of a picture's sizes, as Instagram lists them. */
    private static final class Size {
        final String url;
        final int width;

        Size(String url, int width) {
            this.url = url;
            this.width = width;
        }
    }

    /** A Media with its sizes, or a carousel with its pages; and a User with its picture. */
    private static final class Media {
        final List<Size> sizes;
        final List<Media> pages;

        Media(List<Size> sizes, List<Media> pages) {
            this.sizes = sizes;
            this.pages = pages;
        }
    }

    private static final ViewingHistory.Sizes FAKE = new ViewingHistory.Sizes() {
        @Override public Object versions(Object media) {
            return ((Media) media).sizes;
        }

        @Override public List<?> pages(Object media) {
            return ((Media) media).pages;
        }

        @Override public List<?> candidates(Object versions) {
            return (List<?>) versions;
        }

        @Override public String url(Object candidate) {
            return ((Size) candidate).url;
        }

        @Override public int width(Object candidate) {
            return ((Size) candidate).width;
        }

        @Override public Object profilePicture(Object user) {
            return user instanceof Size ? user : null;
        }
    };

    /** #228, #773: a row's picture is the smallest size Instagram lists that's still sharp in a grid tile. */
    @Test public void thePictureIsTheSmallestSizeThatStillFills() {
        ViewingHistory.Sizes original = ViewingHistory.sizes;
        ViewingHistory.sizes = FAKE;
        try {
            Media reel = new Media(java.util.Arrays.asList(new Size("w1080", 1080), new Size("w240", 240),
                    new Size("w150", 150), new Size("w640", 640), new Size("w320", 320)), null);
            assertEquals("a third of a phone's width, not the list's 240", "w320", ViewingHistory.picture(reel));
            Media older = new Media(java.util.Arrays.asList(new Size("w1080", 1080), new Size("w240", 240),
                    new Size("w640", 640)), null);
            assertEquals("w640", ViewingHistory.picture(older));

            Media small = new Media(java.util.Arrays.asList(new Size("w100", 100), new Size("w120", 120)), null);
            assertEquals("nothing big enough, so the biggest", "w120", ViewingHistory.picture(small));

            Media unsized = new Media(java.util.Arrays.asList(new Size("first", 0), new Size("second", 0)), null);
            assertEquals("no widths at all, so the last listed", "second", ViewingHistory.picture(unsized));

            Media carousel = new Media(null, java.util.Arrays.asList(
                    new Media(java.util.Collections.singletonList(new Size("page1", 320)), null),
                    new Media(java.util.Collections.singletonList(new Size("page2", 320)), null)));
            assertEquals("a carousel shows its first page", "page1", ViewingHistory.picture(carousel));

            assertEquals("", ViewingHistory.picture(new Media(null, null)));
            assertEquals("", ViewingHistory.picture(null));
            assertEquals("pic", ViewingHistory.profilePicture(new Size("pic", 150)));
            assertEquals("", ViewingHistory.profilePicture(new Object()));
        } finally {
            ViewingHistory.sizes = original;
        }
    }

    @Test public void picturesSurviveARestartAndAnOlderFileStillReads() throws Exception {
        File file = new File(new File(context.getFilesDir(), "hushgram-viewing"), "history.tsv");
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
        java.nio.file.Files.write(file.toPath(), "1000\tPOST\t1_1\tann\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ViewingHistory.forgetForTests();
        List<ViewingHistory.Row> old = ViewingHistory.entries(context);
        assertEquals("a line from before the pictures came", 1, old.size());
        assertEquals("", old.get(0).picture);

        ViewingHistory.add(context, Kind.REEL, "2_2", "bob", "https://scontent.cdninstagram.com/r.jpg", 2_000L);
        ViewingHistory.add(context, Kind.POST, "1_1", "ann", "", 2_000L + 5 * 60_000L);
        Utils.awaitBackgroundTasksForTests();
        ViewingHistory.forgetForTests();
        List<ViewingHistory.Row> back = ViewingHistory.entries(context);
        assertEquals(2, back.size());
        assertEquals("1_1", back.get(0).id);
        assertEquals("", back.get(0).picture);
        assertEquals("https://scontent.cdninstagram.com/r.jpg", back.get(1).picture);

        ViewingHistory.add(context, Kind.REEL, "2_2", "bob", "", 3_000L + 10 * 60_000L);
        assertEquals("seen again with no picture keeps the one it had",
                "https://scontent.cdninstagram.com/r.jpg", ViewingHistory.entries(context).get(0).picture);
    }

    /** #228: a picture fetched once is kept on the phone, since Instagram's address stops working. */
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void aFetchedPictureIsKeptUntilTheHistoryIsCleared() throws Exception {
        ViewingHistory.Fetch original = ViewingHistory.fetch;
        int[] fetches = {0};
        ViewingHistory.fetch = (ctx, url, size) -> {
            fetches[0]++;
            android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(0xFF3366CC);
            return bitmap;
        };
        try {
            ViewingHistory.add(context, Kind.REEL, "4_4", "cy", "https://scontent.cdninstagram.com/c.jpg", 1_000L);
            ViewingHistory.Row row = ViewingHistory.entries(context).get(0);
            assertTrue(ViewingHistory.picture(context, row, 48) != null);
            File kept = ViewingHistory.pictureFile(context, row);
            assertTrue("kept in the app's cache", kept.isFile());
            assertTrue(kept.getPath().startsWith(context.getCacheDir().getPath()));

            android.graphics.Bitmap again = ViewingHistory.picture(context, row, 48);
            assertTrue(again != null);
            assertEquals("the second time comes from the phone", 1, fetches[0]);
            int pixel = again.getPixel(again.getWidth() / 2, again.getHeight() / 2);
            assertTrue("the kept copy is that picture, give or take JPEG's rounding",
                    android.graphics.Color.blue(pixel) > 0xB0 && android.graphics.Color.red(pixel) < 0x60);

            ViewingHistory.Row gone = ViewingHistoryRows.row(Kind.POST, "9_9", "x");
            ViewingHistory.Row withPicture = new ViewingHistory.Row(0L, Kind.POST, "9_9", "x", "https://scontent.cdninstagram.com/x.jpg");
            assertTrue(ViewingHistory.picture(context, withPicture, 48) != null);
            assertFalse("a row no longer listed isn't kept", ViewingHistory.pictureFile(context, gone).exists());

            ViewingHistory.add(context, Kind.POST, "6_6", "dee", "https://scontent.cdninstagram.com/d.jpg", 2_000L);
            ViewingHistory.Row post = ViewingHistory.entries(context).get(0);
            assertTrue(ViewingHistory.picture(context, post, 48) != null);
            File postPicture = ViewingHistory.pictureFile(context, post);
            assertTrue(postPicture.isFile());
            assertTrue(ViewingHistory.remove(context, Kind.POST, "6_6"));
            Utils.awaitBackgroundTasksForTests();
            assertFalse("Remove from history takes its picture too", postPicture.exists());
            assertTrue("and leaves the others'", kept.isFile());
            assertEquals(1, ViewingHistory.count(context));

            assertTrue(ViewingHistory.clear(context));
            assertFalse("Clear takes the pictures too", kept.exists());
        } finally {
            ViewingHistory.fetch = original;
        }
    }

    /**
     * #773: the copy is kept at a grid tile's size, so the grid's big pictures and the list's
     * small ones both come from it. A copy an older version kept at the list's size is fetched
     * again once for the grid, and a fetch that fails falls back to it.
     */
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void thePictureIsKeptBigEnoughForTheGridAndASmallOldCopyIsFetchedOnceMore() throws Exception {
        ViewingHistory.Fetch original = ViewingHistory.fetch;
        List<Integer> askedAt = new java.util.ArrayList<>();
        int[] answer = {400};
        ViewingHistory.fetch = (ctx, url, size) -> {
            askedAt.add(size);
            if (answer[0] == 0) return null;
            return android.graphics.Bitmap.createBitmap(answer[0], answer[0], android.graphics.Bitmap.Config.ARGB_8888);
        };
        try {
            ViewingHistory.add(context, Kind.REEL, "4_4", "cy", "https://scontent.cdninstagram.com/c.jpg", 1_000L);
            ViewingHistory.Row row = ViewingHistory.entries(context).get(0);
            android.graphics.Bitmap small = ViewingHistory.picture(context, row, 48);
            assertEquals("fetched at a tile's size even for the list", java.util.Collections.singletonList(ViewingHistory.THUMB_PX), askedAt);
            File kept = ViewingHistory.pictureFile(context, row);
            assertEquals("and kept that big", 400, PictureFetch.side(kept));
            assertTrue("the list's picture needn't hold all of it: " + small.getWidth(), small.getWidth() >= 48 && small.getWidth() < 400);

            android.graphics.Bitmap tile = ViewingHistory.picture(context, row, 360);
            assertEquals("the grid reads the same copy", 1, askedAt.size());
            assertEquals(400, tile.getWidth());

            // Under twice the list's 48, so shown whole: what an older version kept for the list.
            answer[0] = 90;
            ViewingHistory.add(context, Kind.POST, "5_5", "dee", "https://scontent.cdninstagram.com/d.jpg", 2_000L);
            ViewingHistory.Row old = ViewingHistory.entries(context).get(0);
            assertEquals(90, ViewingHistory.picture(context, old, 48).getWidth());
            File oldKept = ViewingHistory.pictureFile(context, old);
            assertEquals("a picture that's only this small to begin with", 90, PictureFetch.side(oldKept));
            assertEquals(90, ViewingHistory.picture(context, old, 48).getWidth());
            assertEquals("big enough for the list, so not fetched again", 2, askedAt.size());

            answer[0] = 400;
            assertEquals("too small for a tile, so fetched once more", 400, ViewingHistory.picture(context, old, 360).getWidth());
            assertEquals(Integer.valueOf(360), askedAt.get(askedAt.size() - 1));
            assertEquals("and kept at the bigger size", 400, PictureFetch.side(oldKept));

            answer[0] = 90;
            ViewingHistory.add(context, Kind.POST, "6_6", "eve", "https://scontent.cdninstagram.com/e.jpg", 3_000L);
            ViewingHistory.Row tiny = ViewingHistory.entries(context).get(0);
            ViewingHistory.picture(context, tiny, 48);
            int before = askedAt.size();
            assertEquals(90, ViewingHistory.picture(context, tiny, 360).getWidth());
            assertEquals(90, ViewingHistory.picture(context, tiny, 360).getWidth());
            assertEquals("a picture that's small at its address too is fetched once more, not every time", before + 1, askedAt.size());

            ViewingHistory.forgetForTests();
            answer[0] = 0;
            android.graphics.Bitmap gone = ViewingHistory.picture(context, tiny, 360);
            assertEquals("a new run tries once more", before + 2, askedAt.size());
            assertTrue("an address that stopped working keeps the copy", gone != null && gone.getWidth() == 90);
        } finally {
            ViewingHistory.fetch = original;
            ViewingHistory.clear(context);
        }
    }
}
