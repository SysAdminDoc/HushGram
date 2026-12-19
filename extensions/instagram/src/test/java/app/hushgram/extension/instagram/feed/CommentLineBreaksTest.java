/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Line breaks in comments (#1189): the comment box's keyboard shows Return, and nothing else changes. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class CommentLineBreaksTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** What Instagram's comment field asks for: sentences, Send, no multi-line. */
    private static final int STOCK_TYPE = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
    private static final int STOCK_OPTIONS = EditorInfo.IME_ACTION_SEND;

    private ActivityController<Activity> controller;
    private Activity activity;
    private EditText box;
    private EditText search;

    @Before
    public void prepare() {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = controller.get();
        CommentLineBreaks.resetForTests();
        int rowId = View.generateViewId();
        CommentLineBreaks.idForTests(activity, rowId);

        LinearLayout row = new LinearLayout(activity);
        row.setId(rowId);
        FrameLayout holder = new FrameLayout(activity);
        box = field();
        box.setMaxLines(5);
        holder.addView(box);
        row.addView(holder);
        search = field();
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(search);
        column.addView(row);
        activity.setContentView(column);
        shadowOf(Looper.getMainLooper()).idle();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        Settings.COMMENT_LINE_BREAKS.resetToDefault();
        HookStatus.clear();
    }

    @After
    public void restore() {
        CommentLineBreaks.resetForTests();
        Settings.COMMENT_LINE_BREAKS.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
        controller.pause().stop().destroy();
    }

    private EditText field() {
        EditText field = new EditText(activity);
        field.setInputType(STOCK_TYPE);
        field.setImeOptions(STOCK_OPTIONS);
        return field;
    }

    private static boolean showsReturn(EditText field) {
        return (field.getInputType() & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
                && (field.getImeOptions() & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
    }

    /** Off to start, the box keeps Send. */
    @Test
    public void offToStartKeepsSend() {
        assertEquals(Boolean.FALSE, Settings.COMMENT_LINE_BREAKS.defaultValue);
        CommentLineBreaks.focused(activity, box);
        assertEquals(STOCK_TYPE, box.getInputType());
        assertEquals(STOCK_OPTIONS, box.getImeOptions());
    }

    /** On, the box in the comment row shows Return, keeps its own line count, and is counted once. */
    @Test
    public void onTheCommentBoxShowsReturn() {
        Settings.COMMENT_LINE_BREAKS.save(true);
        CommentLineBreaks.focused(activity, box);
        assertTrue(showsReturn(box));
        assertEquals("the other flags stay", STOCK_TYPE, box.getInputType() & ~InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        assertEquals("the action stays for keyboards that show it beside Return",
                EditorInfo.IME_ACTION_SEND, box.getImeOptions() & EditorInfo.IME_MASK_ACTION);
        assertEquals("the box grows as far as Instagram let it", 5, box.getMaxLines());
        CommentLineBreaks.focused(activity, box);
        assertEquals(1, HookStatus.count(FamilyNames.COMMENT_LINE_BREAKS, CommentLineBreaks.COUNT_FIELDS));
    }

    /** A text field outside the comment row stays as Instagram made it. */
    @Test
    public void otherFieldsStay() {
        Settings.COMMENT_LINE_BREAKS.save(true);
        CommentLineBreaks.focused(activity, search);
        assertEquals(STOCK_TYPE, search.getInputType());
        assertEquals(STOCK_OPTIONS, search.getImeOptions());
    }

    /** Turned off again, the box gets Instagram's own type and options back the next time it takes focus. */
    @Test
    public void offAgainGivesSendBack() {
        Settings.COMMENT_LINE_BREAKS.save(true);
        CommentLineBreaks.focused(activity, box);
        Settings.COMMENT_LINE_BREAKS.save(false);
        CommentLineBreaks.focused(activity, box);
        assertEquals(STOCK_TYPE, box.getInputType());
        assertEquals(STOCK_OPTIONS, box.getImeOptions());
        assertEquals(5, box.getMaxLines());
    }

    /** Paused, HushGram leaves the box alone. */
    @Test
    public void pausedKeepsSend() {
        Settings.COMMENT_LINE_BREAKS.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        CommentLineBreaks.focused(activity, box);
        assertFalse(showsReturn(box));
    }

    /** Nothing that isn't a text field, and no field at all, gets anywhere near Instagram. */
    @Test
    public void nothingThrowsIntoInstagram() {
        Settings.COMMENT_LINE_BREAKS.save(true);
        CommentLineBreaks.focused(activity, null);
        CommentLineBreaks.focused(activity, new View(activity));
        assertFalse(showsReturn(search));
    }

    /** Instagram filling in Send for the keyboard is turned to Return, for the focused comment box alone. */
    @Test
    public void theKeyboardInfoGetsReturnForTheCommentBox() {
        Settings.COMMENT_LINE_BREAKS.save(true);
        box.requestFocus();
        CommentLineBreaks.focused(activity, box);
        EditorInfo info = new EditorInfo();
        info.inputType = STOCK_TYPE;
        info.imeOptions = STOCK_OPTIONS;
        info.fieldId = box.getId();
        CommentLineBreaks.editorInfo(info);
        assertTrue((info.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0);
        assertTrue((info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0);
        assertEquals(1, HookStatus.count(FamilyNames.COMMENT_LINE_BREAKS, CommentLineBreaks.COUNT_KEYBOARDS));
    }

    /** Another field's info, the switch off, or no info at all leave the keyboard as Instagram asked. */
    @Test
    public void otherKeyboardInfoStays() {
        Settings.COMMENT_LINE_BREAKS.save(true);
        box.requestFocus();
        CommentLineBreaks.focused(activity, box);
        search.setId(View.generateViewId());
        box.setId(View.generateViewId());
        EditorInfo other = new EditorInfo();
        other.imeOptions = STOCK_OPTIONS;
        other.fieldId = search.getId();
        CommentLineBreaks.editorInfo(other);
        assertEquals(STOCK_OPTIONS, other.imeOptions);
        Settings.COMMENT_LINE_BREAKS.save(false);
        EditorInfo off = new EditorInfo();
        off.imeOptions = STOCK_OPTIONS;
        off.fieldId = box.getId();
        CommentLineBreaks.editorInfo(off);
        assertEquals(STOCK_OPTIONS, off.imeOptions);
        CommentLineBreaks.editorInfo(null);
    }

    /** A resumed activity gets one focus listener, and a pause takes it off. */
    @Test
    public void eachResumedActivityListensOnce() {
        CommentLineBreaks.watch(activity);
        CommentLineBreaks.watch(activity);
        assertTrue(CommentLineBreaks.listeningForTests(activity));
        CommentLineBreaks.unwatch(activity);
        assertFalse(CommentLineBreaks.listeningForTests(activity));
    }
}
