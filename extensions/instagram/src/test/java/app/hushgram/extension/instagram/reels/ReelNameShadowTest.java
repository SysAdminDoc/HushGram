/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Shadow behind the reel's name (#1113). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelNameShadowTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;

    @After
    public void restore() {
        Settings.REEL_NAME_SHADOW.resetToDefault();
        ReelNameShadow.putBack();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        if (controller != null) controller.pause().stop().destroy();
    }

    /**
     * The name and the line under it in a reel's author column wear a dark shadow while the switch is on,
     * the caption outside it doesn't, and off, each text gets back the shadow it had.
     */
    @Test
    public void theNameAndTheLinesUnderItWearTheShadowUntilTheSwitchGoesOff() {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        Activity activity = controller.get();
        FrameLayout author = new FrameLayout(activity);
        author.setId(View.generateViewId());
        ReelNameShadow.idForTests(activity, author.getId());
        LinearLayout column = new LinearLayout(activity);
        TextView name = new TextView(activity);
        TextView line = new TextView(activity);
        line.setShadowLayer(1f, 2f, 3f, 0xFF123456);
        column.addView(name);
        column.addView(line);
        author.addView(column);
        TextView caption = new TextView(activity);
        FrameLayout page = new FrameLayout(activity);
        page.addView(author);
        page.addView(caption);
        activity.setContentView(page);

        assertFalse("off to start, nothing changes", ReelNameShadow.look(activity));
        assertEquals(0f, name.getShadowRadius(), 0f);

        Settings.REEL_NAME_SHADOW.save(true);
        assertTrue(ReelNameShadow.look(activity));
        float density = activity.getResources().getDisplayMetrics().density;
        assertEquals(ReelNameShadow.RADIUS_DP * density, name.getShadowRadius(), 0.01f);
        assertEquals(ReelNameShadow.DARK, name.getShadowColor());
        assertEquals("the line under the name too", ReelNameShadow.DARK, line.getShadowColor());
        assertEquals("the caption keeps its own", 0f, caption.getShadowRadius(), 0f);
        assertFalse("a second look changes nothing", ReelNameShadow.look(activity));

        Settings.REEL_NAME_SHADOW.save(false);
        assertTrue(ReelNameShadow.look(activity));
        assertEquals(0f, name.getShadowRadius(), 0f);
        assertEquals("its own shadow back", 0xFF123456, line.getShadowColor());
        assertEquals(1f, line.getShadowRadius(), 0f);
    }
}
