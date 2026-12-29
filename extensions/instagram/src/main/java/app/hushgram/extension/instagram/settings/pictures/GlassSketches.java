/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings.pictures;

import static app.hushgram.extension.instagram.settings.pictures.PicturePair.Phone.HEIGHT;
import static app.hushgram.extension.instagram.settings.pictures.PicturePair.Phone.NAVIGATION;
import static app.hushgram.extension.instagram.settings.pictures.PicturePair.Phone.STATUS;
import static app.hushgram.extension.instagram.settings.pictures.PicturePair.Phone.TAB_BAR;
import static app.hushgram.extension.instagram.settings.pictures.PicturePair.Phone.WIDTH;
import static app.hushgram.extension.instagram.settings.pictures.Sketches.GESTURE;
import static app.hushgram.extension.instagram.settings.pictures.Sketches.PILL_BOTTOM;
import static app.hushgram.extension.instagram.settings.pictures.Sketches.PILL_TOP;
import static app.hushgram.extension.instagram.settings.pictures.Sketches.TABS;

import app.hushgram.extension.instagram.settings.pictures.PicturePair.Phone;

/**
 * The sketches of the Liquid glass page's blur and motion rows, for {@link Sketches}' table. Blur is faked with
 * what a canvas has: frosted bands that wash what's under them toward the screen ({@link Phone#frost},
 * {@link Phone#glass}) and soft round glows ({@link Phone#glow}). A motion row draws the one moment that shows
 * its result.
 */
final class GlassSketches {
    private static final float PILL_MIDDLE = (PILL_TOP + PILL_BOTTOM) / 2f;
    /** One tab's share of the pill, and the middle of Home's, Reels' and Messages'. */
    private static final float SLOT = (WIDTH - 10) / 5f;
    private static final float HOME = 5 + SLOT / 2f;
    private static final float REELS = 5 + SLOT * 1.5f;
    private static final float MESSAGES = 5 + SLOT * 2.5f;

    private GlassSketches() {
    }

    // The liquid pill.

    /** The feed down to the bottom with a quiet glass pill over it and the gesture line under it. */
    private static void pillOverFeed(Phone p) {
        p.home(HEIGHT);
        p.pill(5, PILL_TOP, WIDTH - 5, PILL_BOTTOM, 9, false, Phone.ALL_TABS);
        p.gestureLine(GESTURE, p.line);
    }

    /** The liquid bubble from [left] to [right] round the pill's middle, [tall] high: a changed glass shape. */
    private static void bubble(Phone p, float left, float right, float tall, float rim) {
        float half = tall / 2f;
        p.rect(left, PILL_MIDDLE - half, right, PILL_MIDDLE + half, half, p.soft);
        p.outline(left, PILL_MIDDLE - half, right, PILL_MIDDLE + half, half, rim, p.accent);
    }

    /** A list being scrolled: a short scroll bar at the screen's edge. */
    private static void scrolling(Phone p) {
        p.rect(WIDTH - 2.6f, 44, WIDTH - 1, 70, 0.8f, p.line);
    }

    /**
     * The bubble sliding from Home to Messages as a round drop, then drawn out between the two like liquid.
     */
    static void stretchBetweenTabs(Phone p, boolean on) {
        pillOverFeed(p);
        if (on) bubble(p, HOME - 6.5f, MESSAGES + 6.5f, 11, 0.8f);
        else bubble(p, REELS - 6.5f, REELS + 6.5f, 13, 0.8f);
        p.tabs(5, WIDTH - 5, PILL_MIDDLE, Phone.ALL_TABS, p.line, Phone.MESSAGES, p.accent);
    }

    /** The bubble on Home at its size, then swollen past the pill under a finger, the icon under it magnified. */
    static void lensUnderFinger(Phone p, boolean on) {
        pillOverFeed(p);
        if (on) {
            p.circle(HOME + 2, PILL_MIDDLE, 11, p.soft);
            p.ring(HOME + 2, PILL_MIDDLE, 11, 1.4f, p.accent);
            p.ring(HOME + 2, PILL_MIDDLE, 9, 0.5f, p.accent);
            p.tab(Phone.HOME, HOME + 2, PILL_MIDDLE, p.accent, 1.4f);
        } else {
            bubble(p, HOME - 6.5f, HOME + 6.5f, 13, 0.8f);
            p.tab(Phone.HOME, HOME, PILL_MIDDLE, p.accent);
        }
    }

    /** While a list scrolls, the pill shrunk to the tab you're on and Search, then left full size. */
    static void keepPillFullSize(Phone p, boolean on) {
        p.home(HEIGHT);
        scrolling(p);
        if (on) {
            p.pill(5, PILL_TOP, WIDTH - 5, PILL_BOTTOM, 9, true, Phone.ALL_TABS);
        } else {
            p.pill(5, PILL_TOP, 23, PILL_BOTTOM, 9, false, new int[]{Phone.HOME});
            p.pill(WIDTH - 23, PILL_TOP, WIDTH - 5, PILL_BOTTOM, 9, false, new int[]{Phone.SEARCH});
        }
        p.gestureLine(GESTURE, p.line);
    }

