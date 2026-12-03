/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * #946: captions (IgTextLayoutView), a comment's body (Litho text), its Reply line (rendercore's
 * RCTextView) and Compose text (a profile's bio) never reach EmojiCompat on a phone with no font
 * provider, so each route hands its text to the chosen pack while it's still a CharSequence, before
 * it's laid out. Each case runs the route the way the patched app does: the text goes through the
 * route's hook, then a StaticLayout built the way that route's builder builds one measures and draws it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class EmojiRoutesTest {
    private static final byte[] COLOR = EmojiFontsForTests.font("cmap", "COLR", "CPAL");
    private static final String SMILE = new String(Character.toChars(0x1F600));
    private static final String HEART = new String(Character.toChars(0x2764));
    private static final String SELECTED_HEART = HEART + (char) 0xFE0F;
    private static final String FLAG = new String(Character.toChars(0x1F1FA)) + new String(Character.toChars(0x1F1F8));

    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @Before
    public void prepare() {
        restore();
    }

    @After
    public void restore() {
        Settings.EMOJI_FONT.resetToDefault();
        Settings.NOTO_EMOJI.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        EmojiFonts.resetForTests();
        Fonts.resetForTests();
        EmojiFontsForTests.removeKept();
    }

    /** A caption on a post, laid out for IgTextLayoutView: each emoji drawn in the pack, both lines as tall as before. */
    @Test
    public void aCaptionDrawsInThePack() {
        assertTakesThePack(Route.CAPTION, "golden hour " + SMILE + "\nback soon " + SELECTED_HEART,
                List.of("12-14", "25-27"), List.of(SMILE, HEART));
    }

    /** A comment's body, laid out by Litho's text through TextLayoutBuilder. */
    @Test
    public void aCommentDrawsInThePack() {
        assertTakesThePack(Route.COMMENT, "so good " + FLAG + " " + SMILE,
                List.of("8-12", "13-15"), List.of(FLAG, SMILE));
    }

    /** A comment's Reply line, laid out for rendercore's RCTextView through the same builder. */
    @Test
    public void aReplyLineDrawsInThePack() {
        assertTakesThePack(Route.REPLY, "Reply " + SMILE,
                List.of("6-8"), List.of(SMILE));
    }

    /**
     * The builders keep laid out text by its hash and equality (TextLayoutBuilder's cache, Litho's
     * props), so equal texts laid twice come out equal with equal hashes, and never equal to the text
     * as it came, so a layout kept before the pack was on isn't reused.
     */
    @Test
    public void equalTextsAreLaidEqual() {
        Settings.EMOJI_FONT.save(EmojiChoice.OPENMOJI);
        keep(COLOR);
        Fonts.loader = file -> Typeface.SERIF;
        String text = "so good " + SMILE;
        for (Route route : Route.values()) {
            CharSequence first = route.hook.apply(text);
            CharSequence second = route.hook.apply(new SpannableString(text));
            assertNotSame(route.name(), first, second);
            assertEquals(route.name(), first, second);
            assertEquals(route.name(), first.hashCode(), second.hashCode());
            assertNotEquals(route.name(), new SpannableString(text), first);
            assertNotEquals(route.name(), new SpannableString(text).hashCode(), first.hashCode());
            assertSame("laid once is laid: " + route, first, route.hook.apply(first));
        }
    }

    /** A profile's bio, laid out by Compose with its fallback line spacing. */
    @Test
    public void composeTextDrawsInThePack() {
        assertTakesThePack(Route.COMPOSE, "coffee " + SELECTED_HEART + " and maps " + FLAG,
                List.of("7-9", "19-23"), List.of(HEART, FLAG));
    }

    /** The phone's emoji, a pause and settings not read yet leave every route's text alone, unread. */
    @Test
    public void thePhonesEmojiLeaveEveryRouteAlone() {
        keep(COLOR);
        Fonts.loader = file -> {
            throw new AssertionError("read with the phone's emoji chosen");
        };
        String text = "hi " + SMILE;
        for (Route route : Route.values()) assertSame(route.name(), text, route.hook.apply(text));

        Settings.EMOJI_FONT.save(EmojiChoice.TWEMOJI);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        for (Route route : Route.values()) assertSame("paused: " + route, text, route.hook.apply(text));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> {
            for (Route route : Route.values()) assertSame("settings not read yet: " + route, text, route.hook.apply(text));
        });

        Settings.EMOJI_FONT.save(EmojiChoice.PHONE);
        assertEquals("Emoji pack: the phone's emoji. Texts given it: EmojiCompat 0 (emoji drawn 0), text views 0, "
                + "text layout views 0, Litho text 0, rendercore 0, Compose 0", EmojiFonts.reportLine());
    }

    /** A font that throws as it loads leaves every route's text as it came: the phone's emoji, as before, and one toast. */
    @Test
    public void aFontThatThrowsLeavesEveryRouteAlone() {
        Settings.EMOJI_FONT.save(EmojiChoice.OPENMOJI);
        keep(COLOR);
        Fonts.loader = file -> {
            throw new IllegalStateException("a broken font file");
        };
        String text = "hi " + SMILE;
        for (Route route : Route.values()) assertSame(route.name(), text, route.hook.apply(text));
        ShadowLooper.idleMainLooper();
        assertEquals(1, ShadowToast.shownToastCount());
        assertEquals("Emoji pack: OPENMOJI, didn't load, so the phone's emoji show. Texts given it: EmojiCompat 0 "
                + "(emoji drawn 0), text views 0, text layout views 0, Litho text 0, rendercore 0, Compose 0", EmojiFonts.reportLine());

        // An error, not an exception, gets past the font's own catch and still leaves the text.
        EmojiFonts.resetForTests();
        HookStatus.clear();
        Fonts.loader = file -> {
            throw new NoClassDefFoundError("android/graphics/Typeface$Builder");
        };
        for (Route route : Route.values()) assertSame(route.name(), text, route.hook.apply(text));
        List<String> missing = HookStatus.missing(FamilyNames.EMOJI_STYLE);
        for (String hook : List.of("text layout view emoji", "Litho text emoji", "rendercore emoji", "Compose emoji")) {
            assertTrue(missing.toString(), missing.contains("a working '" + hook + "' hook (it threw java.lang.NoClassDefFoundError)"));
        }
    }

    /**
     * Diagnostics names the pack and how many texts each route gave it. The family's counts stop at
     * sixteen labels, first come first kept, and its eight all show.
     */
    @Test
    public void diagnosticsNamesThePackAndCountsEachRoute() {
        Settings.EMOJI_FONT.save(EmojiChoice.OPENMOJI);
        keep(COLOR);
        Fonts.loader = file -> Typeface.SERIF;
        assertEquals("Emoji pack: OPENMOJI, not read yet this run. Texts given it: EmojiCompat 0 (emoji drawn 0), "
                + "text views 0, text layout views 0, Litho text 0, rendercore 0, Compose 0", EmojiFonts.reportLine());

        String text = "hi " + SMILE;
        EmojiFonts.layoutText(text);
        EmojiFonts.layoutText(text);
        EmojiFonts.lithoText(text);
        EmojiFonts.lithoText(text);
        EmojiFonts.lithoText(text);
        EmojiFonts.rendercoreText(text);
        EmojiFonts.composeText(text);
        EmojiFonts.viewText(text);
        EmojiStyle.replaceStrategy(0);
        Paint paint = new Paint();
        paint.setTextSize(40);
        assertTrue(EmojiFonts.drawn(new CompatSpan(), new Canvas(Bitmap.createBitmap(200, 60, Bitmap.Config.ARGB_8888)),
                text, 3, 5, 10f, 0, 45, 60, paint));
        assertEquals("Emoji pack: OPENMOJI, in use. Texts given it: EmojiCompat 1 (emoji drawn 1), text views 1, "
                + "text layout views 2, Litho text 3, rendercore 1, Compose 1", EmojiFonts.reportLine());

        Settings.NOTO_EMOJI.save(true);
        EmojiFonts.resetForTests();
        Settings.EMOJI_FONT.save(EmojiChoice.PHONE);
        EmojiStyle.replaceStrategy(0);
        String line = HookStatus.report().get(0);
        for (String label : List.of(EmojiStyle.CHOSEN, EmojiFonts.DRAWN, EmojiFonts.VIEW_TEXT, EmojiFonts.LAYOUT_TEXT,
                EmojiFonts.LITHO_TEXT, EmojiFonts.RENDERCORE_TEXT, EmojiFonts.COMPOSE_TEXT, EmojiStyle.GOOGLE)) {
            assertTrue(line, line.contains(label + " "));
        }
        assertTrue(line, line.endsWith(EmojiStyle.GOOGLE + " 1"));

        EmojiFonts.installed();
        Settings.EMOJI_FONT.save(EmojiChoice.BLOBMOJI);
        assertTrue(EmojiFonts.reportLine(), EmojiFonts.reportLine().startsWith(
                "Emoji pack: BLOBMOJI, kept this run, shows after a restart. Texts given it: EmojiCompat 1 (emoji drawn 1)"));
    }

    /** Runs [text] through [route] with a pack on and checks it as the app would show it. */
    private static void assertTakesThePack(Route route, String text, List<String> covered, List<String> drawn) {
        Settings.EMOJI_FONT.save(EmojiChoice.OPENMOJI);
        keep(COLOR);
        Fonts.loader = file -> Typeface.SERIF;

        CharSequence laid = route.hook.apply(text);
        assertNotSame("a String is laid in a copy", text, laid);
        assertEquals(text, laid.toString());
        assertEquals("each emoji under the pack's span", covered, ranges(laid));
        for (EmojiFonts.ViewEmoji span : ((Spanned) laid).getSpans(0, laid.length(), EmojiFonts.ViewEmoji.class)) {
            assertSame(Typeface.SERIF, span.font);
        }

        StaticLayout before = route.layout(text);
        StaticLayout after = route.layout(laid);
        assertEquals("the same lines", before.getLineCount(), after.getLineCount());
        for (int line = 0; line < before.getLineCount(); line++) {
            assertEquals("line " + line + " top", before.getLineTop(line), after.getLineTop(line));
            assertEquals("line " + line + " bottom", before.getLineBottom(line), after.getLineBottom(line));
            assertEquals("line " + line + " ascent", before.getLineAscent(line), after.getLineAscent(line));
            assertEquals("line " + line + " descent", before.getLineDescent(line), after.getLineDescent(line));
        }

        Recorder canvas = new Recorder(Bitmap.createBitmap(1200, after.getHeight() + 10, Bitmap.Config.ARGB_8888));
        after.draw(canvas);
        assertEquals("each emoji drawn in the pack, without its selector", drawn, canvas.texts);
        for (Typeface face : canvas.faces) assertSame(Typeface.SERIF, face);

        SpannableString spanned = new SpannableString(text);
        CharSequence copy = route.hook.apply(spanned);
        assertNotSame("a Spannable is laid in a copy, since it may be drawing on another thread", spanned, copy);
        assertEquals(List.of(), ranges(spanned));
        assertEquals(covered, ranges(copy));

        assertEquals(2, HookStatus.count(FamilyNames.EMOJI_STYLE, route.counted));
        assertTrue(EmojiFonts.reportLine(), EmojiFonts.reportLine().endsWith(route.reported));
    }

    /** Each route: its hook, what it counts, how Diagnostics reads after two texts and how its builder lays text out. */
    private enum Route {
        /** fbui's text layout builder: font padding kept, no fallback line spacing. */
        CAPTION(EmojiFonts::layoutText, EmojiFonts.LAYOUT_TEXT,
                "text layout views 2, Litho text 0, rendercore 0, Compose 0", true, false),
        /** Litho's text layout, which lays out through fbui's TextLayoutBuilder with its font padding. */
        COMMENT(EmojiFonts::lithoText, EmojiFonts.LITHO_TEXT,
                "text layout views 0, Litho text 2, rendercore 0, Compose 0", true, false),
        /** rendercore's text measurement, which lays out through the same builder. */
        REPLY(EmojiFonts::rendercoreText, EmojiFonts.RENDERCORE_TEXT,
                "text layout views 0, Litho text 0, rendercore 2, Compose 0", true, false),
        /** Compose's paragraph: no font padding, with fallback line spacing. */
        COMPOSE(EmojiFonts::composeText, EmojiFonts.COMPOSE_TEXT,
                "text layout views 0, Litho text 0, rendercore 0, Compose 2", false, true);

        final UnaryOperator<CharSequence> hook;
        final String counted;
        final String reported;
        final boolean padded;
        final boolean fallbackSpacing;

        Route(UnaryOperator<CharSequence> hook, String counted, String reported, boolean padded, boolean fallbackSpacing) {
            this.hook = hook;
            this.counted = counted;
            this.reported = reported;
            this.padded = padded;
            this.fallbackSpacing = fallbackSpacing;
        }

        StaticLayout layout(CharSequence text) {
            TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            paint.setTextSize(40);
            paint.setColor(Color.BLACK);
            return StaticLayout.Builder.obtain(text, 0, text.length(), paint, 1200)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setIncludePad(padded)
                    .setUseLineSpacingFromFallbacks(fallbackSpacing)
                    .build();
        }
    }

    private static List<String> ranges(CharSequence text) {
        List<String> found = new ArrayList<>();
        if (!(text instanceof Spanned)) return found;
        Spanned spanned = (Spanned) text;
        for (EmojiFonts.ViewEmoji span : spanned.getSpans(0, text.length(), EmojiFonts.ViewEmoji.class)) {
            found.add(spanned.getSpanStart(span) + "-" + spanned.getSpanEnd(span));
        }
        return found;
    }

    private static void keep(byte[] bytes) {
        File kept = EmojiFontsForTests.kept();
        if (!kept.getParentFile().mkdirs() && !kept.getParentFile().isDirectory()) throw new AssertionError("no folder");
        try {
            Files.write(kept.toPath(), bytes);
        } catch (IOException failure) {
            throw new AssertionError(failure);
        }
    }

    /** A canvas that notes each text drawn as a String, which is how the pack's emoji draw, and its typeface. */
    private static final class Recorder extends Canvas {
        final List<String> texts = new ArrayList<>();
        final List<Typeface> faces = new ArrayList<>();

        Recorder(Bitmap page) {
            super(page);
        }

        @Override
        public void drawText(String text, float x, float y, Paint paint) {
            texts.add(text);
            faces.add(paint.getTypeface());
            super.drawText(text, x, y, paint);
        }
    }

    /** EmojiCompat's span, 40 wide. */
    private static final class CompatSpan extends ReplacementSpan {
        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt metrics) {
            return 40;
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint paint) {
            throw new AssertionError("the span drew its own");
        }
    }
}
