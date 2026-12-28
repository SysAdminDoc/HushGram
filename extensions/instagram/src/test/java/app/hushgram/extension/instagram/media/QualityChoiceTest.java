/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * Default playback quality as Instagram's DASH format evaluator asks it: once, the first time the
 * evaluator chooses a track, right after it keeps the tracks it chooses among. The hook hands the
 * evaluator's own custom-quality setter the label the chosen quality plays.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class QualityChoiceTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** The rungs of a reel's manifest as Meta labels them (meta-public-dash.mpd). */
    private static final String[] REEL = {"240p", "270p", "360p", "480p", "540p", "640p", "720p", "1080p"};

    /** Instagram's evaluator as far as the hook sees it: its tracks and the track it keeps to. */
    private static final class Evaluator {
        String customTrack;
        Format[] formats;

        Evaluator(String... labels) {
            formats = new Format[labels.length];
            for (int i = 0; i < labels.length; i++) formats[i] = new Format("track-" + i, labels[i]);
        }

        /** What the custom-quality setter does: keeps the id of the track with [label], or none. */
        void setCustomQuality(String label) {
            customTrack = null;
            if (label == null) return;
            for (Format format : formats) {
                if (label.equals(format.label)) {
                    customTrack = format.id;
                    return;
                }
            }
        }

        /** The label of the track the evaluator keeps to, or null while it chooses by bandwidth. */
        String playing() {
            for (Format format : formats) {
                if (format.id.equals(customTrack)) return format.label;
            }
            return null;
        }
    }

    private static final class Format {
        final String id;
        final String label;

        Format(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    /** Reads and sets the fakes above the way the patch's stubs do Instagram's evaluator and tracks. */
    private static class FakeAccess implements QualityChoice.Evaluator {
        RuntimeException failure;
        boolean setterKeepsNothing;

        @Override
        public String customTrack(Object evaluator) {
            if (failure != null) throw failure;
            return ((Evaluator) evaluator).customTrack;
        }

        @Override
        public Object[] formats(Object evaluator) {
            if (failure != null) throw failure;
            return ((Evaluator) evaluator).formats;
        }

        @Override
        public String label(Object format) {
            return ((Format) format).label;
        }

        @Override
        public void setCustomQuality(Object evaluator, String label) {
            ((Evaluator) evaluator).setCustomQuality(setterKeepsNothing ? "no such label" : label);
        }

        @Override
        public void setFormats(Object evaluator, Object[] formats) {
            ((Evaluator) evaluator).formats = (Format[]) formats;
        }
    }

    private FakeAccess access;

    @Before
    public void inBuild() {
        access = new FakeAccess();
        QualityChoice.access = access;
        QualityChoice.inBuildForTests = Boolean.TRUE;
        HookStatus.clear();
    }

    @After
    public void restore() {
        QualityChoice.access = QualityChoice.PATCHED;
        QualityChoice.inBuildForTests = null;
        QualityChoice.qualityForTests = null;
        QualityChoice.forget();
        PauseForTests.resume();
        Settings.DEFAULT_PLAYBACK_QUALITY.resetToDefault();
        Settings.PLAYBACK_QUALITY.resetToDefault();
        Settings.PLAYBACK_QUALITY_STEPS_DOWN.resetToDefault();
        BaseSettings.DEBUG.resetToDefault();
        HookStatus.clear();
        LogBufferManager.clearLogBuffer();
    }

    private static String statusLine() {
        for (String line : HookStatus.report()) {
            if (line.startsWith(FamilyNames.PLAYBACK_QUALITY + ":")) return line;
        }
        return null;
    }

    /** What a new video plays: its evaluator's first choice, then the label of the track it keeps to. Null is Instagram's own choice. */
    private static String firstChoice(Evaluator evaluator) {
        QualityChoice.firstChoice(evaluator);
        return evaluator.playing();
    }

    /** The same, for a video that starts [atMs] into the clock {@link #choice} reads. */
    private static String firstChoice(Evaluator evaluator, long atMs) {
        QualityChoice.starting(evaluator, atMs);
        return evaluator.playing();
    }

    @Test
    public void eachChoicePicksItsRung() {
        assertNull(PlaybackQuality.AUTO.pick(Arrays.asList(REEL)));
        assertEquals("240p", PlaybackQuality.DATA_SAVER.pick(Arrays.asList(REEL)));
        assertEquals("480p", PlaybackQuality.P480.pick(Arrays.asList(REEL)));
        assertEquals("720p", PlaybackQuality.P720.pick(Arrays.asList(REEL)));
        assertEquals("1080p", PlaybackQuality.HIGHEST.pick(Arrays.asList(REEL)));

        // A ceiling takes the closest rung above when a video has nothing that low.
        assertEquals("720p", PlaybackQuality.P480.pick(Arrays.asList("1080p", "720p")));
        assertEquals("360p", PlaybackQuality.P720.pick(Arrays.asList("240p", "360p")));
        // Labels are Meta's, whatever order the tracks come in, and one it doesn't write as a
        // quality is skipped rather than guessed.
        assertEquals("406p", PlaybackQuality.P480.pick(Arrays.asList("HD", null, "", "1080p", "406p", "720P")));
        assertEquals("720P", PlaybackQuality.HIGHEST.pick(Arrays.asList("HD", "406p", "720P")));
        assertNull(PlaybackQuality.HIGHEST.pick(Arrays.asList(null, "HD", "p", "10000p")));
        assertNull(PlaybackQuality.DATA_SAVER.pick(Collections.emptyList()));
        assertNull(PlaybackQuality.DATA_SAVER.pick(null));

        for (PlaybackQuality quality : PlaybackQuality.values()) {
            assertSame(quality, PlaybackQuality.fromFile(quality.fileValue));
        }
        assertNull(PlaybackQuality.fromFile("P720"));
        assertNull(PlaybackQuality.fromFile(720));
    }

    /** Picked in Morphe Manager, the switch is on and the quality is Instagram's, so nothing changes. */
    @Test
    public void onItsDefaultsInstagramPicksTheQuality() {
        assertTrue("picking the patch is the choice to use it", Settings.DEFAULT_PLAYBACK_QUALITY.get());
        assertSame(PlaybackQuality.AUTO, Settings.PLAYBACK_QUALITY.get());
        Evaluator video = new Evaluator(REEL);
        assertNull(firstChoice(video));
        assertNull("the setter was handed a label", video.customTrack);
        assertEquals(FamilyNames.PLAYBACK_QUALITY + ": invoked 1, 0 found, 0 missing", statusLine());
    }

    /** The acceptance: a chosen quality is what a new video plays, where the video offers it. */
    @Test
    public void aNewVideoStartsAtTheChosenQuality() {
        String[][] expected = {
                {PlaybackQuality.DATA_SAVER.name(), "240p"},
                {PlaybackQuality.P480.name(), "480p"},
                {PlaybackQuality.P720.name(), "720p"},
                {PlaybackQuality.HIGHEST.name(), "1080p"},
        };
        for (String[] row : expected) {
            Settings.PLAYBACK_QUALITY.save(PlaybackQuality.valueOf(row[0]));
            assertEquals(row[0], row[1], firstChoice(new Evaluator(REEL)));
        }
        // A video whose lowest rung is above the ceiling plays that rung.
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.P480);
        assertEquals("720p", firstChoice(new Evaluator("1080p", "720p")));
        assertEquals(FamilyNames.PLAYBACK_QUALITY + ": invoked 5, 1 found, 0 missing. Counted: "
                + QualityChoice.APPLIED + " 5", statusLine());
    }

    /** A track group with no quality labels, such as a video's sound, is left to Instagram. */
    @Test
    public void tracksWithoutQualitiesAreLeftToInstagram() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.DATA_SAVER);
        assertNull(firstChoice(new Evaluator(null, null)));
        assertNull(firstChoice(new Evaluator()));
        Evaluator unread = new Evaluator(REEL);
        QualityChoice.access = new FakeAccess() {
            @Override
            public Object[] formats(Object evaluator) {
                return null;
            }
        };
        assertNull("an evaluator with no tracks yet", firstChoice(unread));
        assertEquals(FamilyNames.PLAYBACK_QUALITY + ": invoked 3, 0 found, 0 missing", statusLine());
    }

    /** An evaluator that already keeps to a track, whoever set it, keeps it. */
    @Test
    public void aTrackTheEvaluatorAlreadyKeepsToStays() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator chosen = new Evaluator(REEL);
        chosen.setCustomQuality("540p");
        assertEquals("540p", firstChoice(chosen));

        Evaluator playing = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(playing));
        // Instagram's own setter still changes it afterwards, as its debug overlay's pick does.
        playing.setCustomQuality("360p");
        assertEquals("360p", playing.playing());
    }

    @Test
    public void offPausedOrNotInTheBuildInstagramPicks() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.DATA_SAVER);
        Settings.DEFAULT_PLAYBACK_QUALITY.save(false);
        assertNull(firstChoice(new Evaluator(REEL)));
        Settings.DEFAULT_PLAYBACK_QUALITY.save(true);

        for (HushgramPause.Reason reason : new HushgramPause.Reason[] {
                HushgramPause.Reason.SWITCH, HushgramPause.Reason.CRASH_LOOP}) {
            PauseForTests.pause(reason);
            assertNull(reason.name(), firstChoice(new Evaluator(REEL)));
        }
        PauseForTests.resume();

        QualityChoice.inBuildForTests = Boolean.FALSE;
        assertNull(firstChoice(new Evaluator(REEL)));
        QualityChoice.inBuildForTests = Boolean.TRUE;
        assertEquals("240p", firstChoice(new Evaluator(REEL)));
    }

    /** A setter that keeps no track for the label read is reported, and the video plays as Instagram picks. */
    @Test
    public void aSetterThatKeepsNothingIsReported() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.P720);
        access.setterKeepsNothing = true;
        assertNull(firstChoice(new Evaluator(REEL)));
        assertFalse(HookStatus.missing(FamilyNames.PLAYBACK_QUALITY).isEmpty());
        assertFalse("counted a video the setter didn't keep to",
                statusLine().contains(QualityChoice.APPLIED));
    }

    @Test
    public void aFailureIsReportedAndInstagramPicks() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.P720);
        Evaluator video = new Evaluator(REEL);
        access.failure = new IllegalStateException("the stub failed");
        assertNull(firstChoice(video));
        assertNull(video.customTrack);
        assertTrue(HookStatus.missing(FamilyNames.PLAYBACK_QUALITY).get(0)
                .startsWith("a working 'first choice' hook (it threw "));
    }

    /** Until the patch fills the stubs in, no evaluator has tracks or a kept track, and every track has no label. */
    @Test
    public void theStubsAnswerNothing() {
        assertNull(QualityReader.customTrack(new Object()));
        assertNull(QualityReader.trackFormats(new Object()));
        assertNull(QualityReader.formatLabel(new Object()));
        QualityReader.setCustomQuality(new Object(), "720p");
        QualityReader.setTrackFormats(new Object(), new Object[0]);
        QualityChoice.access = QualityChoice.PATCHED;
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.P720);
        QualityChoice.firstChoice(new Object());
        assertEquals(FamilyNames.PLAYBACK_QUALITY + ": invoked 1, 0 found, 0 missing", statusLine());
    }

    /**
     * A new video's first choice as Instagram's player makes it: the choice comes with the whole
     * track group, then the evaluator keeps the first [kept] of those tracks, the ones Instagram's
     * caps left it, and the hook runs. Answers the label of the track it keeps to.
     */
    private static String firstChoiceOfGroup(Evaluator video, int kept) {
        Format[] group = video.formats;
        video.formats = null;
        QualityChoice.eachChoice(video, null, null, null, null, null, null, Arrays.copyOf(group, kept), group, 1f, 0L, 0L, 0L);
        video.formats = Arrays.copyOf(group, kept);
        QualityChoice.firstChoice(video);
        return video.playing();
    }

    /**
     * The acceptance (#761): Instagram's first choice keeps only the tracks its own caps leave,
     * such as one by width or one while the feed scrolls, and never looks at the rest again, so
     * Highest with Drop quality to keep playing off stayed under the video's top rung for its
     * whole length. Highest now plays the top of the whole track group the choice is handed, and
     * the log names what played, what the video offered and what Instagram's first choice had.
     */
    @Test
    public void highestPlaysTheTopOfTheWholeGroupNotOfTheFirstChoice() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Settings.PLAYBACK_QUALITY_STEPS_DOWN.save(false);
        BaseSettings.DEBUG.save(true);
        Evaluator video = new Evaluator(REEL);
        Format[] group = video.formats;
        assertEquals("1080p", firstChoiceOfGroup(video, 7));
        assertSame("the evaluator chooses among the whole group", group, video.formats);
        String report = LogBufferManager.buildExportText();
        String line = QualityChoice.PREFIX + "highest started a video at 1080p of " + String.join(", ", REEL)
                + ", where Instagram's first choice had only 240p, 270p, 360p, 480p, 540p, 640p, 720p.";
        assertTrue(report, report.contains(line));
        assertEquals("1080p", choice(video, 1000, 1000, 100));

        // A quality the first choice already has plays from the tracks it kept.
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.P720);
        Evaluator has = new Evaluator(REEL);
        assertEquals("720p", firstChoiceOfGroup(has, 7));
        assertEquals(7, has.formats.length);
        LogBufferManager.clearLogBuffer();

        // With the step down on, a video held under a recent step down can still climb to the top.
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Settings.PLAYBACK_QUALITY_STEPS_DOWN.save(true);
        Evaluator held = new Evaluator(REEL);
        assertEquals("1080p", firstChoiceOfGroup(held, 8));
        assertEquals("1080p", choice(held, 0, 0, 2000));
        assertEquals("1080p", choice(held, 1000, 1000, 1600));
        assertEquals("720p", choice(held, 2000, 2000, 1200));
        Evaluator next = new Evaluator(REEL);
        Format[] nextGroup = next.formats;
        next.formats = null;
        QualityChoice.eachChoice(next, null, null, null, null, null, null, null, nextGroup, 1f, 0L, 0L, 0L);
        next.formats = Arrays.copyOf(nextGroup, 6);
        assertEquals("held under the step down, from the whole group", "720p", firstChoice(next, 3000));
        assertSame("and able to climb back to its top", nextGroup, next.formats);
    }

    /**
     * The group is used only when it holds every track the first choice kept, the same tracks, and
     * a setter that keeps nothing from it puts the first choice's tracks back.
     */
    @Test
    public void onlyTheEvaluatorsOwnGroupIsChosenFrom() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator video = new Evaluator("240p", "480p", "720p");
        Format[] kept = video.formats;
        Format[] other = new Evaluator(REEL).formats;
        video.formats = null;
        QualityChoice.eachChoice(video, null, null, null, null, null, null, kept, other, 1f, 0L, 0L, 0L);
        video.formats = kept;
        assertEquals("another video's group", "720p", firstChoice(video));
        assertSame(kept, video.formats);

        Evaluator unlike = new Evaluator(REEL);
        Format[] lookalike = new Evaluator(REEL).formats;
        Format[] ownKept = Arrays.copyOf(unlike.formats, 7);
        unlike.formats = null;
        QualityChoice.eachChoice(unlike, null, null, null, null, null, null, ownKept, lookalike, 1f, 0L, 0L, 0L);
        unlike.formats = ownKept;
        assertEquals("labels alike, tracks not the same", "720p", firstChoice(unlike));

        Evaluator stale = new Evaluator(REEL);
        Format[] staleGroup = stale.formats;
        stale.formats = null;
        QualityChoice.eachChoice(stale, null, null, null, null, null, null, null, "not tracks", 1f, 0L, 0L, 0L);
        stale.formats = Arrays.copyOf(staleGroup, 7);
        assertEquals("no group handed over", "720p", firstChoice(stale));

        Evaluator later = new Evaluator(REEL);
        Format[] laterGroup = later.formats;
        later.formats = Arrays.copyOf(laterGroup, 7);
        QualityChoice.eachChoice(later, null, null, null, null, null, null, null, laterGroup, 1f, 0L, 0L, 0L);
        assertEquals("handed over once the evaluator already had tracks", "720p", firstChoice(later));
        assertNotSame(laterGroup, later.formats);

        access.setterKeepsNothing = true;
        Evaluator refused = new Evaluator(REEL);
        Format[] refusedGroup = refused.formats;
        refused.formats = null;
        QualityChoice.eachChoice(refused, null, null, null, null, null, null, null, refusedGroup, 1f, 0L, 0L, 0L);
        Format[] refusedKept = Arrays.copyOf(refusedGroup, 7);
        refused.formats = refusedKept;
        assertNull(firstChoice(refused));
        assertSame("the first choice's tracks are back", refusedKept, refused.formats);
        access.setterKeepsNothing = false;

        HookStatus.clear();
        access.failure = new IllegalStateException("the stub failed");
        QualityChoice.eachChoice(new Evaluator(REEL), null, null, null, null, null, null, null, other, 1f, 0L, 0L, 0L);
        assertTrue(HookStatus.missing(FamilyNames.PLAYBACK_QUALITY).get(0)
                .startsWith("a working 'each choice' hook (it threw "));
    }

    /** A choice the evaluator makes [atMs] into the video's clock, at [positionMs] with [bufferedMs] buffered; then the rung it keeps to. */
    private static String choice(Evaluator evaluator, long atMs, long positionMs, long bufferedMs) {
        QualityChoice.choosing(evaluator, positionMs * 1000L, bufferedMs * 1000L, atMs);
        return evaluator.playing();
    }

    @Test
    public void theRungBelowIsTheNextLowerLabel() {
        assertEquals("720p", PlaybackQuality.below(Arrays.asList(REEL), "1080p"));
        assertEquals("240p", PlaybackQuality.below(Arrays.asList(REEL), "270p"));
        assertNull("nothing under the lowest", PlaybackQuality.below(Arrays.asList(REEL), "240p"));
        assertEquals("406p", PlaybackQuality.below(Arrays.asList("HD", null, "720P", "406p", "1080p"), "720p"));
        assertNull(PlaybackQuality.below(Arrays.asList(REEL), "HD"));
        assertNull(PlaybackQuality.below(null, "720p"));
    }

    /**
     * The acceptance (#599): Highest on a connection too slow for it. Each second plays a second
     * but loads less, so the buffer drains. Two choices in a row like that and the next takes the
     * rung below, and again while that rung can't keep up either. Once a rung keeps up, it stays.
     * For a while the next videos start no higher than that rung, then at the highest again.
     */
    @Test
    public void aRungTheConnectionCantCarryStepsDown() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator video = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(video, 0));

        assertEquals("1080p", choice(video, 0, 0, 2000));
        assertEquals("one chunk behind", "1080p", choice(video, 1000, 1000, 1600));
        assertEquals("two in a row", "720p", choice(video, 2000, 2000, 1200));
        assertEquals("720p", choice(video, 3000, 3000, 800));
        assertEquals("720p can't keep up either", "640p", choice(video, 4000, 4000, 400));
        // 640p loads faster than it plays, so the buffer grows back and the rung stays.
        assertEquals("640p", choice(video, 5000, 5000, 1500));
        assertEquals("640p", choice(video, 6000, 6000, 2500));
        assertEquals("640p", choice(video, 7000, 7000, 3500));
        assertEquals("640p", choice(video, 8000, 8000, 4500));
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN + " 2"));

        assertEquals("the next video starts where this one stepped to", "640p", firstChoice(new Evaluator(REEL), 9000));
        assertEquals("or the best under it", "480p", firstChoice(new Evaluator("1080p", "720p", "480p"), 9000));
        assertEquals("or the lowest it has", "720p", firstChoice(new Evaluator("1080p", "720p"), 9000));
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.P480);
        assertEquals("never higher than the pick", "480p", firstChoice(new Evaluator(REEL), 9000));
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        assertEquals("640p", firstChoice(new Evaluator(REEL), 4000 + QualityChoice.HELD_DOWN_MS - 1));
        assertEquals("then the highest again", "1080p", firstChoice(new Evaluator(REEL), 4000 + QualityChoice.HELD_DOWN_MS));
    }

    /**
     * The acceptance (#761): with Drop quality to keep playing off, Highest stays Highest on the
     * same slow connection, and a step down taken while it was on no longer holds new videos
     * under it. Turned back on, the hold that's still recent applies again.
     */
    @Test
    public void withTheStepDownOffTheChosenQualityStays() {
        assertTrue("starts on, so #599's fix holds", Settings.PLAYBACK_QUALITY_STEPS_DOWN.get());
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator stepped = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(stepped, 0));
        assertEquals("1080p", choice(stepped, 0, 0, 2000));
        assertEquals("1080p", choice(stepped, 1000, 1000, 1600));
        assertEquals("stepped down while it was on", "720p", choice(stepped, 2000, 2000, 1200));

        Settings.PLAYBACK_QUALITY_STEPS_DOWN.save(false);
        Evaluator video = new Evaluator(REEL);
        assertEquals("no hold from the earlier step down", "1080p", firstChoice(video, 3000));
        assertEquals("1080p", choice(video, 3000, 0, 2000));
        for (int second = 1; second <= 4; second++) {
            assertEquals("behind at " + second + " s", "1080p", choice(video, 3000 + second * 1000L, second * 1000L, 2000 - second * 400L));
        }
        assertEquals("even stalling", "1080p", choice(video, 20000, 5000, 100));
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN + " 1"));

        Settings.PLAYBACK_QUALITY_STEPS_DOWN.save(true);
        assertEquals("the recent hold is back once it's on", "720p", firstChoice(new Evaluator(REEL), 21000));
    }

    /**
     * #761 again on 0.0.23 with Drop quality to keep playing on, on a fast connection: a short
     * reel loads whole in its first second, so no choice comes for it after that, and the reel
     * Instagram makes ready ahead behind it gets none either until it plays. Six seconds on, the
     * start check took it for one that can't start, stepped it down and held every new video
     * under 1080p for two minutes. The reel before it kept up, so the one made ready keeps its rung.
     */
    @Test
    public void aVideoMadeReadyAheadOfALoadedReelKeepsItsRung() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator playing = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(playing));
        later(134);
        eachChoice(playing, 0, 0);
        later(1000);
        eachChoice(playing, 1000, 7000);
        later(500);
        Evaluator next = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(next));
        later(60000);
        assertEquals("ready ahead a minute", "1080p", next.playing());
        assertEquals("1080p", playing.playing());
        assertEquals("new videos start at the pick", "1080p", firstChoice(new Evaluator(REEL)));
        assertFalse(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN));

        // One choice and then none is all a video waiting ahead shows too, so while the reel
        // before it kept up that's no wait to start. Once it plays, its own choices judge it.
        eachChoice(next, 0, 0);
        later(6000);
        assertEquals("asked for once while the connection keeps up", "1080p", next.playing());
        eachChoice(next, 1000, 700);
        assertEquals("a second of video in six, so it stalls", "720p", next.playing());
    }

    /**
     * #761 again on 460 with Drop quality to keep playing on: Instagram loads a video it made ready
     * ahead only up to a budget before it plays, so the choice that asks for its first chunk, at
     * 0:00 with nothing buffered, is its last until a swipe. Six seconds on, the start check took
     * each one for a video that can't start, stepped it down and held every new video under it,
     * so stories and reels stayed low on a fast connection. While the video judged last kept up,
     * a video waiting like that keeps its rung. Once one judged falls behind, the wait counts
     * again (#934). The playing reel's times are the #934 emulator check's fast start.
     */
    @Test
    public void aVideoLoadedAheadToItsBudgetKeepsItsRung() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator playing = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(playing));
        later(134);
        eachChoice(playing, 0, 0);
        later(1315);
        Evaluator next = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(next));
        later(120);
        eachChoice(next, 0, 0);
        later(1008);
        eachChoice(playing, 2011, 2989);
        later(2493);
        eachChoice(playing, 4506, 5494);
        later(6000);
        assertEquals("waiting ahead, its first chunk in", "1080p", next.playing());
        assertEquals("1080p", playing.playing());
        assertEquals("new videos start at the pick", "1080p", firstChoice(new Evaluator(REEL)));
        assertFalse(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN));

        // The playing reel loads 3.4 seconds in six with under three buffered: behind, once.
        eachChoice(playing, 10506, 2900);
        assertEquals("one choice behind", "1080p", playing.playing());
        Evaluator after = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(after));
        later(120);
        eachChoice(after, 0, 0);
        later(6000);
        assertEquals("asked for and six seconds without it", "720p", after.playing());
        assertEquals("1080p", next.playing());
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN + " 1"));
    }

    /**
     * After a step down Instagram chooses again at once, several times while the video still
     * waits for the new rung, and those don't step it further: the video is judged again once it
     * plays. Without that, this 1080p reel on the #599 device check fell to 270p in two seconds.
     */
    @Test
    public void theChoicesRightAfterAStepDownWaitForTheVideoToPlay() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator video = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(video, 959000));
        assertEquals("1080p", choice(video, 959560, 3497, 1502));
        assertEquals("720p", choice(video, 981306, 9765, 234));
        for (long atMs : new long[] {981628, 982001, 982516, 982792, 983188, 983404}) {
            assertEquals("still waiting at " + atMs, "720p", choice(video, atMs, 9765, 234));
        }
        assertEquals("720p", choice(video, 988617, 10946, 4053));
        assertEquals("720p", choice(video, 991677, 14003, 5996));
        assertEquals("new videos start at 720p", "720p", firstChoice(new Evaluator(REEL), 992000));
    }

    /**
     * A choice that loaded under half the time it took is a video already stalling, and it steps
     * down at once. These are a 1080p reel's choices at 1 Mbit on the #599 device check: 16 seconds
     * for 5 seconds of video. A later step down holds new videos under the lower of the two rungs.
     */
    @Test
    public void aVideoThatStallsStepsDownAtOnce() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator video = new Evaluator(REEL);
        Evaluator early = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(video, 550000));
        assertEquals("1080p", firstChoice(early, 550000));
        assertEquals("1080p", choice(video, 551006, 3006, 1993));
        assertEquals("720p", choice(video, 567023, 9140, 859));

        Evaluator next = new Evaluator(REEL);
        assertEquals("720p", firstChoice(next, 570000));
        choice(next, 571000, 0, 1500);
        assertEquals("stalling at 720p too", "640p", choice(next, 581000, 2000, 0));
        // A video from before either step down stalls and steps to 720p, and new videos stay under 640p.
        choice(early, 581500, 10000, 1000);
        assertEquals("720p", choice(early, 591500, 12000, 0));
        assertEquals("640p", firstChoice(new Evaluator(REEL), 592000));
    }

    /** A choice through the hook itself, on the clock the main thread's checks read. */
    private static void eachChoice(Evaluator evaluator, long positionMs, long bufferedMs) {
        QualityChoice.eachChoice(evaluator, null, null, null, null, null, null, null, null, 1f,
                positionMs * 1000L, bufferedMs * 1000L, 0L);
    }

    /** Lets [millis] pass on the main thread, running what comes due. */
    private static void later(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    /**
     * The acceptance (#934): Highest on a connection so slow the first chunk doesn't come. The
     * video sits at its start with nothing buffered, so it never played and was never judged: it
     * waited at 1080p however long that took, and every new video started at 1080p too. Six seconds
     * without playing and the next choice takes the rung below, once, and new videos start under it.
     */
    @Test
    public void aVideoThatNeverStartsStepsDownOnce() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator video = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(video, 0));
        for (long atMs = 0; atMs < 6000; atMs += 1000) {
            assertEquals("waiting at " + atMs, "1080p", choice(video, atMs, 0, 0));
        }
        assertEquals("six seconds without playing", "720p", choice(video, 6000, 0, 0));
        assertEquals("720p", choice(video, 7000, 0, 300));
        assertEquals("720p", choice(video, 8000, 0, 600));
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN + " 1"));
        assertEquals("new videos start under it", "720p", firstChoice(new Evaluator(REEL), 8500));
        // 720p comes in time and plays on.
        assertEquals("720p", choice(video, 9000, 0, 5000));
        assertEquals("720p", choice(video, 10000, 1000, 6000));
        assertEquals("720p", choice(video, 11000, 2000, 6000));
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN + " 1"));
    }

    /**
     * A reel's choices on the #934 emulator check at 400 kbit: Instagram chooses again only once a
     * chunk has come, so after the choice that asked for the first chunk nothing comes for 13.6
     * seconds while the video sits at 0:00. A check on the main thread six seconds after that choice
     * takes the rung below. The chunk then comes far slower than it plays, which steps down again,
     * and once the video plays on the rung stays.
     */
    @Test
    public void aVideoWaitingForItsFirstChunkStepsDownOnTime() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator video = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(video));
        later(48);
        eachChoice(video, 0, 0);
        later(5999);
        assertEquals("1080p", video.playing());
        later(1);
        assertEquals("six seconds without playing", "720p", video.playing());
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN + " 1"));
        later(7629);
        eachChoice(video, 3156, 1844);
        assertEquals("five seconds of video in 13.6", "640p", video.playing());
        later(8214);
        eachChoice(video, 6656, 3344);
        later(6607);
        eachChoice(video, 12301, 2699);
        later(3894);
        eachChoice(video, 16188, 3812);
        later(60000);
        assertEquals("it plays on, so it stays", "640p", video.playing());
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN + " 2"));
        assertEquals("new videos start under it", "640p", firstChoice(new Evaluator(REEL)));
    }

    /**
     * A rung the check took waits for Instagram to ask for it, which it does once the chunk still
     * loading is in. When that rung doesn't come in six seconds either, the next check takes the
     * one under it, and one Instagram doesn't ask for gets no further step.
     */
    @Test
    public void aRungTheCheckTookIsCheckedOnceAskedFor() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator video = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(video));
        eachChoice(video, 0, 0);
        later(6000);
        assertEquals("720p", video.playing());
        later(30000);
        assertEquals("not asked for yet", "720p", video.playing());
        eachChoice(video, 0, 0);
        later(5999);
        assertEquals("720p", video.playing());
        later(1);
        assertEquals("asked for and six seconds without it", "640p", video.playing());
        later(60000);
        assertEquals("640p", video.playing());
        eachChoice(video, 0, 0);
        later(1000);
        eachChoice(video, 1000, 4000);
        later(60000);
        assertEquals("it plays, so it stays", "640p", video.playing());
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN + " 2"));
    }

    /**
     * On each #934 emulator check Instagram made the next two reels ready ahead two seconds after
     * the first one started: each started at the chosen quality, and no choice came for either
     * until it played, on a fast connection too, while the first reel loaded on. They keep their
     * rung, and new videos still start at the chosen quality. These are the fast connection's times.
     */
    @Test
    public void aVideoMadeReadyAheadKeepsItsRung() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator playing = new Evaluator(REEL);
        Evaluator next = new Evaluator(REEL);
        Evaluator after = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(playing));
        later(1449);
        assertEquals("1080p", firstChoice(next));
        later(138);
        assertEquals("1080p", firstChoice(after));
        later(1427);
        eachChoice(playing, 2003, 2997);
        later(2504);
        eachChoice(playing, 4503, 5497);
        later(4721);
        eachChoice(playing, 9009, 5991);
        later(60000);
        assertEquals("1080p", next.playing());
        assertEquals("1080p", after.playing());
        assertEquals("1080p", playing.playing());
        assertEquals("1080p", firstChoice(new Evaluator(REEL)));
        assertFalse(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN));
    }

    /**
     * The common case on the #934 emulator check at 400 kbit: after a swipe no choice came for the
     * new reel at all, for 30 seconds in one and the whole 54 in another, while it sat at 0:00 and
     * no other video was asked about. Six seconds after the start the check takes the rung below,
     * new videos start under it, and with no choice asking for that rung it gets no further step.
     */
    @Test
    public void aVideoNoChoiceComesForStepsDownOnTime() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator before = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(before));
        eachChoice(before, 2010, 2990);
        later(1866);
        Evaluator video = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(video));
        later(5999);
        assertEquals("1080p", video.playing());
        later(1);
        assertEquals("six seconds at its start", "720p", video.playing());
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN + " 1"));
        later(24432);
        eachChoice(video, 3962, 1043);
        later(60000);
        assertEquals("720p", video.playing());
        assertEquals("1080p", before.playing());
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN + " 1"));
        assertEquals("new videos start under it", "720p", firstChoice(new Evaluator(REEL)));
    }

    /**
     * A reel's choices on the #934 emulator check at 400 kbit: it sat at its start, so the check
     * stepped it down after six seconds. Its first choice came 12.4 seconds after the start, 2.8
     * seconds into the video, so it played by then, and no later check steps it as a wait to
     * start. The next choice, five seconds of video in 20.7, is a stall that steps down again.
     */
    @Test
    public void aVideoAlreadyPlayingAtItsFirstChoiceIsJudgedByItsLoads() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator video = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(video));
        later(6000);
        assertEquals("720p", video.playing());
        later(6442);
        eachChoice(video, 2797, 2208);
        later(6001);
        assertEquals("playing, not waiting to start", "720p", video.playing());
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN + " 1"));
        later(14678);
        eachChoice(video, 8967, 1043);
        assertEquals("640p", video.playing());
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN + " 2"));
    }

    /**
     * A video that plays within the six seconds, or sits at its start with plenty buffered, as one
     * held before it plays does, keeps its rung, and so does one waiting with Drop quality to keep
     * playing off. The fast start's choices are from the #934 emulator check.
     */
    @Test
    public void aVideoThatStartsInTimeNeverStepsDown() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator slowStart = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(slowStart, 0));
        for (long atMs = 0; atMs < 6000; atMs += 1000) assertEquals("1080p", choice(slowStart, atMs, 0, atMs / 10));
        assertEquals("1080p", choice(slowStart, 6000, 1000, 2000));
        assertEquals("1080p", choice(slowStart, 7000, 2000, 3000));
        assertEquals("1080p", choice(slowStart, 8000, 3000, 4000));

        Evaluator fast = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(fast));
        later(134);
        eachChoice(fast, 0, 0);
        later(2443);
        eachChoice(fast, 2011, 2989);
        later(2493);
        eachChoice(fast, 4506, 5494);
        later(30000);
        assertEquals("1080p", fast.playing());

        Evaluator held = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(held));
        eachChoice(held, 0, 0);
        later(400);
        eachChoice(held, 0, 6000);
        later(30000);
        assertEquals("at its start with six seconds buffered", "1080p", held.playing());

        Settings.PLAYBACK_QUALITY_STEPS_DOWN.save(false);
        Evaluator kept = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(kept));
        eachChoice(kept, 0, 0);
        later(30000);
        assertEquals("with the step down off", "1080p", kept.playing());
        assertFalse(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN));
    }

    @Test
    public void theRungAboveIsTheNextHigherLabelUnderTheCeiling() {
        assertEquals("1080p", PlaybackQuality.above(Arrays.asList(REEL), "720p", Integer.MAX_VALUE));
        assertEquals("270p", PlaybackQuality.above(Arrays.asList(REEL), "240p", 1080));
        assertNull("nothing over the highest", PlaybackQuality.above(Arrays.asList(REEL), "1080p", Integer.MAX_VALUE));
        assertNull("nothing between it and the ceiling", PlaybackQuality.above(Arrays.asList(REEL), "720p", 1079));
        assertEquals("720P", PlaybackQuality.above(Arrays.asList("HD", null, "720P", "406p", "1080p"), "406p", 1080));
        assertNull(PlaybackQuality.above(Arrays.asList(REEL), "HD", 1080));
        assertNull(PlaybackQuality.above(null, "720p", 1080));
    }

    /**
     * Plays [video] from [atMs] for [seconds] seconds, one choice a second, each loading [loadedMs]
     * of video and playing a second of it from [positionMs] with [bufferedMs] buffered at the
     * start; then the rung it keeps to. Asserts it keeps [rung] up to the last choice.
     */
    private static String plays(Evaluator video, String rung, long atMs, int seconds, long positionMs, long bufferedMs, long loadedMs) {
        for (int second = 1; second < seconds; second++) {
            assertEquals("at " + (atMs + second * 1000L), rung,
                    choice(video, atMs + second * 1000L, positionMs + second * 1000L, bufferedMs + second * (loadedMs - 1000L)));
        }
        return choice(video, atMs + seconds * 1000L, positionMs + seconds * 1000L, bufferedMs + seconds * (loadedMs - 1000L));
    }

    /**
     * The acceptance (#761): a video that stepped down climbs back to the chosen quality once the
     * connection loads well ahead of it again, and new videos start at the chosen quality from
     * then on. Before, it stayed on the lower rung, and new videos started under it for two minutes
     * after the last step down, so on a connection that dips now and then most videos played low.
     */
    @Test
    public void aVideoThatCatchesUpStepsBackUp() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator video = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(video, 0));
        choice(video, 0, 0, 2000);
        choice(video, 1000, 1000, 1600);
        assertEquals("720p", choice(video, 2000, 2000, 1200));
        assertEquals("new videos start under it", "720p", firstChoice(new Evaluator(REEL), 2500));

        // The connection comes back: each second loads three seconds of 720p. The step up waits
        // out the first ten seconds after the step down.
        assertEquals("back up", "1080p", plays(video, "720p", 2000, 10, 2000, 1200, 3000));
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_UP + " 1"));
        assertEquals("new videos start at the chosen quality again", "1080p", firstChoice(new Evaluator(REEL), 12500));
    }

    /**
     * Instagram's player chooses once for each five-second chunk and keeps about six seconds
     * buffered, so a rung that keeps up never loads twice its time; its buffer is full at every
     * choice instead. These are a feed video's choices on the #761 device check: 1080p at 1.2 Mbit
     * steps down, the connection comes back, and 720p sits at a full buffer, loops once, and climbs
     * back. Before, it stayed at 720p for good.
     */
    @Test
    public void aVideoKeepingItsBufferFullStepsBackUp() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator video = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(video, 0));
        assertEquals("1080p", choice(video, 15193, 3176, 1828));
        assertEquals("1080p", choice(video, 22018, 8143, 1865));
        assertEquals("1080p can't keep up", "720p", choice(video, 30132, 14796, 217));
        assertEquals("720p", choice(video, 30362, 14796, 217));
        assertEquals("720p", choice(video, 34395, 15463, 4554));
        assertEquals("720p", choice(video, 37945, 19031, 5991));
        assertEquals("720p", choice(video, 42615, 23700, 6326));
        assertEquals("the video loops", "720p", choice(video, 46898, 0, 0));
        assertEquals("720p", choice(video, 47021, 123, 5005));
        assertEquals("720p", choice(video, 57415, 10495, 5502));
        assertEquals("third full buffer in a row since the loop", "1080p", choice(video, 61931, 15011, 5991));
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_UP + " 1"));
        assertEquals("new videos start at the chosen quality again", "1080p", firstChoice(new Evaluator(REEL), 62000));
    }

    /**
     * A video that started under the hold climbs a rung at a time, ten seconds apart, and each rung
     * it reaches lets new videos start that high. A connection that only just keeps up with a rung
     * leaves it there.
     */
    @Test
    public void aHeldVideoClimbsARungAtATime() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator slow = new Evaluator(REEL);
        firstChoice(slow, 0);
        choice(slow, 0, 0, 2000);
        choice(slow, 1000, 1000, 1600);
        choice(slow, 2000, 2000, 1200);
        choice(slow, 3000, 3000, 800);
        assertEquals("640p", choice(slow, 4000, 4000, 400));

        Evaluator held = new Evaluator(REEL);
        assertEquals("640p", firstChoice(held, 5000));
        choice(held, 5000, 0, 1000);
        assertEquals("one rung up", "720p", plays(held, "640p", 5000, 10, 0, 1000, 2500));
        assertEquals("new videos start at that rung", "720p", firstChoice(new Evaluator(REEL), 15500));
        // 720p loads less than it plays, draining the buffer however full it is, then only what it
        // plays with the buffer short of full, and stays.
        assertEquals("720p", plays(held, "720p", 15000, 13, 10000, 16000, 100));
        assertEquals("720p", plays(held, "720p", 28000, 15, 23000, 4300, 1000));
        assertFalse(statusLine(), statusLine().contains(QualityChoice.STEPPED_UP + " 2"));
        // Then twice as fast, three choices in a row, and on up to the chosen 1080p.
        assertEquals("1080p", plays(held, "720p", 43000, 3, 38000, 4300, 2000));
        assertEquals("1080p", firstChoice(new Evaluator(REEL), 46500));
    }

    /**
     * A rung a video climbed back to and fell behind on again is out of its reach for the rest of
     * it, so a connection right on the edge of it doesn't swing the video up and down.
     */
    @Test
    public void aRungItFellOffAgainStaysOutOfReach() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator video = new Evaluator(REEL);
        firstChoice(video, 0);
        choice(video, 0, 0, 2000);
        choice(video, 1000, 1000, 1600);
        assertEquals("720p", choice(video, 2000, 2000, 1200));
        assertEquals("1080p", plays(video, "720p", 2000, 10, 2000, 1200, 3000));
        // 1080p can't keep up after all: half a second a second drains the 21 seconds buffered.
        assertEquals("720p", plays(video, "1080p", 12000, 38, 12000, 21200, 500));
        assertEquals("720p", plays(video, "720p", 50000, 30, 50000, 2200, 3000));
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_UP + " 1"));
        assertTrue(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN + " 2"));
    }

    /**
     * Fast loads count only while the video plays on: its first seconds often come from Instagram's
     * cache, and a stall or a seek starts the count over.
     */
    @Test
    public void aCachedStartAStallOrASeekDoesntStepUp() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator slow = new Evaluator(REEL);
        firstChoice(slow, 0);
        choice(slow, 0, 0, 2000);
        choice(slow, 1000, 1000, 1600);
        choice(slow, 2000, 2000, 1200);

        Evaluator held = new Evaluator(REEL);
        assertEquals("720p", firstChoice(held, 3000));
        // The cached start loads five seconds at once, and again: too early to count.
        choice(held, 3000, 0, 5000);
        assertEquals("720p", plays(held, "720p", 3000, 5, 0, 5000, 4000));
        // A stall or a pause: the position holds while the clock runs.
        assertEquals("720p", choice(held, 11000, 5200, 19800));
        assertEquals("720p", choice(held, 12000, 6200, 21800));
        assertEquals("720p", choice(held, 13000, 7200, 23800));
        // A seek forward: the count starts over again.
        assertEquals("720p", choice(held, 14000, 30000, 3000));
        assertEquals("720p", choice(held, 15000, 31000, 5000));
        assertEquals("720p", choice(held, 16000, 32000, 7000));
        assertEquals("third in a row since the seek", "1080p", choice(held, 17000, 33000, 9000));
    }

    /** With under three seconds buffered, a video waits to step up, however fast its last loads were. */
    @Test
    public void aThinBufferWaitsToStepUp() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator video = new Evaluator(REEL);
        firstChoice(video, 0);
        choice(video, 0, 0, 2000);
        choice(video, 1000, 1000, 1600);
        assertEquals("720p", choice(video, 2000, 2000, 1200));
        // Ten seconds playing right at the loaded edge, then three fast loads in a row.
        assertEquals("720p", plays(video, "720p", 2000, 10, 2000, 1200, 1000));
        assertEquals("720p", choice(video, 12250, 12250, 1700));
        assertEquals("720p", choice(video, 12500, 12500, 2200));
        assertEquals("720p", choice(video, 12750, 12750, 2700));
        assertFalse(statusLine(), statusLine().contains(QualityChoice.STEPPED_UP));
        assertEquals("once three seconds are buffered", "1080p", choice(video, 13000, 13000, 3200));
    }

    /** A setter that keeps no track for the rung below is reported, and the video keeps the rung it had. */
    @Test
    public void aSetterThatKeepsNothingBelowIsReported() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        QualityChoice.access = new FakeAccess() {
            @Override
            public void setCustomQuality(Object evaluator, String label) {
                super.setCustomQuality(evaluator, "720p".equals(label) ? "no such label" : label);
            }
        };
        Evaluator video = new Evaluator(REEL);
        assertEquals("1080p", firstChoice(video));
        choice(video, 0, 0, 2000);
        choice(video, 1000, 800, 1500);
        assertEquals("1080p", choice(video, 2000, 1600, 1000));
        assertFalse(HookStatus.missing(FamilyNames.PLAYBACK_QUALITY).isEmpty());
        assertFalse(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN));
    }

    /** A connection that keeps up never steps down, nor does a video that hasn't started, a load after a pause, or a seek. */
    @Test
    public void aRungThatKeepsUpStays() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator fast = new Evaluator(REEL);
        firstChoice(fast);
        // Starting: little buffered and the position hasn't moved.
        assertEquals("1080p", choice(fast, 0, 0, 300));
        assertEquals("1080p", choice(fast, 1500, 0, 600));
        assertEquals("1080p", choice(fast, 3000, 0, 900));
        // Playing and filling.
        assertEquals("1080p", choice(fast, 3500, 400, 2600));
        assertEquals("1080p", choice(fast, 4000, 900, 4100));
        // Loading stopped with enough buffered and starts again lower: one slow-looking gap isn't two.
        assertEquals("1080p", choice(fast, 20000, 17000, 2000));
        assertEquals("1080p", choice(fast, 20400, 17400, 3600));
        // A seek forward empties the buffer, and a loop or a seek back moves the position back.
        assertEquals("1080p", choice(fast, 21000, 40000, 0));
        assertEquals("1080p", choice(fast, 22000, 40500, 200));
        assertEquals("1080p", choice(fast, 23000, 0, 100));
        assertEquals("1080p", choice(fast, 24000, 600, 400));
        assertFalse(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN));
    }

    /**
     * A rung playing right at the loaded edge, nothing buffered at each choice but the position
     * keeping time with the clock, stays: the two tick a few milliseconds apart, and that isn't
     * falling behind. These are 640p's choices at 1 Mbit on the #599 device check. A real stall
     * there, the position held up while the next chunk loads, still steps down.
     */
    @Test
    public void aRungRightAtTheLoadedEdgeStays() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator edge = new Evaluator(REEL);
        firstChoice(edge);
        assertEquals("1080p", choice(edge, 220025, 31638, 0));
        assertEquals("1080p", choice(edge, 226505, 38118, 0));
        assertEquals("1080p", choice(edge, 228376, 39987, 0));
        assertEquals("1080p", choice(edge, 231142, 42754, 0));
        assertEquals("1080p", choice(edge, 234314, 45926, 0));
        assertEquals("1080p", choice(edge, 240093, 51705, 0));
        assertEquals("1080p", choice(edge, 246772, 58381, 0));
        assertEquals("1080p", choice(edge, 255188, 66795, 0));
        assertEquals("1080p", choice(edge, 259488, 71090, 0));
        assertFalse(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN));

        assertEquals("a second held up", "1080p", choice(edge, 263488, 74090, 0));
        assertEquals("and another", "720p", choice(edge, 267488, 77090, 0));
    }

    /** Data saver's lowest rung, and a rung with nothing under it, stay however far behind. */
    @Test
    public void theLowestRungStays() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator one = new Evaluator("720p");
        assertEquals("720p", firstChoice(one));
        for (int i = 0; i < 6; i++) assertEquals("720p", choice(one, i * 1000L, i * 900L, 2000 - i * 300L));

        Settings.DEFAULT_PLAYBACK_QUALITY.save(false);
        Settings.DATA_SAVER.save(true);
        Settings.DATA_SAVER_MOBILE_DATA_ONLY.save(false);
        DataSaver.inBuildForTests = Boolean.TRUE;
        try {
            Evaluator saving = new Evaluator("480p", "240p", "360p");
            assertEquals("240p", firstChoice(saving));
            for (int i = 0; i < 6; i++) assertEquals("240p", choice(saving, i * 1000L, i * 900L, 2000 - i * 300L));
        } finally {
            DataSaver.inBuildForTests = null;
            Settings.DATA_SAVER.resetToDefault();
            Settings.DATA_SAVER_MOBILE_DATA_ONLY.resetToDefault();
        }
        assertFalse(statusLine(), statusLine().contains(QualityChoice.STEPPED_DOWN));
    }

    /** An evaluator this never kept to a track, such as Auto's, is Instagram's to step down. */
    @Test
    public void onlyATrackThisKeptStepsDown() {
        Evaluator auto = new Evaluator(REEL);
        assertNull(firstChoice(auto));
        QualityChoice.eachChoice(auto, null, null, null, null, null, null, null, null, 1f, 800_000L, 100_000L, 0L);
        for (int i = 0; i < 6; i++) assertNull(choice(auto, i * 1000L, i * 900L, 2000 - i * 300L));

        Evaluator chosen = new Evaluator(REEL);
        chosen.setCustomQuality("720p");
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        assertEquals("kept by someone else", "720p", firstChoice(chosen));
        for (int i = 0; i < 6; i++) assertEquals("720p", choice(chosen, i * 1000L, i * 900L, 2000 - i * 300L));
    }

    /** A failure while stepping down is reported, and the video keeps the rung it had. */
    @Test
    public void aFailureSteppingDownIsReported() {
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        Evaluator video = new Evaluator(REEL);
        firstChoice(video);
        choice(video, 0, 0, 2000);
        choice(video, 1000, 1000, 1600);
        access.failure = new IllegalStateException("the stub failed");
        assertEquals("1080p", choice(video, 2000, 2000, 1200));
        assertTrue(HookStatus.missing(FamilyNames.PLAYBACK_QUALITY).get(0)
                .startsWith("a working 'each choice' hook (it threw "));
    }

    /** Data saver starts a video at the lowest quality while it's saving, even with this patch's switch off. */
    @Test
    public void dataSaverStartsAtTheLowestQuality() {
        Settings.DEFAULT_PLAYBACK_QUALITY.save(false);
        Settings.DATA_SAVER.save(true);
        Settings.DATA_SAVER_MOBILE_DATA_ONLY.save(false);
        DataSaver.inBuildForTests = Boolean.TRUE;
        try {
            assertEquals("240p", firstChoice(new Evaluator(REEL)));
            String report = String.join("\n", HookStatus.report());
            assertTrue(report, report.contains(FamilyNames.DATA_SAVER + ":") && report.contains(DataSaver.LOWEST_VIDEO + " 1"));

            Settings.DATA_SAVER.save(false);
            assertNull("off, Instagram picks again", firstChoice(new Evaluator(REEL)));
        } finally {
            DataSaver.inBuildForTests = null;
            Settings.DATA_SAVER.resetToDefault();
            Settings.DATA_SAVER_MOBILE_DATA_ONLY.resetToDefault();
        }
    }

    @Test
    public void readsTheFrameRateFromAMedia3TrackAndCapsAt1080p() {
        // media3's Format text, as Instagram 460's track class (02g0 on arm64) writes it (#761).
        assertEquals(59.94f, QualityChoice.frameRate(
                "Format(v5, null, video/mp4, video/avc, avc1.640032, 6200000, null, [1440, 2560, 59.94, null], [-1, -1])"), 0.001f);
        assertEquals(-1f, QualityChoice.frameRate(
                "Format(a1, null, audio/mp4, audio/mp4a-latm, mp4a.40.2, 128000, null, [-1, -1, -1.0, null], [2, 44100])"), 0f);
        assertEquals(-1f, QualityChoice.frameRate("Track 720p"), 0f);
        assertEquals("1080p", PlaybackQuality.P1080.pick(Arrays.asList("540p", "720p", "1080p", "1440p")));
        assertEquals("1440p", PlaybackQuality.P1440.pick(Arrays.asList("720p", "1080p", "1440p", "2160p")));
    }
}
