/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import static org.junit.Assert.*;

import android.content.Context;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Items in the comment menu (#1114): Instagram's Share, Report and Block go by their icons, HushGram's
 * Copy text and Select text by their actions, and every other row stays where it was.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CommentMenuItemsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private Context context;

    /** A stock row with the icon [icon], or one of HushGram's rows by its [kind]. */
    private static final class Row {
        final int icon;
        final String kind;

        Row(int icon, String kind) {
            this.icon = icon;
            this.kind = kind;
        }

        @Override public String toString() { return kind + icon; }
    }

    private static final class FakeNative implements CommentMenuItems.NativeRows {
        final Map<String, Integer> drawables = new HashMap<>();

        FakeNative() {
            drawables.put("instagram_direct_outline_24", 11);
            drawables.put("instagram_report_outline_24", 12);
            drawables.put("instagram_circle_block_outline_24", 13);
        }

        @Override public int icon(Object row) { return ((Row) row).icon; }
        @Override public int drawable(Context context, String name) {
            Integer id = drawables.get(name);
            return id == null ? 0 : id;
        }
        @Override public boolean copyText(Object row) { return "copy".equals(((Row) row).kind); }
        @Override public boolean selectText(Object row) { return "select".equals(((Row) row).kind); }
    }

    private final Row share = new Row(11, "stock");
    private final Row report = new Row(12, "stock");
    private final Row block = new Row(13, "stock");
    private final Row hide = new Row(14, "stock");
    private final Row copy = new Row(20, "copy");
    private final Row select = new Row(20, "select");
    private final Row username = new Row(20, "username");
    private final List<?> menu = Arrays.asList(share, report, block, hide, copy, select, username);

    @Before public void prepare() {
        context = RuntimeEnvironment.getApplication();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        Settings.HIDDEN_COMMENT_MENU_ITEMS.resetToDefault();
    }

    @After public void restore() {
        Settings.HIDDEN_COMMENT_MENU_ITEMS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    private static Set<String> set(String... names) {
        return new LinkedHashSet<>(Arrays.asList(names));
    }

    @Test public void everyItemShowsToStart() {
        assertEquals("", Settings.HIDDEN_COMMENT_MENU_ITEMS.defaultValue);
        assertTrue(CommentMenuItems.hidden().isEmpty());
        assertSame(menu, CommentMenuItems.rows(menu, context, CommentMenuItems.hidden(), new FakeNative()));
    }

    @Test public void eachItemLeavesOutOnlyItsOwnRow() {
        FakeNative rows = new FakeNative();
        assertEquals(Arrays.asList(report, block, hide, copy, select, username),
                CommentMenuItems.rows(menu, context, set("SHARE"), rows));
        assertEquals(Arrays.asList(share, block, hide, copy, select, username),
                CommentMenuItems.rows(menu, context, set("REPORT"), rows));
        assertEquals(Arrays.asList(share, report, hide, copy, select, username),
                CommentMenuItems.rows(menu, context, set("BLOCK"), rows));
        assertEquals(Arrays.asList(share, report, block, hide, select, username),
                CommentMenuItems.rows(menu, context, set("COPY_TEXT"), rows));
        assertEquals(Arrays.asList(share, report, block, hide, copy, username),
                CommentMenuItems.rows(menu, context, set("SELECT_TEXT"), rows));
        assertEquals("Copy username and Instagram's other rows stay", Arrays.asList(hide, username),
                CommentMenuItems.rows(menu, context, new LinkedHashSet<>(CommentMenuItems.OFFERED), rows));
    }

    /** A build that can't read a row's icon answers 0 for every row, and keeps Instagram's rows. */
    @Test public void withoutIconsInstagramsRowsStay() {
        FakeNative rows = new FakeNative() {
            @Override public int icon(Object row) { return 0; }
        };
        assertEquals(Arrays.asList(share, report, block, hide, select, username),
                CommentMenuItems.rows(menu, context, set("SHARE", "REPORT", "BLOCK", "COPY_TEXT"), rows));
        FakeNative noDrawables = new FakeNative();
        noDrawables.drawables.clear();
        assertSame(menu, CommentMenuItems.rows(menu, context, set("SHARE", "REPORT", "BLOCK"), noDrawables));
    }

    @Test public void theSavedValueKeepsOnlyOfferedNamesInOrder() {
        assertEquals(set("REPORT", "COPY_TEXT"), CommentMenuItems.parse(" COPY_TEXT,,REPORT,MUTE,REPORT "));
        assertEquals("REPORT,COPY_TEXT", CommentMenuItems.join(set("COPY_TEXT", "REPORT", "MUTE")));
        Settings.HIDDEN_COMMENT_MENU_ITEMS.save("BLOCK");
        assertEquals(set("BLOCK"), CommentMenuItems.hidden());
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertTrue("paused, every row shows", CommentMenuItems.hidden().isEmpty());
    }

    @Test public void aThrowKeepsTheMenu() {
        FakeNative throwing = new FakeNative() {
            @Override public int icon(Object row) { throw new IllegalStateException("boom"); }
        };
        assertSame(menu, CommentMenuItems.rows(menu, context, set("REPORT"), throwing));
        assertNull(CommentMenuItems.rows(null, context, set("REPORT"), throwing));
        assertEquals(Collections.emptyList(), CommentMenuItems.rows(Collections.emptyList(), context, set("REPORT"), throwing));
    }
}
