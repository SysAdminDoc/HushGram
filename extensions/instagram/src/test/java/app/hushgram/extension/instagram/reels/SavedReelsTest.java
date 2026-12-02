/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.function.BiFunction;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Swipe through saved reels (#983): a Reels viewer opened from the saved feed comes back as the Saved
 * reels tab's, on the same reel and paging the collection the feed shows; anything else is left alone.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class SavedReelsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** Where a viewer was opened, named as Instagram's ClipsViewerSource constants are. */
    private enum Source { SAVE_COLLECTION, CLIPS_SAVED_TAB, CLIPS_HOME }

    /** A saved collection's type, named as Instagram's are. */
    private enum Kind { ALL_MEDIA_AUTO_COLLECTION, MEDIA }

    /** A viewer's builder: where it opens, its module, its reel and, built again, the collection it pages. */
    private static final class Builder {
        final Source source;
        final String module;
        final String reel;
        String collection;

        Builder(Source source, String module, String reel) {
            this.source = source;
            this.module = module;
            this.reel = reel;
        }
    }

    /** A saved feed's config: its collection's id and type. */
    private static final class Feed {
        final String id;
        final Kind kind;

        Feed(String id, Kind kind) {
            this.id = id;
            this.kind = kind;
        }
    }

    /** The contextual feed fragment, holding its feed's config. */
    private static final class Fragment {
        final Object feed;

        Fragment(Object feed) {
            this.feed = feed;
        }
    }

    private static final String COLLECTION = "1472593670886002";

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.SWIPE_SAVED_REELS.save(true);
        HookStatus.clear();
        readWith((builder, collection) -> {
            Builder saved = new Builder(Source.CLIPS_SAVED_TAB, null, ((Builder) builder).reel);
            saved.collection = collection;
            return saved;
        });
    }

    @After
    public void restore() {
        SavedReels.readWithBridges();
        SavedReels.opened(null);
        Settings.SWIPE_SAVED_REELS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    private static void readWith(BiFunction<Object, String, Object> viewers) {
        SavedReels.readWith(
                builder -> ((Builder) builder).source,
                builder -> ((Builder) builder).module,
                fragment -> ((Fragment) fragment).feed,
                feed -> feed instanceof Feed ? ((Feed) feed).id : null,
                feed -> feed instanceof Feed ? ((Feed) feed).kind : null,
                viewers);
    }

    private static Builder fromSavedFeed() {
        return new Builder(Source.SAVE_COLLECTION, SavedReels.SAVED_FEED_MODULE, "reel-2");
    }

    private static Object open(Object fragment, Object builder) {
        SavedReels.opening(fragment);
        return SavedReels.opened(builder);
    }

    /** How often [what] was counted for the saved reels family in the diagnostic report, 0 when never. */
    private static long counted(String what) {
        for (String line : HookStatus.report()) {
            int at = line.indexOf(what + " ");
            if (!line.startsWith(FamilyNames.SAVED_REELS_SWIPE) || at < 0) continue;
            int from = at + what.length() + 1;
            int to = from;
            while (to < line.length() && Character.isDigit(line.charAt(to))) to++;
            return Long.parseLong(line.substring(from, to));
        }
        return 0;
    }

    private static void assertSavedTab(Object opened, String collection) {
        assertTrue("built again", opened instanceof Builder);
        Builder saved = (Builder) opened;
        assertEquals("as the Saved reels tab's", Source.CLIPS_SAVED_TAB, saved.source);
        assertEquals("on the same reel", "reel-2", saved.reel);
        assertEquals("paging the feed's collection", collection, saved.collection);
    }

    /** The patch is in Manager's default selection, so its switch starts off and Instagram's viewer stands. */
    @Test
    public void theSwitchStartsOff() {
        Settings.SWIPE_SAVED_REELS.resetToDefault();
        assertFalse(Settings.SWIPE_SAVED_REELS.get());
        Builder builder = fromSavedFeed();
        assertSame(builder, open(new Fragment(new Feed(COLLECTION, Kind.MEDIA)), builder));
        assertEquals(0, counted(SavedReels.REOPENED));
    }

    @Test
    public void offLeavesTheSavedFeedsViewerAlone() {
        Settings.SWIPE_SAVED_REELS.save(false);
        Builder builder = fromSavedFeed();
        assertSame(builder, open(new Fragment(new Feed(COLLECTION, Kind.MEDIA)), builder));
        assertSame("a fragment without a feed isn't counted either", builder, open(new Fragment(null), builder));
        assertEquals(0, counted(SavedReels.REOPENED));
        assertEquals(0, counted(SavedReels.NO_COLLECTION));
    }

    @Test
    public void aCollectionsReelOpensAsTheSavedTabPagingThatCollection() {
        Builder builder = fromSavedFeed();
        Object opened = open(new Fragment(new Feed(COLLECTION, Kind.MEDIA)), builder);
        assertNotSame(builder, opened);
        assertSavedTab(opened, COLLECTION);
        assertEquals(1, counted(SavedReels.REOPENED));
        assertEquals(0, counted(SavedReels.NO_COLLECTION));
    }

    @Test
    public void allPostsReelOpensAsTheSavedTabPagingAllPosts() {
        assertSavedTab(open(new Fragment(new Feed(SavedReels.ALL_POSTS, Kind.ALL_MEDIA_AUTO_COLLECTION)), fromSavedFeed()),
                SavedReels.ALL_POSTS);
        assertSavedTab(open(new Fragment(new Feed(null, Kind.ALL_MEDIA_AUTO_COLLECTION)), fromSavedFeed()), SavedReels.ALL_POSTS);
        assertSavedTab(open(new Fragment(new Feed("", Kind.ALL_MEDIA_AUTO_COLLECTION)), fromSavedFeed()), SavedReels.ALL_POSTS);
        assertEquals("All posts without an id goes by its type", 3, counted(SavedReels.REOPENED));
    }

    @Test
    public void aCollectionWithoutAnIdKeepsInstagramsViewerAndIsCounted() {
        Builder builder = fromSavedFeed();
        assertSame(builder, open(new Fragment(new Feed(null, Kind.MEDIA)), builder));
        assertSame("a fragment without a feed config", builder, open(new Fragment(null), builder));
        assertSame("a feed config that isn't the saved feed's", builder, open(new Fragment("another feed"), builder));
        assertSame("no fragment", builder, open(null, builder));
        assertEquals(4, counted(SavedReels.NO_COLLECTION));
        assertEquals(0, counted(SavedReels.REOPENED));
    }

    @Test
    public void anotherModulesSaveCollectionViewerIsLeftAlone() {
        Builder builder = new Builder(Source.SAVE_COLLECTION, "feed_timeline", "reel-2");
        assertSame(builder, open(new Fragment(new Feed(COLLECTION, Kind.MEDIA)), builder));
        Builder noModule = new Builder(Source.SAVE_COLLECTION, null, "reel-2");
        assertSame(noModule, open(new Fragment(new Feed(COLLECTION, Kind.MEDIA)), noModule));
        assertEquals(0, counted(SavedReels.REOPENED));
        assertEquals(0, counted(SavedReels.NO_COLLECTION));
    }

    @Test
    public void anotherSourceIsLeftAlone() {
        for (Source source : new Source[] {Source.CLIPS_HOME, Source.CLIPS_SAVED_TAB, null}) {
            Builder builder = new Builder(source, SavedReels.SAVED_FEED_MODULE, "reel-2");
            assertSame(String.valueOf(source), builder, open(new Fragment(new Feed(COLLECTION, Kind.MEDIA)), builder));
        }
        assertEquals(0, counted(SavedReels.REOPENED));
    }

    /** The fragment is held from the factory's start to its answer only: a later answer doesn't see it. */
    @Test
    public void theFragmentIsHeldForOneAnswer() {
        Builder other = new Builder(Source.CLIPS_HOME, "clips_viewer", "reel-1");
        assertSame(other, open(new Fragment(new Feed(COLLECTION, Kind.MEDIA)), other));
        Builder builder = fromSavedFeed();
        assertSame("the next answer has no fragment", builder, SavedReels.opened(builder));
        assertEquals(1, counted(SavedReels.NO_COLLECTION));
    }

    @Test
    public void aSavedViewerThatCantBeBuiltKeepsInstagramsViewer() {
        readWith((builder, collection) -> null);
        Builder builder = fromSavedFeed();
        assertSame(builder, open(new Fragment(new Feed(COLLECTION, Kind.MEDIA)), builder));
        assertEquals(0, counted(SavedReels.REOPENED));
    }

    @Test
    public void aFailureKeepsInstagramsViewerAndIsReported() {
        readWith((builder, collection) -> {
            throw new IllegalStateException("no builder");
        });
        Builder builder = fromSavedFeed();
        assertSame(builder, open(new Fragment(new Feed(COLLECTION, Kind.MEDIA)), builder));
        boolean reported = false;
        for (String line : HookStatus.report()) reported |= line.contains("saved reels viewer") && line.contains("threw");
        assertTrue("reported: " + HookStatus.report(), reported);
    }

    /** The bridges the patch hasn't written answer nothing, so an unpatched build changes no viewer. */
    @Test
    public void theUnwrittenBridgesLeaveTheViewerAlone() {
        SavedReels.readWithBridges();
        Builder builder = fromSavedFeed();
        assertSame(builder, open(new Fragment(new Feed(COLLECTION, Kind.MEDIA)), builder));
        assertEquals(0, counted(SavedReels.REOPENED));
    }
}
