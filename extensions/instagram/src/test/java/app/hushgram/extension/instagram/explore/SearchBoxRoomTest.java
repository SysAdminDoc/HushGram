/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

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

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Room above the search bar (#1218), with the S22's numbers from the p15-g3 dump: the Search tab's bar runs 158 px
 * under the status bar, its box 100 px from the bar's top with 58 px under it, and the search screen's box sits in the
 * middle of a bar as tall.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class SearchBoxRoomTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> screen;
    private FrameLayout bar;
    private FrameLayout box;

    @Before public void prepare() {
        HookStatus.clear();
        screen = Robolectric.buildActivity(Activity.class).setup().visible();
        Activity activity = screen.get();
        FrameLayout holder = new FrameLayout(activity);
        bar = new FrameLayout(activity);
        box = new FrameLayout(activity);
        box.setId(View.generateViewId());
        bar.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 100));
        holder.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 158));
        activity.setContentView(holder);
        SearchBoxRoom.boxForTests = box.getId();
        lay();
    }

    @After public void restore() {
        SearchBoxRoom.boxForTests = 0;
        Settings.SEARCH_BOX_ROOM.resetToDefault();
        Settings.SEARCH_MAP_BUTTON.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        screen.close();
    }

    /** Lays the bar out the way its parent would: 158 px when it has that height, else as tall as it wraps. */
    private void lay() {
        int height = bar.getLayoutParams().height;
        int heightSpec = height > 0 ? View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
                : View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        bar.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), heightSpec);
        bar.layout(0, 0, 1080, bar.getMeasuredHeight());
        ShadowLooper.idleMainLooper();
    }

    private FrameLayout.LayoutParams params() {
        return (FrameLayout.LayoutParams) box.getLayoutParams();
    }

    private static String report() {
        return String.join("\n", HookStatus.report());
    }

    @Test public void theMarginThatPutsTheBoxInTheMiddle() {
        assertEquals("29 px above, 29 under", 29, SearchBoxRoom.middleMargin(158, 100, 0, 0));
        assertEquals("settled once there", 29, SearchBoxRoom.middleMargin(158, 100, 29, 29));
        assertEquals("a box Instagram slid 10 px down gets 10 px less", 19, SearchBoxRoom.middleMargin(158, 100, 10, 0));
        assertEquals("never more than the room under it", 58, SearchBoxRoom.middleMargin(158, 100, -80, 0));
        assertEquals("never above the bar's top", 0, SearchBoxRoom.middleMargin(158, 100, 60, 0));
        assertEquals("a box filling the bar keeps its margin", 4, SearchBoxRoom.middleMargin(158, 158, 0, 4));
        assertEquals("a bar not laid out yet changes nothing", 7, SearchBoxRoom.middleMargin(0, 100, 0, 7));
    }

    @Test public void withTheSwitchOnTheBoxSitsInTheMiddleOfTheBarAndOffItGoesBack() {
        assertEquals(Boolean.FALSE, Settings.SEARCH_BOX_ROOM.defaultValue);
        SearchBoxRoom.place(bar);
        lay();
        assertEquals("off to start, Instagram's place", 0, box.getTop());

        Settings.SEARCH_BOX_ROOM.save(true);
        SearchBoxRoom.place(bar);
        lay();
        assertEquals(29, box.getTop());
        assertEquals(129, box.getBottom());
        assertEquals("the bar keeps its height", 158, bar.getHeight());
        SearchBoxRoom.place(bar);
        lay();
        assertEquals("placed once", 29, box.getTop());
        assertTrue(report(), report().contains(SearchBoxRoom.CENTERED + " 1"));

        Settings.SEARCH_BOX_ROOM.save(false);
        SearchBoxRoom.place(bar);
        lay();
        assertEquals(0, box.getTop());
        assertEquals(0, params().topMargin);
        assertTrue(report(), report().contains(SearchBoxRoom.GIVEN_BACK + " 1"));
    }

    @Test public void aBarThatWrapsTheBoxKeepsItsHeight() {
        bar.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
        params().bottomMargin = 58;
        lay();
        assertEquals(158, bar.getHeight());
        Settings.SEARCH_BOX_ROOM.save(true);
        SearchBoxRoom.place(bar);
        lay();
        assertEquals(29, box.getTop());
        assertEquals(29, params().bottomMargin);
        assertEquals(158, bar.getHeight());
        Settings.SEARCH_BOX_ROOM.save(false);
        SearchBoxRoom.place(bar);
        lay();
        assertEquals(58, params().bottomMargin);
        assertEquals(0, box.getTop());
    }

    @Test public void aBoxThatGrowsIsPutInTheMiddleAgain() {
        Settings.SEARCH_BOX_ROOM.save(true);
        SearchBoxRoom.place(bar);
        lay();
        assertEquals(29, box.getTop());
        params().height = 124;
        box.setLayoutParams(params());
        lay();
        lay();
        assertEquals("the search screen's box height, 17 px above and under", 17, box.getTop());
    }

    @Test public void aBoxLaidOutFromTheBottomIsLeftAlone() {
        params().gravity = Gravity.BOTTOM;
        lay();
        Settings.SEARCH_BOX_ROOM.save(true);
        SearchBoxRoom.place(bar);
        lay();
        assertEquals(0, params().topMargin);
        assertEquals(58, box.getTop());
    }

    @Test public void pausedTheBoxGoesBack() {
        Settings.SEARCH_BOX_ROOM.save(true);
        SearchBoxRoom.place(bar);
        lay();
        assertEquals(29, box.getTop());
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        SearchBoxRoom.place(bar);
        lay();
        assertEquals(0, box.getTop());
    }

    @Test public void theBarsBindPlacesTheBox() {
        Settings.SEARCH_BOX_ROOM.save(true);
        SearchMapButton.bind(bar, null, null, null);
        ShadowLooper.idleMainLooper();
        lay();
        assertEquals("the map button stays off", 1, bar.getChildCount());
        assertEquals(29, box.getTop());
    }
}
