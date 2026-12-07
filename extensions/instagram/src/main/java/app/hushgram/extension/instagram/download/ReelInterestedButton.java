/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.ColorFilter;
import android.graphics.drawable.Drawable;

import androidx.annotation.Nullable;

import kotlin.jvm.functions.Function1;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * An Interested icon in the column beside a reel, for "Interested button on reels" (#1002).
 *
 * <p>It joins the column the way the Not interested icon does ({@link ReelNotInterestedButton}),
 * right in front of that one's block, so it sits just above it.
 *
 * <p>A tap runs what the Interested row of the reel's own menu runs. Instagram's menu runs Interested
 * exactly as it runs Not interested, with the other option, so the patch gives the delegate that
 * binds the Reels viewer's items a copy of its Not interested sending Interested's option instead.
 * The Not interested icon already finds that delegate by the viewer's config, and this one borrows
 * it, with the same reel item and state.
 *
 * <p>Every part fails open. With the switch off, while paused, on an ad or a card, or when the
 * delegate can't be found, nothing joins the column and nothing throws into Instagram.
 */
public final class ReelInterestedButton {
    private static final String SOURCE = "ReelInterestedButton";
    static final String COUNT_REFUSED = "reel interested button not placed";
    static final String COUNT_NO_HELPER = "reel interested button skipped, Instagram's helper not found";
    static final String COUNT_TAPPED = "reel interested button tapped";
    /** Instagram's eye glyphs, by name since the numbers change from build to build. */
    static final String[] ICON_NAMES = {"instagram_eye_outline_24", "instagram_eye_pano_outline_24"};

    /** Instagram's glyph, looked up once: 0 until then, -1 when this build has none. */
    static volatile int glyph;
    private static volatile boolean logged;

    private ReelInterestedButton() {
    }

    /** What a tap runs. Replaced by tests. */
    interface Bridge {
        /** Runs the reel menu's Interested on the [delegate] for [item] and [state]. */
        void run(Object delegate, Object item, Object state);
    }

    static Bridge bridge = new Bridge() {
        @Override public void run(Object delegate, Object item, Object state) {
            interestedRun(delegate, item, state);
        }
    };

    /**
     * The reel menu's Interested, called on the [delegate] with the reel's [item] and [state]. The
     * patch replaces this body.
     */
    public static Object interestedRun(Object delegate, Object item, Object state) {
        return null;
    }

    /** Whether the icon's own switch is on. Paused answers no. Never throws. */
    public static boolean on() {
        try {
            return enabled();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel interested button switch", failure);
            return false;
        }
    }

    /**
     * Called as the column beside a reel is composed, right after Save and its count join it: [column]
     * is the column, [filter] the color filter Instagram gives its icons there or null, and [size] and
     * [margin] what Save was given. Answers the icon to add after them, or null to leave the column
     * as it is. Never throws.
     */
    @Nullable
    public static Object litho(@Nullable Object column, @Nullable Object filter, long size, long margin) {
        return make(column, filter, size, margin, false);
    }

    /** {@link #litho} where More comes next, making up the margin More takes back. Never throws. */
    @Nullable
    public static Object lithoAboveMore(@Nullable Object column, @Nullable Object filter, long size, long margin) {
        return make(column, filter, size, margin, true);
    }

    @Nullable
    private static Object make(@Nullable Object column, @Nullable Object filter, long size, long margin, boolean aboveMore) {
        try {
            if (column == null || !enabled()) return null;
            HookStatus.invoked(FamilyNames.REEL_DOWNLOAD);
            Object item = ReelDownloadButton.bridge.item(column);
            if (item == null || !ReelDownloadButton.ORGANIC.equals(ReelDownloadButton.bridge.kind(item))) return null;
            if (ReelNotInterestedButton.delegateFor(ReelNotInterestedButton.bridge.config(column)) == null) {
                HookStatus.counted(FamilyNames.REEL_DOWNLOAD, COUNT_NO_HELPER);
                return null;
            }
            Context context = Utils.getContext();
            Drawable drawable = context == null ? null : drawable(context, filter instanceof ColorFilter ? (ColorFilter) filter : null);
            Object icon = null;
            if (drawable != null) {
                // The last icon over More is the one that makes up the margin More takes back.
                long under = aboveMore && !ReelNotInterestedButton.shows(column) && !ReelDownloadButton.shows(column)
                        ? ReelDownloadButton.underAboveMore(column, context, margin) : margin;
                icon = ReelColumnFit.icon(drawable, L10n.t(context, "Interested"), new Click(column), size, under);
            }
            if (icon == null) {
                HookStatus.counted(FamilyNames.REEL_DOWNLOAD, COUNT_REFUSED);
                return null;
            }
            if (!logged) {
                logged = true;
                Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "reel interested button added to a reel's column");
            }
            return icon;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel interested button", failure);
            return null;
        }
    }

    /**
     * Whether {@link #litho} would add the icon to [column] now, which an icon over it asks to tell
     * whether it's the last one over More. Never throws.
     */
    static boolean shows(@Nullable Object column) {
        try {
            if (column == null || !enabled() || glyph < 0) return false;
            Object item = ReelDownloadButton.bridge.item(column);
            if (item == null || !ReelDownloadButton.ORGANIC.equals(ReelDownloadButton.bridge.kind(item))) return false;
            return ReelNotInterestedButton.delegateFor(ReelNotInterestedButton.bridge.config(column)) != null;
        } catch (Throwable failure) {
            return false;
        }
    }

    /** Whether the icon shows: its switch. Paused answers no. */
    static boolean enabled() {
        return Utils.settingsReady() && Settings.REEL_INTERESTED_BUTTON.get();
    }

    /**
     * A fresh copy of Instagram's glyph, tinted with [filter] when Instagram tints the column's
     * icons, else white like them. Null when the build has no such glyph.
     */
    @Nullable
    static Drawable drawable(Context context, @Nullable ColorFilter filter) {
        Resources resources = context.getResources();
        int known = glyph;
        if (known == 0) {
            known = ReelNotInterestedButton.glyphId(resources, Utils.resourcePackage(context), ICON_NAMES);
            glyph = known;
        }
        if (known <= 0) return null;
        Drawable drawable;
        try {
            Drawable found = resources.getDrawable(known, context.getTheme());
            drawable = found == null ? null : found.mutate();
        } catch (RuntimeException unreadable) {
            return null;
        }
        if (drawable == null) return null;
        ReelNotInterestedButton.tint(drawable, filter);
        return ReelNotInterestedButton.centered(resources, drawable);
    }

    /** Back to how a fresh start finds it. */
    static void resetForTests() {
        glyph = 0;
        logged = false;
    }

    /** A tap on the icon. It keeps the column it was made for and reads the reel from it when tapped. */
    static final class Click implements Function1<Object, Object> {
        final Object column;

        Click(Object column) {
            this.column = column;
        }

        @Override public Object invoke(Object event) {
            tap(column);
            return null;
        }
    }

    /**
     * Runs the reel menu's Interested for the reel [column] shows now. Off or paused, on an ad or a
     * card, or without the delegate, it does nothing. Never throws.
     */
    static void tap(Object column) {
        try {
            if (!enabled()) return;
            Object item = ReelDownloadButton.bridge.item(column);
            if (item == null || !ReelDownloadButton.ORGANIC.equals(ReelDownloadButton.bridge.kind(item))) return;
            Object delegate = ReelNotInterestedButton.delegateFor(ReelNotInterestedButton.bridge.config(column));
            Object state = delegate == null ? null : ReelNotInterestedButton.bridge.state(column);
            if (delegate == null || state == null) {
                HookStatus.counted(FamilyNames.REEL_DOWNLOAD, COUNT_NO_HELPER);
                return;
            }
            bridge.run(delegate, item, state);
            HookStatus.counted(FamilyNames.REEL_DOWNLOAD, COUNT_TAPPED);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel interested button tap", failure);
        }
    }
}
