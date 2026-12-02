/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowMediaMetadataRetriever;
import org.robolectric.shadows.ShadowMediaPlayer;
import org.robolectric.shadows.util.DataSource;

import app.hushgram.extension.instagram.misc.HeaderPicture;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * A chat background video (#949): it plays muted and looped only while the chat is on screen, one player at a
 * time, its player is let go when the chat closes or Instagram leaves the front, it never asks for audio focus,
 * and a player that fails leaves the first frame as a still.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ChatBackgroundVideoTest {
    private static final int ROOT_ID = 0x7f000001;
    private static final int LIST_ID = 0x7f000002;

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private Activity activity;
    private FrameLayout root;
    private FrameLayout list;
    private ColorDrawable theirs;
    private final FakePlayer fake = new FakePlayer();

    @Before public void prepare() {
        reset();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        root = new FrameLayout(activity);
        root.setId(ROOT_ID);
        list = new FrameLayout(activity);
        list.setId(LIST_ID);
        theirs = new ColorDrawable(Color.RED);
        list.setBackground(theirs);
        root.addView(list, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        activity.setContentView(root);
        ShadowLooper.idleMainLooper();
        Map<String, Integer> ids = new HashMap<>();
        ids.put(GlassChat.CHAT, ROOT_ID);
        ids.put(GlassChat.MESSAGE_LIST, LIST_ID);
        GlassChat.idsForTests = ids;
        Settings.CHAT_BACKGROUND.save(true);
        Settings.CHAT_BACKGROUND_PICTURE.save("waves.mp4");
        ChatBackground.player = fake;
    }

    @After public void restore() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        reset();
        GlassChat.idsForTests = null;
        ShadowMediaPlayer.setCreateListener(null);
        for (String name : new String[]{"clip.mp4", "kept.mp4", "kept.mp4.part"}) {
            File file = new File(context().getFilesDir(), name);
            if (file.exists()) assertTrue(file.delete());
        }
    }

    private static void reset() {
        Settings.CHAT_BACKGROUND.resetToDefault();
        Settings.CHAT_BACKGROUND_PICTURE.resetToDefault();
        Settings.CHAT_BACKGROUND_CHATS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ChatBackground.resetForTests();
        ChatLocks.resetForTests();
        HookStatus.clear();
    }

    private static Context context() {
        return RuntimeEnvironment.getApplication();
    }

    @Test public void itPlaysOnlyWhileTheChatIsOnScreen() {
        ChatBackground.Video video = video(Color.BLUE, 0, 20, 10);
        ChatBackground.showForTests(ChatBackground.EVERY_CHAT, video);
        ChatBackground.check(activity);
        assertTrue(video.isRunning());
        assertEquals(1, fake.plays);
        ChatBackground.check(activity);
        assertEquals("the next frame keeps the same player", 1, fake.plays);

        root.setVisibility(View.GONE);
        ChatBackground.check(activity);
        assertFalse(video.isRunning());
        assertTrue("the chat closed, so its player is let go", fake.open.isEmpty());
        assertSame(theirs, list.getBackground());

        root.setVisibility(View.VISIBLE);
        ChatBackground.check(activity);
        assertTrue("back on screen, it plays again", video.isRunning());
        assertEquals(2, fake.plays);
        ChatBackground.forget();
        assertFalse(video.isRunning());
        assertTrue("Instagram left the front, so its player is let go", fake.open.isEmpty());
        assertSame(theirs, list.getBackground());
    }

    @Test public void oneVideoPlaysAtATime() {
        ChatBackground.Video first = video(Color.BLUE, 0, 20, 10);
        ChatBackground.Video second = video(Color.GREEN, 0, 20, 10);
        first.start();
        assertTrue(first.isRunning());
        second.start();
        assertFalse("the other stops first", first.isRunning());
        assertTrue(second.isRunning());
        assertEquals(2, fake.plays);
        assertEquals(1, fake.open.size());
        second.stop();
        assertTrue(fake.open.isEmpty());
    }

    @Test public void aPlayerThatFailsLeavesTheFirstFrame() {
        ChatBackground.Video video = video(Color.BLUE, 0, 20, 10);
        fake.refuse = new IllegalStateException("no decoder");
        video.start();
        assertFalse(video.isRunning());
        assertEquals("the first frame shows", Color.BLUE, drawn(video, 20, 10).getPixel(10, 5));

        fake.refuse = null;
        video.start();
        ChatBackground.Playback playback = fake.open.get(0);
        video.showFrame(playback, solid(Color.GREEN, 20, 10), null);
        assertTrue(video.showsFrame());
        assertEquals("the player's frame", Color.GREEN, drawn(video, 20, 10).getPixel(10, 5));
        video.failed(playback);
        assertFalse(video.isRunning());
        assertTrue("a player that failed is let go", fake.open.isEmpty());
        assertEquals("back to the first frame", Color.BLUE, drawn(video, 20, 10).getPixel(10, 5));
        video.showFrame(playback, solid(Color.GREEN, 20, 10), null);
        assertFalse("a frame from a player let go is dropped", video.showsFrame());
    }

    @Test public void aTurnedVideosFramesStandUprightAndPaddingIsLeftOut() {
        // Coded 20 wide and 10 tall, and turned a quarter clockwise to stand 10 wide and 20 tall.
        ChatBackground.Video turned = video(Color.BLUE, 90, 20, 10);
        assertEquals(10, turned.getIntrinsicWidth());
        assertEquals(20, turned.getIntrinsicHeight());
        turned.start();
        Bitmap frame = solid(Color.RED, 20, 10);
        for (int x = 10; x < 20; x++) {
            for (int y = 0; y < 10; y++) frame.setPixel(x, y, Color.GREEN);
        }
        turned.showFrame(fake.open.get(0), frame, null);
        Bitmap upright = drawn(turned, 10, 20);
        assertEquals("the frame's left side is the top", Color.RED, upright.getPixel(5, 3));
        assertEquals(Color.GREEN, upright.getPixel(5, 16));
        turned.stop();

        // A decoder's frame can be taller than its picture: the rows past the crop never show.
        ChatBackground.Video padded = video(Color.BLUE, 0, 20, 10);
        padded.start();
        Bitmap coded = solid(Color.GREEN, 20, 16);
        for (int x = 0; x < 20; x++) {
            for (int y = 10; y < 16; y++) coded.setPixel(x, y, Color.MAGENTA);
        }
        padded.showFrame(fake.open.get(0), coded, new Rect(0, 0, 20, 10));
        assertEquals(Color.GREEN, drawn(padded, 20, 10).getPixel(10, 8));
    }

    @Test public void thePhonesPlayerPlaysMutedAndLoopedNeverAsksForAudioFocusAndIsLetGo() throws Exception {
        File clip = new File(context().getFilesDir(), "clip.mp4");
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(clip.getPath()), new ShadowMediaPlayer.MediaInfo(1000, 0));
        List<MediaPlayer> made = new ArrayList<>();
        ShadowMediaPlayer.setCreateListener((player, shadow) -> made.add(player));
        ChatBackground.Playback playback = ChatBackground.PLATFORM.play(clip, video(Color.BLUE, 0, 20, 10));
        ShadowLooper.idleMainLooper();
        assertEquals(1, made.size());
        MediaPlayer media = made.get(0);
        ShadowMediaPlayer shadow = Shadows.shadowOf(media);
        assertEquals(ShadowMediaPlayer.State.STARTED, shadow.getState());
        assertEquals("muted", 0f, shadow.getLeftVolume(), 0f);
        assertEquals(0f, shadow.getRightVolume(), 0f);
        assertTrue("looped", media.isLooping());
        assertEquals(AudioAttributes.USAGE_MEDIA, shadow.getAudioAttributes().getUsage());
        assertEquals(AudioAttributes.CONTENT_TYPE_MOVIE, shadow.getAudioAttributes().getContentType());
        AudioManager audio = context().getSystemService(AudioManager.class);
        assertNull("whatever else plays keeps playing", Shadows.shadowOf(audio).getLastAudioFocusRequest());
        playback.release();
        assertEquals(ShadowMediaPlayer.State.END, shadow.getState());
    }

    @Test public void aVideoIsToldFromAPictureByItsFirstBytes() {
        for (String brand : new String[]{"isom", "mp42", "qt  ", "3gp4", "M4V "}) {
            assertTrue(brand, ChatBackground.looksLikeVideo(iso(brand), 12));
        }
        assertTrue("WebM", ChatBackground.looksLikeVideo(new byte[]{0x1a, 0x45, (byte) 0xdf, (byte) 0xa3, 0, 0, 0, 0, 0, 0, 0, 0}, 12));
        for (String brand : new String[]{"heic", "heix", "mif1", "msf1", "avif", "avis"}) {
            assertFalse(brand + " is a picture", ChatBackground.looksLikeVideo(iso(brand), 12));
        }
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0x0d};
        assertFalse(ChatBackground.looksLikeVideo(png, 12));
        assertFalse(ChatBackground.looksLikeVideo("GIF89a......".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 12));
        assertFalse("too short to tell", ChatBackground.looksLikeVideo(iso("isom"), 8));
    }

    @Test public void aStreamThatNeverEndsOrANameThatWontSaveLeavesNothing() throws Exception {
        File target = new File(context().getFilesDir(), "kept.mp4");
        File partial = new File(target.getParentFile(), target.getName() + ".part");
        boolean[] saved = {false};
        try {
            ChatBackground.keepVideo(new Endless(), target, choice(saved, true));
            fail("taken");
        } catch (HeaderPicture.Refused refused) {
            assertEquals(HeaderPicture.Refusal.TOO_LARGE, refused.reason);
        }
        assertFalse(saved[0]);
        assertFalse(target.exists());
        assertFalse(partial.exists());

        String path = partial.getPath();
        ShadowMediaMetadataRetriever.addMetadata(path, MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO, "yes");
        ShadowMediaMetadataRetriever.addFrame(path, 0, solid(Color.BLUE, 20, 10));
        byte[] bytes = new byte[2048];
        System.arraycopy(iso("isom"), 0, bytes, 0, 12);
        try {
            ChatBackground.keepVideo(new java.io.ByteArrayInputStream(bytes), target, choice(saved, false));
            fail("taken");
        } catch (HeaderPicture.Refused refused) {
            assertEquals(HeaderPicture.Refusal.NOT_SAVED, refused.reason);
        }
        assertFalse(target.exists());
        assertFalse(partial.exists());
        ChatBackground.keepVideo(new java.io.ByteArrayInputStream(bytes), target, choice(saved, true));
        assertTrue(saved[0]);
        assertEquals(bytes.length, target.length());
        assertFalse(partial.exists());
    }

    private static HeaderPicture.Choice choice(boolean[] saved, boolean saves) {
        return new HeaderPicture.Choice() {
            @Override public boolean save() {
                saved[0] = saves;
                return saves;
            }

            @Override public void undo() {
                saved[0] = false;
            }
        };
    }

    /** An ISO media file's first twelve bytes with [brand]. */
    private static byte[] iso(String brand) {
        byte[] head = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 0, 0, 0, 0};
        for (int at = 0; at < 4; at++) head[8 + at] = (byte) brand.charAt(at);
        return head;
    }

    /** A video whose first frame is [color], turned [rotation] degrees, its frames [width] by [height] as coded. */
    private static ChatBackground.Video video(int color, int rotation, int width, int height) {
        boolean turned = rotation % 180 != 0;
        Bitmap still = solid(color, turned ? height : width, turned ? width : height);
        return new ChatBackground.Video(new File(context().getFilesDir(), "clip.mp4"),
                new ChatBackground.Facts(still, rotation, width, height));
    }

    private static Bitmap solid(int color, int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        return bitmap;
    }

    private static Bitmap drawn(ChatBackground.Video video, int width, int height) {
        Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        video.setBounds(0, 0, width, height);
        video.draw(new Canvas(out));
        return out;
    }

    /** Stands in for the phone's player, counting what it starts and what's let go. */
    private static final class FakePlayer implements ChatBackground.Player {
        int plays;
        RuntimeException refuse;
        final List<ChatBackground.Playback> open = new ArrayList<>();

        @Override
        public ChatBackground.Playback play(File file, ChatBackground.Video video) {
            if (refuse != null) throw refuse;
            plays++;
            ChatBackground.Playback[] self = new ChatBackground.Playback[1];
            self[0] = () -> open.remove(self[0]);
            open.add(self[0]);
            return self[0];
        }
    }

    /** An MP4's first bytes, then zeros for ever. */
    private static final class Endless extends InputStream {
        private long at;

        @Override public int read() {
            return at < 12 ? iso("isom")[(int) at++] & 0xff : 0;
        }

        @Override public int read(byte[] into, int offset, int length) {
            for (int i = 0; i < length; i++) into[offset + i] = (byte) read();
            return length;
        }
    }
}
