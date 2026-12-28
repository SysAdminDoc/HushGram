/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.CLEAR_DOWNLOAD_HISTORY;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.DOWNLOAD_LOG_ROW;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.category;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.clearDownloadHistory;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.commentFolderRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.fileNameRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.folderRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.holdFingersRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.holdTimeRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.mark;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.qualityRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.reelDownloadAsksRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.reelDownloadButtonRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.toggle;

import android.content.Context;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;

import java.util.Set;

import app.hushgram.extension.instagram.settings.SettingsRowBasics.Row;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.settings.StringSetting;

/** Builds the Downloads category of HushGram settings. */
final class DownloadsCategory {
    private DownloadsCategory() { }

    static void add(HushgramPreferenceFragment page, PreferenceScreen screen, Context context, Set<PatchFamily> build) {
        // Any download patch brings this section, so each one that saves joins this condition.
        if (build.contains(PatchFamily.REEL_DOWNLOAD) || build.contains(PatchFamily.STORY_DOWNLOAD)
                || build.contains(PatchFamily.VIDEO_DOWNLOAD) || build.contains(PatchFamily.PROFILE_PICTURE)
                || build.contains(PatchFamily.VOICE_MESSAGE) || build.contains(PatchFamily.DM_MEDIA)) {
            PreferenceCategory downloads = category(screen, L10n.t("Downloads"), SettingsIcons.DOWNLOADS,
                    L10n.t("Save photos, videos and more, and choose where they go."));
            page.downloads = downloads;
            if (build.contains(PatchFamily.VIDEO_DOWNLOAD)) {
                downloads.addPreference(toggle(context, Settings.DOWNLOAD_VIDEOS, L10n.t("Download feed videos"),
                        L10n.t("Adds Download to the menu of a post in your feed with a video. Uses the quality below. "
                                + "Off or paused, Instagram's own menu returns.")));
                downloads.addPreference(toggle(context, Settings.DOWNLOAD_FEED_COVER, L10n.t("Download video covers"),
                        L10n.t("Adds Download cover to the menu of a feed post with a video, and of a carousel showing one. "
                                + "It saves the still picture shown before the video plays, at its largest size.")));
                downloads.addPreference(toggle(context, Settings.DOWNLOAD_PHOTOS, L10n.t("Download feed photos"),
                        L10n.t("The same Download on a photo post, and on a carousel showing a photo. Saves the largest "
                                + "size Instagram has.")));
                // The photo's original is listed only for a larger reported screen, which Full resolution photos' patch writes (#500).
                if (build.contains(PatchFamily.FULL_RESOLUTION)) {
                    downloads.addPreference(toggle(context, Settings.SAVE_PHOTOS_AT_FULL_SIZE, L10n.t("Save photos at full size"),
                            L10n.t("Download feed photos saves a photo at the size it was posted, not the 1080 pixel copy "
                                    + "Instagram shows. Grid pictures load larger too, which uses more data. "
                                    + "Restart Instagram to see the change.")));
                }
                downloads.addPreference(toggle(context, Settings.MUSIC_PHOTOS_AS_PHOTOS, L10n.t("Save photos with music as photos"),
                        L10n.t("Download on a photo post with a song saves the photo right away, without asking photo or "
                                + "video. Press and hold the Download icon beside a reel to still get the choice.")));
                downloads.addPreference(toggle(context, Settings.POST_DETAILS, L10n.t("Details in a post's menu"),
                        L10n.t("Adds Details to a feed post's or reel's menu. It shows when it went up, who posted it, "
                                + "its media ID and the size Download saves, with buttons to copy the file link, "
                                + "username and caption, open the photo or video in another app, and read its text "
                                + "with Google Lens. A story's menu gets Copy username.")));
                downloads.addPreference(toggle(context, Settings.POST_MENU_BLOCK, L10n.t("Block in a post's menu"),
                        L10n.t("Adds Block to the menu of someone else's feed post. It opens Instagram's own block "
                                + "sheet, so nothing happens until you confirm there.")));
                downloads.addPreference(toggle(context, Settings.POST_MENU_SPEED, L10n.t("Speed in a post's menu"),
                        L10n.t("Adds Playback speed to a feed video's menu. Pick a speed from 0.5x to 3x for the "
                                + "video that's playing.")));
                downloads.addPreference(toggle(context, Settings.POST_MENU_COPY_TEXT, L10n.t("Copy text in a post's menu"),
                        L10n.t("Adds Copy text to the three-dot menu of posts and reels. It copies the words Instagram "
                                + "found in the picture, and when it found none, Google Lens opens so you can copy them there.")));
                downloads.addPreference(toggle(context, Settings.DOWNLOAD_CHOOSE_PAGES, L10n.t("Choose carousel pages"),
                        L10n.t("Adds Choose pages to a carousel's menu, after Save all, and to the download icon. "
                                + "Tick the pages you want and only those save, in order.")));
                downloads.addPreference(toggle(context, Settings.FEED_DOWNLOAD_BUTTON, L10n.t("Download button on feed posts"),
                        L10n.t("Puts a download icon in the row under a post, left of Save, so one tap saves it without "
                                + "opening the menu. On a carousel it asks for this page or all of them. "
                                + "Needs Download feed videos or photos.")));
                downloads.addPreference(toggle(context, Settings.FEED_DOWNLOAD_ALL_PAGES, L10n.t("Save every page without asking"),
                        L10n.t("On a carousel, the download icon saves all of its pages at once instead of asking. "
                                + "A photo with music saves as a photo.")));
                if (build.contains(PatchFamily.REEL_DOWNLOAD)) {
                    downloads.addPreference(reelDownloadButtonRow(context));
                    downloads.addPreference(reelDownloadAsksRow(context));
                }
                downloads.addPreference(toggle(context, Settings.HOLD_TO_DOWNLOAD, L10n.t("Hold to download"),
                        L10n.t("Hold two fingers still on a feed post's picture or video, or on a reel, and it saves what's "
                                + "under them, the same as Download in the menu. Fingers below can make it three. "
                                + "Instagram's one-finger long press stays as "
                                + "it was. Needs Download feed videos or photos, and Download on reels for reels.")));
                downloads.addPreference(holdFingersRow(context));
                downloads.addPreference(holdTimeRow(context));
            }
            if (build.contains(PatchFamily.REEL_DOWNLOAD) && !build.contains(PatchFamily.VIDEO_DOWNLOAD)) {
                downloads.addPreference(reelDownloadButtonRow(context));
                downloads.addPreference(reelDownloadAsksRow(context));
            }
            if (build.contains(PatchFamily.PROFILE_PICTURE)) {
                downloads.addPreference(toggle(context, Settings.SAVE_PROFILE_PICTURES, L10n.t("Save profile picture"),
                        L10n.t("Adds Save profile picture to the menu on someone's profile. Saves their picture at the "
                                + "largest size Instagram has.")));
                downloads.addPreference(toggle(context, Settings.VIEW_PROFILE_PICTURES, L10n.t("View profile picture"),
                        L10n.t("Adds View profile picture to the menu on someone's profile. Opens their picture full "
                                + "screen at the largest size Instagram has, with pinch zoom and a Save button.")));
                downloads.addPreference(toggle(context, Settings.COPY_PROFILE_TEXT, L10n.t("Copy username and bio"),
                        L10n.t("Adds Copy username, Copy full name and Copy bio to the menu on someone's profile. "
                                + "Each copies the text exactly as the account has it.")));
                downloads.addPreference(toggle(context, Settings.PROFILE_EXTRAS_BUTTON, L10n.t("Profile extras button"),
                        L10n.t("Puts a button next to the three dots on profiles that opens HushGram's profile actions. "
                                + "Needs Save profile picture, View profile picture or Copy username and bio on. "
                                + "The rows in the three-dot menu stay too.")));
            }
            if (build.contains(PatchFamily.VOICE_MESSAGE)) {
                downloads.addPreference(toggle(context, Settings.DOWNLOAD_VOICE_MESSAGES, L10n.t("Download voice messages"),
                        L10n.t("Adds Save to the menu you get by holding a voice message in a chat. Saves the recording "
                                + "as an audio file. One sent to be played once never gets it.")));
            }
            if (build.contains(PatchFamily.DM_MEDIA)) {
                downloads.addPreference(toggle(context, Settings.SAVE_DM_MEDIA, L10n.t("Save chat photos and videos"),
                        L10n.t("Adds Save to the menu you get by holding a photo or video in a chat. One sent to be "
                                + "viewed once or replayed never gets it, even with Keep in chat on.")));
            }
            if (build.contains(PatchFamily.REEL_DOWNLOAD) || build.contains(PatchFamily.VIDEO_DOWNLOAD)) {
                downloads.addPreference(toggle(context, Settings.OPEN_IN_PLAYER, L10n.t("Open in another player"),
                        L10n.t("Adds a row next to Download on a reel and a feed video that plays it in an app you "
                                + "pick, such as VLC. The player streams it from Instagram's servers.")));
            }
            downloads.addPreference(toggle(context, Settings.SEND_DOWNLOADS_TO_APP, L10n.t("Send downloads to another app"),
                    L10n.t("Download on a reel, a feed post or a story opens the share sheet with its link, for a "
                            + "downloader app such as Seal. Save all and the other save rows still save here.")));
            // Every save reads it, whichever download patch started it, so it's here above the
            // quality it keeps within.
            downloads.addPreference(toggle(context, Settings.DOWNLOAD_COMPATIBLE, L10n.t("Save videos other apps can open"),
                    L10n.t("For WhatsApp, video editors such as CapCut and InShot, or a gallery or player that plays saves "
                            + "without sound. May lower quality.")));
            downloads.addPreference(toggle(context, Settings.DOWNLOAD_CONVERT, L10n.t("Convert to keep the full size"),
                    L10n.t("Saves videos other apps can open, at full size. A video Instagram only has as VP9 or AV1 "
                            + "is converted to H.264 on your phone instead of saved smaller. Slower, and videos over "
                            + "3 minutes stay smaller. So does HDR your phone can't convert.")));
            downloads.addPreference(toggle(context, Settings.DOWNLOAD_NO_AV1, L10n.t("Never save AV1 video"),
                    L10n.t("For phones that play AV1 badly. A video Instagram has at full size only as AV1 is saved "
                            + "as VP9 when it has one, or at its largest H.264 size. Convert to keep the full size "
                            + "then converts only VP9.")));
            if (build.contains(PatchFamily.VP9_VIDEO)) {
                downloads.addPreference(toggle(context, Settings.ASK_FOR_VP9, L10n.t("Ask for VP9 instead of AV1"),
                        L10n.t("Tells Instagram your phone has no AV1 decoder, which takes a restart. A public post or "
                                + "reel is saved from Instagram's website when that copy is VP9 where the app has AV1, "
                                + "or sharper or smoother, up to 1440p at 60 fps. Stories can still be AV1, and Convert "
                                + "to keep the full size turns those into H.264.")));
            }
            downloads.addPreference(toggle(context, Settings.DOWNLOAD_NO_HDR, L10n.t("Never save HDR video"),
                    L10n.t("For apps that show HDR with a yellow or green cast, such as Messenger. A video Instagram "
                            + "has at full size only in HDR is saved at its largest standard size instead.")));
            downloads.addPreference(toggle(context, Settings.DOWNLOAD_ORIGINAL_SOUND, L10n.t("Keep the original sound"),
                    L10n.t("Saves take a video's sound at its highest bitrate, often xHE-AAC, instead of AAC. Some "
                            + "players and galleries can't play xHE-AAC. Save videos other apps can open still "
                            + "keeps AAC.")));
            downloads.addPreference(toggle(context, Settings.SAVE_VIDEOS_AS_MKV, L10n.t("Save videos as MKV"),
                    L10n.t("Saves videos as .mkv files instead of .mp4, for galleries that show no thumbnail for VP9 "
                            + "or AV1 videos. Nothing is re-encoded. A video Instagram sends as one file stays .mp4.")));
            downloads.addPreference(qualityRow(context));
            downloads.addPreference(folderRow(context));
            // Under the folder it changes: galleries show Movies and Pictures as two albums of one name.
            downloads.addPreference(toggle(context, Settings.SAVE_ONE_ALBUM, L10n.t("One album for photos and videos"),
                    L10n.t("Saves videos to Pictures with your photos, so your gallery shows one album for both. "
                            + "Off, videos go to Movies.")));
            downloads.addPreference(fileNameRow(context));
            // Under the save folder's two rows, for the photos and GIFs Save comment photo saves (#959).
            if (build.contains(PatchFamily.COMMENT_PHOTO)) {
                downloads.addPreference(commentFolderRow(context));
                downloads.addPreference(page.commentTreeRow(context));
                downloads.addPreference(page.commentsWithSavesRow(context));
            }
            // Next to them, a folder for each kind of save from a chat (#1264).
            if (build.contains(PatchFamily.DM_MEDIA)) {
                for (StringSetting place : new StringSetting[] { Settings.CHAT_PHOTO_SAVE_TREE, Settings.CHAT_VIDEO_SAVE_TREE }) {
                    downloads.addPreference(page.chatTreeRow(context, place));
                    downloads.addPreference(page.chatBackRow(context, place));
                }
            }
            if (build.contains(PatchFamily.VOICE_MESSAGE)) {
                downloads.addPreference(page.chatTreeRow(context, Settings.CHAT_VOICE_SAVE_TREE));
                downloads.addPreference(page.chatBackRow(context, Settings.CHAT_VOICE_SAVE_TREE));
            }
            downloads.addPreference(toggle(context, Settings.SAVE_FOLDER_PER_ACCOUNT, L10n.t("Folder per account"),
                    L10n.t("Each save goes into a folder named for the account that posted it, inside the save folder. "
                            + "A save that doesn't know who posted stays in the save folder.")));
            downloads.addPreference(toggle(context, Settings.SAVE_NAME_BY_POST, L10n.t("Name saves by account and post time"),
                    L10n.t("Names each photo and video for the account that posted it and when, like "
                            + "username_20261005_143012, so an account's saves sort by date. A carousel page gets its "
                            + "number on the end. Takes the place of the video file name. A save that doesn't know who "
                            + "posted or when keeps its usual name.")));
            downloads.addPreference(toggle(context, Settings.SAVE_POST_DATE, L10n.t("Date saves by when they were posted"),
                    L10n.t("Gives each saved photo and video the time its post went up, so your gallery sorts saves by "
                            + "the post instead of the day you saved them. A save that doesn't know when it was posted "
                            + "keeps the time it was saved.")));
            downloads.addPreference(toggle(context, Settings.SAVE_PHOTO_METADATA,
                    L10n.t("Add the source to saved photos and videos"),
                    L10n.t("Writes the account that posted, the post date and a link to the post into a saved photo "
                            + "or video, in the EXIF or MP4 tags a gallery or exiftool reads. JPEG photos and MP4 "
                            + "videos only, and only what the save knows. The picture and the sound are unchanged.")));
            downloads.addPreference(toggle(context, Settings.SAVE_PHOTO_SCRUB,
                    L10n.t("Remove hidden data from saved photos"),
                    L10n.t("Takes Meta's FBMD tracking tag out of each photo you save, along with any camera, place "
                            + "and time details. The picture and its colors stay the same. With Add the source to saved "
                            + "photos and videos on, the source still goes in afterward. JPEG photos only.")));
            // Only the saves of a post, a reel or a story know the media's id, which the list keeps.
            if (build.contains(PatchFamily.REEL_DOWNLOAD) || build.contains(PatchFamily.STORY_DOWNLOAD)
                    || build.contains(PatchFamily.VIDEO_DOWNLOAD)) {
                downloads.addPreference(toggle(context, Settings.DOWNLOAD_SKIP_SAVED, L10n.t("Skip what's already saved"),
                        L10n.t("Remembers what you save while it's on, so a post, carousel page, reel or story isn't "
                                + "saved twice. Save all skips the pages you already have. Download again within "
                                + "30 seconds to save another copy. A file you deleted or moved saves again.")));
                // The reel's icon, the story's button, the feed post's Download icon (#792) and the tiles
                // of a profile's posts grid (#1097) take the dot.
                downloads.addPreference(toggle(context, Settings.DOWNLOAD_SAVED_MARK, L10n.t("Mark what you've saved"),
                        L10n.t("Puts a small green dot on the Download icon beside a reel or under a post, on a "
                                + "story's Download button, and on a post in a profile's grid, when you saved it "
                                + "before. Needs Skip what's already saved, which keeps the list.")));
                Row clearHistory = new Row(context);
                clearHistory.setKey(CLEAR_DOWNLOAD_HISTORY);
                clearHistory.setPersistent(false);
                clearHistory.actsAtOnce = true;
                clearHistory.setTitle(L10n.t("Clear download history"));
                clearHistory.setSummary(L10n.t("Forgets everything Skip what's already saved remembers, for all your "
                        + "accounts. Your saved files stay."));
                clearHistory.setOnPreferenceClickListener(p -> {
                    clearDownloadHistory(p);
                    return true;
                });
                downloads.addPreference(mark(clearHistory, SettingsIcons.DELETE));
                // These three carry every Download icon HushGram adds: the post's, the reel's and
                // the song page's, and the story's (#792).
                downloads.addPreference(toggle(context, Settings.DOWNLOAD_BUTTON_TICK,
                        L10n.t("Vibrate when you tap Download"),
                        L10n.t("A short tick when you tap one of HushGram's Download icons, beside a post or a reel, "
                                + "on a story or on a song's page. Your phone's touch feedback setting still decides "
                                + "whether you feel it.")));
                // The post's, the reel's and the story's Download icons know their media (#792).
                downloads.addPreference(toggle(context, Settings.DOWNLOAD_PROGRESS_RING,
                        L10n.t("Show progress on the Download icon"),
                        L10n.t("A green ring around the Download icon beside a post or a reel, or on a story, fills "
                                + "as its save runs. It goes when the save ends.")));
            }
            // Every save reads it, whichever patch started it (#1259).
            downloads.addPreference(toggle(context, Settings.DOWNLOAD_QUIET, L10n.t("Save quietly"),
                    L10n.t("No message when a save starts or when it's saved. One that fails, comes out in lower "
                            + "quality or was saved before still says so, and its notification still shows while "
                            + "it runs.")));
            // Every save lately and how it ended, with a retry for the failed ones (#1116).
            Row log = new Row(context);
            log.setKey(DOWNLOAD_LOG_ROW);
            log.setPersistent(false);
            log.setTitle(L10n.t("Download log"));
            log.setSummary(L10n.t("Your recent saves, with the account, how each one ended and when. A failed one "
                    + "can be tried again from there."));
            log.setOnPreferenceClickListener(p -> {
                DownloadLogPage.open(p.getContext(), p);
                return true;
            });
            downloads.addPreference(mark(log, SettingsIcons.DOWNLOADS));
            // Where every save goes, last, since the rows above it keep their places.
            downloads.addPreference(page.saveTreeRow(context));
            downloads.addPreference(page.galleryFoldersRow(context));
        }
    }
}
