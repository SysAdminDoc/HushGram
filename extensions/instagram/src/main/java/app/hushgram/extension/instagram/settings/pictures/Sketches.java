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

import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import app.hushgram.extension.instagram.settings.pictures.PicturePair.Phone;
import app.hushgram.extension.shared.L10n;

/**
 * The settings rows whose help sheet shows a picture of what they change, by setting key, and the sketch each one
 * draws. Keys are written out rather than taken from the settings class, so this file loads on its own and
 * copies to another app as it is; a test checks each one is a real row on its page.
 * <p>
 * To add a sketch:
 * <ol>
 * <li>Write a method {@code private static void name(Phone p, boolean on)} that draws one frame: the setting off
 * when {@code on} is false (or the first end of a choice's range), on when it's true (or the other end). Keep it
 * short; a frame that looks like a screen the kit already draws calls that ({@link Phone#home},
 * {@link Phone#reel}, {@link Phone#grid}, {@link Phone#chats}).</li>
 * <li>Draw in screen units: the screen is {@link Phone#WIDTH} by {@link Phone#HEIGHT} (84 by 168) with (0, 0) at
 * its top left, the status bar the top {@link Phone#STATUS}, the gesture area the bottom
 * {@link Phone#NAVIGATION}, Instagram's tab bar {@link Phone#TAB_BAR} tall. Anything past the screen's edge is
 * cut off. Simple shapes only, and no text: blocks, lines of text, circles, rings and the kit's bars.</li>
 * <li>Draw the part the setting changes in {@code p.accent} (or {@code p.soft} for a changed surface, or
 * {@link Phone#tint} over what's drawn) and everything else in the quiet {@code p.block}, {@code p.bar} and
 * {@code p.line}. Off and on must differ somewhere a reader can see.</li>
 * <li>Add one line to the table below: {@link #toggle} for a switch, whose frames are labeled Off and On, or
 * {@link #choice} for a list or a slider with the labels of the two ends it shows.</li>
 * </ol>
 * The frames mirror themselves right to left and follow the page's dark, light and black looks, so a sketch does
 * neither.
 */
public final class Sketches {
    /** Draws one frame of a sketch on [phone]: the setting [on], or off. */
    public interface Drawer {
        void draw(Phone phone, boolean on);
    }

    /** A row's sketch, and what its two frames are called when they aren't Off and On. */
    public static final class Sketch {
        public final Drawer drawer;
        /** The first frame's label, or null for Off. */
        @Nullable public final Supplier<CharSequence> off;
        /** The second frame's label, or null for On. */
        @Nullable public final Supplier<CharSequence> on;

        public Sketch(Drawer drawer, @Nullable Supplier<CharSequence> off, @Nullable Supplier<CharSequence> on) {
            this.drawer = drawer;
            this.off = off;
            this.on = on;
        }
    }

    private static final Map<String, Sketch> BY_KEY = new LinkedHashMap<>();

