/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Mute reaction notifications (#1248). Instagram checks every push it is about to show against its
 * own list of reasons to keep it out of the shade, starting from an answer that it shows. The patch
 * hands that first answer to {@link #result} with the check, and while the switch is on a push whose
 * category is a reaction or a like on your message in a chat gets Instagram's own answer that it
 * stays out, so it goes the way a push for a channel turned off goes. Every other push, and the chat
 * itself, stay as they are: the reaction still shows in the chat and its line in the chat list.
 */
public final class ReactionPushes {
    /** The step a failed check is reported under. */
    static final String HOOK = "reaction push";

    /** What a dropped push is counted as. */
    static final String MUTED = "reaction muted";

    /** The categories Instagram gives the push for a reaction and for a like on your message in a chat. */
    static final Set<String> CATEGORIES =
            Collections.unmodifiableSet(new HashSet<>(Arrays.asList("direct_v2_user_reaction", "direct_v2_like")));

    private static volatile boolean logged;

    private ReactionPushes() {}

    /** What the hook reads and makes, so a test can stand in for Instagram. */
    interface Native {
        @Nullable String category(Object check);

        @Nullable Object suppressed();
    }

    private static final Native NATIVE = new Native() {
        public String category(Object check) { return ReactionPushesNative.category(check); }
        public Object suppressed() { return ReactionPushesNative.suppressed(); }
    };

    /**
     * Instagram's first answer for a push, {@code shown}, or its answer that the push stays out of the
     * shade when the switch is on and {@code check} is about a reaction's push.
     */
    public static Object result(Object shown, Object check) {
        return result(shown, check, ReactionPushes::on, NATIVE);
    }

    static Object result(Object shown, Object check, BooleanSupplier on, Native reader) {
        try {
            HookStatus.invoked(FamilyNames.NOTIFICATION_GROUPS);
            if (!on.getAsBoolean()) return shown;
            String category = reader.category(check);
            if (category == null || !CATEGORIES.contains(category)) return shown;
            Object muted = reader.suppressed();
            if (muted == null) return shown;
            HookStatus.counted(FamilyNames.NOTIFICATION_GROUPS, MUTED);
            if (!logged) {
                logged = true;
                Logger.printInfo(() -> "Reaction notifications: kept a " + category + " push out of the shade");
            }
            return muted;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.NOTIFICATION_GROUPS, HOOK, failure);
            return shown;
        }
    }

    private static boolean on() {
        return Utils.settingsReady() && Settings.MUTE_REACTION_PUSHES.get();
    }
}
