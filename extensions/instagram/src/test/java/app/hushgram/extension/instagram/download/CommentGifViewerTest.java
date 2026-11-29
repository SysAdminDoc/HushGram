/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;

/** Which of a comment GIF's addresses the full screen viewer tries, and in what order. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CommentGifViewerTest {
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
}
