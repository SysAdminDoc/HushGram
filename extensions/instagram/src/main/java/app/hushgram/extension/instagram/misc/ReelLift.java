/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static app.hushgram.extension.instagram.misc.GlassTabBar.COUNT_FOOTER_OVERLAID;
import static app.hushgram.extension.instagram.misc.GlassTabBar.COUNT_LITHO_PUT_BACK;
import static app.hushgram.extension.instagram.misc.GlassTabBar.COUNT_REELS_CARD_RAISED;
import static app.hushgram.extension.instagram.misc.GlassTabBar.COUNT_REEL_RAISED;
import static app.hushgram.extension.instagram.misc.GlassTabBar.PUT_BACK_DEPTH;
import static app.hushgram.extension.instagram.misc.GlassTabBar.REELS_PAGER;
import static app.hushgram.extension.instagram.misc.GlassTabBar.REEL_FOOTERS;
import static app.hushgram.extension.instagram.misc.GlassTabBar.REEL_INFO;
import static app.hushgram.extension.instagram.misc.GlassTabBar.REEL_MEDIA;
import static app.hushgram.extension.instagram.misc.GlassTabBar.SCRUBBER;
import static app.hushgram.extension.instagram.misc.GlassTabBar.id;
import static app.hushgram.extension.instagram.misc.GlassTabBar.intoTheSeekBarsStrip;
import static app.hushgram.extension.instagram.misc.GlassTabBar.keepUnderTheLift;
import static app.hushgram.extension.instagram.misc.GlassTabBar.navUnpadded;
import static app.hushgram.extension.instagram.misc.GlassTabBar.othersScroll;
import static app.hushgram.extension.instagram.misc.GlassTabBar.othersTranslation;
import static app.hushgram.extension.instagram.misc.GlassTabBar.reelAnchors;
import static app.hushgram.extension.instagram.misc.GlassTabBar.reelBand;
import static app.hushgram.extension.instagram.misc.GlassTabBar.reelsBandLift;
import static app.hushgram.extension.instagram.misc.GlassTabBar.roomAbove;
import static app.hushgram.extension.instagram.misc.GlassTabBar.seekBarUnderItsVideo;

import android.content.Context;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;

import androidx.annotation.NonNull;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.ToIntFunction;

