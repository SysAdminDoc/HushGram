/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.View;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLog;

import kotlin.jvm.functions.Function1;

import app.hushgram.extension.instagram.feed.FeedItemKinds;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Download button on reels (#178): the icon joins the column beside a reel only with its switch and
 * Download on reels on, only on a reel with something to save, and a tap saves the reel the column
 * shows at that moment through the menu's own save.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelDownloadButtonTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private final ReelDownloadButton.Actions originalActions = ReelDownloadButton.actions;
    private final ReelDownloadButton.Bridge originalBridge = ReelDownloadButton.bridge;
    private final Recorder recorder = new Recorder();
    private final FakeBridge bridge = new FakeBridge();
    private Activity activity;

    /** A reel's kinds, as Instagram's enum names them. */
    enum Kind { ORGANIC, AD }

    /** A reel's item: its kind and its Media. */
    static final class Item {
        final Kind kind;
        final Object media;

        Item(Kind kind, Object media) {
            this.kind = kind;
            this.media = media;
        }
    }

    /** The column beside a reel, holding the reel it shows now. */
    static final class Column {
        Item item;

        Column(Item item) {
            this.item = item;
        }
    }

    /** Reads the fake column and item, answers More's top margin, and keeps what the icon was made with. */
    private static class FakeBridge implements ReelDownloadButton.Bridge {
        final Object made = new Object();
        int items;
        int icons;
        RuntimeException failure;
        Drawable drawable;
        CharSequence description;
        Function1<Object, Object> click;
        Function1<Object, Object> hold;
        long size;
        long margin;
        int moreTop;
        int moreTops;

        @Override public Object item(Object column) {
            items++;
            if (failure != null) throw failure;
            return ((Column) column).item;
        }

        @Override public Object media(Object item) {
            return ((Item) item).media;
        }

        @Override public String kind(Object item) throws ReflectiveOperationException {
            return FeedItemKinds.kindOf(item, ReelDownloadButton.ORGANIC, FamilyNames.REEL_DOWNLOAD);
        }

        @Override public int moreTop(Object column, Context context) {
            moreTops++;
            return moreTop;
        }

        @Override public Object icon(Drawable drawable, CharSequence description, Function1<Object, Object> click, long size,
                                     long margin) {
            icons++;
            this.drawable = drawable;
            this.description = description;
            this.click = click;
            this.size = size;
            this.margin = margin;
            return made;
        }

        @Override public Object heldIcon(Drawable drawable, CharSequence description, Function1<Object, Object> click,
                                         Function1<Object, Object> hold, long size, long margin) {
            this.hold = hold;
            return icon(drawable, description, click, size, margin);
        }
    }

    /** The calls a tap makes, and the Media with nothing to save or with music. */
    private static final class Recorder implements ReelDownloadButton.Actions {
        final List<String> calls = new ArrayList<>();
        final Set<Object> empty = new HashSet<>();
        final Set<Object> music = new HashSet<>();
        final Set<Object> carousels = new HashSet<>();
        final Set<Object> covers = new HashSet<>();
        final Set<Object> sounds = new HashSet<>();
        final Set<Object> songs = new HashSet<>();
        final Map<Object, List<String>> pageIds = new HashMap<>();
        final Map<Object, List<DownloadQuality>> qualities = new HashMap<>();
        Runnable video;
        Runnable photo;
        List<String> labels;
        List<Runnable> runs;

        @Override public boolean savable(Object media) {
            return !empty.contains(media);
        }

        @Override public boolean music(Object media) {
            return music.contains(media);
        }

        @Override public boolean save(String row, Object media, Activity activity) {
            calls.add("save " + row + " " + media);
            return true;
        }

        @Override public void choose(View anchor, Runnable video, Runnable photo) {
            calls.add("choose");
            this.video = video;
            this.photo = photo;
        }

        @Override public void nothing(Context context) {
            calls.add("nothing");
        }

        @Override public boolean carousel(Object media) {
            return carousels.contains(media);
        }

        @Override public boolean cover(Object media) {
            return covers.contains(media);
        }

        @Override public boolean audio(Object media) {
            return sounds.contains(media);
        }

        @Override public boolean song(Object media) {
            return songs.contains(media);
        }

        @Override public void pick(View anchor, List<CharSequence> labels, List<Runnable> runs) {
            calls.add("pick");
            this.labels = new ArrayList<>();
            for (CharSequence label : labels) this.labels.add(String.valueOf(label));
            this.runs = runs;
        }

        @Override public String mediaId(Object media) {
            return String.valueOf(media);
        }

        @Override public List<String> pageIds(Object media) {
            return pageIds.get(media);
        }

        @Override public List<DownloadQuality> qualities(Object media) {
            return qualities.containsKey(media) ? qualities.get(media) : Collections.<DownloadQuality>emptyList();
        }
    }

    @Before
    public void setUp() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        ReelDownloadButton.actions = recorder;
        ReelDownloadButton.bridge = bridge;
        ReelDownloadButton.resetForTests();
        Settings.DOWNLOAD_REELS.save(true);
        Settings.REEL_DOWNLOAD_BUTTON.save(true);
    }

    @After
    public void tearDown() {
        ReelDownloadButton.actions = originalActions;
        ReelDownloadButton.bridge = originalBridge;
        ReelDownloadButton.resetForTests();
        Settings.REEL_DOWNLOAD_BUTTON_ASKS.resetToDefault();
        Settings.FEED_DOWNLOAD_ALL_PAGES.resetToDefault();
        Settings.MUSIC_PHOTOS_AS_PHOTOS.resetToDefault();
        Settings.DOWNLOAD_PHOTOS.resetToDefault();
        Settings.DOWNLOAD_BUTTON_TICK.resetToDefault();
        Settings.REEL_DOWNLOAD_BUTTON.resetToDefault();
        Settings.DOWNLOAD_REELS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @Test
    public void theSwitchStartsOffAndWaitsForDownloadOnReels() {
        assertFalse(Settings.REEL_DOWNLOAD_BUTTON.defaultValue);
        assertFalse("no restart needed", Settings.REEL_DOWNLOAD_BUTTON.rebootApp);
        assertEquals(Collections.singletonList(Settings.DOWNLOAD_REELS), Settings.REEL_DOWNLOAD_BUTTON.getParentSettings());
        Settings.DOWNLOAD_REELS.save(false);
        assertFalse(Settings.REEL_DOWNLOAD_BUTTON.isAvailable());
        Settings.DOWNLOAD_REELS.save(true);
        assertTrue(Settings.REEL_DOWNLOAD_BUTTON.isAvailable());
    }

    @Test
    public void offOrPausedLeavesTheColumnAsItWas() {
        Column column = new Column(new Item(Kind.ORGANIC, "reel"));
        Settings.REEL_DOWNLOAD_BUTTON.save(false);
        assertFalse(ReelDownloadButton.on());
        assertNull(ReelDownloadButton.litho(column, null, 120, 30));

        Settings.REEL_DOWNLOAD_BUTTON.save(true);
        Settings.DOWNLOAD_REELS.save(false);
        assertFalse("it needs Download on reels", ReelDownloadButton.on());
        assertNull(ReelDownloadButton.litho(column, null, 120, 30));

        Settings.DOWNLOAD_REELS.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(ReelDownloadButton.on());
        assertNull(ReelDownloadButton.litho(column, null, 120, 30));
        assertEquals("nothing was read while off", 0, bridge.items);
        assertEquals(0, bridge.icons);
    }

    /** #228: with the icon off, the viewing history still hears of each reel through the column's call. */
    @Test
    public void theViewingHistoryHearsOfReelsWithTheIconOff() {
        java.util.function.Consumer<Object> original = ReelDownloadButton.history;
        List<Object> seen = new ArrayList<>();
        ReelDownloadButton.history = seen::add;
        try {
            Settings.REEL_DOWNLOAD_BUTTON.save(false);
            Settings.VIEWING_HISTORY.save(true);
            assertTrue("the column still calls in for the history", ReelDownloadButton.on());
            assertFalse("but there's no icon to make room for", ReelDownloadButton.iconOn());
            assertFalse(ReelColumnFit.anyIconOn());

            assertNull(ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "reel")), null, 120, 30));
            assertNull(ReelDownloadButton.lithoAboveMore(new Column(new Item(Kind.AD, "ad")), null, 120, 30));
            assertEquals("the reel is noted, the ad isn't", Collections.singletonList("reel"), seen);
            assertEquals(0, bridge.icons);

            Settings.VIEWING_HISTORY.save(false);
            assertFalse(ReelDownloadButton.on());
        } finally {
            ReelDownloadButton.history = original;
            Settings.VIEWING_HISTORY.resetToDefault();
        }
    }

    @Test
    public void aReelGetsTheIconWithSavesSizeAndMarginInWhite() {
        Column column = new Column(new Item(Kind.ORGANIC, "reel"));
        assertTrue(ReelDownloadButton.on());
        assertSame(bridge.made, ReelDownloadButton.litho(column, null, 120, 30));
        assertEquals(120, bridge.size);
        assertEquals(30, bridge.margin);
        assertEquals("over Share, More's margin isn't asked", 0, bridge.moreTops);
        assertEquals("Download", String.valueOf(bridge.description));
        assertNotNull(bridge.click);
        assertTrue("this build has no glyph of Instagram's, so HushGram's own", bridge.drawable instanceof FeedDownloadButton.Glyph);
        ColorFilter tint = bridge.drawable.getColorFilter();
        assertEquals(new PorterDuffColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN), tint);

        ColorFilter instagrams = new PorterDuffColorFilter(0xFF262626, PorterDuff.Mode.SRC_IN);
        assertSame(bridge.made, ReelDownloadButton.litho(column, instagrams, 120, 30));
        assertSame("Instagram's own tint where it has one", instagrams, bridge.drawable.getColorFilter());
    }

    /** #792: Mark what you've saved puts the green dot on the icon beside a reel saved before, and only there. */
    @Test
    public void aReelSavedBeforeGetsTheGreenDotWithMarkWhatYouveSavedOn() throws Exception {
        Context application = activity.getApplicationContext();
        DownloadHistory.forgetForTests();
        try {
            assertFalse("starts off", Settings.DOWNLOAD_SAVED_MARK.defaultValue);
            assertEquals(Collections.singletonList(Settings.DOWNLOAD_SKIP_SAVED),
                    Settings.DOWNLOAD_SAVED_MARK.getParentSettings());
            Settings.DOWNLOAD_SKIP_SAVED.save(true);
            Settings.DOWNLOAD_SAVED_MARK.save(true);
            DownloadHistory.remember(application, DownloadHistory.key(DownloadHistory.owner(), PostDetails.of("3456"),
                    DownloadHistory.Kind.VIDEO), "file:///saved.mp4", null, null);

            ColorFilter instagrams = new PorterDuffColorFilter(0xFF262626, PorterDuff.Mode.SRC_IN);
            assertSame(bridge.made, ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "3456_12")), instagrams, 120, 30));
            assertTrue("the reel saved before gets the dot, its <pk>_<owner> id read as the pk a save keeps",
                    dotted(bridge.drawable));
            assertTrue(((SavedDot) bridge.drawable).icon instanceof FeedDownloadButton.Glyph);
            assertSame("Instagram's tint still reaches the icon under it", instagrams, bridge.drawable.getColorFilter());

            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "7890")), null, 120, 30);
            assertFalse("a reel never saved has none", dotted(bridge.drawable));
            assertTrue("its icon is wrapped all the same, to take the dot when it's saved", bridge.drawable instanceof SavedDot);

            Settings.DOWNLOAD_SAVED_MARK.save(false);
            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "3456")), null, 120, 30);
            assertFalse("none with the switch off", bridge.drawable instanceof SavedDot);

            Settings.DOWNLOAD_SAVED_MARK.save(true);
            Settings.DOWNLOAD_SKIP_SAVED.save(false);
            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "3456")), null, 120, 30);
            assertFalse("none without Skip what's already saved, which keeps the list", bridge.drawable instanceof SavedDot);
        } finally {
            Settings.DOWNLOAD_SAVED_MARK.resetToDefault();
            Settings.DOWNLOAD_SKIP_SAVED.resetToDefault();
            DownloadHistory.clear(application);
            DownloadHistory.forgetForTests();
        }
    }

    /**
     * #792: both switches turned on mid-session, with no restart. The first reel drawn after the flip
     * asks for the list to be read off the main thread, and that read can wait its turn behind other
     * background work. A save meanwhile reads the list itself and writes the reel down, so the reel
     * gets its dot on its next draw, whether that read has run yet or not.
     */
    @Test
    public void markTurnedOnMidSessionDotsTheReelSavedNext() throws Exception {
        Context application = activity.getApplicationContext();
        DownloadHistory.clear(application);
        DownloadHistory.forgetForTests();
        List<Runnable> waiting = new ArrayList<>();
        DownloadHistory.background = waiting::add;
        BaseSettings.DEBUG.save(true);
        ShadowLog.reset();
        try {
            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "3456_12")), null, 120, 30);
            assertFalse("both switches off", bridge.drawable instanceof SavedDot);
            assertTrue("nothing read with them off", waiting.isEmpty());

            Settings.DOWNLOAD_SKIP_SAVED.save(true);
            Settings.DOWNLOAD_SAVED_MARK.save(true);
            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "3456_12")), null, 120, 30);
            assertFalse("not saved yet", dotted(bridge.drawable));
            assertEquals("the list is asked for off the main thread", 1, waiting.size());

            // The save, as MediaSave runs it on its own thread: its check reads the list, then it's written down.
            String key = DownloadHistory.key(DownloadHistory.owner(), PostDetails.of("3456"), DownloadHistory.Kind.VIDEO);
            assertFalse("never saved", DownloadHistory.saved(application, key));
            DownloadHistory.remember(application, key, "file:///saved.mp4", null, null);
            DownloadHistory.release(key);

            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "3456_12")), null, 120, 30);
            assertTrue("the dot on the next draw while that read still waits", dotted(bridge.drawable));
            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "7890")), null, 120, 30);
            assertFalse("none beside it", dotted(bridge.drawable));

            for (Runnable read : new ArrayList<>(waiting)) read.run();
            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "3456_12")), null, 120, 30);
            assertTrue("and once it has run", dotted(bridge.drawable));

            List<String> lines = new ArrayList<>();
            for (ShadowLog.LogItem item : ShadowLog.getLogs()) {
                if (item.msg != null && item.msg.contains("Saved dot: ")) lines.add(item.msg.substring(item.msg.indexOf("Saved dot: ")));
            }
            assertEquals("a line each time a reel's answer is new, no ids", List.of(
                    "Saved dot: list not read yet",
                    "Saved dot: saved before, the list holds 1 save",
                    "Saved dot: not saved before, the list holds 1 save",
                    "Saved dot: saved before, the list holds 1 save"), lines);
        } finally {
            BaseSettings.DEBUG.resetToDefault();
            Settings.DOWNLOAD_SAVED_MARK.resetToDefault();
            Settings.DOWNLOAD_SKIP_SAVED.resetToDefault();
            DownloadHistory.clear(application);
            DownloadHistory.forgetForTests();
        }
    }

    /** Whether [drawable] is the Download icon with its green dot showing. */
    private static boolean dotted(Drawable drawable) {
        return drawable instanceof SavedDot && ((SavedDot) drawable).dotted();
    }

    /** Counts the redraws a drawable asks its host for. */
    private static final class Redraws implements Drawable.Callback {
        int count;

        @Override public void invalidateDrawable(Drawable who) {
            count++;
        }

        @Override public void scheduleDrawable(Drawable who, Runnable what, long when) {
        }

        @Override public void unscheduleDrawable(Drawable who, Runnable what) {
        }
    }

    /** Counts the green dots drawn on it. */
    private static final class Dots extends Canvas {
        int green;

        Dots() {
            super(Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888));
        }

        @Override public void drawCircle(float x, float y, float radius, Paint paint) {
            if (paint.getColor() == SavedDot.GREEN) green++;
            super.drawCircle(x, y, radius, paint);
        }
    }

    private static int greenDots(Drawable drawable) {
        Dots canvas = new Dots();
        drawable.setBounds(0, 0, 48, 48);
        drawable.draw(canvas);
        return canvas.green;
    }

    /**
     * #792: Instagram composes a reel's column once and keeps it, so the icon made before the reel
     * was saved has to take the dot itself when the save is written down, with no new column, and
     * drop it when the list is cleared.
     */
    @Test
    public void theIconOnScreenTakesTheDotWhenItsReelIsSaved() throws Exception {
        Context application = activity.getApplicationContext();
        DownloadHistory.clear(application);
        DownloadHistory.forgetForTests();
        try {
            Settings.DOWNLOAD_SKIP_SAVED.save(true);
            Settings.DOWNLOAD_SAVED_MARK.save(true);
            assertEquals("the empty list is read", 0, DownloadHistory.count(application));

            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "3456_12")), null, 120, 30);
            Drawable shown = bridge.drawable;
            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "7890")), null, 120, 30);
            Drawable beside = bridge.drawable;
            assertFalse("not saved yet", dotted(shown));
            assertEquals("so no dot is drawn", 0, greenDots(shown));
            Redraws redraws = new Redraws();
            shown.setCallback(redraws);
            Redraws others = new Redraws();
            beside.setCallback(others);

            String key = DownloadHistory.key(DownloadHistory.owner(), PostDetails.of("3456"), DownloadHistory.Kind.VIDEO);
            DownloadHistory.remember(application, key, "file:///saved.mp4", null, null);
            assertFalse("the save's own thread only asks for a look on the main thread", dotted(shown));
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue("the icon already on screen takes the dot", dotted(shown));
            assertEquals("and asks to be drawn again, once", 1, redraws.count);
            assertEquals("with the dot", 1, greenDots(shown));
            assertFalse("the reel beside it stays plain", dotted(beside));
            assertEquals(0, others.count);

            assertTrue(DownloadHistory.clear(application));
            shadowOf(Looper.getMainLooper()).idle();
            assertFalse("clearing the list takes the dot off again", dotted(shown));
            assertEquals(2, redraws.count);
            assertEquals(0, greenDots(shown));
        } finally {
            Settings.DOWNLOAD_SAVED_MARK.resetToDefault();
            Settings.DOWNLOAD_SKIP_SAVED.resetToDefault();
            DownloadHistory.clear(application);
            DownloadHistory.forgetForTests();
        }
    }

    /**
     * #792: after a fresh start the list of saves is still in its file when the first reels draw, so
     * their icons are told it isn't read yet. The same icons take their dots when that read finishes.
     */
    @Test
    public void anIconDrawnBeforeTheListWasReadTakesItsDotOnceItIs() throws Exception {
        Context application = activity.getApplicationContext();
        DownloadHistory.clear(application);
        DownloadHistory.forgetForTests();
        try {
            Settings.DOWNLOAD_SKIP_SAVED.save(true);
            Settings.DOWNLOAD_SAVED_MARK.save(true);
            String key = DownloadHistory.key(DownloadHistory.owner(), PostDetails.of("3456"), DownloadHistory.Kind.VIDEO);
            DownloadHistory.remember(application, key, "file:///saved.mp4", null, null);
            // A fresh start: the save is in the file and nothing in memory.
            DownloadHistory.forgetForTests();
            List<Runnable> waiting = new ArrayList<>();
            DownloadHistory.background = waiting::add;

            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "3456_12")), null, 120, 30);
            Drawable shown = bridge.drawable;
            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "7890")), null, 120, 30);
            Drawable beside = bridge.drawable;
            Redraws redraws = new Redraws();
            shown.setCallback(redraws);
            assertFalse("the list isn't read yet, so the first draw has no dot", dotted(shown));
            assertEquals("one read asked for, off the main thread", 1, waiting.size());

            for (Runnable read : new ArrayList<>(waiting)) read.run();
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue("the same icon takes its dot when the read finishes", dotted(shown));
            assertEquals(1, redraws.count);
            assertFalse("and a reel never saved still has none", dotted(beside));
        } finally {
            Settings.DOWNLOAD_SAVED_MARK.resetToDefault();
            Settings.DOWNLOAD_SKIP_SAVED.resetToDefault();
            DownloadHistory.clear(application);
            DownloadHistory.forgetForTests();
        }
    }

    /**
     * #792: a carousel's pages are saved under their own ids and page numbers, never the post's, so
     * the icon beside a carousel takes the dot from any page of it that was saved.
     */
    @Test
    public void aCarouselTakesTheDotFromAnyPageSaved() throws Exception {
        Context application = activity.getApplicationContext();
        DownloadHistory.clear(application);
        DownloadHistory.forgetForTests();
        try {
            Settings.DOWNLOAD_SKIP_SAVED.save(true);
            Settings.DOWNLOAD_SAVED_MARK.save(true);
            recorder.pageIds.put("5000_12", Arrays.asList("5001_12", null, "5003_12"));
            recorder.pageIds.put("6000_12", Arrays.asList("6001_12", "5003_12"));
            DownloadHistory.remember(application, DownloadHistory.key(DownloadHistory.owner(),
                    PostDetails.of("5003").onPage(3), DownloadHistory.Kind.PHOTO), "file:///page3.jpg", null, null);

            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "5000_12")), null, 120, 30);
            assertTrue("its third page was saved", dotted(bridge.drawable));
            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "6000_12")), null, 120, 30);
            assertFalse("the same id as another post's second page is another save", dotted(bridge.drawable));

            recorder.pageIds.put("7000_12", null);
            ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "7000_12")), null, 120, 30);
            assertFalse("a reel with no pages asks about itself alone", dotted(bridge.drawable));
        } finally {
            Settings.DOWNLOAD_SAVED_MARK.resetToDefault();
            Settings.DOWNLOAD_SKIP_SAVED.resetToDefault();
            DownloadHistory.clear(application);
            DownloadHistory.forgetForTests();
        }
    }

    @Test
    public void theColumnsOwn44dpGlyphComesBeforeThe24dpOne() {
        Map<String, Integer> both = new HashMap<>();
        both.put("instagram_download_outline_24", 0x7f082462);
        both.put("instagram_download_outline_44", 0x7f082463);
        assertEquals("Save's size of glyph, so the icon has Save's weight (#198)", 0x7f082463,
                ReelDownloadButton.glyphId(new Named(both), "com.instagram.android"));

        Map<String, Integer> small = new HashMap<>();
        small.put("instagram_download_outline_24", 0x7f082462);
        assertEquals("a build without it gets the 24dp one", 0x7f082462,
                ReelDownloadButton.glyphId(new Named(small), "com.instagram.android"));
        assertEquals("and one with neither gets HushGram's own", -1,
                ReelDownloadButton.glyphId(new Named(new HashMap<>()), "com.instagram.android"));
    }

    /** Resources that know only the drawables [ids] names. */
    @SuppressWarnings("deprecation")
    private static final class Named extends Resources {
        private final Map<String, Integer> ids;

        Named(Map<String, Integer> ids) {
            super(Resources.getSystem().getAssets(), Resources.getSystem().getDisplayMetrics(),
                    Resources.getSystem().getConfiguration());
            this.ids = ids;
        }

        @Override
        public int getIdentifier(String name, String type, String packageName) {
            Integer id = "drawable".equals(type) && "com.instagram.android".equals(packageName) ? ids.get(name) : null;
            return id == null ? 0 : id;
        }
    }

    @Test
    public void overMoreTheIconMakesUpTheMarginMoreTakesBack() {
        Column column = new Column(new Item(Kind.ORGANIC, "reel"));
        long eightDp = ReelDownloadButton.PX_BITS | 23;
        // More's top margin is minus 8dp, 23 pixels on the S25, while the share count is hidden.
        bridge.moreTop = -23;
        assertSame(bridge.made, ReelDownloadButton.lithoAboveMore(column, null, 124, eightDp));
        assertEquals("Save's 23 pixels and the 23 More pulls up", ReelDownloadButton.PX_BITS | 46, bridge.margin);
        assertEquals(124, bridge.size);

        bridge.moreTop = 0;
        ReelDownloadButton.lithoAboveMore(column, null, 124, eightDp);
        assertEquals("with the share count showing More takes no margin, so Save's stays", eightDp, bridge.margin);

        bridge.moreTop = -23;
        ReelDownloadButton.litho(column, null, 124, eightDp);
        assertEquals("over Share the icon keeps Save's margin", eightDp, bridge.margin);
        assertEquals("only the place over More asks for More's margin", 2, bridge.moreTops);
    }

    @Test
    public void theMarginOverMoreIsWorkedOutInPixelsOnly() {
        long px = ReelDownloadButton.PX_BITS;
        assertEquals(px | 46, ReelDownloadButton.marginAboveMore(px | 23, -23));
        assertEquals(px | 23, ReelDownloadButton.marginAboveMore(px | 23, 0));
        assertEquals("More pushed down takes from the margin", px | 3, ReelDownloadButton.marginAboveMore(px | 23, 20));
        assertEquals("never below none", px, ReelDownloadButton.marginAboveMore(px | 23, 40));
        assertEquals("no margin at all is none in pixels", px | 23, ReelDownloadButton.marginAboveMore(0, -23));
        long dp = Double.doubleToRawLongBits(8.0);
        assertEquals("a margin in dp is left alone", dp, ReelDownloadButton.marginAboveMore(dp, -23));
        long sp = 0x7ffa000000000000L | Float.floatToRawIntBits(8f);
        assertEquals("and one in sp", sp, ReelDownloadButton.marginAboveMore(sp, -23));
    }

    @Test
    public void anUnreadableMoreLeavesSavesMarginAndTheIcon() {
        long eightDp = ReelDownloadButton.PX_BITS | 23;
        // A rewritten bridge that no longer fits throws an Error, not an exception.
        for (Throwable thrown : new Throwable[] {
                new IncompatibleClassChangeError("moreTop"), new NoSuchMethodError("moreTop"), new IllegalStateException("unreadable")}) {
            HookStatus.clear();
            FakeBridge failing = new FakeBridge() {
                @Override public int moreTop(Object column, Context context) {
                    if (thrown instanceof Error) throw (Error) thrown;
                    throw (RuntimeException) thrown;
                }
            };
            ReelDownloadButton.bridge = failing;
            String name = thrown.getClass().getSimpleName();
            assertSame(name + " still gets the icon", failing.made,
                    ReelDownloadButton.lithoAboveMore(new Column(new Item(Kind.ORGANIC, "reel")), null, 124, eightDp));
            assertEquals(name + " keeps Save's margin", eightDp, failing.margin);
            assertTrue(name + " is counted", String.join("\n", HookStatus.report()).contains(ReelDownloadButton.COUNT_MORE_UNREAD + " 1"));
            assertTrue(name + " isn't a miss, since the button works", HookStatus.missing(FamilyNames.REEL_DOWNLOAD).isEmpty());
        }
    }

    @Test
    public void aMarginNotInPixelsIsKeptAndCounted() {
        Column column = new Column(new Item(Kind.ORGANIC, "reel"));
        long dp = Double.doubleToRawLongBits(8.0);
        bridge.moreTop = -23;
        assertSame(bridge.made, ReelDownloadButton.lithoAboveMore(column, null, 124, dp));
        assertEquals("a margin in dp is handed on as it came", dp, bridge.margin);
        String report = String.join("\n", HookStatus.report());
        assertTrue("and counted, so a gap that's gone again shows", report.contains(ReelDownloadButton.COUNT_NOT_PIXELS + " 1"));
        assertTrue(HookStatus.missing(FamilyNames.REEL_DOWNLOAD).isEmpty());

        bridge.moreTop = 0;
        ReelDownloadButton.lithoAboveMore(column, null, 124, dp);
        bridge.moreTop = -23;
        ReelDownloadButton.lithoAboveMore(column, null, 124, ReelDownloadButton.PX_BITS | 23);
        ReelDownloadButton.litho(column, null, 124, dp);
        assertTrue("with nothing to make up, in pixels, or over Share, nothing more is counted",
                String.join("\n", HookStatus.report()).contains(ReelDownloadButton.COUNT_NOT_PIXELS + " 1"));
        assertFalse(String.join("\n", HookStatus.report()).contains(ReelDownloadButton.COUNT_MORE_UNREAD));
    }

    @Test
    public void anAdOrAReelWithNothingToSaveGetsNoIcon() {
        assertNull(ReelDownloadButton.litho(new Column(new Item(Kind.AD, "ad")), null, 120, 30));
        recorder.empty.add("bare");
        assertNull(ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "bare")), null, 120, 30));
        assertNull(ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, null)), null, 120, 30));
        assertNull(ReelDownloadButton.litho(new Column(null), null, 120, 30));
        assertEquals(0, bridge.icons);
    }

    @Test
    public void aTapSavesTheReelTheColumnShowsNow() {
        Column column = new Column(new Item(Kind.ORGANIC, "first"));
        ReelDownloadButton.litho(column, null, 120, 30);
        // The row is reused for the next reel before the tap.
        column.item = new Item(Kind.ORGANIC, "second");
        bridge.click.invoke(new View(activity));
        assertEquals(Collections.singletonList("save null second"), recorder.calls);
    }

    @Test
    public void aPhotoWithMusicAsksForVideoOrPhoto() {
        recorder.music.add("song");
        Column column = new Column(new Item(Kind.ORGANIC, "song"));
        ReelDownloadButton.litho(column, null, 120, 30);
        bridge.click.invoke(new View(activity));
        assertEquals(Collections.singletonList("choose"), recorder.calls);
        recorder.video.run();
        recorder.photo.run();
        assertEquals(java.util.Arrays.asList("choose", "save " + ReelDownload.VIDEO_OPTION + " song",
                "save " + ReelDownload.PHOTO_OPTION + " song"), recorder.calls);
    }

    /** #190: a carousel with music in the Reels viewer, which Explore and Search open, skips the popup. */
    @Test
    public void saveEveryPageTakesACarouselWithMusicWithoutAsking() {
        Settings.FEED_DOWNLOAD_ALL_PAGES.save(true);
        recorder.music.add("song");
        recorder.carousels.add("song");
        Column column = new Column(new Item(Kind.ORGANIC, "song"));
        ReelDownloadButton.litho(column, null, 120, 30);
        bridge.click.invoke(new View(activity));
        assertEquals(Collections.singletonList("save " + ReelDownload.PHOTO_OPTION + " song"), recorder.calls);
    }

    /** With the switch off the same carousel still gets the choice. */
    @Test
    public void aCarouselWithMusicStillAsksWithSaveEveryPageOff() {
        recorder.music.add("song");
        recorder.carousels.add("song");
        Column column = new Column(new Item(Kind.ORGANIC, "song"));
        ReelDownloadButton.litho(column, null, 120, 30);
        bridge.click.invoke(new View(activity));
        assertEquals(Collections.singletonList("choose"), recorder.calls);
    }

    /** #190: a single photo with music in Reels or Explore skips the choice too and saves as a photo. */
    @Test
    public void saveEveryPageTakesASinglePhotoWithMusicAsAPhoto() {
        Settings.FEED_DOWNLOAD_ALL_PAGES.save(true);
        recorder.music.add("song");
        Column column = new Column(new Item(Kind.ORGANIC, "song"));
        ReelDownloadButton.litho(column, null, 120, 30);
        bridge.click.invoke(new View(activity));
        assertEquals(Collections.singletonList("save " + ReelDownload.PHOTO_OPTION + " song"), recorder.calls);
    }

    /** D#980: Save photos with music as photos takes a tap on a photo with music as a photo, and a hold still asks. */
    @Test
    public void savePhotosWithMusicAsPhotosSkipsTheChoiceOnATapOnly() {
        Settings.DOWNLOAD_PHOTOS.save(true);
        Settings.MUSIC_PHOTOS_AS_PHOTOS.save(true);
        recorder.music.add("song");
        Column column = new Column(new Item(Kind.ORGANIC, "song"));
        ReelDownloadButton.litho(column, null, 120, 30);
        bridge.click.invoke(new View(activity));
        assertEquals(Collections.singletonList("save " + ReelDownload.PHOTO_OPTION + " song"), recorder.calls);

        recorder.calls.clear();
        bridge.hold.invoke(new View(activity));
        assertEquals(Collections.singletonList("choose"), recorder.calls);

        recorder.calls.clear();
        Settings.DOWNLOAD_PHOTOS.save(false);
        bridge.click.invoke(new View(activity));
        assertEquals("with Download feed photos off it asks as before", Collections.singletonList("choose"), recorder.calls);
    }

    /** The switch leaves a single reel with no music to Ask what to save, since it has no pages to take. */
    @Test
    public void saveEveryPageStillLetsASingleReelAsk() {
        Settings.FEED_DOWNLOAD_ALL_PAGES.save(true);
        Settings.REEL_DOWNLOAD_BUTTON_ASKS.save(true);
        recorder.covers.add("one");
        Column column = new Column(new Item(Kind.ORGANIC, "one"));
        ReelDownloadButton.litho(column, null, 120, 30);
        bridge.click.invoke(new View(activity));
        assertEquals(Collections.singletonList("pick"), recorder.calls);
    }

    /** Ask what to save doesn't stop a carousel either, and it goes the way a plain tap does. */
    @Test
    public void saveEveryPageSkipsAskWhatToSaveOnACarousel() {
        Settings.FEED_DOWNLOAD_ALL_PAGES.save(true);
        Settings.REEL_DOWNLOAD_BUTTON_ASKS.save(true);
        recorder.carousels.add("pages");
        recorder.covers.add("pages");
        Column column = new Column(new Item(Kind.ORGANIC, "pages"));
        ReelDownloadButton.litho(column, null, 120, 30);
        bridge.click.invoke(new View(activity));
        assertEquals(Collections.singletonList("save null pages"), recorder.calls);
    }

    /** The switch is reachable with only the icon beside reels on. */
    @Test
    public void saveEveryPageWaitsForEitherDownloadIcon() {
        Settings.REEL_DOWNLOAD_BUTTON.save(false);
        Settings.FEED_DOWNLOAD_BUTTON.save(false);
        assertFalse(Settings.FEED_DOWNLOAD_ALL_PAGES.isAvailable());
        Settings.REEL_DOWNLOAD_BUTTON.save(true);
        assertTrue(Settings.FEED_DOWNLOAD_ALL_PAGES.isAvailable());
    }

    @Test
    public void askWhatToSaveStartsOffUnderTheIconsSwitch() {
        assertFalse(Settings.REEL_DOWNLOAD_BUTTON_ASKS.defaultValue);
        assertFalse("no restart needed", Settings.REEL_DOWNLOAD_BUTTON_ASKS.rebootApp);
        assertEquals(Collections.singletonList(Settings.REEL_DOWNLOAD_BUTTON),
                Settings.REEL_DOWNLOAD_BUTTON_ASKS.getParentSettings());
        Settings.REEL_DOWNLOAD_BUTTON.save(false);
        assertFalse(Settings.REEL_DOWNLOAD_BUTTON_ASKS.isAvailable());
        Settings.REEL_DOWNLOAD_BUTTON.save(true);
        assertTrue(Settings.REEL_DOWNLOAD_BUTTON_ASKS.isAvailable());

        // Off, a reel with a cover and a sound still saves at once (#524).
        recorder.covers.add("reel");
        recorder.sounds.add("reel");
        ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "reel")), null, 120, 30);
        bridge.click.invoke(new View(activity));
        assertEquals(Collections.singletonList("save null reel"), recorder.calls);
    }

    @Test
    public void askWhatToSaveOffersTheReelItsCoverAndItsSound() {
        Settings.REEL_DOWNLOAD_BUTTON_ASKS.save(true);
        recorder.covers.add("reel");
        recorder.sounds.add("reel");
        ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "reel")), null, 120, 30);
        bridge.click.invoke(new View(activity));
        assertEquals(Collections.singletonList("pick"), recorder.calls);
        assertEquals(java.util.Arrays.asList("Download", "Download cover", "Download audio"), recorder.labels);
        for (Runnable run : recorder.runs) run.run();
        assertEquals("each row saves through the menu's own row", java.util.Arrays.asList("pick", "save null reel",
                "save " + ReelDownload.COVER_OPTION + " reel", "save " + ReelDownload.AUDIO_OPTION + " reel"),
                recorder.calls);
    }

    /** A reel playing a song from Instagram's music offers its whole song last (#735). */
    @Test
    public void askWhatToSaveOffersTheWholeSongLast() {
        Settings.REEL_DOWNLOAD_BUTTON_ASKS.save(true);
        recorder.sounds.add("reel");
        recorder.songs.add("reel");
        ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "reel")), null, 120, 30);
        bridge.click.invoke(new View(activity));
        assertEquals(java.util.Arrays.asList("Download", "Download audio", "Download full song"), recorder.labels);
        recorder.runs.get(2).run();
        assertEquals(java.util.Arrays.asList("pick", "save " + ReelDownload.SONG_OPTION + " reel"), recorder.calls);
    }

    @Test
    public void askWhatToSaveListsOnlyWhatTheReelHasAndSkipsALoneChoice() {
        Settings.REEL_DOWNLOAD_BUTTON_ASKS.save(true);
        recorder.sounds.add("song");
        Column column = new Column(new Item(Kind.ORGANIC, "song"));
        ReelDownloadButton.litho(column, null, 120, 30);
        bridge.click.invoke(new View(activity));
        assertEquals(java.util.Arrays.asList("Download", "Download audio"), recorder.labels);
        recorder.runs.get(1).run();
        assertEquals(java.util.Arrays.asList("pick", "save " + ReelDownload.AUDIO_OPTION + " song"), recorder.calls);

        recorder.calls.clear();
        column.item = new Item(Kind.ORGANIC, "bare");
        bridge.click.invoke(new View(activity));
        assertEquals("nothing but the reel itself saves without asking", Collections.singletonList("save null bare"),
                recorder.calls);

        recorder.calls.clear();
        recorder.music.add("photo");
        recorder.covers.add("photo");
        column.item = new Item(Kind.ORGANIC, "photo");
        bridge.click.invoke(new View(activity));
        assertEquals("a photo with music keeps its video or photo choice", Collections.singletonList("choose"),
                recorder.calls);
    }

    /**
     * #792: a press and hold on the icon asks what to save, the reel, its cover, its sound and its
     * whole song, with Ask what to save off, and takes the press so Save's own hold doesn't run. A
     * tap still saves at once.
     */
    @Test
    public void aPressAndHoldAsksWhatToSave() {
        recorder.covers.add("reel");
        recorder.sounds.add("reel");
        recorder.songs.add("reel");
        assertSame(bridge.made, ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "reel")), null, 120, 30));
        assertNotNull("the icon is made with a press and hold", bridge.hold);
        assertEquals(Boolean.TRUE, bridge.hold.invoke(new View(activity)));
        assertEquals(Collections.singletonList("pick"), recorder.calls);
        assertEquals(java.util.Arrays.asList("Download", "Download cover", "Download audio", "Download full song"),
                recorder.labels);
        recorder.runs.get(1).run();
        assertEquals(java.util.Arrays.asList("pick", "save " + ReelDownload.COVER_OPTION + " reel"), recorder.calls);

        recorder.calls.clear();
        bridge.click.invoke(new View(activity));
        assertEquals("a tap still saves the reel", Collections.singletonList("save null reel"), recorder.calls);
    }

    /**
     * #214: the list of qualities a hold's Download quality opens ends with Download cover for a reel
     * with a cover, which saves through the menu's cover row. A reel without one lists only qualities.
     */
    @Test
    public void theListOfQualitiesEndsWithTheCover() {
        List<String> shown = new ArrayList<>();
        List<Runnable> rows = new ArrayList<>();
        QualityPick.Shows originalShows = QualityPick.shows;
        QualityPick.shows = (anchor, labels, runs) -> {
            for (CharSequence label : labels) shown.add(String.valueOf(label));
            rows.addAll(runs);
            return null;
        };
        try {
            for (String reel : new String[] {"reel", "plain"}) {
                recorder.qualities.put(reel, Arrays.asList(DownloadQuality.BEST, DownloadQuality.P720));
                if (reel.equals("reel")) recorder.covers.add(reel);
                recorder.calls.clear();
                shown.clear();
                rows.clear();
                ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, reel)), null, 120, 30);
                assertEquals(Boolean.TRUE, bridge.hold.invoke(new View(activity)));
                int quality = recorder.labels.indexOf("Download quality");
                assertTrue(String.valueOf(recorder.labels), quality > 0);
                recorder.runs.get(quality).run();
                boolean cover = reel.equals("reel");
                List<String> expected = new ArrayList<>(Arrays.asList("Best",
                        app.hushgram.extension.shared.L10n.isolate("720p")));
                if (cover) expected.add("Download cover");
                assertEquals(expected, shown);
                if (!cover) continue;
                rows.get(2).run();
                assertEquals(Arrays.asList("pick", "save " + ReelDownload.COVER_OPTION + " reel"), recorder.calls);
                assertNull("the cover takes no quality", QualityPick.picked());
            }
        } finally {
            QualityPick.shows = originalShows;
        }
    }

    /**
     * #792: a hold on a photo with music asks video or photo even with Save every page on, a reel
     * with nothing but itself saves it, one with nothing to save says so, and an icon whose switch
     * went off takes the press and does nothing. A failure never throws.
     */
    @Test
    public void aPressAndHoldWithNothingToPickSavesOrSaysSo() {
        Settings.FEED_DOWNLOAD_ALL_PAGES.save(true);
        recorder.music.add("photo");
        Column column = new Column(new Item(Kind.ORGANIC, "photo"));
        ReelDownloadButton.litho(column, null, 120, 30);
        Function1<Object, Object> hold = bridge.hold;
        hold.invoke(new View(activity));
        assertEquals(Collections.singletonList("choose"), recorder.calls);

        recorder.calls.clear();
        column.item = new Item(Kind.ORGANIC, "bare");
        hold.invoke(new View(activity));
        assertEquals(Collections.singletonList("save null bare"), recorder.calls);

        recorder.calls.clear();
        recorder.empty.add("bare");
        hold.invoke(new View(activity));
        assertEquals(Collections.singletonList("nothing"), recorder.calls);

        recorder.calls.clear();
        Settings.REEL_DOWNLOAD_BUTTON.save(false);
        assertEquals(Boolean.TRUE, hold.invoke(new View(activity)));
        assertTrue(recorder.calls.isEmpty());

        Settings.REEL_DOWNLOAD_BUTTON.save(true);
        bridge.failure = new IllegalStateException("unreadable");
        assertEquals(Boolean.TRUE, hold.invoke(new View(activity)));
        assertEquals(Boolean.TRUE, hold.invoke(null));
        assertTrue(recorder.calls.isEmpty());
    }

    /** #792: with Tap feedback on Download on, a tap ticks; a hold gets Android's own long press tick, not a second one. */
    @Test
    public void aTapTicksWithTapFeedbackOn() {
        ReelDownloadButton.litho(new Column(new Item(Kind.ORGANIC, "reel")), null, 120, 30);
        TickedImageView icon = new TickedImageView(activity);
        bridge.click.invoke(icon);
        assertEquals("off at first", 0, icon.ticks);

        Settings.DOWNLOAD_BUTTON_TICK.save(true);
        bridge.click.invoke(icon);
        assertEquals(1, icon.ticks);
        assertEquals(HapticFeedbackConstants.VIRTUAL_KEY, icon.last);
        bridge.hold.invoke(icon);
        assertEquals(1, icon.ticks);

        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        bridge.click.invoke(icon);
        PauseForTests.resume();
        Settings.REEL_DOWNLOAD_BUTTON.save(false);
        bridge.click.invoke(icon);
        assertEquals("paused or with the icon's switch off since, no tick", 1, icon.ticks);
    }

    @Test
    public void aTapWithNothingToSaveSaysSoAndOffSaysNothing() {
        Column column = new Column(new Item(Kind.ORGANIC, "reel"));
        ReelDownloadButton.litho(column, null, 120, 30);
        recorder.empty.add("reel");
        bridge.click.invoke(new View(activity));
        assertEquals(Collections.singletonList("nothing"), recorder.calls);

        recorder.calls.clear();
        Settings.REEL_DOWNLOAD_BUTTON.save(false);
        bridge.click.invoke(new View(activity));
        assertTrue("switched off, a tap does nothing", recorder.calls.isEmpty());
    }

    @Test
    public void aFailureLeavesTheColumnAndNeverThrows() {
        Column column = new Column(new Item(Kind.ORGANIC, "reel"));
        ReelDownloadButton.litho(column, null, 120, 30);
        Function1<Object, Object> click = bridge.click;
        bridge.failure = new IllegalStateException("unreadable");
        assertNull(ReelDownloadButton.litho(column, null, 120, 30));
        assertNull(click.invoke(new View(activity)));
        assertNull(click.invoke(null));
        assertTrue(recorder.calls.isEmpty());
        assertTrue(String.join("\n", HookStatus.report()).contains("reel download button"));
    }
}
