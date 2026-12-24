/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.share;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.PopupWindow;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.time.Duration;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/** How many people the row a long press on Share opens shows (discussion #811). */
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w411dp-h891dp")
public class QuickSendTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private Activity before;

    @Before
    public void remember() {
        before = Utils.getActivity();
        Utils.setActivity(Robolectric.buildActivity(Activity.class).setup().get());
    }

    @After
    public void putBack() {
        Settings.QUICK_SEND.resetToDefault();
        BaseSettings.PAUSED.save(false);
        BaseSettings.DEBUG.resetToDefault();
        PauseForTests.resume();
        HookStatus.clear();
        Settings.MORE_QUICK_SEND_PEOPLE.resetToDefault();
        QuickSend.forget();
        Utils.setActivity(before);
    }

    /**
     * The crash on the S25 (discussion #811): the row asked for more faces than the popup had slots
     * for. A popup where Instagram's slots can't be found gets none added, answers four, and from then
     * on the row asks for four even with the switch on.
     */
    @Test
    public void aPopupWithoutRoomKeepsTheRowAtFour() {
        Settings.MORE_QUICK_SEND_PEOPLE.save(true);
        assertEquals(5, QuickSend.people(4));
        Activity activity = Utils.getActivity();
        PopupWindow popup = new PopupWindow(activity);
        FrameLayout content = new FrameLayout(activity);
        content.addView(new View(activity));
        popup.setContentView(content);
        assertEquals(4, QuickSend.addSlots(popup, 5));
        assertEquals(1, content.getChildCount());
        assertEquals(4, QuickSend.people(4));
        for (int rank = 5; rank <= QuickSend.MOST; rank++) {
            assertEquals(0, QuickSend.avatarId(rank));
            assertEquals(0, QuickSend.labelId(rank));
        }
    }

    /** With the switch off the popup asks for four, and nothing is looked at or added. */
    @Test
    public void fourFacesNeedNoSlots() {
        PopupWindow popup = new PopupWindow(Utils.getActivity());
        assertEquals(4, QuickSend.addSlots(popup, 4));
        assertEquals(3, QuickSend.addSlots(popup, 3));
        assertEquals(0, QuickSend.avatarId(0));
        assertEquals(0, QuickSend.avatarId(QuickSend.MOST + 1));
    }

    /** Each face sits a face and a gap past the one before, from the bar's start plus its padding, and its name over it. */
    @Test
    public void theFacesLineUpAlongTheBar() {
        Activity activity = Utils.getActivity();
        View bar = new View(activity);
        bar.layout(100, 0, 700, 50);
        View[] avatars = new View[5];
        View[] labels = new View[5];
        FrameLayout row = new FrameLayout(activity);
        for (int i = 0; i < 5; i++) {
            avatars[i] = new View(activity);
            labels[i] = new View(activity);
            row.addView(avatars[i]);
            row.addView(labels[i]);
            // Laid out on top of each other, as copies of one slot are.
            avatars[i].layout(130, 10, 170, 50);
            labels[i].layout(120, 0, 160, 8);
        }
        QuickSend.place(bar, avatars, labels, 60f, 12f);
        for (int i = 0; i < 5; i++) {
            float left = 100 + 12 + 60 * i;
            assertEquals(left, avatars[i].getLeft() + avatars[i].getTranslationX(), 0.01f);
            assertEquals(left + 20, labels[i].getLeft() + labels[i].getTranslationX() + 20, 0.01f);
        }

        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        // A detached view settles its direction when measured, as the popup's bar is before it's laid out.
        bar.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(50, View.MeasureSpec.EXACTLY));
        bar.layout(100, 0, 700, 50);
        assertEquals(View.LAYOUT_DIRECTION_RTL, bar.getLayoutDirection());
        QuickSend.place(bar, avatars, labels, 60f, 12f);
        for (int i = 0; i < 5; i++) {
            float right = 700 - 12 - 60 * i;
            assertEquals(right, avatars[i].getRight() + avatars[i].getTranslationX(), 0.01f);
        }
    }

    @Test
    public void theSwitchStartsOffSoTheRowKeepsInstagramsFour() {
        assertFalse(Settings.MORE_QUICK_SEND_PEOPLE.defaultValue);
        assertEquals(4, QuickSend.people(4));
    }

    /**
     * A 411 dp window, the S22's, takes five faces, not six: the popup's box is 345 dp wide whatever
     * the window, and six faces with their gaps and padding need 368, which squashed the row.
     */
    @Test
    public void withTheSwitchOnTheRowFillsThePopup() {
        Settings.MORE_QUICK_SEND_PEOPLE.save(true);
        assertEquals(5, QuickSend.people(4));
        Settings.MORE_QUICK_SEND_PEOPLE.save(false);
        assertEquals(4, QuickSend.people(4));
    }

    /** An app without Instagram's dimen, or no window yet, reads the box as 456.1's 345 dp. */
    @Test
    public void theBoxIsInstagramsWidthWhenItsDimenIsMissing() {
        assertEquals(QuickSend.BOX_DP, QuickSend.boxWidthDp(Utils.getActivity()), 0f);
        assertEquals(QuickSend.BOX_DP, QuickSend.boxWidthDp(null), 0f);
    }

    /** However narrow the window, the row never shows fewer than Instagram does, and however wide its box, no more than ten. */
    @Test
    public void theRowStaysBetweenInstagramsFourAndTen() {
        float box = QuickSend.BOX_DP;
        assertEquals(4, QuickSend.fit(4, 0, box));
        assertEquals(4, QuickSend.fit(4, -20, box));
        assertEquals(4, QuickSend.fit(4, 280, box));
        assertEquals(4, QuickSend.fit(4, 360, 0));
        assertEquals(5, QuickSend.fit(4, 360, box));
        // The S25's 384 dp and the S22's 411 dp: six would be 368 dp wide, more than the 345 dp box.
        assertEquals(5, QuickSend.fit(4, 384, box));
        assertEquals(5, QuickSend.fit(4, 411, box));
        assertEquals(5, QuickSend.fit(4, 1280, box));
        // A box Instagram makes wider takes more, up to what the window leaves it.
        assertEquals(6, QuickSend.fit(4, 411, 400));
        assertEquals(QuickSend.MOST, QuickSend.fit(4, 1280, 1280));
    }

    /** Every count past four fits in the box and the window less its edges, and one more face wouldn't. */
    @Test
    public void whatTheRowTakesFitsInTheBox() {
        for (int box = 200; box <= 800; box += 7) {
            for (int width = 200; width <= 800; width++) {
                int people = QuickSend.fit(4, width, box);
                if (people == 4 || people == QuickSend.MOST) continue;
                float room = Math.min(box, width - 2 * QuickSend.EDGE_DP);
                String at = width + " dp in a " + box + " dp box: ";
                assertTrue(at + people, rowWidth(people) <= room);
                assertTrue(at + (people + 1), rowWidth(people + 1) > room);
            }
        }
    }

    /** #889: the switch starts off, and with it on every read of Instagram's test says yes, the hook counted as reached. */
    @Test
    public void theRowsSwitchStartsOffAndOnSaysYes() {
        assertFalse(Settings.QUICK_SEND.get());
        assertFalse("off", QuickSend.enabled(0));
        Settings.QUICK_SEND.save(true);
        assertTrue("the server said no", QuickSend.enabled(0));
        assertTrue("the server said yes", QuickSend.enabled(1));
        assertTrue(HookStatus.missing(FamilyNames.SHARE_SHEET).toString(), HookStatus.missing(FamilyNames.SHARE_SHEET).isEmpty());
    }

    /** #889: off, paused or before the settings are read, each read keeps Instagram's answer, so an account that has the row keeps it. */
    @Test
    public void offPausedAndUnreadyKeepInstagramsAnswer() {
        assertTrue("off, Instagram's own yes", QuickSend.enabled(1));
        Settings.QUICK_SEND.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", QuickSend.enabled(0));
        assertTrue("paused, Instagram's own yes", QuickSend.enabled(1));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> {
            assertFalse("unready", QuickSend.enabled(0));
            assertTrue("unready, Instagram's own yes", QuickSend.enabled(1));
        });
        assertTrue("back on", QuickSend.enabled(0));
    }

    /**
     * #889: a row Instagram kept that never opened is let go with the switch on, so the hold builds a
     * new one, unless the last row was started under two seconds ago and may still be waiting for its
     * people.
     */
    @Test
    public void aRowThatNeverOpenedIsLetGo() {
        Settings.QUICK_SEND.save(true);
        assertNull("nothing kept", QuickSend.keptRow(null));
        assertNull("nothing kept, the hold builds a row", QuickSend.keptRowAt(null, 10_000));
        PopupWindow stale = new PopupWindow(Utils.getActivity());
        assertSame("still loading", stale, QuickSend.keptRowAt(stale, 10_000 + QuickSend.LOADING_MS - 1));
        assertNull("never opened", QuickSend.keptRowAt(stale, 10_000 + QuickSend.LOADING_MS));
        // The hold that let it go builds the next row, which gets its own two seconds.
        PopupWindow next = new PopupWindow(Utils.getActivity());
        assertSame("the next one loading", next, QuickSend.keptRowAt(next, 10_000 + QuickSend.LOADING_MS + 1));
        assertTrue(HookStatus.missing(FamilyNames.SHARE_SHEET).toString(), HookStatus.missing(FamilyNames.SHARE_SHEET).isEmpty());
    }

    /** #889: a row open on screen stays, and one left showing on a screen that's gone, which never closes either, is let go. */
    @Test
    public void aRowOnScreenStays() {
        Settings.QUICK_SEND.save(true);
        Activity activity = Utils.getActivity();
        FrameLayout screen = new FrameLayout(activity);
        activity.setContentView(screen);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue("the screen is in a window", screen.isAttachedToWindow());
        PopupWindow open = new OpenRow(screen);
        assertSame("open", open, QuickSend.keptRowAt(open, 60_000));
        PopupWindow gone = new OpenRow(new FrameLayout(activity));
        assertNull("showing on a screen that's gone", QuickSend.keptRowAt(gone, 60_000));
    }

    /** #889: off, paused or before the settings are read, the row Instagram kept comes back as it was. */
    @Test
    public void offPausedAndUnreadyKeepTheRowInstagramKept() {
        PopupWindow stale = new PopupWindow(Utils.getActivity());
        assertSame("off", stale, QuickSend.keptRowAt(stale, 60_000));
        Settings.QUICK_SEND.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame("paused", stale, QuickSend.keptRowAt(stale, 60_000));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertSame("unready", stale, QuickSend.keptRowAt(stale, 60_000)));
        assertNull("back on", QuickSend.keptRowAt(stale, 60_000));
    }

    /** #889: Diagnostics counts each answer of Instagram's row test and what the switch made of it, and the log names the test once for each. */
    @Test
    public void eachAnswerOfTheRowTestIsCounted() {
        BaseSettings.DEBUG.save(true);
        LogBufferManager.clearLogBuffer();
        assertTrue(QuickSend.enabled(1));
        assertFalse(QuickSend.enabled(0));
        assertFalse(QuickSend.enabled(0));
        Settings.QUICK_SEND.save(true);
        assertTrue(QuickSend.enabled(0));
        assertEquals(QuickSend.TEST_YES + " 1, " + QuickSend.TEST_NO + " 2, " + QuickSend.TEST_TURNED_ON + " 1", counted());
        String log = LogBufferManager.buildExportText();
        assertEquals(log, 1, occurrences(log, "row test " + QuickSend.ROW_TEST + " said no"));
        assertEquals(log, 1, occurrences(log, "row test " + QuickSend.ROW_TEST + " said yes"));
        assertEquals(log, 1, occurrences(log, "turned on the hold row"));
    }

    /**
     * #889: the update prompt and the feed's flag that end a hold on a post before the row come back
     * as Instagram read them, paused too, and only a yes is counted and logged. Paused, nothing is
     * counted or logged (#991).
     */
    @Test
    public void theChecksBeforeTheRowPassThroughAndCountAYes() {
        BaseSettings.DEBUG.save(true);
        LogBufferManager.clearLogBuffer();
        assertEquals(0, QuickSend.updateDialog(0));
        assertEquals(0, QuickSend.pageAway(0));
        assertEquals("", counted());
        assertEquals(1, QuickSend.updateDialog(1));
        assertEquals(1, QuickSend.pageAway(1));
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(1, QuickSend.updateDialog(1));
        assertEquals(1, QuickSend.pageAway(1));
        assertEquals(0, QuickSend.pageAway(0));
        assertEquals(QuickSend.UPDATE_PROMPT + " 1, " + QuickSend.FEED_BUSY + " 1", counted());
        String log = LogBufferManager.buildExportText();
        assertEquals(log, 1, occurrences(log, "showed Instagram's update prompt instead of the row"));
        assertEquals(log, 1, occurrences(log, "the feed turned a hold on a post's Share away"));
    }

    /**
     * #991: paused, every Quick send hook hands back Instagram's own answer and the row it kept,
     * and counts and logs nothing, so a paused start reads as stock.
     */
    @Test
    public void pausedEveryHookIsInstagramsAndSilent() {
        BaseSettings.DEBUG.save(true);
        LogBufferManager.clearLogBuffer();
        Settings.QUICK_SEND.save(true);
        PopupWindow stale = new PopupWindow(Utils.getActivity());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("Instagram's no", QuickSend.enabled(0));
        assertTrue("Instagram's yes", QuickSend.enabled(1));
        assertSame("the row Instagram kept", stale, QuickSend.keptRowAt(stale, 60_000));
        assertNull(QuickSend.keptRowAt(null, 60_000));
        assertEquals(1, QuickSend.updateDialog(1));
        assertEquals(1, QuickSend.pageAway(1));
        assertTrue(QuickSend.fetched(1));
        assertFalse(QuickSend.fetched(0));
        assertEquals("", counted());
        String log = LogBufferManager.buildExportText();
        assertEquals(log, 0, occurrences(log, "Quick send"));
    }

    /** #889: with both switches off, where the row's faces come from stays as Instagram read it, counted and logged with the test's id. */
    @Test
    public void whereTheRowsFacesComeFromIsCounted() {
        BaseSettings.DEBUG.save(true);
        LogBufferManager.clearLogBuffer();
        assertFalse(QuickSend.fetched(0));
        assertTrue(QuickSend.fetched(1));
        assertEquals("row apps from the share sheet 1, " + QuickSend.FETCHED + " 1", counted());
        String log = LogBufferManager.buildExportText();
        assertEquals(log, 1, occurrences(log, "test " + QuickSend.FETCH_TEST + " said no, so the row takes the share sheet's app buttons"));
        assertEquals(log, 1, occurrences(log, "test " + QuickSend.FETCH_TEST + " said yes"));
    }

    /**
     * #889: on a no, Instagram's row takes the first four of the share sheet's buttons (WhatsApp,
     * Copy link and the other apps), not people. While either Hold Share switch is on, the row takes
     * Instagram's other way, the one that fetches the people to send to after the hold.
     */
    @Test
    public void eitherSwitchHasTheRowFetchPeopleInPlaceOfApps() {
        Settings.QUICK_SEND.save(true);
        assertTrue("Turn on Hold Share to send", QuickSend.fetched(0));
        Settings.QUICK_SEND.save(false);
        Settings.MORE_QUICK_SEND_PEOPLE.save(true);
        assertTrue("More people when you hold Share", QuickSend.fetched(0));
        assertTrue("Instagram's yes stays", QuickSend.fetched(1));
        assertEquals("row people fetched in place of apps 2, " + QuickSend.FETCHED + " 1", counted());
    }

    /**
     * #889: Instagram reads the test twice for one row, for who goes in it and for its layout. Both get
     * the same answer in every setup, or people's faces land in the apps' layout and Instagram crashes.
     */
    @Test
    public void theRowsLayoutAlwaysMatchesWhoIsInIt() {
        for (int switches = 0; switches < 4; switches++) {
            Settings.QUICK_SEND.save((switches & 1) != 0);
            Settings.MORE_QUICK_SEND_PEOPLE.save((switches & 2) != 0);
            for (int answer = 0; answer < 2; answer++) {
                assertEquals("switches " + switches + ", answer " + answer, QuickSend.fetched(answer), QuickSend.fetchedLayout(answer));
            }
        }
    }

    /**
     * #1181 and #1231: a finger is matched to a face from where the popup starts on the screen, not
     * from the status bar's height, and the row keeps Instagram's number until its popup is open.
     */
    @Test
    public void aFingerIsMatchedFromWhereThePopupStarts() {
        Activity activity = Utils.getActivity();
        PopupWindow popup = new PopupWindow(new FrameLayout(activity), -1, -1);
        assertEquals("not open yet", 90, QuickSend.rowTop(popup, 90));
        popup.showAtLocation(activity.getWindow().getDecorView(), Gravity.NO_GRAVITY, 0, 0);
        shadowOf(Looper.getMainLooper()).idle();
        int[] onScreen = new int[2];
        int[] inWindow = new int[2];
        popup.getContentView().getLocationOnScreen(onScreen);
        popup.getContentView().getLocationInWindow(inWindow);
        assertEquals("open", onScreen[1] - inWindow[1], QuickSend.rowTop(popup, 90));
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", 90, QuickSend.rowTop(popup, 90));
    }

    /** #889: each hold that reaches the row is counted, and so is what Instagram's kept row did to it. */
    @Test
    public void whatAKeptRowDidToAHoldIsCounted() {
        Settings.QUICK_SEND.save(true);
        assertNull(QuickSend.keptRowAt(null, 10_000));
        PopupWindow stale = new PopupWindow(Utils.getActivity());
        assertSame(stale, QuickSend.keptRowAt(stale, 10_000 + QuickSend.LOADING_MS - 1));
        assertNull(QuickSend.keptRowAt(stale, 10_000 + QuickSend.LOADING_MS));
        assertEquals(QuickSend.REACHED_ROW + " 3, " + QuickSend.KEPT_ROW + " 1, " + QuickSend.LET_GO + " 1", counted());
    }

    /**
     * #889: a row Instagram built is counted as opened once its content goes into a window, and one
     * that isn't open five seconds on as never opened, which is what a row with nobody in it does.
     */
    @Test
    public void whetherTheRowOpenedIsCounted() {
        BaseSettings.DEBUG.save(true);
        LogBufferManager.clearLogBuffer();
        Activity activity = Utils.getActivity();
        PopupWindow shown = new PopupWindow(activity);
        FrameLayout shownContent = new FrameLayout(activity);
        shown.setContentView(shownContent);
        PopupWindow empty = new PopupWindow(activity);
        empty.setContentView(new FrameLayout(activity));
        assertEquals(4, QuickSend.addSlots(shown, 4));
        assertEquals(4, QuickSend.addSlots(empty, 4));
        assertEquals(3, QuickSend.addSlots(new PopupWindow(activity), 3));
        activity.setContentView(shownContent);
        // Read well short of the check's time and well past it: the looper's clock can move on a little while the row draws.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(QuickSend.OPEN_CHECK_MS / 2));
        assertEquals(QuickSend.OPENED + " 1", counted());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(QuickSend.OPEN_CHECK_MS));
        assertEquals(QuickSend.OPENED + " 1, " + QuickSend.NEVER_OPENED + " 1", counted());
        String log = LogBufferManager.buildExportText();
        assertEquals(log, 1, occurrences(log, "Quick send: the row opened"));
        assertEquals(log, 1, occurrences(log, "the row never opened"));
    }

    /**
     * #1231: with the status bar hidden, Android starts a window that doesn't ask for the cutout below it,
     * so the row was drawn lower than where Instagram looks for the finger. The popup asks each time it opens.
     */
    @Test
    public void theRowsPopupReachesUnderTheCutoutEachTimeItOpens() {
        Activity activity = Utils.getActivity();
        PopupWindow popup = new PopupWindow(new FrameLayout(activity), -1, -1);
        QuickSend.addSlots(popup, 4);
        for (int opened = 0; opened < 2; opened++) {
            popup.showAtLocation(activity.getWindow().getDecorView(), Gravity.NO_GRAVITY, 0, 0);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS, cutoutMode(popup));
            popup.dismiss();
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    /** Paused, the popup is Instagram's own. */
    @Test
    public void pausedTheRowsPopupIsLeftAlone() {
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        Activity activity = Utils.getActivity();
        PopupWindow popup = new PopupWindow(new FrameLayout(activity), -1, -1);
        QuickSend.addSlots(popup, 4);
        popup.showAtLocation(activity.getWindow().getDecorView(), Gravity.NO_GRAVITY, 0, 0);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT, cutoutMode(popup));
    }

    private static int cutoutMode(PopupWindow popup) {
        return ((WindowManager.LayoutParams) popup.getContentView().getRootView().getLayoutParams()).layoutInDisplayCutoutMode;
    }

    /** What Diagnostics counted for the share sheet's family, or nothing. */
    private static String counted() {
        for (String line : HookStatus.report()) {
            if (!line.startsWith(FamilyNames.SHARE_SHEET + ":")) continue;
            int at = line.indexOf(". Counted: ");
            return at < 0 ? "" : line.substring(at + ". Counted: ".length());
        }
        return "";
    }

    private static int occurrences(String text, String part) {
        int count = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + part.length())) count++;
        return count;
    }

    /** A row Instagram showed and hasn't closed: its content set before it reads as showing, since a showing popup takes none. */
    private static final class OpenRow extends PopupWindow {
        private final boolean open;

        OpenRow(View content) {
            super(content.getContext());
            setContentView(content);
            open = true;
        }

        @Override
        public boolean isShowing() {
            return open;
        }
    }

    /** The popup's width for [people] faces, as Instagram's clamp works it out. */
    private static float rowWidth(int people) {
        return people * QuickSend.FACE_DP + (people - 1) * QuickSend.GAP_DP + 2 * QuickSend.PADDING_DP;
    }
}
