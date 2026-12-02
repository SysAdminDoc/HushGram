/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.Rect;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.Size;

import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.LongSupplier;

import app.hushgram.extension.instagram.misc.HeaderPicture;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Heart picture (#937): a picture or GIF of your own pops up in place of the double tap heart.
 *
 * <p>The picked file is kept byte for byte in Instagram's files, so a GIF keeps every frame, as long
 * as it's at most {@link #MAX_MEGABYTES} and Android decodes it as a picture. It's decoded once, off
 * the main thread and at most {@link #DECODE_PX} on its longer side: an animated one as an
 * {@link AnimatedImageDrawable}, a still one as a bitmap.
 *
 * <p>Instagram's heart is a keyframes drawable that other animations in the app are drawn with too,
 * so the patch hands each heart the like factory builds to {@link #made}, and only those are
 * covered. {@link LikeHeartGrowth} tells this class when one starts playing ({@link #played}) and
 * wraps its draw: {@link #cover} draws the picture in the heart's place, popping in and fading out
 * over {@link #SHOW_MS} from the double tap, and clips the heart's own drawing away, and
 * {@link #uncover} gives the canvas back. The plain heart isn't drawn that way at all, so while a
 * picture is ready and no animation is picked, {@link LikeAnimation} sets the heart up with a Rings
 * animation for the picture to cover. A picked animation stays picked, under the picture.
 *
 * <p>All of it fails open: with the switch off, nothing picked, HushGram paused, the copy missing
 * or not decoded yet, a file that won't decode or anything thrown, the heart is drawn as it was.
 */
public final class LikePicture {
    /** The largest file taken. A GIF of a few seconds is well under it. */
    public static final int MAX_MEGABYTES = 8;
    static final long MAX_BYTES = MAX_MEGABYTES * 1024L * 1024L;

    /** The copy, in Instagram's files folder, kept as it came. */
    static final String NAME = "hushgram-like-picture";

    /** The decoded picture's longer side at most, in pixels. The heart is drawn well under it. */
    static final int DECODE_PX = 512;

    /** How long the picture shows from the double tap, how long it pops in for, and how long it fades out over. */
    static final long SHOW_MS = 1_000L;
    static final long POP_MS = 200L;
    static final long FADE_MS = 250L;
    /** How small the picture starts as it pops in, as a share of its size. */
    private static final float POP_FROM = 0.5f;
    /** The overshoot of the pop, as an ease-out-back curve's tension. */
    private static final float OVERSHOOT = 1.70158f;

    static final String COUNT_SHOWN = "double taps that showed the heart picture";
    static final String PLAYED = "heart picture play";
    static final String DRAW = "heart picture draw";
    static final String WARM = "heart picture read";
    static final String MADE = "heart picture mark";

    private static final Object lock = new Object();
    /** The hearts the like factory built, held weakly so a heart that goes is let go. */
    private static final Map<Object, Boolean> hearts = Collections.synchronizedMap(new WeakHashMap<>());

    private static LongSupplier clock = SystemClock::uptimeMillis;
    @Nullable
    private static Boolean hookedForTests;

    /** The decoded picture, or null until it's read. */
    @Nullable
    private static volatile Drawable picture;
    /** Goes up each time the picture changes or goes, so a read started before it is let go. */
    private static int generation;
    /** Whether a read is going, and the generation whose read failed, so a broken file isn't read on every tap. */
    private static boolean reading;
    private static int failed = -1;

    /** The heart the picture plays in, and when its double tap was. */
    private static WeakReference<Object> playing = new WeakReference<>(null);
    private static long playedAt = Long.MIN_VALUE / 2;
    /** The canvas {@link #cover} saved and {@link #uncover} gives back, or null when it left the draw alone. */
    @Nullable
    private static Canvas covered;
    private static volatile boolean logged;

    private LikePicture() {
    }

    /** Filled in by the patch: whether {@link #made} and the draw's hooks are in. Unpatched, no. */
    static boolean hooked() {
        Boolean replacement = hookedForTests;
        return replacement != null ? replacement : false;
    }

    /** Injected right before each return of the like factory, with the heart it built. Never throws. */
    public static void made(@Nullable Object heart) {
        try {
            if (heart != null) hearts.put(heart, Boolean.TRUE);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.LIKE_ANIMATION, MADE, failure);
        }
    }

    /** Leaves [heart] alone from now on: the settings list's preview of an animation. */
    static void unmark(@Nullable Object heart) {
        if (heart != null) hearts.remove(heart);
    }

    static boolean marked(@Nullable Object heart) {
        return heart != null && hearts.containsKey(heart);
    }

    /** Whether a picture is picked and plays: the switch is on, HushGram is ready and not paused. */
    public static boolean inUse() {
        return Utils.settingsReady() && Settings.CHANGE_LIKE_ANIMATION.get() && !Settings.LIKE_PICTURE.get().isEmpty();
    }

    /** The decoded picture while it's in use, or null. Starts reading it when it isn't read yet. */
    @Nullable
    static Drawable ready() {
        if (!inUse()) return null;
        Drawable shown = picture;
        if (shown == null) warm();
        return shown;
    }

    /**
     * Starts reading the copy in the background, when a picture is in use and isn't read, being read
     * or turned down already. Cheap enough to call as each heart is set up. Never throws.
     */
    public static void warm() {
        try {
            if (picture != null || !inUse()) return;
            int asked;
            synchronized (lock) {
                if (reading || failed == generation) return;
                reading = true;
                asked = generation;
            }
            Context context = Utils.getContext();
            boolean started = context != null && Utils.runOnBackgroundThread(() -> read(context, asked));
            if (!started) {
                synchronized (lock) {
                    reading = false;
                }
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.LIKE_ANIMATION, WARM, failure);
        }
    }

    /** Reads the copy for generation [asked] and keeps it, unless the picture changed meanwhile. */
    private static void read(Context context, int asked) {
        Drawable decoded = null;
        try {
            File copy = file(context);
            if (copy.isFile()) {
                decoded = decode(copy, DECODE_PX);
            } else {
                Logger.printInfo(() -> "Heart picture: the saved copy is missing, so the heart stays as it was");
            }
        } catch (IOException | RuntimeException | OutOfMemoryError failure) {
            // The class only: a decoder's message can carry the file's details.
            Logger.printInfo(() -> "Heart picture: the saved copy won't decode (" + failure.getClass().getSimpleName()
                    + "), so the heart stays as it was");
        }
        Drawable kept = decoded;
        synchronized (lock) {
            reading = false;
            if (asked != generation) return;
            if (kept == null) {
                failed = asked;
            } else {
                picture = kept;
            }
        }
        if (kept != null) {
            Logger.printInfo(() -> "Heart picture: ready, " + (kept instanceof Animatable ? "animated" : "still") + " "
                    + kept.getIntrinsicWidth() + "x" + kept.getIntrinsicHeight());
        }
    }

    /**
     * [copy] decoded at most [longest] pixels on its longer side, animated when it is. Its bytes are
     * read whole first, as the pick checked them, and an animated picture keeps them to draw from.
     * The chat background (#949) reads its copies this way too.
     */
    public static Drawable decode(File copy, int longest) throws IOException {
        if (copy.length() > MAX_BYTES) throw new IOException("Larger than " + MAX_BYTES + " bytes");
        byte[] bytes = Files.readAllBytes(copy.toPath());
        Drawable decoded = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)), (decoder, info, source) -> {
            // A software bitmap draws on any canvas the heart is drawn on.
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            Size size = info.getSize();
            int[] kept = shrunk(size.getWidth(), size.getHeight(), longest);
            if (kept[0] != size.getWidth() || kept[1] != size.getHeight()) decoder.setTargetSize(kept[0], kept[1]);
        });
        if (decoded.getIntrinsicWidth() == 0 || decoded.getIntrinsicHeight() == 0) throw new IOException("Decoded to nothing");
        return decoded;
    }

    /** A [width] by [height] picture's size at most [longest] on its longer side, never larger, at least one pixel. */
    static int[] shrunk(int width, int height, int longest) {
        float scale = Math.min(1f, longest / (float) Math.max(1, Math.max(width, height)));
        return new int[]{Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale))};
    }

    /** The picture changed or went: what was read is let go, and the next heart reads the copy again. */
    public static void changed() {
        synchronized (lock) {
            generation++;
            failed = -1;
            picture = null;
        }
    }

    /** The copy the heart shows. */
    public static File file(Context context) {
        return new File(context.getFilesDir(), NAME);
    }

    /**
     * Copies [input] to [target] as it came, and closes [input]: at most {@link #MAX_BYTES}, and only
     * when Android decodes it as a picture. It goes to a file beside [target] first and replaces it
     * only once it's whole and [choice] has saved, in one rename, so a refused file, a name that won't
     * save and a copy that can't move in all leave [target] and the name as they were. Reading stops
     * one chunk past the limit, so a stream that never ends is turned down too. Then the heart reads
     * its copy again.
     */
    public static void copy(@Nullable InputStream input, File target, HeaderPicture.Choice choice) throws HeaderPicture.Refused {
        keepAsItCame(input, target, choice);
        changed();
    }

    /**
     * {@link #copy} for a picture other than the heart's, the chat background's (#949): the same checks
     * and the same one rename, and the heart's picture is left as it is.
     */
    public static void keepAsItCame(@Nullable InputStream input, File target, HeaderPicture.Choice choice)
            throws HeaderPicture.Refused {
        if (input == null) throw new HeaderPicture.Refused(HeaderPicture.Refusal.UNREADABLE, "No stream to read");
        File partial = new File(target.getParentFile(), target.getName() + ".part");
        boolean kept = false;
        try {
            byte[] bytes = readAll(input);
            check(bytes);
            try (FileOutputStream output = new FileOutputStream(partial)) {
                output.write(bytes);
            } catch (IOException error) {
                // The class only: a message can carry a path.
                throw new HeaderPicture.Refused(HeaderPicture.Refusal.NOT_SAVED, error.getClass().getSimpleName());
            }
            boolean saved;
            try {
                saved = choice.save();
            } catch (RuntimeException failure) {
                saved = false;
            }
            if (!saved) throw new HeaderPicture.Refused(HeaderPicture.Refusal.NOT_SAVED, "The picture's name couldn't be saved");
            try {
                Files.move(partial.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException | RuntimeException failure) {
                try {
                    choice.undo();
                } catch (RuntimeException ignored) {
                    // The name stays the new one, and the copy the old one. Picking again mends it.
                }
                throw new HeaderPicture.Refused(HeaderPicture.Refusal.NOT_SAVED, failure.getClass().getSimpleName());
            }
            kept = true;
        } finally {
            try {
                input.close();
            } catch (IOException | RuntimeException ignored) {
                // Every byte wanted was read, or the copy was already turned down.
            }
            // A leftover that won't go is written over by the next pick.
            if (!kept) partial.delete();
        }
    }

    /** Every byte of [input], at most {@link #MAX_BYTES}. An empty file isn't a picture. */
    private static byte[] readAll(InputStream input) throws HeaderPicture.Refused {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[64 * 1024];
        long total = 0;
        while (true) {
            int count;
            try {
                count = input.read(buffer);
            } catch (IOException | RuntimeException error) {
                throw new HeaderPicture.Refused(HeaderPicture.Refusal.UNREADABLE, error.getClass().getSimpleName());
            }
            if (count == -1) break;
            total += count;
            if (total > MAX_BYTES) throw new HeaderPicture.Refused(HeaderPicture.Refusal.TOO_LARGE, "Larger than " + MAX_BYTES + " bytes");
            bytes.write(buffer, 0, count);
        }
        if (total == 0) throw new HeaderPicture.Refused(HeaderPicture.Refusal.NOT_A_PICTURE, "Empty file");
        return bytes.toByteArray();
    }

    /** Turns [bytes] down unless Android decodes them as a picture, read at a small size to keep it quick. */
    private static void check(byte[] bytes) throws HeaderPicture.Refused {
        Drawable decoded;
        try {
            decoded = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)), (decoder, info, source) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                Size size = info.getSize();
                int[] small = shrunk(size.getWidth(), size.getHeight(), 64);
                decoder.setTargetSize(small[0], small[1]);
            });
        } catch (IOException | RuntimeException error) {
            // The class only: a decoder's message can carry the source's details.
            throw new HeaderPicture.Refused(HeaderPicture.Refusal.NOT_A_PICTURE, error.getClass().getSimpleName());
        }
        boolean empty = decoded.getIntrinsicWidth() == 0 || decoded.getIntrinsicHeight() == 0;
        if (decoded instanceof BitmapDrawable && ((BitmapDrawable) decoded).getBitmap() != null) {
            ((BitmapDrawable) decoded).getBitmap().recycle();
        }
        if (empty) throw new HeaderPicture.Refused(HeaderPicture.Refusal.NOT_A_PICTURE, "Decoded to nothing");
    }

    /**
     * Told by {@link LikeHeartGrowth#played} when a drawable of the heart's kind starts playing: a
     * heart the factory built plays the picture from now, a GIF from its first frame. Never throws.
     */
    static void played(@Nullable Object heart) {
        try {
            if (!marked(heart)) return;
            Drawable shown = ready();
            if (shown == null) return;
            playing = new WeakReference<>(heart);
            playedAt = clock.getAsLong();
            if (shown instanceof Animatable) {
                ((Animatable) shown).stop();
                ((Animatable) shown).start();
            }
            HookStatus.counted(FamilyNames.LIKE_ANIMATION, COUNT_SHOWN);
            if (!logged) {
                logged = true;
                Logger.printInfo(() -> "Heart picture: played in place of the double tap heart");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.LIKE_ANIMATION, PLAYED, failure);
        }
    }

    /**
     * Run by {@link LikeHeartGrowth#begin} first thing in the heart's draw, inside any growth: for a
     * heart the factory built while the picture is ready, draws the picture in the heart's place while
     * its double tap's moment lasts and clips the heart's own drawing away, the canvas saved for
     * {@link #uncover}. Anything else is left alone. Never throws, and a throw gives the canvas back.
     */
    static void cover(@Nullable Object heart, @Nullable Canvas canvas) {
        covered = null;
        try {
            if (canvas == null || !(heart instanceof Drawable) || !marked(heart)) return;
            Drawable shown = ready();
            if (shown == null) return;
            Drawable drawable = (Drawable) heart;
            canvas.save();
            covered = canvas;
            long age = clock.getAsLong() - playedAt;
            if (playing.get() == heart && age >= 0 && age < SHOW_MS) {
                Rect place = fit(drawable.getBounds(), shown.getIntrinsicWidth(), shown.getIntrinsicHeight());
                shown.setBounds(scaled(place, scaleAt(age)));
                shown.setAlpha(alphaAt(age));
                shown.draw(canvas);
                // The heart's own animation may end first; the picture's moment still needs its frames.
                drawable.invalidateSelf();
            }
            canvas.clipRect(0, 0, 0, 0);
        } catch (Throwable failure) {
            Canvas saved = covered;
            covered = null;
            if (saved != null) {
                try {
                    saved.restore();
                } catch (Throwable ignored) {
                    // Nothing more to give back.
                }
            }
            HookStatus.threw(FamilyNames.LIKE_ANIMATION, DRAW, failure);
        }
    }

    /** Run by {@link LikeHeartGrowth#end} right before the heart's draw returns: gives back what {@link #cover} saved. Never throws. */
    static void uncover() {
        try {
            Canvas canvas = covered;
            covered = null;
            if (canvas != null) canvas.restore();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.LIKE_ANIMATION, DRAW, failure);
        }
    }

    /** The picture's size [age] after the double tap: popping in from small with a little overshoot, then its own. */
    static float scaleAt(long age) {
        if (age >= POP_MS) return 1f;
        if (age <= 0) return POP_FROM;
        float t = age / (float) POP_MS - 1f;
        float eased = 1f + (OVERSHOOT + 1f) * t * t * t + OVERSHOOT * t * t;
        return POP_FROM + (1f - POP_FROM) * eased;
    }

    /** How opaque the picture is [age] after the double tap: whole, then fading out over the last {@link #FADE_MS}. */
    static int alphaAt(long age) {
        if (age < 0 || age >= SHOW_MS) return 0;
        long left = SHOW_MS - age;
        if (left >= FADE_MS) return 255;
        return Math.round(255f * left / FADE_MS);
    }

    /** The largest box of a [width] by [height] picture's shape inside [bounds], in its middle; [bounds] when it has no size of its own. */
    static Rect fit(Rect bounds, int width, int height) {
        if (width <= 0 || height <= 0 || bounds.isEmpty()) return new Rect(bounds);
        float scale = Math.min(bounds.width() / (float) width, bounds.height() / (float) height);
        int w = Math.round(width * scale);
        int h = Math.round(height * scale);
        int left = bounds.left + (bounds.width() - w) / 2;
        int top = bounds.top + (bounds.height() - h) / 2;
        return new Rect(left, top, left + w, top + h);
    }

    /** [box] grown or shrunk by [scale] about its middle. */
    private static Rect scaled(Rect box, float scale) {
        if (scale == 1f) return box;
        float cx = box.exactCenterX();
        float cy = box.exactCenterY();
        float halfWidth = box.width() * scale / 2f;
        float halfHeight = box.height() * scale / 2f;
        return new Rect(Math.round(cx - halfWidth), Math.round(cy - halfHeight), Math.round(cx + halfWidth),
                Math.round(cy + halfHeight));
    }

    static void clockForTests(@Nullable LongSupplier replacement) {
        clock = replacement == null ? SystemClock::uptimeMillis : replacement;
    }

    static void hookedForTests(@Nullable Boolean replacement) {
        hookedForTests = replacement;
    }

    /** [shown] stands in for the decoded picture. */
    static void showForTests(@Nullable Drawable shown) {
        picture = shown;
    }

    static void resetForTests() {
        changed();
        synchronized (lock) {
            reading = false;
        }
        hearts.clear();
        clock = SystemClock::uptimeMillis;
        hookedForTests = null;
        playing = new WeakReference<>(null);
        playedAt = Long.MIN_VALUE / 2;
        covered = null;
        logged = false;
    }
}
