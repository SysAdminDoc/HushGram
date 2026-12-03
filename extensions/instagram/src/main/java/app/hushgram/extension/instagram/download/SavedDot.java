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
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;

/**
 * The Download icon with a small green dot at its top end corner, for something already saved
 * (#792): with Mark what you've saved on, the icon beside a reel takes it when Skip what's already
 * saved remembers a save of that reel ({@link DownloadHistory#remembersAny}). It draws the icon it
 * wraps as it is, tint included, and the dot over it in its own green, so a tint Instagram gives the
 * icon never colors the dot.
 */
final class SavedDot extends Drawable implements Drawable.Callback {
    /** The dot's green, and the dark ring around it that keeps it visible over a light video. */
    static final int GREEN = 0xFF2ECC71;
    static final int RING = 0x99000000;

    /** The dot's radius and its ring's width, in dp. */
    static final float RADIUS_DP = 3.5f;
    static final float RING_DP = 1f;

    final Drawable icon;
    private final float radius;
    private final float ring;
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);

    SavedDot(Drawable icon, float density) {
        this.icon = icon;
        this.radius = RADIUS_DP * density;
        this.ring = RING_DP * density;
        icon.setCallback(this);
    }

    /** Whether the Download icon beside a reel gets the dot: Mark what you've saved on, Skip what's already saved on. */
    static boolean wanted() {
        return Utils.settingsReady() && Settings.DOWNLOAD_SAVED_MARK.get() && Settings.DOWNLOAD_SKIP_SAVED.get();
    }

    /**
     * [icon] with the dot when [wanted] and the media with Instagram's id [mediaId] was saved before,
     * else [icon] itself. Never throws.
     */
    static Drawable mark(Context context, Drawable icon, @Nullable String mediaId) {
        try {
            if (icon == null || context == null || mediaId == null || !wanted()) return icon;
            Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            DownloadHistory.Mark found = DownloadHistory.mark(application, mediaId, 0);
            noted(application, mediaId, found);
            if (found != DownloadHistory.Mark.SAVED) return icon;
            return new SavedDot(icon, context.getResources().getDisplayMetrics().density);
        } catch (Throwable failure) {
            return icon;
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
