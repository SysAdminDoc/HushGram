/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * The chat menu's buttons (#966): what's saved, where Instagram's call and Blend buttons go when they're bound, and
 * what a line in the menu taps and is called.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class HeaderMenuTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private Context context;

    @Before
    public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        CallButtons.access = model -> model.toString();
        context = RuntimeEnvironment.getApplication();
        HookStatus.clear();
    }

    @After
    public void restore() {
        Settings.CHAT_HEADER_MENU.resetToDefault();
        Settings.HIDE_CALL_BUTTONS.resetToDefault();
        Settings.HIDE_CHAT_BLEND.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        CallButtons.access = CallButtons.PATCHED;
        HeaderMenu.resetForTests();
        HookStatus.clear();
    }

    @Test
    public void whatIsSavedKeepsKnownButtonsOnceInTheirOrder() {
        assertEquals(Arrays.asList("SEEN", "VIDEO_CALL"), HeaderMenu.parse("SEEN, VIDEO_CALL,SEEN,NOT_A_BUTTON,"));
        assertEquals(Collections.emptyList(), HeaderMenu.parse(""));
        assertEquals(Collections.emptyList(), HeaderMenu.parse(null));
        assertEquals("BLEND,HISTORY", HeaderMenu.join(Arrays.asList("BLEND", "HISTORY", "BLEND", "SOMETHING")));
        assertEquals("the list shows the picked first, then the rest in their usual order",
                Arrays.asList("SEEN", "BLEND", "VIDEO_CALL", "AUDIO_CALL", "HISTORY"), HeaderMenu.rows("SEEN,BLEND"));
        assertEquals(HeaderMenu.ACTIONS, HeaderMenu.rows(""));
        assertEquals("the setting starts empty, every button on the bar", "", Settings.CHAT_HEADER_MENU.defaultValue);
    }

    @Test
    public void instagramsKindsMapToTheListsButtons() {
        assertEquals(HeaderMenu.VIDEO_CALL, HeaderMenu.actionOf("VIDEO_CALL"));
        assertEquals(HeaderMenu.VIDEO_CALL, HeaderMenu.actionOf("AI_VIDEO_CALL"));
        assertEquals(HeaderMenu.AUDIO_CALL, HeaderMenu.actionOf("AUDIO_CALL"));
        assertEquals(HeaderMenu.BLEND, HeaderMenu.actionOf("BLEND"));
        for (String kind : CallButtons.CALL_KINDS) assertNotNull(kind, HeaderMenu.actionOf(kind));
        for (String kind : CallButtons.BLEND_KINDS) assertEquals(kind, HeaderMenu.BLEND, HeaderMenu.actionOf(kind));
        for (String kind : new String[]{"INFO", "MORE", "BACK", "ONGOING_VIDEO_CALL", "SOMETHING_NEW"}) {
            assertNull(kind, HeaderMenu.actionOf(kind));
        }
        assertNull(HeaderMenu.actionOf(null));
    }

    /** A button offering both calls goes in with whichever call is picked first. */
    @Test
    public void aButtonForBothCallsTakesTheFirstCallsPlace() {
        assertEquals(1, HeaderMenu.place(Arrays.asList("SEEN", "AUDIO_CALL", "VIDEO_CALL"), HeaderMenu.CALLS));
        assertEquals(0, HeaderMenu.place(Arrays.asList("VIDEO_CALL", "SEEN"), HeaderMenu.CALLS));
        assertEquals(-1, HeaderMenu.place(Arrays.asList("SEEN", "BLEND"), HeaderMenu.CALLS));
        assertEquals(-1, HeaderMenu.place(Arrays.asList("SEEN"), null));
        assertEquals(1, HeaderMenu.place(Arrays.asList("SEEN", "BLEND"), HeaderMenu.BLEND));
    }

    @Test
    public void aPickedButtonGoesIntoTheMenuAsItIsBound() {
        Settings.CHAT_HEADER_MENU.save("BLEND,AUDIO_CALL");
        View audio = new View(context);
        View video = new View(context);
        View blend = new View(context);
        CallButtons.bound(audio, "AUDIO_CALL");
        CallButtons.bound(video, "VIDEO_CALL");
        CallButtons.bound(blend, "BLEND");

        assertEquals(View.GONE, audio.getVisibility());
        assertEquals(HeaderMenu.AUDIO_CALL, HeaderMenu.inMenu(audio));
        assertEquals(View.GONE, blend.getVisibility());
        assertEquals(HeaderMenu.BLEND, HeaderMenu.inMenu(blend));
        assertEquals("a call left out of the menu stays", View.VISIBLE, video.getVisibility());
        assertNull(HeaderMenu.inMenu(video));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(HeaderMenu.MOVED + " 2"));
    }

    /** Hide the call buttons takes a picked call off the bar for good, so the menu doesn't hold it. */
    @Test
    public void aButtonsOwnHideSwitchWinsOverTheMenu() {
        Settings.CHAT_HEADER_MENU.save("VIDEO_CALL,BLEND");
        Settings.HIDE_CALL_BUTTONS.save(true);
        View video = new View(context);
        CallButtons.bound(video, "VIDEO_CALL");
        assertEquals(View.GONE, video.getVisibility());
        assertNull("hidden, not in the menu", HeaderMenu.inMenu(video));

        View blend = new View(context);
        CallButtons.bound(blend, "BLEND");
        assertEquals(HeaderMenu.BLEND, HeaderMenu.inMenu(blend));
        Settings.HIDE_CHAT_BLEND.save(true);
        CallButtons.bound(blend, "BLEND");
        assertEquals(View.GONE, blend.getVisibility());
        assertNull("its own switch takes it out of the menu", HeaderMenu.inMenu(blend));
    }

    @Test
    public void emptyingTheMenuOrPausingGivesTheButtonBackOnTheNextBind() {
        Settings.CHAT_HEADER_MENU.save("AUDIO_CALL");
        View audio = new View(context);
        CallButtons.bound(audio, "AUDIO_CALL");
        assertEquals(View.GONE, audio.getVisibility());

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue("paused, the menu holds nothing", HeaderMenu.picked().isEmpty());
        CallButtons.bound(audio, "AUDIO_CALL");
        assertEquals(View.VISIBLE, audio.getVisibility());
        assertNull(HeaderMenu.inMenu(audio));

        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        CallButtons.bound(audio, "AUDIO_CALL");
        assertEquals(View.GONE, audio.getVisibility());

        Settings.CHAT_HEADER_MENU.resetToDefault();
        CallButtons.bound(audio, "AUDIO_CALL");
        assertEquals(View.VISIBLE, audio.getVisibility());
        assertNull(HeaderMenu.inMenu(audio));
    }

    /** Instagram's icon buttons take taps on the picture inside them, so the menu taps that and reads its name. */
    @Test
    public void aLineTapsTheViewInsideThatListensAndUsesItsName() {
        FrameLayout button = new FrameLayout(context);
        FrameLayout inner = new FrameLayout(context);
        ImageView glyph = new ImageView(context);
        glyph.setImageDrawable(new ColorDrawable(Color.BLACK));
        inner.addView(glyph);
        button.addView(inner);
        final int[] taps = {0};
        glyph.setOnClickListener(tapped -> taps[0]++);
        glyph.setContentDescription("Start video chat");

        View target = HeaderMenu.clickTarget(button);
        assertSame(glyph, target);
        assertEquals("Instagram's own name for it", "Start video chat", HeaderMenu.title(button, target, HeaderMenu.VIDEO_CALL));
        glyph.setContentDescription(null);
        assertEquals("else the list's", "Video call", HeaderMenu.title(button, target, HeaderMenu.VIDEO_CALL));
        assertTrue(target.performClick());
        assertEquals(1, taps[0]);

        Drawable copy = HeaderMenu.glyph(button, Color.RED);
        assertNotNull(copy);
        assertFalse("a copy, so tinting it leaves Instagram's alone", copy == glyph.getDrawable());

        assertNull("nothing listening, nothing to tap", HeaderMenu.clickTarget(new FrameLayout(context)));
        assertNull(HeaderMenu.glyph(new FrameLayout(context), Color.RED));
    }

    @Test
    public void everyButtonHasAName() {
        for (String action : HeaderMenu.ACTIONS) {
            String label = HeaderMenu.label(action);
            assertFalse(action, label.isEmpty());
        }
        assertEquals("Chat history", HeaderMenu.label(HeaderMenu.HISTORY));
        assertEquals("Seen", HeaderMenu.label(HeaderMenu.SEEN));
    }
}