    static {
        // Liquid glass: the floating pill.
        choice("hushgram_glass_tab_bar_height", Sketches::tabBarHeight,
                () -> L10n.t("Slim"), () -> L10n.t("Extra tall"));
        choice("hushgram_glass_tab_bar_corners", Sketches::tabBarCorners,
                () -> L10n.t("Standard"), () -> L10n.t("Fully round"));
        choice("hushgram_glass_tab_bar_lift", Sketches::tabBarLift,
                () -> L10n.t("Standard"), () -> L10n.t("More"));
        choice("hushgram_glass_tab_bar_side_margin_percent", Sketches::sideMargin,
                () -> L10n.f("%1$d%%", 0), () -> L10n.f("%1$d%%", 300));
        toggle("hushgram_glass_tab_bar_float", Sketches::contentBehindTabBar);
        toggle("hushgram_glass_tab_bar_search_in_pill", Sketches::searchInPill);
        toggle("hushgram_glass_tab_bar_material", Sketches::materialLook);
        toggle("hushgram_glass_tab_bar_reels_behind", Sketches::reelsBehindTabBar);
        // Tab bar.
        toggle("hushgram_glass_tab_bar_hide_on_scroll", Sketches::hideTabBarOnScroll);
        // Full screen, on each page that has it.
        toggle("hushgram_full_screen_home", Sketches::fullScreenHome);
        toggle("hushgram_full_screen_reels", Sketches::fullScreenReels);
        toggle("hushgram_full_screen_explore", Sketches::fullScreenExplore);
        toggle("hushgram_full_screen_messages", Sketches::fullScreenMessages);
        // Feed.
        toggle("hushgram_hide_feed_header_line", Sketches::hideLineUnderNames);
        toggle("hushgram_expand_captions", Sketches::expandCaptions);
        // Stories.
        toggle("hushgram_story_ring", Sketches::storyRingSize);
        choice("hushgram_story_ring_color", Sketches::storyRingColor,
                () -> L10n.t("Instagram's colors"), () -> L10n.t("Custom"));
        // Layout.
        toggle("hushgram_accent_color", Sketches::accentColor);
        // Reels: the seek bar's looks and the comment bar.
        toggle("hushgram_reel_seek_thumb", Sketches::roundSeekHandle);
        toggle("hushgram_big_reel_seek_bar", Sketches::biggerSeekBar);
        toggle("hushgram_dm_reel_seek_bar", Sketches::dmSeekBar);
        toggle("hushgram_reel_seek_on_gesture_line", Sketches::seekBarOnGestureLine);
        toggle("hushgram_hide_reel_comment_bar_everywhere", Sketches::hideReelCommentBar);
    }

    private Sketches() {
    }

    private static void toggle(String key, Drawer drawer) {
        BY_KEY.put(key, new Sketch(drawer, null, null));
    }

    private static void choice(String key, Drawer drawer, Supplier<CharSequence> first, Supplier<CharSequence> second) {
        BY_KEY.put(key, new Sketch(drawer, first, second));
    }

    /** [key]'s sketch, or null for a row without one. */
    @Nullable
    public static Sketch of(@Nullable String key) {
        return key == null ? null : BY_KEY.get(key);
    }

    /** Every key with a sketch, in the table's order. */
    public static Set<String> keys() {
        return Collections.unmodifiableSet(BY_KEY.keySet());
    }

    // The pill. Each runs the feed down behind it, as a floating pill has it, with the gesture line under it.

    private static final float PILL_TOP = 141;
    private static final float PILL_BOTTOM = 159;
    private static final float GESTURE = 164;

    /** A slim pill, then an extra tall one. */
    private static void tabBarHeight(Phone p, boolean on) {
        p.home(HEIGHT);
        float tall = on ? 26 : 12;
        p.pill(5, PILL_BOTTOM - tall, WIDTH - 5, PILL_BOTTOM, 4, true, Phone.ALL_TABS);
        p.gestureLine(GESTURE, p.line);
    }

    /** The pill's standard corners, then fully round ends. */
    private static void tabBarCorners(Phone p, boolean on) {
        p.home(HEIGHT);
        p.pill(5, PILL_TOP, WIDTH - 5, PILL_BOTTOM, on ? 9 : 3, true, Phone.ALL_TABS);
        p.gestureLine(GESTURE, p.line);
    }

    /** The pill just above the gesture line, then lifted with room under it. */
    private static void tabBarLift(Phone p, boolean on) {
        p.home(HEIGHT);
        float bottom = on ? PILL_BOTTOM - 10 : PILL_BOTTOM;
        p.pill(5, bottom - 18, WIDTH - 5, bottom, 4, true, Phone.ALL_TABS);
        p.gestureLine(GESTURE, p.line);
    }

    /** The pill from edge to edge, then with wide margins at its sides. */
    private static void sideMargin(Phone p, boolean on) {
        p.home(HEIGHT);
        float side = on ? 14 : 1;
        p.pill(side, PILL_TOP, WIDTH - side, PILL_BOTTOM, 4, true, Phone.ALL_TABS);
        p.gestureLine(GESTURE, p.line);
    }

