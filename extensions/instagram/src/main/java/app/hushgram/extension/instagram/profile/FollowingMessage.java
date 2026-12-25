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
 * <p>The button is the same view on every row, under the same id, whatever it says. A row drawn
 * again for an account you no longer follow, on another list, or with the switch off or paused gets
 * back the button it lost here. A button Instagram itself left out stays as it is.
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

        /** Whether you follow [user], or null when Instagram's status on it can't say. */
        @Nullable
        Boolean following(Object user);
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

        @Override
        public Boolean following(Object user) {
            return FriendshipStatus.friendshipFollowing(user);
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
            // Every account on your own Following list is one you follow, so only a status that
            // says you don't any more keeps the button (it reads Follow then).
            leaveOut = leaveOut && binder != null
                    && FollowingList.ownFollowingList(parts.kind(binder), parts.owner(binder), parts.viewer(binder))
                    && !Boolean.FALSE.equals(parts.following(user));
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