import app.hushgram.extension.instagram.reels.FullScreenBars;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Raises what Instagram lays over a reel (its caption, buttons and seek bar) clear of a tab bar the reel runs on
 * behind. One per bar: the glass pill ({@link GlassTabBar}) and Instagram's own floating bar with the glass off
 * ({@link PlainReelRoom}, #1187) each keep their own.
 */
final class ReelLift {
    /** The views raised over a reel to clear the pill (#221), each with the translation it was given. */
    private final WeakHashMap<View, Float> raised = new WeakHashMap<>();
    /** The bands whose content is scrolled up over a reel to clear the pill, each with the scroll it was given. */
    private final WeakHashMap<View, Integer> scrolled = new WeakHashMap<>();
    /**
     * The view to raise for each caption or seek bar, found once per view Instagram mounts. The band holds its
     * caption, so it's held weakly too: held strongly, no entry ever went, and every reel swiped past stayed in
     * memory with its page and video for as long as the pill lived (#1065).
     */
    private final WeakHashMap<View, WeakReference<View>> bands = new WeakHashMap<>();
    /** The footers laid over a reel's bottom (#260), each with the top margin it was given. */
    private final WeakHashMap<View, Integer> overlapped = new WeakHashMap<>();
    private final ArrayList<View> anchors = new ArrayList<>();
    private final ArrayList<View> footerViews = new ArrayList<>();
    /** Scratch space for {@link GlassTabBar#seekBarUnderItsVideo}. */
    private final ArrayList<View> videos = new ArrayList<>();
    private final Set<View> raisedNow = Collections.newSetFromMap(new IdentityHashMap<>());
    /** Where {@link #navUnder} reads a viewer's place in its window. */
    private final int[] viewerAt = new int[2];
    /** Whether a footer's margin changed since this was last set to false, so the frame is laid out again before it's drawn. */
    boolean footerMoved;

    /**
     * Puts back a raised view's translation and scroll as it comes off the window: Instagram mounts
     * the same views again elsewhere, and one would carry the lift there.
     */
    private final View.OnAttachStateChangeListener putBack = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(@NonNull View view) {
        }

        @Override public void onViewDetachedFromWindow(@NonNull View view) {
            lower(view);
        }
    };

    /**
     * Raises the caption, buttons and seek bar of each reel in [viewers] ({@link GlassTabBar#reelBand}) clear of
     * the bar's slot, which [slotUnder] says for a viewer ({@link GlassTabBar#reelsBandLift}, with [gap] over it),
     * and by the height of any footer Instagram shows under that viewer, such as a paused reel's controls (#260).
     * The footer is laid over the reel's bottom ({@link #overlapFooter}) rather than shrinking it, and raised clear
     * of the slot with the rest where the reel runs behind the bar (#1063). [kept] says
     * whether the viewers keep the slot, [behind] whether they run on behind the bar, and [away] how far the bar
     * has slid off. A view raised before and no longer met is put back. A band is raised by scrolling its content
     * ({@link #lift}). A page of the pager that isn't a reel has its content raised the same way where the reel
     * runs behind the bar ({@link #raiseCards}).
     */
    void raise(Context context, Collection<View> viewers, boolean kept, boolean behind, ToIntFunction<View> slotUnder,
               int gap, float away) {
        int info = id(context, REEL_INFO), scrubber = id(context, SCRUBBER);
        int footers = id(context, REEL_FOOTERS), media = id(context, REEL_MEDIA);
        int pager = id(context, REELS_PAGER);
        raisedNow.clear();
        for (View viewer : viewers) {
            if (viewer == null || !viewer.isAttachedToWindow()) continue;
            anchors.clear();
            footerViews.clear();
            reelAnchors(viewer, info, scrubber, footers, anchors, footerViews, 0);
            int footer = 0;
            for (int i = 0; i < footerViews.size(); i++) {
                int height = overlapFooter(footerViews.get(i));
                footer += height;
                if (height == 0) footerViews.set(i, null);
            }
            int nav = kept && !(away > 0f) ? 0 : navUnder(viewer), slot = slotUnder.applyAsInt(viewer);
            int withGap = footer + reelsBandLift(kept, behind, slot, nav, gap, away);
            int noGap = footer + reelsBandLift(kept, behind, slot, nav, 0, away);
            // A footer laid over a reel that runs behind the bar sits on the bar's slot, so it's raised clear of
            // it too: the comment box under a reel opened from a Home post was drawn under the pill (#1063).
            int footerLift = behind ? noGap - footer : 0;
            for (View view : footerViews) {
                if (view != null && raisedNow.add(view)) raiseBy(view, -footerLift);
            }
            for (View anchor : anchors) {
                WeakReference<View> known = bands.get(anchor);
                View band = known == null ? null : known.get();
                if (band == null || !holds(band, anchor)) {
                    band = reelBand(anchor, media, viewer);
                    if (band == null) continue;
                    bands.put(anchor, new WeakReference<>(band));
                }
                if (!raisedNow.add(band)) continue;
                // A seek bar Instagram already put in its own strip under the video keeps clear of the
                // pill there; the gap would only lift it onto the video (#827).
                int by = withGap != noGap && seekBarUnderItsVideo(anchor, media, scrubber, viewer, noGap, videos)
                        ? noGap : withGap;
                if (lift(band, -by)) HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_REEL_RAISED);
                Float ours = raised.get(band);
                if (ours != null && ours == band.getTranslationY() && keepUnderTheLift(band, PUT_BACK_DEPTH) > 0) {
                    HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_LITHO_PUT_BACK);
                }
            }
            if (behind) raiseCards(viewer, pager, info, scrubber, footers, media, withGap);
        }
        anchors.clear();
        footerViews.clear();
        if (!raisedNow.containsAll(raised.keySet()) || !raisedNow.containsAll(scrolled.keySet())) {
            ArrayList<View> gone = new ArrayList<>(raised.keySet());
            gone.addAll(scrolled.keySet());
            for (View view : gone) {
                if (view != null && !raisedNow.contains(view)) lower(view);
            }
        }
        raisedNow.clear();
    }

    /**
     * Raises by [by] the content of each page of [viewer]'s Reels pager ([pager]) that isn't a reel: a page on
     * screen holding no caption, seek bar, footer or video ([info], [scrubber], [footers], [media]). Suggested for
     * you's accounts card is one: it lays its title and buttons on the page's foot, which ran under the pill with
     * the reel behind the bar (#1063). Each shown ViewGroup on such a page is raised as a band is ({@link #lift}),
     * its content scrolled where there's room, so a background it paints stays put.
     */
    private void raiseCards(View viewer, int pager, int info, int scrubber, int footers, int media, int by) {
        if (pager == 0 || by <= 0) return;
        View found = viewer.findViewById(pager);
        if (!(found instanceof ViewGroup)) return;
        ViewGroup pages = (ViewGroup) found;
        // ViewPager2 lays its pages out in the one list it holds.
        if (pages.getChildCount() == 1 && pages.getChildAt(0) instanceof ViewGroup) pages = (ViewGroup) pages.getChildAt(0);
        for (int i = 0; i < pages.getChildCount(); i++) {
            View page = pages.getChildAt(i);
            if (!(page instanceof ViewGroup) || page.getVisibility() != View.VISIBLE
                    || page.getBottom() <= 0 || page.getTop() >= pages.getHeight()
                    || hasId(page, info) || hasId(page, scrubber) || hasId(page, footers) || hasId(page, media)) {
                continue;
            }
            ViewGroup card = (ViewGroup) page;
            for (int j = 0; j < card.getChildCount(); j++) {
                View content = card.getChildAt(j);
                // An empty one is a reel's page Instagram hasn't filled yet; raising it would jolt the reel as it fills.
                if (!(content instanceof ViewGroup) || content.getVisibility() != View.VISIBLE
                        || ((ViewGroup) content).getChildCount() == 0 || !raisedNow.add(content)) {
                    continue;
                }
                if (lift(content, -by)) HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_REELS_CARD_RAISED);
            }
        }
    }

    /** Whether a view with the id [id] is in [page]. */
    private static boolean hasId(View page, int id) {
        return id != 0 && page.findViewById(id) != null;
    }

    /**
     * How far [viewer] reaches into the navigation bar, or the taller gesture area, at its window's foot
     * ({@link GlassTabBar#intoTheSeekBarsStrip}). The bar counts at its full height whether it shows or Full
     * screen Reels hides it, since a swipe up from that strip still leaves the app. Measured on the viewer, since
     * what Instagram was last told about the bar says nothing once Full screen Reels hides it as the reel opens
     * (#450). Without the
     * window's insets, the height Instagram was answered 0 for ({@link GlassTabBar#navUnpadded}), and where the phone
     * reports no bar, as a Samsung with its gesture hint hidden does, the height it's taken to have
     * ({@link FullScreenBars#unreportedNavHeight(View)}, #633), and none in a window ending above the screen's foot.
     */
    private int navUnder(View viewer) {
        WindowInsets insets = viewer.getRootWindowInsets();
        View root = viewer.getRootView();
        if (insets == null || root == null) return navUnpadded();
        boolean r = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;
        int nav = r ? insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
                : insets.getStableInsetBottom();
        int gestures = r ? insets.getInsetsIgnoringVisibility(WindowInsets.Type.mandatorySystemGestures()).bottom : 0;
        viewer.getLocationInWindow(viewerAt);
        return intoTheSeekBarsStrip(viewerAt[1] + viewer.getHeight(), root.getHeight(), nav, gestures,
                FullScreenBars.unreportedNavHeight(viewer));
    }

    /**
     * Raises [band], a reel's caption, buttons or seek bar, by [by] up the screen (negative): its content
     * scrolls up as far as the room over its highest child allows ({@link GlassTabBar#roomAbove}), and only the rest
     * is a translation. Says whether that changed it.
     *
     * <p>The bands are Litho's views, inside the reel's LithoView. As Litho animates one of its views, after
     * a sheet over the reel closes, say, it ends by putting it where its layout says inside the LithoView,
     * adding up the translations of the views on the way and not their scrolls. A band moved by translation
     * had each animated child pushed back down by the band's lift, so the caption and buttons dropped by the
     * pill's height and stayed there (#221).
     */
    private boolean lift(View band, int by) {
        int scroll = band instanceof ViewGroup ? Math.max(0, Math.min(-by, roomAbove((ViewGroup) band))) : 0;
        boolean changed = scrollUp(band, scroll);
        // A band Instagram scrolls itself is moved by translation alone.
        if (!scrolled.containsKey(band)) scroll = 0;
        return raiseBy(band, by + scroll) | changed;
    }

    /**
     * Scrolls [view]'s content [by] up and says whether that changed it. A scroll that is neither 0 nor the
     * last one this gave is Instagram's: the view is left to it and taken up again once it's back at 0.
     */
    private boolean scrollUp(View view, int by) {
        Integer ours = scrolled.get(view);
        int now = view.getScrollY();
        if (othersScroll(view, ours)) {
            if (ours != null) {
                scrolled.remove(view);
                unwatch(view);
            }
            return false;
        }
        if (by == 0) {
            if (ours != null) unscroll(view);
            return false;
        }
        watch(view);
        scrolled.put(view, by);
        if (now == by) return false;
        view.scrollTo(view.getScrollX(), by);
        return true;
    }

    /** Whether [view] is [anchor] or holds it, a few levels up at most. */
    private static boolean holds(View view, View anchor) {
        View at = anchor;
        for (int depth = 0; depth < 16 && at != null; depth++) {
            if (at == view) return true;
            at = at.getParent() instanceof View ? (View) at.getParent() : null;
        }
        return false;
    }

    /**
     * Lays [footer], Instagram's container for what shows under a reel (a paused reel's controls, a
     * comment box), over the reel's bottom by a top margin of minus its height, so the reel keeps its
     * size. A top margin that is neither 0 nor one this gave is Instagram's, and that footer is left
     * alone. Returns the footer's height when it's laid over the reel, or 0.
     */
    private int overlapFooter(View footer) {
        if (!(footer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return 0;
        ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) footer.getLayoutParams();
        Integer ours = overlapped.get(footer);
        if (margins.topMargin != 0 && (ours == null || ours != margins.topMargin)) return 0;
        int height = footer.getHeight();
        if (margins.topMargin != -height) {
            margins.topMargin = -height;
            footer.setLayoutParams(margins);
            footerMoved = true;
            if (height > 0) HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_FOOTER_OVERLAID);
            Logger.printDebug(() -> "Glass tab bar: laid the Reels footer over the reel (top margin " + -height + ")");
        }
        if (height == 0) overlapped.remove(footer);
        else overlapped.put(footer, -height);
        return height;
    }

    /**
     * Moves [view] by [lift] up the screen (a negative translation) and says whether that changed it.
     * A translation that is neither 0 nor the last one this gave is Instagram's: the view is left to it
     * and taken up again once Instagram puts it back to 0. The seek bar room's lift is taken over
     * ({@link GlassTabBar#othersTranslation}).
     */
    private boolean raiseBy(View view, int lift) {
        Float ours = raised.get(view);
        float now = view.getTranslationY();
        if (othersTranslation(view, ours)) {
            if (ours != null) forget(view);
            return false;
        }
        if (lift == 0) {
            if (ours != null) unraise(view);
            return false;
        }
        watch(view);
        raised.put(view, (float) lift);
        if (now == lift) return false;
        view.setTranslationY(lift);
        return true;
    }

    /** Puts back every view this raised and every footer it laid over a reel, where they're still as it left them. */
    void release() {
        ArrayList<View> gone = new ArrayList<>(raised.keySet());
        gone.addAll(scrolled.keySet());
        for (View view : gone) {
            if (view != null) lower(view);
        }
        for (View footer : new ArrayList<>(overlapped.keySet())) {
            Integer ours = overlapped.remove(footer);
            if (footer == null || ours == null || !(footer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) continue;
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) footer.getLayoutParams();
            if (margins.topMargin != ours) continue;
            margins.topMargin = 0;
            footer.setLayoutParams(margins);
        }
    }

    /** Puts back the translation and the scroll [view] was given, where it still has them, and forgets it. */
    private void lower(View view) {
        unraise(view);
        unscroll(view);
    }

    private void unraise(View view) {
        Float ours = raised.get(view);
        forget(view);
        if (ours != null && view.getTranslationY() == ours) view.setTranslationY(0f);
    }

    private void unscroll(View view) {
        Integer ours = scrolled.remove(view);
        unwatch(view);
        if (ours != null && view.getScrollY() == ours) view.scrollTo(view.getScrollX(), 0);
    }

    private void forget(View view) {
        raised.remove(view);
        unwatch(view);
    }

    /** Has [view] put back as it comes off the window, before it's first raised or scrolled. */
    private void watch(View view) {
        if (!raised.containsKey(view) && !scrolled.containsKey(view)) view.addOnAttachStateChangeListener(putBack);
    }

    /** Stops watching [view] once it's neither raised nor scrolled. */
    private void unwatch(View view) {
        if (!raised.containsKey(view) && !scrolled.containsKey(view)) view.removeOnAttachStateChangeListener(putBack);
    }
}