    /** The feed stopping at the bar's band, then running on behind the pill. */
    private static void contentBehindTabBar(Phone p, boolean on) {
        float band = PILL_TOP - 4;
        p.home(on ? HEIGHT : band);
        if (on) p.tint(band, HEIGHT);
        else p.rect(0, band, WIDTH, HEIGHT, 0, p.bar);
        p.pill(5, PILL_TOP, WIDTH - 5, PILL_BOTTOM, 4, false, Phone.ALL_TABS);
        p.gestureLine(GESTURE, p.line);
    }

    /** Search in a circle of its own beside the pill, then back in the pill. */
    private static void searchInPill(Phone p, boolean on) {
        p.home(HEIGHT);
        if (on) {
            p.pill(5, PILL_TOP, WIDTH - 5, PILL_BOTTOM, 9, false, Phone.ALL_TABS, Phone.SEARCH);
        } else {
            p.pill(5, PILL_TOP, WIDTH - 25, PILL_BOTTOM, 9, false, Phone.TABS_BUT_SEARCH);
            float middle = (PILL_TOP + PILL_BOTTOM) / 2f;
            p.circle(WIDTH - 14, middle, 9, p.soft);
            p.ring(WIDTH - 14, middle, 9, 0.7f, p.accent);
            p.tab(Phone.SEARCH, WIDTH - 14, middle, p.accent);
        }
        p.gestureLine(GESTURE, p.line);
    }

    /** The glass pill with its highlight, then the solid Material bar with its round marker. */
    private static void materialLook(Phone p, boolean on) {
        p.home(HEIGHT);
        float middle = (PILL_TOP + PILL_BOTTOM) / 2f;
        float slot = (WIDTH - 10) / 5f;
        float home = 5 + slot / 2f;
        if (on) {
            p.rect(5, PILL_TOP, WIDTH - 5, PILL_BOTTOM, 9, p.soft);
            p.rect(home - 6, middle - 6, home + 6, middle + 6, 6, p.accent);
            p.tabs(5, WIDTH - 5, middle, Phone.ALL_TABS, p.accent, Phone.HOME, p.screen);
        } else {
            p.rect(5, PILL_TOP, WIDTH - 5, PILL_BOTTOM, 9, p.bar);
            p.outline(5, PILL_TOP, WIDTH - 5, PILL_BOTTOM, 9, 0.7f, p.line);
            p.rect(home - 7, middle - 7, home + 7, middle + 7, 7, p.block);
            p.tabs(5, WIDTH - 5, middle, Phone.ALL_TABS, p.line, -1, 0);
        }
        p.gestureLine(GESTURE, p.line);
    }

    /** The reel ending above the bar's band, then running on behind the pill, its buttons kept above it. */
    private static void reelsBehindTabBar(Phone p, boolean on) {
        float band = PILL_TOP - 4;
        p.reel(0, on ? HEIGHT : band, band);
        if (on) p.tint(band, HEIGHT);
        else p.rect(0, band, WIDTH, HEIGHT, 0, p.bar);
        p.statusBar(false);
        p.pill(5, PILL_TOP, WIDTH - 5, PILL_BOTTOM, 4, false, Phone.ALL_TABS);
        p.gestureLine(GESTURE, p.line);
    }

    /** Instagram's tab bar in place, then slid down out of the way. */
    private static void hideTabBarOnScroll(Phone p, boolean on) {
        float tabs = HEIGHT - NAVIGATION - TAB_BAR;
        p.home(on ? HEIGHT : tabs);
        if (on) {
            p.tabBar(tabs + 8, true);
            p.chevronDown(WIDTH / 2f, tabs + 4, p.accent);
        } else {
            p.tabBar(tabs, true);
        }
        p.navigationBar(false);
    }

    // Full screen: the status and navigation bars in the accent, then gone, the screen running into their room.

    /** Where a full screen page starts, and where its tab bar does. */
    private static float pageTop(boolean on) {
        return on ? 0 : STATUS;
    }

    private static float tabsTop(boolean on) {
        return on ? HEIGHT - TAB_BAR : HEIGHT - NAVIGATION - TAB_BAR;
    }

    private static void systemBars(Phone p, boolean on) {
        if (on) return;
        p.statusBar(true);
        p.navigationBar(true);
    }

