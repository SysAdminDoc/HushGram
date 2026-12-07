/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.time.Duration;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * The name on a story turned into a dot or three (#1052): with Download, Mark as seen and Copy text
 * on, each of HushGram's 48dp header boxes came out of the text box holding the name and the time.
 * A narrow header now gives HushGram's icon buttons 32dp each, a wide one keeps 48dp, and Instagram's
 * own buttons and the Speed button's text keep their size.
 *
 * <p>The header here is 457's scaled down at mdpi: the text box takes what's left (weight 1) beside
 * the button row, which starts with Instagram's 48 px three-dot menu.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37}, qualifiers = "w800dp-h1000dp-mdpi")
public class StoryNameRoomTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> controller;
    private Activity activity;
    private LinearLayout header;
    private View text;
    private LinearLayout row;
    private View menu;

    @Before
    public void prepare() {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = controller.get();
        StoryNameRoom.resetForTests();
        HookStatus.clear();
        int textId = View.generateViewId();
        StoryNameRoom.putIdForTests(activity, textId);

        header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        text = new View(activity);
        text.setId(textId);
        header.addView(text, new LinearLayout.LayoutParams(0, 48, 1f));
        row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        menu = new ImageView(activity);
        row.addView(menu, new LinearLayout.LayoutParams(48, 48));
        header.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 48));

        FrameLayout root = new FrameLayout(activity);
        root.addView(header, new FrameLayout.LayoutParams(360, 48));
        activity.setContentView(root, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        settle();
    }

    @After
    public void restore() {
        StoryNameRoom.resetForTests();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    private static void settle() {
        for (int i = 0; i < 4; i++) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20));
    }

    /** One of HushGram's icon buttons, put in the row the way Download, Copy text and Mark as seen are. */
    private ImageView icon() {
        ImageView button = new ImageView(activity);
        StoryDownloadButton.insert(row, button);
        return button;
    }

    private void width(int px) {
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) header.getLayoutParams();
        params.width = px;
        header.setLayoutParams(params);
        settle();
    }

    @Test
    public void aNarrowHeaderGivesTheNameTheRoomBack() {
        ImageView download = icon();
        ImageView seen = icon();
        ImageView copy = icon();
        settle();

        assertEquals(32, download.getWidth());
        assertEquals(32, seen.getWidth());
        assertEquals(32, copy.getWidth());
        assertEquals("Instagram's menu keeps its box", 48, menu.getWidth());
        assertEquals("the name gets 48 px back", 360 - 3 * 32 - 48, text.getWidth());
        assertEquals(1, HookStatus.count(FamilyNames.STORY_DOWNLOAD, StoryNameRoom.COUNT));

        settle();
        assertEquals("it stays narrow rather than switching back and forth", 32, download.getWidth());
        assertEquals(1, HookStatus.count(FamilyNames.STORY_DOWNLOAD, StoryNameRoom.COUNT));
    }

    @Test
    public void aWideHeaderKeepsTheFullBoxes() {
        width(720);
        ImageView download = icon();
        ImageView seen = icon();
        ImageView copy = icon();
        settle();

        assertEquals(48, download.getWidth());
        assertEquals(48, seen.getWidth());
        assertEquals(48, copy.getWidth());
        assertEquals(720 - 4 * 48, text.getWidth());
        assertEquals(0, HookStatus.count(FamilyNames.STORY_DOWNLOAD, StoryNameRoom.COUNT));
    }

    @Test
    public void wideningTheHeaderPutsTheFullBoxesBack() {
        ImageView download = icon();
        ImageView seen = icon();
        icon();
        settle();
        assertEquals(32, download.getWidth());

        width(720);
        assertEquals(48, download.getWidth());
        assertEquals(48, seen.getWidth());
        assertEquals(720 - 4 * 48, text.getWidth());

        width(360);
        assertEquals(32, download.getWidth());
        assertEquals(32, seen.getWidth());
    }

    @Test
    public void theSpeedButtonsTextAndInstagramsOwnButtonsKeepTheirSize() {
        TextView speed = new TextView(activity);
        speed.setText("1x");
        StoryDownloadButton.insert(row, speed);
        ImageView download = icon();
        ImageView own = new ImageView(activity);
        row.addView(own, 0, new LinearLayout.LayoutParams(48, 48));
        settle();

        assertEquals(32, download.getWidth());
        assertEquals(48, speed.getWidth());
        assertEquals(48, own.getWidth());
        assertEquals(48, menu.getWidth());
    }

    @Test
    public void aHeaderWithoutTheTextBoxIsLeftAlone() {
        StoryNameRoom.resetForTests();
        StoryNameRoom.putIdForTests(activity, View.generateViewId());
        ImageView download = icon();
        ImageView seen = icon();
        ImageView copy = icon();
        settle();

        assertEquals(48, download.getWidth());
        assertEquals(48, seen.getWidth());
        assertEquals(48, copy.getWidth());
    }
}
