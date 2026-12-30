/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.view.View;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import app.hushgram.extension.instagram.direct.ViewerChat;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BooleanSetting;

/**
 * What the Clean up Reels patch asks before a part of the Reels viewer is drawn.
 *
 * <p>The viewer's overlay is built from components, each drawn by its own render method, and a
 * render that answers nothing leaves its part out. Instagram does that itself whenever a part has
 * nothing to show. The patch asks one of these first thing in each render it hides:
 *
 * <ul>
 *   <li>{@link #hideFollowButton} in the Follow button beside a reel's author, and in the
 *       Subscribe button a creator who sells subscriptions gets there (#248). The Follow button
 *       on the cards of suggested accounts between reels is another component and stays.
 *   <li>{@link #hideChips} in each pill that prompts you to make something or promotes something:
 *       the attribution pills for Edits, templates and creative tools, the Stories template pill,
 *       the Meta AI pill, the Ray-Ban Meta glasses pills and the affiliate link. The other things
 *       Instagram puts above a reel's author, a live badge or a state-controlled media label, have
 *       components of their own and stay. {@link #hideAttribution} asks with the same switch in the
 *       row of attributions under a reel's caption, for the glasses and Cutouts labels (#1046).
 *       {@link #leaveOutPromotedAttributions} gets the list of attribution types Instagram lines up
 *       for a reel, for the glasses label in the line under the author, and
 *       {@link #showCommentBarCta} what the comment bar's controller worked out for its Try it
 *       button.
 *   <li>{@link #hideSearchPill}, {@link #hideProductPills} and {@link #hidePollPills} in the renders
 *       of the suggested search terms and the related ads pivot beside them, the product tag, shop
 *       lens and shopping buttons, and the poll prompt. The reel CTA's own product button asks too.
 *   <li>{@link #hideSocialFooter} in the inline comment preview and the row of friends who saw
 *       the reel, and in Instagram's check for putting the bubbles of friends' likes, comments and
 *       follows above the author, which then answers no. It's also asked first thing in the use
 *       case that works out a reel's floating bubbles, which then answers that there are none.
 *   <li>{@link #hideSocialContext} in Instagram's check for leaving out a reel's social context
 *       line, the faces with Liked by or Followed by beside them, with the line's type. The check
 *       answers yes for {@link #FRIENDS_ACTIVITY}, so a follower count or a seller's rating stays.
 *   <li>{@link #hideCommentBar} first thing whenever the controller of the Add comment bar under a
 *       reel opened outside the Reels tab would show it, once it inflates the bar, and when it
 *       would put the bar back after hiding it for a while, with where the viewer was opened from. It answers yes for a profile's reposts, {@link #REPOSTS}, and
 *       Instagram's own hide then takes the bar off. The reel's comment button stays. With
 *       the switch for all reels on, it answers yes for every source.
 *   <li>{@link #hideEveryCommentBar} first thing in the render of the in-viewer comment bar
 *       component, the bar Instagram 450 draws under reels in the Reels tab.
 *   <li>{@link #hideDirectReplyBar} right where the controller of the reply bar under a reel opened
 *       with something to reply to reads its own hidden flag, in its show and once it inflates the
 *       bar, with where the viewer was opened from and the controller. A flag Instagram already set stays
 *       set. A clear one becomes this answer, which is yes for a chat, {@link #CHATS}, or a chat's
 *       viewer opened as its Blend's (#804), and Instagram's own code
 *       then sets the bar gone the way it does for a bar it hides itself. Nothing writes the flag,
 *       so off, paused or any other source is Instagram's own bar (#177).
 *   <li>{@link #hideSaveButton} and {@link #hideSaveCount} first thing in the two methods of the
 *       reel's button column that build the Save button and the save count under it. Each answers
 *       nothing when the hook says to hide, which Instagram's own "maybe create" methods do
 *       whenever a reel has no such button, so the column closes up with no gap. The Save button
 *       of a feed post is another component and stays.
 *   <li>{@link #hideLikeButton}, {@link #hideLikeCount}, {@link #hideCommentButton} and
 *       {@link #hideCommentCount} the same way, first thing in the column's builders of the Like
 *       button, the like count, the Comment button and the comment count (#668). The column adds
 *       only what each hands it, so an empty answer leaves no gap.
 *   <li>{@link #hideMoreButton} the same way, first thing in the column's two builders of the More
 *       (three dots) button, the reel's own and a paged card's (#647).
 *   <li>{@link #hidePauseIcon} and {@link #hidePauseSoundButton} first thing in the pause-and-mute
 *       component's builders of the big pause icon and the sound button a paused reel shows (#686).
 *       Its render adds only what each hands it, so the paused reel shows just its frame, and a tap
 *       still plays it again.
 *   <li>{@link #leaveOutAuthorPhoto} right after the author-info component adds the author's
 *       profile photo to its row, which it takes out again (#927). The row lays out what's left, so
 *       the name and the lines under it start where the photo was, and a tap on the name still
 *       opens the profile.
 * </ul>
 *
 * <p>Every hook fails open: until the settings are ready, while HushGram is paused, with a switch
 * off, or when something throws, Instagram draws the part.
 *
 * <p>The patch's sixth switch, the Reels tab's top bar, needs no hook, and neither do the two for
 * the Create and Your algorithm buttons in it: {@link ReelsTopBar} hides those views at runtime. The
 * Friends tab in it has the patch hand {@link ReelsTopBar#friendsTab} each tab's view as it's built,
 * and is hidden the same way.
 */
