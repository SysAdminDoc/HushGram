/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import java.util.ArrayList;
import java.util.List;

/**
 * Instagram's media model, read for a save. Instagram's getters have shortened names that change
 * with every release, so none is named here: each method below answers null as built, and the
 * download patch writes its body at patch time, as a call to the getter it finds by the field it
 * reads. A method whose body wasn't written answers null, and a save then has nothing to go on and
 * says so.
 *
 * <p>Every argument is Instagram's own object, handed over as an Object, of the type the method
 * names. The written bodies cast it, so a wrong type throws, and the callers catch that.
 */
@SuppressWarnings({"unused", "SameReturnValue"})
public final class InstagramMedia {
    private InstagramMedia() {
    }

    /** A Media's {@code video_versions}: the single MP4 files Instagram lists for its video. */
    public static List<?> videoVersions(Object media) {
        return null;
    }

    /** A Media's {@code video_dash_manifest}: the DASH manifest its player streams, as text. */
    public static String dashManifest(Object media) {
        return null;
    }

    /** A Media's id, {@code <media pk>_<owner's pk>}. */
    public static String mediaId(Object media) {
        return null;
    }

    /** A Media's {@code user}: who posted it. */
    public static Object owner(Object media) {
        return null;
    }

    /** A Media's {@code taken_at}: when it was posted, in seconds since 1970. */
    public static Long takenAt(Object media) {
        return null;
    }

    /** A Media's {@code caption}: a comment, the post's own words, or null when it has none. */
    public static Object caption(Object media) {
        return null;
    }

    /** A caption's {@code text}, as its poster wrote it. */
    public static String captionText(Object caption) {
        return null;
    }

    /** A User's {@code username}. */
    public static String username(Object user) {
        return null;
    }

    /** A User's {@code biography}, as its owner wrote it. */
    public static String biography(Object user) {
        return null;
    }

    /** A User's {@code full_name}, the name its profile shows over the bio. */
    public static String fullName(Object user) {
        return null;
    }

    /** A video version's {@code url}. */
    public static String versionUrl(Object version) {
        return null;
    }

    /** A video version's {@code width}, in pixels. */
    public static Integer versionWidth(Object version) {
        return null;
    }

    /** A video version's {@code height}, in pixels. */
    public static Integer versionHeight(Object version) {
        return null;
    }

    /** A Media's {@code carousel_media}: the pages of a carousel post, in order, or null for any other post. */
    public static List<?> carouselMedia(Object media) {
        return null;
    }

    /**
     * A Media's {@code is_story_image_with_music}: true for a photo story with music, which
     * Instagram serves as a video next to the photo's own sizes.
     */
    public static Boolean storyImageWithMusic(Object media) {
        return null;
    }

    /**
     * A Media's {@code original_media_type}: the type its poster uploaded, 1 for a photo. A photo
     * story with music that Instagram serves as a video keeps 1 here.
     */
    public static Integer originalMediaType(Object media) {
        return null;
    }

    /**
     * A Media's {@code accessibility_caption}: the description Instagram writes of what a photo
     * shows, which quotes the words it read in the picture ("May be an image of text that says
     * '...'"). Null when it wrote none, as for most videos. Written by the Download any story patch,
     * and left unwritten on a build where the getter can't be told.
     */
    public static String accessibilityCaption(Object media) {
        return null;
    }

    /**
     * A Media's {@code story_link_stickers}: the link stickers a story carries. Written by the
     * Download any story patch for Links in the story menu, and left unwritten on a build where the
     * getter or the sticker's type can't be told.
     */
    public static List<?> storyLinkStickers(Object media) {
        return null;
    }

    /** A link sticker's {@code story_link}: the link it opens. Written with {@link #storyLinkStickers}. */
    public static Object storyLinkInfo(Object sticker) {
        return null;
    }

    /** A sticker's link's {@code url}, the address it opens. Written with {@link #storyLinkStickers}. */
    public static String storyLinkUrl(Object link) {
        return null;
    }

    /**
     * A Media's {@code media_type}: 1 for a photo, 2 for a video, 8 for a carousel. Written by the
     * Find the reel you came from patch, which looks for a photo reel in a profile's posts grid, and
     * by the patches that tell a video from a photo (the reel's icons, background play, the Explore grid,
     * the reel cover Full screen Reels hides).
     */
    public static Integer mediaType(Object media) {
        return null;
    }

    /**
     * A Media's {@code original_width} and {@code original_height}: the size it was posted at, in
     * pixels, which tells a wide video from a square or tall one. Written by the Hide the Explore grid
     * patch (#985).
     */
    public static Integer originalWidth(Object media) {
        return null;
    }

