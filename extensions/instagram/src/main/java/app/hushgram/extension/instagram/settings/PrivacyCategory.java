/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.category;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.ghostTabRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.placeRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.proxyServerRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.sharingDomainRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.showHiddenAccountsRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.switcherHiddenAccountsRow;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.toggle;
import static app.hushgram.extension.instagram.settings.HushgramPreferenceFragment.withCoverage;

import android.app.Activity;
import android.content.Context;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.instagram.profile.SwitcherAccounts;
import app.hushgram.extension.shared.L10n;

/** Builds the Ads and privacy category of HushGram settings. */
final class PrivacyCategory {
    private PrivacyCategory() { }

    static void add(HushgramPreferenceFragment page, PreferenceScreen screen, Context context, Set<PatchFamily> build) {
        List<Preference> privacy = new ArrayList<>();
        page.ghostSwitches = GhostMode.switches(build);
        if (GhostMode.offered(page.ghostSwitches)) {
            page.ghostMode = page.ghostModeRow(context);
            privacy.add(page.ghostMode);
            page.ghostPicks = page.ghostPicksRow(context);
            privacy.add(page.ghostPicks);
            page.ghostTab = ghostTabRow(context);
            privacy.add(page.ghostTab);
            if (build.contains(PatchFamily.GHOST_ACTIONS)) {
                privacy.add(toggle(context, Settings.BLOCK_GHOST_ACTIONS, L10n.t("Block likes, replies and posts in Ghost mode"),
                        L10n.t("While Ghost mode is on, liking, commenting, replying to a story, posting a story or post "
                                + "and copying or sharing a link do nothing, and a message says why. Nothing is sent.")));
            }
        }
        if (build.contains(PatchFamily.HIDE_ADS)) {
            privacy.add(toggle(context, Settings.HIDE_ADS, L10n.t("Hide ads"),
                    L10n.t("Hides sponsored posts, reels, stories and the ad in comments. No empty gap is left where an "
                            + "ad would have been.")));
        }
        if (build.contains(PatchFamily.HIDE_PLUS_UPSELL)) {
            privacy.add(toggle(context, Settings.HIDE_PLUS_UPSELL, L10n.t("Hide Instagram Plus prompts"),
                    L10n.t("Takes Instagram's offers to try Plus out of chats, stories and menus. Nothing that "
                            + "comes with Plus is turned on.")));
        }
        if (build.contains(PatchFamily.SANITIZE_SHARING_LINKS)) {
            privacy.add(toggle(context, Settings.SANITIZE_SHARING_LINKS, L10n.t("Sanitize sharing links"),
                    withCoverage(L10n.t("Removes tracking tags from links you copy or share, and opens bio links without "
                            + "Instagram's click tracker. The link still opens the same post, reel or profile. A /share/ link "
                            + "to a story or profile keeps its share id, and so does a post's when you copy links of two "
                            + "posts at once."),
                            SettingsStatus.sanitizeSharingLinksCoverage())));
            privacy.add(sharingDomainRow(context));
        }
        if (build.contains(PatchFamily.EXTERNAL_BROWSER)) {
            privacy.add(toggle(context, Settings.OPEN_LINKS_EXTERNALLY, L10n.t("Open links in external browser"),
                    L10n.t("Web links you tap open in your usual browser, without Instagram's click tracker. "
                            + "Ads and Meta's own sites (Instagram, Facebook, Messenger, Threads) still open in the app.")));
        }
        if (build.contains(PatchFamily.SPOOF_LOCATION)) {
            privacy.add(toggle(context, Settings.SPOOF_LOCATION, L10n.t("Spoof location"),
                    L10n.t("Tells Instagram your phone is at the place set below, for the location sticker, nearby "
                            + "places and maps. Photos keep their own places.")));
            privacy.add(placeRow(context));
        }
        if (build.contains(PatchFamily.APP_PROXY)) {
            privacy.add(toggle(context, Settings.APP_PROXY, L10n.t("App-only proxy"),
                    L10n.t("Sends Instagram through the HTTP proxy set below. Other apps and your phone's own "
                            + "settings aren't changed.")));
            privacy.add(proxyServerRow(context));
        }
        if (build.contains(PatchFamily.SETUP_POPUPS)) {
            privacy.add(toggle(context, Settings.SKIP_SETUP_POPUPS, L10n.t("Skip the contacts and location popups"),
                    L10n.t("The screens asking you to sync your contacts and turn on location services stop "
                            + "opening each time Instagram starts. Nothing else is skipped.")));
        }
        if (build.contains(PatchFamily.AD_DATA_REMINDER)) {
            privacy.add(toggle(context, Settings.SKIP_AD_DATA_REMINDER, L10n.t("Skip the ad data reminder"),
                    L10n.t("Instagram's reminder to review whether it can process your data for ads stops opening "
                            + "by itself. Your ad choice doesn't change, and nothing is answered for you.")));
        }
        if (build.contains(PatchFamily.PHOTO_LOCATIONS)) {
            privacy.add(toggle(context, Settings.KEEP_PHOTO_LOCATIONS, L10n.t("Keep photo locations from Instagram"),
                    L10n.t("Instagram can't read where the photos and videos in your gallery were taken.")));
        }
        if (build.contains(PatchFamily.BLOCKED_SEARCH)) {
            privacy.add(toggle(context, Settings.BLOCKED_SEARCH, L10n.t("Search blocked accounts"),
                    L10n.t("Adds a search box above your blocked accounts in Instagram's settings. It finds them "
                            + "by username or name, and loads the rest of your list as you type.")));
        }
        if (build.contains(PatchFamily.SWITCHER_ACCOUNTS)) {
            privacy.add(toggle(context, Settings.HIDE_SWITCHER_ACCOUNTS, L10n.t("Hide accounts from the switcher"),
                    L10n.t("The accounts on your list leave the account switcher you get by holding the Profile tab "
                            + "or tapping your name on your profile. They stay signed in.")));
            privacy.add(switcherHiddenAccountsRow(context, open -> {
                Activity activity = page.getActivity();
                if (activity != null) SwitcherAccounts.askThen(activity, open);
            }));
            privacy.add(showHiddenAccountsRow(context, () -> SwitcherAccounts.reveal(page.getActivity())));
        }
        if (build.contains(PatchFamily.SYSTEM_PHOTO_PICKER)) {
            privacy.add(toggle(context, Settings.SYSTEM_PHOTO_PICKER, L10n.t("Use the system photo picker"),
                    L10n.t("Adds Photo picker to the album menu at the top of the new post gallery. It opens Android's "
                            + "photo picker, so Instagram gets only the photo or video you pick. Needs Android 13 or newer.")));
        }
        if (!privacy.isEmpty()) {
            PreferenceCategory section = category(screen, L10n.t("Ads and privacy"), SettingsIcons.PRIVACY,
                    L10n.t("Hide ads and share less with Instagram."));
            for (Preference row : privacy) section.addPreference(row);
        }
    }
}
