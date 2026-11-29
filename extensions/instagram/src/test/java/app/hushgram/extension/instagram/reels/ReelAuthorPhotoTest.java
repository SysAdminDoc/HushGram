/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Hide the author's photo on reels (#927): the hook right after the author-info component adds the
 * photo to its row takes that photo back out, and only that one, with the switch on; and with it on
 * the time and how long ago share a line.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class ReelAuthorPhotoTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private final Object photo = new Object();

    @Before
    public void prepare() {
        reset();
    }

    @After
    public void restore() {
        reset();
    }

    private static void reset() {
        Settings.HIDE_REEL_AUTHOR_PHOTO.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        ReelDeclutter.inBuildForTests = null;
        HookStatus.clear();
    }

    private List<Object> rowWithThePhoto() {
        List<Object> row = new ArrayList<>();
        row.add(photo);
        return row;
    }

    private static boolean counted(int times) {
        return HookStatus.report().toString().contains(ReelDeclutter.COUNT_AUTHOR_PHOTO_HIDDEN + " " + times);
    }

    private static boolean countedAnything() {
        return HookStatus.report().toString().contains(ReelDeclutter.COUNT_AUTHOR_PHOTO_HIDDEN);
    }

    @Test
    public void theSwitchStartsOffAndBelongsToCleanUpReels() {
        assertFalse("starts off", Settings.HIDE_REEL_AUTHOR_PHOTO.defaultValue);
        assertFalse("no restart", Settings.HIDE_REEL_AUTHOR_PHOTO.rebootApp);
        assertTrue("in the Clean up Reels family", PatchFamily.REEL_DECLUTTER.switches.contains(Settings.HIDE_REEL_AUTHOR_PHOTO));
        assertEquals("a switch of its own", 0, Settings.HIDE_REEL_AUTHOR_PHOTO.getParentSettings().size());
    }

    @Test
    public void onTheRowLosesThePhotoAndKeepsTheRest() {
        Settings.HIDE_REEL_AUTHOR_PHOTO.save(true);
        List<Object> row = rowWithThePhoto();
        ReelDeclutter.leaveOutAuthorPhoto(row, photo);
        assertTrue("the photo is out", row.isEmpty());

        // What the row adds next, the name's column, stays: only the photo handed over goes.
        Object name = "the name";
        List<Object> more = new ArrayList<>(Arrays.asList(name, photo));
        ReelDeclutter.leaveOutAuthorPhoto(more, photo);
        assertEquals(Collections.singletonList(name), more);
        assertTrue(HookStatus.report().toString(), counted(2));
    }

    /** Taken out by being the same object, never by an equal one Instagram could have put there too. */
    @Test
    public void onlyTheSameObjectGoes() {
        Settings.HIDE_REEL_AUTHOR_PHOTO.save(true);
        String first = new String("component");
        String equal = new String("component");
        List<Object> row = new ArrayList<>(Collections.singletonList(first));
        ReelDeclutter.leaveOutAuthorPhoto(row, equal);
        assertEquals(1, row.size());
        assertSame(first, row.get(0));
        assertFalse("nothing taken, nothing counted", countedAnything());
    }

    @Test
    public void offPausedAndUnreadyKeepThePhoto() {
        List<Object> row = rowWithThePhoto();
        ReelDeclutter.leaveOutAuthorPhoto(row, photo);
        assertEquals("off to start", Collections.singletonList(photo), row);

        Settings.HIDE_REEL_AUTHOR_PHOTO.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        ReelDeclutter.leaveOutAuthorPhoto(row, photo);
        assertEquals("paused", Collections.singletonList(photo), row);
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> ReelDeclutter.leaveOutAuthorPhoto(row, photo));
        assertEquals("unready", Collections.singletonList(photo), row);
        assertFalse("nothing counted", countedAnything());

        ReelDeclutter.leaveOutAuthorPhoto(row, photo);
        assertTrue("and out once resumed and ready", row.isEmpty());
    }

    /** No list, no photo, or a list that won't let go: the row is left as Instagram made it, and nothing throws. */
    @Test
    public void whatCantLoseThePhotoIsLeftAlone() {
        Settings.HIDE_REEL_AUTHOR_PHOTO.save(true);
        ReelDeclutter.leaveOutAuthorPhoto(null, photo);
        ReelDeclutter.leaveOutAuthorPhoto("not a list", photo);
        List<Object> row = rowWithThePhoto();
        ReelDeclutter.leaveOutAuthorPhoto(row, null);
        assertEquals(Collections.singletonList(photo), row);

        List<Object> fixed = new AbstractList<Object>() {
            @Override
            public Object get(int index) {
                return photo;
            }

            @Override
            public int size() {
                return 1;
            }
        };
        ReelDeclutter.leaveOutAuthorPhoto(fixed, photo);
        assertEquals(1, fixed.size());
        assertTrue(HookStatus.report().toString(), HookStatus.report().toString().contains("a working 'author photo' hook (it threw"));
        assertFalse(countedAnything());
    }

    /** The time and how long ago share a line only with the switch on, in a build that has the hook. */
    @Test
    public void theTimesShareALineOnlyWhenThePhotoIsHidden() {
        assertFalse("off to start", ReelDeclutter.authorPhotoHidden());
        Settings.HIDE_REEL_AUTHOR_PHOTO.save(true);
        ReelDeclutter.inBuildForTests = false;
        assertFalse("a build without Clean up Reels keeps its photo", ReelDeclutter.authorPhotoHidden());
        ReelDeclutter.inBuildForTests = true;
        assertTrue(ReelDeclutter.authorPhotoHidden());

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused", ReelDeclutter.authorPhotoHidden());
    }
}
