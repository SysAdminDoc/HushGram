/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;
import android.view.View;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.util.ArrayList;
import java.util.List;

import app.hushgram.extension.instagram.download.StoryDownload;
import app.hushgram.extension.instagram.feed.MenuItems;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.SettingsContextRule;

/**
 * Watch full reel in the menu (#1067): off to start the line stays and no row shows. On, a listener
 * that opens the full reel has its line hidden, the menu of that story alone gets Watch full reel, and
 * a tap on it runs Instagram's own listener with the line once the menu has closed. A listener of
 * another kind keeps its line, the next bind of the header shows a hidden line again, and a build
 * without the story menu of Download stories keeps the line.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = StoryFullReelTest.Built.class)
public class StoryFullReelTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** The kind of listener opening the full reel from the subtitle, as 460 numbers it. */
    private static final int SUBTITLE = 0x2f;

    /** Whether this build has Download stories, as its patch writes the status method. */
    @Implements(value = SettingsStatus.class, isInAndroidSdk = false)
    public static class Built {
        static boolean storyDownload = true;

        @Implementation protected static boolean storyDownload() { return storyDownload; }
    }

    /** The header as the stub and InstagramMedia read it: one component, its subtitle, each story's Media. */
    private final class Header implements StoryFullReel.Reader {
        @Override public View line(Object of, int kind) { return of == component && kind == SUBTITLE ? subtitle : null; }
        @Override public Object media(Object item) { return item == story ? media : item == other ? otherMedia : null; }
        @Override public String mediaId(Object of) { return of == media ? "1" : of == otherMedia ? "2" : null; }
    }

    private final Object component = new Object();
    private final Object story = new Object();
    private final Object other = new Object();
    private final Object media = new Object();
    private final Object otherMedia = new Object();
    private final List<View> opened = new ArrayList<>();
    private final View.OnClickListener listener = opened::add;
    private View subtitle;

    @Before
    public void clean() {
        reset();
        subtitle = new View(RuntimeEnvironment.getApplication());
        StoryFullReel.readerForTests(new Header());
    }

    @After
    public void restore() {
        reset();
        StoryFullReel.readerForTests(null);
    }

    private static void reset() {
        Settings.STORY_FULL_REEL_MENU.resetToDefault();
        Built.storyDownload = true;
    }

    @Test
    public void offToStartTheLineStaysAndNoRowShows() {
        assertEquals(Boolean.FALSE, Settings.STORY_FULL_REEL_MENU.defaultValue);
        StoryFullReel.line(listener, story, component, SUBTITLE);
        assertEquals(View.VISIBLE, subtitle.getVisibility());
        assertNull(StoryFullReel.menuLabel(media));
        assertFalse(StoryFullReel.fromMenu(media));
        assertTrue(opened.isEmpty());
    }

    @Test
    public void onTheLineMovesToThatStorysMenu() {
        Settings.STORY_FULL_REEL_MENU.save(true);
        StoryFullReel.line(listener, story, component, SUBTITLE);
        assertEquals("the line is off the story", View.GONE, subtitle.getVisibility());
        assertEquals("Watch full reel", StoryFullReel.menuLabel(media));
        assertNull("another story's menu gets no row", StoryFullReel.menuLabel(otherMedia));
        assertTrue(StoryFullReel.isMenuLabel("Watch full reel"));
        assertEquals("Items and Menu order know the row", "FULL_REEL", StoryDownload.menuItemOf("Watch full reel", null));
        assertTrue(MenuItems.STORY_ORDER.contains("FULL_REEL"));

        assertTrue("the row's tap is taken", StoryFullReel.fromMenu(media));
        assertTrue("nothing opens before the menu has closed", opened.isEmpty());
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Instagram's own listener opens the reel, with the line", java.util.Collections.singletonList(subtitle), opened);
    }

    @Test
    public void aListenerOfAnotherKindKeepsItsLine() {
        Settings.STORY_FULL_REEL_MENU.save(true);
        StoryFullReel.line(listener, story, component, SUBTITLE - 1);
        assertEquals(View.VISIBLE, subtitle.getVisibility());
        assertNull(StoryFullReel.menuLabel(media));
    }

    @Test
    public void theNextBindShowsTheLineAgain() {
        Settings.STORY_FULL_REEL_MENU.save(true);
        StoryFullReel.line(listener, story, component, SUBTITLE);
        assertEquals(View.GONE, subtitle.getVisibility());
        StoryFullReel.bind(component);
        assertEquals("the header shows the next story's own line", View.VISIBLE, subtitle.getVisibility());
        StoryFullReel.line(listener, other, component, SUBTITLE - 1);
        assertEquals(View.VISIBLE, subtitle.getVisibility());
    }

    @Test
    public void aBuildWithoutTheStoryMenuKeepsTheLine() {
        Settings.STORY_FULL_REEL_MENU.save(true);
        Built.storyDownload = false;
        StoryFullReel.line(listener, story, component, SUBTITLE);
        assertEquals(View.VISIBLE, subtitle.getVisibility());
        assertNull(StoryFullReel.menuLabel(media));
    }
}
