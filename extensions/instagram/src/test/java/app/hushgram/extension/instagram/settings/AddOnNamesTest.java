/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import app.hushgram.extension.shared.SettingsContextRule;

/**
 * The names other patch bundles call, pinned. Two bundles that patch the same Instagram call
 * HushGram's code by name, so a rename here breaks their users with no other HushGram test
 * failing:
 *
 * <ul>
 *   <li>southstar21dev's southstar21-patches (its compat/HushGram.java) loads
 *       {@code SettingsStatus} and calls its status methods, calls {@code SettingsEntry.open(Activity)},
 *       loads {@code Settings}, calls {@code Setting.getSettingFromPath(String)} and
 *       {@code resetToDefault()}, reads {@code hushgram_paused} and {@code hushgram_safe_mode} from
 *       {@code morphe_prefs}, and looks for the {@code hushgram-safe-mode} file. Its Compatibility
 *       menu turns off {@code Glass tab bar} when the two clash.</li>
 *   <li>iAmGodKiller's M3-Redesign adds rows under Tab bar and hooks {@code GlassTabBar}.</li>
 * </ul>
 *
 * <p>Everything here is looked up by its name as text, the way those bundles do, so an IDE rename
 * can't carry this test along with it. Adding a name is free. Removing or changing one breaks those
 * bundles: do it on purpose and say so in the CHANGELOG, then change the list here. Anything not
 * named here may change at any time.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37)
public class AddOnNamesTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final String STATUS = "app.hushgram.extension.instagram.settings.SettingsStatus";
    private static final String ENTRY = "app.hushgram.extension.instagram.settings.SettingsEntry";
    private static final String SETTINGS = "app.hushgram.extension.instagram.settings.Settings";
    private static final String SETTING = "app.hushgram.extension.shared.settings.Setting";
    private static final String GLASS = "app.hushgram.extension.instagram.misc.GlassTabBar";

    /** SettingsStatus's coverage strings, read as text. */
    private static final List<String> STATUS_TEXTS = Arrays.asList(
            "sanitizeSharingLinksCoverage", "translatedStartCoverage");

    /** SettingsStatus's status methods, each answering whether a patch is in this build. */
    private static final List<String> STATUS_FLAGS = Arrays.asList(
            "hideAds", "hidePlusUpsell", "sanitizeSharingLinks", "externalBrowser", "buildExpiredPopup",
            "restoreTrust", "withoutPlayServices", "gmsCoreSupport", "removeAdId", "reelWatchHistory",
            "feedViewHistory", "storyAutoAdvance", "storyTime", "storyTimeAboveName", "storyMentions",
            "storyFollow", "storyLoop", "smoothStoryOpen", "storyZoomPlay", "storyPriority", "storySound",
            "storySwipeReply", "storyReplyBox", "storyButtonsRoom", "storyFonts", "sharedPostLook",
            "sharedPostAvatar", "storyUploadQuality", "storySeen", "visualSeen", "spoofLocation", "appProxy",
            "setupPopups", "adDataReminder", "photoLocations", "blockedSearch", "threadSeen", "typing",
            "activeStatus", "messagesLock", "feedReels", "feedSuggestions", "feedTypes", "favoritesSource",
            "feedProfessional", "homePostAge", "metaAi", "exploreGrid", "searchDateButton", "replayButton",
            "reelDontSuggest", "recentSearches", "allRecentSearches", "searchRecentStories", "exploreMenu",
            "searchMap", "notesRow", "splitNotesRow", "inboxTabs", "inboxSearch", "inboxSuggestions", "newMessage",
            "instants", "lastActive", "shortActiveNow", "shareSheet", "storyRingSize", "storyProgressBar",
            "storySeekBar", "storySpeed", "storyHoldSpeed", "reelHoldSlide", "repostButton", "hideShareButton",
            "bottomSpace", "phoneLayout", "emojiStyle", "accentColor", "launchScreen", "headerText", "appIcon",
            "settingsRows", "font", "notificationGroups", "reactionPushes", "hdrBoost", "hdrPhotos", "hdrVideos",
            "stopLooping", "backgroundPlay", "mediaCache", "friendshipStatus", "followingListMark", "unfollowers",
            "profileSuggestions", "profileHighlights", "profileFollowCounts", "activitySelectAll", "messageBox",
            "profileTabs", "threadsButton", "profileNotes", "profileBanners", "profileLinks", "profilePostsList",
            "profileGridJump", "profileReelSort", "profileLoadedOrder", "profileLoadedSearch", "savedLoadedSearch",
            "homeFeed", "tabSwipe", "tabBarLayout", "swipeToCreate", "homeLeftSwipe", "fullResolution",
            "reelsSuggestions", "paidPartnershipReels", "liveReels", "aiLabeledReels", "captionWordReels",
            "lowViewReels", "seenReels", "savedStoryRings", "commentCopy", "commentAuthor", "commentSend",
            "commentPhoto", "commentGifReply", "commentGifName", "commentGifInstagram", "commentGifPick",
            "profilePicture", "voiceMessage", "dmMediaSave", "hideComments", "commentReply", "commentLikes",
            "commentAiLabel", "commentAboutButton", "commentFacebookRow", "commentEmojiRow", "commentGifs",
            "commentSearch", "commentSort", "commentOdds", "commentKeyboard", "commentLineBreaks",
            "commentPhotoBack", "commentTapReply", "commentGifFullScreen", "commentPhotoZoom", "autoTranslateComments", "feedFollow",
            "editsLabel", "feedHeaderLine", "homeReelsBelowName", "feedSave", "menuItems", "interestedEverywhere",
            "watchAgain", "activityBubbles", "hideCaptions", "reelCaptionInComments", "expandCaptions",
            "captionInPlace", "feedAudioIcon", "feedAutoScroll", "blockedPosts", "homeTopBar", "keepReelsTopBar",
            "followingFeed", "followingMix", "favoritesFeed", "storiesTray", "trayMuted", "trayPages",
            "reelDeclutter", "reelDownload", "vp9Video", "onlineHistory", "storyViewers", "doubleTapLike",
            "likeAnimation", "reelsTab", "glassTabBar", "fullScreenBars", "reelsLightBars", "savedOnProfile",
            "savedOnAll", "savedNewCollection", "savedReelsTab", "exploreSaved", "likesShortcut", "likedFeed",
            "savedTileUnsave",
            "stopHeartbeat", "refreshRate", "keepReelSpeed", "reelAboveComments", "reelLinks", "reelScreenSleep",
            "reelSeekBar", "reelPostTime", "reelBlurBars", "reelTapAndVolume", "reelSound", "reelZoom",
            "reelZoomStays", "reelDoubleTapSkip", "reelFastLabel", "reelAutoScroll", "reelScrolling",
            "savedReelsSwipe", "likedReelsSwipe", "swipeToProfile", "reelProfileTabBar", "reelLinkTabBar",
            "reelOrigin", "storyDownload", "videoDownload", "tapToPlay", "resumeLongVideos",
            "defaultPlaybackQuality", "dataSaver", "translatedStart", "pureBlack", "versionCode",
            "screenshotReports", "blendVisits", "screenshotBlock", "askBeforeCall", "kindnessReminder",
            "callBlocker", "plusMenu", "glassChat", "centerChatName", "askBeforeLike", "peekItems", "ghostActions",
            "askBeforeRefresh", "askBeforeFollow", "sentRequests", "chatBubbles", "callRecorder", "saveTray",
            "postTime", "hiddenLikeCounts", "backLeavesHome", "homePlace", "feedSound", "feedTapPause",
            "feedHoldFast", "feedSpeedButton", "feedSeekBar", "longPressZoom", "roundedPostCorners",
            "carouselArrows", "ambientLight", "keepInChat", "viewOnceMark", "viewOnceZoom", "chatReels",
            "chatMediaWalk", "chatHistory", "chatButtonLinks", "previewChats", "liveSeen");

    /** GlassTabBar's public static methods, as "return name(parameters)" with types erased. */
    private static final List<String> GLASS_METHODS = Arrays.asList(
            "int roomAbove(android.view.ViewGroup)",
            "boolean stripOnTheReel(android.view.View, java.lang.Iterable, int, int, int, android.graphics.Rect)",
            "boolean surfacePaths(android.view.ViewGroup, int, java.util.Set)",
            "java.lang.Throwable drawLeavingOutSurfaces(android.graphics.Canvas, android.view.View, java.util.Set, int)",
            "java.lang.Throwable drawLeavingOut(android.graphics.Canvas, android.view.View, java.util.Set, java.util.Set)",
            "android.view.View shownById(android.view.View, int)",
            "void install(android.content.Context)",
            "void settingsClosed(android.app.Activity)",
            "int navBarHeight(int)",
            "int navBarHeight(int, int)",
            "void navBarHeightTaken(int, boolean)",
            "int navBarHeightOverTheKeyboard(int)",
            "int cameraNavBarHeight(int)",
            "void heightsTold()",
            "boolean wearsGlass(android.view.View)",
            "boolean wearsFloatingGlass(android.view.View)",
            "boolean placesReels(android.view.View)",
            "boolean reelsBehindThePlainBar()",
            "boolean solidBarForReels(int)",
            "android.app.Activity activityInFront()",
            "boolean isDark(int)",
            "int tint(int, boolean, float)",
            "float opacityScale()",
            "app.hushgram.extension.instagram.misc.GlassTint tintPicked()",
            "app.hushgram.extension.instagram.misc.GlassTint tintOver(app.hushgram.extension.instagram.misc.GlassTint, int)",
            "int glassColor(android.content.Context, int, app.hushgram.extension.instagram.misc.GlassTint, java.lang.String)",
            "int glassFill(int, boolean, boolean, float)",
            "boolean material()",
            "int[] materialColors(android.content.Context, boolean)",
            "int sheenTop(boolean)",
            "int sheenTop(boolean, float)",
            "boolean outlined()",
            "boolean onNow()",
            "boolean bendsNow()");

    /** southstar21's status calls: every status method is still public, static, takes nothing and answers as before. */
    @Test
    public void settingsStatusKeepsEveryStatusMethod() throws Exception {
        Class<?> status = Class.forName(STATUS);
        assertTrue(Modifier.isPublic(status.getModifiers()));
        List<String> gone = new ArrayList<>();
        for (String name : STATUS_FLAGS) {
            if (!isPublicStatic(status, name, boolean.class)) gone.add(name + "() boolean");
        }
        for (String name : STATUS_TEXTS) {
            if (!isPublicStatic(status, name, String.class)) gone.add(name + "() String");
        }
        assertTrue("SettingsStatus lost names other bundles call: " + gone, gone.isEmpty());
    }

    /** southstar21 opens HushGram's settings through SettingsEntry.open(Activity), which answers whether they show. */
    @Test
    public void settingsEntryStillOpens() throws Exception {
        Method open = Class.forName(ENTRY).getMethod("open", Activity.class);
        assertTrue(Modifier.isStatic(open.getModifiers()));
        assertEquals(boolean.class, open.getReturnType());
    }

    /**
     * southstar21 loads Settings, finds a setting by its key and puts it back to its default: the way its
     * Compatibility menu turns off Glass tab bar.
     */
    @Test
    public void aSettingIsStillFoundByItsKeyAndReset() throws Exception {
        Class<?> setting = Class.forName(SETTING);
        Method byPath = setting.getMethod("getSettingFromPath", String.class);
        assertTrue(Modifier.isStatic(byPath.getModifiers()));
        assertEquals(setting, byPath.getReturnType());
        Method reset = setting.getMethod("resetToDefault");
        assertFalse(Modifier.isStatic(reset.getModifiers()));
        assertEquals(Object.class, reset.getReturnType());

        Class<?> all = Class.forName(SETTINGS);
        assertTrue(Modifier.isPublic(all.getModifiers()));
        Field glass = all.getField("GLASS_TAB_BAR");
        Object glassSetting = glass.get(null);
        assertSame(glassSetting, byPath.invoke(null, "hushgram_glass_tab_bar"));

        Settings.GLASS_TAB_BAR.save(true);
        assertTrue(prefs().getBoolean("hushgram_glass_tab_bar", false));
        assertEquals(Boolean.FALSE, reset.invoke(glassSetting));
        // A setting at its default isn't kept in the file, so a reader's own default of off reads it.
        assertFalse(prefs().getBoolean("hushgram_glass_tab_bar", false));
    }

    /** southstar21 reads Pause and safe mode straight from morphe_prefs, and looks for the marker file. */
    @Test
    public void pauseSafeModeAndTheMarkerKeepTheirNames() throws Exception {
        Class<?> setting = Class.forName(SETTING);
        assertEquals("morphe_prefs", setting.getField("PREFERENCES_NAME").get(null));
        Method byPath = setting.getMethod("getSettingFromPath", String.class);
        Method save = setting.getMethod("save", Object.class);
        Method reset = setting.getMethod("resetToDefault");
        for (String key : Arrays.asList("hushgram_paused", "hushgram_safe_mode")) {
            Object found = byPath.invoke(null, key);
            assertNotNull(key, found);
            save.invoke(found, Boolean.TRUE);
            assertTrue(key, prefs().getBoolean(key, false));
            reset.invoke(found);
            assertFalse(key, prefs().getBoolean(key, false));
        }

        Class<?> pause = Class.forName("app.hushgram.extension.shared.settings.HushgramPause");
        assertEquals("hushgram-safe-mode", pause.getField("MARKER_FILE_NAME").get(null));
        Context context = RuntimeEnvironment.getApplication();
        File marker = (File) pause.getMethod("markerFile", Context.class).invoke(null, context);
        assertEquals(new File(context.getExternalFilesDir(null), "hushgram-safe-mode"), marker);
    }

    /** M3-Redesign hooks GlassTabBar: its public static methods keep their names, parameters and results. */
    @Test
    public void glassTabBarKeepsItsPublicStaticMethods() throws Exception {
        Set<String> present = new TreeSet<>();
        for (Method method : Class.forName(GLASS).getMethods()) {
            if (!Modifier.isStatic(method.getModifiers())) continue;
            StringBuilder signature = new StringBuilder(method.getReturnType().getTypeName()).append(' ')
                    .append(method.getName()).append('(');
            Class<?>[] parameters = method.getParameterTypes();
            for (int i = 0; i < parameters.length; i++) {
                if (i > 0) signature.append(", ");
                signature.append(parameters[i].getTypeName());
            }
            present.add(signature.append(')').toString());
        }
        List<String> gone = new ArrayList<>();
        for (String signature : GLASS_METHODS) {
            if (!present.contains(signature)) gone.add(signature);
        }
        if (!gone.isEmpty()) fail("GlassTabBar lost methods other bundles may hook: " + gone + "\nIt has: " + present);
    }

    private static boolean isPublicStatic(Class<?> owner, String name, Class<?> returns) {
        try {
            Method method = owner.getMethod(name);
            return Modifier.isStatic(method.getModifiers()) && method.getReturnType() == returns;
        } catch (NoSuchMethodException gone) {
            return false;
        }
    }

    private static SharedPreferences prefs() {
        return RuntimeEnvironment.getApplication().getSharedPreferences("morphe_prefs", Context.MODE_PRIVATE);
    }
}