    public static Integer originalHeight(Object media) {
        return null;
    }

    /**
     * A Media's {@code product_type}: "clips" for a reel, "feed" for a post's video, "igtv" for a long
     * video, "carousel_container" for a carousel. Written by the Hide the Explore grid patch (#985).
     */
    public static String productType(Object media) {
        return null;
    }

    /**
     * A Media's {@code longform_title}: the title only Instagram's long videos carry, null for every
     * other post. Written by the Hide the Explore grid patch (#985).
     */
    public static String longformTitle(Object media) {
        return null;
    }

    /** A Media's {@code video_duration}, in seconds, null for a photo. Written by the Hide the Explore grid patch (#985). */
    public static Double videoDuration(Object media) {
        return null;
    }

    /**
     * A Media's {@code is_active_trial}: true for a trial reel, shown to people who don't follow its
     * poster and kept off the poster's profile. Written by the Find the reel you came from patch alone.
     */
    public static Boolean activeTrial(Object media) {
        return null;
    }

    /**
     * A Media's {@code video_subtitles_uri}: where its caption file is, null when it has none. Written
     * by Download any reel with Transcript in the reel menu (#993).
     */
    public static String subtitlesUri(Object media) {
        return null;
    }

    /** A Media's {@code image_versions2}: the sizes Instagram lists for its picture. */
    public static Object imageVersions(Object media) {
        return null;
    }

    /**
     * The pages Instagram's feed photo picker takes the first of, under one of two of Instagram's
     * server flags that have it take a carousel page's sizes rather than the post's own
     * {@code image_versions2}. Null for any other post. Written by the Full resolution photos patch
     * alone.
     */
    public static List<?> pickerPages(Object media) {
        return null;
    }

    /** The same for the pages the picker takes the first photo or video of, under the other flag. */
    public static List<?> pickerOtherPages(Object media) {
        return null;
    }

    /** The {@code candidates} of a picture's sizes, one per size. */
    public static List<?> imageCandidates(Object imageVersions) {
        return null;
    }

    /**
     * A picture's {@code additional_candidates}: its other stills, which the server may size
     * larger than its candidates. Written by the patches with Download cover alone.
     */
    public static Object additionalCandidates(Object imageVersions) {
        return null;
    }

    /** The {@code first_frame} of {@link #additionalCandidates}, read as a candidate, or null. */
    public static Object firstFrame(Object additionalCandidates) {
        return null;
    }

    /** The {@code igtv_first_frame} of {@link #additionalCandidates}, read as a candidate, or null. */
    public static Object igtvFirstFrame(Object additionalCandidates) {
        return null;
    }

    /** The {@code smart_frame} of {@link #additionalCandidates}, read as a candidate, or null. */
    public static Object smartFrame(Object additionalCandidates) {
        return null;
    }

    /** A candidate's address. */
    public static String candidateUrl(Object candidate) {
        return null;
    }

    /** A candidate's width in pixels, or 0 as built. */
    public static int candidateWidth(Object candidate) {
        return 0;
    }

    /** A candidate's height in pixels, or 0 as built. */
    public static int candidateHeight(Object candidate) {
        return 0;
    }

    /** A User's {@code profile_pic_url}: the picture the profile shows, one size, read as a candidate. */
    public static Object profilePicture(Object user) {
        return null;
    }

    /** A User's {@code hd_profile_pic_url_info}: the picture's full size, when Instagram has it. */
    public static Object fullSizeProfilePicture(Object user) {
        return null;
    }

    /** The full size picture's address. */
    public static String profilePictureUrl(Object info) {
        return null;
    }

    /** The full size picture's width in pixels, or 0 as built. */
    public static int profilePictureWidth(Object info) {
        return 0;
    }

    /** The full size picture's height in pixels, or 0 as built. */
    public static int profilePictureHeight(Object info) {
        return 0;
    }

    /**
     * A Media's {@code music_metadata}, where a photo post keeps its music. Its type is one of
     * Instagram's with a single getter of the music, which {@link #metadataMusic} calls.
     */
    public static Object musicMetadata(Object media) {
        return null;
    }

    /** The {@code music_info} of a Media's {@code music_metadata}. */
    public static Object metadataMusic(Object metadata) {
        return null;
    }

    /** A Media's {@code clips_metadata}, where a reel keeps its music. */
    public static Object clipsMetadata(Object media) {
        return null;
    }

    /** The {@code music_info} of a Media's {@code clips_metadata}. */
    public static Object clipsMusic(Object metadata) {
        return null;
    }

    /** A music info's {@code music_asset_info}: the track itself. */
    public static Object musicTrack(Object music) {
        return null;
    }

