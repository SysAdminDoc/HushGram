/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import app.hushgram.extension.instagram.feed.FeedItemKinds;
import app.hushgram.extension.instagram.feed.HiddenAccounts;
import app.hushgram.extension.instagram.misc.FloatingTrayReport;
import app.hushgram.extension.instagram.misc.HomeTopReport;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for the "Hide suggested stories" patch.
 *
 * <p>The row of stories at the top of Home is one row of Home's list, added by its story tray
 * binder group. The patch asks {@link #hideTray} as that group adds its row, and while Hide the
 * Stories tray is on the group adds none. Coming back to Home mid-feed, from a story opened in DMs
 * say, Instagram can also move the tray into an overlay above the feed without building the row
 * again (#88), so the patch asks {@link #keepTrayOutOfOverlay} there and the overlay stays empty
 * while the tray is hidden. Keep the Stories tray in the feed answers yes there too, and the row
 * stays in the feed instead of floating over it (#357), and so does Keep your place in Home on a
 * return to Instagram (#1163).
 *
 * <p>The tray's items come from its own request, each marked with a reel type, and a story from an
 * account you don't follow is a suggested one. The patch passes each item the tray's parser reads
 * through {@link #filter}, which answers null for a suggested one while Hide suggested stories is
 * on, a rewind card while Hide story rewinds is on, and a card Instagram made from what's been
 * posted before while Hide memories and recaps is on. The parser skips it the way it skips an item
 * that didn't parse. With Stop loading stories and highlights on, every item goes, and {@link #remaining} empties
 * the list of reels the tray would fetch after them, so nothing in the row loads. With Filter the
 * Stories tray by verified accounts on, an account's story goes when its owner's verified badge
 * isn't the one chosen (#340), read through {@link #trayOwner}, {@link #userVerified} and
 * {@link #userId}, which the patch fills. Your own story, by Home's signed-in account, stays.
 *
 * <p>Instagram also keeps the last tray it showed on the phone, item by item, and a cold start shows
 * that stored tray before the network answers, sometimes instead of asking at all. Those items never
 * pass the parser, so the patch hands the list the store reads back to {@link #stored}, which puts
 * each item through {@link #filter} the same way. A tray stored while HushGram was paused, or while
 * a switch was off, loses what the switches take out before it shows (#991).
 *
 * <p>Accounts live right now come in the same response, as a list of broadcasts the tray shows
 * ahead of the stories. The patch passes each broadcast the parser reads through {@link #live},
 * which answers null while Hide lives in the Stories tray is on (#886), and the parser skips it.
 *
 * <p>Instagram also puts cards of accounts to follow between the stories you tap through, two ways.
 * One is a reel of its own in the tray's answer, the empty story state, whose cards suggest
 * accounts, and {@link #filter} answers null for it while Hide Suggested for you between stories is
 * on. The other is a netego, a unit the viewer takes in beside the ads, whose type names it. The
 * patch hands that type to {@link #netego} first thing in the viewer's check of each ad or netego,
 * and a yes makes the check answer no, so the viewer leaves the unit out the way it leaves out one
 * that isn't valid.
 *
 * <p>The full-screen Suggested for you page between stories (#154) is neither. The viewer builds
 * it itself, as a midcard: a reel whose type Instagram turns into a name such as
 * story_interstitial_suggested_users_midcard. Each piece of code that adds a midcard builds its
 * reel first and adds it after, so the patch hands the new reel's type name to {@link #midcard}
 * right after the build, and a yes makes that code answer that it had no card to add.
 *
 * <p>The Add Yours cards between stories (#111), Popular Add Yours and Join a trending Add Yours
 * among them, are midcards too, and the trending prompts can also come as a netego. Both answer
 * yes for them while Hide Add Yours cards between stories is on.
 *
 * <p>The Music for you card isn't a tray item. Instagram puts it between the stories in the viewer,
 * when a server flag says the card is on, so the patch passes that flag's answer through
 * {@link #musicCard} and a yes becomes a no while Hide the Music for you card is on.
 *
 * <p>The story viewer keeps its own list of reels to tap through, and its next-page step closes the
 * viewer when the next one is a suggested account's with no stories, the place a suggested ring
 * would sit in the tray (#991). With those rings hidden that looks like the viewer dropping to Home
 * halfway through, so the patch asks {@link #nextReel} there, which goes on to the next reel with
 * stories while Hide suggested stories is on.
 */
public final class StoriesTray {
    /**
     * The reel types of suggested tray items, by the constant names Instagram 449 gives them: an
     * account to follow, its story, and a creator's story.
     */
    static final Set<String> SUGGESTED = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "SUGGESTED_USER", "SUGGESTED_USER_REEL", "SUGGESTED_CREATOR_REEL")));

    /** Rewind cards, which bring back old highlights. */
    static final Set<String> REWINDS = Collections.singleton("HIGHLIGHT_REWIND_REEL");

    /**
     * Cards Instagram makes from what's been posted before, by Instagram 450's names: memories, your
     * week, the year in review, follow anniversaries and birthdays.
     */
    static final Set<String> RECAPS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "MEMORY_REEL", "MY_WEEK_REEL", "END_OF_YEAR", "FOLLOW_VERSARIES", "BIRTHDAY_HIGHLIGHTS")));

    /** The empty story state's reel, whose cards suggest accounts to follow. */
    static final Set<String> SUGGESTION_CARDS = Collections.singleton("EMPTY_STORY_STATE_REEL");

    /**
     * The netego types of a Suggested for you card between stories, by the names Instagram 450
     * gives them: accounts, businesses and creators to follow.
     */
    static final Set<String> SUGGESTED_NETEGOS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "suggested_users_in_story", "suggested_businesses_in_story", "cymf_in_stories")));

    /** Every reel type a switch can take out. */
    static final Set<String> FILTERED;

    static {
        Set<String> all = new HashSet<>(SUGGESTED);
        all.addAll(REWINDS);
        all.addAll(RECAPS);
        all.addAll(SUGGESTION_CARDS);
        FILTERED = Collections.unmodifiableSet(all);
    }

    /** The diagnostic counter routes for the tray's suggested items, rewinds and recaps. */
    static final String ROUTE = "Suggested stories";
    static final String REWIND_ROUTE = "Story rewinds";
    static final String RECAP_ROUTE = "Memories and recaps";
    static final String STOP_ROUTE = "Stop loading stories and highlights";
    static final String SUGGESTION_ROUTE = "Suggested for you between stories";
    static final String BADGE_ROUTE = "Stories by verified badge";
    static final String LIVE_ROUTE = "Lives in the Stories tray";
    static final String LIVE = "live broadcast";

    /** The diagnostic counter route for Music for you card checks answered no, one for each time Instagram asked. */
    static final String MUSIC_CARD_ROUTE = "Music for you card";
    static final String MUSIC_FLAG_ON = "Instagram said yes";
    static final String MUSIC_FLAG_OFF = "Instagram said no";

    /**
     * Every reel type the tray's parser reads, counted by name, so a report from an account that's
     * shown a card no switch covers yet (#111's Music for you) says which type it is.
     */
    static final String KINDS_ROUTE = "Stories tray reel types";

    /**
     * Every ad and netego the stories viewer checks, counted by netego type (an ad as {@link #AD}),
     * so a report from an account that still sees cards between stories (#154) shows whether they
     * reach the check at all, and under which type.
     */
    static final String UNITS_ROUTE = "Stories viewer units";
    static final String AD = "ad";

    /**
     * Every midcard the stories viewer builds, counted by its type's name, so a report from an
     * account that still sees a card between stories says which one it is.
     */
    static final String MIDCARD_ROUTE = "Stories viewer midcards";

    /** The midcard of the full-screen Suggested for you page between stories, by Instagram 451's name. */
    static final Set<String> SUGGESTED_MIDCARDS = Collections.singleton("story_interstitial_suggested_users_midcard");

    /**
     * The Add Yours midcards between stories, by Instagram 451's names: prompts to add yours to,
     * Add Yours templates, and the trending Add Yours prompts (#111).
     */
    static final Set<String> ADD_YOURS_MIDCARDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "story_interstitial_add_yours_midcard", "story_interstitial_ayu_midcard",
            "story_interstitial_trending_midcard")));

    /** The netego type of the trending Add Yours prompts between stories, by Instagram 451's name. */
    static final Set<String> ADD_YOURS_NETEGOS = Collections.singleton("trending_prompts_in_story");

    /** The diagnostic counter route for Add Yours cards between stories, midcards and netegos alike. */
    static final String ADD_YOURS_ROUTE = "Add Yours cards between stories";

    /** A constant only the reel type enum has among the tray item's enum fields. */
    private static final String REEL_TYPE_MARKER = "USER_REEL";

    /** The class of a tray item, which the stored tray keeps one of in each entry. */
    static final String STORED_ITEM = "com.instagram.model.reels.ReelResponseItem";

    /** What every tray item answers to, which Instagram 458's stored tray types its entry's item by. */
    static final String STORED_ITEM_INTF = "com.instagram.model.reels.ReelResponseItemIntf";

    /** The stored tray's entry class, and its field holding the item (null when it has none). */
    private static final class StoredEntry {
        final Class<?> type;
        final Field item;

        StoredEntry(Class<?> type, Field item) {
            this.type = type;
            this.item = item;
        }
    }

    private static volatile StoredEntry storedEntry;

    private static volatile boolean loggedTray;

    private StoriesTray() {
    }

    /**
     * Injected first thing where Home's story tray adds its row. Answers true, and the tray stays out, while Hide the Stories tray is on, and
     * false otherwise, or when anything goes wrong. Never throws, and never waits for the settings:
     * before they're ready the tray stays.
     */
    public static boolean hideTray() {
        try {
            HookStatus.invoked(FamilyNames.STORIES_TRAY);
            if (!Utils.settingsReady() || !Settings.HIDE_STORIES_TRAY.get()) return false;
            if (!loggedTray) {
                loggedTray = true;
                Logger.printDebug(() -> "Stories tray: left the tray out of Home");
            }
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORIES_TRAY, "tray row", failure);
            return false;
        }
    }

    /**
     * Why Instagram floats the tray as you come back to Instagram, the reason its show is handed by the
     * warm start, by the name Instagram 460 gives it. A quick scroll up hands it "in_session".
     */
    static final String WARM_START = "warm_start";

    /**
     * Injected first thing where Instagram floats the tray over the feed, as you come back to Home
     * mid-feed or scroll up quickly, with why it's shown ([reason], {@link #WARM_START} on a return).
     * Answers true, and the tray stays in its row at the top of the
     * feed, while Hide the Stories tray or Keep the Stories tray in the feed is on (#357: on some
     * accounts the floating tray stayed over the feed after a swipe between tabs and never scrolled
     * away). It stays in its row while Keep Home's top bar is on as well: Instagram slides the floating
     * tray away with the header, by the header's own scroll, and a kept header never scrolls, so the
     * tray stayed stuck under the bar while the feed scrolled past it (#677).
     *
     * <p>On a return it stays in its row while Keep your place in Home is on too (#1163). Instagram only
     * floats the tray over a feed it didn't reload, then scrolls the post you were on down below it, and
     * a long return reloads the feed. Keep your place in Home stops every reload, so every return floated
     * the tray over the kept feed and moved the post. A phone with that switch on reported the floating
     * tray drawn without its rings, the reel running up behind it and the header.
     *
     * <p>False otherwise, or when anything goes wrong. Never throws, and never waits for the settings:
     * before they're ready the tray floats as Instagram decides.
     */
    public static boolean keepTrayOutOfOverlay(String reason) {
        try {
            HookStatus.invoked(FamilyNames.STORIES_TRAY);
            if (!Utils.settingsReady()) return false;
            boolean keep = Settings.HIDE_STORIES_TRAY.get() || Settings.KEEP_TRAY_IN_FEED.get()
                    || Settings.KEEP_HOME_TOP_BAR.get() || (WARM_START.equals(reason) && Settings.KEEP_HOME_PLACE.get());
            // Only some accounts get the floating tray, so the [HOME TOP] report says when it was asked (#1010),
            // and when it floats, which looks were on and what the floating tray showed a moment later (#1163).
            HomeTopReport.note("Stories tray", null, (keep ? "kept the tray out of its floating overlay over Home"
                    : "let the tray float over Home") + " (" + reason + "), " + FloatingTrayReport.looks());
            if (!keep) FloatingTrayReport.soon();
            return keep;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORIES_TRAY, "floating tray", failure);
            return false;
        }
    }

    /**
     * Injected where the tray's parser reads each item. Answers null for a suggested item, a rewind
     * or a recap while its switch is on, an account's story whose owner's verified badge isn't the
     * one kept, and [item] itself otherwise, or when anything goes wrong. Never throws.
     */
    public static Object filter(Object item) {
        return filter(item, StoriesTray::trayOwner, StoriesTray::userVerified, StoriesTray::userId);
    }

    /** {@link #filter(Object)}, reading a story's owner, its badge and its id through [owner], [verified] and [id]. */
    static Object filter(Object item, Function<Object, Object> owner, Function<Object, Boolean> verified,
            Function<Object, String> id) {
        if (item == null) return null;
        try {
            HookStatus.invoked(FamilyNames.STORIES_TRAY);
            String type = FeedItemKinds.kindOf(item, REEL_TYPE_MARKER, FamilyNames.STORIES_TRAY);
            FeedFilterCounters.sawKind(KINDS_ROUTE, type);
            if (stopLoading()) {
                FeedFilterCounters.removed(STOP_ROUTE, 1, "any");
                return null;
            }
            String kind = FeedItemKinds.kindIn(item, FILTERED, FamilyNames.STORIES_TRAY);
            if (kind == null) return REEL_TYPE_MARKER.equals(type) ? byBadge(item, owner, verified, id) : item;
            String route = routeFor(kind);
            FeedFilterCounters.sawKind(route, kind);
            if (!Utils.settingsReady() || !switchFor(kind).get()) return item;
            FeedFilterCounters.removed(route, 1, kind);
            Logger.printDebug(() -> "Stories tray: took out a " + kind + " item");
            return null;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORIES_TRAY, "tray item", failure);
            return item;
        }
    }

    /**
     * Injected where Instagram reads back the tray it stored on the phone, as the read hands back
     * its list: each entry's item goes through {@link #filter(Object)}, and an entry whose item it
     * answers null for is left out (#991), with one line saying how many went. Answers [stored]
     * itself when nothing goes, a new list without those entries otherwise, and [stored] when
     * anything goes wrong. Paused, the stored tray is Instagram's and nothing is read. Never throws.
     */
    public static List<?> stored(List<?> stored) {
        if (stored == null || stored.isEmpty()) return stored;
        if (Utils.settingsReady() && HushgramPause.isPaused()) return stored;
        try {
            List<Object> kept = null;
            for (int at = 0; at < stored.size(); at++) {
                Object entry = stored.get(at);
                Object item = storedItem(entry);
                boolean goes = item != null && filter(item) == null;
                if (goes && kept == null) {
                    kept = new ArrayList<>(stored.subList(0, at));
                } else if (!goes && kept != null) {
                    kept.add(entry);
                }
            }
            if (kept == null) return stored;
            int gone = stored.size() - kept.size();
            Logger.printDebug(() -> "Stories tray: the tray stored on the phone lost " + gone + (gone == 1 ? " item" : " items"));
            return kept;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORIES_TRAY, "stored tray", failure);
            return stored;
        }
    }

    /**
     * The tray item a stored [entry] keeps, read from its one instance field of the item's class or
     * of the interface items answer to, [entry] itself when it is an item, or null for anything else.
     */
    static Object storedItem(Object entry) throws IllegalAccessException {
        if (entry == null) return null;
        Class<?> type = entry.getClass();
        if (type.getName().equals(STORED_ITEM)) return entry;
        StoredEntry known = storedEntry;
        if (known == null || known.type != type) {
            known = new StoredEntry(type, itemField(type));
            storedEntry = known;
        }
        return known.item == null ? null : known.item.get(entry);
    }

    /**
     * [type]'s one instance field typed as the item's class (up to 457) or as the interface items
     * answer to (458), made readable, or null when it has none or more than one.
     */
    private static Field itemField(Class<?> type) {
        List<Field> found = new ArrayList<>();
        for (Field field : type.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            String held = field.getType().getName();
            if (held.equals(STORED_ITEM) || held.equals(STORED_ITEM_INTF)) found.add(field);
        }
        if (found.size() != 1) {
            HookStatus.missingMember(FamilyNames.STORIES_TRAY, "field", type.getName(), "stored tray item");
            return null;
        }
        Field item = found.get(0);
        item.setAccessible(true);
        return item;
    }

    /**
     * A story [item] of an account's own, while Filter the Stories tray by verified accounts is on
     * (#340): null when its owner's verified badge isn't the one {@link Settings#TRAY_BADGE} keeps,
     * and [item] itself for your own story, an owner whose badge or id Instagram didn't send, or
     * with the switch off.
     */
    private static Object byBadge(Object item, Function<Object, Object> ownerOf, Function<Object, Boolean> verifiedOf,
            Function<Object, String> idOf) {
        if (!Utils.settingsReady() || !Settings.FILTER_TRAY_BY_BADGE.get()) return item;
        Object owner = ownerOf.apply(item);
        if (owner == null) return item;
        Boolean verified = verifiedOf.apply(owner);
        String id = idOf.apply(owner);
        if (verified == null || id == null || id.isEmpty() || id.equals(HiddenAccounts.signedInAccount())) return item;
        String badge = verified ? "verified" : "not verified";
        FeedFilterCounters.sawKind(BADGE_ROUTE, badge);
        if (verified == (Settings.TRAY_BADGE.get() == TrayBadge.VERIFIED)) return item;
        FeedFilterCounters.removed(BADGE_ROUTE, 1, badge);
        return null;
    }

    /**
     * Injected where the tray's parser reads each live broadcast, an account live right now that the
     * tray shows ahead of the stories (#886). Answers null while Hide lives in the Stories tray is on,
     * so the parser skips it the way it skips one that didn't parse, and [broadcast] itself
     * otherwise, or when anything goes wrong. Never throws, and never waits for the settings.
     */
    public static Object live(Object broadcast) {
        if (broadcast == null) return null;
        try {
            HookStatus.invoked(FamilyNames.STORIES_TRAY);
            FeedFilterCounters.sawKind(LIVE_ROUTE, LIVE);
            if (!Utils.settingsReady() || !Settings.HIDE_TRAY_LIVE.get()) return broadcast;
            FeedFilterCounters.removed(LIVE_ROUTE, 1, LIVE);
            Logger.printDebug(() -> "Stories tray: took out a live broadcast");
            return null;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORIES_TRAY, "tray live", failure);
            return broadcast;
        }
    }

    /** The account whose story a tray [item] is, a User. The patch writes the body. Null as built. */
    public static Object trayOwner(Object item) {
        return null;
    }

    /** Whether [user], a User, has Instagram's verified badge, or null when it doesn't say. The patch writes the body. Null as built. */
    public static Boolean userVerified(Object user) {
        return null;
    }

    /** [user]'s id, a User's, or null. The patch writes the body. Null as built. */
    public static String userId(Object user) {
        return null;
    }

    /**
     * Injected where the tray's parser reads the ids of the reels it fetches after the tray's items.
     * Answers an empty list while Stop loading stories and highlights is on, and [ids] itself otherwise, or when
     * anything goes wrong. Never throws.
     */
    public static ArrayList<?> remaining(ArrayList<?> ids) {
        if (ids == null || ids.isEmpty()) return ids;
        try {
            HookStatus.invoked(FamilyNames.STORIES_TRAY);
            if (!stopLoading()) return ids;
            FeedFilterCounters.removed(STOP_ROUTE, ids.size(), "reel left to fetch");
            return new ArrayList<>();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORIES_TRAY, "reels left to fetch", failure);
            return ids;
        }
    }

    /**
     * Injected first thing in the stories viewer's check of an ad or a netego it's about to take
     * in, with the netego's type (null for an ad). Answers true, leave it out, for a Suggested for
     * you card while Hide Suggested for you between stories is on, a trending Add Yours card while
     * Hide Add Yours cards between stories is on, and false otherwise, or when anything goes wrong.
     * Never throws, and never waits for the settings.
     */
    public static boolean netego(String type) {
        try {
            FeedFilterCounters.sawKind(UNITS_ROUTE, type == null ? AD : type);
            if (type == null) return false;
            HookStatus.invoked(FamilyNames.STORIES_TRAY);
            if (SUGGESTED_NETEGOS.contains(type)) return leaveOut(SUGGESTION_ROUTE, Settings.HIDE_STORY_SUGGESTIONS, type);
            if (ADD_YOURS_NETEGOS.contains(type)) return leaveOut(ADD_YOURS_ROUTE, Settings.HIDE_ADD_YOURS_CARDS, type);
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORIES_TRAY, "story netego", failure);
            return false;
        }
    }

    /**
     * Injected right after the stories viewer builds a midcard to add between stories, with the
     * name of its type. Answers true, leave it out, for the Suggested for you page while Hide
     * Suggested for you between stories is on, an Add Yours card while Hide Add Yours cards between
     * stories is on, and false otherwise, or when anything goes wrong. Never throws, and never
     * waits for the settings.
     */
    public static boolean midcard(String kind) {
        if (kind == null) return false;
        try {
            HookStatus.invoked(FamilyNames.STORIES_TRAY);
            FeedFilterCounters.sawKind(MIDCARD_ROUTE, kind);
            if (SUGGESTED_MIDCARDS.contains(kind)) return leaveOut(SUGGESTION_ROUTE, Settings.HIDE_STORY_SUGGESTIONS, kind);
            if (ADD_YOURS_MIDCARDS.contains(kind)) return leaveOut(ADD_YOURS_ROUTE, Settings.HIDE_ADD_YOURS_CARDS, kind);
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORIES_TRAY, "story midcard", failure);
            return false;
        }
    }

    /** Counts a card [kind] a switch covers under [route], and answers whether [flag] leaves it out. */
    private static boolean leaveOut(String route, BooleanSetting flag, String kind) {
        FeedFilterCounters.sawKind(route, kind);
        if (!Utils.settingsReady() || !flag.get()) return false;
        FeedFilterCounters.removed(route, 1, kind);
        Logger.printDebug(() -> "Stories: left out a " + kind + " card");
        return true;
    }

    /**
     * Injected right after Instagram reads the server flag that lets its Music for you card into
     * the stories viewer ([enabled] nonzero for yes). Answers no while Hide the Music for you card
     * is on, and Instagram's own answer otherwise, or when the settings aren't ready or anything
     * goes wrong. Never throws, and never waits for the settings.
     */
    public static boolean musicCard(int enabled) {
        boolean instagram = enabled != 0;
        try {
            HookStatus.invoked(FamilyNames.STORIES_TRAY);
            // Every ask is counted by Instagram's answer, so a report from an account that still sees
            // the card (#111) shows whether the card came through this flag at all.
            FeedFilterCounters.sawKind(MUSIC_CARD_ROUTE, instagram ? MUSIC_FLAG_ON : MUSIC_FLAG_OFF);
            if (!instagram || !Utils.settingsReady() || !Settings.HIDE_MUSIC_CARD.get()) return instagram;
            FeedFilterCounters.removed(MUSIC_CARD_ROUTE, 1, "card left out");
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORIES_TRAY, "music card", failure);
            return instagram;
        }
    }

    /** Counted for each time the viewer closed on a reel with no stories while later reels had some (#991). */
    static final String CLOSED_EARLY = "story viewer closed with stories left";

    /** Counted for each time the viewer went on past reels with no stories to a later one (#991). */
    static final String WENT_PAST = "story viewer went past reels with no stories";

    /** Counted for each time the viewer closed on a reel with no stories and no later reel had any (#991). */
    static final String CLOSED_AT_END = "story viewer closed where no later reel had stories";

    /** What {@link #nextReel} reads from the story viewer. {@link #VIEWER} is the patch's; tests stand in. */
    interface ViewerReels {
        /** How many reels the viewer's list holds. */
        int count(Object viewer);

        /** The viewer's reel at [at] in its list, or null. */
        Object reelAt(Object viewer, int at);

        /** Whether [reel] is a suggested account's with no stories, the reel Instagram's viewer closes on. */
        boolean emptySuggested(Object reel);
    }

    static final ViewerReels VIEWER = new ViewerReels() {
        @Override
        public int count(Object viewer) {
            return viewerReelCount(viewer);
        }

        @Override
        public Object reelAt(Object viewer, int at) {
            return viewerReelAt(viewer, at);
        }

        @Override
        public boolean emptySuggested(Object reel) {
            return emptySuggestedReel(reel);
        }
    };

    static volatile ViewerReels viewerReels = VIEWER;

    /**
     * Injected where the story viewer's next-page step gives up on the next reel in its list (#991),
     * with the viewer and that reel's index: the reel is missing, or it's a suggested account's with
     * no stories, so Instagram closes the viewer ("next_reel_suggested_user_forward") with reels
     * still after it. While Hide suggested stories is on, which takes those accounts out of the tray,
     * answers the index of the first later reel that's neither, and the viewer goes on to it. -1
     * lets the viewer close as Instagram has it: the switch off, no later reel with stories, HushGram
     * paused or anything going wrong. Each answer logs a debug line naming what the next reel was and
     * is counted. Never throws.
     */
    public static int nextReel(Object viewer, int next) {
        try {
            if (viewer == null || !Utils.settingsReady() || HushgramPause.isPaused()) return -1;
            HookStatus.invoked(FamilyNames.STORIES_TRAY);
            ViewerReels reels = viewerReels;
            int count = reels.count(viewer);
            String what = next < count && reels.reelAt(viewer, next) != null
                    ? "a suggested account's with no stories" : "missing";
            int later = -1;
            for (int at = next + 1; at < count && later < 0; at++) {
                Object reel = reels.reelAt(viewer, at);
                if (reel != null && !reels.emptySuggested(reel)) later = at;
            }
            int after = Math.max(0, count - next - 1);
            if (later < 0) {
                HookStatus.counted(FamilyNames.STORIES_TRAY, CLOSED_AT_END);
                Logger.printDebug(() -> "Story viewer closed: the next reel is " + what + ", and none of the "
                        + after + " after it has stories");
                return -1;
            }
            int past = later - next;
            if (Utils.settingsReady() && Settings.HIDE_SUGGESTED_STORIES.get()) {
                HookStatus.counted(FamilyNames.STORIES_TRAY, WENT_PAST);
                Logger.printDebug(() -> "Story viewer went past " + past + (past == 1 ? " reel" : " reels")
                        + " with no stories: the next reel was " + what);
                return later;
            }
            HookStatus.counted(FamilyNames.STORIES_TRAY, CLOSED_EARLY);
            Logger.printDebug(() -> "Story viewer closed with stories left: the next reel is " + what + ", "
                    + after + (after == 1 ? " reel" : " reels") + " after it");
            return -1;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORIES_TRAY, "story viewer next reel", failure);
            return -1;
        }
    }

    /** How many reels the story [viewer]'s list holds. The patch writes the body. 0 as built. */
    static int viewerReelCount(Object viewer) {
        return 0;
    }

    /** The story [viewer]'s reel at [at] in its list, or null. The patch writes the body. Null as built. */
    static Object viewerReelAt(Object viewer, int at) {
        return null;
    }

    /** Whether [reel], one of the viewer's, is a suggested account's with no stories. The patch writes the body. False as built. */
    static boolean emptySuggestedReel(Object reel) {
        return false;
    }

    private static boolean stopLoading() {
        return Utils.settingsReady() && Settings.STOP_LOADING_STORIES.get();
    }

    private static String routeFor(String kind) {
        if (SUGGESTED.contains(kind)) return ROUTE;
        if (REWINDS.contains(kind)) return REWIND_ROUTE;
        return SUGGESTION_CARDS.contains(kind) ? SUGGESTION_ROUTE : RECAP_ROUTE;
    }

    private static BooleanSetting switchFor(String kind) {
        if (SUGGESTED.contains(kind)) return Settings.HIDE_SUGGESTED_STORIES;
        if (REWINDS.contains(kind)) return Settings.HIDE_STORY_REWINDS;
        return SUGGESTION_CARDS.contains(kind) ? Settings.HIDE_STORY_SUGGESTIONS : Settings.HIDE_STORY_RECAPS;
    }
}
