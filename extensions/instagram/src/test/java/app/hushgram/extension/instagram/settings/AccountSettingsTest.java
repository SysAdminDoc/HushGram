/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.util.EnumSet;

import app.hushgram.extension.instagram.media.PlaybackQuality;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.Setting;

/** Settings per account (#1199): each account that comes to the front gets its own settings back. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class AccountSettingsTest {
    @Rule public final SettingsContextRule context = new SettingsContextRule();

    private static final String FIRST = "4718250093";
    private static final String SECOND = "5902137764";

    @Before public void prepare() {
        PatchFamily.inBuildForTests = EnumSet.allOf(PatchFamily.class);
        AccountSettings.resetForTests();
        for (Setting<?> setting : ConfigurationBackup.eligible().values()) setting.resetToDefault();
        Settings.SETTINGS_PER_ACCOUNT.resetToDefault();
    }

    @After public void restore() {
        AccountSettings.resetForTests();
        for (Setting<?> setting : ConfigurationBackup.eligible().values()) setting.resetToDefault();
        Settings.SETTINGS_PER_ACCOUNT.resetToDefault();
        ConfigurationBackup.forgetUndo();
        PatchFamily.inBuildForTests = null;
    }

    @Test public void aChangeOfAccountPutsEachAccountsOwnSettingsBack() throws Exception {
        Settings.SETTINGS_PER_ACCOUNT.save(true);
        AccountSettings.flipped(true, FIRST);
        Settings.HIDE_ADS.save(false);
        Settings.LOCK_MESSAGES.save(true);

        // Its first visit starts the second account from the settings as they are.
        AccountSettings.inFront(SECOND);
        assertFalse(Settings.HIDE_ADS.savedValue());
        Settings.HIDE_ADS.save(true);
        Settings.HIDE_PLUS_UPSELL.save(true);
        Settings.LOCK_MESSAGES.save(false);

        AccountSettings.inFront(FIRST);
        assertFalse(Settings.HIDE_ADS.savedValue());
        assertFalse(Settings.HIDE_PLUS_UPSELL.savedValue());
        assertFalse("the locks stay the same on every account", Settings.LOCK_MESSAGES.savedValue());
        assertFalse("a change of account offers no Undo", ConfigurationBackup.canUndo());

        AccountSettings.inFront(SECOND);
        assertTrue(Settings.HIDE_ADS.savedValue());
        assertTrue(Settings.HIDE_PLUS_UPSELL.savedValue());

        // Off, a change of account leaves the settings as they are.
        Settings.SETTINGS_PER_ACCOUNT.save(false);
        AccountSettings.inFront(FIRST);
        assertTrue(Settings.HIDE_ADS.savedValue());
        String file = new String(ConfigurationBackup.export(), StandardCharsets.UTF_8);
        assertFalse("a settings file never names an account", file.contains(FIRST) || file.contains(SECOND));
        assertFalse(file.contains(Settings.SETTINGS_PER_ACCOUNT.key));
    }

    /**
     * A settings file names no account, since people attach theirs to public reports, so an import puts
     * its settings on the account in front and leaves every other account's copy as it was.
     */
    @Test public void anImportChangesOnlyTheAccountInFront() throws Exception {
        Settings.SETTINGS_PER_ACCOUNT.save(true);
        AccountSettings.flipped(true, FIRST);
        Settings.HIDE_PLUS_UPSELL.save(true);
        byte[] file = ConfigurationBackup.export();
        Settings.HIDE_PLUS_UPSELL.save(false);
        AccountSettings.inFront(SECOND);
        Settings.HIDE_ADS.save(false);
        AccountSettings.inFront(FIRST);

        ConfigurationBackup.restore(file, () -> true);
        assertTrue(Settings.HIDE_PLUS_UPSELL.savedValue());

        AccountSettings.inFront(SECOND);
        assertFalse("the other account's copy is as it was", Settings.HIDE_PLUS_UPSELL.savedValue());
        assertFalse(Settings.HIDE_ADS.savedValue());
        AccountSettings.inFront(FIRST);
        assertTrue("the import stays with the account it went on", Settings.HIDE_PLUS_UPSELL.savedValue());
        assertTrue(Settings.HIDE_ADS.savedValue());
    }

    /**
     * Undo puts back what an import replaced on the account the file went onto, even with an account
     * never used before in front by then, which keeps the settings it started from. What every account
     * shares goes back where it's in use.
     */
    @Test public void undoWithANewAccountInFrontUndoesTheImportOnItsOwnAccount() throws Exception {
        Settings.SETTINGS_PER_ACCOUNT.save(true);
        AccountSettings.flipped(true, FIRST);
        Settings.HIDE_PLUS_UPSELL.save(true);
        Settings.VIEWING_HISTORY_DAYS.save(30);
        byte[] file = ConfigurationBackup.export();
        Settings.HIDE_PLUS_UPSELL.save(false);
        Settings.VIEWING_HISTORY_DAYS.save(0);
        ConfigurationBackup.restore(file, () -> true);

        AccountSettings.inFront(SECOND);
        ConfigurationBackup.Result result = ConfigurationBackup.undo();
        assertNotNull(result);
        assertEquals(2, result.applied);
        assertEquals(0, result.skipped);
        assertTrue("the account in front keeps the settings it started from", Settings.HIDE_PLUS_UPSELL.savedValue());
        assertFalse(result.before.containsKey(Settings.HIDE_PLUS_UPSELL));
        assertEquals(0, (int) Settings.VIEWING_HISTORY_DAYS.savedValue());

        AccountSettings.inFront(FIRST);
        assertFalse("the import is undone on the account it went on", Settings.HIDE_PLUS_UPSELL.savedValue());
        AccountSettings.inFront(SECOND);
        assertTrue(Settings.HIDE_PLUS_UPSELL.savedValue());
    }

    /**
     * With an account used before in front, Undo still goes to the import's own account, and a choice
     * changed there after the import stays as it is.
     */
    @Test public void undoWithAnotherAccountInFrontKeepsANewerChoice() throws Exception {
        byte[] file = twoAccountsAndAFile();
        ConfigurationBackup.restore(file, () -> true);
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.DATA_SAVER);

        AccountSettings.inFront(SECOND);
        assertTrue("an account's settings coming back keep the import's Undo", ConfigurationBackup.canUndo());
        ConfigurationBackup.Result result = ConfigurationBackup.undo();
        assertEquals(1, result.applied);
        assertEquals(1, result.skipped);
        assertTrue("the account in front is left as it is", result.before.isEmpty());
        assertFalse(Settings.HIDE_ADS.savedValue());
        assertEquals(PlaybackQuality.AUTO, Settings.PLAYBACK_QUALITY.savedValue());

        AccountSettings.inFront(FIRST);
        assertFalse("the import is undone on the account it went on", Settings.HIDE_PLUS_UPSELL.savedValue());
        assertEquals("the newer choice stays", PlaybackQuality.DATA_SAVER, Settings.PLAYBACK_QUALITY.savedValue());
        assertTrue(Settings.HIDE_ADS.savedValue());
    }

    /** Back on the import's account after another one, Undo works on the settings in use again. */
    @Test public void undoBackOnTheImportsAccountUndoesItInUse() throws Exception {
        byte[] file = twoAccountsAndAFile();
        ConfigurationBackup.restore(file, () -> true);
        AccountSettings.inFront(SECOND);
        AccountSettings.inFront(FIRST);

        ConfigurationBackup.Result result = ConfigurationBackup.undo();
        assertNotNull(result);
        assertEquals(2, result.applied);
        assertEquals(0, result.skipped);
        assertFalse(Settings.HIDE_PLUS_UPSELL.savedValue());
        assertEquals(PlaybackQuality.AUTO, Settings.PLAYBACK_QUALITY.savedValue());
        assertTrue(result.before.containsKey(Settings.HIDE_PLUS_UPSELL));
        AccountSettings.inFront(SECOND);
        assertFalse("the other account's copy is as it was", Settings.HIDE_ADS.savedValue());
    }

    /**
     * The first account in front with Hide Plus offers off and Auto playback quality, the second used
     * once with Hide ads turned off, and a file that turns Plus offers on and picks Highest.
     */
    private static byte[] twoAccountsAndAFile() throws Exception {
        Settings.SETTINGS_PER_ACCOUNT.save(true);
        AccountSettings.flipped(true, FIRST);
        Settings.HIDE_PLUS_UPSELL.save(true);
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.HIGHEST);
        byte[] file = ConfigurationBackup.export();
        Settings.HIDE_PLUS_UPSELL.save(false);
        Settings.PLAYBACK_QUALITY.save(PlaybackQuality.AUTO);
        AccountSettings.inFront(SECOND);
        Settings.HIDE_ADS.save(false);
        AccountSettings.inFront(FIRST);
        return file;
    }
}
