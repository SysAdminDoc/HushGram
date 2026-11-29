/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/** When an add that lost every reel has the Reels viewer asked for its next page (#921), and when it doesn't. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelsAddsTest {
    private static final String REELS_TAB = "clips_viewer_clips_tab";
    private static final String ROUTE = "reels items added";
    private static final String FAMILY = FamilyNames.LOW_VIEW_REELS;
    private static final String NAME = "Low view reels";

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final List<String> asked = new ArrayList<>();
    private final AtomicLong now = new AtomicLong(1_000_000L);

    @Before
    public void record() {
        HookStatus.clear();
        FeedFilterCounters.clear();
        ReelsAdds.forgetAsks();
        ReelsAdds.clock = now::get;
        ReelsAdds.pager = (module, family, name) -> asked.add(module + "|" + family + "|" + name);
    }

    @After
    public void restore() {
        ReelsAdds.pager = ReelsAdds.PAGER;
        ReelsAdds.clock = () -> System.nanoTime() / 1_000_000L;
        ReelsAdds.forgetAsks();
        HookStatus.clear();
        FeedFilterCounters.clear();
    }

    private boolean emptied(int held, boolean behindOpening, String module) {
        return ReelsAdds.emptied(held, behindOpening, module, ROUTE, FAMILY, NAME);
    }

    private static String report() {
        return FeedFilterCounters.report().toString();
    }

    /** An add the viewer takes while it holds two or more items, emptied, asks the viewer behind it once. */
    @Test
    public void anEmptiedAddAsksTheViewerForItsNextPage() {
        emptied(2, true, REELS_TAB);
        assertEquals(Collections.singletonList(REELS_TAB + "|" + FAMILY + "|" + NAME), asked);
        emptied(40, true, "clips_viewer_friends_lane");
        assertEquals(2, asked.size());
        String report = report();
        assertTrue(report, report.contains(ReelsAdds.ASKED + " 2"));
    }

    /**
     * The head pages, the add behind the opening reel, a page at the network join, a reel inserted on
     * its own and a viewer that can't be told never ask: those either keep a reel or are a single slot.
     */
    @Test
    public void nothingButALaterAddAsks() {
        emptied(0, true, REELS_TAB);
        emptied(1, true, REELS_TAB);
        emptied(ReelsAdds.PAGE, true, REELS_TAB);
        emptied(5, false, REELS_TAB);
        emptied(5, true, null);
        assertEquals(Collections.emptyList(), asked);
        assertFalse(report(), report().contains(ReelsAdds.ASKED));
    }

    /**
     * A viewer gets {@link ReelsAdds#MOST_ASKS} asks in a row, each within {@link ReelsAdds#STREAK_MS}
     * of the last, so a tab where every page loses every reel doesn't load on by itself for good. The
     * add after those stays whole, so the tab doesn't stand on the placeholder (#934), and the count
     * starts over. Another viewer has its own count.
     */
    @Test
    public void asksInARowStopAtTheMostAndTheNextAddStaysWhole() {
        for (int ask = 0; ask < ReelsAdds.MOST_ASKS; ask++) {
            now.addAndGet(1_000);
            assertFalse("an add that asks loses its reels", emptied(3, true, REELS_TAB));
        }
        assertEquals(ReelsAdds.MOST_ASKS, asked.size());
        now.addAndGet(1_000);
        assertTrue("the ninth in a row stays whole", emptied(3, true, REELS_TAB));
        assertEquals("and asks nothing", ReelsAdds.MOST_ASKS, asked.size());
        assertTrue(report(), report().contains(ReelsAdds.ASKS_SPENT + " 1"));

        assertFalse(emptied(3, true, "clips_viewer_friends_lane"));
        assertEquals("another viewer counts its own", ReelsAdds.MOST_ASKS + 1, asked.size());

        now.addAndGet(1_000);
        assertFalse("the count starts over after the whole add", emptied(3, true, REELS_TAB));
        assertEquals(ReelsAdds.MOST_ASKS + 2, asked.size());
        assertEquals(REELS_TAB + "|" + FAMILY + "|" + NAME, asked.get(asked.size() - 1));
    }

    /** A pause longer than {@link ReelsAdds#STREAK_MS} after the last ask starts the count over; one at the edge doesn't. */
    @Test
    public void aPauseStartsTheCountOver() {
        for (int ask = 0; ask < ReelsAdds.MOST_ASKS; ask++) {
            now.addAndGet(1_000);
            emptied(3, true, REELS_TAB);
        }
        now.set(now.get() + ReelsAdds.STREAK_MS);
        assertTrue("still in a row at the edge of the pause", emptied(3, true, REELS_TAB));
        assertEquals(ReelsAdds.MOST_ASKS, asked.size());

        for (int ask = 0; ask < ReelsAdds.MOST_ASKS; ask++) {
            now.addAndGet(1_000);
            emptied(3, true, REELS_TAB);
        }
        assertEquals(2 * ReelsAdds.MOST_ASKS, asked.size());
        now.set(now.get() + ReelsAdds.STREAK_MS + 1);
        assertFalse("a pause starts the count over", emptied(3, true, REELS_TAB));
        assertEquals(2 * ReelsAdds.MOST_ASKS + 1, asked.size());
    }

    /** A build that can't ask counts nothing and uses no ask, so a later build's asks are all there. */
    @Test
    public void anAskThatCantGoUsesNoSlot() {
        ReelsAdds.pager = (module, family, name) -> false;
        for (int ask = 0; ask < ReelsAdds.MOST_ASKS + 2; ask++) {
            now.addAndGet(1_000);
            assertFalse("an add a build can't ask for still loses its reels", emptied(3, true, REELS_TAB));
        }
        String report = report();
        assertFalse(report, report.contains(ReelsAdds.ASKED));
        assertFalse(report, report.contains(ReelsAdds.ASKS_SPENT));

        ReelsAdds.pager = (module, family, name) -> asked.add(module);
        for (int ask = 0; ask < ReelsAdds.MOST_ASKS; ask++) {
            now.addAndGet(1_000);
            emptied(3, true, REELS_TAB);
        }
        assertEquals(ReelsAdds.MOST_ASKS, asked.size());
    }

    /** A pager that throws is reported under the filter's family and never reaches the filter. */
    @Test
    public void aThrowingAskIsReportedNotThrown() {
        ReelsAdds.pager = (module, family, name) -> {
            throw new IllegalStateException("no viewer");
        };
        emptied(3, true, REELS_TAB);
        String missing = HookStatus.missing(FAMILY).toString();
        assertTrue(missing, missing.contains(NAME + " next page"));
    }

    /** On a build the patch didn't fill, the real pager and the viewer walk both answer that they can't. */
    @Test
    public void anUnpatchedBuildCantAsk() {
        assertFalse(ReelsAdds.PAGER.ask(REELS_TAB, FAMILY, NAME));
        assertFalse(ReelsAdds.nextPage(REELS_TAB, FAMILY, NAME));
        assertFalse(ReelsAdds.nextPage(null, FAMILY, NAME));
        ReelsAdds.pager = ReelsAdds.PAGER;
        emptied(3, true, REELS_TAB);
        assertFalse(report(), report().contains(ReelsAdds.ASKED));
        assertEquals(Arrays.asList(), HookStatus.missing(FAMILY));
    }
}
