/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Start Reels on Following (#1055). Where Instagram builds the Reels tab it asks whether Following was
 * the last lane picked, and opens the tab on Following's own source when it was, the source a tap on
 * Following loads. That answer comes through {@link #following(int)}, which says yes with the switch
 * on. Instagram only remembers the pick behind a server flag, so without this the tab always opens on
 * its first lane.
 *
 * <p>It says yes only once a tap on Following has shown the account is offered that lane: every lane
 * switch hands its lane to {@link #lane(Object)} first, and Following is kept in a small store of its
 * own. An account Instagram never gave Following to keeps the tab as Instagram builds it.
 */
public final class ReelsFollowingStart {
    /** The name Instagram's lane class gives its Following lane. */
    static final String FOLLOWING = "FOLLOWING";
    static final String STORE = "hushgram_reels_lanes";
    static final String KEY_OFFERED = "following_offered";
    static final String COUNT_STARTED = "Reels tab opened on Following";
    static final String COUNT_NOT_OFFERED = "Reels tab kept its first lane, Following not picked yet";

    /** Whether Following was seen as a lane, read from the store once. Null until then. */
    @Nullable private static volatile Boolean offered;

    private ReelsFollowingStart() {
    }

    /**
     * Called by the patch with Instagram's answer to whether Following was the last lane picked, as the
     * Reels tab is built. Non-zero is yes. Answers yes for Instagram's own yes, and with the switch on
     * once Following has been picked here. Any trouble keeps Instagram's answer.
     */
    public static boolean following(int stock) {
        if (stock != 0) return true;
        try {
            if (!Utils.settingsReady() || HushgramPause.isPaused()) return false;
            if (!Settings.REELS_START_ON_FOLLOWING.get()) return false;
            HookStatus.invoked(FamilyNames.REEL_DECLUTTER);
            if (!offered()) {
                HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_NOT_OFFERED);
                return false;
            }
            HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_STARTED);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, "Start Reels on Following", failure);
            return false;
        }
    }

    /**
     * Called by the patch with the lane each switch on the Reels tab goes to, before Instagram does
     * anything with it. Following, once seen, is kept for good. Runs whatever the switch says, so a
     * pick made before turning it on counts too.
     */
    public static void lane(Object lane) {
        try {
            if (!(lane instanceof Enum) || !FOLLOWING.equals(((Enum<?>) lane).name())) return;
            if (Boolean.TRUE.equals(offered)) return;
            offered = true;
            Context context = Utils.getContext();
            if (context != null) store(context).edit().putBoolean(KEY_OFFERED, true).apply();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, "Start Reels on Following lane", failure);
        }
    }

    private static boolean offered() {
        Boolean known = offered;
        if (known != null) return known;
        Context context = Utils.getContext();
        if (context == null) return false;
        boolean saved = store(context).getBoolean(KEY_OFFERED, false);
        offered = saved;
        return saved;
    }

    private static SharedPreferences store(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    /** Forgets what was read from the store, for tests. */
    static void forgetForTests() {
        offered = null;
    }
}
