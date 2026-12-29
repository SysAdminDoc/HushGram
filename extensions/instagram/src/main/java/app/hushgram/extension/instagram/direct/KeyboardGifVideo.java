/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Movie;
import android.graphics.Paint;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.TypedValue;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;

/**
 * Makes a keyboard's animated GIF into a short MP4 for Keyboard GIFs and stickers in chats (#643).
 * Instagram sends a GIF shared into a chat as a still photo and plays only video in a chat, so a GIF
 * with more than one frame goes in as a video of it, looped to at least {@link #MIN_MS}.
 *
 * <p>A video sent straight into the open chat ({@link #makeFile}) is a file in Instagram's own cache,
 * which its video send reads by path while it uploads; a still sticker or GIF goes the same way as a
 * video of its one picture. {@link #sweepFiles} deletes those a day after they were made.
 *
 * <p>A video for the send screen ({@link #make}) is written into a pending MediaStore item under Movies,
 * which only Instagram can see (no gallery shows a pending item, and Android deletes one left behind after
 * a week), and offered by its address. It can't be a file of Instagram's own: its send screen copies shared
 * media in only from a file another uid owns ("Attempted to retrieve internal file" otherwise), and
 * MediaStore's files belong to the media provider. {@link #forget} deletes it once the send screen has had
 * it, and {@link #sweep} clears any an earlier send left behind before the next one is made.
 *
 * <p>A video has no clear pixels, so a sticker's see-through background is filled with the chat's own
 * background ({@link #fillFor}): a white square around a sticker in a dark chat looked wrong.
 */
final class KeyboardGifVideo {
    static final String MP4 = "video/mp4";
    private static final String AVC = "video/avc";
    /** The name each video starts with, so one left behind is easy to tell. */
    static final String NAME = "hushgram-gif-";
    /** The folder in Instagram's cache the videos sent straight into a chat are made in. */
    static final String FOLDER = "hushgram-keyboard-videos";
    /** How long a video sent straight into a chat is kept for Instagram's upload, retries included. */
    static final long KEEP_MS = 24L * 60 * 60 * 1000;
    static final int FPS = 25;
    /** A GIF shorter than this loops until the video is at least this long. */
    static final int MIN_MS = 3000;
    /** No video runs longer than this; a longer GIF is cut here. */
    static final int MAX_MS = 15000;
    /** The video's longer side is made at least this, so a small sticker isn't a postage stamp. */
    static final int MIN_SIDE = 480;
    /** And at most this. */
    static final int MAX_SIDE = 720;
    /** A GIF bigger than this isn't read in at all and goes as Instagram takes it, a still. */
    private static final int MAX_BYTES = 20 * 1024 * 1024;
    private static final long CODEC_WAIT_US = 10_000;
    private static final long GIVE_UP_MS = 30_000;
    /** The theme attribute Instagram paints its screens with, a chat's included. */
    static final String BACKGROUND_ATTRIBUTE = "igds_color_primary_background";

    private KeyboardGifVideo() {
    }

    /** A video made in Instagram's cache: its file and how long it runs. */
    static final class Made {
        final File file;
        final int lengthMs;

        Made(File file, int lengthMs) {
            this.file = file;
            this.lengthMs = lengthMs;
        }
    }

    /** What a video is drawn from: a GIF's frames, or one picture held for the whole video. */
    interface Frames {
        int width();

        int height();

        /** How long the frames play once, 0 for one picture. */
        int durationMs();

        void draw(Canvas canvas, int atMs, Paint paint);
    }

