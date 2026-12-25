/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.content.Context;
import android.graphics.Bitmap;

/** Puts visits in the profile history for tests in other packages, where the real hooks can't reach them. */
public final class ProfileHistoryRows {
    private ProfileHistoryRows() { }

    /** One visit to the profile [id] at [time], showing [username], [bio] and the picture at [picture]. */
    public static void visit(Context context, String id, String username, String bio, String picture, long time) {
        ProfileHistory.record(context, id, username, bio, picture, time);
    }

    /** Has every picture fetch answer [bitmap] as a PNG, or fail for null. Answers what puts the real fetch back. */
    public static Runnable fetchAnswering(Bitmap bitmap) {
        ProfileHistory.Fetch original = ProfileHistory.fetch;
        ProfileHistory.fetch = (context, url, into) -> {
            if (bitmap == null) return false;
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(into)) {
                return bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (java.io.IOException failure) {
                return false;
            }
        };
        return () -> ProfileHistory.fetch = original;
    }

    /** Like fetchAnswering, but each fetch takes [millis] and adds its address to [asked], so loads started together overlap. */
    public static Runnable slowFetchAnswering(Bitmap bitmap, java.util.List<String> asked, long millis) {
        ProfileHistory.Fetch original = ProfileHistory.fetch;
        ProfileHistory.fetch = (context, url, into) -> {
            asked.add(url);
            try {
                Thread.sleep(millis);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(into)) {
                return bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (java.io.IOException failure) {
                return false;
            }
        };
        return () -> ProfileHistory.fetch = original;
    }

    /** Forgets what this process holds, as a new process would. */
    public static void forget() {
        ProfileHistory.forgetForTests();
    }
}
