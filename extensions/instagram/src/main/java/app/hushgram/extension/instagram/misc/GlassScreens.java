/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.direct.GlassChat;
import app.hushgram.extension.instagram.feed.GlassTopBar;
import app.hushgram.extension.instagram.reels.HomeHeader;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Part of the "Glass tab bar" patch: the liquid glass on the screens round the tab bar (#912). It watches the
 * resumed activity, like {@link GlassChat}, and changes no Instagram code. Each piece has its own switch:
 *
 * <ul>
 *   <li>Glass discs on Home's header buttons, HushGram's own included: each button in the header's two rows
 *       wears the disc a chat's header buttons wear ({@link GlassChat#putDisc}).</li>
 *   <li>Frosted story edges: the bottom of a story's picture or video blurs softly over the reply bar, and its
 *       like, comments and share buttons wear discs.</li>
 *   <li>Frosted reel edges: the top of a reel, under the status bar where it runs under it, and its bottom blur
 *       softly, and the reel keeps its size and crop. The Add comment bar under a reel takes a glass pill. A reel
 *       plays in a TextureView, and drawing one a second time froze it on its cover (#222), so the blur is the
 *       video's own render effect, masked to the edges, never a second drawing. That needs Android 12; before it
 *       the edges get a soft shade instead.</li>
 *   <li>Frosted screen edges on Home and Search: the bottom of the screen, round the tab bar, and the top just
 *       under Home's header or Search's bar blur softly, the way the glass tab bar records what's under it
 *       ({@link GlassTabBar#drawLeavingOutSurfaces}), with videos left out. Search's box takes a glass pill.</li>
 *   <li>Frosted edges on Activity (#966): the same bands on Activity, the screen the heart opens, the top one
 *       just under its bar. On a phone that bar is Instagram's own top bar over every pushed screen, on a tablet
 *       the one Activity draws itself; Activity's list is told apart by the box Instagram puts it in. On 458 the
 *       heart opens Activity with the tab bar hidden, so the top band goes on alone, under Instagram's top bar.</li>
 *   <li>Frosted edges under the Messages inbox's and a profile's top bars (#1070), with See-through top bar on:
 *       those bars sit above their lists, so there's nothing under them to blur, and the list blurs softly instead
 *       just under the bar as it scrolls up to it, the top band alone. Search's bar is left to Frosted edges on Home
 *       and Search (#1000).</li>
 *   <li>Glass top bars on Explore, profiles and Messages (#1285): Search's bar over Explore and a profile's top bar
 *       take the glass of Home's see-through top bar ({@link GlassTopBar#glazeBar}), each where its screen draws
 *       something under it, so what scrolls up under the bar shows blurred in it. Nothing is moved there, so nothing
 *       gets covered. Instagram slides those two bars away as the screen scrolls, so a glazed one is kept in place
 *       while its glass shows ({@link GlassTopBar#pinned}), a profile's until its tabs reach under it. The Messages
 *       inbox's bar sits above its Compose list of chats on 460, so the list is pulled up under it and its content
 *       padded by the bar's height ({@link GlassTopBar#glazeInbox}): the search row and the first chat still show whole
 *       below the bar and scroll up under it blurred. Where Instagram already lays the chats out under its floating
 *       inbox bar, the bar is glazed as it is. Without the patch's hook on that list's padding the inbox's bar is
 *       left as Instagram draws it.</li>
 *   <li>Glass sheets: while a bottom sheet such as comments or share is up, its background turns see-through
 *       and the screen under it, a playing reel included, blurs live behind it on Android 12 and newer. A screen
 *       holding a SurfaceView, such as a feed video, isn't blurred, since a blurred layer hides the video's hole
 *       in the window; the sheet still turns see-through.</li>
 * </ul>
 *
 * <p>Every piece comes off when its switch goes off or HushGram is paused, and anything thrown leaves the
 * screen as Instagram drew it. Main thread.
 */
public final class GlassScreens {
    static final String HOOK = "glass screens";
    static final String COUNT_HOME_DISCS = "Home header buttons given a disc";
    static final String COUNT_STORY_DISCS = "story buttons given a disc";
    static final String COUNT_EDGES = "frosted edges put on";
    static final String COUNT_BANDS = "frosted screen edges put on";
    static final String COUNT_SHEETS = "sheets made see-through";
    static final String COUNT_SHEET_BLURS = "screens blurred behind a sheet";
    static final String COUNT_SHEET_VIDEO = "screens left sharp behind a sheet, a video in them";
    static final String COUNT_ACTIVITY_BAND = "frosted edges put on Activity";

    /** Home's header, and the two rows of buttons in it on 457 (the patched {@link HomeHeader} rows come first). */
    static final String HOME_BAR = "main_feed_action_bar";
    static final String[] HOME_ROWS = {"action_bar_buttons_container_left", "action_bar_buttons_container_right"};
    /**
     * A story's picture or video, and the buttons beside its reply bar: like, the comments button Instagram added to
     * stories (#1083), and share.
     */
    static final String STORY_MEDIA = "reel_viewer_media_container";
    static final String[] STORY_BUTTONS = {"toolbar_like_button", "toolbar_comment_button", "toolbar_reshare_button"};
    /** The Add comment bar under a reel (#648). */
    static final String REEL_BOX = "comment_composer_inner_layout";
    /** Search's box, by the names Instagram's Search screens give it, the first one on screen wins. */
    static final String[] SEARCH_BOXES = {"explore_action_bar_container", "action_bar_search_hints_text_layout",
            "inline_search_box", "search_bar_rounded_background", "search_box"};
    /**
     * Search's own top bar over Explore. Its frosted band is Frosted edges on Home and Search's alone, so it stays off
     * with that switch off whatever See-through top bar says (#1000).
     */
    static final String EXPLORE_BAR = "explore_action_bar";
    /** The bars holding Search's box: Explore's own, and the one over search results. The top edge starts under it. */
    static final String[] SEARCH_BARS = {EXPLORE_BAR, "action_bar_container"};
    static final String FEED_TAB = "feed_tab";
    /**
     * Activity's list, the box NewsfeedFragment puts its You list in on 457, which tells Activity is on screen, and
     * its top bars: the one Activity draws itself on a tablet, and Instagram's own top bar it uses on a phone.
     */
    static final String ACTIVITY_PAGE = "newsfeed_you";
    static final String ACTIVITY_BAR = "newsfeed_action_bar_container";
    static final String ACTION_BAR = "action_bar_container";
    static final String[] ACTIVITY_BARS = {ACTIVITY_BAR, ACTION_BAR};
    /**
     * The top bars of the Messages inbox and a profile on 457 (#1070). Each sits above its list rather than over it,
     * so with See-through top bar on the list blurs softly as it scrolls up under the bar, the way Activity's does
     * under its own; the first on screen wins. Search's bar isn't one: its band follows Frosted edges on Home and
     * Search (#1000).
     */
    static final String INBOX_BAR = "direct_inbox_action_bar";
    static final String PROFILE_BAR = "profile_action_bar";
    static final String[] TOP_BARS = {INBOX_BAR, PROFILE_BAR};
    static final String COUNT_TOP_BAR_BAND = "frosted edges put under a top bar";
    /**
     * The top bars that take Home's see-through glass with Glass top bars on Explore, profiles and Messages on
     * (#1285): Search's bar over Explore, a profile's and the Messages inbox's, each where its screen draws
     * something under it first ({@link GlassTopBar#glazeBar}). On 460 the inbox's list sits below its bar, in Compose,
     * so that list is pulled up under the bar first ({@link GlassTopBar#glazeInbox}), and the bar is left as Instagram
     * draws it when it can't be.
     */
    static final String[] GLASS_BARS = {EXPLORE_BAR, PROFILE_BAR, INBOX_BAR};
    static final String COUNT_BAR_LEFT = "top bars left as they were, nothing drawn under them";
    /**
     * A profile's tabs, which Instagram keeps at the top as the profile scrolls: a glazed profile bar stays in place
     * until they reach under it, then slides away as Instagram slides it (#1285).
     */
    static final String PROFILE_TABS = "profile_tabs_container";
    /** The frame beside the inbox's top bar holding its list of chats, and the refresh layout in it the list fills. */
    static final String INBOX_FRAME = "list_container";
    static final String INBOX_HOLDER = "refreshable_container";

    /** How long a search for the views waits between tries, so a screen isn't searched every frame. */
    static final long SEARCH_EVERY_MS = 400L;
    /** How deep under the window, and under a viewer, views are looked for. */
    static final int ROOT_DEPTH = 48;
    /** How far up from a box the view drawing what's behind it is looked for; the glass looks one further. */
    static final int BOX_DEPTH = 7;
    /** How deep in a sheet the backgrounds that cover it are thinned, and how far up the screen behind it is looked for. */
    static final int SHEET_DEPTH = 4;
    static final int BEHIND_DEPTH = 6;
    /** A reel's frosted top edge reaches this far past the status bar, in dp. */
    static final int REEL_TOP_DP = 28;
    /** A reel's frosted bottom edge, as a share of its height: the caption and the author sit over it. */
    static final float REEL_BOTTOM_SHARE = 0.22f;
    /** A story's frosted bottom edge, as a share of its height. */
    static final float STORY_BOTTOM_SHARE = 0.16f;
    /** How deep the frosted edges on Home and Search reach, in dp: past the tab bar at the bottom. */
    static final int SCREEN_BOTTOM_DP = 72;
    static final int SCREEN_TOP_DP = 28;
    /** How hard the edges blur, and the screen behind a sheet, in dp. */
    static final int EDGE_BLUR_DP = 16;
    static final int SHEET_BLUR_DP = 22;
    /**
     * A see-through sheet's background keeps at most this much of its own colour, out of 255, over a blurred screen,
     * so its text reads over a busy post in light and dark mode (#1070).
     */
    static final int SHEET_ALPHA = 0xd8;
    /** The same where nothing behind could be blurred (a video's surface, Android 11 or older): nearly solid (#1070). */
    static final int SHEET_UNBLURRED_ALPHA = 0xf2;
    /** The shade the edges get where there's no blur, at its strongest, on a dark screen and on a light one. */
    static final int SHADE_DARK = 0x8c000000;
    static final int SHADE_LIGHT = 0x8cffffff;
    /** The veil over a frosted screen edge, so the blur reads as glass on either shade. */
    static final int VEIL_DARK = 0x26000000;
    static final int VEIL_LIGHT = 0x40ffffff;
    /** The screen edges are recorded at this fraction of the size, like the other glass. */
    static final int DOWNSAMPLE = 4;

    private static boolean registered;
    private static WeakReference<Activity> watched = new WeakReference<>(null);
    @Nullable private static ViewTreeObserver.OnPreDrawListener drawListener;
    @Nullable private static Runnable lookAgain;
    private static boolean putOff;
    private static long searchedAt = -SEARCH_EVERY_MS;
    /** For tests: blur as on a phone, whose views draw on the GPU, which Robolectric's don't. */
    static boolean gpuForTests;

    /** The buttons given a disc by each piece, so each can take its own off. */
    private static final List<WeakReference<View>> homeDiscs = new ArrayList<>();
    private static final List<WeakReference<View>> storyDiscs = new ArrayList<>();
    /** The views given frosted edges, with what was done to each. */
    private static final Map<View, Edge> EDGES = new WeakHashMap<>();
    /** The boxes the glass was offered to, once each. */
    private static final Map<View, Boolean> OFFERED = new WeakHashMap<>();
    /** The top bars told once as left as they were, nothing drawn under them (#1285). */
    private static final Map<View, Boolean> BARS_LEFT = new WeakHashMap<>();
    /** The screen given frosted bands, the tab bar they're drawn round, and the bands. */
    private static WeakReference<View> bandsHost = new WeakReference<>(null);
    private static WeakReference<View> bandsBar = new WeakReference<>(null);
    @Nullable private static Bands bands;
    /** Whether the top band sits under Activity's bar now, so each time it goes there is counted once. */
    private static boolean onActivity;
    /** Whether the top band sits under the Messages or profile top bar now, counted once each time (#1070). */
    private static boolean onTopBar;
    /** The top bar, Search's bar or Home's header the top band sits under, followed each frame (#1160, #1083). */
    private static WeakReference<View> topBarAnchor = new WeakReference<>(null);
    /** The sheet holder, the backgrounds thinned in the sheet showing in it, and the views blurred behind it. */
    private static WeakReference<View> sheetHolder = new WeakReference<>(null);
    private static final Map<View, Thinned> THINNED = new WeakHashMap<>();
    private static final List<WeakReference<View>> blurredBehind = new ArrayList<>();
    private static boolean behindLooked;
    /** How far down the window the blur behind the sheet starts, or MIN_VALUE before it's set. */
    private static int blurredFrom = Integer.MIN_VALUE;
    private static boolean logged;

    private GlassScreens() {
    }

    /** Called as the application starts. Does nothing in a build without the glass tab bar. */
    public static void install(Context context) {
        try {
            if (registered || !(context instanceof Application) || !SettingsStatus.glassTabBar()) return;
            registered = true;
            ((Application) context).registerActivityLifecycleCallbacks(new Watcher());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK, failure);
        }
    }

    private static boolean wanted(BooleanSetting setting) {
        return Utils.settingsReady() && !HushgramPause.isPaused() && setting.get();
    }

    static boolean homeButtonsOn() {
        return wanted(Settings.GLASS_HOME_BUTTONS);
    }

    static boolean storyEdgesOn() {
        return wanted(Settings.GLASS_STORY_EDGES);
    }

    static boolean reelEdgesOn() {
        return wanted(Settings.GLASS_REEL_EDGES);
    }

    static boolean screenEdgesOn() {
        return wanted(Settings.GLASS_SCREEN_EDGES);
    }

    static boolean sheetsOn() {
        return wanted(Settings.GLASS_SHEETS);
    }

    static boolean activityEdgesOn() {
        return wanted(Settings.GLASS_ACTIVITY_EDGES);
    }

    /** Whether the Messages and profile top bars get a frosted edge under them: See-through top bar's (#1070). */
    static boolean topBarsOn() {
        return wanted(Settings.SEE_THROUGH_HOME_TOP_BAR);
    }

    /**
     * Whether Explore's, a profile's and the Messages inbox's top bars take Home's see-through glass: Glass top bars
     * on Explore, profiles and Messages (#1285).
     */
    static boolean screenTopBarsOn() {
        return wanted(Settings.GLASS_SCREEN_TOP_BARS);
    }

    /** Whether [view] can take a render effect: Android 12 or newer, drawn on the GPU, on a phone whose blurs show (#1210). */
    static boolean canBlur(View view) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (gpuForTests || view.isHardwareAccelerated())
                && BlurCheck.blurDraws();
    }

    // ---- each frame --------------------------------------------------------------------------------

    /**
     * Before each frame: the sheet, which has to follow it as it slides in, and the frosted bands' recording.
     * Then the search for the rest, once it's due. Never throws.
     */
    static void frame(Activity activity) {
        View decor;
        try {
            decor = activity.getWindow().getDecorView();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK, failure);
            return;
        }
        try {
            sheets();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK + " sheets", failure);
            takeSheetsOff();
        }
        try {
            recordBands(SystemClock.uptimeMillis());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK + " bands", failure);
        }
        long now = SystemClock.uptimeMillis();
        if (now - searchedAt < SEARCH_EVERY_MS) {
            putOff = true;
            return;
        }
        searchedAt = now;
        check(decor);
    }

    /** Looks the screen over and puts each piece on or takes it off. Never throws. */
    static void check(View decor) {
        try {
            View holder = sheetHolder.get();
            if (holder == null || !holder.isAttachedToWindow()) {
                sheetHolder = new WeakReference<>(GlassTabBar.find(decor, GlassTabBar.SHEET_HOLDER));
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK + " sheets", failure);
        }
        try {
            homeButtons(decor);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK + " Home buttons", failure);
            takeDiscsOff(homeDiscs);
        }
        try {
            storyButtons(decor);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK + " stories", failure);
            takeDiscsOff(storyDiscs);
        }
        try {
            edges(decor);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK + " edges", failure);
            takeEdgesOff();
        }
        try {
            screenBands(decor);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK + " bands", failure);
            takeBandsOff();
        }
        try {
            boxes(decor);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK + " boxes", failure);
        }
        try {
            topBars(decor);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK + " top bars", failure);
        }
        if (!logged && (!homeDiscs.isEmpty() || !storyDiscs.isEmpty() || !EDGES.isEmpty() || bands != null)) {
            logged = true;
            Logger.printDebug(() -> "Glass screens: " + homeDiscs.size() + " Home discs, " + storyDiscs.size()
                    + " story discs, " + EDGES.size() + " frosted edges, bands " + (bands != null));
        }
    }

    // ---- discs -------------------------------------------------------------------------------------

    private static void homeButtons(View decor) {
        if (!homeButtonsOn()) {
            takeDiscsOff(homeDiscs);
            return;
        }
        View header = GlassTabBar.findShown(decor, HOME_BAR);
        if (header == null) return;
        boolean night = night(header);
        float density = header.getResources().getDisplayMetrics().density;
        for (ViewGroup row : homeRows(header)) {
            for (int i = 0; i < row.getChildCount(); i++) {
                View button = row.getChildAt(i);
                if (button.getVisibility() != View.VISIBLE || button.getWidth() == 0) continue;
                disc(button, night, density, homeDiscs, COUNT_HOME_DISCS);
            }
        }
    }

    /** Home's header's rows of buttons: the ones the patch reads, then the ones 457 names, each once. */
    static List<ViewGroup> homeRows(View header) {
        List<ViewGroup> rows = new ArrayList<>();
        addRow(rows, HomeHeader.startRowOf(header));
        addRow(rows, HomeHeader.endRowOf(header));
        for (String name : HOME_ROWS) addRow(rows, GlassTabBar.find(header, name));
        return rows;
    }

    private static void addRow(List<ViewGroup> rows, @Nullable View row) {
        if (row instanceof ViewGroup && row.getVisibility() == View.VISIBLE && !rows.contains(row)) rows.add((ViewGroup) row);
    }

    private static void storyButtons(View decor) {
        if (!storyEdgesOn()) {
            takeDiscsOff(storyDiscs);
            return;
        }
        View viewer = GlassTabBar.storyShownOnTop(decor);
        if (viewer == null) return;
        float density = viewer.getResources().getDisplayMetrics().density;
        for (String name : STORY_BUTTONS) {
            // The story viewer is dark whatever the theme.
            for (View button : named(viewer, name)) disc(button, true, density, storyDiscs, COUNT_STORY_DISCS);
        }
    }

    private static void disc(View button, boolean night, float density, List<WeakReference<View>> into, String count) {
        if (!GlassChat.putDisc(button, night, density)) return;
        // A button Instagram gave a new background gets its disc again; it's held once, and gone ones are dropped.
        for (int i = into.size() - 1; i >= 0; i--) {
            View held = into.get(i).get();
            if (held == null || held == button) into.remove(i);
        }
        into.add(new WeakReference<>(button));
        HookStatus.counted(FamilyNames.GLASS_TAB_BAR, count);
    }

    private static void takeDiscsOff(List<WeakReference<View>> discs) {
        for (WeakReference<View> reference : discs) GlassChat.takeDisc(reference.get());
        discs.clear();
    }

    // ---- frosted edges on reels and stories -------------------------------------------------------

    /** The reels and story pictures that should have frosted edges now get them, and the rest lose theirs. */
    private static void edges(View decor) {
        Map<View, int[]> wanted = new IdentityHashMap<>();
        if (reelEdgesOn()) {
            for (View reels : named(decor, GlassTabBar.REELS_ROOT)) {
                for (View page : named(reels, GlassTabBar.REEL_MEDIA)) {
                    if (page.getHeight() <= 0) continue;
                    wanted.put(page, new int[] {reelTop(page), Math.round(page.getHeight() * REEL_BOTTOM_SHARE)});
                }
            }
        }
        if (storyEdgesOn()) {
            View viewer = GlassTabBar.storyShownOnTop(decor);
            if (viewer != null) {
                for (View picture : named(viewer, STORY_MEDIA)) {
                    if (picture.getHeight() <= 0) continue;
                    wanted.put(picture, new int[] {0, Math.round(picture.getHeight() * STORY_BOTTOM_SHARE)});
                }
            }
        }
        for (View had : new ArrayList<>(EDGES.keySet())) {
            if (!wanted.containsKey(had)) frost(had, 0, 0);
        }
        for (Map.Entry<View, int[]> page : wanted.entrySet()) frost(page.getKey(), page.getValue()[0], page.getValue()[1]);
    }

    /** How deep a reel's frosted top edge is: past the status bar where the reel runs under it, then {@link #REEL_TOP_DP}. */
    static int reelTop(View page) {
        float density = page.getResources().getDisplayMetrics().density;
        int status = 0;
        WindowInsets insets = page.getRootWindowInsets();
        if (insets != null) status = insets.getSystemWindowInsetTop();
        int[] at = new int[2];
        page.getLocationInWindow(at);
        return Math.max(0, status - at[1]) + Math.round(REEL_TOP_DP * density);
    }

    /**
     * Gives [host] frosted edges [top] and [bottom] pixels deep, or takes them off with both 0. On Android 12 and
     * newer, with no SurfaceView in it, it's the view's own render effect: the view blurred, masked to the edges,
     * over itself. Otherwise it's a soft shade on its overlay.
     */
    static void frost(View host, int top, int bottom) {
        Edge edge = EDGES.get(host);
        int width = host.getWidth();
        int height = host.getHeight();
        if ((top <= 0 && bottom <= 0) || width <= 0 || height <= 0) {
            if (edge != null) {
                unfrost(host, edge);
                EDGES.remove(host);
            }
            return;
        }
        boolean blurs = canBlur(host) && !holdsSurface(host);
        if (edge != null && edge.width == width && edge.height == height && edge.top == top && edge.bottom == bottom
                && edge.blurs == blurs) return;
        if (edge == null) {
            edge = new Edge();
            EDGES.put(host, edge);
            HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_EDGES);
        }
        edge.width = width;
        edge.height = height;
        edge.top = top;
        edge.bottom = bottom;
        edge.blurs = blurs;
        // canBlur, and so blurs, is only true on Android 12 (S) and up.
        if (blurs) {
            Effects.setEdges(host, height, top, bottom, EDGE_BLUR_DP * host.getResources().getDisplayMetrics().density);
            edge.effectSet = true;
            if (edge.shade != null) {
                host.getOverlay().remove(edge.shade);
                edge.shade = null;
            }
            return;
        }
        if (edge.effectSet && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Effects.clear(host);
            edge.effectSet = false;
        }
        if (edge.shade == null) {
            edge.shade = new Shade(night(host) ? SHADE_DARK : SHADE_LIGHT);
            host.getOverlay().add(edge.shade);
        }
        edge.shade.setBounds(0, 0, width, height);
        edge.shade.set(height, top, bottom);
    }

    private static void unfrost(View host, Edge edge) {
        if (edge.effectSet && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Effects.clear(host);
        if (edge.shade != null) host.getOverlay().remove(edge.shade);
        edge.effectSet = false;
        edge.shade = null;
    }

    private static void takeEdgesOff() {
        for (Map.Entry<View, Edge> edge : new ArrayList<>(EDGES.entrySet())) unfrost(edge.getKey(), edge.getValue());
        EDGES.clear();
    }

    /** Whether [view] is or holds a SurfaceView, whose hole in the window a blurred layer would cover. */
    static boolean holdsSurface(View view) {
        return holds(view, SurfaceView.class, 0);
    }

    private static boolean holds(View view, Class<? extends View> kind, int depth) {
        if (kind.isInstance(view)) return true;
        if (!(view instanceof ViewGroup) || depth > 100) return false;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0, n = group.getChildCount(); i < n; i++) {
            if (holds(group.getChildAt(i), kind, depth + 1)) return true;
        }
        return false;
    }

    /**
     * Where along a view [height] tall the frosted edges' mask changes: an eased fade from whole at the top edge to
     * nothing [top] pixels down, nothing through the middle, and the same fade back up to whole at the bottom edge
     * over its last [bottom] pixels. Each edge takes at most half the height.
     */
    static float[] maskStops(int height, int top, int bottom) {
        float[] soft = GlassTopBar.softStops();
        int n = soft.length;
        float tall = Math.max(1, height);
        float topShare = Math.min(0.5f, Math.max(0, top) / tall);
        float bottomShare = Math.min(0.5f, Math.max(0, bottom) / tall);
        float[] stops = new float[2 * n];
        for (int i = 0; i < n; i++) {
            stops[i] = soft[i] * topShare;
            stops[n + i] = 1f - bottomShare + soft[i] * bottomShare;
        }
        return stops;
    }

    /** How much of the blur the mask keeps at each of {@link #maskStops}, 0 to 255, with [top] and [bottom] edges or not. */
    static int[] maskAlphas(boolean top, boolean bottom) {
        int[] soft = GlassTopBar.softFadeAlphas();
        int n = soft.length;
        int[] alphas = new int[2 * n];
        for (int i = 0; i < n; i++) {
            alphas[i] = top ? soft[i] : 0;
            alphas[n + i] = bottom ? soft[n - 1 - i] : 0;
        }
        return alphas;
    }

    /** The mask itself: [color] at each of {@link #maskAlphas}' strengths, down a view [height] tall. */
    static Shader maskShader(int height, int top, int bottom, int color) {
        int[] alphas = maskAlphas(top > 0, bottom > 0);
        int[] colors = new int[alphas.length];
        for (int i = 0; i < alphas.length; i++) {
            colors[i] = (color & 0x00ffffff) | (Math.round(alphas[i] * Color.alpha(color) / 255f) << 24);
        }
        return new LinearGradient(0, 0, 0, Math.max(1, height), colors, maskStops(height, top, bottom),
                Shader.TileMode.CLAMP);
    }

    /** What was done to one view for its frosted edges. Holds no view. */
    static final class Edge {
        int width;
        int height;
        int top;
        int bottom;
        boolean blurs;
        boolean effectSet;
        @Nullable Shade shade;
    }

    /** The soft shade at a view's edges where there's no blur: the mask in the screen's shade, on its overlay. */
    static final class Shade extends Drawable {
        private final Paint paint = new Paint();
        private final int color;
        private int height = -1;
        private int top = -1;
        private int bottom = -1;

        Shade(int color) {
            this.color = color;
        }

        void set(int height, int top, int bottom) {
            if (this.height == height && this.top == top && this.bottom == bottom) return;
            this.height = height;
            this.top = top;
            this.bottom = bottom;
            paint.setShader(maskShader(height, top, bottom, color));
            invalidateSelf();
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty() || paint.getShader() == null) return;
            canvas.drawRect(bounds, paint);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { }
        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** The render effects, kept apart so nothing older than Android 12 loads them. */
    @RequiresApi(Build.VERSION_CODES.S)
    static final class Effects {
        private Effects() {
        }

        /**
         * [host] blurred [radius] pixels, kept only as much as the mask's alpha, over [host] itself: the edges
         * frosted, the middle sharp.
         */
        static void setEdges(View host, int height, int top, int bottom, float radius) {
            RenderEffect blurred = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP);
            RenderEffect mask = RenderEffect.createShaderEffect(maskShader(height, top, bottom, Color.BLACK));
            RenderEffect edges = RenderEffect.createBlendModeEffect(mask, blurred, BlendMode.SRC_IN);
            RenderEffect whole = RenderEffect.createOffsetEffect(0f, 0f);
            host.setRenderEffect(RenderEffect.createBlendModeEffect(whole, edges, BlendMode.SRC_OVER));
        }

        /** [host] blurred [radius] pixels from [top] down and sharp above it, or all over with [top] at 0 or less. */
        static void setBlurBelow(View host, int top, float radius) {
            RenderEffect blurred = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP);
            if (top <= 0) {
                host.setRenderEffect(blurred);
                return;
            }
            RenderEffect mask = RenderEffect.createShaderEffect(new LinearGradient(0, top, 0, top + 1,
                    Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP));
            RenderEffect below = RenderEffect.createBlendModeEffect(mask, blurred, BlendMode.SRC_IN);
            RenderEffect above = RenderEffect.createBlendModeEffect(mask, RenderEffect.createOffsetEffect(0f, 0f),
                    BlendMode.SRC_OUT);
            host.setRenderEffect(RenderEffect.createBlendModeEffect(above, below, BlendMode.SRC_OVER));
        }

        static void clear(View host) {
            host.setRenderEffect(null);
        }
    }

    // ---- frosted bands on Home and Search ----------------------------------------------------------

    /**
     * Puts the frosted bands on the screen drawn under the tab bar while Home or Search is the tab picked, or Activity
     * is on screen with its own switch on, and no reel or story shows over it, and takes them off otherwise. With
     * See-through top bar on, the Messages inbox and a profile get the top band alone, under their bar (#1070).
     */
    private static void screenBands(View decor) {
        boolean screens = screenEdgesOn();
        boolean activity = activityEdgesOn();
        boolean tops = topBarsOn();
        if (!screens && !activity && !tops) {
            takeBandsOff();
            return;
        }
        View bar = GlassTabBar.find(decor, GlassTabBar.TAB_BAR);
        View screen = bar == null || !bar.isShown() ? null : screenUnder(bar);
        boolean pushed = false;
        if (screen == null && activity && activityShown(decor)) {
            // 458 opens Activity from the heart with the tab bar hidden, Instagram's top bar laid over the pager
            // holding the list: the band goes on that pager under the bar, the top one alone (#966).
            View top = activityTopBar(decor);
            View under = top == null ? null : screenUnder(top);
            if (under != null && firstOnScreen(under, ACTIVITY_PAGE) != null) {
                bar = top;
                screen = under;
                pushed = true;
            }
        }
        boolean onPage = activity && screen != null && activityShown(decor);
        boolean edges = !onPage && screens && screen != null && onHomeOrSearch(decor);
        int underTopBar = !onPage && !edges && tops && screen != null ? topBarBandStart(decor, screen) : -1;
        if (underTopBar < 0) topBarAnchor = new WeakReference<>(null);
        boolean shows = screen != null && (onPage || edges || underTopBar >= 0) && !reelOnScreen(decor)
                && GlassTabBar.storyShownOnTop(decor) == null;
        if (!shows) {
            takeBandsOff();
            return;
        }
        float density = screen.getResources().getDisplayMetrics().density;
        int height = screen.getHeight();
        int topFrom = onPage ? activityBandStart(decor, screen) : edges ? topBandStart(decor, screen) : underTopBar;
        int topTo = topFrom < 0 ? -1 : topFrom + Math.round(SCREEN_TOP_DP * density);
        int bottom = (onPage && !pushed) || edges ? Math.min(Math.round(SCREEN_BOTTOM_DP * density) + barRoom(bar, screen), height / 2) : 0;
        if (bandsHost.get() != screen || bandsBar.get() != bar || bands == null) {
            takeBandsOff();
            bands = new Bands(night(screen));
            bandsHost = new WeakReference<>(screen);
            bandsBar = new WeakReference<>(bar);
            screen.getOverlay().add(bands);
            HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_BANDS);
        }
        bands.setBounds(0, 0, screen.getWidth(), height);
        bands.place(topFrom, topTo, height - bottom, height);
        boolean underActivity = onPage && topFrom >= 0;
        if (underActivity && !onActivity) HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_ACTIVITY_BAND);
        onActivity = underActivity;
        boolean topBar = underTopBar >= 0;
        if (topBar && !onTopBar) HookStatus.counted(FamilyNames.HOME_TOP_BAR, COUNT_TOP_BAR_BAND);
        onTopBar = topBar;
    }

    /**
     * Where the frosted top band starts on [screen] under the first of the Messages or profile top bars on screen, or
     * -1 with none (#1070). None under the inbox's bar while its chats run on under its glass, which fades them out
     * from under it itself (#1285).
     */
    static int topBarBandStart(View decor, View screen) {
        for (String name : TOP_BARS) {
            View bar = firstOnScreen(decor, name);
            if (bar != null && GlassTopBar.runsOnUnder(bar)) break;
            if (bar != null) {
                topBarAnchor = new WeakReference<>(bar);
                return bottomOn(bar, screen);
            }
        }
        topBarAnchor = new WeakReference<>(null);
        return -1;
    }

    /** Whether Activity's list is on screen, not in a page kept beside it. */
    static boolean activityShown(View decor) {
        return firstOnScreen(decor, ACTIVITY_PAGE) != null;
    }

    /** Where the frosted top band starts on [screen] over Activity: under the first of its bars on screen, or -1. */
    static int activityBandStart(View decor, View screen) {
        View bar = activityTopBar(decor);
        return bar == null ? -1 : bottomOn(bar, screen);
    }

    /** The first of Activity's bars on screen, or null. */
    @Nullable
    static View activityTopBar(View decor) {
        for (String name : ACTIVITY_BARS) {
            View bar = firstOnScreen(decor, name);
            if (bar != null) return bar;
        }
        return null;
    }

    /**
     * The screen [bar] is drawn over: the last view before it in its parent that's shown and fills at least half the
     * parent each way, such as the pager holding Home and Search on 457, or null.
     */
    @Nullable
    static View screenUnder(View bar) {
        if (!(bar.getParent() instanceof ViewGroup)) return null;
        ViewGroup parent = (ViewGroup) bar.getParent();
        for (int i = parent.indexOfChild(bar) - 1; i >= 0; i--) {
            View child = parent.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE && child.getWidth() * 2 >= parent.getWidth()
                    && child.getHeight() * 2 >= parent.getHeight()) return child;
        }
        return null;
    }

    /** Whether the tab bar's Home or Search tab is the one picked. */
    static boolean onHomeOrSearch(View decor) {
        return tabPicked(decor, FEED_TAB) || tabPicked(decor, GlassTabBar.SEARCH_TAB);
    }

    private static boolean tabPicked(View decor, String name) {
        View tab = GlassTabBar.find(decor, name);
        return tab != null && tab.isSelected();
    }

    /** Whether a Reels viewer is on screen, a Home video opened full screen included; a tab kept beside it doesn't count. */
    private static boolean reelOnScreen(View decor) {
        for (View reels : named(decor, GlassTabBar.REELS_ROOT)) {
            if (onScreen(reels)) return true;
        }
        return false;
    }

    /**
     * Where the frosted top band starts on [screen]: under Home's header when its see-through top bar is off (it
     * has its own soft edge when on), or under Search's bar, or -1 for no band. The band then follows that header
     * or bar every frame ({@link #followTopBar}): both slide away as their screen scrolls, and a band placed only on
     * each search jumped after them in steps (#1083).
     */
    static int topBandStart(View decor, View screen) {
        topBarAnchor = new WeakReference<>(null);
        if (tabPicked(decor, FEED_TAB)) {
            if (Settings.SEE_THROUGH_HOME_TOP_BAR.get()) return -1;
            return startUnder(firstOnScreen(decor, HOME_BAR), screen);
        }
        for (String name : SEARCH_BARS) {
            View bar = firstOnScreen(decor, name);
            if (bar != null) return startUnder(bar, screen);
        }
        return -1;
    }

    /** Where the top band starts on [screen] under [bar], which it follows from now on, or -1 with no bar. */
    private static int startUnder(@Nullable View bar, View screen) {
        if (bar == null) return -1;
        topBarAnchor = new WeakReference<>(bar);
        return bottomOn(bar, screen);
    }

    /** [view]'s bottom edge in [screen]'s coordinates, 0 when it's above it, or -1 when it's past its foot. */
    static int bottomOn(View view, View screen) {
        int[] viewAt = new int[2];
        int[] screenAt = new int[2];
        view.getLocationInWindow(viewAt);
        screen.getLocationInWindow(screenAt);
        int bottom = viewAt[1] + view.getHeight() - screenAt[1];
        return bottom >= screen.getHeight() ? -1 : Math.max(0, bottom);
    }

    /** How far [bar] reaches up into [screen] from its bottom, 0 when it doesn't. */
    static int barRoom(View bar, View screen) {
        int[] barAt = new int[2];
        int[] screenAt = new int[2];
        bar.getLocationInWindow(barAt);
        screen.getLocationInWindow(screenAt);
        return Math.max(0, Math.min(screen.getHeight(), screenAt[1] + screen.getHeight() - barAt[1]));
    }

    private static void recordBands(long now) {
        Bands drawn = bands;
        View host = bandsHost.get();
        View bar = bandsBar.get();
        if (drawn == null || host == null || bar == null || host.getParent() != bar.getParent()) return;
        followTopBar(drawn, host);
        drawn.record((ViewGroup) bar.getParent(), host, bar, now);
    }

    /**
     * Keeps the top band under the bar it was put under as that bar moves, every frame: the Messages or profile top
     * bar, Search's bar or Home's header. A profile's bar moves as its page scrolls, and Search's bar
     * and Home's header slide away, and a band placed only on each search, 400 ms apart, jumped after them in steps
     * (#1160, #1083). A bar that left the screen leaves the band where it was until the next search.
     */
    static void followTopBar(Bands drawn, View host) {
        View anchor = topBarAnchor.get();
        if (anchor == null || drawn.topFrom < 0 || !anchor.isAttachedToWindow() || !onScreen(anchor)) return;
        int from = bottomOn(anchor, host);
        if (from < 0 || from == drawn.topFrom) return;
        drawn.place(from, from + (drawn.topTo - drawn.topFrom), drawn.bottomFrom, drawn.bottomTo);
    }

    private static void takeBandsOff() {
        Bands drawn = bands;
        View host = bandsHost.get();
        onActivity = false;
        onTopBar = false;
        bands = null;
        bandsHost = new WeakReference<>(null);
        bandsBar = new WeakReference<>(null);
        if (drawn == null) return;
        if (host != null) host.getOverlay().remove(drawn);
        drawn.release();
    }

    /**
     * The frosted bands across a screen, on its overlay: what's drawn under the tab bar, recorded at a quarter of the
     * size and blurred on the GPU, faded in from each edge, with a light veil over it. Videos are left out of the
     * recording, a SurfaceView's place left clear and a TextureView not drawn a second time (#222). On a software
     * canvas or before Android 12 the bands are a soft shade.
     */
    static final class Bands extends Drawable {
        private final boolean night;
        private final Paint mask = new Paint();
        private final Paint veil = new Paint();
        private final Set<View> paths = new HashSet<>();
        private final Set<View> skipped = new HashSet<>();
        private final GlassTabBar.BlurTries tries = new GlassTabBar.BlurTries();
        @Nullable private RenderNode node;
        private boolean recorded;
        private boolean recordingNow;
        private long recordedAt;
        @Nullable private Shader topMask;
        @Nullable private Shader bottomMask;
        int topFrom = -1;
        int topTo = -1;
        int bottomFrom = -1;
        int bottomTo = -1;
        /** How many times the bands recorded what's under them, and drew that backdrop. Read by tests. */
        int recordings;
        int nodeDraws;

        Bands(boolean night) {
            this.night = night;
            mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        }

        void place(int topFrom, int topTo, int bottomFrom, int bottomTo) {
            if (this.topFrom == topFrom && this.topTo == topTo && this.bottomFrom == bottomFrom && this.bottomTo == bottomTo) return;
            this.topFrom = topFrom;
            this.topTo = topTo;
            this.bottomFrom = bottomFrom;
            this.bottomTo = bottomTo;
            topMask = topTo > topFrom && topFrom >= 0 ? GlassTopBar.fadeShader(topFrom, topTo, true) : null;
            bottomMask = bottomTo > bottomFrom && bottomFrom >= 0 ? GlassTopBar.fadeShader(bottomTo, bottomFrom, true) : null;
            invalidateSelf();
        }

        /**
         * Records [host] and what [parent] draws under it, in [host]'s place, at most every
         * {@link GlassTabBar#RECORD_EVERY_MS}. [host] sits under [bar] in [parent].
         */
        void record(ViewGroup parent, View host, View bar, long now) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !canBlur(host)) return;
            if (recorded && now - recordedAt < GlassTabBar.RECORD_EVERY_MS) return;
            if (tries.resting(now)) return;
            recordNow(parent, host, bar, now);
        }

        @RequiresApi(Build.VERSION_CODES.S)
        private void recordNow(ViewGroup parent, View host, View bar, long now) {
            int width = host.getWidth();
            int height = host.getHeight();
            int barIndex = parent.indexOfChild(bar);
            // The screen and what's under it, never a view laid over it: that draws over the band anyway, and the tab
            // bar coming back as Activity closes, under Instagram's top bar the band sat under, holds a glass that
            // records this screen, band and all. A band recording that glass held itself, and the render thread's
            // endless walk through it crashed Instagram (#1175, #1215).
            int hostIndex = parent.indexOfChild(host);
            if (width <= 0 || height <= 0 || barIndex <= 0 || hostIndex < 0 || hostIndex >= barIndex) return;
            boolean first = !recorded;
            recordingNow = true;
            try {
                float scale = 1f / DOWNSAMPLE;
                int nodeWidth = Math.max(1, (int) Math.ceil(width * scale));
                int nodeHeight = Math.max(1, (int) Math.ceil(height * scale));
                RenderNode backdrop = node;
                if (backdrop == null) {
                    backdrop = new RenderNode("hushgram screen edges");
                    float blur = GlassBlur.effectRadius(EDGE_BLUR_DP, host.getResources().getDisplayMetrics().density, scale);
                    backdrop.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP));
                    node = backdrop;
                }
                backdrop.setPosition(0, 0, nodeWidth, nodeHeight);
                paths.clear();
                skipped.clear();
                for (int i = 0; i <= hostIndex; i++) aroundVideos(parent.getChildAt(i), paths, skipped, 0);
                Canvas recording = backdrop.beginRecording(nodeWidth, nodeHeight);
                try {
                    recording.scale(scale, scale);
                    recording.translate(-host.getLeft(), -host.getTop());
                    for (int i = 0; i <= hostIndex; i++) {
                        View child = parent.getChildAt(i);
                        if (child.getWidth() <= 0 || child.getHeight() <= 0) continue;
                        Throwable failed = GlassTabBar.drawLeavingOutSurfaces(recording, child, paths, skipped, 0);
                        if (failed != null) HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK + " band view", failed);
                    }
                } finally {
                    backdrop.endRecording();
                }
                recorded = true;
                recordedAt = now;
                recordings++;
                tries.worked();
                // The screen's own drawing still holds the shade it drew before; from now on it draws the blur.
                if (first) invalidateSelf();
            } catch (Throwable failure) {
                recorded = false;
                if (tries.failed(now)) HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK + " bands", failure);
            } finally {
                recordingNow = false;
            }
        }

        boolean blurred(Canvas canvas) {
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && recorded && node != null
                    && (gpuForTests || canvas.isHardwareAccelerated());
        }

        @Override
        public void draw(Canvas canvas) {
            // The screen's own drawing is what's recorded; the bands are never drawn into themselves.
            if (recordingNow) return;
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;
            // Drawn into another glass's backdrop, such as the tab bar's recording this screen, the bands keep their
            // veil but leave their own backdrop out, so neither recording can ever hold the other (#1175).
            boolean intoGlass = GlassTabBar.drawingIntoBackdrop();
            boolean blurred = !intoGlass && blurred(canvas);
            band(canvas, bounds, topFrom, topTo, topMask, blurred, intoGlass);
            band(canvas, bounds, bottomFrom, bottomTo, bottomMask, blurred, intoGlass);
        }

        private void band(Canvas canvas, Rect bounds, int from, int to, @Nullable Shader fade, boolean blurred,
                boolean intoGlass) {
            if (fade == null || from < 0 || to <= from) return;
            int layer = canvas.saveLayer(bounds.left, from, bounds.right, to, null);
            try {
                if (blurred && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) drawNode(canvas, bounds, from, to);
                boolean veiled = blurred || intoGlass;
                veil.setColor(veiled ? (night ? VEIL_DARK : VEIL_LIGHT) : (night ? SHADE_DARK : SHADE_LIGHT));
                canvas.drawRect(bounds.left, from, bounds.right, to, veil);
                mask.setShader(fade);
                canvas.drawRect(bounds.left, from, bounds.right, to, mask);
            } finally {
                canvas.restoreToCount(layer);
            }
        }

        @RequiresApi(Build.VERSION_CODES.S)
        private void drawNode(Canvas canvas, Rect bounds, int from, int to) {
            RenderNode backdrop = node;
            if (backdrop == null) return;
            int saved = canvas.save();
            try {
                canvas.clipRect(bounds.left, from, bounds.right, to);
                canvas.scale(DOWNSAMPLE, DOWNSAMPLE);
                canvas.drawRenderNode(backdrop);
                nodeDraws++;
            } finally {
                canvas.restoreToCount(saved);
            }
        }

        void release() {
            recorded = false;
            RenderNode held = node;
            node = null;
            if (held != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) held.discardDisplayList();
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { }
        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * Puts in [skipped] each TextureView under [view], and in [paths] each view on the way down to one or to a
     * SurfaceView, so the recording draws round them: a SurfaceView's place left clear, a TextureView left out.
     */
    static boolean aroundVideos(View view, Set<View> paths, Set<View> skipped, int depth) {
        if (view instanceof SurfaceView) return true;
        if (view instanceof TextureView) {
            skipped.add(view);
            return true;
        }
        if (!(view instanceof ViewGroup) || depth > 100) return false;
        ViewGroup group = (ViewGroup) view;
        boolean found = false;
        for (int i = 0, n = group.getChildCount(); i < n; i++) found |= aroundVideos(group.getChildAt(i), paths, skipped, depth + 1);
        if (found) paths.add(view);
        return found;
    }

    // ---- glass boxes -------------------------------------------------------------------------------

    /** The Add comment bar under a reel and Search's box take a glass pill. */
    private static void boxes(View decor) {
        if (reelEdgesOn()) {
            for (View reels : named(decor, GlassTabBar.REELS_ROOT)) {
                for (View box : named(reels, REEL_BOX)) offer(box, true, GlassScreens::reelEdgesOn);
            }
        }
        if (screenEdgesOn() && onHomeOrSearch(decor)) {
            for (String name : SEARCH_BOXES) {
                View box = firstOnScreen(decor, name);
                if (box == null) continue;
                offer(painted(box), night(box), GlassScreens::screenEdgesOn);
                break;
            }
        }
        if (screenEdgesOn() && firstOnScreen(decor, INBOX_BAR) != null) {
            View box = inboxSearchBox(decor);
            if (box != null) offer(painted(box), night(box), GlassScreens::screenEdgesOn);
        }
    }

    /** Instagram's search box widget, which the Messages inbox shows under its top bar (#1158). */
    static final String SEARCH_BOX_CLASS = "com.instagram.igds.components.search.IgdsInlineSearchBox";

    /**
     * The Messages inbox's search box while the inbox shows (#1158): the first of Instagram's search box widgets on
     * screen, found by its class since the inbox builds it in code with no id of its own, or null.
     */
    @Nullable
    static View inboxSearchBox(View decor) {
        return firstOfClassOnScreen(decor, SEARCH_BOX_CLASS, 0);
    }

    @Nullable
    private static View firstOfClassOnScreen(View view, String className, int depth) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (className.equals(view.getClass().getName())) return onScreen(view) ? view : null;
        if (!(view instanceof ViewGroup) || depth >= ROOT_DEPTH) return null;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0, n = group.getChildCount(); i < n; i++) {
            View found = firstOfClassOnScreen(group.getChildAt(i), className, depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    /** [box], or the view right round it when that's the one painting the box's shape and [box] paints nothing. */
    static View painted(View box) {
        if (box.getBackground() != null || !(box.getParent() instanceof View)) return box;
        View round = (View) box.getParent();
        boolean snug = round.getWidth() * 2 <= box.getWidth() * 3 && round.getHeight() * 2 <= box.getHeight() * 3;
        return round.getBackground() != null && snug ? round : box;
    }

    /** Offers [box] the glass once, recording what's behind it from {@link #backdropId}. */
    private static void offer(View box, boolean dark, BooleanSupplier on) {
        if (box.getWidth() <= 0 || OFFERED.put(box, Boolean.TRUE) != null) return;
        int source = backdropId(box);
        if (source != 0) GlassTopBar.glazeBox(box, source, dark, on, FamilyNames.GLASS_TAB_BAR);
    }

    /**
     * The id of the view the glass under [box] records, whose children before the way down to the box it draws: the
     * nearest one up from it, at most {@link #BOX_DEPTH}, with an id and something before that way down, or failing
     * that the nearest one with an id. A view whose earlier children hold a TextureView is passed over, so the glass
     * never draws a reel a second time (#222). 0 with none.
     */
    static int backdropId(View box) {
        int fallback = 0;
        View at = box;
        for (int depth = 0; depth < BOX_DEPTH; depth++) {
            ViewParent up = at.getParent();
            if (!(up instanceof ViewGroup)) break;
            ViewGroup parent = (ViewGroup) up;
            int index = parent.indexOfChild(at);
            if (parent.getId() != View.NO_ID && !textureBefore(parent, index)) {
                if (index > 0) return parent.getId();
                if (fallback == 0) fallback = parent.getId();
            }
            at = parent;
        }
        return fallback;
    }

    private static boolean textureBefore(ViewGroup parent, int index) {
        for (int i = 0; i < index; i++) {
            if (holds(parent.getChildAt(i), TextureView.class, 0)) return true;
        }
        return false;
    }

    // ---- sheets ------------------------------------------------------------------------------------

    /**
     * While a sheet shows in the bottom sheet holder, the backgrounds covering it turn see-through and the screen
     * drawn before it blurs from the sheet's top down, so a reel playing above its comments stays sharp. Both come
     * back once it's gone.
     */
    private static void sheets() {
        View holder = sheetHolder.get();
        if (!sheetsOn() || !GlassTabBar.showsASheet(holder)) {
            takeSheetsOff();
            return;
        }
        ViewGroup sheets = (ViewGroup) holder;
        // The screen behind is blurred first, so the sheet is only thinned as far as what shows through it is
        // blurred: a post seen sharp through it made its text hard to read (#1070).
        if (!behindLooked) {
            behindLooked = true;
            blurBehind(holder);
        }
        int alpha = blurredBehind.isEmpty() ? SHEET_UNBLURRED_ALPHA : SHEET_ALPHA;
        if (THINNED.isEmpty()) {
            for (int i = 0; i < sheets.getChildCount(); i++) {
                View sheet = sheets.getChildAt(i);
                if (sheet.getVisibility() == View.VISIBLE && sheet.getHeight() > 0) thinCovering(sheet, sheet, 0, alpha);
            }
            if (!THINNED.isEmpty()) HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_SHEETS);
        } else {
            // The sheet can swap a background for a new one as it's dragged.
            for (View thinned : new ArrayList<>(THINNED.keySet())) thin(thinned, alpha);
        }
        blurFrom(sheetTop(sheets), holder);
    }

    /** How far down the window the sheet in [sheets] starts: its highest background, or the sheet itself without one. */
    private static int sheetTop(ViewGroup sheets) {
        int[] at = new int[2];
        int top = Integer.MAX_VALUE;
        for (Map.Entry<View, Thinned> thinned : THINNED.entrySet()) {
            if (thinned.getValue().alpha == 0 || !thinned.getKey().isShown()) continue;
            thinned.getKey().getLocationInWindow(at);
            top = Math.min(top, at[1]);
        }
        if (top != Integer.MAX_VALUE) return top;
        for (int i = 0; i < sheets.getChildCount(); i++) {
            View sheet = sheets.getChildAt(i);
            if (sheet.getVisibility() != View.VISIBLE || sheet.getHeight() == 0) continue;
            sheet.getLocationInWindow(at);
            top = Math.min(top, at[1]);
        }
        return top;
    }

    /** Blurs the views behind the sheet from [top] pixels down the window, once each time the sheet moves. */
    private static void blurFrom(int top, View holder) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || blurredBehind.isEmpty() || top == blurredFrom) return;
        blurredFrom = top;
        float radius = SHEET_BLUR_DP * holder.getResources().getDisplayMetrics().density;
        int[] at = new int[2];
        for (WeakReference<View> reference : blurredBehind) {
            View view = reference.get();
            if (view == null) continue;
            view.getLocationInWindow(at);
            Effects.setBlurBelow(view, top - at[1], radius);
        }
    }

    /** Thins the background of [sheet] and of each view in it, [depth] down, that covers most of it. */
    private static void thinCovering(View view, View sheet, int depth, int alpha) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (depth == 0 || (view.getWidth() * 10 >= sheet.getWidth() * 9 && view.getHeight() * 2 >= sheet.getHeight())) {
            thin(view, alpha);
        }
        if (depth >= SHEET_DEPTH || !(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) thinCovering(group.getChildAt(i), sheet, depth + 1, alpha);
    }

    /** Gives [view]'s background at most [alpha] of its own colour, keeping what it had to give back. */
    static void thin(View view, int alpha) {
        Drawable background = view.getBackground();
        Thinned had = THINNED.get(view);
        if (had != null) {
            if (had.background == background) return;
            had.giveBack();
            THINNED.remove(view);
        }
        if (background == null) return;
        Drawable own = background.mutate();
        THINNED.put(view, new Thinned(background, own));
        if (own instanceof ColorDrawable) {
            ColorDrawable paint = (ColorDrawable) own;
            int color = paint.getColor();
            paint.setColor((color & 0x00ffffff) | (Math.min(Color.alpha(color), alpha) << 24));
        } else {
            own.setAlpha(Math.min(own.getAlpha(), alpha));
        }
    }

    /**
     * Finds what's drawn before [holder] for {@link #blurFrom}: going up from it, the first parent with views drawn
     * before the way down that fill at least half of it each way and hold views of their own. Instagram's dimmer
     * fills it too, as an empty group, and blurring that one left the whole screen sharp. Nothing is blurred before
     * Android 12, or when one of them holds a SurfaceView.
     */
    private static void blurBehind(View holder) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !canBlur(holder)) return;
        View at = holder;
        for (int depth = 0; depth < BEHIND_DEPTH; depth++) {
            ViewParent up = at.getParent();
            if (!(up instanceof ViewGroup)) return;
            ViewGroup parent = (ViewGroup) up;
            List<View> behind = new ArrayList<>();
            for (int i = 0, index = parent.indexOfChild(at); i < index; i++) {
                View child = parent.getChildAt(i);
                if (child instanceof ViewGroup && ((ViewGroup) child).getChildCount() > 0
                        && child.getVisibility() == View.VISIBLE && child.getWidth() * 2 >= parent.getWidth() && child.getHeight() * 2 >= parent.getHeight()) {
                    behind.add(child);
                }
            }
            if (!behind.isEmpty()) {
                for (View view : behind) {
                    if (holdsSurface(view)) {
                        HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_SHEET_VIDEO);
                        return;
                    }
                }
                for (View view : behind) blurredBehind.add(new WeakReference<>(view));
                HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_SHEET_BLURS);
                return;
            }
            at = parent;
        }
    }

    static void takeSheetsOff() {
        behindLooked = false;
        blurredFrom = Integer.MIN_VALUE;
        if (!THINNED.isEmpty()) {
            for (Thinned thinned : THINNED.values()) thinned.giveBack();
            THINNED.clear();
        }
        if (blurredBehind.isEmpty()) return;
        for (WeakReference<View> reference : blurredBehind) {
            View view = reference.get();
            if (view != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Effects.clear(view);
        }
        blurredBehind.clear();
    }

    /** A background a see-through sheet thinned: the one the view had, the one changed, and what it was. */
    static final class Thinned {
        final Drawable background;
        final Drawable own;
        final int alpha;
        final int color;

        Thinned(Drawable background, Drawable own) {
            this.background = background;
            this.own = own;
            this.alpha = own.getAlpha();
            this.color = own instanceof ColorDrawable ? ((ColorDrawable) own).getColor() : 0;
        }

        void giveBack() {
            if (own instanceof ColorDrawable) ((ColorDrawable) own).setColor(color);
            else own.setAlpha(alpha);
        }
    }

    // ---- top bars on Explore, profiles and the inbox (#1285) ----------------------------------------

    /**
     * Offers Home's see-through glass to each of {@link #GLASS_BARS} on screen or kept beside it while Glass top bars
     * on Explore, profiles and Messages is on. Each bar's glass then puts itself on and takes itself off with the
     * switch and the pause, frame by frame, the way Home's does. The inbox's bar has its chats run on under it first,
     * once its list's padding comes through the hook. A bar with nothing drawn under it is told once in the log with
     * what holds it, and offered again on the next look, since its screen may not be laid out yet.
     */
    private static void topBars(View decor) {
        if (!screenTopBarsOn()) return;
        for (String name : GLASS_BARS) {
            boolean inbox = INBOX_BAR.equals(name);
            for (View bar : named(decor, name)) {
                if (inbox && GlassTopBar.glazeInbox(bar, GlassScreens::screenTopBarsOn, FamilyNames.GLASS_TAB_BAR,
                        GlassTabBar.id(bar.getContext(), INBOX_FRAME), GlassTabBar.id(bar.getContext(), INBOX_HOLDER))) {
                    continue;
                }
                int stop = PROFILE_BAR.equals(name) ? GlassTabBar.id(bar.getContext(), PROFILE_TABS) : 0;
                if (GlassTopBar.glazeBar(bar, GlassScreens::screenTopBarsOn, FamilyNames.GLASS_TAB_BAR, stop)) continue;
                if (bar.getHeight() <= 0 || BARS_LEFT.put(bar, Boolean.TRUE) != null) continue;
                HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_BAR_LEFT);
                Logger.printDebug(() -> "Glass screens: nothing drawn under " + name + ", left as it was, in "
                        + holders(bar));
            }
        }
    }

    /** [bar]'s parents a few up, each its class and where the view under it sits among its children, for the debug log. */
    static String holders(View bar) {
        StringBuilder found = new StringBuilder();
        View at = bar;
        for (int depth = 0; depth < 4 && at.getParent() instanceof ViewGroup; depth++) {
            ViewGroup up = (ViewGroup) at.getParent();
            found.append(up.getClass().getSimpleName()).append(" at ").append(up.indexOfChild(at)).append(" of ")
                    .append(up.getChildCount()).append(", ");
            at = up;
        }
        return found.length() == 0 ? "no parent" : found.toString();
    }

    // ---- shared ------------------------------------------------------------------------------------

    /** Every shown view called [name] under [root], not looking inside one found. */
    static List<View> named(View root, String name) {
        List<View> found = new ArrayList<>();
        collect(root, GlassTabBar.id(root.getContext(), name), found, 0);
        return found;
    }

    private static void collect(View at, int id, List<View> into, int depth) {
        if (id == 0 || at.getVisibility() != View.VISIBLE) return;
        if (at.getId() == id) {
            into.add(at);
            return;
        }
        if (!(at instanceof ViewGroup) || depth >= ROOT_DEPTH) return;
        ViewGroup group = (ViewGroup) at;
        for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), id, into, depth + 1);
    }

    /** The first view called [name] under [root] that's on screen, not in a page kept beside it, or null. */
    @Nullable
    static View firstOnScreen(View root, String name) {
        for (View view : named(root, name)) {
            if (onScreen(view)) return view;
        }
        return null;
    }

    /** Whether at least half of [view]'s width shows on screen, so a pager's page kept beside the one shown doesn't count. */
    static boolean onScreen(View view) {
        Rect shown = new Rect();
        return view.isShown() && view.getWidth() > 0 && view.getGlobalVisibleRect(shown)
                && shown.width() * 2 >= view.getWidth() && shown.height() > 0;
    }

    static boolean night(View view) {
        return (view.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Takes every piece off: the discs, the edges, the bands and the sheet's look. Boxes come off with their switch. */
    static void takeAllOff() {
        takeDiscsOff(homeDiscs);
        takeDiscsOff(storyDiscs);
        takeEdgesOff();
        takeBandsOff();
        takeSheetsOff();
    }

    private static final class Watcher implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityResumed(Activity activity) {
            follow(activity);
        }

        @Override public void onActivityPaused(Activity activity) {
            if (watched.get() == activity) unfollow();
        }

        @Override public void onActivityCreated(Activity activity, Bundle state) { }
        @Override public void onActivityStarted(Activity activity) { }
        @Override public void onActivityStopped(Activity activity) { }
        @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
        @Override public void onActivityDestroyed(Activity activity) { }
    }

    static void follow(Activity activity) {
        unfollow();
        try {
            watched = new WeakReference<>(activity);
            ViewTreeObserver.OnPreDrawListener listener = () -> {
                frame(activity);
                lookAgainLater(activity);
                return true;
            };
            activity.getWindow().getDecorView().getViewTreeObserver().addOnPreDrawListener(listener);
            drawListener = listener;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK, failure);
        }
    }

    /** Looks again once a search a frame skipped is due, so a still screen that changed is caught up. */
    private static void lookAgainLater(Activity activity) {
        boolean skipped = putOff;
        putOff = false;
        if (!skipped || lookAgain != null) return;
        try {
            Runnable later = () -> {
                lookAgain = null;
                putOff = false;
                if (watched.get() != activity) return;
                frame(activity);
                lookAgainLater(activity);
            };
            lookAgain = later;
            activity.getWindow().getDecorView().postDelayed(later, SEARCH_EVERY_MS);
        } catch (Throwable failure) {
            lookAgain = null;
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK, failure);
        }
    }

    static void unfollow() {
        Activity activity = watched.get();
        ViewTreeObserver.OnPreDrawListener listener = drawListener;
        Runnable later = lookAgain;
        drawListener = null;
        lookAgain = null;
        putOff = false;
        watched = new WeakReference<>(null);
        topBarAnchor = new WeakReference<>(null);
        searchedAt = -SEARCH_EVERY_MS;
        try {
            takeAllOff();
            sheetHolder = new WeakReference<>(null);
            if (activity == null) return;
            View decor = activity.getWindow().getDecorView();
            if (later != null) decor.removeCallbacks(later);
            if (listener != null) decor.getViewTreeObserver().removeOnPreDrawListener(listener);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK, failure);
        }
    }

    /** For tests: forgets everything, as a new process would. */
    static void resetForTests() {
        unfollow();
        OFFERED.clear();
        BARS_LEFT.clear();
        GlassTopBar.resetInboxForTests();
        logged = false;
        gpuForTests = false;
    }

    /** For tests: the buttons with a disc from Home's and the stories' pieces. */
    static int homeDiscsForTests() {
        return homeDiscs.size();
    }

    static int storyDiscsForTests() {
        return storyDiscs.size();
    }

    /** For tests: what was done to [view] for its frosted edges, or null for nothing. */
    @Nullable
    static Edge edgeForTests(View view) {
        return EDGES.get(view);
    }

    /** For tests: the bands on the screen now, or null with none, and the screen they're on. */
    @Nullable
    static Bands bandsForTests() {
        return bands;
    }

    @Nullable
    static View bandsHostForTests() {
        return bandsHost.get();
    }

    /** For tests: how many views behind a sheet are blurred now. */
    static int blurredBehindForTests() {
        return blurredBehind.size();
    }

    /** For tests: how far down the window [view] is blurred from, or MIN_VALUE when it isn't blurred. */
    static int blurredFromForTests(View view) {
        for (WeakReference<View> reference : blurredBehind) {
            if (reference.get() == view) return blurredFrom;
        }
        return Integer.MIN_VALUE;
    }

    /** For tests: points the sheet piece at [holder], as a search of the window would. */
    static void sheetHolderForTests(@Nullable View holder) {
        sheetHolder = new WeakReference<>(holder);
    }

    /** For tests: runs the sheet piece once, as a frame would. */
    static void sheetsForTests() {
        sheets();
    }
}