    /**
     * The address of a pending MediaStore MP4 made from the GIF at [gif], or null when it's a still
     * GIF, too big, or this phone can't make the video (before Android 10, or an encoder that refuses).
     * Never throws. Runs off the main thread.
     */
    @Nullable
    static Uri make(Context context, Uri gif) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null;
        try {
            byte[] bytes = bytesAt(context, gif);
            Frames frames = bytes == null ? null : movieOf(bytes);
            if (frames == null) return null;
            return write(context, frames, fillFor(context));
        } catch (Throwable failure) {
            Logger.printDebug(() -> "Keyboard media: the GIF couldn't be made into a video: " + failure);
            return null;
        }
    }

    /**
     * An MP4 made in Instagram's cache from the picture at [picture]: an animated GIF's frames, or a
     * still GIF, PNG or WebP held for {@link #MIN_MS}. Null when it can't be read, is too big, or this
     * phone can't make the video. Never throws. Runs off the main thread.
     */
    @Nullable
    static Made makeFile(Context context, Uri picture) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null;
        File file = null;
        try {
            byte[] bytes = bytesAt(context, picture);
            if (bytes == null) return null;
            Frames frames = framesOf(bytes);
            if (frames == null) return null;
            int fill = fillFor(context);
            File folder = new File(context.getCacheDir(), FOLDER);
            if (!folder.mkdirs() && !folder.isDirectory()) throw new IOException("no folder for the video");
            sweepFiles(folder, KEEP_MS);
            file = new File(folder, NAME + System.currentTimeMillis() + ".mp4");
            int length = lengthMs(frames.durationMs());
            try (ParcelFileDescriptor out = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE
                    | ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE)) {
                long start = SystemClock.uptimeMillis();
                encode(frames, out.getFileDescriptor(), fill);
                int frameMs = frames.durationMs();
                Logger.printDebug(() -> "Keyboard media: made a " + length + " ms video of a "
                        + (frameMs > 0 ? frameMs + " ms GIF" : "still picture") + " in "
                        + (SystemClock.uptimeMillis() - start) + " ms, clear pixels filled with #"
                        + Integer.toHexString(fill));
            }
            Made made = new Made(file, length);
            file = null;
            return made;
        } catch (Throwable failure) {
            Logger.printDebug(() -> "Keyboard media: the picture couldn't be made into a video: " + failure);
            return null;
        } finally {
            if (file != null && !file.delete() && file.exists()) Logger.printDebug(() -> "Keyboard media: a half made video stayed");
        }
    }

    /** Deletes the videos in [folder] made more than [olderThanMs] ago. Never throws. */
    static void sweepFiles(File folder, long olderThanMs) {
        File[] files = folder.listFiles();
        if (files == null) return;
        long before = System.currentTimeMillis() - olderThanMs;
        int gone = 0;
        for (File file : files) {
            if (file.getName().startsWith(NAME) && file.lastModified() < before && file.delete()) gone++;
        }
        int cleared = gone;
        if (cleared > 0) Logger.printDebug(() -> "Keyboard media: cleared " + cleared + " sent video(s) over a day old");
    }

    /** The bytes at [picture], or null when it can't be opened or is over {@link #MAX_BYTES}. */
    @Nullable
    private static byte[] bytesAt(Context context, Uri picture) throws IOException {
        try (InputStream in = context.getContentResolver().openInputStream(picture)) {
            if (in == null) return null;
            return readAll(in);
        }
    }

    /** [bytes] as a GIF's frames, or as one picture held still, or null when Android can't read them. */
    @Nullable
    static Frames framesOf(byte[] bytes) {
        Frames frames = movieOf(bytes);
        return frames != null ? frames : stillOf(bytes);
    }

    /**
     * The color a video of a picture is filled with behind its clear pixels: the background of the chat it
     * lands in, as [context]'s theme paints it, Instagram's own background color first and then the
     * window's. Where neither is a solid color, black in Dark mode and white otherwise. Never throws.
     */
    static int fillFor(Context context) {
        try {
            Resources.Theme theme = context.getTheme();
            int attr = context.getResources().getIdentifier(BACKGROUND_ATTRIBUTE, "attr", Utils.resourcePackage(context));
            Integer color = attr == 0 ? null : solid(theme, attr);
            if (color == null) color = solid(theme, android.R.attr.windowBackground);
            if (color != null) return color;
        } catch (RuntimeException failure) {
            Logger.printDebug(() -> "Keyboard media: the chat's background wasn't read: " + failure);
        }
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES ? Color.BLACK : Color.WHITE;
    }

    /** The color [attr] has in [theme] when it's a solid one, or null. */
    @Nullable
    private static Integer solid(@Nullable Resources.Theme theme, int attr) {
        TypedValue value = new TypedValue();
        if (theme == null || !theme.resolveAttribute(attr, value, true)) return null;
        if (value.type < TypedValue.TYPE_FIRST_COLOR_INT || value.type > TypedValue.TYPE_LAST_COLOR_INT) return null;
        return Color.alpha(value.data) == 0xFF ? value.data : null;
    }

    /** [bytes] as a GIF's frames when they're a GIF with frames to play, or null for anything else. */
    @SuppressWarnings("deprecation")
    @Nullable
    private static Frames movieOf(byte[] bytes) {
        Movie movie = Movie.decodeByteArray(bytes, 0, bytes.length);
        if (movie == null || movie.duration() <= 0 || movie.width() <= 0 || movie.height() <= 0) return null;
        return new Frames() {
            @Override
            public int width() {
                return movie.width();
            }

            @Override
            public int height() {
                return movie.height();
            }

            @Override
            public int durationMs() {
                return movie.duration();
            }

            @Override
            public void draw(Canvas canvas, int atMs, Paint paint) {
                movie.setTime(atMs % movie.duration());
                movie.draw(canvas, 0f, 0f, paint);
            }
        };
    }

    /** [bytes] as one picture held still, or null when Android can't read them as one. */
    @Nullable
    private static Frames stillOf(byte[] bytes) {
        Bitmap picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        if (picture == null || picture.getWidth() <= 0 || picture.getHeight() <= 0) return null;
        return new Frames() {
            @Override
            public int width() {
                return picture.getWidth();
            }

            @Override
            public int height() {
                return picture.getHeight();
            }

            @Override
            public int durationMs() {
                return 0;
            }

            @Override
            public void draw(Canvas canvas, int atMs, Paint paint) {
                canvas.drawBitmap(picture, 0f, 0f, paint);
            }
        };
    }

    @Nullable
    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] chunk = new byte[64 * 1024];
        int read;
        while ((read = in.read(chunk)) != -1) {
            all.write(chunk, 0, read);
            if (all.size() > MAX_BYTES) return null;
        }
        return all.toByteArray();
    }

    /**
     * Writes [frames] as an MP4 over [fill] into a new pending MediaStore item. Answers its address; deletes it
     * again on a failure.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private static Uri write(Context context, Frames frames, int fill) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        Uri videos = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        sweep(resolver, videos, KeyboardMedia.HOLD_MS);
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, NAME + System.currentTimeMillis() + ".mp4");
        values.put(MediaStore.MediaColumns.MIME_TYPE, MP4);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri item = resolver.insert(videos, values);
        if (item == null) throw new IOException("MediaStore made no item");
        boolean written = false;
        try (ParcelFileDescriptor out = resolver.openFileDescriptor(item, "rw")) {
            if (out == null) throw new IOException("MediaStore gave no file");
            long start = SystemClock.uptimeMillis();
            encode(frames, out.getFileDescriptor(), fill);
            written = true;
            Logger.printDebug(() -> "Keyboard media: made a " + lengthMs(frames.durationMs()) + " ms video of a "
                    + frames.durationMs() + " ms GIF in " + (SystemClock.uptimeMillis() - start) + " ms");
            return item;
        } finally {
            if (!written) forget(context, item);
        }
    }

    /**
     * Deletes the videos earlier sends left pending for longer than [olderThanMs]. {@link #forget} runs on a
     * timer in Instagram's process, so Instagram closed or updated within the hold leaves its video behind.
     * Only this app's own items match. Never throws.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    @SuppressWarnings("deprecation")
    static void sweep(ContentResolver resolver, Uri videos, long olderThanMs) {
        String where = MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ? AND " + MediaStore.MediaColumns.DATE_ADDED + " < ?";
        String[] args = {NAME + "%", Long.toString((System.currentTimeMillis() - olderThanMs) / 1000)};
        try {
            int gone;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bundle query = new Bundle();
                query.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, where);
                query.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args);
                query.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE);
                gone = resolver.delete(videos, query);
            } else {
                gone = resolver.delete(MediaStore.setIncludePending(videos), where, args);
            }
            if (gone > 0) Logger.printDebug(() -> "Keyboard media: cleared " + gone + " GIF video(s) an earlier send left");
        } catch (RuntimeException failure) {
            Logger.printDebug(() -> "Keyboard media: earlier GIF videos couldn't be cleared: " + failure);
        }
    }

    /** Deletes the video at [item]. Never throws. */
    static void forget(Context context, Uri item) {
        try {
            context.getContentResolver().delete(item, null, null);
        } catch (RuntimeException failure) {
            Logger.printDebug(() -> "Keyboard media: the GIF's video was already gone");
        }
    }

    /**
     * How long the video of a GIF that plays for [durationMs] runs: whole loops up to {@link #MIN_MS},
     * never past {@link #MAX_MS}. A still picture, 0, is held for {@link #MIN_MS}.
     */
    static int lengthMs(int durationMs) {
        if (durationMs <= 0) return MIN_MS;
        int loops = Math.max(1, (MIN_MS + durationMs - 1) / durationMs);
        return (int) Math.min(MAX_MS, (long) loops * durationMs);
    }

    /** The video's width and height for a GIF of [width] by [height]: its shape, longer side in range, both multiples of 16. */
    static int[] sizeFor(int width, int height) {
        int longer = Math.max(width, height);
        float scale = longer > MAX_SIDE ? MAX_SIDE / (float) longer : longer < MIN_SIDE ? MIN_SIDE / (float) longer : 1f;
        return new int[]{sixteens(width * scale), sixteens(height * scale)};
    }

    private static int sixteens(float side) {
        return Math.max(16, Math.round(side / 16f) * 16);
    }

    /**
     * Draws a source's frames at the video's size, each over [fill] so a clear pixel takes the chat's
     * background ({@link #fillFor}) and an opaque one stays as it is.
     */
    static final class Painter {
        private final Frames source;
        private final int fill;
        final int width;
        final int height;
        private final Bitmap frame;
        private final Canvas canvas;
        private final Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final int[] pixels;

        Painter(Frames source, int fill) {
            this.source = source;
            this.fill = fill;
            int[] size = sizeFor(source.width(), source.height());
            width = size[0];
            height = size[1];
            frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            canvas = new Canvas(frame);
            canvas.scale(width / (float) source.width(), height / (float) source.height());
            pixels = new int[width * height];
        }

        /** The frame at [atMs] as ARGB pixels, row by row. The same array each time. */
        int[] at(int atMs) {
            canvas.drawColor(fill);
            source.draw(canvas, atMs, smooth);
            frame.getPixels(pixels, 0, width, 0, 0, width, height);
            return pixels;
        }

        void recycle() {
            frame.recycle();
        }
    }

    /** Encodes [source] as H.264 at {@link #FPS} into an MP4 at [out], [fill] behind any clear pixels. */
    private static void encode(Frames source, FileDescriptor out, int fill) throws IOException {
        Painter painter = new Painter(source, fill);
        int width = painter.width;
        int height = painter.height;
        int frames = Math.max(1, lengthMs(source.durationMs()) * FPS / 1000);
        MediaFormat format = MediaFormat.createVideoFormat(AVC, width, height);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        format.setInteger(MediaFormat.KEY_BIT_RATE, Math.max(1_000_000, width * height * 8));
        format.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);

        MediaCodec codec = MediaCodec.createEncoderByType(AVC);
        MediaMuxer muxer = null;
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            muxer = new MediaMuxer(out, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long giveUp = SystemClock.uptimeMillis() + GIVE_UP_MS;
            int track = -1;
            int queued = 0;
            boolean ended = false;
            while (true) {
                if (SystemClock.uptimeMillis() > giveUp) throw new IOException("the encoder took too long");
                if (!ended) {
                    int in = codec.dequeueInputBuffer(CODEC_WAIT_US);
                    if (in >= 0) {
                        long at = queued * 1_000_000L / FPS;
                        if (queued == frames) {
                            codec.queueInputBuffer(in, 0, 0, at, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            ended = true;
                        } else {
                            int[] pixels = painter.at((int) (queued * 1000L / FPS));
                            Image image = codec.getInputImage(in);
                            if (image == null) throw new IOException("the encoder gave no input image");
                            fill(image, pixels, width, height);
                            codec.queueInputBuffer(in, 0, width * height * 3 / 2, at, 0);
                            queued++;
                        }
                    }
                }
                int done = codec.dequeueOutputBuffer(info, CODEC_WAIT_US);
                if (done == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                } else if (done >= 0) {
                    ByteBuffer data = codec.getOutputBuffer(done);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && track >= 0 && data != null) {
                        data.position(info.offset);
                        data.limit(info.offset + info.size);
                        muxer.writeSampleData(track, data, info);
                    }
                    codec.releaseOutputBuffer(done, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
            }
            if (track < 0) throw new IOException("the encoder gave no video");
            muxer.stop();
        } finally {
            try {
                codec.stop();
            } catch (RuntimeException alreadyStopped) {
                // Never started, or stopped by its error.
            }
            codec.release();
            if (muxer != null) {
                try {
                    muxer.release();
                } catch (RuntimeException unfinished) {
                    // A muxer that never started can't stop; the caller deletes what it wrote.
                }
            }
            painter.recycle();
        }
    }

    /** Writes [argb] pixels, [width] by [height], into the encoder's YUV 4:2:0 [image] (BT.601, video range). */
    static void fill(Image image, int[] argb, int width, int height) {
        Image.Plane[] planes = image.getPlanes();
        ByteBuffer y = planes[0].getBuffer();
        ByteBuffer u = planes[1].getBuffer();
        ByteBuffer v = planes[2].getBuffer();
        int yRow = planes[0].getRowStride();
        int yStep = planes[0].getPixelStride();
        int uRow = planes[1].getRowStride();
        int uStep = planes[1].getPixelStride();
        int vRow = planes[2].getRowStride();
        int vStep = planes[2].getPixelStride();
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                int pixel = argb[row * width + col];
                int r = (pixel >> 16) & 0xFF;
                int g = (pixel >> 8) & 0xFF;
                int b = pixel & 0xFF;
                y.put(row * yRow + col * yStep, (byte) (((66 * r + 129 * g + 25 * b + 128) >> 8) + 16));
                if ((row & 1) == 0 && (col & 1) == 0) {
                    int half = (row / 2);
                    int across = (col / 2);
                    u.put(half * uRow + across * uStep, (byte) (((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128));
                    v.put(half * vRow + across * vStep, (byte) (((112 * r - 94 * g - 18 * b + 128) >> 8) + 128));
                }
            }
        }
    }
}
