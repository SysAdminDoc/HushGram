/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ListView;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Which Friends tab reels a page keeps by who's on them, and what holding the tab offers. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class FriendLanePicksTest {
    /** A Reels item carrying a post that names friends, or none at all. */
    static final class Clip {
        final List<String> friends;

        Clip(String... friends) {
            this.friends = friends == null ? null : Arrays.asList(friends);
        }
    }

    private static final FriendLanePicks.Reader READER = new FriendLanePicks.Reader() {
        @Override
        public Object media(Object item) {
            return item instanceof Clip && ((Clip) item).friends != null ? item : null;
        }

        @Override
        public Collection<String> friends(Object media) {
            return ((Clip) media).friends;
        }
    };

    private static final String LANE = "clips_viewer_friends_lane";

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> controller;

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.PICK_FRIENDS_TAB.save(true);
        Settings.FRIENDS_TAB_PICKS.save("ana\nbo");
        Settings.FRIENDS_TAB_SEEN.resetToDefault();
        HookStatus.clear();
        FeedFilterCounters.clear();
        FriendLanePicks.forgetSeen();
        FriendLanePicks.forgetAsks();
        ShadowAlertDialog.reset();
        controller = Robolectric.buildActivity(Activity.class).setup();
    }

    @After
    public void restore() {
        controller.close();
        Settings.PICK_FRIENDS_TAB.resetToDefault();
        Settings.FRIENDS_TAB_PICKS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        FeedFilterCounters.clear();
        FriendLanePicks.forgetSeen();
        FriendLanePicks.forgetAsks();
        Settings.FRIENDS_TAB_SEEN.resetToDefault();
    }

    private static List<?> page(List<?> items, String module) {
        return FriendLanePicks.page(items, module, READER);
    }

    @Test
    public void onlyTheReelsAPickIsOnStay() {
        Clip ana = new Clip("ana");
        Clip both = new Clip("zed", "bo");
        Clip zed = new Clip("zed");
        List<Clip> items = Arrays.asList(zed, ana, both, new Clip("yan"));
        assertEquals(Arrays.asList(ana, both), page(items, LANE));
        assertTrue(FeedFilterCounters.report().toString().contains(FriendLanePicks.NOT_PICKED));
    }

    @Test
    public void namesMatchWhateverTheirCase() {
        Clip ana = new Clip("ANA");
        assertEquals(Collections.singletonList(ana), page(Arrays.asList(new Clip("zed"), ana), LANE));
    }

    @Test
    public void somethingThatIsntAReelStays() {
        Clip card = new Clip((String[]) null);
        Clip ana = new Clip("ana");
        assertEquals(Arrays.asList(card, ana), page(Arrays.asList(card, new Clip("zed"), ana), LANE));
    }

    @Test
    public void aReelNamingNobodyGoesWhenOthersOnThePageNameSomeone() {
        Clip ana = new Clip("ana");
        assertEquals(Collections.singletonList(ana), page(Arrays.asList(new Clip(), ana), LANE));
    }

    @Test
    public void aPageWithoutAPickKeepsItsFirstReelSoTheViewerHasOne() {
        Clip card = new Clip((String[]) null);
        Clip first = new Clip("zed");
        assertEquals(Arrays.asList(card, first), page(Arrays.asList(card, first, new Clip("yan")), LANE));
    }

    @Test
    public void aSingleReelWithoutAPickComesBackAsItCame() {
        List<Clip> items = Collections.singletonList(new Clip("zed"));
        assertSame(items, page(items, LANE));
    }

    @Test
    public void aPageNamingNobodyComesBackAsItCame() {
        List<Clip> items = Arrays.asList(new Clip(), new Clip());
        assertSame(items, page(items, LANE));
    }

    /** How many times the viewer was asked for its next page. */
    private int asks;

    /** Whether the viewer can be asked on this build. */
    private boolean canAsk = true;

    private final FriendLanePicks.Pager pager = () -> {
        if (!canAsk) return false;
        asks++;
        return true;
    };

    private List<?> added(List<?> items, String module, int held) {
        return FriendLanePicks.added(items, module, held, READER, pager);
    }

    /** #503: a list leaving the viewer no reel stood the tab on its placeholder, since nothing asked for more. */
    @Test
    public void aListLeavingTheViewerNoReelAsksForTheNextPageAndAfterEnoughKeepsOne() {
        Clip zed = new Clip("zed");
        Clip yan = new Clip("yan");
        for (int ask = 1; ask <= FriendLanePicks.MOST_ASKS; ask++) {
            assertEquals("list " + ask + " leaves nothing", Collections.emptyList(), added(Arrays.asList(zed, yan), LANE, 5));
            assertEquals("list " + ask + " asks", ask, asks);
        }
        assertEquals("the next keeps its first reel to stand on", Collections.singletonList(zed), added(Arrays.asList(zed, yan), LANE, 5));
        assertEquals("and asks for nothing", FriendLanePicks.MOST_ASKS, asks);
        assertEquals("then it asks again", Collections.emptyList(), added(Arrays.asList(zed, yan), LANE, 5));
        assertEquals(FriendLanePicks.MOST_ASKS + 1, asks);
        String counted = FeedFilterCounters.report().toString();
        assertTrue(counted, counted.contains(FriendLanePicks.ASKED) && counted.contains(FriendLanePicks.ONE_KEPT));
    }

    @Test
    public void aListShowingAPickStartsTheCountOver() {
        for (int ask = 1; ask < FriendLanePicks.MOST_ASKS; ask++) added(Collections.singletonList(new Clip("zed")), LANE, 5);
        Clip ana = new Clip("ana");
        assertEquals(Collections.singletonList(ana), added(Arrays.asList(new Clip("zed"), ana), LANE, 5));
        asks = 0;
        for (int ask = 1; ask <= FriendLanePicks.MOST_ASKS; ask++) {
            assertEquals(Collections.emptyList(), added(Collections.singletonList(new Clip("zed")), LANE, 5));
        }
        assertEquals("a full run of asks after the pick", FriendLanePicks.MOST_ASKS, asks);
    }

    @Test
    public void aListWithoutReelsOrNamesAsksForNothing() {
        Clip card = new Clip((String[]) null);
        List<Clip> cards = Collections.singletonList(card);
        assertSame(cards, added(cards, LANE, 5));
        List<Clip> nobody = Arrays.asList(new Clip(), new Clip());
        assertSame(nobody, added(nobody, LANE, 5));
        assertEquals(0, asks);
    }

    @Test
    public void aBuildWhereTheViewerCantBeAskedKeepsTheFirstReelEveryTime() {
        canAsk = false;
        Clip zed = new Clip("zed");
        for (int list = 0; list < 3; list++) {
            assertEquals(Collections.singletonList(zed), added(Arrays.asList(zed, new Clip("yan")), LANE, 5));
        }
        assertEquals(0, asks);
    }

    @Test
    public void anUnpatchedViewerIsNeverAskedAndNothingThrows() {
        assertFalse("nothing to ask on a build the patch didn't fill", FriendLanePicks.PAGER.ask());
        assertFalse(FriendLanePicks.nextPage());
        assertTrue(HookStatus.report().toString(), !HookStatus.report().toString().contains("Friends tab picks next page"));
    }

    /** #503: the reel a pick-less page kept showed between the picked ones, so the tab never looked filtered. */
    @Test
    public void onceTheViewerHoldsReelsTheReelAPagelessPickKeptGoesToo() {
        Clip card = new Clip((String[]) null);
        Clip zed = new Clip("zed");
        assertEquals("the reel the page kept goes, the card stays", Collections.singletonList(card), added(Arrays.asList(card, zed), LANE, 5));
        assertEquals("nothing left is fine once the viewer holds reels", Collections.emptyList(), added(Collections.singletonList(zed), LANE, 2));
        Clip ana = new Clip("ana");
        assertEquals(Collections.singletonList(ana), added(Arrays.asList(zed, ana, new Clip()), LANE, 3));
        assertTrue(FeedFilterCounters.report().toString().contains(FriendLanePicks.ADDED_ROUTE));
    }

    @Test
    public void aViewerHoldingOneItemOrNoneKeepsTheReelItsGiven() {
        List<Clip> items = Collections.singletonList(new Clip("zed"));
        assertSame(items, added(items, LANE, 0));
        assertSame(items, added(items, LANE, 1));
    }

    /**
     * The first add brings the tab's head pages in while the viewer holds nothing, and {@link
     * FriendLanePicks#page} keeps one reel of each page without a pick. That add keeps the reel the tab
     * opens on and loses the other reels none of the picks are on. The next, behind that reel alone,
     * loses them too unless it would lose every reel, and asks for nothing.
     */
    @Test
    public void theFirstAddKeepsOnlyTheReelTheTabOpensOn() {
        Clip zed = new Clip("zed");
        Clip yan = new Clip("yan");
        Clip ana = new Clip("ana");
        Clip card = new Clip((String[]) null);
        assertEquals(Arrays.asList(zed, ana), added(Arrays.asList(zed, yan, ana), LANE, 0));
        assertEquals(Arrays.asList(card, zed, ana), added(Arrays.asList(card, zed, yan, ana), LANE, 0));
        assertEquals(Arrays.asList(ana), added(Arrays.asList(ana, zed, yan), LANE, 0));
        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains(ReelsAdds.OPENING_KEPT));

        assertEquals(Arrays.asList(ana), added(Arrays.asList(zed, yan, ana), LANE, 1));
        List<Clip> none = Arrays.asList(zed, yan);
        assertSame("an add that would lose every reel stays", none, added(none, LANE, 1));
        assertTrue(FeedFilterCounters.report().toString().contains(ReelsAdds.ADD_KEPT));
        assertEquals("nothing was asked for", 0, asks);
    }

    @Test
    public void addedListsAreLeftAloneElsewhereOffPausedUnpickedOrNamingNobody() {
        List<Clip> items = Arrays.asList(new Clip("zed"), new Clip("yan"));
        assertSame(items, added(items, "clips_viewer_clips_tab", 5));
        assertSame(items, added(items, null, 5));
        List<Clip> nobody = Arrays.asList(new Clip(), new Clip());
        assertSame(nobody, added(nobody, LANE, 5));
        Settings.PICK_FRIENDS_TAB.save(false);
        assertSame(items, added(items, LANE, 5));
        Settings.PICK_FRIENDS_TAB.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(items, added(items, LANE, 5));
        PauseForTests.resume();
        Settings.FRIENDS_TAB_PICKS.save("");
        assertSame(items, added(items, LANE, 5));
    }

    @Test
    public void addedNullEmptyAndAReaderThatThrowsAreSafe() {
        assertNull(added(null, LANE, 5));
        List<Clip> none = Collections.emptyList();
        assertSame(none, added(none, LANE, 5));
        List<Clip> items = Arrays.asList(new Clip("zed"), new Clip("ana"));
        List<?> answer = FriendLanePicks.added(items, LANE, 5, new FriendLanePicks.Reader() {
            @Override
            public Object media(Object item) {
                throw new IllegalStateException("no");
            }

            @Override
            public Collection<String> friends(Object media) {
                return null;
            }
        }, pager);
        assertSame(items, answer);
        List<Clip> unpicked = Arrays.asList(new Clip("zed"), new Clip("yan"));
        assertSame("a pager that throws leaves the list as it came", unpicked, FriendLanePicks.added(unpicked, LANE, 5, READER, () -> {
            throw new IllegalStateException("no");
        }));
    }

    @Test
    public void anyOtherViewerIsLeftAlone() {
        List<Clip> items = Arrays.asList(new Clip("zed"), new Clip("ana"));
        assertSame(items, page(items, "clips_viewer_clips_tab"));
        assertSame(items, page(items, null));
        assertTrue("nothing was remembered from it", FriendLanePicks.roster().equals(Arrays.asList("ana", "bo")));
    }

    @Test
    public void offPausedOrNothingPickedLeavesThePageAlone() {
        List<Clip> items = Arrays.asList(new Clip("zed"), new Clip("ana"));
        Settings.PICK_FRIENDS_TAB.save(false);
        assertSame(items, page(items, LANE));
        Settings.PICK_FRIENDS_TAB.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(items, page(items, LANE));
        PauseForTests.resume();
        Settings.FRIENDS_TAB_PICKS.save("");
        assertSame(items, page(items, LANE));
    }

    @Test
    public void nullEmptyAndAReaderThatThrowsAreSafe() {
        assertNull(page(null, LANE));
        List<Clip> none = Collections.emptyList();
        assertSame(none, page(none, LANE));
        List<Clip> items = Arrays.asList(new Clip("zed"), new Clip("ana"));
        List<?> answer = FriendLanePicks.page(items, LANE, new FriendLanePicks.Reader() {
            @Override
            public Object media(Object item) {
                throw new IllegalStateException("no");
            }

            @Override
            public Collection<String> friends(Object media) {
                return null;
            }
        });
        assertSame(items, answer);
    }

    @Test
    public void theListHoldsPicksFirstThenWhoThePagesNamedEvenWithNothingPicked() {
        Settings.FRIENDS_TAB_PICKS.save("zed");
        List<Clip> items = Arrays.asList(new Clip("cy", "Bo"), new Clip("zed"), new Clip((String[]) null));
        page(items, LANE);
        assertEquals(Arrays.asList("zed", "bo", "cy"), FriendLanePicks.roster());

        Settings.FRIENDS_TAB_PICKS.save("");
        page(Collections.singletonList(new Clip("dee")), LANE);
        assertEquals("picking nothing still fills the list", Arrays.asList("bo", "cy", "dee", "zed"), FriendLanePicks.roster());
    }

    /** #503: a tab Instagram brings back from its own store only passes through the add. */
    @Test
    public void theAddFillsTheListEvenWithNothingPickedOrNothingHeld() {
        Settings.FRIENDS_TAB_PICKS.save("");
        List<Clip> items = Arrays.asList(new Clip("zed"), new Clip("Yan"), new Clip((String[]) null));
        assertSame(items, added(items, LANE, 5));
        assertEquals(Arrays.asList("yan", "zed"), FriendLanePicks.roster());

        Settings.FRIENDS_TAB_PICKS.save("ana");
        List<Clip> first = Collections.singletonList(new Clip("cy"));
        assertSame(first, added(first, LANE, 0));
        assertEquals(Arrays.asList("ana", "cy", "yan", "zed"), FriendLanePicks.roster());

        added(Collections.singletonList(new Clip("dee")), "clips_viewer_clips_tab", 5);
        Settings.PICK_FRIENDS_TAB.save(false);
        added(Collections.singletonList(new Clip("eve")), LANE, 5);
        Settings.PICK_FRIENDS_TAB.save(true);
        assertEquals("another viewer or the switch off adds nobody",
                Arrays.asList("ana", "cy", "yan", "zed"), FriendLanePicks.roster());
    }

    /** #503: the list the hold opens still has everyone after the app restarts. */
    @Test
    public void theFriendsNamedOutlastARestart() {
        Settings.FRIENDS_TAB_PICKS.save("");
        page(Arrays.asList(new Clip("cy"), new Clip("dee")), LANE);
        FriendLanePicks.forgetSeen();
        assertEquals(Arrays.asList("cy", "dee"), FriendLanePicks.roster());

        View tab = tab();
        tab.setSelected(true);
        assertTrue(tab.performLongClick());
        ShadowLooper.idleMainLooper();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue("the kept friends open the list", dialog != null && dialog.isShowing());

        added(Collections.singletonList(new Clip("eve")), LANE, 1);
        FriendLanePicks.forgetSeen();
        assertEquals(Arrays.asList("cy", "dee", "eve"), FriendLanePicks.roster());
    }

    @Test
    public void picksReadOnePerLineLowerCaseWithoutBlanksOrRepeats() {
        assertEquals(Arrays.asList("ana", "bo"), new java.util.ArrayList<>(FriendLanePicks.parse(" ANA\n\nbo\nana\n")));
        assertTrue(FriendLanePicks.parse(null).isEmpty());
        assertEquals("ana\nbo", FriendLanePicks.join(Arrays.asList("ana", "bo")));
    }

    @Test
    public void theListStopsGrowingAtItsLimit() {
        Settings.FRIENDS_TAB_PICKS.save("");
        for (int i = 0; i < FriendLanePicks.MOST_SEEN + 5; i++) {
            page(Collections.singletonList(new Clip("friend" + i)), LANE);
        }
        assertEquals(FriendLanePicks.MOST_SEEN, FriendLanePicks.roster().size());
    }

    private View tab() {
        View tab = new View(new ContextWrapper(controller.get()));
        FriendLanePicks.watch(tab);
        return tab;
    }

    @Test
    public void offOrPausedTheHoldStaysInstagrams() {
        Settings.PICK_FRIENDS_TAB.save(false);
        assertFalse(FriendLanePicks.held(tab()));
        Settings.PICK_FRIENDS_TAB.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(FriendLanePicks.held(tab()));
        assertFalse("no tab at all", FriendLanePicks.held(null));
        assertNull(ShadowAlertDialog.getLatestAlertDialog());
    }

    /** Touches the tab down and lets go without a tap, as a finger starting a hold does. */
    private static void press(View tab) {
        MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 0);
        MotionEvent cancel = MotionEvent.obtain(0, 10, MotionEvent.ACTION_CANCEL, 1f, 1f, 0);
        tab.dispatchTouchEvent(down);
        tab.dispatchTouchEvent(cancel);
        down.recycle();
        cancel.recycle();
    }

    /** Some builds give the tab a hold of Instagram's own after it's built (#571). */
    @Test
    public void aPressTakesTheHoldBackFromInstagramsOwn() {
        Settings.FRIENDS_TAB_PICKS.save("");
        View tab = tab();
        boolean[] instagrams = {false};
        tab.setOnLongClickListener(held -> {
            instagrams[0] = true;
            return false;
        });
        press(tab);
        assertTrue(tab.performLongClick());
        assertFalse("Instagram's hold didn't run", instagrams[0]);
        ShadowLooper.idleMainLooper();
        assertEquals("Open the Friends tab first.", ShadowToast.getTextOfLatestToast());

        Settings.PICK_FRIENDS_TAB.save(false);
        View off = tab();
        off.setOnLongClickListener(held -> {
            instagrams[0] = true;
            // A tab without a parent has no context menu to fall back on.
            return true;
        });
        press(off);
        off.performLongClick();
        assertTrue("off, Instagram keeps its hold", instagrams[0]);
    }

    @Test
    public void holdingWithNobodyToListSaysToOpenTheTab() {
        Settings.FRIENDS_TAB_PICKS.save("");
        assertTrue(tab().performLongClick());
        assertNull(ShadowAlertDialog.getLatestAlertDialog());
        ShadowLooper.idleMainLooper();
        assertEquals("Open the Friends tab first.", ShadowToast.getTextOfLatestToast());
    }

    /** #503: the tab open and still nobody named, as an all-caught-up Friends tab is, says so. */
    @Test
    public void holdingTheOpenTabWithNobodyToListSaysSo() {
        Settings.FRIENDS_TAB_PICKS.save("");
        View tab = tab();
        tab.setSelected(true);
        assertTrue(tab.performLongClick());
        assertNull(ShadowAlertDialog.getLatestAlertDialog());
        ShadowLooper.idleMainLooper();
        assertEquals("No friends to pick yet.", ShadowToast.getTextOfLatestToast());

        page(Arrays.asList(new Clip("ana")), LANE);
        assertTrue(tab.performLongClick());
        ShadowLooper.idleMainLooper();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue("once a friend is named the list opens", dialog != null && dialog.isShowing());
    }

    @Test
    public void holdingListsTheFriendsAndEachChoiceIsSavedAsItsMade() {
        Settings.FRIENDS_TAB_PICKS.save("bo");
        page(Arrays.asList(new Clip("ana"), new Clip("bo")), LANE);
        assertTrue(tab().performLongClick());
        ShadowLooper.idleMainLooper();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue("the list is showing", dialog != null && dialog.isShowing());
        ListView list = dialog.getListView();
        assertEquals("bo", list.getAdapter().getItem(0).toString());
        assertEquals("ana", list.getAdapter().getItem(1).toString());
        assertTrue("a pick starts ticked", list.isItemChecked(0));
        assertFalse(list.isItemChecked(1));

        org.robolectric.Shadows.shadowOf(dialog).clickOnItem(1);
        ShadowLooper.idleMainLooper();
        assertEquals("bo\nana", Settings.FRIENDS_TAB_PICKS.get());

        ShadowToast.reset();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("Applies to the next reels loaded.", ShadowToast.getTextOfLatestToast());
    }

    /** #616: 454 builds the tab on the app's context, so the list opens on the screen in front. */
    @Test
    public void aTabBuiltOnTheAppsContextOpensTheListOnTheScreenInFront() {
        Activity showing = Utils.getActivity();
        try {
            View tab = new View(new ContextWrapper(controller.get().getApplication()));
            FriendLanePicks.watch(tab);
            Utils.setActivity(controller.get());
            assertTrue(tab.performLongClick());
            ShadowLooper.idleMainLooper();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue("the list is showing", dialog != null && dialog.isShowing());
            dialog.dismiss();

            ShadowAlertDialog.reset();
            Utils.setActivity(null);
            assertFalse("no screen to show it on, the hold stays Instagram's", FriendLanePicks.held(tab));
            assertNull(ShadowAlertDialog.getLatestAlertDialog());
        } finally {
            Utils.setActivity(showing);
        }
    }

    @Test
    public void closingTheListWithoutAChangeSaysNothing() {
        assertTrue(tab().performLongClick());
        ShadowLooper.idleMainLooper();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        ShadowToast.reset();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertNull(ShadowToast.getTextOfLatestToast());
        assertEquals("ana\nbo", Settings.FRIENDS_TAB_PICKS.get());
    }
}
