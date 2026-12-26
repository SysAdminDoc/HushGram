/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.EnumSet;
import java.util.Set;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.BooleanSetting;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The report line of a family whose main switch has switches under it. A main switch that acts on
 * its own reads on with every switch under it off. Turn off double tap to like acts only through
 * the places under it, so it reads off then. A switch under one that's off reads off either way.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class ModifierSwitchReportTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After
    public void restore() {
        for (PatchFamily family : PatchFamily.values()) {
            for (BooleanSetting setting : family.switches) setting.resetToDefault();
        }
    }

    /**
     * Every family with a switch under another of its switches is named here, so a new one gets a
     * decision: does its main switch act on its own, or only through the ones under it?
     */
    @Test
    public void aMainSwitchThatActsOnItsOwnReadsOnWithEverySwitchUnderItOff() {
        Set<PatchFamily> nested = EnumSet.noneOf(PatchFamily.class);
        for (PatchFamily family : PatchFamily.values()) {
            for (BooleanSetting setting : family.switches) if (isUnderAnother(family, setting)) nested.add(family);
        }
        assertEquals(EnumSet.of(PatchFamily.LONG_PRESS_ZOOM, PatchFamily.THREAD_SEEN,
                PatchFamily.GLASS_TAB_BAR, PatchFamily.COMMENT_COPY, PatchFamily.DOUBLE_TAP_LIKE, PatchFamily.ACCENT_COLOR,
                PatchFamily.FULL_SCREEN_BARS, PatchFamily.LIKE_ANIMATION, PatchFamily.STORY_MENTIONS,
                PatchFamily.CHAT_REELS, PatchFamily.FRIENDSHIP_STATUS, PatchFamily.PROFILE_PICTURE,
                PatchFamily.REEL_SCROLLING, PatchFamily.REEL_DECLUTTER, PatchFamily.LAUNCH_SCREEN, PatchFamily.GLASS_CHAT,
                PatchFamily.REEL_DOUBLE_TAP_SKIP, PatchFamily.STORY_RING, PatchFamily.FEED_HOLD_FAST,
                PatchFamily.FEED_SOUND, PatchFamily.FEED_TAP_PAUSE,
                PatchFamily.STORY_VIEWERS, PatchFamily.STORY_SEEN, PatchFamily.STORY_SOUND,
                PatchFamily.STORY_BUTTONS_ROOM, PatchFamily.HOME_TOP_BAR, PatchFamily.CAROUSEL_ARROWS,
                PatchFamily.STORY_SPEED, PatchFamily.SHARED_POST_LOOK, PatchFamily.STORY_FONTS, PatchFamily.SHARE_SHEET,
                PatchFamily.STOP_LOOPING, PatchFamily.STORY_DOWNLOAD, PatchFamily.STORY_TIME, PatchFamily.PHONE_LAYOUT,
                PatchFamily.AI_LABELED_REELS),
                nested);

        for (PatchFamily family : nested) {
            for (BooleanSetting setting : family.switches) setting.save(!isUnderAnother(family, setting));
            String line = line(family);
            if (family == PatchFamily.DOUBLE_TAP_LIKE) {
                assertTrue(line, line.contains(": disabled by its switch ("));
            } else {
                assertTrue(line, line.contains(": on ("));
            }

            for (BooleanSetting setting : family.switches) setting.save(isUnderAnother(family, setting));
            line = line(family);
            assertTrue(line, line.contains(": disabled by its switch ("));
        }
    }

    /**
     * A family is named after its first switch. With that one off and another acting, the line says
     * the family is on through its other switches, not plain on: Swipe through a chat's reels read on
     * with its own switch off while Stop after the chat's reels was on (#979). A switch under the
     * first one, which does nothing while it's off, doesn't count.
     */
    @Test
    public void aFamilyOnWithItsFirstSwitchOffSaysItsOnThroughItsOthers() {
        Settings.STOP_AFTER_CHAT_REELS.save(true);
        Settings.ONLY_RECEIVED_CHAT_REELS.save(true);
        String line = line(PatchFamily.CHAT_REELS);
        assertTrue(line, line.startsWith("Swipe through a chat's reels: on through its other switches (hushgram_swipe_chat_reels=off, "
                + "hushgram_stop_after_chat_reels=on, hushgram_only_received_chat_reels=on,"));

        Settings.STOP_AFTER_CHAT_REELS.save(false);
        line = line(PatchFamily.CHAT_REELS);
        assertTrue("only a switch under the first one: " + line, line.startsWith("Swipe through a chat's reels: disabled by its switch ("));

        Settings.SWIPE_CHAT_REELS.save(true);
        line = line(PatchFamily.CHAT_REELS);
        assertTrue(line, line.startsWith("Swipe through a chat's reels: on (hushgram_swipe_chat_reels=on, "));
        Settings.STOP_AFTER_CHAT_REELS.save(true);
        line = line(PatchFamily.CHAT_REELS);
        assertTrue("the first switch on with the others: " + line, line.startsWith("Swipe through a chat's reels: on (hushgram_swipe_chat_reels=on, "));
    }

    private static boolean isUnderAnother(PatchFamily family, BooleanSetting setting) {
        for (Object parent : setting.getParentSettings()) if (family.switches.contains(parent)) return true;
        return false;
    }

    private static String line(PatchFamily family) {
        return PatchFamily.reportLines(EnumSet.of(family), false).get(0);
    }
}
