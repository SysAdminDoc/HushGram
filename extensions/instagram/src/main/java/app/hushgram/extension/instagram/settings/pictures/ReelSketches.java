/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings.pictures;

import static app.hushgram.extension.instagram.settings.pictures.PicturePair.Phone.STATUS;
import static app.hushgram.extension.instagram.settings.pictures.PicturePair.Phone.WIDTH;
import static app.hushgram.extension.instagram.settings.pictures.Sketches.TABS;

import app.hushgram.extension.instagram.settings.pictures.PicturePair.Phone;

/**
 * The sketches of Reels' rows, for {@link Sketches}' table: a reel over Instagram's tab bar, its parts drawn here
 * one by one so a sketch can move, mark or drop any of them.
 */
final class ReelSketches {
    /** Where a reel's last line of caption sits. */
    private static final float BASE = TABS - 5;

    /** The buttons beside a reel, top to bottom, as Instagram stacks them. */
    private static final int LIKE = 0;
    private static final int COMMENT = 1;
    private static final int REPOST = 2;
    private static final int SHARE = 3;
    private static final int SAVE = 4;
    private static final int MORE = 5;
    private static final int BUTTONS = 6;
    /** How far apart the buttons sit, and how big each round one is. */
    private static final float STEP = 10.5f;
    private static final float ROUND = 3;

    private ReelSketches() {
    }

    // A reel's parts.

    /** The reel's video, from the top of the screen to the tab bar. */
    private static void video(Phone p) {
        p.rect(0, 0, WIDTH, TABS, 0, p.block);
    }

    /** The status bar, Instagram's tab bar and the navigation bar over the reel. */
    private static void bars(Phone p) {
        p.statusBar(false);
        p.tabBar(TABS, false);
        p.navigationBar(false);
    }

    /** The author's photo and name on [middle]. */
    private static void author(Phone p, float middle) {
        p.circle(6, middle, 2.6f, p.line);
        p.text(11, middle, 18, p.line);
    }

    /**
     * The column of buttons beside the reel, its lowest on [bottom]: [marked] in the accent, or left out when
     * [gone], the ones above it closing up as Instagram's do.
     */
    private static void column(Phone p, float bottom, int marked, boolean gone) {
        float middle = bottom;
        for (int button = BUTTONS - 1; button >= 0; button--) {
            if (button == marked && gone) continue;
            button(p, button, 77, middle, button == marked ? p.accent : p.line);
            middle -= STEP;
        }
    }

    /** One of the buttons on ([x], [middle]): a round icon with its count under it, or More's three dots. */
    private static void button(Phone p, int button, float x, float middle, int color) {
        if (button == MORE) {
            for (int dot = -1; dot <= 1; dot++) p.circle(x + dot * 2.6f, middle, 1.1f, color);
            return;
        }
        p.circle(x, middle - 1.2f, ROUND, color);
        if (button != SHARE) p.text(x - 2.2f, middle + 3.6f, 4.4f, color);
    }

    /** The reel's author on [base] less six, a line of caption on [base], and the column of buttons above. */
    private static void chrome(Phone p, float base) {
        author(p, base - 6);
        p.text(4, base, 50, p.line);
        column(p, base - 13, -1, false);
    }

    // Captions and the line under names.

    /** One line of caption cut off at "more", then the whole caption, which covers more of the reel. */
    static void expandReelCaptions(Phone p, boolean on) {
        captioned(p, on);
    }

    /** One line before "more", then the whole caption. */
    static void reelCaptionLines(Phone p, boolean on) {
        captioned(p, on);
    }

    /**
     * A reel's caption cut at "more" with the comments sheet risen over the reel, its caption row at the
     * top, then the whole caption opened on the reel (discussion #1168).
     */
    static void reelCaptionInPlace(Phone p, boolean on) {
        captioned(p, on);
        if (!on) Sketches.captionSheet(p);
    }

    /** A reel's caption as one line and "more", or [whole] in the accent. */
    private static void captioned(Phone p, boolean whole) {
        video(p);
        int lines = whole ? 6 : 1;
        float first = BASE - (lines - 1) * 4.5f;
        author(p, first - 6);
        column(p, first - 13, -1, false);
        if (whole) {
            for (int at = 0; at < lines; at++) {
                p.text(4, first + at * 4.5f, at == lines - 1 ? 36 : 72, p.accent);
            }
        } else {
            p.text(4, BASE, 40, p.line);
            Sketches.more(p, 46, BASE);
        }
        bars(p);
    }

    /** A reel's caption with #tags in the accent, then the same words without them. */
    static void hideReelHashtags(Phone p, boolean on) {
        video(p);
        float first = BASE - 10;
        author(p, first - 6);
        column(p, first - 13, -1, false);
        Sketches.hashtagCaption(p, 4, first, on);
        bars(p);
    }

