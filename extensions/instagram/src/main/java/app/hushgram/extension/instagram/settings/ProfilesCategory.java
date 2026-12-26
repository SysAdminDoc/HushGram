/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.CLEAR_ONLINE_HISTORY;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.CLEAR_PROFILE_HISTORY;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.CLEAR_SENT_REQUESTS;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.CLEAR_UNFOLLOWERS;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.EXPORT_FOLLOWING;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.category;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.clearOnlineHistory;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.clearProfileHistory;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.clearSentRequests;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.clearUnfollowers;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.followerHistoryRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.followLabelPlaceRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.loadedOrderRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.mark;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.onFlip;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.onlineHistoryRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.profileHistoryAccountsRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.profileHistoryRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.savedProfilesRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.savedProfilesTabRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.sentRequestsRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.toggle;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.unfollowersRow;

import android.content.Context;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;

import java.util.Set;

import app.hushgram.extension.instagram.feed.ProfileFollowCounts;
import app.hushgram.extension.instagram.profile.FollowingExport;
import app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.Row;
import app.hushgram.extension.shared.L10n;

/** Builds the Profiles category of HushGram settings. */
final class ProfilesCategory {
    private ProfilesCategory() { }

    static void add(HushgramPreferenceFragment page, PreferenceScreen screen, Context context, Set<PatchFamily> build) {
        if (build.contains(PatchFamily.FRIENDSHIP_STATUS) || build.contains(PatchFamily.PROFILE_SUGGESTIONS)
                || build.contains(PatchFamily.PROFILE_HIGHLIGHTS) || build.contains(PatchFamily.PROFILE_FOLLOW_COUNTS)
                || build.contains(PatchFamily.THREADS_BUTTON)
                || build.contains(PatchFamily.PROFILE_NOTES) || build.contains(PatchFamily.PROFILE_BANNERS)
                || build.contains(PatchFamily.PROFILE_PICTURE) || build.contains(PatchFamily.ONLINE_HISTORY)
                || build.contains(PatchFamily.PROFILE_TABS)
                || build.contains(PatchFamily.SAVED_ON_PROFILE) || build.contains(PatchFamily.PROFILE_POSTS_LIST)
                || build.contains(PatchFamily.PROFILE_GRID_JUMP) || build.contains(PatchFamily.PROFILE_REEL_SORT)
                || build.contains(PatchFamily.ASK_BEFORE_FOLLOW) || build.contains(PatchFamily.SENT_FOLLOW_REQUESTS)
                || build.contains(PatchFamily.FULL_SCREEN_BARS) || build.contains(PatchFamily.ACTIVITY_SELECT_ALL)) {
            PreferenceCategory profiles = category(screen, L10n.t("Profiles"), SettingsIcons.PERSON,
                    L10n.t("See who follows you back, and clear extras off profiles."));
            if (build.contains(PatchFamily.PROFILE_PICTURE)) {
                profiles.addPreference(toggle(context, Settings.ABOUT_ACCOUNT_BUTTON, L10n.t("About this account button"),
                        L10n.t("Puts an (i) next to the three dots on a profile that opens Instagram's About this account "
                                + "for that account. Instagram took its own away.")));
                profiles.addPreference(toggle(context, Settings.PROFILE_PICTURE_LONG_PRESS,
                        L10n.t("Long press a profile picture to view it"),
                        L10n.t("Long press the picture at the top of a profile to open the whole square picture at full "
                                + "size, with Save under it, instead of Instagram's own preview. A tap works as before.")));
                profiles.addPreference(toggle(context, Settings.RING_TAP_OPENS_STORY,
                        L10n.t("A story ring opens the story"),
                        L10n.t("Tapping the picture at the top of a profile with a story ring opens the story whenever "
                                + "Instagram has it, where Instagram sometimes opens the picture instead.")));
                profiles.addPreference(toggle(context, Settings.PROFILE_HISTORY, L10n.t("Keep profile history"),
                        L10n.t("Remembers the username, bio and profile picture of each profile you open, on this phone "
                                + "only, and tells you when one changed since your last visit. Pictures are copied from "
                                + "Instagram's image servers. Turn it off and it stops at once.")));
                profiles.addPreference(toggle(context, Settings.PROFILE_HISTORY_SAVE_PICTURES,
                        L10n.t("Save changed pictures to the gallery"),
                        L10n.t("When a profile you open has a new picture, puts the old picture and the new one in your "
                                + "gallery, each once. Needs Keep profile history.")));
                profiles.addPreference(profileHistoryAccountsRow(context));
                Preference profileChanges = profileHistoryRow(context);
                profiles.addPreference(profileChanges);
                Row clearProfileHistory = new Row(context);
                clearProfileHistory.setKey(CLEAR_PROFILE_HISTORY);
                clearProfileHistory.setPersistent(false);
                clearProfileHistory.actsAtOnce = true;
                clearProfileHistory.setTitle(L10n.t("Clear profile history"));
                clearProfileHistory.setSummary(L10n.t("Forgets every username, bio and picture on the list, for all "
                        + "your accounts. The switch stays as it is."));
                clearProfileHistory.setOnPreferenceClickListener(p -> {
                    clearProfileHistory(p, profileChanges);
                    return true;
                });
                profiles.addPreference(mark(clearProfileHistory, SettingsIcons.DELETE));
                profiles.addPreference(toggle(context, Settings.SAVED_PROFILES, L10n.t("Saved profiles"),
                        L10n.t("Adds Save profile to the menu on someone's profile, even one you don't follow. "
                                + "The list stays on this phone, apart from Instagram's Favorites and Following.")));
                profiles.addPreference(savedProfilesRow(context));
                profiles.addPreference(savedProfilesTabRow(context));
            }
            if (build.contains(PatchFamily.ONLINE_HISTORY)) {
                profiles.addPreference(toggle(context, Settings.ONLINE_HISTORY, L10n.t("Keep online history"),
                        L10n.t("Notes when people in your messages come online and go offline, from the active "
                                + "status Instagram already shows, on this phone only. Turn it off and it stops at once.")));
                Preference onlineChanges = onlineHistoryRow(context);
                profiles.addPreference(onlineChanges);
                Row clearOnlineHistory = new Row(context);
                clearOnlineHistory.setKey(CLEAR_ONLINE_HISTORY);
                clearOnlineHistory.setPersistent(false);
                clearOnlineHistory.actsAtOnce = true;
                clearOnlineHistory.setTitle(L10n.t("Clear online history"));
                clearOnlineHistory.setSummary(L10n.t("Forgets everyone on the list, for all your accounts. "
                        + "The switch stays as it is."));
                clearOnlineHistory.setOnPreferenceClickListener(p -> {
                    clearOnlineHistory(p, onlineChanges);
                    return true;
                });
                profiles.addPreference(mark(clearOnlineHistory, SettingsIcons.DELETE));
            }
            if (build.contains(PatchFamily.FRIENDSHIP_STATUS)) {
                profiles.addPreference(toggle(context, Settings.SHOW_FRIENDSHIP_STATUS, L10n.t("Show if a profile follows you"),
                        L10n.t("Adds Follows you or Doesn't follow you beside the name on someone's profile, after "
                                + "their pronouns if they've set any. Nothing shows until Instagram has checked.")));
                profiles.addPreference(toggle(context, Settings.FRIENDSHIP_STATUS_CHIP, L10n.t("Show it as a chip"),
                        L10n.t("Puts the answer in a chip under the profile's posts, followers and following counts "
                                + "instead, and says Following each other when you follow them too. Tap the chip to "
                                + "see everything else Instagram has said about you two, like Close Friends, mutes "
                                + "and restrictions.")));
                profiles.addPreference(followLabelPlaceRow(context));
                profiles.addPreference(toggle(context, Settings.FOLLOW_ICON_AT_TOP, L10n.t("Show it as an icon at the top"),
                        L10n.t("Puts a green check by the menu at the top of the profile when they follow you and a red "
                                + "cross when they don't, instead of the words or the chip. Tap it to see the rest of what "
                                + "Instagram has said about you two.")));
                if (PatchFamily.followingListMarkInBuild()) {
                    profiles.addPreference(toggle(context, Settings.MARK_FOLLOWING_LIST, L10n.t("Mark who doesn't follow you back"),
                            L10n.t("On your own Following list, adds Doesn't follow you before the name of each account that "
                                    + "doesn't follow you back. Nothing shows until Instagram has checked.")));
                    profiles.addPreference(toggle(context, Settings.FOLLOW_MARK_ON_PICTURE, L10n.t("Show it on the profile picture"),
                            L10n.t("Puts a green check on the picture of each account that follows you back and a red cross "
                                    + "on each one that doesn't, instead of the words.")));
                    profiles.addPreference(toggle(context, Settings.FOLLOWING_NOT_BACK_FIRST, L10n.t("Put accounts that don't follow you back first"),
                            L10n.t("On your own Following list, moves the accounts that don't follow you back to the top and "
                                    + "keeps Instagram's order within each group. Accounts Instagram hasn't checked yet stay below.")));
                }
                if (PatchFamily.unfollowersInBuild()) {
                    profiles.addPreference(toggle(context, Settings.TRACK_UNFOLLOWERS, L10n.t("Recent unfollowers"),
                            L10n.t("Each time you scroll your own Followers list to the end, compares it with the last time "
                                    + "and lists who's gone. Nothing extra is asked of Instagram, and the list stays on your phone.")));
                    profiles.addPreference(toggle(context, Settings.NOTIFY_UNFOLLOWS, L10n.t("Notify me of unfollowers"),
                            L10n.t("After you scroll your own Followers list to the end, posts a notification naming who has left since last time. Nothing extra is asked of Instagram.")));
                    Preference unfollowersList = unfollowersRow(context);
                    profiles.addPreference(unfollowersList);
                    Preference followerHistory = followerHistoryRow(context);
                    profiles.addPreference(followerHistory);
                    Row clearUnfollowers = new Row(context);
                    clearUnfollowers.setKey(CLEAR_UNFOLLOWERS);
                    clearUnfollowers.setPersistent(false);
                    clearUnfollowers.actsAtOnce = true;
                    clearUnfollowers.setTitle(L10n.t("Clear unfollower list"));
                    clearUnfollowers.setSummary(L10n.t("Forgets the saved Followers lists and everyone listed above, "
                            + "for all your accounts."));
                    clearUnfollowers.setOnPreferenceClickListener(p -> {
                        clearUnfollowers(p, unfollowersList, followerHistory);
                        return true;
                    });
                    profiles.addPreference(mark(clearUnfollowers, SettingsIcons.DELETE));
                    profiles.addPreference(toggle(context, Settings.FOLLOW_LIST_FILTER, L10n.t("Hold a follow list's tabs to filter it"),
                            L10n.t("In any Followers or Following list, hold a tab at the top to show everyone, only public "
                                    + "accounts or only private ones. Accounts Instagram hasn't said either way about stay.")));
                    profiles.addPreference(toggle(context, Settings.FOLLOW_DATES, L10n.t("Follow dates in your lists"),
                            L10n.t("Your own Followers and Following lists show since when each account follows you, or you "
                                    + "them. Dates start the first time you scroll a list to the end with this on, so "
                                    + "accounts already there get none.")));
                }
                if (PatchFamily.followingListMarkInBuild()) {
                    profiles.addPreference(toggle(context, Settings.HIDE_FOLLOWING_MESSAGE, L10n.t("Hide Message on your Following list"),
                            L10n.t("Leaves out the Message button at the end of each account you follow on your own "
                                    + "Following list, so the name gets the room. The three dots still unfollow.")));
                }
                if (PatchFamily.followListBlockInBuild()) {
                    profiles.addPreference(toggle(context, Settings.BLOCK_BUTTON_ON_FOLLOW_LISTS, L10n.t("Block button on follow lists"),
                            L10n.t("Puts a Block button on each account in any Followers or Following list. A tap opens "
                                    + "Instagram's own block screen for that account, and nothing is blocked until you "
                                    + "confirm there.")));
                }
                if (PatchFamily.unfollowersInBuild()) {
                    Row exportFollowing = new Row(context);
                    exportFollowing.setKey(EXPORT_FOLLOWING);
                    exportFollowing.setPersistent(false);
                    exportFollowing.actsAtOnce = true;
                    exportFollowing.setTitle(L10n.t("Export usernames"));
                    exportFollowing.setSummary(L10n.t("Saves the usernames your own Following list last loaded as a CSV "
                            + "file in Downloads. Scroll the list to the end first to get everyone. Nothing more is "
                            + "asked of Instagram."));
                    exportFollowing.setOnPreferenceClickListener(p -> {
                        FollowingExport.export(p.getContext());
                        return true;
                    });
                    profiles.addPreference(mark(exportFollowing, SettingsIcons.EXPORT));
                }
            }
            if (build.contains(PatchFamily.ASK_BEFORE_FOLLOW)) {
                profiles.addPreference(toggle(context, Settings.ASK_BEFORE_FOLLOW, L10n.t("Ask before a follow"),
                        L10n.t("Asks before a Follow or Follow back button follows someone or sends them a request, so a "
                                + "stray tap on a profile or in a Followers or Following list doesn't do it for you.")));
                profiles.addPreference(toggle(context, Settings.SKIP_FOLLOW_REVIEW, L10n.t("Follow without the review sheet"),
                        L10n.t("For some accounts Instagram opens a \"Review this account before following\" sheet before "
                                + "a follow. With this on, the follow goes through at once, the same as the sheet's Follow "
                                + "button, so one tap follows. Ask before a follow still asks first.")));
            }
            if (build.contains(PatchFamily.SENT_FOLLOW_REQUESTS)) {
                profiles.addPreference(toggle(context, Settings.SENT_FOLLOW_REQUESTS, L10n.t("Sent follow requests"),
                        L10n.t("Keeps a list of the accounts you've asked to follow that haven't let you in yet, from what "
                                + "their follow buttons show while this is on. Nothing extra is asked of Instagram, and "
                                + "the list stays on your phone.")));
                Preference sentRequests = sentRequestsRow(context);
                profiles.addPreference(sentRequests);
                Row clearSentRequests = new Row(context);
                clearSentRequests.setKey(CLEAR_SENT_REQUESTS);
                clearSentRequests.setPersistent(false);
                clearSentRequests.actsAtOnce = true;
                clearSentRequests.setTitle(L10n.t("Clear sent requests"));
                clearSentRequests.setSummary(L10n.t("Forgets every request on the list, for all your accounts. The "
                        + "requests stay sent on Instagram."));
                clearSentRequests.setOnPreferenceClickListener(p -> {
                    clearSentRequests(p, sentRequests);
                    return true;
                });
                profiles.addPreference(mark(clearSentRequests, SettingsIcons.DELETE));
            }
            if (build.contains(PatchFamily.PROFILE_SUGGESTIONS)) {
                profiles.addPreference(toggle(context, Settings.HIDE_PROFILE_SUGGESTIONS, L10n.t("Hide suggested people"),
                        L10n.t("Takes Suggested for you and the Discover people button off profiles, yours included. "
                                + "Bios, counts, posts and follower lists stay.")));
                profiles.addPreference(toggle(context, Settings.HIDE_FOLLOW_LIST_SUGGESTIONS,
                        L10n.t("Hide Suggested for you on follow lists"),
                        L10n.t("Leaves the Suggested for you section off the followers, following and mutual lists and the screen "
                                + "where you approve follow requests, and the Suggested tab off other people's follow lists. "
                                + "Every account in the lists and every real request stays.")));
                profiles.addPreference(toggle(context, Settings.HIDE_PROFILE_COMPLETION,
                        L10n.t("Hide Complete your profile"),
                        L10n.t("Takes the Complete your profile cards, like Add bio and Find people to follow, off "
                                + "your own profile. Your bio, counts and posts stay.")));
                // The family's switches for the Notifications page are under Notifications.
            }
            if (build.contains(PatchFamily.PROFILE_HIGHLIGHTS)) {
                profiles.addPreference(toggle(context, Settings.HIDE_HIGHLIGHTS, L10n.t("Hide highlights"),
                        L10n.t("Takes the row of story highlights off profiles, yours included. Bios, counts and "
                                + "posts stay, and so does Add to highlight on your stories.")));
            }
            if (build.contains(PatchFamily.PROFILE_FOLLOW_COUNTS)) {
                profiles.addPreference(onFlip(toggle(context, Settings.HIDE_PROFILE_FOLLOW_COUNTS,
                        L10n.t("Hide follower counts"),
                        L10n.t("Takes the numbers off Followers and Following at the top of profiles, yours included. "
                                + "The words stay, and a tap still opens the list.")),
                        ProfileFollowCounts::switchChanged));
                profiles.addPreference(onFlip(toggle(context, Settings.HIDE_PROFILE_FOLLOW_BUTTONS,
                        L10n.t("Hide Followers and Following"),
                        L10n.t("Takes the Followers and Following buttons off the top of profiles, yours included, "
                                + "with no gap left. The post count stays.")),
                        ProfileFollowCounts::switchChanged));
            }
            if (build.contains(PatchFamily.ACTIVITY_SELECT_ALL)) {
                profiles.addPreference(toggle(context, Settings.ACTIVITY_SELECT_ALL, L10n.t("Select all in Your activity"),
                        L10n.t("Adds Select all beside Select on the photo and video grids in Your activity, like your "
                                + "posts, reels and likes. Tick one first and it shows. It only ticks them. Nothing "
                                + "goes until you press Delete or Unlike yourself.")));
            }
            if (build.contains(PatchFamily.PROFILE_TABS)) {
                profiles.addPreference(page.ownProfileTabsRow(context));
                profiles.addPreference(page.otherProfileTabsRow(context));
            }
            if (build.contains(PatchFamily.SAVED_ON_PROFILE)) {
                profiles.addPreference(toggle(context, Settings.SAVED_ON_PROFILE, L10n.t("Saved tab on your profile"),
                        L10n.t("Adds a bookmark to the tabs on your own profile that opens Saved. Restart Instagram "
                                + "after changing it.")));
                profiles.addPreference(toggle(context, Settings.SAVED_FAST_SCROLL, L10n.t("Fast scroll in Saved"),
                        L10n.t("Shows a handle at the right edge of Saved and your collections while they scroll. "
                                + "Drag it to jump through them.")));
                if (PatchFamily.savedNewCollectionInBuild()) {
                    profiles.addPreference(toggle(context, Settings.HIDE_SAVED_NEW_COLLECTION,
                            L10n.t("Hide the New collection button"),
                            L10n.t("Takes the + for a new collection off the top of Saved. Your collections stay.")));
                }
                if (PatchFamily.savedReelsTabInBuild()) {
                    profiles.addPreference(toggle(context, Settings.HIDE_SAVED_REELS_TAB,
                            L10n.t("Hide the Reels tab in Saved"),
                            L10n.t("Takes the Reels tab out of Saved. Your saved reels stay saved.")));
                }
                if (PatchFamily.exploreSavedInBuild()) {
                    profiles.addPreference(toggle(context, Settings.HIDE_EXPLORE_SAVED,
                            L10n.t("Hide Saved on the Search tab"),
                            L10n.t("Takes the Saved bookmark off the top of the Search tab. Restart Instagram "
                                    + "after changing it.")));
                }
                if (PatchFamily.likesShortcutInBuild()) {
                    profiles.addPreference(toggle(context, Settings.LIKES_SHORTCUT, L10n.t("Likes in the profile menu"),
                            L10n.t("Adds Likes to the top of the screen the three lines on your profile open. It opens "
                                    + "the posts and reels you liked, the same screen Your activity shows.")));
                }
                if (PatchFamily.likedFeedInBuild()) {
                    profiles.addPreference(toggle(context, Settings.LIKED_FEED, L10n.t("Likes feed in the profile menu"),
                            L10n.t("Adds Likes feed to the top of the screen the three lines on your profile open. It "
                                    + "opens the posts and reels you liked as one feed, newest first, and older likes "
                                    + "load as you scroll.")));
                }
                if (PatchFamily.savedTileUnsaveInBuild()) {
                    profiles.addPreference(toggle(context, Settings.SAVED_TILE_UNSAVE, L10n.t("Unsave button in Saved"),
                            L10n.t("Adds a bookmark to the corner of each post in Saved and your collections. Tap it to "
                                    + "unsave that one post, and tap again to save it back.")));
                }
            }
            if (build.contains(PatchFamily.THREADS_BUTTON)) {
                profiles.addPreference(toggle(context, Settings.HIDE_THREADS_BUTTON, L10n.t("Hide the Threads button"),
                        L10n.t("Takes the Threads button off the top of profiles, yours included. The menu and "
                                + "the other buttons stay where they were.")));
                profiles.addPreference(toggle(context, Settings.HIDE_CREATE_BUTTON, L10n.t("Hide the Create button"),
                        L10n.t("Takes the plus for new posts off the top of your own profile. The other buttons "
                                + "stay where they were.")));
                profiles.addPreference(toggle(context, Settings.HIDE_EMPTY_PROFILE_PROMPT,
                        L10n.t("Hide the empty profile prompt"),
                        L10n.t("Takes the big prompt for your first post off your own profile while it has no "
                                + "posts. Other people's profiles stay as they are.")));
                profiles.addPreference(toggle(context, Settings.HIDE_SHARE_PROFILE_BUTTON, L10n.t("Hide Share profile"),
                        L10n.t("Takes the Share profile button off your profile, and Edit profile stretches to fill "
                                + "the space.")));
                profiles.addPreference(toggle(context, Settings.HIDE_SUBSCRIBE_PROFILE_BUTTON,
                        L10n.t("Hide Subscribe on profiles"),
                        L10n.t("Takes the Subscribe button off creators' profiles, and the other buttons "
                                + "stretch to fill the space.")));
                profiles.addPreference(toggle(context, Settings.HIDE_PROFILE_OVERFLOW_BUTTON,
                        L10n.t("Hide the arrow at the end of the buttons"),
                        L10n.t("Takes the arrow off the end of a profile's row of buttons, along with the menu it "
                                + "opens, and the other buttons stretch to fill the space.")));
            }
            if (build.contains(PatchFamily.PROFILE_NOTES)) {
                profiles.addPreference(toggle(context, Settings.HIDE_PROFILE_NOTES, L10n.t("Hide Notes on profile pictures"),
                        L10n.t("Takes the Notes bubble off profile pictures, yours included. Notes in Messages stay "
                                + "as they are.")));
            }
            if (build.contains(PatchFamily.PROFILE_BANNERS)) {
                profiles.addPreference(toggle(context, Settings.HIDE_PROFILE_THREADS_BADGE, L10n.t("Hide the Threads badge"),
                        L10n.t("Takes the Threads badge from under the bio on other people's profiles. Yours keeps it.")));
                profiles.addPreference(toggle(context, Settings.HIDE_PROFILE_FACEBOOK_LINKS, L10n.t("Hide Facebook links"),
                        L10n.t("Takes the links to someone's Facebook profile, page or group from under their bio. "
                                + "Yours keeps them.")));
                profiles.addPreference(toggle(context, Settings.HIDE_PROFILE_WHATSAPP_LINK, L10n.t("Hide the WhatsApp link"),
                        L10n.t("Takes the link to someone's WhatsApp from under their bio. Yours keeps it.")));
                profiles.addPreference(toggle(context, Settings.HIDE_PROFILE_SONG, L10n.t("Hide the profile song"),
                        L10n.t("Takes the song someone picked for their profile from under their bio. Yours keeps it.")));
                profiles.addPreference(toggle(context, Settings.HIDE_PROFILE_INTERESTS, L10n.t("Hide interests"),
                        L10n.t("Takes the interests someone added, like reading or hiking, from under their bio. "
                                + "Yours keeps them.")));
                profiles.addPreference(toggle(context, Settings.HIDE_PROFILE_CHANNEL_BANNER, L10n.t("Hide channel invites"),
                        L10n.t("Takes the invite to someone's broadcast channel from under their bio. Yours keeps it.")));
                profiles.addPreference(toggle(context, Settings.HIDE_OTHER_PROFILE_BANNERS,
                        L10n.t("Hide the other profile banners"),
                        L10n.t("Takes the rest of the banners under the bio off other people's profiles, like events, "
                                + "fundraisers, schools and business hours. Yours keeps them.")));
                if (PatchFamily.profileLinksInBuild()) {
                    profiles.addPreference(toggle(context, Settings.HIDE_PROFILE_LINKS, L10n.t("Hide links"),
                            L10n.t("Takes the row of links, like a website or a business's links, from under the bio "
                                    + "on other people's profiles. Yours keeps it.")));
                }
            }
            if (build.contains(PatchFamily.PROFILE_POSTS_LIST)) {
                profiles.addPreference(toggle(context, Settings.PROFILE_POSTS_LIST, L10n.t("Show profile posts as a list"),
                        L10n.t("Opening someone's profile takes you on to their posts as a scrolling list of full "
                                + "posts. Go Back for the grid. Your own profile keeps its grid.")));
            }
            if (build.contains(PatchFamily.PROFILE_GRID_JUMP)) {
                profiles.addPreference(toggle(context, Settings.PROFILE_GRID_JUMP, L10n.t("Jump a profile's posts to a date"),
                        L10n.t("Puts a calendar on a profile's top bar. Pick a day and the posts grid goes back to "
                                + "that day, or the Reels tab scrolls down to it. Pull down on the posts for the newest again.")));
            }
            if (build.contains(PatchFamily.PROFILE_REEL_SORT)) {
                profiles.addPreference(toggle(context, Settings.PROFILE_REEL_SORT, L10n.t("Sort reels on profiles"),
                        L10n.t("Puts the arrow next to Reels on every profile, so you can sort them by Latest or "
                                + "Most viewed where Instagram took the choice away. Most viewed shows the loaded reels "
                                + "with the most views first. Scroll down to load more.")));
                // Its hooks can miss a build the rest of the patch fits (#1096).
                if (PatchFamily.loadedOrderInBuild()) profiles.addPreference(loadedOrderRow(context));
                if (PatchFamily.loadedSearchInBuild()) {
                    profiles.addPreference(toggle(context, Settings.PROFILE_LOADED_SEARCH, L10n.t("Search loaded posts"),
                            L10n.t("Adds Search loaded posts to the menu on a profile. The grids then show only the "
                                    + "loaded posts and reels whose caption, hashtags or alt text have your words. "
                                    + "No more posts load until you clear it.")));
                }
                if (PatchFamily.savedSearchInBuild()) {
                    profiles.addPreference(toggle(context, Settings.SAVED_LOADED_SEARCH, L10n.t("Search in Saved"),
                            L10n.t("Adds Search loaded posts to the options of Saved and of each collection. The grid "
                                    + "then shows only the loaded posts whose caption, hashtags or @username have your "
                                    + "words. No more posts load until you clear it.")));
                }
            }
            if (build.contains(PatchFamily.FULL_SCREEN_BARS)) {
                profiles.addPreference(toggle(context, Settings.FULL_SCREEN_PROFILE, L10n.t("Full screen profile"),
                        L10n.t("Hides the status bar and the navigation bar while your profile tab shows. Swipe in "
                                + "from the edge to bring them back for a moment.")));
            }
        }
    }
}
