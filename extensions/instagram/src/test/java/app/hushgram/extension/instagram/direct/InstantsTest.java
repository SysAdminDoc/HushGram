/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import android.app.Activity;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * What Hide Instants tells Instagram's Instants check, what its two finer switches (#1269) tell the
 * stack in your messages and the viewer at the end of the stack, and when each leaves it to Instagram.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class InstantsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** The Instants viewer's activity, counting each Back it's handed. */
    public static class Viewer extends Activity {
        int backs;

        @SuppressWarnings("deprecation")
        @Override public void onBackPressed() {
            backs++;
        }
    }

    private static final BooleanSupplier THROWS = () -> {
        throw new IllegalStateException("settings went away");
    };

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.HIDE_INSTANTS.save(true);
        Settings.HIDE_EMPTY_INSTANTS.save(true);
        Settings.CLOSE_INSTANTS_AT_END.save(true);
        Instants.resetForTests();
        HookStatus.clear();
    }

    @After
    public void restore() {
        Settings.HIDE_INSTANTS.resetToDefault();
        Settings.HIDE_EMPTY_INSTANTS.resetToDefault();
        Settings.CLOSE_INSTANTS_AT_END.resetToDefault();
        Instants.resetForTests();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @Test
    public void withTheSwitchOnTheCheckAnswersNo() {
        assertTrue(Instants.hide());
        assertTrue(HookStatus.missing(FamilyNames.INSTANTS).toString(), HookStatus.missing(FamilyNames.INSTANTS).isEmpty());
    }

    @Test
    public void offToStartAndOffLeaveItToInstagram() {
        Settings.HIDE_INSTANTS.resetToDefault();
        assertFalse(Settings.HIDE_INSTANTS.get());
        assertFalse(Instants.hide());
        Settings.HIDE_INSTANTS.save(false);
        assertFalse(Instants.hide());
    }

    @Test
    public void pausedAndUnreadyLeaveItToInstagram() {
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Instants.hide());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertFalse(Instants.hide()));

        assertTrue(Instants.hide());
    }

    @Test
    public void aThrowingSwitchLeavesItToInstagramAndIsReported() {
        assertFalse(Instants.hide(THROWS));

        String missing = HookStatus.missing(FamilyNames.INSTANTS).toString();
        assertTrue(missing, missing.contains("'" + Instants.SWITCH + "'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }

    @Test
    public void withHideWhenNoneOnTheAddInstantsCardGoes() {
        assertTrue(Instants.hideEmptyStack());
        assertTrue(Instants.hideEmptyStack());
        assertEquals(2, HookStatus.count(FamilyNames.INSTANTS, Instants.EMPTY_HIDDEN));
        assertTrue(HookStatus.missing(FamilyNames.INSTANTS).toString(), HookStatus.missing(FamilyNames.INSTANTS).isEmpty());
    }

    /** Each switch is its own: Hide Instants off keeps Instants, and the card goes on the finer switch alone. */
    @Test
    public void hideWhenNoneStartsOffAndStandsApartFromHideInstants() {
        Settings.HIDE_EMPTY_INSTANTS.resetToDefault();
        assertFalse(Settings.HIDE_EMPTY_INSTANTS.get());
        assertFalse(Instants.hideEmptyStack());
        assertEquals(0, HookStatus.count(FamilyNames.INSTANTS, Instants.EMPTY_HIDDEN));

        Settings.HIDE_INSTANTS.save(false);
        Settings.HIDE_EMPTY_INSTANTS.save(true);
        assertFalse(Instants.hide());
        assertTrue(Instants.hideEmptyStack());
    }

    @Test
    public void pausedUnreadyAndThrowingLeaveTheCardToInstagram() {
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Instants.hideEmptyStack());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertFalse(Instants.hideEmptyStack()));

        assertFalse(Instants.hideEmptyStack(THROWS));
        String missing = HookStatus.missing(FamilyNames.INSTANTS).toString();
        assertTrue(missing, missing.contains("'" + Instants.EMPTY_SWITCH + "'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }

    /** At the end of the stack the camera stays shut and Back is pressed once the viewer's step is over. */
    @Test
    public void withCloseAfterTheLastOneTheViewerClosesInsteadOfOpeningItsCamera() {
        Viewer activity = Robolectric.buildActivity(Viewer.class).setup().get();
        List<Runnable> posted = new ArrayList<>();
        AtomicLong now = new AtomicLong(10_000);

        assertTrue(Instants.closeAtEnd(activity, () -> true, posted::add, now::get));

        assertEquals("Back waits for the viewer's own step", 1, posted.size());
        assertEquals(0, activity.backs);
        posted.get(0).run();
        assertEquals("Back closes the viewer", 1, activity.backs);
        assertEquals(1, HookStatus.count(FamilyNames.INSTANTS, Instants.CLOSED));
        assertTrue(HookStatus.missing(FamilyNames.INSTANTS).toString(), HookStatus.missing(FamilyNames.INSTANTS).isEmpty());
    }

    /** Both ends of the stack can come in for one viewer: the second skips the camera too, without a second Back. */
    @Test
    public void aSecondEndForAViewerAlreadyClosingPressesNoSecondBack() {
        Viewer viewer = Robolectric.buildActivity(Viewer.class).setup().get();
        Viewer other = Robolectric.buildActivity(Viewer.class).setup().get();
        List<Runnable> posted = new ArrayList<>();
        AtomicLong now = new AtomicLong(10_000);

        assertTrue(Instants.closeAtEnd(viewer, () -> true, posted::add, now::get));
        now.addAndGet(Instants.CLOSING_MILLIS - 1);
        assertTrue(Instants.closeAtEnd(viewer, () -> true, posted::add, now::get));
        assertEquals(1, posted.size());
        assertEquals(1, HookStatus.count(FamilyNames.INSTANTS, Instants.CLOSING));

        assertTrue("another viewer closes on its own", Instants.closeAtEnd(other, () -> true, posted::add, now::get));
        assertEquals(2, posted.size());

        now.addAndGet(Instants.CLOSING_MILLIS);
        assertTrue("a later stack of the same viewer closes again", Instants.closeAtEnd(other, () -> true, posted::add, now::get));
        assertEquals(3, posted.size());
    }

    @Test
    public void offNoViewerPausedAndUnreadyLeaveTheCameraToInstagram() {
        Viewer activity = Robolectric.buildActivity(Viewer.class).setup().get();
        List<Runnable> posted = new ArrayList<>();
        AtomicLong now = new AtomicLong(10_000);

        Settings.CLOSE_INSTANTS_AT_END.resetToDefault();
        assertFalse(Settings.CLOSE_INSTANTS_AT_END.get());
        assertFalse(Instants.closeAtEnd(activity));
        Settings.CLOSE_INSTANTS_AT_END.save(true);

        assertFalse(Instants.closeAtEnd(null, () -> true, posted::add, now::get));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(Instants.closeAtEnd(activity));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertFalse(Instants.closeAtEnd(activity)));

        assertEquals(0, posted.size());
        assertEquals(0, activity.backs);
        assertEquals(0, HookStatus.count(FamilyNames.INSTANTS, Instants.CLOSED));
    }

    @Test
    public void aThrowingCloseLeavesTheCameraToInstagramAndIsReported() {
        Viewer activity = Robolectric.buildActivity(Viewer.class).setup().get();
        List<Runnable> posted = new ArrayList<>();

        assertFalse(Instants.closeAtEnd(activity, THROWS, posted::add, () -> 0L));
        assertFalse(Instants.closeAtEnd(activity, () -> true, task -> {
            throw new IllegalStateException("no main thread");
        }, () -> 0L));

        assertEquals(0, posted.size());
        assertTrue("a close that failed isn't counted as closing", Instants.closeAtEnd(activity, () -> true, posted::add, () -> 0L));
        assertEquals(1, posted.size());
        String missing = HookStatus.missing(FamilyNames.INSTANTS).toString();
        assertTrue(missing, missing.contains("'" + Instants.CLOSE + "'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }

    /** A viewer already gone by the time Back would be pressed is left alone. */
    @Test
    public void aViewerFinishedBeforeBackIsLeftAlone() {
        Viewer activity = Robolectric.buildActivity(Viewer.class).setup().get();
        List<Runnable> posted = new ArrayList<>();

        assertTrue(Instants.closeAtEnd(activity, () -> true, posted::add, () -> 0L));
        activity.finish();
        posted.get(0).run();

        assertEquals(0, activity.backs);
        assertTrue(HookStatus.missing(FamilyNames.INSTANTS).toString(), HookStatus.missing(FamilyNames.INSTANTS).isEmpty());
    }
}
