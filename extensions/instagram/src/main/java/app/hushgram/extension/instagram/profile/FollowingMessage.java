/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import android.view.View;

import androidx.annotation.Nullable;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Hide Message on your Following list (#1254, #826). On your own Following list Instagram ends the
 * row of each account you follow with a Message button, where other lists have Follow or Following.
 * With the switch on, those rows leave it out and the name gets the room. The three dots stay, and
 * unfollow from there.
 *
 * <p>The button is the same view on every row, under the same id, whatever it says. After an
 * unfollow Instagram turns it into Follow on that row, and that stays out too (#1254, 12-26): the
 * row is gone from the list the next time it loads, and the profile still follows again. A row
 * drawn again on another list, or with the switch off or paused, gets back the button it lost here.
 * A button Instagram itself left out stays as it is.
 */
public final class FollowingMessage {
    static final String ROW = "following message";

    /** Instagram's name for the Follow, Following or Message button at the end of a follow list's row. */
    static final String BUTTON = "follow_list_row_large_follow_button";

    /** The button's id, looked up once: -1 until then, 0 when the build has none. */
    static int buttonId = -1;

    /** The buttons left out here, weakly, so the row drawn again for someone else gets its button back. */
    private static final Map<View, Boolean> hidden = new WeakHashMap<>();

    /** Where {@link #row} gets what it needs from Instagram's objects. Tests hand in their own. */
    interface Parts {
        @Nullable
        Object kind(Object binder);

        @Nullable
        String owner(Object binder);

        @Nullable
        String viewer(Object binder);
    }

    static final Parts PATCHED = new Parts() {
        @Override
        public Object kind(Object binder) {
            return FollowingList.listKind(binder);
        }

        @Override
        public String owner(Object binder) {
            return FollowingList.listOwnerId(binder);
        }

        @Override
        public String viewer(Object binder) {
            return FollowingList.viewerId(binder);
        }
    };

    private FollowingMessage() {
    }

    /** Called from {@link FollowingList#row} with each row a follow list has just bound. Never throws. */
    static void row(Object binder, @Nullable View row, Object user) {
        row(binder, row, user, PATCHED, FollowingMessage::switchedOn);
    }

    /** Whether the row's button is left out once it's done. */
    static boolean row(Object binder, @Nullable View row, Object user, Parts parts, BooleanSupplier on) {
        try {
            if (row == null) return false;
            boolean leaveOut = on.getAsBoolean();
            synchronized (hidden) {
                if (!leaveOut && hidden.isEmpty()) return false;
            }
            View button = button(row);
            if (button == null) return false;
            // On your own Following list the button reads Message, or Follow right after an unfollow,
            // and both stay out.
            leaveOut = leaveOut && binder != null
                    && FollowingList.ownFollowingList(parts.kind(binder), parts.owner(binder), parts.viewer(binder));
            synchronized (hidden) {
                boolean ours = hidden.containsKey(button);
                if (leaveOut) {
                    if (button.getVisibility() == View.VISIBLE) {
                        button.setVisibility(View.GONE);
                        hidden.put(button, Boolean.TRUE);
                        return true;
                    }
                    return ours;
                }
                if (ours) {
                    hidden.remove(button);
                    if (button.getVisibility() == View.GONE) button.setVisibility(View.VISIBLE);
                }
                return false;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FRIENDSHIP_STATUS, ROW, failure);
            return false;
        }
    }

    @Nullable
    private static View button(View row) {
        if (buttonId == -1) buttonId = row.getResources().getIdentifier(BUTTON, "id", Utils.resourcePackage(row.getContext()));
        return buttonId == 0 ? null : row.findViewById(buttonId);
    }

    /** No button left out and the id looked up again, as a restart leaves it, for tests. */
    static void forget() {
        synchronized (hidden) {
            hidden.clear();
        }
        buttonId = -1;
    }

    /** Whether the switch is on: off while paused and before the settings are read. */
    static boolean switchedOn() {
        return Utils.settingsReady() && Settings.HIDE_FOLLOWING_MESSAGE.get();
    }
}
