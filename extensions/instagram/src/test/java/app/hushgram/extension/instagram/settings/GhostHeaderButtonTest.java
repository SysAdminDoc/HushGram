/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;

import java.util.EnumSet;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import app.hushgram.extension.instagram.download.FeedDownloadButton;
import app.hushgram.extension.instagram.reels.HomeHeader;
import app.hushgram.extension.instagram.reels.MessagesHeaderButton;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;
import instagram.features.feed.mainfeed.actionbar.MainFeedActionBar;

/** The Ghost mode button on Home's header: where it goes, what its tap does, and when it stays out. */
@RunWith(RobolectricTestRunner.class)
public class GhostHeaderButtonTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private Context context;
    private MainFeedActionBar header;
    private LinearLayout row;
    private ImageView inbox;
    private View heart;

    @Before public void prepare() {
        context = RuntimeEnvironment.getApplication();
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.THREAD_SEEN, PatchFamily.TYPING);
        header = new MainFeedActionBar(context);
        row = new LinearLayout(context);
        heart = new View(context);
        inbox = new ImageView(context);
        inbox.setPaddingRelative(7, 9, 7, 9);
        row.addView(heart);
        row.addView(inbox);
        header.addView(row);
        header.setDirectInbox(inbox);
        HookStatus.clear();
    }

    @After public void restore() {
        HomeHeader.standInEndRowForTests(null);
        PatchFamily.inBuildForTests = null;
        Settings.GHOST_BUTTON_ON_HOME.resetToDefault();
        Settings.READ_WITHOUT_SEEN_RECEIPT.resetToDefault();
        Settings.HIDE_TYPING.resetToDefault();
        Settings.GHOST_MODE_PICKS.resetToDefault();
        Settings.GHOST_MODE_UNTIL.resetToDefault();
        GhostMode.resetForTests();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    private ImageView ghost() {
        return ghostIn(row);
    }

    private static ImageView ghostIn(LinearLayout row) {
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child instanceof ImageView && ((ImageView) child).getDrawable() instanceof GhostHeaderButton.Ghost) {
                return (ImageView) child;
            }
        }
        return null;
    }

    @Test public void theSwitchStartsOffAndAddsNothingToTheHeader() {
        assertEquals(Boolean.FALSE, Settings.GHOST_BUTTON_ON_HOME.defaultValue);
        assertTrue(Settings.GHOST_BUTTON_ON_HOME.rebootApp);
        GhostHeaderButton.place(header);
        assertNull(ghost());
        assertEquals(2, row.getChildCount());
    }

    @Test public void withTheSwitchOnTheButtonSitsBesideMessagesAndIsNotAddedTwice() {
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        GhostHeaderButton.place(header);
        ImageView button = ghost();
        assertNotNull(button);
        assertEquals("right before Messages", row.indexOfChild(inbox) - 1, row.indexOfChild(button));
        assertEquals(3, row.getChildCount());
        assertEquals("Messages' padding", 7, button.getPaddingStart());
        assertEquals("Messages' padding", 9, button.getPaddingTop());
        assertEquals("Ghost mode", String.valueOf(button.getContentDescription()));
        AccessibilityNodeInfo read = button.createAccessibilityNodeInfo();
        assertEquals("a switch to TalkBack", Switch.class.getName(), String.valueOf(read.getClassName()));
        assertTrue(read.isCheckable());
        assertFalse("off", read.isChecked());
        GhostHeaderButton.place(header);
        assertSame(button, ghost());
        assertEquals(3, row.getChildCount());
        assertEquals(List.of(FamilyNames.REELS_TAB + ": invoked 0, 0 found, 0 missing. Counted: "
                + GhostHeaderButton.PLACED + " 1"), HookStatus.report());
    }

    /**
     * The ghost takes the header theme's icon color, so a dark Instagram on a phone in light mode
     * gets a light ghost, not the dark one the phone's mode would pick.
     */
    @Test public void theGhostTakesTheHeadersIconColorNotThePhonesMode() {
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        Context dark = new ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault);
        MainFeedActionBar darkHeader = new MainFeedActionBar(dark);
        LinearLayout darkRow = new LinearLayout(dark);
        ImageView darkInbox = new ImageView(dark);
        darkRow.addView(darkInbox);
        darkHeader.addView(darkRow);
        darkHeader.setDirectInbox(darkInbox);

        GhostHeaderButton.place(darkHeader);

        GhostHeaderButton.Ghost icon = (GhostHeaderButton.Ghost) ghostIn(darkRow).getDrawable();
        assertEquals(FeedDownloadButton.iconColor(dark), icon.color());
        assertTrue("a light ghost on the dark theme", Color.luminance(icon.color()) > 0.5f);
    }

    @Test public void aTapTurnsEveryGhostSwitchOnAndOffAndTheIconFollows() {
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        GhostHeaderButton.place(header);
        ImageView button = ghost();
        GhostHeaderButton.Ghost icon = (GhostHeaderButton.Ghost) button.getDrawable();
        assertFalse(icon.isOn());

        button.performClick();
        assertTrue(Settings.READ_WITHOUT_SEEN_RECEIPT.savedValue());
        assertTrue(Settings.HIDE_TYPING.savedValue());
        assertTrue(icon.isOn());
        assertEquals("Ghost mode", String.valueOf(button.getContentDescription()));
        assertTrue("read as on", button.createAccessibilityNodeInfo().isChecked());

        button.performClick();
        assertFalse(Settings.READ_WITHOUT_SEEN_RECEIPT.savedValue());
        assertFalse(Settings.HIDE_TYPING.savedValue());
        assertFalse(icon.isOn());
        assertFalse("read as off", button.createAccessibilityNodeInfo().isChecked());
    }

    @Test public void theIconShowsGhostModeTurnedOnElsewhere() {
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        GhostHeaderButton.place(header);
        GhostHeaderButton.Ghost icon = (GhostHeaderButton.Ghost) ghost().getDrawable();
        Settings.READ_WITHOUT_SEEN_RECEIPT.save(true);
        assertFalse("one of two is not Ghost mode", icon.isOn());
        Settings.HIDE_TYPING.save(true);
        assertTrue(icon.isOn());
    }

    /** #251: with one switch picked, a tap turns only that one and the icon follows only it. */
    @Test public void aTapTurnsOnlyThePickedSwitchesAndTheIconFollowsThem() {
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        Settings.GHOST_MODE_PICKS.save(Settings.HIDE_TYPING.key);
        GhostHeaderButton.place(header);
        ImageView button = ghost();
        GhostHeaderButton.Ghost icon = (GhostHeaderButton.Ghost) button.getDrawable();
        button.performClick();
        assertTrue(Settings.HIDE_TYPING.savedValue());
        assertFalse("left out, so left alone", Settings.READ_WITHOUT_SEEN_RECEIPT.savedValue());
        assertTrue(icon.isOn());
        Settings.GHOST_MODE_PICKS.resetToDefault();
        assertFalse("picking all again shows it off, since one of the two is off", icon.isOn());
    }

    @Test public void pauseTakesTheButtonOutAndStopsATap() {
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        GhostHeaderButton.place(header);
        ImageView button = ghost();
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);

        button.performClick();
        assertFalse("a paused tap leaves Ghost mode alone", Settings.HIDE_TYPING.savedValue());
        GhostHeaderButton.place(header);
        assertNull(ghost());
        assertEquals(2, row.getChildCount());
    }

    @Test public void turningTheSwitchOffTakesTheButtonOutAtTheNextDraw() {
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        GhostHeaderButton.place(header);
        assertNotNull(ghost());
        Settings.GHOST_BUTTON_ON_HOME.save(false);
        GhostHeaderButton.place(header);
        assertNull(ghost());
    }

    @Test public void withNoGhostPatchInTheBuildThereIsNoButton() {
        PatchFamily.inBuildForTests = EnumSet.noneOf(PatchFamily.class);
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        GhostHeaderButton.place(header);
        assertNull(ghost());
    }

    @Test public void aHeaderWithoutAMessagesButtonIsLeftAloneAndCounted() {
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        header.setDirectInbox(null);
        GhostHeaderButton.place(header);
        assertNull(ghost());
        assertEquals(List.of(FamilyNames.REELS_TAB + ": invoked 0, 0 found, 0 missing. Counted: "
                + GhostHeaderButton.NO_ANCHOR + " 1"), HookStatus.report());

        header.setDirectInbox(new ImageView(context));
        GhostHeaderButton.place(header);
        assertNull("a Messages button with no parent", ghost());
    }

    /** Messages is on the tab bar for some accounts on 450, so the header has no Messages button to sit beside. */
    @Test public void withoutMessagesOnTheHeaderTheButtonGoesAtTheEndOfTheEndRow() {
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        LinearLayout end = new LinearLayout(context);
        ImageView bell = new ImageView(context);
        bell.setPaddingRelative(5, 6, 5, 6);
        end.addView(bell);
        header.addView(end);
        header.setDirectInbox(null);
        HomeHeader.standInEndRowForTests(asked -> asked == header ? end : null);

        GhostHeaderButton.place(header);
        ImageView button = ghostIn(end);
        assertNotNull(button);
        assertNull("nothing goes in Messages' old row", ghost());
        assertEquals("at the end of the row", 1, end.indexOfChild(button));
        assertEquals("a neighbor's padding", 5, button.getPaddingStart());
        assertEquals("a neighbor's padding", 6, button.getPaddingTop());
        GhostHeaderButton.place(header);
        assertSame(button, ghostIn(end));
        assertEquals(2, end.getChildCount());
        assertEquals(List.of(FamilyNames.REELS_TAB + ": invoked 0, 0 found, 0 missing. Counted: "
                + GhostHeaderButton.PLACED_AT_END + " 1"), HookStatus.report());

        Settings.GHOST_BUTTON_ON_HOME.save(false);
        GhostHeaderButton.place(header);
        assertNull(ghostIn(end));
        assertEquals(1, end.getChildCount());
    }

    @Test public void anEmptyEndRowGetsTheButtonWithItsOwnPadding() {
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        LinearLayout end = new LinearLayout(context);
        header.addView(end);
        header.setDirectInbox(null);
        HomeHeader.standInEndRowForTests(asked -> end);

        GhostHeaderButton.place(header);
        ImageView button = ghostIn(end);
        assertNotNull(button);
        int pad = Math.round(10 * context.getResources().getDisplayMetrics().density);
        assertEquals(pad, button.getPaddingStart());
        assertEquals(pad, button.getPaddingBottom());
    }

    @Test public void withMessagesOnTheHeaderTheButtonStaysBesideItOverTheEndRow() {
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        LinearLayout end = new LinearLayout(context);
        header.addView(end);
        HomeHeader.standInEndRowForTests(asked -> end);

        GhostHeaderButton.place(header);
        assertNull(ghostIn(end));
        assertEquals("right before Messages", row.indexOfChild(inbox) - 1, row.indexOfChild(ghost()));
    }

    /** The ghost sits right before Messages, so it goes right before HushGram's Messages button where Instagram's isn't on the header (#156). */
    @Test public void withHushGramsMessagesButtonTheGhostGoesRightBeforeIt() {
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        Settings.MESSAGES_BUTTON_ON_HOME.save(true);
        MessagesHeaderButton.standInIconForTests(on -> new ColorDrawable(Color.BLACK));
        LinearLayout end = new LinearLayout(context);
        ImageView bell = new ImageView(context);
        end.addView(bell);
        header.addView(end);
        header.setDirectInbox(null);
        HomeHeader.standInEndRowForTests(asked -> asked == header ? end : null);
        try {
            ActivityController<Activity> screen = Robolectric.buildActivity(Activity.class).setup();
            screen.get().setContentView(header);
            GhostHeaderButton.drew(header);
            ShadowLooper.idleMainLooper();

            ImageView messages = MessagesHeaderButton.in(end);
            assertNotNull(messages);
            assertEquals("bell, ghost, Messages", 3, end.getChildCount());
            assertSame(bell, end.getChildAt(0));
            assertSame(ghostIn(end), end.getChildAt(1));
            assertSame(messages, end.getChildAt(2));
            String report = String.join("\n", HookStatus.report());
            assertTrue(report, report.contains(GhostHeaderButton.PLACED + " 1"));
            assertFalse(report, report.contains(GhostHeaderButton.PLACED_AT_END));
            screen.close();
        } finally {
            MessagesHeaderButton.standInIconForTests(null);
            Settings.MESSAGES_BUTTON_ON_HOME.resetToDefault();
        }
    }

    @Test public void aViewWithNoMessagesGetterIsLeftAlone() {
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        GhostHeaderButton.place(new View(context));
        assertNull(ghost());
    }

    @Test public void theHookPlacesTheButtonOnceTheMainLooperRuns() throws Exception {
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        // A view posts behind its own attach, so the header goes on a window as it is on Home.
        ActivityController<Activity> screen = Robolectric.buildActivity(Activity.class).setup();
        screen.get().setContentView(header);
        GhostHeaderButton.drew(header);
        ShadowLooper.idleMainLooper();
        assertNotNull(ghost());
        GhostHeaderButton.drew(null);
        screen.close();
    }

    /** The real dialog closing is all it takes for a button switched off in it to go (#492). */
    @Test public void closingTheSettingsDialogTakesOutAButtonSwitchedOffInIt() throws Exception {
        ActivityController<Activity> screen = Robolectric.buildActivity(Activity.class).setup();
        screen.get().setContentView(header);
        Settings.GHOST_BUTTON_ON_HOME.save(true);
        GhostHeaderButton.drew(header);
        ShadowLooper.idleMainLooper();
        assertNotNull(ghost());

        SettingsDialog dialog = new SettingsDialog();
        dialog.show(screen.get().getFragmentManager(), "settings");
        screen.get().getFragmentManager().executePendingTransactions();
        Utils.awaitBackgroundTasksForTests();
        ShadowLooper.idleMainLooper();

        Settings.GHOST_BUTTON_ON_HOME.save(false);
        ShadowLooper.idleMainLooper();
        assertNotNull("nothing drew the header yet", ghost());

        dialog.dismiss();
        screen.get().getFragmentManager().executePendingTransactions();
        ShadowLooper.idleMainLooper();
        assertNull(ghost());
        assertEquals(2, row.getChildCount());
        screen.close();
    }

    // ---------------------------------------------------------------- for a while

    private final long[] elapsed = {5_000_000L};
    private final long[] wall = {1_800_000_000_000L};
    private final int[] boot = {7};

    private void clocks() {
        GhostMode.elapsed = () -> elapsed[0];
        GhostMode.wall = () -> wall[0];
        GhostMode.boots = () -> boot[0];
    }

    private void later(long ms) {
        elapsed[0] += ms;
        wall[0] += ms;
    }

    private boolean ghostOn() {
        return Settings.READ_WITHOUT_SEEN_RECEIPT.get() && Settings.HIDE_TYPING.get();
    }

    /** The long press offers 1 hour, 8 hours and until tomorrow, and 1 hour turns Ghost mode on, then off an hour later. */
    @Test public void aLongPressTurnsGhostModeOnForAWhile() {
        clocks();
        try (ActivityController<Activity> screen = Robolectric.buildActivity(Activity.class).setup()) {
            View button = new View(screen.get());
            assertTrue(GhostHeaderButton.hold(button));
            AlertDialog dialog = (AlertDialog) ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull("no list", dialog);
            assertEquals(3, dialog.getListView().getAdapter().getCount());
            assertEquals("1 hour", String.valueOf(dialog.getListView().getAdapter().getItem(0)));
            assertEquals("8 hours", String.valueOf(dialog.getListView().getAdapter().getItem(1)));
            assertEquals("Until tomorrow", String.valueOf(dialog.getListView().getAdapter().getItem(2)));
            Shadows.shadowOf(dialog).clickOnItem(0);
            ShadowLooper.idleMainLooper();
            assertTrue(ghostOn());
            assertTrue(ShadowToast.getTextOfLatestToast().startsWith("Ghost mode is on until "));
            assertEquals(GhostMode.HOUR_MS, GhostMode.leftMs());

            later(GhostMode.HOUR_MS - 1);
            GhostMode.endIfDue();
            assertTrue("off a moment early", ghostOn());
            later(1);
            GhostMode.endIfDue();
            assertFalse(Settings.READ_WITHOUT_SEEN_RECEIPT.get());
            assertFalse(Settings.HIDE_TYPING.get());
            assertEquals("Ghost mode's time is up, so it's off.", ShadowToast.getTextOfLatestToast());
            assertEquals("no timer left", -1, GhostMode.leftMs());
        }
    }

    /** Until tomorrow ends at the next midnight on the phone's clock. */
    @Test public void untilTomorrowEndsAtMidnight() {
        java.util.Calendar noon = java.util.Calendar.getInstance();
        noon.set(2026, java.util.Calendar.DECEMBER, 25, 12, 0, 0);
        noon.set(java.util.Calendar.MILLISECOND, 0);
        assertEquals(12 * GhostMode.HOUR_MS, GhostMode.endOfDay(noon.getTimeInMillis()) - noon.getTimeInMillis());
    }

    /** The end holds across a restart of Instagram and a clock change, and a clock set back after the phone restarts can't stretch it. */
    @Test public void theEndHoldsAcrossARestartAndAClockChange() {
        clocks();
        List<app.hushgram.extension.shared.settings.BooleanSetting> switches =
                GhostMode.picked(GhostMode.switches(PatchFamily.inThisBuild()));
        GhostMode.onFor(switches, GhostMode.HOUR_MS);

        // The phone's clock moved a day either way: the time since the phone started still decides.
        later(10 * 60_000L);
        wall[0] += 24 * GhostMode.HOUR_MS;
        GhostMode.endIfDue();
        assertTrue("a clock moved forward ended it", ghostOn());
        assertEquals(50 * 60_000L, GhostMode.leftMs());
        wall[0] -= 48 * GhostMode.HOUR_MS;
        assertEquals(50 * 60_000L, GhostMode.leftMs());
        wall[0] += 24 * GhostMode.HOUR_MS;

        // Instagram starting again keeps nothing but the saved timer, which still ends on time.
        GhostMode.resetForTests();
        clocks();
        assertEquals(50 * 60_000L, GhostMode.leftMs());

        // The phone started again: only the wall clock is left, and set back it can't stretch the hour.
        boot[0]++;
        elapsed[0] = 30_000L;
        later(20 * 60_000L);
        assertEquals(30 * 60_000L, GhostMode.leftMs());
        wall[0] -= 5 * GhostMode.HOUR_MS;
        assertEquals(GhostMode.HOUR_MS, GhostMode.leftMs());
        wall[0] += 5 * GhostMode.HOUR_MS;
        later(30 * 60_000L);
        GhostMode.endIfDue();
        assertFalse(ghostOn());
    }

    /** A tap that flips Ghost mode ends the timer, so Ghost mode stays as the tap left it. */
    @Test public void aTapEndsTheTimer() {
        clocks();
        List<app.hushgram.extension.shared.settings.BooleanSetting> switches =
                GhostMode.picked(GhostMode.switches(PatchFamily.inThisBuild()));
        GhostMode.onFor(switches, GhostMode.HOUR_MS);
        GhostMode.flip(switches);
        GhostMode.flip(switches);
        assertTrue(ghostOn());
        assertEquals(-1, GhostMode.leftMs());
        later(2 * GhostMode.HOUR_MS);
        GhostMode.endIfDue();
        assertTrue("the old timer turned it off", ghostOn());
    }
}
