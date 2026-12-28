/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.ambientSpeedRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.ambientSpreadRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.carouselPillLookRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.category;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.cornerSizeRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.favoritesTabRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.feedAutoScrollTimeRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.homePostAgeRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.feedSeekBarLookRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.captionLinesRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.feedSeekShapeRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.feedSkipLengthRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.homeSwipeRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.onFlip;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.postPriorityAccountsRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.seekShapeRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.slowsOlderPhones;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.toggle;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.turnsHdrOff;

import android.content.Context;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;

import java.util.Set;

import app.hushgram.extension.instagram.feed.AmbientLight;
import app.hushgram.extension.instagram.feed.CarouselArrows;
import app.hushgram.extension.instagram.feed.FeedFollowButton;
import app.hushgram.extension.instagram.feed.FeedSaveRow;
import app.hushgram.extension.instagram.feed.HideCaptions;
import app.hushgram.extension.instagram.feed.CarouselPeek;
import app.hushgram.extension.instagram.feed.ReelCorners;
import app.hushgram.extension.instagram.feed.RoundedCorners;
import app.hushgram.extension.instagram.feed.StoryCorners;
import app.hushgram.extension.shared.L10n;

/** Builds the Feed category of HushGram settings. */
final class FeedCategory {
    private FeedCategory() { }

    /** What Time in the top corner does, which its row shows again once Time under the tags button goes off (#788). */
    static String timeTopSummary() {
        return L10n.t("Puts the time in the top corner of the video instead of over the bar, just below anything "
                + "Instagram shows there, like its countdown.");
    }

