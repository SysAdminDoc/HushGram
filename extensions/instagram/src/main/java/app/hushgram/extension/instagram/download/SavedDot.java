/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;

/**
 * The Download icon with a small green dot at its top end corner, for something already saved
 * (#792): with Mark what you've saved on, the icon beside a reel, a story's Download button, and
 * the Download icon under a feed post, take it when Skip what's already saved remembers a save of that media
 * ({@link DownloadHistory#remembersAny}). It draws the icon it
 * wraps as it is, tint included, and the dot over it in its own green, so a tint Instagram gives the
 * icon never colors the dot.
 *
 * <p>With the switches on the icon is wrapped whether or not the reel was saved, and the dot is a
 * flag on the wrapper. Instagram composes a reel's column once and keeps it, so an icon picked
 * when the column was made stayed plain for a reel saved while it was on screen, and for every
 * column made before the list of saves had been read (#792). Each wrapper still alive is looked up
 * again when a save is written down or forgotten, the list is cleared, or its first read finishes
 * ({@link #listChanged}), and redraws when its answer changed.
 *
 * <p>With Show progress on the Download icon on, the same wrapper draws a ring around a Download
 * icon (never a grid tile) while a save of its media runs, filling as the save gets on (#792). The
 * running saves are asked as it's drawn ({@link SaveControl#progressOf}), and each wrapper still
 * alive redraws when a save moves on ({@link #savesChanged}). The ring stays inside what the view
 * draws, so a tight spot makes it smaller rather than cut off.
 */
public final class SavedDot extends Drawable implements Drawable.Callback {
    /** The dot's green, and the dark ring around it that keeps it visible over a light video. */
    static final int GREEN = 0xFF2ECC71;
    static final int RING = 0x99000000;

    /** The dot's radius and its ring's width, in dp. */
    static final float RADIUS_DP = 3.5f;
    static final float RING_DP = 1f;

    /** The progress ring's stroke and its gap from the icon, in dp. */
    static final float PROGRESS_STROKE_DP = 2f;
    static final float PROGRESS_GAP_DP = 1.5f;

    final Drawable icon;
    private final float radius;
    private final float ring;
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Whether this is a Download icon, which takes the progress ring, rather than a grid tile. */
    private final boolean rings;
    private final float stroke;
    private final float gap;
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBox = new RectF();
    private final Rect clip = new Rect();
    /** What the ring showed when it was last drawn, NaN for none. Main thread. */
    private float ringShown = Float.NaN;

    /**
     * What a save of this icon's media is kept under: Instagram's id of the media with page 0, then
     * each page of a carousel by its own id and its number counted from 1, the way a save keys them.
     */
    private final String[] ids;
    private final int[] pages;

    /** Whether the dot is drawn. Written under this wrapper's own lock, by {@link #look}. */
    private volatile boolean dotted;

    /** The wrappers made and not yet collected, held weakly, under their own lock. */
    private static final Set<SavedDot> LIVE = Collections.newSetFromMap(new WeakHashMap<>());

    /** Set from when {@link #listChanged} asks for a second look until that look runs. */
    private static final AtomicBoolean LOOKING = new AtomicBoolean();

    /** Set once the wrappers watch the running saves for their rings. */
    private static final AtomicBoolean WATCHING = new AtomicBoolean();

    /** Set from when {@link #savesChanged} asks the rings to redraw until that runs. */
    private static final AtomicBoolean RINGING = new AtomicBoolean();

    private SavedDot(Drawable icon, float density, String[] ids, int[] pages, boolean rings) {
        this.icon = icon;
        this.radius = RADIUS_DP * density;
        this.ring = RING_DP * density;
        this.ids = ids;
        this.pages = pages;
        this.rings = rings;
        this.stroke = PROGRESS_STROKE_DP * density;
        this.gap = PROGRESS_GAP_DP * density;
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        icon.setCallback(this);
    }

    /** Whether the Download icon beside a reel gets the dot: Mark what you've saved on, Skip what's already saved on. */
    static boolean wanted() {
        return Utils.settingsReady() && Settings.DOWNLOAD_SAVED_MARK.get() && Settings.DOWNLOAD_SKIP_SAVED.get();
    }

