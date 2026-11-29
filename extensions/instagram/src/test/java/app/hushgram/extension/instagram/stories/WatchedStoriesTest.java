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
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

/** What Hide stories you've watched leaves out of Home's stories tray and the viewer it opens (#940). */
@RunWith(RobolectricTestRunner.class)
public class WatchedStoriesTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private static final Object SESSION = new Object();
    private static final Object CONTROLLER = new Object();

    /** A reader answering each reel's state from a table, for the account of [CONTROLLER] only. */
    private static final class Table implements WatchedStories.Reader {
        final Map<Object, Integer> states = new HashMap<>();
        int sessions;

        Table with(Object reel, int state) {
            states.put(reel, state);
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
    }

    private static List<Object> hide(List<Object> reels, Table table) {
        return WatchedStories.hideWith(CONTROLLER, reels, () -> true, table);
    }

    /** Only an account whose stories are all watched goes; new, your own, special and live ones stay, in order. */
    @Test
    public void onlyAccountsAllWatchedGo() {
        Object own = "own", fresh = "fresh", watched = "watched", live = "live", later = "later", partly = "partly";
        Table table = new Table().with(own, WatchedStories.OWN).with(fresh, 0).with(watched, 1)
                .with(live, WatchedStories.PINNED).with(later, 1).with(partly, 0);
        List<Object> reels = new ArrayList<>(Arrays.asList(own, fresh, watched, live, later, partly));

        FeedFilterCounters.snapshotAndClear();
        List<Object> kept = hide(reels, table);

        assertEquals(Arrays.asList(own, fresh, live, partly), kept);
        assertEquals("the list Instagram handed over stays as it was", 6, reels.size());
        assertEquals("the account is read once a list", 1, table.sessions);
        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains(WatchedStories.ROUTE));
        assertTrue(report, report.contains(WatchedStories.WATCHED + " 2"));
    }

    /** Nothing watched, the very list comes back. */
    @Test
    public void aListWithNothingWatchedComesBackItself() {
        Object own = "own", fresh = "fresh";
        List<Object> reels = new ArrayList<>(Arrays.asList(own, fresh, "unknown"));
        assertSame(reels, hide(reels, new Table().with(own, WatchedStories.OWN).with(fresh, 0)));
    }

    /** A null reel in the list is left where it is. */
    @Test
    public void aNullReelStays() {
        List<Object> reels = new ArrayList<>(Arrays.asList("watched", null, "fresh"));
        assertEquals(Arrays.asList(null, "fresh"), hide(reels, new Table().with("watched", 1).with("fresh", 0)));
    }

    /** Off, the list isn't read at all. */
    @Test
    public void offEveryReelStays() {
        Table table = new Table().with("watched", 1);
        List<Object> reels = new ArrayList<>(Collections.singletonList("watched"));
        assertSame(reels, WatchedStories.hideWith(CONTROLLER, reels, () -> false, table));
        assertEquals(0, table.sessions);
    }

    /** No account to ask for, every reel stays. */
    @Test
    public void withoutAnAccountEveryReelStays() {
        Table table = new Table().with("watched", 1);
        List<Object> reels = new ArrayList<>(Collections.singletonList("watched"));
        assertSame(reels, WatchedStories.hideWith(new Object(), reels, () -> true, table));
    }

    /** A reader that throws gives the list back as it came. */
    @Test
    public void aFailureKeepsTheList() {
        List<Object> reels = new ArrayList<>(Arrays.asList("watched", "fresh"));
        WatchedStories.Reader broken = new WatchedStories.Reader() {
            @Override
            public Object session(Object holder) {
                return SESSION;
            }

            @Override
            public int seen(Object session, Object reel) {
                throw new IllegalStateException("moved");
            }
        };
        assertSame(reels, WatchedStories.hideWith(CONTROLLER, reels, () -> true, broken));
    }

    /** A null or empty list comes back as it was. */
    @Test
    public void nullAndEmptyListsComeBack() {
        assertNull(hide(null, new Table()));
        List<Object> empty = new ArrayList<>();
        assertSame(empty, hide(empty, new Table()));
    }

    /** The switch starts off, and reads off while HushGram is paused. */
    @Test
    public void theSwitchStartsOffAndReadsOffWhilePaused() {
        assertFalse(Settings.HIDE_WATCHED_STORIES.get());
        assertFalse(WatchedStories.on());
        Settings.HIDE_WATCHED_STORIES.save(true);
        try {
            assertTrue(WatchedStories.on());
            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertFalse(WatchedStories.on());
        } finally {
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
            Settings.HIDE_WATCHED_STORIES.save(false);
        }
    }

    /** As built, the stubs read nothing, so the hook keeps every reel even with the switch on. */
    @Test
    public void unpatchedTheHookKeepsEveryReel() {
        Settings.HIDE_WATCHED_STORIES.save(true);
        try {
            List<Object> reels = new ArrayList<>(Arrays.asList("a", "b"));
            assertSame(reels, WatchedStories.hide(CONTROLLER, reels));
            assertNull(WatchedStories.session(CONTROLLER));
            assertEquals(WatchedStories.PINNED, WatchedStories.seen(SESSION, "a"));
        } finally {
            Settings.HIDE_WATCHED_STORIES.save(false);
        }
    }
}
