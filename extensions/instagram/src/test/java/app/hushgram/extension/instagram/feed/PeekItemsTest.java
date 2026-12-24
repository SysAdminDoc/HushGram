/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Items when you hold a grid post (#603): Like, Share and Report go by the icons Instagram makes them
 * with, an item left out is a null, and the rows lose their nulls before the menu shows them.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37)
public class PeekItemsTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final Map<String, Integer> ICONS = new HashMap<>();
    static {
        ICONS.put("instagram_heart_outline_24", 1);
        ICONS.put("instagram_heart_off_outline_24", 2);
        ICONS.put("instagram_direct_prism_outline_24", 3);
        ICONS.put("instagram_report_outline_24", 4);
    }

    private java.util.function.ToIntFunction<String> original;

    @Before public void prepare() {
        original = PeekItems.drawables;
        PeekItems.drawables = name -> ICONS.getOrDefault(name, 0);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.HIDDEN_PEEK_ITEMS.resetToDefault();
        HookStatus.clear();
    }

    @After public void restore() {
        PeekItems.drawables = original;
        Settings.HIDDEN_PEEK_ITEMS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    @Test public void everyItemStaysToStart() {
        for (int icon = 0; icon <= 5; icon++) assertEquals(0, PeekItems.leftOut(icon));
    }

    @Test public void eachItemGoesByItsIcons() {
        Settings.HIDDEN_PEEK_ITEMS.save("LIKE");
        assertEquals("the outline heart", 1, PeekItems.leftOut(1));
        assertEquals("the crossed heart on a post you like", 1, PeekItems.leftOut(2));
        assertEquals("Share stays", 0, PeekItems.leftOut(3));
        assertEquals("an icon of no item stays", 0, PeekItems.leftOut(9));
        assertEquals("no icon stays", 0, PeekItems.leftOut(0));
        Settings.HIDDEN_PEEK_ITEMS.save("SHARE,REPORT");
        assertEquals(0, PeekItems.leftOut(1));
        assertEquals(1, PeekItems.leftOut(3));
        assertEquals(1, PeekItems.leftOut(4));
        assertTrue(HookStatus.report().toString(), String.join("\n", HookStatus.report()).contains(PeekItems.COUNT_LEFT_OUT + " 4"));
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertEquals("paused, everything stays", 0, PeekItems.leftOut(4));
    }

    @Test public void theRowsLoseTheirNulls() {
        List<Object> rows = new ArrayList<>(Arrays.asList("like", null, "share", null));
        PeekItems.rows(rows);
        assertEquals(Arrays.asList("like", "share"), rows);
        PeekItems.rows(null);
        List<Object> fixed = Collections.unmodifiableList(new ArrayList<>(Arrays.asList("report", null)));
        PeekItems.rows(fixed);
        assertTrue("a list that can't change is reported", String.join("\n", HookStatus.report()).contains("hold menu rows"));
    }

    @Test public void aLookupThatThrowsKeepsTheItem() {
        Settings.HIDDEN_PEEK_ITEMS.save("REPORT");
        PeekItems.drawables = name -> { throw new IllegalStateException("boom"); };
        assertEquals(0, PeekItems.leftOut(4));
    }

    @Test public void theSavedValueKeepsOnlyOfferedNamesInOrder() {
        assertEquals(new LinkedHashSet<>(Arrays.asList("SHARE", "REPORT")), PeekItems.parse(" REPORT,,SHARE,BLOCK,REPORT "));
        assertEquals("LIKE,REPORT", PeekItems.join(new LinkedHashSet<>(Arrays.asList("REPORT", "LIKE", "MUTE"))));
        assertTrue(PeekItems.parse(null).isEmpty());
    }
}
