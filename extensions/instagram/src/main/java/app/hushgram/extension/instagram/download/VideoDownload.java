/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import app.hushgram.extension.instagram.media.StopLooping;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.ScreenColors;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BooleanSetting;

/**
 * Download in the menu of a feed post with a video, and with its second switch, of a photo post.
 *
 * <p>Instagram's feed menu has a Download row of its own, but only on your own posts, and a tap
 * fetches a copy with a watermark. The patch adds the same row to anyone else's post and changes
 * what a tap does:
 *
 * <ul>
 *   <li>The menu's builder calls {@link #offer} where it starts on the rows for someone else's
 *       post. With the switch on, a post with a video gets Instagram's Download row there. On a
 *       carousel, that's the page on screen.
 *   <li>The short menu most of the feed opens shows only the rows whose option is on a fixed list,
 *       in the list's order. The method that makes the list hands it to {@link #allow}, which puts
 *       Download first with the switch on.
 *   <li>Your own post gets Instagram's row through {@link #ownPost} and {@link #ownPostRow}
 *       whenever a tap would save something, not only when Instagram allows its own download and
 *       keeps it in this menu rather than the share sheet.
 *   <li>The menu's handler asks {@link #save} first when Download is tapped, which saves the video
 *       from the addresses its Media already holds, through {@link MediaSave}. A post without a
 *       video goes to Instagram's own download.
 *   <li>With the photo switch on, a post or carousel page without a video gets the same row, and a
 *       tap saves its picture at the largest size, the way {@link StoryDownload} saves a photo story.
 *   <li>A carousel also has Save all. It snapshots every ordered page for one cancellable batch,
 *       respecting the photo and video switches while Download still saves the page on screen.
 *   <li>With Choose carousel pages on, a carousel also has Choose pages after Save all, which lists
 *       its pages so only the ticked ones save, in order, through the same batch ({@link CarouselPages}).
 *   <li>With Download video covers on, a post, or carousel page on screen, with a video gets
 *       Download cover, which saves the still picture Instagram shows before the video plays, as
 *       Download cover on a reel does (#94). It's offered after Save all, and the short menu keeps
 *       it after Download and Save all.
 *   <li>With Open in another player on, a post, or carousel page on screen, with a video file gets
 *       a row that hands the file to a player picked from Android's chooser ({@link ExternalPlayer}).
 *       It's offered next to Save all, before the builder splits into your own and others' rows,
 *       and the short menu keeps it after Download, Save all and Download cover.
 *   <li>With Details on, every post gets a Details row there too ({@link PostInfo}), kept last of
 *       these in the short menu.
 * </ul>
 *
 * <p>Every hook fails open: until the settings are ready, while HushGram is paused, with the switch
 * off, or when something throws, the menu is Instagram's own.
 */
public final class VideoDownload {
    private VideoDownload() {
    }

    /** The source a feed video save's lines carry in the diagnostic report. */
    private static final String SOURCE = "VideoDownload";

    /** Process-only identity, never entered in Instagram's native enum arrays. */
    private static Object batchOption;

    /** Open in another player's option, made once, as Save all's is. */
    private static Object playerOption;

    /** Download cover's option, made once, as Save all's is. */
    private static Object coverOption;

    /** Loop this video's option, made once, as Save all's is. */
    private static Object loopOption;

    /** Choose pages' option name, and the option itself, made once, as Save all's is. */
    static final String CHOOSE_OPTION = "HUSHGRAM_CHOOSE_PAGES";
    private static Object chooseOption;

    /** Counted when Choose pages is tapped with no screen to show its list on. */
    static final String CHOOSE_NO_SCREEN = "choose pages not shown, no activity";

    /** Counted for each Download of a photo with music that asks Download as video or Download as photo (#71). */
    static final String MUSIC_ASKED = "photo with music asked video or photo";

    /** Counted for each photo with music whose video save started (#71). */
    static final String SAVED_AS_VIDEO = "photo with music saved as a video";

    /** How Download asks Download as video or Download as photo over the menu's screen. Replaced by tests. */
    interface MusicChoice {
        void ask(Activity activity, Runnable video, Runnable photo);
    }

    static volatile MusicChoice musicChoice = VideoDownload::askMusic;

