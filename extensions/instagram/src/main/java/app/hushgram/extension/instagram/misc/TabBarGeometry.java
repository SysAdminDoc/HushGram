/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import android.os.Build;
import android.view.View;
import android.view.WindowInsets;

import androidx.annotation.Nullable;

import app.hushgram.extension.shared.Logger;

/**
 * One glass bar's layout model (#1024): which of Instagram's two tab bars it is, how tall Instagram made it and how much
 * of that is the navigation bar, the room Instagram keeps above and under its tabs, and the room a floating pill keeps
 * under itself. Worked out once per layout pass ({@link #measure}) from what Instagram last gave the bar, and read by
 * everything that sizes or places the pill, the bar's own height and padding, and the Reels viewer's slot.
 *
 * <p>Instagram serves two bars since 2026-12-03. Its older one is 48 dp with the tabs filling it. Its newer one is
 * 64 dp or more (79 dp in #1256) round 48 dp tabs set at its bottom: it pads itself for the navigation bar straight
 * from the window's insets, and grows by the navigation bar's height once it knows it. Which one a bar is comes from
 * the style tag Instagram keeps on it ({@link #STYLE_TAG}), and only without one from that layout.
 *
 * <p>The navigation bar's answer is the app's, not one bar's: what Instagram's insets listener was last told for it
 * ({@link GlassTabBar#navBarHeight}), which every bar, sheet and Reels viewer reads here. Main thread only.
 *
 * <p>The window's own bars are read here too ({@link #barsAbove}, {@link #barsUnder}), for the story viewer's header,
 * reply box, buttons, seek bar and whole story (#1076). A story never has the tab bar under it, as the glass steps aside
 * over one, so the window's bars are all the room it keeps.
 */
public final class TabBarGeometry {
    /** Which of Instagram's tab bars a bar is, by Instagram's own tag on it or, without one, as its layout shows it. */
    enum Kind {
        /** The older bar: its tabs fill it and it keeps no room for the navigation bar of its own. */
        OLDER,
        /** The newer bar: room above its tabs, padding of its own for the navigation bar, or a height that counts it. */
        NEWER
    }

    /**
     * The key of the tag Instagram keeps its bar's style under, set on the bar itself each time it styles it
     * (MainTabUtil.applyTabBarStyle on 460): an enum of FLOATING, FIXED and FIXED_IN_FLOATING_POSITION. The glass
     * restyles that same view, so the tag stays readable under it.
     */
    static final String STYLE_TAG = "tab_bar_style";
    /** The style of Instagram's floating bar, its newer one. */
    static final String FLOATING = "FLOATING";

    /** Whether a guess that Instagram's tag contradicted was logged in this process. */
    private static boolean disagreementLogged;

    /**
     * The navigation bar's height Instagram would have padded its screens by when it was last answered 0 for a
     * floating pill, or the height of the bar HushGram's full screen hides under one (#285), or 0 when it was given
     * through. The pill makes this much room of its own under itself, and keeps it while a bottom sheet over it has
     * the height given through, so it stays where it was as the sheet slides away. One for the app: Instagram's insets
     * listener has one answer at a time. Main thread, as that listener is.
     */
    private static int navTaken;
    /**
     * The room Instagram's bottom sheets keep under themselves for the navigation bar: the height Instagram was last
     * answered 0 for, or 0 when it was given the height and keeps its screens, sheets included, above the bar itself.
     */
    private static int sheetRoom;
    /**
     * The navigation bar's height Instagram was last given through and pads its screens by itself, or 0 when it was
     * answered 0. With the keyboard up both this and {@link #navTaken} hold the height.
     */
    private static int navGiven;
    /**
     * Whether the last answer for the navigation bar was made with the keyboard up ({@link GlassTabBar#navBarHeightOverTheKeyboard}),
     * as FullScreenBars saw it: Instagram lifts a text box above the keyboard by the keyboard's height less the
     * navigation bar's, so a 0 then put the box behind the keys (#209, #1081, #1086).
     */
    private static boolean keyboard;

    private final GlassHeight height;
    private final int lift;
    private final int gap;
    private final float density;

