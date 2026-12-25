/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Hide Message on your Following list (#1254, #826): the Message button leaves the rows of your own
 * Following list for accounts you follow, and comes back on a row drawn for anything else.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class FollowingMessageTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final BooleanSupplier ON = () -> true;
    private static final BooleanSupplier OFF = () -> false;

    /** Instagram's kinds of list as the binder holds them: enum constants, of which only the name is read. */
    enum Kind { FOLLOWERS, FOLLOWING, FOLLOWING_SIMPLIFIED }

    private final Object followed = new Object();
    private final Object unfollowed = new Object();
    private final Object unsaid = new Object();

    /** A list as the patch reads it: its kind, whose it is, who's looking, and whom you follow. */
    private class FakeList implements FollowingMessage.Parts {
        Object kind = Kind.FOLLOWING;
        String owner = "1001";
        String viewer = "1001";
        final Map<Object, Boolean> following = new HashMap<>();

        FakeList() {
            following.put(followed, true);
            following.put(unfollowed, false);
            following.put(unsaid, null);
        }

        @Override public Object kind(Object binder) { return kind; }
        @Override public String owner(Object binder) { return owner; }
        @Override public String viewer(Object binder) { return viewer; }
        @Override public Boolean following(Object user) { return following.get(user); }
    }

    private final Object binder = new Object();
    private LinearLayout row;
    private TextView button;

    @Before
    public void prepare() {
        FollowingMessage.forget();
        FollowingMessage.buttonId = View.generateViewId();
        row = new LinearLayout(RuntimeEnvironment.getApplication());
        row.addView(new TextView(RuntimeEnvironment.getApplication()));
        button = new TextView(RuntimeEnvironment.getApplication());
        button.setId(FollowingMessage.buttonId);
        button.setText("Message");
        row.addView(button);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @After
    public void restore() {
        FollowingMessage.forget();
        Settings.HIDE_FOLLOWING_MESSAGE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** Both Following lists of yours lose the button for an account you follow, or one Instagram hasn't said about. */
    @Test
    public void yourFollowingListLeavesTheButtonOutForAccountsYouFollow() {
        FakeList parts = new FakeList();
        for (Kind kind : new Kind[] {Kind.FOLLOWING, Kind.FOLLOWING_SIMPLIFIED}) {
            parts.kind = kind;
            assertTrue(kind.name(), FollowingMessage.row(binder, row, followed, parts, ON));
            assertEquals(kind.name(), View.GONE, button.getVisibility());
            assertTrue("drawn again for the same kind of row", FollowingMessage.row(binder, row, unsaid, parts, ON));
            assertEquals(View.GONE, button.getVisibility());
            assertFalse("an account you no longer follow keeps its Follow button",
                    FollowingMessage.row(binder, row, unfollowed, parts, ON));
            assertEquals(View.VISIBLE, button.getVisibility());
        }
    }

    /** Someone else's Following list, any Followers list and the switch off all keep the button, and get it back. */
    @Test
    public void otherListsAndTheSwitchOffKeepTheButton() {
        FakeList parts = new FakeList();
        assertTrue(FollowingMessage.row(binder, row, followed, parts, ON));

        parts.owner = "2002";
        assertFalse("someone else's Following list", FollowingMessage.row(binder, row, followed, parts, ON));
        assertEquals(View.VISIBLE, button.getVisibility());

        parts.owner = "1001";
        parts.kind = Kind.FOLLOWERS;
        assertFalse("your Followers list", FollowingMessage.row(binder, row, followed, parts, ON));
        assertEquals(View.VISIBLE, button.getVisibility());

        parts.kind = Kind.FOLLOWING;
        assertTrue(FollowingMessage.row(binder, row, followed, parts, ON));
        assertFalse("switched off", FollowingMessage.row(binder, row, followed, parts, OFF));
        assertEquals(View.VISIBLE, button.getVisibility());

        parts.kind = "FOLLOWING";
        assertFalse("only an enum constant is a kind", FollowingMessage.row(binder, row, followed, parts, ON));
        assertFalse(FollowingMessage.row(null, row, followed, parts, ON));
        assertEquals(View.VISIBLE, button.getVisibility());
    }

    /** A button Instagram left out itself stays out after the switch goes off, and a row without one is left alone. */
    @Test
    public void aButtonInstagramLeftOutIsNotBroughtBack() {
        FakeList parts = new FakeList();
        button.setVisibility(View.GONE);
        assertFalse(FollowingMessage.row(binder, row, followed, parts, ON));
        assertFalse(FollowingMessage.row(binder, row, unfollowed, parts, ON));
        assertEquals(View.GONE, button.getVisibility());

        LinearLayout bare = new LinearLayout(RuntimeEnvironment.getApplication());
        assertFalse(FollowingMessage.row(binder, bare, followed, parts, ON));
        assertFalse(FollowingMessage.row(binder, null, followed, parts, ON));
        FollowingMessage.buttonId = 0;
        button.setVisibility(View.VISIBLE);
        assertFalse("a build without the button's id", FollowingMessage.row(binder, row, followed, parts, ON));
        assertEquals(View.VISIBLE, button.getVisibility());
    }

    /** The switch starts off, is read through the settings, and is off while paused. */
    @Test
    public void theSwitchStartsOffAndRestsWhilePaused() {
        assertFalse(Settings.HIDE_FOLLOWING_MESSAGE.get());
        assertFalse(FollowingMessage.switchedOn());
        Settings.HIDE_FOLLOWING_MESSAGE.save(true);
        assertTrue(FollowingMessage.switchedOn());
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(FollowingMessage.switchedOn());
        PauseForTests.resume();
        assertTrue(FollowingMessage.switchedOn());
    }

    /** A part that throws is logged and leaves the row as it was. */
    @Test
    public void aFailureLeavesTheRowAlone() {
        FakeList parts = new FakeList() {
            @Override public String viewer(Object binder) { throw new IllegalStateException("moved"); }
        };
        assertFalse(FollowingMessage.row(binder, row, followed, parts, ON));
        assertEquals(View.VISIBLE, button.getVisibility());
    }
}
