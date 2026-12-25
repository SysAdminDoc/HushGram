/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import androidx.annotation.Nullable;

import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for Open captions on the post (discussion #1168), a part of the Expand captions patch.
 * Tapping "more" on a cut caption, or the caption's text, lands in one static method of Instagram's
 * that picks what the tap does from its first boolean: true posts the event that opens the caption on
 * the post, where the caption's own screen hears it and lays the whole caption out in place, and
 * false opens the comments sheet with the caption at its top. For "more" Instagram takes that boolean
 * from a field the server sends with the caption, which leaves most captions going to the sheet.
 *
 * <p>The patch hands the boolean to {@link #inPlace} first thing in that method, with the surface the
 * caption shows on. Only the feeds ({@link CaptionLength#FEEDS}) get a yes: each of them is a feed
 * screen whose caption listener is up while it shows, so the event never goes unheard. Reels,
 * stories, the comments sheet and the ad previews keep Instagram's answer. A caption so long that
 * Instagram sends it to the sheet even when the server says in place still goes there. A tap on a
 * caption that's already whole then opens nothing, as on the captions Instagram itself opens in
 * place, and the comment button still opens the comments.
 */
public final class CaptionInPlace {
    static final String HOOK = "caption in place";
    static final String COUNT_OPENED = "captions opened on the post";

    private CaptionInPlace() {
    }

    /**
     * Called by the patch first thing in the caption tap's method with the caption's [surface] and
     * Instagram's [instagram] answer, 1 to open the caption on the post. Answers true to open it there:
     * Instagram's own yes, or a feed's caption with the switch on. Answers Instagram's own with the
     * switch off, HushGram paused or anything thrown. Never throws.
     */
    public static boolean inPlace(@Nullable Object surface, int instagram) {
        return inPlaceWith(surface, instagram, CaptionInPlace::wanted);
    }

    /** {@link #inPlace} with the switch read from [on]; its own name, since the patch finds the hook by name. */
    static boolean inPlaceWith(@Nullable Object surface, int instagram, BooleanSupplier on) {
        if (instagram != 0) return true;
        try {
            HookStatus.invoked(FamilyNames.EXPAND_CAPTIONS);
            if (!(surface instanceof Enum)) return false;
            String name = ((Enum<?>) surface).name();
            if (!CaptionLength.FEEDS.contains(name) || !on.getAsBoolean()) return false;
            HookStatus.counted(FamilyNames.EXPAND_CAPTIONS, COUNT_OPENED);
            Logger.printDebug(() -> "Caption on " + name + " opens on the post instead of in the comments");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPAND_CAPTIONS, HOOK, failure);
            return false;
        }
    }

    static boolean wanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.FEED_CAPTION_IN_PLACE.get();
    }
}
