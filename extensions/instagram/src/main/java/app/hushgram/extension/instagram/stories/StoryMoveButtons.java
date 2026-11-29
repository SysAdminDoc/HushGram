/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.lang.ref.WeakReference;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Previous and next story buttons (#887): a round button on the left and right edges of a story,
 * halfway down, that moves to the story before or after the way a tap on that side does, through
 * {@link StoryTaps#move}. They work with Stop story side taps on, which is what they're for: a story
 * that only moves when asked.
 *
 * <p>They go in the frame that holds the story viewer's view when the viewer comes on screen, the
 * frame Seek bar on stories puts its bar in, and come off when it goes. A viewer with no view yet
 * gets one more look {@link #RETRY_MS} later. Double tap skip's arrows flash just inside them
 * ({@link #makeRoom}).
 */
public final class StoryMoveButtons {
    static final String HOOK = "story move buttons";
    static final int SIZE_DP = 40;
    static final int MARGIN_DP = 8;
    static final long RETRY_MS = 500;

    @Nullable private static WeakReference<Button> back;
    @Nullable private static WeakReference<Button> forward;

    private StoryMoveButtons() {
    }

    static boolean wanted() {
        return Utils.settingsReady() && Settings.STORY_MOVE_BUTTONS.get();
    }

    /** The viewer came on screen: puts the buttons on its story when the switch is on. */
    static void resumed(Object viewer) {
        if (!wanted()) {
            remove();
            return;
        }
        if (add(viewer)) return;
        WeakReference<Object> later = new WeakReference<>(viewer);
        Utils.runOnMainThreadDelayed(() -> {
            try {
                Object again = later.get();
                if (again != null && wanted()) add(again);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.STORY_SWIPE_REPLY, HOOK, failure);
            }
        }, RETRY_MS);
    }

    /** The viewer went: takes its buttons off. */
    static void paused(Object viewer) {
        Button shown = back == null ? null : back.get();
        if (shown == null || shown.viewer.get() == viewer) remove();
    }

    /** Puts both buttons in the frame holding [viewer]'s view. False when it has no view in a frame yet. */
    private static boolean add(Object viewer) {
        View view = StoryTaps.storyView(viewer);
        if (view == null || !(view.getParent() instanceof FrameLayout)) return false;
        FrameLayout frame = (FrameLayout) view.getParent();
        Button shown = back == null ? null : back.get();
        if (shown != null && shown.viewer.get() == viewer && shown.getParent() == frame) return true;
        remove();
        Button left = new Button(frame.getContext(), viewer, -1);
        Button right = new Button(frame.getContext(), viewer, 1);
        frame.addView(left, params(frame, Gravity.LEFT));
        frame.addView(right, params(frame, Gravity.RIGHT));
        back = new WeakReference<>(left);
        forward = new WeakReference<>(right);
        Logger.printDebug(() -> "Previous and next story buttons: added to a story");
        return true;
    }

    private static FrameLayout.LayoutParams params(View frame, int side) {
        float density = frame.getResources().getDisplayMetrics().density;
        int size = Math.round(SIZE_DP * density);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(size, size, Gravity.CENTER_VERTICAL | side);
        params.leftMargin = Math.round(MARGIN_DP * density);
        params.rightMargin = params.leftMargin;
        return params;
    }

    /**
     * Moves the double tap skip [arrows] in from the edge, just past the button on their side, when
     * the buttons are on the story they flash over, so the two never overlap (#887).
     */
    static void makeRoom(View arrows) {
        Button shown = back == null ? null : back.get();
        if (shown == null || shown.getParent() != arrows.getParent()
                || !(arrows.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) arrows.getLayoutParams();
        int clear = Math.round((MARGIN_DP * 2 + SIZE_DP) * arrows.getResources().getDisplayMetrics().density);
        if (params.leftMargin >= clear && params.rightMargin >= clear) return;
        params.leftMargin = Math.max(params.leftMargin, clear);
        params.rightMargin = Math.max(params.rightMargin, clear);
        arrows.setLayoutParams(params);
    }

    private static void remove() {
        drop(back);
        drop(forward);
        back = null;
        forward = null;
    }

    private static void drop(@Nullable WeakReference<Button> each) {
        Button button = each == null ? null : each.get();
        ViewGroup parent = button == null ? null : (ViewGroup) button.getParent();
        if (parent != null) parent.removeView(button);
    }

    /** A dark circle with a white chevron pointing the way it moves. */
    public static final class Button extends View {
        public final int way;
        final WeakReference<Object> viewer;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Button(Context context, Object viewer, int way) {
            super(context);
            this.viewer = new WeakReference<>(viewer);
            this.way = way;
            setContentDescription(way < 0 ? L10n.t("Previous story") : L10n.t("Next story"));
            setClickable(true);
            setFocusable(true);
            setOnClickListener(button -> {
                try {
                    HookStatus.invoked(FamilyNames.STORY_SWIPE_REPLY);
                    StoryTaps.move(this.viewer.get(), this.way);
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.STORY_SWIPE_REPLY, HOOK, failure);
                }
            });
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float width = getWidth();
            float height = getHeight();
            float unit = getResources().getDisplayMetrics().density;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x80000000);
            canvas.drawCircle(width / 2, height / 2, Math.min(width, height) / 2, paint);
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.5f * unit);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            float arm = Math.min(width, height) * 0.18f;
            float tip = width / 2 + way * arm / 2;
            float tail = tip - way * arm;
            canvas.drawLine(tail, height / 2 - arm, tip, height / 2, paint);
            canvas.drawLine(tip, height / 2, tail, height / 2 + arm, paint);
        }
    }

    @VisibleForTesting
    @Nullable
    static Button buttonForTests(int way) {
        WeakReference<Button> each = way < 0 ? back : forward;
        Button button = each == null ? null : each.get();
        return button == null || button.getParent() == null ? null : button;
    }

    @VisibleForTesting
    static void resetForTests() {
        remove();
    }
}
