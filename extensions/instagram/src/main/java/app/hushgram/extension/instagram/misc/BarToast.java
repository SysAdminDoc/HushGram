/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.ArrayDeque;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * HushGram's own toasts just above the tab bar, in the bar's look, while Toasts above the tab bar is on (#1084).
 * Android shows a toast low in the middle of the screen on a dark card that looks like nothing else on it. Here each
 * one sits on a small window of its own, which never takes a touch or the keyboard, a gap above the tab bar shown in
 * the activity in front: a pane of glass over a blur while that bar wears the glass (as the glass menus are), and the
 * bar's own color on Instagram's bar. They follow each other for as long as Android shows a short or a long toast.
 * <p>
 * Every toast HushGram shows comes here first ({@link Utils#showToast} and the downloads' messages). With the switch
 * off, HushGram paused, or no tab bar shown in front (a chat, a story, a bar slid away), Android shows it as before.
 * Instagram's own messages never come here. Main thread.
 */
public final class BarToast {
    static final String COUNT_SHOWN = "toasts shown above the tab bar";
    static final String WHERE = "toast above the tab bar";
    /** How long Android shows a short and a long toast, and the pause before the next one, in ms. */
    static final long SHORT_MS = 2_000L;
    static final long LONG_MS = 3_500L;
    static final long BETWEEN_MS = 300L;
    /** The gap between the toast and the tab bar, in dp. */
    static final int GAP_DP = 8;
    /** The least room left beside the toast on each side, and the widest it gets, in dp. */
    static final int SIDE_DP = 24;
    static final int WIDEST_DP = 360;
    static final int PAD_X_DP = 18;
    static final int PAD_Y_DP = 10;
    static final int TEXT_SP = 14;
    static final int BLUR_DP = 24;
    /** Android cuts a toast at two lines; these keep to it. */
    static final int MOST_LINES = 2;
    /** The text's color on a dark toast and a light one: white, and Instagram's own near black. */
    static final int TEXT_ON_DARK = Color.WHITE;
    static final int TEXT_ON_LIGHT = 0xff0c1014;

    /** A toast waiting its turn or showing, and what shows it: a window above the bar, or Android's toast. */
    static final class Line {
        final Context context;
        final String text;
        final long length;
        @Nullable Dialog dialog;
        @Nullable Toast toast;

        Line(Context context, String text, long length) {
            this.context = context;
            this.text = text;
            this.length = length;
        }
    }

    private static final ArrayDeque<Line> WAITING = new ArrayDeque<>();
    @Nullable private static Line showing;
    /** Counts the toasts shown, so a timer left from one cut short does nothing. */
    private static int turn;

    private BarToast() {
    }

    /** Whether Toasts above the tab bar is on: off while HushGram is paused or its settings aren't read yet. */
    public static boolean wanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.TOASTS_ABOVE_TAB_BAR.get();
    }

    /** Has every toast HushGram shows offered here first. Called as the app starts, with the glass tab bar's watcher. */
    static void install() {
        Utils.setToastSpot(BarToast::show);
    }

    /**
     * Shows [text] above the tab bar, after any shown there now, and gives back what cuts it short. Null leaves it to
     * Android: the switch off, HushGram paused, or no tab bar shown in the activity in front.
     */
    @Nullable
    static Runnable show(Context context, String text, boolean longToast) {
        if (!wanted() || shownBar(GlassTabBar.activityInFront()) == null) return null;
        Line line = new Line(context, text, longToast ? LONG_MS : SHORT_MS);
        WAITING.add(line);
        if (showing == null) next();
        return () -> cut(line);
    }

    /** Shows the next toast waiting, above the bar when one is still shown, else as Android's. */
    private static void next() {
        Line line = WAITING.pollFirst();
        showing = line;
        if (line == null) return;
        final int mine = ++turn;
        try {
            line.dialog = open(line.text);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, WHERE, failure);
            line.dialog = null;
        }
        if (line.dialog != null) {
            HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_SHOWN);
        } else {
            // The bar went while it waited: Android shows it where it always did.
            line.toast = Toast.makeText(line.context, line.text, line.length == LONG_MS ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT);
            line.toast.show();
        }
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (turn == mine) done(line);
        }, line.length);
    }

    /** [line]'s time is up: it goes, and after a short pause the next one shows. */
    private static void done(Line line) {
        close(line);
        if (showing != line) return;
        showing = null;
        final int mine = turn;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (turn == mine && showing == null) next();
        }, BETWEEN_MS);
    }

    /** Cuts [line] short: taken off the screen, or out of the line, with the next one shown in its place. */
    private static void cut(Line line) {
        if (WAITING.remove(line)) return;
        if (showing != line) return;
        close(line);
        showing = null;
        turn++;
        next();
    }

    private static void close(Line line) {
        Dialog dialog = line.dialog;
        line.dialog = null;
        if (dialog != null) {
            try {
                dialog.dismiss();
            } catch (Throwable failure) {
                // Its activity went first, and its window with it.
                HookStatus.threw(FamilyNames.GLASS_TAB_BAR, WHERE, failure);
            }
        }
        Toast toast = line.toast;
        line.toast = null;
        if (toast != null) toast.cancel();
    }

    /** [activity] went behind: the toast on its window goes now, and the next one shows when its time comes. */
    static void leaving(Activity activity) {
        Line line = showing;
        Dialog dialog = line == null ? null : line.dialog;
        if (dialog != null && dialog.getOwnerActivity() == activity) close(line);
    }

    /**
     * The tab bar [activity] shows, or null: none in front, none shown, or one slid off the bottom of the screen
     * (Hide the tab bar as you scroll).
     */
    @Nullable
    static View shownBar(@Nullable Activity activity) {
        if (activity == null || activity.isFinishing()) return null;
        Window window = activity.getWindow();
        View decor = window == null ? null : window.peekDecorView();
        if (decor == null || decor.getWindowToken() == null) return null;
        View bar = GlassTabBar.findShown(decor, GlassTabBar.TAB_BAR);
        if (bar == null || bar.getWidth() <= 0 || bar.getHeight() <= 0) return null;
        return barTop(bar) < screenBottom(decor) ? bar : null;
    }

    /** The window above the tab bar in front, showing [text], or null when there's no bar to show it over. */
    @Nullable
    private static Dialog open(String text) {
        Activity activity = GlassTabBar.activityInFront();
        View bar = shownBar(activity);
        if (activity == null || bar == null) return null;
        View decor = activity.getWindow().getDecorView();
        boolean glass = GlassTabBar.wearsGlass(bar);
        boolean blurred = glass && GlassMenu.blurs(activity);
        int color = color(bar, glass);
        boolean dark = GlassTabBar.isDark(color);
        TextView words = new TextView(activity);
        words.setText(text);
        words.setTextColor(dark ? TEXT_ON_DARK : TEXT_ON_LIGHT);
        words.setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP);
        words.setGravity(Gravity.CENTER);
        words.setMaxLines(MOST_LINES);
        words.setEllipsize(TextUtils.TruncateAt.END);
        words.setPadding(dp(activity, PAD_X_DP), dp(activity, PAD_Y_DP), dp(activity, PAD_X_DP), dp(activity, PAD_Y_DP));
        words.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Dialog dialog = new Dialog(activity);
        dialog.setOwnerActivity(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(words);
        Window window = dialog.getWindow();
        if (window == null) return null;
        GradientDrawable pane = new GradientDrawable();
        // A capsule, like the pill: the corners are cut to half the height.
        pane.setCornerRadius(dp(activity, 100));
        pane.setColor(fill(color, glass, blurred));
        pane.setStroke(Math.max(1, dp(activity, 1) / 2), dark ? GlassMenu.RIM_DARK : GlassMenu.RIM_LIGHT);
        window.setBackgroundDrawable(pane);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        // A shadow would show through the tint as a dark smudge; the rim draws the edge instead.
        window.setElevation(0);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) window.setBackgroundBlurRadius(blurred ? dp(activity, BLUR_DP) : 0);
        window.setWindowAnimations(android.R.style.Animation_Toast);
        place(window, words, bar, decor);
        dialog.show();
        return dialog;
    }

    /** Puts [window], holding [content], in the middle a gap above [bar], as wide as its text up to the widest. */
    static void place(Window window, View content, View bar, View decor) {
        Context context = bar.getContext();
        int bottom = screenBottom(decor);
        int widest = Math.max(1, Math.min(dp(context, WIDEST_DP), decor.getWidth() - 2 * dp(context, SIDE_DP)));
        content.measure(View.MeasureSpec.makeMeasureSpec(widest, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        WindowManager.LayoutParams where = window.getAttributes();
        where.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        where.x = 0;
        where.y = Math.max(0, bottom - barTop(bar)) + dp(context, GAP_DP);
        where.width = Math.min(widest, content.getMeasuredWidth());
        where.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        where.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        // Measured from the screen's bottom edge, the navigation bar's room included, as the bar's top is.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) where.setFitInsetsTypes(0);
        window.setAttributes(where);
    }

    /**
     * The toast's color, without its see-through: the glass's under Tint color while [bar] wears the glass, as the
     * pill draws it, else the bar's own, or the theme's white or black when the bar's isn't a plain color.
     */
    static int color(View bar, boolean glass) {
        int base = GlassScreens.night(bar) ? Color.BLACK : Color.WHITE;
        if (!glass) {
            Drawable background = bar.getBackground();
            if (background instanceof ColorDrawable && Color.alpha(((ColorDrawable) background).getColor()) > 0) {
                return ((ColorDrawable) background).getColor() | 0xff000000;
            }
            return base;
        }
        GlassTint tint = GlassTabBar.tintOver(GlassTabBar.tintPicked(), base);
        String custom = tint == GlassTint.CUSTOM ? Settings.GLASS_TAB_BAR_TINT_CUSTOM.get() : null;
        return GlassTabBar.glassColor(bar.getContext(), base, tint, custom) | 0xff000000;
    }

    /** What the toast is filled with: [color] as the pill's glass lays it, see-through by the opacity slider, or solid. */
    static int fill(int color, boolean glass, boolean blurred) {
        if (!glass) return color;
        return GlassTabBar.glassFill(color, GlassTabBar.tintOver(GlassTabBar.tintPicked(), color) == GlassTint.AMOLED,
                blurred, GlassTabBar.opacityScale());
    }

    private static int barTop(View bar) {
        int[] at = new int[2];
        bar.getLocationOnScreen(at);
        return at[1];
    }

    private static int screenBottom(View decor) {
        int[] at = new int[2];
        decor.getLocationOnScreen(at);
        return at[1] + decor.getHeight();
    }

    private static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    /** The toast on screen above the bar now, or null. For tests. */
    @VisibleForTesting
    @Nullable
    static Dialog shownForTests() {
        Line line = showing;
        return line == null ? null : line.dialog;
    }

    /** Forgets every toast. For tests. */
    @VisibleForTesting
    static void resetForTests() {
        Line line = showing;
        if (line != null) close(line);
        for (Line waiting : WAITING) close(waiting);
        WAITING.clear();
        showing = null;
        turn++;
    }
}
