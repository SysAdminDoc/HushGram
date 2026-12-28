/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Looper;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;

/**
 * Show progress on the Download icon (#792): a Download icon follows the save of its own media,
 * a carousel page's included, and lets go of it as the save ends.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class SaveRingTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private final List<SaveControl.Save> started = new ArrayList<>();

    @After
    public void tearDown() {
        for (SaveControl.Save save : started) save.end();
        Settings.DOWNLOAD_PROGRESS_RING.resetToDefault();
        SavedDot.forgetForTests();
        DownloadHistory.forgetForTests();
    }

    @Test
    public void theRingFollowsTheSaveOfItsMedia() {
        Context app = RuntimeEnvironment.getApplication();
        Settings.DOWNLOAD_PROGRESS_RING.save(true);
        Drawable marked = SavedDot.mark(app, new ColorDrawable(Color.WHITE), "111_222", Arrays.asList("333", null));
        assertTrue("the icon wasn't wrapped for the ring", marked instanceof SavedDot);
        SavedDot ring = (SavedDot) marked;
        int[] redrawn = {0};
        ring.setCallback(new Drawable.Callback() {
            @Override public void invalidateDrawable(Drawable who) {
                redrawn[0]++;
            }

            @Override public void scheduleDrawable(Drawable who, Runnable what, long when) {
            }

            @Override public void unscheduleDrawable(Drawable who, Runnable what) {
            }
        });
        assertTrue("a ring showed with nothing saving", Float.isNaN(ring.ringProgress()));

        SaveControl.Save other = SaveControl.begin(app, true);
        started.add(other);
        other.media("999");
        assertTrue("another post's save moved the ring", Float.isNaN(ring.ringProgress()));

        // The carousel's second page, by its id with the owner's after an underscore.
        SaveControl.Save save = SaveControl.begin(app, true);
        started.add(save);
        save.media("333_444");
        save.transferred(25, 100);
        assertEquals(0.25f, ring.ringProgress(), 0.001f);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue("the icon wasn't redrawn as its save moved", redrawn[0] > 0);

        save.end();
        assertTrue("the ring stayed after the save ended", Float.isNaN(ring.ringProgress()));
    }

    @Test
    public void iconsStayPlainWithTheRingOffAndGridTilesNeverRing() {
        Context app = RuntimeEnvironment.getApplication();
        Drawable icon = new ColorDrawable(Color.WHITE);
        assertSame(icon, SavedDot.mark(app, icon, "111"));

        Settings.DOWNLOAD_PROGRESS_RING.save(true);
        assertSame("a grid tile was wrapped for the ring", icon, SavedDot.mark(app, icon, "111", null, false));
    }
}
