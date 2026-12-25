/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.misc;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Phone width in landscape (#1219): a phone-wide column in the middle of a big screen turned sideways. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "mdpi")
public class PhoneColumnTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    @Before public void prepare() {
        reset();
        HookStatus.clear();
    }

    @After public void close() {
        reset();
    }

    private static void reset() {
        Settings.PHONE_LAYOUT.resetToDefault();
        Settings.PHONE_WIDTH_IN_LANDSCAPE.resetToDefault();
        Settings.GLASS_TAB_BAR.resetToDefault();
        PauseForTests.resume();
        PhoneLayout.forgetNarrowedForTests();
        PhoneLayout.forgetHingeForTests();
    }

    /** A content view [width] by [height] pixels, at the test's density of 1, in no window. */
    private static FrameLayout content(int width, int height) {
        FrameLayout content = new FrameLayout(RuntimeEnvironment.getApplication());
        content.layout(0, 0, width, height);
        return content;
    }

    /** An 11 inch tablet at 1.5 turned sideways is 1280 by 800 dp: its column is nine sixteenths of 800, 450 dp. */
    @Test public void aTabletTurnedSidewaysGetsAPhonesWidth() {
        assertEquals(675, PhoneColumn.column(1.5f, 1920, 1200));
    }

    /** A tall window stops at the widest phone, and a low one at the narrowest. */
    @Test public void theColumnStaysBetweenTheNarrowestAndWidestPhone() {
        assertEquals(1198, PhoneColumn.column(2f, 3200, 2200));
        assertEquals(PhoneColumn.NARROWEST, PhoneColumn.column(1f, 1000, 500));
    }

    /** Upright, a phone turned sideways, a window no wider than a phone or no density: the whole width. */
    @Test public void otherWindowsKeepTheirWholeWidth() {
        assertEquals(0, PhoneColumn.column(1.5f, 1200, 1920));
        assertEquals(0, PhoneColumn.column(2.625f, 2400, 1080));
        assertEquals(0, PhoneColumn.column(1f, 599, 500));
        assertEquals(0, PhoneColumn.column(1f, 1280, 1280));
        assertEquals(0, PhoneColumn.column(0f, 1920, 1200));
    }

    /** The column sits in the middle on the page's color, follows a size change, and gives everything back upright. */
    @Test public void theColumnSitsInTheMiddleAndComesBack() {
        FrameLayout content = content(1280, 800);
        Drawable own = new ColorDrawable(0xff123456);
        content.setBackground(own);
        content.setPadding(0, 24, 0, 0);
        PhoneColumn.fit(content, true, context -> 0xff000000);
        assertTrue(PhoneColumn.narrowed(content));
        assertEquals(415, content.getPaddingLeft());
        assertEquals(415, content.getPaddingRight());
        assertEquals(24, content.getPaddingTop());
        assertEquals(0xff000000, ((ColorDrawable) content.getBackground()).getColor());
        assertEquals(1, HookStatus.count(FamilyNames.PHONE_LAYOUT, PhoneColumn.NARROWED));

        content.layout(0, 0, 1600, 1000);
        PhoneColumn.fit(content, true, context -> 0xffffffff);
        assertEquals(518, content.getPaddingLeft());
        assertEquals(519, content.getPaddingRight());
        assertEquals("painted once, as it narrowed", 0xff000000, ((ColorDrawable) content.getBackground()).getColor());
        assertEquals(1, HookStatus.count(FamilyNames.PHONE_LAYOUT, PhoneColumn.NARROWED));

        content.layout(0, 0, 1000, 1600);
        PhoneColumn.fit(content, true, context -> 0xff000000);
        assertFalse(PhoneColumn.narrowed(content));
        assertEquals(0, content.getPaddingLeft());
        assertEquals(0, content.getPaddingRight());
        assertEquals(24, content.getPaddingTop());
        assertSame(own, content.getBackground());
    }

    /** Not wanted, the room goes back at once, and a screen never narrowed is left as it is. */
    @Test public void notWantedPutsTheRoomBack() {
        FrameLayout content = content(1280, 800);
        content.setPadding(3, 0, 5, 0);
        PhoneColumn.fit(content, false, context -> 0xff000000);
        assertEquals(3, content.getPaddingLeft());
        assertEquals(5, content.getPaddingRight());
        assertNull(content.getBackground());

        PhoneColumn.fit(content, true, context -> null);
        assertEquals(415, content.getPaddingLeft());
        assertNull("no page color leaves the background alone", content.getBackground());
        PhoneColumn.fit(content, false, context -> 0xff000000);
        assertEquals(3, content.getPaddingLeft());
        assertEquals(5, content.getPaddingRight());
        assertNull(content.getBackground());
    }

    /** The choice alone isn't enough: the phone layout has to be in use, by its switch or the glass, and not paused. */
    @Test public void itWaitsForTheChoiceAndThePhoneLayout() {
        assertFalse(PhoneColumn.wanted());
        Settings.PHONE_WIDTH_IN_LANDSCAPE.save(true);
        assertFalse("phone layout off", PhoneColumn.wanted());
        Settings.PHONE_LAYOUT.save(true);
        assertFalse("no window sorted as a phone's yet", PhoneColumn.wanted());
        assertEquals(PhoneLayout.PHONE_WIDTH, PhoneLayout.width(1280));
        assertTrue(PhoneColumn.wanted());
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", PhoneColumn.wanted());
        PauseForTests.resume();
        Settings.PHONE_LAYOUT.save(false);
        assertFalse(PhoneColumn.wanted());
        Settings.GLASS_TAB_BAR.save(true);
        assertTrue("the glass gives a tablet the phone layout too", PhoneColumn.wanted());
        Settings.PHONE_WIDTH_IN_LANDSCAPE.save(false);
        assertFalse(PhoneColumn.wanted());
    }

    /** A watched screen is fitted again as its size changes, the tablet turning. */
    @Test public void aWatchedScreenFollowsItsSize() {
        Settings.PHONE_WIDTH_IN_LANDSCAPE.save(true);
        Settings.PHONE_LAYOUT.save(true);
        PhoneLayout.width(1280);
        FrameLayout content = content(800, 1280);
        PhoneColumn.watch(content);
        PhoneColumn.watch(content);
        content.layout(0, 0, 1280, 800);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(415, content.getPaddingLeft());
        assertEquals(415, content.getPaddingRight());
        content.layout(0, 0, 800, 1280);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, content.getPaddingLeft());
        assertEquals(0, content.getPaddingRight());
    }
}
