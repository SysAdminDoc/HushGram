/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Start Reels on Following (#1055): when the Reels tab says yes to Following, and when it leaves it alone. */
@RunWith(RobolectricTestRunner.class)
public class ReelsFollowingStartTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** Instagram's lane class, as the switch hands it over: an enum named by its lanes. */
    enum Lane { FOR_YOU, FOLLOWING, FRIENDS }

    @Before
    public void setUp() {
        forget();
        HookStatus.clear();
    }

    @After
    public void tearDown() {
        Settings.REELS_START_ON_FOLLOWING.resetToDefault();
        PauseForTests.resume();
        forget();
        HookStatus.clear();
    }

    @Test
    public void startsOffAndKeepsInstagramsAnswer() {
        assertFalse("a new switch starts off", Settings.REELS_START_ON_FOLLOWING.get());
        ReelsFollowingStart.lane(Lane.FOLLOWING);
        assertFalse("off, the tab opens where Instagram builds it", ReelsFollowingStart.following(0));
        assertTrue("Instagram's own yes is kept", ReelsFollowingStart.following(1));
    }

    @Test
    public void waitsForFollowingToBePickedOnce() {
        Settings.REELS_START_ON_FOLLOWING.save(true);
        assertFalse("an account never seen on Following keeps its first lane", ReelsFollowingStart.following(0));
        assertEquals(1, HookStatus.count(FamilyNames.REEL_DECLUTTER, ReelsFollowingStart.COUNT_NOT_OFFERED));

        ReelsFollowingStart.lane(Lane.FOR_YOU);
        ReelsFollowingStart.lane(Lane.FRIENDS);
        assertFalse("other lanes don't count", ReelsFollowingStart.following(0));

        ReelsFollowingStart.lane(Lane.FOLLOWING);
        assertTrue("after a tap on Following, the tab opens there", ReelsFollowingStart.following(0));
        assertEquals(1, HookStatus.count(FamilyNames.REEL_DECLUTTER, ReelsFollowingStart.COUNT_STARTED));
    }

    @Test
    public void rememberedAcrossStarts() {
        ReelsFollowingStart.lane(Lane.FOLLOWING);
        assertTrue("the pick is saved", store().getBoolean(ReelsFollowingStart.KEY_OFFERED, false));

        // A restart forgets what was read and keeps the store.
        ReelsFollowingStart.forgetForTests();
        Settings.REELS_START_ON_FOLLOWING.save(true);
        assertTrue("a pick made before the switch went on, and before a restart, counts",
                ReelsFollowingStart.following(0));
    }

    @Test
    public void pauseKeepsInstagramsAnswer() {
        Settings.REELS_START_ON_FOLLOWING.save(true);
        ReelsFollowingStart.lane(Lane.FOLLOWING);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused, nothing changes", ReelsFollowingStart.following(0));
        assertTrue(ReelsFollowingStart.following(1));
        PauseForTests.resume();
        assertTrue(ReelsFollowingStart.following(0));
    }

    @Test
    public void anythingElseIsIgnored() {
        Settings.REELS_START_ON_FOLLOWING.save(true);
        ReelsFollowingStart.lane(null);
        ReelsFollowingStart.lane("FOLLOWING");
        ReelsFollowingStart.lane(new Object());
        assertFalse("only the lane enum counts", ReelsFollowingStart.following(0));
        assertFalse(store().contains(ReelsFollowingStart.KEY_OFFERED));
    }

    @Test
    public void beforeTheAppStartsNothingBreaks() {
        Settings.REELS_START_ON_FOLLOWING.save(true);
        SettingsContextRule.withoutContext(() -> {
            ReelsFollowingStart.lane(Lane.FOLLOWING);
            assertFalse("settings not read yet, Instagram's answer stands", ReelsFollowingStart.following(0));
            assertTrue(ReelsFollowingStart.following(1));
        });
    }

    private static android.content.SharedPreferences store() {
        return RuntimeEnvironment.getApplication()
                .getSharedPreferences(ReelsFollowingStart.STORE, Context.MODE_PRIVATE);
    }

    private static void forget() {
        store().edit().clear().commit();
        ReelsFollowingStart.forgetForTests();
    }
}
