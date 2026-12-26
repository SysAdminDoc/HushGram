/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Looper;
import android.text.SpannableString;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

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
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.download.StoryDownload;
import app.hushgram.extension.instagram.misc.LinkCleaner;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Links in the story menu: the links a story's stickers hold, cleaned, and the list a tap on the row opens. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {StoryLinksTest.Story.class, StoryLinksTest.Built.class})
public class StoryLinksTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** A sticker whose link can't be read, as a sticker of a class the bridge doesn't cast to. */
    private static final Object UNREADABLE = new Object();

    @After
    public void tearDown() {
        StoryLinks.resetForTests();
        Story.media = null;
        Story.stickers = null;
        Built.storyDownload = false;
        Settings.STORY_LINKS_IN_MENU.resetToDefault();
        Settings.DOWNLOAD_STORIES.resetToDefault();
        StoryDownload.building(null);
        HookStatus.clear();
        Utils.setActivity(null);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    /** A story's Media and its link stickers as the bridges read them. Each sticker here is its own link. */
    @Implements(value = InstagramMedia.class, isInAndroidSdk = false)
    public static class Story {
        static Object media;
        static List<?> stickers;

        @Implementation protected static Object storyMedia(Object menu) { return media; }
        @Implementation protected static List<?> storyLinkStickers(Object media) {
            if (media == null || stickers == null) return null;
            return media == Story.media ? stickers : Collections.emptyList();
        }
        @Implementation protected static Object storyLinkInfo(Object sticker) { return sticker; }

        @Implementation protected static String storyLinkUrl(Object link) {
            if (link == UNREADABLE) throw new ClassCastException("not a link");
            return (String) link;
        }
    }

    /** Whether this build has Download any story, whose menu hooks carry the row. */
    @Implements(value = SettingsStatus.class, isInAndroidSdk = false)
    public static class Built {
        static boolean storyDownload;

        @Implementation protected static boolean storyDownload() { return storyDownload; }
    }

    private static void on(Object... stickers) {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Built.storyDownload = true;
        Settings.STORY_LINKS_IN_MENU.save(true);
        Settings.DOWNLOAD_STORIES.save(false);
        Story.media = new Object();
        Story.stickers = new ArrayList<>(Arrays.asList(stickers));
    }

    /**
     * Each web link is listed once, in the story's order: out of Instagram's link shim, without
     * Instagram's tracking keys, Meta's click id and the utm_ keys, every other key kept. A link that
     * isn't a web address, a blank one, none at all and a sticker that can't be read are passed over,
     * the last counted.
     */
    @Test
    public void eachWebLinkIsListedOnceWithoutItsTrackingTags() {
        on("https://l.instagram.com/?u=https%3A%2F%2Fshop.example.com%2Fsale%3Futm_source%3Dig%26id%3D7&e=AT0abc",
                "https://www.instagram.com/p/ABC123/?igsh=MWQ1ZGUxMzBkMA==&utm_medium=copy_link",
                "javascript:alert(1)",
                UNREADABLE,
                "  ",
                null,
                "intent://scan/#Intent;scheme=zxing;end",
                "https://news.example.org/a?fbclid=IwAR0abc&ref=story#top",
                "https://shop.example.com/sale?id=7&utm_campaign=winter");

        assertEquals(Arrays.asList("https://shop.example.com/sale?id=7", "https://www.instagram.com/p/ABC123/",
                "https://news.example.org/a?ref=story#top"), StoryLinks.links(Story.media));
        assertEquals(1, HookStatus.count(StoryLinks.FAMILY, StoryLinks.COUNT_UNREAD));
        assertEquals("a story without stickers", Collections.emptyList(), StoryLinks.links(new Object()));
        Story.stickers = null;
        assertEquals("an unpatched build", Collections.emptyList(), StoryLinks.links(new Object()));
        assertEquals(Collections.emptyList(), StoryLinks.links(null));
    }

    /** The cleaning itself, offline: a link with nothing to take off comes back as it was. */
    @Test
    public void aCleanLinkStaysAsItWas() {
        assertEquals("https://example.com/page?a=1&b=2", LinkCleaner.storyLink(" https://example.com/page?a=1&b=2 "));
        assertEquals("http://example.com", LinkCleaner.storyLink("http://example.com"));
        assertNull(LinkCleaner.storyLink("mailto:someone@example.com"));
        assertNull(LinkCleaner.storyLink("https://"));
        assertNull(LinkCleaner.storyLink(null));
        assertNull("a shim forwarding to no web page", LinkCleaner.storyLink("https://l.instagram.com/?u=javascript%3Aalert(1)"));
    }

    /**
     * A story with a link gets Links at the end of its menu, with Download off too, and only once,
     * in your own highlights' list as well, where Menu order knows it. A story with no link, the
     * switch off, a paused HushGram and a build without Download any story get no row, and the label
     * is Instagram's again.
     */
    @Test
    public void onlyAStoryWithALinkGetsTheRow() {
        on("https://example.com/");
        Object menu = new Object();
        StoryDownload.building(menu);

        assertArrayEquals(new CharSequence[] {"Report", "Links"}, StoryDownload.labels(new CharSequence[] {"Report"}));
        CharSequence[] already = {"Report", new SpannableString("Links")};
        assertSame("added twice", already, StoryDownload.labels(already));
        List<Object> list = new ArrayList<>(Collections.singletonList("Edit highlight"));
        StoryDownload.labelList(list);
        assertEquals(Arrays.asList("Edit highlight", "Links"), list);
        assertEquals("STORY_LINKS", StoryDownload.menuItemOf("Links", menu));

        Story.stickers = Collections.singletonList("javascript:alert(1)");
        CharSequence[] none = {"Report"};
        assertSame("a story with no web link", none, StoryDownload.labels(none));
        assertFalse("with no link, the label is Instagram's", StoryDownload.save("Links", menu));
        Story.stickers = Collections.singletonList("https://example.com/");
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        CharSequence[] paused = {"Report"};
        assertSame("paused", paused, StoryDownload.labels(paused));
        assertFalse("paused, the label is Instagram's", StoryDownload.save("Links", menu));
        PauseForTests.resume();
        Built.storyDownload = false;
        CharSequence[] unpatched = {"Report"};
        assertSame("without Download any story", unpatched, StoryDownload.labels(unpatched));
        Built.storyDownload = true;
        Settings.STORY_LINKS_IN_MENU.save(false);
        CharSequence[] off = {"Report"};
        assertSame("off", off, StoryDownload.labels(off));
        assertFalse("off, the label is Instagram's", StoryDownload.save("Links", menu));
    }

    /**
     * A tap on Links lists the story's links over it and holds the menu's close, which plays the story
     * again, until the list closes. A tap on a link closes the list and opens the link in the app the
     * phone opens web links with. Nothing opens before that tap.
     */
    @Test
    public void aTapOnALinkOpensItAndPlaysTheStoryOnce() {
        on("https://example.com/a?utm_source=ig", "https://www.example.org/b");
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        try {
            Activity activity = controller.get();
            Utils.setActivity(activity);
            Object menu = new Object();
            AtomicInteger played = new AtomicInteger();

            assertTrue(StoryDownload.save(new SpannableString("Links"), menu));
            StoryDownload.menuClosed((DialogInterface.OnDismissListener) gone -> played.incrementAndGet());

            Dialog shown = ShadowDialog.getLatestDialog();
            assertTrue("the list shows", shown instanceof AlertDialog && shown.isShowing());
            assertEquals("the story played under the list", 0, played.get());
            assertNull("something opened before a tap", shadowOf(activity).getNextStartedActivity());
            View second = withDescription(shown.getWindow().getDecorView(), "https://www.example.org/b");
            assertNotNull(withDescription(shown.getWindow().getDecorView(), "https://example.com/a"));
            assertEquals("example.org", StoryLinks.host("https://www.example.org/b"));

            second.performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertFalse("the list stayed", shown.isShowing());
            assertEquals("the story played", 1, played.get());
            Intent opened = shadowOf(activity).getNextStartedActivity();
            assertEquals(Intent.ACTION_VIEW, opened.getAction());
            assertEquals("https://www.example.org/b", opened.getDataString());
            assertTrue(opened.hasCategory(Intent.CATEGORY_BROWSABLE));
            assertNull("the app was named", opened.getPackage());
            assertEquals(1, HookStatus.count(StoryLinks.FAMILY, StoryLinks.COUNT_OPENED));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /** A press and hold on a link copies it, says so and leaves the list open. Close then plays the story. */
    @Test
    public void aPressAndHoldCopiesTheLink() {
        on("https://example.com/a?fbclid=IwAR0");
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        try {
            Utils.setActivity(controller.get());
            AtomicInteger played = new AtomicInteger();
            assertTrue(StoryLinks.fromMenu(Story.media));
            assertTrue(StoryLinks.afterList(played::incrementAndGet));
            Dialog shown = ShadowDialog.getLatestDialog();
            ShadowToast.reset();

            assertTrue(withDescription(shown.getWindow().getDecorView(), "https://example.com/a").performLongClick());
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            ClipboardManager clipboard = (ClipboardManager) RuntimeEnvironment.getApplication().getSystemService(Context.CLIPBOARD_SERVICE);
            assertEquals("https://example.com/a", String.valueOf(clipboard.getPrimaryClip().getItemAt(0).getText()));
            assertEquals("Link copied", String.valueOf(ShadowToast.getTextOfLatestToast()));
            assertTrue("the list closed", shown.isShowing());
            assertEquals(0, played.get());
            assertNull(shadowOf(controller.get()).getNextStartedActivity());

            ((AlertDialog) shown).getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("Close plays the story", 1, played.get());
            assertFalse("nothing holds once the list is gone", StoryLinks.afterList(played::incrementAndGet));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    /** The view under [root] whose description is [description], or null. */
    private static View withDescription(View root, String description) {
        if (root.getContentDescription() != null && description.contentEquals(root.getContentDescription())) return root;
        if (!(root instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            View found = withDescription(group.getChildAt(i), description);
            if (found != null) return found;
        }
        return null;
    }
}
