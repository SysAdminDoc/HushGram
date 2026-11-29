/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.ViewGroup;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;

import app.hushgram.extension.shared.SettingsContextRule;

/** Which of a comment GIF's addresses the full screen viewer tries, and in what order. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CommentGifViewerTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final String WEBP = "https://scontent-lga3-1.cdninstagram.com/v/g.webp?se=1";
    private static final String GIF = "https://scontent-lga3-1.cdninstagram.com/v/g.gif?se=1";

    /** Every WebP before any GIF, Instagram's own copy first within each, and Giphy's copy never. */
    @Test
    public void webpFirstThenGifAndOnlyMetasServers() {
        CommentPhotoDownload.GifFile own = new CommentPhotoDownload.GifFile(GIF, WEBP, null, 200, 150);
        CommentPhotoDownload.GifFile giphy = new CommentPhotoDownload.GifFile(
                "https://media4.giphy.com/media/x/200.gif", "https://media4.giphy.com/media/x/200.webp", null, 200, 150);
        assertEquals(Arrays.asList(WEBP, GIF), CommentGifViewer.addresses(Arrays.asList(own, giphy)));
    }

    /** An address listed twice is tried once, and one that isn't HTTPS or isn't an address at all is left out. */
    @Test
    public void repeatsAndBadAddressesAreLeftOut() {
        CommentPhotoDownload.GifFile first = new CommentPhotoDownload.GifFile(GIF, null, null, 200, 150);
        CommentPhotoDownload.GifFile again = new CommentPhotoDownload.GifFile(GIF, "http://scontent.cdninstagram.com/g.webp", null, 0, 0);
        CommentPhotoDownload.GifFile broken = new CommentPhotoDownload.GifFile("not an address", "", null, 0, 0);
        assertEquals(Collections.singletonList(GIF), CommentGifViewer.addresses(Arrays.asList(first, again, broken, null)));
    }

    /** No files, or none on Meta's servers, gives nothing to try, so the viewer doesn't open. */
    @Test
    public void nothingToTryWithoutMetaFiles() {
        assertTrue(CommentGifViewer.addresses(null).isEmpty());
        assertTrue(CommentGifViewer.addresses(Collections.emptyList()).isEmpty());
        assertTrue(CommentGifViewer.addresses(Collections.singletonList(
                new CommentPhotoDownload.GifFile("https://media4.giphy.com/a.gif", null, null, 0, 0))).isEmpty());
        assertFalse(CommentGifViewer.open(null, Collections.singletonList(
                new CommentPhotoDownload.GifFile("https://media4.giphy.com/a.gif", null, null, 0, 0))));
    }

    /** #932: a comment's photo is tried only from Meta's servers, and anything else doesn't open the viewer. */
    @Test
    public void aPhotoIsTriedOnlyFromMetasServers() {
        String photo = "https://scontent-lga3-1.cdninstagram.com/v/t51.2885-15/photo.jpg?stp=dst-jpg";
        assertEquals(Collections.singletonList(photo), CommentGifViewer.photoAddresses(photo));
        assertTrue(CommentGifViewer.photoAddresses("https://media4.giphy.com/media/x/200.gif").isEmpty());
        assertTrue(CommentGifViewer.photoAddresses("http://scontent.cdninstagram.com/photo.jpg").isEmpty());
        assertTrue(CommentGifViewer.photoAddresses(null).isEmpty());
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        assertFalse(CommentGifViewer.openPhoto(activity, "https://example.com/photo.jpg"));
        assertFalse(CommentGifViewer.openPhoto(null, photo));
    }

    /** #931: with a name and a favorite, the GIF shows its name, Copy name copies it, and Favorite flips. */
    @Test
    public void detailsShowTheNameWithCopyAndAFavoriteButton() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        boolean[] kept = { false };
        CommentGifViewer.Favorite favorite = new CommentGifViewer.Favorite() {
            @Override public boolean isFavorite() { return kept[0]; }
            @Override public void toggle(Context context) { kept[0] = !kept[0]; }
        };
        CommentGifViewer.Screen screen = new CommentGifViewer.Screen(activity,
                new CommentGifViewer.Details("  Happy Dance  ", favorite), false);
        assertNotNull(screen.name);
        assertEquals("trimmed", "Happy Dance", screen.name.getText().toString());
        assertEquals("Copy name", screen.copy.getText().toString());
        screen.copy.performClick();
        ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        assertEquals("Happy Dance", clipboard.getPrimaryClip().getItemAt(0).getText().toString());
        assertEquals("Favorite", screen.favorite.getText().toString());
        screen.favorite.performClick();
        assertTrue(kept[0]);
        assertEquals("the label follows the tap", "Remove favorite", screen.favorite.getText().toString());
        screen.favorite.performClick();
        assertFalse(kept[0]);
        assertEquals("Favorite", screen.favorite.getText().toString());
        assertEquals("Close", screen.close.getText().toString());
    }

    /**
     * #931: Copy name and Favorite share a row and Close keeps a row of its own, so no button is squeezed to a
     * third of the width (on a 720 pixel screen "Remove favorite" broke mid-word as "Remov e favorit e").
     */
    @Test
    public void closeKeepsItsOwnRowUnderCopyAndFavorite() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        CommentGifViewer.Favorite favorite = new CommentGifViewer.Favorite() {
            @Override public boolean isFavorite() { return true; }
            @Override public void toggle(Context context) { }
        };
        CommentGifViewer.Screen screen = new CommentGifViewer.Screen(activity,
                new CommentGifViewer.Details("Happy Dance", favorite), false);
        ViewGroup tools = (ViewGroup) screen.copy.getParent();
        assertSame("Copy name and Favorite share a row", tools, screen.favorite.getParent());
        assertEquals(2, tools.getChildCount());
        ViewGroup bar = (ViewGroup) screen.close.getParent();
        assertNotSame("Close is on its own row", tools, bar);
        assertEquals(1, bar.getChildCount());
        ViewGroup root = (ViewGroup) bar.getParent();
        assertSame(root, tools.getParent());
        assertTrue("the shared row sits above Close", root.indexOfChild(tools) < root.indexOfChild(bar));

        CommentGifViewer.Screen nameOnly = new CommentGifViewer.Screen(activity,
                new CommentGifViewer.Details("Happy Dance", null), false);
        assertEquals(1, ((ViewGroup) nameOnly.copy.getParent()).getChildCount());
        assertNotSame(nameOnly.copy.getParent(), nameOnly.close.getParent());
    }

    /** Without details, or with a blank name and no favorite, the screen is the GIF and Close, as before. */
    @Test
    public void noDetailsShowJustClose() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        for (CommentGifViewer.Details details : Arrays.asList(null, new CommentGifViewer.Details("   ", null))) {
            CommentGifViewer.Screen screen = new CommentGifViewer.Screen(activity, details, false);
            assertNull(screen.name);
            assertNull(screen.copy);
            assertNull(screen.favorite);
            assertNotNull(screen.close);
            ViewGroup root = (ViewGroup) screen.close.getParent().getParent();
            assertEquals("no empty row above Close", 2, root.getChildCount());
        }
    }
}
