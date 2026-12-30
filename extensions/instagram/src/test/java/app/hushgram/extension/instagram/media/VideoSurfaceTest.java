/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import app.hushgram.extension.instagram.direct.ViewerChat;
import app.hushgram.extension.instagram.direct.ViewerConfigs;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Each switch that reads video, or wants it off HDR, keeps it on a TextureView. With none on, Instagram chooses.
 * A chat's reel viewer is kept on one only for the switches that act there (#1029).
 */
@RunWith(RobolectricTestRunner.class)
public class VideoSurfaceTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** The Reels tab's module name, as its player asks with it. */
    private final String tab = new String("clips_viewer_clips_tab");

    private static BooleanSetting[] readers() {
        return new BooleanSetting[] {
                Settings.TURN_OFF_HDR_BOOSTS,
                Settings.GLASS_TAB_BAR,
                Settings.GLASS_CHAT,
                Settings.GLASS_STORY_REPLY_BOX,
                Settings.SEE_THROUGH_HOME_TOP_BAR,
                Settings.BLUR_REEL_BARS,
                Settings.AMBIENT_LIGHT,
                Settings.AMBIENT_LIGHT_STORIES,
                Settings.GLASS_REEL_EDGES,
                Settings.GLASS_SHEETS,
        };
    }

    @Before
    public void allOff() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        for (BooleanSetting reader : readers()) reader.save(false);
        Settings.SMOOTH_VIDEO_PLAYBACK.save(false);
        Settings.GLASS_KEEP_REEL_HDR.save(false);
        Settings.ROUNDED_POST_CORNERS.save(false);
        Settings.WHOLE_REEL_IN_REEL_MENU.save(false);
        Settings.GLASS_TAB_BAR_FLOAT.save(true);
        Settings.GLASS_TAB_BAR_BLUR.save(true);
        Settings.GLASS_TAB_BAR_MATERIAL.save(false);
        Settings.GLASS_TAB_BAR_LIQUID.save(false);
        Built.refreshRate = true;
        ViewerConfigs.install();
        VideoSurface.resetForTests();
        HookStatus.clear();
    }

    @After
    public void restore() {
        for (BooleanSetting reader : readers()) reader.resetToDefault();
        Settings.SMOOTH_VIDEO_PLAYBACK.resetToDefault();
        Settings.GLASS_KEEP_REEL_HDR.resetToDefault();
        Settings.ROUNDED_POST_CORNERS.resetToDefault();
        Settings.WHOLE_REEL_IN_REEL_MENU.resetToDefault();
        Settings.GLASS_TAB_BAR_FLOAT.resetToDefault();
        Settings.GLASS_TAB_BAR_BLUR.resetToDefault();
        Settings.GLASS_TAB_BAR_MATERIAL.resetToDefault();
        Settings.GLASS_TAB_BAR_LIQUID.resetToDefault();
        Built.refreshRate = true;
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ViewerConfigs.reset();
        VideoSurface.resetForTests();
        HookStatus.clear();
    }

    private void assertKeptFor(BooleanSetting reader, String family) {
        reader.save(true);
        assertTrue(reader.key, VideoSurface.textureOnly(tab));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(family));
        assertTrue(report, report.contains(VideoSurface.KEPT + " 1"));
        reader.save(false);
        HookStatus.clear();
    }

    /** A module name built by a viewer opened from a chat, the way Instagram builds a new one for each viewer. */
    private static String chatViewer(ViewerConfigs.Config config) {
        String module = new String(config == ViewerConfigs.CHATS_BLEND ? "clips_viewer_clips_blend" : "clips_viewer_direct");
        ViewerChat.moduleBuilt(module, config);
        return module;
    }

    /** #85: HDR only renders on a SurfaceView, so holding HDR back keeps video off one. */
    @Test
    public void holdingBackHdrKeepsVideoOnATexture() {
        assertKeptFor(Settings.TURN_OFF_HDR_BOOSTS, FamilyNames.HDR_BOOST);
    }

    /** #430, #136, #144: the glass can't read a SurfaceView, so the video showed sharp through it. */
    @Test
    @Config(sdk = 36)
    public void theGlassBarsKeepVideoOnATexture() {
        assertKeptFor(Settings.GLASS_TAB_BAR, FamilyNames.GLASS_TAB_BAR);
        assertKeptFor(Settings.SEE_THROUGH_HOME_TOP_BAR, FamilyNames.HOME_TOP_BAR);
        assertKeptFor(Settings.GLASS_CHAT, FamilyNames.GLASS_CHAT);
        assertKeptFor(Settings.GLASS_STORY_REPLY_BOX, FamilyNames.GLASS_CHAT);
    }

    /**
     * #1209: with Keep HDR on reels under glass on, the glass gives way on the Reels viewers, so an HDR reel stays on
     * Instagram's SurfaceView, and is counted. Home's feed keeps the TextureView, and a switch acting on the reel itself
     * still keeps it there.
     */
    @Test
    @Config(sdk = {36, 37})
    public void keepHdrOnReelsLeavesReelsOnInstagramsViewUnderGlass() {
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_SHEETS.save(true);
        Settings.GLASS_KEEP_REEL_HDR.save(true);
        assertFalse("the Reels tab", VideoSurface.textureOnly(tab));
        assertFalse("a reel opened from Explore", VideoSurface.textureOnly(new String("clips_viewer_explore")));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains(VideoSurface.REEL_HDR_LEFT + " 2"));
        assertTrue("Home's feed keeps the blur", VideoSurface.textureOnly(new String("feed_timeline")));
        Settings.GLASS_REEL_EDGES.save(true);
        assertTrue("the reel edges still need the TextureView", VideoSurface.textureOnly(tab));
        Settings.GLASS_REEL_EDGES.save(false);
        Settings.GLASS_KEEP_REEL_HDR.save(false);
        assertTrue("off, the glass keeps it", VideoSurface.textureOnly(tab));
    }

    /** The report's line for [family], or an empty one when it has none. */
    private static String lineOf(String family) {
        for (String line : HookStatus.report()) {
            if (line.startsWith(family + ":")) return line;
        }
        return "";
    }

    /**
     * #1209: from Android 17 a floating glass pill blurs a video's SurfaceView itself, so Glass tab bar no longer takes a
     * reel, a feed video or a story to a TextureView, and an HDR video stays bright under the pill. Each one left there is
     * counted, reels apart from the rest. A chat's reel viewer is left as it was (#1029), and the glass sheets, which read
     * a video's pixels, still keep a feed video on a TextureView.
     */
    @Test
    @Config(sdk = 37)
    public void onAndroid17TheGlassTabBarLeavesVideosOnInstagramsViewToBlurThemThere() {
        Settings.GLASS_TAB_BAR.save(true);
        assertFalse("the Reels tab", VideoSurface.textureOnly(tab));
        assertFalse("a reel opened from Explore", VideoSurface.textureOnly(new String("clips_viewer_explore")));
        assertFalse("Home's feed", VideoSurface.textureOnly(new String("feed_timeline")));
        assertFalse("a profile's posts", VideoSurface.textureOnly(new String("feed_contextual_profile")));
        assertFalse("a story", VideoSurface.textureOnly(new String("reel_feed_timeline")));
        String bar = lineOf(FamilyNames.GLASS_TAB_BAR);
        assertTrue(bar, bar.contains(VideoSurface.REEL_BLURRED_LEFT + " 2"));
        assertTrue(bar, bar.contains(VideoSurface.VIDEO_BLURRED_LEFT + " 3"));
        assertFalse(bar, bar.contains(VideoSurface.REEL_HDR_LEFT));
        assertFalse(bar, bar.contains(VideoSurface.KEPT));
        assertFalse("a chat's reel viewer", VideoSurface.textureOnly(chatViewer(ViewerConfigs.CHAT)));
        assertTrue(lineOf(FamilyNames.GLASS_TAB_BAR), lineOf(FamilyNames.GLASS_TAB_BAR).contains(VideoSurface.CHAT_LEFT + " 1"));
        Settings.GLASS_SHEETS.save(true);
        assertTrue("the glass sheets read the feed video", VideoSurface.textureOnly(new String("feed_timeline")));
        assertTrue(lineOf(FamilyNames.GLASS_TAB_BAR), lineOf(FamilyNames.GLASS_TAB_BAR).contains(VideoSurface.KEPT + " 1"));
    }

    /**
     * #1209: a docked bar's glass shows the strip above it upside down, which a SurfaceView can't blur in place, so on
     * Android 17 a docked bar still takes Home's feed and a story to a TextureView. The Reels viewers stay on Instagram's
     * view, as they did before the pill floated there.
     */
    @Test
    @Config(sdk = 37)
    public void onAndroid17ADockedGlassBarStillKeepsFeedVideosOnATexture() {
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_FLOAT.save(false);
        assertTrue("Home's feed", VideoSurface.textureOnly(new String("feed_timeline")));
        assertTrue("a story", VideoSurface.textureOnly(new String("reel_feed_timeline")));
        assertFalse("the Reels tab", VideoSurface.textureOnly(tab));
        String bar = lineOf(FamilyNames.GLASS_TAB_BAR);
        assertTrue(bar, bar.contains(VideoSurface.KEPT + " 2"));
        assertTrue(bar, bar.contains(VideoSurface.REEL_BLURRED_LEFT + " 1"));
        assertFalse(bar, bar.contains(VideoSurface.VIDEO_BLURRED_LEFT));
    }

    /**
     * #1209: a glass pill that draws no blur reads nothing under it, so Glass tab bar leaves a reel and a feed video to
     * Instagram with its blur switch off or in the Material look, which is solid. The Material look rests while the
     * liquid look is on, and then the bar's blur reads the video again.
     */
    @Test
    @Config(sdk = 36)
    public void aGlassBarWithoutItsBlurLeavesVideoToInstagram() {
        String feed = new String("feed_timeline");
        Settings.GLASS_TAB_BAR.save(true);
        Settings.GLASS_TAB_BAR_BLUR.save(false);
        assertFalse("blur off: the Reels tab", VideoSurface.textureOnly(tab));
        assertFalse("blur off: Home's feed", VideoSurface.textureOnly(feed));
        Settings.GLASS_TAB_BAR_BLUR.save(true);
        Settings.GLASS_TAB_BAR_MATERIAL.save(true);
        assertFalse("the Material look: the Reels tab", VideoSurface.textureOnly(tab));
        assertFalse("the Material look: Home's feed", VideoSurface.textureOnly(feed));
        assertFalse(report(), report().contains(VideoSurface.KEPT));
        Settings.GLASS_TAB_BAR_LIQUID.save(true);
        assertTrue("the liquid look rests the Material one", VideoSurface.textureOnly(feed));
        Settings.GLASS_TAB_BAR_LIQUID.save(false);
        Settings.GLASS_TAB_BAR_MATERIAL.save(false);
        assertTrue("with its blur the bar reads the video", VideoSurface.textureOnly(feed));
        Settings.GLASS_TAB_BAR_BLUR.save(false);
        Settings.GLASS_SHEETS.save(true);
        assertTrue("the glass sheets still read it", VideoSurface.textureOnly(feed));
    }

    /** #1209: below Android 12 the glass pill has no blur to draw and reads nothing, so Instagram chooses. */
    @Test
    @Config(sdk = 30)
    public void belowAndroid12TheGlassBarLeavesVideoToInstagram() {
        Settings.GLASS_TAB_BAR.save(true);
        assertFalse("the Reels tab", VideoSurface.textureOnly(tab));
        assertFalse("Home's feed", VideoSurface.textureOnly(new String("feed_timeline")));
        assertFalse(report(), report().contains(VideoSurface.KEPT));
        Settings.SEE_THROUGH_HOME_TOP_BAR.save(true);
        assertTrue("Home's top bar still reads it", VideoSurface.textureOnly(new String("feed_timeline")));
    }

    /**
     * #1209 with #1029: the AV1 decoder's synthetic HDR is held off while a switch keeps some video on a TextureView,
     * since there it shows dim, and the decoder is set up with no word of the screen or the view. From Android 17 under
     * a floating pill Glass tab bar keeps no video there, a reel's or a feed post's, so the synthetic HDR is left on. A
     * docked bar still moves feed videos, and the glass sheets read them, so with either it stays held off.
     */
    @Test
    @Config(sdk = 37)
    public void onAndroid17UnderAFloatingPillTheAv1SyntheticHdrIsLeftOn() {
        Settings.GLASS_TAB_BAR.save(true);
        assertEquals("floating", 12, HdrBoost.enhancementMode(12));
        assertEquals("floating", 13, HdrBoost.enhancementMode(13));
        assertFalse(report(), report().contains(HdrBoost.SYNTHETIC_HDR_ON_TEXTURE));
        Settings.GLASS_TAB_BAR_FLOAT.save(false);
        assertEquals("docked", 0, HdrBoost.enhancementMode(12));
        Settings.GLASS_TAB_BAR_FLOAT.save(true);
        Settings.GLASS_SHEETS.save(true);
        assertEquals("the glass sheets", 0, HdrBoost.enhancementMode(13));
        String bar = lineOf(FamilyNames.GLASS_TAB_BAR);
        assertTrue(bar, bar.contains(HdrBoost.SYNTHETIC_HDR_ON_TEXTURE + " 2"));
    }

    /**
     * #1209: on Android 16 Glass tab bar's blur still takes feed videos to a TextureView, so it holds the AV1 decoder's
     * synthetic HDR off, as before. A pill that draws no blur moves no video and holds nothing off.
     */
    @Test
    @Config(sdk = 36)
    public void onAndroid16TheGlassBarHoldsTheAv1SyntheticHdrOffOnlyWhileItReadsVideo() {
        Settings.GLASS_TAB_BAR.save(true);
        assertEquals(0, HdrBoost.enhancementMode(12));
        Settings.GLASS_TAB_BAR_BLUR.save(false);
        assertEquals("without its blur", 12, HdrBoost.enhancementMode(12));
        String bar = lineOf(FamilyNames.GLASS_TAB_BAR);
        assertTrue(bar, bar.contains(HdrBoost.SYNTHETIC_HDR_ON_TEXTURE + " 1"));
    }

    /**
     * #1209: on Android 16 Glass tab bar still takes a reel to a TextureView, since the bar can't blur its SurfaceView
     * there. Keep HDR on reels under glass is how a reel keeps its HDR there.
     */
    @Test
    @Config(sdk = 36)
    public void onAndroid16TheGlassTabBarStillKeepsReelsOnATexture() {
        Settings.GLASS_TAB_BAR.save(true);
        assertTrue("the Reels tab", VideoSurface.textureOnly(tab));
        assertTrue("a reel opened from Explore", VideoSurface.textureOnly(new String("clips_viewer_explore")));
        String bar = lineOf(FamilyNames.GLASS_TAB_BAR);
        assertTrue(bar, bar.contains(VideoSurface.KEPT + " 2"));
        assertFalse(bar, bar.contains(VideoSurface.REEL_BLURRED_LEFT));
    }

    /**
     * #1209: from Android 17 every other switch {@code asking()} answers for still takes a reel to a TextureView, alone
     * or with Glass tab bar on, and the report names it, not the bar: holding HDR back, the reel edges and the glass
     * sheets, which read the reel's pixels, the chat glass, the story reply box, Home's top bar and the reel bars' blur.
     * Ambient light reads the reel's SurfaceView (#1201).
     */
    @Test
    @Config(sdk = 37)
    public void onAndroid17EveryOtherSwitchStillKeepsAReelOnATexture() {
        BooleanSetting[] others = {
                Settings.TURN_OFF_HDR_BOOSTS, Settings.GLASS_REEL_EDGES, Settings.GLASS_SHEETS, Settings.GLASS_CHAT,
                Settings.GLASS_STORY_REPLY_BOX, Settings.SEE_THROUGH_HOME_TOP_BAR, Settings.BLUR_REEL_BARS,
        };
        String[] families = {
                FamilyNames.HDR_BOOST, FamilyNames.GLASS_TAB_BAR, FamilyNames.GLASS_TAB_BAR, FamilyNames.GLASS_CHAT,
                FamilyNames.GLASS_CHAT, FamilyNames.HOME_TOP_BAR, FamilyNames.REEL_BLUR_BARS,
        };
        for (int at = 0; at < others.length; at++) {
            for (boolean withBar : new boolean[] {false, true}) {
                Settings.GLASS_TAB_BAR.save(withBar);
                others[at].save(true);
                String what = others[at].key + (withBar ? " with Glass tab bar" : "");
                assertTrue(what, VideoSurface.textureOnly(tab));
                String line = lineOf(families[at]);
                assertTrue(what + ": " + line, line.contains(VideoSurface.KEPT + " 1"));
                assertFalse(what + ": " + line, line.contains(VideoSurface.REEL_BLURRED_LEFT));
                if (!families[at].equals(FamilyNames.GLASS_TAB_BAR)) {
                    assertEquals(what, "", lineOf(FamilyNames.GLASS_TAB_BAR));
                }
                others[at].save(false);
                Settings.GLASS_TAB_BAR.save(false);
                HookStatus.clear();
            }
        }
    }

    /**
     * #868 with #1209: from Android 17 Glass tab bar's floating pill leaves a reel and a feed video to Smoother video
     * playback, which puts them on a SurfaceView. With the bar docked, Home's feed stays on a TextureView for it.
     */
    @Test
    @Config(sdk = 37, shadows = Built.class)
    public void onAndroid17SmootherPlaybackPutsVideosUnderTheGlassPillOnASurface() {
        Settings.SMOOTH_VIDEO_PLAYBACK.save(true);
        Settings.GLASS_TAB_BAR.save(true);
        assertEquals("the Reels tab", "surface", hook(tab));
        assertEquals("Home's feed", "surface", hook(new String("feed_timeline")));
        String report = report();
        assertTrue(report, report.contains(VideoSurface.SURFACE + " 2"));
        assertFalse(report, report.contains(VideoSurface.SURFACE_LEFT));
        HookStatus.clear();
        Settings.GLASS_TAB_BAR_FLOAT.save(false);
        assertEquals("docked: Home's feed", "texture", hook(new String("feed_timeline")));
        assertEquals("docked: the Reels tab", "surface", hook(tab));
        report = report();
        assertTrue(report, report.contains(VideoSurface.SURFACE_LEFT + FamilyNames.GLASS_TAB_BAR + " 1"));
        Settings.GLASS_TAB_BAR_FLOAT.save(true);
        Settings.GLASS_SHEETS.save(true);
        assertEquals("the glass sheets read the reel", "texture", hook(tab));
        assertEquals("the glass sheets read the feed video", "texture", hook(new String("feed_timeline")));
    }

    /**
     * The reel bars' blur copies pixels from a TextureView and finds none on a SurfaceView. Ambient light does too for a
     * feed video and a story.
     */
    @Test
    public void whatCopiesAVideosPixelsKeepsItOnATexture() {
        assertKeptFor(Settings.BLUR_REEL_BARS, FamilyNames.REEL_BLUR_BARS);
        for (BooleanSetting ambient : new BooleanSetting[] {Settings.AMBIENT_LIGHT, Settings.AMBIENT_LIGHT_STORIES}) {
            ambient.save(true);
            assertTrue(ambient.key + ": Home's feed", VideoSurface.textureOnly(new String("feed_timeline")));
            assertTrue(ambient.key + ": a story", VideoSurface.textureOnly(new String("reel_feed_timeline")));
            assertTrue(report(), lineOf(FamilyNames.AMBIENT_LIGHT).contains(VideoSurface.KEPT + " 2"));
            ambient.save(false);
            HookStatus.clear();
        }
    }

    /**
     * #1201: a reel on a TextureView redraws the window for each video frame, about 44 times a second with Ambient light
     * on against 10 with it off. The glow reads a reel's SurfaceView, so in the Reels viewers neither Ambient light
     * switch takes the reel there any more, and the report counts each reel left on Instagram's view. A feed video
     * still goes there for it, and so does a reel for a switch with its own reason, holding HDR back among them.
     * Smoother video playback puts the reel on a SurfaceView with Ambient light on. Once a reel's SurfaceView kept
     * giving the glow nothing, Ambient light takes the Reels viewers' reels to a TextureView again.
     */
    @Test
    @Config(sdk = 36, shadows = Built.class)
    public void ambientLightLeavesTheReelsViewersOnInstagramsView() {
        String feed = new String("feed_timeline");
        String explore = new String("clips_viewer_explore");
        Settings.AMBIENT_LIGHT.save(true);
        assertFalse("the Reels tab", VideoSurface.textureOnly(tab));
        assertFalse("a reel opened full screen", VideoSurface.textureOnly(explore));
        assertTrue("Home's feed is unchanged", VideoSurface.textureOnly(feed));
        String line = lineOf(FamilyNames.AMBIENT_LIGHT);
        assertTrue(line, line.contains(VideoSurface.REEL_AMBIENT_LEFT + " 2"));
        assertTrue(line, line.contains(VideoSurface.KEPT + " 1"));
        Settings.AMBIENT_LIGHT_STORIES.save(true);
        assertFalse("a story's light draws nothing on Reels", VideoSurface.textureOnly(tab));
        Settings.AMBIENT_LIGHT.save(false);
        assertFalse("the stories' light alone", VideoSurface.textureOnly(tab));
        Settings.AMBIENT_LIGHT.save(true);

        Settings.TURN_OFF_HDR_BOOSTS.save(true);
        assertTrue("holding HDR back still needs it", VideoSurface.textureOnly(tab));
        Settings.TURN_OFF_HDR_BOOSTS.save(false);
        Settings.GLASS_KEEP_REEL_HDR.save(true);
        assertFalse("with Keep HDR on reels under glass", VideoSurface.textureOnly(tab));
        Settings.GLASS_KEEP_REEL_HDR.save(false);
        Settings.SMOOTH_VIDEO_PLAYBACK.save(true);
        assertEquals("smoother playback", "surface", hook(tab));
        assertEquals("smoother playback: Home's feed", "texture", hook(feed));
        Settings.SMOOTH_VIDEO_PLAYBACK.save(false);
        assertFalse("a chat's reel viewer as before", VideoSurface.textureOnly(chatViewer(ViewerConfigs.CHAT)));

        HookStatus.clear();
        assertTrue("given up on once", VideoSurface.reelCopiesFailed());
        assertFalse("and not again", VideoSurface.reelCopiesFailed());
        assertTrue("then the Reels tab", VideoSurface.textureOnly(tab));
        assertTrue("then a reel opened full screen", VideoSurface.textureOnly(explore));
        assertTrue(lineOf(FamilyNames.AMBIENT_LIGHT), lineOf(FamilyNames.AMBIENT_LIGHT).contains(VideoSurface.KEPT + " 2"));
        Settings.AMBIENT_LIGHT.save(false);
        assertFalse("the stories' light alone still draws nothing there", VideoSurface.textureOnly(tab));
    }

    /**
     * #1029, #912: a reel's frosted edges blur the video, and over a SurfaceView, which the blur can't read, they
     * fall back to a dark shade over its top and bottom. So they keep the video on a TextureView too.
     */
    @Test
    public void theReelEdgesKeepVideoOnATexture() {
        assertKeptFor(Settings.GLASS_REEL_EDGES, FamilyNames.GLASS_TAB_BAR);
    }

    /** #912: a reel on a SurfaceView is left sharp behind the share and comments sheets, its buttons showing through. */
    @Test
    public void theGlassSheetsKeepVideoOnATexture() {
        assertKeptFor(Settings.GLASS_SHEETS, FamilyNames.GLASS_TAB_BAR);
    }

    /**
     * #1029: a reel opened from a chat looked dim next to the same reel in the Reels tab, and fine with HushGram
     * paused. The glass bars, the chat glass, the home top bar and ambient light draw nothing in a chat's reel
     * viewer, so there the choice stays Instagram's, as it is while paused, and the rest of the app keeps its
     * TextureView. The report counts each choice left alone under the switch that would have taken it.
     */
    @Test
    @Config(sdk = 36)
    public void aChatsReelViewerKeepsInstagramsViewForSwitchesThatDontDrawThere() {
        String chat = chatViewer(ViewerConfigs.CHAT);
        String chatsBlend = chatViewer(ViewerConfigs.CHATS_BLEND);
        BooleanSetting[] elsewhere = {
                Settings.GLASS_TAB_BAR,
                Settings.GLASS_CHAT,
                Settings.GLASS_STORY_REPLY_BOX,
                Settings.SEE_THROUGH_HOME_TOP_BAR,
                Settings.AMBIENT_LIGHT,
                Settings.AMBIENT_LIGHT_STORIES,
        };
        for (BooleanSetting reader : elsewhere) {
            reader.save(true);
            assertFalse(reader.key + ": a chat's viewer", VideoSurface.textureOnly(chat));
            assertFalse(reader.key + ": a chat's viewer opened as its Blend's", VideoSurface.textureOnly(chatsBlend));
            assertTrue(reader.key + ": Home's feed", VideoSurface.textureOnly(new String("feed_timeline")));
            String report = String.join("\n", HookStatus.report());
            assertTrue(report, report.contains(VideoSurface.CHAT_LEFT + " 2"));
            assertTrue(report, report.contains(VideoSurface.KEPT + " 1"));
            assertFalse(report, report.contains(VideoSurface.CHAT_KEPT));
            reader.save(false);
            HookStatus.clear();
        }
    }

    /**
     * #1029: holding HDR back, the reel bars' blur and the reel edges all act in a chat's reel viewer, so it stays on
     * a TextureView for them, counted apart from the rest of the app's videos. A Blend opened from the inbox holds
     * no chat and is kept like any other screen.
     */
    @Test
    public void aChatsReelViewerStaysOnATextureForTheSwitchesThatActThere() {
        String chat = chatViewer(ViewerConfigs.CHAT);
        String inboxBlend = new String("clips_viewer_clips_blend");
        ViewerChat.moduleBuilt(inboxBlend, ViewerConfigs.BLEND);
        BooleanSetting[] there = {Settings.TURN_OFF_HDR_BOOSTS, Settings.BLUR_REEL_BARS, Settings.GLASS_REEL_EDGES};
        String[] families = {FamilyNames.HDR_BOOST, FamilyNames.REEL_BLUR_BARS, FamilyNames.GLASS_TAB_BAR};
        for (int at = 0; at < there.length; at++) {
            there[at].save(true);
            Settings.GLASS_TAB_BAR.save(at != 2);
            assertTrue(there[at].key + ": a chat's viewer", VideoSurface.textureOnly(chat));
            assertTrue(there[at].key + ": a Blend from the inbox", VideoSurface.textureOnly(inboxBlend));
            String report = String.join("\n", HookStatus.report());
            assertTrue(report, report.contains(families[at]));
            assertTrue(report, report.contains(VideoSurface.CHAT_KEPT + " 1"));
            assertTrue(report, report.contains(VideoSurface.KEPT + " 1"));
            assertFalse(report, report.contains(VideoSurface.CHAT_LEFT));
            there[at].save(false);
            Settings.GLASS_TAB_BAR.save(false);
            HookStatus.clear();
        }
    }

    @Test
    public void withEverySwitchOffInstagramChooses() {
        assertFalse(VideoSurface.textureOnly(tab));
        assertFalse(VideoSurface.textureOnly(chatViewer(ViewerConfigs.CHAT)));
        assertFalse(VideoSurface.textureOnly(null));
        assertFalse(String.join("\n", HookStatus.report()).contains(VideoSurface.KEPT));
    }

    @Test
    public void whilePausedInstagramChooses() {
        String chat = chatViewer(ViewerConfigs.CHAT);
        for (BooleanSetting reader : readers()) reader.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(VideoSurface.textureOnly(tab));
        assertFalse(VideoSurface.textureOnly(chat));
        String report = String.join("\n", HookStatus.report());
        assertFalse(report, report.contains(VideoSurface.KEPT));
        assertFalse(report, report.contains(VideoSurface.CHAT_LEFT));
    }

    /** What the patched choice answers [module], the way the hook asks: TextureView, SurfaceView or Instagram's own. */
    private static String hook(String module) {
        if (VideoSurface.textureOnly(module)) return "texture";
        return VideoSurface.surfaceOnly(module) ? "surface" : "instagram";
    }

    private static String report() {
        return String.join("\n", HookStatus.report());
    }

    /**
     * #868: a TextureView shows the newest frame it holds each time the window draws, so two frames landing in one
     * refresh drop the first and show the next twice. With Smoother video playback on, reels and feed videos go on a
     * SurfaceView, whose frames the screen times, and the report counts each one under the patch the switch is in.
     */
    @Test
    @Config(shadows = Built.class)
    public void smootherPlaybackPutsReelsAndFeedVideosOnASurface() {
        Settings.SMOOTH_VIDEO_PLAYBACK.save(true);
        assertEquals("the Reels tab", "surface", hook(tab));
        assertEquals("Home's feed", "surface", hook(new String("feed_timeline")));
        assertEquals("a reel opened from Explore", "surface", hook(new String("clips_viewer_explore")));
        String report = report();
        assertTrue(report, report.contains(FamilyNames.REFRESH_RATE));
        assertTrue(report, report.contains(VideoSurface.SURFACE + " 3"));
        assertFalse(report, report.contains(VideoSurface.SURFACE_LEFT));
    }

    /** A story, or a screen that names none, keeps Instagram's choice: the switch is for reels and feed videos. */
    @Test
    @Config(shadows = Built.class)
    public void storiesAndOtherScreensKeepInstagramsChoice() {
        Settings.SMOOTH_VIDEO_PLAYBACK.save(true);
        assertEquals("instagram", hook(new String("reel_feed_timeline")));
        assertEquals("instagram", hook(null));
        assertFalse(report(), report().contains(VideoSurface.SURFACE));
    }

    /**
     * #868: the glass, the blur, ambient light and Turn off HDR brightness boosts need the video on a TextureView, so
     * each of them wins over Smoother video playback, and the report counts which one kept it there, under the patch
     * Smoother video playback is in.
     */
    @Test
    @Config(sdk = 36, shadows = Built.class)
    public void aSwitchThatNeedsATextureWinsOverSmootherPlayback() {
        Settings.SMOOTH_VIDEO_PLAYBACK.save(true);
        BooleanSetting[] readers = readers();
        String[] families = {
                FamilyNames.HDR_BOOST, FamilyNames.GLASS_TAB_BAR, FamilyNames.GLASS_CHAT, FamilyNames.GLASS_CHAT,
                FamilyNames.HOME_TOP_BAR, FamilyNames.REEL_BLUR_BARS, FamilyNames.AMBIENT_LIGHT, FamilyNames.AMBIENT_LIGHT,
                FamilyNames.GLASS_TAB_BAR, FamilyNames.GLASS_TAB_BAR,
        };
        for (int at = 0; at < readers.length; at++) {
            readers[at].save(true);
            // Ambient light reads a reel's SurfaceView (#1201), so a feed video is where it still wins.
            boolean ambient = families[at].equals(FamilyNames.AMBIENT_LIGHT);
            assertEquals(readers[at].key, "texture", hook(ambient ? new String("feed_timeline") : tab));
            assertEquals(readers[at].key + ": a story isn't the switch's", "texture", hook(new String("reel_feed_timeline")));
            String report = report();
            assertTrue(report, report.contains(VideoSurface.SURFACE_LEFT + families[at] + " 1"));
            assertFalse(report, report.contains(VideoSurface.SURFACE + " "));
            readers[at].save(false);
            HookStatus.clear();
        }
    }

    /**
     * #868: Rounded corners on posts rounds a feed video with its frame, which cuts a TextureView but not a
     * SurfaceView, and Whole reel in the reel menu scales a reel's TextureView. Instagram's own choice suits both, so
     * neither keeps a video off a SurfaceView Instagram picks, but each wins over Smoother video playback for the
     * videos it acts on, and the report names it.
     */
    @Test
    @Config(shadows = Built.class)
    public void roundedCornersAndTheReelMenusWholeReelKeepTheirVideosFromSmootherPlayback() {
        Settings.SMOOTH_VIDEO_PLAYBACK.save(true);
        String feed = new String("feed_timeline");
        Settings.ROUNDED_POST_CORNERS.save(true);
        assertEquals("Home's feed", "instagram", hook(feed));
        assertEquals("the Reels tab isn't rounded", "surface", hook(tab));
        String report = report();
        assertTrue(report, report.contains(VideoSurface.SURFACE_LEFT + FamilyNames.ROUNDED_POST_CORNERS + " 1"));
        assertTrue(report, report.contains(VideoSurface.SURFACE + " 1"));
        Settings.ROUNDED_POST_CORNERS.save(false);
        HookStatus.clear();

        Settings.WHOLE_REEL_IN_REEL_MENU.save(true);
        assertEquals("the Reels tab", "instagram", hook(tab));
        assertEquals("a reel opened from Explore", "instagram", hook(new String("clips_viewer_explore")));
        assertEquals("Home's feed has no reel menu", "surface", hook(feed));
        report = report();
        assertTrue(report, report.contains(VideoSurface.SURFACE_LEFT + VideoSurface.WHOLE_REEL_MENU + " 2"));
        assertTrue(report, report.contains(VideoSurface.SURFACE + " 1"));
        Settings.WHOLE_REEL_IN_REEL_MENU.save(false);
        HookStatus.clear();

        Settings.SMOOTH_VIDEO_PLAYBACK.save(false);
        Settings.ROUNDED_POST_CORNERS.save(true);
        Settings.WHOLE_REEL_IN_REEL_MENU.save(true);
        assertEquals("instagram", hook(feed));
        assertEquals("instagram", hook(tab));
        assertFalse("off, nothing is counted", report().contains(VideoSurface.SURFACE_LEFT));
    }

    /**
     * #868 with #1029: in a chat's reel viewer only holding HDR back, the reel bars' blur and the reel edges act, so
     * the glass bars leave it to Smoother video playback there while the Reels tab stays on a TextureView for them.
     */
    @Test
    @Config(sdk = 36, shadows = Built.class)
    public void inAChatsReelViewerOnlyTheSwitchesThatActThereWin() {
        Settings.SMOOTH_VIDEO_PLAYBACK.save(true);
        String chat = chatViewer(ViewerConfigs.CHAT);
        Settings.GLASS_TAB_BAR.save(true);
        assertEquals("a chat's viewer", "surface", hook(chat));
        assertEquals("the Reels tab", "texture", hook(tab));
        String report = report();
        assertTrue(report, report.contains(VideoSurface.SURFACE + " 1"));
        assertTrue(report, report.contains(VideoSurface.SURFACE_LEFT + FamilyNames.GLASS_TAB_BAR + " 1"));
        Settings.GLASS_TAB_BAR.save(false);
        HookStatus.clear();

        Settings.TURN_OFF_HDR_BOOSTS.save(true);
        assertEquals("a chat's viewer", "texture", hook(chat));
        report = report();
        assertTrue(report, report.contains(VideoSurface.SURFACE_LEFT + FamilyNames.HDR_BOOST + " 1"));
        assertFalse(report, report.contains(VideoSurface.SURFACE + " "));
    }

    /** Off, paused or left out of the build, Smoother video playback leaves every choice to Instagram and counts none. */
    @Test
    @Config(sdk = 36, shadows = Built.class)
    public void offPausedOrOutOfTheBuildInstagramChooses() {
        assertEquals("off", "instagram", hook(tab));
        Settings.SMOOTH_VIDEO_PLAYBACK.save(true);
        Built.refreshRate = false;
        assertEquals("not in the build", "instagram", hook(tab));
        Settings.GLASS_TAB_BAR.save(true);
        assertEquals("not in the build, the glass still wins", "texture", hook(tab));
        Settings.GLASS_TAB_BAR.save(false);
        Built.refreshRate = true;
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused", "instagram", hook(tab));
        String report = report();
        assertFalse(report, report.contains(VideoSurface.SURFACE));
        assertFalse(report, report.contains(VideoSurface.SURFACE_LEFT));
    }

    /** Before Android 11 Instagram never plays on a SurfaceView, and the switch doesn't start it. */
    @Test
    @Config(sdk = 28, shadows = Built.class)
    public void beforeAndroid11InstagramChooses() {
        Settings.SMOOTH_VIDEO_PLAYBACK.save(true);
        assertEquals("instagram", hook(tab));
        assertFalse(report(), report().contains(VideoSurface.SURFACE));
    }

    /** This build has Use the highest refresh rate, as the patch writes its status method, unless a test says not. */
    @Implements(value = SettingsStatus.class, isInAndroidSdk = false)
    public static class Built {
        static boolean refreshRate = true;

        @Implementation protected static boolean refreshRate() { return refreshRate; }
    }
}
