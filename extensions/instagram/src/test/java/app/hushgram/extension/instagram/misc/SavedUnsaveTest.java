/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import android.app.Activity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * The bookmark on Saved posts (#1142): a tile of Saved's grid gets it, a tile of another screen
 * doesn't, one tap unsaves that one post and the next saves it again, and the switch off takes it away.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class SavedUnsaveTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** Stand-ins for Instagram's session, screens and post. */
    private final Object session = new Object();
    private final Object saved = new Object();
    private final Object explore = new Object();
    private final Object post = new Object();
    /** Each save flag the bridge was asked with. */
    private final List<Integer> asked = new ArrayList<>();

    @Before public void start() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HookStatus.clear();
        SavedUnsave.access = new SavedUnsave.Bridge() {
            @Override public String moduleName(Object module) {
                return module == saved ? SavedUnsave.SAVED_MODULE : "explore_popular";
            }

            @Override public int unsave(Object activity, Object context, Object session, Object module, Object media, int save) {
                assertSame(post, media);
                assertSame(saved, module);
                asked.add(save);
                return 1;
            }
        };
    }

    @After public void restore() {
        Settings.SAVED_TILE_UNSAVE.resetToDefault();
        SavedUnsave.resetForTests();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HookStatus.clear();
    }

    @Test public void oneTapUnsavesThatPostAndTheNextSavesItAgain() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout tile = new FrameLayout(activity);
        ImageView picture = new ImageView(activity);
        tile.addView(picture);

        SavedUnsave.tileBound(picture, session, saved, post);
        assertNull("the switch starts off", button(tile));

        Settings.SAVED_TILE_UNSAVE.save(true);
        SavedUnsave.tileBound(picture, session, explore, post);
        assertNull("a tile of another screen gets no bookmark", button(tile));

        SavedUnsave.tileBound(picture, session, saved, post);
        SavedUnsave.Button button = button(tile);
        assertNotNull("Saved's tile gets the bookmark", button);
        assertEquals(View.VISIBLE, button.getVisibility());
        assertEquals("Unsave", button.getContentDescription().toString());

        button.performClick();
        button.performClick();
        assertEquals("unsaved, then saved again, one post a tap", Arrays.asList(0, 1), asked);
        assertEquals("Unsave", button.getContentDescription().toString());

        button.performClick();
        SavedUnsave.tileBound(picture, session, saved, post);
        assertEquals("a tile binding the unsaved post again keeps the outline", "Save again",
                button.getContentDescription().toString());
        assertSame("one bookmark a tile", button, button(tile));

        Settings.SAVED_TILE_UNSAVE.save(false);
        SavedUnsave.tileBound(picture, session, saved, post);
        assertEquals("the switch off takes it away", View.GONE, button.getVisibility());
        assertEquals(3, asked.size());
    }

    private static SavedUnsave.Button button(FrameLayout tile) {
        for (int at = 0; at < tile.getChildCount(); at++) {
            if (tile.getChildAt(at) instanceof SavedUnsave.Button) return (SavedUnsave.Button) tile.getChildAt(at);
        }
        return null;
    }
}