public final class ReelDeclutter {
    /**
     * The social context types that tell you what people you know did with a reel or its author,
     * as Instagram 449 names them. Counts, ratings, partnerships and what strangers did aren't here.
     */
    static final Set<String> FRIENDS_ACTIVITY = new HashSet<>(Arrays.asList(
            "FOLLOWED_BY",
            "LIKED_BY",
            "COMMENTED_BY",
            "COMMENT_REACTION",
            "COMMENT_PROMPT_ANSWERED_BY",
            "REPOSTED_BY",
            "TAGGED_BY",
            "VOTED_ON_BY",
            "VIEWED_BY_FRIENDS",
            "MOST_VIEWED_BY_FRIENDS",
            "REMIXED_BY_FRIENDS",
            "EFFECT_USED_BY_FRIENDS",
            "TEMPLATE_USED_BY_FRIENDS",
            "REFRAME_USED_BY_FRIENDS",
            "BLEND_MEDIA_FROM_RESHARE",
            "BLEND_MEDIA_SUGGESTED_BY",
            "CARRERA_INTEREST_SHARING_BY"));

    /** Where a viewer of reposted reels is opened from, as Instagram 450's ClipsViewerSource names it. */
    static final Set<String> REPOSTS = new HashSet<>(Arrays.asList("REPOSTS_GRID", "SELF_REPOSTS_GRID"));

    /**
     * Where the viewer of a reel shared in a chat is opened from, as Instagram 450's
     * ClipsViewerSource names it. The chat's own launcher hands the reply bar this one. A search of
     * your messages, a Blend and a reply bar opened from a notification name others and stay.
     */
    static final Set<String> CHATS = Collections.singleton("DIRECT");

    /**
     * The attributions in the row under a reel's caption that push a Meta product, as Instagram 460
     * names their type: the Ray-Ban Meta glasses label and the Cutouts label (#1046). Music, a
     * location, an effect and the rest stay.
     */
    static final Set<String> PROMOTED_ATTRIBUTIONS = new HashSet<>(Arrays.asList("RAY_BAN_STORIES", "STICKER_ANYTHING"));

