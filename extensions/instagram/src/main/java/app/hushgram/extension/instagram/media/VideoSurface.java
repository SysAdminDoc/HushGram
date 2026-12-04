/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.media;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.direct.ViewerChat;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Which of Instagram's two video views a video plays on, while a switch here needs the one it can read.
 *
 * <p>Instagram's player draws on a TextureView, or on a SurfaceView when a server option and a list of
 * screens say so. That choice is made per account and per screen, so one phone can meet both in one
 * feed. A SurfaceView's picture is a layer of its own behind the window: the glass bars, the reel bars'
 * blur, a reel's frosted edges and ambient light can't read it, and the video shows sharp through the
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
            if (!ViewerChat.fromChat(module)) {
                HookStatus.invoked(family);
                HookStatus.counted(family, KEPT);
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
            log(module, "a chat's reel viewer, kept on a TextureView for " + there);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.HDR_BOOST, "video surface", failure);
            return false;
        }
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
        if (Settings.GLASS_TAB_BAR.get() || Settings.GLASS_REEL_EDGES.get()) return FamilyNames.GLASS_TAB_BAR;
        if (Settings.GLASS_CHAT.get() || Settings.GLASS_STORY_REPLY_BOX.get()) return FamilyNames.GLASS_CHAT;
        if (Settings.SEE_THROUGH_HOME_TOP_BAR.get()) return FamilyNames.HOME_TOP_BAR;
        if (Settings.BLUR_REEL_BARS.get()) return FamilyNames.REEL_BLUR_BARS;
        if (Settings.AMBIENT_LIGHT.get() || Settings.AMBIENT_LIGHT_STORIES.get()) return FamilyNames.AMBIENT_LIGHT;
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
