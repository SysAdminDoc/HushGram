/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.category;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.chatGlassTintRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.glassBlurRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.glassCornersRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.glassHeightRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.glassLiftRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.glassOpacityRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.glassPillSideRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.glassRefractRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.glassSaturationRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.glassSideMarginRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.glassTintCustomRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.glassTintRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.slowsOlderPhones;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.toggle;

import android.content.Context;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;

import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import app.hushgram.extension.instagram.misc.GlassPreview;
import app.hushgram.extension.instagram.misc.SurfaceBlur;
import app.hushgram.extension.instagram.settings.SettingsListCore.SliderRow;
import app.hushgram.extension.shared.L10n;

/**
 * Builds the Liquid glass category (#912): every glass and blur row in one flat list, the tab bar's first, then
 * Home's header, the screens and sheets, the top bars, chats and Reels. The rows came from Tab bar, Feed, Messages,
 * Stories and Reels with their keys as they were, so saved choices stay. The tab bar's slide, sounds, haptics and
 * hiding stay under Tab bar, since they work without the glass.
 */
final class LiquidGlassCategory {
    private LiquidGlassCategory() { }

    /**
     * The category [key]'s row sat in before Liquid glass gathered it (#912), in English, or null. A search for the
     * old category's name still finds the row.
     */
    @Nullable
    static String movedFrom(@Nullable String key) {
        if (key == null) return null;
        if (key.startsWith("hushgram_glass_tab_bar") && !STAYED_UNDER_TAB_BAR.contains(key)) return "Tab bar";
        if (Settings.SEE_THROUGH_HOME_TOP_BAR.key.equals(key)) return "Feed";
        if (Settings.GLASS_CHAT.key.equals(key) || Settings.GLASS_CHAT_TOP_BAR.key.equals(key)
                || Settings.GLASS_CHAT_TOP_BAR_OPACITY.key.equals(key) || Settings.GLASS_CHAT_BOX_OPACITY.key.equals(key)
                || Settings.GLASS_CHAT_BUTTONS.key.equals(key) || Settings.HELD_MESSAGE_BLUR.key.equals(key)) {
            return "Messages";
        }
        if (Settings.GLASS_STORY_REPLY_BOX.key.equals(key)) return "Stories";
        if (Settings.BLUR_REEL_BARS.key.equals(key)) return "Reels";
        return null;
    }

    /** The glass tab bar's keys whose rows stayed under Tab bar, since they work on any bar. */
    private static final Set<String> STAYED_UNDER_TAB_BAR = new HashSet<>(Arrays.asList(
            Settings.GLASS_TAB_BAR_SLIDE.key, Settings.GLASS_TAB_BAR_HAPTICS.key, Settings.GLASS_TAB_BAR_HAPTIC_STYLE.key,
            Settings.GLASS_TAB_BAR_HAPTIC_STRENGTH.key, Settings.GLASS_TAB_BAR_TAP_SOUND.key,
            Settings.GLASS_TAB_BAR_TAP_SOUND_VOLUME.key, Settings.GLASS_TAB_BAR_HIDE_ON_SCROLL.key,
            Settings.GLASS_TAB_BAR_REELS_HIDE.key));

    /** Whether this build has any row for the category. */
    static boolean offered(Set<PatchFamily> build) {
        return build.contains(PatchFamily.GLASS_TAB_BAR) || build.contains(PatchFamily.GLASS_CHAT)
                || build.contains(PatchFamily.HOME_TOP_BAR) || build.contains(PatchFamily.REEL_BLUR_BARS);
    }

    static void add(PreferenceScreen screen, Context context, Set<PatchFamily> build) {
        if (!offered(build)) return;
        PreferenceCategory glass = category(screen, L10n.t("Liquid glass"), SettingsIcons.LIQUID_GLASS,
                L10n.t("Glass and blur on the tab bar, Home, chats, sheets and Reels."));
        if (build.contains(PatchFamily.GLASS_TAB_BAR)) tabBar(glass, context);
        if (build.contains(PatchFamily.GLASS_TAB_BAR)) screens(glass, context);
        if (build.contains(PatchFamily.HOME_TOP_BAR)) {
            glass.addPreference(toggle(context, Settings.SEE_THROUGH_HOME_TOP_BAR, L10n.t("See-through top bar"),
                    build.contains(PatchFamily.GLASS_TAB_BAR)
                            ? L10n.t("Shows your feed blurred under Home's top bar, like frosted glass. Messages and "
                                    + "profiles blur softly just under their top bars too.")
                            : L10n.t("Shows your feed blurred under Home's top bar, like frosted glass.")));
        }
        if (build.contains(PatchFamily.HOME_TOP_BAR) || build.contains(PatchFamily.GLASS_CHAT)) {
            glass.addPreference(toggle(context, Settings.GLASS_SOFT_FADE, L10n.t("Soft fade under glass top bars"),
                    L10n.t("Home's see-through top bar and a chat's glass top bar fade out gently over a longer stretch, "
                            + "with no line where they end.")));
        }
        if (build.contains(PatchFamily.GLASS_CHAT)) chats(glass, context);
        if (build.contains(PatchFamily.REEL_BLUR_BARS)) {
            glass.addPreference(toggle(context, Settings.BLUR_REEL_BARS, L10n.t("Blur the bars around a reel"),
                    slowsOlderPhones(L10n.t("A reel that doesn't fill the screen shows a blurred copy of itself above and below it "
                            + "instead of black bars, and the strip under the tab bar and the band behind the clock show the reel "
                            + "blurred too. The copy shows only where a reel leaves room, as with Show the whole reel on. "
                            + "Open Reels again after a change."))));
        }
    }