    /** The height Instagram gave the bar, before the glass changed it: what it sizes the screens above it by, or -1. */
    private int instagramHeight = -1;
    /** The height the glass last gave the bar, to tell Instagram's changes from ours, or -1 before the first. */
    private int givenHeight = -1;
    /** The navigation bar Instagram's bar counted in {@link #instagramHeight} as it took it (#1062). */
    private int barNav;
    /** The navigation bar's room the pill keeps under itself, as of the last pass. */
    private int nav;
    /** The part of {@link #nav} Instagram's own bottom padding already holds, as on its newer bar. */
    private int ownNav;
    /** The part of {@link #barNav} the pill keeps room for under itself as well, as of the last pass (#1062). */
    private int navTwice;
    /**
     * The room under the pill, as of the last pass: the lift, plus the navigation bar's height while Instagram is
     * answered 0 for it, so the pill stays above the gesture handle (#144).
     */
    private int room;
    /** Instagram's room above and under its tabs, which the pill leaves out, as of the last pass. */
    private int emptyAbove, emptyUnder;
    /** The style Instagram's tag gave the bar as of the last pass, by its name, or null where the tag couldn't be read. */
    @Nullable private String style;

    /** Instagram was given the navigation bar's [height] as it came: no floating pill in front took it. */
    static void navGivenThrough(int height) {
        keyboard = false;
        navTaken = 0;
        sheetRoom = 0;
        navGiven = Math.max(0, height);
    }

    /** Instagram was answered 0 for a navigation bar HushGram's full screen hides, [hidden] tall, under a floating pill. */
    static void navHidden(int hidden) {
        keyboard = false;
        navTaken = hidden;
        sheetRoom = 0;
        navGiven = 0;
    }

    /**
     * A floating pill took the navigation bar's [height]: Instagram keeps 0, the pill keeps the room under itself, and
     * sheets the same over the bar, none over a bar HushGram's full screen hides ([hidden]).
     */
    static void navTakenByThePill(int height, boolean hidden) {
        keyboard = false;
        navTaken = height;
        sheetRoom = hidden ? 0 : height;
        navGiven = 0;
    }

    /**
     * Instagram was given the navigation bar's [height] with the keyboard up, which it lifts a text box by (#209). The
     * pill keeps the room it had, so it doesn't move as the keyboard comes and goes.
     */
    static void navGivenOverTheKeyboard(int height) {
        keyboard = true;
        sheetRoom = 0;
        navGiven = Math.max(0, height);
    }

    /**
     * The keyboard is up and a sheet over a floating pill already stops the navigation bar's [height] above the edge,
     * so Instagram keeps 0 and the sheet's text box lands on the keys the same way (#222).
     */
    static void navTakenOverTheKeyboard(int height) {
        navTakenByThePill(height, false);
        keyboard = true;
    }

    /** Whether the last answer for the navigation bar was made with the keyboard up. */
    static boolean keyboardUp() {
        return keyboard;
    }

    /** The [TAB BAR] report's line for what Instagram was last told for the navigation bar. */
    static String insetsLine() {
        return "navigation bar: answered 0 for " + navTaken + " px, given " + navGiven + " px, sheets keep " + sheetRoom
                + " px, keyboard " + (keyboard ? "up" : "down");
    }

    /** The room a floating pill makes under itself for the navigation bar: the height Instagram was answered 0 for. */
    static int navRoom(boolean floating) {
        return floating ? navTaken : 0;
    }

    /** {@link #sheetRoom} for a pill that floats, 0 for one that doesn't. */
    static int sheetRoom(boolean floating) {
        return floating ? sheetRoom : 0;
    }

    /** {@link #navGiven}: the navigation bar's height Instagram pads its screens by itself. */
    static int navGiven() {
        return navGiven;
    }

    /** The navigation bar's height Instagram was answered 0 for and doesn't pad its screens by itself. */
    static int navUnpadded() {
        return Math.max(0, navTaken - navGiven);
    }

