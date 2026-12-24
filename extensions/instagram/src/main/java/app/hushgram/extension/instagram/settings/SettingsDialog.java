/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import android.app.Activity;
import android.app.Dialog;
import android.app.DialogFragment;
import android.app.Fragment;
import android.app.FragmentManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import app.hushgram.extension.instagram.direct.MessagesLock;
import app.hushgram.extension.instagram.explore.SearchMapButton;
import app.hushgram.extension.instagram.media.SettingsPause;
import app.hushgram.extension.instagram.misc.Fonts;
import app.hushgram.extension.instagram.misc.GlassTabBar;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;

/**
 * The HushGram screen: a full screen, black dialog with a title bar and the preference list. It is
 * a framework dialog fragment, so it needs no activity of its own and Back closes it.
 */
@SuppressWarnings("deprecation") // Framework fragments are what the shared preference code builds on.
public final class SettingsDialog extends DialogFragment {
    /**
     * The preference list's container. Fixed, because the child manager saves the page with this
     * id and puts it back into a view with the same id after rotation or process recreation.
     * Outside both the generated-id range and aapt's 0x7f ids, as is the restart bar's below.
     */
    static final int CONTAINER_ID = 0x48474301;
    /** The bar under the page that restarts Instagram while a change waits on it. */
    static final int RESTART_ID = 0x48474302;
    /** The bar under the page with Undo, after Reset to defaults (#970), and its Undo. */
    static final int UNDO_ID = 0x48474303;
    static final int UNDO_ACTION_ID = 0x48474304;
    /** How long Undo stays when a screen reader asks for no more time than usual. */
    static final int UNDO_SHOWN_MS = 8000;
    private static final String PAGE_FAILED = "hushgram.page_failed";
    /** The argument naming the inline section to expand after Restart now. */
    static final String START_PAGE = "hushgram_start_page";
    private boolean failed;
    private boolean loading;
    /** Put back over a screen that can't draw text yet, so closing without building anything. */
    private boolean closing;
    private Button retry;
    private TextView heading;
    private TextView restart;
    private LinearLayout undoBar;
    private final Handler undoTimer = new Handler(Looper.getMainLooper());
    private final Runnable undoExpires = this::hideUndo;
    private ImageButton backArrow;
    /** Whether this screen counts as up for the settings' own colours. */
    private boolean countedOpen;
    /** The lock's checks on this dialog's window while it's started. */
    private Window lockWindow;
    private ViewTreeObserver.OnPreDrawListener lockDraw;
    private ViewTreeObserver.OnWindowFocusChangeListener lockFocus;
    /** The picked font's check on this dialog's window while it's started. */
    private Window fontWindow;
    private FontDraw fontDraw;
    /** The audio focus this screen holds while it's started, so the feed behind it goes quiet. */
    private AudioManager quietAudio;
    private AudioFocusRequest quietFocus;
    private long quietSince;
    private int quietRetakes;
    static final long QUIET_RETAKE_WINDOW_MS = 6000;
    static final long QUIET_RETAKE_DELAY_MS = 300;
    static final int QUIET_RETAKES = 2;

    /**
     * The screen, expanding the section whose row has the key [page]. Null or a key no row
     * has opens the first page, as the screen always does.
     */
    static SettingsDialog onPage(@androidx.annotation.Nullable String page) {
        SettingsDialog dialog = new SettingsDialog();
        if (page != null && !page.isEmpty()) {
            Bundle arguments = new Bundle();
            arguments.putString(START_PAGE, page);
            dialog.setArguments(arguments);
        }
        return dialog;
    }

    /** The page this screen was asked to open on, or null. Only a fresh page reads it, not one put back. */
    @androidx.annotation.Nullable
    String startPage() {
        Bundle arguments = getArguments();
        return arguments == null ? null : arguments.getString(START_PAGE);
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        // Before anything is built: Light settings page keeps to this screen (#762), and
        // Instagram settings page takes the screen's dark or light (#797).
        ScreenColors.followNight(getActivity());
        countOpen(true);
        failed = savedInstanceState != null && savedInstanceState.getBoolean(PAGE_FAILED);
        try {
            super.onCreate(savedInstanceState);
        } catch (Exception failure) {
            // Fragment.onCreate restores child constructors before our view exists.
            // Finish the dialog's own initialization without retrying the failed saved child.
            super.onCreate(null);
            failed = true;
            Logger.printException(() -> "Could not restore the preference list", failure);
        }
        setStyle(STYLE_NO_TITLE, ScreenColors.current().theme());
    }