    /** The glass tab bar's switch, its sample and every row of how the pill looks. */
    private static void tabBar(PreferenceCategory glass, Context context) {
        glass.addPreference(toggle(context, Settings.GLASS_TAB_BAR, L10n.t("Glass tab bar"),
                L10n.t("Draws Instagram's tab bar as a floating, rounded glass pill with a highlight on the tab "
                        + "you're on. Restart Instagram after changing it.")));
        GlassPreviewRow preview = new GlassPreviewRow(context);
        glass.addPreference(preview);
        glass.addPreference(toggle(context, Settings.GLASS_TAB_BAR_BLUR, L10n.t("Blur behind the tab bar"),
                slowsOlderPhones(L10n.t("Blurs what's behind the pill on Android 12 and newer. Off, the pill is a frosted tint."))));
        glass.addPreference(glassBlurRow(context));
        glass.addPreference(glassSaturationRow(context));
        SliderRow tintRow = glassOpacityRow(context);
        preview.follow(tintRow, GlassPreview.TINT);
        glass.addPreference(tintRow);
        // Next to Tint intensity and under the preview, which shows each pick at once (#875).
        HushgramPreferenceFragment.GlassTintRow tintColorRow = glassTintRow(context);
        preview.redrawOn(tintColorRow);
        glass.addPreference(tintColorRow);
        HushgramPreferenceFragment.GlassTintCustomRow tintCustomRow = glassTintCustomRow(context);
        preview.redrawOn(tintCustomRow);
        glass.addPreference(tintCustomRow);
        Preference outline = toggle(context, Settings.GLASS_TAB_BAR_HIDE_OUTLINE, L10n.t("Hide the pill's outline"),
                L10n.t("Takes the thin rim off the glass pill and its highlight, so the glass has no edge line."));
        preview.redrawOn(outline);
        glass.addPreference(outline);
        Preference bubble = toggle(context, Settings.GLASS_TAB_BAR_DARK_BUBBLE, L10n.t("Dark grey highlight"),
                L10n.t("Draws the highlight round the tab you're on in dark grey in place of light glass."));
        preview.redrawOn(bubble);
        glass.addPreference(bubble);
        // The sample shows Search in its own circle as each of these two changes.
        Preference liquid = toggle(context, Settings.GLASS_TAB_BAR_LIQUID, L10n.t("Liquid glass look"),
                slowsOlderPhones(L10n.t("Rounds the pill and its highlight and puts Search in a glass circle of its own. Scrolling "
                        + "a list down shrinks the bar to the tab you're on and Search, unless Hide the tab bar as "
                        + "you scroll is on. Restart Instagram after changing it.")));
        preview.redrawOn(liquid);
        glass.addPreference(liquid);
        glass.addPreference(toggle(context, Settings.GLASS_TAB_BAR_STRETCH, L10n.t("Stretch between tabs"),
                L10n.t("The liquid highlight draws out toward the tab you picked and pulls back together as it lands, "
                        + "like a drop of liquid.")));
        glass.addPreference(toggle(context, Settings.GLASS_TAB_BAR_REFRACT, L10n.t("Bend light at the edges"),
                slowsOlderPhones(L10n.t("The pill's rim bends what's behind it like real glass, so what passes under the "
                        + "edge shows upside down. Android 13 and newer. Restart Instagram after changing it."))));
        glass.addPreference(glassRefractRow(context));
        glass.addPreference(toggle(context, Settings.GLASS_TAB_BAR_KEEP_SIZE, L10n.t("Keep the pill full size"),
                L10n.t("Scrolling a list down leaves the liquid pill as it is, every tab in place. Restart "
                        + "Instagram after changing it.")));
        glass.addPreference(toggle(context, Settings.GLASS_TAB_BAR_HOLD_LENS, L10n.t("Glass lens under your finger"),
                slowsOlderPhones(L10n.t("Hold a finger on the liquid pill's bubble, or slide it across the tabs, and "
                        + "the bubble swells and bends what's behind it harder, like glass under a fingertip. It "
                        + "eases back when you let go. Tapping another tab swells it on the way there too. The "
                        + "bend needs Blur behind the tab bar and Android 13 or newer. Restart Instagram after "
                        + "changing it."))));
        Preference searchInPill = toggle(context, Settings.GLASS_TAB_BAR_SEARCH_IN_PILL, L10n.t("Keep Search in the pill"),
                L10n.t("With Liquid glass look on, Search stays in the pill with the other tabs instead of a "
                        + "glass circle of its own. Restart Instagram after changing it."));
        preview.redrawOn(searchInPill);
        glass.addPreference(searchInPill);
        glass.addPreference(toggle(context, Settings.GLASS_TAB_BAR_SHRINK_ON_SCROLL, L10n.t("Shrink the pill as you scroll"),
                L10n.t("Scrolling a list down makes the whole pill smaller with every tab kept, and scrolling up "
                        + "or changing tab brings it back to full size. With Liquid glass look on, it's used in place "
                        + "of the shrink to the tab you're on. Hide the tab bar as you scroll takes over when it's on. "
                        + "Restart Instagram after changing it.")));
        Preference material = toggle(context, Settings.GLASS_TAB_BAR_MATERIAL, L10n.t("Material look"),
                L10n.t("With Liquid glass look off, the pill looks like Android's own Material 3 bars. It's solid, "
                        + "with no blur, in your phone's colors on Android 12 and newer, and a round marker sits on "
                        + "the tab you're on. Restart Instagram after changing it."));
        preview.redrawOn(material);
        glass.addPreference(material);
        glass.addPreference(glassSideMarginRow(context));
        glass.addPreference(glassPillSideRow(context));
        glass.addPreference(glassHeightRow(context));
        glass.addPreference(glassCornersRow(context));
        glass.addPreference(toggle(context, Settings.GLASS_TAB_BAR_FLOAT, L10n.t("Show content behind the tab bar"),
                L10n.t("Home, Reels and the other tabs run down behind the pill, so the glass has real content "
                        + "to blur.")));
        glass.addPreference(glassLiftRow(context));
        // From Android 17 the pill blurs a reel's own video view (SurfaceBlur, #1209), so it keeps its blur over Reels.
        glass.addPreference(toggle(context, Settings.GLASS_KEEP_REEL_HDR, L10n.t("Keep HDR on reels under glass"),
                SurfaceBlur.available()
                        ? L10n.t("Reels play on Instagram's own video view, so HDR reels stay bright. Turn off HDR brightness "
                                + "boosts, Frosted edges on reels, Blur the bars around a reel and Ambient light still win. Open "
                                + "Reels again after changing it.")
                        : L10n.t("Reels play on Instagram's own video view, so HDR reels stay bright. Over Reels the pill takes "
                                + "a frosted tint without the blur. Turn off HDR brightness boosts, Frosted edges on reels, "
                                + "Blur the bars around a reel and Ambient light still win. Open Reels again after changing it.")));
        glass.addPreference(toggle(context, Settings.GLASS_TAB_BAR_REELS_BEHIND, L10n.t("Run Reels behind the tab bar"),
                L10n.t("The Reels video fills the screen behind the pill. Its caption, buttons and seek bar sit just above the pill. "
                        + "With Glass tab bar off, it works with Instagram's own floating bar.")));
    }

