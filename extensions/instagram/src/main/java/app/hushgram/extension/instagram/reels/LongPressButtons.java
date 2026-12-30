/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Resources;
import android.graphics.Insets;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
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
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Floating buttons on a long press (#943). Instagram 457 answers a long press on a reel with a sheet
 * from the bottom of the screen. With the switch on, the patch asks {@link #show} first thing in the
 * sheet's show, and a yes skips the sheet: the sheet's own rows come up as round buttons where the
 * finger went down, over a dimmed reel, and the reel holds still under them, paused the way a tap on
 * it pauses it, with Instagram's pause and mute icons hidden (#1061). A tap on a button does what its
 * row does, the way the row does it, then closes them the way the sheet closes and plays the reel again
 * the way a second tap does. The finger that long pressed can also stay down, slide onto a button and
 * lift to do the same (#1061): lifted off the buttons after a slide it only closes them, and lifted
 * where it went down it leaves them up for a tap. A tap anywhere else or Back only closes them. A reel
 * that was paused before the long press stays paused. A sheet with a row of a kind the buttons can't
 * draw, or with stamps across its top, opens as before, so nothing it offers is lost.
 */
@SuppressWarnings("unused")
public final class LongPressButtons {
    /** The hook's name in a failure report. */
    static final String HOOK = "reel long press";
    static final String SHOWN = "long press buttons shown";
    static final String KEPT = "long press sheet kept";
    static final String SHUT = "long press menus kept shut";
    /** The edge test's hook in a failure report, and its count of holds in the middle it kept from 2x (#1267). */
    static final String EDGE_HOOK = "reel hold edge";
    static final String MIDDLE = "holds in the middle kept for the buttons";

    /** The share of the screen's width at each side where a hold keeps Instagram's 2x when the buttons take the middle (#1267). */
    static final float SIDE = 1f / 3f;

    /** What {@link #rowKind} answers. */
    static final int UNKNOWN = 0;
    static final int CLICK = 1;
    static final int SPEED = 2;
    static final int TOGGLE = 3;

    private static final int SCRIM = 0x59000000;
    private static final int DISC = 0xE6262626;
    private static final int DISC_ON = 0xFF0095F6;
    private static final int WHITE = 0xFFFFFFFF;

    /** How many times the buttons pause their reel again after Instagram starts it under them, and how long after a start they look again. */
    static final int HOLD_AGAIN_TIMES = 4;
    static final long HOLD_AGAIN_LOOK_MS = 300;

    /** Instagram's pause and mute icons over a reel, and each of them alone, hidden while the buttons show (#1061). */
    static final String PAUSE_AND_MUTE = "clips_pause_and_mute_component";
    static final String PAUSE_ICON = "clips_pause_button";
    static final String MUTE_ICON = "clips_mute_button";
    private static final String[] ICONS = {PAUSE_AND_MUTE, PAUSE_ICON, MUTE_ICON};
    private static final ResourceIdCache iconIds = new ResourceIdCache();
    /** The clip an icon gets while the buttons show: nothing of it is drawn. */
    private static final Rect NOTHING = new Rect();
    /** How much bigger the button under a sliding finger grows, and how much its neighbors dim. */
    static final float MARKED_SCALE = 1.24f;
    static final float UNMARKED_ALPHA = 0.55f;
    /** Generous radial distance from a button's disc center that still selects it while sliding. */
    static final float HIT_RADIUS_DP = 48f;
    /** How long a sliding finger hovers on the Speed button before its choices open automatically. */
    static final long SPEED_HOVER_MS = 220L;

    @VisibleForTesting
    static void iconIdForTests(Context context, String name, int id) {
        iconIds.putForTests(Utils.resourcePackage(context), name, id);
    }

    /** Whether the finger that last went down is still down, so buttons that come up under it follow it (#1061). */
    private static boolean fingerHeld;

    /** Where the last finger went down, in screen pixels; NaN before the first. */
    private static float downX = Float.NaN;
    private static float downY = Float.NaN;

    /** Whether the hold of the finger that last went down was counted as the buttons' already: the edge test runs a few times per hold. */
    private static boolean middleCounted;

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

    /** Filled in by the patch: the sheet's closed call, what its close listener calls next. */
    public static void sheetClosed(Object config, Object elapsed) {
    }

    /**
     * Filled in by the patch: whether the Reels controller's reel plays, asked of its current player the
     * way Instagram asks when a sheet opens over it: 1 yes, 0 no, -1 when it has no player.
     */
    public static int reelPlaying(Object controller) {
        return -1;
    }

    /** Filled in by the patch: pauses the controller's reel the way a tap on a playing reel does. */
    public static void pauseReel(Object controller) {
    }

    /** Filled in by the patch: plays the controller's reel again the way a tap on a paused reel does. */
    public static void resumeReel(Object controller) {
    }

    /** The reel under the buttons: the controller of the one on screen and its own calls, or a stand-in in tests. */
    interface Reel {
        @Nullable
        Object controller();

        int playing(Object controller);

        void pause(Object controller);

        void resume(Object controller);
    }

    private static final Reel CONTROLLER = new Reel() {
        @Nullable
        @Override
        public Object controller() {
            return ReelTapAndVolume.controller();
        }

        @Override
        public int playing(Object controller) {
            return reelPlaying(controller);
        }

        @Override
        public void pause(Object controller) {
            pauseReel(controller);
        }

        @Override
        public void resume(Object controller) {
            resumeReel(controller);
        }
    };

    private static Reel reel = CONTROLLER;

    /** The reel on screen and its own calls, which Hold a reel to pause it pauses and plays too ({@link ReelLongPress}). */
    static Reel reel() {
        return reel;
    }

    @VisibleForTesting
    static void reelForTests(@Nullable Reel stand) {
        reel = stand != null ? stand : CONTROLLER;
    }

    // ------------------------------------------------------------------ the hook

    /** Notes where a finger went down, from the activity's touch hook, so the buttons come up under it. */
    static void fingerDown(float x, float y) {
        downX = x;
        downY = y;
        fingerHeld = true;
        middleCounted = false;
        // A new finger on buttons already up taps them: only the finger that opened them picks by sliding.
        Overlay overlay = showing;
        if (overlay != null) overlay.endSlide();
    }

    /** A finger moving, from the activity's touch hook: the finger that opened the buttons marks the one it slides onto (#1061). */
    static void fingerMoved(float x, float y) {
        Overlay overlay = showing;
        if (overlay != null) overlay.slideTo(x, y);
    }

    /**
     * A finger lifting, from the activity's touch hook: after a slide, the finger that opened the buttons
     * runs the one it lifts on, or closes them when it lifts off them (#1061).
     */
    static void fingerUp(float x, float y) {
        fingerHeld = false;
        Overlay overlay = showing;
        if (overlay != null) overlay.lift(x, y);
    }

    /** A second finger or a gesture taken away: a slide ends with nothing run, and the buttons stay for a tap. */
    static void fingerCancelled() {
        fingerHeld = false;
        Overlay overlay = showing;
        if (overlay != null) overlay.endSlide();
    }

    /**
     * The hook, first thing in the Reels long press sheet's show. True when the buttons came up in its
     * place, or No menu on a long press kept it shut, so the sheet doesn't; false leaves the sheet to
     * Instagram. Never throws.
     */
    public static boolean show(@Nullable Object presenter, @Nullable Context context) {
        try {
            if (presenter == null || context == null || !Utils.settingsReady() || HushgramPause.isPaused()) return false;
            if (Settings.REEL_LONG_PRESS_BUTTONS.get() && buttonsShown(presenter, context)) return true;
            return keptShut(presenter);
        } catch (Throwable failure) {
            Overlay left = showing;
            if (left != null) left.drop();
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, HOOK, failure);
            return false;
        }
    }

    /** Brings the buttons up in the sheet's place; false when they can't, so the sheet shows. */
    private static boolean buttonsShown(Object presenter, Context context) {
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
    }

    /**
     * No menu on a long press (#187): the sheet a reel's long press opens stays shut, and Instagram hears
     * it closed, the way the buttons tell it, so the reel plays on. A sheet that doesn't follow a long
     * press on a reel ({@link ReelLongPress#pressing}) opens as before.
     */
    private static boolean keptShut(Object presenter) {
        if (!Settings.REEL_NO_LONG_PRESS_MENU.get() || !ReelLongPress.pressing()) return false;
        Object config = sheetConfig(presenter);
        if (config != null) {
            long shown = SystemClock.uptimeMillis();
            Utils.runOnMainThread(() -> closeSheet(config, shown));
        }
        HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, SHUT);
        Logger.printDebug(() -> "Long press buttons: kept Instagram's long press menu shut");
        return true;
    }

    /**
     * The hook, first thing in Instagram's test of whether a hold on a reel is at its edge, handed the
     * finger's x in pixels (#1267). A hold at the edge plays the reel at 2x, and both the 2x and the long
     * press sheet ask that test, so a hold the test calls an edge never opens the sheet, nor the buttons in
     * its place. Instagram's server sets how wide the edge is, a share of the screen's width or a width of
     * its own with no limit, and for some accounts it covers the whole width, so every hold plays 2x. With
     * Floating buttons on a long press on, true for a hold in the middle third of the screen, so the test
     * answers no there and the hold opens the buttons; the outer thirds keep Instagram's answer, and a
     * middle Instagram never called an edge stays the middle. False with the switch off, HushGram paused,
     * the settings not ready, or no width to go by. Never throws.
     */
    public static boolean middleHold(float x) {
        try {
            HookStatus.invoked(FamilyNames.REEL_TAP_AND_VOLUME);
            if (!Utils.settingsReady() || HushgramPause.isPaused() || !Settings.REEL_LONG_PRESS_BUTTONS.get()) return false;
            Context context = Utils.getContext();
            int width = (context != null ? context.getResources() : Resources.getSystem()).getDisplayMetrics().widthPixels;
            if (width <= 0 || !(x > width * SIDE && x < width - width * SIDE)) return false;
            if (!middleCounted) {
                middleCounted = true;
                HookStatus.counted(FamilyNames.REEL_TAP_AND_VOLUME, MIDDLE);
                Logger.printDebug(() -> "Long press buttons: a hold in the middle third at x " + Math.round(x) + " of " + width
                        + " is the buttons', not 2x");
            }
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, EDGE_HOOK, failure);
            return false;
        }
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
    }

    /**
     * From the hook first thing in the Reels controller's maybeResumePlayer: something is starting
     * [controller]'s reel. While the buttons show and hold that reel still (Instagram starts it again when
     * you come back from Home, with the buttons still up), it's paused again once Instagram is done, a few
     * times at most. Never throws.
     */
    static void reelStarting(@Nullable Object controller) {
        try {
            Overlay overlay = showing;
            if (controller == null || overlay == null || !overlay.holds(controller)) return;
            Utils.runOnMainThread(() -> overlay.holdAgain(controller));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, "long press hold", failure);
        }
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
     * when that's unknown, and pauses the reel under them while they show, its pause and mute icons
     * hidden. A finger still down from the long press can slide onto one. [closed] runs once when they
     * go, whatever takes them away, and then the reel plays again unless it was paused before.
     */
    @VisibleForTesting
    static Overlay open(Activity activity, List<Button> buttons, float x, float y, Runnable closed) {
        Overlay old = showing;
        // A second long press while the buttons show keeps the reel the first set paused still for the new set.
        Object held = old != null ? old.handOver() : null;
        if (old != null) old.dismiss();
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        Overlay overlay = new Overlay(activity, buttons, x, y, closed);
        decor.addView(overlay, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        showing = overlay;
        overlay.listenForBack(activity);
        overlay.requestFocus();
        overlay.hold(held);
        overlay.hideIcons(activity);
        if (fingerHeld) overlay.follow();
        return overlay;
    }

    @VisibleForTesting
    @Nullable
    static Overlay showing() {
        return showing;
    }

    /** Takes away any buttons showing, forgets the finger and goes back to the controller's own reel calls. For tests. */
    @VisibleForTesting
    static void forget() {
        Overlay left = showing;
        if (left != null) left.drop();
        showing = null;
        downX = Float.NaN;
        downY = Float.NaN;
        fingerHeld = false;
        middleCounted = false;
        iconIds.clear();
        reel = CONTROLLER;
    }

    /** The dimmed screen holding the buttons. */
    @SuppressLint("ViewConstructor")
    static final class Overlay extends FrameLayout {
        private final Runnable closed;
        private final List<View> buttonViews = new ArrayList<>();
        private final List<Button> buttonModels = new ArrayList<>();
        private final float x;
        private final float y;
        @Nullable
        private View choices;
        @Nullable
        private View choicesAnchor;
        @Nullable
        private Runnable speedHover;
        @Nullable
        private Object backCallback;
        @Nullable
        private Activity backOwner;
        private boolean done;
        /** Set once the window or the parent is taking the buttons off, which removing them again would break. */
        private boolean detached;
        /** The controller whose reel these buttons paused, to play again when they go; null when they paused none. */
        @Nullable
        private Object held;
        /** Whether the reel was paused already when the buttons came up, so it stays paused after. */
        private boolean pausedBefore;
        /** How many times the reel was paused again after Instagram started it under the buttons. */
        private int heldAgain;
        /** Whether the finger that opened these buttons is still down, so it can pick one by sliding (#1061). */
        private boolean following;
        /** Whether that finger has slid past the touch slop, which takes its gesture from Instagram's views. */
        private boolean sliding;
        /** The button or speed choice under the sliding finger, shown pressed and a little bigger. */
        @Nullable
        private View under;
        /** Instagram's pause and mute icons these buttons hid, each with the clip it had before (#1061). */
        private final Map<View, Rect> hidden = new HashMap<>();
        private int[] icons = new int[0];
        @Nullable
        private ViewTreeObserver iconWatch;
        private final ViewTreeObserver.OnPreDrawListener iconLook = () -> {
            try {
                if (!done) hideIconsUnder(getRootView());
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, "long press icons", failure);
            }
            return true;
        };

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
                buttonModels.add(button);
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

        /** Follows the finger still down from the long press that opened the buttons, so it can slide onto one (#1061). */
        void follow() {
            if (Float.isNaN(x) || Float.isNaN(y)) return;
            following = true;
        }

        /**
         * The following finger moved to the screen point [rawX], [rawY]. Once past the touch slop it slides:
         * Instagram's views get a cancel for its gesture, so the reels under the buttons don't scroll with
         * it, and the button under it is marked.
         */
        void slideTo(float rawX, float rawY) {
            if (!following || done) return;
            if (!sliding) {
                float slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
                float dx = rawX - x;
                float dy = rawY - y;
                if (dx * dx + dy * dy <= slop * slop) return;
                sliding = true;
                takeGesture();
                Logger.printDebug(() -> "Long press buttons: the finger slides over them");
            }
            mark(at(rawX, rawY));
        }

        /**
         * The following finger lifted at [rawX], [rawY]. After a slide it picks the button or speed choice
         * under it the way a tap does, or closes the buttons off them, once Instagram is done with the lift,
         * as a tap's click runs. Lifted with no slide, the buttons stay up for a tap.
         */
        void lift(float rawX, float rawY) {
            boolean slid = following && sliding && !done;
            View picked = slid ? at(rawX, rawY) : null;
            endSlide();
            if (!slid) return;
            if (picked == null) {
                Logger.printDebug(() -> "Long press buttons: lifted off them");
                Utils.runOnMainThread(this::dismiss);
                return;
            }
            Logger.printDebug(() -> "Long press buttons: lifted on a button");
            Utils.runOnMainThread(() -> {
                if (!done) picked.performClick();
            });
        }

        /** Stops following the finger and unmarks the button under it; the buttons stay up. */
        void endSlide() {
            cancelSpeedHover();
            following = false;
            sliding = false;
            mark(null);
        }

        private void cancelSpeedHover() {
            Runnable pending = speedHover;
            if (pending != null) {
                removeCallbacks(pending);
                speedHover = null;
            }
        }

        private void hideChoices() {
            if (choices != null) {
                removeView(choices);
                choices = null;
                choicesAnchor = null;
            }
        }

        /** Sends Instagram's views a cancel for the sliding finger, so the reels under the buttons don't scroll with it. */
        private void takeGesture() {
            Context context = getContext();
            Window window = context instanceof Activity ? ((Activity) context).getWindow() : null;
            if (window == null) return;
            long now = SystemClock.uptimeMillis();
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0);
            try {
                window.superDispatchTouchEvent(cancel);
            } finally {
                cancel.recycle();
            }
        }

        /**
         * Marks [view] as the one under the sliding finger: pressed, scaled to {@link #MARKED_SCALE},
         * with a haptic tick, neighbor buttons dimmed to {@link #UNMARKED_ALPHA}, and {@link #SPEED_HOVER_MS}
         * hover-to-open for the Speed button (#1061).
         */
        private void mark(@Nullable View view) {
            View last = under;
            if (view == last) return;
            under = view;
            cancelSpeedHover();
            if (last != null) {
                last.setPressed(false);
                last.setScaleX(1f);
                last.setScaleY(1f);
            }
            if (view != null) {
                view.setPressed(true);
                view.setScaleX(MARKED_SCALE);
                view.setScaleY(MARKED_SCALE);
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                boolean inChoices = choices != null && view.getParent() == choices;
                int buttonIndex = buttonViews.indexOf(view);
                Button model = buttonIndex >= 0 && buttonIndex < buttonModels.size() ? buttonModels.get(buttonIndex) : null;
                if (model != null && model.choices != null) {
                    if (choices == null) {
                        Runnable open = () -> {
                            speedHover = null;
                            if (!done && following && sliding && under == view && choices == null) {
                                toggleChoices(view, model);
                            }
                        };
                        speedHover = open;
                        postDelayed(open, SPEED_HOVER_MS);
                    }
                } else if (!inChoices) {
                    hideChoices();
                }
            }
            for (View button : buttonViews) {
                float targetAlpha = (view == null || button == view || (choices != null && view.getParent() == choices && button == choicesAnchor))
                        ? 1f
                        : UNMARKED_ALPHA;
                if (button.getAlpha() != targetAlpha) button.setAlpha(targetAlpha);
            }
        }

        /**
         * The speed choice or button at the screen point [rawX], [rawY], preferring speed choices, then exact
         * button bounds, then the nearest button disc center within {@link #HIT_RADIUS_DP} (#1061).
         */
        @Nullable
        private View at(float rawX, float rawY) {
            int[] origin = new int[2];
            getLocationOnScreen(origin);
            float px = rawX - origin[0];
            float py = rawY - origin[1];
            View row = choices;
            if (row instanceof ViewGroup) {
                ViewGroup pills = (ViewGroup) row;
                for (int i = 0; i < pills.getChildCount(); i++) {
                    View pill = pills.getChildAt(i);
                    if (inside(pill, px - row.getLeft(), py - row.getTop())) return pill;
                }
            }
            for (View view : buttonViews) {
                if (inside(view, px, py)) return view;
            }
            return nearestWithinRadius(buttonViews, px, py, dp(getContext(), HIT_RADIUS_DP));
        }

        /** Returns the button whose disc center is closest to ([px], [py]) within [radiusPx], or null. */
        @Nullable
        static View nearestWithinRadius(List<View> buttons, float px, float py, float radiusPx) {
            float bestDistSq = radiusPx * radiusPx;
            View best = null;
            for (View view : buttons) {
                if (view.getWidth() <= 0 || view.getHeight() <= 0) continue;
                float cx = view.getLeft() + view.getWidth() / 2f;
                float cy;
                if (view instanceof ViewGroup && ((ViewGroup) view).getChildCount() > 0) {
                    View disc = ((ViewGroup) view).getChildAt(0);
                    cy = view.getTop() + disc.getTop() + disc.getHeight() / 2f;
                } else {
                    cy = view.getTop() + view.getHeight() / 2f;
                }
                float dx = px - cx;
                float dy = py - cy;
                float distSq = dx * dx + dy * dy;
                if (distSq <= bestDistSq) {
                    bestDistSq = distSq;
                    best = view;
                }
            }
            return best;
        }

        /** Whether [view] holds the point ([px], [py]) in its parent's pixels. */
        private static boolean inside(View view, float px, float py) {
            return view.getWidth() > 0 && px >= view.getLeft() && px < view.getRight() && py >= view.getTop() && py < view.getBottom();
        }

        /**
         * Hides Instagram's pause and mute icons under the buttons while they show (#1061): the pause the
         * buttons make puts them up over the dimmed reel. Each is clipped to nothing, which Instagram's own
         * fades and visibility changes leave alone, now and before each frame, so one put up later goes too.
         */
        void hideIcons(Activity activity) {
            String pkg = Utils.resourcePackage(activity);
            int[] found = new int[ICONS.length];
            int count = 0;
            for (String name : ICONS) {
                int id = iconIds.resolve(activity.getResources(), pkg, name, false);
                if (id != 0) found[count++] = id;
            }
            if (count == 0) {
                Logger.printDebug(() -> "Long press buttons: no pause or mute icon is known, they show as Instagram has them");
                return;
            }
            icons = Arrays.copyOf(found, count);
            View root = getRootView();
            hideIconsUnder(root);
            ViewTreeObserver observer = root.getViewTreeObserver();
            observer.addOnPreDrawListener(iconLook);
            iconWatch = observer;
        }

        private void hideIconsUnder(View view) {
            if (view == this) return;
            int id = view.getId();
            if (id != NO_ID && isIcon(id) && !hidden.containsKey(view)) {
                hidden.put(view, view.getClipBounds());
                view.setClipBounds(NOTHING);
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) hideIconsUnder(group.getChildAt(i));
            }
        }

        private boolean isIcon(int id) {
            for (int icon : icons) {
                if (icon == id) return true;
            }
            return false;
        }

        /** Gives Instagram's icons back the clip each had, unless something else changed it since, and stops looking. */
        private void showIcons() {
            ViewTreeObserver observer = iconWatch;
            iconWatch = null;
            if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(iconLook);
            for (Map.Entry<View, Rect> entry : hidden.entrySet()) {
                View icon = entry.getKey();
                if (NOTHING.equals(icon.getClipBounds())) icon.setClipBounds(entry.getValue());
            }
            hidden.clear();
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

        /** Takes the buttons away, closes the sheet behind them and plays the reel they paused again, once. */
        void dismiss() {
            if (done) return;
            takeOff();
            closed.run();
            letGo();
        }

        /**
         * Takes the buttons away without closing the sheet, for a show that failed before it was skipped,
         * and plays the reel they paused again.
         */
        void drop() {
            if (done) return;
            takeOff();
            letGo();
        }

        /**
         * Pauses the reel under the buttons the way a tap on it does, when it plays, and keeps its controller to
         * play it again when they go. A reel that was paused already stays as it is. [held] is the controller
         * the buttons this set replaced had paused, still paused.
         */
        void hold(@Nullable Object held) {
            if (held != null) {
                this.held = held;
                Logger.printDebug(() -> "Long press buttons: the reel stays paused for the new buttons");
                return;
            }
            try {
                Object controller = reel.controller();
                if (controller == null) {
                    Logger.printDebug(() -> "Long press buttons: no reel has started since Instagram did, nothing to pause");
                    return;
                }
                int playing = reel.playing(controller);
                if (playing != 1) {
                    pausedBefore = playing == 0;
                    Logger.printDebug(() -> playing == 0
                            ? "Long press buttons: the reel was paused already, it stays paused"
                            : "Long press buttons: the reel has no player, nothing to pause");
                    return;
                }
                reel.pause(controller);
                this.held = controller;
                Logger.printDebug(() -> "Long press buttons: paused the reel");
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, "long press pause", failure);
            }
        }

        /** Whether these buttons show and hold [controller]'s reel still. */
        boolean holds(Object controller) {
            return !done && held == controller;
        }

        /**
         * Pauses the held reel again after Instagram started it under the buttons, and looks once more a
         * moment later in case its player started late, a few times at most.
         */
        void holdAgain(Object controller) {
            if (!stillHolds(controller)) return;
            pauseAgain(controller);
            Utils.runOnMainThreadDelayed(() -> {
                try {
                    if (stillHolds(controller) && reel.playing(controller) == 1) pauseAgain(controller);
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, "long press pause", failure);
                }
            }, HOLD_AGAIN_LOOK_MS);
        }

        private boolean stillHolds(Object controller) {
            return holds(controller) && showing == this && heldAgain < HOLD_AGAIN_TIMES;
        }

        private void pauseAgain(Object controller) {
            heldAgain++;
            try {
                reel.pause(controller);
                Logger.printDebug(() -> "Long press buttons: Instagram started the reel under the buttons, paused it again");
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, "long press pause", failure);
            }
        }

        /** Gives the reel these buttons paused to the set replacing them, still paused, and forgets it. */
        @Nullable
        Object handOver() {
            Object controller = held;
            held = null;
            return controller;
        }

        /** Plays the reel these buttons paused again the way a tap on a paused reel does; one they didn't pause stays as it is. */
        private void letGo() {
            Object controller = held;
            held = null;
            if (controller == null) {
                Logger.printDebug(() -> pausedBefore ? "Long press buttons: closed, the reel stays paused" : "Long press buttons: closed");
                return;
            }
            Context context = getContext();
            if (context instanceof Activity && (((Activity) context).isFinishing() || ((Activity) context).isDestroyed())) {
                Logger.printDebug(() -> "Long press buttons: closed with Instagram's screen, the reel isn't played again");
                return;
            }
            try {
                reel.resume(controller);
                Logger.printDebug(() -> "Long press buttons: closed, the reel resumes");
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_TAP_AND_VOLUME, "long press resume", failure);
            }
        }

        private void takeOff() {
            done = true;
            cancelSpeedHover();
            if (showing == this) showing = null;
            following = false;
            sliding = false;
            under = null;
            showIcons();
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
