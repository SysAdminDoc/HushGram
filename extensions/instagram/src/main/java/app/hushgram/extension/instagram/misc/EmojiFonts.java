/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.stories.StoryEmoji;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the emoji half of the "Emoji style" patch: Instagram's emoji draw from an emoji pack
 * or an emoji font file chosen in HushGram settings instead of the phone's (#166).
 *
 * <p>Instagram hands its text to EmojiCompat, which swaps each emoji for a span that draws it from
 * the font EmojiCompat loaded. With a pack or file chosen, {@link EmojiStyle} has EmojiCompat swap
 * every emoji, and the patch hands each of those spans to {@link #drawn} where it would draw. That
 * draws the emoji's own characters in the chosen font, fitted to the room EmojiCompat measured, and
 * the span's own drawing is skipped. EmojiCompat never reaches most of Instagram's text, and on a
 * phone with no system app offering its font it never loads at all, so the patch also hands each
 * other kind of text to this class while it's still a CharSequence, before it's measured (#946):
 * text views that extend TextView itself as their text is set ({@link #viewText}), the text layout
 * views captions draw in ({@link #layoutText}), Litho text such as a comment's body
 * ({@link #lithoText}), rendercore text such as a comment's Reply line ({@link #rendercoreText}) and
 * Compose paragraphs such as a profile's bio ({@link #composeText}). A span of this class then draws
 * each emoji in the chosen font with the width the layout measured. Instagram's emoji pictures (the
 * row above the comment box, reactions) take the chosen font through the Font patch's hooks in
 * {@link Fonts}.
 *
 * <p>A pack is downloaded once from its maker's own release and kept only when its size and SHA-256
 * match the ones {@link EmojiChoice} names. A picked file is kept only when it has color emoji. The
 * font is read once per process, so a change shows fully after a restart. Every hook fails open:
 * with the phone's emoji chosen, HushGram paused, the settings not read yet, a file that won't load
 * (one toast says so) or anything thrown, Instagram's emoji draw as before.
 */
public final class EmojiFonts {
    /** The folder in Instagram's own files where the chosen emoji font is kept, and its name there. */
    static final String DIRECTORY = "hushgram-emoji";
    static final String FILE = "emoji";

    /** What's counted for each emoji an EmojiCompat span drew in the chosen font. */
    static final String DRAWN = "EmojiCompat emoji drawn in the chosen pack or file";

    /** What's counted for each text view text given the chosen font over its emoji. */
    static final String VIEW_TEXT = "text view text given the chosen pack or file";

    /** What's counted for each text layout view text (captions) given the chosen font over its emoji. */
    static final String LAYOUT_TEXT = "text layout view text given the chosen pack or file";

    /** What's counted for each Litho text (a comment's body) given the chosen font over its emoji. */
    static final String LITHO_TEXT = "Litho text given the chosen pack or file";

    /** What's counted for each rendercore text (a comment's Reply line) given the chosen font over its emoji. */
    static final String RENDERCORE_TEXT = "rendercore text given the chosen pack or file";

    /** What's counted for each Compose paragraph given the chosen font over its emoji. */
    static final String COMPOSE_TEXT = "Compose text given the chosen pack or file";

    /** What Instagram's EmojiCompat asks a system app's content provider for its emoji font with. */
    static final String LOAD_EMOJI_FONT = "androidx.content.action.LOAD_EMOJI_FONT";

    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 30_000;

    /** Opens a pack's download, checked to be exactly the pack's file. Swapped in tests. */
    interface Opener {
        InputStream open(EmojiChoice choice) throws Exception;
    }

    static final Opener MAKERS = choice -> new Checked(connect(choice.url), choice.bytes, choice.sha256, choice.name());
    static volatile Opener opener = MAKERS;

    private static final Object UNREAD = new Object();
    /** The kept font as read for this process, null when it didn't load, or UNREAD before. */
    private static volatile Object read = UNREAD;
    @Nullable
    private static volatile String mark;
    private static volatile boolean installedNow;

    /** The paint each draw fits its emoji with, one per thread. */
    private static final ThreadLocal<TextPaint> PEN = ThreadLocal.withInitial(TextPaint::new);
    private static final ThreadLocal<Paint.FontMetrics> LINE = ThreadLocal.withInitial(Paint.FontMetrics::new);
    private static final ThreadLocal<Paint.FontMetrics> GLYPH = ThreadLocal.withInitial(Paint.FontMetrics::new);
    /** The paint a text view's emoji measures with, one per thread, apart from the one drawing uses. */
    private static final ThreadLocal<TextPaint> MEASURE = ThreadLocal.withInitial(TextPaint::new);

    private EmojiFonts() {
    }

    /**
     * Injected where EmojiCompat's span is about to draw its emoji from EmojiCompat's own font:
     * [span] is the span and the rest is what its draw was handed, with [paint] the paint it draws
     * with. Draws the emoji in the chosen font and answers true, so the span's own drawing is
     * skipped, or answers false to leave it. Never throws.
     */
    public static boolean drawn(Object span, Canvas canvas, CharSequence text, int start, int end, float x,
                                int top, int y, int bottom, Paint paint) {
        try {
            HookStatus.invoked(FamilyNames.EMOJI_STYLE);
            if (canvas == null || text == null || paint == null || !(span instanceof ReplacementSpan)) return false;
            if (start < 0 || end > text.length() || start >= end) return false;
            Typeface emoji = active();
            if (emoji == null) return false;
            int width = ((ReplacementSpan) span).getSize(paint, text, start, end, null);
            if (!draw(canvas, StoryEmoji.drawn(text, start, end), x, y, width, paint, emoji)) return false;
            HookStatus.counted(FamilyNames.EMOJI_STYLE, DRAWN);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EMOJI_STYLE, "emoji span", failure);
            return false;
        }
    }

    /**
     * Injected first in the setText of Instagram's own text views that extend TextView itself, which
     * EmojiCompat never reaches (#946): answers the text to set, with the chosen font laid over each
     * emoji no span covers yet (EmojiCompat's own spans, Instagram's emoji pictures). A Spannable
     * takes the spans itself, the way EmojiCompat lays its own, and any other text is laid in a
     * copy. This needs no font provider, so it works on phones where EmojiCompat never loads. The
     * text as it came, whenever no pack or file is chosen, HushGram is paused, the settings aren't
     * read yet, the text has no emoji left uncovered or anything throws. Never throws.
     */
    @Nullable
    public static CharSequence viewText(@Nullable CharSequence text) {
        return lay(text, VIEW_TEXT, "text view emoji", true);
    }

    /**
     * Injected where a text layout view's text (a caption on a post or on Home) is handed to the
     * builder that lays it out, before it's measured: answers the text with the chosen font laid over
     * each emoji, so the emoji's width is measured with the layout and the line keeps its height. The
     * spans always go on a copy: these layouts are built off the main thread while the text they came
     * from may be drawing, and a builder that keeps layouts by their text keys them by the copy, which
     * is equal for equal texts. Never throws.
     */
    @Nullable
    public static CharSequence layoutText(@Nullable CharSequence text) {
        return lay(text, LAYOUT_TEXT, "text layout view emoji", false);
    }

    /**
     * Injected first in Litho's text layout (a comment's body in the comments sheet), which hands its
     * text to Facebook's TextLayoutBuilder: answers the text as {@link #layoutText} does, so the
     * builder measures each emoji's width with the line and keys any layout it keeps by the laid
     * text. Never throws.
     */
    @Nullable
    public static CharSequence lithoText(@Nullable CharSequence text) {
        return lay(text, LITHO_TEXT, "Litho text emoji", false);
    }

    /**
     * Injected first in rendercore's text layout (RCTextView, a comment's Reply line among it), which
     * hands its text to the same TextLayoutBuilder: answers the text as {@link #layoutText} does.
     * Never throws.
     */
    @Nullable
    public static CharSequence rendercoreText(@Nullable CharSequence text) {
        return lay(text, RENDERCORE_TEXT, "rendercore emoji", false);
    }

    /**
     * Injected where Compose has built a paragraph's text, before it's measured or laid out: answers
     * the text as {@link #layoutText} does. Compose hands its text to EmojiCompat only once
     * EmojiCompat has loaded its font from a system app, so on phones with no such app, and for text
     * Instagram keeps from EmojiCompat, this is the only way the pack reaches it. Emoji EmojiCompat's
     * own spans cover are left to {@link #drawn}. Never throws.
     */
    @Nullable
    public static CharSequence composeText(@Nullable CharSequence text) {
        return lay(text, COMPOSE_TEXT, "Compose emoji", false);
    }

    /**
     * Lays a {@link ViewEmoji} over each emoji in [text] no span covers yet and counts [counted] once
     * for a text that took one. A Spannable takes the spans itself when [inPlace], and any other text
     * is laid in a copy. [failing] names the hook in Diagnostics when it throws.
     */
    @Nullable
    private static CharSequence lay(@Nullable CharSequence text, String counted, String failing, boolean inPlace) {
        try {
            HookStatus.invoked(FamilyNames.EMOJI_STYLE);
            if (text == null || text.length() == 0) return text;
            Typeface emoji = active();
            if (emoji == null) return text;
            Spanned spans = text instanceof Spanned ? (Spanned) text : null;
            int[] ranges = null;
            int count = 0;
            int length = text.length();
            for (int at = 0; at < length; ) {
                int end = StoryEmoji.emojiEnd(text, at);
                if (end > at) {
                    if (spans == null || spans.getSpans(at, end, ReplacementSpan.class).length == 0) {
                        if (ranges == null) ranges = new int[8];
                        else if (count + 2 > ranges.length) ranges = Arrays.copyOf(ranges, ranges.length * 2);
                        ranges[count++] = at;
                        ranges[count++] = end;
                    }
                    at = end;
                } else {
                    at += Character.charCount(Character.codePointAt(text, at));
                }
            }
            if (count == 0) return text;
            Spannable laid = inPlace && text instanceof Spannable ? (Spannable) text : new SpannableString(text);
            for (int i = 0; i < count; i += 2) {
                laid.setSpan(new ViewEmoji(emoji), ranges[i], ranges[i + 1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            HookStatus.counted(FamilyNames.EMOJI_STYLE, counted);
            return laid;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EMOJI_STYLE, failing, failure);
            return text;
        }
    }

    /**
     * Draws the emoji it covers in the chosen font, at the text's size and color, keeping the line's
     * height. It leaves the emoji variation selector out, as {@link StoryEmoji#drawn} explains, and
     * draws the text as it was when the font has nothing to draw there or anything throws.
     */
    static final class ViewEmoji extends ReplacementSpan {
        final Typeface font;

        ViewEmoji(Typeface font) {
            this.font = font;
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, @Nullable Paint.FontMetricsInt metrics) {
            if (metrics != null) paint.getFontMetricsInt(metrics);
            try {
                TextPaint pen = MEASURE.get();
                pen.set(paint);
                pen.setTypeface(font);
                float advance = pen.measureText(StoryEmoji.drawn(text, start, end));
                if (advance > 0) return (int) Math.ceil(advance);
            } catch (RuntimeException failure) {
                HookStatus.threw(FamilyNames.EMOJI_STYLE, "text view emoji", failure);
            }
            return (int) Math.ceil(paint.measureText(text, start, end));
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint paint) {
            try {
                int width = getSize(paint, text, start, end, null);
                if (EmojiFonts.draw(canvas, StoryEmoji.drawn(text, start, end), x, y, width, paint, font)) return;
            } catch (RuntimeException failure) {
                HookStatus.threw(FamilyNames.EMOJI_STYLE, "text view emoji", failure);
            }
            canvas.drawText(text, start, end, x, y, paint);
        }

        /**
         * Two spans drawing in the same font are equal, so the same text laid twice hashes the same:
         * a layout cache keyed by its text's hash finds the spanned text's layout again.
         */
        @Override
        public boolean equals(Object other) {
            return other instanceof ViewEmoji && ((ViewEmoji) other).font.equals(font);
        }

        @Override
        public int hashCode() {
            return font.hashCode();
        }
    }

    /**
     * Draws [emoji] in [font] within [width] at the line [paint] draws on, as large as fits both
     * that width and the line's height, centered both ways. Answers false when there's nothing to draw.
     */
    static boolean draw(Canvas canvas, String emoji, float x, int y, int width, Paint paint, Typeface font) {
        if (emoji.isEmpty() || width <= 0) return false;
        TextPaint pen = PEN.get();
        pen.set(paint);
        pen.setTypeface(font);
        float advance = pen.measureText(emoji);
        if (!(advance > 0)) return false;
        Paint.FontMetrics line = LINE.get();
        paint.getFontMetrics(line);
        Paint.FontMetrics glyph = GLYPH.get();
        pen.getFontMetrics(glyph);
        float lineHeight = line.descent - line.ascent;
        float glyphHeight = glyph.descent - glyph.ascent;
        float scale = width / advance;
        if (lineHeight > 0 && glyphHeight > 0) scale = Math.min(scale, lineHeight / glyphHeight);
        pen.setTextSize(paint.getTextSize() * scale);
        pen.getFontMetrics(glyph);
        float left = x + (width - pen.measureText(emoji)) / 2;
        float baseline = y + (line.ascent + line.descent) / 2 - (glyph.ascent + glyph.descent) / 2;
        canvas.drawText(emoji, left, baseline, pen);
        return true;
    }

    /** The chosen emoji font, or null with the phone's emoji chosen, the settings not ready or no font that loads. */
    @Nullable
    static Typeface active() {
        if (!Utils.settingsReady() || Settings.EMOJI_FONT.get() == EmojiChoice.PHONE) return null;
        return typeface();
    }

    /**
     * The diagnostic report's line under Emoji style (#946): the pack or file chosen and whether this
     * run draws with it, then how many texts each route handed the chosen font, a route that never
     * ran included, as 0. EmojiCompat's count is its text, and the emoji its spans drew follow it.
     */
    public static String reportLine() {
        try {
            EmojiChoice choice = Settings.EMOJI_FONT.savedValue();
            Object known = read;
            String state;
            if (choice == EmojiChoice.PHONE) state = "the phone's emoji";
            else if (installedNow) state = choice.name() + ", kept this run, shows after a restart";
            else if (known == UNREAD) state = choice.name() + ", not read yet this run";
            else if (known == null) state = choice.name() + ", didn't load, so the phone's emoji show";
            else state = choice.name() + ", in use";
            return "Emoji pack: " + state + ". Texts given it: EmojiCompat " + count(EmojiStyle.CHOSEN)
                    + " (emoji drawn " + count(DRAWN) + "), text views " + count(VIEW_TEXT)
                    + ", text layout views " + count(LAYOUT_TEXT) + ", Litho text " + count(LITHO_TEXT)
                    + ", rendercore " + count(RENDERCORE_TEXT) + ", Compose " + count(COMPOSE_TEXT);
        } catch (Throwable failure) {
            return "Emoji pack: unknown (" + failure.getClass().getSimpleName() + ")";
        }
    }

    private static long count(String what) {
        return HookStatus.count(FamilyNames.EMOJI_STYLE, what);
    }

    /** The mark the kept font was read with, for names Instagram keeps its emoji pictures by, or null. */
    @Nullable
    static String mark() {
        return active() == null ? null : mark;
    }

    /** The kept font, read once per process. A file that won't load answers null and says so once. */
    @Nullable
    private static Typeface typeface() {
        Object known = read;
        if (known != UNREAD) return (Typeface) known;
        synchronized (EmojiFonts.class) {
            if (read != UNREAD) return (Typeface) read;
            Context context = Utils.getContext();
            Typeface loaded = loadKept(context);
            if (loaded == null) Utils.showToastLong(L10n.t("Couldn't load your emoji, so the phone's show."));
            else if (!fontProvider(context)) {
                Logger.printInfo(() -> "Emoji: no system app offers EmojiCompat its emoji font, so EmojiCompat's text keeps "
                        + "the phone's emoji and the chosen emoji draw in Instagram's own text views, text layout views, "
                        + "Litho text, rendercore text and Compose text (EmojiFonts.viewText, layoutText, lithoText, "
                        + "rendercoreText, composeText)");
            } else {
                Logger.printInfo(() -> "Emoji: the chosen emoji draw in EmojiCompat's spans and in Instagram's own text "
                        + "views, text layout views, Litho text, rendercore text and Compose text (EmojiFonts.viewText, "
                        + "layoutText, lithoText, rendercoreText, composeText)");
            }
            read = loaded;
            return loaded;
        }
    }

    @Nullable
    private static Typeface loadKept(@Nullable Context context) {
        if (context == null) return refused("there's no context yet");
        File file = kept(context);
        if (!Fonts.readyForRead(file.getParentFile())) return refused("a change to it is still being written");
        if (!file.isFile()) return refused("no file is kept, as after a settings restore, which leaves it out");
        if (!Fonts.drawsInColor(file)) return refused("it has no color emoji");
        try {
            String seen = Long.toString(file.length(), 36) + "x" + Long.toString(file.lastModified(), 36);
            Typeface loaded = Fonts.load(file);
            if (loaded == null) return refused("Android built no typeface from it");
            mark = seen;
            return loaded;
        } catch (Exception failure) {
            Logger.printInfo(() -> "Emoji: the kept file didn't load", failure);
            return null;
        }
    }

    /** Logs why the kept font wasn't read and answers null, so every way to the phone's emoji leaves a line. */
    @Nullable
    private static Typeface refused(String why) {
        Logger.printInfo(() -> "Emoji: the kept file didn't load: " + why);
        return null;
    }

    /**
     * What keeps a chosen pack or file off Instagram's text on this phone, for the Emoji pack row
     * to say (#946). The phone's own emoji, or no context, answer {@link Hindrance#NONE}.
     */
    public static Hindrance hindrance(@Nullable Context context, EmojiChoice choice) {
        if (context == null || choice == EmojiChoice.PHONE) return Hindrance.NONE;
        if (!kept(context).isFile()) return Hindrance.NOT_KEPT;
        return fontProvider(context) ? Hindrance.NONE : Hindrance.NO_FONT_PROVIDER;
    }

    /** What {@link #hindrance} found. */
    public enum Hindrance {
        NONE,
        /** The choice is saved with no font kept, as after a settings restore: backups leave the file out. */
        NOT_KEPT,
        /** No system app offers EmojiCompat its emoji font, so Instagram's EmojiCompat never loads. */
        NO_FONT_PROVIDER
    }

    /**
     * Whether a system app answers {@link #LOAD_EMOJI_FONT} the way Instagram's EmojiCompat looks for
     * its font: it takes only a provider whose app is a system app, and with none it fails, so no text
     * gets the emoji spans a pack or file draws in. True when the phone can't be asked.
     */
    static boolean fontProvider(@Nullable Context context) {
        if (context == null) return true;
        try {
            List<ResolveInfo> found = context.getPackageManager().queryIntentContentProviders(new Intent(LOAD_EMOJI_FONT), 0);
            if (found == null) return false;
            for (ResolveInfo candidate : found) {
                ProviderInfo provider = candidate == null ? null : candidate.providerInfo;
                if (provider != null && provider.applicationInfo != null
                        && (provider.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) return true;
            }
            return false;
        } catch (Throwable failure) {
            return true;
        }
    }

    /** Where the chosen emoji font is kept. */
    static File kept(Context context) {
        return new File(new File(context.getFilesDir(), DIRECTORY), FILE);
    }

    /**
     * Stages a picked file the way {@link Fonts#prepare} does, if it's a font with color emoji.
     * Answers null otherwise. The caller still owns [input]. Off the main thread.
     */
    @Nullable
    public static Fonts.Prepared prepare(Context context, InputStream input) {
        Fonts.Prepared prepared = Fonts.prepare(input, kept(context).getParentFile());
        if (prepared != null && !Fonts.drawsInColor(prepared.staged())) {
            prepared.close();
            return null;
        }
        return prepared;
    }

    /**
     * Downloads [choice]'s pack and stages it, or answers null when it couldn't be downloaded or
     * isn't exactly the file the pack names. Off the main thread.
     */
    @Nullable
    public static Fonts.Prepared download(Context context, EmojiChoice choice) {
        if (!choice.pack()) return null;
        try (InputStream input = opener.open(choice)) {
            return prepare(context, input);
        } catch (Exception failure) {
            Logger.printInfo(() -> "Emoji: the " + choice + " pack didn't download", failure);
            return null;
        }
    }

    /** Prepares the rollback copy without changing the kept font. Off the main thread. */
    public static boolean prepareInstall(Context context, Fonts.Prepared prepared) {
        return prepared.prepareTarget(kept(context));
    }

    /** Whether [choice]'s font is the one kept now, so choosing it again downloads nothing. */
    public static boolean keeps(Context context, EmojiChoice choice) {
        return choice == Settings.EMOJI_FONT.savedValue() && kept(context).isFile();
    }

    /** A new file was kept: the change shows after a restart, even when the choice reads the same. */
    public static void installed() {
        installedNow = true;
    }

    public static boolean restartPending() {
        return installedNow && Settings.EMOJI_FONT.savedValue() != EmojiChoice.PHONE;
    }

    private static InputStream connect(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        int code = connection.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK) {
            connection.disconnect();
            throw new IOException("HTTP " + code);
        }
        return connection.getInputStream();
    }

    /**
     * Passes a pack's download through, failing the read past [bytes], and at the end unless the
     * size is [bytes] and the SHA-256 is [sha256]. Nothing reads the font until the end passes.
     */
    static final class Checked extends FilterInputStream {
        private final long bytes;
        private final String sha256;
        private final String name;
        private final MessageDigest digest;
        private long total;
        private boolean ended;

        Checked(InputStream input, long bytes, String sha256, String name) throws NoSuchAlgorithmException {
            super(input);
            this.bytes = bytes;
            this.sha256 = sha256;
            this.name = name;
            this.digest = MessageDigest.getInstance("SHA-256");
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value < 0) ended();
            else took(new byte[]{(byte) value}, 0, 1);
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int count = super.read(buffer, offset, length);
            if (count < 0) ended();
            else took(buffer, offset, count);
            return count;
        }

        @Override
        public long skip(long count) throws IOException {
            throw new IOException("A pack is read whole");
        }

        private void took(byte[] buffer, int offset, int count) throws IOException {
            total += count;
            if (total > bytes) throw new IOException("Bigger than the " + name + " pack");
            digest.update(buffer, offset, count);
        }

        private void ended() throws IOException {
            if (ended) return;
            ended = true;
            if (total != bytes || !hex(digest.digest()).equals(sha256)) {
                throw new IOException("Not the " + name + " pack's file");
            }
        }
    }

    static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) out.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return out.toString();
    }

    /** Takes back what this process read, for a test. */
    static void resetForTests() {
        read = UNREAD;
        mark = null;
        installedNow = false;
        opener = MAKERS;
    }
}
