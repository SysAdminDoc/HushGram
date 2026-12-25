/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.share;

import android.os.Build;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.EditText;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ToIntBiFunction;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Hide group buttons on the share sheet" patch.
 *
 * <p>The share sheet puts a New group button beside its search bar. Depending on a server value it's
 * a button of its own, built from a stub, or an action inside the search box, and either way one
 * method of the sheet reveals it once the sheet is set up. The patch asks {@link #hideGroupButton}
 * first thing in the method that builds the button, so the stub is never built and takes no room,
 * and {@link #hideGroupAction} right after each place the sheet shows the search box's own New
 * group action, which then turns that action off again. Once you pick people, the bar under the
 * sheet can also offer to send to them as a group, and the patch asks {@link #hideGroupSend}
 * before it shows that button. Apart from the group switch, it hands {@link #searchBox} the sheet's
 * search bar once the sheet has found it, for Hide the search bar, and {@link #people} the list of
 * people with the bar, for Hide people until you search. For that switch it also hands
 * {@link #sheetShare} each height the sheet answers its container, so the sheet fits the search bar
 * and the buttons while the people are hidden.
 */
public final class ShareSheet {
    private static volatile boolean logged;

    /** Counted each time the sheet is sent to fit the buttons, and each time it gets its own height back. */
    static final String FITTED = "sheet fitted to the buttons";
    static final String RESTORED = "sheet back to its own height";

    /** The people's keepers of the sheets made so far, newest last, so {@link #sheetShare} finds a sheet's own. */
    private static final List<WeakReference<PeopleUntilSearch>> KEEPERS = new ArrayList<>();

    /**
     * How the sheet's view is read, the sheet sent to its stretched height or to the height it opens
     * at, and the keyboard measured over the sheet: the bridges, or a test's.
     */
    private static volatile Function<Object, View> views = ShareSheet::sheetView;
    private static volatile Consumer<Object> expanders = ShareSheet::expandSheet;
    private static volatile Consumer<Object> settlers = ShareSheet::settleSheet;
    private static volatile ToIntBiFunction<EditText, View> keyboards = ShareSheet::keyboardOver;

    private ShareSheet() {
    }

    /** Answers true while Hide group buttons is on, so the sheet doesn't build its New group button. */
    public static boolean hideGroupButton() {
        return hidden("group button");
    }

    /**
     * Answers true while Hide group buttons is on, right after the sheet shows the search box's New
     * group action, so the patch turns that action off again.
     */
    public static boolean hideGroupAction() {
        return hidden("group action");
    }

    /**
     * Answers true while Hide group buttons is on, so the bar under the sheet puts its send-as-group
     * button away instead of showing it for the people you picked. Send separately stays.
     */
    public static boolean hideGroupSend() {
        return hidden("group send");
    }

    /**
     * Takes the share sheet's search bar away while Hide the search bar is on (#545). The patch calls
     * this once the sheet has found the bar, but a few lines later the sheet shows the bar itself, so
     * the bar also goes again each time the sheet lays it out. Leaves the bar as it is before the
     * settings are ready, with the switch off, or when anything goes wrong. Never throws.
     */
    public static void searchBox(View box) {
        try {
            HookStatus.invoked(FamilyNames.SHARE_SHEET);
            if (box == null || !Utils.settingsReady() || !Settings.HIDE_SHARE_SHEET_SEARCH.get()) return;
            box.setVisibility(View.GONE);
            box.removeOnLayoutChangeListener(KEEP_HIDDEN);
            box.addOnLayoutChangeListener(KEEP_HIDDEN);
            Logger.printDebug(() -> "Share sheet: hid the search bar");
            if (box.getParent() instanceof ViewGroup) {
                ViewGroup row = (ViewGroup) box.getParent();
                row.removeOnLayoutChangeListener(KEEP_ROW_HIDDEN);
                row.addOnLayoutChangeListener(KEEP_ROW_HIDDEN);
                hideEmptyRow(row);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, "search bar", failure);
        }
    }

    /**
     * Hides the search bar again whenever the sheet lays it out while the switch is on. A gone view
     * is never laid out, so this only acts after something showed the bar.
     */
    private static final View.OnLayoutChangeListener KEEP_HIDDEN =
            (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                try {
                    if (view.getVisibility() == View.GONE || !Settings.HIDE_SHARE_SHEET_SEARCH.get()) return;
                    view.setVisibility(View.GONE);
                    Logger.printDebug(() -> "Share sheet: hid the search bar the sheet showed again");
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.SHARE_SHEET, "search bar", failure);
                }
            };

    /** Takes the empty search row away again whenever the sheet lays it out (#685). */
    private static final View.OnLayoutChangeListener KEEP_ROW_HIDDEN =
            (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                try {
                    if (view instanceof ViewGroup) hideEmptyRow((ViewGroup) view);
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.SHARE_SHEET, "search row", failure);
                }
            };

    /**
     * The search bar sits in a row of its own with the New group button and its stub, and the row
     * keeps its height once the bar is gone, which left an empty band across the top of the sheet
     * (#685). With Hide group buttons on too, nothing else is ever built in that row, so the row goes
     * as well. With the group switch off the row stays for the button, which the sheet builds into it
     * later, and a row that still shows anything is left alone.
     */
    private static void hideEmptyRow(ViewGroup row) {
        if (row.getVisibility() == View.GONE || !Settings.HIDE_SHARE_SHEET_SEARCH.get()
                || !Settings.HIDE_SHARE_SHEET_GROUP.get()) return;
        for (int i = 0; i < row.getChildCount(); i++) {
            if (row.getChildAt(i).getVisibility() != View.GONE) return;
        }
        row.setVisibility(View.GONE);
        Logger.printDebug(() -> "Share sheet: hid the empty search row");
    }

    /**
     * Keeps the share sheet's list of people hidden while its search bar is empty, for Hide people
     * until you search (#899), so a tap meant for Copy link under it can't land on someone. The patch
     * calls this once the sheet has found the bar, with the list it found before. Typing shows the
     * list, which is where the search's answers go, and clearing the bar hides it again. With Hide
     * the search bar on too, there's no way to type, so the list stays. Leaves the list as it is
     * before the settings are ready, with the switch off, without a text field in the bar, or when
     * anything goes wrong. Never throws.
     */
    public static void people(View list, View searchBar) {
        try {
            HookStatus.invoked(FamilyNames.SHARE_SHEET);
            if (list == null || !Utils.settingsReady() || !Settings.HIDE_SHARE_SHEET_PEOPLE.get()) return;
            EditText field = textField(searchBar);
            if (field == null) return;
            PeopleUntilSearch keeper = new PeopleUntilSearch(list, field);
            synchronized (KEEPERS) {
                KEEPERS.removeIf(kept -> kept.get() == null);
                KEEPERS.add(new WeakReference<>(keeper));
            }
            field.addTextChangedListener(keeper);
            list.addOnLayoutChangeListener(keeper);
            if (keeper.body != null) {
                keeper.body.addOnLayoutChangeListener(keeper);
                keeper.body.addOnAttachStateChangeListener(keeper);
                if (keeper.body.isAttachedToWindow()) keeper.body.getViewTreeObserver().addOnPreDrawListener(keeper);
            }
            keeper.settle();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, "people", failure);
        }
    }

    /** The first text field in {@code view} or under it, depth first, or null when there's none. */
    private static EditText textField(View view) {
        if (view instanceof EditText) return (EditText) view;
        if (!(view instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            EditText found = textField(group.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    /**
     * Answers the share of its container's height the share sheet gives [share] for, or the share it
     * fits in while Hide people until you search has the people hidden (#1074). The sheet's container
     * asks the sheet for each height it may take as a share of the sheet's view, and the patch hands
     * each answer here with the sheet. With the people hidden, the search bar empty and the frame
     * they leave showing nothing, the sheet needs only its top down to the bottom of the buttons
     * {@link PeopleUntilSearch} drew up under the search bar, plus whatever the keyboard covers at
     * the sheet's bottom while it's open, so each height of the sheet's is that share. Instagram's own
     * answer otherwise (and its zero, for no height at all), and for a sheet whose people this never
     * hid, so comments, likes and the other sheets keep theirs. Never throws.
     */
    public static float sheetShare(Object sheet, float share) {
        try {
            HookStatus.invoked(FamilyNames.SHARE_SHEET);
            if (sheet == null || !Utils.settingsReady() || !Settings.HIDE_SHARE_SHEET_PEOPLE.get()) return share;
            View root = views.apply(sheet);
            if (root == null || root.getHeight() <= 0) return share;
            PeopleUntilSearch keeper = keeperIn(root);
            if (keeper == null) return share;
            keeper.asked(sheet, root);
            int needs = keeper.needs(root);
            return needs > 0 && share > 0 ? Math.min(1f, (float) needs / root.getHeight()) : share;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, "sheet height", failure);
            return share;
        }
    }

    /** The newest keeper whose list sits in [root], or null. */
    @Nullable
    private static PeopleUntilSearch keeperIn(View root) {
        synchronized (KEEPERS) {
            for (int i = KEEPERS.size() - 1; i >= 0; i--) {
                PeopleUntilSearch keeper = KEEPERS.get(i).get();
                if (keeper != null && topIn(keeper.list, root) >= 0) return keeper;
            }
        }
        return null;
    }

    /** How far [view]'s top sits below [root]'s, by their layouts, or -1 when [root] doesn't hold it. */
    static int topIn(View view, View root) {
        int top = 0;
        View at = view;
        while (at != root) {
            top += at.getTop();
            ViewParent parent = at.getParent();
            if (!(parent instanceof View)) return -1;
            at = (View) parent;
        }
        return top;
    }

    /** Whether the keyboard is open for [field]: it has the focus and, from Android 11, the window shows the keyboard. */
    private static boolean keyboardUp(EditText field) {
        if (!field.hasFocus()) return false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return true;
        WindowInsets insets = field.getRootWindowInsets();
        return insets == null || insets.isVisible(WindowInsets.Type.ime());
    }

    /**
     * How many px at the bottom of [root], where it's laid out, the keyboard covers while it's open for
     * [field]: 0 with it closed, and -1 when it's open but how far up it reaches can't be read (before
     * Android 11, where Instagram's window doesn't make room for the keyboard). Read from the
     * keyboard's share of the window from Android 11.
     */
    private static int keyboardOver(EditText field, View root) {
        if (!keyboardUp(field)) return 0;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return -1;
        View window = root.getRootView();
        WindowInsets insets = window.getRootWindowInsets();
        if (insets == null) return -1;
        return covered(root, window.getHeight() - insets.getInsets(WindowInsets.Type.ime()).bottom);
    }

    /**
     * How many px at the bottom of [root] sit below [top], a height in [root]'s window: from where
     * [root] is laid out, so not counting how far the sheet slid it down. 0 when none do.
     */
    static int covered(View root, int top) {
        int[] at = new int[2];
        root.getLocationInWindow(at);
        int bottom = at[1] - Math.round(root.getTranslationY()) + root.getHeight();
        return Math.max(0, bottom - top);
    }

    /** The share sheet's view, whose height its container shares out. The patch writes it. */
    public static View sheetView(Object sheet) {
        return null;
    }

    /** Sends the share sheet to the height it stretches to, as its search bar does when it takes focus. The patch writes it. */
    public static void expandSheet(Object sheet) {
    }

    /**
     * Sends the share sheet to the height it opens at, as a tap on its top does while it's stretched.
     * There a light drag down springs back and the sheet closes only below half its height, where a
     * stretched sheet closes from any drag that leaves it short of its stretched height. The patch
     * writes it.
     */
    public static void settleSheet(Object sheet) {
    }

    /**
     * Reads the sheet's view with [views], sends it to its stretched height with [expanders] and to
     * the height it opens at with [settlers], and measures the keyboard with [keyboards], for tests.
     */
    static void sheetWith(Function<Object, View> views, Consumer<Object> expanders, Consumer<Object> settlers,
                          ToIntBiFunction<EditText, View> keyboards) {
        ShareSheet.views = views;
        ShareSheet.expanders = expanders;
        ShareSheet.settlers = settlers;
        ShareSheet.keyboards = keyboards;
    }

    /** Puts the bridges back after {@link #sheetWith}. */
    static void sheetWithBridges() {
        sheetWith(ShareSheet::sheetView, ShareSheet::expandSheet, ShareSheet::settleSheet, ShareSheet::keyboardOver);
    }

    /**
     * Hides the list while the field is empty and shows it again once there's text. The sheet shows
     * the list itself as it loads, so the list also goes again each time it's laid out with the field
     * empty. A list the sheet hid on its own is never shown by this. With Keep people after a search
     * on (#1074), the first search on this sheet shows the list for good: Instagram clears the field
     * when you tick someone, and hiding the list then took the person you'd just ticked with it.
     *
     * <p>The list fills a frame the sheet stretches from the search bar down to the buttons pinned to
     * its bottom (Copy link and the rest, and Send once someone's ticked), and the frame keeps that
     * room with the list gone, which left an empty band above the buttons (#1074). So while this has
     * the list hidden and the frame shows nothing else (the sheet's loading shimmer, its no-one-found
     * note), the buttons are drawn up to where the frame starts, again at each layout of the sheet's
     * body, and put back once the list shows. Taps follow them there.
     *
     * <p>On 458 that never happened. The frame also holds the loading shimmer's wrapper, which stays
     * visible with the shimmer gone, so a child that's visible but holds nothing visible and draws no
     * background of its own now counts as showing nothing. And the sheet moves the buttons itself as
     * it slides, to keep them on the screen, which put them back over the band. So while the buttons
     * are up this draws them up again before each frame Instagram moved them in, and putting them back
     * leaves them where Instagram last put them, not at 0.
     *
     * <p>With the buttons up, the sheet still kept its height, black from the buttons to the bottom of
     * the screen. So once the sheet's container has asked {@link #sheetShare} about this sheet, which
     * tells this the sheet and its view, each change in what the sheet needs sends it on: to the height
     * it opens at while the buttons are up, which {@link #sheetShare} makes the height of the search
     * bar and the buttons, and to the height it stretches to, its own, once a search shows the people.
     * Not to its stretched height while it's fitted: there Instagram closed the short sheet on a light
     * drag down, where at the height it opens at a light drag springs back and only a drag below half
     * its height, or a quick swipe down, closes it.
     *
     * <p>With the keyboard open and the search empty, the sheet kept its own height too, empty down
     * to the keyboard, so the keyboard counts in what the sheet needs: what it covers at the sheet's
     * bottom comes on top of the search bar and the buttons, which then sit just above it. Where how
     * far up the keyboard reaches can't be read, the sheet keeps its own height while it's open.
     *
     * <p>The sheet makes room for the keyboard itself, as bottom padding on the buttons, so the
     * buttons' height already holds the keyboard. Counting the keyboard on top of that again asked
     * for more than the whole sheet, which kept it a full height empty panel on the S22. Only what
     * the keyboard covers past the buttons' own bottom padding counts now.
     */
    private static final class PeopleUntilSearch implements TextWatcher, View.OnLayoutChangeListener,
            ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private final View list;
        private final EditText field;
        /** The frame holding the list, and the sheet's body holding the frame and the buttons, or null. */
        @Nullable private final ViewGroup frame;
        @Nullable final ViewGroup body;
        private boolean hid;
        private boolean searched;
        /** The buttons this drew up, or null while it has none up. */
        @Nullable private View lifted;
        /** Where this drew [lifted] to, and where Instagram had last put them. */
        private float mine;
        private float stock;
        /** The sheet and its view once its container has asked about them, or null. */
        @Nullable private WeakReference<Object> sheet;
        @Nullable private WeakReference<View> root;
        /** The height in px the sheet was last sent to fit, or 0 while it keeps its own. */
        private int told;

        PeopleUntilSearch(View list, EditText field) {
            this.list = list;
            this.field = field;
            frame = list.getParent() instanceof ViewGroup ? (ViewGroup) list.getParent() : null;
            body = frame != null && frame.getParent() instanceof ViewGroup ? (ViewGroup) frame.getParent() : null;
        }

        void settle() {
            boolean empty = TextUtils.getTrimmedLength(field.getText()) == 0;
            searched |= !empty;
            boolean hide = Settings.HIDE_SHARE_SHEET_PEOPLE.get() && !Settings.HIDE_SHARE_SHEET_SEARCH.get() && empty
                    && !(searched && Settings.SHARE_SHEET_PEOPLE_AFTER_SEARCH.get());
            if (hide && list.getVisibility() == View.VISIBLE) {
                list.setVisibility(View.GONE);
                hid = true;
                Logger.printDebug(() -> "Share sheet: hid the people until a search");
            } else if (!hide && hid) {
                hid = false;
                if (list.getVisibility() == View.GONE) list.setVisibility(View.VISIBLE);
            }
            lift();
        }

        /** Draws the buttons up into the hidden list's room, or puts them back, as {@link PeopleUntilSearch} says. */
        private void lift() {
            View buttons = hid && frame != null && body != null && showsNothing(frame) ? buttons(frame, body) : null;
            float up = buttons == null ? 0 : -Math.max(0, buttons.getTop() - frame.getTop());
            if (lifted != null && (lifted != buttons || up == 0)) {
                // Back where Instagram last put them, unless it has moved them since.
                if (lifted.getTranslationY() == mine) lifted.setTranslationY(stock);
                lifted = null;
            }
            if (buttons != null && up != 0) {
                if (lifted == null || buttons.getTranslationY() != mine) stock = buttons.getTranslationY();
                lifted = buttons;
                mine = up;
                if (buttons.getTranslationY() != up) buttons.setTranslationY(up);
            }
            fit();
        }

        /** Remembers [sheet] and its view [root], which its container just asked about, and fits the sheet. */
        void asked(Object sheet, View root) {
            if (this.sheet == null || this.sheet.get() != sheet) this.sheet = new WeakReference<>(sheet);
            if (this.root == null || this.root.get() != root) this.root = new WeakReference<>(root);
            fit();
        }

        /**
         * The height in px the sheet needs while the people are hidden: from the top of [root] down to
         * the bottom of the buttons drawn up to the frame's top, the buttons' own bottom padding being
         * the margin Instagram leaves under them, plus what the keyboard covers at [root]'s bottom
         * while it's open past that padding, which the sheet grows to make room for the keyboard. 0
         * while the people show, the frame shows something, or the keyboard is open and how far up
         * it reaches can't be read.
         */
        int needs(View root) {
            if (!hid || frame == null || body == null || !showsNothing(frame)) return 0;
            int keyboard = keyboards.applyAsInt(field, root);
            View buttons = buttons(frame, body);
            int top = topIn(frame, root);
            if (keyboard < 0 || buttons == null || top < 0) return 0;
            return top + buttons.getHeight() + Math.max(0, keyboard - buttons.getPaddingBottom());
        }

        /**
         * Sends the sheet on when what it needs changed since it was last sent: to the height it opens
         * at to fit the buttons, or to the height it stretches to for its own. Only once its container
         * has asked about it, so a sheet shown some other way is left alone. Sent after this frame,
         * outside the layout or the text change that found it.
         */
        private void fit() {
            Object sheet = this.sheet == null ? null : this.sheet.get();
            View root = this.root == null ? null : this.root.get();
            if (sheet == null || root == null) return;
            int needs = needs(root);
            if (needs == told) return;
            told = needs;
            HookStatus.counted(FamilyNames.SHARE_SHEET, needs > 0 ? FITTED : RESTORED);
            int keyboard = needs > 0 ? keyboards.applyAsInt(field, root) : 0;
            View buttons = needs > 0 && keyboard > 0 ? buttons(frame, body) : null;
            int room = buttons == null ? 0 : buttons.getPaddingBottom();
            Logger.printDebug(() -> needs > 0
                    ? "Share sheet: fitted the sheet to the search bar and the buttons, " + needs + " px of " + root.getHeight()
                            + (keyboard > 0 ? ", the keyboard over its bottom " + keyboard + " px, " + room
                                    + " px of them the room the buttons keep under them" : "")
                    : "Share sheet: gave the sheet its own height back");
            Consumer<Object> sender = needs > 0 ? settlers : expanders;
            root.post(() -> {
                try {
                    sender.accept(sheet);
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.SHARE_SHEET, "sheet height", failure);
                }
            });
        }

        /** Whether nothing in [frame] shows: the list is hidden and nothing else of the sheet's in it draws. */
        private static boolean showsNothing(ViewGroup frame) {
            for (int i = 0; i < frame.getChildCount(); i++) {
                if (shows(frame.getChildAt(i))) return false;
            }
            return true;
        }

        /** Whether [view] draws something: it's visible and a plain view, or a group with a background or a child that shows. */
        private static boolean shows(View view) {
            if (view.getVisibility() != View.VISIBLE) return false;
            if (!(view instanceof ViewGroup) || view.getBackground() != null) return true;
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (shows(group.getChildAt(i))) return true;
            }
            return false;
        }

        /** The visible view of [body] nearest under [frame], the row of buttons the frame reaches down to, or null. */
        @Nullable
        private static View buttons(ViewGroup frame, ViewGroup body) {
            View nearest = null;
            for (int i = 0; i < body.getChildCount(); i++) {
                View child = body.getChildAt(i);
                if (child == frame || child.getVisibility() != View.VISIBLE || child.getTop() < frame.getBottom()) continue;
                if (nearest == null || child.getTop() < nearest.getTop()) nearest = child;
            }
            return nearest;
        }

        @Override
        public void beforeTextChanged(CharSequence text, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence text, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable text) {
            try {
                settle();
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.SHARE_SHEET, "people", failure);
            }
        }

        @Override
        public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                   int oldLeft, int oldTop, int oldRight, int oldBottom) {
            try {
                if (list.getVisibility() == View.VISIBLE) settle();
                else lift();
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.SHARE_SHEET, "people", failure);
            }
        }

        /**
         * Draws the buttons up again when Instagram moved them since the last frame, as the sheet
         * slides, and fits the sheet again once the keyboard opens, closes or changes its height.
         */
        @Override
        public boolean onPreDraw() {
            try {
                if (lifted != null || told != 0) lift();
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.SHARE_SHEET, "people", failure);
            }
            return true;
        }

        @Override
        public void onViewAttachedToWindow(View view) {
            view.getViewTreeObserver().addOnPreDrawListener(this);
        }

        /** The window's observer outlives the sheet, so this leaves it with the sheet. */
        @Override
        public void onViewDetachedFromWindow(View view) {
            view.getViewTreeObserver().removeOnPreDrawListener(this);
        }
    }

    /**
     * True while Hide group buttons is on, and false before the settings are ready or when anything goes
     * wrong, so the button stays. Never throws, and never waits for the settings.
     */
    private static boolean hidden(String where) {
        try {
            HookStatus.invoked(FamilyNames.SHARE_SHEET);
            if (!Utils.settingsReady() || !Settings.HIDE_SHARE_SHEET_GROUP.get()) return false;
            if (!logged) {
                logged = true;
                Logger.printDebug(() -> "Share sheet: left out the group buttons");
            }
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHARE_SHEET, where, failure);
            return false;
        }
    }
}