    @Override
    public void onDestroy() {
        countOpen(false);
        GlassTabBar.settingsClosed(getActivity());
        super.onDestroy();
    }

    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        Dialog dialog = new Dialog(getActivity(), getTheme()) {
            // Back clears an active search before dismissing settings. Android 13 and up
            // route the gesture here too, through the dialog's own back callback.
            @Override
            @SuppressWarnings("deprecation")
            public void onBackPressed() {
                if (closeCategory()) return;
                super.onBackPressed();
            }
        };
        Window window = dialog.getWindow();
        if (window != null) {
            ScreenColors palette = ScreenColors.current();
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(palette.background));
            // The bar icons wait for onStart: the window has no decor view yet.
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            // With three-button navigation Android lays a grey scrim under the buttons; the
            // screen is black edge to edge, so the scrim only shows as a grey band. Android 9 has
            // no scrim to turn off.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.setNavigationBarContrastEnforced(false);
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        return dialog;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup parent, Bundle savedInstanceState) {
        // Put back over a screen that still has Instagram's launcher theme (a relaunch), the
        // first TextView would throw. Build nothing, close in onActivityCreated, and open again
        // once a screen can draw it.
        if (!SettingsEntry.drawsText.test(getContext())) {
            Logger.printInfo(() -> "Settings closed over a screen whose theme can't draw text yet");
            closing = true;
            return new FrameLayout(getContext());
        }
        ScreenColors palette = ScreenColors.current();
        LinearLayout root = new LinearLayout(getContext()) {
            /**
             * Focus that arrives from nowhere (the first key press, a field giving its focus up) goes
             * to the page's rows before the Back arrow above them.
             */
            @Override
            protected boolean onRequestFocusInDescendants(int direction, android.graphics.Rect previous) {
                View page = findViewById(CONTAINER_ID);
                if (previous == null && page != null && page.requestFocus(direction)) return true;
                return super.onRequestFocusInDescendants(direction, previous);
            }
        };
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(palette.background);
        // The picked Settings language's way, so English on an Arabic phone reads left to right (#947).
        root.setLayoutDirection(rightToLeft() ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);

        LinearLayout bar = new LinearLayout(getContext());
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        // Start and end, not left and right: in a right-to-left language the bar is mirrored.
        bar.setPaddingRelative(dp(4), dp(4), dp(18), dp(4));

        ImageButton back = new ImageButton(getContext());
        backArrow = back;
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        paintBack(back, palette);
        back.setMinimumWidth(dp(48));
        back.setMinimumHeight(dp(48));
        back.setContentDescription(L10n.t(getContext(), "Back"));
        // A screen reader calls it a button, as it would the back arrow of any other screen.
        back.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        back.setOnClickListener(v -> {
            if (closeCategory()) return;
            SettingsEntry.onClosedByUser();
            dismissAllowingStateLoss();
        });
        bar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        TextView title = new TextView(getContext());
        heading = title;
        // HushGram, or the name typed for the page's header (#872).
        title.setText(SettingsHeader.name());
        ShimmerTitle.wear(title);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setPaddingRelative(dp(8), 0, 0, 0);
        // Next to the back arrow in a right-to-left layout too, not at the bar's far end.
        title.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        title.setAccessibilityHeading(true);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(bar);

        FrameLayout container = new FrameLayout(getContext());
        container.setId(CONTAINER_ID);
        root.addView(container, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(undoBar(palette), restartBarSpace());
        root.addView(restartBar(), restartBarSpace());

        keepOffTheBars(root);
        // A newly opened screen must not steal focus and raise the keyboard.
        FocusRest.on(root);
        root.requestFocus();
        return root;
    }

    /**
     * Instagram targets a recent API, so its windows are edge to edge: keeps the bars off [root]'s
     * content. The keyboard too, since nothing resizes an edge-to-edge window for it: the search
     * field, the matches under it and Restart now sat behind the keys (S25, 2026-10-13).
     */
    static void keepOffTheBars(View root) {
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            } else {
                // Android 9 and 10 report the bars through the calls Android 11 replaced.
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
    }

    /**
     * Restart now, under the page and off until a change waits on a restart. As the page's first
     * row it was two screens above a switch far down a long page, and putting it in moved every
     * row under the finger (S25, 2026-10-13). Down here it's in view on every page, and the page
     * only gets shorter from the bottom.
     */
    private TextView restartBar() {
        TextView bar = new TextView(getContext());
        restart = bar;
        bar.setId(RESTART_ID);
        bar.setText(L10n.t(getContext(), "Tap to apply changes"));
        bar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        bar.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        // In the middle of the bar (Matt, 2026-12-03). The text centres between the glyph's tile and
        // the chevron, so both ends keep the same padding and paintRestart gives the chevron the
        // tile's width: the gap on each side matches and the middle of the text is the bar's.
        bar.setGravity(Gravity.CENTER);
        bar.setMinHeight(dp(56));
        bar.setPaddingRelative(dp(16), dp(12), dp(16), dp(12));
        bar.setCompoundDrawablePadding(dp(14));
        paintRestart(bar);
        bar.setFocusable(true);
        bar.setClickable(true);
        bar.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        bar.setOnClickListener(v -> {
            Fragment page = getChildFragmentManager().findFragmentById(CONTAINER_ID);
            if (page instanceof HushgramPreferenceFragment) ((HushgramPreferenceFragment) page).restartNow();
        });
        bar.setVisibility(View.GONE);
        return bar;
    }

    /** The Back arrow in [palette]'s title colour, mirrored in a right-to-left language. */
    private void paintBack(ImageButton back, ScreenColors palette) {
        android.graphics.drawable.Drawable arrow = SettingsIcons.icon(getContext(), SettingsIcons.BACK, palette.title);
        arrow.setBounds(0, 0, dp(24), dp(24));
        arrow.setLayoutDirection(rightToLeft() ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        back.setImageDrawable(arrow);
        back.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ScreenColors.half(palette.heading)), null,
                new android.graphics.drawable.ColorDrawable(Color.WHITE)));
    }

    /** Restart now's green (Material green 800): white text on it stays above 4.5:1. */
    static final int RESTART_GREEN = 0xFF2E7D32;
    /** The see-through white the glyph's tile and the press ripple use on that green. */
    static final int RESTART_TINT = 0x40FFFFFF;

    /**
     * Restart now's colours: a solid green button in every look, with white bold text, the restart
     * glyph on a lighter tile and a white chevron, so a change that waits on a restart stands out
     * from the rows above it (#970 had it as a row-coloured card; Matt, 2026-12-03, asked for it
     * green and more obviously important). The page's look no longer changes it.
     */
    private void paintRestart(TextView bar) {
        bar.setTextColor(Color.WHITE);
        android.graphics.drawable.Drawable glyph = SettingsIcons.icon(getContext(), SettingsIcons.TOOLS, Color.WHITE);
        int inset = dp(CategoryTiles.GLYPH_INSET_DP);
        android.graphics.drawable.LayerDrawable tile = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                CategoryTiles.tile(getContext(), RESTART_TINT),
                new android.graphics.drawable.InsetDrawable(glyph, inset)});
        tile.setBounds(0, 0, dp(CategoryTiles.TILE_DP), dp(CategoryTiles.TILE_DP));
        ScreenColors.Chevron chevron = new ScreenColors.Chevron(Color.WHITE, dp(2), 0);
        // As wide as the tile, so the centred text sits in the middle of the bar. The chevron draws
        // in the middle of its bounds, the same distance from its edge as the tile's middle.
        chevron.setBounds(0, 0, dp(CategoryTiles.TILE_DP), dp(24));
        bar.setCompoundDrawablesRelative(tile, null, chevron, null);
        android.graphics.drawable.GradientDrawable surface = new android.graphics.drawable.GradientDrawable();
        surface.setColor(RESTART_GREEN);
        surface.setCornerRadius(dp(ScreenColors.CARD_RADIUS_DP));
        bar.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(RESTART_TINT), surface, surface));
        bar.setElevation(dp(6));
    }

    /**
     * Undo after Reset to defaults (#970), under the page like Restart now, so the rows stay where
     * they are when it comes and goes. It goes by itself after a while, longer when the phone's
     * accessibility settings ask for more time to act.
     */
    private LinearLayout undoBar(ScreenColors palette) {
        LinearLayout bar = new LinearLayout(getContext());
        undoBar = bar;
        bar.setId(UNDO_ID);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPaddingRelative(dp(16), dp(4), dp(4), dp(4));
        bar.setMinimumHeight(dp(56));
        TextView message = new TextView(getContext());
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        message.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        // Said when it comes in, as a snackbar is.
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        bar.addView(message, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView undo = new TextView(getContext());
        undo.setId(UNDO_ACTION_ID);
        undo.setText(L10n.t(getContext(), "Undo"));
        undo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        undo.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        undo.setGravity(Gravity.CENTER);
        undo.setMinWidth(dp(64));
        undo.setMinimumWidth(dp(64));
        undo.setMinHeight(dp(48));
        undo.setMinimumHeight(dp(48));
        undo.setPaddingRelative(dp(16), 0, dp(16), 0);
        undo.setFocusable(true);
        undo.setClickable(true);
        undo.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        bar.addView(undo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        paintUndo(bar, palette);
        bar.setVisibility(View.GONE);
        return bar;
    }

    private void paintUndo(LinearLayout bar, ScreenColors palette) {
        android.graphics.drawable.GradientDrawable surface = new android.graphics.drawable.GradientDrawable();
        surface.setColor(palette.rows);
        surface.setCornerRadius(dp(ScreenColors.CARD_RADIUS_DP));
        surface.setStroke(Math.max(1, dp(1)), palette.flat ? palette.outline : palette.divider);
        bar.setBackground(surface);
        bar.setElevation(dp(4));
        ((TextView) bar.getChildAt(0)).setTextColor(palette.title);
        TextView undo = bar.findViewById(UNDO_ACTION_ID);
        undo.setTextColor(ScreenColors.dimmedWhenDisabled(palette.heading));
        android.graphics.drawable.GradientDrawable focus = new android.graphics.drawable.GradientDrawable();
        focus.setColor(Color.TRANSPARENT);
        focus.setCornerRadius(dp(12));
        focus.setStroke(dp(2), palette.interactionOutline(Color.TRANSPARENT));
        undo.setBackground(new android.graphics.drawable.RippleDrawable(
                ScreenColors.interactionRipple(palette.heading), focus, null).mutate());
    }

    /** Shows [message] with Undo under the page; a tap on Undo runs [undo] and takes the bar away. */
    void showUndo(CharSequence message, Runnable undo) {
        LinearLayout bar = undoBar;
        if (bar == null) return;
        ((TextView) bar.getChildAt(0)).setText(message);
        bar.findViewById(UNDO_ACTION_ID).setOnClickListener(tapped -> {
            hideUndo();
            undo.run();
        });
        bar.setVisibility(View.VISIBLE);
        undoTimer.removeCallbacks(undoExpires);
        int shown = UNDO_SHOWN_MS;
        android.view.accessibility.AccessibilityManager accessibility = getContext() == null ? null
                : getContext().getSystemService(android.view.accessibility.AccessibilityManager.class);
        if (accessibility != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            shown = accessibility.getRecommendedTimeoutMillis(UNDO_SHOWN_MS,
                    android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT
                            | android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS);
        }
        undoTimer.postDelayed(undoExpires, shown);
    }

    /** Takes Undo away, if it's there. */
    void hideUndo() {
        undoTimer.removeCallbacks(undoExpires);
        LinearLayout bar = undoBar;
        if (bar == null || bar.getVisibility() == View.GONE) return;
        bar.setVisibility(View.GONE);
        bar.findViewById(UNDO_ACTION_ID).setOnClickListener(null);
    }

    /** Whether Undo is under the page, for the tests. */
    boolean undoShown() {
        return undoBar != null && undoBar.getVisibility() == View.VISIBLE;
    }

    /**
     * Paints this screen's own parts again after Black or Light settings page flipped (#762): the
     * page, the window under it, the bar icons, Back and Restart now. The rows repaint themselves.
     */
    void repaint() {
        View root = getView();
        if (closing || root == null) return;
        ScreenColors palette = ScreenColors.current();
        root.setBackgroundColor(palette.background);
        Dialog dialog = getDialog();
        Window window = dialog == null ? null : dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(palette.background));
            palette.paintBars(window);
        }
        if (backArrow != null) paintBack(backArrow, palette);
        if (restart != null) paintRestart(restart);
        if (undoBar != null) paintUndo(undoBar, palette);
        if (heading != null) heading.invalidate();
    }

    private LinearLayout.LayoutParams restartBarSpace() {
        LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        // The cards' and the search field's 18dp side inset, so the bar lines up with them.
        space.setMargins(dp(18), dp(8), dp(18), dp(8));
        return space;
    }

    /** Shows the bar that restarts Instagram while [owed], and takes it off once nothing waits. */
    void showRestart(boolean owed) {
        TextView bar = restart;
        if (bar != null) bar.setVisibility(owed ? View.VISIBLE : View.GONE);
    }

    /**
     * Shows the search title, and HushGram again for null. While [pageHeader], the page's own header
     * has HushGram's name and icon on the screen, so the bar leaves the name off rather than show it
     * twice. Once the header scrolls away the bar names the screen again. Runs on every scroll.
     */
    void showTitle(@androidx.annotation.Nullable CharSequence title, boolean pageHeader) {
        TextView bar = heading;
        if (bar == null) return;
        CharSequence text = title == null ? SettingsHeader.name() : title;
        // A new text asks for a layout, which a scroll in the middle of one shouldn't.
        if (!TextUtils.equals(text, bar.getText())) bar.setText(text);
        // Invisible rather than gone, so the bar keeps its height and a search doesn't move the rows.
        int shown = title == null && pageHeader ? View.INVISIBLE : View.VISIBLE;
        if (bar.getVisibility() != shown) bar.setVisibility(shown);
    }

    /** Clears a search before Back closes the dialog. Expanding a section adds no Back level. */
    private boolean closeCategory() {
        Fragment page = getChildFragmentManager().findFragmentById(CONTAINER_ID);
        return page instanceof HushgramPreferenceFragment && ((HushgramPreferenceFragment) page).closeCategory();
    }

    @Override
    public void onCancel(android.content.DialogInterface dialog) {
        // Back key or a tap outside: the person closed it.
        SettingsEntry.onClosedByUser();
        super.onCancel(dialog);
    }

    @Override
    public void onDismiss(android.content.DialogInterface dialog) {
        super.onDismiss(dialog);
        GhostHeaderButton.settingsClosed();
        SearchMapButton.settingsClosed();
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        // Keep the restored child's identity and pending activity result, but defer its view
        // until openPage can catch construction failures. Framework restoration would otherwise
        // build that view after this callback and before onResume, outside the recovery boundary.
        FragmentManager manager = getChildFragmentManager();
        Fragment restored = manager.findFragmentById(CONTAINER_ID);
        if (restored != null && !restored.isDetached()) manager.beginTransaction().detach(restored).commitNow();
        // Closing over an unthemed screen: the failure page's text would throw the same way.
        if (failed && !closing) showFailure(view);
    }

    @Override
    public void onActivityCreated(Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);
        // Closing drops the dialog, and DialogFragment hands it the view only here, so closing
        // any sooner left it a null dialog to set up.
        if (closing) {
            dismissAllowingStateLoss();
            SettingsEntry.reopenOnceThemed(getActivity());
        }
    }

    @Override
    public void onStart() {
        ScreenColors.followNight(getActivity());
        countOpen(true);
        super.onStart();
        Dialog shown = getDialog();
        if (shown != null) ScreenColors.current().paintBars(shown.getWindow());
        watchLock();
        watchFont();
        quietFeed();
        SettingsPause.opened();
        ShortcutCover.offOnceDrawn(getDialog());
    }

    @Override
    public void onStop() {
        unwatchLock();
        unwatchFont();
        unquietFeed();
        // The video under the settings plays again once they close (#762). A stop under them
        // (Home, another app) keeps it paused for when they close, and a finishing screen has
        // nothing left to play.
        Activity activity = getActivity();
        if (isRemoving()) SettingsPause.closed();
        else if (activity == null || activity.isFinishing()) SettingsPause.dropped();
        else SettingsPause.hidden();
        super.onStop();
        countOpen(false);
    }

    /**
     * Counts this screen as up for {@link ScreenColors#current()}, from onCreate, so the page
     * builds in its own colours, until it stops or goes. A dialog over the Instagram screen that
     * covers stopped settings keeps its own look (#762).
     */
    private void countOpen(boolean open) {
        if (open == countedOpen) return;
        countedOpen = open;
        if (open) ScreenColors.settingsOpened();
        else ScreenColors.settingsClosed();
    }

    /**
     * A feed video kept playing its sound under this screen (#725): it's a dialog, so the feed
     * behind it never pauses. Holding the audio focus while the screen shows quiets Instagram's
     * players the way a call or another app does, and their sound comes back when it closes.
     */
    private void quietFeed() {
        if (quietFocus != null) return;
        try {
            Activity activity = getActivity();
            AudioManager audio = activity == null ? null
                    : activity.getApplicationContext().getSystemService(AudioManager.class);
            if (audio == null) return;
            AudioFocusRequest request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_UNKNOWN)
                            .build())
                    .setOnAudioFocusChangeListener(this::quietFocusChanged, new Handler(Looper.getMainLooper()))
                    .build();
            if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return;
            quietAudio = audio;
            quietFocus = request;
            quietSince = SystemClock.uptimeMillis();
            quietRetakes = 0;
        } catch (Exception ex) {
            Logger.printException(() -> "Settings: could not quiet the feed", ex);
        }
    }

    /**
     * When the page opens through an intent (the restart button lands back here), Instagram's
     * activity pauses and resumes under it, and the feed starts its video again about a second and a
     * half later, asking for the focus back with sound on. Taking it back once more right after quiets
     * that video too. Only in the first seconds and only twice, so a music app the user starts while
     * the page is open keeps playing.
     */
    private void quietFocusChanged(int change) {
        if (change >= 0) return;
        AudioManager audio = quietAudio;
        AudioFocusRequest request = quietFocus;
        if (audio == null || request == null) return;
        if (!retakesQuiet(SystemClock.uptimeMillis() - quietSince, quietRetakes)) return;
        quietRetakes++;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (quietFocus != request) return;
            try {
                audio.requestAudioFocus(request);
            } catch (Exception ex) {
                Logger.printException(() -> "Settings: could not quiet the feed again", ex);
            }
        }, QUIET_RETAKE_DELAY_MS);
    }

    /** Whether a focus lost {@code sinceOpen} ms after the page took it, {@code retaken} times already, is taken back. */
    static boolean retakesQuiet(long sinceOpen, int retaken) {
        return sinceOpen >= 0 && sinceOpen <= QUIET_RETAKE_WINDOW_MS && retaken < QUIET_RETAKES;
    }

    private void unquietFeed() {
        AudioManager audio = quietAudio;
        AudioFocusRequest request = quietFocus;
        quietAudio = null;
        quietFocus = null;
        if (audio == null || request == null) return;
        try {
            audio.abandonAudioFocusRequest(request);
        } catch (Exception ex) {
            Logger.printException(() -> "Settings: could not give the sound back", ex);
        }
    }

    /**
     * With the font patch in the build, this screen's text follows the font picked for Instagram's
     * (the #166 thread): each frame first puts any text not in it yet in it, rows scrolled in and
     * pages opened later included.
     */
    private void watchFont() {
        Dialog dialog = getDialog();
        Window window = dialog == null ? null : dialog.getWindow();
        if (window == null || fontDraw != null || !PatchFamily.FONT.inBuild()) return;
        try {
            FontDraw draw = new FontDraw(window.getDecorView());
            window.getDecorView().getViewTreeObserver().addOnPreDrawListener(draw);
            fontDraw = draw;
            fontWindow = window;
        } catch (Exception failure) {
            Logger.printException(() -> "Settings: could not follow the picked font", failure);
        }
    }

    private void unwatchFont() {
        Window window = fontWindow;
        FontDraw draw = fontDraw;
        fontWindow = null;
        fontDraw = null;
        if (window == null || draw == null) return;
        try {
            ViewTreeObserver observer = window.getDecorView().getViewTreeObserver();
            if (observer.isAlive()) observer.removeOnPreDrawListener(draw);
        } catch (Exception failure) {
            Logger.printException(() -> "Settings: could not stop following the picked font", failure);
        }
    }

    /**
     * Puts the text under [root] in the picked font before a frame draws. A frame that changed some
     * is held back, so the text measures in its new font before it shows, but never two in a row,
     * so a view that keeps putting its own font back can't stop the screen drawing.
     */
    static final class FontDraw implements ViewTreeObserver.OnPreDrawListener {
        private final View root;
        private boolean heldBack;

        FontDraw(View root) {
            this.root = root;
        }

        @Override
        public boolean onPreDraw() {
            boolean changed = Fonts.under(root) > 0;
            boolean draw = !changed || heldBack;
            heldBack = !draw;
            return draw;
        }
    }

    /**
     * Kept open across a leave, or put back after a turn or a restart, these settings can outlast
     * the unlock that let them open, and the lock's cover over Instagram is under this window. So
     * this window is checked before each frame and when it gets the focus back, and covered while
     * the lock is locked (Lock your messages and Lock all of Instagram).
     */
    private void watchLock() {
        Dialog dialog = getDialog();
        Activity activity = getActivity();
        Window window = dialog == null ? null : dialog.getWindow();
        if (window == null || activity == null || lockDraw != null) return;
        try {
            ViewTreeObserver.OnPreDrawListener draw = () -> {
                guard(activity, window);
                return true;
            };
            ViewTreeObserver.OnWindowFocusChangeListener focus = hasFocus -> {
                if (hasFocus) guard(activity, window);
            };
            ViewTreeObserver observer = window.getDecorView().getViewTreeObserver();
            observer.addOnPreDrawListener(draw);
            observer.addOnWindowFocusChangeListener(focus);
            lockDraw = draw;
            lockFocus = focus;
            lockWindow = window;
            guard(activity, window);
        } catch (Exception failure) {
            Logger.printException(() -> "Settings: could not watch the lock", failure);
        }
    }

    /**
     * The lock's check on this window. While covered, whatever the page had open over itself is
     * closed: a list or a row's choices left up across a leave would sit over the cover, and the
     * hidden chats list would still name them and still show one again. It also holds the focus, so
     * the lock's ask waits for it to go.
     */
    private void guard(Activity activity, Window window) {
        if (!MessagesLock.guardSettings(activity, window)) return;
        try {
            Fragment page = getChildFragmentManager().findFragmentById(CONTAINER_ID);
            if (page instanceof HushgramPreferenceFragment) ((HushgramPreferenceFragment) page).closeDialogs();
        } catch (Exception failure) {
            Logger.printException(() -> "Settings: could not close what was open over them", failure);
        }
    }

    private void unwatchLock() {
        Window window = lockWindow;
        ViewTreeObserver.OnPreDrawListener draw = lockDraw;
        ViewTreeObserver.OnWindowFocusChangeListener focus = lockFocus;
        lockWindow = null;
        lockDraw = null;
        lockFocus = null;
        if (window == null) return;
        try {
            ViewTreeObserver observer = window.getDecorView().getViewTreeObserver();
            if (!observer.isAlive()) return;
            if (draw != null) observer.removeOnPreDrawListener(draw);
            if (focus != null) observer.removeOnWindowFocusChangeListener(focus);
        } catch (Exception failure) {
            Logger.printException(() -> "Settings: could not stop watching the lock", failure);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        // At onViewCreated the child manager is only CREATED. Its view construction would
        // happen later, outside our catch. At resume commitNow also constructs the child view.
        if (failed) {
            if (retry != null) retry.setEnabled(canOpenPage(getView()));
        } else {
            openPage(getView());
        }
    }

    @Override
    public void onPause() {
        if (retry != null) retry.setEnabled(false);
        super.onPause();
    }

    @Override
    public void onSaveInstanceState(Bundle outState) {
        outState.putBoolean(PAGE_FAILED, failed);
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onDestroyView() {
        retry = null;
        heading = null;
        restart = null;
        undoTimer.removeCallbacks(undoExpires);
        undoBar = null;
        backArrow = null;
        super.onDestroyView();
    }

    private boolean canOpenPage(View owner) {
        return owner != null && owner == getView() && !closing && isAdded() && isResumed()
                && !isRemoving() && !isDetached() && getActivity() != null
                && !getActivity().isFinishing() && !getActivity().isDestroyed()
                && getDialog() != null && getDialog().isShowing()
                && !getFragmentManager().isStateSaved()
                && !getChildFragmentManager().isStateSaved()
                && !getChildFragmentManager().isDestroyed();
    }

    private void openPage(View owner) {
        if (loading || !canOpenPage(owner)) return;
        loading = true;
        boolean recovering = failed;
        FrameLayout container = owner.findViewById(CONTAINER_ID);
        FragmentManager manager = getChildFragmentManager();
        try {
            Fragment child = manager.findFragmentById(CONTAINER_ID);
            if (failed && child != null) {
                manager.beginTransaction().remove(child).commitNow();
                child = null;
            }
            if (child == null) {
                container.removeAllViews();
                manager.beginTransaction()
                        .replace(CONTAINER_ID, new HushgramPreferenceFragment())
                        .commitNow();
            } else if (child.isDetached()) {
                manager.beginTransaction().attach(child).commitNow();
            }
            failed = false;
            retry = null;
            if (recovering) {
                View list = container.findViewById(android.R.id.list);
                if (list != null) list.requestFocus();
                TextView barTitle = heading;
                owner.post(() -> {
                    if (!canOpenPage(owner) || failed || heading != barTitle) return;
                    // The bar's title, or the header's name while the page shows it in its place.
                    View pageHeading = barTitle.getVisibility() == View.VISIBLE
                            ? barTitle : container.findViewWithTag(SettingsHeader.NAME);
                    if (pageHeading != null) {
                        pageHeading.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
                    }
                });
            }
        } catch (Exception ex) {
            failed = true;
            Logger.printException(() -> "Could not show the preference list", ex);
            try {
                Fragment partial = manager.findFragmentById(CONTAINER_ID);
                if (partial != null) manager.beginTransaction().remove(partial).commitNow();
            } catch (Exception cleanup) {
                Logger.printException(() -> "Could not remove the failed preference list", cleanup);
            }
            // A throw from onViewCreated can leave a view attached before the fragment has
            // reached ACTIVITY_CREATED, so removal alone doesn't necessarily remove that view.
            container.removeAllViews();
            showFailure(owner);
        } finally {
            loading = false;
        }
    }

    private void showFailure(View owner) {
        // No page, so no header: the bar names the screen again.
        showTitle(null, false);
        ScreenColors palette = ScreenColors.current();
        ScrollView scroll = new ScrollView(getContext());
        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPaddingRelative(dp(32), dp(64), dp(32), dp(24));
        android.widget.ImageView icon = new android.widget.ImageView(getContext());
        icon.setImageDrawable(SettingsIcons.icon(getContext(), SettingsIcons.PRIVACY, palette.heading));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams iconSize = new LinearLayout.LayoutParams(dp(64), dp(64));
        iconSize.bottomMargin = dp(24);
        content.addView(icon, iconSize);
        TextView title = new TextView(getContext());
        title.setText(L10n.t(getContext(), "Settings couldn't open"));
        ShimmerTitle.wear(title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER);
        title.setAccessibilityHeading(true);
        content.addView(title);
        TextView explanation = new TextView(getContext());
        explanation.setText(L10n.t(getContext(), "Try again, or go back to Instagram."));
        explanation.setTextColor(palette.summary);
        explanation.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        explanation.setGravity(Gravity.CENTER);
        explanation.setPaddingRelative(0, dp(16), 0, dp(16));
        content.addView(explanation);
        Button button = new Button(getContext());
        button.setText(L10n.t(getContext(), "Retry"));
        ScreenColors.styleAction(button, true);
        button.setEnabled(canOpenPage(owner));
        button.setOnClickListener(v -> {
            if (retry == button && failed) openPage(owner);
        });
        retry = button;
        content.addView(button, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Button back = new Button(getContext());
        back.setText(L10n.t(getContext(), "Back"));
        ScreenColors.styleAction(back, false);
        back.setOnClickListener(v -> {
            SettingsEntry.onClosedByUser();
            dismissAllowingStateLoss();
        });
        LinearLayout.LayoutParams backSize = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        backSize.topMargin = dp(8);
        content.addView(back, backSize);
        scroll.addView(content);
        scroll.setAccessibilityPaneTitle(title.getText());
        ((FrameLayout) owner.findViewById(CONTAINER_ID)).addView(scroll,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
        button.requestFocus();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics()));
    }

    /** Whether these screens read right to left (the picked language's way, or the phone's), so the way back points right. */
    private boolean rightToLeft() {
        return L10n.rightToLeft(getContext());
    }
}
