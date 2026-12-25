/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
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
import java.util.concurrent.atomic.AtomicInteger;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** #1185: Instagram's Captions setting reads on while the reel on screen plays with its sound off. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class MutedCaptionsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final AtomicInteger sound = new AtomicInteger(-1);

    @Before
    public void clean() {
        Settings.REEL_CAPTIONS_WHEN_MUTED.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        MutedCaptions.forget();
        ReelTapAndVolume.forget();
        MutedCaptions.sound = sound::get;
    }

    @After
    public void restore() {
        MutedCaptions.forget();
        ReelTapAndVolume.forget();
        Settings.REEL_CAPTIONS_WHEN_MUTED.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    private static String statusLine() {
        for (String line : HookStatus.report()) {
            if (line.startsWith(FamilyNames.REEL_TAP_AND_VOLUME + ":")) return line;
        }
        return null;
    }

    /** The switch starts off, and off every read keeps Instagram's own answer, muted or not. */
    @Test
    public void offTheSettingAnswersItself() {
        assertFalse(Settings.REEL_CAPTIONS_WHEN_MUTED.get());
        sound.set(0);
        assertFalse(MutedCaptions.captionsOn());
        sound.set(1);
        assertFalse(MutedCaptions.captionsOn());
    }

    /** On, a reel playing with its sound off reads captions on; with sound, or a sound that can't be told, the setting answers. */
    @Test
    public void onCaptionsFollowTheSound() {
        Settings.REEL_CAPTIONS_WHEN_MUTED.save(true);
        sound.set(0);
        assertTrue(MutedCaptions.captionsOn());
        assertTrue("asked again, still on", MutedCaptions.captionsOn());
        sound.set(1);
        assertFalse(MutedCaptions.captionsOn());
        sound.set(-1);
        assertFalse("no reel has started, so nothing to go by", MutedCaptions.captionsOn());
        sound.set(0);
        assertTrue(MutedCaptions.captionsOn());
        String line = statusLine();
        assertNotNull(line);
        assertTrue(line, line.contains(MutedCaptions.SHOWN + " 3"));
    }

    /** With no Reels controller seen yet, the real sound reads -1 and the setting answers. */
    @Test
    public void beforeAnyReelTheSettingAnswers() {
        MutedCaptions.forget();
        Settings.REEL_CAPTIONS_WHEN_MUTED.save(true);
        assertEquals(-1, ReelTapAndVolume.soundOn());
        assertFalse(MutedCaptions.captionsOn());
    }

    /** Paused, the switch reads off, so a muted reel keeps Instagram's answer. */
    @Test
    public void pausedTheSettingAnswers() {
        Settings.REEL_CAPTIONS_WHEN_MUTED.save(true);
        sound.set(0);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(MutedCaptions.captionsOn());
    }

    /** A sound read that throws answers no and is reported, never thrown into Instagram's read. */
    @Test
    public void aFailingReadAnswersNo() {
        Settings.REEL_CAPTIONS_WHEN_MUTED.save(true);
        MutedCaptions.sound = () -> {
            throw new IllegalStateException("boom");
        };
        assertFalse(MutedCaptions.captionsOn());
        String missing = HookStatus.missing(FamilyNames.REEL_TAP_AND_VOLUME).toString();
        assertTrue(missing, missing.contains(MutedCaptions.HOOK));
    }

    /** What the feed hook asked the player for, as "on" or "off". */
    private final List<String> turned = new ArrayList<>();

    private void feedCalls(int instagramsOwn) {
        MutedCaptions.turn = (audio, on) -> turned.add(on == 1 ? "on" : "off");
        MutedCaptions.own = audio -> instagramsOwn;
    }

    /**
     * The Reels controller outlives the Reels tab: a feed video that starts after a muted reel makes the reader
     * answer Instagram's own again, and the next reel start goes back to the reel's sound.
     */
    @Test
    public void aFeedVideoAfterAMutedReelKeepsInstagramsAnswer() {
        Settings.REEL_CAPTIONS_WHEN_MUTED.save(true);
        feedCalls(0);
        sound.set(0);
        assertTrue(MutedCaptions.captionsOn());
        MutedCaptions.feedSound(new Object(), 1);
        assertFalse("the feed is in front, the muted reel behind it doesn't count", MutedCaptions.captionsOn());
        ReelTapAndVolume.resuming(new Object());
        assertTrue("a reel started again", MutedCaptions.captionsOn());
    }

    /** On, a feed video starting muted gets its captions on, and sound coming on takes them off once. */
    @Test
    public void aMutedFeedVideoGetsCaptionsUntilTheSoundComesOn() {
        Settings.REEL_CAPTIONS_WHEN_MUTED.save(true);
        feedCalls(0);
        Object audio = new Object();
        MutedCaptions.feedSound(audio, 0);
        MutedCaptions.feedSound(audio, 0);
        MutedCaptions.feedSound(audio, 1);
        MutedCaptions.feedSound(audio, 1);
        assertEquals(List.of("on", "on", "off"), turned);
        String line = statusLine();
        assertNotNull(line);
        assertTrue(line, line.contains(MutedCaptions.FEED_SHOWN + " 2"));
    }

    /** With Instagram's own Captions switch on, the feed hook neither turns captions on nor takes them off. */
    @Test
    public void instagramsOwnSwitchKeepsFeedCaptions() {
        Settings.REEL_CAPTIONS_WHEN_MUTED.save(true);
        feedCalls(1);
        Object audio = new Object();
        MutedCaptions.feedSound(audio, 0);
        MutedCaptions.feedSound(audio, 1);
        assertEquals(List.of(), turned);
    }

    /** Off, feed videos keep what Instagram gives them. */
    @Test
    public void offFeedVideosAreLeftAlone() {
        feedCalls(0);
        Object audio = new Object();
        MutedCaptions.feedSound(audio, 0);
        MutedCaptions.feedSound(audio, 1);
        MutedCaptions.feedSound(null, 0);
        assertEquals(List.of(), turned);
    }

    /** A player call that throws is reported, never thrown into the feed's sound setter. */
    @Test
    public void aFailingFeedCallIsReported() {
        Settings.REEL_CAPTIONS_WHEN_MUTED.save(true);
        MutedCaptions.own = audio -> 0;
        MutedCaptions.turn = (audio, on) -> {
            throw new IllegalStateException("boom");
        };
        MutedCaptions.feedSound(new Object(), 0);
        String missing = HookStatus.missing(FamilyNames.REEL_TAP_AND_VOLUME).toString();
        assertTrue(missing, missing.contains(MutedCaptions.FEED_HOOK));
    }
}
