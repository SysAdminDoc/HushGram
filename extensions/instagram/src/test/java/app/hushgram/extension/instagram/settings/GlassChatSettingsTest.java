/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.*;
import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;
import java.util.Collections;
import java.util.EnumSet;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Glass in chats (#449): a switch under Messages, and the stories' reply box one under Stories (#391), off to start. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@SuppressWarnings("deprecation")
public class GlassChatSettingsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private ActivityController<Activity> controller;
    private HushgramPreferenceFragment page;

    @Before public void prepare() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
        resetAll();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
    }
    @After public void close() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        PatchFamily.inBuildForTests = null;
        resetAll();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
    }
    private void open(boolean installed) throws Exception {
        PatchFamily.inBuildForTests = installed ? EnumSet.of(PatchFamily.GLASS_CHAT) : EnumSet.noneOf(PatchFamily.class);
        controller = Robolectric.buildActivity(Activity.class).setup();
        page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
    }
    private static BooleanSetting[] all() {
        return new BooleanSetting[]{Settings.GLASS_CHAT, Settings.GLASS_CHAT_TOP_BAR, Settings.GLASS_STORY_REPLY_BOX,
                Settings.GLASS_CHAT_BUTTONS, Settings.HELD_MESSAGE_BLUR, Settings.CHAT_BACKGROUND};
    }
    private static void resetAll() {
        for (BooleanSetting each : all()) each.resetToDefault();
        for (IntegerSetting each : sliders()) each.resetToDefault();
    }
    private static IntegerSetting[] sliders() {
        return new IntegerSetting[]{Settings.GLASS_CHAT_TOP_BAR_OPACITY, Settings.GLASS_CHAT_BOX_OPACITY};
    }
    @Test public void missingPatchHasNoRow() throws Exception {
        open(false);
        for (BooleanSetting each : all()) assertNull(page.getPreferenceScreen().findPreference(each.key));
        for (IntegerSetting each : sliders()) {
            assertNull(each.key, page.getPreferenceScreen().findPreference(each.key));
            assertFalse(each.key, ConfigurationBackup.eligible().containsKey(each.key));
        }
    }
    /**
     * A tint slider each for a chat's top bar and its message bar (#688), right after the top bar's switch,
     * 0% to 150% of the standard look, shown at once and backed up. Each names the switch it waits on.
     */
    @Test public void theTintSlidersSitRightAfterTheTopBarSwitch() throws Exception {
        open(true);
        PreferenceCategory messages = categoryHolding(page.getPreferenceScreen(),
                page.getPreferenceScreen().findPreference(Settings.GLASS_CHAT_TOP_BAR.key));
        assertNotNull(messages);
        int topBarAt = -1;
        for (int i = 0; i < messages.getPreferenceCount(); i++) {
            if (Settings.GLASS_CHAT_TOP_BAR.key.equals(messages.getPreference(i).getKey())) topBarAt = i;
        }
        assertTrue(topBarAt >= 0);
        String[] titles = {"Top bar tint in chats", "Message bar tint"};
        HushgramPreferenceFragment.SliderRow[] rows = new HushgramPreferenceFragment.SliderRow[2];
        for (int i = 0; i < 2; i++) {
            IntegerSetting slider = sliders()[i];
            Preference found = messages.getPreference(topBarAt + 1 + i);
            assertEquals(titles[i], slider.key, found.getKey());
            assertTrue(titles[i], found instanceof HushgramPreferenceFragment.SliderRow);
            rows[i] = (HushgramPreferenceFragment.SliderRow) found;
            assertEquals(titles[i], String.valueOf(found.getTitle()));
            assertEquals(titles[i], 100, (int) slider.defaultValue);
            assertFalse("a change shows on the glass at once", slider.rebootApp);
            assertTrue(ConfigurationBackup.eligible().containsKey(slider.key));
            assertEquals("Turn on Glass in chats to use this slider.", String.valueOf(found.getSummary()));
        }
        assertEquals(Collections.singletonList(Settings.GLASS_CHAT_TOP_BAR), Settings.GLASS_CHAT_TOP_BAR_OPACITY.getParentSettings());
        assertEquals(Collections.singletonList(Settings.GLASS_CHAT), Settings.GLASS_CHAT_BOX_OPACITY.getParentSettings());

        ((SwitchPreference) page.getPreferenceScreen().findPreference(Settings.GLASS_CHAT.key)).setChecked(true);
        ShadowLooper.idleMainLooper();
        for (HushgramPreferenceFragment.SliderRow row : rows) assertEquals("100% (standard)", String.valueOf(row.getSummary()));

        rows[1].choose(30);
        ShadowLooper.idleMainLooper();
        assertEquals(30, (int) Settings.GLASS_CHAT_BOX_OPACITY.savedValue());
        assertEquals("30%", String.valueOf(rows[1].getSummary()));
        rows[0].choose(150);
        ShadowLooper.idleMainLooper();
        assertEquals(150, (int) Settings.GLASS_CHAT_TOP_BAR_OPACITY.savedValue());

        ((SwitchPreference) page.getPreferenceScreen().findPreference(Settings.GLASS_CHAT_TOP_BAR.key)).setChecked(false);
        ShadowLooper.idleMainLooper();
        assertEquals("Turn on Glass top bar in chats to use this slider.", String.valueOf(rows[0].getSummary()));
        assertEquals("the message bar's slider stays", "30%", String.valueOf(rows[1].getSummary()));
    }
    /**
     * The top bar's glass (#670) sits under Glass in chats and starts on, so turning Glass in chats on looks as before.
     * Every row sits under Liquid glass now (#912), Glass reply box on stories included, with Soft fade in the patch too.
     */
    @Test public void theSwitchesSitUnderLiquidGlass() throws Exception {
        open(true);
        String[] titles = {"Glass in chats", "Glass top bar in chats", "Glass reply box on stories",
                "Glass buttons in chats", "Blur the chat behind a held message", "Chat background"};
        String[] sections = {"Liquid glass", "Liquid glass", "Liquid glass", "Liquid glass", "Liquid glass",
                "Messages"};
        boolean[] starts = {false, true, false, true, false, false};
        BooleanSetting[] switches = all();
        for (int i = 0; i < switches.length; i++) {
            SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(switches[i].key);
            assertNotNull(titles[i], row);
            assertEquals(titles[i], row.getTitle().toString());
            PreferenceCategory section = categoryHolding(page.getPreferenceScreen(), row);
            assertNotNull(section);
            assertEquals(sections[i], section.getTitle().toString());
            assertEquals(titles[i], starts[i], row.isChecked());
            assertEquals(titles[i], starts[i], switches[i].get());
            assertTrue(ConfigurationBackup.eligible().containsKey(switches[i].key));
            row.setChecked(!starts[i]);
            assertEquals(titles[i], !starts[i], switches[i].get());
        }
        assertEquals(Collections.singletonList(Settings.GLASS_CHAT), Settings.GLASS_CHAT_TOP_BAR.getParentSettings());
        assertEquals(Collections.singletonList(Settings.GLASS_CHAT), Settings.GLASS_CHAT_BUTTONS.getParentSettings());
        assertTrue("the held message blur works without the glass", Settings.HELD_MESSAGE_BLUR.getParentSettings().isEmpty());
        assertTrue("and so does the chat background (#949)", Settings.CHAT_BACKGROUND.getParentSettings().isEmpty());
        java.util.List<Object> family = new java.util.ArrayList<>(java.util.Arrays.asList(switches));
        family.add(Settings.GLASS_SOFT_FADE);
        family.add(Settings.GLASS_CHAT_NAME_SHADOW);
        family.add(Settings.GLASS_CHAT_BOX_RIM);
        assertEquals(family, new java.util.ArrayList<Object>(PatchFamily.GLASS_CHAT.switches));
    }
    /**
     * #966: Shadow behind a chat's name comes right after the held message blur, starts off, waits on the top bar's
     * glass, which is what passes under the name, and is backed up.
     */
    @Test public void theNameShadowFollowsTheHeldBlurAndWaitsOnTheTopBar() throws Exception {
        try {
            open(true);
            Preference held = page.getPreferenceScreen().findPreference(Settings.HELD_MESSAGE_BLUR.key);
            PreferenceCategory glass = categoryHolding(page.getPreferenceScreen(), held);
            assertNotNull(glass);
            int heldAt = -1;
            for (int i = 0; i < glass.getPreferenceCount(); i++) {
                if (glass.getPreference(i) == held) heldAt = i;
            }
            SwitchPreference row = (SwitchPreference) glass.getPreference(heldAt + 1);
            assertEquals(Settings.GLASS_CHAT_NAME_SHADOW.key, row.getKey());
            assertEquals("Shadow behind a chat's name", String.valueOf(row.getTitle()));
            assertEquals("Puts a soft shadow behind the name at the top of a chat and the line under it, so they stay "
                    + "easy to read over messages passing under the glass.", String.valueOf(row.getSummary()));
            assertFalse(row.isChecked());
            assertEquals(Boolean.FALSE, Settings.GLASS_CHAT_NAME_SHADOW.defaultValue);
            assertEquals(Collections.singletonList(Settings.GLASS_CHAT_TOP_BAR), Settings.GLASS_CHAT_NAME_SHADOW.getParentSettings());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_CHAT_NAME_SHADOW.key));
            row.setChecked(true);
            assertTrue(Settings.GLASS_CHAT_NAME_SHADOW.get());
        } finally {
            Settings.GLASS_CHAT_NAME_SHADOW.resetToDefault();
        }
    }
    /**
     * Discussion #966: Rim around the message bar comes right after the name's shadow, starts off, waits on Glass in
     * chats, whose message bar it draws round, shows at once and is backed up.
     */
    @Test public void theMessageBarRimFollowsTheNameShadowAndWaitsOnGlassInChats() throws Exception {
        try {
            open(true);
            Preference shadow = page.getPreferenceScreen().findPreference(Settings.GLASS_CHAT_NAME_SHADOW.key);
            PreferenceCategory glass = categoryHolding(page.getPreferenceScreen(), shadow);
            assertNotNull(glass);
            int shadowAt = -1;
            for (int i = 0; i < glass.getPreferenceCount(); i++) {
                if (glass.getPreference(i) == shadow) shadowAt = i;
            }
            SwitchPreference row = (SwitchPreference) glass.getPreference(shadowAt + 1);
            assertEquals(Settings.GLASS_CHAT_BOX_RIM.key, row.getKey());
            assertEquals("Rim around the message bar", String.valueOf(row.getTitle()));
            assertEquals("Draws a clear line around a chat's message bar, so it stands out over a busy chat theme or a "
                    + "bright photo.", String.valueOf(row.getSummary()));
            assertEquals(Settings.GLASS_STORY_REPLY_BOX.key, glass.getPreference(shadowAt + 2).getKey());
            assertFalse(row.isChecked());
            assertEquals(Boolean.FALSE, Settings.GLASS_CHAT_BOX_RIM.defaultValue);
            assertFalse("a change shows on the glass at once", Settings.GLASS_CHAT_BOX_RIM.rebootApp);
            assertEquals(Collections.singletonList(Settings.GLASS_CHAT), Settings.GLASS_CHAT_BOX_RIM.getParentSettings());
            assertTrue(ConfigurationBackup.eligible().containsKey(Settings.GLASS_CHAT_BOX_RIM.key));
            row.setChecked(true);
            assertTrue(Settings.GLASS_CHAT_BOX_RIM.get());
        } finally {
            Settings.GLASS_CHAT_BOX_RIM.resetToDefault();
        }
    }
    /** #684: the round buttons' switch and the held message blur come right after the two tint sliders. */
    @Test public void theButtonsAndHeldBlurSwitchesFollowTheTintSliders() throws Exception {
        open(true);
        PreferenceCategory messages = categoryHolding(page.getPreferenceScreen(),
                page.getPreferenceScreen().findPreference(Settings.GLASS_CHAT_TOP_BAR.key));
        assertNotNull(messages);
        int boxTintAt = -1;
        for (int i = 0; i < messages.getPreferenceCount(); i++) {
            if (Settings.GLASS_CHAT_BOX_OPACITY.key.equals(messages.getPreference(i).getKey())) boxTintAt = i;
        }
        assertTrue(boxTintAt >= 0);
        assertEquals(Settings.GLASS_CHAT_BUTTONS.key, messages.getPreference(boxTintAt + 1).getKey());
        assertEquals(Settings.HELD_MESSAGE_BLUR.key, messages.getPreference(boxTintAt + 2).getKey());
        assertEquals("Hold a message and the rest of the chat blurs behind it and its reactions. Needs Android 12 or newer.",
                String.valueOf(messages.getPreference(boxTintAt + 2).getSummary()));
    }
    private static PreferenceCategory categoryHolding(PreferenceGroup group, Preference row) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference child = group.getPreference(i);
            if (child instanceof PreferenceCategory) {
                PreferenceCategory category = (PreferenceCategory) child;
                for (int j = 0; j < category.getPreferenceCount(); j++) {
                    if (category.getPreference(j) == row) return category;
                }
            }
            if (child instanceof PreferenceGroup) {
                PreferenceCategory found = categoryHolding((PreferenceGroup) child, row);
                if (found != null) return found;
            }
        }
        return null;
    }
}
