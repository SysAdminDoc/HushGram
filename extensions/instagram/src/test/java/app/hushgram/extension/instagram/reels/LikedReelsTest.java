/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.widget.FrameLayout;

import androidx.recyclerview.widget.RecyclerView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Swipe through liked reels (#1143): a reel tapped in Your activity > Likes opens with the reels the
 * grid has loaded from it on, in the grid's order and with photos, videos and carousels left out,
 * wherever the grid keeps its tiles' tap actions; anything not read in order keeps Instagram's viewer.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class LikedReelsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** Media ids the way Instagram writes them: the media's number, an underscore, its owner's. */
    private static final String R1 = "3612000000000000001_25025320";
    private static final String R2 = "3612000000000000002_401115";
    private static final String R3 = "3612000000000000003_25025320";
    private static final String R4 = "3612000000000000004_9876543210";
    private static final String PHOTO = "3612000000000000005_25025320";
    private static final String VIDEO = "3612000000000000006_401115";
    private static final String CAROUSEL = "3612000000000000007_25025320";
    private static final String PINNED = "3612000000000000008_401115";

    /** A viewer's builder: the reel it opens on and, built again, the reels it pages through. */
    private static final class Builder {
        final String reel;
        final List<String> reels;

        Builder(String reel, List<String> reels) {
            this.reel = reel;
            this.reels = reels;
        }
    }

    /** A tile's tap action as a Bloks tree keeps it: the item's id and its type. */
    private static final class Action {
        final String id;
        final String type;

        Action(String id, String type) {
            this.id = id;
            this.type = type;
        }
    }

    /** A tile: its tap action, its picture's address and the grid it sits in. */
    private static final class Tile {
        final Object onTap;
        final String picture;
        Object grid;

        Tile(Object onTap, String picture) {
            this.onTap = onTap;
            this.picture = picture;
        }
    }

    /** The grid, its tiles in order. */
    private static final class Grid {
        final List<Object> tiles = new ArrayList<>();
    }

    /** The Likes screen: a header with a tap action of its own, and the grid. */
    private static final class Screen {
        final Action header;
        final Grid grid;

        Screen(Action header, Grid grid) {
            this.header = header;
            this.grid = grid;
        }
    }

    /** A row of the grid, holding its tiles in an array. */
    private static final class Row {
        final Object[] tiles;

        Row(Object... tiles) {
            this.tiles = tiles;
        }
    }

    /** A value a Bloks tree keeps wrapped. */
    private static final class Literal {
        final Object value;

        Literal(Object value) {
            this.value = value;
        }
    }

    /** A tap action whose arguments are wrapped values in a list. */
    private static final class Call {
        final String name;
        final List<Object> arguments;

        Call(String name, Object... arguments) {
            this.name = name;
            this.arguments = Arrays.asList(arguments);
        }
    }

    /** A Bloks function's minified name, as 458 keeps it in a call: one number. */
    private static final class Minified {
        final int id;

        Minified(int id) {
            this.id = id;
        }
    }

    /** A Bloks call as 458 keeps it: where it sits in the tile's code, its function and its arguments. */
    private static final class Lispy {
        final int at;
        final Object function;
        final List<Object> arguments;

        Lispy(int at, int function, Object... arguments) {
            this.at = at;
            this.function = new Minified(function);
            this.arguments = Arrays.asList(arguments);
        }
    }

    /** A Bloks struct, its fields in an array. */
    private static final class Struct {
        final Object[] fields;

        Struct(Object... fields) {
            this.fields = fields;
        }
    }

    /** The functions a Likes tile's tap action calls in Your activity on 458: the reel opens are 0pJy's and 0pKD's. */
    private static final int TAKE_LAST = 0x1c07;
    private static final int LOG_TAP = 0x2b91;
    private static final int OPEN_REEL = 0x52f3;
    private static final int OPEN_REEL_ITEM = 0x5b15;
    private static final int OPEN_POST = 0x3e0a;

    /** A list's adapter, as a Bloks collection keeps the items it binds. */
    private static final class Items {
        final Map<String, Object> extras = new HashMap<>();
        final List<Object> items = new ArrayList<>();
    }

    /** A list that answers its adapter, as AndroidX's does. */
    public static final class Shown extends RecyclerView {
        private final Object adapter;

        public Shown(Context context, Object adapter) {
            super(context);
            this.adapter = adapter;
        }

        public Object getAdapter() {
            return adapter;
        }
    }

    private ActivityController<Activity> controller;

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.SWIPE_LIKED_REELS.save(true);
        HookStatus.clear();
        readWith((builder, ids) -> new Builder(((Builder) builder).reel, new ArrayList<>(ids)));
    }

    @After
    public void restore() {
        if (controller != null) controller.close();
        LikedReels.readWithBridges();
        Settings.SWIPE_LIKED_REELS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    private static void readWith(BiFunction<Object, List<String>, Object> viewers) {
        LikedReels.readWith(builder -> ((Builder) builder).reel, viewers);
    }

    private static Action reel(String id) {
        return new Action(id, LikedGrid.REEL);
    }

    private static Tile tile(Object onTap, String id) {
        return new Tile(onTap, "https://scontent.cdninstagram.com/v/t51/" + id + "_n.jpg");
    }

    /** The Likes grid with reels 1 to 4 and a photo, a video and a carousel between them, under a header for a pinned reel. */
    private static Screen likes() {
        Grid grid = new Grid();
        Object[][] items = {
                {R1, LikedGrid.REEL}, {PHOTO, "photo"}, {R2, LikedGrid.REEL}, {VIDEO, "video"},
                {R3, LikedGrid.REEL}, {CAROUSEL, "carousel"}, {R4, LikedGrid.REEL},
        };
        for (Object[] item : items) {
            Tile tile = tile(new Action((String) item[0], (String) item[1]), (String) item[0]);
            tile.grid = grid;
            grid.tiles.add(tile);
        }
        return new Screen(reel(PINNED), grid);
    }

    private static boolean isReel(String id) {
        return !id.equals(PHOTO) && !id.equals(VIDEO) && !id.equals(CAROUSEL);
    }

    /**
     * Likes as Your activity's own open reads it on 458: each tile's tap action logs the tap with the
     * item's id, then opens the item, a reel by its id alone and anything else with a post's open.
     */
    private static Screen activityLikes(String... ids) {
        Grid grid = new Grid();
        for (int i = 0; i < ids.length; i++) {
            int at = 100 + 7 * i;
            Lispy log = new Lispy(at + 1, LOG_TAP, "likes_grid_item_tap", ids[i]);
            Lispy item = isReel(ids[i]) ? new Lispy(at + 2, OPEN_REEL, ids[i], Boolean.TRUE) : new Lispy(at + 2, OPEN_POST, ids[i], "likes");
            grid.tiles.add(tile(new Lispy(at, TAKE_LAST, log, item), ids[i]));
        }
        return new Screen(null, grid);
    }

    private static Object open(String tapped, Object context) {
        return LikedReels.opened(new Builder(tapped, null), null, context);
    }

    /** How often [what] was counted for the liked reels family in the diagnostic report, 0 when never. */
    private static long counted(String what) {
        for (String line : HookStatus.report()) {
            int at = line.indexOf(what + " ");
            if (!line.startsWith(FamilyNames.LIKED_REELS_SWIPE) || at < 0) continue;
            int from = at + what.length() + 1;
            int to = from;
            while (to < line.length() && Character.isDigit(line.charAt(to))) to++;
            return Long.parseLong(line.substring(from, to));
        }
        return 0;
    }

    private static void assertPages(Object opened, String tapped, String... reels) {
        assertTrue("built again: " + opened, opened instanceof Builder && ((Builder) opened).reels != null);
        assertEquals("on the tapped reel", tapped, ((Builder) opened).reel);
        assertEquals(Arrays.asList(reels), ((Builder) opened).reels);
    }

    @Test
    public void theReelsPageInTheGridsOrderFromTheTappedOneWithPhotosVideosAndCarouselsLeftOut() {
        assertPages(open(R2, likes()), R2, R2, R3, R4);
        assertPages(open(R1, likes()), R1, R1, R2, R3, R4);
        assertEquals(2, counted(LikedReels.OPENED));
        assertEquals(0, counted(LikedReels.FELL_BACK));
    }

    @Test
    public void theReadSaysWhereTheTappedReelSatAmongThemAll() {
        LikedGrid.Found found = LikedGrid.read(Collections.singletonList(likes()), R3);
        assertNotNull(found);
        assertEquals(Arrays.asList(R3, R4), found.ids);
        assertEquals("the third reel", 2, found.start);
        assertEquals(4, found.total);
    }

    /**
     * A reel elsewhere on the screen, with a tap action of the same kind, isn't one of the grid's,
     * and opened itself it has no grid of its own to page through.
     */
    @Test
    public void aReelOutsideTheGridIsLeftOut() {
        assertPages(open(R1, likes()), R1, R1, R2, R3, R4);
        Builder builder = new Builder(PINNED, null);
        assertSame(builder, LikedReels.opened(builder, null, likes()));
        assertEquals(1, counted(LikedReels.FELL_BACK));
    }

    @Test
    public void tilesInRowsAreReadAcrossTheRows() {
        Grid grid = new Grid();
        grid.tiles.add(new Row(tile(reel(R1), R1), tile(new Action(PHOTO, "photo"), PHOTO), tile(reel(R2), R2)));
        grid.tiles.add(new Row(tile(reel(R3), R3), tile(new Action(CAROUSEL, "carousel"), CAROUSEL)));
        grid.tiles.add(new Row(tile(reel(R4), R4)));
        assertPages(open(R2, new Screen(null, grid)), R2, R2, R3, R4);
    }

    @Test
    public void wrappedArgumentsAreRead() {
        Grid grid = new Grid();
        String[][] items = {{R1, LikedGrid.REEL}, {PHOTO, "photo"}, {R2, LikedGrid.REEL}, {R3, LikedGrid.REEL}};
        for (String[] item : items) {
            grid.tiles.add(tile(new Call("ig.action.open_media", new Literal(item[0]), new Literal(item[1])), item[0]));
        }
        assertPages(open(R1, new Screen(null, grid)), R1, R1, R2, R3);
    }

    @Test
    public void aTapActionKeptAsTextIsRead() {
        Grid grid = new Grid();
        String[][] items = {{R1, LikedGrid.REEL}, {PHOTO, "photo"}, {R2, LikedGrid.REEL}, {VIDEO, "video"}, {R3, LikedGrid.REEL}};
        for (String[] item : items) {
            grid.tiles.add(tile("(bk.action.ig.OpenMedia, \"" + item[0] + "\", \"" + item[1] + "\")", item[0]));
        }
        assertPages(open(R2, new Screen(null, grid)), R2, R2, R3);
    }

    /**
     * Your activity's own open hands Instagram only the reel's id, with no "clips" beside it: the reels
     * are the ids in a call to the same function as the tapped one's, and the call every tile makes to
     * log the tap, which holds the photos' and carousels' ids too, is left out.
     */
    @Test
    public void yourActivitysOwnOpenPagesTheReelsByTheirCall() {
        assertPages(open(R2, activityLikes(R1, PHOTO, R2, CAROUSEL, R3)), R2, R2, R3);
        assertPages(open(R1, activityLikes(R1, PHOTO, R2, CAROUSEL, R3)), R1, R1, R2, R3);
        assertEquals(2, counted(LikedReels.OPENED));
        assertEquals(0, counted(LikedReels.FELL_BACK));

        LikedGrid.Found found = LikedGrid.read(Collections.singletonList(activityLikes(PHOTO, R1, VIDEO, R2)), R1);
        assertNotNull(found);
        assertEquals(Arrays.asList(R1, R2), found.ids);
        assertEquals(Screen.class.getName() + ", 2 up, by its call", found.where);
    }

    /** 0pKD's open takes the reel in a struct of wrapped values, five steps above the id. */
    @Test
    public void aReelOpenTakingAStructIsRead() {
        Grid grid = new Grid();
        String[] ids = {R1, PHOTO, R2, VIDEO, R3};
        for (int i = 0; i < ids.length; i++) {
            Struct item = new Struct(new Literal(ids[i]), new Literal("likes"));
            grid.tiles.add(tile(new Lispy(40 + 3 * i, isReel(ids[i]) ? OPEN_REEL_ITEM : OPEN_POST, item), ids[i]));
        }
        Screen screen = new Screen(null, grid);
        assertPages(open(R2, screen), R2, R2, R3);
        LikedGrid.Found found = LikedGrid.read(Collections.singletonList(screen), R1);
        assertNotNull(found);
        assertEquals(Screen.class.getName() + ", 5 up, by its call", found.where);
    }

    /**
     * With one reel among photos, the reel's own open finds it alone and only the logging call reads
     * more, photos included, so Instagram's viewer opens rather than paging photos.
     */
    @Test
    public void aLoneReelBesideACallEveryTileMakesKeepsInstagramsViewer() {
        Builder builder = new Builder(R2, null);
        assertSame(builder, LikedReels.opened(builder, null, activityLikes(PHOTO, R2, CAROUSEL, VIDEO)));
        assertEquals(1, counted(LikedReels.FELL_BACK));
        assertEquals(0, counted(LikedReels.OPENED));
    }

    /** The debug log of a read that found nothing says where it looked and which calls it passed, never an id. */
    @Test
    public void whatAReadMissedNamesThePlacesAndCallsButNoIds() {
        List<Object> roots = Collections.singletonList(activityLikes(PHOTO, R2, CAROUSEL));
        LikedGrid grid = new LikedGrid(R2, LikedGrid.NODES, LikedGrid.MILLIS);
        assertNull(grid.find(roots));
        String why = grid.missed(roots);
        assertTrue(why, why.startsWith("looked in 1 place: " + Screen.class.getName() + "; read "));
        assertTrue(why, why.contains("; 2 places hold the id; "));
        assertTrue(why, why.contains(" .onTap " + Lispy.class.getName() + "(function=" + Minified.class.getName() + "{id=" + TAKE_LAST + "})"));
        assertTrue(why, why.contains(Lispy.class.getName() + "(function=" + Minified.class.getName() + "{id=21235}) .arguments ArrayList [0] the id"));
        assertTrue(why, why.contains("; read 3 ids at " + Screen.class.getName() + ", 2 up, by its call"));
        assertTrue(why, why.contains("; read 1 id at " + Screen.class.getName() + ", 2 up, by its call"));
        assertFalse(why, why.contains("3612"));
    }

    /** A reel opened from another Your activity screen, such as Comments, opens as before and isn't counted. */
    @Test
    public void aReelFromAnotherYourActivityScreenOpensAsBefore() {
        LikedReels.screensWith(builder -> 1);
        Builder builder = new Builder(R2, null);
        assertSame(builder, LikedReels.opened(builder, null, activityLikes(R1, R2, R3)));
        assertEquals(0, counted(LikedReels.OPENED));
        assertEquals(0, counted(LikedReels.FELL_BACK));
    }

    @Test
    public void theListsAdapterOnScreenIsReadFirst() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        Items adapter = new Items();
        adapter.extras.put("module", "likes");
        for (String id : new String[] {R1, R2, PHOTO, R3}) {
            adapter.items.add(tile(new Action(id, id.equals(PHOTO) ? "photo" : LikedGrid.REEL), id));
        }
        FrameLayout root = new FrameLayout(activity);
        root.addView(new Shown(activity, adapter));
        activity.setContentView(root);
        ShadowLooper.idleMainLooper();

        List<Object> roots = LikedGrid.roots(activity, "the Bloks context");
        assertEquals(Arrays.asList(adapter, "the Bloks context"), roots);
        assertPages(LikedReels.opened(new Builder(R1, null), activity, new Object()), R1, R1, R2, R3);
    }

    @Test
    public void aTappedReelTheGridDoesntHoldKeepsInstagramsViewer() {
        Builder builder = new Builder("3612999999999999999_1", null);
        assertSame(builder, LikedReels.opened(builder, null, likes()));
        assertEquals(1, counted(LikedReels.FELL_BACK));
        assertEquals(0, counted(LikedReels.OPENED));
    }

    @Test
    public void aLoneReelKeepsInstagramsViewer() {
        Grid grid = new Grid();
        grid.tiles.add(tile(new Action(PHOTO, "photo"), PHOTO));
        grid.tiles.add(tile(reel(R1), R1));
        grid.tiles.add(tile(new Action(VIDEO, "video"), VIDEO));
        Builder builder = new Builder(R1, null);
        assertSame(builder, LikedReels.opened(builder, null, new Screen(null, grid)));
        assertEquals(1, counted(LikedReels.FELL_BACK));
    }

    /** A grid too big to read in the time a tap has gives up, and Instagram's viewer opens. */
    @Test
    public void aReadPastItsBudgetGivesUp() {
        Object deep = likes();
        for (int i = 0; i < 10; i++) deep = new Literal(Arrays.asList(new Literal("padding " + i), deep));
        assertNotNull("read in full", LikedGrid.read(Collections.singletonList(deep), R2));
        assertNull("out of objects", new LikedGrid(R2, 40, LikedGrid.MILLIS).find(Collections.singletonList(deep)));
    }

    @Test
    public void theSwitchStartsOff() {
        Settings.SWIPE_LIKED_REELS.resetToDefault();
        Builder builder = new Builder(R2, null);
        assertSame(builder, LikedReels.opened(builder, null, likes()));
        assertEquals(0, counted(LikedReels.OPENED));
        assertEquals(0, counted(LikedReels.FELL_BACK));
    }

    @Test
    public void pausedLeavesInstagramsViewer() {
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(app.hushgram.extension.shared.settings.HushgramPause.Reason.SWITCH);
        Builder builder = new Builder(R2, null);
        assertSame(builder, LikedReels.opened(builder, null, likes()));
        assertEquals(0, counted(LikedReels.OPENED));
    }

    @Test
    public void aListViewerThatCantBeMadeKeepsInstagramsViewer() {
        readWith((builder, ids) -> null);
        Builder builder = new Builder(R2, null);
        assertSame(builder, LikedReels.opened(builder, null, likes()));
        assertEquals(1, counted(LikedReels.FELL_BACK));
    }

    @Test
    public void aFailureKeepsInstagramsViewerAndIsReported() {
        readWith((builder, ids) -> {
            throw new IllegalStateException("no builder");
        });
        Builder builder = new Builder(R2, null);
        assertSame(builder, LikedReels.opened(builder, null, likes()));
        assertEquals(1, counted(LikedReels.FELL_BACK));
        boolean reported = false;
        for (String line : HookStatus.report()) reported |= line.contains("liked reels viewer") && line.contains("threw");
        assertTrue("reported: " + HookStatus.report(), reported);
    }

    /** The bridges the patch hasn't written answer nothing, so an unpatched build changes no viewer. */
    @Test
    public void theUnwrittenBridgesLeaveTheViewerAlone() {
        LikedReels.readWithBridges();
        Builder builder = new Builder(R2, null);
        assertSame(builder, LikedReels.opened(builder, null, likes()));
        assertEquals(0, counted(LikedReels.OPENED));
    }

    @Test
    public void noBuilderIsLeftAlone() {
        assertNull(LikedReels.opened(null, null, likes()));
    }
}