    /**
     * The question itself: a list of Download as video and Download as photo over [activity], the
     * Reels viewer's two rows. With no screen to show it on the photo saves, as it did before.
     */
    private static void askMusic(Activity activity, Runnable video, Runnable photo) {
        if (CarouselPages.gone(activity)) {
            photo.run();
            return;
        }
        String[] rows = {StoryDownload.label(StoryDownload.Choice.VIDEO), StoryDownload.label(StoryDownload.Choice.PHOTO)};
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(L10n.t(activity, "Download"))
                .setItems(rows, (box, which) -> (which == 0 ? video : photo).run())
                .create();
        dialog.show();
        ScreenColors.dialog(dialog);
    }

    /**
     * Whether Download on [post], or the carousel page on screen its feed state [itemState] names,
     * saves a photo with music, so it asks Download as video or Download as photo (#71). With Save
     * photos with music as photos on (D#980) it never asks. Never throws.
     */
    static boolean music(Object post, Object itemState) {
        try {
            if (musicAsPhoto()) return false;
            Object shown = shown(post, itemState);
            return what(shown) == Save.PHOTO && musicOf(shown, post) != null
                && MusicVideo.picture(StoryDownload.pictures(shown)) != null;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed music check", failure);
            return false;
        }
    }

    /**
     * The music [shown] plays: its own, or for a carousel page with none the post's, as the Reels
     * viewer reads a carousel. Null when neither has a track to fetch. Never throws.
     */
    static MusicVideo.Music musicOf(Object shown, Object post) {
        try {
            if (shown == null) return null;
            MusicVideo.Music own = MusicVideo.music(shown);
            if (own != null && own.url != null) return own;
            if (post == null || post == shown) return null;
            MusicVideo.Music shared = MusicVideo.music(post);
            return shared != null && shared.url != null ? shared : null;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed music", failure);
            return null;
        }
    }

    /**
     * Saves [post], or the page on screen, as a video: its picture held for the part of the track it
     * plays, with that part as its sound. The Download button's Download as video. Answers whether it
     * started. Never throws.
     */
    static boolean saveAsVideo(Object post, Object itemState, Activity activity) {
        try {
            Object shown = shown(post, itemState);
            Context context = activity != null ? activity : Utils.getContext();
            return context != null && startVideo(context, shown, post);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed download as video", failure);
            return false;
        }
    }