    static void add(HushgramPreferenceFragment page, PreferenceScreen screen, Context context, Set<PatchFamily> build) {
        boolean suggestions = build.contains(PatchFamily.FEED_SUGGESTIONS);
        boolean following = build.contains(PatchFamily.FOLLOWING_FEED);
        boolean swipe = build.contains(PatchFamily.SWIPE_TO_CREATE);
        boolean fullResolution = build.contains(PatchFamily.FULL_RESOLUTION);
        boolean homeFeed = build.contains(PatchFamily.HOME_FEED);
        boolean tabSwipe = build.contains(PatchFamily.TAB_SWIPE);
        boolean askLike = build.contains(PatchFamily.ASK_BEFORE_LIKE);
        boolean askRefresh = build.contains(PatchFamily.ASK_BEFORE_REFRESH);
        boolean saveTray = build.contains(PatchFamily.SAVE_TRAY);
        boolean postTime = build.contains(PatchFamily.POST_TIME);
        boolean hiddenLikes = build.contains(PatchFamily.HIDDEN_LIKE_COUNTS);
        boolean backHome = build.contains(PatchFamily.BACK_LEAVES_HOME);
        boolean homePlace = build.contains(PatchFamily.HOME_PLACE);
        boolean feedSound = build.contains(PatchFamily.FEED_SOUND);
        boolean feedTapPause = build.contains(PatchFamily.FEED_TAP_PAUSE);
        boolean feedHoldFast = build.contains(PatchFamily.FEED_HOLD_FAST);
        boolean feedSeekBar = build.contains(PatchFamily.FEED_SEEK_BAR);
        boolean longPressZoom = build.contains(PatchFamily.LONG_PRESS_ZOOM);
        boolean roundedCorners = build.contains(PatchFamily.ROUNDED_POST_CORNERS);
        boolean carouselArrows = build.contains(PatchFamily.CAROUSEL_ARROWS);
        boolean ambientLight = build.contains(PatchFamily.AMBIENT_LIGHT);
        boolean fullScreen = build.contains(PatchFamily.FULL_SCREEN_BARS);
        boolean feedFollow = build.contains(PatchFamily.FEED_FOLLOW);
        boolean editsLabel = build.contains(PatchFamily.EDITS_LABEL);
        boolean headerLine = build.contains(PatchFamily.FEED_HEADER_LINE);
        boolean homeReels = build.contains(PatchFamily.HOME_REELS_BELOW_NAME);
        boolean feedSave = build.contains(PatchFamily.FEED_SAVE);
        boolean menuItems = build.contains(PatchFamily.MENU_ITEMS);
        boolean watchAgain = build.contains(PatchFamily.WATCH_AGAIN);
        boolean hideCaptions = build.contains(PatchFamily.HIDE_CAPTIONS);
        boolean expandCaptions = build.contains(PatchFamily.EXPAND_CAPTIONS);
        boolean feedAudioIcon = build.contains(PatchFamily.FEED_AUDIO_ICON);
        boolean feedAutoScroll = build.contains(PatchFamily.FEED_AUTO_SCROLL);
        boolean blockedPosts = build.contains(PatchFamily.BLOCKED_POSTS);
        boolean homeTopBar = build.contains(PatchFamily.HOME_TOP_BAR);
        boolean activityBubbles = build.contains(PatchFamily.ACTIVITY_BUBBLES);
        boolean feedViewHistory = build.contains(PatchFamily.FEED_VIEW_HISTORY);
        boolean fastScroll = build.contains(PatchFamily.SAVED_ON_PROFILE);
        boolean postPriority = build.contains(PatchFamily.POST_PRIORITY);
        PreferenceCategory feed = suggestions || following || swipe || fullResolution || homeFeed || feedViewHistory || tabSwipe
                || fastScroll
                || askLike || askRefresh || saveTray || postTime || hiddenLikes || backHome || homePlace || feedSound || feedTapPause || feedHoldFast || feedSeekBar || longPressZoom
                || roundedCorners || carouselArrows || ambientLight
                || fullScreen || feedFollow || editsLabel || headerLine || homeReels || feedSave || watchAgain || hideCaptions || expandCaptions || feedAudioIcon || feedAutoScroll || homeTopBar
                || activityBubbles || menuItems || blockedPosts || postPriority
                ? category(screen, L10n.t("Feed"), SettingsIcons.FEED,
                        L10n.t("Choose what Home shows and how it behaves.")) : null;
        if (following) {
            feed.addPreference(toggle(context, Settings.START_ON_FOLLOWING, L10n.t("Start Home on Following"),
                    L10n.t("Opens Home on posts from accounts you follow instead of For you. Tap the top of Home to "
                            + "switch. Restart Instagram to see the change.")));
            feed.addPreference(toggle(context, Settings.START_ON_FAVORITES, L10n.t("Start Home on Favorites"),
                    L10n.t("Opens Home on your Favorites, with your stories row still at the top. It wins over Start "
                            + "Home on Following. Restart Instagram to see the change.")));
            feed.addPreference(toggle(context, Settings.ONLY_FOLLOWING, L10n.t("Only accounts you follow"),
                    L10n.t("Keeps Home to accounts you follow. For you leaves the choices at the top of Home, and a "
                            + "post from an account you don't follow is left out. Restart Instagram to see the change.")));
            feed.addPreference(toggle(context, Settings.LOGO_ON_FOLLOWING, L10n.t("Instagram logo on Home"),
                    L10n.t("Keeps Instagram's logo at the top of Home in place of the feed's name. Tap it to switch "
                            + "feeds. Restart Instagram to see the change.")));
            if (suggestions && PatchFamily.feedTypesInBuild()) {
                feed.addPreference(toggle(context, Settings.FOLLOWING_FALLBACK, L10n.t("Fall back to Following"),
                        L10n.t("When For you brings an account only suggested posts, page after page, Home opens on "
                                + "Following for that account. A feed you pick at the top of Home stays picked. Restart "
                                + "Instagram to see the change.")));
            }
            if (PatchFamily.followingMixInBuild()) {
                feed.addPreference(toggle(context, Settings.FOLLOWING_MIX, L10n.t("Mix in Following"),
                        L10n.t("For you shows a page of posts from accounts you follow after each page of its own, "
                                + "until you've seen them all. Pull down on Home to start both over. Restart Instagram "
                                + "to see the change.")));
            }
            if (PatchFamily.favoritesFeedInBuild()) {
                feed.addPreference(toggle(context, Settings.FAVORITES_TAB_BAR, L10n.t("Keep the tab bar on Favorites"),
                        L10n.t("Instagram hides the tab bar when Favorites opens from the top of Home. This keeps it, "
                                + "so Search and Messages stay a tap away.")));
                feed.addPreference(favoritesTabRow(context));
            }
        }
        if (suggestions) {
            feed.addPreference(toggle(context, Settings.HIDE_SUGGESTED_ACCOUNTS, L10n.t("Hide suggested accounts"),
                    L10n.t("Hides the rows of accounts, shops and hashtags Instagram suggests you follow.")));
            feed.addPreference(toggle(context, Settings.HIDE_SUGGESTED_POSTS, L10n.t("Hide suggested posts"),
                    L10n.t("Hides posts and reels from accounts you don't follow, marked Suggested for you. Posts "
                            + "from accounts you follow stay.")));
            feed.addPreference(toggle(context, Settings.HIDE_THREADS_POSTS, L10n.t("Hide Threads posts"),
                    L10n.t("Hides the posts, accounts and communities from Threads that Instagram mixes into your "
                            + "feed.")));
            feed.addPreference(toggle(context, Settings.HIDE_FEED_SURVEYS, L10n.t("Hide surveys"),
                    L10n.t("Hides the cards between posts that ask you to rate what you saw.")));
            feed.addPreference(toggle(context, Settings.HIDE_FEED_STORY_ROWS, L10n.t("Hide story rows"),
                    L10n.t("Hides the rows of stories that Instagram puts between posts, like stories that are about "
                            + "to expire. Pull down on Home to refresh after changing it.")));
            feed.addPreference(toggle(context, Settings.HIDE_FEED_SHOPPING, L10n.t("Hide shopping"),
                    L10n.t("Hides the rows of products to shop and live shopping that Instagram puts between posts, "
                            + "and the shop tiles in Explore. Posts don't show the shopping bag, the product labels a "
                            + "tap brings up or the View shop bar, and profiles don't show the Shop button.")));
            feed.addPreference(toggle(context, Settings.HIDE_FEED_INTEREST, L10n.t("Hide 'Are you interested?' bubbles"),
                    L10n.t("Hides the bubble under a post that asks 'Are you interested in this post?' with Not "
                            + "interested and Interested buttons. Nothing is answered for you.")));
            feed.addPreference(toggle(context, Settings.HIDE_CAUGHT_UP_CARD, L10n.t("Hide the caught up card"),
                    L10n.t("Hides the card after the posts from accounts you follow that says you've seen the latest "
                            + "ones, and its Older posts link. When Home has no new posts at all, only that line goes "
                            + "and the link stays. Pull down on Home to refresh after changing it.")));
            feed.addPreference(toggle(context, Settings.HIDE_CHANNEL_JOIN_BAR, L10n.t("Hide the Join bar on channel posts"),
                    L10n.t("Hides the bar under a post that asks you to join the account's channel. The post stays.")));
            if (PatchFamily.feedTypesInBuild()) {
                feed.addPreference(toggle(context, Settings.HIDE_FEED_VIDEOS, L10n.t("Hide videos"),
                        L10n.t("Removes every single-video post and reel from Home, even from accounts you follow. "
                                + "Pull down on Home to refresh after changing it.")));
                feed.addPreference(toggle(context, Settings.HIDE_FEED_PHOTOS, L10n.t("Hide photos"),
                        L10n.t("Removes every single-photo post from Home, even from accounts you follow. Pull down "
                                + "on Home to refresh after changing it.")));
                feed.addPreference(toggle(context, Settings.HIDE_FEED_CAROUSELS, L10n.t("Hide carousels"),
                        L10n.t("Removes every post with more than one photo or video from Home, even from accounts "
                                + "you follow. Pull down on Home to refresh after changing it.")));
                feed.addPreference(toggle(context, Settings.HIDE_FEED_LIKED, L10n.t("Hide posts you've liked"),
                        L10n.t("Removes posts you've already liked from Home and Following. A post you like now "
                                + "stays until you pull down on Home to refresh.")));
                if (PatchFamily.professionalInBuild()) {
                    String professional = L10n.t("Removes posts by business and creator accounts from Home and Following, "
                            + "friends who use one included. Pull down on Home to refresh after changing it.");
                    if (PatchFamily.favoritesSourceInBuild()) professional += " " + L10n.t("Favorites still shows them.");
                    feed.addPreference(toggle(context, Settings.HIDE_FEED_PROFESSIONAL,
                            L10n.t("Hide posts from business and creator accounts"), professional));
                }
                if (PatchFamily.homePostAgeInBuild()) {
                    feed.addPreference(toggle(context, Settings.HIDE_OLD_HOME_POSTS, L10n.t("Hide older posts"),
                            L10n.t("Removes posts older than Oldest post from Home and Following. Ads stay as they are. "
                                    + "Pull down on Home to refresh after changing it.")));
                    feed.addPreference(homePostAgeRow(context));
                }
                feed.addPreference(page.hiddenAccountsRow(context));
                feed.addPreference(toggle(context, Settings.HIDDEN_KEEP_REELS, L10n.t("Keep hidden accounts' reels"),
                        L10n.t("Reels and videos from your hidden accounts still show in Home, and their photos and "
                                + "carousels stay hidden. Pull down on Home to refresh after changing it.")));
                feed.addPreference(toggle(context, Settings.HIDDEN_KEEP_POSTS,
                        L10n.t("Keep hidden accounts' photos and carousels"),
                        L10n.t("Photos and carousels from your hidden accounts still show in Home, and their reels "
                                + "and videos stay hidden. Pull down on Home to refresh after changing it.")));
                if (PatchFamily.favoritesSourceInBuild()) {
                    feed.addPreference(toggle(context, Settings.HIDDEN_IN_FAVORITES,
                            L10n.t("Keep hidden accounts in Favorites"),
                            L10n.t("Posts from your hidden accounts still show in Favorites. For you and Following "
                                    + "leave them out. Pull down on Home to refresh after changing it.")));
                }
            }
        }
        if (postPriority) {
            feed.addPreference(toggle(context, Settings.POST_PRIORITY, L10n.t("Post priority"),
                    L10n.t("Moves new posts from the accounts on your list to the top of each page of Home that "
                            + "Instagram sends, in the order of the list. A post counts as new for a day after it's "
                            + "posted, until you like it or it's been moved up once. The rest of Home keeps Instagram's "
                            + "order, and so do Following and Favorites.")));
            feed.addPreference(postPriorityAccountsRow(context));
        }
        if (homeFeed) {
            feed.addPreference(toggle(context, Settings.HIDE_HOME_FEED, L10n.t("Hide the home feed"),
                    L10n.t("Empties Home on purpose, so you see the stories row and nothing under it. Profiles, "
                            + "Explore and Reels still show posts. Pull down on Home to refresh after changing it.")));
        }
        if (feedViewHistory) {
            feed.addPreference(toggle(context, Settings.DONT_SEND_FEED_VIEW_HISTORY, L10n.t("Don't send feed view history"),
                    L10n.t("Stops telling Instagram which posts in Home you looked at and for how long. Instagram uses "
                            + "that to pick what Home shows. Posts you've seen may come back.")));
        }
        if (swipe) {
            feed.addPreference(toggle(context, Settings.STOP_SWIPE_TO_CREATE, L10n.t("Stop swipe to create"),
                    L10n.t("A sideways swipe on Home no longer opens the camera. The + button and every other way "
                            + "into the camera still work.")));
            feed.addPreference(toggle(context, Settings.STOP_SWIPE_TO_MESSAGES, L10n.t("Stop swipe to Messages"),
                    L10n.t("A swipe left on Home no longer opens Messages. The Messages button still does.")));
            feed.addPreference(homeSwipeRow(context));
            if (PatchFamily.homeLeftSwipeInBuild()) {
                feed.addPreference(toggle(context, Settings.SWIPE_LEFT_MESSAGES, L10n.t("Swipe left for Messages"),
                        L10n.t("Swiping left on Home opens Messages, like Instagram used to. Carousels and the stories "
                                + "row still slide as before.")));
            }
        }
        if (tabSwipe) {
            feed.addPreference(toggle(context, Settings.STOP_TAB_SWIPING, L10n.t("Stop swiping between tabs"),
                    L10n.t("A sideways swipe no longer moves you between Home, Reels and the other main tabs. "
                            + "Tap the tab bar instead. Stop swipe to create covers the camera.")));
        }
        if (fullResolution) {
            feed.addPreference(toggle(context, Settings.FULL_RESOLUTION_PHOTOS, L10n.t("Full resolution photos"),
                    L10n.t("Loads photos in your feed, carousels and opened posts at the largest size Instagram "
                            + "offers. This can use more data.")));
            feed.addPreference(toggle(context, Settings.ASK_FOR_LARGER_PHOTOS, L10n.t("Ask for larger photos"),
                    L10n.t("On a phone under 1440 pixels wide, asks Instagram for photos sized for a wider screen. "
                            + "This uses more data. Restart Instagram to see the change.")));
            feed.addPreference(toggle(context, Settings.FULL_SIZE_COVERS, L10n.t("Full size covers"),
                    L10n.t("Reel covers and grid pictures come at full size, so Download cover saves a picked "
                            + "cover at full size too. Grids use a lot more data. Restart Instagram to see the change.")));
        }
        if (askLike) {
            feed.addPreference(toggle(context, Settings.ASK_BEFORE_LIKE, L10n.t("Ask before a like"),
                    L10n.t("Asks before the Like button under a post, on a reel or on a comment likes or unlikes it, so a "
                            + "stray tap doesn't do it for you. Double taps aren't asked about.")));
            if (PatchFamily.peekItemsInBuild()) feed.addPreference(page.peekItemsRow(context));
        }
        if (askRefresh) {
            feed.addPreference(toggle(context, Settings.ASK_BEFORE_REFRESH, L10n.t("Ask before a refresh"),
                    L10n.t("Asks before a pull down or another tap on its tab refreshes Home, Reels or another list. "
                            + "Cancel keeps what's on screen.")));
        }
        if (saveTray) {
            feed.addPreference(toggle(context, Settings.SKIP_COLLECTIONS_TRAY, L10n.t("Skip the collections tray"),
                    L10n.t("Saving a post or reel shows Instagram's Saved message instead of the tray that asks you "
                            + "to start a collection.")));
        }
        if (backHome) {
            feed.addPreference(toggle(context, Settings.BACK_LEAVES_HOME, L10n.t("Back leaves Home as it is"),
                    L10n.t("Back on Home leaves Instagram without first scrolling the feed to the top and reloading "
                            + "it.")));
        }
        if (homePlace) {
            feed.addPreference(toggle(context, Settings.KEEP_HOME_PLACE, L10n.t("Keep your place in Home"),
                    L10n.t("Coming back to Instagram leaves Home on the post you were on, however long you were "
                            + "away. Pull down to refresh still reloads it.")));
        }
        if (postTime) {
            feed.addPreference(toggle(context, Settings.SHOW_POST_TIME, L10n.t("Show a post's exact time"),
                    L10n.t("Shows when a post and its comments went up, like Oct 2, 3:45 PM, instead of how long "
                            + "ago. Posts you load after a change show it.")));
        }
        if (hiddenLikes) {
            feed.addPreference(toggle(context, Settings.SHOW_HIDDEN_LIKE_COUNTS, L10n.t("Show like counts the poster hid"),
                    L10n.t("Shows how many likes a post or reel has when its owner hid the count, but only when "
                            + "Instagram still sends the number. If it doesn't, nothing changes. Posts you load "
                            + "after a change show it.")));
        }
        if (feedSound) {
            feed.addPreference(toggle(context, Settings.START_FEED_VIDEOS_WITH_SOUND, L10n.t("Start feed videos with sound"),
                    L10n.t("Videos on Home play with their sound on, the same as tapping a video's speaker, and so do songs on "
                            + "photo posts. Mute one and the ones after it stay muted. Your phone's ringer and volume still count, "
                            + "so on silent or with the volume down, they stay quiet.")));
            feed.addPreference(toggle(context, Settings.START_FEED_VIDEOS_ON_SILENT, L10n.t("Even on silent"),
                    L10n.t("Feed videos start with sound with the phone on silent or vibrate too. Only the media "
                            + "volume counts.")));
            feed.addPreference(toggle(context, Settings.START_FEED_VIDEOS_MUTED, L10n.t("Start feed videos muted"),
                    L10n.t("Videos on Home start silent, even after you turn the sound on in Reels, so reels keep their "
                            + "sound. Tap a video's speaker to hear that one. Wins over Start feed videos with sound.")));
        }
        if (feedTapPause) {
            feed.addPreference(toggle(context, Settings.TAP_FEED_VIDEO_TO_PAUSE, L10n.t("Tap a feed video to pause it"),
                    L10n.t("Tap the video playing in a feed to pause it in place instead of opening it in Reels, and tap it "
                            + "again to play it. Ads keep Instagram's own tap.")));
            feed.addPreference(toggle(context, Settings.FEED_TAPS_STAY_IN_FEED, L10n.t("Taps on feed videos stay in the feed"),
                    L10n.t("A tap on a feed video, or on the screen it shows when it ends, no longer opens it full screen "
                            + "in Reels. Tap a feed video to pause it still pauses it, and the buttons on that screen still work.")));
            feed.addPreference(toggle(context, Settings.FEED_TAP_MIDDLE_ONLY, L10n.t("Only the middle pauses it"),
                    L10n.t("Only a tap in the middle of the video, where Instagram puts its play button, pauses or plays "
                            + "it. A tap anywhere else opens it in Reels, unless Taps on feed videos stay in the feed is on.")));
            feed.addPreference(toggle(context, Settings.FEED_TAP_BUTTON_FIRST, L10n.t("Show the pause button first"),
                    L10n.t("A tap on the playing video shows a pause button and the video keeps playing. Tap the button "
                            + "to pause it. A tap anywhere else while it shows opens the video in Reels, even with Taps on "
                            + "feed videos stay in the feed on.")));
        }
        if (watchAgain) {
            feed.addPreference(toggle(context, Settings.WATCH_AGAIN_IN_FEED, L10n.t("Watch again in the feed"),
                    L10n.t("When a reel in your feed ends, Watch again plays it over right there instead of opening Reels.")));
            feed.addPreference(toggle(context, Settings.HIDE_WATCH_MORE_REELS, L10n.t("Hide Watch more reels"),
                    L10n.t("Takes the Watch more reels button off the card a reel in your feed shows when it ends. "
                            + "Watch again stays.")));
        }
        if (feedHoldFast) {
            if (PatchFamily.feedSpeedButtonInBuild()) {
                feed.addPreference(toggle(context, Settings.FEED_SPEED_BUTTON, L10n.t("Speed button on feed videos"),
                        L10n.t("Puts a speed icon next to the sound button on a feed video. Tap it to pick a speed from "
                                + "0.5x to 3x. The next video plays at normal speed.")));
            }
            feed.addPreference(toggle(context, Settings.HOLD_FEED_VIDEO_FAST, L10n.t("Hold for 2x on feed videos"),
                    L10n.t("Press and hold a video in a feed to play it at 2x, and let go to go back to normal speed.")));
            feed.addPreference(toggle(context, Settings.HOLD_FEED_VIDEO_KEEP, L10n.t("Keep 2x after you let go"),
                    L10n.t("A feed video you hold for 2x keeps playing at 2x after you let go. Hold it again to go back "
                            + "to normal speed.")));
            feed.addPreference(toggle(context, Settings.HOLD_FEED_VIDEO_KEEP_LONG, L10n.t("Only after a long hold"),
                    L10n.t("Keeps 2x only when you hold the video for about 3 seconds. Let go sooner and it goes back "
                            + "to normal speed.")));
            feed.addPreference(toggle(context, Settings.HOLD_FEED_VIDEO_KEEP_BADGE, L10n.t("Show 2x after you let go"),
                    L10n.t("A feed video that keeps playing at 2x shows a 2x label at the top until it goes back to "
                            + "normal speed.")));
            feed.addPreference(toggle(context, Settings.HOLD_FEED_VIDEO_KEEP_NAME, L10n.t("Keep the name while you hold"),
                    L10n.t("The name over a feed video stays while you hold it for 2x. Instagram's 2x and time labels "
                            + "don't show then.")));
            if (feedTapPause) {
                feed.addPreference(toggle(context, Settings.HOLD_FEED_VIDEO_MIDDLE_PAUSES, L10n.t("Hold the middle to pause it"),
                        L10n.t("Holding the middle of a feed video pauses it until you let go. Hold its left or right "
                                + "side for 2x.")));
            }
        }
        if (feedSeekBar) {
            feed.addPreference(toggle(context, Settings.FEED_SEEK_BAR, L10n.t("Seek bar on feed videos"),
                    L10n.t("Shows a bar along the bottom of the video playing in a feed. Drag it and let go to jump "
                            + "to that point in the video.")));
            feed.addPreference(toggle(context, Settings.FEED_SEEK_BUTTON, L10n.t("Seek bar button on feed videos"),
                    L10n.t("Adds a small button at the bottom left of a feed video that shows or hides its seek bar. "
                            + "It works with Seek bar on feed videos on or off.")));
            feed.addPreference(feedSeekBarLookRow(context));
            feed.addPreference(seekShapeRow(context));
            feed.addPreference(feedSeekShapeRow(context));
            feed.addPreference(toggle(context, Settings.FEED_SEEK_SKIP_MUSIC_PHOTOS, L10n.t("No seek bar on photos with music"),
                    L10n.t("Photo posts that play a song don't get the seek bar, its button or the time. Videos keep theirs.")));
            feed.addPreference(toggle(context, Settings.SEEK_PREVIEW, L10n.t("Preview while you drag a seek bar"),
                    L10n.t("Shows the time above your finger while you drag a seek bar on a feed video, story or reel, "
                            + "and a small picture of that moment when Instagram has one for the video.")));
            feed.addPreference(toggle(context, Settings.FEED_SEEK_BAR_ON_EDGE, L10n.t("Seek bar on the bottom edge"),
                    L10n.t("Puts the seek bar right on the bottom edge of the video, so it's harder to touch by "
                            + "accident while you scroll.")));
            feed.addPreference(toggle(context, Settings.FEED_SEEK_TIME, L10n.t("Time on the seek bar"),
                    L10n.t("Shows the time played and the video's length over the seek bar on feed videos, like "
                            + "0:12 / 0:45. Tap the time to see the time left instead.")));
            feed.addPreference(toggle(context, Settings.FEED_SEEK_TIME_LEFT, L10n.t("Show the time left"),
                    L10n.t("The time on the seek bar counts down what's left of the video, like -0:33 / 0:45. "
                            + "A tap on the time switches back.")));
            feed.addPreference(toggle(context, Settings.FEED_SEEK_TIME_UNDER_TAGS, L10n.t("Time under the tags button"),
                    L10n.t("Puts the time in the corner under the tags button instead of the middle of the bar.")));
            feed.addPreference(toggle(context, Settings.FEED_SEEK_TIME_TOP, L10n.t("Time in the top corner"), timeTopSummary()));
            feed.addPreference(toggle(context, Settings.FEED_HIDE_COUNTDOWN, L10n.t("Hide Instagram's countdown"),
                    L10n.t("Hides the time left Instagram counts down in the top corner of feed videos, so a video "
                            + "with the time on its seek bar doesn't show it twice.")));
            feed.addPreference(toggle(context, Settings.FEED_DOUBLE_TAP_SKIP, L10n.t("Double tap to skip on feed videos"),
                    L10n.t("Double tap the left side of the video playing in a feed to go back, or the right side to go "
                            + "ahead, as far as Skip length says. A double tap in the middle works as before.")));
            feed.addPreference(feedSkipLengthRow(context));
            feed.addPreference(toggle(context, Settings.FEED_SKIP_ARROWS, L10n.t("Show the skip arrows"),
                    L10n.t("Two arrows flash on the side you double tapped, with the seconds skipped under them.")));
        }
        if (longPressZoom) {
            feed.addPreference(toggle(context, Settings.LONG_PRESS_TO_ZOOM, L10n.t("Long press a photo to zoom"),
                    L10n.t("Press and hold a photo in a feed to see it twice as big around your finger, and slide to "
                            + "look around. Let go to close it. While this is on, it takes the place of Instagram's own "
                            + "long press on a photo.")));
            feed.addPreference(toggle(context, Settings.LONG_PRESS_ZOOM_STAYS_OPEN, L10n.t("Keep the zoom open"),
                    L10n.t("The zoom stays up after you let go. Drag to look around, pinch to zoom from 1x to 4x, "
                            + "and tap or press Back to close it.")));
            feed.addPreference(toggle(context, Settings.LONG_PRESS_FULL_SCREEN, L10n.t("Long press a post for full screen"),
                    L10n.t("Press and hold a post in a feed to open it full screen. Pinch a photo to zoom and tap it "
                            + "to close. A video plays with a slider and a Close button. While this is on, it goes "
                            + "before the zoom and Instagram's own long press. With Hold for 2x on feed videos on, "
                            + "holding a video's left or right third plays it at 2x.")));
        }
        if (roundedCorners) {
            feed.addPreference(toggle(context, Settings.ROUNDED_POST_CORNERS, L10n.t("Rounded corners on posts"),
                    L10n.t("Rounds the corners of a post's photo, video and carousel pages in Home and Following. "
                            + "Posts you scroll to after a change show it. Stories, profiles and Explore stay as "
                            + "they were.")));
            feed.addPreference(onFlip(toggle(context, Settings.ROUNDED_REEL_CORNERS, L10n.t("Rounded corners on Reels"),
                    L10n.t("Rounds the corners of a reel's video in the Reels tab and wherever a reel opens full "
                            + "screen. The seek bar, captions and buttons stay whole.")), ReelCorners::switchChanged));
            feed.addPreference(onFlip(toggle(context, Settings.ROUNDED_STORY_CORNERS, L10n.t("Rounded corners on stories"),
                    L10n.t("Rounds the corners of a story's photo or video, from the tray, a profile or a highlight. "
                            + "The progress bar, names and stickers stay whole.")), StoryCorners::switchChanged));
            feed.addPreference(cornerSizeRow(context));
            feed.addPreference(onFlip(toggle(context, Settings.INSET_ROUNDED_MEDIA, L10n.t("Inset rounded media"),
                    L10n.t("Draws each rounded post, reel and story a little smaller, with a gap as wide as the corner "
                            + "on its left and right, so the rounded shape sits in the middle. Taps and swipes still land "
                            + "where you see them.")), RoundedCorners::insetChanged));
            feed.addPreference(onFlip(toggle(context, Settings.PEEK_CAROUSEL_PAGES, L10n.t("Peek at the next carousel page"),
                    L10n.t("A carousel post's page sits a little in from the edges, with the start of the next page "
                            + "showing at the right.")), CarouselPeek::switchChanged));
        }
        if (carouselArrows) {
            feed.addPreference(onFlip(toggle(context, Settings.CAROUSEL_ARROWS, L10n.t("Carousel arrows"),
                    L10n.t("Puts a back and a next arrow on a carousel post's photos and videos. Tap one to move a "
                            + "page without swiping.")), CarouselArrows::switchChanged));
            feed.addPreference(onFlip(toggle(context, Settings.CAROUSEL_ARROWS_SWAPPED, L10n.t("Next arrow on the left"),
                    L10n.t("Swaps the two arrows, so next sits on a carousel's left edge and back on its right. "
                            + "Handy when your left thumb does the tapping.")), CarouselArrows::switchChanged));
            feed.addPreference(onFlip(toggle(context, Settings.CAROUSEL_DOTS_PILL, L10n.t("Page dots on a pill"),
                    L10n.t("Moves a carousel post's page dots onto a round pill at the bottom of its photo or video, "
                            + "with the page you're on in blue, or your accent color when Accent color is on. Hold the pill "
                            + "and slide left or right to move through the pages.")),
                    CarouselArrows::switchChanged));
            feed.addPreference(carouselPillLookRow(context));
            feed.addPreference(onFlip(toggle(context, Settings.CAROUSEL_HIDE_NUMBER, L10n.t("Hide page number"),
                    L10n.t("Takes the number like 3/5 off the corner of a carousel post's photo or video.")),
                    CarouselArrows::switchChanged));
            feed.addPreference(toggle(context, Settings.CAROUSEL_ENDLESS, L10n.t("Endless carousel"),
                    L10n.t("Swipe past a carousel post's last page to go back to its first, or back from the first to reach the last.")));
        }
        if (ambientLight) {
            feed.addPreference(onFlip(toggle(context, Settings.AMBIENT_LIGHT, L10n.t("Ambient light"),
                    slowsOlderPhones(turnsHdrOff(L10n.t("Puts a soft glow in a post's own colors around its photo or video, "
                            + "and in the bands around a reel that doesn't fill the screen. The glow follows a video as it "
                            + "plays.")))),
                    AmbientLight::switchChanged));
            feed.addPreference(ambientSpreadRow(context));
            feed.addPreference(ambientSpeedRow(context));
            feed.addPreference(toggle(context, Settings.AMBIENT_LIGHT_BLEND, L10n.t("Blend post edges"),
                    L10n.t("Fades the top and bottom of a post's photo or video into its glow, so the edge doesn't "
                            + "show as a hard line.")));
        }
        if (fullScreen) {
            feed.addPreference(toggle(context, Settings.FULL_SCREEN_HOME, L10n.t("Full screen Home"),
                    L10n.t("Hides the status bar and the navigation bar while Home shows. Swipe in from the edge to "
                            + "bring them back for a moment.")));
        }
        if (feedFollow) {
            feed.addPreference(onFlip(toggle(context, Settings.HIDE_FEED_FOLLOW, L10n.t("Hide Follow on posts"),
                    L10n.t("Takes the Follow and Subscribe buttons off the top of posts in your feed. The name, time and menu stay.")),
                    FeedFollowButton::switchChanged));
            feed.addPreference(onFlip(toggle(context, Settings.HIDE_FEED_SUBSCRIBE, L10n.t("Hide Subscribe on posts"),
                    L10n.t("Takes only the Subscribe button off the top of posts in your feed. Follow stays.")),
                    FeedFollowButton::switchChanged));
        }
        if (editsLabel) {
            feed.addPreference(toggle(context, Settings.HIDE_EDITS_LABEL, L10n.t("Hide Made with Edits"),
                    L10n.t("Takes the \"Made with Edits\" label out of the line under a post's author. The song, the "
                            + "place and the other labels keep taking turns there.")));
        }
        if (headerLine) {
            feed.addPreference(toggle(context, Settings.HIDE_FEED_HEADER_LINE, L10n.t("Hide the line under names"),
                    L10n.t("Takes the song, the place and the other labels off the line under the "
                            + "name on posts in your feed. Sponsored and Paid partnership stay. Posts already on screen "
                            + "change when they load again.")));
            feed.addPreference(page.headerLineRow(context, false));
        }
        if (homeReels) {
            feed.addPreference(toggle(context, Settings.HOME_REELS_BELOW_NAME, L10n.t("Reels on Home below the name"),
                    L10n.t("Shows reels on Home like other posts, with the name and the three-dot menu above the video "
                            + "instead of on top of it. Posts already on screen change when they load again.")));
        }
        if (feedSave) {
            feed.addPreference(toggle(context, Settings.SAVE_IN_POST_MENU, L10n.t("Save in the post menu"),
                    L10n.t("Adds Save to the menu behind a post's three dots, or Remove from saved when you saved it already.")));
            feed.addPreference(onFlip(toggle(context, Settings.HIDE_FEED_SAVE_BUTTON, L10n.t("Hide the Save button"),
                    L10n.t("Takes the Save button off the bottom of posts in your feed, so a stray tap can't save one.")),
                    FeedSaveRow::switchChanged));
            feed.addPreference(onFlip(toggle(context, Settings.HIDE_FEED_LIKE_BUTTON, L10n.t("Hide the Like button"),
                    L10n.t("Takes the heart and the like count off the bottom of posts in your feed. Double tap still likes a post.")),
                    FeedSaveRow::switchChanged));
            feed.addPreference(toggle(context, Settings.HIDE_FEED_COUNTS, L10n.t("Hide counts on posts"),
                    L10n.t("Takes the like, comment, share and repost numbers off posts in your feed. The buttons stay. "
                            + "Posts already on screen change when they load again.")));
            feed.addPreference(toggle(context, Settings.HIDE_LIKED_BY, L10n.t("Hide Liked by"),
                    L10n.t("Takes the \"Liked by\" line off posts in your feed.")));
        }
        if (menuItems) {
            feed.addPreference(page.menuItemsRow(context));
            feed.addPreference(page.menuOrderRow(context));
        }
        if (menuItems && PatchFamily.interestedEverywhereInBuild()) {
            feed.addPreference(toggle(context, Settings.INTERESTED_EVERYWHERE, L10n.t("Interested on every post and reel"),
                    L10n.t("Adds Interested to the three-dot menu of posts and reels that leave it out, like reels from accounts you follow.")));
        }
        if (activityBubbles) {
            feed.addPreference(toggle(context, Settings.HIDE_ACTIVITY_BUBBLES, L10n.t("Hide activity bubbles"),
                    L10n.t("Takes the little round pictures off posts and reels that show a friend liked, commented on "
                            + "or reshared them. Posts already on screen change when they load again.")));
        }
        if (hideCaptions) {
            feed.addPreference(onFlip(toggle(context, Settings.HIDE_CAPTIONS, L10n.t("Hide captions"),
                    L10n.t("Takes the caption off posts in your feed and off reels. The post stays, and the comments sheet "
                            + "still shows it.")),
                    HideCaptions::switchChanged));
        }
        if (expandCaptions) {
            feed.addPreference(toggle(context, Settings.EXPAND_CAPTIONS, L10n.t("Expand captions"),
                    L10n.t("Shows more of a post's caption in your feed before \"more\", the whole caption to start. "
                            + "Reels and stories stay as they are.")));
            feed.addPreference(captionLinesRow(context));
            feed.addPreference(toggle(context, Settings.HIDE_FEED_HASHTAGS, L10n.t("Hide hashtags in captions"),
                    L10n.t("Takes the #tags out of captions on posts in your feed. Mentions and links stay, and copying "
                            + "or sharing a post gives its whole caption.")));
            // The caption tap the patch can go in without (discussion #1168).
            if (PatchFamily.captionInPlaceInBuild()) {
                feed.addPreference(toggle(context, Settings.FEED_CAPTION_IN_PLACE, L10n.t("Open captions on the post"),
                        L10n.t("Tapping \"more\" or the caption on a post in your feed shows the whole caption right "
                                + "there instead of opening the comments. The comment button still opens them.")));
            }
        }
        if (homeTopBar) {
            feed.addPreference(toggle(context, Settings.KEEP_HOME_TOP_BAR, L10n.t("Keep Home's top bar"),
                    L10n.t("Keeps the Instagram logo and the buttons beside it at the top of Home while you scroll, "
                            + "instead of sliding them away.")));
        }
        if (feedAudioIcon) {
            feed.addPreference(toggle(context, Settings.HIDE_FEED_AUDIO_ICON, L10n.t("Hide the audio icon on posts"),
                    L10n.t("Takes the speaker icon off videos in your feed. Tapping the video still turns the sound on "
                            + "or off. Posts already on screen change when they load again.")));
            feed.addPreference(toggle(context, Settings.HIDE_FEED_TAG_ICON, L10n.t("Hide the tag icon on posts"),
                    L10n.t("Takes the little person icon off posts with people tagged in them. Tapping the photo "
                            + "still shows who's tagged.")));
        }
        if (feedAutoScroll) {
            feed.addPreference(toggle(context, Settings.FEED_AUTO_SCROLL, L10n.t("Auto scroll in Home"),
                    L10n.t("Moves Home on to the next post by itself. A video moves on when it ends, a photo or "
                            + "carousel after Time on each post. Touch the screen to hold it.")));
            feed.addPreference(feedAutoScrollTimeRow(context));
        }
        if (fastScroll) {
            feed.addPreference(toggle(context, Settings.FAST_SCROLL_HOME, L10n.t("Fast scroll on Home"),
                    L10n.t("Shows a handle at the right edge of Home while it scrolls. Drag it to jump down your "
                            + "feed and back to the top.")));
        }
        if (blockedPosts) {
            feed.addPreference(toggle(context, Settings.HIDE_BLOCKED_POSTS, L10n.t("Hide posts when you block someone"),
                    L10n.t("When you block someone, their posts in Home go away right away instead of after you "
                            + "refresh it.")));
            feed.addPreference(toggle(context, Settings.SKIP_BLOCK_MESSAGE, L10n.t("Skip the message after you block someone"),
                    L10n.t("The message Instagram shows at the bottom of the screen once you block someone doesn't "
                            + "show. The block goes through as always.")));
        }
    }
}