    private static void fullScreenHome(Phone p, boolean on) {
        p.topBar(pageTop(on));
        p.feed(pageTop(on) + 11, tabsTop(on));
        p.tabBar(tabsTop(on), false);
        systemBars(p, on);
    }

    private static void fullScreenReels(Phone p, boolean on) {
        p.reel(pageTop(on), tabsTop(on), tabsTop(on));
        p.tabBar(tabsTop(on), false);
        systemBars(p, on);
    }

    private static void fullScreenExplore(Phone p, boolean on) {
        p.searchBox(pageTop(on));
        p.grid(pageTop(on) + 10, tabsTop(on));
        p.tabBar(tabsTop(on), false);
        systemBars(p, on);
    }

    private static void fullScreenMessages(Phone p, boolean on) {
        p.chats(pageTop(on), on ? HEIGHT : HEIGHT - NAVIGATION);
        systemBars(p, on);
    }

    // Feed.

    /** A post's name with the line under it in the accent, then the name alone. */
    private static void hideLineUnderNames(Phone p, boolean on) {
        p.statusBar(false);
        p.topBar(STATUS);
        for (float post = 22; post < HEIGHT; post += 76) {
            p.circle(9, post + 6, 5, p.block);
            if (on) {
                p.text(18, post + 6, 30, p.line);
            } else {
                p.text(18, post + 3.5f, 30, p.line);
                p.text(18, post + 8.5f, 22, p.accent);
            }
            p.rect(0, post + 14, WIDTH, post + 62, 0, p.block);
            p.text(4, post + 67, 56, p.line);
        }
    }

    /** Two lines of caption cut off at "more", then the whole caption. */
    private static void expandCaptions(Phone p, boolean on) {
        p.statusBar(false);
        p.topBar(STATUS);
        float post = STATUS + 12;
        p.circle(7, post + 5, 3, p.block);
        p.text(13, post + 5, 22, p.line);
        p.rect(0, post + 10, WIDTH, post + 62, 0, p.block);
        float caption = post + 68;
        int lines = on ? 6 : 2;
        for (int at = 0; at < lines; at++) {
            p.text(4, caption + at * 5, at == lines - 1 ? 40 : 74, on ? p.accent : p.line);
        }
        if (!on) more(p, 47, caption + 5);
        p.feed(caption + lines * 5 + 4, HEIGHT);
    }

    /** Instagram's "more" at the end of a cut caption, from [left] on [middle], bold in the accent. */
    static void more(Phone p, float left, float middle) {
        p.rect(left, middle - 1.6f, left + 13, middle + 1.6f, 1.6f, p.accent);
    }

    // Stories.

    /** Instagram's small rings in the stories row, then bigger ones. */
    private static void storyRingSize(Phone p, boolean on) {
        float radius = on ? 10 : 6.5f;
        storiesOnHome(p, radius, on ? 4 : 6, new int[]{on ? p.accent : p.line}, 1);
    }

    /** The rings in Instagram's colors, its orange, pink and purple, then in the one picked. */
    private static void storyRingColor(Phone p, boolean on) {
        storiesOnHome(p, 8, 5, on ? new int[]{p.accent} : Phone.RING_GRADIENT, 1.4f);
    }

    private static void storiesOnHome(Phone p, float radius, int count, int[] ring, float thick) {
        p.statusBar(false);
        p.topBar(STATUS);
        float middle = STATUS + 13 + radius;
        p.stories(middle, radius, count, ring, thick);
        float tabs = HEIGHT - NAVIGATION - TAB_BAR;
        p.feed(middle + radius + 5, tabs);
        p.tabBar(tabs, false);
        p.navigationBar(false);
    }

    // Layout.

    /** A profile's Follow button and link in Instagram's own blue, then in the color picked. */
    private static void accentColor(Phone p, boolean on) {
        int blue = on ? p.picked : Phone.INSTAGRAM_BLUE;
        p.statusBar(false);
        p.circle(14, 22, 9, p.block);
        for (int stat = 0; stat < 3; stat++) {
            p.text(31 + stat * 17, 19, 8, p.line);
            p.text(29 + stat * 17, 24, 12, p.block);
        }
        p.text(6, 37, 26, p.line);
        p.text(6, 42, 46, p.block);
        p.text(6, 47, 30, blue);
        p.rect(5, 52, WIDTH - 5, 61, 3, blue);
        float tabs = HEIGHT - NAVIGATION - TAB_BAR;
        p.grid(66, tabs);
        p.tabBar(tabs, false);
        p.navigationBar(false);
    }