    /** Whether a Download icon gets the ring while its save runs: Show progress on the Download icon on (#792). */
    static boolean ringWanted() {
        return Utils.settingsReady() && Settings.DOWNLOAD_PROGRESS_RING.get();
    }

    /** Whether a Download icon is wrapped here at all: for the dot, the ring, or both. */
    public static boolean wraps() {
        return wanted() || ringWanted();
    }

    /**
     * The own ids of [media]'s carousel pages, in order, with null for a page that has none, or null
     * when [media] isn't a carousel. A page's save is kept under its own id and its number.
     */
    @Nullable
    static List<String> pageIds(@Nullable Object media) {
        List<?> pages = media == null ? null : InstagramMedia.carouselMedia(media);
        if (pages == null || pages.isEmpty()) return null;
        List<String> ids = new ArrayList<>(pages.size());
        for (Object page : pages) ids.add(page == null ? null : InstagramMedia.mediaId(page));
        return ids;
    }

    /** Whether the dot shows on this icon now. */
    boolean dotted() {
        return dotted;
    }

    /** {@link #mark(Context, Drawable, String, List)} for media that isn't a carousel. */
    public static Drawable mark(Context context, Drawable icon, @Nullable String mediaId) {
        return mark(context, icon, mediaId, null);
    }

    /**
     * [icon], a Download icon, wrapped when [wraps]: with the dot when the media with Instagram's id
     * [mediaId] was saved before, or any page of its carousel, whose own ids [pageIds] lists in order,
     * and with the ring while one of them is saved. Else [icon] itself. The wrapper takes or drops the
     * dot later as the list of saves changes. Never throws.
     */
    static Drawable mark(Context context, Drawable icon, @Nullable String mediaId, @Nullable List<String> pageIds) {
        return mark(context, icon, mediaId, pageIds, true);
    }

    /** As above. A grid tile, which isn't a Download icon, passes no [rings] and is wrapped only for the dot. */
    static Drawable mark(Context context, Drawable icon, @Nullable String mediaId, @Nullable List<String> pageIds,
            boolean rings) {
        try {
            if (icon == null || context == null || mediaId == null || mediaId.isEmpty()) return icon;
            boolean ringing = rings && ringWanted();
            if (!ringing && !wanted()) return icon;
            Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            int count = pageIds == null ? 0 : pageIds.size();
            List<String> ids = new ArrayList<>(count + 1);
            List<Integer> pages = new ArrayList<>(count + 1);
            ids.add(mediaId);
            pages.add(0);
            for (int index = 0; index < count; index++) {
                String id = pageIds.get(index);
                if (id == null || id.isEmpty()) continue;
                ids.add(id);
                pages.add(index + 1);
            }
            int[] numbers = new int[pages.size()];
            for (int index = 0; index < numbers.length; index++) numbers[index] = pages.get(index);
            SavedDot marked = new SavedDot(icon, context.getResources().getDisplayMetrics().density,
                    ids.toArray(new String[0]), numbers, rings);
            // On the list before its first look, so a save written down between the two is never missed.
            synchronized (LIVE) {
                LIVE.add(marked);
            }
            if (ringing) watchSaves();
            DownloadHistory.Mark found = marked.look(application);
            if (wanted()) noted(application, mediaId, found);
            return marked;
        } catch (Throwable failure) {
            return icon;
        }
    }

    /**
     * [current], the icon a view shows now, marked for the media with Instagram's id [mediaId]: kept
     * when it already marks that media, else its own icon wrapped again by {@link #mark}, which is
     * the plain icon when neither the dot nor the ring is wanted. For a view that shows one story
     * after another with the same icon (#792). Never throws.
     */
    public static Drawable remark(Context context, Drawable current, @Nullable String mediaId) {
        if (!(current instanceof SavedDot)) return mark(context, current, mediaId);
        SavedDot marked = (SavedDot) current;
        if (marked.ids.length == 1 && marked.ids[0].equals(mediaId) && wraps()) return current;
        return mark(context, marked.icon, mediaId);
    }

