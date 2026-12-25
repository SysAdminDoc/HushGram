/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Block button on follow lists (#613, #723). Each row of a Followers or Following list gets a Block
 * button. A tap opens Instagram's own block sheet for that row's account, the one its profile menu
 * opens, with Instagram's own choices and its own Block button, so nothing is blocked until you
 * confirm there. One tap is one account: nothing selects more than one, and nothing runs by itself.
 *
 * <p>The button goes in the row's line of views right after the name and the lines under it, ahead
 * of the row's own buttons, and only where that line lays its views side by side. Your own row gets
 * none. A row drawn again with the switch off or paused, for your own account, or for a list the
 * patch can't read loses it.
 */
public final class FollowListBlock {
    static final String ROW = "block button";

    /** Instagram's names for a follow list row's line of views and the name block in it. */
    static final String LINE = "follow_list_container";
    static final String CONTENT = "follow_list_content_container";

    /** Instagram's red for Block in its own menus. */
    static final int RED = 0xFFED4956;

    /** The two ids, looked up once: -1 until then, 0 when the build has none. */
    static int lineId = -1;
    static int contentId = -1;

    /** The button each row's line got here, weakly, so a row drawn again reuses or hides it. */
    private static final Map<ViewGroup, TextView> added = new WeakHashMap<>();

    /** What a row needs from Instagram's objects. Tests hand in their own. */
    interface Parts {
        @Nullable
        String viewer(Object binder);

        @Nullable
        String userId(Object user);
    }

    /** Opens Instagram's block sheet for [user] from the list [binder] shows; false when it couldn't. */
    interface Opener {
        boolean open(Object binder, Object user);
    }

    static final Parts PATCHED = new Parts() {
        @Override
        public String viewer(Object binder) {
            return FollowingList.viewerId(binder);
        }

        @Override
        public String userId(Object user) {
            return FriendshipStatus.userId(user);
        }
    };

    static final Opener PATCHED_OPENER = FollowListBlock::openBlock;

    private FollowListBlock() {
    }

    /** Called from {@link FollowingList#row} with each row a follow list has just bound. Never throws. */
    static void row(Object binder, @Nullable View row, Object user) {
        row(binder, row, user, PATCHED, PATCHED_OPENER, FollowListBlock::switchedOn);
    }

    /** The row's button once it's done, or null when it shows none. */
    @Nullable
    static TextView row(Object binder, @Nullable View row, Object user, Parts parts, Opener opener, BooleanSupplier on) {
        try {
            if (row == null) return null;
            boolean show = on.getAsBoolean();
            synchronized (added) {
                if (!show && added.isEmpty()) return null;
            }
            ViewGroup line = line(row);
            if (line == null) return null;
            TextView button;
            synchronized (added) {
                button = added.get(line);
            }
            String id = !show || binder == null || user == null ? null : parts.userId(user);
            if (id == null || id.equals(parts.viewer(binder))) {
                if (button != null) button.setVisibility(View.GONE);
                return null;
            }
            if (button == null) {
                View content = contentId == 0 ? null : line.findViewById(contentId);
                int at = content == null ? -1 : line.indexOfChild(content);
                if (at < 0) {
                    HookStatus.counted(FamilyNames.FRIENDSHIP_STATUS, "block button: no name block in the row's line");
                    return null;
                }
                button = button(line.getContext());
                line.addView(button, at + 1, params());
                synchronized (added) {
                    added.put(line, button);
                }
            }
            button.setVisibility(View.VISIBLE);
            button.setOnClickListener(tap -> tapped(binder, user, opener));
            return button;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FRIENDSHIP_STATUS, ROW, failure);
            return null;
        }
    }

    /** Opens the block sheet for the tapped row's account, or says it couldn't. Never throws. */
    static void tapped(Object binder, Object user, Opener opener) {
        try {
            if (opener.open(binder, user)) {
                Logger.printDebug(() -> "Block button: opened Instagram's block sheet");
                return;
            }
            Utils.showToastShort(L10n.t("Couldn't open the block screen"));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FRIENDSHIP_STATUS, "block button tap", failure);
            Utils.showToastShort(L10n.t("Couldn't open the block screen"));
        }
    }

    /** The row's line of views when it lays them side by side, else null. */
    @Nullable
    private static ViewGroup line(View row) {
        if (lineId == -1) lineId = id(row, LINE);
        if (contentId == -1) contentId = id(row, CONTENT);
        View line = lineId == 0 ? null : row.getId() == lineId ? row : row.findViewById(lineId);
        if (!(line instanceof LinearLayout) || ((LinearLayout) line).getOrientation() != LinearLayout.HORIZONTAL) return null;
        return (ViewGroup) line;
    }

    private static int id(View row, String name) {
        return row.getResources().getIdentifier(name, "id", Utils.resourcePackage(row.getContext()));
    }

    private static TextView button(Context context) {
        TextView button = new TextView(context);
        button.setText(L10n.t("Block"));
        button.setTextColor(RED);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(context, 48));
        int side = dp(context, 10);
        button.setPadding(side, 0, side, 0);
        button.setContentDescription(L10n.t("Block"));
        return button;
    }

    private static LinearLayout.LayoutParams params() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.CENTER_VERTICAL;
        return params;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /** No button added and the ids looked up again, as a restart leaves it, for tests. */
    static void forget() {
        synchronized (added) {
            added.clear();
        }
        lineId = -1;
        contentId = -1;
    }

    /** Whether the switch is on: off while paused, before the settings are read, and when the patch found no block sheet. */
    static boolean switchedOn() {
        return Utils.settingsReady() && Settings.BLOCK_BUTTON_ON_FOLLOW_LISTS.get() && ready();
    }

    /** Whether the patch found Instagram's block sheet and filled {@link #openBlock}. False as built. */
    public static boolean ready() {
        return false;
    }

    /**
     * Opens Instagram's own block sheet for [user], as its profile menu does, with the activity, the
     * signed-in account and the screen name of the follow list [binder] shows. The patch writes the
     * body. False as built.
     */
    public static boolean openBlock(Object binder, Object user) {
        return false;
    }
}