    /** Diagnostics counts, fixed text. */
    static final String COUNT_SAVE_HIDDEN = "reel Save buttons hidden";
    static final String COUNT_SAVE_COUNT_HIDDEN = "reel save counts hidden";
    static final String COUNT_LIKE_HIDDEN = "reel Like buttons hidden";
    static final String COUNT_LIKE_COUNT_HIDDEN = "reel like counts hidden";
    static final String COUNT_COMMENT_HIDDEN = "reel Comment buttons hidden";
    static final String COUNT_COMMENT_COUNT_HIDDEN = "reel comment counts hidden";
    static final String COUNT_REPOST_COUNT_HIDDEN = "reel repost counts hidden";
    static final String COUNT_SHARE_COUNT_HIDDEN = "reel share counts hidden";
    static final String COUNT_MORE_HIDDEN = "reel More buttons hidden";
    static final String COUNT_PAUSE_ICON_HIDDEN = "paused reel icons hidden";
    static final String COUNT_PAUSE_SOUND_HIDDEN = "paused reel sound buttons hidden";
    static final String COUNT_AUTHOR_PHOTO_HIDDEN = "reel author photos hidden";
    static final String COUNT_REPLY_BAR_HIDDEN = "chat reel reply bars kept hidden";
    static final String COUNT_COMMENT_BAR_SPACE_KEPT = "hidden comment bars that kept their space";
    static final String COUNT_FRIENDS_LINE_HIDDEN = "reel friends' activity lines hidden";
    static final String COUNT_ATTRIBUTION_HIDDEN = "reel glasses and Cutouts labels hidden";
    static final String COUNT_COMMENT_BAR_CTA_HIDDEN = "reel comment bar Try it buttons hidden";
    static final String COUNT_GLASSES_LINE_HIDDEN = "reel glasses lines under the author hidden";

    /** The line types the debug log has named, each once a run. */
    private static final Set<String> LOGGED = Collections.synchronizedSet(new HashSet<>());

    /** How the reply bar's controller hands over its viewer's config: the patch's bridge, or a test's. */
    private static volatile Function<Object, Object> replyBarConfigs = ReelDeclutter::replyBarConfig;

    private ReelDeclutter() {
    }

    /** True leaves the Follow or Subscribe button beside a reel's author out. Never throws. */
    public static boolean hideFollowButton() {
        return hide(Settings.HIDE_REEL_FOLLOW_BUTTON, "Follow button");
    }

    /** True leaves a creation or promotion pill out. Never throws. */
    public static boolean hideChips() {
        return hide(Settings.HIDE_REEL_CHIPS, "pill");
    }

    /** True leaves the suggested search terms out. Never throws. */
    public static boolean hideSearchPill() {
        return hide(Settings.HIDE_REEL_SEARCH_PILL, "search terms");
    }

    /** True leaves the product tag and shopping buttons out. Never throws. */
    public static boolean hideProductPills() {
        return hide(Settings.HIDE_REEL_PRODUCT_PILLS, "product pills");
    }

    /** True leaves the poll and vote prompts out. Never throws. */
    public static boolean hidePollPills() {
        return hide(Settings.HIDE_REEL_POLL_PILLS, "poll pills");
    }

    /** True leaves friends' activity and the comment preview out. Never throws. */
    public static boolean hideSocialFooter() {
        return hide(Settings.HIDE_REEL_SOCIAL_FOOTER, "friends' activity");
    }

