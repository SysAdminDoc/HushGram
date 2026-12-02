/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** What Hide stories you've muted (#977) and Hide stories from business and creator accounts (#940) leave out of Home's stories tray. */
@RunWith(RobolectricTestRunner.class)
public class TrayAccountsTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private static final Object SESSION = new Object();
    private static final Object CONTROLLER = new Object();

    /** A reader answering from tables, for the account of [CONTROLLER] only. */
    private static class Table implements TrayAccounts.Reader {
        final Map<Object, Integer> states = new HashMap<>();
        final Set<Object> muted = new HashSet<>();
        final Map<Object, Integer> types = new HashMap<>();
        int sessions;

        Table state(Object reel, int state) {
            states.put(reel, state);
            return this;
        }

        Table mutes(Object reel) {
            muted.add(reel);
            return this;
        }

        Table type(Object reel, int type) {
            types.put(reel, type);
            return this;
        }

        @Override
        public Object session(Object holder) {
            sessions++;
            return holder == CONTROLLER ? SESSION : null;
        }

        @Override
        public int seen(Object session, Object reel) {
            assertSame(SESSION, session);
            Integer state = states.get(reel);
            return state == null ? WatchedStories.PINNED : state;
        }

        @Override
        public boolean muted(Object reel) {
            return muted.contains(reel);
        }

        @Override
        public int professional(Object reel) {
            Integer type = types.get(reel);
            return type == null ? TrayAccounts.UNSAID : type;
        }
    }

    private static List<Object> hide(List<Object> reels, boolean muted, boolean pages, Table table) {
        return TrayAccounts.hideWith(CONTROLLER, reels, () -> muted, () -> pages, table);
    }

    /** A muted account's reel goes, watched or not; your own story, a live and the rest stay, in order (#977). */
    @Test
    public void mutedAccountsGo() {
        Object own = "own", fresh = "fresh", quiet = "quiet", quietWatched = "quietWatched", live = "live";
        Table table = new Table().state(own, WatchedStories.OWN).state(fresh, 0).state(quiet, 0).state(quietWatched, 1)
                .state(live, WatchedStories.PINNED).mutes(quiet).mutes(quietWatched).mutes(own).mutes(live);
        List<Object> reels = new ArrayList<>(Arrays.asList(own, fresh, quiet, quietWatched, live));

        FeedFilterCounters.snapshotAndClear();
        List<Object> kept = hide(reels, true, false, table);

        assertEquals(Arrays.asList(own, fresh, live), kept);
        assertEquals("the list Instagram handed over stays as it was", 5, reels.size());
        assertEquals("the account is read once a list", 1, table.sessions);
        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains(TrayAccounts.MUTED_ROUTE));
        assertTrue(report, report.contains(TrayAccounts.MUTED + " 2"));
    }

    /** A business or creator account's reel goes; a personal one, one that doesn't say and your own stay (#940). */
    @Test
    public void businessAndCreatorAccountsGo() {
        Object own = "own", friend = "friend", shop = "shop", unsaid = "unsaid";
        Table table = new Table().state(own, WatchedStories.OWN).state(friend, 0).state(shop, 1).state(unsaid, 0)
                .type(own, TrayAccounts.PROFESSIONAL).type(friend, TrayAccounts.PERSONAL).type(shop, TrayAccounts.PROFESSIONAL);
        List<Object> reels = new ArrayList<>(Arrays.asList(own, friend, shop, unsaid));

        FeedFilterCounters.snapshotAndClear();
        assertEquals(Arrays.asList(own, friend, unsaid), hide(reels, false, true, table));
        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains(TrayAccounts.PAGES_ROUTE));
        assertTrue(report, report.contains(TrayAccounts.PAGE + " 1"));
    }

    /** Each switch takes only its own accounts. */
    @Test
    public void eachSwitchTakesOnlyItsOwn() {
        Object quiet = "quiet", shop = "shop";
        Table table = new Table().state(quiet, 0).state(shop, 0).mutes(quiet).type(shop, TrayAccounts.PROFESSIONAL);
        List<Object> reels = new ArrayList<>(Arrays.asList(quiet, shop));
        assertEquals(Arrays.asList(shop), hide(reels, true, false, table));
        assertEquals(Arrays.asList(quiet), hide(reels, false, true, table));
        assertEquals(new ArrayList<>(), hide(reels, true, true, table));
    }

    /** Both off, the list isn't read at all. */
    @Test
    public void offEveryReelStays() {
        Table table = new Table().state("quiet", 0).mutes("quiet");
        List<Object> reels = new ArrayList<>(Arrays.asList("quiet"));
        assertSame(reels, hide(reels, false, false, table));
        assertEquals(0, table.sessions);
    }

    /** Nothing to take, the very list comes back; a null reel stays where it is. */
    @Test
    public void aListWithNothingToTakeComesBackItself() {
        List<Object> reels = new ArrayList<>(Arrays.asList("fresh", null));
        assertSame(reels, hide(reels, true, true, new Table().state("fresh", 0)));
        assertEquals(Arrays.asList(null, "fresh"),
                hide(new ArrayList<>(Arrays.asList("quiet", null, "fresh")), true, false, new Table().state("quiet", 0).mutes("quiet").state("fresh", 0)));
    }

    /** No account to ask for, or a reader that throws, gives the list back as it came. */
    @Test
    public void withoutAnAccountOrOnAFailureEveryReelStays() {
        List<Object> reels = new ArrayList<>(Arrays.asList("quiet"));
        Table table = new Table().state("quiet", 0).mutes("quiet");
        assertSame(reels, TrayAccounts.hideWith(new Object(), reels, () -> true, () -> true, table));
        Table broken = new Table() {
            @Override
            public boolean muted(Object reel) {
                throw new IllegalStateException("moved");
            }
        }.state("quiet", 0);
        assertSame(reels, hide(reels, true, false, broken));
        assertNull(hide(null, true, true, table));
    }

    /** As built, the stubs say nothing: no owner, not muted. */
    @Test
    public void unpatchedTheOwnerSaysNothing() {
        assertEquals(TrayAccounts.UNSAID, TrayAccounts.professionalOf("reel"));
        assertEquals(0, TrayAccounts.muted("reel"));
        assertNull(TrayAccounts.owner("reel"));
    }

    /** Both switches start off, and read off while HushGram is paused. */
    @Test
    public void theSwitchesStartOffAndReadOffWhilePaused() {
        TrayAccounts.mutedReaderForTests = true;
        TrayAccounts.pagesReaderForTests = true;
        assertFalse(Settings.HIDE_MUTED_STORIES.get());
        assertFalse(Settings.HIDE_PAGE_STORIES.get());
        assertFalse(TrayAccounts.mutedOn());
        assertFalse(TrayAccounts.pagesOn());
        Settings.HIDE_MUTED_STORIES.save(true);
        Settings.HIDE_PAGE_STORIES.save(true);
        try {
            assertTrue(TrayAccounts.mutedOn());
            assertTrue(TrayAccounts.pagesOn());
            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertFalse(TrayAccounts.mutedOn());
            assertFalse(TrayAccounts.pagesOn());
        } finally {
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
            Settings.HIDE_MUTED_STORIES.save(false);
            Settings.HIDE_PAGE_STORIES.save(false);
            TrayAccounts.mutedReaderForTests = null;
            TrayAccounts.pagesReaderForTests = null;
        }
    }

    /** A switch whose reader the patch couldn't fill on this build reads off, so its hook does nothing, even when saved on. */
    @Test
    public void aSwitchWithoutItsReaderReadsOff() {
        Settings.HIDE_MUTED_STORIES.save(true);
        Settings.HIDE_PAGE_STORIES.save(true);
        try {
            assertFalse("unpatched, neither reader is in", TrayAccounts.mutedOn() || TrayAccounts.pagesOn());
            TrayAccounts.mutedReaderForTests = false;
            TrayAccounts.pagesReaderForTests = true;
            assertFalse(TrayAccounts.mutedOn());
            assertTrue(TrayAccounts.pagesOn());
            TrayAccounts.mutedReaderForTests = true;
            TrayAccounts.pagesReaderForTests = false;
            assertTrue(TrayAccounts.mutedOn());
            assertFalse(TrayAccounts.pagesOn());
        } finally {
            Settings.HIDE_MUTED_STORIES.save(false);
            Settings.HIDE_PAGE_STORIES.save(false);
            TrayAccounts.mutedReaderForTests = null;
            TrayAccounts.pagesReaderForTests = null;
        }
    }

    /** As built, the stubs read nothing, so the tray's hook keeps every reel even with both switches on. */
    @Test
    public void unpatchedTheHookKeepsEveryReel() {
        Settings.HIDE_MUTED_STORIES.save(true);
        Settings.HIDE_PAGE_STORIES.save(true);
        try {
            List<Object> reels = new ArrayList<>(Arrays.asList("a", "b"));
            assertSame(reels, WatchedStories.hide(CONTROLLER, reels));
        } finally {
            Settings.HIDE_MUTED_STORIES.save(false);
            Settings.HIDE_PAGE_STORIES.save(false);
        }
    }
}
