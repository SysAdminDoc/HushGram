/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Predicate;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Save stories with their song (#1112): a photo story with a music sticker, saved from the story
 * editor before it's posted, comes out as a video with the song's clip as its sound.
 *
 * <p>Instagram 460's editor saves such a story as a still picture, with no sound. Only a story
 * with something on it that moves, a moving camera effect or an animated sticker, is rendered to
 * a video instead, still silent. The patch calls {@link #saving} with the editor's composition as
 * the save starts, then {@link #stillSaved} with the still once the gallery save writes it, or
 * {@link #saved} with the video once the render to video does. The composition holds the story's
 * stickers, and a music sticker carries the song: its progressive address, where the clip starts
 * and how long it plays. {@link #saving} reads those, and either end fetches the song through the
 * same checks as every other save (one media request, the kind Download any reel makes for a photo
 * post with music, #71). A still becomes a video the way that photo post does, held for the clip
 * with the clip as its sound; a video gets the clip's AAC frames copied into a copy of it beside
 * its picture, untouched. Either is saved the way any HushGram save is saved.
 *
 * <p>Nothing Instagram posts or sends changes: the editor's own save runs as it always did, and its
 * silent copy stays in the gallery. Whatever goes wrong here only leaves that copy and a line under
 * {@link #SOURCE}. A send from the editor goes through the same render, but only the gallery save's
 * callbacks are hooked, so a send never reaches {@link #stillSaved} or {@link #saved}.
 */
public final class StorySongSave {
    private StorySongSave() {
    }

    /** The source this feature's lines carry in the diagnostic report and the log. */
    static final String SOURCE = "StorySongSave";

    /** How a save went, counted under Download any story with these fixed labels. */
    static final String SONG_FOUND = "story song found";
    static final String SONG_SAVED = "story song saved";
    static final String SONG_FAILED = "story song failed";

    /** A music sticker, and the song it carries. Both keep their names. */
    static final String STICKER = "com.instagram.reels.interactive.Interactive";
    static final String SONG_INFO = "com.instagram.api.schemas.FlattenedMusicInfoIntf";

    /** A song read as a save starts is used only by a save that ends within this long. */
    static final long STALE_MS = 10L * 60L * 1000L;

    /** The most items of one list the composition walk looks through. */
    static final int MAX_ITEMS = 64;

    /** The buffer one video sample is read into, unless the track declares a larger one. */
    private static final int SAMPLE_BUFFER = 2 * 1024 * 1024;

    /** The buffer one AAC frame is read into, unless the track declares a larger one. */
    private static final int SOUND_BUFFER = 64 * 1024;

    private static final String AAC = MediaFormat.MIMETYPE_AUDIO_AAC;

    /** The song the running save found, with when it found it. */
    static final class Pending {
        final MusicVideo.Music music;
        final long atMs;

        Pending(MusicVideo.Music music, long atMs) {
            this.music = music;
            this.atMs = atMs;
        }
    }

    private static final AtomicReference<Pending> PENDING = new AtomicReference<>();

    /** Runs the fetch and the join off the editor's thread. Replaced by a test. */
    static volatile Predicate<Runnable> worker = Utils::runOnBackgroundThread;

    /** Reads a song from a sticker's music in place of the bridges, in a test. Never set on a phone. */
    static volatile Function<Object, MusicVideo.Music> musicForTests;

    /** Whether the switch is on. Paused, it reads off. Never throws. */
    static boolean on() {
        try {
            return Utils.settingsReady() && Settings.STORY_SONG_SAVE.get();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story song switch", t);
            return false;
        }
    }

    // ---------------------------------------------------------------- the hooks

    /**
     * Called with the editor's [composition] at the top of the method that renders it for a save
     * or a send. Reads the song a music sticker carries, for {@link #saved}. Never throws.
     */
    public static void saving(Object composition) {
        try {
            PENDING.set(null);
            if (composition == null || !on()) return;
            MusicVideo.Music music = song(composition);
            if (music == null) {
                log(() -> "the story has no music sticker, so the save stays Instagram's");
                return;
            }
            if (music.url == null) {
                log(() -> "the story's song has no address to fetch, so the save stays Instagram's: " + music);
                return;
            }
            HookStatus.counted(FamilyNames.STORY_DOWNLOAD, SONG_FOUND);
            PENDING.set(new Pending(music, System.currentTimeMillis()));
            log(() -> "the story has " + music + ", waiting for the save");
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story song read", t);
        }
    }

    /**
     * Called with the [path] of the video Instagram saved, at the top of the success callback of
     * the gallery save's render to video, which a photo story with something on it that moves
     * gets. Hands the file and the song to a worker. Never throws.
     */
    public static void saved(String path) {
        try {
            Pending pending = PENDING.getAndSet(null);
            String refusal = refusal(on(), pending, path, System.currentTimeMillis());
            if (refusal != null) {
                // Without a song there's nothing to say: a plain photo saved with the switch on.
                if (pending != null) log(() -> refusal);
                return;
            }
            hand(path, pending.music, false);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story song save", t);
        }
    }

    /**
     * Opens the file Instagram saved at [path] now, so the copy is safe whatever Instagram does
     * with it later, and hands it, a [still] picture or a video, and [music] to a worker. Never throws.
     */
    private static void hand(String path, MusicVideo.Music music, boolean still) {
        InputStream saved = null;
        try {
            Context application = Utils.getContext();
            if (application == null) {
                log(() -> "no context to save with, so the save stays Instagram's");
                return;
            }
            final Context app = application.getApplicationContext() != null ? application.getApplicationContext() : application;
            final InputStream source = open(app, path);
            saved = source;
            if (worker.test(() -> finish(app, source, music, still))) {
                saved = null;
            } else {
                log(() -> "the worker queue is full, so the save stays Instagram's");
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story song save", t);
            log(() -> "the save stays Instagram's: " + t.getClass().getSimpleName());
        } finally {
            close(saved);
        }
    }

    /**
     * Called with whether the gallery save of a still worked, non-zero for yes, and the still's
     * [path], at the top of the two callbacks the editor's gallery save hands a still render: the
     * photo's, and the one for a photo with a camera effect. A photo story with nothing on it that
     * moves is saved as a still, so this, not {@link #saved}, is where its song goes in: the still
     * is opened now, and a worker makes a video of it that plays the sticker's clip. Never throws.
     */
    public static void stillSaved(int saved, String path) {
        try {
            Pending pending = PENDING.getAndSet(null);
            boolean on = on();
            long now = System.currentTimeMillis();
            StillJoin join = stillJoin(on, pending, saved != 0, path, now);
            if (join == null) {
                // Without a song there's nothing to say: a plain photo saved with the switch on.
                if (pending != null) {
                    String why = saved == 0 ? "Instagram couldn't save the picture, so there's nothing to add the song to"
                        : refusal(on, pending, path, now);
                    log(() -> why);
                }
                return;
            }
            hand(join.path, join.music, true);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "story song save", t);
        }
    }

    /** A clip that gives no length plays this long on a still: Instagram's default for a story's song. */
    static final long STILL_DEFAULT_MS = 15_000L;

    /** The longest video a still makes, as long as a story runs. */
    static final long STILL_MAX_MS = 60_000L;

    /** A still Instagram saved, and the clip of the song the video made of it plays. */
    static final class StillJoin {
        final String path;
        final MusicVideo.Music music;

        StillJoin(String path, MusicVideo.Music music) {
            this.path = path;
            this.music = music;
        }
    }

    /**
     * What a still Instagram [saved] at [path] becomes, or null when it stays Instagram's alone:
     * the switch is [on], [pending] is the song the save's start found, and it's [nowMs] now. The
     * video plays the sticker's clip from where it starts for as long as it plays, Instagram's
     * default when it gives no length, and no longer than a story.
     */
    static StillJoin stillJoin(boolean on, Pending pending, boolean saved, String path, long nowMs) {
        if (!saved || refusal(on, pending, path, nowMs) != null) return null;
        MusicVideo.Music music = pending.music;
        long length = music.lengthMs > 0 ? Math.min(music.lengthMs, STILL_MAX_MS) : STILL_DEFAULT_MS;
        return new StillJoin(path, length == music.lengthMs ? music : new MusicVideo.Music(music.url, music.startMs, length));
    }

    /**
     * Why a save that ended with [path] stays Instagram's, or null when it gets the song: the
     * switch is [on], [pending] is the song its start found, and it's [nowMs] now.
     */
    static String refusal(boolean on, Pending pending, String path, long nowMs) {
        if (!on) return "the switch is off, so the save stays Instagram's";
        if (pending == null) return "no song was found as the save started, so it stays Instagram's";
        if (nowMs - pending.atMs > STALE_MS || nowMs < pending.atMs) {
            return "the song was found too long before the save ended, so it stays Instagram's";
        }
        if (path == null || path.isEmpty()) return "Instagram gave no saved file, so the save stays Instagram's";
        return null;
    }

    // ---------------------------------------------------------------- the song

    /**
     * The song a music sticker on [composition] carries, or null when it has none. The answer's url
     * is null when the song has no address a save can fetch.
     */
    static MusicVideo.Music song(Object composition) throws ClassNotFoundException {
        ClassLoader loader = composition.getClass().getClassLoader();
        return songOf(composition, Class.forName(STICKER, false, loader), Class.forName(SONG_INFO, false, loader));
    }

    /** As above, for stickers of the class [sticker] holding songs of the type [info]. */
    static MusicVideo.Music songOf(Object composition, Class<?> sticker, Class<?> info) {
        MusicVideo.Music found = null;
        for (Object music : musicInfos(composition, sticker, info)) {
            MusicVideo.Music read = music(music);
            if (read != null && read.url != null) return read;
            if (found == null) found = read;
        }
        return found;
    }

    /**
     * The [info] values the [sticker]s on [composition] hold, in the order they're met. The
     * composition keeps its stickers in a list, on itself or on an object it holds, so the walk
     * looks in the lists of both and goes no deeper.
     */
    static List<Object> musicInfos(Object composition, Class<?> sticker, Class<?> info) {
        List<Object> found = new ArrayList<>();
        for (Object value : fieldValues(composition)) {
            if (value instanceof Collection) {
                take((Collection<?>) value, sticker, info, found);
            } else if (value != null && !value.getClass().getName().startsWith("java.")) {
                for (Object inner : fieldValues(value)) {
                    if (inner instanceof Collection) take((Collection<?>) inner, sticker, info, found);
                }
            }
        }
        return found;
    }

    private static void take(Collection<?> items, Class<?> sticker, Class<?> info, List<Object> found) {
        int seen = 0;
        for (Object item : items) {
            if (++seen > MAX_ITEMS) break;
            if (!sticker.isInstance(item)) continue;
            for (Field field : fields(item.getClass())) {
                if (!info.isAssignableFrom(field.getType())) continue;
                Object value = read(field, item);
                if (value != null) found.add(value);
            }
        }
    }

    /** The values of [owner]'s own fields and its superclasses', apart from statics and primitives. */
    private static List<Object> fieldValues(Object owner) {
        List<Object> values = new ArrayList<>();
        for (Field field : fields(owner.getClass())) {
            if (field.getType().isPrimitive()) continue;
            Object value = read(field, owner);
            if (value != null) values.add(value);
        }
        return values;
    }

    private static List<Field> fields(Class<?> type) {
        List<Field> fields = new ArrayList<>();
        for (Class<?> at = type; at != null && at != Object.class; at = at.getSuperclass()) {
            for (Field field : at.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())) fields.add(field);
            }
        }
        return fields;
    }

    private static Object read(Field field, Object owner) {
        try {
            field.setAccessible(true);
            return field.get(owner);
        } catch (Throwable t) {
            return null;
        }
    }

    /** The song a sticker's [music] names: its address and the clip. */
    private static MusicVideo.Music music(Object music) {
        Function<Object, MusicVideo.Music> forTests = musicForTests;
        if (forTests != null) return forTests.apply(music);
        String url = address(InstagramMedia.stickerMusicUrl(music));
        if (url == null) url = address(InstagramMedia.stickerMusicFastStartUrl(music));
        Integer start = InstagramMedia.stickerMusicStartMs(music);
        Integer length = InstagramMedia.stickerMusicLengthMs(music);
        return new MusicVideo.Music(url, start == null ? -1 : start, length == null ? -1 : length);
    }

    private static String address(String url) {
        return RenditionPicker.isHttpUrl(url) ? url : null;
    }

    /**
     * [music] with its clip held to a video [videoUs] long, 0 or less when the file doesn't say:
     * a clip longer than the video, or one that gives no length, ends with the video. A shorter
     * clip ends where it ends, as the photo post's video does (#71).
     */
    static MusicVideo.Music fitted(MusicVideo.Music music, long videoUs) {
        if (videoUs <= 0) return music;
        long videoMs = (videoUs + 999L) / 1000L;
        if (music.lengthMs > 0 && music.lengthMs <= videoMs) return music;
        return new MusicVideo.Music(music.url, music.startMs, videoMs);
    }

    // ---------------------------------------------------------------- the save

    /**
     * Builds the video with sound from [rendered], Instagram's file, a [still] picture or a video,
     * and [music], then saves it. Runs on a worker, and never throws.
     */
    private static void finish(Context application, InputStream rendered, MusicVideo.Music music, boolean still) {
        File out = null;
        try {
            out = build(application, rendered, music, still);
            final File file = out;
            MediaSave.start(application, true, (writer, progress) -> {
                try {
                    Downloader.Result published = Downloader.publish(file, "video/mp4", writer, progress);
                    if (published.ok()) HookStatus.counted(FamilyNames.STORY_DOWNLOAD, SONG_SAVED);
                    return published;
                } finally {
                    DashSave.discard(file);
                }
            });
            out = null;
        } catch (Throwable t) {
            HookStatus.counted(FamilyNames.STORY_DOWNLOAD, SONG_FAILED);
            String why = t instanceof Refused ? t.getMessage() : t.getClass().getSimpleName() + ": " + t.getMessage();
            log(() -> "the save stays Instagram's: " + why);
        } finally {
            close(rendered);
            DashSave.discard(out);
        }
    }

    /** Why the song couldn't go in, said in a line of the log. */
    static final class Refused extends IOException {
        Refused(String why) {
            super(why);
        }
    }

    /**
     * The video with sound, a work file the caller discards: from a copy of [rendered], a [still]
     * picture held for [music]'s clip or a video with that clip beside its picture. Throws
     * {@link Refused} with the reason, or whatever failed.
     */
    static File build(Context application, InputStream rendered, MusicVideo.Music music, boolean still) throws IOException {
        File folder = DashSave.workFolder(application);
        if (folder == null) throw new Refused("there's no cache folder to work in");
        File saved = File.createTempFile("story", still ? ".part" : ".mp4", folder);
        File sound = null;
        File out = null;
        boolean done = false;
        try {
            copy(rendered, saved, MediaSave.cap());
            sound = File.createTempFile("song", ".mp4", folder);
            Downloader.Result fetched = DashSave.fetchWork(music.url, Downloader.Kind.AUDIO, sound,
                MediaSave.policyFor(application), MediaSave.cap(), Downloader.SILENT);
            if (!fetched.ok()) throw new Refused("the song could not be fetched: " + fetched);
            out = File.createTempFile("story-song", ".mp4", folder);
            String joined = still ? picture(saved, sound, music, out) : join(saved, sound, music, out);
            log(() -> "joined " + joined);
            done = true;
            return out;
        } finally {
            DashSave.discard(saved);
            DashSave.discard(sound);
            if (!done) DashSave.discard(out);
        }
    }

    /**
     * Writes [out] from the still in [pictureFile], held for as long as [music]'s clip of the AAC
     * track in [soundFile] plays, with that clip as its sound, the way a photo post with music is
     * saved (#71): the picture encoded as H.264 at about a frame a second, the clip's frames copied
     * in as they are. Answers what went in, or throws.
     */
    static String picture(File pictureFile, File soundFile, MusicVideo.Music music, File out) throws IOException {
        Downloader.Result built = MusicVideo.build(FamilyNames.STORY_DOWNLOAD, pictureFile, soundFile, music, out,
            Downloader.SILENT);
        if (!built.ok()) throw new Refused("the picture could not be made a video: " + built);
        return "the picture to " + music + ", " + DashSave.savedFormat(out);
    }

    /** Copies [from] into the work file [into], refusing a file over [cap] or the room there is. */
    private static void copy(InputStream from, File into, long cap) throws IOException {
        long room = DashSave.reserve(into, cap);
        long written = 0;
        try (OutputStream to = new FileOutputStream(into)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = from.read(buffer)) > 0) {
                written += read;
                if (written > room) throw new Refused("Instagram's file is larger than the room there is to copy it");
                to.write(buffer, 0, read);
            }
        }
        if (written == 0) throw new Refused("Instagram's file is empty");
    }

    /**
     * Writes [out] from the picture track of [videoFile], as it is, and the clip of the AAC track
     * in [soundFile] that [music] names, held to the picture's length, in order of time. Answers
     * what went in, or throws.
     */
    static String join(File videoFile, File soundFile, MusicVideo.Music music, File out) throws IOException {
        MediaExtractor picture = null;
        MediaExtractor sound = null;
        MediaMuxer muxer = null;
        boolean started = false;
        Throwable failure = null;
        try {
            picture = new MediaExtractor();
            picture.setDataSource(videoFile.getPath());
            MediaFormat videoFormat = DashSave.selectTrack(picture, "video/");
            if (videoFormat == null) throw new Refused("Instagram's file holds no video track");
            long videoUs = videoFormat.containsKey(MediaFormat.KEY_DURATION) ? videoFormat.getLong(MediaFormat.KEY_DURATION) : -1L;

            sound = new MediaExtractor();
            sound.setDataSource(soundFile.getPath());
            MediaFormat soundFormat = DashSave.selectTrack(sound, "audio/");
            String soundType = soundFormat == null ? null : soundFormat.getString(MediaFormat.KEY_MIME);
            if (!AAC.equals(soundType)) {
                throw new Refused("the song holds " + (soundType == null ? "no sound" : soundType) + ", not AAC");
            }
            MusicVideo.Part part = MusicVideo.part(sound, soundFormat, fitted(music, videoUs), Downloader.SILENT);

            muxer = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                muxer.setOrientationHint(videoFormat.getInteger(MediaFormat.KEY_ROTATION));
            }
            int videoTrack = muxer.addTrack(videoFormat);
            int soundTrack = muxer.addTrack(soundFormat);
            muxer.start();
            started = true;

            ByteBuffer buffer = ByteBuffer.allocate(Math.max(SAMPLE_BUFFER, DashSave.maxInputSize(videoFormat, "video")));
            MusicVideo.Copy clip = new MusicVideo.Copy(sound, part,
                Math.max(SOUND_BUFFER, DashSave.maxInputSize(soundFormat, "audio")));
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int frames = 0;
            while (picture.getSampleTrackIndex() >= 0) {
                long time = picture.getSampleTime();
                buffer.clear();
                int size = picture.readSampleData(buffer, 0);
                if (size < 0) break;
                // The song up to this frame goes first, so the two stay in order of time.
                clip.until(Math.max(0L, time), muxer, soundTrack, Downloader.SILENT);
                info.set(0, size, Math.max(0L, time), (picture.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                    ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                muxer.writeSampleData(videoTrack, buffer, info);
                frames++;
                if (!picture.advance()) break;
            }
            if (frames == 0) throw new Refused("Instagram's file has no frame");
            clip.until(Long.MAX_VALUE, muxer, soundTrack, Downloader.SILENT);
            return frames + " video frame(s) beside " + clip.copied + " AAC frame(s), " + part;
        } catch (Throwable t) {
            failure = t;
            throw t;
        } finally {
            // Each one is released whatever the one before it did, as the other joins do.
            Throwable closing = failure;
            if (muxer != null) {
                if (started) closing = DashSave.attempt(closing, muxer::stop);
                closing = DashSave.attempt(closing, muxer::release);
            }
            if (picture != null) closing = DashSave.attempt(closing, picture::release);
            if (sound != null) closing = DashSave.attempt(closing, sound::release);
            if (failure == null && closing != null) {
                throw new IOException("the video could not be finished: " + closing.getClass().getSimpleName(), closing);
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    /** Opens the file Instagram saved, a path or an address. */
    private static InputStream open(Context application, String path) throws IOException {
        if (path.startsWith("content:") || path.startsWith("file:")) {
            InputStream stream = application.getContentResolver().openInputStream(Uri.parse(path));
            if (stream == null) throw new IOException("no stream for the saved file");
            return stream;
        }
        return new FileInputStream(path);
    }

    private static void close(InputStream stream) {
        if (stream == null) return;
        try {
            stream.close();
        } catch (Throwable ignored) {
            // A read that already ended has nothing left to give back.
        }
    }

    private static void log(Logger.LogMessage message) {
        Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, message);
    }

    /** Forgets the song a save found, for a test. */
    static void clearForTests() {
        PENDING.set(null);
    }

    /** The song the running save found, or null, for a test. */
    static Pending pendingForTests() {
        return PENDING.get();
    }

    /** Keeps [pending] as the song a save found, for a test, which has no music sticker class to read one from. */
    static void holdForTests(Pending pending) {
        PENDING.set(pending);
    }
}
