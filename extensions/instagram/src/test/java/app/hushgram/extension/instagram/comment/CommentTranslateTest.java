/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Looper;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import kotlin.jvm.functions.Function0;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Translate in a selected comment's menu (#944): offered only while a row showing that comment still
 * offers See translation, asked the way that link asks, once, and never for a row Instagram has since
 * bound to another comment.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CommentTranslateTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    enum State { SHOW_ORIGINAL, LOADING, SHOW_TRANSLATION, RETRY_TRANSLATION }

    static final class Comment {
        final String text;
        State state = State.SHOW_ORIGINAL;
        boolean offered = true;

        Comment(String text) {
            this.text = text;
        }
    }

    /** A comment row, which Instagram binds to another comment as the list scrolls. */
    static final class Row {
        Comment comment;

        Row(Comment comment) {
            this.comment = comment;
        }
    }

    static final class Instagram implements AutoTranslate.Reads {
        int asked;
        /** Hands the state over as its boxed number, the way 459 keeps it. */
        boolean numbered;

        @Override public Object comment(Object row) { return row instanceof Row ? ((Row) row).comment : null; }
        @Override public Object state(Object comment) {
            State state = ((Comment) comment).offered ? ((Comment) comment).state : null;
            return numbered && state != null ? Integer.valueOf(state.ordinal()) : state;
        }
        @Override public String first(Object comment) { return "id-" + ((Comment) comment).text; }
        @Override public String second(Object comment) { return "post"; }
        @Override public String text(Object comment) { return ((Comment) comment).text; }
        @Override public int translate(Object row) {
            Comment comment = (Comment) comment(row);
            if (comment == null || !comment.offered || comment.state != State.SHOW_ORIGINAL) return 0;
            asked++;
            comment.state = State.LOADING;
            return 1;
        }
    }

    static final class MenuRow {
        final Function0<?> callback;
        MenuRow(Object callback) { this.callback = (Function0<?>) callback; }
    }

    /** The selected comment's menu: a selected comment here is its text. */
    static final class Menu implements CommentTranslate.MenuRows {
        int created;
        public String text(Object comment) { return comment instanceof String ? (String) comment : null; }
        public Object row(Object callback) { created++; return new MenuRow(callback); }
        public Object callback(Object row) { return row instanceof MenuRow ? ((MenuRow) row).callback : null; }
    }

    private Context context;
    private Instagram instagram;
    private final Menu menu = new Menu();
    private final List<?> stock = Collections.singletonList("Report");

    @Before public void prepare() {
        context = RuntimeEnvironment.getApplication();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        Settings.AUTO_TRANSLATE_COMMENTS.resetToDefault();
        Settings.COMMENT_MENU_TRANSLATE.save(true);
        HookStatus.clear();
        AutoTranslate.resetForTests();
        CommentTranslate.resetForTests();
        instagram = new Instagram();
        AutoTranslate.reads = instagram;
        ShadowToast.reset();
    }

    @After public void restore() throws Exception {
        Utils.awaitBackgroundTasksForTests();
        AutoTranslate.resetForTests();
        CommentTranslate.resetForTests();
        Settings.COMMENT_MENU_TRANSLATE.resetToDefault();
        Settings.AUTO_TRANSLATE_COMMENTS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    private Row shown(String text) {
        Row row = new Row(new Comment(text));
        AutoTranslate.shown(row);
        return row;
    }

    private static MenuRow translateRow(List<?> rows) {
        for (Object row : rows) {
            if (row instanceof MenuRow && CommentTranslate.isTranslate(((MenuRow) row).callback)) return (MenuRow) row;
        }
        return null;
    }

    @Test public void aCommentOfferingSeeTranslationGetsTranslateAndATapAsksOnce() {
        Row row = shown("hola a todos");
        assertEquals("showing it asks nothing with Translate comments automatically off", 0, instagram.asked);
        List<?> rows = CommentTranslate.rows(stock, "hola a todos", context, menu);
        assertEquals(2, rows.size());
        assertSame("stock rows stay first", stock.get(0), rows.get(0));
        MenuRow translate = translateRow(rows);
        assertNotNull(translate);
        assertEquals("adding the row asks nothing", 0, instagram.asked);
        assertNull("stock callback may continue to dismissal", translate.callback.invoke());
        assertEquals(1, instagram.asked);
        assertEquals(State.LOADING, row.comment.state);
        shadowOf(Looper.getMainLooper()).idle();
        assertNull("a request that went out says nothing", ShadowToast.getTextOfLatestToast());
        assertEquals("a second tap doesn't ask again", 1, askAgain(translate));
        List<?> after = CommentTranslate.rows(rows, "hola a todos", context, menu);
        assertEquals("the next menu has no Translate, and no stale row", Collections.singletonList(stock.get(0)), after);
    }

    private int askAgain(MenuRow translate) {
        translate.callback.invoke();
        return instagram.asked;
    }

    @Test public void aRowBoundToAnotherCommentIsNeverAsked() {
        Row row = shown("bonjour");
        row.comment = new Comment("something else");
        assertNull(translateRow(CommentTranslate.rows(stock, "bonjour", context, menu)));
        assertEquals(0, instagram.asked);
        // The menu was built while the row still showed it, and the row moved on before the tap.
        row.comment = new Comment("bonjour");
        MenuRow translate = translateRow(CommentTranslate.rows(stock, "bonjour", context, menu));
        assertNotNull(translate);
        row.comment = new Comment("not this one");
        translate.callback.invoke();
        assertEquals(0, instagram.asked);
        assertEquals(State.SHOW_ORIGINAL, row.comment.state);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Couldn't translate the comment", ShadowToast.getTextOfLatestToast());
    }

    @Test public void onlyACommentStillShowingAsWrittenIsOffered() {
        Row translated = new Row(new Comment("already"));
        translated.comment.state = State.SHOW_TRANSLATION;
        AutoTranslate.shown(translated);
        Row notOffered = new Row(new Comment("same language"));
        notOffered.comment.offered = false;
        AutoTranslate.shown(notOffered);
        Row failed = new Row(new Comment("failed before"));
        failed.comment.state = State.RETRY_TRANSLATION;
        AutoTranslate.shown(failed);
        assertSame(stock, CommentTranslate.rows(stock, "already", context, menu));
        assertSame(stock, CommentTranslate.rows(stock, "same language", context, menu));
        assertSame(stock, CommentTranslate.rows(stock, "failed before", context, menu));
        assertSame("a comment no row showed", stock, CommentTranslate.rows(stock, "never shown", context, menu));
        assertEquals(0, menu.created);
    }

    @Test public void aNumberedStateIsOfferedOnlyWhileItShowsAsWritten() {
        instagram.numbered = true;
        Row row = shown("hallo zusammen");
        Row translated = new Row(new Comment("schon uebersetzt"));
        translated.comment.state = State.SHOW_TRANSLATION;
        AutoTranslate.shown(translated);
        assertSame(stock, CommentTranslate.rows(stock, "schon uebersetzt", context, menu));
        MenuRow translate = translateRow(CommentTranslate.rows(stock, "hallo zusammen", context, menu));
        assertNotNull(translate);
        translate.callback.invoke();
        assertEquals(1, instagram.asked);
        assertEquals(State.LOADING, row.comment.state);
        assertSame("loading is no longer offered", stock, CommentTranslate.rows(stock, "hallo zusammen", context, menu));
    }

    @Test public void offPausedAndUnreadyMenusAreUntouched() {
        shown("ciao");
        Settings.COMMENT_MENU_TRANSLATE.save(false);
        assertSame(stock, CommentTranslate.rows(stock, "ciao", context, menu));
        Settings.COMMENT_MENU_TRANSLATE.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(stock, CommentTranslate.rows(stock, "ciao", context, menu));
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() ->
                assertSame(stock, CommentTranslate.rows(stock, "ciao", context, menu)));
        // The stub a build without the menu's boundaries keeps answers null, so no row goes in.
        assertSame(stock, CommentTranslate.rows(stock, "ciao", context));
        assertEquals(0, menu.created);
        MenuRow translate = translateRow(CommentTranslate.rows(stock, "ciao", context, menu));
        Settings.COMMENT_MENU_TRANSLATE.save(false);
        assertNull(translate.callback.invoke());
        assertEquals("turned off before the tap, nothing is asked", 0, instagram.asked);
        List<?> cleaned = CommentTranslate.rows(Arrays.asList(stock.get(0), translate), "ciao", context, menu);
        assertEquals("turned off, an old row comes out", Collections.singletonList(stock.get(0)), cleaned);
    }

    @Test public void nothingIsNotedWhileTheSwitchIsOff() {
        Settings.COMMENT_MENU_TRANSLATE.save(false);
        shown("hallo");
        Settings.COMMENT_MENU_TRANSLATE.save(true);
        assertSame(stock, CommentTranslate.rows(stock, "hallo", context, menu));
    }

    @Test public void repeatedMenusKeepOneRow() {
        shown("merhaba");
        List<?> rows = CommentTranslate.rows(stock, "merhaba", context, menu);
        List<?> again = CommentTranslate.rows(Arrays.asList(stock.get(0), rows.get(1), rows.get(1)), "merhaba", context, menu);
        assertEquals(2, again.size());
        assertNotNull(translateRow(again));
    }

    @Test public void theNotedRowsStayBounded() {
        Row first = shown("comment 0");
        for (int i = 1; i <= CommentTranslate.MAX_ROWS; i++) shown("comment " + i);
        assertSame("the one noted longest ago went", stock, CommentTranslate.rows(stock, "comment 0", context, menu));
        assertNotNull(translateRow(CommentTranslate.rows(stock, "comment " + CommentTranslate.MAX_ROWS, context, menu)));
        assertEquals(State.SHOW_ORIGINAL, first.comment.state);
    }
}
