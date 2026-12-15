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
import android.graphics.Color;/*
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
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayInputStream;
import java.io.File;

import app.hushgram.extension.instagram.misc.Fonts;
import app.hushgram.extension.instagram.misc.FontsForTests;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * iOS look for shared posts (#968): with the switch on, a feed post shared to a story gets a wider
 * card with tighter corners, a soft shadow under it and a semibold name at the iOS size. Off, paused
 * or before the settings are read, Instagram's own card comes through untouched.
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
    private static final String NAME = "natgeotravel";
    /** A TrueType header; the test's loader answers a family for it without reading on. */
    private static final byte[] TRUE_TYPE = {0x00, 0x01, 0x00, 0x00, 0x00, 0x0c, 0x00, (byte) 0x80};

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
        Settings.IOS_SHARED_POST_SHADOW.resetToDefault();
        Settings.IOS_SHARED_POST_FONT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        FontsForTests.reset();
        StoryFonts.resetForTests();
        File[] kept = StoryFonts.directory(RuntimeEnvironment.getApplication()).listFiles();
        if (kept != null) for (File file : kept) assertTrue(file.delete());
        File[] picked = SharedPostLook.kept(RuntimeEnvironment.getApplication()).getParentFile().listFiles();
        if (picked != null) for (File file : picked) if (file.isFile()) assertTrue(file.delete());
        SharedPostLook.resetForTests();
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

    /** The name is drawn at the iOS size, 80% of Instagram's as measured at the same screen width (#968), once. */
    @Test public void theNameIsTheIosSizeOnce() {
        Paint name = new Paint(Paint.ANTI_ALIAS_FLAG);
        name.setTextSize(40f);
        name.setFakeBoldText(true);
        SharedPostLook.namePaint(name);
        assertEquals(32f, name.getTextSize(), 0.001f);
        SharedPostLook.namePaint(name);
        assertEquals("never shrunk twice", 32f, name.getTextSize(), 0.001f);
    }

    /**
     * A sticker already built follows the slider once it moves, as its card is drawn (#968). While the
     * slider stays, a shadow Instagram put on the name is left as it is.
     */
    @Test public void aBuiltNameFollowsTheSliderWhenItMoves() {
        CardSticker sticker = new CardSticker();
        int look = alpha(drawnWith(sticker.name), CARD.bottom + 3);
        assertTrue("the look's shadow: " + look, look > 0);
        sticker.name.setShadowLayer(1f, 0f, 1f, Color.BLACK);
        int instagrams = alpha(drawnWith(sticker.name), CARD.bottom + 3);
        draw(sticker);
        assertEquals("left alone while the slider stays", instagrams, alpha(drawnWith(sticker.name), CARD.bottom + 3));

        Settings.IOS_SHARED_POST_SHADOW.save(300);
        draw(sticker);
        int darker = alpha(drawnWith(sticker.name), CARD.bottom + 3);
        assertTrue("the slider's shadow once it moves: " + look + " then " + darker, darker > look);
        Settings.IOS_SHARED_POST_SHADOW.save(0);
        draw(sticker);
        assertEquals("the look's shadow taken off at 0%", 0, alpha(drawnWith(sticker.name), CARD.bottom + 3));
    }

    /** At 0% a name keeps a shadow Instagram put on it before, as it did before the slider followed. */
    @Test public void atNoStrengthInstagramsOwnShadowStays() {
        Settings.IOS_SHARED_POST_SHADOW.save(0);
        Paint name = new Paint(Paint.ANTI_ALIAS_FLAG);
        name.setShadowLayer(1f, 0f, 1f, Color.BLACK);
        int instagrams = alpha(drawnWith(name), CARD.bottom + 3);
        name.setFakeBoldText(true);
        SharedPostLook.namePaint(name);
        assertEquals(instagrams, alpha(drawnWith(name), CARD.bottom + 3));
    }

    /** The name casts a soft shadow under it too, darkest just below it and gone past its blur (#968). */
    @Test public void theNameCastsASoftShadow() {
        CardSticker sticker = new CardSticker();
        Bitmap story = drawnWith(sticker.name);
        assertEquals("the name is drawn over its shadow", Color.WHITE, story.getPixel(MIDDLE, 175));
        int below = alpha(story, CARD.bottom + 3);
        assertTrue("a shadow just below the name: " + below, below > 0);
        assertEquals("a black shadow", 0, Color.red(story.getPixel(MIDDLE, CARD.bottom + 3)));
        assertEquals("gone past the blur", 0, alpha(story, CARD.bottom + 40));
        int above = alpha(story, CARD.top - 3);
        assertTrue("the shadow sits low: " + above + " above, " + below + " below", above < below);
    }

    /** Shadow strength scales both shadows: three times as dark at 300%, none at all at 0% (#968). */
    @Test public void shadowStrengthScalesBothShadows() {
        assertEquals("the look's own strength", 100, Settings.IOS_SHARED_POST_SHADOW.get().intValue());
        int card = alpha(draw(new CardSticker()), CARD.bottom + 3);
        int name = alpha(drawnWith(new CardSticker().name), CARD.bottom + 3);

        Settings.IOS_SHARED_POST_SHADOW.save(300);
        int darkerCard = alpha(draw(new CardSticker()), CARD.bottom + 3);
        int darkerName = alpha(drawnWith(new CardSticker().name), CARD.bottom + 3);
        assertTrue("a darker card shadow: " + card + " then " + darkerCard, darkerCard > card);
        assertTrue("a darker name shadow: " + name + " then " + darkerName, darkerName > name);

        Settings.IOS_SHARED_POST_SHADOW.save(0);
        CardSticker none = new CardSticker();
        assertEquals("no card shadow", 0, alpha(draw(none), CARD.bottom + 3));
        assertEquals("no name shadow", 0, alpha(drawnWith(none.name), CARD.bottom + 3));
        assertEquals("the name is still semibold", SharedPostLook.NAME_WEIGHT, none.name.getTypeface().getWeight());

        assertEquals(0x90, SharedPostLook.shadowAlphaAt(255, 300));
        assertEquals(0x30, SharedPostLook.shadowAlphaAt(255, 100));
        assertEquals(0, SharedPostLook.shadowAlphaAt(255, 0));
        assertEquals(0x55, SharedPostLook.nameShadowAlpha(100));
        assertEquals("never past opaque", 255, SharedPostLook.nameShadowAlpha(300));
        assertEquals(0, SharedPostLook.nameShadowAlpha(-10));
        assertEquals("the name's shadow blurs 4 dp", 12f, SharedPostLook.nameShadowBlur(3f), 0.001f);
        assertEquals("and sits 0.5 dp low", 1.5f, SharedPostLook.nameShadowDrop(3f), 0.001f);
    }

    /** With Your font on shared posts on, the name takes the first story font, still semibold (#968). */
    @Test public void theNameTakesYourFirstStoryFont() {
        FontsForTests.loadEveryFile(Typeface.SERIF);
        assertNotNull(StoryFonts.add(RuntimeEnvironment.getApplication(), new ByteArrayInputStream(TRUE_TYPE), "Serif.ttf"));
        Paint serif = semibold(Typeface.SERIF);
        Paint sans = semibold(Typeface.DEFAULT);
        assertTrue("the two families measure apart", serif.measureText(NAME) != sans.measureText(NAME));

        CardSticker off = new CardSticker();
        assertEquals("Instagram's family while the switch is off", sans.measureText(NAME), off.name.measureText(NAME), 0.01f);

        Settings.IOS_SHARED_POST_FONT.save(true);
        CardSticker ours = new CardSticker();
        assertEquals("your font", serif.measureText(NAME), ours.name.measureText(NAME), 0.01f);
        assertEquals(SharedPostLook.NAME_WEIGHT, ours.name.getTypeface().getWeight());
        assertFalse(ours.name.isFakeBoldText());
        String line = line();
        assertTrue(line, line.contains("name set in your story font 1"));
    }

    /**
     * A font file picked for shared posts comes before your story fonts, so adding or reordering those
     * no longer changes the shared post's name (#968).
     */
    @Test public void theFontPickedForSharedPostsComesBeforeYourStoryFonts() {
        FontsForTests.loadEveryFile(Typeface.SERIF);
        assertNotNull(StoryFonts.add(RuntimeEnvironment.getApplication(), new ByteArrayInputStream(TRUE_TYPE), "Serif.ttf"));
        Settings.IOS_SHARED_POST_FONT.save(true);
        CardSticker before = new CardSticker();
        assertEquals("your story font until one is picked", semibold(Typeface.SERIF).measureText(NAME),
                before.name.measureText(NAME), 0.01f);

        assertTrue(SharedPostLook.store(RuntimeEnvironment.getApplication(), new ByteArrayInputStream(TRUE_TYPE)));
        FontsForTests.loadEveryFile(Typeface.MONOSPACE);
        Paint mono = semibold(Typeface.MONOSPACE);
        assertTrue("the two families measure apart", mono.measureText(NAME) != semibold(Typeface.SERIF).measureText(NAME));
        CardSticker ours = new CardSticker();
        assertEquals("the file picked for it", mono.measureText(NAME), ours.name.measureText(NAME), 0.01f);
        assertEquals(SharedPostLook.NAME_WEIGHT, ours.name.getTypeface().getWeight());
        String line = line();
        assertTrue(line, line.contains("name set in your shared post font 1"));
    }

    /** A font file half saved when Instagram stopped is rolled back on the next read, and a new one can be picked. */
    @Test public void anInterruptedFontFileIsRolledBackAndCanBePickedAgain() {
        FontsForTests.loadEveryFile(Typeface.SERIF);
        Settings.IOS_SHARED_POST_FONT.save(true);
        Fonts.Prepared pending = SharedPostLook.prepare(RuntimeEnvironment.getApplication(), new ByteArrayInputStream(TRUE_TYPE));
        assertNotNull(pending);
        assertTrue(SharedPostLook.prepareInstall(RuntimeEnvironment.getApplication(), pending));
        assertTrue(pending.recordSetting(Settings.IOS_SHARED_POST_FONT, true));
        assertTrue(pending.install());
        FontsForTests.reset();
        FontsForTests.loadEveryFile(Typeface.SERIF);
        SharedPostLook.resetForTests();

        CardSticker sticker = new CardSticker();
        assertEquals(semibold(Typeface.DEFAULT).measureText(NAME), sticker.name.measureText(NAME), 0.01f);
        assertFalse("the half saved file is gone", SharedPostLook.kept(RuntimeEnvironment.getApplication()).exists());
        assertTrue("a new pick still saves", SharedPostLook.store(RuntimeEnvironment.getApplication(), new ByteArrayInputStream(TRUE_TYPE)));
        assertTrue("recovery keeps the saved switch", Settings.IOS_SHARED_POST_FONT.savedValue());
    }

    /** The switch on with no story font kept leaves the semibold name as it was. */
    @Test public void withNoStoryFontKeptTheNameStaysSemibold() {
        FontsForTests.loadEveryFile(Typeface.SERIF);
        Settings.IOS_SHARED_POST_FONT.save(true);
        CardSticker sticker = new CardSticker();
        assertEquals(semibold(Typeface.DEFAULT).measureText(NAME), sticker.name.measureText(NAME), 0.01f);
        assertEquals(SharedPostLook.NAME_WEIGHT, sticker.name.getTypeface().getWeight());
        String line = line();
        assertTrue(line, line.contains("name set in semibold 1"));
        assertFalse(line, line.contains("your story font"));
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
        assertEquals(state + ": Instagram's size", new Paint().getTextSize(), sticker.name.getTextSize(), 0f);
        Bitmap story = draw(sticker);
        assertEquals(state + ": the card", Color.WHITE, story.getPixel(MIDDLE, 175));
        assertEquals(state + ": no shadow", 0, alpha(story, CARD.bottom + 3));
        assertEquals(state + ": no shadow", 0, alpha(story, CARD.top - 3));
        assertEquals(state + ": no shadow under the name", 0, alpha(drawnWith(sticker.name), CARD.bottom + 3));
    }

    private static Bitmap draw(Drawable sticker) {
        Bitmap story = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888);
        sticker.setBounds(CARD);
        sticker.draw(new Canvas(story));
        return story;
    }

    /** What [paint] draws for a white block the card's size over a clear story: the block and any shadow it casts. */
    private static Bitmap drawnWith(Paint paint) {
        Bitmap story = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888);
        Paint block = new Paint(paint);
        block.setColor(Color.WHITE);
        new Canvas(story).drawRect(new RectF(CARD), block);
        return story;
    }

    /** A paint set in [family] at the name's weight and size, the way the look sets it. */
    private static Paint semibold(Typeface family) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(Typeface.create(family, SharedPostLook.NAME_WEIGHT, false));
        paint.setTextSize(paint.getTextSize() * SharedPostLook.NAME_SCALE);
        return paint;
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
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayInputStream;
import java.io.File;

