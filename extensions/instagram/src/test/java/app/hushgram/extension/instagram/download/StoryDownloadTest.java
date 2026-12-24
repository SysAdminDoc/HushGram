/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Looper;
import android.text.SpannableString;
import android.view.Menu;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.PopupMenu;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowPopupMenu;
import org.robolectric.shadows.ShadowToast;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.instagram.stories.StoryButtonsPlace;
import app.hushgram.extension.instagram.stories.StoryListHold;
import app.hushgram.extension.instagram.stories.StoryLoop;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** What the story menu's hooks answer, and what a tap on Download does with them. */
@RunWith(RobolectricTestRunner.class)
public class StoryDownloadTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After
    public void tearDown() {
        Story.media = null;
        Story.video = false;
        Story.manifest = null;
        Story.flagged = null;
        Story.posted = null;
        Story.id = null;
        Story.account = null;
        Story.altText = null;
        ListHold.over.clear();
        Built.storyLoop = false;
        Built.storySpeed = false;
        Built.storyDownload = false;
        Built.storyPriority = false;
        Built.menuItems = false;
        Built.videoDownload = false;
        Settings.POST_DETAILS.resetToDefault();
        Settings.HIDDEN_MENU_ITEMS.resetToDefault();
        Settings.MENU_ORDER.resetToDefault();
        Settings.STORY_BUTTONS_PLACE.resetToDefault();
        Settings.DOWNLOAD_BUTTON_ON_STORIES.resetToDefault();
        StoryLoop.forget();
        StoryDownload.building(null);
        HookStatus.clear();
        Settings.DOWNLOAD_STORIES.save(true);
        Settings.LOOP_STORIES.resetToDefault();
        Settings.STORY_SPEED_IN_MENU.resetToDefault();
        Settings.STORY_COPY_TEXT_IN_MENU.resetToDefault();
        Settings.STORY_PRIORITY.resetToDefault();
        Settings.STORY_PRIORITY_ACCOUNTS.resetToDefault();
        Utils.setActivity(null);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    /** With the switch on, Download goes at the end of any story's menu, and only once. */
    @Test
    public void withTheSwitchOnEveryStoryOffersDownload() {
        CharSequence[] menu = {"Report", "Mute"};
        assertArrayEquals(new CharSequence[] {"Report", "Mute", "Download"}, StoryDownload.labels(menu));

        CharSequence[] already = {"Report", new SpannableString("Download")};
        assertSame(already, StoryDownload.labels(already));

        assertArrayEquals(new CharSequence[] {"Download"}, StoryDownload.labels(new CharSequence[0]));
        assertNull(StoryDownload.labels(null));
    }

    /** Off, the menu and every tap are Instagram's own. */
    @Test
    public void offInstagramDecides() {
        Settings.DOWNLOAD_STORIES.save(false);
        CharSequence[] menu = {"Report", "Mute"};
        assertSame(menu, StoryDownload.labels(menu));
        assertFalse("a tap was taken from Instagram", StoryDownload.save("Download", new Object()));
    }

    /** Any label but Download goes on to Instagram's handler. */
    @Test
    public void anotherLabelGoesOn() {
        assertFalse(StoryDownload.save("Report", new Object()));
        assertFalse(StoryDownload.save(null, new Object()));
    }

    /**
     * A tap on Download is HushGram's, even when the story gives nothing to save: an unpatched
     * build's bridges answer nothing, so the save can't start, and the toast says so. The label
     * counts however the menu styled it.
     */
    @Test
    public void aTapWithNothingToSaveSaysSo() {
        assertTrue(StoryDownload.save(new SpannableString("Download"), new Object()));
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertEquals("Download failed", String.valueOf(ShadowToast.getTextOfLatestToast()));
    }

    /** Without the bridges written, a story has no picture, and the read doesn't throw. */
    @Test
    public void anUnpatchedStoryHasNoPicture() {
        assertTrue(StoryDownload.pictures(new Object()).isEmpty());
    }

    /**
     * A photo story with music, which Instagram serves as a video, gets Download as video and
     * Download as photo instead of Download, once. A filmed video gets Download and Download as
     * photo (#215), once, and a photo keeps its one Download.
     */
    @Test
    public void aPhotoWithMusicOffersBothSaves() {
        CharSequence[] menu = {"Report", "Mute"};
        assertArrayEquals(new CharSequence[] {"Report", "Mute", "Download as video", "Download as photo"},
                StoryDownload.labels(menu, StoryDownload.Rows.VIDEO_AND_PHOTO));
        assertArrayEquals(new CharSequence[] {"Report", "Mute", "Download"}, StoryDownload.labels(menu, StoryDownload.Rows.DOWNLOAD));
        assertArrayEquals(new CharSequence[] {"Report", "Mute", "Download", "Download as photo"},
                StoryDownload.labels(menu, StoryDownload.Rows.DOWNLOAD_AND_PHOTO));

        CharSequence[] already = {"Report", new SpannableString("Download as video"), "Download as photo"};
        assertSame(already, StoryDownload.labels(already, StoryDownload.Rows.VIDEO_AND_PHOTO));
        CharSequence[] filmed = {"Report", "Download", "Download as photo"};
        assertSame(filmed, StoryDownload.labels(filmed, StoryDownload.Rows.DOWNLOAD_AND_PHOTO));
    }

    /**
     * The menu a builder names comes back to labels(), and a story the bridges can't read, as in an
     * unpatched build, counts as no photo with music, so its menu keeps the one Download.
     */
    @Test
    public void aStoryThatCantBeReadKeepsOneDownload() {
        StoryDownload.building(new Object());
        assertArrayEquals(new CharSequence[] {"Report", "Download"}, StoryDownload.labels(new CharSequence[] {"Report"}));
        StoryDownload.building(null);
        assertArrayEquals(new CharSequence[] {"Report", "Download"}, StoryDownload.labels(new CharSequence[] {"Report"}));
        assertEquals(StoryDownload.Rows.DOWNLOAD, StoryDownload.rows(null));
    }

    /**
     * A story the menu gets as a video is a photo with music when it was posted as a photo, which
     * is how Instagram's own story viewer tells one, or when its upload flagged it as one (#98).
     * A filmed video, or one that doesn't say how it was posted, is a video. Without a video there's
     * only the picture, whatever the story says, and with no story there's nothing to go on.
     */
    @Test
    @Config(shadows = Story.class)
    public void aStoryIsAPhotoWithMusicByHowItWasPosted() {
        Object media = new Object();
        assertEquals(StoryDownload.Kind.UNREAD, StoryDownload.kind(null));

        Story.video = true;
        Story.posted = StoryDownload.POSTED_PHOTO;
        assertEquals(StoryDownload.Kind.POSTED_AS_PHOTO, StoryDownload.kind(media));
        Story.posted = 2;
        assertEquals(StoryDownload.Kind.POSTED_AS_VIDEO, StoryDownload.kind(media));
        Story.posted = null;
        assertEquals(StoryDownload.Kind.NO_POSTED_TYPE, StoryDownload.kind(media));
        Story.flagged = true;
        assertEquals(StoryDownload.Kind.FLAGGED, StoryDownload.kind(media));

        Story.flagged = null;
        Story.posted = StoryDownload.POSTED_PHOTO;
        Story.video = false;
        Story.manifest = "<MPD/>";
        assertEquals("a video Instagram only streams", StoryDownload.Kind.POSTED_AS_PHOTO, StoryDownload.kind(media));

        Story.manifest = null;
        assertEquals(StoryDownload.Kind.PHOTO, StoryDownload.kind(media));
        Story.flagged = true;
        assertEquals("a flagged photo with no video", StoryDownload.Kind.PHOTO, StoryDownload.kind(media));
    }

    /**
     * The menu of a video posted as a photo gets Download as video and Download as photo, a filmed
     * video's gets Download and Download as photo (#215), a photo's keeps its one Download, and the
     * report counts what each story was.
     */
    @Test
    @Config(shadows = Story.class)
    public void aVideoPostedAsAPhotoOffersBothSavesAndIsCounted() {
        StoryDownload.building(new Object());
        Story.media = new Object();
        Story.video = true;
        Story.posted = StoryDownload.POSTED_PHOTO;
        assertArrayEquals(new CharSequence[] {"Report", "Download as video", "Download as photo"},
                StoryDownload.labels(new CharSequence[] {"Report"}));

        Story.posted = 2;
        assertArrayEquals(new CharSequence[] {"Report", "Download", "Download as photo"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
        Story.posted = null;
        assertArrayEquals(new CharSequence[] {"Report", "Download", "Download as photo"},
                StoryDownload.labels(new CharSequence[] {"Report"}));

        Story.video = false;
        assertArrayEquals(new CharSequence[] {"Report", "Download"}, StoryDownload.labels(new CharSequence[] {"Report"}));

        String report = String.valueOf(HookStatus.report());
        assertTrue(report, report.contains("video posted as a photo 1"));
        assertTrue(report, report.contains("video posted as a video 1"));
        assertTrue(report, report.contains("video with no posted type 1"));
        assertTrue(report, report.contains("photo 1"));
    }

    /**
     * #339: your own highlight's menu is a list, and it gets Download at its end, in place and only
     * once. Off, it's Instagram's own, and a list that can't take more stays as it was.
     */
    @Test
    public void yourOwnHighlightsMenuOffersDownload() {
        List<Object> menu = new ArrayList<>(Arrays.asList("Edit highlight", "Send to"));
        StoryDownload.labelList(menu);
        assertEquals(Arrays.asList("Edit highlight", "Send to", "Download"), menu);
        StoryDownload.labelList(menu);
        assertEquals("added twice", 3, menu.size());

        List<Object> styled = new ArrayList<>(Arrays.asList("Edit highlight", new SpannableString("Download")));
        StoryDownload.labelList(styled);
        assertEquals(2, styled.size());

        StoryDownload.labelList(null);
        List<Object> fixed = Collections.unmodifiableList(new ArrayList<>(Arrays.asList("Edit highlight")));
        StoryDownload.labelList(fixed);
        assertEquals(1, fixed.size());

        Settings.DOWNLOAD_STORIES.save(false);
        List<Object> off = new ArrayList<>(Arrays.asList("Edit highlight"));
        StoryDownload.labelList(off);
        assertEquals(Arrays.asList("Edit highlight"), off);
    }

    /** A highlight that's a photo story with music gets both rows in its list, as any story's menu does. */
    @Test
    @Config(shadows = Story.class)
    public void aHighlightWithMusicGetsBothRows() {
        StoryDownload.building(new Object());
        Story.media = new Object();
        Story.video = true;
        Story.posted = StoryDownload.POSTED_PHOTO;
        List<Object> menu = new ArrayList<>(Arrays.asList("Edit highlight"));
        StoryDownload.labelList(menu);
        assertEquals(Arrays.asList("Edit highlight", "Download as video", "Download as photo"), menu);
    }

    /**
     * #726: on a photo story with music, the header's Download button asks under itself whether to
     * save the video or the photo, as the menu's two rows do, and the row picked starts that save.
     * A plain photo saves straight away, with no list. The story holds still under the list (#745).
     */
    @Test
    @Config(shadows = {Story.class, ListHold.class})
    public void theHeaderButtonAsksVideoOrPhotoOnAPhotoWithMusic() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible();
        try {
            Activity activity = controller.get();
            FrameLayout root = new FrameLayout(activity);
            ImageView button = new ImageView(activity);
            root.addView(button);
            activity.setContentView(root);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Object media = new Object();
            Story.video = true;
            Story.posted = StoryDownload.POSTED_PHOTO;

            StoryDownload.saveStory(button, media);
            PopupMenu asked = ShadowPopupMenu.getLatestPopupMenu();
            assertNotNull("the button saved without asking", asked);
            assertEquals("the story runs on under the list", Collections.singletonList(asked), ListHold.over);
            Menu rows = asked.getMenu();
            assertEquals(2, rows.size());
            assertEquals("Download as video", String.valueOf(rows.getItem(0).getTitle()));
            assertEquals("Download as photo", String.valueOf(rows.getItem(1).getTitle()));
            String report = String.valueOf(HookStatus.report());
            assertTrue(report, report.contains(StoryDownload.BUTTON_ASKED));

            ShadowToast.reset();
            assertTrue(Shadows.shadowOf(asked).getOnMenuItemClickListener().onMenuItemClick(rows.getItem(1)));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("the photo save didn't run", "Download failed", String.valueOf(ShadowToast.getTextOfLatestToast()));
            asked.dismiss();

            Story.video = false;
            Story.posted = null;
            ShadowToast.reset();
            StoryDownload.saveStory(button, media);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertTrue("a plain photo asked", asked == ShadowPopupMenu.getLatestPopupMenu());
            assertEquals("Download failed", String.valueOf(ShadowToast.getTextOfLatestToast()));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /** A press and hold on the button offers the story in front or the whole reel, each row does its own save, and the story holds still under the list (#745). */
    @Test
    @Config(shadows = {Story.class, ListHold.class})
    public void holdingTheButtonOffersThisStoryOrAllOfThem() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible();
        try {
            Activity activity = controller.get();
            FrameLayout root = new FrameLayout(activity);
            ImageView button = new ImageView(activity);
            root.addView(button);
            activity.setContentView(root);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Object front = new Object();
            List<Object> stories = Arrays.asList(new Object(), front, new Object());
            List<List<?>> all = new ArrayList<>();

            StoryDownload.ask(button, front, stories, all::add);
            PopupMenu asked = ShadowPopupMenu.getLatestPopupMenu();
            assertNotNull("the hold asked nothing", asked);
            assertEquals("the story runs on under the list", Collections.singletonList(asked), ListHold.over);
            Menu rows = asked.getMenu();
            assertEquals(2, rows.size());
            assertEquals("Download", String.valueOf(rows.getItem(0).getTitle()));
            assertEquals("Save all", String.valueOf(rows.getItem(1).getTitle()));

            assertTrue(Shadows.shadowOf(asked).getOnMenuItemClickListener().onMenuItemClick(rows.getItem(1)));
            assertEquals(1, all.size());
            assertSame(stories, all.get(0));

            ShadowToast.reset();
            assertTrue(Shadows.shadowOf(asked).getOnMenuItemClickListener().onMenuItemClick(rows.getItem(0)));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("Download saved the whole reel", 1, all.size());
            assertEquals("the one story's save didn't run", "Download failed", String.valueOf(ShadowToast.getTextOfLatestToast()));
            asked.dismiss();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /**
     * Highlight cover and details' rows follow Download and Save all: View the cover runs its own
     * action, a greyed line can't be picked and runs nothing, and a highlight of one story gets no
     * Save all (#1035).
     */
    @Test
    @Config(shadows = {Story.class, ListHold.class})
    public void aHighlightsRowsFollowDownloadAndSaveAll() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible();
        try {
            Activity activity = controller.get();
            FrameLayout root = new FrameLayout(activity);
            ImageView button = new ImageView(activity);
            root.addView(button);
            activity.setContentView(root);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Object front = new Object();
            List<Object> stories = Arrays.asList(front, new Object());
            List<List<?>> all = new ArrayList<>();
            List<String> ran = new ArrayList<>();
            List<StoryDownload.Row> more = Arrays.asList(
                    new StoryDownload.Row("View the cover", () -> ran.add("cover")),
                    new StoryDownload.Row("Stories: 2", null));

            StoryDownload.askAll(button, front, stories, all::add, more);
            PopupMenu asked = ShadowPopupMenu.getLatestPopupMenu();
            assertNotNull("the hold asked nothing", asked);
            Menu rows = asked.getMenu();
            assertEquals(4, rows.size());
            assertEquals("Download", String.valueOf(rows.getItem(0).getTitle()));
            assertEquals("Save all", String.valueOf(rows.getItem(1).getTitle()));
            assertEquals("View the cover", String.valueOf(rows.getItem(2).getTitle()));
            assertEquals("Stories: 2", String.valueOf(rows.getItem(3).getTitle()));
            assertTrue(rows.getItem(2).isEnabled());
            assertFalse("a line that only says something is greyed", rows.getItem(3).isEnabled());

            Shadows.shadowOf(asked).getOnMenuItemClickListener().onMenuItemClick(rows.getItem(2));
            assertEquals(Collections.singletonList("cover"), ran);
            Shadows.shadowOf(asked).getOnMenuItemClickListener().onMenuItemClick(rows.getItem(3));
            assertEquals("the greyed line ran something", Collections.singletonList("cover"), ran);
            assertTrue("neither row saved the reel", all.isEmpty());
            asked.dismiss();

            StoryDownload.askAll(button, front, Collections.singletonList(front), all::add, more);
            PopupMenu lone = ShadowPopupMenu.getLatestPopupMenu();
            assertTrue("one story asked nothing", lone != asked);
            Menu loneRows = lone.getMenu();
            assertEquals(3, loneRows.size());
            assertEquals("Download", String.valueOf(loneRows.getItem(0).getTitle()));
            assertEquals("View the cover", String.valueOf(loneRows.getItem(1).getTitle()));
            Shadows.shadowOf(lone).getOnMenuItemClickListener().onMenuItemClick(loneRows.getItem(1));
            assertEquals(Arrays.asList("cover", "cover"), ran);
            lone.dismiss();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /** Save all reads each story as a video or a picture, keeps their order, and fits a long reel into batches (#745). */
    @Test
    @Config(shadows = Story.class)
    public void saveAllCutsALongReelIntoBatches() {
        Story.video = true;
        List<Object> stories = new ArrayList<>();
        for (int at = 0; at < 2 * MediaSave.MAX_BATCH_PAGES + 6; at++) stories.add(new Object());

        List<List<MediaSave.Item>> batches = StoryDownload.batches(stories);

        assertEquals(3, batches.size());
        assertEquals(MediaSave.MAX_BATCH_PAGES, batches.get(0).size());
        assertEquals(MediaSave.MAX_BATCH_PAGES, batches.get(1).size());
        assertEquals(6, batches.get(2).size());
        MediaSave.Item video = batches.get(0).get(0);
        assertTrue(video.video);
        assertEquals(1, video.renditions.size());

        Story.video = false;
        MediaSave.Item photo = StoryDownload.batches(Collections.singletonList(new Object())).get(0).get(0);
        assertFalse(photo.video);
        assertTrue("nothing to save, nothing to run", StoryDownload.batches(Collections.emptyList()).isEmpty());
    }

    /** #1172: a story has no caption, so the words Instagram read in it fill the file name's caption tokens. */
    @Test
    @Config(shadows = Story.class)
    public void aStorysWordsStandInForItsCaption() {
        Story.account = "nasa";
        Story.altText = "Photo by Sam. May be an image of text that says 'Doors open at 7'.";
        PostDetails details = StoryDownload.details(new Object());
        assertEquals("Doors open at 7", details.caption);
        assertEquals("nasa Doors open at 7", FileNameTemplate.videoName("{owner} {caption}", new java.util.Date(0), details));
        Story.altText = "Photo by Sam. May be an image of a beach.";
        assertFalse(StoryDownload.details(new Object()).hasCaption());
    }

    /** The lists handed over to hold the story still under them. */
    @Implements(value = StoryListHold.class, isInAndroidSdk = false)
    public static class ListHold {
        static final List<PopupMenu> over = new ArrayList<>();

        @Implementation protected static void over(PopupMenu list) { over.add(list); }
    }

    /** A story's Media as the bridges read it: a video or not, its upload's flag and the type it was posted as. */
    @Implements(value = InstagramMedia.class, isInAndroidSdk = false)
    public static class Story {
        static Object media;
        static boolean video;
        static String manifest;
        static Boolean flagged;
        static Integer posted;

        @Implementation protected static Object storyMedia(Object menu) { return media; }
        @Implementation protected static List<?> videoVersions(Object media) { return video ? List.of("720.mp4") : null; }
        @Implementation protected static String versionUrl(Object version) { return "https://scontent.cdninstagram.com/" + version; }
        @Implementation protected static String dashManifest(Object media) { return manifest; }
        @Implementation protected static Boolean storyImageWithMusic(Object media) { return flagged; }
        @Implementation protected static Integer originalMediaType(Object media) { return posted; }

        /** Instagram's description of the story, which quotes the words it read in the picture. */
        static String altText;

        @Implementation protected static String accessibilityCaption(Object media) { return altText; }

        static String id;

        @Implementation protected static String mediaId(Object media) { return media == null ? null : id; }

        /** The username of whoever posted the story, or null for one whose account can't be read. */
        static String account;

        @Implementation protected static Object owner(Object media) { return media == null || account == null ? null : "user"; }
        @Implementation protected static String username(Object user) { return user == null ? null : account; }
    }

    /** Whether this build has Loop a story, the story speed button, Download any story and Stories priority, as the patches write their status methods. */
    @Implements(value = SettingsStatus.class, isInAndroidSdk = false)
    public static class Built {
        static boolean storyLoop;
        static boolean storySpeed;
        static boolean storyDownload;
        static boolean storyPriority;
        static boolean menuItems;
        static boolean videoDownload;

        @Implementation protected static boolean menuItems() { return menuItems; }
        @Implementation protected static boolean videoDownload() { return videoDownload; }
        @Implementation protected static boolean storyLoop() { return storyLoop; }
        @Implementation protected static boolean storySpeed() { return storySpeed; }
        @Implementation protected static boolean storyDownload() { return storyDownload; }
        @Implementation protected static boolean storyPriority() { return storyPriority; }
    }

    /**
     * #641: with Stories priority in the build, a story's menu gets Add to Stories priority last,
     * with its switch and Download off. A tap puts the story's account at the end of the list, turns
     * the switch on, says so and turns the row to Remove from Stories priority, and a second tap
     * takes just that account off. A list too long for its row stays as it was and says so. Your
     * own highlights' menu, a story whose account can't be read, a paused HushGram and a build
     * without the patch get no row, and the label is Instagram's again.
     */
    @Test
    @Config(shadows = {Story.class, Built.class})
    public void aStoryGetsAddToStoriesPriority() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Built.storyPriority = true;
        Settings.DOWNLOAD_STORIES.save(false);
        Settings.STORY_PRIORITY.save(false);
        Settings.STORY_PRIORITY_ACCOUNTS.save("@Zed");
        Object menu = new Object();
        StoryDownload.building(menu);
        Story.media = new Object();
        Story.account = "nasa";

        assertArrayEquals(new CharSequence[] {"Report", "Add to Stories priority"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
        CharSequence[] already = {"Report", new SpannableString("Add to Stories priority")};
        assertSame("added twice", already, StoryDownload.labels(already));

        ShadowToast.reset();
        assertTrue(StoryDownload.save(new SpannableString("Add to Stories priority"), menu));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Added to Stories priority", String.valueOf(ShadowToast.getTextOfLatestToast()));
        assertEquals("@Zed\nnasa", Settings.STORY_PRIORITY_ACCOUNTS.savedValue());
        assertTrue("adding someone turns the switch on", Settings.STORY_PRIORITY.savedValue());
        assertArrayEquals(new CharSequence[] {"Report", "Remove from Stories priority"},
                StoryDownload.labels(new CharSequence[] {"Report"}));

        List<Object> list = new ArrayList<>(Arrays.asList("Edit highlight"));
        StoryDownload.labelList(list);
        assertEquals("your own highlights' menu", Arrays.asList("Edit highlight"), list);

        assertTrue(StoryDownload.save("Remove from Stories priority", menu));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Removed from Stories priority", String.valueOf(ShadowToast.getTextOfLatestToast()));
        assertEquals("@Zed", Settings.STORY_PRIORITY_ACCOUNTS.savedValue());
        assertTrue(Settings.STORY_PRIORITY.savedValue());

        StringBuilder full = new StringBuilder();
        while (full.length() < 4094) full.append("someone\n");
        Settings.STORY_PRIORITY_ACCOUNTS.save(full.toString());
        assertTrue(StoryDownload.save("Add to Stories priority", menu));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Stories priority didn't change", String.valueOf(ShadowToast.getTextOfLatestToast()));
        assertEquals(full.toString(), Settings.STORY_PRIORITY_ACCOUNTS.savedValue());

        Story.account = null;
        CharSequence[] noAccount = {"Report"};
        assertSame("a story whose account can't be read", noAccount, StoryDownload.labels(noAccount));

        Story.account = "nasa";
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        CharSequence[] paused = {"Report"};
        assertSame("paused", paused, StoryDownload.labels(paused));
        assertFalse("the label is Instagram's again", StoryDownload.save("Add to Stories priority", menu));
        PauseForTests.resume();

        Built.storyPriority = false;
        CharSequence[] unpatched = {"Report"};
        assertSame("without the patch", unpatched, StoryDownload.labels(unpatched));
    }

    /**
     * #1012: with Where story buttons sit on In the story menu, the Download button leaves the story
     * and the menu's Download row stands for it, Download on stories off or not. Anywhere else, or
     * with the button off, Download on stories alone decides.
     */
    @Test
    @Config(shadows = {Story.class, Built.class})
    public void theDownloadButtonInTheMenuIsTheMenusDownloadRow() {
        Built.storyDownload = true;
        Settings.DOWNLOAD_STORIES.save(false);
        Settings.DOWNLOAD_BUTTON_ON_STORIES.save(true);
        StoryDownload.building(new Object());
        Story.media = new Object();
        CharSequence[] onTheStory = {"Report"};
        assertSame("the button on the story", onTheStory, StoryDownload.labels(onTheStory));

        Settings.STORY_BUTTONS_PLACE.save(StoryButtonsPlace.MENU);
        assertArrayEquals(new CharSequence[] {"Report", "Download"}, StoryDownload.labels(new CharSequence[] {"Report"}));

        Settings.DOWNLOAD_BUTTON_ON_STORIES.save(false);
        CharSequence[] off = {"Report"};
        assertSame("the button off", off, StoryDownload.labels(off));

        Settings.DOWNLOAD_BUTTON_ON_STORIES.save(true);
        Built.storyDownload = false;
        CharSequence[] unpatched = {"Report"};
        assertSame("a build without the menu's rows keeps the button on the story", unpatched, StoryDownload.labels(unpatched));
    }

    /**
     * #839: with Details in a post's menu on, in a build with it, a story's menu gets Copy username,
     * once, with Download off. A tap puts the poster's username on the clipboard, marked sensitive, and
     * says so. Details off, a build without it, a story whose account can't be read and a paused
     * HushGram get no row, and the label is Instagram's again.
     */
    @Test
    @Config(shadows = {Story.class, Built.class})
    public void aStoryGetsCopyUsernameWithDetails() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Built.videoDownload = true;
        Settings.DOWNLOAD_STORIES.save(false);
        Object menu = new Object();
        StoryDownload.building(menu);
        Story.media = new Object();
        Story.account = "nasa";

        CharSequence[] off = {"Report"};
        assertSame("Details off", off, StoryDownload.labels(off));
        assertFalse(StoryDownload.save("Copy username", menu));

        Settings.POST_DETAILS.save(true);
        assertArrayEquals(new CharSequence[] {"Report", "Copy username"}, StoryDownload.labels(new CharSequence[] {"Report"}));
        CharSequence[] already = {"Report", new SpannableString("Copy username")};
        assertSame("added twice", already, StoryDownload.labels(already));

        ShadowToast.reset();
        assertTrue(StoryDownload.save(new SpannableString("Copy username"), menu));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        ClipboardManager clipboard = (ClipboardManager) RuntimeEnvironment.getApplication().getSystemService(Context.CLIPBOARD_SERVICE);
        assertEquals("nasa", clipboard.getPrimaryClip().getItemAt(0).getText().toString());
        assertTrue(clipboard.getPrimaryClip().getDescription().getExtras().getBoolean("android.content.extra.IS_SENSITIVE"));
        assertEquals("Username copied", String.valueOf(ShadowToast.getTextOfLatestToast()));

        Story.account = " ";
        CharSequence[] noAccount = {"Report"};
        assertSame("a story whose account can't be read", noAccount, StoryDownload.labels(noAccount));
        assertFalse("the label is Instagram's again", StoryDownload.save("Copy username", menu));

        Story.account = "nasa";
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        CharSequence[] paused = {"Report"};
        assertSame("paused", paused, StoryDownload.labels(paused));
        PauseForTests.resume();

        Built.videoDownload = false;
        CharSequence[] unpatched = {"Report"};
        assertSame("without Details in the build", unpatched, StoryDownload.labels(unpatched));
    }

    /**
     * #707: an item unticked in Items in the three-dot menus leaves HushGram's own story row out too,
     * Download, Download as photo and Loop this story each by its own item. Without that patch in the
     * build every row stays.
     */
    @Test
    @Config(shadows = {Story.class, Built.class})
    public void untickedItemsLeaveHushGramsStoryRowsOut() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Built.storyLoop = true;
        Built.menuItems = true;
        Settings.LOOP_STORIES.save(false);
        StoryDownload.building(new Object());
        Story.media = new Object();
        Story.id = "3456789_123";

        Settings.HIDDEN_MENU_ITEMS.save("STORY_LOOP");
        assertArrayEquals(new CharSequence[] {"Report", "Download"}, StoryDownload.labels(new CharSequence[] {"Report"}));
        Settings.HIDDEN_MENU_ITEMS.save("DOWNLOAD");
        assertArrayEquals(new CharSequence[] {"Report", "Loop this story"}, StoryDownload.labels(new CharSequence[] {"Report"}));

        CharSequence[] menu = {"Report", "Mute"};
        Settings.HIDDEN_MENU_ITEMS.save("DOWNLOAD_PHOTO");
        assertArrayEquals(new CharSequence[] {"Report", "Mute", "Download"},
                StoryDownload.labels(menu, StoryDownload.Rows.DOWNLOAD_AND_PHOTO));
        Settings.HIDDEN_MENU_ITEMS.save("DOWNLOAD,DOWNLOAD_PHOTO");
        assertSame(menu, StoryDownload.labels(menu, StoryDownload.Rows.DOWNLOAD_AND_PHOTO));

        Built.menuItems = false;
        assertArrayEquals(new CharSequence[] {"Report", "Mute", "Download", "Download as photo"},
                StoryDownload.labels(menu, StoryDownload.Rows.DOWNLOAD_AND_PHOTO));
        assertArrayEquals(new CharSequence[] {"Report", "Download", "Loop this story"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
    }

    /**
     * #1017: Copy username and Copy text, HushGram's own story rows, each go when unticked in Items in
     * the three-dot menus, in a story's menu and your own highlight's, and come back when ticked.
     */
    @Test
    @Config(shadows = {Story.class, Built.class})
    public void untickedItemsLeaveCopyUsernameAndCopyTextOut() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Built.videoDownload = true;
        Built.menuItems = true;
        // Copy text is offered only with Download any story in the build.
        Built.storyDownload = true;
        Settings.DOWNLOAD_STORIES.save(false);
        Settings.POST_DETAILS.save(true);
        Settings.STORY_COPY_TEXT_IN_MENU.save(true);
        StoryDownload.building(new Object());
        Story.media = new Object();
        Story.account = "nasa";
        Story.altText = "Photo by Sam. May be an image of text that says 'Doors open at 7'.";

        assertArrayEquals(new CharSequence[] {"Report", "Copy text", "Copy username"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
        Settings.HIDDEN_MENU_ITEMS.save("COPY_USERNAME");
        assertArrayEquals(new CharSequence[] {"Report", "Copy text"}, StoryDownload.labels(new CharSequence[] {"Report"}));
        Settings.HIDDEN_MENU_ITEMS.save("COPY_TEXT");
        assertArrayEquals(new CharSequence[] {"Report", "Copy username"}, StoryDownload.labels(new CharSequence[] {"Report"}));
        List<Object> highlight = new ArrayList<>(Arrays.asList("Edit highlight"));
        StoryDownload.labelList(highlight);
        assertEquals("your own highlight's menu", Arrays.asList("Edit highlight"), highlight);
        Settings.HIDDEN_MENU_ITEMS.save("COPY_USERNAME,COPY_TEXT");
        CharSequence[] none = {"Report"};
        assertSame(none, StoryDownload.labels(none));

        Settings.HIDDEN_MENU_ITEMS.save("");
        assertArrayEquals(new CharSequence[] {"Report", "Copy text", "Copy username"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
    }

    /**
     * #1016: Menu order's story items put HushGram's own rows first in a story's menu once they're in,
     * the rest after in the order they came. A post item, an unknown name or a left-out row changes
     * nothing, and a build without the patch keeps the menu as built.
     */
    @Test
    @Config(shadows = {Story.class, Built.class})
    public void menuOrderPutsAStorysOwnRowsFirst() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Built.videoDownload = true;
        Built.menuItems = true;
        Built.storyDownload = true;
        Settings.DOWNLOAD_STORIES.save(false);
        Settings.POST_DETAILS.save(true);
        Settings.STORY_COPY_TEXT_IN_MENU.save(true);
        StoryDownload.building(new Object());
        Story.media = new Object();
        Story.account = "nasa";
        Story.altText = "Photo by Sam. May be an image of text that says 'Doors open at 7'.";

        Settings.MENU_ORDER.save("REPORT,story:COPY_USERNAME,story:NOPE");
        assertArrayEquals(new CharSequence[] {"Copy username", "Report", "Copy text"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
        Settings.MENU_ORDER.save("story:COPY_TEXT,story:COPY_USERNAME");
        assertArrayEquals(new CharSequence[] {"Copy text", "Copy username", "Report"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
        Settings.HIDDEN_MENU_ITEMS.save("COPY_TEXT");
        assertArrayEquals("a left-out row stays out", new CharSequence[] {"Copy username", "Report"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
        Settings.HIDDEN_MENU_ITEMS.save("");

        List<Object> list = new ArrayList<>(Arrays.asList("Report"));
        StoryDownload.labelList(list);
        assertEquals("a highlight's menu, built as a list", Arrays.asList("Copy text", "Report"), list);

        Settings.MENU_ORDER.save("SAVE,story:NOPE");
        assertArrayEquals(new CharSequence[] {"Report", "Copy text", "Copy username"},
                StoryDownload.labels(new CharSequence[] {"Report"}));

        Settings.MENU_ORDER.save("story:COPY_USERNAME");
        Built.menuItems = false;
        assertArrayEquals("no patch, no order", new CharSequence[] {"Report", "Copy text", "Copy username"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
    }

    /**
     * #610: with Loop a story in the build and its switch off, a story's menu gets Loop this story
     * last, with Download on or off. A tap loops the story, says so and turns the label to Stop
     * looping this story, and a second tap takes the loop off. There's no row with the switch on,
     * in a build without the patch, or for a story with no media ID.
     */
    @Test
    @Config(shadows = {Story.class, Built.class})
    public void aStoryGetsLoopThisStory() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Built.storyLoop = true;
        Settings.LOOP_STORIES.save(false);
        Object menu = new Object();
        StoryDownload.building(menu);
        Story.media = new Object();
        Story.id = "3456789_123";

        assertArrayEquals(new CharSequence[] {"Report", "Download", "Loop this story"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
        CharSequence[] already = {"Report", "Download", new SpannableString("Loop this story")};
        assertSame("added twice", already, StoryDownload.labels(already));

        ShadowToast.reset();
        assertTrue(StoryDownload.save(new SpannableString("Loop this story"), menu));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Looping this story", String.valueOf(ShadowToast.getTextOfLatestToast()));
        assertArrayEquals(new CharSequence[] {"Report", "Download", "Stop looping this story"},
                StoryDownload.labels(new CharSequence[] {"Report"}));

        Settings.DOWNLOAD_STORIES.save(false);
        List<Object> list = new ArrayList<>(Arrays.asList("Edit highlight"));
        StoryDownload.labelList(list);
        assertEquals(Arrays.asList("Edit highlight", "Stop looping this story"), list);
        StoryDownload.labelList(list);
        assertEquals("added twice", 2, list.size());

        assertTrue(StoryDownload.save("Stop looping this story", menu));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("This story plays once", String.valueOf(ShadowToast.getTextOfLatestToast()));
        assertArrayEquals(new CharSequence[] {"Report", "Loop this story"}, StoryDownload.labels(new CharSequence[] {"Report"}));
        assertFalse("Download off, Download is still Instagram's", StoryDownload.save("Download", menu));

        Story.id = null;
        CharSequence[] noId = {"Report"};
        assertSame("a story with no media ID", noId, StoryDownload.labels(noId));

        Story.id = "3456789_123";
        Settings.LOOP_STORIES.save(true);
        CharSequence[] loopsAll = {"Report"};
        assertSame("every story loops already", loopsAll, StoryDownload.labels(loopsAll));
        assertFalse("the label is Instagram's again", StoryDownload.save("Loop this story", menu));

        Settings.LOOP_STORIES.save(false);
        Built.storyLoop = false;
        CharSequence[] unpatched = {"Report"};
        assertSame("without the patch", unpatched, StoryDownload.labels(unpatched));
    }

    /**
     * #621: with Speed in the story menu on, in a build with the speed button and Download any
     * story, a video story's menu gets Playback speed last, once, with Download on or off. A tap
     * opens the speeds, and the menu's close, which plays the story again, waits for the pick. A
     * photo gets no row, and neither does a story with the switch off or the patch missing.
     */
    @Test
    @Config(shadows = {Story.class, Built.class})
    public void aVideoStoryGetsPlaybackSpeed() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Built.storySpeed = true;
        Built.storyDownload = true;
        Settings.STORY_SPEED_IN_MENU.save(true);
        Object menu = new Object();
        StoryDownload.building(menu);
        Story.media = new Object();
        Story.video = true;

        assertArrayEquals(new CharSequence[] {"Report", "Download", "Download as photo", "Playback speed"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
        CharSequence[] already = {"Report", "Download", "Download as photo", new SpannableString("Playback speed")};
        assertSame("added twice", already, StoryDownload.labels(already));
        List<Object> list = new ArrayList<>(Arrays.asList("Edit highlight"));
        StoryDownload.labelList(list);
        assertEquals(Arrays.asList("Edit highlight", "Download", "Download as photo", "Playback speed"), list);
        StoryDownload.labelList(list);
        assertEquals("added twice", 4, list.size());

        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        try {
            Utils.setActivity(controller.get());
            List<DialogInterface> closed = new ArrayList<>();
            assertTrue(StoryDownload.save(new SpannableString("Playback speed"), menu));
            StoryDownload.menuClosed((DialogInterface.OnDismissListener) closed::add);
            assertTrue("the story waits for the pick", closed.isEmpty());
            AlertDialog speeds = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(speeds.isShowing());
            assertEquals("Playback speed", String.valueOf(Shadows.shadowOf(speeds).getTitle()));
            assertArrayEquals(new CharSequence[] {"1x", "1.5x", "2x"}, Shadows.shadowOf(speeds).getItems());
            Shadows.shadowOf(speeds).clickOnItem(1);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertFalse(speeds.isShowing());
            assertEquals("the story plays again once the list closes", Collections.singletonList(null), closed);
            String report = String.valueOf(HookStatus.report());
            assertTrue(report, report.contains("speed picked in the story menu 1"));

            // Back to normal speed, as the next test class expects it.
            assertTrue(StoryDownload.save("Playback speed", menu));
            AlertDialog again = ShadowAlertDialog.getLatestAlertDialog();
            assertEquals("the kept speed is checked", 1, again.getListView().getCheckedItemPosition());
            Shadows.shadowOf(again).clickOnItem(0);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            StoryDownload.menuClosed((DialogInterface.OnDismissListener) closed::add);
            assertEquals("no list open, the close runs at once", 2, closed.size());
        } finally {
            controller.pause().stop().destroy();
        }

        Story.video = false;
        assertArrayEquals("a photo has no video to speed up", new CharSequence[] {"Report", "Download"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
        Story.video = true;
        Settings.DOWNLOAD_STORIES.save(false);
        assertArrayEquals("with Download off", new CharSequence[] {"Report", "Playback speed"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
        Settings.STORY_SPEED_IN_MENU.save(false);
        CharSequence[] off = {"Report"};
        assertSame(off, StoryDownload.labels(off));
        assertFalse("the label is Instagram's again", StoryDownload.save("Playback speed", menu));
        Settings.STORY_SPEED_IN_MENU.save(true);
        Built.storyDownload = false;
        CharSequence[] unpatched = {"Report"};
        assertSame("without Download any story", unpatched, StoryDownload.labels(unpatched));
    }

    /**
     * #789: with Copy text in the story menu on, a story's menu gets Copy text after Download, with
     * Download off too, and only once, in your own highlights' list as well. A tap copies the words
     * Instagram quoted in its description of the story and says so. A story whose Media can't be
     * read, the switch off, a paused HushGram and a build without Download any story get no row, and
     * the label is Instagram's again.
     */
    @Test
    @Config(shadows = {Story.class, Built.class})
    public void aStoryGetsCopyText() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Built.storyDownload = true;
        Settings.STORY_COPY_TEXT_IN_MENU.save(true);
        Object menu = new Object();
        StoryDownload.building(menu);
        Story.media = new Object();
        Story.altText = "Photo by Sam on November 20, 2026. May be an image of text that says 'Doors open at 7, don't be late'.";

        assertArrayEquals(new CharSequence[] {"Report", "Download", "Copy text"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
        CharSequence[] already = {"Report", "Download", new SpannableString("Copy text")};
        assertSame("added twice", already, StoryDownload.labels(already));
        List<Object> list = new ArrayList<>(Arrays.asList("Edit highlight"));
        StoryDownload.labelList(list);
        assertEquals(Arrays.asList("Edit highlight", "Download", "Copy text"), list);
        StoryDownload.labelList(list);
        assertEquals("added twice", 3, list.size());

        ShadowToast.reset();
        assertTrue(StoryDownload.save(new SpannableString("Copy text"), menu));
        ClipboardManager clipboard = (ClipboardManager) RuntimeEnvironment.getApplication().getSystemService(Context.CLIPBOARD_SERVICE);
        assertEquals("Doors open at 7, don't be late", String.valueOf(clipboard.getPrimaryClip().getItemAt(0).getText()));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Copied", String.valueOf(ShadowToast.getTextOfLatestToast()));
        String report = String.valueOf(HookStatus.report());
        assertTrue(report, report.contains("story text copied from Instagram's description 1"));

        Settings.DOWNLOAD_STORIES.save(false);
        assertArrayEquals("with Download off", new CharSequence[] {"Report", "Copy text"},
                StoryDownload.labels(new CharSequence[] {"Report"}));
        Story.media = null;
        CharSequence[] unread = {"Report"};
        assertSame("a story whose Media can't be read", unread, StoryDownload.labels(unread));
        Story.media = new Object();
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        CharSequence[] paused = {"Report"};
        assertSame("paused", paused, StoryDownload.labels(paused));
        assertFalse("paused, the label is Instagram's", StoryDownload.save("Copy text", menu));
        PauseForTests.resume();
        Built.storyDownload = false;
        CharSequence[] unpatched = {"Report"};
        assertSame("without Download any story", unpatched, StoryDownload.labels(unpatched));
        assertFalse("without Download any story, the label is Instagram's", StoryDownload.save("Copy text", menu));
        Built.storyDownload = true;
        Settings.STORY_COPY_TEXT_IN_MENU.save(false);
        CharSequence[] off = {"Report"};
        assertSame("off", off, StoryDownload.labels(off));
        assertFalse("off, the label is Instagram's", StoryDownload.save("Copy text", menu));
    }

    /** Each of HushGram's rows is HushGram's to handle, however the menu styled it, and Instagram's aren't. */
    @Test
    public void eachRowIsKnownByItsLabel() {
        assertEquals(StoryDownload.Choice.STORY, StoryDownload.choice("Download"));
        assertEquals(StoryDownload.Choice.VIDEO, StoryDownload.choice(new SpannableString("Download as video")));
        assertEquals(StoryDownload.Choice.PHOTO, StoryDownload.choice("Download as photo"));
        assertNull(StoryDownload.choice("Report"));
    }

    /** A tap on either of the music story's rows is HushGram's, and with nothing to save it says so. */
    @Test
    public void aTapOnEitherRowWithNothingToSaveSaysSo() {
        for (String row : new String[] {"Download as video", "Download as photo"}) {
            ShadowToast.reset();
            assertTrue(row, StoryDownload.save(row, new Object()));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(row, "Download failed", String.valueOf(ShadowToast.getTextOfLatestToast()));
        }
        Settings.DOWNLOAD_STORIES.save(false);
        assertFalse("a tap was taken from Instagram", StoryDownload.save("Download as photo", new Object()));
    }

    /**
     * After one of HushGram's rows took the tap, the menu's dismiss listener runs once, which plays
     * the story again (#610). Anything else, or a listener that throws, is passed over.
     */
    @Test
    public void aClosedMenuRunsItsDismissListener() {
        List<DialogInterface> ran = new ArrayList<>();
        StoryDownload.menuClosed((DialogInterface.OnDismissListener) ran::add);
        assertEquals("the listener ran once, as Instagram runs it", Collections.singletonList(null), ran);

        StoryDownload.menuClosed(null);
        StoryDownload.menuClosed(new Object());
        StoryDownload.menuClosed((DialogInterface.OnDismissListener) dialog -> {
            throw new IllegalStateException("gone");
        });
        assertEquals(1, ran.size());
    }
}
