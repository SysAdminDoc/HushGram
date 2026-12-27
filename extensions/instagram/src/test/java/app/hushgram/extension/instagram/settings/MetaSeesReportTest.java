/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.EnumSet;
import java.util.Set;

import app.hushgram.extension.instagram.comment.FavoriteGifPlace;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.Setting;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The report's line of switches Meta can see (#1208, #1252): the account check reports named no
 * switches, and nothing in the report said which of its saved switches carry the red !. One line
 * names those that act, by key and nothing else.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class MetaSeesReportTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** Every family, made inside a test: the settings it reads need the rule's context first. */
    private static Set<PatchFamily> every() {
        return EnumSet.allOf(PatchFamily.class);
    }

    @After
    public void restore() {
        for (Setting<?> setting : MetaSees.SETTINGS) setting.resetToDefault();
        Settings.DOWNLOAD_PHOTOS.resetToDefault();
        Settings.FAVORITE_COMMENT_GIFS.resetToDefault();
        Settings.HIDE_ADS.resetToDefault();
        PatchFamily.inBuildForTests = null;
    }

    /** As patched, nothing Meta can see acts: Save photos at full size starts on but under Download photos, which is off. */
    @Test
    public void noneOnSaysNone() {
        assertEquals("red ! switches on: none", PatchFamily.metaSeesLine(every(), false));
        assertEquals("red ! switches on: none", PatchFamily.metaSeesLine(every(), true));
    }

    /** Each one that's on, in MetaSees' order, by key alone, and an unmarked switch that's on isn't named. */
    @Test
    public void namesEachOneOnByKeyOnly() {
        Settings.HIDE_TYPING.save(true);
        Settings.VIEW_STORIES_ANONYMOUSLY.save(true);
        Settings.HIDE_ADS.save(true);
        String line = PatchFamily.metaSeesLine(every(), false);
        assertEquals("red ! switches on: hushgram_view_stories_anonymously, hushgram_hide_typing", line);
        assertFalse("no values", line.contains("="));
        assertFalse("no paths", line.contains("/"));
        assertEquals(line + " (disabled while paused)", PatchFamily.metaSeesLine(every(), true));
    }

    /** Turned off again, a switch leaves the line. */
    @Test
    public void offLeavesTheLine() {
        Settings.HIDE_TYPING.save(true);
        Settings.VIEW_STORIES_ANONYMOUSLY.save(true);
        Settings.HIDE_TYPING.save(false);
        assertEquals("red ! switches on: hushgram_view_stories_anonymously", PatchFamily.metaSeesLine(every(), false));
        Settings.VIEW_STORIES_ANONYMOUSLY.save(false);
        assertEquals("red ! switches on: none", PatchFamily.metaSeesLine(every(), false));
    }

    /** A switch acts only under switches that are on, and a choice once it's off its first value (#1136). */
    @Test
    public void countsWhatActsNotWhatIsSaved() {
        Settings.DOWNLOAD_PHOTOS.save(true);
        assertEquals("red ! switches on: hushgram_save_photos_at_full_size", PatchFamily.metaSeesLine(every(), false));
        Settings.DOWNLOAD_PHOTOS.save(false);
        Settings.FAVORITE_GIFS_PLACE.save(FavoriteGifPlace.HUSHGRAM_AND_INSTAGRAM);
        assertEquals("its switch is off", "red ! switches on: none", PatchFamily.metaSeesLine(every(), false));
        Settings.FAVORITE_COMMENT_GIFS.save(true);
        assertEquals("red ! switches on: hushgram_favorite_comment_gifs_place", PatchFamily.metaSeesLine(every(), false));
        Settings.FAVORITE_GIFS_PLACE.save(FavoriteGifPlace.HUSHGRAM);
        assertEquals("red ! switches on: none", PatchFamily.metaSeesLine(every(), false));
    }

    /** A switch whose patch this build left out does nothing, so it isn't named. */
    @Test
    public void aPatchLeftOutIsNotNamed() {
        Settings.HIDE_TYPING.save(true);
        Settings.VIEW_STORIES_ANONYMOUSLY.save(true);
        assertEquals("red ! switches on: hushgram_hide_typing",
                PatchFamily.metaSeesLine(EnumSet.of(PatchFamily.TYPING), false));
    }

    /** The exported [PATCHES] section opens with the line. */
    @Test
    public void thePatchesSectionStartsWithIt() {
        PatchFamily.inBuildForTests = EnumSet.of(PatchFamily.STORY_SEEN, PatchFamily.TYPING);
        Settings.HIDE_TYPING.save(true);
        java.util.List<String> lines = PatchFamily.REPORT.lines();
        assertEquals("red ! switches on: hushgram_hide_typing", lines.get(0));
        assertEquals("then the families, as before", PatchFamily.reportLines(PatchFamily.inBuildForTests, false),
                lines.subList(1, lines.size()));
    }
}