    private static boolean startVideo(Context context, Object shown, Object post) {
        MediaSave.Rendition picture = MusicVideo.picture(StoryDownload.pictures(shown));
        MusicVideo.Music music = musicOf(shown, post);
        Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "feed download as video tapped: "
            + (picture == null ? "no picture" : picture.toString()) + ", " + (music == null ? "no music" : music.toString()));
        if (picture == null || music == null) return false;
        Context application = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        Thread worker = MediaSave.start(application, true, details(shown, post), (writer, progress) ->
            MusicVideo.save(application, picture, music, writer, MediaSave.policyFor(application), MediaSave.cap(), progress));
        if (worker == null) return false;
        HookStatus.counted(FamilyNames.VIDEO_DOWNLOAD, SAVED_AS_VIDEO);
        return true;
    }

    /** {@link #save}, without asking about music: the Download button asked already. */
    static boolean saveNow(Object media, Object itemState, Activity activity) {
        return save(media, itemState, activity, false);
    }

    public static synchronized Object coverOption() {
        try {
            if (coverOption == null) coverOption = InstagramMedia.feedOption(ReelDownload.COVER_OPTION);
            return coverOption;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed cover option", failure);
            return null;
        }
    }

    /**
     * Adds Download cover to [rows], the list the feed menu's builder [menu] fills, when Download
     * feed videos and Download video covers are on and the post, or the carousel page on screen,
     * has a video and a picture to save as its cover. Called beside {@link #offerAll}, so your own
     * posts get it too. Never throws.
     */
    public static void offerCover(Object menu, ArrayList<?> rows) {
        try {
            if (menu == null || rows == null || !covers()) return;
            HookStatus.invoked(FamilyNames.VIDEO_DOWNLOAD);
            Object shown = shown(InstagramMedia.feedMenuMedia(menu), InstagramMedia.feedMenuItemState(menu));
            if (!hasVideo(shown) || StoryDownload.pictures(shown).isEmpty()) return;
            Object option = coverOption();
            if (option != null) InstagramMedia.addSaveAllRow(menu, rows, option, L10n.t("Download cover"));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed cover row", failure);
        }
    }

    /**
     * Saves the cover of the post [media], or of the carousel page on screen that [itemState] names,
     * when its Download cover row is tapped: the still picture shown before the video plays, at the
     * largest size it lists. The sizes are all of that one picture, so it goes by
     * {@link MediaSave#savePictureBySize}, as a reel's cover does (#79), or from the video when the
     * cover is its first frame and the video is larger (#214). [activity] is the one the menu
     * belongs to. A save that can't start says so. Never throws.
     */
    public static void saveCover(Object media, Object itemState, Activity activity) {
        Context context = activity != null ? activity : Utils.getContext();
        try {
            if (!covers()) return;
            Object shown = shown(media, itemState);
            final StoryDownload.Cover cover = shown == null ? new StoryDownload.Cover() : StoryDownload.cover(shown);
            final String on = shown != media ? " on a carousel page" : "";
            Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "feed cover download tapped" + on + ": " + cover.summary());
            if (cover.sizes.isEmpty() || !MediaSave.saveCover(context, cover, ReelDownload.renditions(shown),
                    InstagramMedia.dashManifest(shown), details(shown, media))) {
                Context application = context.getApplicationContext();
                Feedback.show(application, L10n.t(application, "Download failed"), true);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed cover save", failure);
            if (context != null) Feedback.show(context.getApplicationContext(), L10n.t(context, "Download failed"), true);
        }
    }

    public static synchronized Object playerOption() {
        try {
            if (playerOption == null) playerOption = InstagramMedia.feedOption(ExternalPlayer.OPTION);
            return playerOption;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed player option", failure);
            return null;
        }
    }

    /**
     * Adds Open in another player to [rows], the list the feed menu's builder [menu] fills, when
     * the switch is on and the post, or the carousel page on screen, has a video file a player can
     * open. Called beside {@link #offerAll}, so your own posts get it too. Never throws.
     */
    public static void offerPlayer(Object menu, ArrayList<?> rows) {
        try {
            if (menu == null || rows == null || !ExternalPlayer.on()) return;
            HookStatus.invoked(FamilyNames.VIDEO_DOWNLOAD);
            Object shown = shown(InstagramMedia.feedMenuMedia(menu), InstagramMedia.feedMenuItemState(menu));
            if (!ExternalPlayer.offers(shown)) return;
            Object option = playerOption();
            if (option != null) InstagramMedia.addSaveAllRow(menu, rows, option, L10n.t("Open in another player"));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed player row", failure);
        }
    }

    /**
     * Hands the video of [media], or of the carousel page on screen that [itemState] names, to a
     * player, when its Open in another player row is tapped. [activity] is the one the menu belongs
     * to. Never throws.
     */
    public static void play(Object media, Object itemState, Activity activity) {
        Context context = activity != null ? activity : Utils.getContext();
        try {
            ExternalPlayer.open(context, shown(media, itemState), FamilyNames.VIDEO_DOWNLOAD);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed player tap", failure);
        }
    }

    public static synchronized Object loopOption() {
        try {
            if (loopOption == null) loopOption = InstagramMedia.feedOption(ReelDownload.LOOP_OPTION);
            return loopOption;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed loop option", failure);
            return null;
        }
    }

    /**
     * Adds Loop this video, or Stop looping this video once it loops, to [rows], the list the feed
     * menu's builder [menu] fills, when Stop videos looping is on and the post, or the carousel page
     * on screen, has a video (#610). Called after Details, so your own posts get it too. Never throws.
     */
    public static void offerLoop(Object menu, ArrayList<?> rows) {
        try {
            if (menu == null || rows == null || !StopLooping.offersRow(false)) return;
            HookStatus.invoked(FamilyNames.VIDEO_DOWNLOAD);
            Object shown = shown(InstagramMedia.feedMenuMedia(menu), InstagramMedia.feedMenuItemState(menu));
            if (!hasVideo(shown)) return;
            Object option = loopOption();
            if (option != null) InstagramMedia.addSaveAllRow(menu, rows, option, ReelDownload.loopLabel(shown));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed loop row", failure);
        }
    }

    /**
     * Loops the video of [media], or of the carousel page on screen that [itemState] names, or takes
     * its loop off, when its Loop this video row is tapped. [activity] is the one the menu belongs to.
     * Never throws.
     */
    public static void loop(Object media, Object itemState, Activity activity) {
        try {
            ReelDownload.toggleLoop(activity, shown(media, itemState));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed loop tap", failure);
        }
    }

    public static synchronized Object allOption() {
        try {
            if (batchOption == null) batchOption = InstagramMedia.saveAllOption();
            return batchOption;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "carousel menu option", failure);
            return null;
        }
    }

    /**
     * A carousel gets its own action before the builder splits into your own and others' rows,
     * when at least one page would save with the switches as they are.
     */
    public static void offerAll(Object menu, ArrayList<?> rows) {
        try {
            HookStatus.invoked(FamilyNames.VIDEO_DOWNLOAD);
            if (menu == null || rows == null || !videos() && !photos()) return;
            Object post = InstagramMedia.feedMenuMedia(menu);
            List<?> pages = post == null ? null : InstagramMedia.carouselMedia(post);
            if (pages == null || pages.size() < 2 || !anySaves(pages)) return;
            Object option = allOption();
            if (option != null) InstagramMedia.addSaveAllRow(menu, rows, option, L10n.t("Save all"));
            Object choose = chooses() ? chooseOption() : null;
            if (choose != null) InstagramMedia.addSaveAllRow(menu, rows, choose, L10n.t("Choose pages"));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "carousel menu", failure);
        }
    }

    /** Choose pages' option, made once, as Save all's is. */
    public static synchronized Object chooseOption() {
        try {
            if (chooseOption == null) chooseOption = InstagramMedia.feedOption(CHOOSE_OPTION);
            return chooseOption;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "carousel choose option", failure);
            return null;
        }
    }

    /**
     * Opens the list of [post]'s carousel pages over [activity] when its Choose pages row is tapped,
     * read on the tap into plain values ({@link CarouselPages}). A carousel past the batch's page
     * limit says so, as Save all does, and a tap with no screen to show the list on says why. Never
     * throws.
     */
    public static void choosePages(Object post, Activity activity) {
        Context context = activity != null ? activity : Utils.getContext();
        try {
            boolean videos = videos(), photos = photos();
            if (!chooses()) return;
            List<?> pages = post == null ? null : InstagramMedia.carouselMedia(post);
            if (pages == null || pages.size() < 2) return;
            List<?> ordered = new ArrayList<>(pages);
            if (ordered.size() > MediaSave.MAX_BATCH_PAGES) {
                Feedback.show(context, L10n.f(context, "Not saved: a carousel can have at most %1$d pages",
                        MediaSave.MAX_BATCH_PAGES), true);
                return;
            }
            if (CarouselPages.gone(activity)) {
                HookStatus.counted(FamilyNames.VIDEO_DOWNLOAD, CHOOSE_NO_SCREEN);
                if (context != null) Feedback.show(context.getApplicationContext(), L10n.t(context, "Not saved: the screen closed"), true);
                return;
            }
            String owner = DownloadHistory.owner();
            List<CarouselPages.Page> read = CarouselPages.read(ordered, post, videos, photos, CarouselPages.previewSize());
            Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "carousel choose opened: " + read.size() + " page(s)");
            CarouselPages.show(activity, read, owner);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "carousel choose", failure);
            if (context != null) Feedback.show(context.getApplicationContext(), L10n.t(context, "Download failed"), true);
        }
    }

    /** Takes plain values from every ordered page on the tap; the worker holds no host object. */
    public static void saveAll(Object post, Activity activity) {
        Context context = activity != null ? activity : Utils.getContext();
        try {
            boolean videos = videos(), photos = photos();
            if (!videos && !photos) return;
            List<?> pages = post == null ? null : InstagramMedia.carouselMedia(post);
            if (pages == null || pages.size() < 2) return;
            if (pages.size() > MediaSave.MAX_BATCH_PAGES) {
                Feedback.show(context, L10n.f(context, "Not saved: a carousel can have at most %1$d pages",
                        MediaSave.MAX_BATCH_PAGES), true);
                return;
            }
            List<?> ordered = new ArrayList<>(pages);
            if (ordered.size() > MediaSave.MAX_BATCH_PAGES) {
                Feedback.show(context, L10n.f(context, "Not saved: a carousel can have at most %1$d pages",
                        MediaSave.MAX_BATCH_PAGES), true);
                return;
            }
            List<MediaSave.Item> snapshot = snapshot(ordered, post, videos, photos, FamilyNames.VIDEO_DOWNLOAD);
            if (!MediaSave.saveBatch(context, snapshot, null)) Feedback.show(context, L10n.t(context, "Download failed"), true);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "carousel save", failure);
            Feedback.show(context, L10n.t(context, "Download failed"), true);
        }
    }

    /**
     * Plain values from each of [pages], [post]'s carousel pages in order: a page with a video when
     * [videos], a page with only a picture when [photos], and null for a page left out. A page that
     * can't be read is counted under [family] and fails once on the worker.
     */
    static List<MediaSave.Item> snapshot(List<?> pages, Object post, boolean videos, boolean photos, String family) {
        List<MediaSave.Item> snapshot = new ArrayList<>(pages.size());
        for (Object page : pages) {
            try {
                if (page == null) { snapshot.add(null); continue; }
                List<MediaSave.Rendition> renditions = ReelDownload.renditions(page);
                String manifest = InstagramMedia.dashManifest(page);
                boolean video = !renditions.isEmpty() || manifest != null;
                if (video) snapshot.add(videos ? new MediaSave.Item(true, renditions, manifest, details(page, post)) : null);
                else snapshot.add(photos ? new MediaSave.Item(false, StoryDownload.pictures(page), null,
                        details(page, post)) : null);
            } catch (Throwable failure) {
                HookStatus.threw(family, "carousel page snapshot", failure);
                // An unreadable page fails once on the worker rather than silently disappearing.
                snapshot.add(new MediaSave.Item(true, null, null, null));
            }
        }
        return snapshot;
    }

    /**
     * Adds the Download row to [rows], the list the feed menu's builder [menu] fills for someone
     * else's post, when the post, or the carousel page on screen, has something a tap would save:
     * a video with the video switch on, or a picture and no video with the photo switch on. Never
     * throws.
     */
    public static void offer(Object menu, ArrayList<?> rows) {
        try {
            HookStatus.invoked(FamilyNames.VIDEO_DOWNLOAD);
            if (menu == null || rows == null || !videos() && !photos()) return;
            if (what(shown(InstagramMedia.feedMenuMedia(menu), InstagramMedia.feedMenuItemState(menu))) == Save.NONE) return;
            InstagramMedia.addDownloadRow(menu, rows);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed menu", t);
        }
    }

    /**
     * Injected where the feed menu's builder asks Instagram whether your own post may be
     * downloaded, which [eligible] answers. Instagram adds its Download row to your own post only
     * on a yes, and a photo, or a video it doesn't allow downloads of, never gets one (#57).
     * Answers 1 when the post, or the carousel page on screen, has something a tap would save
     * with the switches as they are, and [eligible] otherwise. A tap then goes to {@link #save}.
     * Never throws.
     */
    public static int ownPost(int eligible, Object menu) {
        if (eligible != 0) return eligible;
        try {
            HookStatus.invoked(FamilyNames.VIDEO_DOWNLOAD);
            if (menu == null || !videos() && !photos()) return eligible;
            return own(eligible, what(shown(InstagramMedia.feedMenuMedia(menu), InstagramMedia.feedMenuItemState(menu))));
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "own post menu", t);
            return eligible;
        }
    }

    /** Instagram's answer [eligible] for your own post, or a yes when a tap would save [what]. */
    static int own(int eligible, Save what) {
        return eligible != 0 || what == Save.NONE ? eligible : 1;
    }

    /**
     * Called on your own post's rows past the download check with [instagrams], the menu state's
     * flag that, together with a server flag, moves Instagram's Download from this menu to the
     * share sheet (#57). Instagram adds the row here only on a 0, so this answers 0 when the post,
     * or the carousel page on screen, has something a tap would save, and [instagrams] otherwise.
     * Never throws.
     */
    public static int ownPostRow(int instagrams, Object menu) {
        if (instagrams == 0) return instagrams;
        try {
            HookStatus.invoked(FamilyNames.VIDEO_DOWNLOAD);
            if (menu == null || !videos() && !photos()) return instagrams;
            return row(instagrams, what(shown(InstagramMedia.feedMenuMedia(menu), InstagramMedia.feedMenuItemState(menu))));
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "own post row", t);
            return instagrams;
        }
    }

    /** Instagram's share sheet flag [instagrams] for your own post, or 0, which keeps the row in the menu, when a tap would save [what]. */
    static int row(int instagrams, Save what) {
        return what == Save.NONE ? instagrams : 0;
    }

    /**
     * Answers [options], the options the short feed menu keeps, with [download], Instagram's
     * Download option, in front when the switch is on. The menu keeps a row only when its option is
     * on this list and orders the rows by it, so without this the row {@link #offer} added never
     * shows there. Save all follows Download, keeping native options in their existing order, then
     * Download cover with its switch on. With their own switches on, Open in another player follows
     * them, then Details ({@link PostInfo}), then with Stop videos looping on, Loop this video, then
     * Playback speed and Block ({@link FeedPostRows}). With Choose carousel pages on, Choose pages
     * goes right after Save all, as the long menu has it. A list with every action or the switches
     * off comes back as it came. Never throws.
     */
    public static List<?> allow(List<?> options, Object download) {
        try {
            HookStatus.invoked(FamilyNames.VIDEO_DOWNLOAD);
            if (options == null) return options;
            List<?> allowed = download == null || !videos() && !photos() ? options : withSaves(options, download);
            if (covers()) allowed = withCover(allowed, download);
            if (ExternalPlayer.on()) allowed = withPlayer(allowed, download);
            if (PostInfo.on()) allowed = PostInfo.withDetails(allowed, download, batchOption, coverOption, playerOption);
            if (StopLooping.offersRow(false)) allowed = withLoop(allowed, download);
            if (FeedPostRows.on()) {
                allowed = FeedPostRows.withRows(allowed, download, batchOption, coverOption, playerOption,
                        PostInfo.on() ? PostInfo.option() : null, loopOption);
            }
            return download != null && chooses() ? withChoose(allowed, download) : allowed;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "short feed menu", t);
            return options;
        }
    }

    /** [options] with Download in front and Save all after it, each when it isn't there yet. */
    private static List<?> withSaves(List<?> options, Object download) {
        Object all = allOption();
        if (options.contains(download) && (all == null || options.contains(all))) return options;
        List<Object> allowed = new ArrayList<>(options.size() + 2);
        if (!options.contains(download)) allowed.add(download);
        allowed.addAll(options);
        if (all != null && !options.contains(all)) allowed.add(allowed.indexOf(download) + 1, all);
        return allowed;
    }

    /**
     * [options] with Download cover after Save all, or after Download when Save all isn't there, or
     * in front when neither is. A list that has it already comes back as it came.
     */
    static synchronized List<?> withCover(List<?> options, Object download) {
        Object cover = coverOption();
        if (cover == null || options.contains(cover)) return options;
        List<Object> allowed = new ArrayList<>(options);
        allowed.add(after(allowed, batchOption, download) + 1, cover);
        return allowed;
    }

    /**
     * [options] with Open in another player after Download cover, or when that isn't there after
     * Save all, or after Download, or in front when none is. A list that has it already comes back
     * as it came.
     */
    static synchronized List<?> withPlayer(List<?> options, Object download) {
        Object player = playerOption();
        if (player == null || options.contains(player)) return options;
        List<Object> allowed = new ArrayList<>(options);
        allowed.add(after(allowed, coverOption, batchOption, download) + 1, player);
        return allowed;
    }

    /**
     * [options] with Loop this video after the last of Download, Save all, Download cover, Open in
     * another player and Details it has, or in front when it has none. A list that has it already
     * comes back as it came.
     */
    static synchronized List<?> withLoop(List<?> options, Object download) {
        Object loop = loopOption();
        if (loop == null || options.contains(loop)) return options;
        List<Object> allowed = new ArrayList<>(options);
        int after = -1;
        for (Object row : new Object[] {download, batchOption, coverOption, playerOption, PostInfo.option()}) {
            if (row != null) after = Math.max(after, allowed.indexOf(row));
        }
        allowed.add(after + 1, loop);
        return allowed;
    }

    /**
     * [options] with Choose pages right after Save all, or after Download when Save all isn't there,
     * as {@link #offerAll} offers it. A list that has it already comes back as it came.
     */
    static synchronized List<?> withChoose(List<?> options, Object download) {
        Object choose = chooseOption();
        if (choose == null || options.contains(choose)) return options;
        List<Object> allowed = new ArrayList<>(options);
        allowed.add(after(allowed, batchOption, download) + 1, choose);
        return allowed;
    }

    /** Where the first of [rows] that [options] has sits in it, or -1 when it has none. */
    private static int after(List<?> options, Object... rows) {
        for (Object row : rows) {
            if (row != null && options.contains(row)) return options.indexOf(row);
        }
        return -1;
    }

    /**
     * Saves the post [media], or the carousel page on screen that [itemState], the post's feed
     * state, names, when its Download row is tapped: its video with the video switch on, or with
     * the photo switch on its picture when it has no video. Answers whether it did, in which case
     * Instagram's own download is skipped. Anything else, your own photo with the photo switch off
     * for one, goes to Instagram's own download. [activity] is the one the menu belongs to. A save
     * that can't start says so. A photo with music asks Download as video or Download as photo
     * first (#71). Never throws.
     */
    public static boolean save(Object media, Object itemState, Activity activity) {
        return save(media, itemState, activity, true);
    }

    private static boolean save(Object media, Object itemState, Activity activity, boolean ask) {
        try {
            if (!videos() && !photos()) return false;
            Object shown = shown(media, itemState);
            Save what = what(shown);
            if (what == Save.NONE) return false;
            Context context = activity != null ? activity : Utils.getContext();
            if (ExternalDownload.handOff(context, ExternalDownload.postLink(media, false), FamilyNames.VIDEO_DOWNLOAD)) {
                return true;
            }
            if (ask && what == Save.PHOTO && !musicAsPhoto() && musicOf(shown, media) != null) {
                HookStatus.counted(FamilyNames.VIDEO_DOWNLOAD, MUSIC_ASKED);
                Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "feed photo with music: asking video or photo");
                final Context screen = context;
                musicChoice.ask(activity, () -> answered(screen, true, shown, media), () -> answered(screen, false, shown, media));
                return true;
            }
            boolean started;
            if (what == Save.VIDEO) {
                PostDetails details = details(shown, media);
                final String on = shown != media ? " on a carousel page" : "";
                List<MediaSave.Rendition> renditions = ReelDownload.renditions(shown);
                String manifest = InstagramMedia.dashManifest(shown);
                final int files = renditions.size();
                final boolean dash = manifest != null;
                Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "feed video download tapped" + on
                        + ": " + files + " file(s)" + (dash ? " and a manifest" : ", no manifest"));
                started = MediaSave.saveVideo(context, renditions, manifest, details);
            } else {
                started = startPicture(context, shown, media);
            }
            if (!started) failed(context);
            return true;
        } catch (Throwable t) {
            // It runs inside Instagram's click dispatch, where a throw ends the app. Instagram's own
            // download goes ahead instead.
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed menu", t);
            return false;
        }
    }

    /** The answer to the music question: [video] saves [shown] as a video, otherwise its picture. Never throws. */
    private static void answered(Context context, boolean video, Object shown, Object post) {
        try {
            boolean started = video ? startVideo(context, shown, post) : startPicture(context, shown, post);
            if (!started) failed(context);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed music answer", failure);
        }
    }

    /** Starts saving the picture of [shown], a carousel page of [post] or the post. Answers whether it started. */
    private static boolean startPicture(Context context, Object shown, Object post) {
        PostDetails details = details(shown, post);
        final String on = shown != post ? " on a carousel page" : "";
        List<MediaSave.Rendition> pictures = StoryDownload.pictures(shown);
        final int sizes = pictures.size();
        Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "feed photo download tapped" + on + ": " + sizes + " size(s)");
        return MediaSave.savePhoto(context, pictures, details);
    }

    /** Says a save couldn't start. */
    private static void failed(Context context) {
        Context application = context.getApplicationContext();
        Feedback.show(application, L10n.t(application, "Download failed"), true);
    }

    /**
     * What's on screen of [post]: the post itself, or for a carousel the page its feed state
     * [itemState] says is showing. Null for a carousel whose page isn't known.
     */
    static Object shown(Object post, Object itemState) {
        List<?> pages = post == null ? null : InstagramMedia.carouselMedia(post);
        if (pages == null || pages.isEmpty()) return post;
        return page(pages, itemState == null ? -1 : InstagramMedia.carouselIndex(itemState));
    }

    /** Page [index] of a carousel's [pages], or null when there's no such page. */
    static Object page(List<?> pages, int index) {
        return index >= 0 && index < pages.size() ? pages.get(index) : null;
    }

    /**
     * The file name's details for [shown], a carousel page of [post] or the post itself. A page
     * keeps its own id, takes the poster and the day from the post when it doesn't list them, takes
     * the post's caption (a page has none of its own), and knows its number among the post's pages.
     */
    static PostDetails details(Object shown, Object post) {
        if (shown == post) return ReelDownload.details(post);
        Object user = InstagramMedia.owner(shown);
        if (user == null) user = InstagramMedia.owner(post);
        Long takenAt = InstagramMedia.takenAt(shown);
        if (takenAt == null || takenAt <= 0) takenAt = InstagramMedia.takenAt(post);
        String id = InstagramMedia.mediaId(shown);
        String caption = ReelDownload.captionText(post);
        return PostDetails.of(id != null ? id : InstagramMedia.mediaId(post), user == null ? null : InstagramMedia.username(user),
                takenAt == null || takenAt <= 0 ? null : new Date(takenAt * 1000L))
                .withPostId(InstagramMedia.mediaId(post)).onPage(pageOf(shown, post))
                .withCaption(caption != null ? caption : ReelDownload.captionText(shown))
                .withDisplayName(user == null ? null : InstagramMedia.fullName(user))
                .withFrom(SaveLog.Kind.ofMedia(post));
    }

    /** Which page of [post]'s carousel [shown] is, counted from 1, or 0 when it isn't one of them. */
    static int pageOf(Object shown, Object post) {
        List<?> pages = InstagramMedia.carouselMedia(post);
        if (pages == null) return 0;
        for (int index = 0; index < pages.size(); index++) {
            if (pages.get(index) == shown) return index + 1;
        }
        return 0;
    }

    /** Whether [media] lists a video: single files or a DASH manifest. */
    static boolean hasVideo(Object media) {
        return media != null && (!ReelDownload.renditions(media).isEmpty() || InstagramMedia.dashManifest(media) != null);
    }

    /** What a tap on Download saves of [media]. */
    enum Save { VIDEO, PHOTO, NONE }

    /**
     * Whether the feed's Download button has something to save on [post] with the switches as they
     * are: on a carousel any page, as {@link #offerAll} offers Save all, and otherwise the post itself,
     * as {@link #offer} offers Download. A photo with Download feed photos off has nothing (#97).
     * Never throws: a post that can't be read has nothing.
     */
    static boolean saves(Object post) {
        try {
            if (post == null || !videos() && !photos()) return false;
            List<?> pages = InstagramMedia.carouselMedia(post);
            if (pages != null && !pages.isEmpty()) return anySaves(pages);
            return what(post) != Save.NONE;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed button post check", failure);
            return false;
        }
    }

    /** Whether Save all would save any of [pages]: an all-photo carousel with the photo switch off saves nothing. */
    static boolean anySaves(List<?> pages) {
        for (Object page : pages) {
            if (what(page) != Save.NONE) return true;
        }
        return false;
    }

    /** What a tap on Download saves of [media], a post or a carousel page, with the switches as they are. */
    static Save what(Object media) {
        if (media == null) return Save.NONE;
        boolean video = hasVideo(media);
        return what(video, !video && !StoryDownload.pictures(media).isEmpty(), videos(), photos());
    }

    /**
     * What a tap saves of a post with a video [video] or a picture [picture], with the video
     * switch [videos] and the photo switch [photos]. Every video has a picture too, its cover, so a
     * post with a video never saves as a photo.
     */
    static Save what(boolean video, boolean picture, boolean videos, boolean photos) {
        if (video) return videos ? Save.VIDEO : Save.NONE;
        return picture && photos ? Save.PHOTO : Save.NONE;
    }

    static boolean videos() {
        return on(Settings.DOWNLOAD_VIDEOS);
    }

    private static boolean photos() {
        return on(Settings.DOWNLOAD_PHOTOS);
    }

    /**
     * Whether Download saves a photo with music as the photo without asking (D#980): Download feed photos and
     * Save photos with music as photos both on. The switch keeps its saved value while its parent is off, so
     * the parent is read here too.
     */
    static boolean musicAsPhoto() {
        return photos() && on(Settings.MUSIC_PHOTOS_AS_PHOTOS);
    }

    /** Whether a post with a video gets Download cover: Download feed videos and Download video covers both on. */
    static boolean covers() {
        return videos() && on(Settings.DOWNLOAD_FEED_COVER);
    }

    /** Whether a carousel gets Choose pages: Choose carousel pages on, with the video or the photo switch. */
    static boolean chooses() {
        return (videos() || photos()) && on(Settings.DOWNLOAD_CHOOSE_PAGES);
    }

    private static boolean on(BooleanSetting setting) {
        try {
            return Utils.settingsReady() && setting.get();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed menu switch", t);
            return false;
        }
    }
}
