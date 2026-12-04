/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import app.hushgram.extension.instagram.direct.ViewerChat;
import app.hushgram.extension.instagram.direct.ViewerConfigs;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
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
        };
    }

    @Before
    public void allOff() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        for (BooleanSetting reader : readers()) reader.save(false);
        ViewerConfigs.install();
        HookStatus.clear();
    }

    @After
    public void restore() {
        for (BooleanSetting reader : readers()) reader.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ViewerConfigs.reset();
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
    public void theGlassBarsKeepVideoOnATexture() {
        assertKeptFor(Settings.GLASS_TAB_BAR, FamilyNames.GLASS_TAB_BAR);
        assertKeptFor(Settings.SEE_THROUGH_HOME_TOP_BAR, FamilyNames.HOME_TOP_BAR);
        assertKeptFor(Settings.GLASS_CHAT, FamilyNames.GLASS_CHAT);
        assertKeptFor(Settings.GLASS_STORY_REPLY_BOX, FamilyNames.GLASS_CHAT);
    }

    /** The reel bars' blur and ambient light copy pixels from a TextureView and find none on a SurfaceView. */
    @Test
    public void whatCopiesAVideosPixelsKeepsItOnATexture() {
        assertKeptFor(Settings.BLUR_REEL_BARS, FamilyNames.REEL_BLUR_BARS);
        assertKeptFor(Settings.AMBIENT_LIGHT, FamilyNames.AMBIENT_LIGHT);
        assertKeptFor(Settings.AMBIENT_LIGHT_STORIES, FamilyNames.AMBIENT_LIGHT);
    }

    /**
     * #1029, #912: a reel's frosted edges blur the video, and over a SurfaceView, which the blur can't read, they
     * fall back to a dark shade over its top and bottom. So they keep the video on a TextureView too.
     */
    @Test
    public void theReelEdgesKeepVideoOnATexture() {
        assertKeptFor(Settings.GLASS_REEL_EDGES, FamilyNames.GLASS_TAB_BAR);
    }

    /**
     * #1029: a reel opened from a chat looked dim next to the same reel in the Reels tab, and fine with HushGram
     * paused. The glass bars, the chat glass, the home top bar and ambient light draw nothing in a chat's reel
     * viewer, so there the choice stays Instagram's, as it is while paused, and the rest of the app keeps its
     * TextureView. The report counts each choice left alone under the switch that would have taken it.
     */
    @Test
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
            assertTrue(reader.key + ": the Reels tab", VideoSurface.textureOnly(tab));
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
}