    /** The icon under the dot when [icon] is wrapped for it, else [icon] itself. */
    public static Drawable unwrap(Drawable icon) {
        return icon instanceof SavedDot ? ((SavedDot) icon).icon : icon;
    }

    /**
     * Asks the list about this icon's media and keeps the answer as the dot. Under the wrapper's own
     * lock, so of two looks the one that asked the list last is the one whose answer stays. Answers
     * what the list said, for the first id that was saved or the first that couldn't be answered.
     */
    private DownloadHistory.Mark look(Context application) {
        synchronized (this) {
            DownloadHistory.Mark found = DownloadHistory.Mark.NOT_SAVED;
            for (int index = 0; index < ids.length; index++) {
                found = DownloadHistory.mark(application, ids[index], pages[index]);
                if (found != DownloadHistory.Mark.NOT_SAVED) break;
            }
            dotted = found == DownloadHistory.Mark.SAVED && wanted();
            return found;
        }
    }

    /**
     * The list of saves changed, or its first read finished: every wrapper still alive is looked up
     * again on the main thread, once for any number of calls before that look runs. Called on the
     * thread that changed the list, a save's own included, and never waits on it. Never throws.
     */
    static void listChanged(Context application) {
        try {
            if (application == null) return;
            synchronized (LIVE) {
                if (LIVE.isEmpty()) return;
            }
            if (!LOOKING.compareAndSet(false, true)) return;
            Utils.runOnMainThread(() -> {
                LOOKING.set(false);
                lookAgain(application);
            });
        } catch (Throwable failure) {
            LOOKING.set(false);
        }
    }

    /**
     * Gives each wrapper still alive the answer the list has for it now and redraws the ones it
     * changed. On the main thread, where they're drawn. Answers how many changed.
     */
    static int lookAgain(Context application) {
        List<SavedDot> live;
        synchronized (LIVE) {
            live = new ArrayList<>(LIVE);
        }
        int changed = 0;
        for (SavedDot marked : live) {
            if (marked == null) continue;
            boolean before = marked.dotted;
            marked.look(application);
            if (marked.dotted == before) continue;
            marked.invalidateSelf();
            changed++;
        }
        if (changed > 0) {
            final int flipped = changed;
            Logger.printDebug(() -> "Saved dot: " + flipped + (flipped == 1 ? " icon" : " icons") + " on screen changed");
        }
        return changed;
    }

    /**
     * How far the save of this icon's media has got, 0 to 1, below 0 while that can't be told, or
     * NaN while none runs or the ring isn't wanted.
     */
    float ringProgress() {
        if (!rings || !ringWanted()) return Float.NaN;
        return SaveControl.progressOf(ids);
    }

    /** The rings start following the running saves, once. */
    private static void watchSaves() {
        if (WATCHING.compareAndSet(false, true)) SaveControl.watch(SavedDot::savesChanged);
    }

    /**
     * A save started, moved on or ended: every wrapper still alive is asked again on the main thread,
     * once for any number of calls before that runs. On the save's own thread. Never throws.
     */
    static void savesChanged() {
        try {
            synchronized (LIVE) {
                if (LIVE.isEmpty()) return;
            }
            if (!RINGING.compareAndSet(false, true)) return;
            Utils.runOnMainThread(() -> {
                RINGING.set(false);
                ringAgain();
            });
        } catch (Throwable failure) {
            RINGING.set(false);
        }
    }

    /** Redraws each Download icon whose ring would show other than it last did. Main thread. Answers how many. */
    static int ringAgain() {
        List<SavedDot> live;
        synchronized (LIVE) {
            live = new ArrayList<>(LIVE);
        }
        int changed = 0;
        for (SavedDot marked : live) {
            if (marked == null || !marked.rings) continue;
            float now = marked.ringProgress();
            if (Float.compare(now, marked.ringShown) == 0) continue;
            marked.invalidateSelf();
            changed++;
        }
        return changed;
    }

    /** Lets go of every wrapper, as a fresh start has none. */
    static void forgetForTests() {
        synchronized (LIVE) {
            LIVE.clear();
        }
        LOOKING.set(false);
        RINGING.set(false);
        synchronized (SavedDot.class) {
            lastMedia = null;
            lastFound = null;
        }
    }

