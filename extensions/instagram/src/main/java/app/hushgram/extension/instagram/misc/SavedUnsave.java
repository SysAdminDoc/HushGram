/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Unsave button on Saved posts (#1142). Each post in Saved, All and every collection, gets a small
 * bookmark in its bottom corner. One tap unsaves that one post the way Instagram's own bookmark does,
 * and the bookmark turns to an outline. A second tap saves it again. Nothing is selected, paged or
 * sent on its own: each tap is one request the person makes, so there's no bulk unsave here.
 *
 * <p>The patch has each of Saved's tile binds hand the tile's picture here first, with the session,
 * the screen and the tile's post. A screen is Saved's grid by the name Instagram logs it under
 * ({@link #SAVED_MODULE}), read through {@link #moduleName}, and the save goes through
 * {@link #unsave}, both written by the patch. Another screen, the switch off, HushGram paused or a
 * tile with no post shows no button.
 */
public final class SavedUnsave {
    /** The name Saved's grid logs under, for All and your own collections. */
    static final String SAVED_MODULE = "feed_saved_collections";
    /** Marks the button among a tile's children. */
    static final String TAG = "hushgram_saved_unsave";
    static final String WHERE = "Saved tile";
    /** What's counted for each tap that went through. */
    static final String CHANGED = "Saved posts unsaved or saved again";
    /** The button's size and its gap from the tile's corner, in dp. */
    static final int SIZE_DP = 32;
    static final int GAP_DP = 4;

    /** Both stubs, which tests swap for a stand-in. */
    interface Bridge {
        String moduleName(Object module);

        int unsave(Object activity, Object context, Object session, Object module, Object media, int save);
    }

    static final Bridge PATCHED = new Bridge() {
        @Override public String moduleName(Object module) {
            return SavedUnsave.moduleName(module);
        }

        @Override public int unsave(Object activity, Object context, Object session, Object module, Object media, int save) {
            return SavedUnsave.unsave(activity, context, session, module, media, save);
        }
    };
    static volatile Bridge access = PATCHED;

    /** The posts unsaved by a tap in this process, so a tile that binds one again shows the outline. */
    private static final Map<Object, Boolean> UNSAVED = Collections.synchronizedMap(new WeakHashMap<>());

    private SavedUnsave() {
    }

    /**
     * Rewritten by the patch to answer [module]'s getModuleName(), the name Instagram logs a screen
     * under, or null for something that isn't a screen. As written it answers null, so no tile shows
     * the button.
     */
    public static String moduleName(Object module) {
        return null;
    }

    /**
     * Rewritten by the patch to ask Instagram to save [media] again when [save] isn't 0, or to unsave
     * it, the way its own bookmark does, and answer 1, or 0 for a screen of another type. As written it
     * asks nothing and answers 0.
     */
    public static int unsave(Object activity, Object context, Object session, Object module, Object media, int save) {
        return 0;
    }

    /**
     * Injected first thing where Saved binds a tile, with the tile's picture, the session, the screen
     * and the post. Main thread. Never throws, and never waits for the settings.
     */
    public static void tileBound(Object image, Object session, Object module, Object media) {
        try {
            FrameLayout frame = frameOf(image);
            if (frame == null) return;
            Button button = find(frame);
            boolean show = media != null && session != null && module != null && Utils.settingsReady()
                    && !HushgramPause.isPaused() && Settings.SAVED_TILE_UNSAVE.get()
                    && SAVED_MODULE.equals(access.moduleName(module));
            if (!show) {
                if (button != null) button.setVisibility(View.GONE);
                return;
            }
            HookStatus.invoked(FamilyNames.SAVED_ON_PROFILE);
            if (button == null) {
                Context context = frame.getContext();
                button = new Button(context);
                int size = dp(context, SIZE_DP);
                FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(size, size, Gravity.BOTTOM | Gravity.END);
                int gap = dp(context, GAP_DP);
                place.setMargins(gap, gap, gap, gap);
                frame.addView(button, place);
            }
            button.bind(session, module, media);
            button.setVisibility(View.VISIBLE);
            button.bringToFront();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SAVED_ON_PROFILE, WHERE, failure);
        }
    }

    /** The tile around [image]: its parent when that's a FrameLayout. */
    @Nullable
    private static FrameLayout frameOf(Object image) {
        if (!(image instanceof View)) return null;
        ViewParent parent = ((View) image).getParent();
        return parent instanceof FrameLayout ? (FrameLayout) parent : null;
    }

    @Nullable
    private static Button find(FrameLayout frame) {
        for (int at = 0; at < frame.getChildCount(); at++) {
            View child = frame.getChildAt(at);
            if (child instanceof Button) return (Button) child;
        }
        return null;
    }

    /** One tap on [button]: unsaves its post, or saves it again after an unsave. */
    static void tapped(Button button) {
        try {
            Object media = button.media;
            if (media == null) return;
            Activity activity = activityOf(button.getContext());
            boolean saveAgain = UNSAVED.containsKey(media);
            if (activity == null
                    || access.unsave(activity, activity, button.session, button.module, media, saveAgain ? 1 : 0) == 0) {
                Utils.showToastShort(L10n.t("Couldn't change this save."));
                return;
            }
            if (saveAgain) UNSAVED.remove(media);
            else UNSAVED.put(media, Boolean.TRUE);
            button.show(!saveAgain);
            HookStatus.counted(FamilyNames.SAVED_ON_PROFILE, CHANGED);
            Utils.showToastShort(saveAgain ? L10n.t("Saved again.") : L10n.t("Unsaved."));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SAVED_ON_PROFILE, WHERE, failure);
            Utils.showToastShort(L10n.t("Couldn't change this save."));
        }
    }

    @Nullable
    private static Activity activityOf(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    private static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    /** The button on one tile, with what its tap needs. */
    static final class Button extends ImageView {
        final Icon icon;
        Object session;
        Object module;
        Object media;

        Button(Context context) {
            super(context);
            setTag(TAG);
            icon = new Icon(context);
            setImageDrawable(icon);
            setScaleType(ScaleType.FIT_XY);
            setOnClickListener(view -> tapped(this));
        }

        void bind(Object session, Object module, Object media) {
            this.session = session;
            this.module = module;
            this.media = media;
            show(UNSAVED.containsKey(media));
        }

        /** Shows the post as unsaved, an outline, or saved, filled in. */
        void show(boolean unsaved) {
            icon.filled = !unsaved;
            setContentDescription(unsaved ? L10n.t("Save again") : L10n.t("Unsave"));
            invalidate();
        }
    }

    /** A bookmark on a dark round backdrop, filled while the post is saved, drawn here so the app gets no resource. */
    static final class Icon extends Drawable {
        private final Paint backdrop = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final float density;
        boolean filled = true;

        Icon(Context context) {
            density = context.getResources().getDisplayMetrics().density;
            backdrop.setColor(0x80000000);
            mark.setColor(0xffffffff);
            mark.setStrokeJoin(Paint.Join.ROUND);
            mark.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override public void draw(@NonNull Canvas canvas) {
            Rect bounds = getBounds();
            float radius = Math.min(bounds.width(), bounds.height()) / 2f;
            canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), radius, backdrop);
            float width = 11 * density;
            float height = 14 * density;
            float left = bounds.exactCenterX() - width / 2f;
            float top = bounds.exactCenterY() - height / 2f;
            mark.setStyle(filled ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
            mark.setStrokeWidth(1.75f * density);
            path.reset();
            path.moveTo(left, top);
            path.lineTo(left + width, top);
            path.lineTo(left + width, top + height);
            path.lineTo(left + width / 2f, top + height - 4 * density);
            path.lineTo(left, top + height);
            path.close();
            canvas.drawPath(path, mark);
        }

        @Override public void setAlpha(int alpha) {
            mark.setAlpha(alpha);
        }

        @Override public void setColorFilter(@Nullable ColorFilter filter) {
            mark.setColorFilter(filter);
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Back to how a fresh start finds it. */
    static void resetForTests() {
        UNSAVED.clear();
        access = PATCHED;
    }
}
