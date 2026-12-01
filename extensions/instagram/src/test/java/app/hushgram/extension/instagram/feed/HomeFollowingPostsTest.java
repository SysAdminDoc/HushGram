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
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Only accounts you follow's post filter (#952): which of Home's posts go, and whose say counts. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class HomeFollowingPostsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** A user as the stubs see it: an id and what its friendship status says. */
    private static final class User {
        final String id;
        final int following;

        User(String id, int following) {
            this.id = id;
            this.following = following;
        }
    }

    /** A feed item carrying a post by [user], with [coauthors]. */
    private static final class Item {
        final User user;
        final List<User> coauthors;

        Item(User user, User... coauthors) {
            this.user = user;
            this.coauthors = Arrays.asList(coauthors);
        }
    }

    private int reads;
    private final ToIntFunction<Object> followingOf = item -> {
        reads++;
        Item post = (Item) item;
        return FeedSuggestions.postFollowing(post, p -> ((Item) p).user, p -> ((Item) p).coauthors,
                user -> ((User) user).following);
    };

    @Before
    public void start() {
        clear();
    }

    @After
    public void restore() {
        Settings.ONLY_FOLLOWING.resetToDefault();
        Settings.START_ON_FOLLOWING.resetToDefault();
        clear();
    }

    private void clear() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        FeedSuggestions.typesTookOut = false;
        FeedSuggestions.tookOut = false;
        HiddenAccounts.resetForTests();
        HookStatus.clear();
        FeedFilterCounters.clear();
    }

    private Object home(Object item) {
        return FeedSuggestions.homeItem(item, ignored -> FeedSuggestions.PHOTO, ignored -> 0, ignored -> null,
                ignored -> null, ignored -> FeedSuggestions.UNSAID, ignored -> null, ignored -> null, followingOf);
    }

    private static User followed(String id) {
        return new User(id, FeedSuggestions.FOLLOWING);
    }

    private static User notFollowed(String id) {
        return new User(id, FeedSuggestions.NOT_FOLLOWING);
    }

    @Test
    public void offReadsNothingAndKeepsEveryPost() {
        assertFalse(Settings.ONLY_FOLLOWING.get());
        Item stranger = new Item(notFollowed("1"));
        assertSame(stranger, home(stranger));
        assertEquals(0, reads);
        assertFalse(FeedSuggestions.typesTookOut);
    }

    /** On, with Start Home on Following off too (#925), a post from an account you don't follow goes. */
    @Test
    public void onTakesOutPostsFromAccountsYouDontFollow() {
        Settings.START_ON_FOLLOWING.save(false);
        Settings.ONLY_FOLLOWING.save(true);
        assertNull(home(new Item(notFollowed("1"))));
        assertTrue(FeedSuggestions.typesTookOut);
        assertTrue(String.join("\n", HookStatus.report()),
                String.join("\n", HookStatus.report()).contains(FeedSuggestions.NOT_FOLLOWED_REMOVED + " 1"));

        Item friend = new Item(followed("2"));
        assertSame(friend, home(friend));
        Item unsaid = new Item(new User("3", FeedSuggestions.UNSAID));
        assertSame("a post whose author doesn't say stays", unsaid, home(unsaid));
        assertNull(home(null));
    }

    /** A collab or repost stays when you follow any of its authors, and goes when none of them is followed. */
    @Test
    public void aCoauthorYouFollowKeepsThePost() {
        Settings.ONLY_FOLLOWING.save(true);
        Item collab = new Item(notFollowed("1"), notFollowed("2"), followed("3"));
        assertSame(collab, home(collab));
        assertNull(home(new Item(notFollowed("1"), notFollowed("2"))));
        Item quiet = new Item(new User("1", FeedSuggestions.UNSAID), notFollowed("2"));
        assertNull("one author says not and none says yes", home(quiet));
    }

    /** Favorites holds only accounts you picked, so a page of it reads no author. */
    @Test
    public void favoritesKeepsItsPosts() {
        Settings.ONLY_FOLLOWING.save(true);
        Item stranger = new Item(notFollowed("1"));
        HiddenAccounts.homeRequest(Map.of(HiddenAccounts.PAGINATION_SOURCE, HiddenAccounts.FAVORITES));
        assertSame(stranger, home(stranger));
        assertEquals(0, reads);
        HiddenAccounts.homeRequest(Map.of());
        assertNull(home(stranger));
    }

    /** Your own post answers as followed, whatever its friendship status says, since no follow covers it. */
    @Test
    public void yourOwnPostsCountAsFollowed() {
        ToIntFunction<Object> says = user -> ((User) user).following;
        assertEquals(FeedSuggestions.FOLLOWING, FeedSuggestions.followingOrYou(notFollowed("42"), "42",
                user -> ((User) user).id, says));
        assertEquals(FeedSuggestions.NOT_FOLLOWING, FeedSuggestions.followingOrYou(notFollowed("41"), "42",
                user -> ((User) user).id, says));
        assertEquals("no account seen yet", FeedSuggestions.NOT_FOLLOWING, FeedSuggestions.followingOrYou(
                notFollowed("42"), "", user -> ((User) user).id, says));
        assertEquals("no id", FeedSuggestions.NOT_FOLLOWING, FeedSuggestions.followingOrYou(notFollowed("42"), "42",
                user -> null, says));
        assertEquals(FeedSuggestions.UNSAID, FeedSuggestions.followingOrYou(new User("7", FeedSuggestions.UNSAID), "42",
                user -> ((User) user).id, says));
    }

    /** As built, the stubs say nothing, so an unpatched build keeps every post. */
    @Test
    public void theStubsSayNothingAsBuilt() {
        Settings.ONLY_FOLLOWING.save(true);
        assertEquals(0, FeedSuggestions.following(new Object()));
        assertNull(FeedSuggestions.userId(new Object()));
        assertEquals(FeedSuggestions.UNSAID, FeedSuggestions.itemFollowing(new Object()));
        Object item = new Object();
        assertSame(item, FeedSuggestions.homeItem(item, ignored -> FeedSuggestions.PHOTO));
    }

    /** Something thrown while reading keeps the post and is reported. */
    @Test
    public void aFailureKeepsThePost() {
        Settings.ONLY_FOLLOWING.save(true);
        Item stranger = new Item(notFollowed("1"));
        Object kept = FeedSuggestions.homeItem(stranger, ignored -> FeedSuggestions.PHOTO, ignored -> 0, ignored -> null,
                ignored -> null, ignored -> FeedSuggestions.UNSAID, ignored -> null, ignored -> null, ignored -> {
                    throw new IllegalStateException("moved");
                });
        assertSame(stranger, kept);
        assertFalse(FeedSuggestions.typesTookOut);
        assertTrue(HookStatus.missing(FamilyNames.FEED_SUGGESTIONS).toString().contains(FeedSuggestions.NOT_FOLLOWED));
    }
}