    /** True leaves the Save button out of a reel's button column. Never throws. */
    public static boolean hideSaveButton() {
        boolean hide = hide(Settings.HIDE_REEL_SAVE_BUTTON, "Save button");
        if (hide) HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_SAVE_HIDDEN);
        return hide;
    }

    /** True leaves the More (three dots) button out of a reel's button column (#647). Never throws. */
    public static boolean hideMoreButton() {
        boolean hide = hide(Settings.HIDE_REEL_MORE_BUTTON, "More button");
        if (hide) HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_MORE_HIDDEN);
        return hide;
    }

    /** True leaves the save count under a reel's Save button out, with the button or alone (#719). Never throws. */
    public static boolean hideSaveCount() {
        boolean hide = hide(Settings.HIDE_REEL_SAVE_BUTTON, "save count") || hide(Settings.HIDE_REEL_SAVE_COUNT, "save count");
        if (hide) HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_SAVE_COUNT_HIDDEN);
        return hide;
    }

    /** True leaves the Like button out of a reel's button column. Never throws. */
    public static boolean hideLikeButton() {
        boolean hide = hide(Settings.HIDE_REEL_LIKE_BUTTON, "Like button");
        if (hide) HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_LIKE_HIDDEN);
        return hide;
    }

    /** True leaves the like count under a reel's Like button out, with the button or alone (#719). Never throws. */
    public static boolean hideLikeCount() {
        boolean hide = hide(Settings.HIDE_REEL_LIKE_BUTTON, "like count") || hide(Settings.HIDE_REEL_LIKE_COUNT, "like count");
        if (hide) HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_LIKE_COUNT_HIDDEN);
        return hide;
    }

    /** True leaves the Comment button out of a reel's button column. Never throws. */
    public static boolean hideCommentButton() {
        boolean hide = hide(Settings.HIDE_REEL_COMMENT_BUTTON, "Comment button");
        if (hide) HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_COMMENT_HIDDEN);
        return hide;
    }

    /** True leaves the comment count under a reel's Comment button out, with the button or alone (#719). Never throws. */
    public static boolean hideCommentCount() {
        boolean hide = hide(Settings.HIDE_REEL_COMMENT_BUTTON, "comment count") || hide(Settings.HIDE_REEL_COMMENT_COUNT, "comment count");
        if (hide) HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_COMMENT_COUNT_HIDDEN);
        return hide;
    }

    /** True leaves the repost count under a reel's Repost button out (#719). Never throws. */
    public static boolean hideRepostCount() {
        boolean hide = hide(Settings.HIDE_REEL_REPOST_COUNT, "repost count");
        if (hide) HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_REPOST_COUNT_HIDDEN);
        return hide;
    }

    /**
     * The share count under a reel's Share button, as the button column is about to add it: null
     * when the switch is on, so the column adds nothing, else {@code count} as it came (#719). Never throws.
     */
    public static Object shareCount(Object count) {
        if (count == null || !hide(Settings.HIDE_REEL_SHARE_COUNT, "share count")) return count;
        HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_SHARE_COUNT_HIDDEN);
        return null;
    }

    /** True leaves the big pause icon off a paused reel. Never throws. */
    public static boolean hidePauseIcon() {
        boolean hide = hide(Settings.HIDE_REEL_PAUSE_ICON, "pause icon");
        if (hide) HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_PAUSE_ICON_HIDDEN);
        return hide;
    }

    /** True leaves the sound button beside a paused reel's pause icon off. Never throws. */
    public static boolean hidePauseSoundButton() {
        boolean hide = hide(Settings.HIDE_REEL_PAUSE_ICON, "paused reel sound button");
        if (hide) HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_PAUSE_SOUND_HIDDEN);
        return hide;
    }

    /**
     * Right after the author-info component adds the author's profile photo {@code photo} to the
     * list of its row's parts {@code row}: with the switch on, takes that photo back out, so the row
     * starts with the name (#927). Leaves the list as it was otherwise. Never throws.
     */
    public static void leaveOutAuthorPhoto(Object row, Object photo) {
        if (photo == null || !(row instanceof List) || !hide(Settings.HIDE_REEL_AUTHOR_PHOTO, "author photo")) return;
        try {
            List<?> parts = (List<?>) row;
            for (int at = parts.size() - 1; at >= 0; at--) {
                if (parts.get(at) != photo) continue;
                parts.remove(at);
                HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_AUTHOR_PHOTO_HIDDEN);
                return;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, "author photo", failure);
        }
    }

    /**
     * Whether the author's photo is left off reels: the switch is on and this build has the hook,
     * which a pause answers no. {@link ReelPostTime} puts the time and how long ago on one line then,
     * in the room the photo leaves.
     */
    static boolean authorPhotoHidden() {
        if (!Utils.settingsReady() || !Settings.HIDE_REEL_AUTHOR_PHOTO.get()) return false;
        Boolean forced = inBuildForTests;
        return forced != null ? forced : PatchFamily.REEL_DECLUTTER.inBuild();
    }

    /** Whether a test says this build has Clean up Reels, in place of asking {@link PatchFamily}; null asks. */
    static volatile Boolean inBuildForTests;

    /**
     * True takes the comment bar off a reel opened from a profile's reposts, yours or someone
     * else's: [source] is the viewer's ClipsViewerSource, and only {@link #REPOSTS} answer yes.
     * Never throws.
     */
    public static boolean hideCommentBar(Object source) {
        if (hide(Settings.HIDE_REEL_COMMENT_BAR_EVERYWHERE, "comment bar")) return true;
        if (!hide(Settings.HIDE_REEL_COMMENT_BAR, "comment bar")) return false;
        try {
            return opensRepost(source);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, "comment bar source", failure);
            return false;
        }
    }

    /** Whether [source], the viewer's ClipsViewerSource, is one of {@link #REPOSTS}. */
    static boolean opensRepost(Object source) {
        return source instanceof Enum && REPOSTS.contains(((Enum<?>) source).name());
    }

    /**
     * Called as the comment bar controller's hide returns, with [bar], the bar it hid, and [source],
     * the viewer's ClipsViewerSource. Instagram's hide takes the bar out of the layout, so the viewer
     * grows into its room and the reel, its buttons and the seek bar drop down (#523). When Keep the
     * comment bar's space is on and a switch hid this bar, it goes back to invisible, keeping its room
     * empty, the way Instagram's own vanish leaves it. A bar Instagram vanished, or one that's still
     * shown, stays as it is. Never throws.
     */
    public static void keepCommentBarSpace(View bar, Object source) {
        try {
            if (bar == null || bar.getVisibility() != View.GONE || !Utils.settingsReady()) return;
            if (!keepsCommentBarSpace(source)) return;
            bar.setVisibility(View.INVISIBLE);
            HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_COMMENT_BAR_SPACE_KEPT);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, "comment bar space", failure);
        }
    }

    /**
     * Whether a reel opened from [source] keeps a hidden comment bar's room: Keep the comment bar's
     * space is on and one of the switches hides that reel's bar.
     */
    static boolean keepsCommentBarSpace(Object source) {
        return Settings.KEEP_REEL_COMMENT_BAR_SPACE.get() && (Settings.HIDE_REEL_COMMENT_BAR_EVERYWHERE.get()
                || (Settings.HIDE_REEL_COMMENT_BAR.get() && opensRepost(source)));
    }

    /**
     * True keeps the reply bar under a reel opened from a chat hidden: [source] is the viewer's
     * ClipsViewerSource, and {@link #CHATS} answer yes, and so does the viewer's ClipsViewerConfig,
     * read off [controller], the bar's controller ({@link #replyBarConfig(Object)}), when it holds the
     * chat it was opened from as the chat's or its Blend's: a reel tapped in a chat that has a Blend
     * opens as the Blend's once Instagram has loaded it (#804). Asked each time the controller would
     * show the bar, so the count is of answers, not of reels. Never throws.
     */
    public static boolean hideDirectReplyBar(Object source, Object controller) {
        if (!hide(Settings.HIDE_REEL_REPLY_BAR, "reply bar")) return false;
        try {
            boolean chat = (source instanceof Enum && CHATS.contains(((Enum<?>) source).name()))
                    || (controller != null && ViewerChat.holdsChat(replyBarConfigs.apply(controller), FamilyNames.REEL_DECLUTTER));
            if (chat) HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_REPLY_BAR_HIDDEN);
            return chat;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, "reply bar source", failure);
            return false;
        }
    }

    /**
     * Stub: the patch writes this, answering the ClipsViewerConfig the reply bar's [controller] keeps
     * one object away, or null when that object isn't there. A build the patch can't read keeps the
     * stub, and the bar goes by its source alone.
     */
    public static Object replyBarConfig(Object controller) {
        return null;
    }

    /** Reads the reply bar controller's viewer config with [configs] in place of the patch's bridge, for tests; null puts it back. */
    static void readReplyBarConfigsWith(Function<Object, Object> configs) {
        replyBarConfigs = configs == null ? ReelDeclutter::replyBarConfig : configs;
    }

    /**
     * True leaves the in-viewer Add a comment bar out of every reel, the Reels tab's included.
     * Never throws.
     */
    public static boolean hideEveryCommentBar() {
        return hide(Settings.HIDE_REEL_COMMENT_BAR_EVERYWHERE, "comment bar on all reels");
    }

    /**
     * True leaves a reel's social context line out when [type], the line's enum, is one of
     * {@link #FRIENDS_ACTIVITY}. Never throws.
     */
    public static boolean hideSocialContext(Object type) {
        if (!hide(Settings.HIDE_REEL_SOCIAL_FOOTER, "friends' activity line")) return false;
        try {
            boolean friends = isFriendsActivity(type);
            String name = type instanceof Enum ? ((Enum<?>) type).name() : String.valueOf(type);
            if (LOGGED.add(name)) {
                Logger.printDebug(() -> "Clean up Reels: " + (friends ? "leaves out" : "keeps") + " the " + name + " line");
            }
            if (friends) HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_FRIENDS_LINE_HIDDEN);
            return friends;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, "friends' activity line", failure);
            return false;
        }
    }

    static boolean isFriendsActivity(Object type) {
        return type instanceof Enum && FRIENDS_ACTIVITY.contains(((Enum<?>) type).name());
    }

    /**
     * Takes the attributions of {@link #PROMOTED_ATTRIBUTIONS} off [types], the list of every
     * attribution type Instagram lines up before keeping the ones a reel has, when the promotion
     * pills are hidden. The labels that take turns under a reel's author and the row under its
     * caption then leave the glasses and Cutouts out, and no label beside the music names the
     * glasses (#1046). The glasses line 460 builds on its own under the author goes through
     * {@link #hideGlassesSubtitle}. Never throws, and leaves the list as it was on any failure
     * before a removal.
     */
    public static void leaveOutPromotedAttributions(Object types) {
        if (!hide(Settings.HIDE_REEL_CHIPS, "attribution types")) return;
        try {
            if (!(types instanceof List)) return;
            boolean removed = false;
            for (Iterator<?> each = ((List<?>) types).iterator(); each.hasNext(); ) {
                Object type = each.next();
                if (type instanceof Enum && PROMOTED_ATTRIBUTIONS.contains(((Enum<?>) type).name())) {
                    each.remove();
                    removed = true;
                }
            }
            if (removed && LOGGED.add("attribution types")) {
                Logger.printDebug(() -> "Clean up Reels: leaves the Ray-Ban Meta glasses and Cutouts labels out of reels");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, "attribution types", failure);
        }
    }

    /**
     * True leaves the Ray-Ban Meta glasses line out from under a reel's author when the promotion
     * pills are hidden. 460 builds that line, the glasses icon and its label, in a method of its
     * own from the reel's wearables attribution; the patch asks first there, and on a yes the method
     * answers Instagram's own no line, as for a reel with no label to show (#1046). The author's name
     * and Follow stay. Never throws.
     */
    public static boolean hideGlassesSubtitle() {
        if (!hide(Settings.HIDE_REEL_CHIPS, "glasses line")) return false;
        try {
            HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_GLASSES_LINE_HIDDEN);
            if (LOGGED.add("glasses line")) {
                Logger.printDebug(() -> "Clean up Reels: leaves the Ray-Ban Meta glasses line out from under a reel's author");
            }
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, "glasses line", failure);
            return false;
        }
    }

    /**
     * Whether the controller of the comment bar under a reel opened outside the Reels tab shows its
     * Try it button: [shown], non-zero when Instagram would show it, comes back false when the
     * promotion pills are hidden, and Instagram's own code then sets the button gone the way it
     * does for a reel without one (#1046). Never throws.
     */
    public static boolean showCommentBarCta(int shown) {
        if (shown == 0) return false;
        if (!hide(Settings.HIDE_REEL_CHIPS, "comment bar Try it button")) return true;
        try {
            HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_COMMENT_BAR_CTA_HIDDEN);
            if (LOGGED.add("comment bar Try it button")) {
                Logger.printDebug(() -> "Clean up Reels: leaves out the comment bar's Try it button");
            }
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, "comment bar Try it button", failure);
            return true;
        }
    }

    /**
     * True leaves an attribution out of the row under a reel's caption when [type], the
     * attribution's enum, is one of {@link #PROMOTED_ATTRIBUTIONS} and the promotion pills are
     * hidden. Never throws.
     */
    public static boolean hideAttribution(Object type) {
        if (!hide(Settings.HIDE_REEL_CHIPS, "attribution")) return false;
        try {
            boolean promoted = type instanceof Enum && PROMOTED_ATTRIBUTIONS.contains(((Enum<?>) type).name());
            if (promoted) HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_ATTRIBUTION_HIDDEN);
            return promoted;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, "attribution", failure);
            return false;
        }
    }

    private static boolean hide(BooleanSetting setting, String what) {
        try {
            HookStatus.invoked(FamilyNames.REEL_DECLUTTER);
            return Utils.settingsReady() && setting.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, what, failure);
            return false;
        }
    }
}