    /**
     * How far down from the top of [view]'s window the system's bars and any cutout reach, in pixels, as the window's
     * insets have them now: what a story's header stays under (#902, #1076). 0 before the window has insets.
     */
    public static int barsAbove(View view) {
        return barsAbove(view.getRootWindowInsets());
    }

    /** {@link #barsAbove(View)} from the window's [insets]. */
    @SuppressWarnings("deprecation")
    static int barsAbove(@Nullable WindowInsets insets) {
        if (insets == null) return 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()).top;
        }
        return insets.getSystemWindowInsetTop();
    }

    /**
     * How far up from the foot of [view]'s window the navigation bar, any cutout and the keyboard reach, in pixels, as
     * the window's insets have them now, and with [swipe] the system's swipe area along the foot too, where a drag goes
     * home instead of to the app (#636). What a story's reply box, buttons, seek bar and whole story stay above (#1076):
     * the button bar of three-button navigation whatever height Instagram was told for its screens ({@link #navGiven}),
     * and nothing for a bar HushGram's full screen hides. 0 before the window has insets.
     */
    public static int barsUnder(View view, boolean swipe) {
        return barsUnder(view.getRootWindowInsets(), swipe);
    }

    /** {@link #barsUnder(View, boolean)} from the window's [insets]. */
    @SuppressWarnings("deprecation")
    static int barsUnder(@Nullable WindowInsets insets, boolean swipe) {
        if (insets == null) return 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            int types = WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime();
            if (swipe) types |= WindowInsets.Type.mandatorySystemGestures();
            return insets.getInsets(types).bottom;
        }
        int bottom = insets.getSystemWindowInsetBottom();
        if (swipe && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            bottom = Math.max(bottom, insets.getMandatorySystemGestureInsets().bottom);
        }
        return bottom;
    }

    /** Tests start with nothing taken from the navigation bar and no disagreement logged. */
    static void resetInsetsForTests() {
        keyboard = false;
        navTaken = 0;
        sheetRoom = 0;
        navGiven = 0;
        disagreementLogged = false;
    }

    /** The name of the style Instagram's tag on [bar] holds ({@link #STYLE_TAG}), or null where there's no such tag. */
    @Nullable
    static String styleOf(View bar) {
        int key = GlassTabBar.id(bar.getContext(), STYLE_TAG);
        Object tag = key == 0 ? null : bar.getTag(key);
        return tag instanceof Enum ? ((Enum<?>) tag).name() : null;
    }

    /**
     * The bar a style of Instagram's names ([name], {@link #styleOf}): its floating bar, and the same bar made solid
     * where it stays in place (FIXED_IN_FLOATING_POSITION, a style every 460 build's enum holds), are its newer one;
     * FIXED is its older one. Null for no style or one this doesn't know.
     */
    @Nullable
    static Kind kindOfStyle(@Nullable String name) {
        if (FLOATING.equals(name) || "FIXED_IN_FLOATING_POSITION".equals(name)) return Kind.NEWER;
        if ("FIXED".equals(name)) return Kind.OLDER;
        return null;
    }

    /** The word the [TAB BAR] report and the log use for [kind]. */
    static String word(Kind kind) {
        return kind == Kind.NEWER ? "newer" : "older";
    }

    /** A bar of the [height] picked, its pill [lift] higher, with [gap] clear above and under the pill. */
    TabBarGeometry(GlassHeight height, int lift, int gap, float density) {
        this.height = height;
        this.lift = lift;
        this.gap = gap;
        this.density = density;
        this.room = lift;
    }

    /**
     * Works the bar out for this pass. [navRoom] is the navigation bar's room the pill keeps under itself
     * ({@link GlassTabBar#navRoom}), [navGiven] the height Instagram was last given through and pads its screens by
     * itself, [laidOut] the height the bar's layout params hold now (0 or less for none), [paddingTop] and
     * [paddingBottom] Instagram's own padding on the bar, and [tallestTab] the tallest tab of a set height, margins
     * included, or 0 when a tab fills the bar ({@link #roomAboveTabs}).
     */
    void measure(int navRoom, int navGiven, int laidOut, int paddingTop, int paddingBottom, int tallestTab) {
        nav = navRoom;
        // Instagram's newer bar pads itself for the navigation bar straight from the window's insets, while its height
        // follows the 0 it was answered for a floating pill. Padding that already covers the navigation bar holds the
        // room the pill keeps for it, so that room counts once: added on top, the tabs got a sliver at the top of the
        // bar and their icons sat above the pill, cut off.
        ownNav = nav > 0 && paddingBottom >= nav ? nav : 0;
        room = lift + nav;
        // Height: a change nobody here made is Instagram's. Its newer bar grows by the navigation bar once it knows its
        // height, and the first height seen, from before, left the tabs no room over it without a floating pill.
        if (laidOut > 0 && laidOut != givenHeight) {
            // What the bar counts of the navigation bar is the answer it had when it took this height, kept while it
            // takes the same height again under a 0 answer (#1062). The 0 goes back in as the activity resumes, before
            // the bar's next pass shows the height it took behind another screen, so a bar that grew by just the
            // navigation bar over its height without it took the answer it had back there.
            if (navGiven > 0) {
                barNav = paddingBottom >= navGiven && laidOut > navGiven ? navGiven : 0;
            } else if (laidOut != instagramHeight) {
                int grown = laidOut - (instagramHeight - barNav);
                barNav = instagramHeight > 0 && nav > 0 && grown == nav && paddingBottom >= nav ? nav : 0;
            }
            instagramHeight = laidOut;
        }
        // A bar that counts the navigation bar in its height while the pill keeps that room too has it once.
        navTwice = Math.min(barNav, ownNav);
        // Instagram's newer bar is taller than its tabs and keeps them at its bottom, with a little padding under them,
        // all room for its own pill. Left in ours, that room made the pill taller than the tabs and put their icons
        // below its middle, so the pill wraps the tabs instead, as it did on the bar before. The gaps above and under
        // the pill come out of that room, so the tabs still fill the pill.
        emptyUnder = Math.max(0, paddingBottom - ownNav);
        emptyAbove = Math.max(0, paddingTop)
                + roomAboveTabs(tallestTab, instagramHeight - navTwice - paddingTop - emptyUnder - 2 * gap);
    }

    /**
     * How much of [space], the height Instagram lays its tabs out in, no tab takes: what's left over [tallest], the
     * tallest tab of a set height. 0 when a tab fills the bar ([tallest] 0), as they did before Instagram's newer bar.
     */
    static int roomAboveTabs(int tallest, int space) {
        return tallest > 0 && tallest < space ? space - tallest : 0;
    }

    /** Notes [wanted] as the height the glass gave the bar, so the next pass tells Instagram's own change from it. */
    void gave(int wanted) {
        givenHeight = wanted;
    }

    /**
     * Notes the style Instagram's tag gave the bar this pass, [name] as {@link #styleOf} read it, null where it couldn't.
     * Called after {@link #measure}: the first time in the process that the tag names the other bar than the layout
     * shows, both go in the log, as a pill laid out for the wrong bar would follow from that.
     */
    void styled(@Nullable String name) {
        style = name;
        Kind said = kindOfStyle(name);
        Kind guess = guessed();
        if (said == null || said == guess || disagreementLogged) return;
        disagreementLogged = true;
        Logger.printInfo(() -> "Tab bar: guessed " + word(guess) + " but Instagram's tag says " + word(said) + " (" + name + ")");
    }

    /**
     * Which bar this is: the one Instagram's tag names ({@link #styled}), or where the tag can't be read, the one the
     * last pass's layout showed ({@link #guessed}).
     */
    Kind kind() {
        Kind said = kindOfStyle(style);
        return said != null ? said : guessed();
    }

    /** Which bar the last pass's layout showed: room above the tabs or a navigation bar of its own make it the newer one. */
    Kind guessed() {
        return emptyAbove > 0 || ownNav > 0 || barNav > 0 ? Kind.NEWER : Kind.OLDER;
    }

    /** This bar's kind line in the [TAB BAR] report ({@link #kindLine(String, Kind)}), from the last pass. */
    String kindLine() {
        return kindLine(style, guessed());
    }

    /**
     * The [TAB BAR] report's kind line (#1024), with the glass on or off: the bar Instagram's tag names ([style] as
     * {@link #styleOf} read it, null for none) and the one the layout was [guess]ed as, always both, so a report shows
     * a pill laid out for the other bar. {@link #kind} takes the tag's where it names a bar, else the guess.
     */
    static String kindLine(@Nullable String style, Kind guess) {
        Kind said = kindOfStyle(style);
        String tag = said != null ? "Instagram's tag says " + word(said) + " (" + style + ")"
                : style != null ? "Instagram's tag says no bar known here (" + style + ")" : "Instagram's tag not on the bar";
        return "kind: " + tag + ", guessed " + word(guess);
    }

    /** The height Instagram gave the bar, or -1 before it had one. */
    int instagramHeight() {
        return instagramHeight;
    }

    /** The height the glass last gave the bar, or -1 before the first. */
    int givenHeight() {
        return givenHeight;
    }

    /**
     * How much of Instagram's bar's own height is the navigation bar: its newer bar counts the height it was given in
     * its own (#997). That's the answer it had when it took its height ({@link #barNav}), not the last one: given the
     * real height on Reels, it keeps that height on Home after a floating pill has it answered 0, and a Tall pill read
     * that 0 as nothing counted and the cap took its extra (#1062). The older bar, with no padding that tall, counts
     * none.
     */
    int navCounted() {
        return barNav;
    }

    /** The room under the pill: the lift and the navigation bar's room. */
    int room() {
        return room;
    }

    /** Instagram's room above its tabs, left out of the pill. */
    int emptyAbove() {
        return emptyAbove;
    }

    /** Instagram's room under its tabs, left out of the pill. */
    int emptyUnder() {
        return emptyUnder;
    }

    /**
     * The bar's height for the Tall and Extra tall picks: Instagram's own, with the extra on the part that isn't the
     * navigation bar ({@link #navCounted}), so the cap on a tall bar doesn't eat it (#1062). The part the pill keeps
     * room for under itself ({@link #navTwice}) is in that room, not here. Nor is the room Instagram's newer bar keeps
     * above its tabs ({@link #emptyAbove}): a bar of 79 dp round 48 dp tabs is past the cap by itself, so Tall and
     * Extra tall came out Standard (#1256). The cap holds the tabs' part.
     */
    int tallBarPx() {
        int counted = navCounted();
        int spare = Math.max(0, Math.min(emptyAbove, instagramHeight - counted));
        return GlassTabBar.barHeightPx(height, instagramHeight - counted - spare, density) + spare + counted - navTwice;
    }

    /** The height the bar is given: its own, which Instagram keeps every screen's controls above, and the room under the pill. */
    int wantedHeight() {
        return tallBarPx() + room;
    }

    /**
     * The pill's slot over the window's foot, for the Reels viewer to stop at: the bar's height and the lift, less the
     * room Instagram's newer bar keeps above its tabs, which stays out of the pill, so the reel stops at the pill's top
     * there too, not at the bar's: that room was a band of black over the pill (#1019).
     */
    int reelsSlot() {
        return tallBarPx() + lift - emptyAbove;
    }

    /** The height between Instagram's room above and under the tabs of a bar [barHeight] tall, the pill's room under it left out. */
    int tabsSpace(int barHeight) {
        return barHeight - room - emptyAbove - emptyUnder;
    }

    /** The pill's top in a bar, [inset] in from the gap. */
    int pillTop(int inset) {
        return emptyAbove + gap + inset;
    }

    /** The pill's bottom in a bar [barHeight] tall, [inset] in from the gap. */
    int pillBottom(int barHeight, int inset) {
        return barHeight - room - emptyUnder - gap - inset;
    }

    /** The padding the bar's tabs get above them. */
    int paddingAbove() {
        return emptyAbove + gap;
    }

    /** The padding the bar's tabs get under them: Instagram's room under them, the gap and the room under the pill. */
    int paddingUnder() {
        return emptyUnder + gap + room;
    }
}