    /**
     * Glass on Home's header, the screens' edges and the sheets (#912), Activity's edges and HushGram's menus (#966).
     * Each works with or without the glass tab bar.
     */
    private static void screens(PreferenceCategory glass, Context context) {
        glass.addPreference(toggle(context, Settings.GLASS_HOME_BUTTONS, L10n.t("Glass buttons on Home's header"),
                L10n.t("Puts each button at the top of Home on a round glass disc, HushGram's own buttons included.")));
        glass.addPreference(toggle(context, Settings.GLASS_SCREEN_EDGES, L10n.t("Frosted edges on Home and Search"),
                slowsOlderPhones(L10n.t("Home, Search and Explore blur softly at the top and bottom of the screen, and "
                        + "the search boxes in Search and Messages turn to glass. Needs Android 12 or newer for the blur."))));
        glass.addPreference(toggle(context, Settings.GLASS_REEL_EDGES, L10n.t("Frosted edges on reels"),
                slowsOlderPhones(L10n.t("A reel blurs softly along its top and bottom without being zoomed or cut, "
                        + "and the comment box under it turns to glass. Reels opened from your feed or a profile "
                        + "get it too. Needs Android 12 or newer for the blur."))));
        glass.addPreference(toggle(context, Settings.GLASS_STORY_EDGES, L10n.t("Frosted edges on stories"),
                slowsOlderPhones(L10n.t("The bottom of a story blurs softly, and its like and share buttons sit on "
                        + "glass discs. Needs Android 12 or newer for the blur."))));
        glass.addPreference(toggle(context, Settings.GLASS_SHEETS, L10n.t("Glass share and comments sheets"),
                slowsOlderPhones(L10n.t("The share and comments sheets turn see-through, with the screen behind them "
                        + "blurred, a playing reel included. Needs Android 12 or newer for the blur."))));
        glass.addPreference(toggle(context, Settings.GLASS_ACTIVITY_EDGES, L10n.t("Frosted edges on Activity"),
                slowsOlderPhones(L10n.t("Activity, the screen the heart opens, blurs softly under its top bar and "
                        + "above the tab bar. Needs Android 12 or newer for the blur."))));
        glass.addPreference(toggle(context, Settings.GLASS_SCREEN_TOP_BARS,
                L10n.t("Glass top bars on Explore, profiles and Messages"),
                slowsOlderPhones(L10n.t("The top bars on Explore, profiles and the Messages inbox turn to frosted "
                        + "glass like Home's see-through top bar, and what scrolls up under them shows through "
                        + "blurred. Needs Android 12 or newer for the blur."))));
        glass.addPreference(toggle(context, Settings.GLASS_MENUS, L10n.t("Glass menus"),
                L10n.t("HushGram's own pop-up menus open on a rounded glass pane with what's behind them blurred. "
                        + "Needs Android 12 or newer for the blur.")));
        glass.addPreference(toggle(context, Settings.GLASS_MENU_RIM, L10n.t("Brighter rim on glass menus"),
                L10n.t("Gives the glass menus a brighter, wider edge, so a dark menu doesn't fade into a black screen.")));
        glass.addPreference(toggle(context, Settings.GLASS_DIALOGS, L10n.t("Glass dialogs"),
                L10n.t("HushGram's own dialogs, like the ones that ask before a list refreshes or a call starts, "
                        + "open on the same rounded glass as the menus.")));
    }

