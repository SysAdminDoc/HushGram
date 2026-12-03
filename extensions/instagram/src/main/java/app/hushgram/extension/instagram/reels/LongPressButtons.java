/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Insets;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.ArrayList;
import java.util.List;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Floating buttons on a long press (#943). Instagram 457 answers a long press on a reel with a sheet
 * from the bottom of the screen. With the switch on, the patch asks {@link #show} first thing in the
 * sheet's show, and a yes skips the sheet: the sheet's own rows come up as round buttons where the
 * finger went down, over a dimmed reel. A tap on a button does what its row does, the way the row
 * does it, then closes them the way the sheet closes, so Instagram resumes the reel. A tap anywhere
 * else or Back only closes them. A sheet with a row of a kind the buttons can't draw, or with stamps
 * across its top, opens as before, so nothing it offers is lost.
 */
@SuppressWarnings("unused")
public final class LongPressButtons {
    /** The hook's name in a failure report. */
    static final String HOOK = "reel long press";
    static final String SHOWN = "long press buttons shown";
    static final String KEPT = "long press sheet kept";

    /** What {@link #rowKind} answers. */
    static final int UNKNOWN = 0;
    static final int CLICK = 1;
    static final int SPEED = 2;
    static final int TOGGLE = 3;

    private static final int SCRIM = 0x59000000;
    private static final int DISC = 0xE6262626;
    private static final int DISC_ON = 0xFF0095F6;
    private static final int WHITE = 0xFFFFFFFF;

    /** Where the last finger went down, in screen pixels; NaN before the first. */
    private static float downX = Float.NaN;
    private static float downY = Float.NaN;

    @Nullable
    private static Overlay showing;

    private LongPressButtons() {
    }

    // ------------------------------------------------------------------ what the patch fills in

    /** Filled in by the patch: the sheet's settings the long press sheet's presenter holds. */
    public static Object sheetConfig(Object presenter) {
        return null;
    }

    /** Filled in by the patch: the sheet's rows, each wrapped, with dividers between some. */
    public static List<?> sheetRows(Object config) {
        return null;
    }

    /** Filled in by the patch: the round stamps across the sheet's top, empty in the sheets the buttons draw. */
    public static List<?> sheetStamps(Object config) {
        return null;
    }

    /** Filled in by the patch: the row an entry of {@link #sheetRows} wraps, null for a divider. */
    public static Object rowIn(Object entry) {
        return null;
    }

    /** Filled in by the patch: {@link #CLICK}, {@link #SPEED}, {@link #TOGGLE}, or {@link #UNKNOWN}. */
    public static int rowKind(Object row) {
        return UNKNOWN;
    }

    /** Filled in by the patch: a plain row's listener. */
    public static View.OnClickListener clickListener(Object row) {
        return null;
    }

    /** Filled in by the patch: a plain row's label. */
    public static String clickLabel(Object row) {
        return null;
    }

    /** Filled in by the patch: a plain row's icon, a drawable of Instagram's, 0 for none. */
    public static int clickIcon(Object row) {
        return 0;
    }

    /** Filled in by the patch: the speed row's title. */
    public static CharSequence speedTitle(Object row) {
        return null;
    }

    /** Filled in by the patch: the speed row's choices, as their labels. */
    public static List<?> speedLabels(Object row) {
        return null;
    }

    /** Filled in by the patch: the speed row's picked choice, its place in {@link #speedLabels}. */
    public static int speedPicked(Object row) {
        return -1;
    }

    /** Filled in by the patch: the speed row's icon. */
    public static int speedIcon(Object row) {
        return 0;
    }

    /** Filled in by the patch: picks the speed row's choice at [index], the way a tap on its pill does. */
    public static void pickSpeed(Object row, int index) {
    }

    /** Filled in by the patch: a switch row's listener. */
    public static CompoundButton.OnCheckedChangeListener toggleListener(Object row) {
        return null;
    }

    /** Filled in by the patch: whether a switch row is on. */
    public static boolean toggleOn(Object row) {
        return false;
    }

    /** Filled in by the patch: a switch row's title, a string of Instagram's. */
    public static int toggleTitle(Object row) {
        return 0;
    }

    /** Filled in by the patch: a switch row's icon. */
    public static int toggleIcon(Object row) {
        return 0;
    }

    /** Filled in by the patch: the sheet's dismiss call, what its close listener calls first. */
    public static void sheetClosing(Object config) {
    }

    /** Filled in by the patch: the sheet's closed call, which resumes the reel the long press paused. */
    public static void sheetClosed(Object config, Object elapsed) {
    }

    // ------------------------------------------------------------------ the hook

    /** Notes where a finger went down, from the activity's touch hook, so the buttons come up under it. */
    static void fingerDown(float x, float y) {
        downX = x;
        downY = y;
    }

    /**
     * The hook, first thing in the Reels long press sheet's show. True when the buttons came up in its
     * place, so the sheet doesn't; false leaves the sheet to Instagram. Never throws.
     */
    public static boolean show(@Nullable Object presenter, @Nullable Context context) {
        try {
            if (presenter == null || context == null || !picked()) return false;
            Activity activity = activityOf(context);
            if (activity == null || activity.isFinishing()) return false;
            Object config = sheetConfig(presenter);
            List<Button> buttons = config == null ? null : buttons(config, activity);
            if (buttons == null) {
                HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, KEPT);
                return false;
            }
            long shown = SystemClock.uptimeMillis();
            open(activity, buttons, downX, downY, () -> closeSheet(config, shown));
            HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, SHOWN);
            Logger.printDebug(() -> "Long press buttons: showing " + buttons.size() + " buttons in place of Instagram's sheet");
            return true;
        } catch (Throwable failure) {
            Overlay left = showing;
            if (left != null) left.drop();
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, HOOK, failure);
            return false;
        }
    }

    private static boolean picked() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.REEL_LONG_PRESS_BUTTONS.get();
    }

    @Nullable
    private static Activity activityOf(Context context) {
        Context at = context;
        for (int depth = 0; at != null && depth < 16; depth++) {
            if (at instanceof Activity) return (Activity) at;
            if (!(at instanceof ContextWrapper)) return null;
            at = ((ContextWrapper) at).getBaseContext();
        }
        return null;
    }

    /** The sheet's rows as buttons, or null with the reason logged when the sheet should open as before. */
    @Nullable
    static List<Button> buttons(Object config, Context context) {
        List<?> stamps = sheetStamps(config);
        if (stamps != null && !stamps.isEmpty()) return keep("the sheet has " + stamps.size() + " stamps across its top");
        List<?> rows = sheetRows(config);
        if (rows == null) return keep("the sheet's rows can't be read");
        List<Button> buttons = new ArrayList<>();
        for (Object entry : rows) {
            Object row = rowIn(entry);
            if (row == null) continue;
            int kind = rowKind(row);
            if (kind == CLICK) {
                View.OnClickListener listener = clickListener(row);
                String label = clickLabel(row);
                if (listener == null || TextUtils.isEmpty(label)) return keep("a row has no listener or label");
                buttons.add(new Button(label, clickIcon(row), false, null, -1, (view, choice) -> listener.onClick(view)));
            } else if (kind == SPEED) {
                List<?> labels = speedLabels(row);
                CharSequence title = speedTitle(row);
                if (labels == null || labels.isEmpty() || TextUtils.isEmpty(title)) return keep("the speed row has no choices or title");
                List<CharSequence> choices = new ArrayList<>();
                for (Object label : labels) choices.add(String.valueOf(label));
                buttons.add(new Button(title, speedIcon(row), false, choices, speedPicked(row), (view, choice) -> pickSpeed(row, choice)));
            } else if (kind == TOGGLE) {
                CompoundButton.OnCheckedChangeListener listener = toggleListener(row);
                int title = toggleTitle(row);
                if (listener == null || title == 0) return keep("a switch row has no listener or title");
                boolean on = toggleOn(row);
                buttons.add(new Button(context.getString(title), toggleIcon(row), on, null, -1,
                        (view, choice) -> listener.onCheckedChanged(null, !on)));
            } else {
                return keep("a row is of a kind the buttons can't draw, " + row.getClass().getName());
            }
        }
        if (buttons.isEmpty()) return keep("the sheet has no rows");
        return buttons;
    }

    @Nullable
    private static List<Button> keep(String why) {
        Logger.printDebug(() -> "Long press buttons: " + why + ", showing Instagram's sheet");
        return null;
    }

    /** Closes the sheet that never showed the way its close listener does, so the reel resumes. */
    private static void closeSheet(Object config, long shown) {
        try {
            sheetClosing(config);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, "long press close", failure);
        }
        try {
            sheetClosed(config, SystemClock.uptimeMillis() - shown);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, "long press closed", failure);
        }
        Logger.printDebug(() -> "Long press buttons: closed, the reel resumes");
    }

    // ------------------------------------------------------------------ the buttons

    /** What a tap on a button does: [choice] is the speed picked, -1 for any other button. */
    interface Action {
        void run(View button, int choice);
    }

    /** One button: its label, icon and state, and what a tap on it does. */
    static final class Button {
        final CharSequence label;
        final int icon;
        final boolean on;
        @Nullable
        final List<CharSequence> choices;
        final int picked;
        final Action action;

        Button(CharSequence label, int icon, boolean on, @Nullable List<CharSequence> choices, int picked, Action action) {
            this.label = label;
            this.icon = icon;
            this.on = on;
            this.choices = choices;
            this.picked = picked;
            this.action = action;
        }
    }

    /**
     * Puts the buttons over [activity] around ([x], [y]) in screen pixels, the middle of the screen
     * when that's unknown. [closed] runs once when they go, whatever takes them away.
     */
    @VisibleForTesting
    static Overlay open(Activity activity, List<Button> buttons, float x, float y, Runnable closed) {
        Overlay old = showing;
        if (old != null) old.dismiss();
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        Overlay overlay = new Overlay(activity, buttons, x, y, closed);
        decor.addView(overlay, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        showing = overlay;
        overlay.listenForBack(activity);
        overlay.requestFocus();
        return overlay;
    }

    @VisibleForTesting
    @Nullable
    static Overlay showing() {
        return showing;
    }

    /** Takes away any buttons showing and forgets the finger. For tests. */
    @VisibleForTesting
    static void forget() {
        Overlay left = showing;
        if (left != null) left.drop();
        showing = null;
        downX = Float.NaN;
        downY = Float.NaN;
    }

    /** The dimmed screen holding the buttons. */
    @SuppressLint("ViewConstructor")
    static final class Overlay extends FrameLayout {
        private final Runnable closed;
        private final List<View> buttonViews = new ArrayList<>();
        private final float x;
        private final float y;
        @Nullable
        private View choices;
        @Nullable
        private View choicesAnchor;
        @Nullable
        private Object backCallback;
        @Nullable
        private Activity backOwner;
        private boolean done;
        /** Set once the window or the parent is taking the buttons off, which removing them again would break. */
        private boolean detached;

        Overlay(Activity activity, List<Button> buttons, float x, float y, Runnable closed) {
            super(activity);
            this.closed = closed;
            this.x = x;
            this.y = y;
            setBackgroundColor(SCRIM);
            setClickable(true);
            setFocusable(true);
            setFocusableInTouchMode(true);
            setOnClickListener(view -> dismiss());
            for (Button button : buttons) {
                View view = buttonView(activity, button);
                buttonViews.add(view);
                addView(view, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            }
        }

        List<View> buttonViews() {
            return buttonViews;
        }

        @Nullable
        View choices() {
            return choices;
        }

        private View buttonView(Context context, Button button) {
            LinearLayout column = new LinearLayout(context);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER_HORIZONTAL);
            column.setClickable(true);
            column.setFocusable(true);
            column.setContentDescription(button.label);
            column.setSelected(button.on);

            ImageView disc = new ImageView(context);
            GradientDrawable round = new GradientDrawable();
            round.setShape(GradientDrawable.OVAL);
            round.setColor(button.on ? DISC_ON : DISC);
            disc.setBackground(round);
            int padding = dp(context, 13);
            disc.setPadding(padding, padding, padding, padding);
            Drawable glyph = null;
            if (button.icon != 0) {
                try {
                    glyph = context.getDrawable(button.icon);
                } catch (RuntimeException missing) {
                    Logger.printDebug(() -> "Long press buttons: no icon " + button.icon + " for " + button.label);
                }
            }
            if (glyph != null) {
                glyph = glyph.mutate();
                glyph.setColorFilter(new PorterDuffColorFilter(WHITE, PorterDuff.Mode.SRC_IN));
                disc.setImageDrawable(glyph);
            }
            column.addView(disc, new LinearLayout.LayoutParams(dp(context, 52), dp(context, 52)));

            TextView label = new TextView(context);
            label.setText(button.label);
            label.setTextColor(WHITE);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            label.setGravity(Gravity.CENTER_HORIZONTAL);
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setShadowLayer(dp(context, 2), 0, dp(context, 1), 0xCC000000);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            // As wide as its text up to two lines of 84dp, so a short label takes no room from its neighbors.
            label.setMaxWidth(dp(context, 84));
            LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            under.topMargin = dp(context, 4);
            column.addView(label, under);

            column.setOnClickListener(view -> {
                if (button.choices != null) toggleChoices(view, button);
                else act(view, button, -1);
            });
            return column;
        }

        /** Runs the button's action, then closes the buttons and the sheet behind them. */
        private void act(View view, Button button, int choice) {
            if (done) return;
            Logger.printDebug(() -> "Long press buttons: tapped " + button.label + (choice >= 0 ? ", choice " + choice : ""));
            try {
                button.action.run(view, choice);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, "long press button", failure);
            }
            dismiss();
        }

        /** Shows the speed button's choices next to it, or takes them away when they show. */
        private void toggleChoices(View anchor, Button button) {
            if (choices != null) {
                removeView(choices);
                choices = null;
                choicesAnchor = null;
                return;
            }
            Logger.printDebug(() -> "Long press buttons: showing the choices of " + button.label);
            Context context = getContext();
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            List<CharSequence> labels = button.choices;
            for (int i = 0; labels != null && i < labels.size(); i++) {
                int choice = i;
                TextView pill = new TextView(context);
                pill.setText(labels.get(i));
                pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                boolean picked = i == button.picked;
                pill.setTextColor(picked ? 0xFF000000 : WHITE);
                pill.setSelected(picked);
                GradientDrawable shape = new GradientDrawable();
                shape.setCornerRadius(dp(context, 16));
                shape.setColor(picked ? WHITE : DISC);
                pill.setBackground(shape);
                pill.setPadding(dp(context, 12), dp(context, 7), dp(context, 12), dp(context, 7));
                pill.setClickable(true);
                pill.setOnClickListener(view -> act(view, button, choice));
                LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                if (i > 0) gap.leftMargin = dp(context, 6);
                row.addView(pill, gap);
            }
            choices = row;
            choicesAnchor = anchor;
            addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            requestLayout();
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            int width = right - left;
            int height = bottom - top;
            int[] at = new int[2];
            getLocationOnScreen(at);
            float cx = Float.isNaN(x) ? width / 2f : x - at[0];
            float cy = Float.isNaN(y) ? height / 2f : y - at[1];
            Context context = getContext();
            // The buttons stay off the status and navigation bars, a margin in from them.
            int[] bars = bars();
            int margin = dp(context, 8);
            LongPressRing.Room room = new LongPressRing.Room(bars[0] + margin, bars[1] + margin,
                    Math.max(bars[0] + margin, width - bars[2] - margin), Math.max(bars[1] + margin, height - bars[3] - margin),
                    dp(context, 4), dp(context, 8), dp(context, 104), dp(context, 8), dp(context, 200), dp(context, 32));
            List<LongPressRing.Part> parts = new ArrayList<>();
            for (View view : buttonViews) parts.add(part(view));
            LongPressRing.Layout ring = LongPressRing.place(room, cx, cy, parts);
            for (int i = 0; i < buttonViews.size(); i++) {
                View view = buttonViews.get(i);
                view.layout(ring.left(i), ring.top(i), ring.left(i) + view.getMeasuredWidth(), ring.top(i) + view.getMeasuredHeight());
            }
            View row = choices;
            View anchor = choicesAnchor;
            if (row != null && anchor != null) {
                // The choices go over the speed button, or under it when it sits under the finger, and the other
                // way when there's no room on that side.
                int gap = dp(context, 8);
                int rowHeight = row.getMeasuredHeight();
                boolean under = anchor.getTop() + anchor.getHeight() / 2f > cy;
                if (under && anchor.getBottom() + gap + rowHeight > room.bottom) under = false;
                else if (!under && anchor.getTop() - gap - rowHeight < room.top) under = true;
                float rowY = under ? anchor.getBottom() + gap + rowHeight / 2f : anchor.getTop() - gap - rowHeight / 2f;
                place(row, anchor.getLeft() + anchor.getWidth() / 2f, rowY, room);
            }
        }

        /** A button's column as LongPressRing takes it: its disc, its label and the gap between them, as measured. */
        private static LongPressRing.Part part(View view) {
            ViewGroup column = (ViewGroup) view;
            View disc = column.getChildAt(0);
            View label = column.getChildAt(1);
            int between = ((LinearLayout.LayoutParams) label.getLayoutParams()).topMargin;
            return new LongPressRing.Part(disc.getMeasuredWidth(), label.getMeasuredWidth(), label.getMeasuredHeight(), between);
        }

        /** How far the system bars and any cutout reach in from the left, top, right and bottom, in pixels. */
        @SuppressWarnings("deprecation")
        private int[] bars() {
            WindowInsets insets = getRootWindowInsets();
            if (insets == null) return new int[4];
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                return new int[]{bars.left, bars.top, bars.right, bars.bottom};
            }
            return new int[]{insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom()};
        }

        /** Lays [view] out centered on ([centerX], [centerY]), moved the least it takes to be inside [room]. */
        private static void place(View view, float centerX, float centerY, LongPressRing.Room room) {
            int w = view.getMeasuredWidth();
            int h = view.getMeasuredHeight();
            int left = Math.round(Utils.clamp(centerX - w / 2f, room.left, Math.max(room.left, room.right - w)));
            int top = Math.round(Utils.clamp(centerY - h / 2f, room.top, Math.max(room.top, room.bottom - h)));
            view.layout(left, top, left + w, top + h);
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                    Logger.printDebug(() -> "Long press buttons: Back");
                    dismiss();
                }
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        /** On Android 13 and up, where Back may never come as a key, a callback of the window's takes it. */
        void listenForBack(Activity activity) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
            OnBackInvokedCallback callback = () -> {
                Logger.printDebug(() -> "Long press buttons: Back");
                dismiss();
            };
            activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback);
            backCallback = callback;
            backOwner = activity;
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            // The activity going away or anything else taking them off still closes the sheet. The parent is in the
            // middle of taking this view off (or the window of taking all of them), so it isn't removed again here.
            detached = true;
            dismiss();
        }

        /** Takes the buttons away and closes the sheet behind them, once. */
        void dismiss() {
            if (done) return;
            drop();
            closed.run();
        }

        /** Takes the buttons away without closing the sheet, for a show that failed before it was skipped. */
        void drop() {
            if (done) return;
            done = true;
            if (showing == this) showing = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backCallback != null && backOwner != null) {
                try {
                    backOwner.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCallback);
                } catch (RuntimeException gone) {
                    Logger.printDebug(() -> "Long press buttons: Back was already let go");
                }
            }
            backCallback = null;
            backOwner = null;
            ViewGroup parent = (ViewGroup) getParent();
            if (parent != null && !detached) parent.removeView(this);
        }

        boolean done() {
            return done;
        }
    }

    private static int dp(Context context, float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }
}
