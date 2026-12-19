/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.ViewWatcher;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the Line breaks in comments switch of the Open comments without the keyboard patch
 * (#1189): the comment box's keyboard shows Return instead of Send, so a comment can run over more
 * than one line. Post still sends it. The switch rides on that patch, which changes how the comment
 * keyboard behaves too, since every patch group Morphe Manager shows is full.
 *
 * <p>Instagram's comment field asks the keyboard for a Send key: its input type isn't multi-line
 * and its action is Send, so Return isn't offered. Older builds had a developer switch, Enter as
 * Send, that turned this off; newer ones dropped it. While the switch is on, the field the comment
 * sheet's box row ({@link CommentBox#ROW}) holds is made multi-line as it takes focus, with the
 * flag that tells the keyboard to show Return instead of the action, and the keyboard is asked to
 * read the field again. Android's own TextView then puts a line break in where Return is pressed.
 * The field keeps the number of lines Instagram gave it, so the box grows as it did.
 *
 * <p>Instagram 459's comment field fills in Send again in its own onCreateInputConnection, after
 * anything set on the field, so the patch hands each EditorInfo such an override fills in to
 * {@link #editorInfo} before it goes to the keyboard, and the comment box's gets Return there too.
 *
 * <p>Besides that hook, no Instagram code changes. An activity gets one focus listener while it's resumed, which looks
 * at nothing but the view taking focus. Text fields elsewhere (search, messages, story replies)
 * aren't inside the box's row and stay as they were. With the switch off, a field changed before
 * gets Instagram's own input type and options back the next time it takes focus, so the switch
 * needs no restart. Anything thrown leaves the field as Instagram made it.
 *
 * <p>Not covered: the box a comment sheet drawn with Compose shows ({@link CommentBox#COMPOSE}).
 * Its text field is no Android view, so there is nothing here to change.
 */
public final class CommentLineBreaks {
    static final String HOOK = "comment line breaks";
    static final String COUNT_FIELDS = "comment boxes given Return";
    static final String COUNT_KEYBOARDS = "comment keyboards told to show Return";

    /** How many parents up from the field the box's row may be. */
    static final int ROW_REACH = 12;

    private static final ResourceIdCache ids = new ResourceIdCache();

    /** The listener each resumed activity's window has, while it has one. */
    private static final WeakHashMap<Activity, ViewTreeObserver.OnGlobalFocusChangeListener> listeners = new WeakHashMap<>();

    /** Fields changed, with the input type and options Instagram gave them. */
    private static final Map<TextView, int[]> changed = new WeakHashMap<>();

    /** The comment box field last given Return, for the keyboard hook to recognize. */
    private static volatile WeakReference<TextView> current = new WeakReference<>(null);

    private static volatile boolean registered;

    private CommentLineBreaks() {
    }

    /** Called as the application starts. Does nothing in a build without Open comments without the keyboard. */
    public static void install(Context context) {
        try {
            if (registered || !SettingsStatus.commentKeyboard() || !(context instanceof Application)) return;
            registered = true;
            ViewWatcher.onResumeAndPause((Application) context, CommentLineBreaks::watch, CommentLineBreaks::unwatch);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_KEYBOARD, HOOK + " start", failure);
        }
    }

    /** Whether the switch is on, HushGram isn't paused and the settings are read. */
    static boolean wanted() {
        return wanted(() -> Settings.COMMENT_LINE_BREAKS.get());
    }

    static boolean wanted(BooleanSupplier on) {
        return Utils.settingsReady() && on.getAsBoolean();
    }

    /** Listens for focus in [activity]'s window. Called as an activity resumes. */
    static void watch(Activity activity) {
        try {
            synchronized (listeners) {
                if (listeners.containsKey(activity)) return;
            }
            View decor = activity.getWindow() == null ? null : activity.getWindow().peekDecorView();
            if (decor == null) return;
            ViewTreeObserver.OnGlobalFocusChangeListener listener = (before, now) -> focused(activity, now);
            decor.getViewTreeObserver().addOnGlobalFocusChangeListener(listener);
            synchronized (listeners) {
                listeners.put(activity, listener);
            }
            HookStatus.invoked(FamilyNames.COMMENT_KEYBOARD);
            // A field that already has focus as the activity comes back is looked at now.
            focused(activity, activity.getCurrentFocus());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_KEYBOARD, HOOK, failure);
        }
    }

    static void unwatch(Activity activity) {
        try {
            ViewTreeObserver.OnGlobalFocusChangeListener listener;
            synchronized (listeners) {
                listener = listeners.remove(activity);
            }
            View decor = activity.getWindow() == null ? null : activity.getWindow().peekDecorView();
            if (listener != null && decor != null) decor.getViewTreeObserver().removeOnGlobalFocusChangeListener(listener);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_KEYBOARD, HOOK, failure);
        }
    }

    /** [view] took focus in [activity]'s window. Never throws. */
    static void focused(Activity activity, @Nullable View view) {
        try {
            if (!(view instanceof TextView) || !((TextView) view).onCheckIsTextEditor()) return;
            TextView field = (TextView) view;
            boolean on = wanted();
            if (on) {
                if (!inCommentBox(activity, field)) return;
                current = new WeakReference<>(field);
                if (giveReturn(field)) {
                    HookStatus.counted(FamilyNames.COMMENT_KEYBOARD, COUNT_FIELDS);
                    Logger.printDebug(() -> "Comment line breaks: the comment box shows Return");
                    restartInput(activity, field);
                }
            } else if (giveBack(field)) {
                restartInput(activity, field);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_KEYBOARD, HOOK, failure);
        }
    }

    /**
     * Injected before every onCreateInputConnection in Instagram returns, with the EditorInfo it
     * filled in for the keyboard. Instagram's comment field asks for Send there whatever the field
     * itself says, so for the comment box alone, while the switch is on, the info gets the
     * multi-line type and the flag that shows Return instead. Every other field's info is left as
     * it was. Never throws.
     */
    public static void editorInfo(@Nullable EditorInfo info) {
        try {
            if (info == null) return;
            TextView field = current.get();
            if (field == null || !field.hasFocus()) return;
            // The field's own id, when Instagram's override passes it on as TextView's does.
            if (info.fieldId != View.NO_ID && info.fieldId != 0 && field.getId() != View.NO_ID && info.fieldId != field.getId()) return;
            synchronized (changed) {
                if (!changed.containsKey(field)) return;
            }
            if (!wanted()) return;
            if ((info.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT) {
                info.inputType |= InputType.TYPE_TEXT_FLAG_MULTI_LINE;
            }
            if ((info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0) {
                info.imeOptions |= EditorInfo.IME_FLAG_NO_ENTER_ACTION;
                HookStatus.counted(FamilyNames.COMMENT_KEYBOARD, COUNT_KEYBOARDS);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.COMMENT_KEYBOARD, HOOK, failure);
        }
    }

    /** Whether [field] sits inside the comment sheet's box row, at most {@link #ROW_REACH} parents up. */
    static boolean inCommentBox(Activity activity, View field) {
        int row = ids.resolve(activity.getResources(), Utils.resourcePackage(activity), CommentBox.ROW, false);
        if (row == 0) {
            HookStatus.missingViewId(FamilyNames.COMMENT_KEYBOARD, CommentBox.ROW);
            return false;
        }
        HookStatus.recoveredViewId(FamilyNames.COMMENT_KEYBOARD, CommentBox.ROW);
        ViewParent parent = field.getParent();
        for (int i = 0; i < ROW_REACH && parent instanceof View; i++) {
            if (((View) parent).getId() == row) return true;
            parent = parent.getParent();
        }
        return false;
    }

    /**
     * Makes [field] multi-line with Return in place of its action. False when it was already so,
     * or isn't a plain text field.
     */
    static boolean giveReturn(TextView field) {
        int type = field.getInputType();
        int options = field.getImeOptions();
        if ((type & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false;
        boolean multiLine = (type & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        boolean noAction = (options & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        if (multiLine && noAction) return false;
        synchronized (changed) {
            if (!changed.containsKey(field)) changed.put(field, new int[]{type, options});
        }
        if (!multiLine) {
            // setInputType resets the line count for a field going multi-line, so Instagram's comes back after.
            int maxLines = field.getMaxLines();
            field.setInputType(type | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            if (maxLines > 0 && maxLines != field.getMaxLines()) field.setMaxLines(maxLines);
        }
        if (!noAction) field.setImeOptions(options | EditorInfo.IME_FLAG_NO_ENTER_ACTION);
        return true;
    }

    /** Puts back the input type and options Instagram gave [field]. False when it was never changed. */
    static boolean giveBack(TextView field) {
        int[] before;
        synchronized (changed) {
            before = changed.remove(field);
        }
        if (before == null) return false;
        int maxLines = field.getMaxLines();
        if (field.getInputType() != before[0]) field.setInputType(before[0]);
        if (maxLines > 0 && maxLines != field.getMaxLines()) field.setMaxLines(maxLines);
        if (field.getImeOptions() != before[1]) field.setImeOptions(before[1]);
        return true;
    }

    /** The keyboard may already be reading the field, so it's asked to read it again. */
    private static void restartInput(Activity activity, TextView field) {
        InputMethodManager keyboard = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.restartInput(field);
    }

    /** Tests give the row an id of their own, since a test app has none of Instagram's. */
    static void idForTests(Context context, int id) {
        ids.putForTests(Utils.resourcePackage(context), CommentBox.ROW, id);
    }

    static boolean listeningForTests(Activity activity) {
        synchronized (listeners) {
            return listeners.containsKey(activity);
        }
    }

    static void resetForTests() {
        ids.clear();
        synchronized (listeners) {
            listeners.clear();
        }
        synchronized (changed) {
            changed.clear();
        }
        current = new WeakReference<>(null);
        registered = false;
    }
}
