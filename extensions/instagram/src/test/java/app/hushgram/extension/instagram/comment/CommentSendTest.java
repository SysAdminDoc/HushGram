/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import static org.junit.Assert.*;

import android.app.Application;
import android.os.Bundle;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.ArrayList;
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
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/**
 * Send in a chat in a selected comment's menu (#1244): the comment's own Share sheet opens as its
 * post's, with the comment's text in the message box. Nothing is sent by HushGram.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CommentSendTest {
    private static final String ID = "18012345678901234";
    private static final String TYPE_KEY = "DirectShareSheetConstants.content_type";
    private static final String ID_KEY = "DirectShareSheetConstants.comment_id";
    private static final String CARD_KEY = "DirectShareSheetConstants.pending_layered_xma";

    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private Application context;
    private final FakeNative nativeRows = new FakeNative();
    private final List<?> stock = Collections.singletonList("Report");
    private final Object renderer = new Object();
    private final List<Object> opened = new ArrayList<>();
    private boolean opens = true;
    private final CommentSend.Opener opener = menu -> { opened.add(menu); return opens; };

    @Before public void enable() {
        context = RuntimeEnvironment.getApplication();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        Settings.COMMENT_MENU_SEND.save(true);
        CommentSend.disarm();
        ShadowToast.reset();
    }

    @After public void restore() {
        Settings.COMMENT_MENU_SEND.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        CommentSend.disarm();
    }

    private List<?> rows(List<?> rows, String text, String id) {
        return CommentSend.rows(rows, new String[]{text, id}, context, nativeRows, renderer, opener);
    }

    /** What the comment's own Share hands its sheet: the comment, its kind, its card and the post. */
    private static Bundle commentSheet(String id) {
        Bundle arguments = new Bundle();
        arguments.putString(TYPE_KEY, "comment_reshare");
        arguments.putString("DirectShareSheetConstants.content_id", "3456789012345678901_123");
        arguments.putString(ID_KEY, id);
        arguments.putParcelable(CARD_KEY, new DirectPendingLayeredXma());
        arguments.putString("DirectShareSheetConstants.source_module", "comments");
        return arguments;
    }

    @Test public void offStartsOffAndAddsNothing() {
        assertEquals(Boolean.FALSE, Settings.COMMENT_MENU_SEND.defaultValue);
        Settings.COMMENT_MENU_SEND.save(false);
        assertSame(stock, rows(stock, "nice shot", ID));
        assertEquals(0, nativeRows.created);
    }

    @Test public void aTapArmsAndOpensTheCommentsShareThenTheSheetBecomesThePosts() {
        List<?> rows = rows(stock, "nice shot", ID);
        assertEquals(2, rows.size());
        assertSame(stock.get(0), rows.get(0));
        Function0<?> callback = ((Row) rows.get(1)).callback;
        assertTrue(CommentSend.isSend(callback));
        assertTrue("adding the row opens nothing", opened.isEmpty());
        assertNull("the stock callback may go on to dismiss", callback.invoke());
        assertEquals(Collections.singletonList(renderer), opened);

        Bundle arguments = commentSheet(ID);
        CommentSend.sheet(arguments);
        assertFalse("the comment comes out", arguments.containsKey(ID_KEY));
        assertFalse("so does its card", arguments.containsKey(CARD_KEY));
        assertEquals("the post's kind of share", "media_share", arguments.getString(TYPE_KEY));
        assertEquals("the post stays", "3456789012345678901_123", arguments.getString("DirectShareSheetConstants.content_id"));
        assertEquals("comments", arguments.getString("DirectShareSheetConstants.source_module"));

        assertEquals("nice shot", CommentSend.prefill(""));
        assertEquals("only once", "", CommentSend.prefill(""));
        assertNull(CommentSend.prefill(null));
    }

    @Test public void aSheetsOwnTextStaysAheadOfTheComment() {
        CommentSend.arm(ID, "second line", 1_000);
        CommentSend.sheet(commentSheet(ID), 2_000);
        assertEquals("first\nsecond line", CommentSend.prefill("first", 3_000));
    }

    @Test public void otherSheetsAreLeftAlone() {
        Bundle unarmed = commentSheet(ID);
        CommentSend.sheet(unarmed);
        assertEquals("nothing armed, the comment's own Share stays as it is", ID, unarmed.getString(ID_KEY));
        assertEquals("comment_reshare", unarmed.getString(TYPE_KEY));
        assertEquals("", CommentSend.prefill(""));

        CommentSend.arm(ID, "hello", 1_000);
        Bundle other = commentSheet("17999999999999999");
        CommentSend.sheet(other, 2_000);
        assertEquals("another comment's sheet stays", "comment_reshare", other.getString(TYPE_KEY));
        assertTrue(other.containsKey(CARD_KEY));
        assertEquals("nothing converted, nothing filled", "", CommentSend.prefill("", 2_500));

        Bundle post = new Bundle();
        post.putString(TYPE_KEY, "media_share");
        post.putString("DirectShareSheetConstants.content_id", ID);
        CommentSend.sheet(post, 2_600);
        assertEquals("a sheet that isn't a comment's keeps everything", ID, post.getString("DirectShareSheetConstants.content_id"));

        Bundle twice = commentSheet(ID);
        twice.putString("DirectShareSheetConstants.extra", ID);
        CommentSend.sheet(twice, 2_700);
        assertEquals("the comment named twice is not one this knows", "comment_reshare", twice.getString(TYPE_KEY));
        assertEquals(ID, twice.getString(ID_KEY));

        CommentSend.sheet(null, 2_800);
        Bundle late = commentSheet(ID);
        CommentSend.sheet(late, 1_000 + CommentSend.ARMED_FOR_MS + 1);
        assertEquals("too long after the tap", "comment_reshare", late.getString(TYPE_KEY));
        Bundle afterExpiry = commentSheet(ID);
        CommentSend.sheet(afterExpiry, 2_000);
        assertEquals("an expired tap is forgotten", "comment_reshare", afterExpiry.getString(TYPE_KEY));
    }

    @Test public void oneTapChangesOneSheetAndALateFillIsDropped() {
        CommentSend.arm(ID, "hello", 1_000);
        Bundle first = commentSheet(ID);
        CommentSend.sheet(first, 2_000);
        Bundle second = commentSheet(ID);
        CommentSend.sheet(second, 2_100);
        assertEquals("media_share", first.getString(TYPE_KEY));
        assertEquals("a second sheet is Instagram's own again", "comment_reshare", second.getString(TYPE_KEY));
        assertEquals("stock", CommentSend.prefill("stock", 1_000 + CommentSend.FILL_FOR_MS + 1));
        assertEquals("used up", "", CommentSend.prefill("", 2_200));
    }

    @Test public void aShareThatDoesntOpenDisarmsAndSaysSo() {
        opens = false;
        List<?> rows = rows(stock, "nice shot", ID);
        assertNull(((Row) rows.get(1)).callback.invoke());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Couldn't open the share sheet", ShadowToast.getTextOfLatestToast());
        Bundle arguments = commentSheet(ID);
        CommentSend.sheet(arguments);
        assertEquals("nothing left armed", "comment_reshare", arguments.getString(TYPE_KEY));
    }

    @Test public void repeatedMenusKeepOneRowAndCommentsWithoutTextOrIdLoseIt() {
        List<?> rows = rows(stock, "first", ID);
        List<?> again = rows(Arrays.asList(stock.get(0), rows.get(1), rows.get(1)), "second", ID);
        assertEquals(2, again.size());
        assertEquals("no text, no row", Collections.singletonList(stock.get(0)), rows(rows, "  ", ID));
        assertEquals("no id, no row", Collections.singletonList(stock.get(0)), rows(rows, "text", null));
        assertEquals(Collections.singletonList(stock.get(0)),
                CommentSend.rows(rows, new String[]{"text", ID}, context, nativeRows, null, opener));
    }

    @Test public void offPausedUnreadyAndUnpatchedMenusAreUntouched() {
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertSame(stock, rows(stock, "text", ID));
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertSame(stock, rows(stock, "text", ID)));
        // A build without Send in a chat keeps the stubs, which answer null and open nothing.
        assertSame(stock, CommentSend.rows(stock, new String[]{"text", ID}, context));
        assertNull(CommentSendNative.id(new Object()));
        assertEquals(0, CommentSendNative.share(new Object()));
        List<?> rows = rows(stock, "text", ID);
        Settings.COMMENT_MENU_SEND.save(false);
        assertNull(((Row) rows.get(1)).callback.invoke());
        assertTrue("turned off before the tap, nothing opens", opened.isEmpty());
        assertEquals("turned off, an old row comes out", Collections.singletonList(stock.get(0)), rows(rows, "text", ID));
    }

    /** Stands in for the comment card, found by its class name as Instagram's is. */
    static final class DirectPendingLayeredXma implements Parcelable {
        @Override public int describeContents() { return 0; }
        @Override public void writeToParcel(Parcel parcel, int flags) {}
    }

    static final class Row {
        final Function0<?> callback;
        Row(Object callback) { this.callback = (Function0<?>) callback; }
    }

    static final class FakeNative implements CommentSend.NativeRows {
        int created;
        public String text(Object comment) { return comment instanceof String[] ? ((String[]) comment)[0] : null; }
        public String id(Object comment) { return comment instanceof String[] ? ((String[]) comment)[1] : null; }
        public Object row(Object callback) { created++; return new Row(callback); }
        public Object callback(Object row) { return row instanceof Row ? ((Row) row).callback : null; }
    }
}
