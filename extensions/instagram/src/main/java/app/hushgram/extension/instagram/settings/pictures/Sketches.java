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

import java.text.NumberFormat;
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
 * {@link Phone#reel}, {@link Phone#grid}, {@link Phone#chats}). Reels' sketches live in {@link ReelSketches}
 * and the glass and blur ones in {@link GlassSketches}, package-private there.</li>
 * <li>Draw in screen units: the screen is {@link Phone#WIDTH} by {@link Phone#HEIGHT} (84 by 168) with (0, 0) at
 * its top left, the status bar the top {@link Phone#STATUS}, the gesture area the bottom
 * {@link Phone#NAVIGATION}, Instagram's tab bar {@link Phone#TAB_BAR} tall. Anything past the screen's edge is
 * cut off. Simple shapes only, and no text: blocks, lines of text, circles, rings and the kit's bars. Blur is
 * faked with {@link Phone#frost}, {@link Phone#glass} and {@link Phone#glow}.</li>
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
        choice("hushgram_glass_tab_bar_pill_side", Sketches::pillSide, () -> L10n.t("Middle"), () -> L10n.t("Right"));
        toggle("hushgram_glass_tab_bar_float", Sketches::contentBehindTabBar);
        toggle("hushgram_glass_tab_bar_search_in_pill", Sketches::searchInPill);
        toggle("hushgram_glass_tab_bar_material", Sketches::materialLook);
        toggle("hushgram_glass_tab_bar_reels_behind", Sketches::reelsBehindTabBar);
        toggle("hushgram_glass_tab_bar_stretch", GlassSketches::stretchBetweenTabs);
        toggle("hushgram_glass_tab_bar_refract", GlassSketches::bendLightAtEdges);
        toggle("hushgram_glass_tab_bar_keep_size", GlassSketches::keepPillFullSize);
        toggle("hushgram_glass_tab_bar_hold_lens", GlassSketches::lensUnderFinger);
        toggle("hushgram_glass_tab_bar_shrink_on_scroll", GlassSketches::shrinkPillOnScroll);
        // Liquid glass: Home, reels, stories and Activity.
        toggle("hushgram_glass_screen_edges", GlassSketches::frostedHomeEdges);
        toggle("hushgram_glass_reel_edges", GlassSketches::frostedReelEdges);
        toggle("hushgram_glass_story_edges", GlassSketches::frostedStoryEdges);
        toggle("hushgram_glass_activity_edges", GlassSketches::frostedActivityEdges);
        toggle("hushgram_see_through_home_top_bar", GlassSketches::seeThroughTopBar);
        toggle("hushgram_glass_screen_top_bars", GlassSketches::glassScreenTopBars);
        toggle("hushgram_glass_soft_fade", GlassSketches::softFade);
        toggle("hushgram_glass_chat_box_rim", Sketches::rimAroundMessageBar);
        toggle("hushgram_glass_menus", Sketches::glassMenus);
        toggle("hushgram_glass_menu_rim", Sketches::brighterMenuRim);
        toggle("hushgram_glass_dialogs", Sketches::glassDialogs);
        toggle("hushgram_blur_reel_bars", GlassSketches::blurReelBars);
        // Tab bar.
        toggle("hushgram_glass_tab_bar_hide_on_scroll", Sketches::hideTabBarOnScroll);
        toggle("hushgram_toasts_above_tab_bar", Sketches::toastsAboveTabBar);
        toggle("hushgram_instagram_toasts_above_tab_bar", Sketches::instagramToastsAboveTabBar);
        choice("hushgram_tab_icon_size", Sketches::tabIconSize,
                () -> L10n.t("Instagram's size"), () -> percent(150));
        toggle("hushgram_tab_names", Sketches::tabNames);
        // Full screen, on each page that has it.
        toggle("hushgram_full_screen_home", Sketches::fullScreenHome);
        toggle("hushgram_full_screen_reels", Sketches::fullScreenReels);
        toggle("hushgram_see_through_status_bar_reels", Sketches::seeThroughStatusBarReels);
        toggle("hushgram_reels_light_bars", Sketches::lightBarsOnReels);
        toggle("hushgram_full_screen_explore", Sketches::fullScreenExplore);
        toggle("hushgram_full_screen_messages", Sketches::fullScreenMessages);
        // Feed.
        toggle("hushgram_feed_seek_bar", Sketches::feedSeekBar);
        toggle("hushgram_feed_speed_button", Sketches::feedSpeedButton);
        toggle("hushgram_rounded_post_corners", Sketches::roundedPostCorners);
        toggle("hushgram_rounded_reel_corners", ReelSketches::roundedReelCorners);
        toggle("hushgram_rounded_story_corners", Sketches::roundedStoryCorners);
        toggle("hushgram_inset_rounded_media", Sketches::insetRoundedMedia);
        toggle("hushgram_slim_story_reply_bar", Sketches::slimStoryReplyBar);
        toggle("hushgram_story_font_stickers", Sketches::storyFontStickers);
        toggle("hushgram_hide_feed_header_line", Sketches::hideLineUnderNames);
        BY_KEY.put("hushgram_feed_header_line_hidden", new Sketch(Sketches::whatToHideUnderNames, null,
                Sketches::songAndPlace));
        toggle("hushgram_expand_captions", Sketches::expandCaptions);
        choice("hushgram_caption_lines", Sketches::captionLines, () -> L10n.t("1 line"), () -> L10n.t("Whole caption"));
        toggle("hushgram_hide_feed_hashtags", Sketches::hideFeedHashtags);
        toggle("hushgram_feed_caption_in_place", Sketches::captionInPlace);
        // Stories.
        toggle("hushgram_story_ring", Sketches::storyRingSize);
        choice("hushgram_story_ring_color", Sketches::storyRingColor,
                () -> L10n.t("Instagram's colors"), () -> L10n.t("Custom"));
        choice("hushgram_story_ring_thickness", Sketches::storyRingThickness, () -> percent(50), () -> percent(200));
        toggle("hushgram_hide_other_story_rings", Sketches::hideOtherStoryRings);
        toggle("hushgram_hide_highlight_rings", Sketches::hideHighlightRings);
        choice("hushgram_story_buttons_place", Sketches::storyButtonsPlace,
                () -> L10n.t("In the header"), () -> L10n.t("In the story menu"));
        toggle("hushgram_story_scrubber", Sketches::storyScrubber);
        toggle("hushgram_story_seek_bar", Sketches::storySeekBar);
        toggle("hushgram_ios_shared_post_look", Sketches::iosSharedPostLook);
        choice("hushgram_ios_shared_post_name_size_percent", Sketches::sharedPostNameSize,
                () -> percent(50), () -> percent(150));
        toggle("hushgram_story_highlight_cover", Sketches::storyHighlightCover);
        toggle("hushgram_story_song_save", Sketches::storySongSave);
        // Notifications.
        toggle("hushgram_clear_notifications", Sketches::clearAllNotifications);
        // Messages.
        toggle("hushgram_voice_changer", Sketches::voiceChanger);
        // Profiles.
        toggle("hushgram_likes_shortcut", Sketches::likesShortcut);
        toggle("hushgram_liked_feed", Sketches::likedFeed);
        toggle("hushgram_saved_tile_unsave", Sketches::savedTileUnsave);
        // Layout.
        toggle("hushgram_phone_width_in_landscape", Sketches::phoneWidthInLandscape);
        toggle("hushgram_accent_color", Sketches::accentColor);
        toggle("hushgram_accent_badges", Sketches::accentBadges);
        toggle("hushgram_accent_reel_text", ReelSketches::accentReelText);
        // Reels: the captions and the line under names.
        toggle("hushgram_expand_reel_captions", ReelSketches::expandReelCaptions);
        choice("hushgram_reel_caption_lines", ReelSketches::reelCaptionLines,
                () -> L10n.t("1 line"), () -> L10n.t("Whole caption"));
        toggle("hushgram_hide_reel_hashtags", ReelSketches::hideReelHashtags);
        toggle("hushgram_reel_caption_in_place", ReelSketches::reelCaptionInPlace);
        toggle("hushgram_hide_reel_header_line", ReelSketches::hideReelHeaderLine);
        BY_KEY.put("hushgram_reel_header_line_hidden", new Sketch(ReelSketches::whatToHideUnderNames, null,
                Sketches::songAndPlace));
        // Reels: the buttons beside a reel.
        toggle("hushgram_hide_reel_like_button", ReelSketches::hideLikeButton);
        toggle("hushgram_hide_reel_comment_button", ReelSketches::hideCommentButton);
        toggle("hushgram_hide_reel_save_button", ReelSketches::hideSaveButton);
        toggle("hushgram_hide_reel_more_button", ReelSketches::hideMoreButton);
        toggle("hushgram_reel_buttons_in_a_row", ReelSketches::buttonsInARow);
        choice("hushgram_reel_row_lower", ReelSketches::lowerButtonRow,
                () -> L10n.f("%1$d dp", 0), () -> L10n.f("%1$d dp", 48));
        toggle("hushgram_reel_name_shadow", ReelSketches::nameShadow);
        toggle("hushgram_reel_interested_button", ReelSketches::iconOverMore);
        // Reels: how a reel fits the screen.
        toggle("hushgram_fill_reel_screen", ReelSketches::fillTheScreen);
        toggle("hushgram_fit_reel_screen", ReelSketches::showWholeReel);
        choice("hushgram_reel_tab_bar_gap", ReelSketches::spaceAboveTabBar,
                () -> L10n.f("%1$d dp", 0), () -> L10n.f("%1$d dp", 60));
        toggle("hushgram_reel_zoom_stays", ReelSketches::keepTheZoom);
        // Reels: the seek bar's looks and the comment bar.
        toggle("hushgram_reel_seek_line_up", ReelSketches::lineUpSeekBar);
        toggle("hushgram_reel_seek_thumb", Sketches::roundSeekHandle);
        toggle("hushgram_big_reel_seek_bar", Sketches::biggerSeekBar);
        toggle("hushgram_dm_reel_seek_bar", Sketches::dmSeekBar);
        toggle("hushgram_reel_seek_on_gesture_line", Sketches::seekBarOnGestureLine);
        toggle("hushgram_hide_reel_seek_bar", ReelSketches::hideSeekBar);
        toggle("hushgram_hide_reel_comment_bar", Sketches::hideReelCommentBar);
        toggle("hushgram_hide_reel_comment_bar_everywhere", Sketches::hideReelCommentBar);
        toggle("hushgram_hide_reel_social_footer", Sketches::hideReelSocialFooter);
        // Explore.
        toggle("hushgram_search_date_button", Sketches::searchDateButton);
        toggle("hushgram_search_box_room", Sketches::searchBoxRoom);
        // Playback.
        toggle("hushgram_replay_button", Sketches::replayButton);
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

    /** [value] percent, written the way the language writes a percentage, as the rows' own choices are. */
    static CharSequence percent(int value) {
        return NumberFormat.getPercentInstance(L10n.locale()).format(value / 100.0);
    }

    /** The two parts the line under names loses in its second frame, as its list names them. */
    static CharSequence songAndPlace() {
        return L10n.isolate(L10n.t("Song")) + ", " + L10n.isolate(L10n.t("Place"));
    }

    // The pill. Each runs the feed down behind it, as a floating pill has it, with the gesture line under it.

    static final float PILL_TOP = 141;
    static final float PILL_BOTTOM = 159;
    static final float GESTURE = 164;
    /** The top of Instagram's tab bar over the navigation bar. */
    static final float TABS = HEIGHT - NAVIGATION - TAB_BAR;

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

    /** A narrow liquid pill and Search's circle in the middle, then against the right side within a thumb's reach (#1133). */
    private static void pillSide(Phone p, boolean on) {
        p.home(HEIGHT);
        float wide = 55;
        float left = on ? WIDTH - 5 - wide : (WIDTH - wide) / 2f;
        float middle = (PILL_TOP + PILL_BOTTOM) / 2f;
        float circle = left + wide - 9;
        p.pill(left, PILL_TOP, left + wide - 20, PILL_BOTTOM, 9, false, Phone.TABS_BUT_SEARCH);
        p.circle(circle, middle, 9, p.soft);
        p.tab(Phone.SEARCH, circle, middle, p.line);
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

    /** A toast on Android's dark card well above the tab bar, then just above it, in the bar's look. */
    private static void toastsAboveTabBar(Phone p, boolean on) {
        float tabs = HEIGHT - NAVIGATION - TAB_BAR;
        p.home(tabs);
        p.tabBar(tabs, false);
        float wide = 44;
        float left = (WIDTH - wide) / 2f;
        float top = on ? tabs - 12 : tabs - 34;
        if (on) p.glass(left, top, left + wide, top + 9, 4.5f);
        else p.rect(left, top, left + wide, top + 9, 4.5f, p.line);
        p.text(left + 7, top + 4.5f, wide - 14, on ? p.accent : p.block);
        p.navigationBar(false);
    }

    /** Instagram's own message on its dark box in the middle of the screen, then just above the tab bar in its look (#1084). */
    private static void instagramToastsAboveTabBar(Phone p, boolean on) {
        float tabs = HEIGHT - NAVIGATION - TAB_BAR;
        p.home(tabs);
        p.tabBar(tabs, false);
        float wide = on ? 44 : 52;
        float left = (WIDTH - wide) / 2f;
        float top = on ? tabs - 12 : (HEIGHT - 12) / 2f;
        if (on) p.glass(left, top, left + wide, top + 9, 4.5f);
        else p.rect(left, top, left + wide, top + 12, 2, p.line);
        p.text(left + 7, top + (on ? 4.5f : 6), wide - 14, on ? p.accent : p.block);
        p.navigationBar(false);
    }

    /** A chat's glass message bar lost on a busy chat, then with a clear rim round it in the accent (D#966). */
    private static void rimAroundMessageBar(Phone p, boolean on) {
        float bottom = HEIGHT - NAVIGATION;
        p.rect(0, STATUS, WIDTH, bottom, 0, p.block);
        p.rect(30, 30, 78, 40, 5, p.line);
        p.rect(6, 50, 54, 60, 5, p.screen);
        p.rect(30, 70, 78, 80, 5, p.line);
        p.rect(6, 90, 50, 100, 5, p.screen);
        float top = bottom - 20;
        p.glass(6, top, WIDTH - 6, top + 14, 7);
        if (on) p.outline(6, top, WIDTH - 6, top + 14, 7, 1.2f, p.accent);
        p.text(13, top + 7, 30, p.line);
        p.statusBar(false);
        p.navigationBar(false);
    }

    /** One of HushGram's menus open over the feed on a solid panel, then on a pane of glass with the feed soft behind it (#966). */
    private static void glassMenus(Phone p, boolean on) {
        p.home(HEIGHT - NAVIGATION);
        float left = 30;
        float top = 22;
        float right = WIDTH - 6;
        float bottom = top + 42;
        if (on) p.glass(left, top, right, bottom, 6);
        else p.rect(left, top, right, bottom, 2, p.bar);
        for (int line = 0; line < 3; line++) p.text(left + 6, top + 8 + line * 13, 30, p.line);
        p.statusBar(false);
        p.navigationBar(false);
    }

    /** A glass menu open over the screen with a faint edge, then with a brighter, wider rim in the accent (D#966). */
    private static void brighterMenuRim(Phone p, boolean on) {
        p.home(HEIGHT - NAVIGATION);
        float left = 30;
        float top = 22;
        float right = WIDTH - 6;
        float bottom = top + 42;
        p.glass(left, top, right, bottom, 6);
        if (on) p.outline(left, top, right, bottom, 6, 1.2f, p.accent);
        for (int line = 0; line < 3; line++) p.text(left + 6, top + 8 + line * 13, 30, p.line);
        p.statusBar(false);
        p.navigationBar(false);
    }

    /** One of HushGram's questions over a dimmed feed on a solid panel, then on rounded glass (D#1075). */
    private static void glassDialogs(Phone p, boolean on) {
        p.home(HEIGHT - NAVIGATION);
        p.rect(0, 0, WIDTH, HEIGHT, 0, 0x66000000);
        float left = 10;
        float top = 64;
        float right = WIDTH - 10;
        float bottom = top + 40;
        if (on) p.glass(left, top, right, bottom, 7);
        else p.rect(left, top, right, bottom, 3, p.block);
        p.text(left + 8, top + 10, 40, p.line);
        p.rect(right - 52, bottom - 14, right - 30, bottom - 6, 3, p.bar);
        p.rect(right - 26, bottom - 14, right - 6, bottom - 6, 3, p.accent);
        p.statusBar(false);
        p.navigationBar(false);
    }

    /** The tab bar's icons at Instagram's size, then half as big again. */
    private static void tabIconSize(Phone p, boolean on) {
        p.home(TABS);
        p.rect(0, TABS, WIDTH, TABS + TAB_BAR, 0, p.bar);
        p.tabs(0, WIDTH, TABS + TAB_BAR / 2f, Phone.ALL_TABS, p.accent, -1, 0, on ? 1.5f : 1);
        p.navigationBar(false);
    }

    /** The tab bar's icons alone, then each a little higher with its name under it (#1038). */
    private static void tabNames(Phone p, boolean on) {
        p.home(TABS);
        p.rect(0, TABS, WIDTH, TABS + TAB_BAR, 0, p.bar);
        float middle = TABS + TAB_BAR / 2f;
        p.tabs(0, WIDTH, on ? middle - 2 : middle, Phone.ALL_TABS, p.line, -1, 0);
        if (on) {
            float slot = WIDTH / (float) Phone.ALL_TABS.length;
            for (int at = 0; at < Phone.ALL_TABS.length; at++) {
                p.text(slot * (at + 0.5f) - 4, middle + 3.6f, 8, p.accent);
            }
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

    /**
     * A reel between the Reels tab's status bar, tab bar and navigation bar, then with those three in the light look
     * the other tabs wear, in the accent (#1173).
     */
    private static void lightBarsOnReels(Phone p, boolean on) {
        float tabs = tabsTop(false);
        p.reel(STATUS, tabs, tabs);
        p.statusBar(on);
        p.tabBar(tabs, on);
        p.navigationBar(on);
    }

    /**
     * A reel stopping under the status bar, then running up behind the clock under a shade in the accent, with the
     * Reels top bar still below the clock (discussion #1078).
     */
    private static void seeThroughStatusBarReels(Phone p, boolean on) {
        float tabs = tabsTop(false);
        p.reel(on ? 0 : STATUS, tabs, tabs);
        if (on) p.tint(0, STATUS);
        p.statusBar(false);
        p.text(6, STATUS + 5, 16, p.line);
        p.circle(77, STATUS + 5, 2, p.line);
        p.tabBar(tabs, false);
        p.navigationBar(false);
    }

    private static void fullScreenExplore(Phone p, boolean on) {
        p.searchBox(pageTop(on));
        p.grid(pageTop(on) + 10, tabsTop(on));
        p.tabBar(tabsTop(on), false);
        systemBars(p, on);
    }

    /**
     * Search results under their search box and three dots, then with a calendar in the accent between
     * the box, which gives it room, and the dots.
     */
    private static void searchDateButton(Phone p, boolean on) {
        p.statusBar(false);
        float top = STATUS;
        p.rect(4, top + 1, on ? WIDTH - 21 : WIDTH - 12, top + 8, 3.5f, p.block);
        for (int dot = -1; dot <= 1; dot++) p.circle(WIDTH - 6, top + 4.5f + dot * 1.8f, 0.7f, p.line);
        if (on) {
            p.outline(WIDTH - 18, top + 1.6f, WIDTH - 11, top + 7.6f, 1, 0.8f, p.accent);
            p.rect(WIDTH - 18, top + 1.6f, WIDTH - 11, top + 3.4f, 0.5f, p.accent);
        }
        float tabs = HEIGHT - NAVIGATION - TAB_BAR;
        p.grid(top + 11, tabs);
        p.tabBar(tabs, false);
        p.navigationBar(false);
    }

    /**
     * Search's box right under the status bar with the rest of its bar empty under it, then in the middle of the bar,
     * outlined in the accent, with as much room above it as under it (#1218).
     */
    private static void searchBoxRoom(Phone p, boolean on) {
        p.statusBar(false);
        float bar = 13;
        float top = STATUS + (on ? 2.5f : 0);
        p.rect(4, top, WIDTH - 14, top + 8, 4, p.block);
        if (on) p.outline(4, top, WIDTH - 14, top + 8, 4, 0.8f, p.accent);
        p.circle(WIDTH - 8, top + 4, 2.4f, p.line);
        float chips = STATUS + bar + 1;
        for (int chip = 0; chip < 4; chip++) p.rect(4 + chip * 20, chips, 21 + chip * 20, chips + 5, 2.5f, p.bar);
        float tabs = HEIGHT - NAVIGATION - TAB_BAR;
        p.grid(chips + 8, tabs);
        p.tabBar(tabs, false);
        p.navigationBar(false);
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

    /**
     * What to hide under names: the line under a post's name with its song and place, which go, and a
     * suggestion, then the suggestion alone.
     */
    private static void whatToHideUnderNames(Phone p, boolean on) {
        p.statusBar(false);
        p.topBar(STATUS);
        for (float post = 22; post < HEIGHT; post += 76) {
            p.circle(9, post + 6, 5, p.block);
            p.text(18, post + 3.5f, 30, p.line);
            headerLine(p, 18, post + 8.5f, on);
            p.rect(0, post + 14, WIDTH, post + 62, 0, p.block);
            p.text(4, post + 67, 56, p.line);
        }
    }

    /**
     * The line under a name from [left] on [middle]: a song (a note and its title) and a place in the accent,
     * then a suggestion, or the suggestion alone when [trimmed]. Dots part them, as Instagram's do.
     */
    static void headerLine(Phone p, float left, float middle, boolean trimmed) {
        if (trimmed) {
            p.text(left, middle, 18, p.line);
            return;
        }
        p.circle(left + 1.3f, middle, 1.3f, p.accent);
        p.text(left + 3.6f, middle, 12, p.accent);
        p.circle(left + 18, middle, 0.7f, p.line);
        p.text(left + 20.5f, middle, 11, p.accent);
        p.circle(left + 34, middle, 0.7f, p.line);
        p.text(left + 36.5f, middle, 18, p.line);
    }

    /** Two lines of caption cut off at "more", then the whole caption. */
    private static void expandCaptions(Phone p, boolean on) {
        captionedPost(p, on ? 6 : 2, on);
    }

    /** One line of caption before "more", then the whole caption. */
    private static void captionLines(Phone p, boolean on) {
        captionedPost(p, on ? 6 : 1, on);
    }

    /** A post with [lines] of caption under it: in the accent when it's [whole], else ending in "more". */
    private static void captionedPost(Phone p, int lines, boolean whole) {
        p.statusBar(false);
        p.topBar(STATUS);
        float post = STATUS + 12;
        p.circle(7, post + 5, 3, p.block);
        p.text(13, post + 5, 22, p.line);
        p.rect(0, post + 10, WIDTH, post + 62, 0, p.block);
        float caption = post + 68;
        for (int at = 0; at < lines; at++) {
            p.text(4, caption + at * 5, at == lines - 1 ? 40 : 74, whole ? p.accent : p.line);
        }
        if (!whole) more(p, 47, caption + (lines - 1) * 5);
        p.feed(caption + lines * 5 + 4, HEIGHT);
    }

    /**
     * A cut caption with the comments sheet risen over the post after "more", its caption row at the top,
     * then the whole caption opened on the post with the posts below moved down (discussion #1168).
     */
    private static void captionInPlace(Phone p, boolean on) {
        if (on) {
            captionedPost(p, 6, true);
            return;
        }
        captionedPost(p, 2, false);
        captionSheet(p);
    }

    /** The comments sheet risen over the screen after "more", the caption's row at its top, then comments. */
    static void captionSheet(Phone p) {
        float sheet = STATUS + 52;
        p.rect(0, sheet, WIDTH, HEIGHT + 6, 6, p.bar);
        p.rect(WIDTH / 2 - 6, sheet + 3, WIDTH / 2 + 6, sheet + 4.2f, 0.6f, p.line);
        float row = sheet + 12;
        p.circle(7, row, 3, p.block);
        for (int at = 0; at < 4; at++) p.text(13, row - 2 + at * 5, at == 3 ? 30 : 64, p.accent);
        for (float comment = row + 26; comment < HEIGHT - 8; comment += 14) {
            p.circle(7, comment, 3, p.block);
            p.text(13, comment - 2, 24, p.line);
            p.text(13, comment + 3, 52, p.line);
        }
    }

    /** Instagram's "more" at the end of a cut caption, from [left] on [middle], bold in the accent. */
    static void more(Phone p, float left, float middle) {
        p.rect(left, middle - 1.6f, left + 13, middle + 1.6f, 1.6f, p.accent);
    }

    /** A caption's lines with #tags in the accent at the ends of them, then the same lines without them. */
    private static void hideFeedHashtags(Phone p, boolean on) {
        p.statusBar(false);
        p.topBar(STATUS);
        float post = STATUS + 12;
        p.circle(7, post + 5, 3, p.block);
        p.text(13, post + 5, 22, p.line);
        p.rect(0, post + 10, WIDTH, post + 62, 0, p.block);
        hashtagCaption(p, 4, post + 68, on);
        p.feed(post + 90, HEIGHT);
    }

    /** Three lines of caption from [left], the first on [top], with #tags after the words unless [hidden]. */
    static void hashtagCaption(Phone p, float left, float top, boolean hidden) {
        p.text(left, top, 44, p.line);
        p.text(left, top + 5, 30, p.line);
        if (hidden) return;
        tag(p, left + 47, top, 13);
        tag(p, left + 62, top, 10);
        tag(p, left + 33, top + 5, 15);
        tag(p, left, top + 10, 12);
        tag(p, left + 15, top + 10, 16);
    }

    /** One #tag from [left] on [middle], [wide] long: a short word in the accent with a bold start. */
    private static void tag(Phone p, float left, float middle, float wide) {
        p.rect(left, middle - 1.6f, left + 2.6f, middle + 1.6f, 0.6f, p.accent);
        p.text(left + 2, middle, wide - 2, p.accent);
    }

    /** A feed video with nothing along its bottom, then a seek bar there, a third played, with its handle. */
    private static void feedSeekBar(Phone p, boolean on) {
        p.statusBar(false);
        p.topBar(STATUS);
        float post = STATUS + 12;
        p.circle(7, post + 5, 3, p.block);
        p.text(13, post + 5, 22, p.line);
        float bottom = post + 74;
        p.rect(0, post + 10, WIDTH, bottom, 0, p.block);
        // A play mark in the video's corner says it's a video in both.
        p.circle(WIDTH - 6, post + 15, 2.4f, p.line);
        if (on) {
            p.rect(0, bottom - 2.4f, WIDTH, bottom, 0, p.soft);
            p.rect(0, bottom - 2.4f, 30, bottom, 0, p.accent);
            p.circle(30, bottom - 1.2f, 3, p.accent);
        }
        p.circle(6, bottom + 6, 1.8f, p.line);
        p.circle(13, bottom + 6, 1.8f, p.line);
        p.circle(20, bottom + 6, 1.8f, p.line);
        p.text(4, bottom + 12, 56, p.line);
        p.feed(bottom + 20, HEIGHT);
    }

    /**
     * A feed video with Instagram's sound button in its bottom corner, then a round speed button beside it, the
     * glyph's dial and hand in the accent (#976).
     */
    private static void feedSpeedButton(Phone p, boolean on) {
        p.statusBar(false);
        p.topBar(STATUS);
        float post = STATUS + 12;
        p.circle(7, post + 5, 3, p.block);
        p.text(13, post + 5, 22, p.line);
        float bottom = post + 74;
        p.rect(0, post + 10, WIDTH, bottom, 0, p.block);
        // The sound button, in both.
        float middle = bottom - 7;
        p.circle(WIDTH - 7, middle, 3.6f, p.line);
        if (on) {
            float x = WIDTH - 17;
            p.circle(x, middle, 3.6f, p.accent);
            p.circle(x, middle, 2.4f, p.block);
            p.rect(x - 0.4f, middle - 2f, x + 0.4f, middle + 0.2f, 0.4f, p.accent);
        }
        p.circle(6, bottom + 6, 1.8f, p.line);
        p.circle(13, bottom + 6, 1.8f, p.line);
        p.circle(20, bottom + 6, 1.8f, p.line);
        p.text(4, bottom + 12, 56, p.line);
        p.feed(bottom + 20, HEIGHT);
    }

    /** A photo's square corners, then rounded ones, the photo outlined in the accent. */
    private static void roundedPostCorners(Phone p, boolean on) {
        p.statusBar(false);
        p.topBar(STATUS);
        for (float post = STATUS + 12; post < HEIGHT; post += 78) {
            p.circle(8, post + 5, 3, p.block);
            p.text(14, post + 5, 22, p.line);
            corners(p, 3, post + 10, WIDTH - 3, post + 62, on);
            p.circle(7, post + 67, 1.8f, p.line);
            p.circle(14, post + 67, 1.8f, p.line);
            p.text(4, post + 72, 50, p.line);
        }
    }

    /**
     * Rounded photos from one edge of the screen to the other, then each drawn a little smaller about its middle,
     * the same amount across and down, with a gap at its left and right (#1003).
     */
    private static void insetRoundedMedia(Phone p, boolean on) {
        p.statusBar(false);
        p.topBar(STATUS);
        float gap = on ? 7 : 0;
        float height = 52 * (WIDTH - 2 * gap) / WIDTH;
        for (float post = STATUS + 12; post < HEIGHT; post += 78) {
            p.circle(8, post + 5, 3, p.block);
            p.text(14, post + 5, 22, p.line);
            float top = post + 10 + (52 - height) / 2;
            if (on) corners(p, gap, top, WIDTH - gap, top + height, true);
            else p.rect(0, top, WIDTH, top + height, 8, p.block);
            p.circle(7, post + 67, 1.8f, p.line);
            p.circle(14, post + 67, 1.8f, p.line);
            p.text(4, post + 72, 50, p.line);
        }
    }

    /** A photo or video from ([left], [top]) to ([right], [bottom]): square, or [rounded] and outlined. */
    static void corners(Phone p, float left, float top, float right, float bottom, boolean rounded) {
        if (!rounded) {
            p.rect(left, top, right, bottom, 0, p.block);
            return;
        }
        p.rect(left, top, right, bottom, 8, p.soft);
        p.outline(left, top, right, bottom, 8, 1.2f, p.accent);
    }

    /** A story's photo to its square corners, then rounded, its progress bar, name and reply box kept whole. */
    private static void roundedStoryCorners(Phone p, boolean on) {
        float bottom = HEIGHT - NAVIGATION - 13;
        corners(p, 2, STATUS + 1, WIDTH - 2, bottom, on);
        p.statusBar(false);
        p.text(5, STATUS + 4, 74, p.line);
        p.circle(9, STATUS + 11, 3, p.line);
        p.text(15, STATUS + 11, 20, p.line);
        p.outline(4, bottom + 3, WIDTH - 22, bottom + 11, 4, 0.7f, p.line);
        p.circle(WIDTH - 15, bottom + 7, 2.2f, p.line);
        p.circle(WIDTH - 7, bottom + 7, 2.2f, p.line);
        p.navigationBar(false);
    }

    /**
     * A story's Send message box in its outline, then without it: a small message square in front of
     * fainter, longer words (#1145). The like and share buttons stay.
     */
    private static void slimStoryReplyBar(Phone p, boolean on) {
        float bottom = HEIGHT - NAVIGATION - 13;
        float middle = bottom + 7;
        p.rect(2, STATUS + 1, WIDTH - 2, bottom, 4, p.block);
        p.statusBar(false);
        p.text(5, STATUS + 4, 74, p.line);
        p.circle(9, STATUS + 11, 3, p.line);
        p.text(15, STATUS + 11, 20, p.line);
        if (on) {
            p.outline(5, middle - 3.5f, 12, middle + 3.5f, 1.8f, 0.7f, p.accent);
            p.text(16, middle, 32, p.soft);
        } else {
            p.outline(4, bottom + 3, WIDTH - 22, bottom + 11, 4, 0.7f, p.line);
            p.text(8, middle, 26, p.line);
        }
        p.circle(WIDTH - 15, middle, 2.2f, p.line);
        p.circle(WIDTH - 7, middle, 2.2f, p.line);
        p.navigationBar(false);
    }

    /**
     * A story being made with a location, a mention and a hashtag sticker on it, their text in
     * Instagram's font, then in the picked one: taller, and in the accent.
     */
    private static void storyFontStickers(Phone p, boolean on) {
        float bottom = HEIGHT - NAVIGATION - 13;
        p.rect(2, STATUS + 1, WIDTH - 2, bottom, 4, p.block);
        p.statusBar(false);
        for (int button = 0; button < 4; button++) p.circle(WIDTH - 9 - button * 10, STATUS + 9, 3, p.line);
        float[] middles = {58, 80, 102};
        float[] widths = {34, 42, 30};
        for (int sticker = 0; sticker < 3; sticker++) {
            float middle = middles[sticker];
            float half = widths[sticker] / 2 + 6;
            p.rect(WIDTH / 2f - half, middle - 6, WIDTH / 2f + half, middle + 6, 6, p.soft);
            p.circle(WIDTH / 2f - half + 6, middle, 2.4f, p.line);
            float left = WIDTH / 2f - half + 11;
            if (on) {
                p.rect(left, middle - 2, left + widths[sticker], middle + 2, 1.6f, p.accent);
            } else {
                p.text(left, middle, widths[sticker], p.line);
            }
        }
        p.outline(4, bottom + 3, WIDTH - 22, bottom + 11, 4, 0.7f, p.line);
        p.circle(WIDTH - 11, bottom + 7, 4, p.line);
        p.navigationBar(false);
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

    /** Thin rings, then thick ones. */
    private static void storyRingThickness(Phone p, boolean on) {
        storiesOnHome(p, 10, 4, new int[]{p.accent}, on ? 2 : 0.5f);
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

    /** Posts whose profile pictures wear story rings in the accent, then bare; the stories row keeps its own. */
    private static void hideOtherStoryRings(Phone p, boolean on) {
        p.statusBar(false);
        p.topBar(STATUS);
        float radius = 7;
        float middle = STATUS + 13 + radius;
        p.stories(middle, radius, 5, p.line);
        for (float post = middle + radius + 6; post < HEIGHT; post += 66) {
            p.circle(9, post + 6, 3.6f, p.block);
            if (!on) p.ring(9, post + 6, 5.6f, 1.3f, p.accent);
            p.text(18, post + 6, 24, p.line);
            p.rect(0, post + 13, WIDTH, post + 56, 0, p.block);
            p.text(4, post + 61, 52, p.line);
        }
    }

    /**
     * A profile whose highlights wear their rings, the first in the accent for a new story and the rest
     * grey, then the same highlights bare.
     */
    private static void hideHighlightRings(Phone p, boolean on) {
        p.statusBar(false);
        p.topBar(STATUS);
        float top = STATUS + 16;
        p.circle(15, top + 9, 8, p.block);
        for (int count = 0; count < 3; count++) p.text(30 + count * 17, top + 9, 11, p.line);
        p.text(5, top + 24, 28, p.line);
        p.text(5, top + 30, 52, p.line);
        p.rect(5, top + 36, WIDTH - 5, top + 43, 2, p.block);
        float row = top + 56;
        for (int highlight = 0; highlight < 4; highlight++) {
            float middle = 12 + highlight * 20;
            p.circle(middle, row, 6.2f, p.block);
            if (!on) p.ring(middle, row, 8.2f, 1.3f, highlight == 0 ? p.accent : p.line);
            p.text(middle - 5, row + 13, 10, p.line);
        }
        float bottom = HEIGHT - NAVIGATION;
        for (float cell = row + 21; cell < bottom; cell += 28) {
            for (int column = 0; column < 3; column++) {
                p.rect(column * 28 + 0.5f, cell, column * 28 + 27.5f, Math.min(cell + 27, bottom), 0, p.block);
            }
        }
        p.navigationBar(false);
    }

    /**
     * Someone's story with the eye and Download beside the three dots in its header, then the same story with
     * its three-dot menu open and Mark as seen as the menu's first row.
     */
    private static void storyButtonsPlace(Phone p, boolean on) {
        float bottom = HEIGHT - NAVIGATION;
        p.rect(0, 0, WIDTH, bottom, 0, p.block);
        p.statusBar(false);
        p.rect(4, STATUS + 2, WIDTH - 4, STATUS + 3, 0.5f, p.line);
        float header = STATUS + 10;
        p.circle(9, header, 3.2f, p.line);
        p.text(15, header, 18, p.line);
        for (int dot = 0; dot < 3; dot++) p.circle(78, header - 3 + dot * 3, 0.9f, p.line);
        if (!on) {
            eye(p, 70, header, p.accent);
            p.rect(60.4f, header - 3, 61.6f, header + 1, 0.5f, p.accent);
            p.rect(58, header + 2.2f, 64, header + 3.2f, 0.5f, p.accent);
        } else {
            float top = bottom - 46;
            p.rect(2, top, WIDTH - 2, bottom, 6, p.bar);
            p.rect(36, top + 3, 48, top + 4.2f, 0.6f, p.line);
            eye(p, 10, top + 12, p.accent);
            p.text(16, top + 12, 30, p.accent);
            for (int row = 1; row < 4; row++) p.text(10, top + 12 + row * 8, 40 - row * 6, p.line);
        }
        p.navigationBar(false);
    }

    /**
     * Someone's story with its progress bar in four parts, the name and the reply box, then the same story with a
     * row of its four items along the bottom above the reply box, the one showing outlined in the accent.
     */
    private static void storyScrubber(Phone p, boolean on) {
        float bottom = HEIGHT - NAVIGATION - 13;
        p.rect(2, STATUS + 1, WIDTH - 2, bottom, 3, p.block);
        p.statusBar(false);
        float part = (WIDTH - 8 - 3 * 1.5f) / 4;
        for (int item = 0; item < 4; item++) {
            float left = 4 + item * (part + 1.5f);
            p.rect(left, STATUS + 3, left + part, STATUS + 4, 0.5f, p.line);
        }
        p.circle(9, STATUS + 11, 3, p.line);
        p.text(15, STATUS + 11, 20, p.line);
        if (on) {
            float top = bottom - 24;
            for (int item = 0; item < 4; item++) {
                float left = 12 + item * 16;
                p.rect(left, top, left + 12, top + 19, 1.5f, p.bar);
                if (item == 1) p.outline(left - 1, top - 1, left + 13, top + 20, 2, 1.2f, p.accent);
            }
        }
        p.outline(4, bottom + 3, WIDTH - 22, bottom + 11, 4, 0.7f, p.line);
        p.circle(WIDTH - 15, bottom + 7, 2.2f, p.line);
        p.circle(WIDTH - 7, bottom + 7, 2.2f, p.line);
        p.navigationBar(false);
    }

    /**
     * Someone's video story with its progress bar, the name and the reply box, then the same story with a seek bar
     * over the reply box, a third played, its handle in the accent (#355). Photos get none.
     */
    private static void storySeekBar(Phone p, boolean on) {
        float bottom = HEIGHT - NAVIGATION - 13;
        p.rect(2, STATUS + 1, WIDTH - 2, bottom, 3, p.block);
        p.statusBar(false);
        p.rect(4, STATUS + 3, WIDTH - 4, STATUS + 4, 0.5f, p.line);
        p.circle(9, STATUS + 11, 3, p.line);
        p.text(15, STATUS + 11, 20, p.line);
        // A play mark in the story's corner says it's a video in both.
        p.circle(WIDTH - 9, STATUS + 11, 2.4f, p.line);
        if (on) {
            float track = bottom - 7;
            p.rect(8, track - 1, WIDTH - 8, track + 1, 1, p.soft);
            p.rect(8, track - 1, 30, track + 1, 1, p.accent);
            p.circle(30, track, 3, p.accent);
        }
        p.outline(4, bottom + 3, WIDTH - 22, bottom + 11, 4, 0.7f, p.line);
        p.circle(WIDTH - 15, bottom + 7, 2.2f, p.line);
        p.circle(WIDTH - 7, bottom + 7, 2.2f, p.line);
        p.navigationBar(false);
    }

    /**
     * A post shared to a story being made, on Instagram's small card with the name in plain type, then on a bigger
     * card with a soft shadow under it and a bolder name in the accent, the way an iPhone shows it.
     */
    private static void iosSharedPostLook(Phone p, boolean on) {
        float bottom = HEIGHT - NAVIGATION - 13;
        p.rect(2, STATUS + 1, WIDTH - 2, bottom, 4, p.block);
        p.statusBar(false);
        for (int button = 0; button < 4; button++) p.circle(WIDTH - 9 - button * 10, STATUS + 9, 3, p.line);
        float wide = on ? 58 : 44;
        float left = (WIDTH - wide) / 2f;
        float right = left + wide;
        float top = on ? 40 : 46;
        float photo = top + 10;
        float foot = photo + wide - 2;
        if (on) p.rect(left - 1, top + 2, right + 1, foot + 4, 5, 0x55000000);
        p.rect(left, top, right, foot, on ? 4 : 2, p.screen);
        p.circle(left + 5, top + 5, 2.4f, p.line);
        if (on) p.rect(left + 10, top + 3.6f, left + 34, top + 6.4f, 1.4f, p.accent);
        else p.text(left + 10, top + 5, 18, p.line);
        p.rect(left + 2, photo, right - 2, foot - 2, 1, p.bar);
        p.navigationBar(false);
    }

    /**
     * The iPhone card of a post shared to a story being made, its name in the accent at half the iOS size, then at
     * half again (#1284). The card, its shadow and the picture stay the same.
     */
    private static void sharedPostNameSize(Phone p, boolean on) {
        float bottom = HEIGHT - NAVIGATION - 13;
        p.rect(2, STATUS + 1, WIDTH - 2, bottom, 4, p.block);
        p.statusBar(false);
        for (int button = 0; button < 4; button++) p.circle(WIDTH - 9 - button * 10, STATUS + 9, 3, p.line);
        float wide = 58;
        float left = (WIDTH - wide) / 2f;
        float right = left + wide;
        float top = 40;
        float photo = top + 10;
        float foot = photo + wide - 2;
        p.rect(left - 1, top + 2, right + 1, foot + 4, 5, 0x55000000);
        p.rect(left, top, right, foot, 4, p.screen);
        p.circle(left + 5, top + 5, 2.4f, p.line);
        float scale = on ? 1.5f : 0.5f;
        float half = 1.4f * scale;
        p.rect(left + 10, top + 5 - half, left + 10 + 24 * scale, top + 5 + half, half / 2f + 0.3f, p.accent);
        p.rect(left + 2, photo, right - 2, foot - 2, 1, p.bar);
        p.navigationBar(false);
    }

    /**
     * A highlight with the Download arrow beside the three dots in its header and the list a press and hold opens
     * under it, Download and Save all, then the same list with View the cover in the accent and three greyed lines
     * under it, what Instagram sent with the highlight.
     */
    private static void storyHighlightCover(Phone p, boolean on) {
        float bottom = HEIGHT - NAVIGATION;
        p.rect(0, 0, WIDTH, bottom, 0, p.block);
        p.statusBar(false);
        p.rect(4, STATUS + 2, WIDTH - 4, STATUS + 3, 0.5f, p.line);
        float header = STATUS + 10;
        p.circle(9, header, 3.2f, p.line);
        p.text(15, header, 18, p.line);
        for (int dot = 0; dot < 3; dot++) p.circle(78, header - 3 + dot * 3, 0.9f, p.line);
        p.rect(69.4f, header - 3, 70.6f, header + 1, 0.5f, p.accent);
        p.rect(67, header + 2.2f, 73, header + 3.2f, 0.5f, p.accent);
        float top = header + 7;
        int rows = on ? 6 : 2;
        p.rect(34, top, WIDTH - 3, top + 4 + rows * 8, 3, p.bar);
        p.text(38, top + 6, 20, p.line);
        p.text(38, top + 14, 16, p.line);
        if (on) {
            p.text(38, top + 22, 28, p.accent);
            for (int row = 3; row < 6; row++) p.text(38, top + 6 + row * 8, 30 - row * 3, p.soft);
        }
        p.navigationBar(false);
    }

    /** Bar heights of a song's clip playing: loud and quiet in turn. */
    private static final float[] SONG_BARS = {4, 7, 10, 6, 9, 12, 8, 5, 9, 11, 7, 4, 6};

    /**
     * A photo story saved from the editor, open in the gallery: the photo with its music sticker, a pill with the
     * song's cover and two lines, and the sound under it. Off, the sound is a flat grey line. On, the clip's bars
     * rise in the accent (#1112).
     */
    private static void storySongSave(Phone p, boolean on) {
        float bottom = HEIGHT - NAVIGATION;
        p.statusBar(false);
        p.rect(8, STATUS + 6, WIDTH - 8, bottom - 30, 3, p.block);
        float sticker = STATUS + 40;
        p.rect(20, sticker - 6, WIDTH - 20, sticker + 6, 6, p.bar);
        p.circle(28, sticker, 3, p.line);
        p.text(34, sticker - 1.8f, 22, p.line);
        p.text(34, sticker + 2.2f, 14, p.soft);
        float base = bottom - 14;
        for (int bar = 0; bar < SONG_BARS.length; bar++) {
            float left = 14 + bar * 4.4f;
            float half = on ? SONG_BARS[bar] / 2f : 0.6f;
            p.rect(left, base - half, left + 2.4f, base + half, 1, on ? p.accent : p.soft);
        }
        p.navigationBar(false);
    }

    /** An eye: a ring with its pupil. */
    private static void eye(Phone p, float centerX, float centerY, int color) {
        p.ring(centerX, centerY, 3, 1, color);
        p.circle(centerX, centerY, 1.1f, color);
    }

    // Notifications.

    /**
     * The Notifications page: its title and rows of a picture, two lines and a post, from under the title down to the
     * tab bar. On, only the newest row is left at the top, and a Clear all pill sits at the bottom end (#1291).
     */
    private static void clearAllNotifications(Phone p, boolean on) {
        p.statusBar(false);
        p.text(6, STATUS + 5, 22, p.line);
        float top = STATUS + 11;
        float last = on ? top + 14 : TABS;
        for (float row = top + 6; row < last; row += 14) {
            p.circle(9, row, 5, p.block);
            p.text(18, row - 2.5f, 34, p.line);
            p.text(18, row + 2.5f, 22, p.block);
            p.rect(68, row - 5, 79, row + 5, 1, p.block);
        }
        if (on) p.rect(WIDTH - 32, TABS - 15, WIDTH - 5, TABS - 5, 5, p.accent);
        p.tabBar(TABS, false);
        p.navigationBar(false);
    }

    // Messages.

    /** Bar heights of your voice as you speak it: quick and uneven. */
    private static final float[] OWN_VOICE = {3, 6, 4, 8, 5, 3, 7, 4, 6, 3, 5, 8, 4};

    /** Bar heights of the changed voice the other person hears: one slow, even swell after another. */
    private static final float[] CHANGED_VOICE = {2, 5, 8, 9, 8, 5, 2, 5, 8, 9, 8, 5, 2};

    /**
     * A call screen: the other person's picture and name at the top, and the call buttons at the bottom. In
     * between, your voice as it goes to them, a row of bars: as you speak it when off, and in the accent with a
     * slow, even swell when on, since they hear it changed (#733).
     */
    private static void voiceChanger(Phone p, boolean on) {
        p.statusBar(false);
        p.circle(WIDTH / 2, STATUS + 26, 13, p.block);
        p.text(WIDTH / 2 - 12, STATUS + 46, 24, p.line);
        float[] heights = on ? CHANGED_VOICE : OWN_VOICE;
        int color = on ? p.accent : p.line;
        float middle = STATUS + 80;
        float left = WIDTH / 2 - heights.length * 2.5f;
        for (int i = 0; i < heights.length; i++) {
            float x = left + i * 5;
            p.rect(x, middle - heights[i], x + 2.5f, middle + heights[i], 1.2f, color);
        }
        float buttons = HEIGHT - NAVIGATION - 16;
        for (float x = WIDTH / 2 - 22; x <= WIDTH / 2 + 22; x += 22) p.circle(x, buttons, 6, p.block);
        p.navigationBar(false);
    }

    // Profiles.

    /**
     * Settings and activity, which the three lines on your profile open: its title, a search box and rows of an
     * icon and a label. On, a Likes row with a heart sits at the top above a line, and the rest moves down.
     */
    private static void likesShortcut(Phone p, boolean on) {
        p.statusBar(false);
        p.text(14, STATUS + 6, 30, p.line);
        float top = STATUS + 12;
        if (on) {
            float middle = top + 6;
            p.circle(8.5f, middle - 1, 1.7f, p.accent);
            p.circle(11.5f, middle - 1, 1.7f, p.accent);
            p.chevronDown(10, middle + 3, p.accent);
            p.text(18, middle, 16, p.accent);
            p.rect(0, top + 12, WIDTH, top + 12.4f, 0, p.block);
            top += 13;
        }
        p.searchBox(top);
        for (float row = top + 16; row < HEIGHT - NAVIGATION - 4; row += 12) {
            p.circle(10, row, 2.5f, p.block);
            p.text(18, row, 34, p.line);
        }
        p.navigationBar(false);
    }

    /**
     * Settings and activity, as for the Likes row. On, a Likes feed row with a heart in a frame sits at the top above
     * a line, and the rest moves down (#1120).
     */
    private static void likedFeed(Phone p, boolean on) {
        p.statusBar(false);
        p.text(14, STATUS + 6, 30, p.line);
        float top = STATUS + 12;
        if (on) {
            float middle = top + 6;
            p.outline(3.5f, middle - 5.5f, 16.5f, middle + 5, 1.5f, 0.6f, p.accent);
            p.circle(8.8f, middle - 1, 1.3f, p.accent);
            p.circle(11.2f, middle - 1, 1.3f, p.accent);
            p.chevronDown(10, middle + 2.4f, p.accent);
            p.text(18, middle, 22, p.accent);
            p.rect(0, top + 12, WIDTH, top + 12.4f, 0, p.block);
            top += 13;
        }
        p.searchBox(top);
        for (float row = top + 16; row < HEIGHT - NAVIGATION - 4; row += 12) {
            p.circle(10, row, 2.5f, p.block);
            p.text(18, row, 34, p.line);
        }
        p.navigationBar(false);
    }

    /** Saved's grid under its title. On, a small round bookmark sits in the bottom corner of each post. */
    private static void savedTileUnsave(Phone p, boolean on) {
        p.statusBar(false);
        p.text(14, STATUS + 6, 20, p.line);
        float top = STATUS + 14;
        float bottom = HEIGHT - NAVIGATION;
        p.grid(top, bottom);
        if (on) {
            float tile = (WIDTH - 2) / 3f;
            for (float row = top; row + tile <= bottom; row += tile + 1) {
                for (int column = 0; column < 3; column++) {
                    float right = column * (tile + 1) + tile;
                    p.circle(right - 3.5f, row + tile - 3.5f, 2.4f, p.accent);
                }
            }
        }
        p.navigationBar(false);
    }

    // Layout.

    /**
     * A tablet turned sideways: posts across the whole screen under a tab bar as wide, then a phone's width in the
     * middle with the page on each side (#1219).
     */
    private static void phoneWidthInLandscape(Phone p, boolean on) {
        float left = on ? 18 : 0;
        float right = WIDTH - left;
        float wide = right - left;
        if (on) {
            p.rect(0, STATUS, left, HEIGHT - NAVIGATION, 0, p.soft);
            p.rect(right, STATUS, WIDTH, HEIGHT - NAVIGATION, 0, p.soft);
        }
        p.statusBar(false);
        for (float post = STATUS + 3; post < TABS; post += wide + 24) {
            p.circle(left + 5, post + 4, 2.4f, p.block);
            p.text(left + 10, post + 4, wide / 3, p.line);
            p.rect(left, post + 9, right, Math.min(TABS, post + 9 + wide), 0, p.block);
            if (post + wide + 20 > TABS) break;
            p.circle(left + 5, post + wide + 14, 1.8f, p.line);
            p.circle(left + 12, post + wide + 14, 1.8f, p.line);
            p.text(left + 3, post + wide + 19, wide * 0.6f, p.line);
        }
        p.rect(left, TABS, right, TABS + TAB_BAR, 0, p.bar);
        p.tabs(left, right, TABS + TAB_BAR / 2f, Phone.ALL_TABS, p.line, -1, 0);
        p.navigationBar(false);
    }

    /** The red dots and counts on the heart and on Messages in Instagram's red, then in the color picked. */
    private static void accentBadges(Phone p, boolean on) {
        int badge = on ? p.picked : Phone.INSTAGRAM_RED;
        p.home(TABS);
        p.circle(68.8f, STATUS + 2.2f, 2.7f, badge);
        p.tabBar(TABS, false);
        float messages = WIDTH / 5f * 2.5f;
        p.rect(messages + 1.2f, TABS - 0.2f, messages + 11.2f, TABS + 6.2f, 3.2f, badge);
        p.text(messages + 3.6f, TABS + 3, 5.2f, p.screen);
        p.circle(WIDTH / 5f * 4.5f + 3.6f, TABS + 2.4f, 2.3f, badge);
        p.navigationBar(false);
    }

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

    // Playback.

    /** A feed video stopped at its end, then with a round replay button in the accent over its middle. */
    private static void replayButton(Phone p, boolean on) {
        float tabs = HEIGHT - NAVIGATION - TAB_BAR;
        p.home(tabs);
        if (on) {
            float middle = STATUS + 11 + 32;
            p.circle(WIDTH / 2f, middle, 9, p.accent);
            p.ring(WIDTH / 2f, middle, 5, 1.4f, p.screen);
            p.circle(WIDTH / 2f + 3.6f, middle - 3.6f, 1.6f, p.screen);
        }
        p.tabBar(tabs, false);
        p.navigationBar(false);
    }

    // Reels.

    /** A reel over Instagram's tab bar, answering where its seek bar runs. */
    static float reelOverTabBar(Phone p) {
        float tabs = HEIGHT - NAVIGATION - TAB_BAR;
        p.reel(0, tabs, tabs - 6);
        p.statusBar(false);
        p.tabBar(tabs, false);
        p.navigationBar(false);
        return tabs - 3;
    }

    /** Instagram's thin seek bar on [seek], a third played. */
    static void thinSeekBar(Phone p, float seek) {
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

    /** A reel's Liked by line, friends' faces in front, just above the time in the accent, then gone. */
    private static void hideReelSocialFooter(Phone p, boolean on) {
        float tabs = HEIGHT - NAVIGATION - TAB_BAR;
        float over = tabs - 12;
        p.reel(0, tabs, over);
        p.statusBar(false);
        if (!on) {
            for (int face = 0; face < 3; face++) p.circle(5 + face * 4, over + 1.5f, 1.6f, p.accent);
            p.text(16.5f, over + 1.5f, 34, p.accent);
        }
        p.text(4, tabs - 5, 10, p.line);
        thinSeekBar(p, tabs - 1.5f);
        p.tabBar(tabs, false);
        p.navigationBar(false);
    }
}
