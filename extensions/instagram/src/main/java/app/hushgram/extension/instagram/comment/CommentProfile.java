/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;
import java.util.List;

import kotlin.jvm.functions.Function0;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.stories.StoryMentions;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * View profile in a selected comment's menu (#944): opens the profile of the account that wrote the
 * comment, the way a link to it opens inside Instagram. It sits after Copy username and Select text,
 * and has its own switch. Reads only the comment's author, which Copy username reads too.
 */
public final class CommentProfile {
    private CommentProfile() {}

    interface NativeRows {
        String username(Object comment);
        Object row(Object callback);
        Object callback(Object row);
    }

    private static final NativeRows NATIVE = new NativeRows() {
        public String username(Object comment) {
            Object author = CommentAuthorNative.author(comment);
            return author == null ? null : InstagramMedia.username(author);
        }
        public Object row(Object callback) { return CommentAuthorNative.newRow(callback); }
        public Object callback(Object row) { return CommentAuthorNative.callback(row); }
    };

    /** Whether the switch is on and HushGram isn't paused. Never throws. */
    static boolean on() {
        try {
            return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.COMMENT_MENU_PROFILE.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, "comment profile switch", failure);
            return false;
        }
    }

    /** Adds View profile to a selected comment's menu rows, or takes it off when it no longer applies. */
    public static List<?> rows(List<?> rows, Object comment, Context context) {
        return rows(rows, comment, context, NATIVE);
    }

    static List<?> rows(List<?> rows, Object comment, Context context, NativeRows nativeRows) {
        try {
            if (rows == null || context == null || comment == null) return rows;
            boolean wanted = on();
            boolean has = false;
            for (Object row : rows) {
                if (nativeRows.callback(row) instanceof ProfileAction) has = true;
            }
            if (!wanted && !has) return rows;
            String username = wanted ? nativeRows.username(comment) : null;
            boolean offer = username != null && !username.isEmpty();
            if (!offer && !has) return rows;
            List<Object> result = new ArrayList<>(rows.size() + 1);
            for (Object row : rows) {
                if (!(nativeRows.callback(row) instanceof ProfileAction)) result.add(row);
            }
            if (offer) {
                Object open = nativeRows.row(new ProfileAction(username, context));
                if (open != null) result.add(open);
            }
            return result;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_COPY, "comment profile", failure);
            return rows;
        }
    }

    /** Whether [callback] belongs to a View profile row, for the menu's label hook. */
    static boolean isProfile(Object callback) {
        return callback instanceof ProfileAction;
    }

    /** The link [username]'s profile opens by, inside Instagram. */
    static Intent opening(Context context, String username) {
        Intent open = new Intent(Intent.ACTION_VIEW, StoryMentions.profileLink(username));
        open.setPackage(context.getPackageName());
        if (!(context instanceof Activity)) open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return open;
    }

    /** Holds the commenter's username and the short-lived menu's context. */
    public static final class ProfileAction implements Function0<Object> {
        final String username;
        final Context context;

        ProfileAction(String username, Context context) {
            this.username = username;
            this.context = context;
        }

        /** Instagram ignores this result, then dismisses its menu using the stock callback. */
        @Override public Object invoke() {
            try {
                if (on()) context.startActivity(opening(context, username));
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.COMMENT_COPY, "comment profile open", failure);
                try {
                    Utils.showToastShort(L10n.t(context, "Couldn't open the profile"));
                } catch (Throwable feedback) {
                    HookStatus.threw(FamilyNames.COMMENT_COPY, "comment profile feedback", feedback);
                }
            }
            return null;
        }
    }
}
