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
 * Helper for Open captions on the post and Open captions on the reel (discussion #1168), a part of
 * the Expand captions patch.
 * Tapping "more" on a cut caption, or the caption's text, lands in one static method of Instagram's
 * that picks what the tap does from its first boolean: true posts the event that opens the caption on
 * the post, where the caption's own screen hears it and lays the whole caption out in place, and
 * false opens the comments sheet with the caption at its top. For "more" Instagram takes that boolean
 * from a field the server sends with the caption, which leaves most captions going to the sheet.
 *
 * <p>The patch hands the boolean to {@link #inPlace} first thing in that method, with the surface the
 * caption shows on. The feeds ({@link CaptionLength#FEEDS}) get a yes: each of them is a feed
 * screen whose caption listener is up while it shows, so the event never goes unheard. The reels
 * ({@link CaptionLength#REELS}) get one with Open captions on the reel on, since the Reels viewer draws
 * its caption with the same spans and keeps that listener up too. Stories, the comments sheet and the
 * ad previews keep Instagram's answer. A caption so long that
 * Instagram sends it to the sheet even when the server says in place still goes there. A tap on a
 * caption that's already whole then opens nothing, as on the captions Instagram itself opens in
 * place, and the comment button still opens the comments.
 *
 * <p>Reels go by a switch of their own, Open captions on the reel. A tap on a reel's caption or its
 * "more" lands in another static method, which posts the same event, or its sibling that shortens the
 * caption when it's whole already, with a delegate the caption's controller asks to open it. A reel's
 * delegate opens the caption and comments sheet. With no delegate the controller opens and shortens
 * the caption in place with its own, as it does on the feeds, so the patch hands the delegate to
 * {@link #reelDelegate} first thing in that method and the reels ({@link CaptionLength#REELS}, or no
 * surface at all, which only the Reels viewer's caption pieces hand it) get none. The feed's spans on a
 * reel post the event with the reel's delegate from the feed's caption tap instead, so the patch also hands
 * every event's surface and delegate to {@link #reelEventDelegate} where the caption's screen hears it,
 * with the screen's own delegate, which a reel's caption gets in place of its own.
 */
public final class CaptionInPlace {
    static final String HOOK = "caption in place";
    static final String REEL_HOOK = "caption in place on reels";
    static final String EVENT_HOOK = "caption events on reels";
    static final String COUNT_OPENED = "captions opened on the post";
    static final String COUNT_REEL = "reel caption taps kept on the reel";

    private CaptionInPlace() {
    }

    /**
     * Called by the patch first thing in the caption tap's method with the caption's [surface] and
     * Instagram's [instagram] answer, 1 to open the caption on the post. Answers true to open it there:
     * Instagram's own yes, or a feed's caption with the switch on. Answers Instagram's own with the
     * switch off, HushGram paused or anything thrown. Never throws.
     */
    public static boolean inPlace(@Nullable Object surface, int instagram) {
        return inPlaceWith(surface, instagram, CaptionInPlace::wanted, CaptionInPlace::reelsWanted);
    }

    /**
     * {@link #inPlace} with the feeds' switch read from [feeds] and the reels' from [reels]; its own name, since
     * the patch finds the hook by name.
     */
    static boolean inPlaceWith(@Nullable Object surface, int instagram, BooleanSupplier feeds, BooleanSupplier reels) {
        if (instagram != 0) return true;
        try {
            HookStatus.invoked(FamilyNames.EXPAND_CAPTIONS);
            if (!(surface instanceof Enum)) return false;
            String name = ((Enum<?>) surface).name();
            if (CaptionLength.REELS.contains(name)) {
                // The Reels viewer draws its caption with the feed's spans too (discussion #1168, S22 pass 8):
                // a no sends "more" to the caption sheet, and a yes posts the event reelEventDelegate keeps on the reel.
                if (!reels.getAsBoolean()) return false;
                Logger.printDebug(() -> "Caption on " + name + " opens on the reel instead of in the comments");
                return true;
            }
            if (!CaptionLength.FEEDS.contains(name) || !feeds.getAsBoolean()) return false;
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

    /**
     * Called by the patch first thing in the reel caption tap's method with the caption's [surface] and
     * the [delegate] Instagram hands the caption's controller. Answers null for a reel's caption with
     * Open captions on the reel on, so the controller opens or shortens it in place, and [delegate]
     * otherwise: with the switch off, HushGram paused, another surface or anything thrown. Never throws.
     * <p>
     * Only the Reels viewer's caption pieces call that method, and most of them hand it no surface at all
     * (the caption's own tap on the Reels tab, its subtitles and its author line, LX/0R67, LX/0kpD,
     * LX/0SE2 and LX/0F35 on 386614099). A missing surface is a reel's, then: read as another surface,
     * "more" on a reel kept opening the comments sheet with the switch on (discussion #1168, S22 pass 7).
     */
    @Nullable
    public static Object reelDelegate(@Nullable Object surface, @Nullable Object delegate) {
        return reelDelegateWith(surface, delegate, CaptionInPlace::reelsWanted);
    }

    /** {@link #reelDelegate} with the switch read from [on]; its own name, since the patch finds the hook by name. */
    @Nullable
    static Object reelDelegateWith(@Nullable Object surface, @Nullable Object delegate, BooleanSupplier on) {
        if (delegate == null) return null;
        try {
            HookStatus.invoked(FamilyNames.EXPAND_CAPTIONS);
            String name;
            if (surface == null) name = "a reel";
            else if (surface instanceof Enum && CaptionLength.REELS.contains(((Enum<?>) surface).name())) name = ((Enum<?>) surface).name();
            else return delegate;
            if (!on.getAsBoolean()) return delegate;
            HookStatus.counted(FamilyNames.EXPAND_CAPTIONS, COUNT_REEL);
            Logger.printDebug(() -> "Caption tap on " + name + " stays on the reel instead of opening the comments");
            return null;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPAND_CAPTIONS, REEL_HOOK, failure);
            return delegate;
        }
    }

    /**
     * Called by the patch first thing where the caption's screen hears a caption event, with the event's
     * [surface], its [delegate] and the screen's [own] delegate. Answers [own] for a reel's caption with Open
     * captions on the reel on, so the screen opens or closes it in place, and [delegate] otherwise: with the
     * switch off, HushGram paused, another surface or none, the screen's own already, or anything thrown.
     * Never throws.
     * <p>
     * The Reels viewer draws its caption with the feed's spans as well, whose "more" and text post the
     * events from the feed's caption tap with the reel's delegate, never reaching {@link #reelDelegate}, so
     * "more" on a reel kept opening the caption sheet (discussion #1168, S22 pass 8). Every event meets the
     * delegate here. No surface stays Instagram's here, since the feed's spans hear it too; the reel caption
     * tap already answers for those.
     */
    @Nullable
    public static Object reelEventDelegate(@Nullable Object surface, @Nullable Object delegate, @Nullable Object own) {
        return reelEventDelegateWith(surface, delegate, own, CaptionInPlace::reelsWanted);
    }

    /** {@link #reelEventDelegate} with the switch read from [on]; its own name, since the patch finds the hook by name. */
    @Nullable
    static Object reelEventDelegateWith(@Nullable Object surface, @Nullable Object delegate, @Nullable Object own, BooleanSupplier on) {
        if (delegate == null || own == null || delegate == own) return delegate;
        try {
            HookStatus.invoked(FamilyNames.EXPAND_CAPTIONS);
            if (!(surface instanceof Enum)) return delegate;
            String name = ((Enum<?>) surface).name();
            if (!CaptionLength.REELS.contains(name) || !on.getAsBoolean()) return delegate;
            HookStatus.counted(FamilyNames.EXPAND_CAPTIONS, COUNT_REEL);
            Logger.printDebug(() -> "Caption tap on " + name + " stays on the reel instead of opening the comments");
            return own;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPAND_CAPTIONS, EVENT_HOOK, failure);
            return delegate;
        }
    }

    static boolean reelsWanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.REEL_CAPTION_IN_PLACE.get();
    }
}
