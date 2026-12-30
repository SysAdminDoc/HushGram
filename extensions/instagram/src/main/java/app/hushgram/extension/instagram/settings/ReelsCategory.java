/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.blockedWordsRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.blockedWordsSummary;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.keptLanguagesRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.commentsPerThousandRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.likesPerThousandRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.longestReelRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.maxCommentsRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.maxLikesRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.maxSavesRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.maxSharesRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.maxViewsRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.minCommentsRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.minSavesRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.minSharesRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.minLikesRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.minViewsRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.oldestReelRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.onFlip;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.shortestReelRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.burnInGuardRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.burnInWaitRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.category;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.hiddenBarsRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.likeAnimationRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.reelCapBreakRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.reelCapCountRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.reelRowLowerRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.reelSeekGapRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.reelSkipLengthRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.reelTabBarGapRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.scrollBreakDailyRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.scrollBreakLengthRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.scrollBreakRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.toggle;

import android.content.Context;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.instagram.feed.HideCaptions;
import app.hushgram.extension.instagram.reels.ReelPinchReport;
import app.hushgram.extension.shared.L10n;

/** Builds the Reels category of HushGram settings. */
final class ReelsCategory {
    private ReelsCategory() { }

    /** What Fill the screen does, which its row shows again once Show the whole reel goes off (#755). */
    static String fillSummary() {
        return L10n.t("Reels that are nearly the screen's shape fill it, cut a little at the sides, instead of "
                + "showing black bars above and below. Square and wide videos still fit.");
    }

    /**
     * A pinch row's [summary], with a line under it when this account's reels viewer doesn't hand its
     * pinch to the listener the patch found (#1234).
     */
    static String pinchNoted(String summary) {
        String note = ReelPinchReport.rowNote();
        return note == null ? summary : summary + "\n" + note;
    }

