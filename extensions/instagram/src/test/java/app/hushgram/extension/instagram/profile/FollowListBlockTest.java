/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Block button on follow lists (#613, #723): a row's line of views gets a Block button after the
 * name block, and a tap hands that row's account to Instagram's own block sheet, one account a tap.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class FollowListBlockTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final BooleanSupplier ON = () -> true;
    private static final BooleanSupplier OFF = () -> false;

    private final Object binder = new Object();
    private final Object someone = new Object();
    private final Object you = new Object();

    /** The list as the patch reads it: the signed-in account and each user's id. */
    private final FollowListBlock.Parts parts = new FollowListBlock.Parts() {
        @Override public String viewer(Object binder) { return "1001"; }
        @Override public String userId(Object user) { return user == you ? "1001" : user == someone ? "2002" : null; }
    };

    /** Each opening asked for, as (binder, user). */
    private final List<Object[]> opened = new ArrayList<>();
    private boolean opens = true;
    private final FollowListBlock.Opener opener = (binder, user) -> {
        opened.add(new Object[]{binder, user});
        return opens;
    };

    private Activity activity;
    private LinearLayout row;
    private LinearLayout content;

    @Before
    public void prepare() {
        FollowListBlock.forget();
        FollowListBlock.lineId = View.generateViewId();
        FollowListBlock.contentId = View.generateViewId();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        row = new LinearLayout(activity);
        row.setId(FollowListBlock.lineId);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(new View(activity));
        content = new LinearLayout(activity);
        content.setId(FollowListBlock.contentId);
        row.addView(content);
        TextView follow = new TextView(activity);
        follow.setText("Follow");
        row.addView(follow);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @After
    public void restore() {
        FollowListBlock.forget();
        Settings.BLOCK_BUTTON_ON_FOLLOW_LISTS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** On, the button sits right after the name block, and a tap opens the block sheet for that row's account once. */
    @Test
    public void aRowGetsABlockButtonThatOpensTheBlockSheetForItsAccount() {
        TextView button = FollowListBlock.row(binder, row, someone, parts, opener, ON);

        assertNotNull(button);
        assertSame(button, row.getChildAt(2));
        assertEquals(4, row.getChildCount());
        assertEquals("Block", button.getText().toString());
        assertEquals(View.VISIBLE, button.getVisibility());
        assertTrue(opened.isEmpty());

        button.performClick();
        assertEquals("one tap, one opening", 1, opened.size());
        assertSame(binder, opened.get(0)[0]);
        assertSame(someone, opened.get(0)[1]);
        assertTrue(HookStatus.missing(FamilyNames.FRIENDSHIP_STATUS).toString(),
                HookStatus.missing(FamilyNames.FRIENDSHIP_STATUS).isEmpty());
    }

    /** A row drawn again keeps its one button; for your own account, or with the switch off, it goes. */
    @Test
    public void aRowDrawnAgainReusesItsButtonAndHidesItForYouOrWhenOff() {
        TextView button = FollowListBlock.row(binder, row, someone, parts, opener, ON);
        assertSame(button, FollowListBlock.row(binder, row, someone, parts, opener, ON));
        assertEquals("no second button", 4, row.getChildCount());

        assertNull(FollowListBlock.row(binder, row, you, parts, opener, ON));
        assertEquals(View.GONE, button.getVisibility());

        assertSame(button, FollowListBlock.row(binder, row, someone, parts, opener, ON));
        assertEquals(View.VISIBLE, button.getVisibility());

        assertNull(FollowListBlock.row(binder, row, someone, parts, opener, OFF));
        assertEquals(View.GONE, button.getVisibility());
        assertEquals(4, row.getChildCount());
        assertTrue(opened.isEmpty());
    }

    /** A line that isn't side by side, or has no name block, gets nothing; off with nothing added touches nothing. */
    @Test
    public void aRowItCantPlaceAButtonInStaysAsItIs() {
        assertNull(FollowListBlock.row(binder, row, someone, parts, opener, OFF));
        assertEquals(3, row.getChildCount());

        row.setOrientation(LinearLayout.VERTICAL);
        assertNull(FollowListBlock.row(binder, row, someone, parts, opener, ON));
        assertEquals(3, row.getChildCount());

        row.setOrientation(LinearLayout.HORIZONTAL);
        row.removeView(content);
        assertNull(FollowListBlock.row(binder, row, someone, parts, opener, ON));
        assertEquals(2, row.getChildCount());
        assertNull(FollowListBlock.row(binder, null, someone, parts, opener, ON));
        assertNull(FollowListBlock.row(binder, row, null, parts, opener, ON));
    }

    /** An opening that fails, or throws, says so in a toast and is reported. */
    @Test
    public void aBlockSheetThatWontOpenSaysSo() {
        opens = false;
        TextView button = FollowListBlock.row(binder, row, someone, parts, opener, ON);
        button.performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("Couldn't open the block screen", ShadowToast.getTextOfLatestToast());

        FollowListBlock.tapped(binder, someone, (binder, user) -> {
            throw new ClassCastException("not a FragmentActivity");
        });
        String missing = HookStatus.missing(FamilyNames.FRIENDSHIP_STATUS).toString();
        assertTrue(missing, missing.contains("'block button tap'"));
    }

    /** As built the stubs open nothing and the switch stays off, even saved on. */
    @Test
    public void theStubsAsBuiltOpenNothing() {
        Settings.BLOCK_BUTTON_ON_FOLLOW_LISTS.save(true);
        assertFalse(FollowListBlock.ready());
        assertFalse(FollowListBlock.switchedOn());
        assertFalse(FollowListBlock.openBlock(binder, someone));
        assertFalse("starts off", Settings.BLOCK_BUTTON_ON_FOLLOW_LISTS.defaultValue);
        FollowListBlock.row(binder, row, someone);
        assertEquals(3, row.getChildCount());
    }
}
