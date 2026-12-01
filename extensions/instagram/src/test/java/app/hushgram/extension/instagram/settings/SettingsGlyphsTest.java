/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.EnumSet;
import java.util.Set;

import org.junit.Test;

/**
 * Each category's tile is its own picture, in colours that don't depend on the phone's language.
 */
public class SettingsGlyphsTest {
    /** The icon every category is built with. Viewing history shares Version warnings' and names its own glyph. */
    private static final String[] CATEGORY_ICONS = {
            SettingsIcons.ABOUT, SettingsIcons.TOOLS, SettingsIcons.BATTERY, SettingsIcons.COMMENTS,
            SettingsIcons.DOWNLOADS, SettingsIcons.SETTINGS, SettingsIcons.EXPLORE, SettingsIcons.FEED,
            SettingsIcons.LAYOUT, SettingsIcons.CHATS, SettingsIcons.AI, SettingsIcons.NOTIFICATIONS,
            SettingsIcons.BUILD, SettingsIcons.PAUSE, SettingsIcons.PLAYBACK, SettingsIcons.PRIVACY,
            SettingsIcons.PERSON, SettingsIcons.REELS, SettingsIcons.NETWORK, SettingsIcons.STORAGE,
            SettingsIcons.STORIES, SettingsIcons.TAB_BAR, SettingsIcons.UPDATES, SettingsIcons.LIQUID_GLASS,
    };

    @Test public void everyCategoryIconStandsForAGlyphNoOtherCategoryHas() {
        Set<SettingsGlyphs.Glyph> seen = EnumSet.noneOf(SettingsGlyphs.Glyph.class);
        for (String icon : CATEGORY_ICONS) {
            SettingsGlyphs.Glyph glyph = SettingsGlyphs.forIcon(icon);
            assertNotSame("a category falls back to the generic tile", SettingsGlyphs.Glyph.PATCH, glyph);
            assertTrue("two categories draw " + glyph, seen.add(glyph));
        }
    }

    @Test public void anIconWithNoGlyphGetsTheGenericTile() {
        assertSame(SettingsGlyphs.Glyph.PATCH, SettingsGlyphs.forIcon(null));
        assertSame(SettingsGlyphs.Glyph.PATCH, SettingsGlyphs.forIcon("not an icon"));
    }

    @Test public void everyGlyphCarriesAnOpaqueColour() {
        for (SettingsGlyphs.Glyph glyph : SettingsGlyphs.Glyph.values()) {
            assertEquals(glyph + " is opaque", 0xFF000000, glyph.color & 0xFF000000);
        }
    }
}
