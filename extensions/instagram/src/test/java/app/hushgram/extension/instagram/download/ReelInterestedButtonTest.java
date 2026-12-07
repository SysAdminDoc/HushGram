/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import kotlin.jvm.functions.Function1;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Interested button on reels (#1002): the icon joins the column beside a reel only with its switch on,
 * only on an organic reel whose viewer's delegate is known, and a tap runs the reel menu's Interested
 * through that delegate with the reel's item and state, the way the Not interested icon runs Not
 * interested. The icons over it make up More's margin only when it isn't showing.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelInterestedButtonTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private final ReelDownloadButton.Bridge originalBridge = ReelDownloadButton.bridge;
    private final ReelNotInterestedButton.Bridge originalNotInterested = ReelNotInterestedButton.bridge;
    private final ReelInterestedButton.Bridge originalInterested = ReelInterestedButton.bridge;
    private final FakeBridge bridge = new FakeBridge();
    private final FakeNotInterested notInterested = new FakeNotInterested();
    private final List<String> interested = new ArrayList<>();

    private enum Kind { ORGANIC, AD }

    /** The column beside a reel: the kind of reel it shows and the viewer's config its state holds. */
    private static final class Column {
        final Kind kind;
        final Object config;

        Column(Kind kind, Object config) {
            this.kind = kind;
            this.config = config;
        }

        @Override public String toString() {
            return "reel";
        }
    }

    /** Reads the fake column and keeps what the icon was made with. */
    private static final class FakeBridge implements ReelDownloadButton.Bridge {
        final Object made = new Object();
        int icons;
        Drawable drawable;
        CharSequence description;
        Function1<Object, Object> click;
        long margin;
        int moreTop;

        @Override public Object item(Object column) {
            return column;
        }

        @Override public Object media(Object item) {
            return "media";
        }

        @Override public String kind(Object item) {
            return ((Column) item).kind.name();
        }

        @Override public int moreTop(Object column, Context context) {
            return moreTop;
        }

        @Override public Object icon(Drawable drawable, CharSequence description, Function1<Object, Object> click, long size,
                                     long margin) {
            icons++;
            this.drawable = drawable;
            this.description = description;
            this.click = click;
            this.margin = margin;
            return made;
        }
    }

    /** The column's config and the reel's state, and a record of Not interested runs. */
    private static final class FakeNotInterested implements ReelNotInterestedButton.Bridge {
        final List<String> ran = new ArrayList<>();
        boolean noState;

        @Override public Object config(Object column) {
            return ((Column) column).config;
        }

        @Override public Object state(Object column) {
            return noState ? null : "state";
        }

        @Override public void run(Object delegate, Object item, Object state) {
            ran.add(delegate + "|" + item + "|" + state);
        }
    }

    private static final class Delegate {
        @Override public String toString() {
            return "delegate";
        }
    }

    @Before
    public void setUp() {
        Robolectric.buildActivity(Activity.class).setup();
        ReelDownloadButton.bridge = bridge;
        ReelNotInterestedButton.bridge = notInterested;
        ReelInterestedButton.bridge = (delegate, item, state) -> interested.add(delegate + "|" + item + "|" + state);
        ReelNotInterestedButton.resetForTests();
        ReelInterestedButton.resetForTests();
        ReelDownloadButton.resetForTests();
        // No glyph of Instagram's here, so one of the framework's stands in.
        ReelInterestedButton.glyph = android.R.drawable.ic_menu_view;
        ReelNotInterestedButton.glyph = android.R.drawable.ic_menu_close_clear_cancel;
        Settings.REEL_INTERESTED_BUTTON.save(true);
    }

    @After
    public void tearDown() {
        ReelDownloadButton.bridge = originalBridge;
        ReelNotInterestedButton.bridge = originalNotInterested;
        ReelInterestedButton.bridge = originalInterested;
        ReelNotInterestedButton.resetForTests();
        ReelInterestedButton.resetForTests();
        ReelDownloadButton.resetForTests();
        Settings.REEL_INTERESTED_BUTTON.resetToDefault();
        Settings.REEL_NOT_INTERESTED_BUTTON.resetToDefault();
        Settings.REEL_BLOCK_BUTTON.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** A reel in a viewer whose delegate is known. */
    private Column known() {
        Object config = new Object();
        ReelNotInterestedButton.remember(config, new Delegate());
        return new Column(Kind.ORGANIC, config);
    }

    @Test
    public void theSwitchStartsOffAndNeedsNoRestart() {
        assertFalse(Settings.REEL_INTERESTED_BUTTON.defaultValue);
        assertFalse(Settings.REEL_INTERESTED_BUTTON.rebootApp);
        assertTrue("it has its own switch", Settings.REEL_INTERESTED_BUTTON.getParentSettings().isEmpty());
    }

    @Test
    public void offOrPausedLeavesTheColumnAsItWas() {
        Column column = known();
        Settings.REEL_INTERESTED_BUTTON.save(false);
        assertFalse(ReelInterestedButton.on());
        assertNull(ReelInterestedButton.litho(column, null, 120, 30));
        assertNull(ReelInterestedButton.lithoAboveMore(column, null, 120, 30));
        assertFalse(ReelInterestedButton.shows(column));

        Settings.REEL_INTERESTED_BUTTON.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(ReelInterestedButton.on());
        assertNull(ReelInterestedButton.litho(column, null, 120, 30));
        assertEquals(0, bridge.icons);

        ReelInterestedButton.tap(column);
        assertTrue("a tap after it went off runs nothing", interested.isEmpty());
    }

    @Test
    public void anAdGetsNoIcon() {
        Object config = new Object();
        ReelNotInterestedButton.remember(config, new Delegate());
        Column ad = new Column(Kind.AD, config);
        assertNull(ReelInterestedButton.litho(ad, null, 120, 30));
        ReelInterestedButton.tap(ad);
        assertEquals(0, bridge.icons);
        assertTrue(interested.isEmpty());
    }

    @Test
    public void withoutTheDelegateOrTheStateNothingRuns() {
        assertNull("no delegate was reported for this config",
                ReelInterestedButton.litho(new Column(Kind.ORGANIC, new Object()), null, 120, 30));
        assertTrue(String.join("\n", HookStatus.report()).contains(ReelInterestedButton.COUNT_NO_HELPER));
        ReelInterestedButton.tap(new Column(Kind.ORGANIC, new Object()));

        notInterested.noState = true;
        ReelInterestedButton.tap(known());
        assertEquals(0, bridge.icons);
        assertTrue(interested.isEmpty());
    }

    @Test
    public void aBuildWithoutTheGlyphGetsNoIcon() {
        ReelInterestedButton.glyph = -1;
        assertNull(ReelInterestedButton.litho(known(), null, 120, 30));
        assertEquals(0, bridge.icons);
        assertTrue(String.join("\n", HookStatus.report()).contains(ReelInterestedButton.COUNT_REFUSED));
    }

    @Test
    public void aTapRunsTheMenusInterestedAndNeverNotInterested() {
        Column column = known();
        assertTrue(ReelInterestedButton.on());
        assertSame(bridge.made, ReelInterestedButton.litho(column, null, 120, 30));
        assertEquals("Interested", String.valueOf(bridge.description));
        assertEquals(30, bridge.margin);
        assertEquals(new PorterDuffColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN), bridge.drawable.getColorFilter());
        assertNotNull(bridge.click);

        assertNull(bridge.click.invoke(new Object()));
        assertEquals("the viewer's delegate with the reel's item and state", List.of("delegate|reel|state"), interested);
        assertTrue("Not interested never runs from this icon", notInterested.ran.isEmpty());
        assertTrue(String.join("\n", HookStatus.report()).contains(ReelInterestedButton.COUNT_TAPPED));
    }

    @Test
    public void overMoreItMakesUpTheMarginOnlyWhenItIsTheLastIcon() {
        Column column = known();
        long eightDp = ReelDownloadButton.PX_BITS | 23;
        bridge.moreTop = -23;

        assertSame(bridge.made, ReelInterestedButton.lithoAboveMore(column, null, 124, eightDp));
        assertEquals("alone over More it makes up Save's 23 pixels and the 23 More pulls up",
                ReelDownloadButton.PX_BITS | 46, bridge.margin);

        Settings.REEL_NOT_INTERESTED_BUTTON.save(true);
        ReelInterestedButton.lithoAboveMore(column, null, 124, eightDp);
        assertEquals("with the Not interested icon after it, that one does and this keeps Save's", eightDp, bridge.margin);
    }

    @Test
    public void theBlockIconOverItLeavesTheMarginToIt() {
        Column column = known();
        long eightDp = ReelDownloadButton.PX_BITS | 23;
        bridge.moreTop = -23;
        Settings.REEL_BLOCK_BUTTON.save(true);
        ReelBlockButton.glyph = android.R.drawable.ic_menu_close_clear_cancel;
        ReelBlockButton.Bridge originalBlock = ReelBlockButton.bridge;
        java.util.function.Supplier<String> originalAccounts = DownloadHistory.accounts;
        try {
            ReelBlockButton.bridge = new ReelBlockButton.Bridge() {
                @Override public Object owner(Object item) {
                    return "user 2";
                }

                @Override public String ownerId(Object item) {
                    return "2";
                }

                @Override public void block(Object delegate, Object owner, String module, String ownerId) {
                }
            };
            DownloadHistory.accounts = () -> "1";
            ReelBlockButton.lithoAboveMore(column, null, 124, eightDp);
            assertEquals("Block keeps Save's margin while the Interested icon shows under it", eightDp, bridge.margin);
            Settings.REEL_INTERESTED_BUTTON.save(false);
            ReelBlockButton.lithoAboveMore(column, null, 124, eightDp);
            assertEquals("and makes it up once that one is off", ReelDownloadButton.PX_BITS | 46, bridge.margin);
        } finally {
            ReelBlockButton.bridge = originalBlock;
            DownloadHistory.accounts = originalAccounts;
            ReelBlockButton.resetForTests();
        }
    }

    @Test
    public void nothingThrowsIntoInstagram() {
        Column column = known();
        ReelInterestedButton.bridge = (delegate, item, state) -> {
            throw new NoSuchMethodError("hushgramInterested");
        };
        ReelInterestedButton.tap(column);
        assertNull(new ReelInterestedButton.Click(column).invoke(new Object()));
        assertNull(ReelInterestedButton.litho(null, null, 120, 30));
        assertFalse("the Error was reported, not thrown", HookStatus.report().isEmpty());
    }
}
