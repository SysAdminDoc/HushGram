/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import android.content.Context;

import kotlin.jvm.functions.Function0;

/** Saves comments for tests in other packages, where the menu row can't reach them. */
public final class SavedCommentsRows {
    private SavedCommentsRows() { }

    /** Saves the comment [id] by [username] under the post at [link], at [time], in [folder]. */
    public static void save(Context context, String id, String text, String username, String link, long time,
                            String folder) {
        SavedComments.save(context, new SavedComments.Saved(id, text, username, link, 0, time, folder));
    }

    /** What Save comment in the menu does for the comment [id] by [username], with [context] the menu's. */
    public static Function0<Object> saveAction(Context context, String id, String text, String username) {
        return new SavedComments.SaveAction(new SavedComments.Saved(id, text, username, "", 0, 0), context);
    }

    /** Forgets what this process holds, as a new process would. */
    public static void forget() {
        SavedComments.forgetForTests();
    }

    /** Deletes the list's file. */
    public static void clear(Context context) {
        SavedComments.clearForTests(context);
    }
}
