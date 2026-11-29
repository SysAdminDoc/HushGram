/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;

import app.hushgram.extension.instagram.download.CommentGifViewer;
import app.hushgram.extension.instagram.download.CommentPhotoDownload;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** #931: comment GIFs kept as favorites in HushGram's own files, and sent again as a reply. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CommentGifFavoritesTest {
    private static final String OWN_GIF = "https://scontent-lga3-1.cdninstagram.com/v/t51/dance.gif?stp=a&oh=1";
    private static final String OWN_WEBP = "https://scontent-lga3-1.cdninstagram.com/v/t51/dance.webp?stp=a&oh=1";
    private static final String GIPHY_GIF = "https://media2.giphy.com/media/v1.Y2lk/AbC123/200.gif?cid=1";

    private static final class Row {
        final Object callback;
        Row(Object callback) { this.callback = callback; }
    }

    /** Stands in for the comment screen, so the kept model reads back through this test's classes. */
    private static final class Screen {}

    private static final class FakeReads implements CommentGifFavorites.Reads {
        final Map<Object, Object> gifs = new IdentityHashMap<>();
        final Map<Object, List<CommentPhotoDownload.GifFile>> files = new IdentityHashMap<>();
        final Map<Object, String> names = new IdentityHashMap<>();
        final Map<Object, Object> infos = new IdentityHashMap<>();
        public Object gif(Object comment) { return gifs.get(comment); }
        public List<CommentPhotoDownload.GifFile> files(Object gif) {
            List<CommentPhotoDownload.GifFile> listed = files.get(gif);
            return listed == null ? Collections.emptyList() : listed;
        }
        public String name(Object gif) { return names.get(gif); }
        public Object info(Object gif) { return infos.get(gif); }
        public Object row(Object callback) { return new Row(callback); }
        public Object callback(Object row) { return row instanceof Row ? ((Row) row).callback : null; }
    }

    private static final class FakeStills implements CommentGifFavorites.Stills {
        final List<List<String>> asked = new ArrayList<>();
        byte[] still = { 1, 2, 3 };
        public byte[] fetch(Context application, List<String> addresses) {
            asked.add(addresses);
            return still;
        }
    }

    static final class FakeComposer implements CommentGifReply.Composer {
        final List<String> calls = new ArrayList<>();
        Object current = new Object();
        Object sent;
        public Object info(Object gif) { calls.add("info"); return null; }
        public Object target(Object screen) { calls.add("target"); return current; }
        public void reply(Object screen, String id, String parent) {
            calls.add("reply " + id + " " + parent);
            current = new Object();
        }
        public void send(Object screen, Object activity, Object info) {
            calls.add("send");
            sent = info;
        }
    }

    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private final FakeReads reads = new FakeReads();
    private final FakeStills stills = new FakeStills();
    private final FakeComposer composer = new FakeComposer();
    private final List<?> stock = Collections.singletonList("Report");
    private final Object comment = new Object();
    private final Object gif = new Object();
    private final Screen screen = new Screen();
    private Activity activity;

    @Before public void enable() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        Settings.FAVORITE_COMMENT_GIFS.save(true);
        reads.gifs.put(comment, gif);
        reads.files.put(gif, Arrays.asList(new CommentPhotoDownload.GifFile(OWN_GIF, OWN_WEBP, null, 200, 150),
                new CommentPhotoDownload.GifFile(GIPHY_GIF, null, null, 200, 150)));
        reads.names.put(gif, " Happy Dance GIF ");
        reads.infos.put(gif, new CommentGifStoreTest.Model("gif-17", 200));
        CommentGifReply.selecting(null, null, null, null);
        ShadowToast.reset();
    }

    @After public void restore() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        delete(CommentGifFavorites.folder(activity.getApplicationContext()));
        CommentGifReply.selecting(null, null, null, null);
        Settings.FAVORITE_COMMENT_GIFS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    private static void delete(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        file.delete();
    }

    private List<?> rows(List<?> rows, Object selected) {
        return CommentGifFavorites.rows(rows, selected, activity, reads, stills, composer);
    }

    private static List<Object> callbacks(List<?> rows) {
        List<Object> callbacks = new ArrayList<>();
        for (Object row : rows) callbacks.add(row instanceof Row ? ((Row) row).callback : row);
        return callbacks;
    }

    private String label(Object row) {
        return CommentGifFavorites.labelOf(((Row) row).callback, activity);
    }

    private String toast() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return ShadowToast.getTextOfLatestToast();
    }

    /** Off to start, nothing is added, and a row left from before the switch went off is taken away. */
    @Test public void offAddsNothingAndTakesItsRowsAway() {
        assertEquals(Boolean.FALSE, Settings.FAVORITE_COMMENT_GIFS.defaultValue);
        Settings.FAVORITE_COMMENT_GIFS.save(false);
        assertSame(stock, rows(stock, comment));
        Settings.FAVORITE_COMMENT_GIFS.save(true);
        List<?> withRow = rows(stock, comment);
        assertEquals(2, withRow.size());
        Settings.FAVORITE_COMMENT_GIFS.save(false);
        assertEquals(stock, rows(withRow, comment));
    }

    /** A comment's GIF gets Add to favorite GIFs after the stock rows; tapped, it's kept with its name and a still. */
    @Test public void addingKeepsTheGifWithItsNameAndStill() throws Exception {
        List<?> rows = rows(stock, comment);
        assertEquals(2, rows.size());
        assertEquals("Report", rows.get(0));
        assertEquals("Add to favorite GIFs", label(rows.get(1)));

        ((CommentGifFavorites.FavoriteAction) ((Row) rows.get(1)).callback).invoke();
        assertEquals("Added to favorite GIFs", toast());
        Utils.awaitBackgroundTasksForTests();
        assertEquals("the still is fetched from the GIF's own files, WebP first",
                Collections.singletonList(Arrays.asList(OWN_WEBP, OWN_GIF, GIPHY_GIF)), stills.asked);

        List<CommentGifFavorites.Kept> kept = CommentGifFavorites.list(activity);
        assertEquals(1, kept.size());
        assertEquals("Happy Dance GIF", kept.get(0).name());
        assertArrayEquals(stills.still, kept.get(0).preview());
        assertArrayEquals(CommentGifStore.marshal(new CommentGifStoreTest.Model("gif-17", 200)), kept.get(0).parcel);
        File folder = CommentGifFavorites.folder(activity);
        assertEquals("HushGram's own files", new File(activity.getFilesDir(), "hushgram-favorite-gifs"), folder);

        assertEquals("a favorite's menu offers to take it out", "Remove from favorite GIFs", label(rows(stock, comment).get(1)));
    }

    /** Remove from favorite GIFs takes it out, its still too. */
    @Test public void removingTakesItOutWithItsStill() throws Exception {
        ((CommentGifFavorites.FavoriteAction) ((Row) rows(stock, comment).get(1)).callback).invoke();
        Utils.awaitBackgroundTasksForTests();
        ((CommentGifFavorites.FavoriteAction) ((Row) rows(stock, comment).get(1)).callback).invoke();
        assertEquals("Removed from favorite GIFs", toast());
        assertTrue(CommentGifFavorites.list(activity).isEmpty());
        String[] left = CommentGifFavorites.folder(activity).list();
        assertEquals("nothing left behind: " + Arrays.toString(left), 0, left == null ? 0 : left.length);
        assertEquals("Add to favorite GIFs", label(rows(stock, comment).get(1)));
    }

    /** A sticker, no GIF or a send model that can't be kept gets no favorite row. */
    @Test public void onlyAGifWithAModelGetsTheRow() {
        Object other = new Object();
        assertEquals(stock, rows(stock, other));
        reads.infos.put(gif, "not a model");
        assertEquals(stock, rows(stock, comment));
        reads.infos.remove(gif);
        assertEquals(stock, rows(stock, comment));
    }

    /** The same Giphy GIF from another comment is the same favorite; Instagram's copy is known by its path without the signed query. */
    @Test public void theSameGifIsTheSameFavorite() {
        byte[] parcel = { 9 };
        List<CommentPhotoDownload.GifFile> one = Arrays.asList(new CommentPhotoDownload.GifFile(OWN_GIF, null, null, 0, 0),
                new CommentPhotoDownload.GifFile(GIPHY_GIF, null, null, 0, 0));
        List<CommentPhotoDownload.GifFile> other = Collections.singletonList(
                new CommentPhotoDownload.GifFile("https://media0.giphy.com/media/AbC123/giphy.gif?cid=2", null, null, 0, 0));
        assertEquals("giphy AbC123", CommentGifFavorites.identity(one, parcel));
        assertEquals(CommentGifFavorites.identity(one, parcel), CommentGifFavorites.identity(other, parcel));
        List<CommentPhotoDownload.GifFile> own = Collections.singletonList(new CommentPhotoDownload.GifFile(OWN_GIF, null, null, 0, 0));
        List<CommentPhotoDownload.GifFile> resigned = Collections.singletonList(
                new CommentPhotoDownload.GifFile(OWN_GIF.replace("oh=1", "oh=2"), null, null, 0, 0));
        assertEquals("path /v/t51/dance.gif", CommentGifFavorites.identity(own, parcel));
        assertEquals(CommentGifFavorites.identity(own, parcel), CommentGifFavorites.identity(resigned, parcel));
        assertNotEquals(CommentGifFavorites.identity(null, parcel), CommentGifFavorites.identity(null, new byte[]{ 8 }));
        String key = CommentGifFavorites.key("giphy AbC123");
        assertTrue("a file name of hex only: " + key, key.matches("[0-9a-f]{64}"));
    }

    /** At most 100 are kept: one more is refused with a toast, and none is dropped to make room. */
    @Test public void aFullListRefusesOneMore() throws Exception {
        for (int at = 0; at < CommentGifFavorites.MOST; at++) {
            assertTrue(CommentGifFavorites.add(activity, new CommentGifFavorites.Candidate(
                    CommentGifFavorites.key("n" + at), null, Collections.emptyList(), new byte[]{ 1 }), at));
        }
        CommentGifFavorites.Candidate candidate = CommentGifFavorites.candidate(comment, reads);
        assertFalse(CommentGifFavorites.toggle(activity, candidate, stills));
        assertEquals("No room for more favorite GIFs", toast());
        assertEquals(CommentGifFavorites.MOST, CommentGifFavorites.list(activity).size());
        assertFalse(CommentGifFavorites.has(activity, candidate.key));
        assertEquals("newest first", CommentGifFavorites.key("n99"), CommentGifFavorites.list(activity).get(0).key);
    }

    /** Reply with a favorite GIF shows only on the comment the menu was selected from, and only with a favorite kept. */
    @Test public void replyWithAFavoriteNeedsTheSelectionAndAFavorite() {
        CommentGifReply.selecting(screen, comment, "c1", "p1");
        assertEquals("nothing kept yet", 2, rows(stock, comment).size());
        ((CommentGifFavorites.FavoriteAction) ((Row) rows(stock, comment).get(1)).callback).invoke();
        Object plain = new Object();
        assertEquals("another comment's menu", stock, rows(stock, plain));
        CommentGifReply.selecting(screen, plain, "c2", "p2");
        List<?> rows = rows(stock, plain);
        assertEquals(2, rows.size());
        assertEquals("Reply with a favorite GIF", label(rows.get(1)));
        assertTrue(((Row) rows.get(1)).callback instanceof CommentGifFavorites.PickAction);
        assertEquals("rebuilt, not doubled", 2, rows(rows, plain).size());
        assertNull(CommentGifFavorites.labelOf("something else", activity));
    }

    /** Picked from the list, a favorite goes up as a reply to the selected comment through Instagram's own Reply and GIF send. */
    @Test public void aPickedFavoriteRepliesThroughInstagramsSend() throws Exception {
        ((CommentGifFavorites.FavoriteAction) ((Row) rows(stock, comment).get(1)).callback).invoke();
        Utils.awaitBackgroundTasksForTests();
        Object plain = new Object();
        CommentGifReply.selecting(screen, plain, "c2", "p2");
        CommentGifReply.Selection selection = CommentGifReply.selectionFor(plain);

        assertTrue(CommentGifFavorites.open(activity, selection, composer));
        Dialog list = ShadowDialog.getLatestDialog();
        assertTrue(list.isShowing());
        View root = list.getWindow().getDecorView();
        assertNotNull("the title", find(root, "Favorite GIFs"));
        View name = find(root, "Happy Dance GIF");
        assertNotNull(name);
        ((View) name.getParent()).performClick();

        assertEquals(Arrays.asList("target", "reply c2 p2", "target", "send"), composer.calls);
        assertTrue(composer.sent instanceof CommentGifStoreTest.Model);
        assertEquals("gif-17", ((CommentGifStoreTest.Model) composer.sent).id);
        assertFalse("sent, so the list closes", list.isShowing());
    }

    /** Remove in the list takes that favorite out, and the list closes with none left. */
    @Test public void removeInTheListTakesItOut() {
        ((CommentGifFavorites.FavoriteAction) ((Row) rows(stock, comment).get(1)).callback).invoke();
        CommentGifReply.selecting(screen, comment, "c1", "p1");
        assertTrue(CommentGifFavorites.open(activity, CommentGifReply.selectionFor(comment), composer));
        Dialog list = ShadowDialog.getLatestDialog();
        find(list.getWindow().getDecorView(), "Remove").performClick();
        assertEquals("Removed from favorite GIFs", toast());
        assertTrue(CommentGifFavorites.list(activity).isEmpty());
        assertFalse(list.isShowing());
        assertTrue("nothing was sent", composer.calls.isEmpty());
    }

    /** A kept model this Instagram can't read back sends nothing and says so. */
    @Test public void anUnreadableFavoriteSendsNothing() {
        CommentGifReply.selecting(screen, comment, "c1", "p1");
        CommentGifFavorites.Kept broken = new CommentGifFavorites.Kept(CommentGifFavorites.folder(activity), "k", null,
                Collections.emptyList(), new byte[]{ 1, 2, 3, 4 }, 0);
        assertFalse(CommentGifFavorites.send(activity, CommentGifReply.selectionFor(comment), broken, composer));
        assertEquals("Couldn't reply with this GIF", toast());
        assertTrue(composer.calls.isEmpty());
    }

    /** The full screen GIF's Favorite button adds and removes the same favorite; off, there's no button. */
    @Test public void theFullScreenButtonAddsAndRemoves() {
        CommentGifViewer.Favorite button = CommentGifFavorites.toggleFor(activity, comment, reads, stills);
        assertNotNull(button);
        assertFalse(button.isFavorite());
        button.toggle(activity);
        assertTrue(button.isFavorite());
        assertEquals("Remove from favorite GIFs", label(rows(stock, comment).get(1)));
        button.toggle(activity);
        assertFalse(button.isFavorite());
        assertNull("no GIF of its own", CommentGifFavorites.toggleFor(activity, new Object(), reads, stills));
        Settings.FAVORITE_COMMENT_GIFS.save(false);
        assertNull(CommentGifFavorites.toggleFor(activity, comment, reads, stills));
    }

    /** Paused, the switch reads off and the menu goes back to Instagram's own. */
    @Test public void pausedAddsNothing() {
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(app.hushgram.extension.shared.settings.HushgramPause.Reason.SWITCH);
        assertSame(stock, rows(stock, comment));
    }

    private static View find(View view, String text) {
        if (view instanceof TextView && text.equals(((TextView) view).getText().toString())) return view;
        if (!(view instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) view;
        for (int at = 0; at < group.getChildCount(); at++) {
            View found = find(group.getChildAt(at), text);
            if (found != null) return found;
        }
        return null;
    }
}
