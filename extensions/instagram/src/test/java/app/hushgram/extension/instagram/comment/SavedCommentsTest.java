/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import static org.junit.Assert.*;

import android.app.Application;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import kotlin.jvm.functions.Function0;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Save comment in a selected comment's menu (#1243): keeps the comment on a list on the phone. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37)
public class SavedCommentsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private Application context;
    private final FakeNative nativeRows = new FakeNative();
    private final List<?> stock = Collections.singletonList("Report");

    @Before public void enable() throws Exception {
        context = RuntimeEnvironment.getApplication();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        SavedComments.clearForTests(context);
        Settings.SAVE_COMMENTS.save(true);
    }

    @After public void restore() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        SavedComments.clearForTests(context);
        Settings.SAVE_COMMENTS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    @Test public void aTapKeepsTheTextTheAuthorThePostAndItsTime() throws Exception {
        List<?> rows = SavedComments.rows(stock, comment("c1", "Nice shot!\nSecond line", "some.person", "3123456789012345678_25025320", 1766448000L), context, nativeRows);
        assertEquals(2, rows.size());
        assertSame(stock.get(0), rows.get(0));
        Function0<?> callback = ((Row) rows.get(1)).callback;
        assertTrue(SavedComments.isSave(callback));
        assertTrue("adding the row keeps nothing", SavedComments.all(context).isEmpty());
        assertNull("stock callback may continue to dismissal", callback.invoke());
        ShadowLooper.idleMainLooper();
        assertEquals("Comment saved", ShadowToast.getTextOfLatestToast());
        List<SavedComments.Saved> kept = SavedComments.all(context);
        assertEquals(1, kept.size());
        SavedComments.Saved saved = kept.get(0);
        assertEquals("c1", saved.id);
        assertEquals("the text exactly, line break and all", "Nice shot!\nSecond line", saved.text);
        assertEquals("some.person", saved.username);
        assertEquals("https://www.instagram.com/p/" + shortcode(3123456789012345678L) + "/", saved.link);
        assertEquals("seconds become milliseconds", 1766448000000L, saved.posted);
        assertTrue("when it was saved", saved.time > 0);

        Utils.awaitBackgroundTasksForTests();
        SavedComments.forgetForTests();
        SavedComments.Saved read = SavedComments.all(context).get(0);
        assertEquals("the file keeps it", Arrays.asList(saved.id, saved.text, saved.username, saved.link),
                Arrays.asList(read.id, read.text, read.username, read.link));
        assertEquals(saved.posted, read.posted);
        assertEquals(saved.time, read.time);
    }

    @Test public void theSameCommentIsKeptOnceAndTheNewestComesFirst() throws Exception {
        tap(comment("c1", "first", "a", null, null));
        tap(comment("c1", "first", "a", null, null));
        ShadowLooper.idleMainLooper();
        assertEquals("Already in your saved comments", ShadowToast.getTextOfLatestToast());
        tap(comment("", "no id", "b", null, null));
        tap(comment("", "no id", "B", null, null));
        tap(comment("", "no id", "c", null, null));
        List<SavedComments.Saved> kept = SavedComments.all(context);
        assertEquals(Arrays.asList("c", "b", "a"), Arrays.asList(kept.get(0).username, kept.get(1).username, kept.get(2).username));
        assertEquals("an unknown post and time stay empty", "", kept.get(2).link);
        assertEquals(0, kept.get(2).posted);
    }

    @Test public void aCommentTakenOffTheListStaysOff() throws Exception {
        tap(comment("c1", "one", "a", null, null));
        tap(comment("c2", "two", "a", null, null));
        SavedComments.Saved two = SavedComments.all(context).get(0);
        assertTrue(SavedComments.remove(context, two));
        assertFalse("only once", SavedComments.remove(context, two));
        Utils.awaitBackgroundTasksForTests();
        SavedComments.forgetForTests();
        List<SavedComments.Saved> kept = SavedComments.all(context);
        assertEquals(1, kept.size());
        assertEquals("one", kept.get(0).text);
        assertEquals("@A finds by author, words by text", 1, SavedComments.matching(kept, "@A").size());
        assertEquals(1, SavedComments.matching(kept, "ON").size());
        assertEquals(0, SavedComments.matching(kept, "two").size());
    }

    @Test public void repeatedMenusKeepOneRowAndACommentWithoutTextGetsNone() throws Exception {
        List<?> rows = SavedComments.rows(stock, comment("c1", "text", "a", null, null), context, nativeRows);
        List<?> again = SavedComments.rows(Arrays.asList(stock.get(0), rows.get(1), rows.get(1)),
                comment("c2", "other", "a", null, null), context, nativeRows);
        assertEquals(2, again.size());
        List<?> cleaned = SavedComments.rows(rows, comment("c3", "  ", "a", null, null), context, nativeRows);
        assertEquals("a comment with no text keeps no stale row", Collections.singletonList(stock.get(0)), cleaned);
    }

    @Test public void offPausedOrUnpatchedTheMenuIsUntouchedAndTheSwitchStartsOff() throws Exception {
        Object[] comment = comment("c1", "text", "a", null, null);
        Settings.SAVE_COMMENTS.resetToDefault();
        assertFalse("off to start", Settings.SAVE_COMMENTS.get());
        assertSame(stock, SavedComments.rows(stock, comment, context, nativeRows));
        Settings.SAVE_COMMENTS.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(stock, SavedComments.rows(stock, comment, context, nativeRows));
        PauseForTests.resume();
        // The stubs a build without the menu's boundaries keeps answer null, so no row goes in.
        assertSame(stock, SavedComments.rows(stock, comment, context));
        assertEquals(0, nativeRows.created);
        List<?> rows = SavedComments.rows(stock, comment, context, nativeRows);
        Settings.SAVE_COMMENTS.save(false);
        assertNull(((Row) rows.get(1)).callback.invoke());
        assertTrue("turned off before the tap, nothing is kept", SavedComments.all(context).isEmpty());
        assertEquals("turned off, an old row comes out", Collections.singletonList(stock.get(0)),
                SavedComments.rows(rows, comment, context, nativeRows));
    }

    /**
     * A tap on the list opens the comment on its post through the link Instagram's app opens at a
     * comment, when its id is known, and the post when it isn't (#1243).
     */
    @Test public void theListOpensTheCommentOnItsPostWhenItsIdIsKnown() {
        String post = "https://www.instagram.com/p/AbC_1-x/";
        assertEquals("https://www.instagram.com/p/AbC_1-x?comment_id=17900000000000001",
                SavedComments.commentLink(new SavedComments.Saved("17900000000000001", "hi", "amy", post, 0, 1)));
        assertEquals("no id, the post", post,
                SavedComments.commentLink(new SavedComments.Saved("", "hi", "amy", post, 0, 1)));
        assertEquals("an id Instagram doesn't give, the post", post,
                SavedComments.commentLink(new SavedComments.Saved("c1", "hi", "amy", post, 0, 1)));
        assertEquals("no post, nothing", "",
                SavedComments.commentLink(new SavedComments.Saved("1", "hi", "amy", "", 0, 1)));
        String other = "https://www.instagram.com/reel/AbC/";
        assertEquals("a link of another shape, as it is", other,
                SavedComments.commentLink(new SavedComments.Saved("1", "hi", "amy", other, 0, 1)));
    }

    /**
     * Folders (#1243): a comment sits in one, named by the user. Without a screen to ask on, Save puts
     * the next one where the newest went, a name in another case is that folder, and a move, a rename
     * or a folder taken away keeps every comment saved. The file keeps the folder.
     */
    @Test public void aCommentSitsInOneFolderThatMovesRenamesAndGoesAway() throws Exception {
        tap(comment("c1", "one", "a", null, null));
        assertEquals("no folders yet, so no folder", "", SavedComments.all(context).get(0).folder);
        SavedComments.Saved one = SavedComments.all(context).get(0);
        SavedComments.Saved moved = SavedComments.moveTo(context, one, "  Funny   ones ");
        assertEquals("cleaned as a typed name is", "Funny ones", moved.folder);
        assertSame("already there, nothing changes", SavedComments.all(context).get(0),
                SavedComments.moveTo(context, moved, "Funny ones"));

        Thread.sleep(2);
        tap(comment("c2", "two", "a", null, null));
        ShadowLooper.idleMainLooper();
        assertEquals("no screen to ask on, so where the newest went", "Comment saved to Funny ones",
                ShadowToast.getTextOfLatestToast());
        List<SavedComments.Saved> kept = SavedComments.all(context);
        assertEquals("Funny ones", kept.get(0).folder);
        assertEquals("Funny ones", SavedComments.lastFolder(kept));

        SavedComments.Saved two = SavedComments.moveTo(context, kept.get(0), "WORK");
        assertEquals("WORK", two.folder);
        assertEquals("a name in another case is that folder", "Funny ones",
                SavedComments.moveTo(context, two, "funny ONES").folder);
        SavedComments.moveTo(context, SavedComments.all(context).get(0), "Work");
        kept = SavedComments.all(context);
        assertEquals(Arrays.asList("Funny ones", "Work"), SavedComments.folders(kept));
        assertEquals(1, SavedComments.inFolder(kept, "work").size());
        assertEquals(2, SavedComments.inFolder(kept, null).size());

        assertEquals("renamed onto another, the two are one", "Work",
                SavedComments.renameFolder(context, "Funny ones", "work"));
        assertEquals(Collections.singletonList("Work"), SavedComments.folders(SavedComments.all(context)));
        assertEquals("", SavedComments.renameFolder(context, "Work", ""));
        kept = SavedComments.all(context);
        assertEquals("the folder went, its comments stayed", 2, kept.size());
        assertTrue(SavedComments.folders(kept).isEmpty());

        SavedComments.moveTo(context, kept.get(1), "Later");
        Utils.awaitBackgroundTasksForTests();
        SavedComments.forgetForTests();
        kept = SavedComments.all(context);
        assertEquals("the file keeps it", "Later", kept.get(1).folder);
        assertEquals("", kept.get(0).folder);
        assertEquals("a newer time comes first however it moved", "", SavedComments.lastFolder(kept));
        assertNull("off the list, nothing moves", SavedComments.moveTo(context,
                new SavedComments.Saved("gone", "x", "a", "", 0, 1), "Later"));
    }

    private void tap(Object[] comment) {
        List<?> rows = SavedComments.rows(stock, comment, context, nativeRows);
        ((Row) rows.get(rows.size() - 1)).callback.invoke();
    }

    /** A selected comment as the fake reads it: id, text, author, its post's id, its time in seconds. */
    private static Object[] comment(String id, String text, String username, String mediaId, Long posted) {
        return new Object[]{id, text, username, mediaId, posted};
    }

    private static String shortcode(long pk) {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        StringBuilder code = new StringBuilder();
        for (; pk > 0; pk >>>= 6) code.append(alphabet.charAt((int) (pk & 63)));
        return code.reverse().toString();
    }

    static final class Row {
        final Function0<?> callback;

        Row(Function0<?> callback) {
            this.callback = callback;
        }
    }

    static final class FakeNative implements SavedComments.NativeRows {
        int created;

        public String text(Object comment) { return (String) ((Object[]) comment)[1]; }
        public String username(Object comment) { return (String) ((Object[]) comment)[2]; }
        public String id(Object comment) { return (String) ((Object[]) comment)[0]; }
        public String mediaId(Object comment) { return (String) ((Object[]) comment)[3]; }
        public Long posted(Object comment) { return (Long) ((Object[]) comment)[4]; }
        public Object row(Object callback) {
            created++;
            return new Row((Function0<?>) callback);
        }
        public Object callback(Object row) { return row instanceof Row ? ((Row) row).callback : null; }
    }
}