    // Reels.

    /** A reel over Instagram's tab bar, answering where its seek bar runs. */
    private static float reelOverTabBar(Phone p) {
        float tabs = HEIGHT - NAVIGATION - TAB_BAR;
        p.reel(0, tabs, tabs - 6);
        p.statusBar(false);
        p.tabBar(tabs, false);
        p.navigationBar(false);
        return tabs - 3;
    }

    /** Instagram's thin seek bar on [seek], a third played. */
    private static void thinSeekBar(Phone p, float seek) {
        p.rect(0, seek - 0.6f, WIDTH, seek + 0.6f, 0, p.bar);
        p.rect(0, seek - 0.6f, 30, seek + 0.6f, 0, p.line);
    }

    /** The thin seek bar, then with a round handle to drag. */
    private static void roundSeekHandle(Phone p, boolean on) {
        float seek = reelOverTabBar(p);
        thinSeekBar(p, seek);
        if (on) p.circle(30, seek, 2.6f, p.accent);
    }

    /** The thin seek bar, then a thick one with a handle and the time over a dark fade. */
    private static void biggerSeekBar(Phone p, boolean on) {
        float seek = reelOverTabBar(p);
        if (!on) {
            thinSeekBar(p, seek);
            return;
        }
        p.rect(0, seek - 9, WIDTH, seek + 3, 0, p.bar);
        p.text(4, seek - 5, 14, p.accent);
        p.rect(4, seek - 1.4f, WIDTH - 4, seek + 1.4f, 1.4f, p.soft);
        p.rect(4, seek - 1.4f, 32, seek + 1.4f, 1.4f, p.accent);
        p.circle(32, seek, 3, p.accent);
    }

    /** The thin seek bar, then a chat video's: a hairline, a big handle and the time above. */
    private static void dmSeekBar(Phone p, boolean on) {
        float seek = reelOverTabBar(p);
        if (!on) {
            thinSeekBar(p, seek);
            return;
        }
        p.text(4, seek - 6, 14, p.accent);
        p.rect(4, seek - 0.4f, WIDTH - 4, seek + 0.4f, 0.4f, p.line);
        p.rect(4, seek - 0.4f, 32, seek + 0.4f, 0.4f, p.accent);
        p.circle(32, seek, 3.8f, p.accent);
    }

    /**
     * A reel to the bottom of the screen, its seek bar well above the gesture line, then just above it with a
     * small gap left. Drawn thicker than the real bar so the move reads on a phone.
     */
    private static void seekBarOnGestureLine(Phone p, boolean on) {
        p.reel(0, HEIGHT, HEIGHT - 26);
        p.statusBar(false);
        float seek = on ? GESTURE - 5.5f : GESTURE - 17;
        p.rect(4, seek - 1.3f, WIDTH - 4, seek + 1.3f, 1.3f, p.soft);
        p.rect(4, seek - 1.3f, 30, seek + 1.3f, 1.3f, p.accent);
        p.circle(30, seek, 2.8f, p.accent);
        p.gestureLine(GESTURE, p.line);
    }

    /** The Add a comment bar under a reel in the accent, then gone, the reel taking its room. */
    private static void hideReelCommentBar(Phone p, boolean on) {
        float tabs = HEIGHT - NAVIGATION - TAB_BAR;
        float video = on ? tabs : tabs - 11;
        p.reel(0, video, video - 2);
        p.statusBar(false);
        if (!on) {
            p.rect(4, video + 2, WIDTH - 4, tabs - 2, 3.5f, p.soft);
            p.circle(9, video + 5.5f, 2.2f, p.accent);
            p.text(14, video + 5.5f, 26, p.accent);
        }
        p.tabBar(tabs, false);
        p.navigationBar(false);
    }
}
