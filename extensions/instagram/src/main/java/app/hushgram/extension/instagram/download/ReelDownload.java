/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import app.hushgram.extension.instagram.media.StopLooping;
import app.hushgram.extension.instagram.reels.ReelAutoScroll;
import app.hushgram.extension.instagram.reels.ReelTranscript;
import app.hushgram.extension.instagram.reels.ReelWhole;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Download in every reel's more menu.
 *
 * <p>Instagram has a Download row of its own there, which it shows only on reels whose owner lets
 * other people download them, and which fetches a copy with a watermark after asking Instagram's
 * server. The patch keeps that row and changes who shows it and what a tap does:
 *
 * <ul>
 *   <li>Each builder of the menu asks {@link #offer} with Instagram's answer to whether the reel
 *       may be downloaded, and, in the builders that also read a server flag that holds the row
 *       back, {@link #withhold} with the flag. With the switch on, every reel gets the row. A
 *       builder that hands Download straight to the menu's adder of one row asks {@link #offerRow}
 *       and {@link #withholdRow} instead, which also let it in for Open in another player.
 *   <li>The menu's handler asks {@link #save} first when Download is tapped. With the switch on,
 *       the reel is saved from the addresses its Media already holds, through {@link MediaSave},
 *       and Instagram's own download never starts. A photo the Reels viewer shows with its music
 *       has no video at all, so it saves its picture at the largest size instead (#71). A carousel
 *       there saves every page, in order (#78).
 *   <li>The menu's adder of one row asks {@link #rows} first for Download. A photo that comes with
 *       music gets two rows in its place, Download as video and Download as photo, as a photo
 *       story with music does. As video builds an MP4 of the photo with the post's part of the
 *       track ({@link MusicVideo}), and the handler hands a tap on either row to {@link #save} too.
 *   <li>With Download cover on, a reel with a video gets two rows of ours in Download's place,
 *       Download and Download cover. Download saves the reel as Instagram's own row would, and
 *       Download cover saves the still picture Instagram shows before the reel plays, its image
 *       versions at the largest size (#48). A frame of the video is never a stand in.
 *   <li>With Open in another player on, a reel with a video file gets Download and Open in another
 *       player in Download's place, after Download cover when that's on too. A tap on it hands the
 *       file's address to a player picked from Android's chooser ({@link ExternalPlayer}). With
 *       Download on reels off, the row goes above Instagram's own Download row where Instagram
 *       shows one, and that row stays Instagram's. Where Instagram shows none, Download is let in
 *       for the adder all the same, which puts the player row alone in its place.
 *   <li>With Details in a post's menu on, a reel gets a Details row last, which opens the sheet a
 *       feed post's Details does, with Copy username and Copy caption (#282). It follows the same
 *       rules as the player row when Download on reels is off.
 * </ul>
 *
 * <p>Every hook fails open: until the settings are ready, while HushGram is paused, with the switch
 * off, or when something throws, the menu is Instagram's own.
 */
public final class ReelDownload {
    private ReelDownload() {
    }

    /** The source a reel save's lines carry in the diagnostic report. */
    private static final String SOURCE = "ReelDownload";

    /**
     * What a tap on Download found, counted in the diagnostic report under these fixed labels, so
     * a report shows which way the save went: no single video file, no DASH manifest, a picture to
     * fall back on, and the picture's save started.
     */
    static final String NO_VIDEO_VERSIONS = "no video versions";
    static final String NO_MANIFEST = "no manifest";
    static final String HAS_IMAGE_CANDIDATES = "has image candidates";
    static final String SAVED_AS_PHOTO = "saved as photo";

    /** Counted when a tap on Download finds a carousel, whose pages then save together (#78). */
    static final String CAROUSEL = "carousel";

    /**
     * What the menu found for a photo with music, and what a tap on Download as video started:
     * music with a track to fetch, which brings the two rows, music with none, and the video's
     * build under way. {@link MusicVideo} counts how the build ends.
     */
    static final String HAS_MUSIC = "has music";
    static final String NO_AUDIO_URL = "no audio url";
    static final String SAVED_AS_VIDEO = "saved as video";

    /**
     * What Download as video found on each page of a music carousel (#78): a video of its own, which
     * saves as it is, or a photo built into a video with the music, both counted under this one
     * label (the family keeps few). A page with neither saves its photo, counted as {@link #SAVED_AS_PHOTO}.
     */
    static final String CAROUSEL_PAGE_AS_VIDEO = "music carousel pages saved as video";

    /**
     * The names of the two options a photo with music gets in Download's place. They're made like
     * Download, with its icon and ordinal, so the menu draws them and hands a tap on them to its
     * handler the way it does Download.
     */
    static final String VIDEO_OPTION = "HUSHGRAM_DOWNLOAD_AS_VIDEO";
    static final String PHOTO_OPTION = "HUSHGRAM_DOWNLOAD_AS_PHOTO";

    /**
     * The names of the two options a reel with a video gets in Download's place with Download cover
     * on: Download, which saves the reel as Instagram's own row would, and Download cover. They're
     * made the same way as the two above.
     */
    static final String REEL_OPTION = "HUSHGRAM_DOWNLOAD_REEL";
    static final String COVER_OPTION = "HUSHGRAM_DOWNLOAD_COVER";

    /** The name of Download audio's option, which a reel with a manifest gets with its switch on (#216). */
    static final String AUDIO_OPTION = "HUSHGRAM_DOWNLOAD_AUDIO";

    /**
     * The name of Download full song's option, which a reel playing a song from Instagram's music
     * gets with its switch on (#735), right after Download audio.
     */
    static final String SONG_OPTION = "HUSHGRAM_DOWNLOAD_SONG";

    /**
     * The name of the option Open in another player puts after Download on a reel with a video
     * file, made the same way as the two above.
     */
    static final String PLAYER_OPTION = ExternalPlayer.OPTION;

    /**
     * The name of the Details row a reel's menu gets with Details in a post's menu on (#282). It
     * opens the same sheet a feed post's does, Copy username and Copy caption included.
     */
    static final String DETAILS_OPTION = "HUSHGRAM_REEL_DETAILS";
    /** Copy text in a reel's menu, for Copy text in a post's menu (#1119). */
    static final String COPY_TEXT_OPTION = "HUSHGRAM_REEL_COPY_TEXT";

    /** Instagram's info glyphs, the Details row's icon, first found wins. */
    static final String[] DETAILS_ICONS = {"instagram_info_outline_24", "instagram_info_pano_outline_24"};
    /**
     * Playback speed's glyph in the menu. The speed icon's speedometer is drawn at 32dp, which pushed
     * the row's label past the others, so the menu takes the 24dp timer every other row's size matches.
     */
    static final String[] SPEED_ICONS = {"instagram_timer_outline_24", "instagram_timer_pano_outline_24"};

    /**
     * The name of the Playback speed row a reel with a video gets with Speed in the reel menu on
     * (#553), after Details, so it sits right above Instagram's own Playback row.
     */
    static final String SPEED_OPTION = "HUSHGRAM_REEL_SPEED";

    /**
     * The name of the Loop this video row a reel or feed post with a video gets with Stop videos
     * looping on (#610), last of ours. Its label turns to Stop looping this video once it loops.
     */
    static final String LOOP_OPTION = "HUSHGRAM_VIDEO_LOOP";

    /** Instagram's circling arrow, the Loop this video row's icon, first found wins. */
    static final String[] LOOP_ICONS = {"instagram_arrow_cw_outline_24", "instagram_arrow_cw_pano_outline_24"};

    /**
     * The name of the Turn off auto scroll row a reel with a video gets with Auto scroll in the reel
     * menu on (#768), after Loop this video. Its label turns to Turn on auto scroll while it's off.
     */
    static final String AUTO_SCROLL_OPTION = "HUSHGRAM_REEL_AUTO_SCROLL";

    /** Instagram's auto scroll glyphs, the row's icon, first found wins. */
    static final String[] AUTO_SCROLL_ICONS = {"instagram_auto_play_outline_24", "instagram_auto_play_filled_24"};

    /**
     * The name of the Show the whole reel row a cut reel gets with Whole reel in the reel menu on
     * (#845), last of ours. Its label turns to Fill the screen while that reel shows whole.
     */
    static final String WHOLE_OPTION = "HUSHGRAM_REEL_WHOLE";

    /** Instagram's fit glyphs, then its crop glyph, the Show the whole reel row's icon, first found wins. */
    static final String[] WHOLE_ICONS = {"instagram_fit_outline_24", "instagram_fit_pano_outline_24", "instagram_crop_outline_24"};

    /**
     * The name of the View transcript row a reel with captions gets with Transcript in the reel menu on
     * (#993), right before Show the whole reel.
     */
    static final String TRANSCRIPT_OPTION = "HUSHGRAM_REEL_TRANSCRIPT";

    /** Instagram's captions glyphs, the View transcript row's icon, first found wins. */
    static final String[] TRANSCRIPT_ICONS = {"instagram_closed_captions_enabled_outline_24",
            "instagram_closed_captions_enabled_pano_outline_24"};

    /** Counted when a reel Instagram keeps Download off gets the player row alone. */
    static final String PLAYER_ALONE = "player row alone";

    /** Every row of ours, by name. */
    private static final List<String> OUR_ROWS = Arrays.asList(VIDEO_OPTION, PHOTO_OPTION, REEL_OPTION, COVER_OPTION,
            AUDIO_OPTION, SONG_OPTION, PLAYER_OPTION, DETAILS_OPTION, SPEED_OPTION, LOOP_OPTION, AUTO_SCROLL_OPTION,
            WHOLE_OPTION, COPY_TEXT_OPTION, TRANSCRIPT_OPTION);

    /** What the menu found for a reel's cover, and what a tap on Download cover started. */
    static final String HAS_COVER = "has cover";
    static final String SAVED_COVER = "saved cover";

    /** The same for a reel's sound and Download audio. */
    static final String HAS_AUDIO = "has audio";
    static final String SAVED_AUDIO = "saved audio";

    /** The same for a reel's song and Download full song. */
    static final String HAS_SONG = "has full song";
    static final String SAVED_SONG = "saved full song";

    /**
     * The entry the patch calls, handed Instagram's answer as an int, non-zero for yes, so the hook
     * doesn't depend on Instagram's code leaving that register typed as a boolean.
     */
    public static boolean offer(int eligible) {
        return offer(eligible != 0);
    }

    /** Instagram's answer [eligible] to whether this reel has a Download row, or yes with the switch on. Never throws. */
    public static boolean offer(boolean eligible) {
        playerOnly = false;
        playerFits = false;
        return eligible || on();
    }

    /** The entry the patch calls, handed Instagram's flag as an int, non-zero for yes, as {@link #offer(int)} is. */
    public static boolean withhold(int held) {
        return withhold(held != 0);
    }

    /** Instagram's flag [held] that keeps the Download row out, or no with the switch on. Never throws. */
    public static boolean withhold(boolean held) {
        return held && !on();
    }

    /**
     * Whether the Download the reel menu was just let into is there only for Open in another player:
     * Instagram keeps Download off this reel, Download on reels is off, and the player's switch is
     * on. The builders that let it in this way hand it straight to the menu's adder of one row, where
     * {@link #rows} takes the answer back, adds the player row alone and leaves Instagram's out.
     */
    private static boolean playerOnly;

    /**
     * Whether the reel the builder asked {@link #offerRow} about gets Open in another player with
     * Download on reels off: the player's switch is on and the reel has a video file to hand over.
     * Only such a reel is let in past Instagram's flag by {@link #withholdRow}.
     */
    private static boolean playerFits;

    /** {@link #offerRow(boolean, Object)} for the patch, handed an int as {@link #offer(int)} is. */
    public static boolean offerRow(int eligible, Object media) {
        return offerRow(eligible != 0, media);
    }

    /**
     * {@link #offer(boolean)} for a builder that hands Download straight to the menu's adder of one
     * row, with [media], the reel Instagram's check was asked about: also yes when only Open in
     * another player is on and the reel has a video file for it, since the adder then puts the
     * player row in Download's place without Instagram's. A reel the player row can't go on keeps
     * Instagram's answer, so its menu stays Instagram's. Never throws.
     */
    public static boolean offerRow(boolean eligible, Object media) {
        playerOnly = false;
        playerFits = false;
        if (on()) return true;
        playerFits = ExternalPlayer.offers(media) || detailsFit(media) || speedFit(media) || loopFit(media)
                || autoScrollFit(media) || ReelTranscript.fits(media) || wholeFit(media);
        if (eligible) return true;
        playerOnly = playerFits;
        return playerOnly;
    }

    /** {@link #withholdRow(boolean)} for the patch, handed an int as {@link #offer(int)} is. */
    public static boolean withholdRow(int held) {
        return withholdRow(held != 0);
    }

    /**
     * {@link #withhold(boolean)} for the same builders as {@link #offerRow(boolean, Object)}: with
     * only Open in another player on, Instagram's flag lets the row in for the player row alone, on
     * a reel {@link #offerRow(boolean, Object)} found a video file on. Never throws.
     */
    public static boolean withholdRow(boolean held) {
        if (!held || on()) return false;
        if (!playerFits) return true;
        playerOnly = true;
        return false;
    }

    /** The options the reduced reel menu lists above Download, by the names Instagram keeps. */
    private static final List<String> ABOVE_DOWNLOAD = Arrays.asList("SHOP_SIMILAR", "SAVE", "UNSAVE");

    /**
     * Adds [download], Instagram's Download option, to [options], the list the reduced reel menu
     * shows, with the switch on, or with only Open in another player on, for the player row alone:
     * the menu hands each option of the list to its adder of one row. It goes after the save rows,
     * which puts it above Playback as in the full menu. A list that has it already is left alone.
     * Never throws.
     */
    public static void addTo(List<Object> options, Object download) {
        playerOnly = false;
        try {
            if (options == null || download == null || options.contains(download)) return;
            boolean player = !on();
            if (player && !ExternalPlayer.on() && !PostInfo.on() && !ReelSpeedButton.inMenu()
                    && !StopLooping.offersRow(true) && !ReelAutoScroll.inMenu()
                    && !ReelTranscript.inMenu() && !ReelWhole.inMenu()) return;
            int at = 0;
            for (int i = 0; i < options.size(); i++) {
                Object option = options.get(i);
                if (option instanceof Enum && ABOVE_DOWNLOAD.contains(((Enum<?>) option).name())) at = i + 1;
            }
            options.add(at, download);
            playerOnly = player;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reduced reel menu", t);
        }
    }

    /**
     * Adds Download as video and Download as photo to the reel menu in Download's place, when the
     * reel [media] is a photo that comes with music and the switch is on, and answers whether it
     * did, in which case Instagram's own Download row is left out. [menu] is the menu's helper, and
     * [context], [sheet] and [rowState] are what its adder of one row was handed for Download. Any
     * other reel answers false and gets the one Download row, or with Details in a post's menu on,
     * Download and Details in its place ({@link #withDetails}). With Download on reels off and Open in
     * another player on, a reel with a video file gets that row above Instagram's own Download row,
     * which stays, or in its place when Download is there only for the player row ({@link #playerOnly}),
     * which answers true. Never throws.
     */
    public static boolean rows(Object menu, Object media, Object context, Object sheet, Object rowState) {
        boolean alone = playerOnly;
        playerOnly = false;
        playerFits = false;
        try {
            if (alone || !on()) {
                Object player = media != null && ExternalPlayer.offers(media) ? InstagramMedia.reelOption(PLAYER_OPTION) : null;
                boolean added = player != null && playerRow(menu, context, player, sheet, rowState);
                added |= detailsRow(menu, media, context, sheet, rowState);
                added |= copyTextRow(menu, media, context, sheet, rowState);
                added |= speedRow(menu, media, context, sheet, rowState);
                added |= loopRow(menu, media, context, sheet, rowState);
                added |= autoScrollRow(menu, media, context, sheet, rowState);
                added |= transcriptRow(menu, media, context, sheet, rowState);
                added |= wholeRow(menu, media, context, sheet, rowState);
                if (added && alone) HookStatus.counted(FamilyNames.REEL_DOWNLOAD, PLAYER_ALONE);
                return alone;
            }
            if (media == null) return false;
            if (!renditions(media).isEmpty() || InstagramMedia.dashManifest(media) != null) {
                return videoRows(menu, media, context, sheet, rowState);
            }
            if (StoryDownload.pictures(media).isEmpty()) return withDetails(menu, media, context, sheet, rowState);
            MusicVideo.Music music = MusicVideo.music(media);
            if (music == null) return withDetails(menu, media, context, sheet, rowState);
            if (music.url == null) {
                HookStatus.counted(FamilyNames.REEL_DOWNLOAD, NO_AUDIO_URL);
                return withDetails(menu, media, context, sheet, rowState);
            }
            HookStatus.counted(FamilyNames.REEL_DOWNLOAD, HAS_MUSIC);
            Object video = InstagramMedia.reelOption(VIDEO_OPTION);
            Object photo = InstagramMedia.reelOption(PHOTO_OPTION);
            if (video == null || photo == null) return false;
            if (!InstagramMedia.addReelRow(menu, context, video, sheet, rowState, StoryDownload.label(StoryDownload.Choice.VIDEO))) {
                return false;
            }
            try {
                boolean went = InstagramMedia.addReelRow(menu, context, photo, sheet, rowState,
                    StoryDownload.label(StoryDownload.Choice.PHOTO));
                Object song = songOn() ? InstagramMedia.reelOption(SONG_OPTION) : null;
                if (song != null) songRow(menu, context, song, sheet, rowState);
                detailsRow(menu, media, context, sheet, rowState);
                copyTextRow(menu, media, context, sheet, rowState);
                return went;
            } catch (Throwable t) {
                // Instagram's own Download row follows the video's then, and a tap on it saves the photo.
                HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu photo row", t);
                return false;
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu rows", t);
            // Instagram keeps Download off a reel it was let into only for the player row.
            return alone;
        }
    }

    /**
     * Download, then Download cover, Download audio, Download full song, Open in another player,
     * Details, Playback speed, Loop this video and Turn off auto scroll, in Download's place for
     * [media], a reel with a video, and whether they went in. Download cover needs its switch and a
     * picture the reel lists, Download audio its switch and a manifest, whose sound is a track of its
     * own, Download full song its switch and a song from Instagram's music with a file of its own,
     * Open in another player its switch and a video file a player can open, and Details, Playback
     * speed, Loop this video and Turn off auto scroll their switches. With none, the reel keeps
     * Instagram's one row. Once Download is in, the answer is yes even if a
     * row after it isn't, so Instagram's own row doesn't come as a second Download.
     */
    private static boolean videoRows(Object menu, Object media, Object context, Object sheet, Object rowState) {
        boolean cover = coverOn() && !StoryDownload.pictures(media).isEmpty();
        boolean audio = audioOn() && InstagramMedia.dashManifest(media) != null;
        boolean song = songOn() && songUrl(media) != null;
        boolean player = ExternalPlayer.offers(media);
        boolean details = detailsFit(media);
        boolean copy = copyTextFit(media);
        boolean speed = speedFit(media);
        boolean loop = loopFit(media);
        boolean autoScroll = autoScrollFit(media);
        boolean transcript = ReelTranscript.fits(media);
        boolean whole = wholeFit(media);
        if (!cover && !audio && !song && !player && !details && !copy && !speed && !loop && !autoScroll && !transcript
                && !whole) {
            return false;
        }
        Object reel = InstagramMedia.reelOption(REEL_OPTION);
        Object coverRow = cover ? InstagramMedia.reelOption(COVER_OPTION) : null;
        Object audioRow = audio ? InstagramMedia.reelOption(AUDIO_OPTION) : null;
        Object songRow = song ? InstagramMedia.reelOption(SONG_OPTION) : null;
        Object playerRow = player ? InstagramMedia.reelOption(PLAYER_OPTION) : null;
        Object detailsOption = details ? InstagramMedia.reelOption(DETAILS_OPTION) : null;
        Object copyOption = copy ? InstagramMedia.reelOption(COPY_TEXT_OPTION) : null;
        Object speedOption = speed ? InstagramMedia.reelOption(SPEED_OPTION) : null;
        Object loopOption = loop ? InstagramMedia.reelOption(LOOP_OPTION) : null;
        Object autoScrollOption = autoScroll ? InstagramMedia.reelOption(AUTO_SCROLL_OPTION) : null;
        Object transcriptOption = transcript ? InstagramMedia.reelOption(TRANSCRIPT_OPTION) : null;
        Object wholeOption = whole ? InstagramMedia.reelOption(WHOLE_OPTION) : null;
        if (reel == null || coverRow == null && audioRow == null && songRow == null && playerRow == null
                && detailsOption == null && copyOption == null && speedOption == null && loopOption == null && autoScrollOption == null
                && transcriptOption == null && wholeOption == null) {
            return false;
        }
        if (!InstagramMedia.addReelRow(menu, context, reel, sheet, rowState,
                StoryDownload.label(StoryDownload.Choice.STORY))) {
            return false;
        }
        if (coverRow != null) {
            HookStatus.counted(FamilyNames.REEL_DOWNLOAD, HAS_COVER);
            try {
                InstagramMedia.addReelRow(menu, context, coverRow, sheet, rowState, L10n.t(Utils.getContext(), "Download cover"));
            } catch (Throwable t) {
                HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu cover row", t);
            }
        }
        if (audioRow != null) {
            HookStatus.counted(FamilyNames.REEL_DOWNLOAD, HAS_AUDIO);
            try {
                InstagramMedia.addReelRow(menu, context, audioRow, sheet, rowState, L10n.t(Utils.getContext(), "Download audio"));
            } catch (Throwable t) {
                HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu audio row", t);
            }
        }
        if (songRow != null) songRow(menu, context, songRow, sheet, rowState);
        if (playerRow != null) playerRow(menu, context, playerRow, sheet, rowState);
        if (detailsOption != null) addDetails(menu, context, detailsOption, sheet, rowState);
        if (copyOption != null) addCopyText(menu, context, copyOption, sheet, rowState);
        if (speedOption != null) addSpeed(menu, context, speedOption, sheet, rowState);
        if (loopOption != null) addLoop(menu, media, context, loopOption, sheet, rowState);
        if (autoScrollOption != null) addAutoScroll(menu, context, autoScrollOption, sheet, rowState);
        if (transcriptOption != null) addTranscript(menu, context, transcriptOption, sheet, rowState);
        if (wholeOption != null) addWhole(menu, context, wholeOption, sheet, rowState);
        return true;
    }

    /**
     * Download, then Details, in Download's place for [media], a reel that would otherwise keep
     * Instagram's one Download row (a photo without music, or with music that has no track), so a
     * photo gets Details where a video does. A tap on that Download saves what Instagram's would,
     * since Download on reels takes both. Without Details, or when a row can't go in, the reel keeps
     * Instagram's row and the answer is false.
     */
    private static boolean withDetails(Object menu, Object media, Object context, Object sheet, Object rowState) {
        boolean fits = detailsFit(media);
        if (!fits && !copyTextFit(media)) return false;
        Object reel = InstagramMedia.reelOption(REEL_OPTION);
        Object details = fits ? InstagramMedia.reelOption(DETAILS_OPTION) : null;
        if (reel == null || fits && details == null) return false;
        if (!InstagramMedia.addReelRow(menu, context, reel, sheet, rowState,
                StoryDownload.label(StoryDownload.Choice.STORY))) {
            return false;
        }
        if (details != null) addDetails(menu, context, details, sheet, rowState);
        copyTextRow(menu, media, context, sheet, rowState);
        return true;
    }

    /** Whether the reel [media] gets a Copy text row: Copy text in a post's menu is on and there is a reel. */
    private static boolean copyTextFit(Object media) {
        return media != null && FeedPostRows.copyTextOn();
    }

    /** Adds Copy text to the reel menu when [media] gets it, and whether it went in. Never throws. */
    private static boolean copyTextRow(Object menu, Object media, Object context, Object sheet, Object rowState) {
        try {
            if (!copyTextFit(media)) return false;
            Object option = InstagramMedia.reelOption(COPY_TEXT_OPTION);
            return option != null && addCopyText(menu, context, option, sheet, rowState);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu copy text row", t);
            return false;
        }
    }

    private static boolean addCopyText(Object menu, Object context, Object option, Object sheet, Object rowState) {
        try {
            return InstagramMedia.addReelRow(menu, context, option, sheet, rowState, L10n.t(Utils.getContext(), "Copy text"));
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu copy text row", t);
            return false;
        }
    }

    /**
     * The icon of the reel or feed menu row named [name]. Every row of ours starts from Download's
     * arrow [download]; Details (the reel's or the feed post's) answers Instagram's info glyph,
     * Playback speed (the reel's or the feed post's) its 24dp timer glyph, the feed post's Block its
     * circle with a line through it, Loop this video its circling arrow and Turn off auto scroll
     * Instagram's own auto scroll glyph, Don't suggest posts from this account a person with a
     * minus, from the package the arrow
     * comes from, which on a second copy is still Instagram's own, or [download] when the build has
     * none. Called by the reel and feed option bridges the patches write. Never throws.
     */
    public static int rowIcon(String name, int download) {
        return rowIcon(name, download, Utils.getContext(), iconsOf(name));
    }

    /** The glyph names the row called [name] takes, the first its build has. */
    static String[] iconsOf(String name) {
        if (SPEED_OPTION.equals(name) || FeedPostRows.SPEED_OPTION.equals(name)) return SPEED_ICONS;
        if (FeedPostRows.BLOCK_OPTION.equals(name)) return ReelBlockButton.ICON_NAMES;
        if (COPY_TEXT_OPTION.equals(name) || FeedPostRows.COPY_TEXT_OPTION.equals(name)) return ReelTextButton.ICON_NAMES;
        if (AUTO_SCROLL_OPTION.equals(name)) return AUTO_SCROLL_ICONS;
        if (WHOLE_OPTION.equals(name)) return WHOLE_ICONS;
        if (TRANSCRIPT_OPTION.equals(name)) return TRANSCRIPT_ICONS;
        if (ReelDontSuggest.OPTION.equals(name)) return ReelDontSuggest.ICON_NAMES;
        return LOOP_OPTION.equals(name) ? LOOP_ICONS : DETAILS_ICONS;
    }

    static int rowIcon(String name, int download, Context context, String... icons) {
        try {
            boolean own = DETAILS_OPTION.equals(name) || PostInfo.OPTION.equals(name) || SPEED_OPTION.equals(name)
                    || LOOP_OPTION.equals(name) || AUTO_SCROLL_OPTION.equals(name) || FeedPostRows.SPEED_OPTION.equals(name)
                    || WHOLE_OPTION.equals(name) || TRANSCRIPT_OPTION.equals(name) || ReelDontSuggest.OPTION.equals(name)
                    || FeedPostRows.BLOCK_OPTION.equals(name)
                    || COPY_TEXT_OPTION.equals(name) || FeedPostRows.COPY_TEXT_OPTION.equals(name);
            if (!own || download == 0 || context == null) return download;
            Resources resources = context.getResources();
            String owner = resources.getResourcePackageName(download);
            for (String icon : icons) {
                int found = resources.getIdentifier(icon, "drawable", owner);
                if (found != 0) return found;
            }
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu row icon", t);
        }
        return download;
    }

    /** Whether the reel [media] gets a Details row: Details in a post's menu is on and there is a reel. */
    private static boolean detailsFit(Object media) {
        return media != null && PostInfo.on();
    }

    /** Adds Details to the reel menu when [media] gets it, and whether it went in. Never throws. */
    private static boolean detailsRow(Object menu, Object media, Object context, Object sheet, Object rowState) {
        try {
            if (!detailsFit(media)) return false;
            Object option = InstagramMedia.reelOption(DETAILS_OPTION);
            return option != null && addDetails(menu, context, option, sheet, rowState);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu details row", t);
            return false;
        }
    }

    private static boolean addDetails(Object menu, Object context, Object option, Object sheet, Object rowState) {
        try {
            return InstagramMedia.addReelRow(menu, context, option, sheet, rowState, L10n.t(Utils.getContext(), "Details"));
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu details row", t);
            return false;
        }
    }

    /**
     * Whether the reel [media] gets a Playback speed row: Speed in the reel menu is on and the reel
     * has a video file or a manifest, so there's a player to speed up.
     */
    private static boolean speedFit(Object media) {
        return media != null && ReelSpeedButton.inMenu()
                && (!renditions(media).isEmpty() || InstagramMedia.dashManifest(media) != null);
    }

    /** Adds Playback speed to the reel menu when [media] gets it, and whether it went in. Never throws. */
    private static boolean speedRow(Object menu, Object media, Object context, Object sheet, Object rowState) {
        try {
            if (!speedFit(media)) return false;
            Object option = InstagramMedia.reelOption(SPEED_OPTION);
            return option != null && addSpeed(menu, context, option, sheet, rowState);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu speed row", t);
            return false;
        }
    }

    private static boolean addSpeed(Object menu, Object context, Object option, Object sheet, Object rowState) {
        try {
            return InstagramMedia.addReelRow(menu, context, option, sheet, rowState,
                    L10n.t(Utils.getContext(), "Playback speed"));
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu speed row", t);
            return false;
        }
    }

    /**
     * Whether the reel [media] gets a Loop this video row: Stop videos looping offers it in a reel's
     * menu and the reel has a video file or a manifest, so there's a player to loop.
     */
    private static boolean loopFit(Object media) {
        return media != null && StopLooping.offersRow(true)
                && (!renditions(media).isEmpty() || InstagramMedia.dashManifest(media) != null);
    }

    /** Adds Loop this video to the reel menu when [media] gets it, and whether it went in. Never throws. */
    private static boolean loopRow(Object menu, Object media, Object context, Object sheet, Object rowState) {
        try {
            if (!loopFit(media)) return false;
            Object option = InstagramMedia.reelOption(LOOP_OPTION);
            return option != null && addLoop(menu, media, context, option, sheet, rowState);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu loop row", t);
            return false;
        }
    }

    private static boolean addLoop(Object menu, Object media, Object context, Object option, Object sheet, Object rowState) {
        try {
            return InstagramMedia.addReelRow(menu, context, option, sheet, rowState, loopLabel(media));
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu loop row", t);
            return false;
        }
    }

    /** Loop this video's label for [media], a reel or feed post: Stop looping this video once it loops. */
    static String loopLabel(Object media) {
        Context context = Utils.getContext();
        return StopLooping.looping(media) ? L10n.t(context, "Stop looping this video") : L10n.t(context, "Loop this video");
    }

    /**
     * Loops [media], a reel or the feed video on screen, or takes its loop off, when its Loop this
     * video row is tapped, and says which. [context] is the menu's. Never throws.
     */
    static void toggleLoop(Context context, Object media) {
        try {
            Boolean loops = StopLooping.toggle(media);
            Context application = context != null ? context.getApplicationContext() : Utils.getContext();
            if (application == null) return;
            String said = loops == null ? L10n.t(application, "Loop didn't change")
                    : loops ? L10n.t(application, "Looping this video") : L10n.t(application, "This video plays once");
            Feedback.show(application, said, false);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "video loop tap", t);
        }
    }

    /**
     * Whether the reel [media] gets the auto scroll row: Auto scroll in the reel menu is on and the
     * reel has a video file or a manifest, as the rows beside it need.
     */
    private static boolean autoScrollFit(Object media) {
        return media != null && ReelAutoScroll.inMenu()
                && (!renditions(media).isEmpty() || InstagramMedia.dashManifest(media) != null);
    }

    /** Adds the auto scroll row to the reel menu when [media] gets it, and whether it went in. Never throws. */
    private static boolean autoScrollRow(Object menu, Object media, Object context, Object sheet, Object rowState) {
        try {
            if (!autoScrollFit(media)) return false;
            Object option = InstagramMedia.reelOption(AUTO_SCROLL_OPTION);
            return option != null && addAutoScroll(menu, context, option, sheet, rowState);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu auto scroll row", t);
            return false;
        }
    }

    private static boolean addAutoScroll(Object menu, Object context, Object option, Object sheet, Object rowState) {
        try {
            return InstagramMedia.addReelRow(menu, context, option, sheet, rowState, autoScrollLabel());
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu auto scroll row", t);
            return false;
        }
    }

    /** The auto scroll row's label: Turn off auto scroll while it's on, Turn on auto scroll while it's off. */
    static String autoScrollLabel() {
        Context context = Utils.getContext();
        return ReelAutoScroll.scrolling() ? L10n.t(context, "Turn off auto scroll") : L10n.t(context, "Turn on auto scroll");
    }

    /**
     * Whether the reel [media] gets the Show the whole reel row: Whole reel in the reel menu is on, the
     * reel has a video file or a manifest, and the reel on screen is cut or shows whole from this row.
     */
    private static boolean wholeFit(Object media) {
        return media != null && ReelWhole.inMenu()
                && (!renditions(media).isEmpty() || InstagramMedia.dashManifest(media) != null)
                && ReelWhole.offer(Utils.getActivity()) != ReelWhole.Offer.NONE;
    }

    /** Adds the Show the whole reel row to the reel menu when [media] gets it, and whether it went in. Never throws. */
    private static boolean wholeRow(Object menu, Object media, Object context, Object sheet, Object rowState) {
        try {
            if (!wholeFit(media)) return false;
            Object option = InstagramMedia.reelOption(WHOLE_OPTION);
            return option != null && addWhole(menu, context, option, sheet, rowState);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu whole row", t);
            return false;
        }
    }

    private static boolean addWhole(Object menu, Object context, Object option, Object sheet, Object rowState) {
        try {
            return InstagramMedia.addReelRow(menu, context, option, sheet, rowState, wholeLabel());
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu whole row", t);
            return false;
        }
    }

    /** Adds View transcript to the reel menu when [media] gets it, and whether it went in. Never throws. */
    private static boolean transcriptRow(Object menu, Object media, Object context, Object sheet, Object rowState) {
        try {
            if (!ReelTranscript.fits(media)) return false;
            Object option = InstagramMedia.reelOption(TRANSCRIPT_OPTION);
            return option != null && addTranscript(menu, context, option, sheet, rowState);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu transcript row", t);
            return false;
        }
    }

    private static boolean addTranscript(Object menu, Object context, Object option, Object sheet, Object rowState) {
        try {
            return InstagramMedia.addReelRow(menu, context, option, sheet, rowState, L10n.t(Utils.getContext(), "View transcript"));
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu transcript row", t);
            return false;
        }
    }

    /** The row's label: Fill the screen while the reel on screen shows whole from it, else Show the whole reel. */
    static String wholeLabel() {
        Context context = Utils.getContext();
        return ReelWhole.offer(Utils.getActivity()) == ReelWhole.Offer.CROP
                ? L10n.t(context, "Fill the screen") : L10n.t(context, "Show the whole reel");
    }

    /** Turns auto scroll in Reels on or off when its row is tapped, and says which. [context] is the menu's. Never throws. */
    static void toggleAutoScroll(Context context) {
        try {
            Boolean on = ReelAutoScroll.toggleFromMenu();
            Context application = context != null ? context.getApplicationContext() : Utils.getContext();
            if (application == null) return;
            String said = on == null ? L10n.t(application, "Auto scroll didn't change")
                    : on ? L10n.t(application, "Auto scroll on") : L10n.t(application, "Auto scroll off");
            Feedback.show(application, said, false);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "auto scroll row tap", t);
        }
    }

    /** Adds Open in another player, [option], to the reel menu, and whether it went in. Never throws. */
    private static boolean playerRow(Object menu, Object context, Object option, Object sheet, Object rowState) {
        try {
            return InstagramMedia.addReelRow(menu, context, option, sheet, rowState,
                    L10n.t(Utils.getContext(), "Open in another player"));
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu player row", t);
            return false;
        }
    }

    /** Whether [option], one the reel menu's handler was handed, is a row {@link #rows} added. Never throws. */
    public static boolean ours(Object option) {
        try {
            return row(option) != null;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu option", t);
            return false;
        }
    }

    /** The name of [option] when it's one of our rows, else null. */
    private static String row(Object option) {
        if (!(option instanceof Enum)) return null;
        String name = ((Enum<?>) option).name();
        return OUR_ROWS.contains(name) ? name : null;
    }

    /**
     * Saves the reel [media] when [option], its Download row or one {@link #rows} added, is tapped
     * with the switch on, and answers whether it did, in which case Instagram's own handling is
     * skipped. [activity] is the one the menu belongs to. A save that can't start says so. Never
     * throws.
     */
    public static boolean save(Object option, Object media, Activity activity) {
        // A row of ours is no option Instagram knows, so a tap on one never goes on to Instagram,
        // even with the switch turned off while the menu was open.
        boolean ours = false;
        try {
            HookStatus.invoked(FamilyNames.REEL_DOWNLOAD);
            String row = row(option);
            ours = row != null;
            return saveRow(row, media, activity) || ours;
        } catch (Throwable t) {
            // It runs inside Instagram's click dispatch, where a throw ends the app. Instagram's own
            // download goes ahead instead, for its own Download row.
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu", t);
            return ours;
        }
    }

    /**
     * What a tap on [row] in the reel menu does to [media], with null for Download itself: the
     * save the menu's handler starts, which the Download button beside a reel starts too
     * ({@link ReelDownloadButton}). Answers false only when Download on reels is off and the row
     * isn't Open in another player, so nothing was done. A save that can't start says so.
     */
    static boolean saveRow(String row, Object media, Activity activity) {
        Context context = activity != null ? activity : Utils.getContext();
        // Open in another player has its own switch, and comes without Download on reels.
        if (PLAYER_OPTION.equals(row)) {
            if (ExternalPlayer.on()) ExternalPlayer.open(context, media, FamilyNames.REEL_DOWNLOAD);
            return true;
        }
        // Details has its own switch too, and opens the sheet a feed post's Details does.
        if (DETAILS_OPTION.equals(row)) {
            if (activity != null) PostInfo.show(media, null, activity);
            return true;
        }
        // Playback speed too, and its pick goes on the reel on screen.
        if (SPEED_OPTION.equals(row)) {
            ReelSpeedButton.fromMenu(activity);
            return true;
        }
        // Loop this video belongs to Stop videos looping, and loops the reel on screen.
        if (LOOP_OPTION.equals(row)) {
            toggleLoop(context, media);
            return true;
        }
        // Turn off auto scroll belongs to Keep Reels auto scroll on, and goes for every reel after this one.
        if (AUTO_SCROLL_OPTION.equals(row)) {
            toggleAutoScroll(context);
            return true;
        }
        // View transcript belongs to Transcript in the reel menu, and reads only the captions already loaded (#993).
        if (TRANSCRIPT_OPTION.equals(row)) {
            if (ReelTranscript.inMenu()) ReelTranscript.open(context, media);
            return true;
        }
        // Show the whole reel belongs to Whole reel in the reel menu, and goes on the reel on screen.
        if (WHOLE_OPTION.equals(row)) {
            ReelWhole.toggle(activity != null ? activity : Utils.getActivity());
            return true;
        }
        // Copy text has its own switch too, and copies the reel's text or opens Lens on it (#1119).
        if (COPY_TEXT_OPTION.equals(row)) {
            if (FeedPostRows.copyTextOn()) FeedPostRows.copier.accept(media);
            return true;
        }
        if (!on()) return false;
        if ((row == null || REEL_OPTION.equals(row))
                && ExternalDownload.handOff(context, ExternalDownload.postLink(media, true), FamilyNames.REEL_DOWNLOAD)) {
            return true;
        }
        boolean started = VIDEO_OPTION.equals(row) ? saveAsVideo(context, media)
            : PHOTO_OPTION.equals(row) ? savePhotos(context, media)
            : COVER_OPTION.equals(row) ? saveCover(context, media)
            : AUDIO_OPTION.equals(row) ? saveAudio(context, media)
            : SONG_OPTION.equals(row) ? saveSong(context, media)
            : saveReel(context, media);
        if (!started) {
            Context application = context.getApplicationContext();
            Feedback.show(application, L10n.t(application, "Download failed"), true);
        }
        return true;
    }

    /**
     * Whether the menu shows Download as video and Download as photo in Download's place for [media]:
     * a photo with no video file or manifest whose music has a track to fetch, the check {@link #rows}
     * makes, without its counts. [media] isn't null.
     */
    static boolean musicRows(Object media) {
        if (!renditions(media).isEmpty() || InstagramMedia.dashManifest(media) != null) return false;
        if (StoryDownload.pictures(media).isEmpty()) return false;
        MusicVideo.Music music = MusicVideo.music(media);
        return music != null && music.url != null;
    }

    /**
     * Whether a tap on Download would find anything of [media] to save: a video file, a manifest,
     * carousel pages or a picture, the ways {@link #saveReel} goes.
     */
    static boolean savable(Object media) {
        if (media == null) return false;
        if (!renditions(media).isEmpty() || InstagramMedia.dashManifest(media) != null) return true;
        List<?> pages = InstagramMedia.carouselMedia(media);
        return pages != null && pages.size() >= 2 || !StoryDownload.pictures(media).isEmpty();
    }

    /**
     * Starts the save of the reel [media] and answers whether it started: its video, or, for an
     * item with neither a single video file nor a manifest, its picture at the largest size. The
     * Reels viewer shows photos that come with music, and those have no video at all (#71). A
     * carousel there has neither either, and saves every page ({@link #saveCarousel}).
     */
    static boolean saveReel(Context context, Object media) {
        List<MediaSave.Rendition> renditions = renditions(media);
        String manifest = InstagramMedia.dashManifest(media);
        final int files = renditions.size();
        final boolean dash = manifest != null;
        if (files == 0) HookStatus.counted(FamilyNames.REEL_DOWNLOAD, NO_VIDEO_VERSIONS);
        if (!dash) HookStatus.counted(FamilyNames.REEL_DOWNLOAD, NO_MANIFEST);
        if (files > 0 || dash) {
            Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE,
                    () -> "reel download tapped: " + files + " file(s)" + (dash ? " and a manifest" : ", no manifest"));
            return MediaSave.saveVideo(context, renditions, manifest, details(media));
        }
        List<?> pages = carousel(media);
        if (pages != null) return saveCarousel(context, media, pages);
        List<MediaSave.Rendition> pictures = StoryDownload.pictures(media);
        final int sizes = pictures.size();
        Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE,
                () -> "reel download tapped: no video file and no manifest, " + sizes + " picture size(s)");
        if (sizes == 0) return false;
        HookStatus.counted(FamilyNames.REEL_DOWNLOAD, HAS_IMAGE_CANDIDATES);
        return savePicture(context, pictures, media);
    }

    /** Download as photo on [media]: every page of a carousel, else its picture at the largest size. */
    private static boolean savePhotos(Context context, Object media) {
        List<?> pages = carousel(media);
        return pages != null ? saveCarousel(context, media, pages) : savePicture(context, StoryDownload.pictures(media), media);
    }

    /** A copy of [media]'s carousel pages when it has two or more, else null. */
    private static List<?> carousel(Object media) {
        List<?> pages = InstagramMedia.carouselMedia(media);
        return pages == null || pages.size() < 2 ? null : new ArrayList<>(pages);
    }

    /**
     * Starts the save of every one of [pages], the carousel [media]'s pages, in order, and answers
     * whether it started or said why not. The Reels viewer shows a carousel as one item whose own
     * picture is its first page's, and doesn't say which page is on screen, so every page goes (#78).
     */
    static boolean saveCarousel(Context context, Object media, List<?> pages) {
        final int count = pages.size();
        Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "reel download tapped: a carousel of " + count + " pages");
        HookStatus.counted(FamilyNames.REEL_DOWNLOAD, CAROUSEL);
        if (count > MediaSave.MAX_BATCH_PAGES) {
            Feedback.show(context, L10n.f(context, "Not saved: a carousel can have at most %1$d pages", MediaSave.MAX_BATCH_PAGES), true);
            return true;
        }
        return MediaSave.saveBatch(context, VideoDownload.snapshot(pages, media, true, true, FamilyNames.REEL_DOWNLOAD), null);
    }

    /** Starts the save of [pictures], the sizes of [media]'s picture, at the largest, and answers whether it started. */
    private static boolean savePicture(Context context, List<MediaSave.Rendition> pictures, Object media) {
        if (pictures.isEmpty()) return false;
        boolean started = MediaSave.savePhoto(context, pictures, details(media));
        if (started) HookStatus.counted(FamilyNames.REEL_DOWNLOAD, SAVED_AS_PHOTO);
        return started;
    }

    /**
     * Starts the save of [media]'s cover, the still picture Instagram shows before the reel plays,
     * and answers whether it started. The sizes are all of that one picture, so the largest the reel
     * states goes, by {@link MediaSave#savePictureBySize}: a cover's address often names its size,
     * like {@code p540x540}, which the photo save takes for a thumbnail's and turns down (#79). A
     * cover that is the reel's first frame is taken from its video when that is larger (#214).
     */
    static boolean saveCover(Context context, Object media) {
        StoryDownload.Cover cover = StoryDownload.cover(media);
        Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "reel cover tapped: " + cover.summary());
        if (cover.sizes.isEmpty()) return false;
        boolean started = MediaSave.saveCover(context, cover, renditions(media), InstagramMedia.dashManifest(media),
                details(media));
        if (started) HookStatus.counted(FamilyNames.REEL_DOWNLOAD, SAVED_COVER);
        return started;
    }

    /**
     * Download audio on [media]: the best audio track its manifest lists, saved on its own as an
     * audio file the way a voice message is (#216). A reel with no manifest, or one whose manifest
     * has no audio track, a reel with no sound, saves nothing. The track is saved as it is, never
     * re-encoded, so a sound other than AAC-LC or HE-AAC is kept and its line says why. With Keep
     * the original sound on, and saves other apps can open off, it's the highest-bitrate track.
     */
    static boolean saveAudio(Context context, Object media) {
        String manifest = InstagramMedia.dashManifest(media);
        boolean original = MediaSave.originalSound(MediaSave.compatibleSaves());
        DashManifest.Track track = manifest == null ? null
                : DashManifest.bestAudio(DashManifest.parse(manifest), original);
        Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "reel audio tapped: "
                + (manifest == null ? "no manifest" : track == null ? "no audio track"
                    : track.codecs + ", " + track.bandwidth + " b/s" + soundNote(track, original)));
        if (track == null) return false;
        boolean started = MediaSave.saveAudio(context, track.url, details(media));
        if (started) HookStatus.counted(FamilyNames.REEL_DOWNLOAD, SAVED_AUDIO);
        return started;
    }

    /**
     * Download full song on [media] (#735): the whole song a reel plays from Instagram's music, from
     * the song's own file, where Download audio saves only the part the reel plays. A reel with its
     * own sound has no such file and saves nothing.
     */
    static boolean saveSong(Context context, Object media) {
        String url = songUrl(media);
        Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "reel full song tapped: "
                + (url == null ? "no song file" : "a song file"));
        if (url == null) return false;
        boolean started = MediaSave.saveAudio(context, url, details(media));
        if (started) HookStatus.counted(FamilyNames.REEL_DOWNLOAD, SAVED_SONG);
        return started;
    }

    /** Download full song's row, counted, which never throws. */
    private static void songRow(Object menu, Object context, Object option, Object sheet, Object rowState) {
        HookStatus.counted(FamilyNames.REEL_DOWNLOAD, HAS_SONG);
        try {
            InstagramMedia.addReelRow(menu, context, option, sheet, rowState, L10n.t(Utils.getContext(), "Download full song"));
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu song row", t);
        }
    }

    /**
     * The address of the whole song [media] plays from Instagram's music, or null for a reel with
     * its own sound, or with no address a save can fetch. Never throws.
     */
    static String songUrl(Object media) {
        try {
            MusicVideo.Music music = media == null ? null : MusicVideo.music(media);
            return music == null ? null : music.url;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel song", t);
            return null;
        }
    }

    /**
     * What Download audio's line adds when [track] isn't AAC-LC or HE-AAC. {@link DashManifest#bestAudio}
     * takes such a track only when the manifest offers neither, or with Keep the original sound on
     * ([original]), and some players can't play it. Instagram's is xHE-AAC ({@code mp4a.40.42}),
     * which a video save's line names the same way.
     */
    private static String soundNote(DashManifest.Track track, boolean original) {
        if (DashManifest.compatibleAudioRank(track) > 0) return "";
        String sound = track.codecs.trim().equals("mp4a.40.42") ? "xHE-AAC" : track.codecs.trim();
        return ", the sound is " + sound + (original ? " as Keep the original sound is on"
            : " because the manifest offers no AAC-LC or HE-AAC") + ", and some players can't play "
            + sound + ", saving it as it is";
    }

    /**
     * Download as video on a music carousel, [pages] of [media]: every page in order through the
     * batch Save all uses (#78). A page with a video of its own saves that file. A photo page is
     * built into a video with its own music, else the post's, the way a single photo with music is.
     * A page with no music to fetch saves its picture, so the set stays whole.
     */
    static boolean saveCarouselAsVideo(Context context, Object media, List<?> pages) {
        final int count = pages.size();
        Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "reel download as video tapped: a carousel of " + count + " pages");
        HookStatus.counted(FamilyNames.REEL_DOWNLOAD, CAROUSEL);
        if (count > MediaSave.MAX_BATCH_PAGES) {
            Feedback.show(context, L10n.f(context, "Not saved: a carousel can have at most %1$d pages", MediaSave.MAX_BATCH_PAGES), true);
            return true;
        }
        return MediaSave.saveBatch(context, musicSnapshot(pages, media), null);
    }

    /**
     * Plain values from each of [pages], [post]'s carousel pages in order, for Download as video.
     * A page that can't be read fails once on the worker rather than disappearing.
     */
    static List<MediaSave.Item> musicSnapshot(List<?> pages, Object post) {
        MusicVideo.Music shared = null;
        try {
            shared = MusicVideo.music(post);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "carousel music", failure);
        }
        List<MediaSave.Item> snapshot = new ArrayList<>(pages.size());
        for (Object page : pages) {
            try {
                if (page == null) { snapshot.add(null); continue; }
                PostDetails details = VideoDownload.details(page, post);
                List<MediaSave.Rendition> renditions = renditions(page);
                String manifest = InstagramMedia.dashManifest(page);
                if (!renditions.isEmpty() || manifest != null) {
                    HookStatus.counted(FamilyNames.REEL_DOWNLOAD, CAROUSEL_PAGE_AS_VIDEO);
                    snapshot.add(new MediaSave.Item(true, renditions, manifest, details));
                    continue;
                }
                List<MediaSave.Rendition> pictures = StoryDownload.pictures(page);
                MediaSave.Rendition picture = MusicVideo.picture(pictures);
                MusicVideo.Music own = MusicVideo.music(page);
                MusicVideo.Music music = own != null && own.url != null ? own : shared;
                if (picture != null && music != null && music.url != null) {
                    HookStatus.counted(FamilyNames.REEL_DOWNLOAD, CAROUSEL_PAGE_AS_VIDEO);
                    snapshot.add(MediaSave.Item.musicVideo(picture, music, details));
                } else {
                    HookStatus.counted(FamilyNames.REEL_DOWNLOAD, SAVED_AS_PHOTO);
                    snapshot.add(new MediaSave.Item(false, pictures, null, details));
                }
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "carousel page as video", failure);
                snapshot.add(new MediaSave.Item(true, null, null, null));
            }
        }
        return snapshot;
    }

    /**
     * Starts building and saving a video of [media], a photo with music: its largest picture held
     * for the part of the track the post plays, with that part as its sound. Answers whether it
     * started.
     */
    static boolean saveAsVideo(Context context, Object media) {
        List<?> pages = carousel(media);
        if (pages != null) return saveCarouselAsVideo(context, media, pages);
        MediaSave.Rendition picture = MusicVideo.picture(StoryDownload.pictures(media));
        MusicVideo.Music music = MusicVideo.music(media);
        Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "reel download as video tapped: "
            + (picture == null ? "no picture" : picture.toString()) + ", " + (music == null ? "no music" : music.toString()));
        if (music == null || music.url == null) {
            HookStatus.counted(FamilyNames.REEL_DOWNLOAD, NO_AUDIO_URL);
            return false;
        }
        if (picture == null) return false;
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        Thread worker = MediaSave.start(application, true, details(media), (writer, progress) ->
            MusicVideo.save(application, picture, music, writer, MediaSave.policyFor(application), MediaSave.cap(), progress));
        if (worker == null) return false;
        HookStatus.counted(FamilyNames.REEL_DOWNLOAD, SAVED_AS_VIDEO);
        return true;
    }

    private static boolean on() {
        try {
            return Utils.settingsReady() && Settings.DOWNLOAD_REELS.get();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel menu switch", t);
            return false;
        }
    }

    /** Whether a reel with a video gets Download cover. Never throws. */
    private static boolean coverOn() {
        try {
            return Utils.settingsReady() && Settings.DOWNLOAD_REEL_COVER.get();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel cover switch", t);
            return false;
        }
    }

    private static boolean audioOn() {
        try {
            return Utils.settingsReady() && Settings.DOWNLOAD_REEL_AUDIO.get();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel audio switch", t);
            return false;
        }
    }

    private static boolean songOn() {
        try {
            return Utils.settingsReady() && Settings.DOWNLOAD_REEL_SONG.get();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "reel song switch", t);
            return false;
        }
    }

    /** The single files [media] lists for its video, with the size each states. Never null. */
    static List<MediaSave.Rendition> renditions(Object media) {
        List<?> versions = InstagramMedia.videoVersions(media);
        if (versions == null) return Collections.emptyList();
        List<MediaSave.Rendition> renditions = new ArrayList<>(versions.size());
        for (Object version : versions) {
            if (version == null) continue;
            String url = InstagramMedia.versionUrl(version);
            if (url == null || url.isEmpty()) continue;
            renditions.add(new MediaSave.Rendition(url, orZero(InstagramMedia.versionWidth(version)),
                    orZero(InstagramMedia.versionHeight(version)), 0));
        }
        return renditions;
    }

    /** The id, poster, poster's display name, posting day and caption of [media], each null when it doesn't say. */
    static PostDetails details(Object media) {
        Object user = InstagramMedia.owner(media);
        String owner = user == null ? null : InstagramMedia.username(user);
        Long takenAt = InstagramMedia.takenAt(media);
        Date posted = takenAt == null || takenAt <= 0 ? null : new Date(takenAt * 1000L);
        String id = InstagramMedia.mediaId(media);
        return PostDetails.of(id, owner, posted).withPostId(id).withCaption(captionText(media))
                .withDisplayName(user == null ? null : InstagramMedia.fullName(user))
                .withFrom(SaveLog.Kind.ofMedia(media));
    }

    /** [media]'s caption as its poster wrote it, or null when it has none or the build can't read it. */
    static String captionText(Object media) {
        Object caption = media == null ? null : InstagramMedia.caption(media);
        return caption == null ? null : InstagramMedia.captionText(caption);
    }

    private static int orZero(Integer value) {
        return value == null ? 0 : value;
    }
}
