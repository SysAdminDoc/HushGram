/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** When Hide comments from Facebook leaves the row opening a post's comments from Facebook out of its comments (#869). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CommentFacebookRowTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    private static final BooleanSupplier THROWS = () -> {
        throw new IllegalStateException("settings went away");
    };

    /** Stand in for the last comment and the "18 comments from Facebook" row the list adds after it. */
    private final Object comment = new Object();
    private final Object facebookRow = new Object();

    @Before
    public void enable() {
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.HIDE_COMMENT_FACEBOOK_ROW.save(true);
        HookStatus.clear();
        CommentFacebookRow.resetForTests();
    }

    @After
    public void restore() {
        Settings.HIDE_COMMENT_FACEBOOK_ROW.resetToDefault();
        Settings.HIDE_COMMENT_ABOUT_BUTTON.resetToDefault();
        Settings.HIDE_COMMENTS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        CommentFacebookRow.resetForTests();
    }

    /** With the switch on, every add of the row leaves it out, so the comments end with the last one. */
    @Test
    public void withTheSwitchOnTheRowStaysOutOfTheList() {
        List<Object> list = new ArrayList<>(List.of(comment));
        CommentFacebookRow.add(list, facebookRow);
        CommentFacebookRow.add(list, facebookRow);
        assertEquals(List.of(comment), list);
        assertEquals(List.of(FamilyNames.HIDE_COMMENTS + ": invoked 2, 0 found, 0 missing. Counted: "
                + CommentFacebookRow.COUNT_HIDDEN + " 2"), HookStatus.report());
    }

    /** Off, paused, unready or throwing, the row goes in right where Instagram puts it. */
    @Test
    public void offPausedUnreadyAndThrowingAddTheRow() {
        List<Object> list = new ArrayList<>(List.of(comment));
        Settings.HIDE_COMMENT_FACEBOOK_ROW.resetToDefault();
        CommentFacebookRow.add(list, facebookRow);
        assertEquals(List.of(comment, facebookRow), list);
        Settings.HIDE_COMMENT_FACEBOOK_ROW.save(true);

        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        CommentFacebookRow.add(list, facebookRow);
        PauseForTests.resume();

        SettingsContextRule.withoutContext(() -> CommentFacebookRow.add(list, facebookRow));
        SettingsContextRule.beforeThePauseIsDecided(() -> CommentFacebookRow.add(list, facebookRow));
        CommentFacebookRow.addRow(list, facebookRow, THROWS);
        assertEquals(List.of(comment, facebookRow, facebookRow, facebookRow, facebookRow, facebookRow), list);

        CommentFacebookRow.add(list, facebookRow);
        assertEquals(6, list.size());
        String missing = HookStatus.missing(FamilyNames.HIDE_COMMENTS).toString();
        assertTrue(missing, missing.contains("'" + CommentFacebookRow.SWITCH + "'"));
        assertTrue(missing, missing.contains(IllegalStateException.class.getName()));
    }

    /** The other comment switches, the (i) one included, leave the row in. */
    @Test
    public void theOtherCommentSwitchesKeepTheRow() {
        Settings.HIDE_COMMENT_FACEBOOK_ROW.resetToDefault();
        Settings.HIDE_COMMENTS.save(true);
        Settings.HIDE_COMMENT_ABOUT_BUTTON.save(true);
        List<Object> list = new ArrayList<>();
        CommentFacebookRow.add(list, facebookRow);
        assertEquals(List.of(facebookRow), list);
        assertEquals(List.of(FamilyNames.HIDE_COMMENTS + ": invoked 1, 0 found, 0 missing. Counted: "
                + CommentFacebookRow.COUNT_SHOWN + " 1"), HookStatus.report());
    }
}
