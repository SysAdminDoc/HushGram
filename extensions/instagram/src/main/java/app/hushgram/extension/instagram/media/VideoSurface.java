/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import android.os.Build;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.direct.ViewerChat;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Which of Instagram's two video views a video plays on, while a switch here needs the one it can read.
 *
 * <p>Instagram's player draws on a TextureView, or on a SurfaceView when a server option and a list of
 * screens say so. That choice is made per account and per screen, so one phone can meet both in one
 * feed. A SurfaceView's picture is a layer of its own behind the window: the glass bars, the reel bars'
 * blur, a reel's frosted edges, the glass sheets and ambient light can't read it, and the video shows sharp through the
 * glass (#430, #136, #144). It's also the only view Instagram renders HDR on, so it's how a brighter
 * video gets past Turn off HDR brightness boosts (#85).
 *
 * <p>The patch puts {@link #textureOnly} first in the method making that choice, with the module name
 * of the screen asking. While one of those switches is on the answer is TextureView, and with none on,
 * or paused, the choice stays Instagram's. Turning one on costs that account its HDR video, which is
 * what it's asking for or can't be read past.
 *
 * <p>A reel opened from a chat plays in a Reels viewer of its own, which Instagram may put on a
 * SurfaceView where the Reels tab isn't, and its HDR and synthetic HDR picture is made for that view.
 * Moved to a TextureView by a switch that draws nothing there, it looked dim next to the same reel in
 * the Reels tab, and fine with HushGram paused (#1029). So a chat's viewer ({@link ViewerChat#fromChat})
 * is kept on a TextureView only for the switches that act in it: holding HDR back, the reel bars' blur
 * and the reel edges. For the rest the choice stays Instagram's, as it is while paused.
 *
 * <p>Smoother video playback goes the other way ({@link #surfaceOnly}, #868): the patch asks it right
 * after {@link #textureOnly}, and for a reel or feed player it answers SurfaceView wherever Instagram
 * would choose. A TextureView shows the newest frame it has each time the window draws, so two frames
 * landing in one refresh drop the first and show the next twice (a vivo X300 Ultra dropped 103 of 600
 * frames of a 60 fps reel at 60 Hz that way), and a SurfaceView's frames are timed by the screen. The
 * switches above win over it, since {@link #textureOnly} answers first, and in a chat's reel viewer the
 * ones that act there do. So do two that need a TextureView without changing Instagram's choice: Rounded
 * corners on posts, whose frame cuts a feed video's TextureView but not a SurfaceView, for feed videos,
 * and Whole reel in the reel menu, which scales a reel's TextureView, for reels. The report counts each
 * video put on a SurfaceView, and each one a switch kept on a TextureView, under Use the highest refresh
 * rate, the patch the switch belongs to.
 */
public final class VideoSurface {
    /** How the report counts a choice this answered, under the switch that asked for it. */
    static final String KEPT = "Videos kept on a TextureView";

    /** How the report counts a chat's reel viewer kept on a TextureView, under the switch that asked for it. */
    static final String CHAT_KEPT = "Chat reel videos kept on a TextureView";

    /**
     * How the report counts a chat's reel viewer left on Instagram's choice, under the switch that would have
     * taken it elsewhere in the app (#1029).
     */
    static final String CHAT_LEFT = "Chat reel videos left on Instagram's view";

    /** How the report counts a reel left on Instagram's view for its HDR, the glass giving way there (#1209). */
    static final String REEL_HDR_LEFT = "Reels left on Instagram's view for HDR";

    /** How the report counts a reel or feed video Smoother video playback put on a SurfaceView (#868). */
    static final String SURFACE = "Videos put on a SurfaceView";

    /**
     * How the report counts a reel or feed video Smoother video playback would have put on a SurfaceView,
     * left on a TextureView instead: the name of the switch that needs it follows.
     */
    static final String SURFACE_LEFT = "Videos left on a TextureView for ";

    /** How the report names Whole reel in the reel menu after {@link #SURFACE_LEFT}. */
    static final String WHOLE_REEL_MENU = "Whole reel in the reel menu";

    /** The first Android, 11, Instagram plays video on a SurfaceView on: its own choice answers no below it. */
    static final int SURFACE_SDK = 30;

    /** The last line the debug log was given, so a run of the same answer for the same screen logs once. */
    private static volatile String lastLine;

    private VideoSurface() {
    }

    /**
     * Injected first in Instagram's choice of a SurfaceView, with [module], the module name of the screen
     * asking. Answers whether to skip that choice and use a TextureView. Never throws, and never waits for
     * the settings: before they're ready the choice stays Instagram's.
     */
    public static boolean textureOnly(@Nullable String module) {
        try {
            if (!Utils.settingsReady()) return false;
            String family = asking();
            if (family == null) return false;
            if (!ViewerChat.fromChat(module) && reelHdrKept(module)) {
                String onReel = askingOnReels();
                if (onReel == null) {
                    HookStatus.invoked(FamilyNames.GLASS_TAB_BAR);
                    HookStatus.counted(FamilyNames.GLASS_TAB_BAR, REEL_HDR_LEFT);
                    log(module, "a reel, left on Instagram's view for its HDR: " + family + " gives way");
                    return false;
                }
                family = onReel;
            }
            if (!ViewerChat.fromChat(module)) {
                HookStatus.invoked(family);
                HookStatus.counted(family, KEPT);
                leftForSmooth(module, family);
                log(module, "kept on a TextureView for " + family);
                return true;
            }
            String there = askingInChat();
            if (there == null) {
                HookStatus.invoked(family);
                HookStatus.counted(family, CHAT_LEFT);
                log(module, "a chat's reel viewer, left on Instagram's view: " + family + " draws nothing there");
                return false;
            }
            HookStatus.invoked(there);
            HookStatus.counted(there, CHAT_KEPT);
            leftForSmooth(module, there);
            log(module, "a chat's reel viewer, kept on a TextureView for " + there);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.HDR_BOOST, "video surface", failure);
            return false;
        }
    }

    /**
     * Injected right after {@link #textureOnly} answers no, with the same [module]. Answers whether to skip
     * Instagram's choice and use a SurfaceView: yes for a reel or feed player while Smoother video playback
     * is on, from Android 11, the first Instagram plays video on a SurfaceView on. A switch that needs a
     * TextureView there wins, though {@link #textureOnly} has already answered for most of them, and so does
     * one of {@link #needsTexture}. Instagram still puts a player whose screen insists on a TextureView on
     * one. Never throws, and never waits for the settings.
     */
    public static boolean surfaceOnly(@Nullable String module) {
        try {
            if (!smoothing(module)) return false;
            String needing = ViewerChat.fromChat(module) ? askingInChat() : reelHdrKept(module) ? askingOnReels() : asking();
            if (needing != null) return false;
            String needs = needsTexture(module);
            if (needs != null) {
                leftForSmooth(module, needs);
                return false;
            }
            HookStatus.invoked(FamilyNames.REFRESH_RATE);
            HookStatus.counted(FamilyNames.REFRESH_RATE, SURFACE);
            log(module, "put on a SurfaceView for smoother playback");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REFRESH_RATE, "smooth video surface", failure);
            return false;
        }
    }

    /**
     * Whether Smoother video playback asks for [module]'s player: the settings are ready, the patch is in
     * the build and the switch is on, the phone runs Android 11 or newer, and it's a reel or a feed video.
     */
    private static boolean smoothing(@Nullable String module) {
        return module != null && (module.startsWith("clips_viewer") || module.startsWith("feed_"))
                && Build.VERSION.SDK_INT >= SURFACE_SDK && Utils.settingsReady() && SettingsStatus.refreshRate()
                && Settings.SMOOTH_VIDEO_PLAYBACK.get();
    }

    /**
     * The switch needing [module]'s video on a TextureView that {@link #textureOnly} doesn't answer for, since
     * Instagram's own choice already suits it, or null. Rounded corners on posts rounds a feed video with its
     * frame, which cuts a TextureView drawn inside it but not a SurfaceView's layer, and Whole reel in the reel
     * menu scales the reel's TextureView.
     */
    @Nullable
    private static String needsTexture(String module) {
        if (module.startsWith("feed_") && Settings.ROUNDED_POST_CORNERS.get()) return FamilyNames.ROUNDED_POST_CORNERS;
        if (module.startsWith("clips_viewer") && Settings.WHOLE_REEL_IN_REEL_MENU.get()) return WHOLE_REEL_MENU;
        return null;
    }

    /** Counts a player Smoother video playback asked a SurfaceView for and [family] kept on a TextureView. */
    private static void leftForSmooth(@Nullable String module, String family) {
        if (!smoothing(module)) return;
        HookStatus.invoked(FamilyNames.REFRESH_RATE);
        HookStatus.counted(FamilyNames.REFRESH_RATE, SURFACE_LEFT + family);
    }

    /**
     * The switch keeping video on a TextureView, the first one on, or null when none is, HushGram is paused
     * or the settings aren't ready. The AV1 decoder's synthetic HDR is held off while one is (#1029).
     */
    @Nullable
    static String keeping() {
        return Utils.settingsReady() ? asking() : null;
    }

    /** The switch that needs a TextureView, the first one on, or null when none is. */
    @Nullable
    private static String asking() {
        if (Settings.TURN_OFF_HDR_BOOSTS.get()) return FamilyNames.HDR_BOOST;
        if (Settings.GLASS_TAB_BAR.get() || Settings.GLASS_REEL_EDGES.get() || Settings.GLASS_SHEETS.get()) {
            return FamilyNames.GLASS_TAB_BAR;
        }
        if (Settings.GLASS_CHAT.get() || Settings.GLASS_STORY_REPLY_BOX.get()) return FamilyNames.GLASS_CHAT;
        if (Settings.SEE_THROUGH_HOME_TOP_BAR.get()) return FamilyNames.HOME_TOP_BAR;
        if (Settings.BLUR_REEL_BARS.get()) return FamilyNames.REEL_BLUR_BARS;
        if (Settings.AMBIENT_LIGHT.get() || Settings.AMBIENT_LIGHT_STORIES.get()) return FamilyNames.AMBIENT_LIGHT;
        return null;
    }

    /**
     * Whether [module] is a Reels viewer while Keep HDR on reels under glass is on (#1209): the glass gives way
     * there and only {@link #askingOnReels} can keep the reel on a TextureView.
     */
    private static boolean reelHdrKept(@Nullable String module) {
        return module != null && module.startsWith("clips_viewer") && Settings.GLASS_KEEP_REEL_HDR.get();
    }

    /**
     * The switch that needs a reel on a TextureView while Keep HDR on reels under glass is on, or null (#1209):
     * the ones acting on the reel itself, holding HDR back, the reel edges' and bars' blur and ambient light. The
     * glass bars, sheets, chats and Home's top bar give way, and the bar takes its frosted tint over Reels.
     */
    @Nullable
    private static String askingOnReels() {
        if (Settings.TURN_OFF_HDR_BOOSTS.get()) return FamilyNames.HDR_BOOST;
        if (Settings.GLASS_REEL_EDGES.get()) return FamilyNames.GLASS_TAB_BAR;
        if (Settings.BLUR_REEL_BARS.get()) return FamilyNames.REEL_BLUR_BARS;
        if (Settings.AMBIENT_LIGHT.get()) return FamilyNames.AMBIENT_LIGHT;
        return null;
    }

    /**
     * The switch that needs a chat's reel viewer on a TextureView, or null when none is on: holding HDR back,
     * the reel edges' blur and the reel bars' blur act there. The glass bars, the chat glass, the story reply
     * box, the home top bar and ambient light draw nothing in it.
     */
    @Nullable
    private static String askingInChat() {
        if (Settings.TURN_OFF_HDR_BOOSTS.get()) return FamilyNames.HDR_BOOST;
        if (Settings.GLASS_REEL_EDGES.get()) return FamilyNames.GLASS_TAB_BAR;
        if (Settings.BLUR_REEL_BARS.get()) return FamilyNames.REEL_BLUR_BARS;
        return null;
    }

    /** Logs [answer] for [module] when it differs from the last line logged. */
    private static void log(@Nullable String module, String answer) {
        String line = "Video surface: " + module + ", " + answer;
        if (line.equals(lastLine)) return;
        lastLine = line;
        Logger.printDebug(() -> line);
    }
}