    /** The line under the author's name in the accent, then gone, the name closing up on the caption. */
    static void hideReelHeaderLine(Phone p, boolean on) {
        video(p);
        float name = on ? BASE - 6 : BASE - 10.5f;
        author(p, name);
        if (!on) {
            p.circle(12.3f, BASE - 5.5f, 1.3f, p.accent);
            p.text(14.6f, BASE - 5.5f, 26, p.accent);
        }
        p.text(4, BASE, 50, p.line);
        column(p, name - 7, -1, false);
        bars(p);
    }

    /** What to hide under names on reels: a song, a place and a suggestion under the name, then the suggestion. */
    static void whatToHideUnderNames(Phone p, boolean on) {
        video(p);
        author(p, BASE - 10.5f);
        Sketches.headerLine(p, 11, BASE - 5.5f, on);
        p.text(4, BASE, 50, p.line);
        column(p, BASE - 17.5f, -1, false);
        bars(p);
    }

    // The buttons beside a reel.

    /** The column with [button] in the accent, then without it, the rest closing up. */
    private static void withoutButton(Phone p, int button, boolean on) {
        video(p);
        author(p, BASE - 6);
        p.text(4, BASE, 50, p.line);
        column(p, BASE - 13, button, on);
        bars(p);
    }

    static void hideLikeButton(Phone p, boolean on) {
        withoutButton(p, LIKE, on);
    }

    static void hideCommentButton(Phone p, boolean on) {
        withoutButton(p, COMMENT, on);
    }

    static void hideSaveButton(Phone p, boolean on) {
        withoutButton(p, SAVE, on);
    }

    static void hideMoreButton(Phone p, boolean on) {
        withoutButton(p, MORE, on);
    }

    /** The column as Instagram has it, then with a new icon in the accent over More, the ones above moving up. */
    static void iconOverMore(Phone p, boolean on) {
        video(p);
        author(p, BASE - 6);
        p.text(4, BASE, 50, p.line);
        float middle = BASE - 13;
        for (int button = BUTTONS - 1; button >= 0; button--) {
            button(p, button, 77, middle, p.line);
            middle -= STEP;
            if (button == MORE && on) {
                p.circle(77, middle - 1.2f, ROUND, p.accent);
                middle -= STEP;
            }
        }
        bars(p);
    }

    /** The column of buttons beside the reel in the accent, then the same buttons in a row after the name. */
    static void buttonsInARow(Phone p, boolean on) {
        video(p);
        float name = BASE - 6;
        author(p, name);
        p.text(4, BASE, 50, p.line);
        if (on) {
            for (int button = 0; button < BUTTONS; button++) {
                float x = 34 + button * 8.4f;
                if (button == MORE) {
                    for (int dot = -1; dot <= 1; dot++) p.circle(x + dot * 1.8f, name, 0.8f, p.accent);
                } else {
                    p.circle(x, name, 2.2f, p.accent);
                }
            }
        } else {
            for (int button = BUTTONS - 1; button >= 0; button--) {
                button(p, button, 77, name - 7 - (BUTTONS - 1 - button) * STEP, p.accent);
            }
        }
        bars(p);
    }

    /** The author's name and the line under it, white on a white reel, then with a dark shadow lifting them off it. */
    static void nameShadow(Phone p, boolean on) {
        video(p);
        // A white stretch of the reel behind the name, where white text gets lost.
        p.rect(0, BASE - 12, WIDTH, BASE + 4, 0, 0xFFF4F4F4);
        float name = BASE - 6;
        if (on) {
            p.rect(9.5f, name - 2.6f, 30.5f, name + 2.6f, 2.6f, 0x88000000);
            p.rect(2.5f, BASE - 2.6f, 55.5f, BASE + 2.6f, 2.6f, 0x88000000);
        }
        p.circle(6, name, 2.6f, 0xFFDDDDDD);
        p.text(11, name, 18, 0xFFFFFFFF);
        p.text(4, BASE, 50, 0xFFFFFFFF);
        bars(p);
    }

    /** The row of buttons beside the author's name, then the same row lower, under the name and over no caption. */
    static void lowerButtonRow(Phone p, boolean on) {
        video(p);
        float name = BASE - 6;
        author(p, name);
        p.text(4, BASE, 50, p.line);
        float row = on ? name + 3 : name;
        for (int button = 0; button < BUTTONS; button++) {
            float x = 34 + button * 8.4f;
            if (button == MORE) {
                for (int dot = -1; dot <= 1; dot++) p.circle(x + dot * 1.8f, row, 0.8f, p.accent);
            } else {
                p.circle(x, row, 2.2f, p.accent);
            }
        }
        bars(p);
    }