    /** Glass in chats, and on the reply box of stories, which Glass in chats' patch draws. */
    private static void chats(PreferenceCategory glass, Context context) {
        glass.addPreference(toggle(context, Settings.GLASS_CHAT, L10n.t("Glass in chats"),
                L10n.t("Gives a chat's top bar and message bar frosted glass and puts the back, call and video buttons "
                        + "on round glass circles. It shows the next time you open a chat. Needs Android 12 or newer for the blur.")));
        glass.addPreference(toggle(context, Settings.GLASS_CHAT_TOP_BAR, L10n.t("Glass top bar in chats"),
                L10n.t("Turn it off to leave a chat's top bar as Instagram draws it, with no frosted band behind it. "
                        + "The round glass buttons and the glass message bar stay.")));
        glass.addPreference(chatGlassTintRow(context, Settings.GLASS_CHAT_TOP_BAR_OPACITY,
                L10n.t("Top bar tint in chats")));
        glass.addPreference(chatGlassTintRow(context, Settings.GLASS_CHAT_BOX_OPACITY,
                L10n.t("Message bar tint")));
        glass.addPreference(toggle(context, Settings.GLASS_CHAT_BUTTONS, L10n.t("Glass buttons in chats"),
                L10n.t("Turn it off for a plain blur with no round glass behind the buttons at the top of a chat.")));
        glass.addPreference(toggle(context, Settings.HELD_MESSAGE_BLUR, L10n.t("Blur the chat behind a held message"),
                L10n.t("Hold a message and the rest of the chat blurs behind it and its reactions. Needs Android 12 or newer.")));
        glass.addPreference(toggle(context, Settings.GLASS_CHAT_NAME_SHADOW, L10n.t("Shadow behind a chat's name"),
                L10n.t("Puts a soft shadow behind the name at the top of a chat and the line under it, so they stay "
                        + "easy to read over messages passing under the glass.")));
        glass.addPreference(toggle(context, Settings.GLASS_CHAT_BOX_RIM, L10n.t("Rim around the message bar"),
                L10n.t("Draws a clear line around a chat's message bar, so it stands out over a busy chat theme or a "
                        + "bright photo.")));
        glass.addPreference(toggle(context, Settings.GLASS_STORY_REPLY_BOX, L10n.t("Glass reply box on stories"),
                L10n.t("Gives the Send message box on other people's stories frosted glass, so it's easy to read "
                        + "over any story. Needs Android 12 or newer for the blur. Turn on Stories fill the screen "
                        + "too, so the story runs on behind the box.")));
    }
}
