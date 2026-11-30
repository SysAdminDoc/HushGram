/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import kotlin.jvm.functions.Function0;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** View profile in a selected comment's menu (#944): opens the commenter's profile inside Instagram. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CommentProfileTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private Application context;
    private final FakeNative nativeRows = new FakeNative();
    private final List<?> stock = Collections.singletonList("Report");

    @Before public void enable() {
        context = RuntimeEnvironment.getApplication();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        Settings.COMMENT_MENU_PROFILE.save(true);
    }

    @After public void restore() {
        Settings.COMMENT_MENU_PROFILE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
    }

    @Test public void aTapOpensTheCommentersProfileInsideInstagram() {
        List<?> rows = CommentProfile.rows(stock, new String[]{"some.person_99"}, context, nativeRows);
        assertEquals(2, rows.size());
        assertSame(stock.get(0), rows.get(0));
        Function0<?> callback = ((Row) rows.get(1)).callback;
        assertTrue(CommentProfile.isProfile(callback));
        assertNull("adding the row opens nothing", shadowOf(context).getNextStartedActivity());
        assertNull("stock callback may continue to dismissal", callback.invoke());
        Intent open = shadowOf(context).getNextStartedActivity();
        assertNotNull(open);
        assertEquals(Intent.ACTION_VIEW, open.getAction());
        assertEquals("https://www.instagram.com/some.person_99/", open.getDataString());
        assertEquals("stays inside Instagram, never a browser", context.getPackageName(), open.getPackage());
        assertTrue("an app context starts a new task", (open.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
    }

    @Test public void fromAnActivityItStaysInThatTask() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Intent open = CommentProfile.opening(activity, "a b");
        assertEquals("https://www.instagram.com/a%20b/", open.getDataString());
        assertEquals(0, open.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Test public void repeatedMenusKeepOneRowAndANewCommentReplacesIt() {
        List<?> rows = CommentProfile.rows(stock, new String[]{"first"}, context, nativeRows);
        List<?> changed = CommentProfile.rows(Arrays.asList(stock.get(0), rows.get(1), rows.get(1)),
                new String[]{"second"}, context, nativeRows);
        assertEquals(2, changed.size());
        ((Row) changed.get(1)).callback.invoke();
        assertEquals("https://www.instagram.com/second/", shadowOf(context).getNextStartedActivity().getDataString());
        List<?> cleaned = CommentProfile.rows(rows, new String[]{null}, context, nativeRows);
        assertEquals("a comment with no author keeps no stale row", Collections.singletonList(stock.get(0)), cleaned);
    }

    @Test public void offPausedUnreadyAndUnpatchedMenusAreUntouched() {
        Settings.COMMENT_MENU_PROFILE.save(false);
        assertSame(stock, CommentProfile.rows(stock, new String[]{"name"}, context, nativeRows));
        Settings.COMMENT_MENU_PROFILE.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(stock, CommentProfile.rows(stock, new String[]{"name"}, context, nativeRows));
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() ->
                assertSame(stock, CommentProfile.rows(stock, new String[]{"name"}, context, nativeRows)));
        assertSame(stock, CommentProfile.rows(stock, new String[]{""}, context, nativeRows));
        // The stubs a build without the author's boundaries keeps answer null, so no row goes in.
        assertSame(stock, CommentProfile.rows(stock, new String[]{"name"}, context));
        assertEquals(0, nativeRows.created);
        List<?> rows = CommentProfile.rows(stock, new String[]{"name"}, context, nativeRows);
        Settings.COMMENT_MENU_PROFILE.save(false);
        assertNull(((Row) rows.get(1)).callback.invoke());
        assertNull("turned off before the tap, nothing opens", shadowOf(context).getNextStartedActivity());
        assertEquals("turned off, an old row comes out", Collections.singletonList(stock.get(0)),
                CommentProfile.rows(rows, new String[]{"name"}, context, nativeRows));
    }

    @Test public void copyUsernameAndViewProfileEachHaveTheirOwnRow() {
        Settings.COPY_COMMENT_AUTHORS.save(true);
        try {
            List<?> rows = CommentAuthor.rows(stock, new String[]{"name"}, context, new CommentAuthorTest.FakeNative());
            rows = CommentProfile.rows(rows, new String[]{"name"}, context, nativeRows);
            assertEquals(3, rows.size());
            assertTrue(((CommentAuthorTest.Row) rows.get(1)).callback instanceof CommentAuthor.CopyAction);
            assertTrue(CommentProfile.isProfile(((Row) rows.get(2)).callback));
            assertFalse(CommentProfile.isProfile(((CommentAuthorTest.Row) rows.get(1)).callback));
        } finally {
            Settings.COPY_COMMENT_AUTHORS.resetToDefault();
        }
    }

    static final class Row {
        final Function0<?> callback;
        Row(Object callback) { this.callback = (Function0<?>) callback; }
    }
    static final class FakeNative implements CommentProfile.NativeRows {
        int created;
        public String username(Object comment) { return comment instanceof String[] ? ((String[]) comment)[0] : null; }
        public Object row(Object callback) { created++; return new Row(callback); }
        public Object callback(Object row) {
            if (row instanceof Row) return ((Row) row).callback;
            return row instanceof CommentAuthorTest.Row ? ((CommentAuthorTest.Row) row).callback : null;
        }
    }
}