    /** A music info's {@code music_consumption_info}: which part of the track the post plays. */
    public static Object musicConsumption(Object music) {
        return null;
    }

    /** A track's {@code progressive_download_url}: the whole track as one file. */
    public static String trackUrl(Object track) {
        return null;
    }

    /** A track's {@code fast_start_progressive_download_url}: the same file, laid out to play sooner. */
    public static String trackFastStartUrl(Object track) {
        return null;
    }

    /** A consumption info's {@code audio_asset_start_time_in_ms}: where in the track the post's music starts. */
    public static Integer musicStartMs(Object consumption) {
        return null;
    }

    /** A consumption info's {@code overlap_duration_in_ms}: how long the post's music plays. */
    public static Integer musicLengthMs(Object consumption) {
        return null;
    }

    /** A music sticker's song's {@code progressive_download_url}, in the story editor (#1112). */
    public static String stickerMusicUrl(Object music) {
        return null;
    }

    /** A music sticker's song's {@code fast_start_progressive_download_url}. */
    public static String stickerMusicFastStartUrl(Object music) {
        return null;
    }

    /** A music sticker's song's {@code audio_asset_start_time_in_ms}: where the picked clip starts. */
    public static Integer stickerMusicStartMs(Object music) {
        return null;
    }

    /** A music sticker's song's {@code overlap_duration_in_ms}: how long the picked clip plays. */
    public static Integer stickerMusicLengthMs(Object music) {
        return null;
    }

    /** A track's {@code audio_asset_id}: the sound every reel using the track shares. */
    public static String trackAudioId(Object track) {
        return null;
    }

    /** A track's {@code title}. */
    public static String trackTitle(Object track) {
        return null;
    }

    /** A track's {@code display_artist}: who made it, as Instagram shows it. */
    public static String trackArtist(Object track) {
        return null;
    }

    /** The {@code original_sound_info} of a Media's {@code clips_metadata}: a reel's own sound, or null for a track. */
    public static Object originalSound(Object metadata) {
        return null;
    }

    /** An original sound's {@code audio_asset_id}, shared by every reel reusing it. */
    public static String originalSoundAudioId(Object sound) {
        return null;
    }

    /** An original sound's {@code original_audio_title}. */
    public static String originalSoundTitle(Object sound) {
        return null;
    }

    /**
     * A new option of the reel menu named [name], drawn and handled like Download: Download's
     * ordinal, and the icon {@link ReelDownload#rowIcon} answers for the name and Download's icon,
     * made by the option's own constructor. Null as built.
     */
    public static Object reelOption(String name) {
        return null;
    }

    /**
     * Adds a row for [option] labeled [label] to [sheet], the reel menu's sheet, through the menu
     * helper [menu]'s adder of one row, the way Instagram adds a row with a label of its own.
     * [context] and [rowState] are what the menu hands that adder. Answers whether the row went in,
     * which as built it never does.
     */
    public static boolean addReelRow(Object menu, Object context, Object option, Object sheet, Object rowState,
            String label) {
        return false;
    }

    /** The Media a story's menu is open on, read off the menu's helper, or null for a story with none. */
    public static Object storyMedia(Object menu) {
        return null;
    }

    /**
     * The Media of [item], a story item as the story viewer holds it, read through the field the
     * story menu reads ({@link #storyMedia}), or null for an item with none.
     */
    public static Object storyItemMedia(Object item) {
        return null;
    }

    /** The post a feed menu's builder is building rows for, read off its state. */
    public static Object feedMenuMedia(Object menu) {
        return null;
    }

    /** What Instagram keeps about that post in the feed, read off the builder's state. */
    public static Object feedMenuItemState(Object menu) {
        return null;
    }

    /** The page of a carousel a post's feed state says is on screen, counting from 0, or -1 as built. */
    public static int carouselIndex(Object itemState) {
        return -1;
    }

    /**
     * Adds Instagram's own Download row to [rows], the feed menu's list, the way its builder adds it
     * for your own posts. The patch replaces this body.
     */
    public static void addDownloadRow(Object menu, ArrayList<?> rows) {
    }

    /** A distinct menu option with Download's icon and ordinal, made by its native constructor. */
    public static Object saveAllOption() {
        return null;
    }

    /**
     * A new option of the feed menu named [name], drawn and handled like Download: Download's
     * ordinal, and the icon {@link ReelDownload#rowIcon} answers for the name and Download's icon,
     * made by the option's own constructor. Null as built.
     */
    public static Object feedOption(String name) {
        return null;
    }

    /**
     * Adds a separate labeled row through the same native adder that creates Download: Save all,
     * and Open in another player.
     */
    public static void addSaveAllRow(Object menu, ArrayList<?> rows, Object option, CharSequence label) {
    }
}