    /** While a list scrolls, the standard pill at full size, then shrunk. */
    static void shrinkPillOnScroll(Phone p, boolean on) {
        p.home(HEIGHT);
        scrolling(p);
        if (on) {
            float left = 5 + (WIDTH - 10) * 0.15f;
            float right = WIDTH - left;
            float top = PILL_BOTTOM - (PILL_BOTTOM - PILL_TOP) * 0.7f;
            p.rect(left, top, right, PILL_BOTTOM, 3, p.soft);
            p.outline(left, top, right, PILL_BOTTOM, 3, 0.7f, p.accent);
            p.tabs(left, right, (top + PILL_BOTTOM) / 2f, Phone.ALL_TABS, p.accent, -1, 0, 0.7f);
        } else {
            p.pill(5, PILL_TOP, WIDTH - 5, PILL_BOTTOM, 4, false, Phone.ALL_TABS);
        }
        p.gestureLine(GESTURE, p.line);
    }

    /** The pill's thin rim, then a thick lens of a rim that bends the light at its edge. */
    static void bendLightAtEdges(Phone p, boolean on) {
        p.home(HEIGHT);
        if (on) {
            p.rect(5, PILL_TOP, WIDTH - 5, PILL_BOTTOM, 9, p.bar);
            p.outline(5, PILL_TOP, WIDTH - 5, PILL_BOTTOM, 9, 3.2f, p.soft);
            p.outline(5, PILL_TOP, WIDTH - 5, PILL_BOTTOM, 9, 1, p.accent);
            p.outline(7.6f, PILL_TOP + 2.6f, WIDTH - 7.6f, PILL_BOTTOM - 2.6f, 6.4f, 0.5f, p.accent);
            p.tabs(5, WIDTH - 5, PILL_MIDDLE, Phone.ALL_TABS, p.line, -1, 0);
        } else {
            p.pill(5, PILL_TOP, WIDTH - 5, PILL_BOTTOM, 9, false, Phone.ALL_TABS);
        }
        p.gestureLine(GESTURE, p.line);
    }

    // Frosted edges.

    /** Home's feed stopping at hard bars, then running under the bars, blurring softly at the top and bottom. */
    static void frostedHomeEdges(Phone p, boolean on) {
        if (!on) {
            p.home(TABS);
            p.tabBar(TABS, false);
            p.navigationBar(false);
            return;
        }
        p.feed(0, HEIGHT);
        p.frost(0, STATUS + 24);
        p.frost(HEIGHT, TABS - 14);
        p.statusBar(false);
        p.topBar(STATUS);
        p.tabs(0, WIDTH, TABS + TAB_BAR / 2f, Phone.ALL_TABS, p.line, -1, 0);
        p.gestureLine(HEIGHT - NAVIGATION / 2f, p.line);
    }

    /** What a reel shows: soft shapes from its [top] to its [bottom], near both edges. */
    private static void scene(Phone p, float top, float bottom) {
        p.rect(0, top, WIDTH, bottom, 0, p.block);
        p.circle(18, top + 12, 10, p.line);
        p.circle(64, top + 16, 12, p.line);
        p.circle(42, (top + bottom) / 2f, 16, p.line);
        p.circle(16, bottom - 14, 11, p.line);
        p.circle(68, bottom - 12, 10, p.line);
    }

    /**
     * A reel with hard top and bottom edges and a plain comment box, then blurring softly along both edges
     * with the comment box turned to glass.
     */
    static void frostedReelEdges(Phone p, boolean on) {
        float bottom = TABS - 12;
        scene(p, 0, bottom);
        if (on) {
            p.frost(0, 26);
            p.frost(bottom, bottom - 26);
        }
        p.circle(6, bottom - 12, 2.6f, p.line);
        p.text(11, bottom - 12, 18, p.line);
        p.text(4, bottom - 6, 50, p.line);
        if (on) {
            p.glass(0, bottom, WIDTH, TABS, 0);
            p.glass(4, bottom + 2, WIDTH - 4, TABS - 2, 4);
            p.outline(4, bottom + 2, WIDTH - 4, TABS - 2, 4, 0.8f, p.accent);
        } else {
            p.rect(4, bottom + 2, WIDTH - 4, TABS - 2, 4, p.bar);
        }
        p.text(9, bottom + 6, 24, p.line);
        p.statusBar(false);
        p.tabBar(TABS, false);
        p.navigationBar(false);
    }

