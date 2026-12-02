/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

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
import org.robolectric.shadows.ShadowToast;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** The map button on the Search tab's bar: which slot it takes, what its tap opens, and when it stays out. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class SearchMapButtonTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private ActivityController<Activity> screen;
    private Activity activity;
    private FrameLayout bar;
    private ViewStub saved;
    private ViewStub sports;
    private int savedId;
    private int sportsId;
    private final Object session = new Object();
    private final List<Object[]> opened = new ArrayList<>();
    private int answer = 1;

    /** Inflates every stub as an image, the way the bar's two slots inflate into Instagram's image views. */
    static final class Images extends LayoutInflater {
        Images(Context context) {
            super(context);
        }

        @Override public LayoutInflater cloneInContext(Context context) {
            return new Images(context);
        }

        @Override public View inflate(int resource, ViewGroup root, boolean attachToRoot) {
            return new ImageView(getContext());
        }
    }

    @Before public void prepare() {
        HookStatus.clear();
        ShadowToast.reset();
        screen = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = screen.get();
        // Instagram's views carry a themed wrapper around the activity, which the tap looks through.
        Context themed = new ContextThemeWrapper(activity, android.R.style.Theme_DeviceDefault);
        bar = new FrameLayout(themed);
        LinearLayout row = new LinearLayout(themed);
        savedId = View.generateViewId();
        sportsId = View.generateViewId();
        saved = stub(themed, savedId);
        sports = stub(themed, sportsId);
        row.addView(saved);
        row.addView(sports);
        bar.addView(row);
        activity.setContentView(bar);
        SearchMapButton.slotsForTests = new int[] {savedId, sportsId};
        SearchMapButton.openForTests = (on, with) -> {
            opened.add(new Object[] {on, with});
            return answer;
        };
    }

    @After public void restore() {
        SearchMapButton.slotsForTests = null;
        SearchMapButton.openForTests = null;
        Settings.SEARCH_MAP_BUTTON.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        screen.close();
    }

    private static ViewStub stub(Context context, int id) {
        ViewStub stub = new ViewStub(context);
        stub.setId(id);
        stub.setLayoutResource(android.R.layout.simple_list_item_1);
        stub.setLayoutInflater(new Images(context));
        return stub;
    }

    private void bind() {
        SearchMapButton.bind(bar, null, activity, session);
        ShadowLooper.idleMainLooper();
    }

    private ImageView placed() {
        Settings.SEARCH_MAP_BUTTON.save(true);
        bind();
        View found = bar.findViewById(savedId);
        assertTrue("the first slot holds the button: " + found, found instanceof ImageView);
        return (ImageView) found;
    }

    private static String report() {
        return String.join("\n", HookStatus.report());
    }

    @Test public void theSwitchStartsOffAndLeavesBothSlotsEmpty() {
        assertEquals(Boolean.FALSE, Settings.SEARCH_MAP_BUTTON.defaultValue);
        bind();
        assertTrue(bar.findViewById(savedId) instanceof ViewStub);
        assertTrue(bar.findViewById(sportsId) instanceof ViewStub);
        assertFalse(report(), report().contains(SearchMapButton.PLACED));
    }

    @Test public void withTheSwitchOnTheButtonTakesTheFirstFreeSlotOnce() {
        ImageView button = placed();
        assertEquals("keeps the slot's id, where Instagram looks for its own button", savedId, button.getId());
        assertEquals("Map", String.valueOf(button.getContentDescription()));
        assertTrue(button.isClickable());
        assertEquals(View.VISIBLE, button.getVisibility());
        assertNotNull(button.getDrawable());
        int pad = Math.round(12 * activity.getResources().getDisplayMetrics().density);
        assertEquals("the padding Instagram gives its buttons there", pad, button.getPaddingStart());
        assertEquals(0, button.getPaddingEnd());
        assertTrue("the second slot stays free", bar.findViewById(sportsId) instanceof ViewStub);

        bind();
        assertSame(button, bar.findViewById(savedId));
        assertTrue("no second button", bar.findViewById(sportsId) instanceof ViewStub);
        assertTrue(report(), report().contains(SearchMapButton.PLACED + " 1"));
    }

    @Test public void aSlotInstagramFilledIsLeftToIt() {
        View instagrams = saved.inflate();
        instagrams.setId(savedId);
        instagrams.setContentDescription("Saved");
        Settings.SEARCH_MAP_BUTTON.save(true);
        bind();
        assertSame(instagrams, bar.findViewById(savedId));
        assertEquals("Saved", String.valueOf(instagrams.getContentDescription()));
        View found = bar.findViewById(sportsId);
        assertTrue(found instanceof ImageView);
        assertEquals("Map", String.valueOf(found.getContentDescription()));
    }

    @Test public void withNoFreeSlotNothingIsAddedAndItIsCounted() {
        saved.inflate().setId(savedId);
        sports.inflate().setId(sportsId);
        Settings.SEARCH_MAP_BUTTON.save(true);
        bind();
        assertTrue(report(), report().contains(SearchMapButton.NO_SLOT + " 1"));
        assertFalse(report(), report().contains(SearchMapButton.PLACED));
    }

    @Test public void aButtonInstagramTakesBackIsLetGoAndTheNextSlotIsUsed() {
        ImageView button = placed();
        // Instagram binds its Saved bookmark into the same view, found by the slot's id.
        button.setContentDescription("Saved");
        button.setOnClickListener(view -> { });
        bind();
        assertEquals("Saved", String.valueOf(button.getContentDescription()));
        View moved = bar.findViewById(sportsId);
        assertTrue(moved instanceof ImageView);
        assertEquals("Map", String.valueOf(moved.getContentDescription()));
    }

    @Test public void turningTheSwitchOffOrPausingHidesTheButton() {
        ImageView button = placed();
        Settings.SEARCH_MAP_BUTTON.save(false);
        bind();
        assertEquals(View.GONE, button.getVisibility());
        Settings.SEARCH_MAP_BUTTON.save(true);
        bind();
        assertEquals(View.VISIBLE, button.getVisibility());

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        bind();
        assertEquals(View.GONE, button.getVisibility());
    }

    @Test public void closingSettingsAppliesTheSwitchToTheLastBar() {
        ImageView button = placed();
        Settings.SEARCH_MAP_BUTTON.save(false);
        SearchMapButton.settingsClosed();
        ShadowLooper.idleMainLooper();
        assertEquals(View.GONE, button.getVisibility());
    }

    @Test public void aTapOpensTheMapForTheActivityAndTheBarsSession() {
        placed().performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(1, opened.size());
        assertSame("the activity behind the bar's themed context", activity, opened.get(0)[0]);
        assertSame("the session the bar was bound for", session, opened.get(0)[1]);
        assertTrue(report(), report().contains(SearchMapButton.OPENED + " 1"));
        assertNull("no toast", ShadowToast.getTextOfLatestToast());
    }

    @Test public void aTapThatOpensNothingSaysSo() {
        answer = 0;
        placed().performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("Instagram's map didn't open.", String.valueOf(ShadowToast.getTextOfLatestToast()));
        assertTrue(report(), report().contains(SearchMapButton.NOT_OPENED + " 1"));
    }

    @Test public void aMapThatThrowsIsCaughtAndSaysSo() {
        SearchMapButton.openForTests = (on, with) -> {
            throw new IllegalStateException("no map");
        };
        placed().performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("Instagram's map didn't open.", String.valueOf(ShadowToast.getTextOfLatestToast()));
    }

    @Test public void unpatchedTheStubOpensNothingAndTheTapSaysSo() {
        assertEquals(0, SearchMapButton.openMap(activity, session));
        SearchMapButton.openForTests = null;
        placed().performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("Instagram's map didn't open.", String.valueOf(ShadowToast.getTextOfLatestToast()));
    }

    @Test public void whilePausedATapDoesNothing() {
        ImageView button = placed();
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        button.performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(opened.isEmpty());
        assertNull(ShadowToast.getTextOfLatestToast());
    }

    @Test public void oddArgumentsNeverThrow() {
        Settings.SEARCH_MAP_BUTTON.save(true);
        SearchMapButton.bind(null, null, null, null);
        SearchMapButton.bind("not a view", null, null, null);
        SearchMapButton.place(null);
        SearchMapButton.place(new View(activity));
        ShadowLooper.idleMainLooper();
        assertTrue(report(), report().contains(SearchMapButton.NO_SLOT));
    }
}
