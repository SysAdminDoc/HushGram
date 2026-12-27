/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.preference.SwitchPreference;

import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.Setting;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/**
 * A family a feature registers from its own folder reads like a {@link PatchFamily} constant to the
 * report, Patch health, backups and the red ! line, and every registered family has a name and
 * switches of its own.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class RegisteredFamilyTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    /** A registered family standing in for [like], with its patch name and switches. */
    private static final class Stand extends RegisteredFamily {
        private final List<Setting<?>> red;

        Stand(PatchFamily like, List<Setting<?>> red) {
            super("STAND_IN", like.patchName, like.switches.toArray(new BooleanSetting[0]));
            this.red = red;
        }

        @Override
        protected boolean status() {
            return false;
        }

        @Override
        protected List<Setting<?>> metaSees() {
            return red;
        }
    }

    /** A registered family that puts [like]'s switch at the end of the category titled [category]. */
    private static final class Rowed extends RegisteredFamily {
        private final String category;

        Rowed(PatchFamily like, String category) {
            super("ROWED", "Rowed test patch", like.switches.get(0));
            this.category = category;
        }

        @Override
        protected boolean status() {
            return false;
        }

        @Override
        protected void rows(Rows rows) {
            rows.toggle(category, switches.get(0), "Rowed switch", "A row from a feature's folder.");
        }
    }

    private PatchFamily like;
    private ActivityController<Activity> controller;

    @After
    public void restore() throws Exception {
        if (controller != null) controller.close();
        Utils.awaitBackgroundTasksForTests();
        HushgramPreferenceFragment.riskNoticeOffForTests = false;
        RegisteredFamily.allForTests = null;
        RegisteredFamily.inBuildForTests = null;
        PatchFamily.inBuildForTests = null;
        if (like != null) for (BooleanSetting setting : like.switches) setting.resetToDefault();
    }

    /** A family with one switch and no choice beside it, whose line a registered family's should match. */
    private static PatchFamily plainFamily() {
        for (PatchFamily family : PatchFamily.values()) {
            if (family.switches.size() != 1 || !family.switches.get(0).getParentSettings().isEmpty()) continue;
            String line = PatchFamily.reportLines(EnumSet.of(family), false).get(0);
            if (line.endsWith("(" + family.switches.get(0).key + "=" + (family.switches.get(0).savedValue() ? "on" : "off") + ")")) {
                return family;
            }
        }
        throw new AssertionError("no family with one switch and no choice");
    }

    private Stand register(boolean inBuild, List<Setting<?>> red) {
        like = plainFamily();
        Stand stand = new Stand(like, red);
        RegisteredFamily.allForTests = Collections.singletonList(stand);
        RegisteredFamily.inBuildForTests = inBuild ? Collections.singleton("STAND_IN") : Collections.emptySet();
        PatchFamily.inBuildForTests = EnumSet.noneOf(PatchFamily.class);
        return stand;
    }

    /** The settings page, with [build]'s enum families and [registered] in this build. */
    private HushgramPreferenceFragment open(EnumSet<PatchFamily> build, RegisteredFamily registered) throws Exception {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        HushgramPreferenceFragment.riskNoticeOffForTests = true;
        RegisteredFamily.allForTests = Collections.singletonList(registered);
        RegisteredFamily.inBuildForTests = Collections.singleton(registered.name);
        PatchFamily.inBuildForTests = build;
        controller = Robolectric.buildActivity(Activity.class).setup();
        HushgramPreferenceFragment page = new HushgramPreferenceFragment();
        controller.get().getFragmentManager().beginTransaction().add(android.R.id.content, page).commitNow();
        Utils.awaitBackgroundTasksForTests();
        return page;
    }

    @Test
    public void itsRowGoesAtTheEndOfTheCategoryItNamesAndItsPatchNameFindsIt() throws Exception {
        like = plainFamily();
        assertTrue(like != PatchFamily.EXPLORE_GRID);
        HushgramPreferenceFragment page = open(EnumSet.of(PatchFamily.EXPLORE_GRID), new Rowed(like, L10n.t("Explore")));
        SwitchPreference row = (SwitchPreference) page.getPreferenceScreen().findPreference(like.switches.get(0).key);
        assertNotNull("the registered row is on the page", row);
        assertEquals("Rowed switch", row.getTitle().toString());
        assertEquals("A row from a feature's folder.", row.getSummary().toString());
        PreferenceGroup explore = row.getParent();
        assertEquals("Explore", explore.getTitle().toString());
        assertEquals("last in its category", row, explore.getPreference(explore.getPreferenceCount() - 1));
        assertTrue(page.searchAliases.get(row), page.searchAliases.get(row).contains("Rowed test patch"));
    }

    @Test
    public void aCategoryThePageDoesntShowGetsNoRow() throws Exception {
        like = plainFamily();
        HushgramPreferenceFragment page = open(EnumSet.of(PatchFamily.EXPLORE_GRID), new Rowed(like, "No such category"));
        assertEquals(null, page.getPreferenceScreen().findPreference(like.switches.get(0).key));
    }

    @Test
    public void theReportWritesItsLineAsItWritesAnEnumFamilysWithTheSameSwitches() {
        register(true, Collections.emptyList());
        for (boolean on : new boolean[] {false, true}) {
            like.switches.get(0).save(on);
            for (boolean paused : new boolean[] {false, true}) {
                String enumLine = PatchFamily.reportLines(EnumSet.of(like), paused).get(0);
                List<String> lines = PatchFamily.reportLines(EnumSet.noneOf(PatchFamily.class), paused);
                assertEquals("switch " + on + ", paused " + paused, enumLine, lines.get(0));
                assertTrue(lines.get(lines.size() - 1), lines.get(lines.size() - 1).startsWith("not in this build: "));
                assertFalse(lines.get(lines.size() - 1), lines.get(lines.size() - 1).endsWith(", " + like.patchName));
            }
        }
    }

    @Test
    public void outOfTheBuildItIsNamedWithTheOthersLeftOut() {
        register(false, Collections.emptyList());
        List<String> lines = PatchFamily.reportLines(EnumSet.noneOf(PatchFamily.class), false);
        assertEquals(1, lines.size());
        assertTrue(lines.get(0), lines.get(0).endsWith(", " + like.patchName));
    }

    @Test
    public void patchHealthListsItAttachedOrLeftOut() {
        register(true, Collections.emptyList());
        PatchHealthPage.Entry entry = entry(PatchHealthPage.entries(EnumSet.noneOf(PatchFamily.class)), like.patchName);
        assertEquals(PatchHealthPage.State.ATTACHED, entry.state);
        RegisteredFamily.inBuildForTests = Collections.emptySet();
        entry = entry(PatchHealthPage.entries(EnumSet.noneOf(PatchFamily.class)), like.patchName);
        assertEquals(PatchHealthPage.State.NOT_IN_BUILD, entry.state);
    }

    @Test
    public void aBackupCarriesItsSwitchesWhileItsInTheBuild() {
        register(true, Collections.emptyList());
        assertTrue(ConfigurationBackup.eligible().containsKey(like.switches.get(0).key));
        RegisteredFamily.inBuildForTests = Collections.emptySet();
        assertFalse(ConfigurationBackup.eligible().containsKey(like.switches.get(0).key));
    }

    @Test
    public void itsRedSettingsAreOnTheRedLineAndMarked() {
        register(true, Collections.emptyList());
        BooleanSetting main = like.switches.get(0);
        RegisteredFamily.allForTests = Collections.singletonList(new Stand(like, Collections.<Setting<?>>singletonList(main)));
        main.save(true);
        String line = PatchFamily.metaSeesLine(EnumSet.noneOf(PatchFamily.class), false);
        assertTrue(line, line.contains(main.key));
        Preference row = new Preference(RuntimeEnvironment.getApplication());
        row.setKey(main.key);
        assertTrue(MetaSees.marked(row));
        RegisteredFamily.inBuildForTests = Collections.emptySet();
        line = PatchFamily.metaSeesLine(EnumSet.noneOf(PatchFamily.class), false);
        assertFalse(line, line.contains(main.key));
    }

    /** What the build registers: names, patch names and switches none of the others use. */
    @Test
    public void everyRegisteredFamilyHasItsOwnNameAndSwitches() {
        Settings.buildAll();
        Set<String> names = new HashSet<>();
        Set<String> patchNames = new HashSet<>();
        Set<String> keys = new HashSet<>();
        for (PatchFamily family : PatchFamily.values()) {
            names.add(family.name());
            patchNames.add(family.patchName);
            for (BooleanSetting setting : family.switches) keys.add(setting.key);
        }
        for (RegisteredFamily family : RegisteredFamily.all()) {
            assertTrue("a second family named " + family.name, names.add(family.name));
            assertTrue("a second patch named " + family.patchName, patchNames.add(family.patchName));
            for (BooleanSetting setting : family.switches) {
                assertTrue(family.name + " shares " + setting.key, keys.add(setting.key));
                assertNotNull(family.name + "'s " + setting.key + " isn't built", Setting.getSettingFromPath(setting.key));
            }
            assertFalse(family.name + " says it's in the build before its patch says so", family.status());
        }
    }

    private static PatchHealthPage.Entry entry(List<PatchHealthPage.Entry> entries, String name) {
        for (PatchHealthPage.Entry entry : entries) if (entry.name.equals(name)) return entry;
        throw new AssertionError("Patch health has no " + name);
    }
}
