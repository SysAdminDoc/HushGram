/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/** Save stories with their song (#1112): the switch, the song's clip, and when a save gets the song. */
@RunWith(RobolectricTestRunner.class)
public class StorySongSaveTest {
    private static final long S = 1_000_000L;

    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** Stands in for Instagram's song interface, FlattenedMusicInfoIntf. */
    public interface SongInfo {
    }

    /** A sticker's song, as the sticker's model holds it. */
    public static final class Song implements SongInfo {
        final String url;

        Song(String url) {
            this.url = url;
        }
    }

    /** Stands in for Interactive, a sticker of the story, which holds two songs (A0G and A0H in the dex). */
    public static final class Sticker {
        SongInfo A0G;
        SongInfo A0H;
    }

    /** The editor's sticker state, holding the stickers in a list (A0J). */
    public static final class StickerState {
        List<Object> A0J = new ArrayList<>();
    }

    /** The editor's composition, holding the sticker state (A05) beside fields of its own. */
    public static final class Composition {
        String A00 = "crop";
        StickerState A05 = new StickerState();
    }

    @After
    public void tearDown() {
        StorySongSave.musicForTests = null;
        StorySongSave.clearForTests();
        Settings.STORY_SONG_SAVE.resetToDefault();
        HookStatus.clear();
    }

    @Test
    public void theSwitchStartsOff() {
        assertEquals(Boolean.FALSE, Settings.STORY_SONG_SAVE.defaultValue);
        assertEquals(false, StorySongSave.on());
    }

    /**
     * The clip the video plays: the sticker's 15 seconds from 30 seconds in, held to a video that's shorter, and
     * left as it is beside a longer one, on a track 3 minutes long.
     */
    @Test
    public void theClipEndsWithTheVideoOrWhereItEnds() {
        MusicVideo.Music clip = new MusicVideo.Music("https://x", 30_000, 15_000);
        assertArrayEquals("as long as the video", new long[] { 30 * S, 45 * S },
                window(StorySongSave.fitted(clip, 15 * S), 180 * S));
        assertArrayEquals("a shorter video cuts the clip", new long[] { 30 * S, 40 * S },
                window(StorySongSave.fitted(clip, 10 * S), 180 * S));
        assertArrayEquals("a longer video ends the song at the clip's end", new long[] { 30 * S, 45 * S },
                window(StorySongSave.fitted(clip, 20 * S), 180 * S));
        assertArrayEquals("a clip with no length plays as long as the video", new long[] { 30 * S, 42 * S },
                window(StorySongSave.fitted(new MusicVideo.Music("https://x", 30_000, -1), 12 * S), 180 * S));
        assertArrayEquals("a video that gives no length keeps the clip", new long[] { 30 * S, 45 * S },
                window(StorySongSave.fitted(clip, -1), 180 * S));
    }

    /**
     * A composition with a music sticker gets the song at the save's start, one with no sticker or a switch that's
     * off gets nothing, and the save's end takes the song only with the switch on and a song found in time.
     */
    @Test
    public void onlyASaveWithAMusicStickerGetsTheSong() {
        StorySongSave.musicForTests = info -> new MusicVideo.Music(((Song) info).url, 30_000, 15_000);
        Composition withSong = new Composition();
        Sticker sticker = new Sticker();
        sticker.A0G = new Song("https://scontent.cdninstagram.com/song.mp4");
        withSong.A05.A0J.addAll(Arrays.asList(new Object(), sticker));
        List<Object> infos = StorySongSave.musicInfos(withSong, Sticker.class, SongInfo.class);
        assertEquals("the sticker's one song", Arrays.asList(sticker.A0G), infos);
        MusicVideo.Music song = StorySongSave.songOf(withSong, Sticker.class, SongInfo.class);
        assertEquals("https://scontent.cdninstagram.com/song.mp4", song.url);
        assertEquals(30_000, song.startMs);
        assertEquals(15_000, song.lengthMs);

        assertTrue("nothing in a composition with no sticker",
                StorySongSave.musicInfos(new Composition(), Sticker.class, SongInfo.class).isEmpty());
        assertNull(StorySongSave.songOf(new Composition(), Sticker.class, SongInfo.class));

        StorySongSave.Pending found = new StorySongSave.Pending(new MusicVideo.Music("https://x", 30_000, 15_000), 1_000L);
        assertEquals("the switch is off, so the save stays Instagram's",
                StorySongSave.refusal(false, found, "/cache/story.mp4", 2_000L));
        assertEquals("no song was found as the save started, so it stays Instagram's",
                StorySongSave.refusal(true, null, "/cache/story.mp4", 2_000L));
        assertEquals("the song was found too long before the save ended, so it stays Instagram's",
                StorySongSave.refusal(true, found, "/cache/story.mp4", 1_000L + StorySongSave.STALE_MS + 1));
        assertNull("a song found as the save started goes in", StorySongSave.refusal(true, found, "/cache/story.mp4", 2_000L));

        // The hooks themselves, with the switch off: the start keeps no song and the end leaves the save alone.
        StorySongSave.saving(withSong);
        assertNull(StorySongSave.pendingForTests());
        StorySongSave.saved("/cache/story.mp4");
        assertNull(StorySongSave.pendingForTests());
    }

    /** A song that can't be fetched leaves Instagram's save alone and says why, with no work file left behind. */
    @Test
    public void aSongThatCantBeFetchedLeavesInstagramsSave() throws Exception {
        File folder = DashSave.workFolder(RuntimeEnvironment.getApplication());
        assertNotNull(folder);
        int before = count(folder);
        try {
            StorySongSave.build(RuntimeEnvironment.getApplication(), new ByteArrayInputStream(new byte[] { 0, 0, 0, 24 }),
                    new MusicVideo.Music("http://scontent.cdninstagram.com/song.mp4", 0, 15_000));
            fail("a song that can't be fetched builds nothing");
        } catch (StorySongSave.Refused refused) {
            assertTrue(refused.getMessage(), refused.getMessage().startsWith("the song could not be fetched"));
        }
        assertEquals("no work file left", before, count(folder));
    }

    private static long[] window(MusicVideo.Music music, long trackUs) {
        return MusicVideo.window(music.startMs, music.lengthMs, trackUs);
    }

    private static int count(File folder) {
        String[] names = folder.list();
        return names == null ? 0 : names.length;
    }
}