    // How a reel sits on the screen.

    /** A person in the reel, centered on ([x], [y]) at [size]: a head and shoulders. */
    private static void person(Phone p, float x, float y, float size) {
        p.circle(x, y - 14 * size, 9 * size, p.line);
        p.rect(x - 16 * size, y, x + 16 * size, y + 46 * size, 10 * size, p.line);
    }

    /** A reel back at its size once the fingers lift, then still zoomed in on the person, in the accent (#1233). */
    static void keepTheZoom(Phone p, boolean on) {
        float middle = TABS / 2f;
        p.rect(0, 0, WIDTH, TABS, 0, p.block);
        person(p, WIDTH / 2f, middle - 4, on ? 1.9f : 1);
        if (on) p.outline(0.7f, 0.7f, WIDTH - 0.7f, TABS - 0.7f, 0, 1.4f, p.accent);
        bars(p);
    }

    /** A reel a little shorter than the screen between bars, then zoomed to fill it, cut at the sides. */
    static void fillTheScreen(Phone p, boolean on) {
        float middle = TABS / 2f;
        if (on) {
            p.rect(0, 0, WIDTH, TABS, 0, p.block);
            person(p, WIDTH / 2f, middle - 4, 1.42f);
            p.outline(0, 0, WIDTH, TABS, 0, 1.4f, p.accent);
        } else {
            p.rect(0, middle - 52, WIDTH, middle + 52, 0, p.block);
            person(p, WIDTH / 2f, middle - 4, 1);
        }
        bars(p);
    }

    /** A wide reel filling the screen with its sides cut off, then all of it between bars. */
    static void showWholeReel(Phone p, boolean on) {
        float middle = TABS / 2f;
        if (on) {
            float half = TABS * 0.7f / 2f;
            p.rect(0, middle - half, WIDTH, middle + half, 0, p.block);
            for (float x : new float[]{8.4f, WIDTH / 2f, WIDTH - 8.4f}) p.circle(x, middle, 9.8f, p.line);
            p.outline(0, middle - half, WIDTH, middle + half, 0, 1.4f, p.accent);
        } else {
            p.rect(0, 0, WIDTH, TABS, 0, p.block);
            for (float x : new float[]{-6, WIDTH / 2f, WIDTH + 6}) p.circle(x, middle, 14, p.line);
        }
        bars(p);
    }

    /** The reel, its caption and buttons down to the tab bar, then all of them ending higher, a band of space over the bar. */
    static void spaceAboveTabBar(Phone p, boolean on) {
        float lift = on ? 9 : 0;
        p.rect(0, 0, WIDTH, TABS - lift, 0, p.block);
        chrome(p, BASE - lift);
        if (on) p.outline(0.7f, TABS - lift + 0.7f, WIDTH - 0.7f, TABS - 0.7f, 0, 1.4f, p.accent);
        bars(p);
    }

    /** The reel's corners square, then rounded, its buttons and caption kept whole. */
    static void roundedReelCorners(Phone p, boolean on) {
        Sketches.corners(p, 2, STATUS + 1, WIDTH - 2, TABS - 2, on);
        chrome(p, BASE - 2);
        bars(p);
    }

    // The seek bar.

    /** The thin seek bar from edge to edge, then rounded, inset as the caption is, with the time at its end. */
    static void lineUpSeekBar(Phone p, boolean on) {
        float seek = Sketches.reelOverTabBar(p);
        if (!on) {
            Sketches.thinSeekBar(p, seek);
            return;
        }
        p.rect(4, seek - 1.1f, 62, seek + 1.1f, 1.1f, p.bar);
        p.rect(4, seek - 1.1f, 26, seek + 1.1f, 1.1f, p.accent);
        p.text(65, seek, 9, p.accent);
    }

    /** The seek bar along the reel's bottom in the accent, then none. */
    static void hideSeekBar(Phone p, boolean on) {
        float seek = Sketches.reelOverTabBar(p);
        if (on) return;
        p.rect(0, seek - 1, WIDTH, seek + 1, 0, p.soft);
        p.rect(0, seek - 1, 30, seek + 1, 0, p.accent);
    }

    // The accent color.

    /** A reel's author name and caption in Instagram's white, then in the color picked; the photo and buttons stay. */
    static void accentReelText(Phone p, boolean on) {
        int text = on ? p.picked : p.line;
        video(p);
        p.circle(6, BASE - 6, 2.6f, p.line);
        p.text(11, BASE - 6, 18, text);
        p.text(4, BASE, 50, text);
        column(p, BASE - 13, -1, false);
        bars(p);
    }
}
