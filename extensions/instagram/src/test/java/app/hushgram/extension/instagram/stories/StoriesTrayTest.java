/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import com.instagram.model.reels.ReelResponseItem;
import com.instagram.model.reels.ReelResponseItemIntf;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLog;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** What Hide suggested stories takes out of Home's stories tray, and when it hides the tray. */
@RunWith(RobolectricTestRunner.class)
public class StoriesTrayTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** Named like 450's reel types. */
    enum ReelType {
        USER_REEL, HIGHLIGHT_REEL, SUGGESTED_USER, SUGGESTED_USER_REEL, SUGGESTED_CREATOR_REEL, HIGHLIGHT_REWIND_REEL,
        MEMORY_REEL, MY_WEEK_REEL, END_OF_YEAR, FOLLOW_VERSARIES, BIRTHDAY_HIGHLIGHTS, PROMPT_STICKER_REEL
    }

    /** A tray item keeping its reel type in an enum field, as 449's ReelResponseItem does. */
    static final class TrayItem {
        final ReelType reelType;

        TrayItem(ReelType reelType) {
            this.reelType = reelType;
        }
    }

    @Test
    public void suggestedStoriesAreTakenOut() {
        assertNull(StoriesTray.filter(new TrayItem(ReelType.SUGGESTED_USER_REEL)));
        assertNull(StoriesTray.filter(new TrayItem(ReelType.SUGGESTED_USER)));
        assertNull(StoriesTray.filter(new TrayItem(ReelType.SUGGESTED_CREATOR_REEL)));
    }

    @Test
    public void storiesFromAccountsYouFollowStay() {
        TrayItem followed = new TrayItem(ReelType.USER_REEL);
        TrayItem highlight = new TrayItem(ReelType.HIGHLIGHT_REEL);
        assertSame(followed, StoriesTray.filter(followed));
        assertSame(highlight, StoriesTray.filter(highlight));
        assertNull(StoriesTray.filter(null));
    }

    @Test
    public void withTheSwitchOffSuggestedStoriesStay() {
        Settings.HIDE_SUGGESTED_STORIES.save(false);
        try {
            TrayItem suggested = new TrayItem(ReelType.SUGGESTED_USER_REEL);
            assertSame(suggested, StoriesTray.filter(suggested));
        } finally {
            Settings.HIDE_SUGGESTED_STORIES.save(true);
        }
    }

    /** Rewinds and recaps stay until their own switches, off to start, are turned on, each for its own kind. */
    @Test
    public void rewindsAndRecapsGoOnlyWithTheirSwitches() {
        ReelType[] recaps = {ReelType.MEMORY_REEL, ReelType.MY_WEEK_REEL, ReelType.END_OF_YEAR, ReelType.FOLLOW_VERSARIES,
                ReelType.BIRTHDAY_HIGHLIGHTS};
        TrayItem rewind = new TrayItem(ReelType.HIGHLIGHT_REWIND_REEL);
        assertFalse(Settings.HIDE_STORY_REWINDS.get());
        assertFalse(Settings.HIDE_STORY_RECAPS.get());
        assertSame(rewind, StoriesTray.filter(rewind));
        for (ReelType kind : recaps) {
            TrayItem recap = new TrayItem(kind);
            assertSame(kind.name(), recap, StoriesTray.filter(recap));
        }

        Settings.HIDE_STORY_REWINDS.save(true);
        try {
            assertNull(StoriesTray.filter(rewind));
            TrayItem memory = new TrayItem(ReelType.MEMORY_REEL);
            assertSame("a recap went with the rewinds", memory, StoriesTray.filter(memory));
        } finally {
            Settings.HIDE_STORY_REWINDS.save(false);
        }

        Settings.HIDE_STORY_RECAPS.save(true);
        try {
            for (ReelType kind : recaps) assertNull(kind.name(), StoriesTray.filter(new TrayItem(kind)));
            assertSame("a rewind went with the recaps", rewind, StoriesTray.filter(rewind));
            TrayItem story = new TrayItem(ReelType.USER_REEL);
            TrayItem prompt = new TrayItem(ReelType.PROMPT_STICKER_REEL);
            assertSame(story, StoriesTray.filter(story));
            assertSame("a story someone posted", prompt, StoriesTray.filter(prompt));
        } finally {
            Settings.HIDE_STORY_RECAPS.save(false);
        }
    }

    /** Stop loading stories and highlights drops every item, yours included, and the reels left to fetch, while it's on. */
    @Test
    public void stopLoadingStoriesDropsEveryItemAndTheReelsLeftToFetch() {
        ArrayList<Object> ids = new ArrayList<>(Arrays.asList("1", "2"));
        TrayItem story = new TrayItem(ReelType.USER_REEL);
        assertFalse(Settings.STOP_LOADING_STORIES.get());
        assertSame(story, StoriesTray.filter(story));
        assertSame(ids, StoriesTray.remaining(ids));

        Settings.STOP_LOADING_STORIES.save(true);
        try {
            for (ReelType kind : ReelType.values()) assertNull(kind.name(), StoriesTray.filter(new TrayItem(kind)));
            assertTrue(StoriesTray.remaining(ids).isEmpty());
            assertEquals("the list Instagram read is left as it was", 2, ids.size());
            assertNull(StoriesTray.remaining(null));
        } finally {
            Settings.STOP_LOADING_STORIES.save(false);
        }
        assertSame(story, StoriesTray.filter(story));
    }

    /** One entry of the tray Instagram stores on the phone: the item, and when it came, as 457's store keeps it. */
    static final class StoredEntry {
        final long fetched = 1L;
        final ReelResponseItem item;

        StoredEntry(ReelType reelType) {
            item = reelType == null ? null : new ReelResponseItem(reelType);
        }
    }

    /**
     * The tray a cold start reads back from the phone loses what the switches take out, the way the
     * network's tray does, so a tray kept by a paused start shows no suggested rings (#991).
     */
    @Test
    public void theStoredTrayLosesSuggestedStoriesAsItIsReadBack() {
        StoredEntry followed = new StoredEntry(ReelType.USER_REEL);
        StoredEntry suggested = new StoredEntry(ReelType.SUGGESTED_USER);
        StoredEntry highlight = new StoredEntry(ReelType.HIGHLIGHT_REEL);
        StoredEntry creator = new StoredEntry(ReelType.SUGGESTED_CREATOR_REEL);
        List<Object> stored = Collections.unmodifiableList(Arrays.asList(followed, suggested, highlight, creator));
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();

        assertEquals(Arrays.asList(followed, highlight), StoriesTray.stored(stored));
        assertEquals("the list Instagram read is left as it was", 4, stored.size());
        assertTrue(logged("Stories tray: took out a SUGGESTED_USER item"));
        assertTrue(logged("Stories tray: the tray stored on the phone lost 2 items"));
        List<Object> kept = Arrays.asList(followed, highlight);
        assertSame("nothing to take out", kept, StoriesTray.stored(kept));
        assertEquals("an item stored bare", Collections.emptyList(),
                StoriesTray.stored(Collections.singletonList(new ReelResponseItem(ReelType.SUGGESTED_USER_REEL))));
        assertNull(StoriesTray.stored(null));
    }

    /** With the switch off, or paused, the stored tray is Instagram's, and a paused read logs nothing. */
    @Test
    public void theStoredTrayIsInstagramsWithTheSwitchOffOrPaused() {
        List<Object> stored = Arrays.asList(new StoredEntry(ReelType.USER_REEL), new StoredEntry(ReelType.SUGGESTED_USER));
        Settings.HIDE_SUGGESTED_STORIES.save(false);
        assertSame(stored, StoriesTray.stored(stored));
        Settings.HIDE_SUGGESTED_STORIES.save(true);

        BaseSettings.DEBUG.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        ShadowLog.reset();
        assertSame(stored, StoriesTray.stored(stored));
        assertFalse(logged("Stories tray"));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertEquals("the switch outlives the pause", 1, StoriesTray.stored(stored).size());
    }

    /** An entry with no item, or one the store keeps some other way, stays. */
    @Test
    public void aStoredEntryWithoutAnItemStays() {
        StoredEntry empty = new StoredEntry(null);
        Object other = new Object();
        StoredEntry suggested = new StoredEntry(ReelType.SUGGESTED_USER);
        assertEquals(Arrays.asList(empty, other), StoriesTray.stored(Arrays.asList(empty, other, suggested)));
    }

    /** One entry as 458's store keeps it: the item typed by the interface every tray item answers to. */
    static final class TypedByInterfaceEntry {
        final long fetched = 1L;
        final ReelResponseItemIntf item;

        TypedByInterfaceEntry(ReelResponseItemIntf item) {
            this.item = item;
        }
    }

    /** A tray item of some other class answering to the interface, which keeps no reel type to read. */
    static final class OtherTrayItem implements ReelResponseItemIntf {
    }

    /**
     * 458's store types an entry's item by the interface, and its stored tray loses the same items.
     * An item of a class the filter can't read a kind from stays, as does an entry with no item.
     */
    @Test
    public void aStoredEntryTypedByTheItemsInterfaceIsReadToo() {
        TypedByInterfaceEntry followed = new TypedByInterfaceEntry(new ReelResponseItem(ReelType.USER_REEL));
        TypedByInterfaceEntry suggested = new TypedByInterfaceEntry(new ReelResponseItem(ReelType.SUGGESTED_USER));
        TypedByInterfaceEntry other = new TypedByInterfaceEntry(new OtherTrayItem());
        TypedByInterfaceEntry empty = new TypedByInterfaceEntry(null);
        StoredEntry older = new StoredEntry(ReelType.SUGGESTED_USER);

        assertEquals(Arrays.asList(followed, other, empty),
                StoriesTray.stored(Arrays.asList(followed, suggested, other, empty, older)));
    }

    /** Some other enum a tray item also carries. */
    enum Shape { CIRCLE, CARD }

    static final class TwoEnums {
        final Shape shape = Shape.CARD;
        final ReelType reelType;

        TwoEnums(ReelType reelType) {
            this.reelType = reelType;
        }
    }

    /** Every item read is counted by its reel type, one no switch covers too, and never by the other enum. */
    @Test
    public void everyReelTypeReadIsCounted() {
        FeedFilterCounters.snapshotAndClear();
        StoriesTray.filter(new TwoEnums(ReelType.PROMPT_STICKER_REEL));
        StoriesTray.filter(new TwoEnums(ReelType.PROMPT_STICKER_REEL));
        StoriesTray.filter(new TrayItem(ReelType.USER_REEL));

        String report = FeedFilterCounters.report().toString();
        assertTrue(report, report.contains(StoriesTray.KINDS_ROUTE));
        assertTrue(report, report.contains("PROMPT_STICKER_REEL 2"));
        assertTrue(report, report.contains("USER_REEL 1"));
        assertFalse(report, report.contains("CARD"));
    }

    /** The whole tray stays until its own switch, off to start, is turned on. */
    @Test
    public void theTrayStaysUntilItsSwitchIsOn() {
        assertFalse(StoriesTray.hideTray());
        Settings.HIDE_STORIES_TRAY.save(true);
        try {
            assertTrue(StoriesTray.hideTray());
        } finally {
            Settings.HIDE_STORIES_TRAY.save(false);
        }
    }

    /** #357: the floating tray stays in the feed while Keep the Stories tray in the feed or Hide the Stories tray is on. */
    @Test
    public void theTrayFloatsUntilOneOfItsSwitchesIsOn() {
        assertFalse(StoriesTray.keepTrayOutOfOverlay("in_session"));
        Settings.KEEP_TRAY_IN_FEED.save(true);
        try {
            assertTrue(StoriesTray.keepTrayOutOfOverlay("in_session"));
            assertFalse("keeping the tray in the feed doesn't hide its row", StoriesTray.hideTray());
        } finally {
            Settings.KEEP_TRAY_IN_FEED.save(false);
        }
        Settings.HIDE_STORIES_TRAY.save(true);
        try {
            assertTrue(StoriesTray.keepTrayOutOfOverlay("in_session"));
        } finally {
            Settings.HIDE_STORIES_TRAY.save(false);
        }
        assertFalse(StoriesTray.keepTrayOutOfOverlay("in_session"));
    }

    /**
     * #677: Instagram slides the floating tray away with the header's own scroll, which Keep Home's top bar holds
     * still, so the tray stuck under the bar. While that switch is on the tray stays in its row, and it still shows.
     */
    @Test
    public void aKeptTopBarKeepsTheTrayInTheFeed() {
        assertFalse(Settings.KEEP_HOME_TOP_BAR.get());
        Settings.KEEP_HOME_TOP_BAR.save(true);
        try {
            assertTrue(StoriesTray.keepTrayOutOfOverlay("in_session"));
            assertFalse("keeping the top bar doesn't hide the tray's row", StoriesTray.hideTray());
        } finally {
            Settings.KEEP_HOME_TOP_BAR.save(false);
        }
        assertFalse(StoriesTray.keepTrayOutOfOverlay("in_session"));
    }

    /**
     * #1163: Instagram floats the tray as you come back only over a feed it didn't reload, and Keep your place in
     * Home stops every reload, so every return floated it over the kept post. On a return the tray stays in its row
     * while that switch is on. A quick scroll up still floats it, and so does a return with the switch off.
     */
    @Test
    public void keepingYourPlaceKeepsTheTrayInTheFeedOnAReturn() {
        assertFalse(Settings.KEEP_HOME_PLACE.get());
        assertFalse(StoriesTray.keepTrayOutOfOverlay(StoriesTray.WARM_START));
        Settings.KEEP_HOME_PLACE.save(true);
        try {
            assertTrue(StoriesTray.keepTrayOutOfOverlay("warm_start"));
            assertFalse("a quick scroll up", StoriesTray.keepTrayOutOfOverlay("in_session"));
            assertFalse("a reason Instagram didn't give", StoriesTray.keepTrayOutOfOverlay(null));
            assertFalse("keeping your place doesn't hide the tray's row", StoriesTray.hideTray());
        } finally {
            Settings.KEEP_HOME_PLACE.save(false);
        }
        assertFalse(StoriesTray.keepTrayOutOfOverlay("warm_start"));
    }

    /** A tray item's owner, standing in for Instagram's User. */
    static final class Owner {
        final String id;
        final Boolean verified;

        Owner(String id, Boolean verified) {
            this.id = id;
            this.verified = verified;
        }
    }

    /** A story of [owner]'s, which {@link #badged} reads the way the patch's stubs read a ReelResponseItem. */
    static final class OwnedItem {
        final ReelType reelType;
        final Owner owner;

        OwnedItem(ReelType reelType, Owner owner) {
            this.reelType = reelType;
            this.owner = owner;
        }
    }

    private static Object badged(Object item) {
        return StoriesTray.filter(item, it -> it instanceof OwnedItem ? ((OwnedItem) it).owner : null,
                owner -> ((Owner) owner).verified, owner -> ((Owner) owner).id);
    }

    /**
     * #340: with Filter the Stories tray by verified accounts on, Only accounts that aren't
     * verified takes out the stories of verified owners and keeps the rest; Only verified accounts
     * the reverse. Off to start, every story stays.
     */
    @Test
    public void theBadgeChoiceKeepsOnlyItsOwnersStories() {
        OwnedItem brand = new OwnedItem(ReelType.USER_REEL, new Owner("1", true));
        OwnedItem friend = new OwnedItem(ReelType.USER_REEL, new Owner("2", false));
        assertFalse(Settings.FILTER_TRAY_BY_BADGE.get());
        assertEquals(TrayBadge.UNVERIFIED, Settings.TRAY_BADGE.get());
        assertSame(brand, badged(brand));
        assertSame(friend, badged(friend));

        Settings.FILTER_TRAY_BY_BADGE.save(true);
        try {
            assertNull(badged(brand));
            assertSame(friend, badged(friend));
            Settings.TRAY_BADGE.save(TrayBadge.VERIFIED);
            assertSame(brand, badged(brand));
            assertNull(badged(friend));
        } finally {
            Settings.FILTER_TRAY_BY_BADGE.save(false);
            Settings.TRAY_BADGE.resetToDefault();
        }
    }

    /**
     * Your own story stays whichever badge it has, and so does a story whose owner, badge or id
     * Instagram didn't send. Only an account's story is read: a suggested one still goes by its own
     * switch, and a highlight or a card stays.
     */
    @Test
    public void yourOwnStoryAndUnknownOwnersStay() {
        Settings.FEED_ACCOUNT.save("7");
        Settings.FILTER_TRAY_BY_BADGE.save(true);
        Settings.TRAY_BADGE.save(TrayBadge.VERIFIED);
        try {
            OwnedItem own = new OwnedItem(ReelType.USER_REEL, new Owner("7", false));
            OwnedItem noBadge = new OwnedItem(ReelType.USER_REEL, new Owner("3", null));
            OwnedItem noId = new OwnedItem(ReelType.USER_REEL, new Owner("", false));
            OwnedItem noOwner = new OwnedItem(ReelType.USER_REEL, null);
            OwnedItem highlight = new OwnedItem(ReelType.HIGHLIGHT_REEL, new Owner("4", false));
            OwnedItem prompt = new OwnedItem(ReelType.PROMPT_STICKER_REEL, new Owner("5", false));
            for (OwnedItem kept : new OwnedItem[]{own, noBadge, noId, noOwner, highlight, prompt}) {
                assertSame(kept.reelType.name(), kept, badged(kept));
            }
            assertNull("a suggested story still goes", badged(new OwnedItem(ReelType.SUGGESTED_USER_REEL, new Owner("6", true))));
        } finally {
            Settings.FILTER_TRAY_BY_BADGE.save(false);
            Settings.TRAY_BADGE.resetToDefault();
            Settings.FEED_ACCOUNT.resetToDefault();
        }
    }

    /** Paused, the switch reads off and every story stays; the choice outlives the pause. */
    @Test
    public void pausedEveryStoryStays() {
        OwnedItem brand = new OwnedItem(ReelType.USER_REEL, new Owner("1", true));
        Settings.FILTER_TRAY_BY_BADGE.save(true);
        try {
            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertSame(brand, badged(brand));
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
            assertNull(badged(brand));
        } finally {
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
            Settings.FILTER_TRAY_BY_BADGE.save(false);
        }
    }

    /** A live broadcast stays until Hide lives in the Stories tray, off to start, is turned on (#886). */
    @Test
    public void livesGoOnlyWithTheirSwitch() {
        Object broadcast = new Object();
        assertFalse(Settings.HIDE_TRAY_LIVE.get());
        assertSame(broadcast, StoriesTray.live(broadcast));
        assertNull(StoriesTray.live(null));
        Settings.HIDE_TRAY_LIVE.save(true);
        try {
            FeedFilterCounters.snapshotAndClear();
            assertNull(StoriesTray.live(broadcast));
            assertNull(StoriesTray.live(null));
            String report = FeedFilterCounters.report().toString();
            assertTrue(report, report.contains(StoriesTray.LIVE_ROUTE));
            assertTrue(report, report.contains(StoriesTray.LIVE + " 1"));
            // A story item isn't a broadcast, and this switch leaves the stories alone.
            TrayItem story = new TrayItem(ReelType.USER_REEL);
            assertSame(story, StoriesTray.filter(story));
        } finally {
            Settings.HIDE_TRAY_LIVE.save(false);
        }
    }

    /** Paused, Hide lives in the Stories tray reads off and every live broadcast stays. */
    @Test
    public void pausedEveryLiveStays() {
        Object broadcast = new Object();
        Settings.HIDE_TRAY_LIVE.save(true);
        try {
            BaseSettings.PAUSED.save(true);
            PauseForTests.pause(HushgramPause.Reason.SWITCH);
            assertSame(broadcast, StoriesTray.live(broadcast));
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
            assertNull(StoriesTray.live(broadcast));
        } finally {
            BaseSettings.PAUSED.save(false);
            PauseForTests.resume();
            Settings.HIDE_TRAY_LIVE.save(false);
        }
    }

    /** A reel in a viewer's list that's a suggested account's with no stories, the kind Instagram's viewer closes on. */
    private static final Object EMPTY = new Object();

    /** A story viewer whose list holds [list]: null for a reel that's missing. */
    private static StoriesTray.ViewerReels viewerOf(Object... list) {
        return new StoriesTray.ViewerReels() {
            @Override
            public int count(Object viewer) {
                return list.length;
            }

            @Override
            public Object reelAt(Object viewer, int at) {
                return list[at];
            }

            @Override
            public boolean emptySuggested(Object reel) {
                return reel == EMPTY;
            }
        };
    }

    private static boolean logged(String text) {
        for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
            if (item.msg != null && item.msg.contains(text)) return true;
        }
        return false;
    }

    private static String trayStatus() {
        for (String line : HookStatus.report()) {
            if (line.startsWith(FamilyNames.STORIES_TRAY + ":")) return line;
        }
        return "";
    }

    @After
    public void restoreTheViewer() {
        StoriesTray.viewerReels = StoriesTray.VIEWER;
        Settings.HIDE_SUGGESTED_STORIES.resetToDefault();
        BaseSettings.DEBUG.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /**
     * With Hide suggested stories on, the viewer goes on past reels with no stories to the next one
     * with some, where Instagram closes it halfway through the tray (#991). Each time is logged with
     * what the next reel was, no ids, and counted.
     */
    @Test
    public void theViewerGoesPastReelsWithNoStories() {
        Settings.HIDE_SUGGESTED_STORIES.save(true);
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        HookStatus.clear();
        Object viewer = new Object();
        StoriesTray.viewerReels = viewerOf(new Object(), new Object(), EMPTY, EMPTY, new Object(), new Object());
        assertEquals(4, StoriesTray.nextReel(viewer, 2));
        StoriesTray.viewerReels = viewerOf(new Object(), null, new Object());
        assertEquals(2, StoriesTray.nextReel(viewer, 1));

        assertTrue(logged("Story viewer went past 2 reels with no stories: the next reel was a suggested account's with no stories"));
        assertTrue(logged("Story viewer went past 1 reel with no stories: the next reel was missing"));
        String line = trayStatus();
        assertTrue(line, line.contains(StoriesTray.WENT_PAST + " 2"));
        assertFalse(line, line.contains(StoriesTray.CLOSED_EARLY));
    }

    /** With the switch off the viewer closes as Instagram has it, and the close is logged and counted as one with stories left. */
    @Test
    public void withTheSwitchOffTheViewerClosesWithStoriesLeft() {
        Settings.HIDE_SUGGESTED_STORIES.save(false);
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        HookStatus.clear();
        StoriesTray.viewerReels = viewerOf(new Object(), EMPTY, EMPTY, new Object());
        assertEquals(-1, StoriesTray.nextReel(new Object(), 1));

        assertTrue(logged("Story viewer closed with stories left: the next reel is a suggested account's with no stories, 2 reels after it"));
        String line = trayStatus();
        assertTrue(line, line.contains(StoriesTray.CLOSED_EARLY + " 1"));
        assertFalse(line, line.contains(StoriesTray.WENT_PAST));
    }

    /** With no later reel holding stories, the viewer closes either way: it was the end of the tray. */
    @Test
    public void withNoLaterStoriesTheViewerCloses() {
        Settings.HIDE_SUGGESTED_STORIES.save(true);
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        HookStatus.clear();
        StoriesTray.viewerReels = viewerOf(new Object(), EMPTY, null, EMPTY);
        assertEquals(-1, StoriesTray.nextReel(new Object(), 1));

        assertTrue(logged("Story viewer closed: the next reel is a suggested account's with no stories, and none of the 2 after it has stories"));
        String line = trayStatus();
        assertTrue(line, line.contains(StoriesTray.CLOSED_AT_END + " 1"));
        assertFalse(line, line.contains(StoriesTray.WENT_PAST));
    }

    /** Paused, or with no viewer, the viewer closes as Instagram has it, and nothing is logged or counted. */
    @Test
    public void pausedTheViewerClosesAsInstagramHasIt() {
        Settings.HIDE_SUGGESTED_STORIES.save(true);
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        HookStatus.clear();
        StoriesTray.viewerReels = viewerOf(new Object(), EMPTY, new Object());
        assertEquals(-1, StoriesTray.nextReel(null, 1));
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(-1, StoriesTray.nextReel(new Object(), 1));

        assertFalse(logged("Story viewer"));
        assertEquals("", trayStatus());
    }

    /** A viewer read that throws closes the viewer as Instagram has it and is reported, never thrown on. */
    @Test
    public void aViewerReadThatThrowsClosesAsInstagramHasIt() {
        Settings.HIDE_SUGGESTED_STORIES.save(true);
        HookStatus.clear();
        StoriesTray.viewerReels = new StoriesTray.ViewerReels() {
            @Override
            public int count(Object viewer) {
                return 3;
            }

            @Override
            public Object reelAt(Object viewer, int at) {
                throw new IllegalStateException("moved");
            }

            @Override
            public boolean emptySuggested(Object reel) {
                return false;
            }
        };
        assertEquals(-1, StoriesTray.nextReel(new Object(), 1));
        String report = String.join("\n", HookStatus.report());
        assertTrue(report, report.contains("a working 'story viewer next reel' hook (it threw java.lang.IllegalStateException)"));
    }

    /** As built, before the patch writes the viewer stubs, the viewer has no reels to go on to and closes. */
    @Test
    public void unpatchedViewerStubsLetTheViewerClose() {
        Object viewer = new Object();
        assertEquals(0, StoriesTray.viewerReelCount(viewer));
        assertNull(StoriesTray.viewerReelAt(viewer, 0));
        assertFalse(StoriesTray.emptySuggestedReel(new Object()));
        Settings.HIDE_SUGGESTED_STORIES.save(true);
        assertEquals(-1, StoriesTray.nextReel(viewer, 2));
    }

    /** As built, before the patch writes the stubs, nothing is known about an owner and every story stays. */
    @Test
    public void unpatchedStubsKeepEveryStory() {
        assertNull(StoriesTray.trayOwner(new Object()));
        assertNull(StoriesTray.userVerified(new Object()));
        assertNull(StoriesTray.userId(new Object()));
        Settings.FILTER_TRAY_BY_BADGE.save(true);
        try {
            TrayItem story = new TrayItem(ReelType.USER_REEL);
            assertSame(story, StoriesTray.filter(story));
        } finally {
            Settings.FILTER_TRAY_BY_BADGE.save(false);
        }
    }
}
