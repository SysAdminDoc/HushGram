/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;

/** Mark what you've saved on a profile's posts grid (#1097). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class SavedTilesTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After
    public void tearDown() {
        SavedTiles.mediaId = InstagramMedia::mediaId;
        Settings.DOWNLOAD_SAVED_MARK.resetToDefault();
        Settings.DOWNLOAD_SKIP_SAVED.resetToDefault();
        SavedDot.forgetForTests();
    }

    /**
     * The tile of a post saved before carries the green dot in its overlay, a little in from its top
     * start corner, and keeps it there as the tile changes size. Bound again for another post, the old
     * dot goes. With the switch off no tile gets one.
     */
    @Test
    public void aTileOfAPostSavedBeforeCarriesTheDotAtItsTopStartCorner() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Context application = activity.getApplicationContext();
        DownloadHistory.forgetForTests();
        SavedTiles.mediaId = media -> (String) media;
        try {
            Settings.DOWNLOAD_SKIP_SAVED.save(true);
            Settings.DOWNLOAD_SAVED_MARK.save(true);
            DownloadHistory.remember(application, DownloadHistory.key(DownloadHistory.owner(), PostDetails.of("3456"),
                    DownloadHistory.Kind.VIDEO), "file:///saved.mp4", null, null);
            FrameLayout tile = new FrameLayout(activity);
            tile.layout(0, 0, 300, 300);

            SavedTiles.tileBound(tile, "3456_12");
            Drawable mark = SavedTiles.markOf(tile);
            assertTrue("the tile of the post saved before has the dot", mark instanceof SavedDot && ((SavedDot) mark).dotted());
            int inset = Math.round(SavedTiles.INSET_DP * activity.getResources().getDisplayMetrics().density);
            assertEquals(new Rect(inset, inset, 300 - inset, 300 - inset), mark.getBounds());
            assertEquals("drawn at the start corner, clear of Instagram's glyphs at the end",
                    View.LAYOUT_DIRECTION_RTL, mark.getLayoutDirection());
            tile.layout(0, 0, 200, 240);
            assertEquals("it follows the tile's size", new Rect(inset, inset, 200 - inset, 240 - inset), mark.getBounds());

            SavedTiles.tileBound(tile, "7890_12");
            Drawable other = SavedTiles.markOf(tile);
            assertNotSame("bound again, the old dot goes", mark, other);
            assertFalse("a post never saved shows none", ((SavedDot) other).dotted());

            Settings.DOWNLOAD_SAVED_MARK.save(false);
            SavedTiles.tileBound(tile, "3456_12");
            assertNull("none with the switch off", SavedTiles.markOf(tile));
            SavedTiles.tileBound("no view", "3456_12");
        } finally {
            DownloadHistory.clear(application);
            DownloadHistory.forgetForTests();
        }
    }
}