import app.hushgram.extension.instagram.misc.FontsForTests;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * iOS look for shared posts (#968): with the switch on, a feed post shared to a story gets a wider
 * card with tighter corners, a soft shadow under it and a semibold name at the iOS size. Off, paused
 * or before the settings are read, Instagram's own card comes through untouched.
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
    private static final String NAME = "natgeotravel";
    /** A TrueType header; the test's loader answers a family for it without reading on. */
    private static final byte[] TRUE_TYPE = {0x00, 0x01, 0x00, 0x00, 0x00, 0x0c, 0x00, (byte) 0x80};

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
        Settings.IOS_SHARED_POST_SHADOW.resetToDefault();
        Settings.IOS_SHARED_POST_FONT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        FontsForTests.reset();
        StoryFonts.resetForTests();
        File[] kept = StoryFonts.directory(RuntimeEnvironment.getApplication()).listFiles();
        if (kept != null) for (File file : kept) assertTrue(file.delete());
        File[] picked = SharedPostLook.kept(RuntimeEnvironment.getApplication()).getParentFile().listFiles();
        if (picked != null) for (File file : picked) if (file.isFile()) assertTrue(file.delete());
        SharedPostLook.resetForTests();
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

    /** The name is drawn at the iOS size: 80% of Instagram's, measured at the same screen width (#968). */
    @Test public void theNameIsTheIosSize() {
        Paint name = new Paint(Paint.ANTI_ALIAS_FLAG);
        name.setTextSize(40f);
        name.setFakeBoldText(true);
        SharedPostLook.namePaint(name);
        assertEquals(32f, name.getTextSize(), 0.001f);
        assertEquals("the sticker's name too", new Paint().getTextSize() * SharedPostLook.NAME_SCALE,
                new CardSticker().name.getTextSize(), 0.001f);
    }

    /**
     * Instagram can set a shadow of its own on the name's paint after the sticker is built, and the
     * slider can move after that: each card drawn sets the look's shadow on the name again (#968).
     */
    @Test public void eachCardDrawnSetsTheNamesShadowAgain() {
        CardSticker sticker = new CardSticker();
        int look = alpha(drawnWith(sticker.name), CARD.bottom + 3);
        assertTrue("the look's shadow: " + look, look > 0);
        sticker.name.setShadowLayer(1f, 0f, 1f, Color.BLACK);
        int instagrams = alpha(drawnWith(sticker.name), CARD.bottom + 3);
        assertTrue("a shadow of Instagram's own: " + look + " then " + instagrams, instagrams != look);
        draw(sticker);
        assertEquals("the look's shadow again", look, alpha(drawnWith(sticker.name), CARD.bottom + 3));

        Settings.IOS_SHARED_POST_SHADOW.save(300);
        draw(sticker);
        int darker = alpha(drawnWith(sticker.name), CARD.bottom + 3);
        assertTrue("darker once the slider moves: " + look + " then " + darker, darker > look);
        Settings.IOS_SHARED_POST_SHADOW.save(0);
        draw(sticker);
        assertEquals("none at 0%", 0, alpha(drawnWith(sticker.name), CARD.bottom + 3));
    }

    /** The name casts a soft shadow under it too, darkest just below it and gone past its blur (#968). */
    @Test public void theNameCastsASoftShadow() {
        CardSticker sticker = new CardSticker();
        Bitmap story = drawnWith(sticker.name);
        assertEquals("the name is drawn over its shadow", Color.WHITE, story.getPixel(MIDDLE, 175));
        int below = alpha(story, CARD.bottom + 3);
        assertTrue("a shadow just below the name: " + below, below > 0);
        assertEquals("a black shadow", 0, Color.red(story.getPixel(MIDDLE, CARD.bottom + 3)));
        assertEquals("gone past the blur", 0, alpha(story, CARD.bottom + 40));
        int above = alpha(story, CARD.top - 3);
        assertTrue("the shadow sits low: " + above + " above, " + below + " below", above < below);
    }

    /** Shadow strength scales both shadows: three times as dark at 300%, none at all at 0% (#968). */
    @Test public void shadowStrengthScalesBothShadows() {
        assertEquals("the look's own strength", 100, Settings.IOS_SHARED_POST_SHADOW.get().intValue());
        int card = alpha(draw(new CardSticker()), CARD.bottom + 3);
        int name = alpha(drawnWith(new CardSticker().name), CARD.bottom + 3);

        Settings.IOS_SHARED_POST_SHADOW.save(300);
        int darkerCard = alpha(draw(new CardSticker()), CARD.bottom + 3);
        int darkerName = alpha(drawnWith(new CardSticker().name), CARD.bottom + 3);
        assertTrue("a darker card shadow: " + card + " then " + darkerCard, darkerCard > card);
        assertTrue("a darker name shadow: " + name + " then " + darkerName, darkerName > name);

        Settings.IOS_SHARED_POST_SHADOW.save(0);
        CardSticker none = new CardSticker();
        assertEquals("no card shadow", 0, alpha(draw(none), CARD.bottom + 3));
        assertEquals("no name shadow", 0, alpha(drawnWith(none.name), CARD.bottom + 3));
        assertEquals("the name is still semibold", SharedPostLook.NAME_WEIGHT, none.name.getTypeface().getWeight());

        assertEquals(0x90, SharedPostLook.shadowAlphaAt(255, 300));
        assertEquals(0x30, SharedPostLook.shadowAlphaAt(255, 100));
        assertEquals(0, SharedPostLook.shadowAlphaAt(255, 0));
        assertEquals(0x55, SharedPostLook.nameShadowAlpha(100));
        assertEquals("never past opaque", 255, SharedPostLook.nameShadowAlpha(300));
        assertEquals(0, SharedPostLook.nameShadowAlpha(-10));
        assertEquals("the name's shadow blurs 4 dp", 12f, SharedPostLook.nameShadowBlur(3f), 0.001f);
        assertEquals("and sits 0.5 dp low", 1.5f, SharedPostLook.nameShadowDrop(3f), 0.001f);
    }

    /**
     * With Your font on shared posts on, the name takes the font file picked for it, still semibold.
     * Your story fonts are the story text's and the stickers', not the shared post's (#968).
     */
    @Test public void theNameTakesTheFontPickedForIt() {
        FontsForTests.loadEveryFile(Typeface.SERIF);
        assertNotNull(StoryFonts.add(RuntimeEnvironment.getApplication(), new ByteArrayInputStream(TRUE_TYPE), "Serif.ttf"));
        Paint serif = semibold(Typeface.SERIF);
        Paint sans = semibold(Typeface.DEFAULT);
        assertTrue("the two families measure apart", serif.measureText(NAME) != sans.measureText(NAME));

        Settings.IOS_SHARED_POST_FONT.save(true);
        CardSticker storyFontOnly = new CardSticker();
        assertEquals("a story font isn't the shared post's", sans.measureText(NAME), storyFontOnly.name.measureText(NAME), 0.01f);

        assertTrue(SharedPostLook.store(RuntimeEnvironment.getApplication(), new ByteArrayInputStream(TRUE_TYPE)));
        CardSticker ours = new CardSticker();
        assertEquals("the font picked for it", serif.measureText(NAME), ours.name.measureText(NAME), 0.01f);
        assertEquals(SharedPostLook.NAME_WEIGHT, ours.name.getTypeface().getWeight());
        assertFalse(ours.name.isFakeBoldText());
        String line = line();
        assertTrue(line, line.contains("name set in your shared post font 1"));

        Settings.IOS_SHARED_POST_FONT.save(false);
        CardSticker off = new CardSticker();
        assertEquals("Instagram's family while the switch is off", sans.measureText(NAME), off.name.measureText(NAME), 0.01f);
    }

    /** The switch on with no font picked for it leaves the semibold name as it was. */
    @Test public void withNoFontPickedTheNameStaysSemibold() {
        FontsForTests.loadEveryFile(Typeface.SERIF);
        Settings.IOS_SHARED_POST_FONT.save(true);
        CardSticker sticker = new CardSticker();
        assertEquals(semibold(Typeface.DEFAULT).measureText(NAME), sticker.name.measureText(NAME), 0.01f);
        assertEquals(SharedPostLook.NAME_WEIGHT, sticker.name.getTypeface().getWeight());
        String line = line();
        assertTrue(line, line.contains("name set in semibold 1"));
        assertFalse(line, line.contains("your shared post font"));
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
        assertEquals(state + ": Instagram's size", new Paint().getTextSize(), sticker.name.getTextSize(), 0f);
        Bitmap story = draw(sticker);
        assertEquals(state + ": the card", Color.WHITE, story.getPixel(MIDDLE, 175));
        assertEquals(state + ": no shadow", 0, alpha(story, CARD.bottom + 3));
        assertEquals(state + ": no shadow", 0, alpha(story, CARD.top - 3));
        assertEquals(state + ": no shadow under the name", 0, alpha(drawnWith(sticker.name), CARD.bottom + 3));
    }

    private static Bitmap draw(Drawable sticker) {
        Bitmap story = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888);
        sticker.setBounds(CARD);
        sticker.draw(new Canvas(story));
        return story;
    }

    /** What [paint] draws for a white block the card's size over a clear story: the block and any shadow it casts. */
    private static Bitmap drawnWith(Paint paint) {
        Bitmap story = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888);
        Paint block = new Paint(paint);
        block.setColor(Color.WHITE);
        new Canvas(story).drawRect(new RectF(CARD), block);
        return story;
    }

    /** A paint set in [family] at the name's weight and size, the way the look sets it. */
    private static Paint semibold(Typeface family) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(Typeface.create(family, SharedPostLook.NAME_WEIGHT, false));
        paint.setTextSize(paint.getTextSize() * SharedPostLook.NAME_SCALE);
        return paint;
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