    /** A story's bottom edge hard with plain like and share buttons, then blurring softly, the buttons on glass. */
    static void frostedStoryEdges(Phone p, boolean on) {
        float bottom = HEIGHT - NAVIGATION - 13;
        scene(p, STATUS, bottom);
        p.text(5, STATUS + 4, 74, p.line);
        p.circle(9, STATUS + 11, 3, p.line);
        p.text(15, STATUS + 11, 20, p.line);
        if (on) {
            p.frost(HEIGHT - NAVIGATION, bottom - 26);
        }
        p.outline(4, bottom + 3, WIDTH - 24, bottom + 11, 4, 0.7f, p.line);
        for (float x : new float[]{WIDTH - 16, WIDTH - 6.5f}) {
            float middle = bottom + 7;
            if (on) {
                p.glass(x - 4.6f, middle - 4.6f, x + 4.6f, middle + 4.6f, 4.6f);
                p.ring(x, middle, 4.6f, 0.7f, p.accent);
                p.circle(x, middle, 1.9f, p.accent);
            } else {
                p.circle(x, middle, 2.2f, p.line);
            }
        }
        p.statusBar(false);
        p.navigationBar(false);
    }

    /** Activity's list of a photo, two lines and a post each, from [top] to [bottom]. */
    private static void activity(Phone p, float top, float bottom) {
        for (float row = top + 6; row < bottom + 6; row += 14) {
            p.circle(9, row, 5, p.block);
            p.text(18, row - 2.5f, 34, p.line);
            p.text(18, row + 2.5f, 22, p.block);
            p.rect(68, row - 5, 79, row + 5, 1, p.block);
        }
    }

    /** Activity's list stopping at hard bars, then running under them, blurring softly under its top bar. */
    static void frostedActivityEdges(Phone p, boolean on) {
        float list = STATUS + 11;
        activity(p, on ? 0 : list, on ? HEIGHT : TABS);
        if (on) {
            p.frost(0, list + 14);
            p.frost(HEIGHT, TABS - 14);
        } else {
            p.rect(0, 0, WIDTH, list, 0, p.screen);
            p.rect(0, TABS, WIDTH, HEIGHT, 0, p.screen);
        }
        p.statusBar(false);
        p.text(6, STATUS + 5, 22, p.line);
        if (on) {
            p.tabs(0, WIDTH, TABS + TAB_BAR / 2f, Phone.ALL_TABS, p.line, -1, 0);
            p.gestureLine(HEIGHT - NAVIGATION / 2f, p.line);
        } else {
            p.tabBar(TABS, false);
            p.navigationBar(false);
        }
    }

    // Home's top bar.

    /** Home's top bar on a plain band with the feed below it, then the feed running under it, blurred. */
    static void seeThroughTopBar(Phone p, boolean on) {
        float bar = STATUS + 11;
        if (on) {
            p.feed(0, TABS);
            p.glass(0, bar);
        } else {
            p.feed(bar, TABS);
        }
        p.statusBar(false);
        p.topBar(STATUS);
        p.tabBar(TABS, false);
        p.navigationBar(false);
    }

    /**
     * Explore's grid starting below Search's bar, then scrolled up under the bar, which turns to glass with the tiles
     * showing through it (#1285). The band behind the clock stays as it was.
     */
    static void glassScreenTopBars(Phone p, boolean on) {
        float bar = STATUS + 11;
        if (on) {
            p.grid(STATUS - 14, TABS);
            p.rect(0, 0, WIDTH, STATUS, 0, p.screen);
            p.glass(STATUS, bar);
        } else {
            p.grid(bar, TABS);
        }
        p.statusBar(false);
        p.searchBox(STATUS + 1);
        p.tabBar(TABS, false);
        p.navigationBar(false);
    }

    /** The see-through top bar ending in a short fade and a line, then fading out over a long stretch. */
    static void softFade(Phone p, boolean on) {
        float bar = STATUS + 11;
        p.feed(0, TABS);
        if (on) {
            p.glass(0, STATUS + 5);
            p.frost(STATUS + 5, bar + 26);
        } else {
            p.glass(0, bar);
            p.frost(bar, bar + 4);
            p.rect(0, bar - 0.4f, WIDTH, bar + 0.4f, 0, p.accent);
        }
        p.statusBar(false);
        p.topBar(STATUS);
        p.tabBar(TABS, false);
        p.navigationBar(false);
    }

    // Reels.

    /** A reel short of the screen between empty bars, then a blurred copy of it filling the bars. */
    static void blurReelBars(Phone p, boolean on) {
        float top = 46;
        float bottom = 104;
        if (on) {
            // The bars tinted in the accent, with the reel's own shapes spread soft over them.
            p.rect(0, 0, WIDTH, top, 0, p.soft);
            p.rect(0, bottom, WIDTH, HEIGHT, 0, p.soft);
            p.glow(18, top - 2, 22, p.line);
            p.glow(62, 20, 24, p.line);
            p.glow(60, bottom + 4, 26, p.line);
            p.glow(20, 134, 20, p.line);
        }
        p.rect(0, top, WIDTH, bottom, 0, p.block);
        p.circle(18, top + 14, 9, p.line);
        p.circle(60, (top + bottom) / 2f, 14, p.line);
        p.statusBar(false);
        if (on) {
            p.tabs(0, WIDTH, TABS + TAB_BAR / 2f, Phone.ALL_TABS, p.line, -1, 0);
            p.gestureLine(HEIGHT - NAVIGATION / 2f, p.line);
        } else {
            p.tabBar(TABS, false);
            p.navigationBar(false);
        }
    }
}
