/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import app.hushgram.extension.instagram.misc.HeaderPicture;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * A picture of your own in place of the double tap heart (#937): the picked file is kept as it came,
 * up to its size limit, and decoded off the main thread at a small size. A heart the like factory
 * made then shows it for a moment from the double tap, popping in and fading out, with the heart
 * itself hidden, and any other drawable of the heart's kind, a paused Instagram or a picture that
 * won't decode leaves the heart as it was.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LikePictureTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();
    private final AtomicLong now = new AtomicLong(10_000L);
    private final Drawable heart = new ColorDrawable(0xffff0000);
    private final Drawable other = new ColorDrawable(0xff00ff00);

    @Before
    public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.CHANGE_LIKE_ANIMATION.resetToDefault();
        Settings.LIKE_PICTURE.resetToDefault();
        HookStatus.clear();
        LikePicture.resetForTests();
        LikePicture.clockForTests(now::get);
        heart.setBounds(100, 200, 300, 400);
        other.setBounds(100, 200, 300, 400);
    }

    @After
    public void restore() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        LikePicture.resetForTests();
        PauseForTests.resume();
        BaseSettings.PAUSED.save(false);
        Settings.CHANGE_LIKE_ANIMATION.resetToDefault();
        Settings.LIKE_PICTURE.resetToDefault();
        HookStatus.clear();
        File copy = copy();
        if (copy.exists()) assertTrue(copy.delete());
        File partial = partial();
        if (partial.exists()) assertTrue(partial.delete());
    }

    private static File copy() {
        return LikePicture.file(RuntimeEnvironment.getApplication());
    }

    private static File partial() {
        return new File(copy().getParentFile(), LikePicture.NAME + ".part");
    }

    /** A [width] by [height] picture all [color], as the bytes of a PNG. */
    private static byte[] png(int width, int height, int color) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes));
        return bytes.toByteArray();
    }

    /** Turns the picture on: the switch, a picked name and [shown] standing in for the decoded file. */
    private void pick(Drawable shown) {
        Settings.CHANGE_LIKE_ANIMATION.save(true);
        Settings.LIKE_PICTURE.save("cat.gif");
        LikePicture.showForTests(shown);
    }

    @Test
    public void aPickedFileIsKeptByteForByte() throws Exception {
        byte[] picture = png(40, 30, Color.BLUE);
        Counted choice = new Counted(true);
        LikePicture.copy(new ByteArrayInputStream(picture), copy(), choice);
        assertEquals("the name was saved once", 1, choice.saves.get());
        assertArrayEquals("kept as it came, not made over", picture, Files.readAllBytes(copy().toPath()));
        assertFalse("no partial file is left", partial().exists());
    }

    @Test
    public void aFileOverTheLimitIsTurnedDownAndTheOldCopyStays() throws Exception {
        Files.write(copy().toPath(), "old".getBytes(StandardCharsets.UTF_8));
        Counted choice = new Counted(true);
        refused(HeaderPicture.Refusal.TOO_LARGE, new Endless(), choice);
        assertEquals("never asked to save", 0, choice.saves.get());
        assertEquals("old", new String(Files.readAllBytes(copy().toPath()), StandardCharsets.UTF_8));
        assertFalse(partial().exists());
        assertEquals(8, LikePicture.MAX_MEGABYTES);
    }

    @Test
    public void somethingThatIsntAPictureIsTurnedDown() throws Exception {
        refused(HeaderPicture.Refusal.NOT_A_PICTURE,
                new ByteArrayInputStream("not a picture".getBytes(StandardCharsets.UTF_8)), new Counted(true));
        refused(HeaderPicture.Refusal.NOT_A_PICTURE, new ByteArrayInputStream(new byte[0]), new Counted(true));
        refused(HeaderPicture.Refusal.UNREADABLE, null, new Counted(true));
        assertFalse(copy().exists());
        assertFalse(partial().exists());
    }

    @Test
    public void aNameThatWontSaveLeavesTheOldCopy() throws Exception {
        Files.write(copy().toPath(), "old".getBytes(StandardCharsets.UTF_8));
        refused(HeaderPicture.Refusal.NOT_SAVED, new ByteArrayInputStream(png(10, 10, Color.RED)), new Counted(false));
        assertEquals("old", new String(Files.readAllBytes(copy().toPath()), StandardCharsets.UTF_8));
        assertFalse(partial().exists());
    }

    @Test
    public void theCopyIsDecodedOffTheMainThreadAndSmall() throws Exception {
        Files.write(copy().toPath(), png(2048, 1024, Color.RED));
        Settings.CHANGE_LIKE_ANIMATION.save(true);
        Settings.LIKE_PICTURE.save("big.png");
        assertTrue(LikePicture.inUse());
        assertNull("nothing decoded on the caller's thread", LikePicture.ready());
        Utils.awaitBackgroundTasksForTests();
        Drawable shown = LikePicture.ready();
        assertTrue("decoded in the background as a still picture", shown instanceof BitmapDrawable);
        Bitmap decoded = ((BitmapDrawable) shown).getBitmap();
        assertEquals("shrunk with its shape", LikePicture.DECODE_PX, decoded.getWidth());
        assertEquals(LikePicture.DECODE_PX / 2, decoded.getHeight());

        LikePicture.changed();
        assertNull("a new pick reads the file again", LikePicture.ready());
        Utils.awaitBackgroundTasksForTests();
        assertNotNull(LikePicture.ready());
    }

    @Test
    public void aCopyThatWontDecodeOrIsGoneLeavesTheHeart() throws Exception {
        Settings.CHANGE_LIKE_ANIMATION.save(true);
        Settings.LIKE_PICTURE.save("gone.png");
        LikePicture.made(heart);
        assertNull(LikePicture.ready());
        Utils.awaitBackgroundTasksForTests();
        assertNull("no file, no picture", LikePicture.ready());

        Files.write(copy().toPath(), "broken".getBytes(StandardCharsets.UTF_8));
        LikePicture.changed();
        LikePicture.warm();
        Utils.awaitBackgroundTasksForTests();
        assertNull("a file that won't decode, no picture", LikePicture.ready());
        Recording canvas = new Recording();
        LikePicture.played(heart);
        LikePicture.cover(heart, canvas);
        LikePicture.uncover();
        assertTrue(canvas.calls.toString(), canvas.calls.isEmpty());
    }

    @Test
    public void aHeartTheFactoryMadeShowsThePictureThenStaysHidden() {
        Drawn picture = new Drawn(400, 200);
        pick(picture);
        LikePicture.made(heart);
        assertTrue(LikePicture.marked(heart));
        assertFalse(LikePicture.marked(other));

        LikePicture.played(heart);
        now.addAndGet(LikePicture.POP_MS + 50L);
        Recording canvas = new Recording();
        LikePicture.cover(heart, canvas);
        assertEquals("drawn once, in the heart's place with its own shape", 1, picture.draws);
        assertEquals(new Rect(100, 250, 300, 350), picture.drawnAt);
        assertEquals("not fading yet", 255, picture.drawnAlpha);
        assertEquals("the heart's own drawing is clipped away", List.of("save", "clip 0 0 0 0"), canvas.calls);
        LikePicture.uncover();
        assertEquals("and the canvas given back", List.of("save", "clip 0 0 0 0", "restore"), canvas.calls);
        LikePicture.uncover();
        assertEquals("a second uncover gives nothing back", 3, canvas.calls.size());

        now.addAndGet(LikePicture.SHOW_MS);
        canvas.calls.clear();
        LikePicture.cover(heart, canvas);
        LikePicture.uncover();
        assertEquals("over: the picture is gone, and the heart stays hidden", List.of("save", "clip 0 0 0 0", "restore"),
                canvas.calls);
        assertEquals(1, picture.draws);

        canvas.calls.clear();
        LikePicture.played(other);
        LikePicture.cover(other, canvas);
        LikePicture.uncover();
        assertTrue("another drawable of the heart's kind is left alone", canvas.calls.isEmpty());
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(LikePicture.COUNT_SHOWN + " 1"));
    }

    @Test
    public void aPreviewHeartIsLeftAlone() {
        pick(new Drawn(10, 10));
        LikePicture.made(heart);
        LikePicture.unmark(heart);
        LikePicture.made(null);
        LikePicture.unmark(null);
        assertFalse(LikePicture.marked(heart));
        Recording canvas = new Recording();
        LikePicture.played(heart);
        LikePicture.cover(heart, canvas);
        LikePicture.uncover();
        assertTrue(canvas.calls.isEmpty());
    }

    @Test
    public void offPausedOrRemovedTheHeartIsDrawnAsItWas() {
        Drawn picture = new Drawn(10, 10);
        pick(picture);
        LikePicture.made(heart);
        LikePicture.played(heart);
        Recording canvas = new Recording();

        Settings.CHANGE_LIKE_ANIMATION.save(false);
        LikePicture.cover(heart, canvas);
        LikePicture.uncover();
        assertTrue("off", canvas.calls.isEmpty());
        assertFalse(LikePicture.inUse());

        Settings.CHANGE_LIKE_ANIMATION.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        LikePicture.cover(heart, canvas);
        LikePicture.uncover();
        assertTrue("paused", canvas.calls.isEmpty());
        assertFalse(LikePicture.inUse());
        PauseForTests.resume();

        Settings.LIKE_PICTURE.save("");
        LikePicture.cover(heart, canvas);
        LikePicture.uncover();
        assertTrue("nothing picked", canvas.calls.isEmpty());
        assertEquals(0, picture.draws);

        LikePicture.cover(heart, null);
        LikePicture.cover(null, canvas);
        LikePicture.uncover();
        LikePicture.uncover();
        assertTrue(canvas.calls.isEmpty());
    }

    @Test
    public void aThrowingPictureGivesTheCanvasBackAndTheHeartShows() {
        pick(new Drawn(10, 10) {
            @Override public void draw(Canvas canvas) {
                throw new IllegalStateException("bad frame");
            }
        });
        LikePicture.made(heart);
        LikePicture.played(heart);
        Recording canvas = new Recording();
        LikePicture.cover(heart, canvas);
        LikePicture.uncover();
        assertEquals("saved and given back once, nothing clipped", List.of("save", "restore"), canvas.calls);
        String missing = HookStatus.missing(app.hushgram.extension.instagram.settings.FamilyNames.LIKE_ANIMATION).toString();
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }

    @Test
    public void aGifStartsOverOnEachDoubleTap() {
        Moving gif = new Moving();
        pick(gif);
        LikePicture.made(heart);
        LikePicture.played(heart);
        now.addAndGet(600L);
        LikePicture.played(heart);
        assertEquals(List.of("stop", "start", "stop", "start"), gif.calls);
    }

    @Test
    public void thePopAndTheFadeFollowTheClock() {
        assertTrue("starts small", LikePicture.scaleAt(0) < 0.7f);
        assertTrue("overshoots a little on the way", LikePicture.scaleAt(LikePicture.POP_MS * 2 / 3) > 1f);
        assertEquals(1f, LikePicture.scaleAt(LikePicture.POP_MS), 0.001f);
        assertEquals(1f, LikePicture.scaleAt(LikePicture.SHOW_MS - 1), 0f);
        assertEquals(255, LikePicture.alphaAt(0));
        assertEquals(255, LikePicture.alphaAt(LikePicture.SHOW_MS - LikePicture.FADE_MS));
        int half = LikePicture.alphaAt(LikePicture.SHOW_MS - LikePicture.FADE_MS / 2);
        assertTrue("half way out: " + half, half > 100 && half < 155);
        assertEquals(0, LikePicture.alphaAt(LikePicture.SHOW_MS));
        assertEquals(0, LikePicture.alphaAt(-1));
    }

    @Test
    public void thePictureFitsTheHeartsPlaceWithItsShape() {
        Rect place = new Rect(100, 200, 300, 400);
        assertEquals("wide", new Rect(100, 250, 300, 350), LikePicture.fit(place, 400, 200));
        assertEquals("tall", new Rect(150, 200, 250, 400), LikePicture.fit(place, 50, 100));
        assertEquals("square", place, LikePicture.fit(place, 10, 10));
        assertEquals("no size of its own fills the place", place, LikePicture.fit(place, -1, -1));
    }

    @Test
    public void unpatchedThereIsNoHeartToCover() {
        assertFalse("the patch fills it in", LikePicture.hooked());
        LikePicture.hookedForTests(true);
        assertTrue(LikePicture.hooked());
    }

    private static void refused(HeaderPicture.Refusal reason, InputStream input, Counted choice) {
        try {
            LikePicture.copy(input, copy(), choice);
            fail("taken: " + reason);
        } catch (HeaderPicture.Refused refused) {
            assertEquals(reason, refused.reason);
        }
    }

    /** A Choice that answers [answer] and counts what it was asked. */
    private static final class Counted implements HeaderPicture.Choice {
        final AtomicInteger saves = new AtomicInteger();
        final boolean answer;

        Counted(boolean answer) {
            this.answer = answer;
        }

        @Override public boolean save() {
            saves.incrementAndGet();
            return answer;
        }

        @Override public void undo() {
        }
    }

    /** A stream of picture-looking bytes that never ends. */
    private static final class Endless extends InputStream {
        @Override public int read() {
            return 0x47;
        }

        @Override public int read(byte[] buffer, int offset, int length) {
            java.util.Arrays.fill(buffer, offset, offset + length, (byte) 0x47);
            return length;
        }
    }

    /** A canvas that writes down the saves, clips and restores the cover makes. */
    private static final class Recording extends Canvas {
        final List<String> calls = new ArrayList<>();

        @Override public int save() {
            calls.add("save");
            return calls.size();
        }

        @Override public boolean clipRect(int left, int top, int right, int bottom) {
            calls.add("clip " + left + " " + top + " " + right + " " + bottom);
            return false;
        }

        @Override public void restore() {
            calls.add("restore");
        }
    }

    /** The decoded picture: its size, and where and how bright it was drawn. */
    private static class Drawn extends Drawable {
        private final int width;
        private final int height;
        private int alpha = 255;
        int draws;
        Rect drawnAt;
        int drawnAlpha = -1;

        Drawn(int width, int height) {
            this.width = width;
            this.height = height;
        }

        @Override public void draw(Canvas canvas) {
            draws++;
            drawnAt = new Rect(getBounds());
            drawnAlpha = alpha;
        }

        @Override public int getIntrinsicWidth() {
            return width;
        }

        @Override public int getIntrinsicHeight() {
            return height;
        }

        @Override public void setAlpha(int alpha) {
            this.alpha = alpha;
        }

        @Override public void setColorFilter(ColorFilter filter) {
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** A GIF's drawable, writing down how it's started. */
    private static final class Moving extends Drawn implements Animatable {
        final List<String> calls = new ArrayList<>();

        Moving() {
            super(10, 10);
        }

        @Override public void start() {
            calls.add("start");
        }

        @Override public void stop() {
            calls.add("stop");
        }

        @Override public boolean isRunning() {
            return false;
        }
    }
}
