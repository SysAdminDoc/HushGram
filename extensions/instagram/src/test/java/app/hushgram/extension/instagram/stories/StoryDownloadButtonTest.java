/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

import app.hushgram.extension.instagram.download.DownloadHistory;
import app.hushgram.extension.instagram.download.SavedDot;
import app.hushgram.extension.instagram.download.SavesForTests;
import app.hushgram.extension.instagram.download.StoryDownload;
import app.hushgram.extension.instagram.download.TickedImageView;
import app.hushgram.extension.instagram.misc.AccentHue;
import app.hushgram.extension.instagram.misc.AccentTheme;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** The Download button in a story's header (#400): where it goes, what a tap saves, and when it stays out. */
@RunWith(RobolectricTestRunner.class)
public class StoryDownloadButtonTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final AtomicBoolean on = new AtomicBoolean(true);
    private final BooleanSupplier switches = on::get;
    private final List<Object> saved = new ArrayList<>();
    private ActivityController<Activity> controller;
    private Activity activity;
    private int rowId;
    private int menuId;
    private int footerId;
    private int likeId;
    private int shareId;
    private int selfId;
    private final AtomicBoolean thumb = new AtomicBoolean(false);

    /** A story's view holder: its header root, with the row of buttons and the three-dot menu in it. */
    private final class Header {
        final FrameLayout root = new FrameLayout(activity);
        final LinearLayout row = new LinearLayout(activity);
        final ImageView other = new ImageView(activity);
        final ImageView menu = new ImageView(activity);

        Header() {
            row.setId(rowId);
            menu.setId(menuId);
            row.addView(other);
            row.addView(menu);
            root.addView(row);
        }
    }

    /**
     * A story's view holder with Instagram's bottom row too (#647): the toolbar under the story, and
     * in it the Send message box taking what the row leaves (48dp tall, as 457's) and the row with
     * Like and Share at the end. Your own toolbar sits beside it, hidden as on someone else's story.
     */
    private final class Footed {
        final Header header = new Header();
        final LinearLayout toolbar = new LinearLayout(activity);
        final View box = new View(activity);
        final LinearLayout row = new LinearLayout(activity);
        final FrameLayout like = new FrameLayout(activity);
        final ImageView share = new ImageView(activity);
        final LinearLayout self = new LinearLayout(activity);

        Footed() {
            row.setId(footerId);
            like.setId(likeId);
            share.setId(shareId);
            self.setId(selfId);
            self.setVisibility(View.GONE);
            row.addView(like);
            row.addView(share);
            toolbar.addView(box, new LinearLayout.LayoutParams(0, dp(48), 1f));
            toolbar.addView(row);
            header.root.addView(toolbar);
            header.root.addView(self);
        }

        /** Your own story: Instagram shows your own toolbar (Activity to More) under it. */
        void yourOwn() {
            self.setVisibility(View.VISIBLE);
        }

        /** The Send message box at [height] dp, as a longer hint or a reply being typed makes it. */
        void boxTall(int height) {
            box.getLayoutParams().height = dp(height);
            box.requestLayout();
        }
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    /** A story item whose Media is [media], read the way the patch's stub reads it. */
    private static final class Item {
        final Object media;

        Item(Object media) {
            this.media = media;
        }
    }

    private final StoryDownloadButton.Reader reader = new StoryDownloadButton.Reader() {
        @Override
        public Object media(Object item) {
            return ((Item) item).media;
        }

        @Override
        public View itemView(Object holder) {
            return ((Header) holder).root;
        }

        @Override
        public List<?> items(Object reel, Object from) {
            assertSame(session, from);
            if (reel == unreadable) throw new IllegalStateException("boom");
            return (List<?>) reel;
        }

        @Override
        public List<StoryDownload.Row> highlight(Object reel, View button, Object media) {
            highlightAsked.add(reel);
            return highlightRows;
        }

        @Override
        public String mediaId(Object media) {
            return media instanceof String ? (String) media : null;
        }
    };

    private final Object session = new Object();
    private final Object unreadable = new Object();
    private final List<Object> askedFront = new ArrayList<>();
    private final List<List<Object>> asked = new ArrayList<>();
    private final List<List<StoryDownload.Row>> askedMore = new ArrayList<>();
    private final List<Object> highlightAsked = new ArrayList<>();
    private List<StoryDownload.Row> highlightRows = Collections.emptyList();

    /** Binds the button as the patch does, with the reel [item] is in and something to answer a hold. */
    private void bindInReel(Item item, Header header, Object reel) {
        StoryDownloadButton.show(item, header, reel, session, reader, switches, thumb::get,
                (button, media) -> saved.add(media), (button, media, stories, more) -> {
                    askedFront.add(media);
                    asked.add(stories);
                    askedMore.add(more);
                });
    }

    @Before
    public void prepare() {
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        StoryDownloadButton.resetForTests();
        rowId = View.generateViewId();
        menuId = View.generateViewId();
        StoryDownloadButton.putIdForTests(activity, StoryDownloadButton.CONTAINER, rowId);
        StoryDownloadButton.putIdForTests(activity, StoryDownloadButton.MENU, menuId);
        StoryButtonRows.resetForTests();
        footerId = View.generateViewId();
        likeId = View.generateViewId();
        shareId = View.generateViewId();
        selfId = View.generateViewId();
        StoryButtonRows.putIdForTests(activity, StoryButtonRows.FOOTER, footerId);
        StoryButtonRows.putIdForTests(activity, StoryButtonRows.LIKE, likeId);
        StoryButtonRows.putIdForTests(activity, StoryButtonRows.SHARE, shareId);
        StoryButtonRows.putIdForTests(activity, StoryButtonRows.SELF, selfId);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @After
    public void restore() {
        StoryDownloadButton.resetForTests();
        StoryButtonRows.resetForTests();
        Settings.DOWNLOAD_BUTTON_ON_STORIES.resetToDefault();
        Settings.MARK_STORIES_SEEN.resetToDefault();
        Settings.STORY_BUTTONS_PLACE.resetToDefault();
        StoryButtonsPlace.menuInBuildForTests = null;
        Settings.DOWNLOAD_BUTTON_TICK.resetToDefault();
        Settings.ACCENT_COLOR.resetToDefault();
        Settings.ACCENT_HUE.resetToDefault();
        Settings.ACCENT_ICONS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    private void bind(Item item, Header header) {
        StoryDownloadButton.bind(item, header, reader, switches, saved::add);
    }

    private void bind(Item item, Footed story) {
        StoryDownloadButton.bind(item, story.header, reader, switches, thumb::get, saved::add);
    }

    /** Runs what's posted on the main thread, as the next frame would once Instagram's bind is done. */
    private static void afterTheBind() {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    }

    /** What the window does just before it draws a frame of [story]. */
    private static void nextFrame(Footed story) {
        story.header.root.getViewTreeObserver().dispatchOnPreDraw();
    }

    /** The color [button]'s arrow draws its lines in. */
    private static int drawnIn(ImageView button) throws ReflectiveOperationException {
        java.lang.reflect.Field line = StoryDownloadButton.Arrow.class.getDeclaredField("line");
        line.setAccessible(true);
        return ((Paint) line.get(button.getDrawable())).getColor();
    }

    /** A hold on a reel of stories asks, with every story in order and the one in front, and saves nothing yet (#745). */
    @Test
    public void holdingOnAReelAsksWithEveryStoryInOrder() {
        Header header = new Header();
        Object first = new Object();
        Object second = new Object();
        Object third = new Object();
        Item front = new Item(second);
        bindInReel(front, header, Arrays.asList(new Item(first), front, new Item(third)));

        assertTrue("the hold wasn't used, so the lift would tap too", StoryDownloadButton.find(header.row).performLongClick());

        assertEquals(1, asked.size());
        assertEquals(Arrays.asList(first, second, third), asked.get(0));
        assertSame(second, askedFront.get(0));
        assertTrue("a reel that isn't a highlight adds no rows", askedMore.get(0).isEmpty());
        assertTrue(saved.isEmpty());
        assertTrue(String.join("\n", HookStatus.report()), String.join("\n", HookStatus.report()).contains(StoryDownloadButton.HELD));
    }

    /** On a highlight the hold hands on Highlight cover and details' rows after every story, read off the reel bound (#1035). */
    @Test
    public void holdingOnAHighlightHandsOnItsRows() {
        Header header = new Header();
        Object first = new Object();
        Item front = new Item(first);
        List<Object> reel = Arrays.asList(front, new Item(new Object()));
        highlightRows = Collections.singletonList(new StoryDownload.Row("View the cover", () -> { }));
        bindInReel(front, header, reel);

        assertTrue(StoryDownloadButton.find(header.row).performLongClick());

        assertEquals(1, asked.size());
        assertEquals("the highlight's own rows, with no Download quality row on a story that offers none", highlightRows, askedMore.get(0));
        assertSame("the rows are read for the reel the header shows", reel, highlightAsked.get(0));
        assertTrue(saved.isEmpty());
    }

    /** A highlight of one story has its rows to offer, so a hold asks rather than saving as a tap does (#1035). */
    @Test
    public void holdingOnAHighlightOfOneStoryAsksForItsRows() {
        Header header = new Header();
        Object media = new Object();
        Item front = new Item(media);
        highlightRows = Collections.singletonList(new StoryDownload.Row("View the cover", () -> { }));
        bindInReel(front, header, Collections.singletonList(front));

        assertTrue(StoryDownloadButton.find(header.row).performLongClick());

        assertEquals(Collections.singletonList(Collections.singletonList(media)), asked);
        assertSame(media, askedFront.get(0));
        assertEquals("the highlight's own rows, with no Download quality row on a story that offers none", highlightRows, askedMore.get(0));
        assertTrue("nothing saves until a row is picked", saved.isEmpty());
    }

    /** What the reel lists without a Media, an ad's slot for one, stays out of Save all (#745). */
    @Test
    public void holdingLeavesOutWhatHasNothingToSave() {
        Header header = new Header();
        Object first = new Object();
        Object second = new Object();
        Item front = new Item(first);
        bindInReel(front, header, Arrays.asList(front, null, new Item(null), new Item(second)));

        StoryDownloadButton.find(header.row).performLongClick();

        assertEquals(Arrays.asList(first, second), asked.get(0));
    }

    /** With one story there is nothing to choose, so a hold saves it as a tap does (#745). */
    @Test
    public void holdingOnALoneStorySavesIt() {
        Header header = new Header();
        Object media = new Object();
        Item front = new Item(media);
        bindInReel(front, header, Collections.singletonList(front));

        assertTrue(StoryDownloadButton.find(header.row).performLongClick());

        assertTrue(asked.isEmpty());
        assertEquals(Collections.singletonList(media), saved);
    }

    /** A reel that can't be read, or that Instagram lets go of, still saves the story in front (#745). */
    @Test
    public void aReelThatCantBeReadSavesTheStoryInFront() {
        Header header = new Header();
        Object media = new Object();
        bindInReel(new Item(media), header, unreadable);

        assertTrue(StoryDownloadButton.find(header.row).performLongClick());
        assertEquals(Collections.singletonList(media), saved);

        saved.clear();
        bindInReel(new Item(media), header, null);
        assertTrue(StoryDownloadButton.find(header.row).performLongClick());
        assertEquals(Collections.singletonList(media), saved);
        assertTrue(asked.isEmpty());
    }

    /** A header recycled for another reel holds for that reel, not the one it showed first (#745). */
    @Test
    public void aRecycledHeaderHoldsForTheReelItShowsNow() {
        Header header = new Header();
        Item old = new Item(new Object());
        bindInReel(old, header, Arrays.asList(old, new Item(new Object())));
        Object first = new Object();
        Object second = new Object();
        Item front = new Item(first);
        bindInReel(front, header, Arrays.asList(front, new Item(second)));

        StoryDownloadButton.find(header.row).performLongClick();

        assertEquals(Arrays.asList(first, second), asked.get(0));
        assertSame(first, askedFront.get(0));
    }

    /** With the switch gone off since the bind, a hold hides the button and saves nothing (#745). */
    @Test
    public void holdingAfterTheSwitchWentOffSavesNothing() {
        Header header = new Header();
        Item front = new Item(new Object());
        bindInReel(front, header, Arrays.asList(front, new Item(new Object())));
        ImageView button = StoryDownloadButton.find(header.row);
        on.set(false);

        button.performLongClick();

        assertEquals(View.GONE, button.getVisibility());
        assertTrue(asked.isEmpty());
        assertTrue(saved.isEmpty());
    }

    /** A plain tap on a reel of stories still saves just the one in front (#745). */
    @Test
    public void aTapOnAReelSavesOnlyTheStoryInFront() {
        Header header = new Header();
        Object media = new Object();
        Item front = new Item(media);
        bindInReel(front, header, Arrays.asList(front, new Item(new Object())));

        StoryDownloadButton.find(header.row).performClick();

        assertEquals(Collections.singletonList(media), saved);
        assertTrue(asked.isEmpty());
    }

    /** With Tap feedback on Download on, a tap that saves ticks first; off, switched off or paused, it doesn't (#792). */
    @Test
    public void aTapTicksWithTapFeedbackOn() {
        Header header = new Header();
        Object media = new Object();
        bind(new Item(media), header);
        TickedImageView button = new TickedImageView(activity);
        button.setTag(StoryDownloadButton.find(header.row).getTag());
        BiConsumer<View, Object> saver = (view, story) -> saved.add(story);

        StoryDownloadButton.tapped(button, switches, saver);
        assertEquals("off at first", 0, button.ticks);
        assertEquals(Collections.singletonList(media), saved);

        Settings.DOWNLOAD_BUTTON_TICK.save(true);
        StoryDownloadButton.tapped(button, switches, saver);
        assertEquals(1, button.ticks);
        assertEquals(HapticFeedbackConstants.VIRTUAL_KEY, button.last);
        assertEquals(Arrays.asList(media, media), saved);

        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        StoryDownloadButton.tapped(button, switches, saver);
        PauseForTests.resume();
        on.set(false);
        StoryDownloadButton.tapped(button, switches, saver);
        assertEquals("paused or with the icon's switch off since, no tick", 1, button.ticks);
    }

    /** By the thumb (#647), the button goes before Like in the bottom row, Like and Share keep the edge, and a tap still saves. */
    @Test
    public void byTheThumbItGoesBeforeLikeAndStillSaves() {
        Footed story = new Footed();
        Object media = new Object();
        thumb.set(true);
        bind(new Item(media), story);
        ImageView button = StoryDownloadButton.find(story.row);
        assertNotNull(button);
        assertNull("not in the header too", StoryDownloadButton.find(story.header.row));
        assertEquals(0, story.row.indexOfChild(button));
        assertSame(story.like, story.row.getChildAt(1));
        assertSame(story.share, story.row.getChildAt(2));
        float density = activity.getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) button.getLayoutParams();
        assertEquals(Math.round(48 * density), params.width);
        assertEquals(Math.round(40 * density), params.height + params.topMargin + params.bottomMargin);
        bind(new Item(media), story);
        assertEquals(3, story.row.getChildCount());
        button.performClick();
        assertEquals(1, saved.size());
        assertSame(media, saved.get(0));
    }

    /** Turned off, the same button goes back before the three dots, and turned on again it comes back down. */
    @Test
    public void theSwitchMovesTheSameButtonBetweenTheRows() {
        Footed story = new Footed();
        thumb.set(true);
        bind(new Item(new Object()), story);
        ImageView button = StoryDownloadButton.find(story.row);
        thumb.set(false);
        bind(new Item(new Object()), story);
        assertSame(button, StoryDownloadButton.find(story.header.row));
        assertEquals(1, story.header.row.indexOfChild(button));
        assertSame(story.header.menu, story.header.row.getChildAt(2));
        assertEquals(2, story.row.getChildCount());
        thumb.set(true);
        bind(new Item(new Object()), story);
        assertSame(button, StoryDownloadButton.find(story.row));
        assertEquals(2, story.header.row.getChildCount());
    }

    /**
     * A story whose bottom row is hidden when the button is bound keeps it at the top, and the look
     * posted for after Instagram's bind follows the row Instagram shows or hides for the story.
     */
    @Test
    public void theLookAfterTheBindFollowsTheBottomRow() {
        Footed story = new Footed();
        thumb.set(true);
        story.toolbar.setVisibility(View.GONE);
        bind(new Item(new Object()), story);
        ImageView button = StoryDownloadButton.find(story.header.row);
        assertNotNull("a hidden bottom row leaves it in the header", button);

        // Instagram shows the row for this story after the hook ran.
        story.toolbar.setVisibility(View.VISIBLE);
        activity.setContentView(story.header.root);
        afterTheBind();
        assertSame(button, StoryDownloadButton.find(story.row));
        assertEquals(0, story.row.indexOfChild(button));

        // The next story has its row hidden by Instagram's bind, after the hook put the button below.
        bind(new Item(new Object()), story);
        story.toolbar.setVisibility(View.GONE);
        afterTheBind();
        assertSame(button, StoryDownloadButton.find(story.header.row));
        assertEquals(2, story.row.getChildCount());
    }

    /**
     * Your own highlight (#850): Instagram leaves the bottom row showing with Like and Share hidden in
     * it, over your own toolbar, and a button put there sat on Send and More. It stays at the top, also
     * after the look that follows Instagram's bind and through the frames after, and comes back down
     * on a story showing Like.
     */
    @Test
    public void aBottomRowWithLikeAndShareHiddenKeepsItAtTheTop() {
        Footed story = new Footed();
        thumb.set(true);
        story.like.setVisibility(View.GONE);
        story.share.setVisibility(View.GONE);
        story.yourOwn();
        activity.setContentView(story.header.root);
        bind(new Item(new Object()), story);
        ImageView button = StoryDownloadButton.find(story.header.row);
        assertNotNull("kept at the top", button);
        assertEquals(1, story.header.row.indexOfChild(button));
        assertEquals(2, story.row.getChildCount());
        afterTheBind();
        nextFrame(story);
        assertSame(button, StoryDownloadButton.find(story.header.row));
        assertEquals(2, story.row.getChildCount());

        story.like.setVisibility(View.VISIBLE);
        bind(new Item(new Object()), story);
        assertSame(button, StoryDownloadButton.find(story.row));
        assertEquals(0, story.row.indexOfChild(button));
    }

    /**
     * Your own story (#964): the holder was last bound for someone else's, so the bottom row still
     * shows Like when the button is bound, and Instagram hides Like and Share and shows your own
     * toolbar after its bind is done. The button goes back up with the next frame instead of staying
     * on your own toolbar, and comes back down on a story showing Like.
     */
    @Test
    public void aBottomRowThatHidesLikeLaterSendsItBackUp() {
        Footed story = new Footed();
        thumb.set(true);
        activity.setContentView(story.header.root);
        bind(new Item(new Object()), story);
        ImageView button = StoryDownloadButton.find(story.row);
        assertNotNull(button);
        afterTheBind();
        nextFrame(story);
        assertSame("Like still shows, so it stays by the thumb", button, StoryDownloadButton.find(story.row));

        story.like.setVisibility(View.INVISIBLE);
        story.share.setVisibility(View.GONE);
        story.yourOwn();
        nextFrame(story);
        assertSame(button, StoryDownloadButton.find(story.header.row));
        assertEquals(1, story.header.row.indexOfChild(button));
        assertEquals(2, story.row.getChildCount());
        nextFrame(story);
        assertSame("and stays up", button, StoryDownloadButton.find(story.header.row));

        story.like.setVisibility(View.VISIBLE);
        story.share.setVisibility(View.VISIBLE);
        story.self.setVisibility(View.GONE);
        bind(new Item(new Object()), story);
        assertSame(button, StoryDownloadButton.find(story.row));
        nextFrame(story);
        assertSame("a row showing Like keeps it", button, StoryDownloadButton.find(story.row));
    }

    /**
     * A story whose header has no row of buttons (#964): the bottom row shows Like when the button is
     * bound, so it goes there, and once Instagram's bind hides Like and Share it comes out of the row
     * rather than sitting on your own toolbar.
     */
    @Test
    public void withoutAHeaderRowABottomRowLosingLikeLetsItGo() {
        Footed story = new Footed();
        story.header.root.removeView(story.header.row);
        thumb.set(true);
        activity.setContentView(story.header.root);
        bind(new Item(new Object()), story);
        assertNotNull(StoryDownloadButton.find(story.row));
        story.like.setVisibility(View.GONE);
        story.share.setVisibility(View.GONE);
        story.yourOwn();
        afterTheBind();
        assertNull(StoryDownloadButton.find(story.row));
        assertEquals(2, story.row.getChildCount());
    }

    /**
     * #647: on someone else's story Instagram can hide Like and Share after the button went in the
     * bottom row, and the Send message box takes the row's width and grows taller. Your own toolbar
     * stays hidden. That read as your own story and sent the button back up over the story; it stays
     * in the row, beside the box and never over it, at every height.
     */
    @Test
    public void someoneElsesReplyBoxGrowingKeepsItByTheThumb() {
        Footed story = new Footed();
        thumb.set(true);
        activity.setContentView(story.header.root);
        bind(new Item(new Object()), story);
        afterTheBind();
        nextFrame(story);
        ImageView button = StoryDownloadButton.find(story.row);
        assertNotNull(button);

        story.like.setVisibility(View.GONE);
        story.share.setVisibility(View.GONE);
        story.boxTall(96);
        nextFrame(story);
        afterTheBind();
        nextFrame(story);
        assertSame("still by the thumb", button, StoryDownloadButton.find(story.row));
        assertNull("not back over the story", StoryDownloadButton.find(story.header.row));
        assertEquals(2, story.header.row.getChildCount());
        besideTheBox(story, button);

        story.boxTall(48);
        story.like.setVisibility(View.VISIBLE);
        story.share.setVisibility(View.VISIBLE);
        nextFrame(story);
        assertSame(button, StoryDownloadButton.find(story.row));
        assertEquals("still before Like", story.row.indexOfChild(button) + 1, story.row.indexOfChild(story.like));
    }

    /**
     * #647: someone else's story bound with Like and Share already hidden and the Send message box
     * already tall, as when Instagram, or their Hide switches, emptied the row for the story before
     * the button was bound. The button goes in the row from the bind and stays there.
     */
    @Test
    public void someoneElsesReplyBoxTallAtTheBindPutsItByTheThumb() {
        Footed story = new Footed();
        thumb.set(true);
        story.like.setVisibility(View.GONE);
        story.share.setVisibility(View.GONE);
        story.boxTall(96);
        activity.setContentView(story.header.root);
        bind(new Item(new Object()), story);
        ImageView button = StoryDownloadButton.find(story.row);
        assertNotNull("by the thumb from the bind", button);
        afterTheBind();
        nextFrame(story);
        assertSame(button, StoryDownloadButton.find(story.row));
        assertEquals(2, story.header.row.getChildCount());
        besideTheBox(story, button);
    }

    /**
     * #647: a bottom row Instagram shows only after the look that follows its bind left the button
     * at the top for the rest of the story, as nothing looked at the header again. With the next
     * frame after the row shows, it comes down before Like.
     */
    @Test
    public void aBottomRowShownAfterTheLookBringsItDown() {
        Footed story = new Footed();
        thumb.set(true);
        story.toolbar.setVisibility(View.GONE);
        activity.setContentView(story.header.root);
        bind(new Item(new Object()), story);
        afterTheBind();
        nextFrame(story);
        ImageView button = StoryDownloadButton.find(story.header.row);
        assertNotNull("up while the row is hidden", button);

        story.toolbar.setVisibility(View.VISIBLE);
        nextFrame(story);
        assertSame(button, StoryDownloadButton.find(story.row));
        assertEquals(0, story.row.indexOfChild(button));
        assertEquals(2, story.header.row.getChildCount());
    }

    /** Lays [story]'s toolbar out 720 pixels wide and checks [button] sits in it past the Send message box's end. */
    private static void besideTheBox(Footed story, View button) {
        story.toolbar.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        story.toolbar.layout(0, 0, 720, story.toolbar.getMeasuredHeight());
        assertTrue("the box keeps a width", story.box.getWidth() > 0);
        int left = story.row.getLeft() + button.getLeft();
        assertTrue("starts past the box's end", left >= story.box.getRight());
        assertTrue("ends on the toolbar", story.row.getLeft() + button.getRight() <= 720);
    }

    /** Lays [row] out [width] pixels wide and 100 tall, as the window would. */
    private static void layOut(LinearLayout row, int width) {
        row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY));
        row.layout(0, 0, width, 100);
    }

    private static int middle(View view) {
        return view.getLeft() + view.getWidth() / 2;
    }

    /**
     * #891: in the bottom row the Seen and Download buttons sat 48dp apart while Instagram puts Like and
     * Share closer, so the gaps along the row didn't match. On a 1080 pixel row, each button's middle is
     * now as far from the next one's as Like's is from Share's, and the Send message box ends as far
     * from the first button's middle as it did from Like's.
     */
    @Test
    public void theBottomRowSpacesOurButtonsAsInstagramSpacesLikeAndShare() {
        LinearLayout row = new LinearLayout(activity);
        row.setId(footerId);
        View box = new View(activity);
        row.addView(box, new LinearLayout.LayoutParams(0, 100, 1f));
        FrameLayout like = new FrameLayout(activity);
        like.setId(likeId);
        LinearLayout.LayoutParams likeAt = new LinearLayout.LayoutParams(36, 100);
        likeAt.setMarginStart(14);
        row.addView(like, likeAt);
        ImageView share = new ImageView(activity);
        share.setId(shareId);
        LinearLayout.LayoutParams shareAt = new LinearLayout.LayoutParams(36, 100);
        shareAt.setMarginStart(4);
        shareAt.setMarginEnd(14);
        row.addView(share, shareAt);
        FrameLayout root = new FrameLayout(activity);
        root.addView(row);
        activity.setContentView(root);
        layOut(row, 1080);
        int pitch = middle(share) - middle(like);
        int boxToLike = middle(like) - box.getRight();
        int likeAtStart = middle(like);
        assertEquals(40, pitch);

        ImageView seen = new ImageView(activity);
        ImageView download = new ImageView(activity);
        BiConsumer<LinearLayout, View> intoHeader = LinearLayout::addView;
        StoryButtonRows.place(seen, root, null, row, true, intoHeader, false, "test");
        StoryButtonRows.place(download, root, null, row, true, intoHeader, false, "test");
        assertEquals(Arrays.asList(box, seen, download, like, share), children(row));
        layOut(row, 1080);
        row.getViewTreeObserver().dispatchOnPreDraw();
        layOut(row, 1080);

        assertEquals("Seen to Download", pitch, middle(download) - middle(seen));
        assertEquals("Download to Like", pitch, middle(like) - middle(download));
        assertEquals("Like to Share", pitch, middle(share) - middle(like));
        assertEquals("the box to the first button", boxToLike, middle(seen) - box.getRight());
        assertEquals("Like stays where it was", likeAtStart, middle(like));
        float density = activity.getResources().getDisplayMetrics().density;
        assertEquals("still 40dp of the row's height", Math.round(40 * density),
                seen.getLayoutParams().height + ((LinearLayout.LayoutParams) seen.getLayoutParams()).topMargin
                        + ((LinearLayout.LayoutParams) seen.getLayoutParams()).bottomMargin);

        row.getViewTreeObserver().dispatchOnPreDraw();
        layOut(row, 1080);
        assertEquals("a second frame changes nothing", pitch, middle(download) - middle(seen));
        assertEquals(boxToLike, middle(seen) - box.getRight());
    }

    private static List<View> children(LinearLayout row) {
        List<View> all = new ArrayList<>();
        for (int i = 0; i < row.getChildCount(); i++) all.add(row.getChildAt(i));
        return all;
    }

    /**
     * With Icons in the accent color on, the arrow takes the shade Instagram's own icons on a story
     * take, as the heart beside it and the three dots do, and turns white again once it's off (#963).
     */
    @Test
    public void theArrowTakesTheAccentInstagramsStoryIconsTake() throws ReflectiveOperationException {
        Footed story = new Footed();
        thumb.set(true);
        bind(new Item(new Object()), story);
        ImageView button = StoryDownloadButton.find(story.row);
        assertEquals(Color.WHITE, drawnIn(button));

        Settings.ACCENT_COLOR.save(true);
        Settings.ACCENT_HUE.save(AccentHue.TEAL);
        Settings.ACCENT_ICONS.save(true);
        int shade = AccentTheme.storyButton(ColorStateList.valueOf(Color.WHITE)).getDefaultColor();
        assertTrue("a shade of its own", shade != Color.WHITE);
        bind(new Item(new Object()), story);
        assertEquals("by Like", shade, drawnIn(button));

        thumb.set(false);
        bind(new Item(new Object()), story);
        assertSame(button, StoryDownloadButton.find(story.header.row));
        assertEquals("by the three dots", shade, drawnIn(button));

        Settings.ACCENT_ICONS.save(false);
        bind(new Item(new Object()), story);
        assertEquals(Color.WHITE, drawnIn(button));
    }

    /** A story with no bottom row in its layout, as your own, keeps the button at the top. */
    @Test
    public void aStoryWithoutTheBottomRowKeepsItAtTheTop() {
        Header header = new Header();
        thumb.set(true);
        StoryDownloadButton.bind(new Item(new Object()), header, reader, switches, thumb::get, saved::add);
        assertNotNull(StoryDownloadButton.find(header.row));
        assertTrue(String.join("\n", HookStatus.report()), HookStatus.missing(
                app.hushgram.extension.instagram.settings.FamilyNames.STORY_DOWNLOAD).isEmpty());
    }

    /**
     * Where story buttons sit starts in the header, waits on a button to move, and reads the header
     * while paused (#647, #1012). The story menu isn't the bottom row.
     */
    @Test
    public void whereTheButtonsSitStartsInTheHeaderAndWaitsOnAButton() {
        assertEquals(StoryButtonsPlace.HEADER, Settings.STORY_BUTTONS_PLACE.defaultValue);
        assertEquals(false, StoryButtonRows.byThumb());
        assertEquals(false, Settings.STORY_BUTTONS_PLACE.isAvailable());
        Settings.DOWNLOAD_BUTTON_ON_STORIES.save(true);
        assertTrue(Settings.STORY_BUTTONS_PLACE.isAvailable());
        Settings.DOWNLOAD_BUTTON_ON_STORIES.save(false);
        Settings.MARK_STORIES_SEEN.save(true);
        assertTrue(Settings.STORY_BUTTONS_PLACE.isAvailable());
        Settings.STORY_BUTTONS_PLACE.save(StoryButtonsPlace.THUMB);
        assertTrue(StoryButtonRows.byThumb());
        StoryButtonsPlace.menuInBuildForTests = true;
        Settings.STORY_BUTTONS_PLACE.save(StoryButtonsPlace.MENU);
        assertEquals(false, StoryButtonRows.byThumb());
        Settings.STORY_BUTTONS_PLACE.save(StoryButtonsPlace.THUMB);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(false, StoryButtonRows.byThumb());
        assertEquals(StoryButtonsPlace.HEADER, StoryButtonsPlace.now());
    }

    /**
     * #1012: in the story menu the Download button leaves the story, since the menu's Download row
     * stands for it. A build without the menu's hooks keeps it on the story.
     */
    @Test
    public void theButtonLeavesTheStoryWhenTheButtonsSitInTheMenu() {
        Settings.DOWNLOAD_BUTTON_ON_STORIES.save(true);
        assertTrue(StoryDownloadButton.onTheStory());
        Settings.STORY_BUTTONS_PLACE.save(StoryButtonsPlace.MENU);
        StoryButtonsPlace.menuInBuildForTests = true;
        assertEquals(false, StoryDownloadButton.onTheStory());
        assertTrue("its switch is still on", StoryDownloadButton.switchedOn());
        StoryButtonsPlace.menuInBuildForTests = false;
        assertEquals(StoryButtonsPlace.HEADER, StoryButtonsPlace.now());
        assertTrue("no menu rows in the build, so it stays", StoryDownloadButton.onTheStory());
    }

    @Test
    public void theSwitchStartsOff() {
        assertEquals(Boolean.FALSE, Settings.DOWNLOAD_BUTTON_ON_STORIES.defaultValue);
        assertEquals(false, StoryDownloadButton.switchedOn());
    }

    @Test
    public void onPutsOneButtonBeforeTheMenuAndATapSavesTheStory() {
        Header header = new Header();
        Object media = new Object();
        bind(new Item(media), header);
        ImageView button = StoryDownloadButton.find(header.row);
        assertNotNull(button);
        assertEquals(1, header.row.indexOfChild(button));
        assertSame(header.menu, header.row.getChildAt(2));
        assertEquals("Download", String.valueOf(button.getContentDescription()));
        assertTrue(button.getDrawable() instanceof StoryDownloadButton.Arrow);
        bind(new Item(media), header);
        assertEquals(3, header.row.getChildCount());
        button.performClick();
        assertEquals(1, saved.size());
        assertSame(media, saved.get(0));
    }

    /** #1224: the Speed button showing up on a video goes before Download, which stays by the menu. */
    @Test
    public void aButtonAddedLaterGoesBeforeDownloadSoItStaysByTheMenu() {
        Header header = new Header();
        bind(new Item(new Object()), header);
        ImageView download = StoryDownloadButton.find(header.row);
        View speed = new View(activity);
        StoryDownloadButton.insertBeforeDownload(header.row, speed);
        assertEquals(1, header.row.indexOfChild(speed));
        assertEquals(2, header.row.indexOfChild(download));
        assertSame(header.menu, header.row.getChildAt(3));

        Header bare = new Header();
        View alone = new View(activity);
        StoryDownloadButton.insertBeforeDownload(bare.row, alone);
        assertEquals("without Download it goes before the menu", 1, bare.row.indexOfChild(alone));
        assertSame(bare.menu, bare.row.getChildAt(2));
    }

    /**
     * #792: with Mark what you've saved on, a story saved before shows the green dot on its Download
     * button, which a recycled header drops for a story never saved and the switch going off takes away.
     */
    @Test
    public void aStorySavedBeforeGetsTheGreenDot() throws Exception {
        Context application = activity.getApplicationContext();
        SavesForTests.forgetHistoryForTests();
        try {
            Settings.DOWNLOAD_SKIP_SAVED.save(true);
            Settings.DOWNLOAD_SAVED_MARK.save(true);
            SavesForTests.rememberSave(application, "3456", "file:///saved.mp4");
            Header header = new Header();
            bind(new Item("3456_12"), header);
            ImageView button = StoryDownloadButton.find(header.row);
            assertNotNull("still found under the dot", button);
            assertTrue("its <pk>_<owner> id read as the pk a save keeps", SavesForTests.dotted(button.getDrawable()));
            assertTrue(SavedDot.unwrap(button.getDrawable()) instanceof StoryDownloadButton.Arrow);

            bind(new Item("7890"), header);
            assertSame(button, StoryDownloadButton.find(header.row));
            assertEquals(3, header.row.getChildCount());
            assertFalse("a story never saved has none", SavesForTests.dotted(button.getDrawable()));

            bind(new Item("3456"), header);
            assertTrue(SavesForTests.dotted(button.getDrawable()));
            Settings.DOWNLOAD_SAVED_MARK.save(false);
            bind(new Item("3456"), header);
            assertTrue("the plain arrow with the switch off", button.getDrawable() instanceof StoryDownloadButton.Arrow);
        } finally {
            Settings.DOWNLOAD_SAVED_MARK.resetToDefault();
            Settings.DOWNLOAD_SKIP_SAVED.resetToDefault();
            DownloadHistory.clear(application);
            SavesForTests.forgetHistoryForTests();
        }
    }

    @Test
    public void aRecycledHeaderFollowsItsNewStory() {
        Header header = new Header();
        Object first = new Object();
        Object second = new Object();
        bind(new Item(first), header);
        bind(new Item(second), header);
        StoryDownloadButton.find(header.row).performClick();
        assertEquals(1, saved.size());
        assertSame(second, saved.get(0));
    }

    @Test
    public void aStoryWithNoMediaHidesTheButtonAndItCantSave() {
        Header header = new Header();
        bind(new Item(new Object()), header);
        ImageView button = StoryDownloadButton.find(header.row);
        bind(new Item(null), header);
        assertEquals(View.GONE, button.getVisibility());
        button.performClick();
        assertTrue(saved.isEmpty());
    }

    @Test
    public void offHidesItAndANeverOnSwitchAddsNothing() {
        Header never = new Header();
        on.set(false);
        bind(new Item(new Object()), never);
        assertNull(StoryDownloadButton.find(never.row));
        assertEquals(2, never.row.getChildCount());

        on.set(true);
        Header header = new Header();
        bind(new Item(new Object()), header);
        ImageView button = StoryDownloadButton.find(header.row);
        on.set(false);
        bind(new Item(new Object()), header);
        assertEquals(View.GONE, button.getVisibility());
        button.performClick();
        assertTrue(saved.isEmpty());
    }

    @Test
    public void aTapAfterTheSwitchWentOffDoesNothing() {
        Header header = new Header();
        bind(new Item(new Object()), header);
        ImageView button = StoryDownloadButton.find(header.row);
        on.set(false);
        button.performClick();
        assertTrue(saved.isEmpty());
        assertEquals(View.GONE, button.getVisibility());
    }

    @Test
    public void pausedReadsAsOff() {
        Settings.DOWNLOAD_BUTTON_ON_STORIES.save(true);
        assertTrue(StoryDownloadButton.switchedOn());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals(false, StoryDownloadButton.switchedOn());
    }

    @Test
    public void aHeaderWithoutTheRowIsReportedAndLeftAlone() {
        Header header = new Header();
        header.root.removeView(header.row);
        bind(new Item(new Object()), header);
        assertEquals(0, header.root.getChildCount());
        assertTrue(String.join("\n", HookStatus.report()), String.join("\n", HookStatus.report())
                .contains(StoryDownloadButton.CONTAINER));
    }

    @Test
    public void nothingThrowsIntoInstagram() {
        StoryDownloadButton.bind(null, null, reader, switches, saved::add);
        StoryDownloadButton.bind(new Item(new Object()), new Header(), reader, () -> {
            throw new IllegalStateException("boom");
        }, saved::add);
        Header header = new Header();
        bind(new Item(new Object()), header);
        StoryDownloadButton.find(header.row).setTag("not a story");
        StoryDownloadButton.find(header.row).performClick();
        StoryDownloadButton.bind(new Item(new Object()), header, reader, switches, media -> {
            throw new IllegalStateException("boom");
        });
        StoryDownloadButton.find(header.row).performClick();
        assertNotNull(StoryDownloadButton.find(header.row));
    }
}
