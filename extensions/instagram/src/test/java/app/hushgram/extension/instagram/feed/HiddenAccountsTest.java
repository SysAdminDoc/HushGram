/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToIntFunction;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Hidden accounts: the list, kept for each signed-in account, and the posts Home leaves out by it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class HiddenAccountsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** A feed item carrying a photo by [author], null for an item with no post. */
    private static final class Item {
        final String author;

        Item(String author) {
            this.author = author;
        }
    }

    /** Stands in for Instagram's UserSession: its account's id. */
    private static final class Session {
        final String id;

        Session(String id) {
            this.id = id;
        }
    }

    private int authorReads;
    private final ToIntFunction<Object> photo = item -> FeedSuggestions.PHOTO;
    private final ToIntFunction<Object> notLiked = item -> 0;
    private final Function<Object, String> authorOf = item -> {
        authorReads++;
        return ((Item) item).author;
    };
    private final Function<Object, String> idOf = session -> ((Session) session).id;

    @Before
    public void start() {
        clear();
    }

    @After
    public void restore() {
        clear();
        Settings.HIDE_FEED_VIDEOS.resetToDefault();
        Settings.HIDDEN_IN_FAVORITES.resetToDefault();
        Settings.HIDDEN_KEEP_REELS.resetToDefault();
        Settings.HIDDEN_KEEP_POSTS.resetToDefault();
    }

    /** What Instagram's request for a page of Home carries, with [source] as its paging source. */
    private static void asks(String source) {
        Map<String, String> params = new LinkedHashMap<>();
        if (source != null) params.put(HiddenAccounts.PAGINATION_SOURCE, source);
        HiddenAccounts.homeRequest(params);
    }

    private void clear() {
        Settings.HIDDEN_ACCOUNTS.resetToDefault();
        Settings.FEED_ACCOUNT.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HiddenAccounts.resetForTests();
        FeedSuggestions.typesTookOut = false;
        FeedSuggestions.tookOut = false;
        HookStatus.clear();
        FeedFilterCounters.clear();
    }

    private Object home(Item item) {
        return FeedSuggestions.homeItem(item, photo, notLiked, authorOf);
    }

    private void signIn(String id) {
        HiddenAccounts.homeSession(new Session(id), idOf);
    }

    private static String xs(int count) {
        return new String(new char[count]).replace('\0', 'x');
    }

    @Test
    public void theListStartsEmptyAndHomeReadsNoAuthor() {
        signIn("1");
        assertTrue(HiddenAccounts.saved().isEmpty());
        Item item = new Item("someone");
        assertSame(item, home(item));
        assertEquals(0, authorReads);
        assertFalse(FeedSuggestions.typesTookOut);
    }

    /** A typed name is trimmed, loses its @ and goes to lower case; anything that isn't a username is refused. */
    @Test
    public void aTypedNameIsKeptTheWayInstagramWritesIt() {
        assertEquals("nasa", HiddenAccounts.username("  @NASA "));
        assertEquals("a.b_c9", HiddenAccounts.username("a.b_c9"));
        for (String typed : new String[] {null, "", "   ", "@", "two words", "émile", "a/b", xs(31)}) {
            assertNull(String.valueOf(typed), HiddenAccounts.username(typed));
        }
        assertEquals(30, HiddenAccounts.username(xs(30)).length());
        signIn("1");
        assertNull(HiddenAccounts.add("not a name"));
        assertTrue(HiddenAccounts.saved().isEmpty());
    }

    /** A hidden account's posts leave Home, everyone else's stay, and removing the name brings them back. */
    @Test
    public void addingHidesAndRemovingShowsAgain() {
        signIn("1");
        assertEquals("nasa", HiddenAccounts.add("@NASA"));
        assertEquals("nasa", HiddenAccounts.add("nasa"));
        assertEquals(Collections.singletonList("nasa"), HiddenAccounts.saved());

        assertNull(home(new Item("nasa")));
        assertNull("matched in any case", home(new Item("NASA")));
        Item other = new Item("esa");
        assertSame(other, home(other));
        Item unknown = new Item(null);
        assertSame("a post whose author can't be read stays", unknown, home(unknown));
        assertTrue(FeedSuggestions.typesTookOut);

        HiddenAccounts.remove("nasa");
        assertTrue(HiddenAccounts.saved().isEmpty());
        Item back = new Item("nasa");
        assertSame(back, home(back));
    }

    /**
     * With Keep hidden accounts in Favorites on, a hidden account's post stays on a page Home asked
     * Favorites for, and still leaves For you and Following, and Favorites too with the switch off (#601).
     */
    @Test
    public void favoritesKeepsHiddenAccountsWhileItsSwitchIsOn() {
        signIn("1");
        HiddenAccounts.add("nasa");
        Settings.HIDDEN_IN_FAVORITES.save(true);

        asks(HiddenAccounts.FAVORITES);
        Item kept = new Item("nasa");
        assertSame(kept, home(kept));
        assertTrue(String.join("\n", HookStatus.report()).contains(HiddenAccounts.KEPT_IN_FAVORITES + " 1"));

        asks("following");
        assertNull("Following still leaves it out", home(new Item("nasa")));
        asks(null);
        assertNull("For you still leaves it out", home(new Item("nasa")));

        asks(HiddenAccounts.FAVORITES);
        Settings.HIDDEN_IN_FAVORITES.save(false);
        assertNull("off, Favorites leaves it out too", home(new Item("nasa")));
    }

    /**
     * 454 sends Favorites' paging source in the request's extra parameters, not its parameters: a
     * page asked that way still keeps the post, and the next request with neither reads as For you's.
     */
    @Test
    public void favoritesInTheExtrasKeepsHiddenAccountsToo() {
        signIn("1");
        HiddenAccounts.add("nasa");
        Settings.HIDDEN_IN_FAVORITES.save(true);

        asks(null);
        Map<String, String> extras = new LinkedHashMap<>();
        extras.put(HiddenAccounts.PAGINATION_SOURCE, HiddenAccounts.FAVORITES);
        HiddenAccounts.homeRequestExtras(extras);
        Item kept = new Item("nasa");
        assertSame(kept, home(kept));

        asks(null);
        HiddenAccounts.homeRequestExtras(new LinkedHashMap<String, String>());
        assertNull("For you still leaves it out", home(new Item("nasa")));

        asks(HiddenAccounts.FAVORITES);
        Map<String, Object> odd = new LinkedHashMap<>();
        odd.put(HiddenAccounts.PAGINATION_SOURCE, 7);
        HiddenAccounts.homeRequestExtras(odd);
        HiddenAccounts.homeRequestExtras(null);
        Item still = new Item("nasa");
        assertSame("extras with no text source leave the parameters' alone", still, home(still));
        assertFalse(String.join("\n", HookStatus.report()).contains("threw"));
    }

    /**
     * 458's builder hands the paging source over by itself, not in a map: Favorites' still keeps a
     * hidden account's post, and Following's, none at all or something that isn't text leaves it out.
     */
    @Test
    public void aSourceHandedOverByItselfCountsTheSame() {
        signIn("1");
        HiddenAccounts.add("nasa");
        Settings.HIDDEN_IN_FAVORITES.save(true);

        HiddenAccounts.homeRequestSource(HiddenAccounts.FAVORITES);
        HiddenAccounts.homeRequestExtras(new LinkedHashMap<String, String>());
        Item kept = new Item("nasa");
        assertSame(kept, home(kept));

        HiddenAccounts.homeRequestSource(HiddenAccounts.FOLLOWING_SOURCE);
        assertNull("Following leaves it out", home(new Item("nasa")));

        HiddenAccounts.homeRequestSource(HiddenAccounts.FAVORITES);
        HiddenAccounts.homeRequestSource(null);
        assertNull("no source reads as For you's", home(new Item("nasa")));

        HiddenAccounts.homeRequestSource(HiddenAccounts.FAVORITES);
        HiddenAccounts.homeRequestSource(7);
        assertNull("and so does one that isn't text", home(new Item("nasa")));

        HiddenAccounts.homeRequestSource(null);
        Map<String, String> extras = new LinkedHashMap<>();
        extras.put(HiddenAccounts.PAGINATION_SOURCE, HiddenAccounts.FAVORITES);
        HiddenAccounts.homeRequestExtras(extras);
        Item fromExtras = new Item("nasa");
        assertSame("the extras still say Favorites after it", fromExtras, home(fromExtras));
        assertFalse(String.join("\n", HookStatus.report()).contains("threw"));
    }

    /**
     * #1056: Keep hidden accounts' reels leaves a hidden account's reels and videos in Home and still
     * takes its photos and carousels out, and Keep hidden accounts' photos and carousels does the
     * opposite. Off, every post of theirs goes whatever its kind, and a kind neither switch names, or
     * a type that can't be read, goes as it always did. Other accounts' posts never change.
     */
    @Test
    public void eachKindSwitchKeepsOnlyItsKindOfAHiddenAccountsPosts() {
        signIn("1");
        HiddenAccounts.add("nasa");
        Map<Object, Integer> types = new IdentityHashMap<>();
        Item reel = new Item("nasa");
        Item photo = new Item("nasa");
        Item carousel = new Item("nasa");
        Item other = new Item("nasa");
        Item friend = new Item("cnn");
        types.put(reel, FeedSuggestions.VIDEO);
        types.put(photo, FeedSuggestions.PHOTO);
        types.put(carousel, FeedSuggestions.CAROUSEL);
        types.put(other, 0);
        types.put(friend, FeedSuggestions.PHOTO);
        ToIntFunction<Object> typeOf = types::get;
        Function<Object, Object> home = item -> FeedSuggestions.homeItem(item, typeOf, notLiked, authorOf);

        for (Item item : Arrays.asList(reel, photo, carousel, other)) assertNull("off, every kind goes", home.apply(item));
        assertSame(friend, home.apply(friend));
        assertFalse(String.join("\n", HookStatus.report()).contains(HiddenAccounts.KEPT_BY_KIND));

        Settings.HIDDEN_KEEP_REELS.save(true);
        assertSame("the reel stays", reel, home.apply(reel));
        assertNull("the photo goes", home.apply(photo));
        assertNull("the carousel goes", home.apply(carousel));
        assertNull("an unknown kind goes", home.apply(other));
        assertSame(friend, home.apply(friend));
        assertTrue(String.join("\n", HookStatus.report()).contains(HiddenAccounts.KEPT_BY_KIND + " 1"));

        Settings.HIDDEN_KEEP_REELS.save(false);
        Settings.HIDDEN_KEEP_POSTS.save(true);
        assertNull("the reel goes", home.apply(reel));
        assertSame("the photo stays", photo, home.apply(photo));
        assertSame("the carousel stays", carousel, home.apply(carousel));
        assertNull(home.apply(other));

        Settings.HIDDEN_KEEP_REELS.save(true);
        for (Item item : Arrays.asList(reel, photo, carousel)) assertSame("both on, each kind stays", item, home.apply(item));
        assertNull(home.apply(other));

        ToIntFunction<Object> unreadable = item -> {
            throw new IllegalStateException("no type");
        };
        assertNull("a type that can't be read leaves it hidden",
                FeedSuggestions.homeItem(new Item("nasa"), unreadable, notLiked, authorOf));
        assertTrue(String.join("\n", HookStatus.report()).contains("threw"));
    }

    /** A request with no parameters, or a paging source that isn't text, reads as For you's and never throws. */
    @Test
    public void anOddRequestReadsAsForYou() {
        signIn("1");
        HiddenAccounts.add("nasa");
        Settings.HIDDEN_IN_FAVORITES.save(true);
        asks(HiddenAccounts.FAVORITES);

        HiddenAccounts.homeRequest(null);
        assertNull(home(new Item("nasa")));

        asks(HiddenAccounts.FAVORITES);
        Map<String, Object> odd = new LinkedHashMap<>();
        odd.put(HiddenAccounts.PAGINATION_SOURCE, 7);
        HiddenAccounts.homeRequest(odd);
        assertNull(home(new Item("nasa")));
        assertFalse(String.join("\n", HookStatus.report()).contains("threw"));
    }

    /** The list is saved, so it's there after a restart, before and after Home's session comes back. */
    @Test
    public void theListSurvivesARestart() {
        signIn("1");
        HiddenAccounts.add("nasa");
        HiddenAccounts.add("esa");

        HiddenAccounts.resetForTests();
        assertEquals("before Home is set up, the saved account's list", Arrays.asList("nasa", "esa"), HiddenAccounts.saved());
        assertNull(home(new Item("esa")));

        signIn("1");
        assertEquals(Arrays.asList("nasa", "esa"), HiddenAccounts.saved());
        assertEquals("1", Settings.FEED_ACCOUNT.savedValue());
    }

    /** Each signed-in account keeps its own list; a name kept before any account was seen goes to the first account seen. */
    @Test
    public void eachAccountKeepsItsOwnList() {
        HiddenAccounts.add("first");
        assertEquals("settings shows it while no account is known", Collections.singletonList("first"), HiddenAccounts.saved());
        Item before = new Item("first");
        assertSame("it hides nothing for an account nobody has seen", before, home(before));

        signIn("1");
        assertEquals("the first account seen takes it", Collections.singletonList("first"), HiddenAccounts.saved());
        assertNull(home(new Item("first")));
        HiddenAccounts.add("nasa");
        signIn("2");
        assertTrue("account 2 has none of them", HiddenAccounts.saved().isEmpty());
        Item nasa = new Item("nasa");
        assertSame("account 2 didn't hide nasa", nasa, home(nasa));
        Item first = new Item("first");
        assertSame("nor the name kept before any account was seen", first, home(first));
        HiddenAccounts.add("esa");

        signIn("1");
        assertEquals(Arrays.asList("first", "nasa"), HiddenAccounts.saved());
        assertNull(home(new Item("nasa")));
        Item esa = new Item("esa");
        assertSame("account 1 didn't hide esa", esa, home(esa));

        HiddenAccounts.remove("first");
        signIn("2");
        assertEquals(Collections.singletonList("esa"), HiddenAccounts.saved());
    }

    /**
     * Instagram keeps one source for each session, so Home tells us the account every time it starts
     * and not only the first time for an account. A, then B, then A again has A's list back.
     */
    @Test
    public void switchingBackToAnEarlierAccountBringsItsListBack() {
        signIn("A");
        HiddenAccounts.add("nasa");
        signIn("B");
        HiddenAccounts.add("esa");
        Item nasa = new Item("nasa");
        assertSame("B doesn't hide nasa", nasa, home(nasa));
        assertNull(home(new Item("esa")));

        signIn("A");
        assertEquals(Collections.singletonList("nasa"), HiddenAccounts.saved());
        assertNull(home(new Item("nasa")));
        Item esa = new Item("esa");
        assertSame("A doesn't hide esa", esa, home(esa));
        assertEquals("the saved account follows the switch", "A", Settings.FEED_ACCOUNT.savedValue());

        signIn("A");
        assertEquals("the same account again changes nothing", Collections.singletonList("nasa"), HiddenAccounts.saved());
    }

    /** A name kept before any account was seen is never taken by a second account, only the first. */
    @Test
    public void aPendingNameIsTakenOnce() {
        HiddenAccounts.add("pending");
        signIn("1");
        signIn("2");
        assertTrue(HiddenAccounts.saved().isEmpty());
        signIn("1");
        assertEquals(Collections.singletonList("pending"), HiddenAccounts.saved());
    }

    /** Edits from two threads at once (the settings screen and a rebuild of it) each keep their name. */
    @Test
    public void concurrentEditsAreAllKept() throws Exception {
        signIn("1");
        int threads = 8, each = 150;
        java.util.concurrent.CyclicBarrier together = new java.util.concurrent.CyclicBarrier(threads);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        try {
            java.util.List<java.util.concurrent.Future<?>> done = new java.util.ArrayList<>();
            for (int t = 0; t < threads; t++) {
                final int worker = t;
                done.add(pool.submit(() -> {
                    together.await();
                    for (int i = 0; i < each; i++) HiddenAccounts.add("user" + worker + "_" + i);
                    return null;
                }));
            }
            for (java.util.concurrent.Future<?> f : done) f.get(60, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(threads * each, HiddenAccounts.saved().size());

        java.util.concurrent.CyclicBarrier again = new java.util.concurrent.CyclicBarrier(2);
        java.util.concurrent.ExecutorService two = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<?> adding = two.submit(() -> {
                again.await();
                for (int i = 0; i < each; i++) HiddenAccounts.add("late" + i);
                return null;
            });
            java.util.concurrent.Future<?> removing = two.submit(() -> {
                again.await();
                for (int i = 0; i < each; i++) HiddenAccounts.remove("user0_" + i);
                return null;
            });
            adding.get(60, java.util.concurrent.TimeUnit.SECONDS);
            removing.get(60, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            two.shutdownNow();
        }
        assertEquals(threads * each, HiddenAccounts.saved().size());
        assertTrue(HiddenAccounts.saved().contains("late" + (each - 1)));
        assertFalse(HiddenAccounts.saved().contains("user0_0"));
    }

    /** Paused, every post shows, and the list keeps what you chose. */
    @Test
    public void pausedAndUnreadyShowEveryPost() {
        signIn("1");
        HiddenAccounts.add("nasa");
        Item item = new Item("nasa");
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(item, home(item));
        assertEquals(Collections.singletonList("nasa"), HiddenAccounts.saved());
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertSame(item, home(item)));

        assertNull(home(item));
    }

    /** A session that can't say its account, or a throwing read, leaves the account as it was. */
    @Test
    public void aSessionThatCantSayLeavesTheAccount() {
        signIn("1");
        HiddenAccounts.homeSession(null, idOf);
        HiddenAccounts.homeSession(new Session(""), idOf);
        HiddenAccounts.homeSession(new Session("2"), session -> {
            throw new IllegalStateException("no user");
        });
        assertEquals("1", HiddenAccounts.current());
        assertNull("as built the stub can't say", HiddenAccounts.accountOf(new Session("3")));
        HiddenAccounts.homeSession(new Session("3"));
        assertEquals("1", HiddenAccounts.current());
        String missing = HookStatus.missing(FamilyNames.FEED_SUGGESTIONS).toString();
        assertTrue(missing, missing.contains("'home account'"));
    }

    @Test
    public void aThrowingAuthorReadKeepsThePostAndIsReported() {
        signIn("1");
        HiddenAccounts.add("nasa");
        Item item = new Item("nasa");
        assertSame(item, FeedSuggestions.homeItem(item, photo, notLiked, ignored -> {
            throw new IllegalStateException("the post went away");
        }));
        String missing = HookStatus.missing(FamilyNames.FEED_SUGGESTIONS).toString();
        assertTrue(missing, missing.contains("'hidden account'"));
    }

    /** The stub the patch fills answers null as built, so an unpatched Home keeps every post. */
    @Test
    public void asBuiltNoPostHasAnAuthor() {
        signIn("1");
        HiddenAccounts.add("nasa");
        Item item = new Item("nasa");
        assertNull(FeedSuggestions.author(item));
        assertSame(item, FeedSuggestions.homeItem(item));
    }

    /** A Home emptied by the list ends while a name is on it, and gets Instagram's answer back once it's empty. */
    @Test
    public void aHomeEmptiedByTheListEndsWhileANameIsOnIt() {
        signIn("1");
        HiddenAccounts.add("nasa");
        home(new Item("nasa"));
        assertEquals(1, FeedSuggestions.feedEnded(0));
        HiddenAccounts.remove("nasa");
        assertEquals(0, FeedSuggestions.feedEnded(0));
    }

    /** A post of a hidden type goes for its type; the list is asked only about what's left. */
    @Test
    public void besideATypeSwitchEachTakesOutItsOwn() {
        signIn("1");
        HiddenAccounts.add("nasa");
        Settings.HIDE_FEED_VIDEOS.save(true);
        assertNull(FeedSuggestions.homeItem(new Item("nasa"), item -> FeedSuggestions.VIDEO, notLiked, authorOf));
        assertEquals(0, authorReads);
        assertNull(home(new Item("nasa")));
        assertEquals(1, authorReads);
    }

    @Test
    public void theReportCountsTheHiddenAccountsPosts() {
        signIn("1");
        HiddenAccounts.add("nasa");
        home(new Item("nasa"));
        home(new Item("nasa"));
        home(new Item("esa"));
        String routes = FeedFilterCounters.report().toString();
        assertTrue(routes, routes.contains(HiddenAccounts.HIDDEN));
        String family = HookStatus.report().toString();
        assertTrue(family, family.contains(HiddenAccounts.REMOVED + " 2"));
    }
}
