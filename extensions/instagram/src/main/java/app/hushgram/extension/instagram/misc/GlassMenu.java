/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.download.FeedDownloadButton;
import app.hushgram.extension.instagram.download.TextGrab;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * HushGram's pop-up menus as a small pane of glass (#966).
 *
 * <p>A menu HushGram builds as a {@link PopupMenu} shows here in its place: the same lines, icons and ticks, on a
 * rounded card tinted with the screen's colour, with what's behind it blurred where the phone blurs behind windows
 * (Android 12 and newer, unless battery saver or the phone turns it off). Without the blur the tint is nearly solid,
 * so the lines stay easy to read over anything. It opens under what was tapped, its end edge at that view's, and a
 * tap on a line does what the plain menu's line does, through the menu's own listener. A tap outside closes it.
 *
 * <p>Glass menus ({@link Settings#GLASS_MENUS}) turns it on for every menu HushGram builds, through {@link #pop}; a
 * chat's More menu follows Glass in chats too.
 *
 * <p>A menu with a submenu, or two lines sharing an id, isn't one this can pass taps on for, and shows as the plain
 * menu, as does any menu while no activity holds what was tapped. Anything thrown shows the plain menu too.
 */
public final class GlassMenu {
    static final String COUNT_SHOWN = "menus shown as glass";
    static final String WHERE = "glass menu";
    static final String COUNT_DIALOGS = "dialogs shown as glass";
    static final int CORNER_DP = 18;
    static final int BLUR_DP = 24;
    static final int ROW_DP = 48;
    static final int NARROWEST_DP = 180;
    static final int WIDEST_DP = 288;
    /** How far the menu keeps from the screen's edges, in dp. */
    static final int GAP_DP = 8;
    /** How much of its colour the glass keeps out of 255, over a blur and without one. */
    static final int GLASS_ALPHA = 0xb4;
    static final int CLEAR_ALPHA = 0xf2;
    /** The card's colour, on a dark screen and a light one, and its rim. */
    static final int DARK = 0xff262628;
    static final int LIGHT = 0xffffffff;
    static final int RIM_DARK = 0x38ffffff;
    static final int RIM_LIGHT = 0x24000000;
    /** The rim with Brighter rim on glass menus on, a full dp wide, so a dark menu stands off a black screen (D#966). */
    static final int BRIGHT_RIM_DARK = 0x8cffffff;
    static final int BRIGHT_RIM_LIGHT = 0x59000000;
    /** The tick on a checked line. */
    static final char TICK = (char) 0x2713;

    /** For tests: whether the phone blurs behind windows, in place of asking it. */
    static volatile Boolean blursForTests;

    private static final Map<PopupMenu, Dialog> OPEN = new WeakHashMap<>();
    /** What hears each menu close, given through {@link #onClose}. */
    private static final Map<PopupMenu, PopupMenu.OnDismissListener> CLOSERS = new WeakHashMap<>();

    private GlassMenu() {
    }

    /** Whether Brighter rim on glass menus is on, under Glass menus (D#966). */
    static boolean brightRim() {
        return wanted() && Settings.GLASS_MENU_RIM.get();
    }

    /** Whether Glass dialogs is on, under Glass menus (D#1075). */
    public static boolean glassDialogs() {
        return wanted() && Settings.GLASS_DIALOGS.get();
    }

    /**
     * Puts [window], one of HushGram's own dialogs, on the menus' glass (D#1075): [colour], the dialog's own surface,
     * see-through over a blur and nearly solid where the phone doesn't blur, with the menus' corners and rim. The dim
     * behind a dialog stays, since it's a question waiting on an answer. Counts it under the glass tab bar's family.
     */
    public static void dialogPane(Window window, int colour) {
        Context context = window.getContext();
        boolean blurred = blurs(context);
        boolean bright = brightRim();
        GradientDrawable pane = new GradientDrawable();
        pane.setCornerRadius(dp(context, CORNER_DP));
        pane.setColor(tint(colour, blurred));
        pane.setStroke(Math.max(1, bright ? dp(context, 1) : dp(context, 1) / 2),
                rim(Color.luminance(colour) < 0.5f, bright));
        window.setBackgroundDrawable(pane);
        // A shadow would show through the tint as a dark smudge; the rim draws the edge instead.
        window.setElevation(0);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) window.setBackgroundBlurRadius(blurred ? dp(context, BLUR_DP) : 0);
        HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_DIALOGS);
    }

    /** The pane's rim on a dark screen or a light one, bright or the plain hairline. */
    static int rim(boolean night, boolean bright) {
        if (bright) return night ? BRIGHT_RIM_DARK : BRIGHT_RIM_LIGHT;
        return night ? RIM_DARK : RIM_LIGHT;
    }

    /** Whether Glass menus is on: off while HushGram is paused or its settings aren't read yet. */
    public static boolean wanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.GLASS_MENUS.get();
    }

    /**
     * Shows one of HushGram's own menus, [popup] built for [anchor], as glass while Glass menus is on, else as the
     * plain menu, counting each glass one under the glass tab bar's family, whose section holds the switch.
     */
    public static void pop(PopupMenu popup, View anchor) {
        show(popup, anchor, wanted(), FamilyNames.GLASS_TAB_BAR);
    }

    /**
     * Shows [popup], built for [anchor], as glass when [glass] says so, else as the plain menu. Counts each glass one
     * under [family]. Says whether it showed as glass.
     */
    public static boolean show(PopupMenu popup, View anchor, boolean glass, String family) {
        if (glass) {
            try {
                if (open(popup, anchor, family) != null) {
                    HookStatus.counted(family, COUNT_SHOWN);
                    return true;
                }
            } catch (Throwable failure) {
                HookStatus.threw(family, WHERE, failure);
            }
        }
        popup.show();
        return false;
    }

    /**
     * Has [closed] hear when [popup] closes, shown as glass or plain, in place of the menu's own dismiss listener, which
     * a menu shown as glass never calls. It can be given before or after the menu shows.
     */
    public static void onClose(PopupMenu popup, @Nullable PopupMenu.OnDismissListener closed) {
        popup.setOnDismissListener(closed);
        if (closed == null) CLOSERS.remove(popup);
        else CLOSERS.put(popup, closed);
    }

    /** Closes [popup], as glass or plain. */
    public static void dismiss(@Nullable PopupMenu popup) {
        if (popup == null) return;
        Dialog shown = OPEN.remove(popup);
        if (shown != null) shown.dismiss();
        popup.dismiss();
    }

    /** The glass showing for [popup], or null. For tests. */
    @Nullable
    static Dialog shownFor(PopupMenu popup) {
        Dialog shown = OPEN.get(popup);
        return shown != null && shown.isShowing() ? shown : null;
    }

    /** The lines [popup]'s glass shows, or null when they can't be passed on, as said above. */
    @Nullable
    static List<MenuItem> lines(PopupMenu popup) {
        Menu menu = popup.getMenu();
        List<MenuItem> lines = new ArrayList<>();
        Set<Integer> ids = new HashSet<>();
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            if (!item.isVisible()) continue;
            if (item.hasSubMenu() || !ids.add(item.getItemId())) return null;
            lines.add(item);
        }
        return lines.isEmpty() ? null : lines;
    }

    @Nullable
    private static Dialog open(final PopupMenu popup, View anchor, final String family) {
        Activity activity = TextGrab.ownerOf(anchor, null);
        List<MenuItem> lines = lines(popup);
        if (activity == null || activity.isFinishing() || lines == null || anchor.getWindowToken() == null) return null;
        boolean night = GlassScreens.night(anchor);
        int text = FeedDownloadButton.iconColor(activity);
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(activity, 6);
        list.setPadding(0, pad, 0, pad);
        for (MenuItem item : lines) list.addView(line(activity, item, text, dialog, popup));
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(list);
        dialog.setContentView(scroll);
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        if (window == null) return null;
        int colour = night ? DARK : LIGHT;
        boolean blurred = blurs(activity);
        GradientDrawable pane = new GradientDrawable();
        pane.setCornerRadius(dp(activity, CORNER_DP));
        pane.setColor(tint(colour, blurred));
        boolean bright = brightRim();
        pane.setStroke(Math.max(1, bright ? dp(activity, 1) : dp(activity, 1) / 2), rim(night, bright));
        window.setBackgroundDrawable(pane);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        // A shadow would show through the tint as a dark smudge; the rim draws the edge instead.
        window.setElevation(0);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) window.setBackgroundBlurRadius(blurred ? dp(activity, BLUR_DP) : 0);
        place(window, scroll, anchor);
        dialog.setOnDismissListener(closed -> {
            if (OPEN.get(popup) == dialog) OPEN.remove(popup);
            PopupMenu.OnDismissListener listener = CLOSERS.get(popup);
            if (listener == null) return;
            try {
                listener.onDismiss(popup);
            } catch (Throwable failure) {
                HookStatus.threw(family, WHERE, failure);
            }
        });
        OPEN.put(popup, dialog);
        dialog.show();
        return dialog;
    }

    /** Puts [window] under [anchor], its end edge at the anchor's, or over it where there's no room below. */
    private static void place(Window window, View content, View anchor) {
        Context context = anchor.getContext();
        int screenWide = context.getResources().getDisplayMetrics().widthPixels;
        int screenTall = context.getResources().getDisplayMetrics().heightPixels;
        int gap = dp(context, GAP_DP);
        int widest = Math.max(1, Math.min(dp(context, WIDEST_DP), screenWide - 2 * gap));
        content.measure(View.MeasureSpec.makeMeasureSpec(widest, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int wide = Math.min(widest, Math.max(dp(context, NARROWEST_DP), content.getMeasuredWidth()));
        int tall = Math.min(content.getMeasuredHeight(), screenTall - 2 * gap);
        int[] at = new int[2];
        anchor.getLocationOnScreen(at);
        boolean rtl = anchor.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        int x = rtl ? at[0] : at[0] + anchor.getWidth() - wide;
        x = Math.max(gap, Math.min(x, screenWide - wide - gap));
        int y = at[1] + anchor.getHeight();
        if (y + tall > screenTall - gap) y = Math.max(gap, Math.min(at[1] - tall, screenTall - tall - gap));
        WindowManager.LayoutParams where = window.getAttributes();
        where.gravity = Gravity.TOP | Gravity.LEFT;
        where.x = x;
        where.y = y;
        where.width = wide;
        where.height = tall >= content.getMeasuredHeight() ? ViewGroup.LayoutParams.WRAP_CONTENT : tall;
        where.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        window.setAttributes(where);
    }

    /** One line of the menu: [item]'s icon, title and tick, passing a tap to the menu's listener. */
    private static View line(Context context, final MenuItem item, int text, final Dialog dialog, final PopupMenu popup) {
        LinearLayout line = new LinearLayout(context);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(context, ROW_DP));
        int side = dp(context, 16);
        line.setPadding(side, 0, side, 0);
        line.setTag(item);
        Drawable glyph = item.getIcon();
        if (glyph != null) {
            ImageView icon = new ImageView(context);
            icon.setImageDrawable(glyph);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int size = dp(context, 22);
            LinearLayout.LayoutParams iconAt = new LinearLayout.LayoutParams(size, size);
            iconAt.setMarginEnd(dp(context, 14));
            line.addView(icon, iconAt);
        }
        TextView title = new TextView(context);
        title.setText(item.getTitle());
        title.setTextColor(text);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setMaxLines(2);
        line.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final boolean checkable = item.isCheckable();
        final boolean checked = checkable && item.isChecked();
        if (checked) {
            TextView tick = new TextView(context);
            tick.setText(String.valueOf(TICK));
            tick.setTextColor(text);
            tick.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            tick.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams tickAt = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            tickAt.setMarginStart(dp(context, 12));
            line.addView(tick, tickAt);
        }
        TypedValue ripple = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true) && ripple.resourceId != 0) {
            line.setBackgroundResource(ripple.resourceId);
        }
        boolean enabled = item.isEnabled();
        line.setEnabled(enabled);
        if (!enabled) line.setAlpha(0.4f);
        line.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.Button.class.getName());
                if (checkable) {
                    info.setCheckable(true);
                    info.setChecked(checked);
                }
            }
        });
        line.setOnClickListener(tapped -> {
            dialog.dismiss();
            popup.getMenu().performIdentifierAction(item.getItemId(), 0);
        });
        return line;
    }

    /** Whether the phone blurs what's behind a window right now. */
    static boolean blurs(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false;
        Boolean forTests = blursForTests;
        if (forTests != null) return forTests;
        WindowManager manager = context.getSystemService(WindowManager.class);
        return manager != null && manager.isCrossWindowBlurEnabled();
    }

    /** [colour] as the glass tint: see-through over a blur, nearly solid without one. */
    static int tint(int colour, boolean blurred) {
        return (colour & 0x00FFFFFF) | ((blurred ? GLASS_ALPHA : CLEAR_ALPHA) << 24);
    }

    private static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    /** Forgets every open menu. For tests. */
    static void resetForTests() {
        OPEN.clear();
        CLOSERS.clear();
        blursForTests = null;
    }
}
