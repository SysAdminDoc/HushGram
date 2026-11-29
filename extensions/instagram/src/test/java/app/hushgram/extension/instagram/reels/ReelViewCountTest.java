/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * What Show view counts on reels answers (#936): the state of the reel's play count for the comment
 * count's copy to build, with the play count first, then Instagram's play count, then the view count,
 * and nothing for a reel without one, a reel whose poster hid counts, the switch off, paused or
 * before the settings are read. The text gets a play sign, and a screen reader hears the views.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelViewCountTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** Stands in for Instagram's count state, which holds the int it's made from. */
    static final class Count {
        final int count;

        Count(int count) {
            this.count = count;
        }
    }

    /** Stands in for the reel's Media, with the counts Instagram may send. */
    static final class Media {
        Integer plays;
        Integer igPlays;
        Integer views;
        Boolean hidden;
    }

    /** Reads a model that's a Media itself, the way the patch's stubs read the UFI's model on a phone. */
    static final class Reads implements ReelViewCount.Reader {
        final List<String> read = new ArrayList<>();
        RuntimeException failure;

        @Override public Object media(Object model) {
            read.add("media");
            if (failure != null) throw failure;
            return model instanceof Media ? model : null;
        }

        @Override public Integer playCount(Object media) {
            read.add("plays");
            return ((Media) media).plays;
        }

        @Override public Integer igPlayCount(Object media) {
            read.add("ig plays");
            return ((Media) media).igPlays;
        }

        @Override public Integer viewCount(Object media) {
            read.add("views");
            return ((Media) media).views;
        }

        @Override public Boolean countsHidden(Object media) {
            read.add("hidden");
            return ((Media) media).hidden;
        }

        @Override public Object countState(int count) {
            return new Count(count);
        }
    }

    private final Reads reads = new Reads();

    @Before
    public void prepare() {
        reset();
    }

    @After
    public void restore() {
        reset();
    }

    private static void reset() {
        Settings.SHOW_REEL_VIEW_COUNT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        ReelViewCount.forgetForTests();
    }

    private Object state(Object model) {
        return ReelViewCount.stateFor(model, reads, () -> true);
    }

    private static int count(Object state) {
        return ((Count) state).count;
    }

    private static Media media(Integer plays, Integer igPlays, Integer views) {
        Media media = new Media();
        media.plays = plays;
        media.igPlays = igPlays;
        media.views = views;
        return media;
    }

    private static String report() {
        StringBuilder all = new StringBuilder();
        for (String line : HookStatus.report()) all.append(line).append('\n');
        return all.toString();
    }

    @Test
    public void theSwitchStartsOff() {
        assertFalse(Settings.SHOW_REEL_VIEW_COUNT.get());
        assertNull("off, the copy builds nothing", ReelViewCount.state(media(5, null, null)));
    }

    /** The play count first, then Instagram's play count, then the view count, as Hide reels with few views reads them. */
    @Test
    public void thePlayCountComesFirstThenTheOthers() {
        assertEquals(1200, count(state(media(1200, 900, 40))));
        assertEquals(900, count(state(media(null, 900, 40))));
        assertEquals(40, count(state(media(null, null, 40))));
        String report = report();
        assertTrue(report, report.contains(FamilyNames.REEL_DECLUTTER + ": invoked 3"));
        assertTrue(report, report.contains(ReelViewCount.SHOWN + " 3"));
    }

    @Test
    public void aReelWithoutACountShowsNone() {
        assertNull("no counts", state(media(null, null, null)));
        assertNull("a zero", state(media(0, 7, 7)));
        assertNull("no Media", state("not a reel"));
        assertNull("no model", state(null));
        String report = report();
        assertTrue(report, report.contains(ReelViewCount.NO_COUNT + " 3"));
        assertFalse(report, report.contains(ReelViewCount.SHOWN));
    }

    /** A poster who hid their like and view counts gets no view count, and the counts aren't even read. */
    @Test
    public void aReelWhosePosterHidCountsShowsNone() {
        Media hidden = media(1200, null, null);
        hidden.hidden = Boolean.TRUE;
        assertNull(state(hidden));
        assertFalse(reads.read.toString(), reads.read.contains("plays"));
        Media shown = media(1200, null, null);
        shown.hidden = Boolean.FALSE;
        assertEquals(1200, count(state(shown)));
    }

    @Test
    public void offPausedOrNotReadyShowNone() {
        Media reel = media(5, null, null);
        assertNull("off", ReelViewCount.stateFor(reel, reads, () -> false));
        assertTrue("off reads nothing", reads.read.isEmpty());

        Settings.SHOW_REEL_VIEW_COUNT.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertNull("paused", ReelViewCount.state(reel));
        assertTrue("the saved choice is kept", Settings.SHOW_REEL_VIEW_COUNT.savedValue());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertNull("not ready", ReelViewCount.state(reel)));
        assertNull("on, and the stubs read nothing as built", ReelViewCount.state(reel));
        assertTrue(report(), report().contains(ReelViewCount.NO_COUNT + " 1"));
    }

    @Test
    public void aThrowShowsNoneAndIsReported() {
        reads.failure = new IllegalStateException("broken");
        assertNull(state(media(5, null, null)));
        String report = report();
        assertTrue(report, report.contains("'" + ReelViewCount.STATE + "' hook (it threw java.lang.IllegalStateException)"));
    }

    @Test
    public void theTextGetsAPlaySignThatStaysOnItsLine() {
        assertEquals(ReelViewCount.PLAY_SIGN + "1.2K", ReelViewCount.label("1.2K"));
        assertEquals(3, ReelViewCount.PLAY_SIGN.length());
        assertEquals(0x25B6, ReelViewCount.PLAY_SIGN.charAt(0));
        assertEquals("drawn as text, not as an emoji", 0xFE0E, ReelViewCount.PLAY_SIGN.charAt(1));
        assertEquals("no break before the number", 0x00A0, ReelViewCount.PLAY_SIGN.charAt(2));
        assertNull(ReelViewCount.label(null));
    }

    /** A screen reader hears the whole number of views, and the button row knows the view by it. */
    @Test
    public void aScreenReaderHearsTheViews() {
        assertEquals("1 view", ReelViewCount.description(1));
        assertEquals("1,234 views", ReelViewCount.description(1234));
        assertEquals("an Integer, as the stock code hands it", "56 views", ReelViewCount.description(Integer.valueOf(56)));
        assertTrue(ReelViewCount.isViewCount("1,234 views"));
        assertTrue(ReelViewCount.isViewCount("1 view"));
        assertFalse("Instagram's own counts", ReelViewCount.isViewCount("Comment number is 2"));
        assertFalse(ReelViewCount.isViewCount(null));
        assertFalse(ReelViewCount.isViewCount(""));
    }

    /** Only the latest descriptions are kept, so a long scroll doesn't grow the set. */
    @Test
    public void onlyTheLatestDescriptionsAreKept() {
        for (int views = 1; views <= ReelViewCount.KEPT_DESCRIPTIONS + 10; views++) ReelViewCount.description(views);
        assertFalse("the oldest are gone", ReelViewCount.isViewCount("1 view"));
        assertTrue("the latest stay", ReelViewCount.isViewCount(
                (ReelViewCount.KEPT_DESCRIPTIONS + 10) + " views"));
        ReelViewCount.description(11);
        for (int views = 200; views < 200 + ReelViewCount.KEPT_DESCRIPTIONS - 1; views++) ReelViewCount.description(views);
        assertTrue("one asked again moves to the back", ReelViewCount.isViewCount("11 views"));
    }
}
