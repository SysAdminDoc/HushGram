/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.LruCache;
import android.util.Rational;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.download.PictureFetch;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Photo and carousel reels in Instagram's picture in picture window for reels (#873).
 *
 * <p>Instagram asks one check whether a reel can go in its small window, both as you leave a reel
 * and when the window's Previous and Next look for the reel to go to. The check's first question is
 * whether the reel is a video, and a photo or a carousel stops it there. The patch hands that answer
 * to {@link #window} with the reel's model, and with the switch on, a photo or a carousel answers
 * yes. The check's other questions still count: an ad stays out, and so does a reel whose shape
 * Android's window can't take.
 *
 * <p>The window itself only plays videos: its content binds Instagram's player to a video layout.
 * The patch hands that bind the layout and the reel at its start ({@link #binding}, {@link #bound}),
 * and for a photo, or a carousel's photo page, the extension answers no reel, which is Instagram's
 * own way past the player, pauses what played, and lays the page's picture over the layout. A
 * carousel gets dots for its pages over whatever shows. A carousel's video page plays: the bind asks
 * {@link #page} which page's video to play, Instagram's own read of a carousel's page.
 *
 * <p>Going from a video reel to a photo, the window kept playing the video's sound under the photo
 * (#1006): Instagram starts the player it had again after the bind. While a picture shows, a video
 * starting is paused once its start is done ({@link #started}), and so is one still playing once the
 * photo's bind is done, and the window's Play plays nothing ({@link ReelsPipButtons}).
 *
 * <p>A photo or a carousel with a song played nothing in the window (#1129). Instagram's Reels viewer
 * plays that song on the reel's own player, under the picture: the reel's video source is the song
 * when its Media isn't a video and has music. So the bind goes on with such a reel ({@link #bound}
 * answers it, with no page, for the source of the whole post), hands the extension its player right
 * before that player gets the source ({@link #bindsPlayer}), and that one player is left playing by
 * the pauses above while its picture shows. A photo with no song stays silent.
 *
 * <p>Instagram's Previous and Next in the window go a reel back or on. The patch has their receiver
 * ask {@link #skip} first, and on a carousel with a page that way, the window turns to it, binding
 * again for a video page, and the reel stays. Past the last page, or before the first, Instagram
 * goes on to the next reel or back to the one before.
 *
 * <p>Instagram shapes the window once, as it opens, to the reel it opens with, and keeps that shape
 * when Previous and Next go to another reel, so a landscape reel after a tall one shows in a tall
 * window. With Previous and next or the photos on, each bind sets the window's shape to its reel's
 * own size, the Media's original width and height, within the widest and tallest Android takes.
 *
 * <p>Every hook runs on the main thread and never throws into Instagram.
 */
public final class ReelsPipStills {
    static final String HOOK = "photos in the reels window";
    /** What a video kept quiet under a photo in the window is counted under (#1006). */
    static final String COUNT_QUIET = "videos paused under a photo in the window";
    /** What a photo's song the window's player plays is counted under (#1129). */
    static final String COUNT_SONG = "photo songs played in the window";

    /** Instagram's {@code media_type} for a photo, a video and a carousel. */
    static final int PHOTO = 1;
    static final int VIDEO = 2;
    static final int CAROUSEL = 8;

    /** The actions of the window's Previous and Next, which Instagram's receiver tells apart. */
    static final String ACTION_NEXT = "instagram.features.clips.pip.ACTION_NEXT";
    static final String ACTION_PREVIOUS = "instagram.features.clips.pip.ACTION_PREVIOUS";

    /** The width a picture is fetched at: a little past a large window's. */
    static final int PICTURE_SIZE = 720;

    /** The widest and the tallest window Android takes: 2.39:1 and 1:2.39. */
    static final Rational WIDEST = new Rational(239, 100);
    static final Rational TALLEST = new Rational(100, 239);

    /** What the window reads from a reel. */
    interface Reels {
        /** The Media of the window's reel. */
        @Nullable
        Object media(Object reel);

        @Nullable
        Integer type(Object media);

        /** A carousel's pages, each a Media. */
        @Nullable
        List<?> pages(Object media);

        /** The address of a page's picture at about [size] across. */
        @Nullable
        String picture(Object media, int size);

        /** A Media's original width. */
        @Nullable
        Integer width(Object media);

        /** A Media's original height. */
        @Nullable
        Integer height(Object media);

        /** Whether a Media carries a song: its music, from a reel's or a photo's metadata, and that music's track. */
        default boolean song(Object media) {
            return false;
        }
    }

    /** What the window does besides drawing, for tests. */
    interface Window {
        @Nullable
        Bitmap fetch(Context context, String url, int size);

        /** Pauses what plays. */
        void pause();

        /** Instagram's bind again, with its own arguments. */
        void bind(Object binder, Object scope, View layout) throws Exception;

        /** Sets the window's shape. */
        void shape(Activity screen, Rational ratio);

        /** Whether [screen] shows as the small window. */
        default boolean inWindow(Activity screen) {
            return screen.isInPictureInPictureMode();
        }
    }

    /** Tests read a model's type through this instead of the patch-written {@link #mediaType}. */
    @Nullable
    static volatile java.util.function.Function<Object, Integer> typesForTests;
    @Nullable
    static volatile Reels reelsForTests;
    @Nullable
    static volatile Window windowForTests;
    /** Where pictures are fetched; tests run them right away. */
    @Nullable
    static volatile Executor workForTests;

    private static final Object LOCK = new Object();
    private static final LruCache<String, Bitmap> PICTURES = new LruCache<>(8);
    @Nullable
    private static ExecutorService fetcher;

    /** The reel the window shows, while it's a photo or a carousel. */
    @Nullable
    private static Shown shown;
    /** Instagram's bind and its first argument, from its last run. */
    @Nullable
    private static WeakReference<Object> binder;
    @Nullable
    private static WeakReference<Object> bindScope;
    /** The carousel page whose video the bind plays next. */
    @Nullable
    private static Integer playPage;
    /** Whether the bind running now gives its player a photo's song, until it hands the player over (#1129). */
    private static boolean songBinding;
    /** The window's player the last bind gave a photo's song (#1129). */
    @Nullable
    private static WeakReference<Object> songPlayer;

    private static final class Shown {
        final WeakReference<View> layout;
        final WeakReference<Object> media;
        final boolean carousel;
        int count;
        int at;
        /** Whether the reel carries a song, which its player plays under its pictures (#1129). */
        volatile boolean song;
        /** Whether a page's picture shows, not a video page. Read by player starts off the main thread. */
        volatile boolean picture;

        Shown(View layout, Object media, boolean carousel, int count) {
            this.layout = new WeakReference<>(layout);
            this.media = new WeakReference<>(media);
            this.carousel = carousel;
            this.count = count;
        }
    }

    private ReelsPipStills() {
    }

    // ---- Hooks ----

    /**
     * In Instagram's check whether a reel can go in the window, right after it asked whether the
     * reel is a video: {@code video} is that answer, non-zero for yes, and {@code model} is the
     * reel's model the check read it from. Answers what the check goes on with, 1 for yes.
     */
    public static int window(int video, Object model) {
        if (video != 0) return video;
        try {
            HookStatus.invoked(FamilyNames.BACKGROUND_PLAY);
            if (!stillsOn()) return 0;
            java.util.function.Function<Object, Integer> types = typesForTests;
            Integer type = types != null ? types.apply(model) : mediaType(model);
            boolean still = type != null && (type == PHOTO || type == CAROUSEL);
            Logger.printDebug(() -> "ReelsPipStills: a reel of type " + type + (still ? " goes in" : " stays out"));
            return still ? 1 : 0;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
            return 0;
        }
    }

    /**
     * At the window's bind, with Instagram's own arguments: the bind, its first argument and the
     * layout. Kept, weakly, so turning to a carousel's video page can bind again.
     */
    public static void binding(Object bind, Object scope, Object layout) {
        try {
            synchronized (LOCK) {
                binder = bind != null ? new WeakReference<>(bind) : null;
                bindScope = scope != null ? new WeakReference<>(scope) : null;
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
        }
    }

    /**
     * At the window's bind, right before it asks whether it has a reel, with its video [layout] and
     * the [reel]. Answers the reel to bind the player to: the reel itself, or null, Instagram's own
     * answer for none, for a photo or a carousel's photo page, whose picture goes over the layout. A
     * photo's reel with a song keeps the reel, whose source is then the song (#1129).
     */
    @Nullable
    public static Object bound(View layout, Object reel) {
        synchronized (LOCK) {
            playPage = null;
            songBinding = false;
            songPlayer = null;
        }
        if (reel == null) return null;
        try {
            boolean stills = stillsOn();
            if (!stills && !ReelsPipButtons.skipButtonsOn()) {
                clear(layout);
                return reel;
            }
            HookStatus.invoked(FamilyNames.BACKGROUND_PLAY);
            Reels reels = reels();
            Object media = reels.media(reel);
            if (media != null) fit(layout, media, reels);
            if (!stills) {
                clear(layout);
                return reel;
            }
            Integer type = media != null ? reels.type(media) : null;
            boolean carousel = type != null && type == CAROUSEL;
            List<?> pages = carousel ? reels.pages(media) : null;
            int count = carousel ? (pages != null ? pages.size() : 0) : 1;
            if (type == null || (type != PHOTO && !carousel) || count == 0) {
                clear(layout);
                return reel;
            }
            Shown now;
            synchronized (LOCK) {
                now = shown;
                if (now == null || now.media.get() != media || now.layout.get() != layout) {
                    now = new Shown(layout, media, carousel, count);
                    shown = now;
                }
                now.count = count;
                if (now.at >= count) now.at = count - 1;
            }
            now.song = reels.song(media);
            Object page = carousel ? pages.get(now.at) : media;
            Integer pageType = carousel ? reels.type(page) : type;
            if (pageType != null && pageType == VIDEO) {
                synchronized (LOCK) {
                    playPage = now.at;
                }
                draw(layout, now, null, reels);
                return reel;
            }
            draw(layout, now, page, reels);
            int at = now.at;
            if (now.song) {
                // The bind hands its player the post's own source, the song, as the Reels viewer plays it (#1129).
                synchronized (LOCK) {
                    songBinding = true;
                }
                // Once Instagram's bind is done: whatever else plays goes quiet under the picture (#1006).
                Utils.runOnMainThread(ReelsPipStills::quietUnderPicture);
                Logger.printDebug(() -> "ReelsPipStills: the window shows page " + at + " of " + count + " with its song");
                return reel;
            }
            pause();
            // Once Instagram's bind is done too: a player that was still getting going missed the pause (#1006).
            Utils.runOnMainThread(ReelsPipStills::quietUnderPicture);
            Logger.printDebug(() -> "ReelsPipStills: the window shows page " + at + " of " + count);
            return null;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
            return reel;
        }
    }

    /**
     * Right after {@link #bound}, with the reel it answered: the carousel page whose video the bind
     * plays, or null for Instagram's own choice.
     */
    @Nullable
    public static Integer page(Object reel) {
        synchronized (LOCK) {
            Integer page = playPage;
            playPage = null;
            return reel != null ? page : null;
        }
    }

    /**
     * In the window's bind, right before it hands [player], Instagram's IgVideoPlayerImpl, the
     * source of the reel {@link #bound} answered. When that's a photo's song, the player is the one
     * left playing while the picture shows (#1129).
     */
    public static void bindsPlayer(Object player) {
        try {
            boolean song;
            synchronized (LOCK) {
                song = songBinding && player != null;
                songBinding = false;
                songPlayer = song ? new WeakReference<>(player) : null;
            }
            if (!song) return;
            HookStatus.counted(FamilyNames.BACKGROUND_PLAY, COUNT_SONG);
            Logger.printInfo(() -> "ReelsPipStills: the window's player plays the photo's song");
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
        }
    }

    /**
     * First thing in the receiver of the window's Previous and Next, with the button's [intent].
     * Answers 1 when the window turned to a carousel's page that way and the receiver is done, or 0
     * for Instagram's own move to another reel.
     */
    public static int skip(Intent intent) {
        try {
            if (intent == null) return 0;
            String action = intent.getAction();
            int step = ACTION_NEXT.equals(action) ? 1 : ACTION_PREVIOUS.equals(action) ? -1 : 0;
            if (step == 0) return 0;
            // The window goes on from the reel it opened with, so the reel behind it is another (#1089).
            ReelsPipExpand.moved();
            if (!stillsOn()) return 0;
            Shown now;
            synchronized (LOCK) {
                now = shown;
            }
            if (now == null || !now.carousel) return 0;
            View layout = now.layout.get();
            Object media = now.media.get();
            if (layout == null || media == null || !layout.isAttachedToWindow()) return 0;
            int to;
            synchronized (LOCK) {
                to = now.at + step;
                if (to < 0 || to >= now.count) return 0;
                now.at = to;
            }
            Logger.printDebug(() -> "ReelsPipStills: the window turns to page " + to);
            Utils.runOnMainThreadNowOrLater(() -> turn(now, layout, media));
            return 1;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
            return 0;
        }
    }

    /**
     * From {@link BackgroundPlay#started}: a video starting while the window shows a photo's picture
     * is the reel before's player, which Instagram's window starts again after its bind, so its sound
     * went on under the photo (#1006). It's paused once its start is done. The player playing the
     * photo's own song plays on (#1129).
     */
    static void started(Object player) {
        try {
            if (player == null || !stillsOn() || !showsPicture() || player == songPlayer()) return;
            Utils.runOnMainThread(() -> quiet(player));
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
        }
    }

    /**
     * Whether the small window shows a photo's picture, or a carousel's photo page, right now: the
     * view it lays the picture over is still in the window, and the screen shows as the window.
     */
    static boolean showsPicture() {
        Shown now;
        synchronized (LOCK) {
            now = shown;
        }
        if (now == null || !now.picture) return false;
        View layout = now.layout.get();
        Activity screen = layout != null && layout.isAttachedToWindow() ? screenOf(layout.getContext()) : null;
        if (screen == null) return false;
        Window window = windowForTests;
        return window != null ? window.inWindow(screen) : screen.isInPictureInPictureMode();
    }

    /**
     * The window's player while it plays a photo's song under the picture (#1129): the one the bind
     * gave the song, while that reel's picture shows in the window. Null otherwise.
     */
    @Nullable
    static Object songPlayer() {
        Shown now;
        Object player;
        synchronized (LOCK) {
            now = shown;
            player = songPlayer != null ? songPlayer.get() : null;
        }
        return player != null && now != null && now.song && showsPicture() ? player : null;
    }

    /** Pauses [player], when a picture still shows and it isn't the picture's song. */
    private static void quiet(Object player) {
        try {
            if (!stillsOn() || !showsPicture() || player == songPlayer() || !BackgroundPlay.playingNow(player)) return;
            // Instagram's own pause, the one the window's Pause uses.
            BackgroundPlay.pauseUnderSettings(player);
            HookStatus.counted(FamilyNames.BACKGROUND_PLAY, COUNT_QUIET);
            Logger.printDebug(() -> "ReelsPipStills: paused a video that started under the window's picture");
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
        }
    }

    /** Pauses what still plays once a photo's bind is done, when its picture still shows. */
    private static void quietUnderPicture() {
        try {
            if (stillsOn() && showsPicture()) pause();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
        }
    }

    /**
     * The Media of the window's reel. Answers null as built: the patch writes its body.
     */
    @Nullable
    public static Object reelMedia(Object reel) {
        return null;
    }

    /** A Media's original width. Answers null as built: the patch writes its body. */
    @Nullable
    public static Integer mediaWidth(Object media) {
        return null;
    }

    /** A Media's original height. Answers null as built: the patch writes its body. */
    @Nullable
    public static Integer mediaHeight(Object media) {
        return null;
    }

    /**
     * The {@code media_type} of the media in a reel's model, read the way Instagram's own video
     * question reads it. Answers null as built: the patch writes its body.
     */
    @Nullable
    public static Integer mediaType(Object model) {
        return null;
    }

    /** Forgets the window's reel, its bind and its pictures, for tests. */
    static void forgetForTests() {
        synchronized (LOCK) {
            shown = null;
            binder = null;
            bindScope = null;
            playPage = null;
            songBinding = false;
            songPlayer = null;
        }
        PICTURES.evictAll();
    }

    static boolean stillsOn() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.REELS_PIP_STILLS.get();
    }

    // ---- The window's shape ----

    /**
     * Shapes the window [layout] is in to the reel's [media]: its own size, or for a carousel
     * without one, its first page's.
     */
    private static void fit(View layout, Object media, Reels reels) {
        Rational ratio = ratio(reels.width(media), reels.height(media));
        if (ratio == null) {
            List<?> pages = reels.pages(media);
            Object first = pages != null && !pages.isEmpty() ? pages.get(0) : null;
            if (first != null) ratio = ratio(reels.width(first), reels.height(first));
        }
        Activity screen = screenOf(layout.getContext());
        if (ratio == null || screen == null) return;
        Rational shape = ratio;
        try {
            Window window = windowForTests;
            if (window != null) window.shape(screen, shape);
            else screen.setPictureInPictureParams(new PictureInPictureParams.Builder().setAspectRatio(shape).build());
            Logger.printDebug(() -> "ReelsPipStills: the window takes the shape " + shape);
        } catch (IllegalArgumentException | IllegalStateException e) {
            Logger.printDebug(() -> "ReelsPipStills: the window keeps its shape, " + e);
        }
    }

    /**
     * The window's shape for a reel [width] across and [height] tall: that, or the widest or the
     * tallest Android takes past them, or null without a size.
     */
    @Nullable
    static Rational ratio(@Nullable Integer width, @Nullable Integer height) {
        if (width == null || height == null || width <= 0 || height <= 0) return null;
        if (width * 100L > height * 239L) return WIDEST;
        if (width * 239L < height * 100L) return TALLEST;
        return new Rational(width, height);
    }

    @Nullable
    private static Activity screenOf(@Nullable Context context) {
        for (int depth = 0; context != null && depth < 8; depth++) {
            if (context instanceof Activity) return (Activity) context;
            context = context instanceof ContextWrapper ? ((ContextWrapper) context).getBaseContext() : null;
        }
        return null;
    }

    // ---- Turning pages ----

    /**
     * Shows the carousel's page [now] is at: its picture, or its video through Instagram's bind. A
     * carousel's song plays on from one picture to the next, and starts again through the bind after
     * a video page (#1129).
     */
    private static void turn(Shown now, View layout, Object media) {
        try {
            Reels reels = reels();
            List<?> pages = reels.pages(media);
            if (pages == null || now.at >= pages.size()) return;
            Object page = pages.get(now.at);
            Integer type = reels.type(page);
            boolean video = type != null && type == VIDEO;
            if (video && bindAgain(layout)) return;
            if (!video && now.song) {
                if (songPlayer() != null) {
                    draw(layout, now, page, reels);
                    return;
                }
                if (bindAgain(layout)) return;
            }
            draw(layout, now, page, reels);
            pause();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
        }
    }

    /** Runs Instagram's bind again, which plays the page {@link #bound} picks. False when it can't. */
    private static boolean bindAgain(View layout) {
        Object bind;
        Object scope;
        synchronized (LOCK) {
            bind = binder != null ? binder.get() : null;
            scope = bindScope != null ? bindScope.get() : null;
        }
        if (bind == null || scope == null) return false;
        try {
            Window window = windowForTests;
            if (window != null) {
                window.bind(bind, scope, layout);
            } else {
                Method invoke = bind.getClass().getMethod("invoke", Object.class, Object.class);
                invoke.invoke(bind, scope, layout);
            }
            return true;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.BACKGROUND_PLAY, HOOK, t);
            return false;
        }
    }

    /** Pauses what plays in the window, the way its Pause does, since a picture shows now. */
    private static void pause() {
        Window window = windowForTests;
        if (window != null) {
            window.pause();
            return;
        }
        pausePlayers();
    }

    /** Pauses each video playing but the picture's own song ({@link #songPlayer}, #1129). */
    static void pausePlayers() {
        Object song = songPlayer();
        for (Object player : BackgroundPlay.recentPlayers()) {
            if (player != song && BackgroundPlay.playingNow(player)) BackgroundPlay.pauseUnderSettings(player);
        }
    }

    // ---- Drawing ----

    /** Lays [page]'s picture over [layout], or nothing for a video page, and the dots of a carousel. */
    private static void draw(View layout, Shown now, @Nullable Object page, Reels reels) {
        now.picture = page != null;
        if (!(layout instanceof ViewGroup)) return;
        Slides slides = slides((ViewGroup) layout, true);
        if (slides == null) return;
        slides.setVisibility(View.VISIBLE);
        slides.bringToFront();
        slides.dots.show(now.carousel ? now.count : 0, now.at);
        if (page == null) {
            slides.want = null;
            slides.picture.setImageDrawable(null);
            slides.picture.setVisibility(View.GONE);
            return;
        }
        slides.picture.setVisibility(View.VISIBLE);
        String url = reels.picture(page, PICTURE_SIZE);
        slides.want = url;
        Bitmap cached = url != null ? PICTURES.get(url) : null;
        slides.picture.setImageBitmap(cached);
        if (url != null && cached == null) fetch(slides, url);
        // The next page, fetched ahead so it's there when Next turns to it.
        if (now.carousel && now.at + 1 < now.count) {
            Object media = now.media.get();
            List<?> pages = media != null ? reels.pages(media) : null;
            String next = pages != null && now.at + 1 < pages.size() ? reels.picture(pages.get(now.at + 1), PICTURE_SIZE) : null;
            if (next != null && PICTURES.get(next) == null) fetch(null, next);
        }
    }

    /** Takes the pictures off [layout], for a video reel or with the switch off. */
    private static void clear(View layout) {
        synchronized (LOCK) {
            if (shown != null && shown.layout.get() == layout) shown = null;
        }
        if (!(layout instanceof ViewGroup)) return;
        Slides slides = slides((ViewGroup) layout, false);
        if (slides == null) return;
        slides.want = null;
        slides.picture.setImageDrawable(null);
        slides.setVisibility(View.GONE);
    }

    /** Fetches [url] off the main thread, and shows it in [slides] if they still want it. */
    private static void fetch(@Nullable Slides slides, String url) {
        Context context = slides != null ? slides.getContext() : Utils.getContext();
        if (context == null) return;
        Runnable work = () -> {
            Window window = windowForTests;
            Bitmap picture = window != null ? window.fetch(context, url, PICTURE_SIZE) : PictureFetch.fetch(context, url, PICTURE_SIZE);
            if (picture == null) return;
            PICTURES.put(url, picture);
            if (slides == null) return;
            Utils.runOnMainThreadNowOrLater(() -> {
                if (url.equals(slides.want)) slides.picture.setImageBitmap(picture);
            });
        };
        Executor tests = workForTests;
        if (tests != null) {
            tests.execute(work);
            return;
        }
        synchronized (LOCK) {
            if (fetcher == null) {
                fetcher = Utils.singleThreadPool("HushGram window pictures");
            }
            fetcher.execute(work);
        }
    }

    @Nullable
    private static Slides slides(ViewGroup layout, boolean make) {
        for (int i = 0; i < layout.getChildCount(); i++) {
            View child = layout.getChildAt(i);
            if (child instanceof Slides) return (Slides) child;
        }
        if (!make) return null;
        Slides slides = new Slides(layout.getContext());
        layout.addView(slides, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return slides;
    }

    private static Reels reels() {
        Reels reels = reelsForTests;
        return reels != null ? reels : INSTAGRAM;
    }

    /** Instagram's reads: the patch-written {@link #reelMedia}, and the bridges the download patches share. */
    private static final Reels INSTAGRAM = new Reels() {
        @Nullable
        @Override
        public Object media(Object reel) {
            return reelMedia(reel);
        }

        @Nullable
        @Override
        public Integer type(Object media) {
            return InstagramMedia.mediaType(media);
        }

        @Nullable
        @Override
        public List<?> pages(Object media) {
            return InstagramMedia.carouselMedia(media);
        }

        @Nullable
        @Override
        public String picture(Object media, int size) {
            Object versions = InstagramMedia.imageVersions(media);
            List<?> candidates = versions != null ? InstagramMedia.imageCandidates(versions) : null;
            if (candidates == null) return null;
            Object best = null;
            int bestWidth = 0;
            for (Object candidate : candidates) {
                if (candidate == null || InstagramMedia.candidateUrl(candidate) == null) continue;
                int width = InstagramMedia.candidateWidth(candidate);
                boolean better = best == null
                        || (width >= size ? bestWidth < size || width < bestWidth : bestWidth < size && width > bestWidth);
                if (better) {
                    best = candidate;
                    bestWidth = width;
                }
            }
            return best != null ? InstagramMedia.candidateUrl(best) : null;
        }

        @Nullable
        @Override
        public Integer width(Object media) {
            return mediaWidth(media);
        }

        @Nullable
        @Override
        public Integer height(Object media) {
            return mediaHeight(media);
        }

        /**
         * The music Instagram makes a still's source from: its {@code clips_metadata}'s, or its
         * {@code music_metadata}'s, with that music's {@code music_asset_info}.
         */
        @Override
        public boolean song(Object media) {
            Object clips = InstagramMedia.clipsMetadata(media);
            Object music = clips != null ? InstagramMedia.clipsMusic(clips) : null;
            if (music == null) {
                Object metadata = InstagramMedia.musicMetadata(media);
                music = metadata != null ? InstagramMedia.metadataMusic(metadata) : null;
            }
            return music != null && InstagramMedia.musicTrack(music) != null;
        }
    };

    /** The pictures and dots over the window's video layout. */
    @SuppressLint("ViewConstructor")
    static final class Slides extends FrameLayout {
        final ImageView picture;
        final Dots dots;
        @Nullable
        String want;

        Slides(Context context) {
            super(context);
            setClickable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            picture = new ImageView(context);
            picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
            picture.setBackgroundColor(Color.BLACK);
            addView(picture, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            dots = new Dots(context);
            float density = context.getResources().getDisplayMetrics().density;
            LayoutParams place = new LayoutParams(LayoutParams.MATCH_PARENT, Math.round(16 * density), android.view.Gravity.BOTTOM);
            place.bottomMargin = Math.round(6 * density);
            addView(dots, place);
            // Over the TextureView the player adds after.
            setTranslationZ(8 * density);
        }
    }

    /** A carousel's dots: one per page, the page showing lit. */
    static final class Dots extends View {
        private final Paint lit = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        int count;
        int at;

        Dots(Context context) {
            super(context);
            lit.setColor(Color.WHITE);
            dim.setColor(Color.argb(140, 255, 255, 255));
            edge.setColor(Color.argb(110, 0, 0, 0));
        }

        void show(int pages, int page) {
            count = pages;
            at = page;
            setVisibility(pages > 1 ? VISIBLE : GONE);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (count < 2) return;
            float density = getResources().getDisplayMetrics().density;
            float radius = 3 * density;
            float gap = 5 * density;
            float width = getWidth();
            float step = Math.min(radius * 2 + gap, (width - 2 * radius) / Math.max(1, count));
            float r = Math.min(radius, step / 2.5f);
            float start = (width - step * (count - 1)) / 2f;
            float y = getHeight() / 2f;
            for (int i = 0; i < count; i++) {
                float x = start + i * step;
                canvas.drawCircle(x, y, r + density, edge);
                canvas.drawCircle(x, y, r, i == at ? lit : dim);
            }
        }
    }
}