    static void add(HushgramPreferenceFragment page, PreferenceScreen screen, Context context, Set<PatchFamily> build) {
        List<Preference> reels = new ArrayList<>();
        if (build.contains(PatchFamily.FEED_REELS)) {
            reels.add(toggle(context, Settings.HIDE_FEED_REELS, L10n.t("Hide Reels in the feed"),
                    L10n.t("The rows of suggested reels between posts in your home feed. A reel someone you "
                            + "follow posts stays.")));
        }
        if (build.contains(PatchFamily.REELS_SUGGESTIONS)) {
            reels.add(toggle(context, Settings.HIDE_REELS_SUGGESTIONS, L10n.t("Hide suggested accounts"),
                    L10n.t("The cards of people and creators to follow that Instagram puts between reels. "
                            + "Every reel still plays.")));
            reels.add(toggle(context, Settings.HIDE_REELS_STORIES, L10n.t("Hide stories in Reels"),
                    L10n.t("The Catch up with friends pages of stories that Instagram puts between reels. "
                            + "Stories stay at the top of Home.")));
            reels.add(toggle(context, Settings.HIDE_REELS_THREADS, L10n.t("Hide Threads posts"),
                    L10n.t("The cards that Instagram puts between reels to get you onto Threads.")));
        }
        if (build.contains(PatchFamily.PAID_PARTNERSHIP_REELS)) {
            reels.add(toggle(context, Settings.HIDE_PAID_PARTNERSHIP_REELS, L10n.t("Hide paid partnership Reels"),
                    L10n.t("Leaves out reels with a Paid partnership label, and reels Instagram marks as boosted. "
                            + "Ads have their own switch.")));
        }
        if (build.contains(PatchFamily.LIVE_REELS)) {
            reels.add(toggle(context, Settings.HIDE_LIVE_REELS, L10n.t("Hide lives in Reels"),
                    L10n.t("Leaves out the live broadcasts Instagram puts between reels in the Reels tab and when "
                            + "you swipe through reels from Explore.")));
        }
        if (build.contains(PatchFamily.AI_LABELED_REELS)) {
            reels.add(toggle(context, Settings.HIDE_AI_LABELED_REELS, L10n.t("Hide AI-labeled reels"),
                    L10n.t("Leaves out reels that carry Instagram's own AI label. A reel without that label stays, "
                            + "even if AI made it.")));
            reels.add(toggle(context, Settings.HIDE_AI_LABELED_POSTS, L10n.t("Hide AI-labeled posts on Home"),
                    L10n.t("Also leaves out posts with that label on Home and in Explore, and stories that carry it.")));
        }
        if (build.contains(PatchFamily.FEED_HEADER_LINE)) {
            reels.add(toggle(context, Settings.HIDE_AI_HEADER_LABELS, L10n.t("Hide AI labels under names"),
                    L10n.t("Takes AI info, the AI-generated profile label, Translated with AI and Meta AI credits off "
                            + "the line under the name on reels and posts, and the Translate with AI offer off captions. "
                            + "The song and the place stay.")));
        }
        if (build.contains(PatchFamily.CAPTION_WORD_REELS)) {
            reels.add(toggle(context, Settings.HIDE_CAPTION_WORD_REELS, L10n.t("Hide reels by caption words"),
                    L10n.t("Leaves out reels in the Reels tab whose caption holds a word or phrase from the list below. "
                            + "A reel you open yourself still plays.")));
            HushgramPreferenceFragment.WordsRow words = blockedWordsRow(context);
            reels.add(words);
            Preference patterns = toggle(context, Settings.CAPTION_WORDS_AS_PATTERNS,
                    L10n.t("Blocked words as regular expressions"),
                    L10n.t("Reads each entry in Blocked words as a regular expression, whatever the case. One that "
                            + "isn't valid, or could take too long to check, is matched as plain words, and Blocked "
                            + "words says which."));
            // Blocked words names the entries matched as plain words only while this is on.
            patterns.setOnPreferenceChangeListener((row, value) -> {
                words.setSummary(blockedWordsSummary(words.getText(), Boolean.TRUE.equals(value)));
                return true;
            });
            reels.add(patterns);
            if (PatchFamily.feedTypesInBuild()) {
                reels.add(toggle(context, Settings.HIDE_CAPTION_WORD_HOME, L10n.t("Also on Home"),
                        L10n.t("Leaves out posts on Home whose caption holds a word or phrase from the list too. "
                                + "Pull down on Home to refresh after changing it.")));
            }
            reels.add(toggle(context, Settings.HIDE_CAPTION_WORD_COMMENTS, L10n.t("Also in comments"),
                    L10n.t("Hides comments that hold a word or phrase from the list too, and comments by an account "
                            + "the list names with @. A hidden comment's replies go with it.")));
            reels.add(toggle(context, Settings.HIDE_CAPTION_WORD_SEARCH, L10n.t("Also in search"),
                    L10n.t("Takes rows of the Explore grid and of search results out when a post in them holds a "
                            + "word or phrase from the list, or comes from an account the list names with @.")));
            reels.add(toggle(context, Settings.HIDE_OTHER_LANGUAGE_REELS, L10n.t("Hide reels in other languages"),
                    L10n.t("Leaves out reels in the Reels tab whose caption is in a language you didn't list below. "
                            + "A caption too short to tell, or a reel you open yourself, still shows.")));
            reels.add(keptLanguagesRow(context));
            if (PatchFamily.feedTypesInBuild()) {
                reels.add(toggle(context, Settings.HIDE_OTHER_LANGUAGE_HOME, L10n.t("Also on Home"),
                        L10n.t("Leaves out posts on Home whose caption is in another language too. "
                                + "Pull down on Home to refresh after changing it.")));
            }
        }
        if (build.contains(PatchFamily.LOW_VIEW_REELS)) {
            reels.add(toggle(context, Settings.HIDE_LOW_VIEW_REELS, L10n.t("Hide reels with few views"),
                    L10n.t("Leaves out reels in the Reels tab outside the numbers below. Reels from accounts you "
                            + "follow, reels sent to you and reels that don't show a number still play.")));
            reels.add(minViewsRow(context));
            reels.add(maxViewsRow(context));
            reels.add(minLikesRow(context));
            reels.add(maxLikesRow(context));
            reels.add(likesPerThousandRow(context));
            reels.add(minCommentsRow(context));
            reels.add(maxCommentsRow(context));
            reels.add(commentsPerThousandRow(context));
            reels.add(minSharesRow(context));
            reels.add(maxSharesRow(context));
            reels.add(minSavesRow(context));
            reels.add(maxSavesRow(context));
            reels.add(shortestReelRow(context));
            reels.add(longestReelRow(context));
            reels.add(oldestReelRow(context));
            reels.add(toggle(context, Settings.REELS_NEWEST_FIRST, L10n.t("Newest first"),
                    L10n.t("Puts each page of reels in the order they were posted, newest on top.")));
            if (PatchFamily.feedTypesInBuild()) {
                reels.add(toggle(context, Settings.HIDE_LOW_VIEW_HOME, L10n.t("Also on Home"),
                        L10n.t("Leaves out suggested posts on Home outside the same numbers too. "
                                + "Pull down on Home to refresh after changing it.")));
            }
        }
        if (build.contains(PatchFamily.SEEN_REELS)) {
            reels.add(toggle(context, Settings.HIDE_SEEN_REELS, L10n.t("Hide reels you've seen"),
                    L10n.t("Leaves reels you've already watched out of the Reels tab when Instagram shows them again. "
                            + "Reels you open from a profile or a chat still play. The last 3000 are kept on this phone.")));
        }
        if (build.contains(PatchFamily.HIDE_CAPTIONS)) {
            // Rides on Hide captions' patch, which already asks before a reel's caption is drawn (#893).
            reels.add(onFlip(toggle(context, Settings.HIDE_REEL_CAPTIONS, L10n.t("Hide captions on reels"),
                    L10n.t("Takes the caption off reels and leaves the caption on posts in your feed.")),
                    HideCaptions::switchChanged));
            if (PatchFamily.reelCaptionInCommentsInBuild()) {
                reels.add(toggle(context, Settings.REEL_CAPTION_IN_COMMENTS, L10n.t("Caption at the top of reel comments"),
                        L10n.t("A reel's comments open with its caption at the top, the way a post's comments do.")));
            }
        }
        if (build.contains(PatchFamily.EXPAND_CAPTIONS)) {
            reels.add(toggle(context, Settings.EXPAND_REEL_CAPTIONS, L10n.t("Expand captions on reels"),
                    L10n.t("Reels show their whole caption, with no \"more\" to tap. A long caption covers more of the video.")));
            reels.add(HushgramPreferenceFragment.reelCaptionLinesRow(context));
            reels.add(toggle(context, Settings.HIDE_REEL_HASHTAGS, L10n.t("Hide hashtags in captions"),
                    L10n.t("Takes the #tags out of captions on reels. Mentions and links stay, and copying or sharing "
                            + "a reel gives its whole caption.")));
            // The reel caption tap the patch can go in without (discussion #1168).
            if (PatchFamily.reelCaptionInPlaceInBuild()) {
                reels.add(toggle(context, Settings.REEL_CAPTION_IN_PLACE, L10n.t("Open captions on the reel"),
                        L10n.t("Tapping \"more\" or the caption on a reel shows the whole caption right there instead of "
                                + "opening the comments. The comment button still opens them.")));
            }
        }
        if (build.contains(PatchFamily.FEED_HEADER_LINE)) {
            reels.add(toggle(context, Settings.HIDE_REEL_HEADER_LINE, L10n.t("Hide the line under names on reels"),
                    L10n.t("Takes the song, the place and the other labels off the line under the name on reels. "
                            + "Sponsored and Paid partnership stay. Reels already on screen change when they load again.")));
            reels.add(page.headerLineRow(context, true));
        }
        if (build.contains(PatchFamily.FEED_SUGGESTIONS)) {
            reels.add(toggle(context, Settings.HIDE_REEL_INTEREST, L10n.t("Hide Not interested and Interested"),
                    L10n.t("Hides the Not interested and Interested buttons at the bottom of a reel. Nothing is "
                            + "answered for you.")));
        }
        if (build.contains(PatchFamily.REEL_DECLUTTER)) {
            reels.add(toggle(context, Settings.HIDE_REEL_FOLLOW_BUTTON, L10n.t("Hide the Follow button"),
                    L10n.t("The Follow and Subscribe buttons beside a reel's author. Their profile still has them.")));
            reels.add(toggle(context, Settings.HIDE_REEL_AUTHOR_PHOTO, L10n.t("Hide the author's photo on reels"),
                    L10n.t("The name and the lines under it move into its place, and tapping the name still opens the "
                            + "profile. With the time and how long ago both shown, they share one line.")));
            reels.add(toggle(context, Settings.HIDE_REEL_CHIPS, L10n.t("Hide promotion buttons on reels"),
                    L10n.t("Hides the buttons that push Edits, templates, Meta AI and Ray-Ban Meta glasses. Live "
                            + "badges and state-controlled media labels stay.")));
            reels.add(toggle(context, Settings.HIDE_REEL_SEARCH_PILL, L10n.t("Hide suggested searches on reels"),
                    L10n.t("The search terms Instagram suggests near a reel's author.")));
            reels.add(toggle(context, Settings.HIDE_REEL_PRODUCT_PILLS, L10n.t("Hide shopping buttons on reels"),
                    L10n.t("The product tag and shopping buttons near a reel's author.")));
            reels.add(toggle(context, Settings.HIDE_REEL_POLL_PILLS, L10n.t("Hide poll prompts on reels"),
                    L10n.t("The poll and vote prompts near a reel's author.")));
            reels.add(toggle(context, Settings.HIDE_REEL_SOCIAL_FOOTER, L10n.t("Hide friends' activity and comment previews"),
                    L10n.t("The bubbles of friends who liked or commented, the Followed by and Liked by lines with "
                            + "their faces, the comment shown under a reel and the row of friends who saw it. Comments "
                            + "are still a tap away.")));
            reels.add(toggle(context, Settings.HIDE_REEL_COMMENT_BAR, L10n.t("Hide the comment bar on reposted reels"),
                    L10n.t("Hides the Add a comment bar under a reel you open from a profile's reposts. The comment "
                            + "button still opens the comments.")));
            reels.add(toggle(context, Settings.HIDE_REEL_COMMENT_BAR_EVERYWHERE, L10n.t("Hide the comment bar on all reels"),
                    L10n.t("Hides the Add a comment bar under every reel, including the ones in the Reels tab. The "
                            + "comment button still opens the comments.")));
            reels.add(toggle(context, Settings.KEEP_REEL_COMMENT_BAR_SPACE, L10n.t("Keep the comment bar's space"),
                    L10n.t("Leaves an empty black band where a hidden comment bar was on reels outside the Reels tab, "
                            + "like the ones you open from Explore or a profile, so the reel, its buttons and the seek "
                            + "bar don't move down.")));
            reels.add(toggle(context, Settings.HIDE_REEL_REPLY_BAR, L10n.t("Hide the reply bar on reels from chats"),
                    L10n.t("Hides the Reply to box under a reel you open from a chat, with its reactions and plus button. "
                            + "The chat's own message box stays.")));
            reels.add(toggle(context, Settings.HIDE_REELS_TOP_BAR, L10n.t("Hide the top bar on the Reels tab"),
                    L10n.t("Takes away the row at the top of the Reels tab, with the Reels title, the camera button and "
                            + "anything else Instagram puts there. Reels you open from a profile, a post or a chat keep "
                            + "theirs. The camera still opens from Home.")));
            reels.add(toggle(context, Settings.HIDE_OTHER_REELS_TOP_BAR, L10n.t("Hide the top bar on other reels"),
                    L10n.t("Takes the back arrow and the title off the top of reels you open from Explore, a profile, "
                            + "a post, Saved or a chat. Your phone's back button or gesture still goes back.")));
            reels.add(toggle(context, Settings.HIDE_REELS_CREATE_BUTTON, L10n.t("Hide the Create button on reels"),
                    L10n.t("Takes the plus button that opens the camera off the top of reels, on the Reels tab and "
                            + "everywhere else, and closes up the gap. The rest of the bar stays.")));
            reels.add(toggle(context, Settings.HIDE_SAVED_REELS_CREATE_BUTTON, L10n.t("Hide the Create button on saved reels"),
                    L10n.t("Takes the plus button off the top of reels you open from Saved or a collection and "
                            + "closes up the gap. The Reels tab and other reels keep theirs.")));
            reels.add(toggle(context, Settings.HIDE_REELS_YOUR_ALGORITHM, L10n.t("Hide Your algorithm on reels"),
                    L10n.t("Takes the Your algorithm button off the top of the Reels tab and closes up the gap. The "
                            + "rest of the bar stays.")));
            reels.add(toggle(context, Settings.HIDE_REELS_FRIENDS_TAB, L10n.t("Hide the Friends tab on Reels"),
                    L10n.t("Takes the Friends tab, with reels the people you follow shared, off the top of the Reels "
                            + "tab. Reels stays where it is.")));
            reels.add(toggle(context, Settings.SHOW_REELS_FRIENDS_TAB, L10n.t("Show the Friends tab on Reels"),
                    L10n.t("Adds the Friends tab to the top of the Reels tab if your account never got it. What's in "
                            + "it still comes from Instagram, so it can be empty. Hide the Friends tab wins.")));
            reels.add(toggle(context, Settings.PICK_FRIENDS_TAB, L10n.t("Hold the Friends tab to pick friends"),
                    L10n.t("Hold the Friends tab on Reels and pick from the friends it has shown you. It then keeps "
                            + "only reels they liked or shared.")));
            reels.add(toggle(context, Settings.REELS_START_ON_FOLLOWING, L10n.t("Start Reels on Following"),
                    L10n.t("The Reels tab opens on Following, the way Instagram does when it remembers you picked "
                            + "it. Pick Following there once first. You can still switch back at the top.")));
            reels.add(toggle(context, Settings.HIDE_REEL_LIKE_BUTTON, L10n.t("Hide the Like button on reels"),
                    L10n.t("Takes the heart out of the column of buttons beside a reel, and the like count under it. "
                            + "Double tap still likes a reel.")));
            reels.add(toggle(context, Settings.HIDE_REEL_COMMENT_BUTTON, L10n.t("Hide the Comment button on reels"),
                    L10n.t("Takes the Comment button out of the column of buttons beside a reel, and the count under "
                            + "it. The comment bar under a reel has its own switch.")));
            reels.add(toggle(context, Settings.HIDE_REEL_SAVE_BUTTON, L10n.t("Hide the Save button on reels"),
                    L10n.t("Takes the Save button out of the column of buttons beside a reel, and the count under it. "
                            + "Posts in your feed keep theirs.")));
            reels.add(toggle(context, Settings.HIDE_REEL_MORE_BUTTON, L10n.t("Hide the More button on reels"),
                    L10n.t("Takes the three dots, and the menu they open, off the bottom of the column of buttons "
                            + "beside a reel. Repost and Share have their own switches under Sharing.")));
            reels.add(toggle(context, Settings.HIDE_REEL_LIKE_COUNT, L10n.t("Hide like counts on reels"),
                    L10n.t("Takes away the number under the heart beside a reel. The heart stays.")));
            reels.add(toggle(context, Settings.HIDE_REEL_COMMENT_COUNT, L10n.t("Hide comment counts on reels"),
                    L10n.t("Takes away the number under the Comment button beside a reel. The button stays.")));
            reels.add(toggle(context, Settings.HIDE_REEL_REPOST_COUNT, L10n.t("Hide repost counts on reels"),
                    L10n.t("Takes away the number under the Repost button beside a reel. The button stays.")));
            reels.add(toggle(context, Settings.HIDE_REEL_SHARE_COUNT, L10n.t("Hide share counts on reels"),
                    L10n.t("Takes away the number under the Share button beside a reel. The button stays.")));
            reels.add(toggle(context, Settings.HIDE_REEL_SAVE_COUNT, L10n.t("Hide save counts on reels"),
                    L10n.t("Takes away the number under the Save button beside a reel. The button stays.")));
            reels.add(toggle(context, Settings.SHOW_REEL_VIEW_COUNT, L10n.t("Show view counts on reels"),
                    L10n.t("Shows how many times a reel was played, under its comment count. Instagram sends that "
                            + "number with only some reels, so the rest show none.")));
            reels.add(toggle(context, Settings.HIDE_REEL_PAUSE_ICON, L10n.t("Hide the pause icon on reels"),
                    L10n.t("A paused reel shows just its frame, without the big pause icon and the sound button over "
                            + "it. Tap the reel to play it again.")));
            reels.add(toggle(context, Settings.REEL_BUTTONS_IN_A_ROW, L10n.t("Reel buttons in a row"),
                    L10n.t("Moves the column of buttons beside a reel into a row next to the author's name, so they're "
                            + "off the video. They still fade in clear mode and with Burn-in guard.")));
            reels.add(reelRowLowerRow(context));
            reels.add(toggle(context, Settings.REEL_NAME_SHADOW, L10n.t("Shadow behind the reel's name"),
                    L10n.t("Puts a soft dark shadow round a reel's author name and the lines under it, so white text "
                            + "stays readable on a white reel.")));
            reels.add(burnInGuardRow(context));
            reels.add(burnInWaitRow(context));
            reels.add(toggle(context, Settings.BURN_IN_STAY_DIM, L10n.t("Stay dim when I tap"),
                    L10n.t("Once Burn-in guard fades the buttons, they stay faded on Reels whatever you tap or swipe, "
                            + "the next reel too. They still work. Leaving Reels brings them back.")));
            if (build.contains(PatchFamily.REEL_TAP_AND_VOLUME)) {
                reels.add(toggle(context, Settings.BURN_IN_LIGHT_WHEN_PAUSED, L10n.t("Light when paused"),
                        L10n.t("Pause a reel and Burn-in guard brings the buttons back to full brightness until you play "
                                + "it again or swipe on. The wait then starts over.")));
            }
            reels.add(toggle(context, Settings.BURN_IN_STORIES, L10n.t("Dim stories too"),
                    L10n.t("Burn-in guard also fades the top and bottom of a story while you watch without "
                            + "touching, the eye button too. Any tap brings them back.")));
            if (build.contains(PatchFamily.LIKE_ANIMATION)) {
                reels.add(toggle(context, Settings.BURN_IN_DIM_HEART, L10n.t("Dim the like animation too"),
                        L10n.t("While Burn-in guard has the buttons faded, a double tap's heart, or your picture in its "
                                + "place, plays just as faded instead of at full brightness.")));
            }
            reels.add(toggle(context, Settings.KEEP_REEL_CLEAR_MODE, L10n.t("Keep clear mode on"),
                    L10n.t("Turn on Instagram's clear mode on a reel and the next reels open in it too. Leave clear "
                            + "mode yourself and the next reels show their buttons again.")));
            reels.add(toggle(context, Settings.START_REEL_CLEAR_MODE, L10n.t("Start every reel in clear mode"),
                    L10n.t("Reels open in clear mode from the first one, with no tap. Leave it yourself and the next "
                            + "reels show their buttons again. Instagram blocks screenshots in clear mode unless Allow "
                            + "screenshots is on.")));
            reels.add(toggle(context, Settings.QUIET_REEL_CLEAR_MODE, L10n.t("Don't vibrate in clear mode"),
                    L10n.t("Stops the short buzz Instagram plays when a reel opens in clear mode. With Keep clear mode "
                            + "on, that's every swipe.")));
            reels.add(toggle(context, Settings.CLEAR_MODE_SEEK_BAR, L10n.t("Always show seek bar in clear mode"),
                    L10n.t("Keeps the seek bar on a reel in clear mode, and you can still drag it, while the other "
                            + "buttons stay hidden. Short reels get a bar too, in clear mode or not.")));
            reels.add(toggle(context, Settings.PINCH_CLEAR_MODE, L10n.t("Pinch for clear mode"),
                    pinchNoted(L10n.t("Pinch a reel with two fingers to turn clear mode on, and pinch again to leave it. "
                            + "While Pinch to zoom is on, two fingers zoom instead."))));
            reels.add(toggle(context, Settings.HIDE_CLEAR_MODE_EXIT_BUTTON, L10n.t("Hide the exit button in clear mode"),
                    L10n.t("Takes away the round button a reel shows in clear mode, so a pinch is how you leave it. "
                            + "The button stays while Pinch to zoom is on.")));
        }
        if (build.contains(PatchFamily.KEEP_REELS_TOP_BAR)) {
            reels.add(toggle(context, Settings.KEEP_REELS_TOP_BAR, L10n.t("Keep the Reels top bar"),
                    L10n.t("Keeps the Reels title, the Friends tab and the buttons beside them at the top while you "
                            + "swipe through reels, instead of sliding them away.")));
        }
        if (build.contains(PatchFamily.REEL_WATCH_HISTORY)) {
            reels.add(toggle(context, Settings.DONT_SEND_REEL_WATCH_HISTORY, L10n.t("Don't send reel watch history"),
                    L10n.t("Stops telling Instagram which reels you watched or how far you got. Instagram uses that "
                            + "to pick your Reels. Watched reels may come back.")));
        }
        if (build.contains(PatchFamily.REEL_DOWNLOAD)) {
            reels.add(toggle(context, Settings.DOWNLOAD_REELS, L10n.t("Download on reels"),
                    L10n.t("Adds Download to every reel's more menu, saved at your download quality. Off or paused, "
                            + "Instagram's own menu returns.")));
            reels.add(toggle(context, Settings.DOWNLOAD_REEL_COVER, L10n.t("Download cover"),
                    L10n.t("Adds Download cover under Download. It saves the still picture a reel shows before it "
                            + "plays, at its largest size.")));
            reels.add(toggle(context, Settings.DOWNLOAD_REEL_AUDIO, L10n.t("Download audio"),
                    L10n.t("Adds Download audio under Download. It saves the sound of the reel as an audio file.")));
            reels.add(toggle(context, Settings.DOWNLOAD_REEL_SONG, L10n.t("Download full song"),
                    L10n.t("Adds Download full song under Download on reels that use a song from Instagram's music, "
                            + "and a Download icon beside Save on a song's page. Both save the whole song as an audio "
                            + "file, not only the part the reel plays.")));
        }
        if (build.contains(PatchFamily.DOUBLE_TAP_LIKE)) {
            reels.add(toggle(context, Settings.TURN_OFF_DOUBLE_TAP_LIKE, L10n.t("Turn off double tap to like"),
                    L10n.t("A double tap on a post or reel no longer likes it or shows a heart. A single tap and "
                            + "the Like button work as before.")));
            reels.add(toggle(context, Settings.TURN_OFF_DOUBLE_TAP_LIKE_ON_POSTS, L10n.t("On posts"),
                    L10n.t("A double tap on a post doesn't like it. Turn this off to keep double tap to like on posts.")));
            reels.add(toggle(context, Settings.TURN_OFF_DOUBLE_TAP_LIKE_ON_REELS, L10n.t("On reels"),
                    L10n.t("A double tap on a reel doesn't like it. Turn this off to keep double tap to like on reels.")));
            reels.add(toggle(context, Settings.TURN_OFF_DOUBLE_TAP_LIKE_ON_COMMENTS, L10n.t("On comments"),
                    L10n.t("A double tap on a comment doesn't like it. Starts off, so comments keep double tap to like until you turn this on.")));
            reels.add(toggle(context, Settings.TURN_OFF_DOUBLE_TAP_LIKE_ON_MESSAGES, L10n.t("On messages"),
                    L10n.t("A double tap on a message in a chat doesn't react to it. Starts off. A long press still shows the reactions.")));
        }
        if (build.contains(PatchFamily.LIKE_ANIMATION)) {
            reels.add(toggle(context, Settings.CHANGE_LIKE_ANIMATION, L10n.t("Change the like animation"),
                    L10n.t("The heart that pops up when you double tap a post plays the animation you pick below. "
                            + "They're animations Instagram made for its Rings creators.")));
            reels.add(likeAnimationRow(context));
            reels.add(toggle(context, Settings.GROW_LIKE_HEART, L10n.t("Grow the heart"),
                    L10n.t("Double tap the same post again within a second and a half and the heart pops up bigger, "
                            + "up to nearly twice its size. A pause and it starts small again.")));
            reels.add(page.likePictureRow(context));
            reels.add(page.removeLikePictureRow(context));
            reels.add(toggle(context, Settings.FLY_LIKE_HEART, L10n.t("Fly the heart to the Like button"),
                    L10n.t("After the heart pops up on a double tap, it flies to the post's Like button and shrinks into "
                            + "it, the way Instagram does on iPhone. Works on feed posts and reels. Where the Like button "
                            + "doesn't show, the heart plays as usual.")));
        }
        if (build.contains(PatchFamily.FULL_SCREEN_BARS)) {
            reels.add(toggle(context, Settings.FULL_SCREEN_REELS, L10n.t("Full screen Reels"),
                    L10n.t("Hides the status bar and the navigation bar while Reels shows. Swipe in from the edge to "
                            + "bring them back for a moment. Back and the keyboard work as usual.")));
            reels.add(hiddenBarsRow(context));
            reels.add(toggle(context, Settings.FILL_REEL_SCREEN, L10n.t("Fill the screen"), fillSummary()));
            reels.add(toggle(context, Settings.FIT_REEL_SCREEN, L10n.t("Show the whole reel"),
                    L10n.t("Every reel fits inside the screen, with black bars where its shape differs, so nothing is "
                            + "cut off at the sides. Works without Full screen Reels and wins over Fill the screen.")));
            reels.add(toggle(context, Settings.HIDE_REEL_COVER, L10n.t("Hide the cover before a reel plays"),
                    L10n.t("A reel stays black until its video starts, instead of showing its cover picture first. "
                            + "Works without Full screen Reels.")));
            reels.add(toggle(context, Settings.SEE_THROUGH_STATUS_BAR_REELS, L10n.t("See-through status bar on Reels"),
                    L10n.t("A reel plays up behind the clock instead of under a black strip, with a soft shade at the "
                            + "top so the clock stays easy to read. The Reels top bar sits below the clock. When Full "
                            + "screen Reels hides the status bar, that comes first.")));
            reels.add(reelTabBarGapRow(context));
            // Its hooks can miss a build the rest of the patch fits (#1173).
            if (PatchFamily.reelsLightBarsInBuild()) {
                reels.add(toggle(context, Settings.REELS_LIGHT_BARS, L10n.t("Light bars on Reels"),
                        L10n.t("In the light theme, the status bar, the tab bar and the navigation bar stay light on "
                                + "the Reels tab, like on the other tabs. See-through status bar on Reels comes first.")));
            }
        }
        if (build.contains(PatchFamily.KEEP_REEL_SPEED)) {
            reels.add(toggle(context, Settings.KEEP_REEL_SPEED, L10n.t("Keep the reel speed"),
                    L10n.t("Lock a reel at 2x (hold its edge, then slide down) and the next reels play at 2x too. "
                            + "Slide the lock off, or hold the edge and let go, to go back to normal speed.")));
            // Its hooks can miss a build the rest of the patch fits (#990).
            if (PatchFamily.reelHoldSlideInBuild()) {
                reels.add(toggle(context, Settings.SLIDE_HOLD_SPEED, L10n.t("Slide to change the hold speed"),
                        L10n.t("While you hold a reel's edge at 2x, slide up to play faster, up to 3x, then back down "
                                + "to play slower, down to 1.25x. Slide down first to lock 2x as before. Let go for normal speed.")));
            }
        }
        if (build.contains(PatchFamily.REEL_ABOVE_COMMENTS)) {
            reels.add(toggle(context, Settings.REEL_ABOVE_COMMENTS, L10n.t("Control the reel above comments"),
                    L10n.t("With a reel's comments open, tap the reel above them to pause or play it, "
                            + "or hold it to play at 2x. The comments stay open.")));
            reels.add(toggle(context, Settings.SOUND_BUTTON_ON_REEL, L10n.t("Put the sound button on the reel"),
                    L10n.t("With a reel's comments open, the sound button sits in the reel's bottom right corner, "
                            + "like on feed videos, instead of on top of the comments.")));
            reels.add(toggle(context, Settings.COMMENTS_UNDER_REEL, L10n.t("Move comments up to the reel"),
                    L10n.t("With comments open on a landscape reel, the comments move up to meet the video, "
                            + "leaving no gap between them.")));
            reels.add(toggle(context, Settings.REEL_ABOVE_SHEETS, L10n.t("Keep the reel above other sheets"),
                    L10n.t("Likes and plays, Share and the More menu open part way up on a reel, like its comments, "
                            + "with the reel above them. With Likes and plays or Share open, the reel keeps playing.")));
        }
        if (build.contains(PatchFamily.REEL_LINKS)) {
            reels.add(toggle(context, Settings.OPEN_REEL_LINKS_FIRST, L10n.t("Open reel links on that reel"),
                    L10n.t("A reel link opens on the reel it points to. Instagram doesn't play another reel "
                            + "it kept on your phone while that one loads.")));
            reels.add(toggle(context, Settings.HIDE_LINK_SHARER, L10n.t("Hide who shared a link"),
                    L10n.t("A reel someone sent you as a link opens without the card naming them with a Follow "
                            + "button. Instagram isn't asked who shared it.")));
        }
        if (build.contains(PatchFamily.REEL_SCREEN_SLEEP)) {
            reels.add(toggle(context, Settings.REEL_SCREEN_SLEEP, L10n.t("Let the screen sleep when a reel stops"),
                    L10n.t("Instagram keeps the screen on while Reels is open. With this on, a paused reel "
                            + "lets your phone's screen timeout run, and a playing one keeps it on.")));
        }
        if (build.contains(PatchFamily.REEL_POST_TIME)) {
            reels.add(toggle(context, Settings.SHOW_REEL_POST_TIME, L10n.t("Show a reel's exact time"),
                    L10n.t("Shows the date and time a reel was posted under the author's name, like Oct 2, 3:45 PM. "
                            + "A change shows from the next reel.")));
            reels.add(toggle(context, Settings.REEL_POST_TIME_SECONDS, L10n.t("Show seconds in a reel's time"),
                    L10n.t("Adds the seconds to a reel's time, like Oct 2, 3:45:30 PM.")));
            reels.add(toggle(context, Settings.REEL_POST_TIME_AGO, L10n.t("Show how long ago a reel was posted"),
                    L10n.t("Shows the days, hours and minutes since it went up on a line under the time, like 1d 2h 5m ago.")));
        }
        if (build.contains(PatchFamily.REEL_SEEK_BAR)) {
            reels.add(toggle(context, Settings.REEL_SEEK_BAR, L10n.t("Keep a seek bar"),
                    L10n.t("Instagram's seek bar stays under every reel, short ones too, with the time played and "
                            + "the reel's length above it. Ads keep Instagram's own rules.")));
            reels.add(toggle(context, Settings.REEL_SEEK_THUMB, L10n.t("Round handle on the seek bar"),
                    L10n.t("Adds a white round handle to the seek bar that you can drag. Ads keep their own bar.")));
            reels.add(toggle(context, Settings.BIG_REEL_SEEK_BAR, L10n.t("Bigger seek bar on reels"),
                    L10n.t("Makes the seek bar thicker, with a round white handle and the time above it, over a soft "
                            + "dark fade so it shows on any video. Drag it to seek. It also keeps the bar on short reels.")));
            reels.add(toggle(context, Settings.DM_REEL_SEEK_BAR, L10n.t("Seek bar like DM videos"),
                    L10n.t("Gives reels the seek bar of a video in a chat, a thin gray line that turns white as it plays, "
                            + "with a big round white handle. The time shows above it. Drag it to seek. When Bigger seek "
                            + "bar on reels is on too, this look wins. It also keeps the bar on short reels.")));
            reels.add(toggle(context, Settings.REEL_SEEK_LINE_UP, L10n.t("Line up the seek bar"),
                    L10n.t("Gives the seek bar on reels rounded ends and the same gap on each side, so it starts where "
                            + "the name and caption start and ends at the edge of the buttons. The time sits at its right end.")));
            reels.add(toggle(context, Settings.PHOTO_REEL_SEEK_BAR, L10n.t("Seek bar on photos with music"),
                    L10n.t("Reels that are a photo with a song get the same seek bar and time as a video reel, "
                            + "following the song. Drag it to seek.")));
            reels.add(toggle(context, Settings.REEL_SEEK_ON_GESTURE_LINE, L10n.t("Seek bar right above the gesture line"),
                    L10n.t("On reels that run to the bottom of the screen with gesture navigation, the seek bar sits just "
                            + "above the gesture line instead of a little higher, clear of where a swipe up goes home. "
                            + "A drag that starts on the bar's lower edge can then take you home.")));
            reels.add(reelSeekGapRow(context));
            reels.add(toggle(context, Settings.HIDE_REEL_SEEK_BAR, L10n.t("Hide the seek bar on reels"),
                    L10n.t("Takes the seek bar off the bottom of every reel, long ones too. Drag sideways along "
                            + "the bottom edge of a reel to bring it back and seek. Keep a seek bar and the seek bar looks above win over it. "
                            + "Restart Instagram to see the change.")));
        }
        if (build.contains(PatchFamily.REEL_ZOOM)) {
            reels.add(toggle(context, Settings.PINCH_ZOOM_REELS, L10n.t("Pinch to zoom"),
                    pinchNoted(L10n.t("Two fingers zoom into a playing reel, the way a photo zooms. Lift them and it goes "
                            + "back. Restart Instagram to see the change."))));
            // Its hooks can miss a build the rest of the patch fits (#1233).
            if (PatchFamily.reelZoomStaysInBuild()) {
                reels.add(toggle(context, Settings.REEL_ZOOM_STAYS, L10n.t("Keep the zoom"),
                        L10n.t("With Pinch to zoom, a reel stays zoomed in when you lift your fingers. Drag with one "
                                + "finger to look around. A tap lets it go back.")));
            }
        }
        if (build.contains(PatchFamily.REEL_DOUBLE_TAP_SKIP)) {
            reels.add(toggle(context, Settings.DOUBLE_TAP_SKIP_REELS, L10n.t("Double tap to skip"),
                    L10n.t("A double tap on the left side of a reel goes back, and on the right side it goes ahead, as far "
                            + "as Skip length says. A double tap in the middle still likes it. Reels no longer than that "
                            + "don't skip.")));
            reels.add(reelSkipLengthRow(context));
            reels.add(toggle(context, Settings.REEL_SKIP_ARROWS, L10n.t("Show the skip arrows"),
                    L10n.t("Two arrows flash on the side you double tapped, with the seconds skipped under them, "
                            + "like on feed videos.")));
        }
        if (build.contains(PatchFamily.HIDE_REEL_2X_POPUP)) {
            reels.add(toggle(context, Settings.HIDE_REEL_2X_POPUP, L10n.t("Hide the 2x popup"),
                    L10n.t("Takes the 2x label off a reel while you hold it to play faster. The speed-up still works.")));
            reels.add(toggle(context, Settings.HIDE_REEL_LOCK_MESSAGE, L10n.t("Hide the speed lock message"),
                    L10n.t("Keeps the message Instagram shows when you lock a reel's speed, and when the lock ends, "
                            + "off the screen. The lock still works.")));
        }
        if (build.contains(PatchFamily.REEL_AUTO_SCROLL)) {
            reels.add(toggle(context, Settings.KEEP_REEL_AUTO_SCROLL, L10n.t("Keep auto scroll on"),
                    L10n.t("Once you turn on Instagram's auto scroll in Reels, it stays on after a restart or after "
                            + "you leave Reels, until you turn it off.")));
            reels.add(toggle(context, Settings.REEL_AUTO_ADVANCE, L10n.t("Move on when a reel ends"),
                    L10n.t("When a reel ends, Reels moves on to the next one instead of playing it again. It uses "
                            + "Instagram's own auto scroll, even on accounts where Instagram doesn't offer it. "
                            + "Turning Instagram's own Auto scroll off turns this off too. "
                            + "Restart Instagram to see the change.")));
            if (build.contains(PatchFamily.REEL_DOWNLOAD)) {
                reels.add(toggle(context, Settings.AUTO_SCROLL_IN_REEL_MENU, L10n.t("Auto scroll in the reel menu"),
                        L10n.t("Adds Turn on auto scroll or Turn off auto scroll to the menu a reel's three dots open, "
                                + "so one tap changes it from the next reel on. It works on accounts where Instagram "
                                + "doesn't offer auto scroll too. Restart Instagram to see the change.")));
            }
        }
        if (build.contains(PatchFamily.REEL_SCROLLING)) {
            reels.add(toggle(context, Settings.STOP_REELS_SCROLLING, L10n.t("Stop Reels scrolling"),
                    L10n.t("A swipe in Reels no longer moves on to the next reel, and pulling down doesn't load new "
                            + "ones. The reel you opened still plays. Restart Instagram to see the change.")));
            reels.add(toggle(context, Settings.REEL_SCROLL_FROM_PROFILE, L10n.t("Still scroll reels from a profile"),
                    L10n.t("With Stop Reels scrolling on, reels you open from a profile still move on when you swipe.")));
            reels.add(toggle(context, Settings.REEL_SCROLL_FROM_SEARCH, L10n.t("Still scroll reels from Search and Explore"),
                    L10n.t("With Stop Reels scrolling on, reels you open from Search, Explore, a hashtag or a place "
                            + "still move on when you swipe.")));
            reels.add(toggle(context, Settings.REEL_SCROLL_FROM_AUDIO, L10n.t("Still scroll reels from a song page"),
                    L10n.t("With Stop Reels scrolling on, reels you open from a song or audio page still move on "
                            + "when you swipe.")));
            reels.add(toggle(context, Settings.PLAY_ONE_REEL, L10n.t("Play only the reel you opened"),
                    L10n.t("A reel you open from a post on Home, a suggested reels row or a message plays on its own. "
                            + "Swiping, pulling down and auto scroll won't move on to another reel, so it plays again "
                            + "when it ends. The Reels tab scrolls as usual. With Swipe through a chat's reels on, a "
                            + "chat's reels still swipe.")));
            reels.add(toggle(context, Settings.REEL_CAP, L10n.t("Stop after a set number of reels"),
                    L10n.t("After the reels you pick below, swiping in Reels stops until Instagram has been in the "
                            + "background for the time you pick. A reel you open from a message or a post still "
                            + "plays.")));
            reels.add(reelCapCountRow(context));
            reels.add(reelCapBreakRow(context));
            reels.add(scrollBreakRow(context));
            reels.add(scrollBreakLengthRow(context));
            reels.add(scrollBreakDailyRow(context));
        }
        if (build.contains(PatchFamily.SAVED_REELS_SWIPE)) {
            reels.add(toggle(context, Settings.SWIPE_SAVED_REELS, L10n.t("Swipe through saved reels"),
                    L10n.t("A reel you open in Reels from your saved posts or a collection, with Watch more reels "
                            + "or a tap, swipes through the reels you saved there instead of ones Instagram picks, "
                            + "and stops at the last one.")));
        }
        if (build.contains(PatchFamily.LIKED_REELS_SWIPE)) {
            reels.add(toggle(context, Settings.SWIPE_LIKED_REELS, L10n.t("Swipe through liked reels"),
                    L10n.t("A reel you open from Likes swipes through the reels you liked, in the order Likes "
                            + "shows them, instead of ones Instagram picks, and stops at the last one it has "
                            + "loaded.")));
        }
        if (build.contains(PatchFamily.SWIPE_TO_PROFILE)) {
            reels.add(toggle(context, Settings.REEL_SWIPE_TO_PROFILE, L10n.t("Swipe left to open the profile"),
                    L10n.t("A left swipe on a reel opens the creator's profile, like Instagram used to. Tap "
                            + "Friends at the top to reach your friends' reels.")));
        }
        if (build.contains(PatchFamily.REEL_PROFILE_TAB_BAR)) {
            reels.add(toggle(context, Settings.REEL_PROFILE_TAB_BAR, L10n.t("Keep the tab bar on a reel's profile"),
                    L10n.t("A profile you open from a reel stays on the tab you're on, with the tab bar under it. "
                            + "Back goes back to the reel.")));
        }
        if (build.contains(PatchFamily.REEL_LINK_TAB_BAR)) {
            reels.add(toggle(context, Settings.REEL_LINK_TAB_BAR, L10n.t("Keep the tab bar on reel links"),
                    L10n.t("A reel link you open from another app plays on the tab you were on, with the tab bar "
                            + "under it. Back goes back to that tab.")));
            reels.add(toggle(context, Settings.REEL_SEARCH_TAB_BAR, L10n.t("Keep the tab bar on Search reels"),
                    L10n.t("A reel you open from Search or Explore plays with the tab bar under it, and its seek "
                            + "bar sits above the bar.")));
        }
        if (build.contains(PatchFamily.REEL_ORIGIN)) {
            reels.add(toggle(context, Settings.FIND_REEL_ORIGIN, L10n.t("Find the reel you came from"),
                    L10n.t("Open a creator's profile from a reel, then their Reels tab, and it scrolls to that reel "
                            + "and labels it You just watched for a few seconds. A photo reel is found in their posts. "
                            + "Stop looking ends the search where it is.")));
            reels.add(toggle(context, Settings.FIND_REEL_ORIGIN_ON_TAP, L10n.t("Wait for a tap to find it"),
                    L10n.t("When the reel isn't on the first screen, the profile shows a Find the reel button "
                            + "instead of scrolling on its own.")));
        }
        if (build.contains(PatchFamily.REEL_DOWNLOAD)) {
            reels.add(toggle(context, Settings.REEL_NOT_INTERESTED_BUTTON, L10n.t("Not interested button on reels"),
                    L10n.t("Puts a Not interested icon beside a reel, so one tap does what Not interested in its "
                            + "menu does.")));
            reels.add(toggle(context, Settings.REEL_INTERESTED_BUTTON, L10n.t("Interested button on reels"),
                    L10n.t("Puts an Interested icon above Not interested beside a reel, so one tap does what "
                            + "Interested in its menu does.")));
            reels.add(toggle(context, Settings.REEL_BLOCK_BUTTON, L10n.t("Block button on reels"),
                    L10n.t("Puts a Block icon beside someone else's reel. A tap opens Instagram's own block "
                            + "screen for that account, so you still confirm it there.")));
            reels.add(toggle(context, Settings.HIDE_SOUND_REELS, L10n.t("Hide reels by sound"),
                    L10n.t("Puts a music icon beside a reel. Tap it and the Reels tab skips other reels using that "
                            + "sound. Tap it again to bring them back.")));
            reels.add(page.hiddenSoundsRow(context));
            if (PatchFamily.feedTypesInBuild()) {
                reels.add(toggle(context, Settings.HIDE_SOUND_HOME, L10n.t("Also on Home"),
                        L10n.t("Leaves out posts on Home that use a hidden sound too. "
                                + "Pull down on Home to refresh after changing it.")));
            }
            reels.add(toggle(context, Settings.TEXT_BUTTON_ON_REELS, L10n.t("Copy text button on reels"),
                    L10n.t("Puts a Lens icon beside a reel. Tap it and Google Lens opens on what's showing, so you "
                            + "can select and copy its text.")));
            if (build.contains(PatchFamily.KEEP_REEL_SPEED)) {
                reels.add(toggle(context, Settings.SPEED_BUTTON_ON_REELS, L10n.t("Speed button on reels"),
                        L10n.t("Puts a speed icon beside a reel. Tap it to pick a speed from 0.5x to 3x. With Keep "
                                + "the reel speed on, the next reels play at it too.")));
                reels.add(toggle(context, Settings.SPEED_ON_BUTTON, L10n.t("Show the speed on the button"),
                        L10n.t("The speed icon shows the speed the reel plays at, like 1x or 1.5x, in place of its "
                                + "dial.")));
                reels.add(toggle(context, Settings.SPEED_BUTTON_STEPS, L10n.t("Tap to step through speeds"),
                        L10n.t("A tap on the speed icon goes to the next of the speeds you pick below. A long press "
                                + "opens every speed.")));
                reels.add(page.speedStepsRow(context));
            }
            if (build.contains(PatchFamily.REEL_DECLUTTER)) {
                reels.add(toggle(context, Settings.FULL_SCREEN_BUTTON_ON_REELS, L10n.t("Full screen button on reels"),
                        L10n.t("Puts a Full screen icon beside a reel, so one tap does what Full screen in its menu "
                                + "does. Start every reel in clear mode opens every reel that way.")));
            }
            if (build.contains(PatchFamily.KEEP_REEL_SPEED)) {
                reels.add(toggle(context, Settings.SPEED_IN_REEL_MENU, L10n.t("Speed in the reel menu"),
                        L10n.t("Adds Playback speed to the menu a reel's three dots open. Pick a speed there from "
                                + "0.5x to 3x. With Keep the reel speed on, the next reels play at it too.")));
            }
            if (build.contains(PatchFamily.REEL_TAP_AND_VOLUME)) {
                reels.add(toggle(context, Settings.MUTE_BUTTON_ON_REELS, L10n.t("Mute button on reels"),
                        L10n.t("Puts a speaker icon beside a reel. Tap it to turn the sound off or on while the reel "
                                + "keeps playing.")));
                reels.add(toggle(context, Settings.MUTE_BUTTON_IN_CLEAR_MODE, L10n.t("Mute button in clear mode"),
                        L10n.t("Keeps the speaker icon next to clear mode's exit button.")));
                reels.add(toggle(context, Settings.PLAY_PAUSE_BUTTON_ON_REELS, L10n.t("Play and pause button on reels"),
                        L10n.t("Puts a pause icon beside a reel. Tap it to pause the reel or play it again. With Show "
                                + "view counts on reels on, the view count sits under it.")));
            }
            if (PatchFamily.reelTranscriptInBuild()) {
                reels.add(toggle(context, Settings.TRANSCRIPT_IN_REEL_MENU, L10n.t("Transcript in the reel menu"),
                        L10n.t("Adds View transcript to the menu a reel's three dots open when the reel has captions. "
                                + "It lists what the captions say, each line with its time, and Copy all copies them. "
                                + "Turn on Instagram's captions first.")));
            }
            reels.add(toggle(context, Settings.WHOLE_REEL_IN_REEL_MENU, L10n.t("Whole reel in the reel menu"),
                    L10n.t("Adds Show the whole reel to the menu a reel's three dots open. A tap fits that reel inside "
                            + "the screen until you swipe to the next one. Fill the screen there crops it again.")));
            if (PatchFamily.reelDontSuggestInBuild()) {
                reels.add(toggle(context, Settings.REEL_DONT_SUGGEST, L10n.t("Don't suggest in the reel menu"),
                        L10n.t("Adds Don't suggest posts from this account above Not interested in the menu a reel's "
                                + "three dots open. A tap does Not interested, then picks Instagram's own option to stop "
                                + "suggesting that account in the questions that follow.")));
            }
        }
        if (build.contains(PatchFamily.REEL_TAP_AND_VOLUME)) {
            reels.add(toggle(context, Settings.REEL_TAP_BUTTON_FIRST, L10n.t("Show the pause button first"),
                    L10n.t("A tap on a playing reel shows a pause button and the reel keeps playing. Tap the button "
                            + "to pause it. A tap anywhere else while it shows takes it away. With A tap on a reel "
                            + "set to Mute, a tap mutes instead.")));
            reels.add(toggle(context, Settings.REEL_HOLD_TO_PAUSE, L10n.t("Hold a reel to pause it"),
                    L10n.t("Holding a playing reel pauses it until you let go, in place of Instagram's menu or 2x "
                            + "speed. Hold a paused reel to open the menu.")));
            reels.add(toggle(context, Settings.REEL_LONG_PRESS_BUTTONS, L10n.t("Floating buttons on a long press"),
                    L10n.t("A long press on a reel pauses it and shows round buttons around your finger instead of "
                            + "Instagram's menu. Tap one to use it, or keep holding, slide onto one and let go. Tap "
                            + "anywhere else or press Back to close them, or slide off them before you let go. When "
                            + "they close, the reel plays again, unless you'd paused it before. A menu with more than "
                            + "the buttons can show opens as before.")));
            reels.add(toggle(context, Settings.REEL_NO_LONG_PRESS_MENU, L10n.t("No menu on a long press"),
                    L10n.t("Holding a reel no longer opens Instagram's menu. Holding its edge still plays it at 2x, "
                            + "and Floating buttons on a long press still shows its buttons when it's on.")));
            reels.add(toggle(context, Settings.REEL_LONG_PRESS_SLIDE, L10n.t("Slide onto the long press menu"),
                    L10n.t("When a long press on a reel opens Instagram's menu, keep holding, slide onto a row and "
                            + "let go to pick it. Let go without sliding and the menu stays for a tap.")));
            reels.add(toggle(context, Settings.REEL_CAPTIONS_WHEN_MUTED, L10n.t("Captions when the sound is off"),
                    L10n.t("Shows Instagram's captions on reels and feed videos that play with the sound off. With the sound on, "
                            + "captions follow Instagram's own Captions switch.")));
        }
        if (!reels.isEmpty()) {
            PreferenceCategory section = category(screen, L10n.t("Reels"), SettingsIcons.REELS,
                    L10n.t("Playback and controls in the Reels tab."));
            for (Preference row : reels) section.addPreference(row);
        }
    }
}
