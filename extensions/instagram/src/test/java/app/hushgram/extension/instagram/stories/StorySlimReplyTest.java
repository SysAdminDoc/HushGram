/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;

/** Slimmer reply bar on stories (#1145): the box loses its outline, its words take the look, and all of it comes back. */
@RunWith(RobolectricTestRunner.class)
public class StorySlimReplyTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After
    public void restore() {
        Settings.SLIM_STORY_REPLY_BAR.resetToDefault();
        StorySlimReply.forgetForTests();
    }

    @Test
    public void theBoxTakesTheLookAndGetsItAllBack() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout box = new FrameLayout(context);
        Drawable outline = new ColorDrawable(Color.WHITE);
        box.setBackground(outline);
        LinearLayout row = new LinearLayout(context);
        EditText words = new EditText(context);
        words.setHint("Send message");
        words.setTextSize(TypedValue.COMPLEX_UNIT_PX, 40f);
        words.setHintTextColor(Color.WHITE);
        row.addView(words);
        box.addView(row);
        int hint = words.getHintTextColors().getDefaultColor();

        StorySlimReply.slim(box);

        assertNull("the outline goes", box.getBackground());
        assertTrue(words.getCompoundDrawablesRelative()[0] instanceof StorySlimReply.Icon);
        assertEquals(44f, words.getTextSize(), 0.01f);
        assertEquals(StorySlimReply.TEXT_ALPHA, Color.alpha(words.getHintTextColors().getDefaultColor()));
        StorySlimReply.slim(box);
        assertEquals("a second frame changes nothing more", 44f, words.getTextSize(), 0.01f);

        StorySlimReply.unslimAll();

        assertSame(outline, box.getBackground());
        assertNull(words.getCompoundDrawablesRelative()[0]);
        assertEquals(40f, words.getTextSize(), 0.01f);
        assertEquals(hint, words.getHintTextColors().getDefaultColor());
    }

    @Test
    public void theSwitchStartsOff() {
        assertEquals(false, StorySlimReply.on());
        Settings.SLIM_STORY_REPLY_BAR.save(true);
        assertTrue(StorySlimReply.on());
    }
}
