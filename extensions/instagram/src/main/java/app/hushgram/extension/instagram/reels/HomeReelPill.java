/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import androidx.annotation.Nullable;

import java.util.List;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Keeps the floating glass pill on a reel or video opened from a Home post (#1063, #1210). Instagram
 * plays it in its Reels viewer (ClipsViewerFragment, 0AJE on 460's arm64 build), put on Home's tab
 * with a viewer config naming a FEED_TIMELINE source. On accounts whose tab hosts hide the bar for
 * anything put on a tab, that hid the pill with it, while the same reel on the Reels tab plays under
 * the pill. The viewer isn't full screen by design: it's laid out as on the Reels tab, and only the
 * host's rule for screens put on a tab takes the bar away.
 *
 * <p>Glass tab bar lets {@link #keepTabRoot} answer the hosts' check for a tab at its root, as Keep the
 * tab bar on reel links does: with the pill floating, a Home post's reel on top counts as Home's root,
 * so the bar stays. The pill's own Reels rules then hold there too: the reel runs behind it with Run
 * Reels behind the tab bar on, and a Reels auto-hide slides it away after its wait.
 */
public final class HomeReelPill {
    private HomeReelPill() {
    }

    static final String WHAT = "keep the glass pill on a Home reel";
    /** Counted each time a Home post's reel on top keeps the pill. */
    static final String KEPT = "Home post reels kept the pill";

    /** Called with a tab host's answer to whether it's at its root, which decides on the tab bar. Non-zero is yes. */
    public static int keepTabRoot(int atRoot, Object host) {
        return keepTabRoot(atRoot, host, HomeReelPillTargets::fragments);
    }

    static int keepTabRoot(int atRoot, Object host, ReelLinkTabBar.Added screens) {
        if (atRoot != 0) return atRoot;
        try {
            if (!pillFloats()) return atRoot;
            List<?> added = screens.of(host);
            if (added == null || added.isEmpty()) return atRoot;
            if (!isHomeReel(added.get(added.size() - 1))) return atRoot;
            HookStatus.counted(FamilyNames.GLASS_TAB_BAR, KEPT);
            return 1;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, WHAT, t);
            return atRoot;
        }
    }

    /** Whether the glass tab bar is on as a floating pill, and HushGram isn't paused. */
    static boolean pillFloats() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.GLASS_TAB_BAR.get()
                && Settings.GLASS_TAB_BAR_FLOAT.get();
    }

    /** Whether [screen] is a reel opened from a Home post: its viewer config names one of {@link #isHomeSource}. */
    static boolean isHomeReel(@Nullable Object screen) throws ReflectiveOperationException {
        return ReelLinkTabBar.isReelFrom(screen, HomeReelPill::isHomeSource);
    }

    /** Home's feed in each of its orders (FEED_TIMELINE, FEED_TIMELINE_FOLLOWING, FEED_TIMELINE_FAVORITES and the rest). */
    static boolean isHomeSource(String name) {
        return name.startsWith("FEED_TIMELINE");
    }
}
