/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * The pill's fit on Instagram's newer tab bar (the room above and under the tabs kept out of the pill, and the
 * side padding cut to what clears the screen's edges) is southstar21dev's, from PR #1020:
 * https://github.com/SysAdminDoc/HushGram/pull/1020
 */
package app.hushgram.extension.instagram.misc;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Trace;
import android.util.Log;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.animation.AnimationUtils;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.feed.AmbientLight;
import app.hushgram.extension.instagram.reels.FullScreenBars;
import app.hushgram.extension.instagram.reels.ReelBlurBars;
import app.hushgram.extension.instagram.reels.ReelSeekRoom;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * Helper for the "Glass tab bar" patch.
 *
 * <p>Instagram 449's main screen is one frame layout. Its content container (id 0x7f0b2289) is
 * inset from the bottom by the height of the tab bar, a horizontal linear layout (id 0x7f0b4024)
 * that sits at the bottom of the same frame with a one-line gradient (id 0x7f0b4025) above it. Both
 * are looked up by id, the way Instagram's own code finds them, so nothing in the app's bytecode is
 * changed: the patch only has the extension watch the activities once the application is up.
 *
 * <p>The bar keeps its place, its children and its listeners. It gets padding so its tabs sit
 * inside a pill, a little extra height for the gap under the pill, and a background that draws the
 * pill: the content behind it blurred ({@link RenderEffect}, Android 12 and newer), a tint taken
 * from the colour Instagram gave the bar, a soft highlight and a hairline edge. The tab Instagram
 * marks selected gets a lighter capsule that slides to the next one. With Slide across the tabs on, a
 * finger slid along the pill carries the capsule and opens the tab it lifts over ({@link GlassTabSlide}).
 * Without blur, or with
 * Android's blur unavailable, the pill is the same tint, more opaque.
 *
 * <p>The liquid look (#65) rounds the pill and the capsule fully, moves Search into a glass circle of its own
 * beside the pill, and spreads the other tabs over what's left, all by translation, so nothing is laid out
 * again. Both shapes share the one blurred backdrop, clipped to them. With Hide the tab bar as you scroll off,
 * a list scrolled down shrinks the pill to a circle round the tab you're on, next to Search's circle
 * ({@link GlassScrollHide}), and the other tabs fade out and take no touches until it grows back.
 *
 * <p>Sizes follow the pill on Instagram's iPhone tab bar, as proportions of the screen's width
 * (see the constants), so they carry to any width, and are held to sensible limits on narrow and
 * wide ones.
 *
 * <p>What the pill blurs is Instagram's own screens, the views drawn under the bar, recorded into a render node of its own and blurred
 * on the GPU, never read back from the screen. It's the views as they draw, so photos, text and video
 * in a TextureView come through. A video in a SurfaceView can't be recorded, so the glass draws a small
 * copy of its frame in its place ({@link SurfaceFrames}, #144), and leaves the place clear until one lands,
 * so the glass stays glass over videos. A docked bar's glass shows the strip just above it, upside down.
 * With the float switch on, the content container also runs to the bottom of the screen and the glass shows
 * what's behind it (#262), so nothing of Instagram's own colour is left round the pill. Reels are the one
 * screen left out: the Reels viewer stops at the top of the pill's slot, at one size whether the pill
 * shows, slides away or Instagram hides its bar (#221, #280), and the glass never draws it (#222). From Android 17 a
 * reel or any other video left on a SurfaceView for its HDR is blurred under a floating pill in that view itself
 * ({@link SurfaceBlur}, #1209), and the glass copies no frames of it while it is.
 *
 * <p>Instagram sets the bar's colour, padding and visibility from time to time, so a draw listener
 * puts the pieces back whenever one is changed. A failure there is reported and the bar carries on. A
 * blur that keeps failing rests on the plain tint for a while, then tries again ({@link BlurTries}, #262).
 */
public final class GlassTabBar {
    /**
     * The names Instagram gives the bar, the line above it and the screens' container. Resource
     * numbers change with every build, the names don't, so each is looked up by name once.
     */
    static final String TAB_BAR = "tab_bar";
    static final String TAB_BAR_SHADOW = "tab_bar_shadow";
    static final String CONTENT = "layout_container_main";
    /** Home's pager on an account whose tabs swipe sideways. It sits beside the content, not in it. */
    static final String SWIPE_PAGER = "swipeable_tab_view_pager";
    /** The root of the Reels viewer, in the Reels tab and wherever a reel opens over another tab. */
    static final String REELS_ROOT = "root_clips_layout";
    /** The strip Instagram lays over a reel's seek bar to widen it for touches, and the seek bar. */
    public static final String TOUCH_STRIP = "clips_expanded_touch_view";
    static final String SCRUBBER = "scrubber";
    /** A reel's author, caption and the buttons beside them, which share a layer over the video with the seek bar. */
    static final String REEL_INFO = "clips_media_info_component";
    /** What holds a reel's video. Only views beside it are raised, so the video never moves. */
    static final String REEL_MEDIA = "clips_media_component";
    /** Where Instagram puts what shows under a reel: a paused reel's controls, a comment field and the like (#260). */
    static final String REEL_FOOTERS = "clips_footer_mask_container";
    /**
     * The Reels viewer's up-and-down pager. Its pages are reels, and now and then a page that isn't one, such as
     * Suggested for you's accounts to follow, whose title and buttons sit on the page's foot (#1063).
     */
    static final String REELS_PAGER = "clips_viewer_view_pager";
    /** The Search tab, a child of the bar, which the liquid look puts in a circle of its own (#65). */
    static final String SEARCH_TAB = "search_tab";
    /** A tab's icon, which a tint that leaves the glass the other shade from the bar recolors (#875). */
    static final String TAB_ICON = "tab_icon";
    /**
     * The views that draw a tab's icon, which the liquid look puts in its slot's middle (#997): the icon, Profile's
     * picture, and Profile's icon in Instagram's other layout.
     */
    static final String[] TAB_ICONS = {TAB_ICON, "tab_avatar", "profile_tab_icon_view"};
    /** The Reels tab, a child of the bar. With it selected a reel keeps the pill's slot while the bar hides (#347). */
    static final String REELS_TAB = "clips_tab";
    /**
     * Where Instagram puts a bottom sheet (comments, share, a post's menu) over the screens and the bar.
     * It has a child only while a sheet is up (#209).
     */
    static final String SHEET_HOLDER = "layout_container_bottom_sheet";
    /**
     * The dimmed backdrop beside the sheet holder, which covers the whole window. The holder's other
     * neighbours, such as a sheet's footer, keep clear of the navigation bar with it ({@link Glass#liftSheets}).
     */
    static final String SHEET_DIMMER = "background_dimmer";
    /** How often the sheet holder is looked for again while there isn't one. */
    static final long SHEET_LOOK_MS = 250L;
    /**
     * The story viewer's root, which Instagram puts in the screens' container. Instagram hides its bar
     * while a story is open, but on Android 17 the pill stayed over the story's reply box, with the
     * navigation bar answered 0 under it (#224). It's looked for as often as the sheet holder.
     */
    static final String STORY_ROOT = "reel_viewer_root";
    /**
     * An open chat's root, which Instagram puts in the Messages tab's screen. Instagram hides its bar
     * while a chat is open, but on Android 17 the floating pill stayed over the chat's reply box (#632),
     * as it had over a story's. It's looked for as often as the story viewer.
     */
    static final String CHAT_ROOT = "thread_fragment_container";

    private static final java.util.HashMap<String, Integer> IDS = new java.util.HashMap<>();

    /** Names an id for a test, whose app has none of Instagram's; null forgets it again. */
    static void idForTests(String name, @Nullable Integer id) {
        synchronized (IDS) {
            if (id == null) IDS.remove(name);
            else IDS.put(name, id);
        }
    }

    /** The number of the id called [name] in [context]'s app, or 0 when there isn't one. */
    static int id(Context context, String name) {
        synchronized (IDS) {
            Integer found = IDS.get(name);
            if (found == null) {
                found = context.getResources().getIdentifier(name, "id", Utils.resourcePackage(context));
                IDS.put(name, found);
            }
            return found;
        }
    }

    /**
     * Each child of [content], and the sibling of [content] whose id is [pager] (0 for none), whose
     * bottom margin is [barHeight] gets [wanted] in its place. Any other margin is left alone. Returns
     * how many changed.
     */
    static int screensAboveTheBar(ViewGroup content, int pager, int barHeight, int wanted) {
        return screensAboveTheBar(content, pager, barHeight, wanted, new WeakHashMap<>());
    }

    /**
     * {@link #screensAboveTheBar}, leaving alone each view whose margin is the one the Reels viewers were
     * given ([reels], {@link #reelsAboveTheBar}). On the classic bar the Reels viewer is one of the
     * content's screens, and a pill with no lift and no navigation bar under it gives the viewer a slot
     * exactly as tall as Instagram's bar. Taken for Instagram's margin, it went back to 0 every frame and
     * the slot came back with each Reels look, so the reel jumped up and down about ten times a second (#512).
     */
    static int screensAboveTheBar(ViewGroup content, int pager, int barHeight, int wanted,
            Map<View, Integer> reels) {
        return screensAboveTheBar(content, pager, barHeight, 0, wanted, reels);
    }

    /** The most of a navigation bar it can't see that Instagram counts in its bar's height: its cap on the system's height. */
    static final int UNSEEN_NAV_DP = 24;

    /**
     * How much shorter than Instagram's bar its swipe pager's margin can be while the window shows [shownNav] of
     * a navigation bar at its foot (-1 where it can't say). The pager counts the bar as the window shows it, so
     * none while Full screen Reels hides it, but the bar's own height counts the system's height for it then, up
     * to {@link #UNSEEN_NAV_DP} (#1255, #989, #843). 0 while the window shows a bar or can't say.
     */
    static int unseenNavRoom(int shownNav, float density) {
        return shownNav == 0 ? Math.round(UNSEEN_NAV_DP * density) : 0;
    }

    /** The navigation bar [view]'s window shows at its foot, 0 for none, or -1 where the window can't say. */
    @SuppressWarnings("deprecation")
    static int shownNavBar(View view) {
        WindowInsets insets = view.getRootWindowInsets();
        if (insets == null) return -1;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
        return insets.getSystemWindowInsetBottom();
    }

    /**
     * {@link #screensAboveTheBar(ViewGroup, int, int, int, Map)}, with the pager's margin also Instagram's when it falls
     * short of [barHeight] by no more than [unseen] ({@link #unseenNavRoom}).
     */
    static int screensAboveTheBar(ViewGroup content, int pager, int barHeight, int unseen, int wanted,
            Map<View, Integer> reels) {
        int changed = 0;
        for (int i = 0; i < content.getChildCount(); i++) {
            changed += aboveTheBar(content.getChildAt(i), barHeight, barHeight, wanted, reels);
        }
        if (pager == 0 || !(content.getParent() instanceof ViewGroup)) return changed;
        ViewGroup holder = (ViewGroup) content.getParent();
        int low = barHeight - Math.max(0, unseen);
        for (int i = 0; i < holder.getChildCount(); i++) {
            View sibling = holder.getChildAt(i);
            if (sibling.getId() == pager) changed += aboveTheBar(sibling, low, barHeight, wanted, reels);
        }
        return changed;
    }

    /**
     * Gives [screen] [wanted] for a bottom margin of Instagram's: from [low] up to [barHeight]. A margin already
     * [wanted], or one the Reels viewers were given ([reels]), stays.
     */
    private static int aboveTheBar(View screen, int low, int barHeight, int wanted, Map<View, Integer> reels) {
        if (!(screen.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return 0;
        ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) screen.getLayoutParams();
        int margin = margins.bottomMargin;
        if (margin == wanted || margin > barHeight || margin < Math.max(1, low)) return 0;
        Integer given = reels.get(screen);
        if (given != null && given == margin) return 0;
        margins.bottomMargin = wanted;
        screen.setLayoutParams(margins);
        return 1;
    }

    /**
     * Writes a debug line naming a margin HushGram just changed under Instagram's screens. Each change lays
     * the Reels viewer out again in the next frame, and a reel laid out twice in a row can stop on its
     * cover while its sound plays on (#222, #509), so a diagnostic taken right after a frozen reel shows
     * which change came just before it.
     */
    static void movedForReels(String what, int changed, int margin) {
        if (changed <= 0) return;
        Logger.printDebug(() -> "Glass tab bar: " + what + " (" + changed + " moved, bottom margin " + margin + ")");
    }

    /**
     * Gives each view under [root] whose id is [id], outside [bar]'s branch, a bottom margin of [wanted].
     * These are the Reels viewers on a floating bar, which keep one size whether the pill shows or not
     * (#221). A margin that is neither 0 nor one this gave, which [given] remembers, is Instagram's and
     * stays. Returns how many changed.
     */
    static int reelsAboveTheBar(View root, View bar, int id, int wanted, java.util.Map<View, Integer> given) {
        return liftReels(root, bar, id, wanted, given, null, 0);
    }

    /** {@link #reelsAboveTheBar}, also putting every viewer it meets in [seen]. */
    static int reelsAboveTheBar(View root, View bar, int id, int wanted, java.util.Map<View, Integer> given,
            @Nullable java.util.Collection<View> seen) {
        return liftReels(root, bar, id, wanted, given, seen, 0);
    }

    /**
     * Whether the Reels viewers keep the pill's slot under them: while [bar] shows, sliding away or not
     * (#170), or with the Reels tab ([reelsTab]) selected, where Instagram hides the bar for a paused reel
     * and the viewer keeps one size (#221). A reel opened from a feed post has Instagram hide the bar
     * over Home, and the slot kept there was a blank band under the reel (#347).
     */
    static boolean reelsKeepTheSlot(View bar, int reelsTab) {
        if (bar.getVisibility() == View.VISIBLE) return true;
        if (reelsTab == 0 || !(bar instanceof ViewGroup)) return false;
        ViewGroup tabs = (ViewGroup) bar;
        for (int i = 0; i < tabs.getChildCount(); i++) {
            View tab = tabs.getChildAt(i);
            // A Reels tab tucked out of the bar (Tab order) is still the tab Instagram shows when selected.
            if (tab.getId() == reelsTab && tab.isSelected()) return true;
        }
        return false;
    }

    /**
     * Whether the Reels viewers run behind the pill: Run Reels behind the tab bar ([behind], #372), or a
     * Reels auto-hide ([hide], {@link GlassReelsHide}) that slides the pill away. A slot kept under the
     * reel while the pill was away was a black band (#335), and a reel given the slot back each time the
     * pill slid off grew and shrank with it, the video jumping on every slide (#466, #467). Behind the
     * pill the reel keeps one size and only its caption, buttons and seek bar keep clear of the slot.
     */
    static boolean reelsRunBehind(boolean behind, @Nullable GlassReelsHide hide) {
        return behind || (hide != null && hide != GlassReelsHide.NEVER);
    }

    /**
     * The bottom margin a Reels viewer gets: the pill's [slot] while the slot is kept ([keep]), unless the
     * reel is to run behind the pill ([behind], #372), when it gets none and the viewer fills the screen.
     */
    static int reelsViewerMargin(boolean keep, boolean behind, int slot) {
        return keep && !behind ? slot : 0;
    }

    /**
     * How far a reel's caption, buttons and seek bar are raised so nothing touchable sits under the pill
     * when the reel runs behind it: the slot, while the slot is kept (#372). With no slot kept, as over a
     * reel opened from a feed post where Instagram hides its bar (#347), the viewer can run down over the
     * navigation bar, where nothing pads it, so the band clears [nav], how far the viewer reaches into
     * that bar ({@link #intoTheNavigationBar}), and the seek bar stays off the gesture handle (#450).
     * Over a kept slot the band also leaves [gap] ({@link #REELS_GAP_DP}) between the seek bar and the
     * pill, which a viewer that stops at the slot otherwise put right on top of it (#187).
     */
    static int reelsBandLift(boolean keep, boolean behind, int slot, int nav, int gap) {
        return reelsBandLift(keep, behind, slot, nav, gap, 0f);
    }

    /**
     * The same lift with the pill [away] that share of its way off the bottom (Hide the tab bar on Reels,
     * {@link GlassScrollHide#awayShare}). Behind the pill the band follows it down, and with the pill all the
     * way off it rests just over the navigation bar, clearing [nav], so no empty strip of video is left
     * where the pill was (#736). It only moves, so the reel itself keeps its one size (#466, #467).
     */
    static int reelsBandLift(boolean keep, boolean behind, int slot, int nav, int gap, float away) {
        if (!keep) return Math.max(0, nav);
        int shown = (behind ? Math.max(0, slot) : 0) + Math.max(0, gap);
        if (!behind || !(away > 0f)) return shown;
        int gone = Math.max(0, nav);
        return Math.round(shown + (gone - shown) * Math.min(1f, away));
    }

    /**
     * The bottom margin a reel's video or cover gets so a reel running behind the pill sits where it would
     * in a viewer stopped at the [slot] (#450). Instagram centres a reel shorter than its viewer, so a viewer
     * run down behind the pill put the reel half the slot lower, with that much more black over it. A
     * FrameLayout moves a centred child up by its whole bottom margin, so the margin is half the slot, cut
     * to half the [room] the view's [height] leaves in its parent so the reel never rises past the viewer's
     * top. 0 unless the slot is kept ([keep]), the reel runs behind ([behind]) and the view is centred top
     * to bottom ([gravity]).
     */
    static int reelsMediaMargin(boolean keep, boolean behind, int slot, int room, int height, int gravity) {
        if (!keep || !behind || slot <= 0 || height <= 0 || room <= 0) return 0;
        if ((gravity & Gravity.VERTICAL_GRAVITY_MASK) != Gravity.CENTER_VERTICAL) return 0;
        return Math.max(0, Math.min(slot, room - height)) / 2;
    }

    /**
     * Whether a reel shorter than its viewer is lifted to where the slot would put it ({@link #reelsMediaMargin}):
     * only while a Reels auto-hide ([hide]) is what runs the reel behind the pill. With Run Reels behind the tab bar
     * on ([runBehind]) the reel stays centred on the whole screen, as low as the switch says (#843): with Show the
     * whole reel on a tall phone, the lift left a band as tall as the pill's slot between the reel and the pill.
     */
    static boolean reelsMediaLifted(boolean runBehind, @Nullable GlassReelsHide hide) {
        return !runBehind && reelsRunBehind(false, hide);
    }

    /** The class of a reel's video view, which Instagram's reel binder sizes and centres along with its cover. */
    static final String REEL_VIDEO_LAYOUT = "com.instagram.ui.simplevideolayout.SimpleVideoLayout";

    /**
     * Puts in [media] each reel video under [view] ({@link #REEL_VIDEO_LAYOUT}) and the views beside it that
     * Instagram sized with it, its cover: the same parent, the same set height and the same gravity. Doesn't
     * look inside those.
     */
    static void reelMedia(View view, java.util.List<View> media, int depth) {
        if (depth > 60 || view.getVisibility() == View.GONE) return;
        if (REEL_VIDEO_LAYOUT.equals(view.getClass().getName())) {
            media.add(view);
            if (!(view.getParent() instanceof ViewGroup)
                    || !(view.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
            FrameLayout.LayoutParams video = (FrameLayout.LayoutParams) view.getLayoutParams();
            ViewGroup parent = (ViewGroup) view.getParent();
            for (int i = 0; i < parent.getChildCount(); i++) {
                View sibling = parent.getChildAt(i);
                if (sibling == view || !(sibling.getLayoutParams() instanceof FrameLayout.LayoutParams)) continue;
                FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) sibling.getLayoutParams();
                if (params.height > 0 && params.height == video.height && params.gravity == video.gravity) {
                    media.add(sibling);
                }
            }
            return;
        }
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) reelMedia(group.getChildAt(i), media, depth + 1);
    }

    /**
     * Gives [view], a reel's video or cover, the bottom margin {@link #reelsMediaMargin} works out for its
     * parent's room, on top of the margin it had before this gave it one, which [given] remembers. Says
     * whether that changed it. [given] is keyed by the layout params, not the view: Instagram's reel binder
     * hands the video and its cover one params object, so a margin kept per view read the half slot the
     * video just got as the cover's own and gave it again, a whole slot that put the reel up at the top (#763).
     */
    static boolean placeReelMedia(View view, boolean keep, boolean behind, int slot,
                                  Map<ViewGroup.LayoutParams, Integer> given) {
        if (!(view.getLayoutParams() instanceof FrameLayout.LayoutParams) || !(view.getParent() instanceof View)) {
            return false;
        }
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) view.getLayoutParams();
        View parent = (View) view.getParent();
        Integer before = given.get(params);
        int own = before != null ? before : params.bottomMargin;
        int room = parent.getHeight() - parent.getPaddingTop() - parent.getPaddingBottom();
        int margin = parent.getHeight() <= 0 ? 0 : reelsMediaMargin(keep, behind, slot, room, params.height, params.gravity);
        if (margin == 0) given.remove(params);
        else given.put(params, own);
        if (params.bottomMargin == own + margin) return false;
        params.bottomMargin = own + margin;
        view.setLayoutParams(params);
        return true;
    }

    /**
     * How far a view whose bottom is at [bottom] in a window [window] tall reaches into the navigation bar
     * [nav] tall at the window's foot: 0 for one that stops above it, never more than [nav].
     */
    static int intoTheNavigationBar(int bottom, int window, int nav) {
        if (nav <= 0 || window <= 0) return 0;
        return Math.max(0, Math.min(nav, bottom - (window - nav)));
    }

    /**
     * {@link #intoTheNavigationBar} for the strip a reel's seek bar is kept out of ({@link ReelSeekRoom#strip}):
     * the navigation bar [nav] or the system's gesture area [gestures], whichever is taller, or [unreported]
     * where the phone reports neither. Lifted only past the navigation bar, a seek bar on a reel with the pill
     * away still reached into the gesture area, and the seek bar's room put its own lift on top of the pill's.
     * During a drag each took the other's for Instagram's and let go, and the bar was left over the caption
     * (#450).
     */
    static int intoTheSeekBarsStrip(int bottom, int window, int nav, int gestures, int unreported) {
        return intoTheNavigationBar(bottom, window, ReelSeekRoom.strip(nav, gestures, unreported));
    }

    private static int liftReels(View view, View bar, int id, int wanted, java.util.Map<View, Integer> given,
            @Nullable java.util.Collection<View> seen, int depth) {
        if (view == bar || depth > 60) return 0;
        if (view.getId() == id && id != 0) {
            if (seen != null) seen.add(view);
            if (!(view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return 0;
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
            Integer ours = given.get(view);
            if (margins.bottomMargin == wanted) {
                if (wanted != 0) given.put(view, wanted);
                return 0;
            }
            if (margins.bottomMargin != 0 && (ours == null || ours != margins.bottomMargin)) return 0;
            margins.bottomMargin = wanted;
            view.setLayoutParams(margins);
            if (wanted == 0) given.remove(view);
            else given.put(view, wanted);
            return 1;
        }
        if (!(view instanceof ViewGroup)) return 0;
        ViewGroup group = (ViewGroup) view;
        int changed = 0;
        for (int i = 0; i < group.getChildCount(); i++) changed += liftReels(group.getChildAt(i), bar, id, wanted, given, seen, depth + 1);
        return changed;
    }

    /**
     * Gives each child of [sheets], Instagram's sheet holder and its neighbours, a bottom margin of
     * [wanted], all but the dimmed backdrop ([dimmer]), so a sheet stops above the navigation bar while
     * Instagram is answered 0 for it (#209, #222). As with the Reels viewers, a margin that is neither 0
     * nor one this gave, which [given] remembers, is Instagram's and stays. Returns how many changed.
     */
    static int sheetsAboveTheNavigationBar(ViewGroup sheets, int dimmer, int wanted, java.util.Map<View, Integer> given) {
        int changed = 0;
        for (int i = 0; i < sheets.getChildCount(); i++) {
            View view = sheets.getChildAt(i);
            if (dimmer != 0 && view.getId() == dimmer) continue;
            if (!(view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) continue;
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
            Integer ours = given.get(view);
            if (margins.bottomMargin == wanted) {
                if (wanted != 0) given.put(view, wanted);
                continue;
            }
            if (margins.bottomMargin != 0 && (ours == null || ours != margins.bottomMargin)) continue;
            margins.bottomMargin = wanted;
            view.setLayoutParams(margins);
            if (wanted == 0) given.remove(view);
            else given.put(view, wanted);
            changed++;
        }
        return changed;
    }

    /**
     * The view to raise so [anchor], something at the bottom of a reel, clears a floating pill: the child
     * holding it of the reel's layer of controls, the last view up from [anchor] before one that holds the
     * video ([media]). Raising that moves the caption, the buttons or the seek bar and leaves the video,
     * stickers and play button where they are. Null with no [media] id, or when nothing up from [anchor]
     * short of [stop] holds the video.
     */
    @Nullable
    static View reelBand(View anchor, int media, View stop) {
        if (media == 0) return null;
        View below = null, at = anchor;
        for (int depth = 0; depth < 16 && at != stop; depth++) {
            if (!(at.getParent() instanceof ViewGroup)) return null;
            ViewGroup up = (ViewGroup) at.getParent();
            if (up.findViewById(media) != null) return below != null ? below : at;
            below = at;
            at = up;
        }
        return null;
    }

    /**
     * Whether the seek bar of [anchor]'s reel, raised [lift], sits in a strip of its own right under the
     * reel's video: no higher than the video's bottom, and no further under it than the seek bar is tall.
     * Instagram 456 lays out a reel with a seek bar that way, the video stopping short of the viewer's foot
     * with the seek bar under it, so the gap {@link #reelsBandLift} keeps over the pill lifted the seek bar
     * onto the video's bottom edge, a strip of video showing under it (#827). Positions are the views' laid
     * out ones, so what this or Instagram moved them by doesn't count. [videos] is scratch space, left empty.
     * False when anything isn't found.
     */
    static boolean seekBarUnderItsVideo(View anchor, int media, int scrubber, View stop, int lift,
                                        java.util.List<View> videos) {
        if (media == 0 || scrubber == 0) return false;
        View holder = null;
        View at = anchor;
        for (int depth = 0; depth < 16 && at != stop && holder == null; depth++) {
            if (!(at.getParent() instanceof ViewGroup)) return false;
            ViewGroup up = (ViewGroup) at.getParent();
            if (up.findViewById(media) != null) holder = up;
            at = up;
        }
        if (holder == null) return false;
        View seekBar = anchor.getId() == scrubber ? anchor : holder.findViewById(scrubber);
        View video = holder.findViewById(media);
        if (seekBar == null || video == null || seekBar.getVisibility() != View.VISIBLE || seekBar.getHeight() <= 0) {
            return false;
        }
        videos.clear();
        reelMedia(video, videos, 0);
        int bottom = Integer.MIN_VALUE;
        for (View each : videos) {
            if (each.getVisibility() != View.VISIBLE || each.getHeight() <= 0) continue;
            int top = laidOutTop(each, holder);
            if (top != Integer.MIN_VALUE) bottom = Math.max(bottom, top + each.getHeight());
        }
        videos.clear();
        int top = laidOutTop(seekBar, holder);
        if (bottom == Integer.MIN_VALUE || top == Integer.MIN_VALUE) return false;
        int under = top - lift - bottom;
        return under >= 0 && under <= seekBar.getHeight();
    }

    /** [view]'s laid out top in [ancestor], leaving out translations and scrolls, or MIN_VALUE when it isn't in it. */
    static int laidOutTop(View view, View ancestor) {
        int top = 0;
        View at = view;
        for (int depth = 0; depth < 60 && at != ancestor; depth++) {
            top += at.getTop();
            if (!(at.getParent() instanceof View)) return Integer.MIN_VALUE;
            at = (View) at.getParent();
        }
        return at == ancestor ? top : Integer.MIN_VALUE;
    }

    /**
     * How far [band]'s content can scroll up before a shown child of it is cut off at the band's top: the
     * top of the highest one, or 0 with none.
     */
    public static int roomAbove(ViewGroup band) {
        int room = Integer.MAX_VALUE;
        for (int i = 0; i < band.getChildCount(); i++) {
            View child = band.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE || child.getHeight() <= 0) continue;
            room = Math.min(room, child.getTop());
        }
        return room == Integer.MAX_VALUE ? 0 : Math.max(0, room);
    }

    /**
     * Whether [view]'s translation is someone else's, to be left alone: neither 0 nor [ours], the last one
     * the pill gave it (null for none). A lift the seek bar's room gave the reel's seek bar row
     * ({@link ReelSeekRoom#holdsUp}) is the pill's to take over. Taken for Instagram's, the row kept only
     * that lift out of the navigation bar, and the seek bar stayed behind the pill (#704).
     */
    static boolean othersTranslation(View view, @Nullable Float ours) {
        float now = view.getTranslationY();
        return ours == null ? now != 0f && !ReelSeekRoom.holdsUp(view) : now != ours;
    }

    /** {@link #othersTranslation} for [view]'s scroll, which the seek bar's room gives the caption over the bar. */
    static boolean othersScroll(View view, @Nullable Integer ours) {
        int now = view.getScrollY();
        return ours == null ? now != 0 && !ReelSeekRoom.scrollsUp(view) : now != ours;
    }

    /**
     * Puts back at 0 each view under [band], [depth] levels down at most, that Litho left translated against
     * [band]'s own translation, and says how many. Litho ends an animation of one of its views by putting it
     * where its layout says inside the LithoView, counting the translations of the views it's in but not their
     * scrolls (#221). A seek bar row has less room over its seek bar than the pill's lift, so the rest of the
     * lift is a translation, and the animation Litho runs as the window grows back from picture in picture
     * left the seek bar's holder that much lower, on top of the pill (#450). Such a view's own translation and
     * those of the views between it and [band] add up to the opposite of [band]'s. Any other translation, a
     * slide still under way included, is left as it is.
     */
    static int keepUnderTheLift(View band, int depth) {
        float lift = band.getTranslationY();
        if (lift == 0f || !(band instanceof ViewGroup)) return 0;
        return putBackUnder((ViewGroup) band, lift, depth);
    }

    private static int putBackUnder(ViewGroup group, float above, int depth) {
        if (depth <= 0) return 0;
        int fixed = 0;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            float own = child.getTranslationY();
            if (own != 0f && own + above == 0f) {
                child.setTranslationY(0f);
                own = 0f;
                fixed++;
            }
            if (child instanceof ViewGroup) fixed += putBackUnder((ViewGroup) child, above + own, depth - 1);
        }
        return fixed;
    }

    /**
     * Puts each shown view under [view] whose id is [info] or [scrubber] in [anchors], and each whose id
     * is [footers] in [footerViews], without looking inside those.
     */
    static void reelAnchors(View view, int info, int scrubber, int footers, java.util.List<View> anchors,
            java.util.List<View> footerViews, int depth) {
        if (depth > 60 || view.getVisibility() != View.VISIBLE) return;
        int own = view.getId();
        if (own != View.NO_ID && own != 0) {
            if (own == footers) {
                footerViews.add(view);
                return;
            }
            if (own == info || own == scrubber) {
                anchors.add(view);
                return;
            }
        }
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            reelAnchors(group.getChildAt(i), info, scrubber, footers, anchors, footerViews, depth + 1);
        }
    }

    /**
     * How far Instagram's touch strip for a reel's seek bar runs on past the bottom of the seek bar, over
     * the top of the tab bar, so a drag that starts just under the line still seeks (#526). Read off 454
     * with HushGram paused: 28 px on a 2.8 density phone, as tall as the seek bar itself.
     */
    public static final int STRIP_BELOW_DP = 10;

    /**
     * Moves [strip], the strip Instagram lays over a reel's seek bar ({@link #TOUCH_STRIP}), so its bottom
     * edge is [below] pixels past the bottom edge of the seek bar ([scrubber]) showing in the one of
     * [viewers] it lies across, or of that viewer when no seek bar shows. That's where Instagram puts it
     * over its own bar. It never runs on past [floor], where the strip at the window's foot starts and a
     * drag is the system's (#633). Returns whether it moved.
     *
     * <p>Instagram places the strip by how far the reel stops above the bottom of the screens, measured
     * as it lays them out. Back from another screen (HushGram's settings, say) it measures while its own
     * margin under the screens is back on for a frame, with the viewer's margin from a floating pill
     * counted too: the strip sat a bar's height too high, over the reel's More button and name, and took
     * their taps. Measured before a viewer was kept above the pill, it sits over the pill's top instead.
     * A strip anchored from the top, or not laid out yet, is left alone.
     */
    public static boolean stripOnTheReel(View strip, Iterable<View> viewers, int scrubber, int below, int floor,
                                         Rect scratch) {
        if (strip == null || !strip.isShown() || !strip.isLaidOut() || strip.isLayoutRequested()) return false;
        if (!(strip.getLayoutParams() instanceof FrameLayout.LayoutParams)) return false;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) strip.getLayoutParams();
        if ((params.gravity & Gravity.VERTICAL_GRAVITY_MASK) != Gravity.BOTTOM) return false;
        int[] at = new int[2];
        strip.getLocationOnScreen(at);
        int left = at[0], right = at[0] + strip.getWidth(), bottom = at[1] + strip.getHeight();
        View viewer = null;
        int widest = 0;
        for (View candidate : viewers) {
            if (candidate == null || !candidate.isShown() || candidate.isLayoutRequested()
                    || !candidate.getGlobalVisibleRect(scratch)) continue;
            int across = Math.min(right, scratch.right) - Math.max(left, scratch.left);
            if (across > widest) {
                widest = across;
                viewer = candidate;
            }
        }
        if (viewer == null) return false;
        View seekBar = scrubber == 0 ? null : shownWithId(viewer, scrubber, scratch, 0);
        View anchor = seekBar != null ? seekBar : viewer;
        anchor.getLocationOnScreen(at);
        int anchorBottom = at[1] + anchor.getHeight();
        int off = bottom - Math.max(anchorBottom, Math.min(anchorBottom + Math.max(0, below), floor));
        if (off == 0 || params.bottomMargin + off < 0) return false;
        params.bottomMargin += off;
        strip.setLayoutParams(params);
        return true;
    }

    /**
     * Whether [x], [y], in [bar]'s own pixels, lie on [strip], Instagram's touch strip for a reel's seek
     * bar, while it shows, and on [bar] too. The strip runs over the pill's top edge, and a drag started
     * there is the seek bar's, never a slide across the tabs (#526). Above the bar the strip's own gate
     * decides, so a tap on a reel's button it covers still reaches the button (#452).
     */
    static boolean onTheStrip(@Nullable View strip, View bar, float x, float y) {
        if (x < 0 || y < 0 || x >= bar.getWidth() || y >= bar.getHeight()) return false;
        if (strip == null || !strip.isShown() || strip.getWidth() <= 0 || strip.getHeight() <= 0) return false;
        int[] at = new int[2];
        strip.getLocationOnScreen(at);
        float left = at[0], top = at[1];
        bar.getLocationOnScreen(at);
        float sx = x + at[0] - left, sy = y + at[1] - top;
        return sx >= 0 && sx < strip.getWidth() && sy >= 0 && sy < strip.getHeight();
    }

    /**
     * Whether a press at [x], [y], in [bar]'s own pixels, goes to something drawn over the bar first, the way
     * Android hands a press out: a sheet or menu Instagram opened over the bar, say. The Reels share sheet's
     * Send button sits right where the seek bar's strip runs over the pill, and a press there went to the strip
     * and seeked the reel instead of sending (#526). That sheet isn't in the holder {@link #showsASheet} knows.
     */
    static boolean coveredAt(View bar, float x, float y) {
        if (!bar.isAttachedToWindow()) return false;
        int[] at = new int[2];
        bar.getLocationInWindow(at);
        View taker = firstTaker(bar.getRootView(), bar, Math.round(x + at[0]), Math.round(y + at[1]), new Rect());
        return taker != null && taker != bar;
    }

    /**
     * The first view in [view]'s tree offered a press at [x], [y], in the window's pixels, that would take it:
     * [bar] itself once the press reaches it, or a shown view over it that's clickable or long-clickable.
     * Children are asked the way a ViewGroup offers a press, the highest first and, at the same height, the
     * last drawn first. Null when nothing there would take it.
     */
    @Nullable
    static View firstTaker(View view, View bar, int x, int y, Rect scratch) {
        if (view == bar) return bar;
        if (view.getVisibility() != View.VISIBLE) return null;
        if (!view.getGlobalVisibleRect(scratch) || !scratch.contains(x, y)) return null;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int count = group.getChildCount();
            View[] order = new View[count];
            for (int i = 0; i < count; i++) order[i] = group.getChildAt(i);
            // Stable, so children at the same height keep their drawing order.
            java.util.Arrays.sort(order, (a, b) -> Float.compare(a.getZ(), b.getZ()));
            for (int i = count - 1; i >= 0; i--) {
                View taker = firstTaker(order[i], bar, x, y, scratch);
                if (taker != null) return taker;
            }
        }
        return view.isClickable() || view.isLongClickable() ? view : null;
    }

    /**
     * Makes the ring round [badge] clear (#315): a GradientDrawable background gets a clear stroke
     * [width] wide. One not in [cleared] is cleared as usual and added, and that's the true answer.
     * One cleared before is cleared again only while the badge waits to redraw, and without asking for
     * a frame: Instagram strokes a dot again in place when a tab is picked, and asks for the redraw
     * itself, while a frame asked for here would come back here and ask for another.
     */
    static boolean clearRing(View badge, int width, java.util.Set<Drawable> cleared) {
        Drawable background = badge.getBackground();
        if (!(background instanceof GradientDrawable)) return false;
        // Mutated first: a dot's drawable comes from Instagram's resources, shared with every other dot.
        GradientDrawable ring = (GradientDrawable) background.mutate();
        if (cleared.add(ring)) {
            ring.setStroke(width, Color.TRANSPARENT);
            return true;
        }
        if (!badge.isDirty()) return false;
        Drawable.Callback callback = ring.getCallback();
        ring.setCallback(null);
        try {
            ring.setStroke(width, Color.TRANSPARENT);
        } finally {
            ring.setCallback(callback);
        }
        return false;
    }

    /**
     * Puts back the liquid look's shift ([shifted]), fade ([faded]) and tuck ([tucked]) on every tab that is no
     * longer in [bar], wherever nothing else changed it since, and forgets that tab. Unfolding a foldable has
     * Instagram move the bar's own tabs into its side rail, and the tabs took their shifts along: out of line
     * there, or off the rail altogether (#764). Folding moves them back, and the look arranges them again.
     * Returns how many tabs it let go.
     */
    static int tabsThatLeft(ViewGroup bar, Map<View, Float> shifted, Map<View, Float> faded,
                            Map<View, Boolean> tucked) {
        if (shifted.isEmpty() && faded.isEmpty() && tucked.isEmpty()) return 0;
        java.util.Set<View> gone = new java.util.HashSet<>();
        for (View tab : shifted.keySet()) if (tab != null && tab.getParent() != bar) gone.add(tab);
        for (View tab : faded.keySet()) if (tab != null && tab.getParent() != bar) gone.add(tab);
        for (View tab : tucked.keySet()) if (tab != null && tab.getParent() != bar) gone.add(tab);
        for (View tab : gone) {
            Float shift = shifted.remove(tab);
            if (shift != null && tab.getTranslationX() == shift) tab.setTranslationX(0f);
            Float alpha = faded.remove(tab);
            if (alpha != null && tab.getAlpha() == alpha) tab.setAlpha(1f);
            if (tucked.remove(tab) != null && tab.getVisibility() == View.INVISIBLE) tab.setVisibility(View.VISIBLE);
        }
        return gone.size();
    }

    /** Whether [drawable] is a ripple with nothing in it but its mask: a touch's feedback, which draws nothing at rest. */
    static boolean touchFeedbackOnly(Drawable drawable) {
        if (!(drawable instanceof RippleDrawable)) return false;
        RippleDrawable ripple = (RippleDrawable) drawable;
        for (int i = 0; i < ripple.getNumberOfLayers(); i++) {
            if (ripple.getId(i) != android.R.id.mask) return false;
        }
        return true;
    }

    /** The view with [id] under [view] that shows on screen, or null. Pages scrolled off the screen are skipped. */
    @Nullable
    private static View shownWithId(View view, int id, Rect scratch, int depth) {
        if (depth > 60 || view.getVisibility() != View.VISIBLE) return null;
        boolean onScreen = view.getGlobalVisibleRect(scratch);
        if (view.getId() == id) return onScreen ? view : null;
        if (!onScreen || !(view instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View found = shownWithId(group.getChildAt(i), id, scratch, depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    /**
     * Puts each SurfaceView under [parent]'s first [count] children in [into], with every view on the way
     * down to one, and says whether there was any. The glass draws those views itself so it can leave the
     * SurfaceViews out. A recording holds the views under the bar, not a picture of them, and a SurfaceView
     * drawn a second time, into the glass, has its picture moved there (#136): the video dropped to the
     * bottom of the screen, under the bar, and left black where it played.
     */
    public static boolean surfacePaths(ViewGroup parent, int count, java.util.Set<View> into) {
        into.clear();
        boolean found = false;
        for (int i = 0; i < count; i++) found |= findSurfaces(parent.getChildAt(i), into, 0);
        return found;
    }

    private static boolean findSurfaces(View view, java.util.Set<View> into, int depth) {
        if (view instanceof android.view.SurfaceView) {
            into.add(view);
            return true;
        }
        if (!(view instanceof ViewGroup) || depth > 100) return false;
        ViewGroup group = (ViewGroup) view;
        boolean found = false;
        for (int i = 0, n = group.getChildCount(); i < n; i++) found |= findSurfaces(group.getChildAt(i), into, depth + 1);
        if (found) into.add(view);
        return found;
    }

    /**
     * Sets [into] to map the strip of the bar's parent the glass shows onto the backdrop node, at [scale]
     * of its size, and returns the strip's top. The strip is [tall] high and starts at [x0]. A floating pill
     * has the screens running on behind it, so it shows what's right behind it, from [pillTop] less [pad]
     * (#262). A docked bar has only its own colour behind it, so it shows the strip just above [barTop],
     * upside down, as if the glass reflected it.
     */
    static float backdropSource(Matrix into, boolean floating, float scale, float x0, float barTop, float pillTop,
            float pad, float tall) {
        float top = floating ? pillTop - pad : barTop - tall;
        into.setTranslate(-x0, floating ? -top : -(top + tall));
        if (!floating) into.postScale(1f, -1f);
        into.postScale(scale, scale);
        return top;
    }

    /**
     * Puts [view] in [skipped], and it and every view up from it to [parent]'s child in [paths], when
     * [view] sits under [parent], and says whether it does. The glass then draws round [view] the way it
     * draws round a SurfaceView ({@link #drawLeavingOutSurfaces}) and never draws [view] itself. That keeps
     * a Reels viewer out of the blur, so the reel's video is drawn once, where it plays (#222).
     */
    static boolean leaveOut(View view, ViewGroup parent, java.util.Set<View> paths, java.util.Set<View> skipped) {
        if (!under(view, parent)) return false;
        for (View at = view; at != parent; at = (View) at.getParent()) paths.add(at);
        skipped.add(view);
        return true;
    }

    private static boolean under(View view, ViewGroup parent) {
        android.view.ViewParent up = view.getParent();
        for (int depth = 0; depth < 100 && up != null; depth++) {
            if (up == parent) return true;
            up = up.getParent();
        }
        return false;
    }

    /**
     * Draws [view] into [canvas] where its parent would, leaving out the SurfaceViews in [paths]. A view on
     * the way down to one is drawn piece by piece, its background and then each child, and any other view
     * draws itself whole. A video in a SurfaceView is a layer under the window, never in the views, so its
     * place is cleared, the way the SurfaceView clears its hole in the window, and the pill shows the video
     * through its tint. Before, the backgrounds round the video drew there, black on a feed post (#144).
     *
     * <p>A view whose drawing throws, such as a row Instagram is recycling as a list scrolls, is left out
     * where it stopped and the rest still draws. Returns the first such throw, or null. Before, it cut the
     * whole recording short, and the glass dropped to its plain tint for that frame and back, a flicker
     * while swiping (#429).
     */
    @Nullable
    public static Throwable drawLeavingOutSurfaces(Canvas canvas, View view, java.util.Set<View> paths, int depth) {
        return drawLeavingOutSurfaces(canvas, view, paths, java.util.Collections.emptySet(), null, depth);
    }

    /** {@link #drawLeavingOutSurfaces}, leaving out the views in [skipped] too, for the glass outside this package. */
    @Nullable
    public static Throwable drawLeavingOut(Canvas canvas, View view, java.util.Set<View> paths, java.util.Set<View> skipped) {
        return drawLeavingOutSurfaces(canvas, view, paths, skipped, 0);
    }

    /** {@link #drawLeavingOutSurfaces}, leaving out the views in [skipped] too ({@link #leaveOut}). */
    @Nullable
    static Throwable drawLeavingOutSurfaces(Canvas canvas, View view, java.util.Set<View> paths,
            java.util.Set<View> skipped, int depth) {
        return drawLeavingOutSurfaces(canvas, view, paths, skipped, null, depth);
    }

    /** {@link #drawLeavingOutSurfaces}, drawing the frame [frames] has for a SurfaceView in its place, when it has one ({@link SurfaceFrames}). */
    @Nullable
    static Throwable drawLeavingOutSurfaces(Canvas canvas, View view, java.util.Set<View> paths,
            java.util.Set<View> skipped, @Nullable java.util.function.Function<View, android.graphics.Bitmap> frames,
            int depth) {
        return drawLeavingOutSurfaces(canvas, view, paths, skipped, frames, null, depth);
    }

    /** {@link #drawLeavingOutSurfaces}, with [reels] painting the place of each view in [skipped] ({@link ReelFrames}, #583). */
    @Nullable
    static Throwable drawLeavingOutSurfaces(Canvas canvas, View view, java.util.Set<View> paths,
            java.util.Set<View> skipped, @Nullable java.util.function.Function<View, android.graphics.Bitmap> frames,
            @Nullable ReelFrames reels, int depth) {
        if (view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f) return null;
        if (skipped.contains(view)) {
            if (reels != null) reels.draw(canvas, view);
            return null;
        }
        if (view instanceof android.view.SurfaceView) {
            drawSurfacePlace(canvas, view, frames == null ? null : frames.apply(view));
            return null;
        }
        Throwable failed = null;
        int saved = canvas.save();
        intoBackdrop++;
        try {
            canvas.translate(view.getLeft(), view.getTop());
            if (!view.getMatrix().isIdentity()) canvas.concat(view.getMatrix());
            if (!(view instanceof ViewGroup) || !paths.contains(view) || depth > 100) {
                drawWhole(canvas, view);
            } else {
                ViewGroup group = (ViewGroup) view;
                if (group.getClipChildren()) canvas.clipRect(0, 0, view.getWidth(), view.getHeight());
                Drawable background = view.getBackground();
                if (background != null) background.draw(canvas);
                canvas.translate(-view.getScrollX(), -view.getScrollY());
                for (int i = 0, n = group.getChildCount(); i < n; i++) {
                    Throwable child = drawLeavingOutSurfaces(canvas, group.getChildAt(i), paths, skipped, frames, reels,
                            depth + 1);
                    if (failed == null) failed = child;
                }
            }
        } catch (RuntimeException failure) {
            failed = failure;
        } finally {
            intoBackdrop--;
            // Whatever saves a throw left open go with it.
            canvas.restoreToCount(saved);
        }
        return failed;
    }

    /** How deep the glass is in drawing views into a backdrop right now ({@link #drawingIntoBackdrop}). Main thread. */
    private static int intoBackdrop;

    /**
     * Whether the views drawing now are going into a glass's backdrop ({@link #drawLeavingOutSurfaces}) rather than onto
     * the screen. A frosted band drawn there leaves its own backdrop out, so two backdrops never hold each other (#1175).
     */
    static boolean drawingIntoBackdrop() {
        return intoBackdrop > 0;
    }

    /**
     * Draws [view] whole into [canvas], scrolled as it is on screen. From Android 12 a list's overscroll stretch
     * lands on whichever render node its canvas is recording, and a view takes it back off only its own node,
     * before recording that again. Drawn straight into a glass's backdrop, a pull at the end of a chat stretched
     * the backdrop a little more each frame and nothing ever put it back, so the header's glass went dark and
     * stayed (#1051, D#1045). A view that may stretch goes into a fresh node of its own inside the recording, so
     * its stretch ends with that node. What it drew before a throw still shows ({@link #drawLeavingOutSurfaces}).
     */
    static void drawWhole(Canvas canvas, View view) {
        int width = view.getWidth();
        int height = view.getHeight();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && canvas instanceof android.graphics.RecordingCanvas
                && width > 0 && height > 0 && mayStretch(view)) {
            RenderNode own = new RenderNode("hushgram-scroller");
            own.setPosition(0, 0, width, height);
            own.setClipToBounds(false);
            Canvas inner = own.beginRecording(width, height);
            RuntimeException threw = null;
            try {
                inner.translate(-view.getScrollX(), -view.getScrollY());
                view.draw(inner);
            } catch (RuntimeException failure) {
                threw = failure;
            } finally {
                own.endRecording();
            }
            ((android.graphics.RecordingCanvas) canvas).drawRenderNode(own);
            if (threw != null) throw threw;
            return;
        }
        canvas.translate(-view.getScrollX(), -view.getScrollY());
        view.draw(canvas);
    }

    /** Whether [view] may draw an overscroll stretch: a scrolling view group that hasn't turned overscroll off. */
    static boolean mayStretch(View view) {
        if (!(view instanceof ViewGroup) || view.getOverScrollMode() == View.OVER_SCROLL_NEVER) return false;
        return view.isNestedScrollingEnabled() || view.isScrollContainer()
                || view.canScrollVertically(1) || view.canScrollVertically(-1)
                || view.canScrollHorizontally(1) || view.canScrollHorizontally(-1);
    }

    /**
     * Draws what the glass blurs into [recording]: the bar's colour [base], and over it the views before
     * [barIndex] in [parent] that cross the strip from [top], [tall] high. Instagram's screens leave most
     * of their background to the window, so those rows record nothing. Where the blur came out see-through
     * like that, the sharp screen underneath showed through a clear pill (#583). The colour fills what they
     * leave, and a SurfaceView's place is still cleared over it. Returns the first view's draw that threw
     * and was left out ({@link #drawLeavingOutSurfaces}), or null.
     */
    @Nullable
    static Throwable drawUnderBar(Canvas recording, int base, ViewGroup parent, int barIndex, float top, float tall,
            java.util.Set<View> paths, java.util.Set<View> skipped,
            @Nullable java.util.function.Function<View, android.graphics.Bitmap> frames, @Nullable ReelFrames reels) {
        recording.drawColor(base);
        Throwable failed = null;
        for (int i = 0; i < barIndex; i++) {
            View sibling = parent.getChildAt(i);
            if (sibling.getWidth() <= 0 || sibling.getBottom() <= top || sibling.getTop() >= top + tall) continue;
            Throwable threw = drawLeavingOutSurfaces(recording, sibling, paths, skipped, frames, reels, 0);
            if (failed == null) failed = threw;
        }
        return failed;
    }

    private static final Paint SURFACE_CLEAR = new Paint();
    private static final Paint SURFACE_FRAME = new Paint(Paint.FILTER_BITMAP_FLAG);

    static {
        SURFACE_CLEAR.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR));
    }

    /** Draws [frame] over [surface]'s place, stretched to it, or clears the place when there's no frame. */
    private static void drawSurfacePlace(Canvas canvas, View surface, @Nullable android.graphics.Bitmap frame) {
        int saved = canvas.save();
        canvas.translate(surface.getLeft(), surface.getTop());
        if (!surface.getMatrix().isIdentity()) canvas.concat(surface.getMatrix());
        RectF place = new RectF(0, 0, surface.getWidth(), surface.getHeight());
        if (frame != null && !frame.isRecycled()) canvas.drawBitmap(frame, null, place, SURFACE_FRAME);
        else canvas.drawRect(place, SURFACE_CLEAR);
        canvas.restoreToCount(saved);
    }

    @Nullable
    static View find(View root, String name) {
        int id = id(root.getContext(), name);
        return id == 0 ? null : root.findViewById(id);
    }

    /** Whether [holder], Instagram's bottom sheet holder ({@link #SHEET_HOLDER}), is shown with a sheet in it. */
    static boolean showsASheet(@Nullable View holder) {
        if (!(holder instanceof ViewGroup) || !holder.isShown()) return false;
        ViewGroup sheets = (ViewGroup) holder;
        for (int i = 0; i < sheets.getChildCount(); i++) {
            View sheet = sheets.getChildAt(i);
            if (sheet.getVisibility() == View.VISIBLE && sheet.getHeight() > 0) return true;
        }
        return false;
    }

    /** The first shown view called [name] under [root], or null ({@link #shownById}). */
    @Nullable
    static View findShown(View root, String name) {
        int id = id(root.getContext(), name);
        return id == 0 ? null : shownById(root, id);
    }

    /**
     * The first view with [id] under [root] whose branch is all visible, or null. findViewById stops at
     * the first match, and Instagram keeps hidden copies of some views ahead of the one on screen, like
     * the gone account chevron in the top bar other screens share (#431). Hidden branches aren't walked.
     */
    @Nullable
    public static View shownById(View root, int id) {
        if (id == 0 || root.getVisibility() != View.VISIBLE) return null;
        if (root.getId() == id) return root;
        if (!(root instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            View found = shownById(group.getChildAt(i), id);
            if (found != null) return found;
        }
        return null;
    }

    /**
     * Whether [screen], a story viewer or a chat, shows, laid out, with no screen showing after it in its
     * container. A screen opened from it, such as a profile, goes after it there and has the bar.
     */
    static boolean onTop(@Nullable View screen) {
        if (screen == null || !screen.isShown() || screen.getHeight() <= 0) return false;
        return shownAfter(screen) == null;
    }

    /** The first view showing after [screen] in its container, which keeps it from being {@link #onTop on top}, or null. */
    @Nullable
    private static View shownAfter(View screen) {
        if (!(screen.getParent() instanceof ViewGroup)) return null;
        ViewGroup container = (ViewGroup) screen.getParent();
        for (int i = container.indexOfChild(screen) + 1, n = container.getChildCount(); i < n; i++) {
            View later = container.getChildAt(i);
            if (covers(later, screen)) return later;
        }
        return null;
    }

    /**
     * Whether [later], after [screen] in its container, is a screen over it: shown, at least half of [screen]'s
     * size each way, not slid off it, and drawing something. A clear or empty view, or a strip, left after a story
     * viewer kept the bar up over its reply box and Like button (#1236).
     */
    static boolean covers(View later, View screen) {
        if (later.getVisibility() != View.VISIBLE || later.getAlpha() <= 0f) return false;
        int width = later.getWidth();
        int height = later.getHeight();
        if (height <= 0 || width * 2 < screen.getWidth() || height * 2 < screen.getHeight()) return false;
        if (Math.abs(later.getTranslationX()) >= width || Math.abs(later.getTranslationY()) >= height) return false;
        return drawsSomething(later, COVER_DEPTH);
    }

    /** How deep {@link #drawsSomething} looks for a view that draws before it takes a branch as drawing. */
    private static final int COVER_DEPTH = 4;

    /** Whether [view] draws anything: a background, a view of its own kind, or a child that draws, [depth] levels down. */
    private static boolean drawsSomething(View view, int depth) {
        if (view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return false;
        }
        if (view.getBackground() != null) return true;
        if (!(view instanceof ViewGroup)) return view.getClass() != View.class;
        if (depth <= 0) return true;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0, n = group.getChildCount(); i < n; i++) {
            if (drawsSomething(group.getChildAt(i), depth - 1)) return true;
        }
        return false;
    }

    /** The story viewer under [root] that {@link #onTop shows on top}, or null. */
    @Nullable
    static View storyShownOnTop(View root) {
        return shownOnTop(root, STORY_ROOT);
    }

    /**
     * The view named [name] under [root] that {@link #onTop shows on top}, or null. Every one in the tree
     * is looked at, not just the first one with the id, since Instagram can keep an old story viewer
     * there, hidden, ahead of the one that shows (#450).
     */
    @Nullable
    static View shownOnTop(View root, String name) {
        int id = id(root.getContext(), name);
        if (id == 0) return null;
        ArrayDeque<View> todo = new ArrayDeque<>();
        todo.add(root);
        while (!todo.isEmpty()) {
            View view = todo.poll();
            if (view.getVisibility() != View.VISIBLE) continue;
            if (view.getId() == id && onTop(view)) return view;
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0, n = group.getChildCount(); i < n; i++) todo.add(group.getChildAt(i));
            }
        }
        return null;
    }

    /** A screen the bar steps aside for, by its root's id name: the one last found, and when it was looked for. */
    static final class ShownOnTop {
        private final String name;
        private WeakReference<View> last = new WeakReference<>(null);
        private long lookedAt = -SHEET_LOOK_MS;
        /** The count for a screen found under another view, or null to not count it. */
        @Nullable
        private final String underCount;
        /** The view last found over the screen, so each one is counted once. */
        private WeakReference<View> over = new WeakReference<>(null);

        ShownOnTop(String name) {
            this(name, null);
        }

        ShownOnTop(String name, @Nullable String underCount) {
            this.name = name;
            this.underCount = underCount;
        }

        /** Has the next look go ahead when [root] holds the screen at all, as a layout may just have put it up (#751). */
        void laidOut(View root) {
            int id = id(root.getContext(), name);
            if (id != 0 && root.findViewById(id) != null) lookedAt = -SHEET_LOOK_MS;
        }

        /** Whether the screen shows {@link #onTop on top} in [root]'s window. */
        boolean in(View root) {
            return shownIn(root) != null;
        }

        /** The screen while it shows {@link #onTop on top} in [root]'s window, else null. */
        @Nullable
        View shownIn(View root) {
            View screen = last.get();
            boolean here = screen != null && screen.getRootView() == root;
            if (here && onTop(screen)) return screen;
            // One that left the window is looked for again at once. One still here but not on top may
            // be an old one Instagram kept, hidden, while a new one shows (#450), so that's looked past
            // as often as a missing one is.
            long now = SystemClock.uptimeMillis();
            if ((screen == null || here) && now - lookedAt < SHEET_LOOK_MS) return null;
            lookedAt = now;
            View shown = shownOnTop(root, name);
            if (shown != null || !here) last = new WeakReference<>(shown);
            if (shown == null && underCount != null) noteWhatIsOver(root);
            return shown;
        }

        /**
         * Counts a screen that shows with another view after it, and names that view in the debug log. The
         * bar stays up then, which is right for a profile opened from a story and wrong for anything the
         * story still shows through (#1236).
         */
        private void noteWhatIsOver(View root) {
            View screen = findShown(root, name);
            View later = screen == null || screen.getHeight() <= 0 ? null : shownAfter(screen);
            if (later == over.get()) return;
            over = new WeakReference<>(later);
            if (later == null) return;
            HookStatus.counted(FamilyNames.GLASS_TAB_BAR, underCount);
            Logger.printDebug(() -> "Glass tab bar: " + name + " is under " + later.getClass().getName() + " "
                    + idName(later));
        }
    }

    /**
     * Proportions of the floating tab bar on the iPhone: the pill is about 90% of the screen's width
     * (5% left clear each side, so it floats without touching the edges), with its tabs 7dp in from its
     * ends. It's as tall as the bar Instagram laid out, less a gap above and under. A wide screen keeps
     * the pill from growing past {@link #MAX_PILL_DP}.
     */
    static final float SIDE_SHARE = 0.05f;
    static final int MIN_SIDE_DP = 16;
    static final int MAX_PILL_DP = 420;
    static final int INNER_DP = 7;
    /**
     * The bar keeps the height Instagram laid every screen out for, floating or not, so nothing it keeps
     * clear above the bar, a reel's seek bar included, is covered. The pill sits this far in from the top
     * and the bottom of that height.
     */
    static final int FIT_GAP_DP = 1;
    /**
     * The room a reel's seek bar keeps above the pill's slot on the Reels tab ({@link #reelsBandLift}, #187),
     * unless Instagram put the seek bar in a strip of its own under the video ({@link #seekBarUnderItsVideo}, #827).
     */
    static final int REELS_GAP_DP = 8;
    /**
     * Where the glass's blur slider starts (#391). Light enough that a post's thin white icons under the
     * pill still read as soft shapes. The 18 dp it started on before smeared them into a flat tint (#289).
     */
    public static final int BLUR_DP = 8;
    /** The selected tab's capsule sits 4dp in from the pill's top and bottom and stands 4dp past its slot. */
    static final int HIGHLIGHT_INSET_DP = 4;
    static final int HIGHLIGHT_GROW_DP = 4;
    /**
     * The ids of Instagram's count and dot badges on a tab, which it rings in the bar's own colour so a
     * badge stands off the icon. On the glass that ring shows as a solid outline (#315), so it goes clear.
     */
    static final String[] BADGES = {"notification", "led_badge"};
    /** The ring's width, as Instagram draws it for both badges. A clear stroke keeps it, so the badge keeps its size. */
    static final int BADGE_RING_DP = 2;

    /** The blur is worked out at a quarter of the size, which also blurs it more for the same work. */
    static final int DOWNSAMPLE = 4;
    /**
     * A frame whose layout has already run this long is late: the glass records nothing in it and catches up in
     * a later frame. At 90 Hz a frame has 11 ms, and Instagram's own layout after a tab tap can take 50 ms or
     * more, which nothing here can shorten but nothing here should add to.
     */
    static final long LATE_FRAME_MS = 5;
    /** A blur this old is recorded even in a late frame, so the glass never trails what's under it for long. */
    static final long MAX_STALE_MS = 150;
    /**
     * The blur is recorded again at most this often. A blurred strip looks the same at 30 frames a second as
     * at 90, and each recording makes the GPU render the blur layer again for that frame: on a phone at 90 Hz
     * recording every frame doubled the GPU's busy time.
     */
    public static final long RECORD_EVERY_MS = 33;
    /** Blur recordings that may fail in a row before the blur rests ({@link BlurTries}, #262). */
    static final int BLUR_TRIES = 3;
    /** How long the blur rests on the plain tint after {@link #BLUR_TRIES} failed recordings in a row. */
    static final long BLUR_REST_MS = 2000;
    /** How long the capsule takes to slide to a new tab. */
    static final long SLIDE_MS = 280;
    /** How long the liquid look's bubble springs to a new tab before it rests there (#289). Never under {@link #SLIDE_MS}. */
    static final long SPRING_MS = 600;
    /** How fast the bubble's spring swings, in radians a second: one swing in 0.4 s, about what iOS springs use. */
    static final double SPRING_SPEED = 2 * Math.PI / 0.4;
    /** How much of each swing the spring loses. This much carries the bubble about 7 percent past its tab. */
    static final double SPRING_DAMPING = 0.65;
    /** How long a missing shadow or content view stays unsearched before the parent is walked for it again. */
    static final long RESEARCH_MS = 500;
    /**
     * How many redraws a run of misses asks for, so a view that turns up after a screen switch is
     * found even when nothing else draws the bar, without a bar that never has one drawing forever.
     */
    static final int MISS_REDRAWS = 4;
    /**
     * How often the views are walked for a Reels viewer to keep above a floating pill's slot. A change of
     * the margin it wants is walked for at once.
     */
    static final long REELS_LOOK_MS = 100;
    /**
     * The least time between frames held back for a layout this asked for (a Reels viewer's or a sheet's
     * new margin), so views Instagram keeps putting back can never stop the window from drawing.
     */
    static final long HOLD_BACK_MS = 100;
    /** Counted in the glass family's Diagnostics line each time a Reels viewer's margin is set under the pill. */
    static final String COUNT_REELS_LIFTED = "Reels viewer kept above the pill's slot";
    /** Counted each time Instagram asked for its solid bar on Reels and the floating one was kept (#1187). */
    static final String COUNT_PLAIN_FLOATS = "Instagram's floating bar kept on Reels";
    /** Counted each time a reel's caption, buttons or seek bar is raised clear of a footer laid over the reel (#260). */
    static final String COUNT_REEL_RAISED = "Reel's caption or seek bar raised over its footer";
    /** Counted each time the content of a Reels page that isn't a reel, such as Suggested for you, is raised clear of the pill (#1063). */
    static final String COUNT_REELS_CARD_RAISED = "Reels page that isn't a reel raised over the pill";
    /** What a reel's video or cover moved up to where the slot would put it, with the reel behind the pill, is counted under (#450). */
    static final String COUNT_REEL_MEDIA_PLACED = "Reel behind the pill placed as over the slot";
    /** Counted each time a view Litho put back down under a raised reel band is lifted with the band again (#450). */
    static final String COUNT_LITHO_PUT_BACK = "Reel's seek bar kept up after Litho put it back";
    /** How many levels under a raised reel band are looked at for a view Litho put back down ({@link #keepUnderTheLift}). */
    static final int PUT_BACK_DEPTH = 3;
    /** Counted each time a footer under a reel is laid over the reel instead of shrinking it (#260). */
    static final String COUNT_FOOTER_OVERLAID = "Footer laid over the reel";
    /**
     * The least time between frames held back to lay out a footer laid over a reel again, so the
     * shrunk reel Instagram laid out never shows, without a footer that keeps changing holding every frame.
     */
    static final long FOOTER_REDRAW_MS = 500;
    /** Counted each time a video in a SurfaceView shows up under the bar, with none there before, and is kept out of the blur. */
    static final String COUNT_VIDEO_LEFT_OUT = "Video kept out of the blur";
    /** Counted the first time a frame of a video in a SurfaceView under the bar is copied into the blur, each time one comes under it (#144). */
    static final String COUNT_VIDEO_COPIED = "Video frame copied into the blur";
    /**
     * Counted each time a reel on a SurfaceView comes under the pill, with none there before, and is blurred in its own
     * view, from Android 17 ({@link SurfaceBlur}, #1209).
     */
    static final String COUNT_REEL_SURFACE_BLURRED = "Reel blurred in its own view";
    /**
     * Counted each time a video on a SurfaceView outside the Reels viewers, a feed post's, comes under the pill, with
     * none there before, and is blurred in its own view, from Android 17 ({@link SurfaceBlur}, #1209).
     */
    static final String COUNT_VIDEO_SURFACE_BLURRED = "Video blurred in its own view";
    /** Counted each time the blur fails {@link #BLUR_TRIES} recordings in a row and rests on the plain tint. */
    static final String COUNT_BLUR_RESTED = "Blur rested after failing";
    /** Counted each time a tab's own background, Instagram's selected tab capsule, is taken off under the pill. */
    static final String COUNT_TAB_BACKGROUND = "Tab's own capsule taken off";
    /** Counted each time Instagram's touch strip for a reel's seek bar is moved back onto the seek bar. */
    static final String COUNT_STRIP_KEPT = "Seek bar's touch strip kept on the reel";
    static final String COUNT_STRIP_WATCHED = "seek bar strip watching";
    /** Counted each time a tab bar Instagram built after its activity resumed, as after an account switch, gets the glass (discussion #1050). */
    static final String COUNT_LATE_BAR = "Late tab bar restyled";
    /** Counted each time the navigation bar's height is answered 0 so the screens run behind the gesture handle (#144). */
    static final String COUNT_NAV_BEHIND = "Screens run behind the gesture handle";
    /** Counted each time the pill shows or hides and the window's insets are asked for again. */
    static final String COUNT_INSETS_AGAIN = "Insets asked again for the pill";
    /** Counted each time Instagram's bottom sheets are moved to stop the navigation bar's height above the edge, or back (#209, #222). */
    static final String COUNT_SHEETS_LIFTED = "Sheets kept above the navigation bar";
    /** Counted each time the bar, left showing by Instagram over a story, is hidden for it (#224). */
    static final String COUNT_STORY_ASIDE = "Bar hidden over a story";
    /** Counted once for each view found over an open story, which leaves the bar up (#1236). */
    static final String COUNT_STORY_UNDER = "Bar left up, a view sits over the story";
    /** Counted each time the floating pill, left showing by Instagram over a chat, is hidden for it (#632). */
    static final String COUNT_CHAT_ASIDE = "Bar hidden over a chat";
    /** Counted once for each bar whose Search tab the liquid look puts in a circle of its own (#65). */
    static final String COUNT_SEARCH_APART = "Search put in its own circle";
    /** Counted each time tabs Instagram moved out of the bar, as into a foldable's side rail, are put back (#764). */
    static final String COUNT_TABS_LEFT = "Tabs out of the bar put back";
    /** Counted each time a tab badge's ring, new to the glass, is made clear (#315). */
    static final String COUNT_BADGE_RING = "Tab badge's ring made clear";
    /** Counted each time a tab icon is recolored for glass its tint made the other shade from the bar (#875). */
    static final String COUNT_ICON_RECOLORED = "Tab icon recolored for the tint";

    /** Liquid look (#65): the clear gap between the pill and Search's circle beside it. */
    static final int SEARCH_GAP_DP = 8;
    /** The narrowest slot a tab gets in the pill (#997), a touch's width, so a wide Side margin never runs icons together. */
    static final int MIN_SLOT_DP = 48;
    /** How far from its slot's middle a tab's icon is found before it counts as put back in its slot (#997). */
    static final float PUT_BACK_PX = 2f;
    /** The least time between two "put back in its slot" log lines from one bar (#997), so a busy tab can't fill the log. */
    static final long PUT_BACK_LOG_MS = 1_000L;
    /** The most lines the [TAB BAR] report takes (#997), so a strange bar can't make a long report. */
    static final int TAB_BAR_REPORT_LINES = 60;
    /** How long the liquid bar takes to shrink to its compact row, and to grow back. */
    static final long COMPACT_MS = 260;
    /** How small the standard pill gets as a list scrolls down (#638), against its full size. */
    static final float SHRUNK_SCALE = 0.8f;

    /**
     * The activity in front, from its resume to its pause: the window whose screens Instagram pads by
     * the navigation bar's height when its insets listener runs. Main thread.
     */
    private static WeakReference<Activity> front = new WeakReference<>(null);

    static final String TAG = "HushGlass";
    private static final boolean DIAGNOSE = false;

    private static volatile boolean registered;
    /**
     * Every restyled bar. The bar holds its Glass, as its background and its listeners, and the Glass
     * holds the bar, so a strong value here kept the bar's key from ever clearing: every bar, its
     * activity and its recorded backdrop stayed for good (audit 2026-10-12). Held weakly, a bar
     * Instagram drops leaves at the next collection, and one whose activity is destroyed leaves at
     * once ({@link #forget}). Main thread only.
     */
    private static final WeakHashMap<View, WeakReference<Glass>> applied = new WeakHashMap<>();

    private GlassTabBar() {
    }

    /**
     * Called as the application starts. Does nothing in a build that doesn't carry the patch, and
     * watches every activity otherwise, because whether the switch is on is only known later.
     */
    public static void install(Context context) {
        try {
            if (registered || !(context instanceof Application) || !SettingsStatus.glassTabBar()) return;
            registered = true;
            ((Application) context).registerActivityLifecycleCallbacks(new Watcher());
            // Toasts above the tab bar (#1084) look for the bar in the activity this watcher keeps.
            BarToast.install();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "start", failure);
        }
    }

    static void apply(Activity activity) {
        try {
            if (!Utils.settingsReady()) return;
            if (!Settings.GLASS_TAB_BAR.get()) {
                // Instagram's own bar can still slide across its tabs (#201) and hide as you scroll (#343).
                PlainTabSlide.apply(activity);
                PlainScrollHide.apply(activity);
                // Nor does a reel stay above it under the Classic layout without a hand (#1024).
                PlainReelRoom.apply(activity);
                return;
            }
            View found = barIn(activity.getWindow().getDecorView());
            if (!(found instanceof ViewGroup) || !(found.getParent() instanceof FrameLayout)) return;
            if (applied.containsKey(found)) {
                WeakReference<Glass> held = applied.get(found);
                Glass known = held == null ? null : held.get();
                if (known != null) known.cameToTheFront();
                return;
            }
            glaze(activity, (ViewGroup) found);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "tab bar", failure);
            diagnose("apply failed", failure);
        }
    }

    /**
     * Called as HushGram's settings close over [activity]. They open over it without pausing it, so a slide, a
     * hide as you scroll or Run Reels behind the tab bar turned on there had no watcher on Instagram's own bar
     * until the next resume, and the reel ran behind the bar with its caption and seek bar under it (#1187).
     * The glass still goes on at a resume.
     */
    public static void settingsClosed(@Nullable Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isChangingConfigurations()) return;
        if (Utils.settingsReady() && !Settings.GLASS_TAB_BAR.get()) apply(activity);
    }

    /**
     * The tab bar under [decor]: the first shown one, else the first at all. Switching accounts can leave
     * the old account's bar, hidden, ahead of the new one, and the glass went on the hidden one (discussion #1050).
     */
    @Nullable
    static View barIn(View decor) {
        View shown = findShown(decor, TAB_BAR);
        return shown != null ? shown : find(decor, TAB_BAR);
    }

    private static void glaze(Activity activity, ViewGroup found) {
        Glass glass = new Glass(found);
        applied.put(found, new WeakReference<>(glass));
        glass.watchScrolling(activity.getWindow());
        glass.watchSlides(activity.getWindow());
        HookStatus.invoked(FamilyNames.GLASS_TAB_BAR);
        Logger.printDebug(() -> "Glass tab bar: restyled the tab bar");
    }

    /** When a bar that went off its window looks again for the one that took its place, in ms after it went. */
    static final long[] LATE_BAR_LOOKS_MS = {0, 200, 600, 1500};
    /** How often a restyled bar that's hidden looks for a shown bar with no glass. */
    static final long LATE_BAR_EVERY_MS = 500;

    /**
     * Switching accounts builds a new tab bar in the living activity after it resumed, so the restyle on
     * resume never saw it, and the old account's bar kept the glass (discussion #1050). When a restyled bar
     * leaves its window, the front activity is looked over a few times for the bar that took its place.
     */
    static void lookForALateBar() {
        Handler main = new Handler(Looper.getMainLooper());
        for (long delay : LATE_BAR_LOOKS_MS) main.postDelayed(GlassTabBar::glazeALateBar, delay);
    }

    /** Restyles a shown tab bar in the front activity that has no glass yet. */
    static void glazeALateBar() {
        try {
            Activity activity = front.get();
            if (activity == null || !Utils.settingsReady() || !Settings.GLASS_TAB_BAR.get()) return;
            Window window = activity.getWindow();
            View decor = window == null ? null : window.peekDecorView();
            if (decor == null) return;
            View found = findShown(decor, TAB_BAR);
            if (!(found instanceof ViewGroup) || !(found.getParent() instanceof FrameLayout)) return;
            if (applied.containsKey(found)) return;
            glaze(activity, (ViewGroup) found);
            HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_LATE_BAR);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "late tab bar", failure);
            diagnose("late bar failed", failure);
        }
    }

    /**
     * Called through FullScreenBars with the navigation bar's height Instagram's insets listener is
     * about to keep for its screens (#144). Instagram pads its screens by it, which left a strip of its
     * own color under a floating pill around the gesture handle. While a floating glass bar shows in
     * the front window the answer is 0, so the screens run to the bottom edge, and the pill keeps itself
     * above the handle by [height] ({@link #navRoom}). Screens without the bar showing (a chat's
     * composer, settings), another activity in front, the float switch off, Pause or settings not
     * ready all get [height] as it came, and the camera asks again ({@link #cameraNavBarHeight}).
     * A bottom sheet over the pill, such as a reel's
     * comments, keeps the 0 and stops above the navigation bar by its own room instead
     * ({@link Glass#liftSheets}, #209): Instagram moves its screens by the height it keeps, the Reels
     * viewer under the sheet among them, and a reel moved by every sheet that came and went stopped on
     * its cover (#222).
     */
    public static int navBarHeight(int height) {
        return navBarHeight(height, 0);
    }

    /**
     * {@link #navBarHeight(int)} with [hidden], the height of a navigation bar HushGram's full screen
     * hides, or 0. Instagram is answered 0 for a hidden bar and its screens already run to the edge, so a
     * floating pill gave up the bar's room there and dropped by the bar's height with every switch to
     * Reels with Full screen Reels on, then rose again on Home (#285). It keeps that room under itself
     * instead, so it sits at one height on every tab and stays clear of the bar when it's swiped in, and
     * the Reels viewer still stops at its top ({@link #reelsMargin}). A sheet over it keeps no room, as
     * there's no bar for it to stop above.
     */
    public static int navBarHeight(int height, int hidden) {
        Glass glass = height <= 0 && hidden <= 0 ? null : floatingGlassInFront();
        if (glass == null) {
            TabBarGeometry.navGivenThrough(height);
            return height;
        }
        if (height <= 0) {
            TabBarGeometry.navHidden(hidden);
            return height;
        }
        TabBarGeometry.navTakenByThePill(height, false);
        HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_NAV_BEHIND);
        return 0;
    }

    /**
     * Called through FullScreenBars while Instagram's copy of the navigation bar's height holds a 0
     * HushGram answered for a floating pill: as the pill's activity resumes and the 0 goes back in
     * ({@link FullScreenBars#takeNavBarHeight}), and when Instagram's next pass offers that 0 back. The
     * pill keeps [height] of room under itself, and sheets the same over the bar (none over a bar
     * HushGram's full screen hides, [hidden]), as when {@link #navBarHeight} answered 0 for [height]. Read
     * as no navigation bar, that 0 left the pill sitting in the three-button bar.
     */
    public static void navBarHeightTaken(int height, boolean hidden) {
        if (height <= 0) return;
        TabBarGeometry.navTakenByThePill(height, hidden);
    }

    /**
     * Called through FullScreenBars in place of {@link #navBarHeight} while the keyboard shows. Instagram
     * lifts a text box above the keyboard by the keyboard's height less the navigation bar's, then pads
     * it by the height it keeps, so [height] goes through as it came (#209). A sheet over a floating pill
     * keeps the 0, since it already stops [height] above the edge ({@link Glass#liftSheets}) and its
     * comment box lands on the keys the same way, and nothing under it moves as the keyboard comes and
     * goes (#222).
     */
    public static int navBarHeightOverTheKeyboard(int height) {
        Glass glass = height <= 0 ? null : floatingGlassInFront();
        if (glass == null || !glass.underASheet()) {
            TabBarGeometry.navGivenOverTheKeyboard(height);
            return height;
        }
        TabBarGeometry.navTakenOverTheKeyboard(height);
        HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_NAV_BEHIND);
        return 0;
    }

    /**
     * Called by the camera's 9:16 layout with the navigation bar's height Instagram keeps, which it
     * reads once as it's made (#646). The camera opens in the main window over Home, so a layout made
     * while the floating pill was still in front read the 0 Instagram was answered, and the gallery
     * button and the mode picker sat under the navigation bar. The camera never shows the pill, so it
     * gets the height the pill took ({@link TabBarGeometry#sheetRoom}). Any other height goes through as it came.
     */
    public static int cameraNavBarHeight(int kept) {
        int took = TabBarGeometry.sheetRoom(true);
        return kept <= 0 && took > 0 ? took : kept;
    }

    /**
     * Called by FullScreenBars once Instagram's screens have been told new bar heights, which moves the
     * bottom of each of them, the Reels viewer's included, in the next layout. Each floating pill in the
     * front activity gives its Reels viewers their margin for the new heights now ({@link #reelsMargin}),
     * so both land in that one layout and the viewer keeps its size. Given its margin in the frame after,
     * a viewer was sized twice, and the reel in it could stop on its cover while its sound played on
     * (#222). Main thread.
     */
    public static void heightsTold() {
        try {
            if (!Utils.settingsReady() || HushgramPause.isPaused()) return;
            Activity activity = front.get();
            if (activity == null) return;
            for (Map.Entry<View, WeakReference<Glass>> entry : applied.entrySet()) {
                WeakReference<Glass> held = entry.getValue();
                Glass glass = held == null ? null : held.get();
                if (glass != null) glass.keepReelsForNewHeights(activity);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "heights told", failure);
        }
    }

    /** Whether the front activity shows a floating glass bar: restyled, floating, and shown. */
    static boolean floatingBarInFront() {
        return floatingGlassInFront() != null;
    }

    /** The floating glass bar the front activity shows, or null. */
    @Nullable
    private static Glass floatingGlassInFront() {
        if (!Utils.settingsReady() || HushgramPause.isPaused()) return null;
        Activity activity = front.get();
        if (activity == null) return null;
        for (Map.Entry<View, WeakReference<Glass>> entry : applied.entrySet()) {
            WeakReference<Glass> held = entry.getValue();
            Glass glass = held == null ? null : held.get();
            if (glass != null && glass.floatsShownIn(activity)) return glass;
        }
        return null;
    }

    /** Whether [activity], resuming, has a floating glass pill set to show in it. */
    static boolean floatingBarResuming(Activity activity) {
        if (!Utils.settingsReady() || HushgramPause.isPaused()) return false;
        for (Map.Entry<View, WeakReference<Glass>> entry : applied.entrySet()) {
            WeakReference<Glass> held = entry.getValue();
            Glass glass = held == null ? null : held.get();
            if (glass != null && glass.floatsIn(activity)) return true;
        }
        return false;
    }

    /**
     * Whether [bar] wears the glass, whose pill is its background. Blur the bars around a reel then
     * leaves the bar's background alone, and a docked pill paints the strip round itself ({@link #strip}).
     */
    public static boolean wearsGlass(@Nullable View bar) {
        WeakReference<Glass> held = bar == null ? null : applied.get(bar);
        return held != null && held.get() != null;
    }

    /**
     * Whether [bar] wears the glass and its pill floats, with no strip of its own round it, so Blur the
     * bars around a reel has none to fill.
     */
    public static boolean wearsFloatingGlass(@Nullable View bar) {
        WeakReference<Glass> held = bar == null ? null : applied.get(bar);
        Glass glass = held == null ? null : held.get();
        return glass != null && glass.floating;
    }

    /**
     * Whether HushGram itself places the reels over [bar]: its glass pill floats, or the reels run on behind
     * Instagram's own floating bar ({@link PlainReelRoom#behind}, #1187). What a reel's seek bar, glow or
     * blurred bars would leave for the bar is left out then.
     */
    public static boolean placesReels(@Nullable View bar) {
        return wearsFloatingGlass(bar) || PlainReelRoom.behind(bar);
    }

    /** Whether a reel runs behind Instagram's own floating bar as this is asked ({@link PlainReelRoom}, #1187). */
    public static boolean reelsBehindThePlainBar() {
        return PlainReelRoom.behindNow;
    }

    /**
     * Called where Instagram's dark look for Reels asks for its solid tab bar ([asked]), and answers whether to
     * go on. An account with Instagram's floating bar gets a solid one on Reels from 459, and every screen a
     * bottom margin as tall as that bar, which leaves a black band under the reel. With Run Reels behind the tab
     * bar or a Reels auto-hide on, the glass off and the layout left to Instagram, the bar keeps floating and
     * {@link PlainReelRoom} keeps the reel's controls clear of it (#1187). A floating glass pill running Reels
     * behind itself keeps it floating the same way, as it did before 459 (#1063). [asked] is Instagram's yes or
     * no as an int, non-zero being yes.
     */
    public static boolean solidBarForReels(int asked) {
        try {
            if (asked == 0 || !(PlainReelRoom.wantsBehind() || glassRunsReelsBehind())) return asked != 0;
            HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_PLAIN_FLOATS);
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "solid bar for Reels", failure);
            return asked != 0;
        }
    }

    /** Whether the glass pill floats and runs Reels on behind itself, by the switches (#1063). */
    private static boolean glassRunsReelsBehind() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.GLASS_TAB_BAR.get()
                && Settings.GLASS_TAB_BAR_FLOAT.get()
                && reelsRunBehind(Settings.GLASS_TAB_BAR_REELS_BEHIND.get(), Settings.GLASS_TAB_BAR_REELS_HIDE.get());
    }

    /** Whether any tab bar wears the glass now, whose icons {@link TabIcons} keeps inside its capsule (#987). Main thread only. */
    static boolean anyGlass() {
        return !applied.isEmpty();
    }

    /** {@link Glass#iconRoom()} for [bar], or 0 when it doesn't wear the glass. Main thread only. */
    static int iconRoom(@Nullable View bar) {
        WeakReference<Glass> held = bar == null ? null : applied.get(bar);
        Glass glass = held == null ? null : held.get();
        return glass == null ? 0 : glass.iconRoom();
    }

    /**
     * The color the glass draws [bar]'s tab icons in now ({@link Glass#iconColorNow()}, #875), which {@link TabNames}
     * writes the names in too (#1038), or 0 when the icons keep Instagram's colors or the bar wears no glass. Main
     * thread only.
     */
    static int iconColor(@Nullable View bar) {
        WeakReference<Glass> held = bar == null ? null : applied.get(bar);
        Glass glass = held == null ? null : held.get();
        return glass == null ? 0 : glass.iconColorNow();
    }

    /**
     * Whether Instagram draws [bar]'s tab icons light, as for a dark bar: read from the first icon with a tint, since
     * the Reels tab tints them white while the bar's own color, [base], can still be the feed's white, which left
     * white icons on light glass over a bright reel. With no tint to read, the bar's color says.
     */
    static boolean iconsLight(ViewGroup bar, int base) {
        int tint = TabNames.firstTint(bar, id(bar.getContext(), TAB_ICON), 0);
        return tint != 0 ? !isDark(tint) : isDark(base);
    }

    /** Paints a strip of the bar, or says false so the bar's own colour goes there. */
    interface StripPainter {
        boolean paint(Canvas canvas, float left, float top, float right, float bottom);
    }

    /**
     * What a docked pill shows round itself on Reels: the reel running on, blurred, while Blur the bars
     * around a reel has one ({@link ReelBlurBars#drawStrip}, #258). Swapped in tests.
     */
    static volatile StripPainter strip = ReelBlurBars::drawStrip;

    /** Paints over the bar's own colour round a docked pill. */
    interface BarPainter {
        void paint(Canvas canvas, View bar);
    }

    /**
     * What a docked pill shows over its bar's colour on Reels with no strip: the reel's ambient light
     * running on from its bottom edge ({@link AmbientLight#drawUnderPill}, #487). Swapped in tests.
     */
    static volatile BarPainter glow = AmbientLight::drawUnderPill;

    /** The room a floating pill makes under itself for the navigation bar ({@link TabBarGeometry#navRoom}). */
    static int navRoom(boolean floating) {
        return TabBarGeometry.navRoom(floating);
    }

    /**
     * The bottom margin a Reels viewer gets under a floating pill whose slot over the navigation bar,
     * its lift included, is [slot] tall: the viewer stops where the slot starts, so the reel sits where
     * it did before it ran on behind the pill, and its seek bar stays clear of the pill and the gesture
     * handle (#221, #280). Past the slot it adds the navigation bar's height Instagram was answered 0
     * for, less any it was given through since and pads its screens by itself ({@link TabBarGeometry#navGiven}), so the
     * viewer's bottom edge, and its size, stay put whichever answer Instagram last had: with the keyboard
     * up, under a sheet, or with its bar hidden for a paused reel (#222).
     */
    static int reelsMargin(int slot) {
        return Math.max(0, slot) + navUnpadded();
    }

    /** The navigation bar's height Instagram was answered 0 for and doesn't pad its screens by itself. */
    static int navUnpadded() {
        return TabBarGeometry.navUnpadded();
    }

    /** {@link TabBarGeometry#sheetRoom} for a pill that floats, 0 for one that doesn't. */
    static int sheetRoom(boolean floating) {
        return TabBarGeometry.sheetRoom(floating);
    }

    /** The activity in front, or null: where FullScreenBars looks for the keyboard (#209). */
    @Nullable
    public static Activity activityInFront() {
        return front.get();
    }

    static void nowInFront(Activity activity) {
        front = new WeakReference<>(activity);
    }

    static void nowBehind(Activity activity) {
        if (front.get() == activity) front = new WeakReference<>(null);
    }

    /** Tests start with no activity in front and nothing taken from the navigation bar. */
    static void resetForTests() {
        ID_NAMES.clear();
        front = new WeakReference<>(null);
        TabBarGeometry.resetInsetsForTests();
        for (WeakReference<Glass> held : new java.util.ArrayList<>(applied.values())) {
            Glass glass = held.get();
            if (glass != null) glass.pill.cancelCatchUp();
        }
    }

    static void diagnose(String what, @Nullable Throwable failure) {
        if (DIAGNOSE) Log.w(TAG, what, failure);
    }

    /** The night bits of [view]'s theme, {@link Configuration#UI_MODE_NIGHT_YES} for Dark mode. */
    static int nightOf(View view) {
        return view.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
    }

    /** Whether a colour is dark enough that a lighter tint reads against it. */
    public static boolean isDark(int color) {
        double luminance = 0.2126 * Color.red(color) + 0.7152 * Color.green(color) + 0.0722 * Color.blue(color);
        return luminance < 128;
    }

    static int blend(int from, int to, float share) {
        return Color.argb(255,
                Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * share),
                Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * share),
                Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * share));
    }

    /**
     * The pill's fill over the blur, or over the bar's colour when there is none, from that colour.
     * Dark glass is the bar's own dark at a little under half over the blur, as on the iPhone; light
     * glass is a frosted white. Without the blur there is nothing to see through, so the fill is more
     * solid and a dark one is lifted a little so the pill still shows against the bar.
     */
    static int tint(int base, boolean blurred) {
        return tint(base, blurred, 1f);
    }

    /** {@link #tint(int, boolean)} with the strength of the fill scaled by [scale], the opacity slider's share. */
    public static int tint(int base, boolean blurred, float scale) {
        boolean dark = isDark(base);
        if (blurred) return (base & 0x00ffffff) | (scaledAlpha(dark ? 0x70 : 0xa6, scale) << 24);
        int solid = dark ? blend(base, Color.WHITE, 0.10f) : base;
        return (solid & 0x00ffffff) | (scaledAlpha(0xe6, scale) << 24);
    }

    static int scaledAlpha(int alpha, float scale) {
        return Math.max(0, Math.min(255, Math.round(alpha * scale)));
    }

    /** The opacity slider as a share of the standard tint, read as the pill draws so a move shows at once (#391). */
    public static float opacityScale() {
        return Settings.GLASS_TAB_BAR_OPACITY.get() / 100f;
    }

    /** Light and dark glass whatever the theme (#875): white, and the iPhone's dark material grey. */
    static final int GLASS_LIGHT = Color.WHITE;
    static final int GLASS_DARK = 0xff1c1c1e;
    /** The tab icons' color on glass a tint made light over a dark bar (#875), Instagram's own near black. */
    static final int ICON_ON_LIGHT = 0xff0c1014;

    /** The tint picked under Tint color (#875), or Instagram's own while it rests or none is read. */
    public static GlassTint tintPicked() {
        if (!Settings.GLASS_TAB_BAR_TINT.isAvailable()) return GlassTint.INSTAGRAM;
        GlassTint picked = Settings.GLASS_TAB_BAR_TINT.get();
        return picked == null ? GlassTint.INSTAGRAM : picked;
    }

    /** {@link #tintPicked()} on the bar, where HushGram paused leaves the glass in Instagram's own colors. */
    static GlassTint tintNow() {
        return HushgramPause.isPaused() ? GlassTint.INSTAGRAM : tintPicked();
    }

    /**
     * [tint] over a bar whose own color is [base]: AMOLED black is for Instagram's dark theme, so over a light bar
     * it's the frosted white of Light, sheen included (#1001). Every other tint is what was picked.
     */
    public static GlassTint tintOver(@Nullable GlassTint tint, int base) {
        return tint == GlassTint.AMOLED && !isDark(base) ? GlassTint.LIGHT : tint;
    }

    /**
     * The color the pill's glass is made from under [tint] (#875), over a bar whose own color is [base]: the bar's
     * own for Instagram's, white for light, the iPhone's dark grey for dark, black for AMOLED black, and the phone's
     * Material You accent for the wallpaper's, a deep tone of it over a dark bar and a pale one over a light bar
     * ({@link MaterialYou#glass}: Android 12 and newer, where older phones keep the bar's). Custom is [custom] as
     * typed, or the bar's own while nothing that's a color is.
     */
    public static int glassColor(Context context, int base, @Nullable GlassTint tint, @Nullable String custom) {
        if (tint == null) return base;
        switch (tint) {
            case LIGHT:
                return GLASS_LIGHT;
            case DARK:
                return GLASS_DARK;
            case AMOLED:
                return Color.BLACK;
            case WALLPAPER:
                int system = MaterialYou.glass(Build.VERSION.SDK_INT, isDark(base));
                return system == 0 ? base : context.getColor(system) | 0xff000000;
            case CUSTOM:
                String color = CustomAccent.normalize(custom);
                return color == null ? base : Integer.parseInt(color.substring(1), 16) | 0xff000000;
            default:
                return base;
        }
    }

    /**
     * The pill's fill from [glass] (#875), as {@link #tint(int, boolean, float)} lays it, but solid black for AMOLED
     * black ([amoled]), blurred or not, so the opacity slider alone lets anything show through.
     */
    public static int glassFill(int glass, boolean amoled, boolean blurred, float scale) {
        if (amoled) return scaledAlpha(0xff, scale) << 24;
        return tint(glass, blurred, scale);
    }

    /** The shortest a compact pill is drawn, so the icons, the capsule round the selected one and badges fit. */
    static final int MIN_PILL_DP = 40;
    /** How much slimmer a compact pill is than the standard one, on each side. */
    static final int COMPACT_INSET_DP = 4;
    /** How much taller a tall bar is than the one Instagram laid out. */
    static final int TALL_EXTRA_DP = 8;
    /** A tall bar is never made taller than this, so the screens above it keep their room. */
    static final int MAX_BAR_DP = 72;
    /** Slim (#875): this much in from each side, down to {@link #MIN_SLIM_PILL_DP}, just room for an icon and its capsule. */
    static final int SLIM_INSET_DP = 8;
    static final int MIN_SLIM_PILL_DP = 34;
    /** Extra tall (#875): twice Tall's extra height, up to {@link #MAX_EXTRA_TALL_BAR_DP}. */
    static final int EXTRA_TALL_DP = 16;
    static final int MAX_EXTRA_TALL_BAR_DP = 80;

    /**
     * How far the pill is drawn in from the top and the bottom of the bar, beyond the gap: 0 unless the
     * height is compact, and then {@link #COMPACT_INSET_DP}, less if that would leave the pill shorter than
     * {@link #MIN_PILL_DP}. The bar and its tabs keep their size, so every touch target still fills the bar.
     */
    static int pillInsetPx(GlassHeight height, int barHeightPx, int gapPx, float density) {
        if (height != GlassHeight.COMPACT && height != GlassHeight.SLIM) return 0;
        boolean slim = height == GlassHeight.SLIM;
        int room = (barHeightPx - 2 * gapPx - Math.round((slim ? MIN_SLIM_PILL_DP : MIN_PILL_DP) * density)) / 2;
        return Math.max(0, Math.min(Math.round((slim ? SLIM_INSET_DP : COMPACT_INSET_DP) * density), room));
    }

    /**
     * The height the bar is given: the one Instagram laid out, or for a tall bar {@link #TALL_EXTRA_DP}
     * more, up to {@link #MAX_BAR_DP} (a bar already past that is left as it is). The tabs fill the bar, so
     * a taller bar only gives them more to tap.
     */
    static int barHeightPx(GlassHeight height, int originalPx, float density) {
        if (height != GlassHeight.TALL && height != GlassHeight.EXTRA_TALL) return originalPx;
        boolean extra = height == GlassHeight.EXTRA_TALL;
        int limit = Math.max(originalPx, Math.round((extra ? MAX_EXTRA_TALL_BAR_DP : MAX_BAR_DP) * density));
        return Math.min(originalPx + Math.round((extra ? EXTRA_TALL_DP : TALL_EXTRA_DP) * density), limit);
    }

    /**
     * How much higher a floating pill sits, with the bar that much taller so the pill and its tabs keep
     * their size: [lift]'s dp, or 0 for a pill that doesn't float or no choice read.
     */
    static int liftPx(GlassLift lift, boolean floating, float density) {
        return floating && lift != null ? Math.round(lift.dp * density) : 0;
    }

    /**
     * The corner radius of a shape [heightPx] tall with [corners] picked (#144): its dp, the highlight's when
     * [highlight], never past half the height, so a fully round pill has half circle ends. Standard with no
     * choice read.
     */
    static float cornerPx(GlassCorners corners, boolean highlight, float heightPx, float density) {
        GlassCorners pick = corners == null ? GlassCorners.STANDARD : corners;
        int dp = highlight ? pick.highlightDp : pick.dp;
        return Math.min(Math.round(dp * density), Math.max(0f, heightPx / 2f));
    }

    /** Material 3's baseline surface container and secondary container, dark then light, for phones without Material You (#720). */
    static final int[] MATERIAL_DARK = {0xff211f26, 0xff4a4458};
    static final int[] MATERIAL_LIGHT = {0xfff3edf7, 0xffe8def8};

    /** Whether the Material look is on (#720): its switch, which rests while the liquid look is on. */
    public static boolean material() {
        return Settings.GLASS_TAB_BAR_MATERIAL.isAvailable() && Settings.GLASS_TAB_BAR_MATERIAL.get();
    }

    /**
     * The Material look's colors (#720): the bar's, Material 3's surface container, then the marker's, its
     * secondary container, both from the phone's Material You palette. Android 14 and newer name the two
     * tokens; Android 12 and 13 get them from the tones they're made of (neutral 12 and secondary 30 when
     * [dark], neutral 95 and secondary 90 when light); older phones get Material 3's baseline.
     */
    public static int[] materialColors(Context context, boolean dark) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return new int[] {
                    context.getColor(dark ? android.R.color.system_surface_container_dark : android.R.color.system_surface_container_light),
                    context.getColor(dark ? android.R.color.system_secondary_container_dark : android.R.color.system_secondary_container_light)};
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            int surface = dark
                    ? blend(context.getColor(android.R.color.system_neutral1_900), context.getColor(android.R.color.system_neutral1_800), 0.2f)
                    : context.getColor(android.R.color.system_neutral1_50);
            return new int[] {surface, context.getColor(dark ? android.R.color.system_accent2_700 : android.R.color.system_accent2_100)};
        }
        return (dark ? MATERIAL_DARK : MATERIAL_LIGHT).clone();
    }

    /**
     * The selected tab's capsule: a quarter of white on dark glass, a sixth of grey on light. With Dark grey
     * highlight on it's dark grey, nearly solid on dark glass and a light wash of it on light (#1257).
     */
    static int highlight(int base) {
        if (darkBubble()) return isDark(base) ? DARK_BUBBLE : LIGHT_GLASS_DARK_BUBBLE;
        return isDark(base) ? 0x40ffffff : 0x2a787880;
    }

    /** The dark grey highlight on dark glass, and on light glass (#1257). */
    static final int DARK_BUBBLE = 0xcc3a3a3c;
    static final int LIGHT_GLASS_DARK_BUBBLE = 0x4d3a3a3c;

    /** Whether Dark grey highlight is on (#1257). */
    private static boolean darkBubble() {
        return Utils.settingsReady() && Settings.GLASS_TAB_BAR_DARK_BUBBLE.isAvailable() && Settings.GLASS_TAB_BAR_DARK_BUBBLE.get();
    }

    static int edge(int base) {
        return isDark(base) ? 0x33ffffff : 0x1f000000;
    }

    /** The sheen's colour at the pill's top edge, fading to clear at its bottom one: brighter over light glass. */
    public static int sheenTop(boolean dark) {
        return dark ? 0x22ffffff : 0x40ffffff;
    }

    /**
     * {@link #sheenTop(boolean)} at [scale] of its strength, Tint intensity's share (#875). The sheen is a white
     * wash from the top down, so with the tint taken to 0 it was all that was left on dark glass, which then read
     * lighter at the top than at the bottom. It thins with the tint and is gone at 0, so the glass is even.
     */
    public static int sheenTop(boolean dark, float scale) {
        int top = sheenTop(dark);
        return (top & 0x00ffffff) | (scaledAlpha(Color.alpha(top), Math.min(1f, scale)) << 24);
    }

    /** Whether the pill's outline is drawn: yes unless Hide the pill's outline is on (#875). */
    public static boolean outlined() {
        return !(Settings.GLASS_TAB_BAR_HIDE_OUTLINE.isAvailable() && Settings.GLASS_TAB_BAR_HIDE_OUTLINE.get());
    }

    /** How much the blur behind the pill boosts the colors, from Color saturation's percent (#875). 1.5 as it always was. */
    static float saturation(int percent) {
        return Math.max(0, Math.min(300, percent)) / 100f;
    }

    /** At most this share of the way between two tabs the bubble's leading edge runs ahead while it stretches (#912). */
    static final float STRETCH_SHARE = 0.22f;
    /** How much of its height the bubble loses at its longest stretch, the way a drawn-out drop thins (#912). */
    static final float STRETCH_THIN = 0.12f;

    /**
     * Stretch between tabs (#912): how far ahead of the bubble's middle its leading edge runs, and how far its
     * trailing edge lags, as a share of the way from one tab to the other, [progress] of the way there. Nothing at
     * the start and at the end, most halfway, so the bubble draws out like a drop of liquid and pulls back together
     * as it lands. Past the tab, on the spring's way back, it stays whole.
     */
    static float stretchShare(float progress) {
        if (!(progress > 0f) || progress >= 1f) return 0f;
        return STRETCH_SHARE * (float) Math.sin(Math.PI * progress);
    }

    /** Whether Stretch between tabs is on (#912). Read as the bubble draws. */
    static boolean stretches() {
        return Settings.GLASS_TAB_BAR_STRETCH.isAvailable() && Settings.GLASS_TAB_BAR_STRETCH.get();
    }

    /** Whether the glass tab bar is switched on and HushGram isn't paused. Home's see-through top bar takes its sheen then (#513). */
    public static boolean onNow() {
        return Utils.settingsReady() && Settings.GLASS_TAB_BAR.get() && !HushgramPause.isPaused();
    }

    /** Whether the glass tab bar's rim bends what's behind it now (#369, #391). Home's see-through top bar bends with it (#513). */
    public static boolean bendsNow() {
        return onNow() && Settings.GLASS_TAB_BAR_REFRACT.isAvailable() && Settings.GLASS_TAB_BAR_REFRACT.get();
    }

    /**
     * Splits [pill] for the liquid look (#65): Search's circle, as wide as the pill is tall, at the pill's left
     * end when [onLeft] (a right-to-left bar) or at its right end, and the rest, less [gap], for the other tabs.
     * Fills [holder] and [circle] and returns true. With no room beside the circle for two circles' width,
     * [holder] is the whole pill, [circle] is empty and it returns false.
     */
    static boolean splitOffSearch(RectF pill, float gap, boolean onLeft, RectF holder, RectF circle) {
        float size = pill.height();
        if (size <= 0f || pill.width() - size - gap < 2f * size) {
            holder.set(pill);
            circle.setEmpty();
            return false;
        }
        if (onLeft) {
            circle.set(pill.left, pill.top, pill.left + size, pill.bottom);
            holder.set(circle.right + gap, pill.top, pill.right, pill.bottom);
        } else {
            circle.set(pill.right - size, pill.top, pill.right, pill.bottom);
            holder.set(pill.left, pill.top, circle.left - gap, pill.bottom);
        }
        return true;
    }

    /**
     * The pill holding the tabs on its way to the compact row (#65), put in [into]: [holder] itself at [share]
     * 0, and at 1 a circle as wide as it is tall at its right end when [fromRight] (a right-to-left bar) or at
     * its left end.
     */
    static void shrunkHolder(RectF holder, boolean fromRight, float share, RectF into) {
        float size = Math.min(holder.height(), holder.width());
        float left = fromRight ? holder.right - size : holder.left;
        into.set(holder.left + (left - holder.left) * share, holder.top,
                holder.right + (left + size - holder.right) * share, holder.bottom);
    }

    /** The middle of the [index]th of [count] tabs spread evenly from [from] to [to]. */
    static float slotMiddle(float from, float to, int count, int index) {
        return from + (to - from) * (index + 0.5f) / count;
    }

    /**
     * Whether [view]'s id is one of the bar's tab buttons' (#997): its name ends in "_tab", as feed_tab, clips_tab,
     * direct_tab, search_tab and profile_tab do. Anything else Instagram puts in the bar, a marker, a spacer or a
     * container, isn't, and gets no slot in the pill.
     */
    static boolean namedAsTab(View view) {
        String name = idName(view);
        return name != null && name.endsWith(ScreenReport.TAB_SUFFIX);
    }

    /** [view]'s id's name, as Instagram named it, or null when it has none. Main thread. */
    @Nullable
    static String idName(View view) {
        int id = view.getId();
        if (id == View.NO_ID || id == 0) return null;
        synchronized (IDS) {
            for (Map.Entry<String, Integer> named : IDS.entrySet()) {
                if (named.getValue() == id) return named.getKey();
            }
        }
        if (ID_NAMES.containsKey(id)) return ID_NAMES.get(id);
        String name = null;
        if ((id >>> 24) != 0) {
            try {
                name = view.getResources().getResourceEntryName(id);
            } catch (Exception unnamed) {
                name = null;
            }
        }
        ID_NAMES.put(id, name);
        return name;
    }

    /** The ids {@link #idName} has looked up in the app's resources, each with its name or null. Main thread. */
    private static final java.util.HashMap<Integer, String> ID_NAMES = new java.util.HashMap<>();

    /**
     * Puts in [into] the bar's tabs the liquid look spreads over the pill (#997): its children named as tabs
     * ({@link #namedAsTab}) that show or that it tucked out of reach ([tucked]), leaving out [skip], Search in its
     * circle. A bar with fewer than two children named that way has every child that shows counted, as it always
     * had. Instagram's own bar holds only its tab buttons; one that holds something else beside them, as a layout
     * Instagram's servers hand some accounts may, had that something given a slot, and every icon after it moved.
     */
    static void tabsOf(ViewGroup bar, @Nullable View skip, Map<View, Boolean> tucked, java.util.List<View> into) {
        into.clear();
        int named = 0;
        for (int i = 0; i < bar.getChildCount(); i++) {
            View child = bar.getChildAt(i);
            if (namedAsTab(child)) named++;
        }
        for (int i = 0; i < bar.getChildCount(); i++) {
            View child = bar.getChildAt(i);
            if (child == skip) continue;
            if (named >= 2 && !namedAsTab(child)) continue;
            if (child.getVisibility() == View.VISIBLE || tucked.containsKey(child)) into.add(child);
        }
    }

    /**
     * Where [tab]'s icon's middle is across it, from its left edge, as Instagram laid it out (#997): the first
     * view shown in it whose id is in [icons], with whatever Instagram moved between the two, or the tab's own
     * middle when it shows none. An icon isn't always in its tab's middle: a label, a count or a badge laid out
     * beside it puts it off to one side, and the look puts the icon in its slot's middle, not the tab.
     */
    static float iconMiddleIn(View tab, int[] icons) {
        View icon = shownIcon(tab, icons, 0);
        if (icon == null || icon == tab) return tab.getWidth() / 2f;
        float x = icon.getWidth() / 2f;
        View view = icon;
        while (view != tab) {
            x += view.getLeft() + view.getTranslationX();
            if (!(view.getParent() instanceof View)) return tab.getWidth() / 2f;
            View up = (View) view.getParent();
            x -= up.getScrollX();
            view = up;
        }
        return x;
    }

    /** The first view in [view], itself included, that shows, has a width and an id in [icons], or null. */
    @Nullable
    private static View shownIcon(View view, int[] icons, int depth) {
        if (depth > 6 || view.getVisibility() != View.VISIBLE) return null;
        int id = view.getId();
        if (id != View.NO_ID && view.getWidth() > 0) {
            for (int icon : icons) if (icon != 0 && icon == id) return view;
        }
        if (!(view instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View found = shownIcon(group.getChildAt(i), icons, depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    /** The ids of the views that draw a tab's icon ({@link #TAB_ICONS}) in [context]'s app, 0 for any it lacks. */
    static int[] iconIds(Context context) {
        int[] ids = new int[TAB_ICONS.length];
        for (int i = 0; i < ids.length; i++) ids[i] = id(context, TAB_ICONS[i]);
        return ids;
    }

    /**
     * [outer] held down so the pill keeps room for its [tabs] (#997): every slot at least [minSlot] wide, so a wide
     * Side margin never runs the icons into each other, and with Search in a [circle] of its own beside the pill
     * (0 without one, [gap] between them), no slot narrower than the tabs Instagram lays out across the bar, so
     * no two overlap. Instagram spreads its tabs evenly inside its own [instagramPad] a side, plus [outer] and the
     * pill's [inner] inset. Never below 0, and never above [outer].
     */
    static int roomyOuterPx(int width, int outer, int tabs, float circle, float gap, float inner, float instagramPad,
                            float minSlot) {
        if (tabs < 1 || width <= 0) return outer;
        boolean apart = circle > 0f;
        int held = apart ? tabs - 1 : tabs;
        float most = (width - 2f * inner - (apart ? circle + gap : 0f) - held * minSlot) / 2f;
        if (apart && tabs > 1) {
            most = Math.min(most, (width - 2f * inner - tabs * (circle + gap) + 2f * (tabs - 1) * instagramPad) / 2f);
        }
        return Math.max(0, Math.min(outer, (int) Math.floor(most)));
    }

    /**
     * The room left of the pill and right of it (#1133), from [outer], the room Side margin gives each side, for a
     * screen [widthPx] wide. In the middle both sides get [outer]. Against a side the pill keeps 5% of the width, at
     * least 16dp, from that edge, never more than [outer], and the other side takes the rest, so the pill keeps its
     * width and only moves over. Left and right are the screen's.
     */
    static int[] pillSides(int widthPx, float density, int outer, @Nullable GlassPillSide side) {
        if (side == null || side == GlassPillSide.MIDDLE) return new int[] {outer, outer};
        int edge = Math.max(Math.round(MIN_SIDE_DP * density), Math.round(widthPx * SIDE_SHARE));
        int near = Math.max(0, Math.min(edge, outer));
        int far = 2 * outer - near;
        return side == GlassPillSide.LEFT ? new int[] {near, far} : new int[] {far, near};
    }

    /**
     * How far the pill is kept clear of each side: 5% of the width, at least 16dp, and enough on a
     * wide screen that the pill is no wider than {@link #MAX_PILL_DP}.
     */
    static int outerPx(int widthPx, float density) {
        int minimum = Math.round(MIN_SIDE_DP * density);
        int byShare = Math.round(widthPx * SIDE_SHARE);
        int byWidth = Math.round((widthPx - MAX_PILL_DP * density) / 2f);
        return Math.max(minimum, Math.max(byShare, byWidth));
    }

    /**
     * {@link #outerPx(int, float)} at [percent] of itself, from Side margin (#875): 0 runs the pill to the screen's
     * edges and 100 is the margin it has always had. It never leaves the pill narrower than a quarter of the width.
     */
    static int outerPx(int widthPx, float density, int percent) {
        int margin = Math.round(outerPx(widthPx, density) * Math.max(0, percent) / 100f);
        return Math.max(0, Math.min(margin, Math.round(widthPx * 0.375f)));
    }

    /**
     * The glass pill's line in the [SCREEN] report (#987), numbers only, so a report settles how big the pill
     * came out on a phone: its width and height in pixels and dp, the height Instagram gave the bar, the bar's
     * height now and the room kept under the pill, the navigation bar at the window's foot and its kind, the
     * density and the font scale. Null when [bar] doesn't wear the glass or its pill has no size yet. Main thread.
     */
    @Nullable
    static String sizeLine(@Nullable View bar) {
        WeakReference<Glass> held = bar == null ? null : applied.get(bar);
        Glass glass = held == null ? null : held.get();
        return glass == null ? null : glass.sizeNow();
    }

    /**
     * The [TAB BAR] section of the diagnostic report (#997): how the tab bar is laid out as the report is made, read
     * from the live bar even while the settings hide it, so a report shows where Instagram put each tab and where
     * the glass moved it. Left out when there's no tab bar.
     */
    public static final LogBufferManager.ReportSection TAB_BAR_SECTION = new LogBufferManager.ReportSection() {
        @Override
        public String title() {
            return "TAB BAR";
        }

        @Override
        public java.util.List<String> lines() {
            return ScreenReport.onMainThread(() -> tabBarReport(Utils.getActivity()));
        }
    };

    /**
     * The [TAB BAR] lines for [activity]'s tab bar and any other bar wearing the glass on a window now (#997): for
     * each bar its size, place, padding and direction, the glass's pill and Search's circle and what the tabs were
     * last arranged from, then each child of the bar with its id, left, right, width, translation, alpha,
     * visibility, its own children's widths and where its icon's middle is. No text or image is read.
     */
    static java.util.List<String> tabBarReport(@Nullable Activity activity) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        java.util.Set<View> bars = new java.util.LinkedHashSet<>();
        Window window = activity == null ? null : activity.getWindow();
        View decor = window == null ? null : window.peekDecorView();
        if (decor != null) {
            int id = id(decor.getContext(), TAB_BAR);
            View found = id == 0 ? null : decor.findViewById(id);
            if (found != null) bars.add(found);
        }
        for (View bar : new java.util.ArrayList<>(applied.keySet())) {
            if (bar != null && bar.isAttachedToWindow()) bars.add(bar);
        }
        int shown = 0;
        for (View bar : bars) {
            if (shown++ >= 2) break;
            describeBar(bar, lines);
        }
        if (lines.size() > TAB_BAR_REPORT_LINES) {
            lines.subList(TAB_BAR_REPORT_LINES, lines.size()).clear();
            lines.add("more lines left out");
        }
        return lines;
    }

    private static void describeBar(View bar, java.util.List<String> lines) {
        StringBuilder line = new StringBuilder("bar: ").append(nameOf(bar)).append(' ')
                .append(bar.getClass().getSimpleName().isEmpty() ? bar.getClass().getName() : bar.getClass().getSimpleName())
                .append(' ').append(bar.getWidth()).append('x').append(bar.getHeight());
        int[] at = new int[2];
        bar.getLocationInWindow(at);
        line.append(" at ").append(at[0]).append(',').append(at[1]).append(", ").append(shownAs(bar));
        if (bar.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) line.append(", right to left");
        line.append(", padding ").append(bar.getPaddingLeft()).append(',').append(bar.getPaddingTop()).append(',')
                .append(bar.getPaddingRight()).append(',').append(bar.getPaddingBottom());
        if (bar instanceof LinearLayout) {
            line.append(", gravity 0x").append(Integer.toHexString(((LinearLayout) bar).getGravity()));
        }
        if (bar.getTranslationX() != 0f || bar.getTranslationY() != 0f) {
            line.append(", moved ").append(ScreenReport.number(bar.getTranslationX())).append(',')
                    .append(ScreenReport.number(bar.getTranslationY()));
        }
        if (bar.getScaleX() != 1f) line.append(", scaled ").append(ScreenReport.number(bar.getScaleX()));
        if (!bar.isAttachedToWindow()) line.append(", detached");
        lines.add(line.toString());
        WeakReference<Glass> held = applied.get(bar);
        Glass glass = held == null ? null : held.get();
        lines.add(kindLine(bar, glass));
        if (glass != null) glass.report(lines);
        else lines.add("glass: not on this bar");
        if (!(bar instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) bar;
        int[] icons = iconIds(bar.getContext());
        for (int i = 0; i < group.getChildCount() && i < 16; i++) lines.add(childLine(i, group.getChildAt(i), icons));
        if (group.getChildCount() > 16) lines.add("and " + (group.getChildCount() - 16) + " more children");
    }

    /**
     * [bar]'s kind line for the [TAB BAR] report (#1024): Instagram's tag read off the bar now, and the guess from the
     * [glass]'s last pass, or with no glass on the bar, from Instagram's own layout of it. A tag that names the other
     * bar than the guess goes in the log once a process, glass or not.
     */
    static String kindLine(View bar, @Nullable Glass glass) {
        TabBarGeometry geometry;
        if (glass != null) {
            geometry = glass.geometry;
        } else {
            float density = bar.getResources().getDisplayMetrics().density;
            geometry = new TabBarGeometry(Settings.GLASS_TAB_BAR_HEIGHT.get(), 0, Math.round(FIT_GAP_DP * density), density);
            ViewGroup.LayoutParams params = bar.getLayoutParams();
            geometry.measure(0, TabBarGeometry.navGiven(), params == null ? 0 : params.height, bar.getPaddingTop(),
                    bar.getPaddingBottom(), bar instanceof ViewGroup ? tallestTabOf((ViewGroup) bar) : 0);
        }
        geometry.styled(TabBarGeometry.styleOf(bar));
        return geometry.kindLine();
    }

    /**
     * The tallest of [bar]'s tabs of a set height, margins included, for the room Instagram's newer bar keeps above
     * them ({@link TabBarGeometry#roomAboveTabs}). 0 when a tab fills the bar, as they did before Instagram's newer
     * bar, or none has a height yet.
     */
    static int tallestTabOf(ViewGroup bar) {
        int tallest = 0;
        for (int i = 0; i < bar.getChildCount(); i++) {
            View tab = bar.getChildAt(i);
            if (tab.getVisibility() == View.GONE) continue;
            ViewGroup.LayoutParams params = tab.getLayoutParams();
            if (params == null || params.height == ViewGroup.LayoutParams.MATCH_PARENT) return 0;
            int tall = params.height > 0 ? params.height : tab.getMeasuredHeight();
            if (params instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) params;
                tall += margins.topMargin + margins.bottomMargin;
            }
            tallest = Math.max(tallest, tall);
        }
        return tallest;
    }

    /** One child of the bar for the [TAB BAR] report (#997). */
    static String childLine(int index, View child, int[] icons) {
        StringBuilder line = new StringBuilder(namedAsTab(child) ? "tab " : "other ");
        line.append(index).append(' ').append(nameOf(child)).append(": left ").append(child.getLeft())
                .append(", right ").append(child.getRight()).append(", width ").append(child.getWidth())
                .append(", moved ").append(ScreenReport.number(child.getTranslationX()))
                .append(", alpha ").append(ScreenReport.number(child.getAlpha()))
                .append(", ").append(shownAs(child));
        if (child.isSelected()) line.append(", selected");
        if (child instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) child;
            line.append(", children ").append(group.getChildCount());
            if (group.getChildCount() > 0) {
                line.append(" (");
                for (int i = 0; i < group.getChildCount() && i < 6; i++) {
                    View inner = group.getChildAt(i);
                    if (i > 0) line.append(", ");
                    line.append(nameOf(inner)).append(' ').append(inner.getWidth()).append(" at ").append(inner.getLeft());
                    if (inner.getVisibility() != View.VISIBLE) line.append(' ').append(shownAs(inner));
                }
                if (group.getChildCount() > 6) line.append(", ...");
                line.append(')');
            }
        }
        View icon = shownIcon(child, icons, 0);
        if (icon != null && icon != child) {
            line.append(", icon ").append(nameOf(icon)).append(' ').append(icon.getWidth())
                    .append(" wide, its middle at ").append(ScreenReport.number(iconMiddleIn(child, icons)));
        }
        return line.toString();
    }

    /** "shown", "invisible" or "gone". */
    private static String shownAs(View view) {
        return view.getVisibility() == View.GONE ? "gone" : view.getVisibility() == View.INVISIBLE ? "invisible" : "shown";
    }

    /** [view]'s id's name, or its class's when it has none. */
    static String nameOf(View view) {
        String name = idName(view);
        if (name != null) return name;
        String simple = view.getClass().getSimpleName();
        return simple.isEmpty() ? view.getClass().getName() : simple;
    }

    /**
     * The navigation bar's kind for {@link #sizeLine(View)}: none with no bar at the window's foot, buttons when
     * the bar can be tapped, gesture when it can't, and unknown where the phone can't say ([known] false, before
     * Android 10).
     */
    static String navKind(int navPx, int tappablePx, boolean known) {
        if (navPx <= 0) return "none";
        if (!known) return "unknown";
        return tappablePx > 0 ? "buttons" : "gesture";
    }

    /**
     * {@link #sizeLine(View)} from its numbers: [pill] in the bar's pixels, [instagramPx] the height Instagram
     * gave the bar (0 or less when it gave none), [barPx] the bar's height now, [roomPx] the room under the pill,
     * and [navPx] the navigation bar's height, of [navKind].
     */
    static String sizeText(RectF pill, int instagramPx, int barPx, int roomPx, int navPx, String navKind,
                           float density, float fontScale) {
        StringBuilder line = new StringBuilder("glass pill: ")
                .append(Math.round(pill.width())).append('x').append(Math.round(pill.height())).append(" px (")
                .append(asDp(pill.width(), density)).append('x').append(asDp(pill.height(), density)).append(" dp)")
                .append(", Instagram's bar ");
        if (instagramPx > 0) line.append(instagramPx).append(" px (").append(asDp(instagramPx, density)).append(" dp)");
        else line.append("not fixed");
        return line.append(", bar ").append(barPx).append(" px, room under ").append(roomPx).append(" px")
                .append(", navigation bar ").append(navPx).append(" px (").append(asDp(navPx, density)).append(" dp, ")
                .append(navKind).append(')')
                .append(", density ").append(ScreenReport.number(density))
                .append(", font scale ").append(ScreenReport.number(fontScale))
                .toString();
    }

    private static int asDp(float px, float density) {
        return density > 0f ? Math.round(px / density) : 0;
    }

    /** Brings back every bar a scroll has hidden: the screen is going to the background. */
    static void restoreAll() {
        try {
            for (WeakReference<Glass> held : new java.util.ArrayList<>(applied.values())) {
                Glass glass = held.get();
                if (glass != null) glass.restoreScrolling();
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "restore", failure);
        }
        PlainScrollHide.restoreAll();
    }

    /**
     * Lets go of every bar [activity] restyled, as it's destroyed: its listeners come off, a backdrop
     * catch-up still waiting is dropped and the recorded backdrop is discarded. A bar that only came
     * off its window for a while isn't touched here, so it keeps its glass when it comes back.
     */
    static void forget(Activity activity) {
        try {
            for (Map.Entry<View, WeakReference<Glass>> entry : new java.util.ArrayList<>(applied.entrySet())) {
                View bar = entry.getKey();
                WeakReference<Glass> held = entry.getValue();
                if (bar == null || !ownedBy(bar, activity)) continue;
                applied.remove(bar);
                Glass glass = held == null ? null : held.get();
                if (glass != null) glass.dispose();
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "forget", failure);
        }
    }

    /** Whether [view] belongs to [activity]: made with its context, or in its window. */
    static boolean ownedBy(View view, Activity activity) {
        Context context = view.getContext();
        while (context != null) {
            if (context == activity) return true;
            if (!(context instanceof ContextWrapper)) break;
            Context base = ((ContextWrapper) context).getBaseContext();
            if (base == context) break;
            context = base;
        }
        Window window = activity.getWindow();
        View decor = window == null ? null : window.peekDecorView();
        return decor != null && view.getRootView() == decor;
    }

    /**
     * Whether [bar] lies wholly to one side of its window, as when Instagram moves its main screens, the bar
     * with them, aside for the story camera (#646). It still counts as shown then, but isn't on the screen.
     */
    static boolean besideTheWindow(View bar) {
        int width = bar.getRootView().getWidth();
        if (width <= 0 || bar.getWidth() <= 0) return false;
        int[] at = new int[2];
        bar.getLocationInWindow(at);
        return at[0] >= width || at[0] + bar.getWidth() <= 0;
    }

    static final class Watcher implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityResumed(@NonNull Activity activity) {
            nowInFront(activity);
            apply(activity);
            // Ahead of the activity's screens, which read the navigation bar's height as they resume (#196).
            if (floatingBarResuming(activity)) FullScreenBars.takeNavBarHeight();
        }

        @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) { }
        @Override public void onActivityStarted(@NonNull Activity activity) { }
        @Override public void onActivityPaused(@NonNull Activity activity) {
            nowBehind(activity);
            BarToast.leaving(activity);
            restoreAll();
            // A chat opening in its own activity reads the navigation bar's height before its window asks (#196).
            FullScreenBars.giveBackBarHeights();
        }
        @Override public void onActivityStopped(@NonNull Activity activity) { }
        @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) { }
        @Override public void onActivityDestroyed(@NonNull Activity activity) {
            forget(activity);
        }
    }

    /** One restyled bar. */
    /**
     * When the bar last searched for its shadow or content view and missed, and how many redraws the
     * misses since both were last found have asked for.
     */
    static final class Misses {
        private long missedAt = Long.MIN_VALUE / 2;
        private int redraws;

        /** Whether it's been [RESEARCH_MS] since the last miss. */
        boolean lookAgain(long now) {
            return now - missedAt >= RESEARCH_MS;
        }

        /**
         * Notes a draw's look: [missed] when a search found nothing, [bothKnown] when both views are
         * held. True when the bar should draw again after [RESEARCH_MS] to look once more.
         */
        boolean looked(long now, boolean missed, boolean bothKnown) {
            if (missed) {
                missedAt = now;
                if (redraws >= MISS_REDRAWS) return false;
                redraws++;
                return true;
            }
            if (bothKnown) redraws = 0;
            return false;
        }
    }

    private static final class Glass implements ViewTreeObserver.OnPreDrawListener,
            View.OnAttachStateChangeListener, View.OnLayoutChangeListener, GlassTabSlide.Host, GlassScrollHide.Shrinker {
        private final ViewGroup bar;
        private final float density;
        private final boolean blurWanted;
        private final boolean haptics;
        private final HapticStyle hapticStyle;
        private final GlassHeight height;
        /** How round the pill and its highlight are, outside the liquid look (#144). */
        private final GlassCorners corners;
        /** How much higher the pill sits, in pixels, by the lift chosen. */
        private final int lift;
        /**
         * Which of Instagram's bars this is, its heights, and the room above, under and below the pill, worked out
         * once per layout pass in {@link #keep} (#1024).
         */
        private final TabBarGeometry geometry;
        /**
         * Whether Instagram was last asked for its insets with this pill floating and shown in front, or
         * null when it's to be asked again. Instagram only reads the navigation bar's height when the
         * window's insets go round, so a pill that shows or hides has them sent round again.
         */
        @Nullable private Boolean insetsShown;
        /** Instagram's bottom sheet holder in the bar's window, as last found, and when it was last looked for. */
        private WeakReference<View> sheetHolder = new WeakReference<>(null);
        private long sheetLookedAt = -SHEET_LOOK_MS;
        /** The bottom margin {@link #liftSheets} gave the sheet holder and each of its neighbours. */
        private final WeakHashMap<View, Integer> sheetLifts = new WeakHashMap<>();
        /** The strip in a lifted sheet's color under it, down to the window's foot (#906). */
        final SheetFoot sheetFoot = new SheetFoot();
        /** Instagram's story viewer (#224) and open chat (#632) in the bar's window, as last found. */
        private final ShownOnTop story = new ShownOnTop(STORY_ROOT, COUNT_STORY_UNDER);
        private final ShownOnTop chat = new ShownOnTop(CHAT_ROOT);
        /** Whether this hid the bar over a story or a chat, so this shows it again, and only then (#224). */
        private boolean steppedAside;
        /**
         * Hides the bar while a list scrolls down, with that switch on, and on Reels after the wait picked
         * for it (#170). Null with the switch off and the wait on Never.
         */
        @Nullable private final GlassScrollHide scrollHide;
        /**
         * Carries the capsule along with a finger slid across the pill, with that switch on (#136), and hands a
         * drag on a reel's seek bar strip to the strip either way (#526).
         */
        private final GlassTabSlide slide;
        /** The window the slide watches once a reel's strip turns up, kept while Slide across the tabs is off. */
        @Nullable private WeakReference<Window> stripWindow;
        private boolean stripWatched;
        /** Where a sliding finger holds the capsule's middle, in the bar's pixels, or NaN while none does. */
        private float dragX = Float.NaN;
        /** Glass lens under your finger (#705): the liquid look's bubble swells and bends harder under a held finger. */
        private final boolean holdLens;
        /** Where a finger held on the pill is, in the bar's pixels, or NaN while none is (#705). */
        private float holdX = Float.NaN;
        private final RectF touchArea = new RectF();
        /** Whether this slide has had its tick: one tick for a change of tab, however many tabs the capsule crosses. */
        private boolean tickedThisSlide;
        private final boolean floating;
        private final PillDrawable pill = new PillDrawable();
        private int base;
        /** The night bits of the bar's theme as of the last frame, to tell a live Dark mode switch. */
        private int nightSeen;
        /** Whether Instagram's Dark mode switched under this bar since the glass went on, so its icon colors may be the old theme's. */
        private boolean themeSwitched;
        /**
         * The tab icons recolored for the tint (#875), each with the layer type it had and the color it was given,
         * so it gets its own look back once the tint is Instagram's again, HushGram is paused or the bar goes.
         */
        private final WeakHashMap<View, int[]> recolored = new WeakHashMap<>();
        /** How the blur's recordings have gone lately, so one that fails is tried again ({@link BlurTries}, #262). */
        private final BlurTries tries = new BlurTries();
        /** The padding Instagram gave the bar, and what this last put on it, to tell their changes from ours. */
        private int originalLeft, originalRight, originalTop, originalBottom;
        private int lastLeft = -1, lastRight = -1, lastTop = -1, lastBottom = -1;
        /** The part of Instagram's side padding the tabs keep ({@link #keptSidePadding}), as of the last frame. */
        private int keptLeft, keptRight;
        /** Where {@link #keptSidePadding} reads the bar's place in its window. */
        private final int[] barAt = new int[2];
        /** How far each side of the pill is kept clear, as of the last layout. */
        private int outer;
        /** The room left of the pill and right of it, [outer] each in the middle, as Pill position has it (#1133). */
        private int outerLeft, outerRight;
        /** The bottom margin a docked bar last gave the content, to tell its own from Instagram's, or -1 before one. */
        private int contentGiven = -1;
        /** The tab that was selected as of the last frame, to notice a change the bar's own drawing can't see. */
        @Nullable private WeakReference<View> lastSelected;
        /** The line above the bar and the screens' container, found once: looking them up costs a walk of the whole screen. */
        @Nullable private WeakReference<View> shadowRef;
        @Nullable private WeakReference<View> contentRef;
        /** When the shadow or the content was last missed, so a miss isn't repeated every frame. */
        private final Misses misses = new Misses();
        /** The Reels viewers given a margin under a floating pill, with the margin each was given. */
        private final WeakHashMap<View, Integer> lifted = new WeakHashMap<>();
        /** Instagram's touch strip for the seek bar, found once: Instagram keeps one and moves it between reels. */
        @Nullable private WeakReference<View> stripRef;
        private long reelsLookedAt = Long.MIN_VALUE / 2;
        /** The margin the last look gave the Reels viewers, or -1 before the first. */
        private int reelsWanted = -1;
        /** Whether the last look kept the pill's slot under the Reels viewers ({@link #reelsKeepTheSlot}). */
        private boolean reelsKept;
        /** Whether the last look had the reels run behind the pill ({@link #reelsRunBehind}, #372). */
        private boolean reelsBehind;
        /** The pill's slot at the last look ({@link #reelsMargin}). */
        private int reelsSlot;
        /** Every Reels viewer the last look met. */
        private final java.util.Set<View> viewers = java.util.Collections.newSetFromMap(new WeakHashMap<>());
        /**
         * From Android 17, the blur the pill gives the reels and other videos playing on a SurfaceView under it, in their
         * own view (#1209).
         */
        private final SurfaceBlur reelBlur = new SurfaceBlur();
        /** The SurfaceViews the last recording left out, gathered each frame for {@link #reelBlur}, and the reels among them. */
        private final java.util.ArrayList<android.view.SurfaceView> videoSurfaces = new java.util.ArrayList<>();
        private final java.util.ArrayList<android.view.SurfaceView> reelSurfaces = new java.util.ArrayList<>();
        /** Whether a reel on a SurfaceView has come under the pill and been blurred since none last was, for the report. */
        private boolean reelBlurCounted;
        /** The same for a video on a SurfaceView outside the Reels viewers. */
        private boolean videoBlurCounted;
        /**
         * The layout params of the reel videos and covers moved up for a reel behind the pill (#450), each
         * with the margin it had before. A video and its cover share one (#763).
         */
        private final WeakHashMap<ViewGroup.LayoutParams, Integer> mediaMargins = new WeakHashMap<>();
        private final java.util.ArrayList<View> media = new java.util.ArrayList<>();
        private long footerRedrawAt = Long.MIN_VALUE / 2;
        /** When this bar, hidden, last looked for a shown bar with no glass (discussion #1050). */
        private long lateBarLookAt = Long.MIN_VALUE / 2;
        /** Whether a Reels viewer's margin changed in this frame's look, so the frame is laid out again before it's drawn. */
        private boolean reelsMoved;
        /** Whether the content's or a screen's bottom margin changed in this frame's look, the same way (#835). */
        private boolean screensMoved;
        /** Room above a floating pill for Messages' selection bar (D#838) and the lists behind it (D#966). */
        private final PillRoom pillRoom = new PillRoom();
        /** When a frame was last held back for a layout ({@link #HOLD_BACK_MS}). */
        private long heldBackAt = Long.MIN_VALUE / 2;
        /** Raises each reel's caption, buttons and seek bar clear of the pill (#221). */
        private final ReelLift reelLift = new ReelLift();
        /** The slot every viewer keeps, {@link #reelsSlot}. */
        private final java.util.function.ToIntFunction<View> slotUnder = viewer -> reelsSlot;
        private final Rect reelsRect = new Rect();
        /** The liquid look (#65): a round pill and highlight, Search in a circle of its own, and the compact row on a scroll. */
        private final boolean liquid;
        /** Under the liquid look, Search stays in the pill with the other tabs rather than in a circle of its own (#875). */
        private final boolean searchInPill;
        /** The Material look (#720): a solid pill in the phone's colors, fully round, with a round marker and no glass. */
        private final boolean material;
        /** Whether the pill's rim bends what's behind it (#369), the liquid pill's or the standard one's (#391). */
        private final boolean refract;
        /** How far the liquid bar has shrunk to its compact row: 0 is the whole bar, 1 the tab you're on and Search. */
        private float compact;
        @Nullable private ValueAnimator compacting;
        /** Whether the whole pill scales down as a list scrolls down (#638), the liquid one too (#1228): the switch on as the bar was built. */
        private final boolean scales;
        /** The standard pill's shrink as a list scrolls down (#638), on its way to {@link #SHRUNK_SCALE} or back. */
        @Nullable private ValueAnimator scaling;
        private final RectF scaleArea = new RectF();
        /** The translation and alpha the liquid look gave each tab, and the tabs it put out of a touch's reach, so only what it did is undone. */
        /** The badge backgrounds whose ring this bar has made clear. */
        private final java.util.Set<Drawable> rings = java.util.Collections.newSetFromMap(new WeakHashMap<>());
        private final WeakHashMap<View, Float> shifted = new WeakHashMap<>();
        private final WeakHashMap<View, Float> faded = new WeakHashMap<>();
        private final WeakHashMap<View, Boolean> tucked = new WeakHashMap<>();
        /** Where the liquid look puts the tabs, in the bar's pixels, as of the last frame: the pill holding them and Search's circle, empty without one. */
        private final RectF holder = new RectF();
        private final RectF circle = new RectF();
        private final RectF whole = new RectF();
        private final java.util.ArrayList<View> order = new java.util.ArrayList<>();
        private boolean countedApart;
        /** The views the pass under way placed, so it puts back what it moved before and didn't place now (#997). */
        private final java.util.Set<View> placedNow = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        /** The slot's middle each tab was last placed at, to tell a tab Instagram moved off it since (#997). */
        private final WeakHashMap<View, Float> slots = new WeakHashMap<>();
        /** The tabs given the layout listener, each once, so it comes off them with the bar (#997). */
        private final java.util.Set<View> watchedTabs = java.util.Collections.newSetFromMap(new WeakHashMap<>());
        /** What the last pass of {@link #arrangeTabs} worked from, for the [TAB BAR] report (#997). */
        private float arrangedFrom = Float.NaN, arrangedTo = Float.NaN;
        private int arrangedCount = -1;
        private boolean arrangedApart, arrangedRtl, arrangedAfterLayout;
        private long arrangedAt = -1;
        private int arrangedPadLeft = -1, arrangedPadRight = -1;
        /** The bar's padding as of the last pass after a layout, to tell a tab Instagram moved from one this bar did (#997). */
        private int laidOutPadLeft = -1, laidOutPadRight = -1;
        /** How many times a tab was found off its slot and put back, the last one, and when that was last logged (#997). */
        private int tabsPutBack;
        @Nullable private String lastPutBack;
        private long putBackLoggedAt = Long.MIN_VALUE / 2;
        /** Side margin's own margin, before {@link #roomyOuterPx} held it down for the tabs, as of the last frame (#997). */
        private int outerAsked;

        Glass(ViewGroup bar) {
            this.bar = bar;
            this.density = bar.getResources().getDisplayMetrics().density;
            this.material = material();
            // The Material look is solid, so there's nothing for a blur to show through (#720). A phone whose blur
            // draws nothing gets the frosted tint, not a see-through pill (#1083).
            this.blurWanted = !material && Settings.GLASS_TAB_BAR_BLUR.get() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    && BlurCheck.blurDraws();
            this.floating = Settings.GLASS_TAB_BAR_FLOAT.get();
            this.haptics = Settings.GLASS_TAB_BAR_HAPTICS.get();
            this.hapticStyle = Settings.GLASS_TAB_BAR_HAPTIC_STYLE.get();
            this.height = Settings.GLASS_TAB_BAR_HEIGHT.get();
            this.corners = Settings.GLASS_TAB_BAR_CORNERS.get();
            this.lift = liftPx(Settings.GLASS_TAB_BAR_LIFT.get(), floating, density);
            this.geometry = new TabBarGeometry(height, lift, dp(FIT_GAP_DP), density);
            this.liquid = Settings.GLASS_TAB_BAR_LIQUID.get();
            this.searchInPill = liquid && Settings.GLASS_TAB_BAR_SEARCH_IN_PILL.get();
            this.holdLens = liquid && Settings.GLASS_TAB_BAR_HOLD_LENS.get();
            this.refract = Settings.GLASS_TAB_BAR_REFRACT.get();
            boolean hideOnScroll = Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.get();
            // The liquid look shrinks the bar as a list scrolls down, unless a scroll is to take it away altogether
            // or the pill is to keep its full size (#256). Without the look, the pill only shrinks when asked to (#638).
            // Asked to under the look too, the whole liquid pill scales down with every tab kept, in place of the
            // compact row (#1228).
            boolean scaleWanted = Settings.GLASS_TAB_BAR_SHRINK_ON_SCROLL.get();
            boolean shrinkOnScroll = !hideOnScroll && (scaleWanted || (liquid && !Settings.GLASS_TAB_BAR_KEEP_SIZE.get()));
            this.scales = shrinkOnScroll && scaleWanted;
            GlassReelsHide hideOnReels = Settings.GLASS_TAB_BAR_REELS_HIDE.get();
            long reelsMillis = hideOnReels == null ? 0L : hideOnReels.millis;
            this.scrollHide = hideOnScroll || shrinkOnScroll || reelsMillis > 0
                    ? new GlassScrollHide(bar, () -> !HushgramPause.isPaused(), hideOnScroll || shrinkOnScroll, reelsMillis,
                            shrinkOnScroll ? this : null) : null;
            this.slide = new GlassTabSlide(bar, this, () -> !HushgramPause.isPaused(), Settings.GLASS_TAB_BAR_SLIDE.get());
            this.base = baseColor(bar.getBackground());
            this.nightSeen = nightOf(bar);
            this.originalLeft = bar.getPaddingLeft();
            this.originalRight = bar.getPaddingRight();
            this.originalTop = bar.getPaddingTop();
            this.originalBottom = bar.getPaddingBottom();
            diagnose("glass on: blurWanted=" + blurWanted + " floating=" + floating + " base="
                    + Integer.toHexString(base) + " height=" + bar.getLayoutParams().height
                    + " density=" + density + " sdk=" + Build.VERSION.SDK_INT, null);
            // Centered across the pill's height. Across the bar the tabs keep Instagram's own gravity: a row it
            // centers stays centered, where a plain CENTER_VERTICAL packed it against the start (#997).
            if (bar instanceof LinearLayout) {
                LinearLayout row = (LinearLayout) bar;
                row.setGravity((row.getGravity() & Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) | Gravity.CENTER_VERTICAL);
            }
            bar.setClipChildren(false);
            // Instagram's floating tab bar pads itself 20 dp each side, and the pill's ends sit in that
            // padding: a bar clipping to it cut off Search's icon in its circle (#843).
            bar.setClipToPadding(false);
            keep();
            bar.setBackground(pill);
            bar.addOnAttachStateChangeListener(this);
            bar.addOnLayoutChangeListener(this);
            if (bar.isAttachedToWindow()) bar.getViewTreeObserver().addOnPreDrawListener(this);
        }

        private int dp(int value) {
            return Math.round(value * density);
        }

        /** Scratch space for {@link #iconRoom()}. */
        private final RectF iconBounds = new RectF();

        /**
         * How tall an icon can be drawn and still sit inside the capsule round the open tab: the pill's height less
         * {@link #HIGHLIGHT_INSET_DP} above and under it, or 0 before the pill has a size (#987).
         */
        int iconRoom() {
            if (!pill.pillBounds(iconBounds)) return 0;
            return Math.max(0, (int) (iconBounds.height() - 2 * dp(HIGHLIGHT_INSET_DP)));
        }

        /** {@link GlassTabBar#sizeLine(View)} for this bar, or null before its pill has a size. */
        @Nullable
        String sizeNow() {
            RectF bounds = new RectF();
            if (!pill.pillBounds(bounds)) return null;
            WindowInsets insets = bar.getRootWindowInsets();
            int nav = 0;
            int tappable = 0;
            boolean known = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
            if (insets != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                nav = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom;
                tappable = insets.getInsetsIgnoringVisibility(WindowInsets.Type.tappableElement()).bottom;
            } else if (insets != null) {
                nav = insets.getStableInsetBottom();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tappable = insets.getTappableElementInsets().bottom;
            }
            String kind = insets == null ? "unknown" : navKind(nav, tappable, known);
            return sizeText(bounds, geometry.instagramHeight(), bar.getHeight(), geometry.room(), nav, kind, density,
                    bar.getResources().getConfiguration().fontScale);
        }

        /**
         * This bar's lines in the [TAB BAR] report (#997): whether the liquid look shows and Search has its circle,
         * the side margin, the pill and the shapes the tabs go in, what they were last arranged from, how often
         * a tab had to be put back in its slot, and the lists given room under the pill (#1057).
         */
        void report(java.util.List<String> lines) {
            boolean apart = liquidNow() && searchApart();
            lines.add("glass: liquid " + (liquid ? (liquidNow() ? "on" : "on, paused") : "off") + ", Search apart "
                    + (apart ? "yes" : "no") + (searchInPill ? " (kept in the pill)" : "") + ", compact "
                    + ScreenReport.number(compact) + ", side margin " + outer + " px (asked " + outerAsked + "), room under "
                    + geometry.room() + ", density " + ScreenReport.number(density));
            // Which height was picked and what it came to, so a report of a pill at the wrong height says why (#1062),
            // for the bar it was taken for; the kind line above says why it was taken for that one (#1024).
            lines.add("height: " + height + ", Instagram's " + TabBarGeometry.word(geometry.kind()) + " bar "
                    + geometry.instagramHeight() + " px of which navigation bar " + geometry.navCounted()
                    + " px, given " + geometry.givenHeight() + " px");
            lines.add(TabBarGeometry.insetsLine());
            RectF bounds = new RectF();
            if (pill.pillBounds(bounds)) {
                lines.add("pill: " + rectText(bounds) + (liquid ? ", tabs' pill " + rectText(holder) + ", Search's circle "
                        + (circle.isEmpty() ? "none" : rectText(circle)) : ""));
            } else {
                lines.add("pill: no size yet");
            }
            if (arrangedAt < 0) {
                lines.add("last arranged: never");
            } else {
                lines.add("last arranged: " + (SystemClock.uptimeMillis() - arrangedAt) + " ms ago, after a "
                        + (arrangedAfterLayout ? "layout" : "frame") + ", " + arrangedCount + " tabs from "
                        + ScreenReport.number(arrangedFrom) + " to " + ScreenReport.number(arrangedTo)
                        + (arrangedRtl ? ", right to left" : "") + (arrangedApart ? ", Search apart" : "")
                        + ", bar padding " + arrangedPadLeft + "," + arrangedPadRight);
            }
            lines.add("put back in their slots: " + tabsPutBack + (lastPutBack == null ? "" : ", last " + lastPutBack));
            pillRoom.report(lines);
        }

        private static String rectText(RectF rect) {
            return ScreenReport.number(rect.left) + "," + ScreenReport.number(rect.top) + " to "
                    + ScreenReport.number(rect.right) + "," + ScreenReport.number(rect.bottom);
        }

        void watchScrolling(Window window) {
            if (scrollHide == null) return;
            try {
                GlassScrollHide.install(window, scrollHide);
                HookStatus.counted(FamilyNames.GLASS_TAB_BAR, "scroll hide watching");
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "scroll hide", failure);
            }
        }

        void restoreScrolling() {
            if (scrollHide != null) scrollHide.restoreNow();
        }

        /**
         * With Slide across the tabs or Glass lens under your finger (#705) on, [window]'s touches go through the
         * slide from now on. With both off, only once a reel's seek bar strip turns up ({@link #watchTheStrip}), so
         * a screen without one stays as it was.
         */
        void watchSlides(Window window) {
            if (!watchesEveryTouch()) {
                stripWindow = new WeakReference<>(window);
                return;
            }
            try {
                GlassTabSlide.install(window, slide);
                HookStatus.counted(FamilyNames.GLASS_TAB_BAR, GlassTabSlide.COUNT_WATCHING);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "tab slide", failure);
            }
        }

        /** Whether the slide sees every touch from the start: a finger on the pill slides, or a held one grows the lens (#705). */
        private boolean watchesEveryTouch() {
            return slide.slides() || holdLens;
        }

        /** Has the window's touches go through the slide once a reel's strip shows, with Slide across the tabs off (#526). */
        private void watchTheStrip() {
            if (stripWatched || watchesEveryTouch()) return;
            Window window = stripWindow == null ? null : stripWindow.get();
            if (window == null) return;
            stripWatched = true;
            try {
                GlassTabSlide.install(window, slide);
                HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_STRIP_WATCHED);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "seek bar strip", failure);
            }
        }

        @Override public boolean onPill(float x, float y) {
            // The compact row has no tabs to slide across, and a drag on a reel's seek bar strip is the seek bar's.
            // A shrunk standard pill's tabs aren't where the unscaled bounds say until it's full size again.
            return compact <= 0f && scaling == null && bar.getScaleX() == 1f && pill.pillBounds(touchArea) && touchArea.contains(x, y) && stripAt(x, y) == null;
        }

        @Nullable
        @Override public View stripAt(float x, float y) {
            View strip = stripRef == null ? null : stripRef.get();
            return onTheStrip(strip, bar, x, y) ? strip : null;
        }

        /**
         * Shrinks the liquid bar to its compact row as a list scrolls down, or grows it back (#65), sliding over
         * {@link #COMPACT_MS} unless [now] or the phone's animations are off. It won't shrink while paused, with no
         * tab marked selected or with Search selected in its own circle, which leaves no tab to shrink to. Search
         * kept in the pill (#875) shrinks like any other tab. Without the look it scales the standard pill instead,
         * and only when that was asked for (#638). Asked for under the look, it scales the liquid pill too (#1228).
         */
        @Override public boolean shrink(boolean on, boolean now) {
            if (!liquid || scales) return scale(on, now);
            if (on) {
                if (!liquidNow()) return false;
                View selected = selectedTab();
                if (selected == null || (selected == searchTab() && searchApart())) return false;
            }
            float target = on ? 1f : 0f;
            ValueAnimator running = compacting;
            compacting = null;
            if (running != null) running.cancel();
            if (now || !animationsOn() || compact == target) {
                compact = target;
                bar.invalidate();
                return true;
            }
            ValueAnimator animator = ValueAnimator.ofFloat(compact, target);
            animator.setDuration(COMPACT_MS);
            animator.setInterpolator(new DecelerateInterpolator());
            animator.addUpdateListener(step -> {
                compact = (float) step.getAnimatedValue();
                bar.invalidate();
            });
            compacting = animator;
            animator.start();
            return true;
        }

        /**
         * The standard pill's shrink (#638): the whole bar scales down to {@link #SHRUNK_SCALE} toward the pill's
         * bottom edge as a list scrolls down, or back to full size, over {@link #COMPACT_MS} unless [now] or the
         * phone's animations are off. Every tab stays, smaller. It won't shrink with the switch off or while paused.
         */
        private boolean scale(boolean on, boolean now) {
            if (on && (!scales || HushgramPause.isPaused())) return false;
            float target = on ? SHRUNK_SCALE : 1f;
            ValueAnimator running = scaling;
            scaling = null;
            if (running != null) running.cancel();
            if (pill.pillBounds(scaleArea)) {
                bar.setPivotX(scaleArea.centerX());
                bar.setPivotY(scaleArea.bottom);
            } else {
                bar.setPivotX(bar.getWidth() / 2f);
                bar.setPivotY(bar.getHeight());
            }
            if (now || !animationsOn() || bar.getScaleX() == target) {
                scaleTo(target);
                return true;
            }
            ValueAnimator animator = ValueAnimator.ofFloat(bar.getScaleX(), target);
            animator.setDuration(COMPACT_MS);
            animator.setInterpolator(new DecelerateInterpolator());
            animator.addUpdateListener(step -> scaleTo((float) step.getAnimatedValue()));
            animator.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator done) {
                    if (scaling == done) scaling = null;
                }
            });
            scaling = animator;
            animator.start();
            return true;
        }

        private void scaleTo(float scale) {
            bar.setScaleX(scale);
            bar.setScaleY(scale);
        }

        /** Whether the liquid look shows right now: switched on, and HushGram not paused. */
        private boolean liquidNow() {
            return liquid && !HushgramPause.isPaused();
        }

        /** Instagram's Search tab among the bar's children while it shows, or null. */
        @Nullable
        private View searchTab() {
            int search = id(bar.getContext(), SEARCH_TAB);
            if (search == 0) return null;
            for (int i = 0; i < bar.getChildCount(); i++) {
                View child = bar.getChildAt(i);
                if (child.getId() == search) return child.getVisibility() == View.VISIBLE ? child : null;
            }
            return null;
        }

        /**
         * Works out the liquid look's shapes for the pill [pillArea] into {@link #holder} and {@link #circle}:
         * Search's circle beside the pill holding the other tabs when [search] shows and there's room, or the
         * whole pill holding every tab. Says whether Search got its circle. Kept in the pill (#875), it never does.
         */
        private boolean liquidShapes(RectF pillArea, @Nullable View search) {
            boolean rtl = bar.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            if (search != null && !searchInPill && splitOffSearch(pillArea, dp(SEARCH_GAP_DP), rtl, holder, circle)) return true;
            holder.set(pillArea);
            circle.setEmpty();
            return false;
        }

        /** Whether Search shows in a circle of its own now, with the bar as it's laid out. */
        private boolean searchApart() {
            View search = searchTab();
            return search != null && pill.pillBounds(whole) && liquidShapes(whole, search);
        }

        /**
         * Puts the tabs where the liquid look draws them (#65), by their translation only, so nothing is laid
         * out again: Search in its circle and the other tabs spread across the pill beside it. On the way to
         * the compact row the tab you're on slides into a circle at the pill's start while the others fade, and
         * once there they're put out of a touch's reach. With the look off or HushGram paused, whatever this
         * moved goes back.
         */
        private void arrangeTabs() {
            arrangeTabs(false);
        }

        /**
         * {@link #arrangeTabs()}, [afterLayout] when the bar or a tab was just laid out again. Each tab's place is
         * read from where Instagram laid it out now, every time, and every tab this moved before that isn't one
         * to place now is put back, so no translation worked out from an older layout is kept (#997). Only the
         * bar's tab buttons get a slot ({@link #tabsOf}), and each is moved so its icon, not the tab, sits in
         * the slot's middle ({@link #iconMiddleIn}). A tab found off its slot by Instagram since it was placed is
         * logged and counted for the [TAB BAR] report.
         */
        private void arrangeTabs(boolean afterLayout) {
            if (tabsThatLeft(bar, shifted, faded, tucked) > 0) {
                HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_TABS_LEFT);
                diagnose("tabs moved out of the bar, put back as Instagram had them", null);
            }
            if (!liquidNow() || !pill.pillBounds(whole)) {
                if (!shifted.isEmpty() || !faded.isEmpty() || !tucked.isEmpty()) putTabsBack();
                return;
            }
            View search = searchTab();
            boolean apart = liquidShapes(whole, search);
            if (apart && !countedApart) {
                countedApart = true;
                HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_SEARCH_APART);
            }
            boolean rtl = bar.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            View selected = selectedTab();
            tabsOf(bar, apart ? search : null, tucked, order);
            java.util.Collections.sort(order, (one, other) -> Integer.compare(one.getLeft(), other.getLeft()));
            // Spread over the pill holding them, not the bar's padding: Instagram's own padding on its
            // floating bar would push them off the pill's middle (#843).
            float inner = dp(INNER_DP);
            float from = holder.left + inner;
            float to = holder.right - inner;
            float size = Math.min(holder.height(), holder.width());
            float start = rtl ? holder.right - size / 2f : holder.left + size / 2f;
            int[] icons = iconIds(bar.getContext());
            // A tab off its slot is told only from one layout to the next with the bar's padding as it was: a
            // frame's pass may come before the layout its padding asked for, and a move of the bar's own padding,
            // as the pill's margin settles, moves the tabs with it. That's this bar's doing, not a tab knocked
            // off its slot.
            boolean samePadding = afterLayout && bar.getPaddingLeft() == laidOutPadLeft
                    && bar.getPaddingRight() == laidOutPadRight;
            placedNow.clear();
            for (int k = 0; k < order.size(); k++) {
                View tab = order.get(k);
                float icon = tab.getLeft() + iconMiddleIn(tab, icons);
                float wanted = apart ? slotMiddle(from, to, order.size(), k) : (tab.getLeft() + tab.getRight()) / 2f;
                float alpha = 1f;
                boolean tuck = false;
                if (compact > 0f) {
                    if (tab == selected) {
                        wanted += (start - wanted) * compact;
                    } else {
                        alpha = 1f - compact;
                        tuck = compact >= 1f;
                    }
                }
                noteSlot(tab, icon, wanted, samePadding);
                place(tab, wanted - icon, alpha, tuck);
                placedNow.add(tab);
                watchLayout(tab);
            }
            if (apart) {
                float icon = search.getLeft() + iconMiddleIn(search, icons);
                noteSlot(search, icon, circle.centerX(), samePadding);
                place(search, circle.centerX() - icon, 1f, false);
                placedNow.add(search);
                watchLayout(search);
            }
            letGoOfTheRest();
            arrangedFrom = from;
            arrangedTo = to;
            arrangedCount = order.size();
            arrangedApart = apart;
            arrangedRtl = rtl;
            arrangedAfterLayout = afterLayout;
            arrangedAt = SystemClock.uptimeMillis();
            arrangedPadLeft = bar.getPaddingLeft();
            arrangedPadRight = bar.getPaddingRight();
            if (afterLayout) {
                laidOutPadLeft = arrangedPadLeft;
                laidOutPadRight = arrangedPadRight;
            }
            placedNow.clear();
            order.clear();
        }

        /**
         * Notes [tab] going to its slot's middle [wanted] with its icon's middle at [icon], as laid out (#997). When
         * the slot is where it was at the tab's last placing, the bar was just laid out with the padding it had at
         * the layout before ([samePadding]), and the icon shows 2 px or more off it, Instagram moved the tab since,
         * laying it out again or changing its translation, and its old translation no longer fit: it's counted
         * for the [TAB BAR] report and logged, at most every {@link #PUT_BACK_LOG_MS}.
         */
        private void noteSlot(View tab, float icon, float wanted, boolean samePadding) {
            Float before = slots.put(tab, wanted);
            if (before == null || !samePadding || Math.abs(before - wanted) >= 1f) return;
            float off = icon + tab.getTranslationX() - wanted;
            if (Math.abs(off) < PUT_BACK_PX) return;
            tabsPutBack++;
            String name = nameOf(tab);
            int px = Math.round(off);
            lastPutBack = name + " " + px + " px off";
            long now = SystemClock.uptimeMillis();
            if (now - putBackLoggedAt < PUT_BACK_LOG_MS) return;
            putBackLoggedAt = now;
            Logger.printDebug(() -> "Glass tab bar: put " + name + " back in its slot, it was " + px + " px off");
        }

        /** Gives [tab] the layout listener, once, so a layout of that tab alone arranges the tabs again (#997). */
        private void watchLayout(View tab) {
            if (watchedTabs.add(tab)) tab.addOnLayoutChangeListener(this);
        }

        /**
         * Puts back the translation, fade and tuck this gave any view still in the bar that this pass didn't place
         * (#997): a tab gone from view, or a view that isn't a tab button, which an older pass may have moved.
         */
        private void letGoOfTheRest() {
            for (View view : new java.util.ArrayList<>(shifted.keySet())) {
                if (view == null || placedNow.contains(view)) continue;
                Float shift = shifted.remove(view);
                if (shift != null && view.getTranslationX() == shift) view.setTranslationX(0f);
                slots.remove(view);
            }
            for (View view : new java.util.ArrayList<>(faded.keySet())) {
                if (view == null || placedNow.contains(view)) continue;
                Float alpha = faded.remove(view);
                if (alpha != null && view.getAlpha() == alpha) view.setAlpha(1f);
            }
            for (View view : new java.util.ArrayList<>(tucked.keySet())) {
                if (view == null || placedNow.contains(view)) continue;
                tucked.remove(view);
                if (view.getVisibility() == View.INVISIBLE) view.setVisibility(View.VISIBLE);
            }
        }

        /**
         * The bar or one of its tabs was laid out again (#997): the tabs are arranged at once, rather than at the
         * next frame's pre-draw, so no frame shows a tab where its translation from the last layout put it. The
         * look's own changes are translations, which lay nothing out, so they never come back here. A tab laid
         * out with the rest of the window waits for the bar's own call, which comes once every tab has its place.
         */
        @Override public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                             int oldLeft, int oldTop, int oldRight, int oldBottom) {
            if (!liquid || (view != bar && bar.isInLayout())) return;
            try {
                arrangeTabs(true);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "arrange", failure);
                diagnose("arranging after a layout failed", failure);
            }
        }

        /** Gives [tab] the liquid look's [shift] and [alpha], and takes it out of a touch's reach when [tuck]. */
        private void place(View tab, float shift, float alpha, boolean tuck) {
            float x = Math.round(shift);
            if (tab.getTranslationX() != x) tab.setTranslationX(x);
            if (x == 0f) shifted.remove(tab);
            else shifted.put(tab, x);
            if (tab.getAlpha() != alpha) tab.setAlpha(alpha);
            if (alpha >= 1f) faded.remove(tab);
            else faded.put(tab, alpha);
            if (tuck) {
                if (tab.getVisibility() == View.VISIBLE) {
                    tab.setVisibility(View.INVISIBLE);
                    tucked.put(tab, Boolean.TRUE);
                }
            } else if (tucked.remove(tab) != null && tab.getVisibility() == View.INVISIBLE) {
                tab.setVisibility(View.VISIBLE);
            }
        }

        /** Undoes what the liquid look did to the tabs, wherever nothing else changed it since. */
        private void putTabsBack() {
            for (Map.Entry<View, Float> entry : new java.util.ArrayList<>(shifted.entrySet())) {
                View tab = entry.getKey();
                if (tab != null && tab.getTranslationX() == entry.getValue()) tab.setTranslationX(0f);
            }
            shifted.clear();
            for (Map.Entry<View, Float> entry : new java.util.ArrayList<>(faded.entrySet())) {
                View tab = entry.getKey();
                if (tab != null && tab.getAlpha() == entry.getValue()) tab.setAlpha(1f);
            }
            faded.clear();
            for (View tab : new java.util.ArrayList<>(tucked.keySet())) {
                if (tab != null && tab.getVisibility() == View.INVISIBLE) tab.setVisibility(View.VISIBLE);
            }
            tucked.clear();
            slots.clear();
        }

        @Override public void follow(float x) {
            dragX = x;
            // A slide is a touch like any other, so the wait to hide the bar on Reels starts over.
            if (scrollHide != null) scrollHide.arm();
            bar.invalidate();
        }

        @Override public void hold(float x) {
            if (!holdLens || (Float.isNaN(x) && Float.isNaN(holdX))) return;
            holdX = x;
            bar.invalidate();
        }

        /**
         * The bar's activity is in front again. Going to the background dropped the wait on Reels, and
         * a reel that plays on untouched would never start another.
         */
        void cameToTheFront() {
            if (scrollHide != null) scrollHide.arm();
            // Another window may have had the navigation bar's real height since, so Instagram is asked again.
            insetsShown = null;
        }

        /** Whether this is a floating pill that shows in [activity]'s window, not moved aside with its screens. */
        boolean floatsShownIn(Activity activity) {
            // Not over a chat or a story either, which the bar steps aside for at its next frame ({@link #stepAside}).
            // Answered 0 before that frame, a chat's message box kept the 0 and sat a navigation bar's height low (#1086).
            return floating && bar.isShown() && !besideTheWindow(bar) && ownedBy(bar, activity)
                    && !overAStory() && !overAChat();
        }

        /** Whether Instagram's bottom sheet holder in the bar's window shows a sheet. */
        @Override public boolean underASheet() {
            return showsASheet(sheetHolder());
        }

        @Override public boolean coveredAt(float x, float y) {
            return GlassTabBar.coveredAt(bar, x, y);
        }

        /**
         * Instagram's bottom sheet holder in the bar's window, or null. Instagram adds it with the first
         * sheet and keeps it, hidden, from then on, so it's looked for at most every {@link #SHEET_LOOK_MS}
         * while there isn't one.
         */
        @Nullable
        private View sheetHolder() {
            View root = bar.getRootView();
            View holder = sheetHolder.get();
            if (holder == null || holder.getRootView() != root) {
                long now = SystemClock.uptimeMillis();
                if (holder == null && now - sheetLookedAt < SHEET_LOOK_MS) return null;
                sheetLookedAt = now;
                holder = find(root, SHEET_HOLDER);
                sheetHolder = new WeakReference<>(holder);
            }
            return holder;
        }

        /**
         * Keeps Instagram's bottom sheets (comments, share, a post's menu) the navigation bar's height
         * above the edge while Instagram is answered 0 for it ({@link #sheetRoom}). A sheet's own box,
         * like a reel's comment field, sat by the height Instagram kept, so it went under the navigation
         * bar (#209). Giving Instagram the real height while a sheet showed moved every screen under it,
         * and the Reels viewer's video stopped on its cover (#222), so the room goes on the sheet holder
         * and its neighbours, such as a sheet's footer, as a bottom margin. The dimmed backdrop still
         * covers the window, and {@link SheetFoot} paints the room under a sheet in the sheet's color
         * (#906). Set ahead of the next sheet, since the holder stays once Instagram adds it.
         * Returns whether anything moved.
         */
        private boolean liftSheets() {
            if (!floating && sheetLifts.isEmpty()) {
                sheetFoot.hide();
                return false;
            }
            View holder = sheetHolder();
            if (holder == null || !(holder.getParent() instanceof ViewGroup)) {
                sheetFoot.hide();
                return false;
            }
            int wanted = HushgramPause.isPaused() ? 0 : sheetRoom(floating);
            int dimmer = id(holder.getContext(), SHEET_DIMMER);
            int moved = sheetsAboveTheNavigationBar((ViewGroup) holder.getParent(), dimmer, wanted, sheetLifts);
            Integer given = sheetLifts.get(holder);
            sheetFoot.follow(holder, given == null ? 0 : given);
            if (moved == 0) return false;
            HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_SHEETS_LIFTED);
            movedForReels("lifted the sheets", moved, wanted);
            return true;
        }

        /** Whether Instagram's story viewer shows on top in the bar's window ({@link #onTop}, #224). */
        boolean overAStory() {
            return story.in(bar.getRootView());
        }

        /** Whether a chat shows on top in the bar's window ({@link #onTop}, #632). */
        boolean overAChat() {
            return chat.in(bar.getRootView());
        }

        /**
         * Hides the bar while a story shows on top in its window, or a chat under a floating pill, when
         * Instagram left the bar showing, so the pill is off the reply box and Instagram is told the
         * navigation bar's real height again (#224, #632). A docked bar keeps its place under a chat,
         * whose box Instagram lays out above it. The bar shows again once the screen goes, if it's still
         * as this left it.
         */
        private void stepAside() {
            boolean overAStory = !HushgramPause.isPaused() && overAStory();
            if (overAStory || (floating && !HushgramPause.isPaused() && overAChat())) {
                if (bar.getVisibility() == View.VISIBLE) {
                    bar.setVisibility(View.INVISIBLE);
                    steppedAside = true;
                    HookStatus.counted(FamilyNames.GLASS_TAB_BAR, overAStory ? COUNT_STORY_ASIDE : COUNT_CHAT_ASIDE);
                }
            } else {
                showAgain();
            }
        }

        /** Shows the bar again if this hid it over a story or a chat and nothing changed it since. */
        private void showAgain() {
            if (!steppedAside) return;
            steppedAside = false;
            if (bar.getVisibility() == View.INVISIBLE) bar.setVisibility(View.VISIBLE);
        }

        /**
         * Whether this is a floating pill set to show in [activity], whether or not its window shows yet:
         * a stopped activity's window is still hidden while it resumes.
         */
        boolean floatsIn(Activity activity) {
            return floating && bar.getVisibility() == View.VISIBLE && !besideTheWindow(bar) && ownedBy(bar, activity);
        }

        /**
         * Sends the window's insets round again when this floating pill shows or hides in front, or its
         * activity came back, so Instagram reads the navigation bar's height again ({@link #navBarHeight}).
         * A bottom sheet coming up over it or going changes nothing Instagram reads (#222). When the pill
         * stops showing in front, as Instagram hides its bar for a story, the screens get the bar's real
         * height at once ({@link FullScreenBars#giveNavBarHeightNow}). Told only after that pass, a story
         * opening under the pill showed down to the bottom edge for a frame and then jumped up (#618).
         * True when they were told now, so this frame waits for their new layout.
         */
        private boolean askForInsetsWhenShownChanges() {
            if (!floating) return false;
            Activity now = front.get();
            boolean shown = now != null && !HushgramPause.isPaused() && floatsShownIn(now);
            if (insetsShown != null && insetsShown == shown) return false;
            boolean wentAway = Boolean.TRUE.equals(insetsShown) && now != null;
            insetsShown = shown;
            View root = bar.getRootView();
            root.post(root::requestApplyInsets);
            HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_INSETS_AGAIN);
            return wentAway && FullScreenBars.giveNavBarHeightNow();
        }

        /** The clear space above and under the pill. */
        private int gap() {
            return dp(FIT_GAP_DP);
        }

        /** How far a compact pill is drawn in from the top and bottom, beyond the gap. */
        private int pillInset() {
            return pillInsetPx(height, geometry.tabsSpace(bar.getHeight()), gap(), density);
        }

        /**
         * How much of Instagram's side padding ([padding], on the left or the right) the tabs keep: only what clears
         * the system bars and the display cutout, never more than Instagram's own. Its newer floating bar pads each
         * side by 24 dp for its own pill, and added to the Side margin that left the tabs bunched in the middle of
         * ours with empty glass at both ends. Instagram's padding is kept whole until the bar is on a window.
         */
        private int keptSidePadding(int padding, boolean left) {
            if (padding <= 0) return padding;
            WindowInsets insets = bar.getRootWindowInsets();
            if (insets == null) return padding;
            int inset;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets edges = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                inset = left ? edges.left : edges.right;
            } else {
                inset = left ? insets.getSystemWindowInsetLeft() : insets.getSystemWindowInsetRight();
                android.view.DisplayCutout cutout = insets.getDisplayCutout();
                if (cutout != null) {
                    inset = Math.max(inset, left ? cutout.getSafeInsetLeft() : cutout.getSafeInsetRight());
                }
            }
            bar.getLocationInWindow(barAt);
            int fromEdge = left ? barAt[0] : bar.getRootView().getWidth() - (barAt[0] + bar.getWidth());
            return Math.min(padding, Math.max(0, inset - fromEdge));
        }

        /** Makes the ring of each badge on [tab] clear, as {@link #clearRing} does. */
        private void clearBadgeRings(View tab) {
            for (String name : BADGES) {
                int badge = id(tab.getContext(), name);
                View found = badge == 0 ? null : tab.findViewById(badge);
                if (found != null && clearRing(found, dp(BADGE_RING_DP), rings)) {
                    HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_BADGE_RING);
                }
            }
        }

        /** The colour Instagram gave the bar, or white or black by the theme when it wasn't a plain one. */
        private int baseColor(@Nullable Drawable background) {
            if (background instanceof ColorDrawable) return ((ColorDrawable) background).getColor() | 0xff000000;
            return nightOf(bar) == Configuration.UI_MODE_NIGHT_YES ? Color.BLACK : Color.WHITE;
        }

        /**
         * The color the tab icons need on the glass now (#875): Instagram colors them for its bar, so where the tint
         * makes the glass the other shade, light glass on a dark bar or dark on a light one, they turn Instagram's
         * near black or white to stay readable, and so they do after a live Dark mode switch. 0 leaves Instagram's
         * colors, as with the Material look, which draws in the bar's own shade.
         */
        private int iconColorNow() {
            if (material && !liquidNow()) return 0;
            boolean dark = isDark(pill.glassNow());
            if (dark == iconsLight(bar, base) && (!themeSwitched || HushgramPause.isPaused())) return 0;
            return AccentTheme.glassTabIcons(dark ? Color.WHITE : ICON_ON_LIGHT);
        }

        /**
         * Draws [icon] in [color] through a layer of its own (#875), so whatever colors Instagram gives it, its
         * selected state included, it shows in that one. A layer leaves Instagram's own color settings alone, and
         * its badges, beside the icon, keep theirs.
         */
        private void recolor(@Nullable View icon, int color) {
            if (icon == null) return;
            int[] held = recolored.get(icon);
            if (held != null && held[1] == color && icon.getLayerType() == View.LAYER_TYPE_HARDWARE) return;
            if (held == null) {
                held = new int[] {icon.getLayerType(), color};
                recolored.put(icon, held);
            }
            held[1] = color;
            Paint paint = new Paint();
            paint.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
            icon.setLayerType(View.LAYER_TYPE_HARDWARE, paint);
            HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_ICON_RECOLORED);
        }

        /** Gives every recolored tab icon its own look back (#875). */
        private void putIconsBack() {
            for (Map.Entry<View, int[]> entry : new java.util.ArrayList<>(recolored.entrySet())) {
                View icon = entry.getKey();
                // The filter goes first, while the layer it sits on is still there: a layer type that comes back
                // unchanged keeps whatever paint it held.
                icon.setLayerPaint(null);
                icon.setLayerType(entry.getValue()[0], null);
            }
            recolored.clear();
        }

        /**
         * Side margin's [asked] margin on a [width] screen, held down so the pill keeps room for the tabs it shows
         * ({@link #roomyOuterPx}, #997): with the liquid look and Search in its circle, the circle is as wide as
         * the pill is tall, as of the bar's last layout.
         */
        private int roomyOuter(int width, int asked) {
            tabsOf(bar, null, tucked, counted);
            int tabs = counted.size();
            counted.clear();
            float tall = geometry.pillBottom(bar.getHeight(), pillInset()) - geometry.pillTop(pillInset());
            boolean apart = liquidNow() && !searchInPill && searchTab() != null && tall > 0f;
            float instagrams = (keptLeft + keptRight) / 2f;
            return roomyOuterPx(width, asked, tabs, apart ? tall : 0f, dp(SEARCH_GAP_DP), dp(INNER_DP),
                    instagrams, dp(MIN_SLOT_DP));
        }

        /** Scratch space for {@link #roomyOuter}. */
        private final java.util.ArrayList<View> counted = new java.util.ArrayList<>();

        /** Puts back what Instagram changed since the last frame. */
        private void keep() {
            Drawable background = bar.getBackground();
            int night = nightOf(bar);
            if (night != nightSeen) {
                // Instagram's Dark mode switched on the living screen, under a pill that hides the bar's own
                // color: the pill is made from the new theme's, and the icons drawn in the shade that reads on
                // it, since Instagram's may still be the old theme's until a restart.
                nightSeen = night;
                themeSwitched = true;
                if (background == pill) base = baseColor(null);
                bar.invalidate();
            }
            if (background != pill && background != null) {
                base = baseColor(background);
                bar.setBackground(pill);
            }
            // Instagram's newer bar marks the selected tab with a dark capsule, that tab's own
            // background. The pill draws its own capsule, and theirs would sit on top of it. A bare
            // ripple is the tab's touch feedback, not a capsule, and stays.
            int iconColor = iconColorNow();
            if (iconColor == 0 && !recolored.isEmpty()) putIconsBack();
            int iconId = iconColor == 0 ? 0 : id(bar.getContext(), TAB_ICON);
            for (int i = 0; i < bar.getChildCount(); i++) {
                View tab = bar.getChildAt(i);
                clearBadgeRings(tab);
                if (iconId != 0) recolor(tab.findViewById(iconId), iconColor);
                Drawable own = tab.getBackground();
                if (own == null || touchFeedbackOnly(own)) continue;
                tab.setBackground(null);
                HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_TAB_BACKGROUND);
                diagnose("tab background taken off: " + own.getClass().getName(), null);
            }
            View parent = bar.getParent() instanceof View ? (View) bar.getParent() : null;
            int width = parent != null && parent.getWidth() > 0 ? parent.getWidth()
                    : bar.getResources().getDisplayMetrics().widthPixels;
            // Padding: a change nobody here made is Instagram's, and becomes the new starting point.
            if (bar.getPaddingLeft() != lastLeft || bar.getPaddingRight() != lastRight
                    || bar.getPaddingTop() != lastTop || bar.getPaddingBottom() != lastBottom) {
                originalLeft = bar.getPaddingLeft();
                originalRight = bar.getPaddingRight();
                originalTop = bar.getPaddingTop();
                originalBottom = bar.getPaddingBottom();
            }
            // Which bar this is, its heights and the room round the pill, from what Instagram gave it (#1024).
            ViewGroup.LayoutParams params = bar.getLayoutParams();
            geometry.measure(navRoom(floating), TabBarGeometry.navGiven(), params == null ? 0 : params.height, originalTop,
                    originalBottom, tallestTabOf(bar));
            // Which bar it is by Instagram's own word, read off the bar the glass restyles (#1024).
            geometry.styled(TabBarGeometry.styleOf(bar));
            keptLeft = keptSidePadding(originalLeft, true);
            keptRight = keptSidePadding(originalRight, false);
            outerAsked = outerPx(width, density, Settings.GLASS_TAB_BAR_SIDE_MARGIN.get());
            outer = roomyOuter(width, outerAsked);
            int[] sides = pillSides(width, density, outer, Settings.GLASS_TAB_BAR_PILL_SIDE.get());
            outerLeft = sides[0];
            outerRight = sides[1];

            // Height: the bar's own, which is what Instagram keeps every screen's own controls above, and
            // the room asked for under a floating pill.
            if (params != null && params.height > 0) {
                int wanted = geometry.wantedHeight();
                if (params.height != wanted) {
                    params.height = wanted;
                    bar.setLayoutParams(params);
                }
                geometry.gave(wanted);
            }

            int left = keptLeft + outerLeft + dp(INNER_DP);
            int right = keptRight + outerRight + dp(INNER_DP);
            int above = geometry.paddingAbove();
            int under = geometry.paddingUnder();
            if (left != bar.getPaddingLeft() || right != bar.getPaddingRight()
                    || above != bar.getPaddingTop() || under != bar.getPaddingBottom()) {
                bar.setPadding(left, above, right, under);
            }
            // Instagram's newer bar puts its gravity back to the bottom; a Tall pill would leave its tabs low.
            if (bar instanceof LinearLayout) {
                LinearLayout row = (LinearLayout) bar;
                int gravity = row.getGravity();
                if ((gravity & Gravity.VERTICAL_GRAVITY_MASK) != Gravity.CENTER_VERTICAL) {
                    row.setGravity((gravity & Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) | Gravity.CENTER_VERTICAL);
                }
            }
            lastLeft = left;
            lastRight = right;
            lastTop = above;
            lastBottom = under;

            if (parent != null) {
                // A view that was never found is searched for again every RESEARCH_MS, not every
                // frame: a bar without a shadow or a content view would otherwise walk its parent on
                // each draw. One that was found and came off the window is looked for at once.
                long now = SystemClock.uptimeMillis();
                boolean lookAgain = misses.lookAgain(now);
                boolean missed = false;
                View shadow = shadowRef == null ? null : shadowRef.get();
                if (shadow == null || !shadow.isAttachedToWindow()) {
                    if (shadowRef != null || lookAgain) {
                        shadow = find(parent, TAB_BAR_SHADOW);
                        shadowRef = shadow == null ? null : new WeakReference<>(shadow);
                        missed |= shadow == null;
                    } else {
                        shadow = null;
                    }
                }
                if (shadow != null && shadow.getVisibility() != View.GONE) shadow.setVisibility(View.GONE);
                View content = contentRef == null ? null : contentRef.get();
                if (content == null || !content.isAttachedToWindow()) {
                    if (contentRef != null || lookAgain) {
                        content = find(parent, CONTENT);
                        contentRef = content == null ? null : new WeakReference<>(content);
                        missed |= content == null;
                    } else {
                        content = null;
                    }
                }
                if (misses.looked(now, missed, shadowRef != null && contentRef != null)) {
                    bar.postInvalidateDelayed(RESEARCH_MS);
                }
                if (content != null && content.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) content.getLayoutParams();
                    if (floating) {
                        if (margins.bottomMargin != 0) {
                            margins.bottomMargin = 0;
                            content.setLayoutParams(margins);
                            screensMoved = true;
                        }
                    } else if (params != null && contentAboveTheBar(margins, params.height)) {
                        content.setLayoutParams(margins);
                        screensMoved = true;
                    }
                }
                if (content instanceof ViewGroup) keepScreensAboveTheBar((ViewGroup) content, params);
                if (floating) {
                    keepReelsAboveTheSlot(parent, now);
                    reelLift.raise(parent.getContext(), viewers, reelsKept, reelsBehind, slotUnder, dp(REELS_GAP_DP),
                            scrollHide == null ? 0f : scrollHide.awayShare());
                    keepTheStripOnTheReel(parent);
                }
                // Messages' selection bar stops above a floating pill, which drew over it and took its taps (D#838),
                // and a list behind the pill gets room for its last row (D#966). The Instants stack is judged against
                // the pill as drawn, as pillBounds has it, not the bar's top (#1274).
                if (pillRoom.keep(bar, floating, geometry.pillTop(pillInset()), now)) screensMoved = true;
            }
            arrangeTabs();
        }

        /**
         * Under a floating pill each Reels viewer stops at the top of the pill's slot ({@link #reelsMargin})
         * and keeps that one size whether the pill shows, slides off (Hide the tab bar on Reels, #170) or
         * Instagram hides the bar for a paused reel. A viewer that grew and shrank with the pill rescaled
         * the video with every slide (#221). One run on behind the pill, down to the navigation bar, had
         * the reel centred that much lower, with a wide black band over it (#280), and had the glass
         * drawing the reel's video into its blur (#222). The views are walked for viewers at most every
         * {@link #REELS_LOOK_MS}, and at once when the margin they want changes, so a viewer is never left
         * a frame at a size Instagram's own layout just gave it. Where Instagram hides the bar outside the
         * Reels tab, as over a reel opened from a feed post, the viewers get Instagram's 0 back
         * ({@link #reelsKeepTheSlot}, #347). With a Reels auto-hide the reel runs behind the pill, so it
         * neither leaves a band while the pill is away nor moves as it slides ({@link #reelsRunBehind}).
         */
        private void keepReelsAboveTheSlot(View holder, long now) {
            if (geometry.instagramHeight() <= 0) return;
            boolean keep = reelsKeepTheSlot(bar, id(holder.getContext(), REELS_TAB));
            int slot = reelsMargin(geometry.reelsSlot());
            boolean behind = reelsRunBehind(Settings.GLASS_TAB_BAR_REELS_BEHIND.get(),
                    Settings.GLASS_TAB_BAR_REELS_HIDE.get());
            int wanted = reelsViewerMargin(keep, behind, slot);
            if (wanted == reelsWanted && keep == reelsKept && behind == reelsBehind && slot == reelsSlot
                    && now - reelsLookedAt < REELS_LOOK_MS) {
                return;
            }
            reelsLookedAt = now;
            reelsWanted = wanted;
            reelsKept = keep;
            reelsBehind = behind;
            reelsSlot = slot;
            viewers.clear();
            int moved = reelsAboveTheBar(holder, bar, id(holder.getContext(), REELS_ROOT), wanted, lifted, viewers);
            if (moved > 0) {
                reelsMoved = true;
                HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_REELS_LIFTED);
                movedForReels("lifted the Reels viewer", moved, wanted);
            }
            media.clear();
            for (View viewer : viewers) {
                if (viewer != null && viewer.isAttachedToWindow()) reelMedia(viewer, media, 0);
            }
            // Run Reels behind the tab bar keeps a short reel centred on the whole screen; only an auto-hide lifts it (#843).
            boolean lifts = behind && reelsMediaLifted(Settings.GLASS_TAB_BAR_REELS_BEHIND.get(),
                    Settings.GLASS_TAB_BAR_REELS_HIDE.get());
            for (View view : media) {
                if (placeReelMedia(view, keep, lifts, slot, mediaMargins)) {
                    reelsMoved = true;
                    HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_REEL_MEDIA_PLACED);
                }
            }
            media.clear();
        }

        /**
         * Gives the Reels viewers their margin for the bar heights Instagram's screens were just told
         * ({@link GlassTabBar#heightsTold}), when this is a floating pill in [activity].
         */
        void keepReelsForNewHeights(Activity activity) {
            if (!floating || !bar.isAttachedToWindow() || !ownedBy(bar, activity) || !(bar.getParent() instanceof View)) return;
            keepReelsAboveTheSlot((View) bar.getParent(), SystemClock.uptimeMillis());
        }

        /**
         * Keeps Instagram's touch strip on the seek bar of the reel in front ({@link #stripOnTheReel}), or,
         * with no seek bar, on the viewer's bottom.
         */
        private void keepTheStripOnTheReel(View holder) {
            if (viewers.isEmpty()) return;
            if (holder.isLayoutRequested()) {
                // A margin changed this frame, so the reel and the strip are where they were. Look again after the layout.
                bar.postInvalidateDelayed(REELS_LOOK_MS);
                return;
            }
            View strip = stripRef == null ? null : stripRef.get();
            if (strip == null || !strip.isAttachedToWindow()) {
                strip = find(holder, TOUCH_STRIP);
                stripRef = strip == null ? null : new WeakReference<>(strip);
            }
            if (strip != null) watchTheStrip();
            if (strip != null && stripOnTheReel(strip, viewers, id(holder.getContext(), SCRUBBER), dp(STRIP_BELOW_DP),
                    FullScreenBars.systemStripTop(holder), reelsRect)) {
                HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_STRIP_KEPT);
            }
        }

        /**
         * Stops the screens' container at the top of a docked bar [barHeight] tall, taller than the one Instagram laid
         * it out for, in [margins]. Instagram's margin is its bar's latest height, the same one each screen in it is
         * measured against ({@link #keepScreensAboveTheBar}). Checked against the first margin Instagram gave it, the
         * container stopped being raised once Instagram's height changed, as on Reels, and one raised before kept
         * that height after the bar's changed, as back on Home: it stood under the bar, or above it with a band over
         * a docked pill on the older bar (#1024). A margin given here before follows the bar's height. Says whether
         * [margins] changed.
         */
        private boolean contentAboveTheBar(ViewGroup.MarginLayoutParams margins, int barHeight) {
            int instagrams = geometry.instagramHeight();
            int margin = margins.bottomMargin;
            boolean theirs = instagrams > 0 && margin == instagrams && barHeight > instagrams;
            boolean ours = contentGiven > 0 && margin == contentGiven;
            if (barHeight <= 0 || margin == barHeight || !(theirs || ours)) return false;
            margins.bottomMargin = barHeight;
            contentGiven = barHeight;
            return true;
        }

        /**
         * Instagram sizes each main screen (Home's pager, Reels and the rest) to stop where its own tab bar
         * did, by a bottom margin as tall as that bar. The pill is taller, so a reel's seek bar and the
         * bottom of every other screen would run in under it. Any child of the content with exactly that
         * margin gets the pill's height instead, and none at all while the content runs behind the bar. A
         * margin of anything else, such as 0 while Instagram hides its bar, is left alone. Where the tabs
         * swipe sideways, Home's pager is the content's sibling, beside the bar, and gets the same. On Reels with
         * the navigation bar hidden (Full screen Reels), Instagram's solid bar counts up to 24 dp of the bar it
         * can't see in its height while the pager counts none, so the pager's margin falls that much short and was
         * left: a black band under the reel (#1255, #989, #843). There the pager's margin counts as Instagram's
         * down to that much short.
         */
        private void keepScreensAboveTheBar(ViewGroup content, @Nullable ViewGroup.LayoutParams params) {
            int instagrams = geometry.instagramHeight();
            if (instagrams <= 0 || params == null || params.height <= 0) return;
            int wanted = floating ? 0 : params.height;
            if (wanted == instagrams) return;
            // On Reels, Instagram's solid bar counts a navigation bar the window hides; its pager doesn't (#1255).
            int unseen = onReelsTab() ? unseenNavRoom(shownNavBar(bar), density) : 0;
            int moved = screensAboveTheBar(content, id(content.getContext(), SWIPE_PAGER), instagrams, unseen,
                    wanted, lifted);
            if (moved > 0) screensMoved = true;
            movedForReels("put the screens above the bar", moved, wanted);
        }

        @Override public boolean onPreDraw() {
            Trace.beginSection("hushgram:preDraw");
            boolean layOutAgain = false;
            long now = SystemClock.uptimeMillis();
            try {
                // The window's pre-draw goes on while this bar is hidden, as after an account switch put a
                // new bar in its place (discussion #1050).
                if (!bar.isShown() && now - lateBarLookAt >= LATE_BAR_EVERY_MS) {
                    lateBarLookAt = now;
                    glazeALateBar();
                }
                stepAside();
                reelLift.footerMoved = false;
                reelsMoved = false;
                screensMoved = false;
                keep();
                if (reelLift.footerMoved) {
                    // Instagram laid this frame out with the reel shrunk over the footer (#260). Hold the
                    // frame back for the layout the footer's new margin asks for, so the shrunk reel never shows.
                    if (now - footerRedrawAt >= FOOTER_REDRAW_MS) {
                        footerRedrawAt = now;
                        layOutAgain = true;
                    }
                }
                // A Reels viewer laid out at a size it's about to lose isn't shown at it either.
                if (reelsMoved) layOutAgain = true;
                // Nor a screen Instagram just put back with its own bar's margin, as Home is coming back
                // from Messages: drawn first, its old layout showed for a frame, black under the pill (#835).
                if (screensMoved) layOutAgain = true;
                // Screens given the navigation bar's height as the pill went hold the frame too (#618).
                if (askForInsetsWhenShownChanges()) layOutAgain = true;
                // Moved sheets hold the frame back for their new layout too, so a sheet never shows on the
                // navigation bar first. They move once when the holder first turns up and when the room changes.
                if (liftSheets()) layOutAgain = true;
                // A tab's own selected state redraws that tab, not the bar behind it, so the capsule would
                // wait for something else to redraw the bar. Look at it every frame instead.
                View selected = selectedTab();
                View before = lastSelected == null ? null : lastSelected.get();
                if (selected != before) {
                    lastSelected = selected == null ? null : new WeakReference<>(selected);
                    if (scrollHide != null) scrollHide.show();
                    bar.invalidate();
                }
            } catch (Throwable failure) {
                // Reported, and the frame and the blur go on: neither depends on what threw (#262).
                HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "draw", failure);
                diagnose("pre-draw failed", failure);
            } finally {
                Trace.endSection();
            }
            recordUnder();
            keepReelBlur();
            if (!layOutAgain) return true;
            if (now - heldBackAt < HOLD_BACK_MS) return true;
            heldBackAt = now;
            return false;
        }

        /**
         * Something on screen is drawing a frame, so the glass records what's under it again, at most every
         * RECORD_EVERY_MS, and once more shortly after a frame it skipped so it never stays behind. Only its
         * own render node is recorded, not a view, so this asks for no frame of its own: the screen stops
         * drawing as soon as nothing else changes. Off screen the bar is still drawn, so a video that starts
         * under it is still kept out. A recording that throws leaves the pill on its plain tint only until
         * one works again ({@link BlurTries}, #262).
         */
        private void recordUnder() {
            if (!blurWanted) return;
            // Moved aside with the main screens for the story camera, nothing under it is on the screen (#646).
            if (HushgramPause.isPaused() || besideTheWindow(bar)) {
                pill.cancelCatchUp();
                return;
            }
            try {
                if (scrollHide == null || !scrollHide.isOffScreen()) pill.recordIfDue();
                else pill.recordIfSurfaceAppeared();
            } catch (Throwable failure) {
                blurFailed("blur", failure);
            }
        }

        /**
         * From Android 17, blurs each reel or other video playing on a SurfaceView under the pill in that view itself, in
         * the shapes the pill was last drawn in, and takes the blur off one the pill has left ({@link SurfaceBlur}, #1209).
         * The recording copies no frames of a video blurred this way ({@link PillDrawable#frameOf}). Only a floating pill
         * lies over a video: a docked bar's glass shows the strip above it, upside down. Where the screen won't blur now,
         * the pill takes its frosted tint over a reel ({@link #frostedOverReel}), and a feed video goes back to the copies
         * of its frames the glass draws in its place (#144).
         */
        private void keepReelBlur() {
            if (!SurfaceBlur.available()) return;
            try {
                videoSurfaces.clear();
                reelSurfaces.clear();
                if (blurWanted && floating && !material && bar.isShown() && !HushgramPause.isPaused() && !besideTheWindow(bar)
                        && (scrollHide == null || !scrollHide.isOffScreen())) {
                    pill.videoSurfaces(videoSurfaces, reelSurfaces);
                }
                boolean[] blurs = {true};
                if (videoSurfaces.isEmpty()) {
                    reelBlur.clear();
                } else {
                    float blur = GlassBlur.radiusPx(Settings.GLASS_TAB_BAR_BLUR_RADIUS.get(), density);
                    reelBlur.keep(bar, videoSurfaces, pill.drawnShapes, pill.drawnCount, blur,
                            () -> blurs[0] = SurfaceBlur.screenBlurs.test(bar));
                }
                boolean reelUnder = false;
                boolean reelBlurred = false;
                for (android.view.SurfaceView reel : reelSurfaces) {
                    reelUnder |= reelBlur.lies(reel);
                    reelBlurred |= reelBlur.blurs(reel);
                }
                boolean unblurred = reelUnder && !blurs[0];
                if (unblurred != pill.reelUnblurred) {
                    pill.reelUnblurred = unblurred;
                    bar.invalidate();
                }
                if (reelBlurred && !reelBlurCounted) HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_REEL_SURFACE_BLURRED);
                reelBlurCounted = reelBlurred;
                boolean videoBlurred = false;
                for (android.view.SurfaceView video : videoSurfaces) {
                    if (!reelSurfaces.contains(video) && reelBlur.blurs(video)) videoBlurred = true;
                }
                if (videoBlurred && !videoBlurCounted) HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_VIDEO_SURFACE_BLURRED);
                videoBlurCounted = videoBlurred;
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "reel blur", failure);
                diagnose("reel blur failed", failure);
            } finally {
                // Only for this frame: held on to, a reel swiped past would stay in memory until the next (#1065).
                videoSurfaces.clear();
                reelSurfaces.clear();
            }
        }

        /**
         * A blur recording that threw: reported, tried again shortly, and after {@link #BLUR_TRIES} in a row
         * left to rest on the plain tint for {@link #BLUR_REST_MS}. Before, one failure turned the blur off for
         * as long as the bar lived, and the pill sat on the dark tint from then on (#262).
         */
        private void blurFailed(String what, Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, what, failure);
            diagnose(what + " failed", failure);
            if (tries.failed(SystemClock.uptimeMillis())) HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_BLUR_RESTED);
            pill.retrySoon();
        }

        /** Whether Instagram marks the Reels tab selected. */
        private boolean onReelsTab() {
            View selected = selectedTab();
            return selected != null && selected.getId() == id(bar.getContext(), REELS_TAB);
        }

        /** The tab Instagram marks selected, or null. */
        @Nullable
        private View selectedTab() {
            for (int i = 0; i < bar.getChildCount(); i++) {
                View child = bar.getChildAt(i);
                if (child.getVisibility() == View.VISIBLE && child.isSelected()) return child;
            }
            return null;
        }


        /**
         * Whether the pill takes the firmer frosted tint it has with the blur off, over a reel its blur can't show
         * (#1209): below Android 17 over Reels while Keep HDR on reels under glass is on ({@link #overHdrReel}), and from
         * 17 over a reel on a SurfaceView while the screen won't blur ({@link #keepReelBlur}).
         */
        boolean frostedOverReel() {
            return pill.reelUnblurred || overHdrReel();
        }

        /**
         * Whether the pill sits over Reels while Keep HDR on reels under glass is on, below Android 17 (#1209): the
         * Reels tab picked, or a Reels viewer shown over the bar's screen. The reel plays on Instagram's own view
         * there, which the blur can't read. From 17 the pill blurs that view itself ({@link SurfaceBlur}).
         */
        boolean overHdrReel() {
            if (SurfaceBlur.available() || !Settings.GLASS_KEEP_REEL_HDR.get() || HushgramPause.isPaused()) return false;
            View selected = selectedTab();
            if (selected != null && selected.getId() == id(bar.getContext(), REELS_TAB)) return true;
            for (View viewer : viewers) {
                if (viewer != null && viewer.isShown()) return true;
            }
            return false;
        }

        @Override public void onViewAttachedToWindow(@NonNull View view) {
            bar.getViewTreeObserver().addOnPreDrawListener(this);
        }

        @Override public void onViewDetachedFromWindow(@NonNull View view) {
            if (scrollHide != null) scrollHide.restoreNow();
            showAgain();
            sheetFoot.hide();
            pillRoom.release();
            bar.getViewTreeObserver().removeOnPreDrawListener(this);
            // A catch-up waiting in the queue would hold this bar after it's gone; the next frame
            // after it comes back arranges another.
            pill.cancelCatchUp();
            // Gone, the pill no longer lies over a reel, which would keep its blur.
            reelBlur.clear();
            pill.reelUnblurred = false;
            lookForALateBar();
        }

        /** For good: the bar's activity is destroyed. Its listeners come off and the backdrop is let go. */
        void dispose() {
            bar.removeOnAttachStateChangeListener(this);
            bar.getViewTreeObserver().removeOnPreDrawListener(this);
            bar.removeOnLayoutChangeListener(this);
            for (View tab : new java.util.ArrayList<>(watchedTabs)) {
                if (tab != null) tab.removeOnLayoutChangeListener(this);
            }
            watchedTabs.clear();
            ValueAnimator running = compacting;
            compacting = null;
            if (running != null) running.cancel();
            ValueAnimator shrinking = scaling;
            scaling = null;
            if (shrinking != null) shrinking.cancel();
            if (!liquid) scaleTo(1f);
            putIconsBack();
            sheetFoot.hide();
            pillRoom.release();
            reelBlur.clear();
            pill.discard();
        }

        /** What shows behind the tabs. */
        private final class PillDrawable extends Drawable {
            private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF rect = new RectF();
            private final RectF capsule = new RectF();
            /** The liquid look's pill as drawn this frame, on its way to the compact row, the edge being drawn, and both shapes. */
            private final RectF shrunk = new RectF();
            private final RectF outline = new RectF();
            private final Path shapes = new Path();
            /** The pill's bounds as of the last recording, kept apart from what the drawing is using. */
            private final RectF area = new RectF();
            /**
             * The shapes the glass was last drawn in, in the bar's coordinates, {@link SurfaceBlur#SHAPE} numbers each:
             * the pill, and Search's circle beside the liquid one. None for the Material look, which has no glass.
             */
            final float[] drawnShapes = new float[2 * SurfaceBlur.SHAPE];
            int drawnCount;
            /** Whether a reel on a SurfaceView lies under the pill while the screen won't blur it (#1209). */
            boolean reelUnblurred;
            /** Where the last recording took the glass's backdrop from ({@link #backdropSource}). */
            private final Matrix source = new Matrix();
            @Nullable private RenderNode node;
            private boolean recorded;
            private float nodeLeft, nodeTop;
            private int nodeWidth = -1;
            private int nodeHeight = -1;
            /** The blur slider's dp the node's effect was made for (#391). */
            private int nodeBlurDp = -1;
            /** Color saturation's percent the node's effect was made for (#875). */
            private int nodeSaturation = -1;
            private boolean drawingBackdrop;
            private float sheenTop = Float.NaN;
            private float sheenBottom = Float.NaN;
            private boolean sheenDark;
            private float sheenScale = Float.NaN;
            /** Where the capsule is sliding from and to, and when the slide started, on the frame clock. */
            private float fromLeft = Float.NaN, fromRight, toLeft, toRight, nowLeft, nowRight;
            private long slideStart;
            /** The size the liquid look's bubble is drawn at now, and at when the slide it is in began (#289). */
            private float bubbleNow = 1f, bubbleFrom = 1f;
            /**
             * Glass lens under your finger (#705): how far the bubble has grown under a held finger, 0 to 1, whether
             * a finger holds it, and when that last changed on the frame clock and from what amount.
             */
            private float holdNow;
            /** How far the bubble is grown into the lens this frame, 0 to 1: the held finger's, or a tap's slide (#912). */
            private float lensNow;
            private boolean held;
            private long heldSince;
            private float heldFrom;
            /** Whether the blurred backdrop was drawn into the pill this frame, which the bubble's lens needs. */
            private boolean blurShown;
            @Nullable private GlassLens lens;
            /** The rims of the liquid pill and of Search's circle (#369), a render node each, as both draw in one frame. */
            @Nullable private GlassLens rimLens, circleRim;
            private final Paint bubbleSheen = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint bubbleRim = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Matrix bubbleMatrix = new Matrix();
            private int bubbleShade;
            /** The Material look's bar and marker colors (#720), and whether they're the dark shade's. */
            @Nullable private int[] materialColors;
            private boolean materialDark;
            /** The tab the capsule's middle was over when it last ticked, or -1 before the first frame. */
            private int tickedTab = -1;
            private boolean reported;
            /** The glass's color under Tint color as this frame draws it, and whether that's AMOLED black (#875). */
            private int glassDrawn;
            private boolean amoledDrawn;
            /** What the glass's color was last made from, so the phone's accent is read again only when one changes. */
            @Nullable private GlassTint glassTint;
            @Nullable private String glassCustom;
            private int glassBase;
            private int glassMade;

            PillDrawable() {
                stroke.setStyle(Paint.Style.STROKE);
                WeakReference<PillDrawable> held = new WeakReference<>(this);
                catchUp = () -> {
                    PillDrawable current = held.get();
                    if (current != null) current.catchUp();
                };
            }

            @Override public void draw(@NonNull Canvas canvas) {
                Trace.beginSection("hushgram:pillDraw");
                try {
                    drawPill(canvas);
                } finally {
                    Trace.endSection();
                }
            }

            /**
             * The glass's color under Tint color now (#875), made again only when the tint, its color or the bar's
             * changed. AMOLED black over a light bar is frosted white (#1001).
             */
            int glassNow() {
                GlassTint tint = tintOver(tintNow(), base);
                String custom = tint == GlassTint.CUSTOM ? Settings.GLASS_TAB_BAR_TINT_CUSTOM.get() : null;
                if (tint != glassTint || base != glassBase || !java.util.Objects.equals(custom, glassCustom)) {
                    glassTint = tint;
                    glassCustom = custom;
                    glassBase = base;
                    glassMade = glassColor(bar.getContext(), base, tint, custom);
                }
                return glassMade;
            }

            /** Puts the pill's bounds in [into], in the bar's coordinates, and says whether it has any. */
            private boolean pillBounds(RectF into) {
                float left = outerLeft;
                float top = geometry.pillTop(pillInset());
                float right = bar.getWidth() - outerRight;
                float bottomEdge = geometry.pillBottom(bar.getHeight(), pillInset());
                if (right - left <= 0 || bottomEdge - top <= 0) return false;
                into.set(left, top, right, bottomEdge);
                return true;
            }

            /** Adds [shape], its corners [radius] round, to the shapes the glass is drawn in this frame. */
            private void drawnIn(RectF shape, float radius) {
                if (drawnCount * SurfaceBlur.SHAPE >= drawnShapes.length) return;
                int at = drawnCount++ * SurfaceBlur.SHAPE;
                drawnShapes[at] = shape.left;
                drawnShapes[at + 1] = shape.top;
                drawnShapes[at + 2] = shape.right;
                drawnShapes[at + 3] = shape.bottom;
                drawnShapes[at + 4] = radius;
            }

            /**
             * Puts in [into] each SurfaceView the last recording left out, the videos under the bar, and in [reels] those
             * of them in a Reels viewer (#222).
             */
            void videoSurfaces(java.util.List<android.view.SurfaceView> into, java.util.List<android.view.SurfaceView> reels) {
                if (!recorded) return;
                for (View view : leftOut) {
                    if (!(view instanceof android.view.SurfaceView)) continue;
                    into.add((android.view.SurfaceView) view);
                    if (insideSkipped(view)) reels.add((android.view.SurfaceView) view);
                }
            }

            private void drawPill(@NonNull Canvas canvas) {
                drawnCount = 0;
                if (!pillBounds(rect)) return;
                glassDrawn = glassNow();
                amoledDrawn = glassTint == GlassTint.AMOLED;
                if (liquidNow()) {
                    drawLiquid(canvas);
                    return;
                }
                if (material) {
                    drawMaterial(canvas);
                    return;
                }
                float radius = cornerPx(corners, false, rect.height(), density);
                drawnIn(rect, radius);
                boolean dark = isDark(glassDrawn);
                underlay(canvas);
                // Light glass has nothing under it to stand out against, so it gets a soft shadow.
                if (!dark) shadow(canvas, rect, radius);
                boolean blurred = blurWanted && !frostedOverReel() && !tries.resting(SystemClock.uptimeMillis()) && drawBackdrop(canvas);
                // The standard pill's rim bends too, round its own corners (#391). Paused, it's the plain pill.
                if (blurred && refract && !HushgramPause.isPaused()) paintRim(canvas, rect, radius);
                fill.setColor(glassFill(glassDrawn, amoledDrawn, blurred, opacityScale()));
                canvas.drawRoundRect(rect, radius, radius, fill);

                // AMOLED black is black through and through, with no sheen to grey it.
                if (!amoledDrawn) {
                    keepSheen(dark);
                    canvas.drawRoundRect(rect, radius, radius, sheen);
                }

                drawCapsule(canvas, rect, cornerPx(corners, true, rect.height() - 2 * dp(HIGHLIGHT_INSET_DP), density), 1f);

                if (!outlined()) return;
                stroke.setStrokeWidth(Math.max(1f, density));
                stroke.setColor(edge(glassDrawn));
                rect.inset(density / 2f, density / 2f);
                canvas.drawRoundRect(rect, radius, radius, stroke);
            }

            /**
             * The liquid look (#65): the pill holding the tabs and Search's circle beside it, both fully round,
             * over the one blurred backdrop clipped to the two, with the standard pill's tint, sheen and edge. A
             * highlight as round marks the tab you're on. On the way to the compact row the pill shrinks to a
             * circle round that tab, and its highlight fades.
             */
            private void drawLiquid(@NonNull Canvas canvas) {
                boolean dark = isDark(glassDrawn);
                View search = searchTab();
                boolean apart = liquidShapes(rect, search);
                shrunkHolder(holder, bar.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL, compact, shrunk);
                float round = shrunk.height() / 2f;
                underlay(canvas);
                if (!dark) {
                    shadow(canvas, shrunk, round);
                    if (apart) shadow(canvas, circle, circle.height() / 2f);
                }
                shapes.rewind();
                shapes.addRoundRect(shrunk, round, round, Path.Direction.CW);
                if (apart) shapes.addOval(circle, Path.Direction.CW);
                drawnIn(shrunk, round);
                if (apart) drawnIn(circle, circle.height() / 2f);
                boolean blurred = false;
                if (blurWanted && !frostedOverReel() && !tries.resting(SystemClock.uptimeMillis())) {
                    int saved = canvas.save();
                    canvas.clipPath(shapes);
                    blurred = drawBackdrop(canvas);
                    canvas.restoreToCount(saved);
                }
                blurShown = blurred;
                if (blurred && refract) paintRims(canvas, apart);
                fill.setColor(glassFill(glassDrawn, amoledDrawn, blurred, opacityScale()));
                canvas.drawPath(shapes, fill);
                if (!amoledDrawn) {
                    keepSheen(dark);
                    canvas.drawPath(shapes, sheen);
                }

                View selected = selectedTab();
                RectF within = apart && selected != null && selected == search ? circle : shrunk;
                drawCapsule(canvas, within, Math.max(0f, within.height() / 2f - dp(HIGHLIGHT_INSET_DP)), 1f - compact);

                if (!outlined()) return;
                stroke.setStrokeWidth(Math.max(1f, density));
                stroke.setColor(edge(glassDrawn));
                float half = density / 2f;
                outline.set(shrunk);
                outline.inset(half, half);
                canvas.drawRoundRect(outline, outline.height() / 2f, outline.height() / 2f, stroke);
                if (apart) {
                    outline.set(circle);
                    outline.inset(half, half);
                    canvas.drawOval(outline, stroke);
                }
            }

            /**
             * The Material look (#720): the pill solid in Material 3's surface container, its ends fully round and
             * lifted on a soft shadow in either shade, with the marker on the tab you're on in the secondary
             * container, as round. The opacity slider still scales the pill's fill.
             */
            private void drawMaterial(@NonNull Canvas canvas) {
                boolean dark = isDark(base);
                float radius = rect.height() / 2f;
                underlay(canvas);
                shadow(canvas, rect, radius);
                int surface = materialPair(dark)[0];
                fill.setColor((surface & 0x00ffffff) | (scaledAlpha(Color.alpha(surface), opacityScale()) << 24));
                canvas.drawRoundRect(rect, radius, radius, fill);
                drawCapsule(canvas, rect, Math.max(0f, radius - dp(HIGHLIGHT_INSET_DP)), 1f);
            }

            /** The Material look's two colors for the shade the bar is in, read again only when the shade changes. */
            private int[] materialPair(boolean dark) {
                int[] pair = materialColors;
                if (pair == null || materialDark != dark) {
                    pair = GlassTabBar.materialColors(bar.getContext(), dark);
                    materialColors = pair;
                    materialDark = dark;
                }
                return pair;
            }

            /**
             * What shows round the pill: over Instagram's bar, the reel blurred while Blur the bars around
             * a reel has one ({@link #strip}, #258) or else the bar's own colour with a reel's ambient light
             * over it ({@link #glow}, #487), and nothing round a floating pill.
             */
            private void underlay(@NonNull Canvas canvas) {
                // The content stops above the bar, so something has to fill round the pill. A floating
                // pill has the screens running on behind it, all but Reels, which stop above its slot.
                if (!floating && !strip.paint(canvas, 0, 0, bar.getWidth(), bar.getHeight())) {
                    fill.setColor(base);
                    canvas.drawRect(0, 0, bar.getWidth(), bar.getHeight(), fill);
                    glow.paint(canvas, bar);
                }
            }

            /** The soft shadow light glass gets round [shape], whose corners are [radius]. */
            private void shadow(@NonNull Canvas canvas, RectF shape, float radius) {
                for (int i = 6; i >= 1; i--) {
                    float spread = i * density * 0.8f;
                    fill.setColor(0x06000000);
                    capsule.set(shape.left - spread, shape.top - spread / 3f + density,
                            shape.right + spread, shape.bottom + spread);
                    canvas.drawRoundRect(capsule, radius + spread, radius + spread, fill);
                }
            }

            /** Makes the sheen's gradient again when the pill's height, the glass's shade or Tint intensity changed (#875). */
            private void keepSheen(boolean dark) {
                float scale = opacityScale();
                if (sheenTop != rect.top || sheenBottom != rect.bottom || sheenDark != dark || sheenScale != scale) {
                    sheenTop = rect.top;
                    sheenBottom = rect.bottom;
                    sheenDark = dark;
                    sheenScale = scale;
                    sheen.setShader(new LinearGradient(0, rect.top, 0, rect.bottom,
                            sheenTop(dark, scale), 0x00ffffff, Shader.TileMode.CLAMP));
                }
            }

            /**
             * The lighter capsule behind the selected tab, kept inside [within] with corners of [corner] and drawn
             * at [share] of its strength. When the tab changes it slides to the new one over {@link #SLIDE_MS},
             * eased out, timed by the frame clock rather than by counting frames, so a dropped frame doesn't make
             * it jump and it takes as long at 120 Hz as at 60. The liquid look's bubble springs there instead, over
             * {@link #SPRING_MS}, a little past the tab and back, and never out of the pill. Below full strength,
             * on the way to the liquid look's compact row, it stays on the tab as the tab moves.
             */
            private void drawCapsule(Canvas canvas, RectF within, float corner, float share) {
                View selected = selectedTab();
                if (selected == null) return;
                float grow = dp(HIGHLIGHT_GROW_DP);
                float inset = dp(HIGHLIGHT_INSET_DP);
                // With the liquid look, round the tab's icon, which it puts in its slot's middle even where Instagram
                // laid it out to one side of its tab (#997). Most tabs have it in their middle, and this is 0.
                float toIcon = liquidNow() ? iconMiddleIn(selected, iconIds(bar.getContext())) - selected.getWidth() / 2f : 0f;
                float shown = selected.getTranslationX() + toIcon;
                float targetLeft = Math.max(within.left + inset, selected.getLeft() + shown - grow);
                float targetRight = Math.min(within.right - inset, selected.getRight() + shown + grow);
                long now = AnimationUtils.currentAnimationTimeMillis();
                if (!Float.isNaN(dragX)) {
                    // A finger slides it (#136): it sits on the finger, as wide as the selected tab's, and
                    // ticks for each tab it crosses. Once the finger lifts it slides from here to the tab.
                    float width = targetRight - targetLeft;
                    fromLeft = nowLeft = toLeft = followLeft(dragX, width, rect.left + inset, rect.right - inset);
                    fromRight = nowRight = toRight = toLeft + width;
                    slideStart = now - SPRING_MS;
                    tickedThisSlide = false;
                    bubbleNow = bubbleFrom = 1f + BUBBLE_SWELL;
                } else if (Float.isNaN(fromLeft) || share < 1f) {
                    fromLeft = nowLeft = toLeft = targetLeft;
                    fromRight = nowRight = toRight = targetRight;
                    slideStart = now - SPRING_MS;
                    bubbleNow = bubbleFrom = 1f;
                } else if (Math.abs(targetLeft - toLeft) > 0.5f || Math.abs(targetRight - toRight) > 0.5f) {
                    tickedThisSlide = false;
                    fromLeft = nowLeft;
                    fromRight = nowRight;
                    toLeft = targetLeft;
                    toRight = targetRight;
                    slideStart = slideStartAt(now);
                    bubbleFrom = bubbleNow;
                }
                boolean bubble = liquidNow() && share > 0f;
                long elapsed = now - slideStart;
                float progress = bubble ? springProgress(elapsed) : slideProgress(elapsed);
                if (Float.isNaN(dragX)) bubbleNow = bubble ? bubbleScale(elapsed, bubbleFrom) : 1f;
                else if (!bubble) bubbleNow = bubbleFrom = 1f;
                nowLeft = fromLeft + (toLeft - fromLeft) * progress;
                nowRight = fromRight + (toRight - fromRight) * progress;
                // Stretch between tabs (#912): the edge on the way leads and the other lags, so the bubble draws out.
                float stretch = bubble && Float.isNaN(dragX) && stretches() ? stretchShare(progress) : 0f;
                if (stretch > 0f) {
                    boolean rightward = toLeft > fromLeft;
                    nowLeft += (toLeft - fromLeft) * (rightward ? -stretch : stretch);
                    nowRight += (toRight - fromRight) * (rightward ? stretch : -stretch);
                }
                if (progress > 1f) {
                    // Past the tab, on the spring's way back: the bubble squashes against the pill's end rather than leave it.
                    capsule.set(Math.max(nowLeft, within.left + inset), within.top + inset,
                            Math.min(nowRight, within.right - inset), within.bottom - inset);
                } else {
                    capsule.set(nowLeft, within.top + inset, nowRight, within.bottom - inset);
                }
                if (stretch > 0f) capsule.inset(0f, capsule.height() * STRETCH_THIN * (stretch / STRETCH_SHARE) / 2f);
                tick((nowLeft + nowRight) / 2f);
                // A finger held on the bubble, or sliding it, grows it into a stronger lens (#705).
                boolean underFinger = bubble && !Float.isNaN(holdX)
                        && (!Float.isNaN(dragX) || (holdX >= nowLeft && holdX <= nowRight));
                holdNow = holdAt(now, underFinger);
                // A tap's slide to another tab grows it into the same lens on the way and eases it back as it lands (#912).
                lensNow = holdLens && bubble && Float.isNaN(dragX) ? Math.max(holdNow, tapLens(elapsed)) : holdNow;
                int color = material ? materialPair(isDark(base))[1] : highlight(glassDrawn);
                if (share < 1f) color = (color & 0x00ffffff) | (scaledAlpha(Color.alpha(color), Math.max(0f, share)) << 24);
                fill.setColor(color);
                float size = bubbleNow * holdScale(lensNow);
                if (bubble && size != 1f) {
                    float swell = (size - 1f) / 2f;
                    capsule.inset(-capsule.width() * swell, -capsule.height() * swell);
                    corner *= size;
                }
                if (bubble) paintLens(canvas, corner, lensNow);
                fill.setColor(color);
                if (share > 0f) canvas.drawRoundRect(capsule, corner, corner, fill);
                if (bubble) paintBubble(canvas, corner, share);
                if (elapsed < (bubble ? SPRING_MS : SLIDE_MS) || (held ? holdNow < 1f : holdNow > 0f)) invalidateSelf();
            }

            /**
             * How far the bubble has grown under a finger at [now], 0 to 1, after noting whether a finger is
             * [on] it: it grows over {@link #HOLD_GROW_MS} once one is and eases back once it isn't, carrying
             * on from where it was, at once when the phone's animations are off (#705).
             */
            private float holdAt(long now, boolean on) {
                if (on != held) {
                    heldFrom = holdAmount(now - heldSince, heldFrom, held);
                    held = on;
                    heldSince = animationsOn() ? now : now - HOLD_GROW_MS;
                }
                return holdAmount(now - heldSince, heldFrom, held);
            }

            /**
             * The lens under the bubble (#289): the blurred backdrop magnified a little, on Android 13 and newer and
             * only where the pill is blurred. The pill's tint goes back over it so the bubble reads as part of the pill.
             * [hold] is how far a held finger has grown it, which bends it harder (#705).
             */
            private void paintLens(Canvas canvas, float corner, float hold) {
                if (!blurShown || !GlassLens.supported()) return;
                GlassLens made = lens;
                if (made == null) {
                    made = new GlassLens();
                    lens = made;
                }
                made.boost = lensBoost(hold);
                if (made.paint(canvas, node, nodeLeft, nodeTop, DOWNSAMPLE, bar.getWidth(), bar.getHeight(), capsule, corner)) {
                    fill.setColor(glassFill(glassDrawn, amoledDrawn, true, opacityScale()));
                    canvas.drawRoundRect(capsule, corner, corner, fill);
                }
            }

            /**
             * Bend light at the edges (#369): on Android 13 and newer, over the blurred backdrop already in the
             * pill, the band at the rim of the pill, and of Search's circle when it stands [apart], mirrored the
             * way the edge of glass bends what's behind it. The pill's tint goes over it with the rest.
             */
            private void paintRims(Canvas canvas, boolean apart) {
                if (!GlassLens.supported()) return;
                paintRim(canvas, shrunk, shrunk.height() / 2f);
                if (!apart) return;
                GlassLens searchRim = circleRim;
                if (searchRim == null) {
                    searchRim = new GlassLens(true);
                    circleRim = searchRim;
                }
                searchRim.paint(canvas, node, nodeLeft, nodeTop, DOWNSAMPLE, bar.getWidth(), bar.getHeight(), circle,
                        circle.height() / 2f);
            }

            /** The pill's rim over [box] with [corner] corners, the liquid pill's or the standard one's (#391). */
            private void paintRim(Canvas canvas, RectF box, float corner) {
                if (!GlassLens.supported()) return;
                GlassLens pillRim = rimLens;
                if (pillRim == null) {
                    pillRim = new GlassLens(true);
                    rimLens = pillRim;
                }
                pillRim.paint(canvas, node, nodeLeft, nodeTop, DOWNSAMPLE, bar.getWidth(), bar.getHeight(), box, corner);
            }

            /**
             * The raised look of the liquid look's bubble (#289): light at its top edge fading down inside it, and a
             * brighter rim, bright at the top and faint at the bottom, drawn at [share] of their strength. Light and
             * dark glass each get the shades that read on them.
             */
            private void paintBubble(Canvas canvas, float corner, float share) {
                boolean dark = isDark(glassDrawn);
                int shade = dark ? 1 : 2;
                if (bubbleShade != shade) {
                    bubbleShade = shade;
                    bubbleSheen.setShader(new LinearGradient(0, 0, 0, 1,
                            dark ? 0x40ffffff : 0x8cffffff, 0x00ffffff, Shader.TileMode.CLAMP));
                    bubbleRim.setStyle(Paint.Style.STROKE);
                    bubbleRim.setShader(new LinearGradient(0, 0, 0, 1,
                            dark ? 0xb0ffffff : 0xf0ffffff, dark ? 0x28ffffff : 0x66ffffff, Shader.TileMode.CLAMP));
                }
                bubbleMatrix.setScale(1f, Math.max(1f, capsule.height()));
                bubbleMatrix.postTranslate(0f, capsule.top);
                bubbleSheen.getShader().setLocalMatrix(bubbleMatrix);
                bubbleRim.getShader().setLocalMatrix(bubbleMatrix);
                int alpha = scaledAlpha(255, Math.max(0f, Math.min(1f, share)));
                bubbleSheen.setAlpha(alpha);
                bubbleRim.setAlpha(alpha);
                canvas.drawRoundRect(capsule, corner, corner, bubbleSheen);
                // Hide the pill's outline takes the bubble's rim off with the pill's (#875).
                if (!outlined()) return;
                float stroke = Math.max(1f, density * 1.25f);
                bubbleRim.setStrokeWidth(stroke);
                float half = stroke / 2f;
                capsule.inset(half, half);
                canvas.drawRoundRect(capsule, Math.max(0f, corner - half), Math.max(0f, corner - half), bubbleRim);
                capsule.inset(-half, -half);
            }

            /**
             * A light tick, and the click when Tap sound on the tab bar is on (#640), each time the capsule's middle
             * moves over a different tab, wherever the tab was moved to.
             */
            private void tick(float middle) {
                int over = -1;
                for (int i = 0; i < bar.getChildCount(); i++) {
                    View child = bar.getChildAt(i);
                    float shift = child.getTranslationX();
                    if (child.getVisibility() == View.VISIBLE
                            && middle >= child.getLeft() + shift && middle < child.getRight() + shift) {
                        over = i;
                        break;
                    }
                }
                if (over < 0 || over == tickedTab) return;
                boolean first = tickedTab < 0;
                tickedTab = over;
                if (first || tickedThisSlide) return;
                boolean sound = Settings.GLASS_TAB_BAR_TAP_SOUND.get();
                if (!haptics && !sound) return;
                tickedThisSlide = true;
                if (haptics) Haptics.tick(bar, hapticStyle, Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH.get());
                if (sound) TapSound.click(bar, Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME.get());
            }

            /** Draws the backdrop node recorded for this frame into the pill, and says whether it did. */
            private boolean drawBackdrop(Canvas canvas) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !canvas.isHardwareAccelerated()) return false;
                if (node == null || !recorded) recordBackdrop();
                RenderNode backdrop = node;
                if (backdrop == null || !recorded) return false;
                canvas.save();
                canvas.translate(nodeLeft, nodeTop);
                canvas.scale(DOWNSAMPLE, DOWNSAMPLE);
                canvas.drawRenderNode(backdrop);
                canvas.restore();
                return true;
            }

            private long lastRecorded;
            private boolean catchUpPending;
            /** A real frame permits at most three automatic captures, including one after a rest. */
            private int catchUpsLeft = BLUR_TRIES;
            private final Runnable catchUp;
            /** How many frames have asked for a recording, and how many had when the waiting catch-up was arranged. */
            private int framesSeen;
            private int framesAtCatchUp;

            private void catchUp() {
                catchUpPending = false;
                if (!bar.isAttachedToWindow() || HushgramPause.isPaused() || catchUpsLeft <= 0) return;
                if (tries.resting(SystemClock.uptimeMillis())) {
                    retrySoon();
                    return;
                }
                if (framesSeen != framesAtCatchUp) {
                    // The screen is still drawing, and its frames record the glass when it's due. Recording here
                    // and asking for a frame of its own added a frame between theirs, a third more on Reels (#672).
                    // This waits until they stop, and then the last one is caught up.
                    arrangeCatchUp(RECORD_EVERY_MS + 4);
                    return;
                }
                catchUpsLeft--;
                recordBackdrop();
                // A permanent failure must not request frames that renew its own retry budget.
                if (recorded) bar.invalidate();
            }

            private void arrangeCatchUp(long delay) {
                catchUpPending = true;
                framesAtCatchUp = framesSeen;
                bar.postDelayed(catchUp, delay);
            }

            /** One bounded recovery chain, with a single wake at the end of any failure rest. */
            void retrySoon() {
                if (catchUpPending || catchUpsLeft <= 0 || !bar.isAttachedToWindow() || HushgramPause.isPaused()) return;
                arrangeCatchUp(Math.max(RECORD_EVERY_MS, tries.waitLeft(SystemClock.uptimeMillis())));
            }

            /** Drops a catch-up still waiting, so the next frame can arrange a new one. */
            void cancelCatchUp() {
                bar.removeCallbacks(catchUp);
                catchUpPending = false;
            }

            /** Drops a waiting catch-up and lets go of the recorded backdrop and the views it left out. */
            void discard() {
                cancelCatchUp();
                catchUpsLeft = 0;
                RenderNode backdrop = node;
                node = null;
                recorded = false;
                if (backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) backdrop.discardDisplayList();
                if (lens != null) lens.discard();
                if (rimLens != null) rimLens.discard();
                if (circleRim != null) circleRim.discard();
                leftOut.clear();
                surfaces.clear();
                skipped.clear();
                frames.clear();
                reelFrames.clear();
                hadSurfaces = false;
                videoCopied = false;
            }

            /** Copies of the frames playing in the SurfaceViews under the bar, drawn in their places (#144). */
            private final SurfaceFrames frames = new SurfaceFrames(DOWNSAMPLE);
            /** Copies of the reels playing behind a floating pill, drawn where the viewers were left out (#583). */
            private final ReelFrames reelFrames = new ReelFrames();
            /** Where the last recording's strip started and how tall it was, in the bar's parent, and its blur's reach. */
            private float stripTop;
            private float stripTall;
            private float stripPad;
            /** Whether a frame has been copied since a SurfaceView last came under the bar, for the report's count. */
            private boolean videoCopied;
            private final Runnable frameLanded = () -> {
                if (!videoCopied) {
                    videoCopied = true;
                    HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_VIDEO_COPIED);
                }
                // A SurfaceView's new frames don't redraw a view, so the landed copy asks for the frame that records it.
                if (bar.isAttachedToWindow()) bar.invalidate();
            };

            /**
             * Asks for a fresh copy of each SurfaceView's frame in [parent] that crosses the strip the glass shows,
             * from [top] and [tall] high, leaving out those inside a Reels viewer the glass doesn't draw (#222) and those
             * blurred in their own view from Android 17 ({@link #frameOf}, #1209).
             */
            private void askFrames(ViewGroup parent, float top, float tall) {
                long now = SystemClock.uptimeMillis();
                Rect place = new Rect();
                for (View view : leftOut) {
                    if (!(view instanceof android.view.SurfaceView) || insideSkipped(view) || reelBlur.blurs(view)) continue;
                    place.set(0, 0, view.getWidth(), view.getHeight());
                    try {
                        parent.offsetDescendantRectToMyCoords(view, place);
                    } catch (IllegalArgumentException gone) {
                        continue;
                    }
                    if (place.bottom <= top || place.top >= top + tall) continue;
                    frames.ask((android.view.SurfaceView) view, now, frameLanded);
                }
            }

            /**
             * The copy of [view]'s frame to draw in its place ({@link SurfaceFrames}), or null to leave it clear: always for
             * a video blurred in its own view from Android 17, which shows through there live (#1209).
             */
            @Nullable
            android.graphics.Bitmap frameOf(View view) {
                return reelBlur.blurs(view) ? null : frames.frameOf(view);
            }

            private boolean insideSkipped(View view) {
                for (View viewer : skipped) {
                    if (viewer instanceof ViewGroup && under(view, (ViewGroup) viewer)) return true;
                }
                return false;
            }

            /** Records the backdrop if it's been long enough and this frame isn't late, or arranges to once it can. */
            void recordIfDue() {
                catchUpsLeft = BLUR_TRIES;
                framesSeen++;
                long now = SystemClock.uptimeMillis();
                long since = now - lastRecorded;
                // The animation clock holds the frame's start while it lays out and draws, so this is how far in we are.
                long inFrame = now - AnimationUtils.currentAnimationTimeMillis();
                if (shouldRecord(recorded, since, inFrame) || surfaceAppeared()) {
                    lastRecorded = now;
                    // This frame catches the glass up, so a catch-up still waiting would only record it again a
                    // few milliseconds later and draw a frame of its own for it (#672).
                    cancelCatchUp();
                    recordBackdrop();
                    copyReels(now);
                } else if (!catchUpPending) {
                    arrangeCatchUp(Math.max(RECORD_EVERY_MS - since, 0) + 4);
                }
            }

            /**
             * Copies the reel behind a floating pill for the next recording ({@link ReelFrames}). A playing
             * reel draws a frame of its own every time, so this runs off those and never asks for one. It's
             * not done while drawing, which a TextureView's copy doesn't allow. Only a reel behind the pill
             * itself is copied: one that only reaches the blur's edge above it, as Reels does with Run Reels
             * behind off, cost a copy eight times a second for a few blurred rows (#672).
             */
            private void copyReels(long now) {
                if (!floating || !recorded || skipped.isEmpty() || !(bar.getParent() instanceof ViewGroup)) return;
                ViewGroup parent = (ViewGroup) bar.getParent();
                float top = stripTop + stripPad;
                float tall = Math.max(0f, stripTall - 2 * stripPad);
                for (View viewer : skipped) reelFrames.copy(viewer, parent, top, tall, now);
            }

            /** Each SurfaceView under the bar, and the views down to it, that the last recording left out. */
            private final java.util.Set<View> leftOut = new java.util.HashSet<>();
            private final java.util.Set<View> surfaces = new java.util.HashSet<>();
            /** The Reels viewers the last recording left out ({@link #leaveOut}). */
            private final java.util.Set<View> skipped = new java.util.HashSet<>();
            /** Whether the last recording had a SurfaceView to leave out. */
            private boolean hadSurfaces;

            void recordIfSurfaceAppeared() {
                if (!surfaceAppeared()) return;
                catchUpsLeft = BLUR_TRIES;
                lastRecorded = SystemClock.uptimeMillis();
                recordBackdrop();
            }

            /**
             * Whether a SurfaceView under the bar isn't one the last recording left out, such as a feed video
             * started with a tap. The recording draws the views under the bar as they are when the frame draws,
             * so it would draw that video too: it has to be recorded again in this frame, not when it's due.
             */
            private boolean surfaceAppeared() {
                if (!recorded || !(bar.getParent() instanceof ViewGroup)) return false;
                ViewGroup parent = (ViewGroup) bar.getParent();
                int barIndex = parent.indexOfChild(bar);
                if (barIndex <= 0) return false;
                surfacePaths(parent, barIndex, surfaces);
                return !leftOut.containsAll(surfaces);
            }

            /**
             * Records what's under the bar into this drawable's own render node, to be blurred into the pill.
             *
             * <p>The screen isn't copied: the views drawn under the bar (in 450 the tab pager, beside an empty
             * content container) are recorded once more into the node, which keeps a reference to each of
             * them, the way a transition draws a view in a second place. The blur and the colour run on that
             * node on the GPU, at a quarter of the size, and nothing is read back. It's called as each frame
             * is about to draw, so it moves with what's under it, and because it records a render node and
             * not a view, it never asks for a frame of its own. A floating pill shows what's right behind it,
             * since the screens run on under it (#262). A docked bar shows the strip of screen just above it,
             * upside down, as if the glass reflected it: Instagram's screens stop above that bar, so the strip
             * has what you're looking at ({@link #backdropSource}).
             */
            void recordBackdrop() {
                if (drawingBackdrop || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
                if (!bar.isAttachedToWindow() || HushgramPause.isPaused()) {
                    cancelCatchUp();
                    return;
                }
                if (tries.resting(SystemClock.uptimeMillis())) {
                    // A frame drops the catch-up it finds before it records, so the wake at the end of the rest
                    // is arranged again here, and a still screen still gets its blur back.
                    retrySoon();
                    return;
                }
                if (!(bar.getParent() instanceof ViewGroup) || !pillBounds(area)) return;
                ViewGroup parent = (ViewGroup) bar.getParent();
                int barIndex = parent.indexOfChild(bar);
                if (barIndex <= 0) return;
                Trace.beginSection("hushgram:recordBackdrop");
                drawingBackdrop = true;
                try {
                    float scale = 1f / DOWNSAMPLE;
                    // The blur slider is read each recording, so a move shows on the next frame (#391).
                    int blurDp = Settings.GLASS_TAB_BAR_BLUR_RADIUS.get();
                    float pad = GlassBlur.radiusPx(blurDp, density);
                    float radius = cornerPx(corners, false, area.height(), density);
                    float wide = area.width() + 2 * pad;
                    float tall = area.height() + 2 * pad;
                    int width = Math.max(1, (int) Math.ceil(wide * scale));
                    int height = Math.max(1, (int) Math.ceil(tall * scale));
                    RenderNode backdrop = node;
                    if (backdrop == null) {
                        backdrop = new RenderNode("hushgram-glass");
                        backdrop.setClipToOutline(true);
                        node = backdrop;
                        nodeBlurDp = -1;
                    }
                    int saturationPercent = Settings.GLASS_TAB_BAR_SATURATION.get();
                    boolean newBlur = blurDp != nodeBlurDp || saturationPercent != nodeSaturation;
                    if (newBlur) {
                        float blur = GlassBlur.effectRadius(blurDp, density, scale);
                        ColorMatrix saturate = new ColorMatrix();
                        saturate.setSaturation(saturation(saturationPercent));
                        nodeSaturation = saturationPercent;
                        ColorFilter colour = new ColorMatrixColorFilter(saturate);
                        backdrop.setRenderEffect(RenderEffect.createChainEffect(
                                RenderEffect.createColorFilterEffect(colour),
                                RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)));
                        nodeBlurDp = blurDp;
                    }
                    // The outline sits the blur's reach inside the node, so a new radius moves it too.
                    if (newBlur || width != nodeWidth || height != nodeHeight) {
                        backdrop.setPosition(0, 0, width, height);
                        Outline outline = new Outline();
                        float inner = pad * scale;
                        outline.setRoundRect(Math.round(inner), Math.round(inner), Math.round(width - inner),
                                Math.round(height - inner), radius * scale);
                        backdrop.setOutline(outline);
                        nodeWidth = width;
                        nodeHeight = height;
                    }
                    nodeLeft = area.left - pad;
                    nodeTop = area.top - pad;

                    float x0 = bar.getLeft() + area.left - pad;
                    float top = backdropSource(source, floating, scale, x0, bar.getTop(), bar.getY() + area.top, pad, tall);
                    Canvas recording = backdrop.beginRecording(width, height);
                    boolean found;
                    Throwable leftOutDraw;
                    try {
                        recording.concat(source);
                        recording.clipRect(x0, top, x0 + wide, top + tall);
                        found = surfacePaths(parent, barIndex, leftOut);
                        if (found && !hadSurfaces) HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_VIDEO_LEFT_OUT);
                        hadSurfaces = found;
                        // A Reels viewer stops above a floating pill and is left out, so the glass never
                        // draws the reel's video a second time (#222).
                        skipped.clear();
                        for (View viewer : viewers) {
                            if (viewer != null) leaveOut(viewer, parent, leftOut, skipped);
                        }
                        frames.keepOnly(leftOut);
                        reelFrames.keepOnly(skipped);
                        stripTop = top;
                        stripTall = tall;
                        stripPad = pad;
                        leftOutDraw = drawUnderBar(recording, base, parent, barIndex, top, tall, leftOut, skipped,
                                this::frameOf, reelFrames);
                    } finally {
                        backdrop.endRecording();
                    }
                    recorded = true;
                    tries.worked();
                    if (leftOutDraw != null) HookStatus.threw(FamilyNames.GLASS_TAB_BAR, "blur view", leftOutDraw);
                    // A landed video copy requests a frame, so only successful recordings may ask for one.
                    if (found) askFrames(parent, top, tall);
                    else videoCopied = false;
                    report("backdrop recorded under " + barIndex + " views: pill " + Math.round(area.width()) + "x"
                            + Math.round(area.height()) + " as " + width + "x" + height);
                } catch (Throwable failure) {
                    // A recording cut short isn't shown: the pill draws its tint, or this frame tries again.
                    recorded = false;
                    blurFailed("blur", failure);
                } finally {
                    drawingBackdrop = false;
                    Trace.endSection();
                }
            }

            private void report(String what) {
                if (reported) return;
                reported = true;
                diagnose(what, null);
            }

            @Override public void setAlpha(int alpha) { }
            @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { }
            @Override public int getOpacity() {
                return PixelFormat.TRANSLUCENT;
            }
        }
    }

    /**
     * How a glass bar's blur recordings have gone lately (#262). A recording that throws, such as one
     * drawing a view Instagram is recycling as a list scrolls, leaves the pill on its plain tint only
     * until the next one works. After {@link #BLUR_TRIES} in a row the blur rests on the tint for
     * {@link #BLUR_REST_MS}, so a view that throws every time it's drawn doesn't cost a failure each
     * frame, and then tries again. Before, one failure turned the blur off for as long as the bar lived.
     * Main thread.
     */
    public static final class BlurTries {
        private int failedInARow;
        private long restUntil = Long.MIN_VALUE;

        /** Whether the blur rests at [now], drawing the plain tint and recording nothing. */
        public boolean resting(long now) {
            return now < restUntil;
        }

        long waitLeft(long now) {
            return resting(now) ? restUntil - now : 0;
        }

        /** A recording failed at [now]. Says whether that was one too many in a row and the blur rests. */
        public boolean failed(long now) {
            if (++failedInARow < BLUR_TRIES) return false;
            failedInARow = 0;
            restUntil = now + BLUR_REST_MS;
            return true;
        }

        /** A recording worked, so the count of failures starts over. */
        public void worked() {
            failedInARow = 0;
        }
    }

    /**
     * Whether the glass records its backdrop in this frame: always the first time; otherwise once
     * {@link #RECORD_EVERY_MS} have passed since the last recording, unless the frame is already
     * {@link #LATE_FRAME_MS} into its work, which only waits as long as {@link #MAX_STALE_MS}.
     */
    static boolean shouldRecord(boolean recordedBefore, long sinceLastMs, long inFrameMs) {
        if (!recordedBefore) return true;
        if (sinceLastMs < RECORD_EVERY_MS) return false;
        return inFrameMs <= LATE_FRAME_MS || sinceLastMs >= MAX_STALE_MS;
    }

    /**
     * How far the capsule has got through a slide that started [elapsed] ms ago: eased out, so it starts
     * quick and settles, and 1 once {@link #SLIDE_MS} has passed.
     */
    static float slideProgress(long elapsed) {
        if (elapsed >= SLIDE_MS) return 1f;
        if (elapsed <= 0) return 0f;
        float t = elapsed / (float) SLIDE_MS;
        float rest = 1f - t;
        return 1f - rest * rest * rest;
    }

    /**
     * How far the liquid look's bubble has got through a spring that started [elapsed] ms ago (#289): a damped
     * spring's way from 0 to 1, going a little over 1 and coming back, and exactly 1 once {@link #SPRING_MS}
     * has passed, by when it's close enough that the last step doesn't show.
     */
    static float springProgress(long elapsed) {
        if (elapsed >= SPRING_MS) return 1f;
        if (elapsed <= 0) return 0f;
        double t = elapsed / 1000d;
        double fade = SPRING_DAMPING * SPRING_SPEED;
        double swing = SPRING_SPEED * Math.sqrt(1d - SPRING_DAMPING * SPRING_DAMPING);
        return (float) (1d - Math.exp(-fade * t) * (Math.cos(swing * t) + fade / swing * Math.sin(swing * t)));
    }

    /** How much larger the liquid look's bubble is while it moves between tabs, and under a finger (#289). */
    static final float BUBBLE_SWELL = 0.08f;

    /**
     * The size of the liquid look's bubble [elapsed] ms into a slide that began at size [from]: it swells to
     * {@link #BUBBLE_SWELL} over 1 mid-slide, eases back to 1 as it settles, and carries on from [from] when
     * it was already bigger, such as a finger letting go of it. 1 once the slide is over, or with none.
     */
    static float bubbleScale(long elapsed, float from) {
        if (elapsed >= SLIDE_MS) return 1f;
        float t = Math.max(0f, elapsed) / (float) SLIDE_MS;
        float swell = 1f + BUBBLE_SWELL * (float) Math.sin(Math.PI * t);
        float carried = 1f + Math.max(0f, from - 1f) * (1f - t);
        return Math.max(swell, carried);
    }

    /** How much more the liquid look's bubble grows under a finger held all the way, with Glass lens under your finger (#705). */
    static final float HOLD_SWELL = 0.12f;

    /** How long the bubble takes to grow under a finger, and to ease back once it lets go (#705). */
    static final long HOLD_GROW_MS = 180;

    /**
     * How far the bubble has grown under a finger [elapsed] ms after it was put down, when [on], or lifted,
     * when not, starting [from] the amount it had then: 0 is the bubble at rest and 1 fully grown. It eases
     * out over {@link #HOLD_GROW_MS} either way (#705).
     */
    static float holdAmount(long elapsed, float from, boolean on) {
        float start = Math.max(0f, Math.min(1f, from));
        float t = Math.max(0f, Math.min(1f, elapsed / (float) HOLD_GROW_MS));
        float eased = 1f - (1f - t) * (1f - t);
        float target = on ? 1f : 0f;
        return start + (target - start) * eased;
    }

    /**
     * How far a slide to another tab grows the bubble into the lens [elapsed] ms in, with Glass lens under your
     * finger (#912): 0 to 1 and back over {@link #SLIDE_MS}, the way a finger's hold grows it, so a tap's move
     * reads as glass passing over the tabs. 0 once the slide is over, and before it starts.
     */
    static float tapLens(long elapsed) {
        if (elapsed <= 0 || elapsed >= SLIDE_MS) return 0f;
        return (float) Math.sin(Math.PI * elapsed / (double) SLIDE_MS);
    }

    /** The bubble's size for [hold], how far it has grown under a finger: 1 at rest, 1 plus {@link #HOLD_SWELL} fully grown. */
    static float holdScale(float hold) {
        return 1f + HOLD_SWELL * Math.max(0f, Math.min(1f, hold));
    }

    /** What the bubble lens's bend is multiplied by for [hold]: 1 at rest, 1 plus {@link GlassLens#HOLD_BEND} fully grown. */
    static float lensBoost(float hold) {
        return 1f + GlassLens.HOLD_BEND * Math.max(0f, Math.min(1f, hold));
    }

    /**
     * Where the capsule's left edge goes while a finger slides it (#136): [width] wide, centered on
     * [finger], and kept between [min] and [max]. With no room to move it stays at [min].
     */
    static float followLeft(float finger, float width, float min, float max) {
        if (max - min <= width) return min;
        return Math.max(min, Math.min(max - width, finger - width / 2f));
    }

    /**
     * When a slide that begins now counts as having started: now, or {@link #SPRING_MS} ago when the
     * phone's animations are off (Remove animations under accessibility, or an animator scale of 0),
     * so the capsule lands on the new tab in one frame instead of sliding there.
     */
    static long slideStartAt(long now) {
        return animationsOn() ? now : now - SPRING_MS;
    }

    @Nullable static Boolean animationsOnForTests;

    static boolean animationsOn() {
        Boolean forTests = animationsOnForTests;
        return forTests != null ? forTests : ValueAnimator.areAnimatorsEnabled();
    }

    /**
     * The tick when the capsule passes a tab, in the {@link HapticStyle} chosen.
     *
     * <p>{@link HapticStyle#SHORT} is a single pulse of the motor's own, {@link #SHORT_MS} long at
     * {@link #SHORT_AMPLITUDE} of 255: an iPhone's tick comes and goes in one quick tap, and a motor rings on
     * after a gentler signal of the same length, so the pulse is kept short rather than weak. A phone whose
     * motor can't be driven at a chosen strength plays the light tick instead. {@link HapticStyle#SYSTEM} plays the
     * phone's own click effect, which a maker tunes to the motor: crisper and stronger than the selection haptic
     * of a view, which the phone may soften to an ordinary buzz. {@link HapticStyle#SOFT} is the tick
     * primitive at {@link #SOFT_SCALE} of its strength and {@link HapticStyle#FULL} at all of it, or the built-in
     * tick on a phone that can't play primitives.
     *
     * <p>They play on a thread of their own, with the touch usage on Android 13 and newer, so they follow
     * the phone's touch feedback setting and never hold up a frame; a call to the system on the UI thread can take
     * a few milliseconds. Older Android uses the view's own haptics for the light and full ticks. Ticks closer
     * together than {@link #MIN_TICK_GAP_MS} are dropped.
     *
     * <p>Haptic strength (#640) moves each style off its own tick, as {@link #plan} works out: lighter is the
     * built-in tick, a weaker pulse or a smaller primitive, and stronger is the built-in heavy click, a harder
     * and then longer pulse, or the click primitive. A motor that runs at only one strength can only be made
     * stronger by running it longer, so above 100% it plays a pulse of {@link #PULSE_MS} times the strength
     * squared. Past {@link #STRONG_FROM} every style plays that pulse at full strength (#689).
     */
    static final class Haptics {
        /** How much of the phone's tick primitive the light tick plays. */
        static final float SOFT_SCALE = 0.45f;
        /** The short pulse: how long, and how hard of 255. */
        static final int SHORT_MS = 4;
        static final int SHORT_AMPLITUDE = 170;
        /**
         * At 100% strength, how long the pulse is on a motor that runs at only one strength. Above 100% it grows
         * with the square of the strength, to 60 ms at 200%, long enough for a coin motor to be clearly felt.
         */
        static final int PULSE_MS = 15;
        /** Past this strength every style plays the growing full-strength pulse, whatever the motor. */
        static final int STRONG_FROM = 150;
        static final long MIN_TICK_GAP_MS = 35;
        private static final int TICK_PRIMITIVE = 1;
        private static final int CLICK_PRIMITIVE = 2;

        private static Handler handler;
        private static long lastTick;
        private static int primitives = -1;

        private Haptics() {
        }

        /** Whether a tick at [now] is far enough after the one at [last] to play. */
        static boolean farEnough(long now, long last) {
            return now - last >= MIN_TICK_GAP_MS;
        }

        /**
         * What one tick plays: a built-in effect, a pulse, or a primitive at a scale. Worked out apart from the
         * vibrator, so a test can read it.
         */
        static final class Plan {
            /** A built-in effect, or -1. */
            final int effect;
            /** A pulse's length and strength, read when there's no effect or primitive. */
            final int ms;
            final int amplitude;
            /** A primitive and its scale, or -1. */
            final int primitive;
            final float scale;

            private Plan(int effect, int ms, int amplitude, int primitive, float scale) {
                this.effect = effect;
                this.ms = ms;
                this.amplitude = amplitude;
                this.primitive = primitive;
                this.scale = scale;
            }

            static Plan effect(int id) {
                return new Plan(id, 0, 0, -1, 0f);
            }

            static Plan pulse(int ms, int amplitude) {
                return new Plan(-1, ms, amplitude, -1, 0f);
            }

            static Plan primitive(int id, float scale) {
                return new Plan(-1, 0, 0, id, scale);
            }

            android.os.VibrationEffect build() {
                if (primitive >= 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    return android.os.VibrationEffect.startComposition().addPrimitive(primitive, scale).compose();
                }
                if (effect >= 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    return android.os.VibrationEffect.createPredefined(effect);
                }
                return android.os.VibrationEffect.createOneShot(ms, amplitude);
            }
        }

        /**
         * The tick [style] plays at [percent] strength on Android [sdk], on a motor with or without
         * [amplitudeControl] that can or can't play the tick and click primitives. At 100% each style plays
         * the tick it always has.
         */
        static Plan plan(HapticStyle style, int percent, int sdk, boolean amplitudeControl,
                         boolean tickPrimitive, boolean clickPrimitive) {
            float strength = percent / 100f;
            // Past the built-in heavy click (#689): it played the same from 101% to 200%, and on some phones it's
            // barely felt, so the rest of the slider goes into a full-strength pulse that keeps growing.
            if (percent > 100 && (!amplitudeControl || percent > STRONG_FROM)) {
                return Plan.pulse(Math.round(PULSE_MS * strength * strength),
                        amplitudeControl ? 255 : android.os.VibrationEffect.DEFAULT_AMPLITUDE);
            }
            if (style == HapticStyle.SYSTEM && sdk >= Build.VERSION_CODES.Q) {
                return Plan.effect(percent < 100 ? android.os.VibrationEffect.EFFECT_TICK
                        : percent > 100 ? android.os.VibrationEffect.EFFECT_HEAVY_CLICK
                        : android.os.VibrationEffect.EFFECT_CLICK);
            }
            if (style == HapticStyle.SHORT && amplitudeControl) {
                // Past the motor's top strength, the rest goes into the length.
                float wanted = SHORT_AMPLITUDE * strength;
                return Plan.pulse(Math.max(SHORT_MS, Math.round(SHORT_MS * wanted / 255f)),
                        Math.max(1, Math.min(255, Math.round(wanted))));
            }
            if (sdk >= Build.VERSION_CODES.R && tickPrimitive) {
                float scale = (style == HapticStyle.FULL ? 1f : SOFT_SCALE) * strength;
                if (scale > 1f && clickPrimitive) {
                    return Plan.primitive(android.os.VibrationEffect.Composition.PRIMITIVE_CLICK, Math.min(1f, scale / 2f));
                }
                return Plan.primitive(android.os.VibrationEffect.Composition.PRIMITIVE_TICK, Math.min(1f, scale));
            }
            // Android 9 has no predefined effects, so a motor without amplitude control gets the short pulse.
            if (sdk >= Build.VERSION_CODES.Q) {
                return Plan.effect(percent > 100 ? android.os.VibrationEffect.EFFECT_HEAVY_CLICK
                        : android.os.VibrationEffect.EFFECT_TICK);
            }
            return Plan.pulse(SHORT_MS, android.os.VibrationEffect.DEFAULT_AMPLITUDE);
        }

        static void tick(View view, HapticStyle style, int percent) {
            try {
                long now = android.os.SystemClock.uptimeMillis();
                if (!farEnough(now, lastTick)) return;
                lastTick = now;
                if (style == HapticStyle.SYSTEM && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    return;
                }
                Context context = view.getContext().getApplicationContext();
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && style != HapticStyle.SHORT
                        && style != HapticStyle.SYSTEM) {
                    view.performHapticFeedback(style == HapticStyle.FULL ? HapticFeedbackConstants.CLOCK_TICK
                            : HapticFeedbackConstants.TEXT_HANDLE_MOVE);
                    return;
                }
                handler().post(() -> play(context, style, percent));
            } catch (Throwable failure) {
                diagnose("haptic failed", failure);
            }
        }

        private static void play(Context context, HapticStyle style, int percent) {
            try {
                android.os.Vibrator vibrator = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        ? context.getSystemService(android.os.VibratorManager.class).getDefaultVibrator()
                        : (android.os.Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
                if (vibrator == null || !vibrator.hasVibrator()) return;
                if (primitives < 0) {
                    primitives = Build.VERSION.SDK_INT < Build.VERSION_CODES.R ? 0
                            : (vibrator.areAllPrimitivesSupported(android.os.VibrationEffect.Composition.PRIMITIVE_TICK)
                                    ? TICK_PRIMITIVE : 0)
                            | (vibrator.areAllPrimitivesSupported(android.os.VibrationEffect.Composition.PRIMITIVE_CLICK)
                                    ? CLICK_PRIMITIVE : 0);
                }
                // Before Android 10 the system tick never gets here: tick() plays it through the view.
                android.os.VibrationEffect effect = plan(style, percent, Build.VERSION.SDK_INT,
                        vibrator.hasAmplitudeControl(), (primitives & TICK_PRIMITIVE) != 0,
                        (primitives & CLICK_PRIMITIVE) != 0).build();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    vibrator.vibrate(effect, android.os.VibrationAttributes.createForUsage(
                            android.os.VibrationAttributes.USAGE_TOUCH));
                } else {
                    vibrator.vibrate(effect);
                }
            } catch (Throwable failure) {
                diagnose("haptic failed", failure);
            }
        }

        private static synchronized Handler handler() {
            if (handler == null) {
                android.os.HandlerThread thread = new android.os.HandlerThread("hushgram-haptics");
                thread.start();
                handler = new Handler(thread.getLooper());
            }
            return handler;
        }
    }

    /**
     * The click when the capsule moves to another tab (#640): the phone's own key click at a volume of our
     * own, which plays whether the phone's touch sounds are on or not. It goes out on the system stream, so
     * the phone's system volume still applies and silent and vibrate mode keep it quiet. It plays on the
     * haptics thread, and clicks closer together than {@link Haptics#MIN_TICK_GAP_MS} are dropped.
     */
    static final class TapSound {
        private static long lastClick;

        private TapSound() {
        }

        /**
         * The click's volume at [percent] of the slider. The system takes a raw scalar, and an ear hears
         * loudness on a curve, so the slider's share is squared: 70% is about the phone's own click.
         */
        static float volumeOf(int percent) {
            float share = Math.max(0f, Math.min(1f, percent / 100f));
            return share * share;
        }

        static void click(View view, int percent) {
            try {
                long now = android.os.SystemClock.uptimeMillis();
                if (!Haptics.farEnough(now, lastClick)) return;
                lastClick = now;
                Context context = view.getContext().getApplicationContext();
                float volume = volumeOf(percent);
                Haptics.handler().post(() -> play(context, volume));
            } catch (Throwable failure) {
                diagnose("tap sound failed", failure);
            }
        }

        private static void play(Context context, float volume) {
            try {
                android.media.AudioManager audio =
                        (android.media.AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
                if (audio != null) audio.playSoundEffect(android.media.AudioManager.FX_KEY_CLICK, volume);
            } catch (Throwable failure) {
                diagnose("tap sound failed", failure);
            }
        }
    }
}
