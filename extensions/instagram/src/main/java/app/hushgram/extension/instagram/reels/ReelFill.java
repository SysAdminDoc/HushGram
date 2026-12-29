/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.misc.GlassReelsHide;
import app.hushgram.extension.instagram.misc.GlassTabBar;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.stories.StoryButtonsRoom;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for Fill the screen, under Full screen Reels (#288).
 *
 * <p>Instagram decides for each reel whether its video fills the viewer, cut at the sides, or fits
 * inside it with bars above and below. It works out how far the viewer's shape is from the video's,
 * as a percentage, and crops only below thresholds it gets from its server. With the status bar and
 * the navigation bar hidden the viewer is taller, so a 9:16 reel on a 20:9 or 21:9 screen is about
 * 18 to 24 percent off and often lands just past the threshold: black bars on some reels and not
 * others. The patch asks here right after Instagram works the percentage out, and true makes the
 * reel fill the screen.
 *
 * <p>Hiding the comment bar makes the viewer taller the same way, with neither of those switches on:
 * its height goes to the viewer, so on a 1080x2400 screen a 9:16 reel is about 13 percent off and gets
 * a black band above and below (#371). So a reel whose bar is hidden fills too: every reel with the
 * switch for all reels, only reposted ones with the switch for those. Keep the comment bar's space
 * leaves that room empty instead, so the viewer doesn't grow and those reels are left to Instagram.
 *
 * <p>The tab bar's room does the same on the Reels tab (#544): a Reels auto-hide gives the Reels tab's
 * viewer the bar's height, and so does running reels behind the floating glass bar, so on a 1080x2316
 * screen a 9:16 reel there is about 13 percent off and came up low with a wide black band above it,
 * the top bar hidden or not. So the Reels tab's own viewer fills while either is on, and so does a reel
 * opened from a Home post that the floating pill stays on (#1063).
 *
 * <p>On a foldable or a large screen wider than 9:16, such as a 16:10 cover screen, Instagram keeps a
 * reel in a 9:16 column before the crop decision runs, so Fill also answers there ({@link #wide}, #491).
 *
 * <p>Show the whole reel (piko #2183) goes the other way and asks first, before Instagram's early
 * crop for media it lets crop: true makes every reel fit inside the viewer with bars where its shape
 * differs, so nothing is cut at the sides. It doesn't need Full screen Reels and wins over Fill.
 *
 * <p>Stories fill the screen (#436) answers for the story viewer, which lays a story out as a card
 * above the reply bar on a screen taller than 9:16 and over the whole screen on a shorter one.
 *
 * <p>Instagram's newer story viewer lays a story out only once its state has loaded, and for a reel
 * shared to a story that took about a second, so the card and its reply bar showed first (#618). The
 * story binder now asks as it binds ({@link #storyBound}) and lays out the whole screen right away.
 * A story sharing a reel or a feed post ({@link #sharesPost}) then has its frame kept at 9:16 across
 * the screen's width ({@link #storyFrame}), since filling the screen cut its sides off.
 */
public final class ReelFill {
    /**
     * The most a reel is cut to fill the screen, as a percentage of its shape. A 9:16 video on a 21:9
     * screen is just under it, and a square or 4:5 video, which would lose a third or more of its
     * picture, still fits with bars.
     */
    static final float MOST_CROP = 25f;

    /** What a reel cut to fill the screen is counted under. */
    static final String COUNT_FILLED = "reels filled to the screen";

    /** What a reel kept whole inside the screen is counted under. */
    static final String COUNT_FITTED = "reels shown whole";

    /** What a story laid out over the whole screen is counted under. */
    static final String COUNT_STORY = "stories laid out full screen";

    /** What a reel given the whole width of a screen wider than 9:16 is counted under. */
    static final String COUNT_WIDE = "reels laid out full width";

    /** What a story laid out over the whole screen as it binds is counted under. */
    static final String COUNT_STORY_BOUND = "stories laid out as they open";

    /** What a reel or post shared to a story and kept whole is counted under. */
    static final String COUNT_SHARED_REEL = "shared posts kept whole in stories";

    /** The shape Instagram keeps a reel to on a foldable or large screen of another shape. */
    static final float REEL_SHAPE = 9f / 16f;

    /**
     * Whether the story the binder last bound to each of the story viewer's item holders shares a reel or post.
     * Weak, so a holder Instagram lets go of isn't kept.
     */
    static final Map<Object, Boolean> SHARED_REELS = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * The story frames last laid out for a story that shares a reel or post, for a layout that comes from the
     * newer story viewer's state with a holder the binder never saw. Weak, like {@link #SHARED_REELS}.
     */
    static final Map<View, Boolean> SHARED_FRAMES = Collections.synchronizedMap(new WeakHashMap<>());

    /** What a draw a whole story frame held back for its layout is counted under. */
    static final String COUNT_HELD_DRAW = "story draws held for the whole frame";

    /** The least share of its height a whole story frame shrinks to so it fits below the header (#1076). */
    static final float LEAST_SHRINK = 0.75f;

    /** The most draws in a row a whole story frame holds back for its layout. */
    static final int MOST_HELD_DRAWS = 2;

    /** The frames laid out whole, each with what keeps its layout up to each draw. Weak. */
    static final Map<View, Placer> PLACERS = Collections.synchronizedMap(new WeakHashMap<>());

    private static volatile boolean loggedSharedReel;

    private ReelFill() {
    }

    /**
     * Asked first as Instagram decides whether a reel fills the viewer. True when Show the whole reel
     * is on, which makes the decision answer no: the reel fits with bars instead of being cut. False
     * hands the decision on to Fill the screen and Instagram, and so does anything that throws.
     */
    public static boolean fit() {
        try {
            if (!Utils.settingsReady() || !Settings.FIT_REEL_SCREEN.get()) return false;
            HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, COUNT_FITTED);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "reel fit", failure);
            return false;
        }
    }

    /** What a reel's cover and video narrowed to the reel's shape are counted under. */
    static final String COUNT_FITTED_VIDEO = "reel videos kept to their shape";

    /** What {@link #fittedWidth} answers for a view left at the width it has. */
    static final int NO_FIT = -1;

    /**
     * The width each view narrowed by {@link #fitBox} had before, to give back when the view shows a
     * post that fills the width or Show the whole reel goes off. Weak, so a view Instagram lets go of
     * isn't kept.
     */
    static final Map<View, Integer> FITTED_WIDTHS = Collections.synchronizedMap(new WeakHashMap<>());

    private static volatile boolean loggedFittedVideo;

    private static volatile boolean loggedShortenedVideo;

    /**
     * Asked by the reel video binder right before it sets its cover's and video's gravity (#681).
     * True while Show the whole reel is on, or while a view still has a width to get back, so that
     * {@link #fitBox} sees every bind it needs. False leaves the binder as Instagram wrote it, and so
     * does anything that throws.
     */
    public static boolean fitVideo() {
        try {
            return (Utils.settingsReady() && Settings.FIT_REEL_SCREEN.get()) || !FITTED_WIDTHS.isEmpty();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "reel video fit", failure);
            return false;
        }
    }

    /**
     * Handed the reel binder's cover and video once it has sized them, the post's own width and
     * height, and the viewer's width the binder gave the video. Instagram fits a reel only to that
     * width, so a reel narrower than the viewer kept the viewer's whole box and was cut at the top and
     * the bottom. With Show the whole reel on, a view wider than the post at its height is narrowed to
     * the post's shape and the binder's gravity centers it. A view that needs no narrowing, or every
     * view once the switch is off, gets back the width it had.
     *
     * <p>On a phone the binder can also leave a view taller than the post at the viewer's width, even
     * with its crop decision answering fit (#969): the viewer's whole height when the account's fit
     * test is off, or the post's height plus the few percent Instagram adds. The video fills it and
     * the reel is cut at the sides, so with the switch on that view comes down to the post's height at
     * the viewer's width. The binder sets both heights on every bind, so there's none to give back.
     */
    public static void fitBox(View[] views, Integer postWidth, Integer postHeight, int width) {
        try {
            if (views == null) return;
            boolean fit = Utils.settingsReady() && Settings.FIT_REEL_SCREEN.get();
            float shape = shapeOf(postWidth, postHeight);
            boolean narrowed = false;
            int shortenedFrom = NO_FIT;
            for (View view : views) {
                if (view == null) continue;
                ViewGroup.LayoutParams params = view.getLayoutParams();
                if (params == null) continue;
                int target = fit ? fittedWidth(width, params.height, shape) : NO_FIT;
                if (target == NO_FIT) {
                    Integer original = FITTED_WIDTHS.remove(view);
                    if (original != null && original != params.width) {
                        params.width = original;
                        view.setLayoutParams(params);
                    }
                    int height = fit ? fittedHeight(width, params.height, shape) : NO_FIT;
                    if (height != NO_FIT) {
                        shortenedFrom = params.height;
                        params.height = height;
                        view.setLayoutParams(params);
                        narrowed = true;
                    }
                    continue;
                }
                if (!FITTED_WIDTHS.containsKey(view)) FITTED_WIDTHS.put(view, params.width);
                if (params.width != target) {
                    params.width = target;
                    view.setLayoutParams(params);
                }
                narrowed = true;
            }
            if (!narrowed) return;
            HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, COUNT_FITTED_VIDEO);
            if (shortenedFrom != NO_FIT && !loggedShortenedVideo) {
                loggedShortenedVideo = true;
                int from = shortenedFrom;
                Logger.printDebug(() -> "Reel video kept to its shape: " + postWidth + "x" + postHeight + " in a viewer " + width
                        + " wide, its box brought down from " + from + " tall");
            } else if (shortenedFrom == NO_FIT && !loggedFittedVideo) {
                loggedFittedVideo = true;
                Logger.printDebug(() -> "Reel video kept to its shape: " + postWidth + "x" + postHeight + " in a viewer " + width + " wide");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "reel video box", failure);
        }
    }

    /** A post's shape, width over height, or NaN when either size is missing or not above zero. */
    static float shapeOf(Integer width, Integer height) {
        if (width == null || height == null || width <= 0 || height <= 0) return Float.NaN;
        return width / (float) height;
    }

    /**
     * How wide a view of the given height shows a post of the given shape whole: the height times the
     * shape, when that's narrower than the viewer's width. {@link #NO_FIT} when the post fills the
     * width at that height, or there's no width, height or shape to go on.
     */
    static int fittedWidth(int width, int height, float shape) {
        if (width <= 0 || height <= 0 || !(shape > 0f) || Float.isInfinite(shape)) return NO_FIT;
        int fitted = Math.round(height * shape);
        return fitted > 0 && fitted < width ? fitted : NO_FIT;
    }

    /**
     * How tall a view as wide as the viewer shows a post of the given shape whole: the viewer's width
     * over the shape, when that's more than a pixel shorter than the height the view has (Instagram's
     * own fit rounds its way). {@link #NO_FIT} when the post fills the view's height at that width, or
     * there's no width, height or shape to go on.
     */
    static int fittedHeight(int width, int height, float shape) {
        if (width <= 0 || height <= 0 || !(shape > 0f) || Float.isInfinite(shape)) return NO_FIT;
        int fitted = Math.round(width / shape);
        return fitted > 0 && height - fitted > 1 ? fitted : NO_FIT;
    }

    /**
     * Asked as Instagram decides whether a reel fills the viewer, with the viewer's ClipsViewerSource
     * and how far the viewer's shape is from the reel's in percent. True when Full screen Reels and
     * Fill the screen are both on, or this reel's comment bar is hidden, or this is the Reels tab's own
     * viewer or a Home post's reel under the floating pill and it has the tab bar's room ({@link #tabBarRoom}),
     * and the reel would lose no
     * more than {@link #MOST_CROP}, which crops it to fill the screen. False hands the decision back
     * to Instagram, and so does anything that throws.
     */
    public static boolean fill(Object source, float cropPercent) {
        try {
            if (!Utils.settingsReady() || !wanted(source)) return false;
            if (!(cropPercent >= 0f && cropPercent <= MOST_CROP)) return false;
            HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, COUNT_FILLED);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "reel fill", failure);
            return false;
        }
    }

    /**
     * Asked as Instagram lays a reel out on a foldable or a large screen whose shape isn't 9:16 (#491),
     * with the shape of the room the reel has, its width over its height. Instagram then puts the reel
     * in a 9:16 column with empty sides, or a 9:16 box with empty bands on a narrower screen, so the
     * crop decision never sees anything to fill. True when Fill the screen and Full screen Reels are on,
     * Show the whole reel is off and the room is no more than {@link #MOST_CROP} percent off 9:16 either
     * way, which lays the reel out over all of it like on a phone; the crop decision then fills it within
     * the same cap. False keeps Instagram's column, and so does anything that throws. A tablet held
     * sideways is far past the cap and keeps it.
     */
    public static boolean wide(float shape) {
        try {
            if (!Utils.settingsReady() || Settings.FIT_REEL_SCREEN.get()) return false;
            if (!Settings.FILL_REEL_SCREEN.get() || !Settings.FULL_SCREEN_REELS.get()) return false;
            float off = Math.abs(shape - REEL_SHAPE) / REEL_SHAPE * 100f;
            if (!(off <= MOST_CROP)) return false;
            HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, COUNT_WIDE);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "reel width", failure);
            return false;
        }
    }

    /**
     * Asked as Instagram lays a story out (#436). On a screen taller than 9:16 it shows the story as a
     * rounded card with the reply bar below it. True when Stories fill the screen is on, which makes it
     * lay the story out over the whole screen with the reply bar on top, as on a shorter phone. False
     * keeps the card, and so does anything that throws.
     */
    public static boolean story() {
        try {
            if (!Utils.settingsReady() || !Settings.FILL_STORY_SCREEN.get()) return false;
            HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, COUNT_STORY);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "story fill", failure);
            return false;
        }
    }

    /**
     * Asked by Instagram's story binder with the story's stickers that share a post or reel (#618), the
     * list Instagram's own shared-reel check reads, which holds a reshared feed post as well as a
     * reel. Non-zero when the story has one, so a reshared post keeps its whole frame like a shared
     * reel. Zero for an empty list, anything that isn't one, and anything that throws.
     */
    public static int sharesPost(Object stickers) {
        try {
            return stickers instanceof Collection && !((Collection<?>) stickers).isEmpty() ? 1 : 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "story stickers", failure);
            return 0;
        }
    }

    /**
     * Asked first thing as Instagram's story binder binds a story to an item holder (#618), with the
     * holder and whether the story shares a reel or post ({@link #sharesPost}), non-zero for yes.
     * Remembers that for {@link #storyFrame}. Non-zero when Stories fill the screen is on, and the
     * binder then lays the whole screen out right away, before the story's first frame. Instagram's
     * newer story viewer otherwise leaves that to its state, which for a shared reel arrives about a
     * second later, and the card with its reply bar shows until then. Zero leaves the binder as it
     * was, and so does anything that throws.
     */
    public static int storyBound(Object holder, int sharedReel) {
        try {
            if (holder == null) return 0;
            StoryWhole.bound(holder);
            SHARED_REELS.put(holder, sharedReel != 0);
            if (!Utils.settingsReady() || !Settings.FILL_STORY_SCREEN.get()) return 0;
            HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, COUNT_STORY_BOUND);
            return 1;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "story bind", failure);
            return 0;
        }
    }

    /**
     * Asked each time Instagram lays a story out over the whole screen (#618), with the item holder and
     * its story frame, the rounded frame the picture or video fills, and again each time its second
     * layout sizes that frame to the whole room, which comes right after. With Stories fill the screen on
     * and a story that shares a reel or post, the frame goes back to 9:16, as wide as the screen and centered
     * with a band above and below, so its sides aren't cut, or below the story's header when the header
     * reaches past the band above (#1076). A screen wider than 9:16 gets
     * the frame's full height instead. A holder the binder never saw goes by what the frame last
     * showed. Anything else, or anything that throws, leaves Instagram's whole-screen frame.
     */
    public static void storyFrame(Object holder, Object frame) {
        try {
            if (holder == null || !(frame instanceof View)) return;
            if (!Utils.settingsReady() || !Settings.FILL_STORY_SCREEN.get()) return;
            View view = (View) frame;
            boolean whole = StoryWhole.laidOut(holder, view);
            Boolean bound = SHARED_REELS.get(holder);
            if (Boolean.TRUE.equals(bound)) {
                SHARED_FRAMES.put(view, Boolean.TRUE);
            } else if (bound != null) {
                SHARED_FRAMES.remove(view);
            }
            if (!SHARED_FRAMES.containsKey(view)) {
                // A story Show the whole story in its menu fitted keeps its whole frame (#845).
                if (whole) frameWhole(view);
                else forget(view);
                return;
            }
            if (!frameWhole(view)) return;
            HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, COUNT_SHARED_REEL);
            if (!loggedSharedReel) {
                loggedSharedReel = true;
                Logger.printDebug(() -> "Story fill: keeping a shared post's whole frame");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "shared reel frame", failure);
        }
    }

    /**
     * Gives [view], a story frame, a 9:16 shape as wide as the room holding it, centered with a band
     * above and below, or the room's full height on a screen wider than 9:16 ({@link #wholeFrame}). A
     * room not laid out yet, as when a story first binds, goes by the screen, which the viewer takes.
     * Once the room is laid out, a header reaching past the band above moves the frame down below it
     * ({@link #belowHeader}), and the frame keeps that layout up to each draw ({@link Placer}). False
     * when there's no size to go by.
     */
    static boolean frameWhole(View view) {
        FrameLayout.LayoutParams params = wholeParams(view);
        if (params == null) return false;
        view.setLayoutParams(params);
        place(view);
        return true;
    }

    /** The layout {@link #frameWhole} gives [view] right now, or null when there's no size to go by. */
    @Nullable
    static FrameLayout.LayoutParams wholeParams(View view) {
        View room = view.getParent() instanceof View ? (View) view.getParent() : null;
        int roomWidth = room == null ? 0 : room.getWidth();
        int roomHeight = room == null ? 0 : room.getHeight();
        boolean laidOut = roomWidth > 0 && roomHeight > 0;
        if (!laidOut) {
            DisplayMetrics screen = view.getResources().getDisplayMetrics();
            roomWidth = screen.widthPixels;
            roomHeight = screen.heightPixels;
        }
        if (roomWidth <= 0 || roomHeight <= 0) return null;
        int[] size = wholeFrame(roomWidth, roomHeight);
        if (laidOut && size[1] != ViewGroup.LayoutParams.MATCH_PARENT) {
            FrameLayout.LayoutParams below = belowHeader(view, room, roomHeight, size[1]);
            if (below != null) return below;
        }
        return new FrameLayout.LayoutParams(size[0], size[1], Gravity.CENTER);
    }

    /**
     * A layout that puts [frame], [height] tall and centered in its laid-out [room], below the story's
     * header when the header reaches past the band above it (#1076). The frame keeps above the reply
     * box when it shows and above the system's bars at the bottom; with three-button navigation the
     * room loses the button bar's height, so the band above is too short for the header, and the frame
     * then shrinks to fit between them, keeping 9:16 and at least {@link #LEAST_SHRINK} of its height.
     * A centered frame clear of the header that runs over the reply box or the bars moves up to end over
     * them, as far as the header lets it, and shrinks the same way past that.
     * Null keeps it centered: clear of the header and of what's below, or no room to move into.
     */
    @Nullable
    private static FrameLayout.LayoutParams belowHeader(View frame, View room, int roomHeight, int height) {
        int header = StoryButtonsRoom.headerBottomIn(room, frame);
        int padTop = room.getPaddingTop();
        int centered = padTop + (roomHeight - padTop - room.getPaddingBottom() - height) / 2;
        int bottom = Math.min(roomHeight - room.getPaddingBottom(),
                Math.min(StoryButtonsRoom.footerTopIn(room, frame), roomHeight - StoryButtonsRoom.barsOver(room)));
        // A centered story clear of the header can still run over the reply box or the button bar below it, as on a
        // page that runs behind three-button navigation with its reply row padded for it: it moves up to end over
        // them, and below the header still (#1076).
        if (header <= centered && centered + height <= bottom) return null;
        int ceiling = Math.max(padTop, header);
        int width = ViewGroup.LayoutParams.MATCH_PARENT;
        int top = Math.max(ceiling, Math.min(centered, bottom - height));
        if (top + height > bottom) {
            int fits = bottom - ceiling;
            if (fits >= height * LEAST_SHRINK) {
                width = Math.round(fits * REEL_SHAPE);
                height = fits;
            } else {
                top = bottom - height;
                if (top <= centered) return null;
            }
        }
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        params.topMargin = top - padTop;
        return params;
    }

    /**
     * Whether [frame] still shows its story whole: Stories fill the screen is on, and Show the whole
     * story fitted it or the story bound to its page shares a reel or post, the way {@link #storyFrame}
     * decides.
     */
    static boolean keptWhole(View frame) {
        if (!Utils.settingsReady() || !Settings.FILL_STORY_SCREEN.get()) return false;
        if (StoryWhole.WHOLE.containsKey(frame)) return true;
        Object holder = StoryWhole.FRAMES.get(frame);
        Boolean bound = holder == null ? null : SHARED_REELS.get(holder);
        return bound != null ? bound : SHARED_FRAMES.containsKey(frame);
    }

    /**
     * Whether [card], a story's card, holds a frame still laid out whole ({@link #keptWhole}): Show the whole
     * story or a shared reel or post under Stories fill the screen, which {@link #belowHeader} already keeps
     * clear of the header and the reply box (#1076). Main thread only, as the layouts are.
     */
    public static boolean holdsWholeFrame(View card) {
        if (PLACERS.isEmpty()) return false;
        for (View frame : new ArrayList<>(PLACERS.keySet())) {
            if (frame == null || !keptWhole(frame)) continue;
            for (ViewParent at = frame.getParent(); at instanceof View; at = at.getParent()) {
                if (at == card) return true;
            }
        }
        return false;
    }

    /** Has [view], a frame laid out whole, keep its layout up to each draw. */
    private static void place(View view) {
        Placer placer = PLACERS.get(view);
        if (placer == null) {
            placer = new Placer(view);
            PLACERS.put(view, placer);
            view.addOnAttachStateChangeListener(placer);
        }
        placer.start(view);
    }

    /** Lets go of [view], a frame that no longer shows its story whole. */
    static void forget(View view) {
        Placer placer = PLACERS.remove(view);
        if (placer == null) return;
        placer.stop();
        view.removeOnAttachStateChangeListener(placer);
    }

    /**
     * Keeps a whole story frame's layout up to each draw (#618, #1076). On the window's pre-draw, after
     * layout, a frame whose layout isn't its whole one gets it and the draw waits a pass: Instagram laid
     * the frame out again since {@link #storyFrame}, or the room and header got laid out after it, which
     * moves the frame below the header. No drawn frame then shows the story cut or under the header. It
     * holds back at most {@link #MOST_HELD_DRAWS} draws in a row, then waits for the frame's next layout
     * from {@link #storyFrame} before it looks again, and it lets go once the frame isn't kept whole.
     */
    static final class Placer implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private final WeakReference<View> frame;
        @Nullable
        private ViewTreeObserver tree;
        private int held;

        Placer(View frame) {
            this.frame = new WeakReference<>(frame);
        }

        void start(View view) {
            held = 0;
            if (tree == null && view.isAttachedToWindow()) listen(view);
        }

        private void listen(View view) {
            stop();
            tree = view.getViewTreeObserver();
            tree.addOnPreDrawListener(this);
        }

        void stop() {
            ViewTreeObserver listening = tree;
            tree = null;
            if (listening != null && listening.isAlive()) listening.removeOnPreDrawListener(this);
        }

        @Override
        public void onViewAttachedToWindow(View view) {
            held = 0;
            listen(view);
        }

        @Override
        public void onViewDetachedFromWindow(View view) {
            stop();
        }

        @Override
        public boolean onPreDraw() {
            View view = frame.get();
            try {
                if (view == null) {
                    stop();
                    return true;
                }
                if (!keptWhole(view)) {
                    forget(view);
                    return true;
                }
                FrameLayout.LayoutParams wanted = wholeParams(view);
                if (wanted == null || sameFrame(view.getLayoutParams(), wanted)) {
                    held = 0;
                    return true;
                }
                if (held >= MOST_HELD_DRAWS) {
                    held = 0;
                    stop();
                    return true;
                }
                held++;
                view.setLayoutParams(wanted);
                HookStatus.counted(FamilyNames.FULL_SCREEN_BARS, COUNT_HELD_DRAW);
                return false;
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.FULL_SCREEN_BARS, "whole story frame draw", failure);
                stop();
                return true;
            }
        }
    }

    private static boolean sameFrame(@Nullable ViewGroup.LayoutParams now, FrameLayout.LayoutParams wanted) {
        if (!(now instanceof FrameLayout.LayoutParams)) return false;
        FrameLayout.LayoutParams at = (FrameLayout.LayoutParams) now;
        return at.width == wanted.width && at.height == wanted.height && at.gravity == wanted.gravity
                && at.topMargin == wanted.topMargin && at.bottomMargin == wanted.bottomMargin
                && at.leftMargin == wanted.leftMargin && at.rightMargin == wanted.rightMargin;
    }

    /**
     * The width and height of a 9:16 frame as big as fits [roomWidth] by [roomHeight]: the room's whole
     * width on a taller room, its whole height on a wider one, MATCH_PARENT for the side it fills.
     */

    static int[] wholeFrame(int roomWidth, int roomHeight) {
        if ((long) roomWidth * 16 <= (long) roomHeight * 9) {
            return new int[] {ViewGroup.LayoutParams.MATCH_PARENT, Math.round(roomWidth / REEL_SHAPE)};
        }
        return new int[] {Math.round(roomHeight * REEL_SHAPE), ViewGroup.LayoutParams.MATCH_PARENT};
    }

    private static boolean wanted(Object source) {
        boolean reelsTab = source instanceof Enum && ReelsTopBar.REELS_TAB.contains(((Enum<?>) source).name());
        return (commentBarRoom(source) && (reelsTab || !ReelDeclutter.keepsCommentBarSpace(source)))
                || (Settings.FILL_REEL_SCREEN.get() && Settings.FULL_SCREEN_REELS.get())
                || (tabBarRoom() && (reelsTab || homeReelUnderThePill(source)));
    }

    /**
     * Whether [source] is a Home post's reel the floating pill stays on ({@link HomeReelPill}, #1063). It plays
     * behind the pill down to the window's foot like the Reels tab's own viewer, so it fills the same way, where
     * it came up with a black band under it.
     */
    private static boolean homeReelUnderThePill(Object source) {
        return source instanceof Enum && HomeReelPill.isHomeSource(((Enum<?>) source).name()) && HomeReelPill.pillFloats();
    }

    /**
     * Whether a switch hides the comment bar of a reel opened from [source]. Its room goes to the
     * viewer unless Keep the comment bar's space leaves it empty, which it does everywhere but the
     * Reels tab, whose bar is a component that keeps no room (#523).
     */
    private static boolean commentBarRoom(Object source) {
        return Settings.HIDE_REEL_COMMENT_BAR_EVERYWHERE.get()
                || (Settings.HIDE_REEL_COMMENT_BAR.get() && ReelDeclutter.opensRepost(source));
    }

    /**
     * Whether the Reels tab's viewer gets the tab bar's height: a Reels auto-hide, which slides the bar
     * away (Instagram's own bar or the glass one), or reels run behind the floating glass bar or Instagram's
     * own floating one (#1187).
     */
    static boolean tabBarRoom() {
        GlassReelsHide hide = Settings.GLASS_TAB_BAR_REELS_HIDE.get();
        return (hide != null && hide != GlassReelsHide.NEVER)
                || (Settings.GLASS_TAB_BAR.get() && Settings.GLASS_TAB_BAR_FLOAT.get()
                        && Settings.GLASS_TAB_BAR_REELS_BEHIND.get())
                || GlassTabBar.reelsBehindThePlainBar();
    }
}
