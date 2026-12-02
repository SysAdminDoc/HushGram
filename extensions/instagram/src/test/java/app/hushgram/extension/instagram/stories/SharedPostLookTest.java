/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * iOS look for shared posts (#968): with the switch on, a feed post shared to a story gets a wider
 * card with tighter corners, a soft shadow under it and a semibold name. Off, paused or before the
 * settings are read, Instagram's own card comes through untouched.
 *
 * <p>{@link CardSticker} calls the hooks where the patch puts them in Instagram's sticker: the
 * radius as it's kept, the name right after it's made fake bold, and the shadow right before the
 * card is drawn. The story is a 1080 pixel wide one at density 3, a 1080p phone.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37}, qualifiers = "xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SharedPostLookTest {
    private static final int STORY_WIDTH = 1080;
    /** Instagram's 12 dp corners at density 3. */
    private static final float STOCK_RADIUS = 36f;
    private static final Rect CARD = new Rect(100, 100, 300, 250);
    private static final int MIDDLE = 200;

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private HookStatus.Snapshot saved;

    @Before public void on() {
        saved = HookStatus.snapshotAndClear();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.IOS_SHARED_POST_LOOK.save(true);
    }

    @After public void restore() {
        Settings.IOS_SHARED_POST_LOOK.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.restore(saved);
    }

    /** The table at a 1080p phone's density: 961 pixels of card where Instagram draws 864. */
    @Test public void theCardIsWiderWithTighterCornersOnAStory() {
        assertEquals("a 1080p phone", 3f, SharedPostLook.density(), 0f);
        assertEquals("Instagram's card", 864f, STORY_WIDTH * SharedPostLook.STOCK_WIDTH, 0.5f);
        assertEquals("the iOS card", 961f, STORY_WIDTH * SharedPostLook.cardWidth(0.8f), 0.5f);
        assertEquals("10 dp corners for Instagram's 12", 30f, SharedPostLook.cornerRadius(STOCK_RADIUS), 0.001f);
        assertEquals("the shadow blurs 6 dp", 18f, SharedPostLook.shadowBlur(3f), 0.001f);
        assertEquals("and sits 1.5 dp low", 4.5f, SharedPostLook.shadowDrop(3f), 0.001f);
        assertEquals("darkest under a card at full opacity", 0x30, SharedPostLook.shadowAlpha(255));
        assertEquals("half as dark under a half faded card", 0x18, SharedPostLook.shadowAlpha(128));
        assertEquals("none under a card faded out", 0, SharedPostLook.shadowAlpha(0));
        assertEquals("never past the darkest", 0x30, SharedPostLook.shadowAlpha(300));
        assertEquals(0, SharedPostLook.shadowAlpha(-5));
    }

    /** Only the feed post's 0.8 is Instagram's width to change. A reel's 0.67 and the rest keep theirs. */
    @Test public void onlyAFeedPostsWidthChanges() {
        assertEquals(0.89f, SharedPostLook.cardWidth(0.8f), 0f);
        assertEquals("a reel", 0.67f, SharedPostLook.cardWidth(0.67f), 0f);
        assertEquals("Instagram's wider style", 0.92f, SharedPostLook.cardWidth(0.92f), 0f);
        assertEquals(1f, SharedPostLook.cardWidth(1f), 0f);
        String line = line();
        assertTrue(line, line.contains("Counted: feed post card made wider 1"));
    }

    /** The shadow lies under the card, darker just below it than above it, and fades out within the blur. */
    @Test public void theShadowIsDrawnUnderTheCard() {
        CardSticker sticker = new CardSticker();
        Bitmap story = draw(sticker);

        assertEquals("the card is drawn over its shadow", Color.WHITE, story.getPixel(MIDDLE, 175));
        int below = alpha(story, CARD.bottom + 3);
        assertTrue("a shadow just below the card: " + below, below > 0);
        assertEquals("a black shadow", 0, Color.red(story.getPixel(MIDDLE, CARD.bottom + 3)));
        int lower = alpha(story, CARD.bottom + 13);
        assertTrue("fading further down: " + below + " then " + lower, lower < below);
        assertEquals("gone past the blur", 0, alpha(story, CARD.bottom + 70));
        int above = alpha(story, CARD.top - 3);
        assertTrue("the shadow sits low: " + above + " above, " + below + " below", above < below);
        assertTrue("never darker than the table's darkest: " + below, below <= SharedPostLook.SHADOW_ALPHA);

        String line = line();
        assertTrue(line, line.contains("card corners set 1"));
        assertTrue(line, line.contains("card shadow drawn 1"));
        assertTrue(line, line.contains("name set in semibold 1"));
    }

    /** A card Instagram fades (as it does while the sticker moves in) fades its shadow with it. */
    @Test public void aFadedCardFadesItsShadow() {
        int full = alpha(draw(new CardSticker()), CARD.bottom + 3);
        CardSticker faded = new CardSticker();
        faded.setAlpha(128);
        int half = alpha(draw(faded), CARD.bottom + 3);
        assertTrue("fainter under a faded card: " + full + " then " + half, half > 0 && half < full);
        CardSticker gone = new CardSticker();
        gone.setAlpha(0);
        assertEquals("nothing under a card faded out", 0, alpha(draw(gone), CARD.bottom + 3));
    }

    /** The name gets a real semibold face in place of Instagram's thickened regular one, italic kept. */
    @Test public void theNameIsSemibold() {
        CardSticker sticker = new CardSticker();
        assertFalse("no fake bold", sticker.name.isFakeBoldText());
        Typeface face = sticker.name.getTypeface();
        assertNotNull(face);
        assertEquals(SharedPostLook.NAME_WEIGHT, face.getWeight());

        Paint italic = new Paint();
        italic.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.ITALIC));
        italic.setFakeBoldText(true);
        SharedPostLook.namePaint(italic);
        assertTrue("still italic", italic.getTypeface().isItalic());
        assertEquals(600, italic.getTypeface().getWeight());
    }

    /** Off, paused or before the settings are read, the sticker is Instagram's own. */
    @Test public void offPausedOrUnreadyKeepsInstagramsCard() {
        Settings.IOS_SHARED_POST_LOOK.save(false);
        stock("off");
        Settings.IOS_SHARED_POST_LOOK.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        stock("paused");
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> stock("before the settings are read"));
        String line = line();
        assertFalse(line, line.contains("Counted"));
    }

    /** Starts off: nothing changes until the switch is turned on. */
    @Test public void startsOff() {
        Settings.IOS_SHARED_POST_LOOK.resetToDefault();
        assertFalse(Settings.IOS_SHARED_POST_LOOK.get());
        stock("as installed");
    }

    /** A canvas that throws leaves Instagram's own drawing to go on; the hook never throws. */
    @Test public void aFailingCanvasNeverStopsTheCard() {
        Canvas broken = new Canvas(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)) {
            @Override public int save() {
                throw new IllegalStateException("no save");
            }
        };
        Path card = new Path();
        card.addRect(new RectF(0, 0, 5, 5), Path.Direction.CW);
        SharedPostLook.cardShadow(broken, card, new Paint());
        SharedPostLook.cardShadow(null, card, new Paint());
        SharedPostLook.cardShadow(broken, null, new Paint());
        SharedPostLook.cardShadow(broken, new Path(), new Paint());
        SharedPostLook.namePaint(null);
        assertFalse(line(), line().contains("card shadow drawn"));
    }

    private void stock(String state) {
        assertEquals(state, 0.8f, SharedPostLook.cardWidth(0.8f), 0f);
        assertEquals(state, STOCK_RADIUS, SharedPostLook.cornerRadius(STOCK_RADIUS), 0f);
        CardSticker sticker = new CardSticker();
        assertEquals(state + ": Instagram's corners", STOCK_RADIUS, sticker.radius, 0f);
        assertTrue(state + ": Instagram's fake bold name", sticker.name.isFakeBoldText());
        Bitmap story = draw(sticker);
        assertEquals(state + ": the card", Color.WHITE, story.getPixel(MIDDLE, 175));
        assertEquals(state + ": no shadow", 0, alpha(story, CARD.bottom + 3));
        assertEquals(state + ": no shadow", 0, alpha(story, CARD.top - 3));
    }

    private static Bitmap draw(Drawable sticker) {
        Bitmap story = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888);
        sticker.setBounds(CARD);
        sticker.draw(new Canvas(story));
        return story;
    }

    private static int alpha(Bitmap story, int y) {
        return Color.alpha(story.getPixel(MIDDLE, y));
    }

    /** The diagnostics line for the patch, or an empty one when it never ran. */
    private static String line() {
        for (String line : HookStatus.report()) {
            if (line.startsWith(FamilyNames.SHARED_POST_LOOK + ":")) return line;
        }
        return "";
    }

    /**
     * Instagram's shared post sticker as the patch leaves it: the radius goes through the hook as it's
     * kept, the name's paint right after it's made fake bold, and the card's shadow right before the
     * card is drawn with the post's picture.
     */
    private static final class CardSticker extends Drawable {
        final Path card = new Path();
        final Paint picture = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint name = new Paint(Paint.ANTI_ALIAS_FLAG);
        final float radius;

        CardSticker() {
            radius = SharedPostLook.cornerRadius(STOCK_RADIUS);
            picture.setColor(Color.WHITE);
            name.setFakeBoldText(true);
            SharedPostLook.namePaint(name);
        }

        @Override protected void onBoundsChange(Rect bounds) {
            card.reset();
            card.addRoundRect(new RectF(bounds), radius, radius, Path.Direction.CW);
        }

        @Override public void draw(Canvas canvas) {
            SharedPostLook.cardShadow(canvas, card, picture);
            canvas.drawPath(card, picture);
        }

        @Override public void setAlpha(int alpha) {
            picture.setAlpha(alpha);
        }

        @Override public void setColorFilter(ColorFilter filter) {
            picture.setColorFilter(filter);
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
