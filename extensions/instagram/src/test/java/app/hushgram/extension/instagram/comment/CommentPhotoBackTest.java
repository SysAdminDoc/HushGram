/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Which photo viewer Back closes in place of the comments sheet, and that the sheet keeps Back whenever that can't be told. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CommentPhotoBackTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private final Object sheets = new Object();
    private final Object otherSheets = new Object();

    @Before
    public void prepare() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.COMMENT_PHOTO_BACK.resetToDefault();
        HookStatus.clear();
        CommentPhotoBack.opened(null, null);
    }

    @After
    public void restore() {
        CommentPhotoBack.opened(null, null);
        Settings.COMMENT_PHOTO_BACK.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** On to start: Back over a photo opened in the same activity gets that photo, once. */
    @Test
    public void onToStartHandsBackThePhotoOnce() {
        assertEquals(Boolean.TRUE, Settings.COMMENT_PHOTO_BACK.defaultValue);
        Object photo = new Object();
        CommentPhotoBack.opened(photo, sheets);
        assertSame(photo, CommentPhotoBack.photoOver(sheets));
        assertNull("the next Back goes to the sheet", CommentPhotoBack.photoOver(sheets));
        String report = HookStatus.report().toString();
        assertTrue(report, report.contains(FamilyNames.COMMENT_PHOTO_BACK));
        assertTrue(report, report.contains(CommentPhotoBack.COUNT_HANDED));
    }

    /** The newest photo is the one on top, so it's the one Back gets. */
    @Test
    public void theLatestPhotoIsTheOneBackGets() {
        Object first = new Object();
        Object second = new Object();
        CommentPhotoBack.opened(first, sheets);
        CommentPhotoBack.opened(second, sheets);
        assertSame(second, CommentPhotoBack.photoOver(sheets));
        assertNull(CommentPhotoBack.photoOver(sheets));
    }

    /** A photo opened over another activity, or one with no sheets, is left to that activity's own Back. */
    @Test
    public void anotherActivitysSheetsKeepBack() {
        Object photo = new Object();
        CommentPhotoBack.opened(photo, sheets);
        assertNull(CommentPhotoBack.photoOver(otherSheets));
        assertNull(CommentPhotoBack.photoOver(null));
        assertSame("still there for its own activity", photo, CommentPhotoBack.photoOver(sheets));

        CommentPhotoBack.opened(new Object(), null);
        assertNull(CommentPhotoBack.photoOver(sheets));
    }

    /** With no photo opened, Back stays with the sheet. */
    @Test
    public void noPhotoLeavesBackToTheSheet() {
        assertNull(CommentPhotoBack.photoOver(sheets));
    }

    /** Switched off, paused or asked before the settings are read, the sheet keeps Back, and the photo waits for a later Back. */
    @Test
    public void offPausedAndUnreadyLeaveBackToTheSheet() {
        Object photo = new Object();
        CommentPhotoBack.opened(photo, sheets);

        Settings.COMMENT_PHOTO_BACK.save(false);
        assertNull(CommentPhotoBack.photoOver(sheets));
        Settings.COMMENT_PHOTO_BACK.save(true);

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertNull(CommentPhotoBack.photoOver(sheets));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> assertNull(CommentPhotoBack.photoOver(sheets)));

        assertSame(photo, CommentPhotoBack.photoOver(sheets));
    }

    /** A switch that throws leaves Back to the sheet and says the hook threw. */
    @Test
    public void aThrowingSwitchLeavesBackToTheSheetAndIsReported() {
        CommentPhotoBack.opened(new Object(), sheets);
        assertNull(CommentPhotoBack.photoOverWhen(sheets, () -> {
            throw new IllegalStateException("settings went away");
        }));
        String missing = HookStatus.missing(FamilyNames.COMMENT_PHOTO_BACK).toString();
        assertTrue(missing, missing.contains("'" + CommentPhotoBack.BACK + "'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }
}