    /** The reel and answer the last debug line was for, so a reel drawn again logs nothing new. */
    private static String lastMedia;
    private static DownloadHistory.Mark lastFound;

    /**
     * A debug line when a reel's answer is new: what was found and how many saves the list holds, so
     * a reel saved with no dot after says whether the list wasn't read yet or its key didn't match
     * (#792). No ids.
     */
    private static synchronized void noted(Context application, String mediaId, DownloadHistory.Mark found) {
        if (found == lastFound && mediaId.equals(lastMedia)) return;
        lastMedia = mediaId;
        lastFound = found;
        Logger.printDebug(() -> {
            int held = DownloadHistory.remembered(application);
            return "Saved dot: " + found.words
                    + (held < 0 ? "" : ", the list holds " + held + (held == 1 ? " save" : " saves"));
        });
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        icon.draw(canvas);
        if (rings) drawRing(canvas);
        if (!dotted) return;
        Rect box = getBounds();
        if (box.isEmpty()) return;
        boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        float x = rtl ? box.left + radius + ring : box.right - radius - ring;
        float y = box.top + radius + ring;
        dot.setStyle(Paint.Style.FILL);
        dot.setColor(RING);
        canvas.drawCircle(x, y, radius + ring, dot);
        dot.setColor(GREEN);
        canvas.drawCircle(x, y, radius, dot);
    }

    /**
     * The ring round the icon while its save runs: a faint full circle, and over it in green the
     * share done from the top, clockwise, or a quarter while that can't be told. Never throws, since
     * it's drawn on the main thread.
     */
    private void drawRing(Canvas canvas) {
        try {
            float progress = ringProgress();
            ringShown = progress;
            if (Float.isNaN(progress)) return;
            Rect box = getBounds();
            if (box.isEmpty()) return;
            float x = box.exactCenterX();
            float y = box.exactCenterY();
            float around = Math.max(box.width(), box.height()) / 2f + gap + stroke / 2f;
            // Never past what the view draws: a tight spot gets a smaller ring, not a cut one.
            if (canvas.getClipBounds(clip) && !clip.isEmpty()) {
                float room = Math.min(Math.min(x - clip.left, clip.right - x), Math.min(y - clip.top, clip.bottom - y));
                around = Math.min(around, room - stroke / 2f);
            }
            if (around <= stroke) return;
            arcBox.set(x - around, y - around, x + around, y + around);
            arc.setStrokeWidth(stroke);
            arc.setColor(RING);
            canvas.drawOval(arcBox, arc);
            arc.setColor(GREEN);
            canvas.drawArc(arcBox, -90f, progress < 0f ? 90f : Math.max(6f, 360f * progress), false, arc);
        } catch (Throwable failure) {
            ringShown = Float.NaN;
        }
    }

    @Override
    protected void onBoundsChange(@NonNull Rect bounds) {
        icon.setBounds(bounds);
    }

    @Override
    public boolean onLayoutDirectionChanged(int layoutDirection) {
        icon.setLayoutDirection(layoutDirection);
        return true;
    }

    @Override
    protected boolean onStateChange(@NonNull int[] state) {
        return icon.setState(state);
    }

    @Override
    public boolean isStateful() {
        return icon.isStateful();
    }

    @Override
    public int getIntrinsicWidth() {
        return icon.getIntrinsicWidth();
    }

    @Override
    public int getIntrinsicHeight() {
        return icon.getIntrinsicHeight();
    }

    @Override
    public void setAlpha(int alpha) {
        icon.setAlpha(alpha);
        dot.setAlpha(alpha);
        arc.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter filter) {
        icon.setColorFilter(filter);
    }

    @Nullable
    @Override
    public ColorFilter getColorFilter() {
        return icon.getColorFilter();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public void invalidateDrawable(@NonNull Drawable who) {
        invalidateSelf();
    }

    @Override
    public void scheduleDrawable(@NonNull Drawable who, @NonNull Runnable what, long when) {
        scheduleSelf(what, when);
    }

    @Override
    public void unscheduleDrawable(@NonNull Drawable who, @NonNull Runnable what) {
        unscheduleSelf(what);
    }
}
