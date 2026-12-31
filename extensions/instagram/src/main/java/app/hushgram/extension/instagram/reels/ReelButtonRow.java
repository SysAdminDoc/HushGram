/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Canvas;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowManager;
import android.view.inspector.WindowInspector;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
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
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Reel buttons in a row (#904): the column of buttons beside a reel shows as a row next to the
 * author's name instead, so it's off the video.
 *
 * <p>Instagram's buttons stay where they are, laid out and mounted as Instagram has them, and only
 * their column stops showing ({@link View#INVISIBLE}, which also keeps touches off it). Each reel
 * page gets one stand-in per button the column shows, in the page itself: it draws its button as
 * the button draws itself, so a like, a count or a press shows the same, and a tap or a hold on it
 * is the button's own. A button another switch takes out of the column gets no stand-in, and a
 * count stays under its button.
 *
 * <p>Before each frame the row is placed again: right-aligned where the column's buttons end, and
 * centered on the name's row (the name, its picture and Follow, not the lines under them), drawn
 * smaller (never under {@link #SMALLEST}) when it would reach the name, and never reaching lower than
 * the name itself, since the lines under the name start right under it, beside its picture on
 * Instagram 458. A row that still doesn't fit goes on its own line just above the author's row. The
 * stand-ins fade with everything between the column and the page, so clear mode and Burn-in guard
 * fade them as they did the column, and one faded out takes no touches. Reading the place each
 * frame keeps the row with the author's row when the tab bar hides or comes back. Off or paused,
 * every column shows again and the stand-ins go. Anything thrown leaves the column as Instagram
 * drew it.
 */
public final class ReelButtonRow {
    /** The reel's button column. */
    static final String COLUMN = "clips_ufi_component";
    /**
     * The author's picture and name at the bottom of a reel. On Instagram 457 it's a column: the name's
     * row on top, then a line under it for each of the audio, who follows them and the post time.
     */
    static final String AUTHOR = "clips_author_info_component";
    /** The author's name and picture in that column, which give the name's row (#955). */
    static final String NAME = "clips_author_username";
    static final String PHOTO = "clips_author_profile_pic";
    /** The Reels viewer's pager, which holds one page per reel. */
    static final String PAGER = "clips_viewer_view_pager";
    static final String HOOK = "reel button row";
    static final String COUNT_ROWS = "reel buttons put in a row";
    /** Room between two buttons and between the row and the name, in dp, before the row is drawn smaller. */
    static final int GAP_DP = 4;
    /** The smallest the row is drawn beside the name. Past this it goes on its own line instead. */
    static final float SMALLEST = 0.6f;
    /** A view right under a button at most this much of its height is that button's count. */
    static final float COUNT_SHORTER = 0.7f;
    /** The most reel viewers, pages in one viewer and buttons in one column looked at. */
    private static final int MAX_VIEWERS = 4;
    private static final int MAX_PAGES = 12;
    static final int MAX_BUTTONS = 12;
    /** How deep a column is searched for its buttons. */
    private static final int MAX_DEPTH = 6;

    private static final ResourceIdCache ids = new ResourceIdCache();
    private static final WeakHashMap<Activity, Session> sessions = new WeakHashMap<>();
    /** Each reel page's row. */
    private static final WeakHashMap<FrameLayout, Row> rows = new WeakHashMap<>();
    /** The columns this hid, so only those show again. */
    private static final WeakHashMap<View, Boolean> hidden = new WeakHashMap<>();
    private static volatile boolean registered;
    private static boolean logged;

    private ReelButtonRow() {
    }

    /** Called as the application starts. Does nothing in a build without Clean up Reels. */
    public static void install(Context context) {
        try {
            if (registered || !(context instanceof Application) || !SettingsStatus.reelDeclutter()) return;
            registered = true;
            ViewWatcher.onResumeAndPause((Application) context, ReelButtonRow::watch, ReelButtonRow::unwatch);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, HOOK + " start", failure);
        }
    }

    /** Whether the buttons go in a row now: the settings read, HushGram not paused, the switch on. */
    static boolean wanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.REEL_BUTTONS_IN_A_ROW.get();
    }

    /** How many dp lower the row sits beside the name, from Lower the button row (#1157). */
    static int lowerBy() {
        Integer lower = Settings.REEL_ROW_LOWER.get();
        return lower == null ? 0 : Math.max(0, Math.min(48, lower));
    }

    /** Starts watching [activity]'s frames. Called as an activity resumes. */
    static void watch(Activity activity) {
        try {
            if (!Utils.settingsReady()) return;
            Session session;
            synchronized (sessions) {
                session = sessions.get(activity);
                if (session == null) {
                    session = new Session();
                    sessions.put(activity, session);
                }
            }
            if (ViewWatcher.joined(activity, session)) return;
            HookStatus.invoked(FamilyNames.REEL_DECLUTTER);
            ViewWatcher.join(activity, session);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, HOOK, failure);
        }
    }

    static void unwatch(Activity activity) {
        try {
            Session session;
            synchronized (sessions) {
                session = sessions.remove(activity);
            }
            if (session != null) ViewWatcher.leave(activity, session);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, HOOK, failure);
        }
    }

    /** Shows every column this hid again and takes the stand-ins away. Answers whether anything changed. */
    static boolean putBack() {
        boolean changed = false;
        for (Row row : new ArrayList<>(rows.values())) {
            if (row != null) changed |= row.clear();
        }
        rows.clear();
        for (View column : new ArrayList<>(hidden.keySet())) {
            if (column != null && column.getVisibility() == View.INVISIBLE) {
                column.setVisibility(View.VISIBLE);
                changed = true;
            }
        }
        hidden.clear();
        return changed;
    }

    /**
     * One look before a frame of [owner]'s window: after a layout or a scroll every reel page is
     * found and its row made or brought up to date, and every frame each row is placed again.
     * Answers whether a row was made or changed its buttons, so the frame is laid out again first.
     */
    static boolean look(Activity owner, boolean laidOut) {
        boolean changed = false;
        if (laidOut) changed = findRows(owner);
        for (Map.Entry<FrameLayout, Row> each : new ArrayList<>(rows.entrySet())) {
            FrameLayout page = each.getKey();
            if (page == null) continue;
            // A row holds its page, so a row kept for a page off the window kept every reel swiped past, and a
            // closed Reels viewer with it (#1065). The row goes, and the next layout that brings the page back makes it again.
            if (!page.isAttachedToWindow()) {
                drop(page);
                continue;
            }
            if (!each.getValue().place()) changed |= drop(page);
        }
        if (!rows.isEmpty()) repositionSharePopup(owner);
        return changed;
    }

    /** Finds the reel pages in [owner]'s window and brings each one's row up to date. */
    private static boolean findRows(Activity owner) {
        int pagerId = id(owner, PAGER);
        int columnId = id(owner, COLUMN);
        int authorId = id(owner, AUTHOR);
        if (pagerId == 0 || columnId == 0 || authorId == 0) {
            if (pagerId == 0) HookStatus.missingViewId(FamilyNames.REEL_DECLUTTER, PAGER);
            if (columnId == 0) HookStatus.missingViewId(FamilyNames.REEL_DECLUTTER, COLUMN);
            if (authorId == 0) HookStatus.missingViewId(FamilyNames.REEL_DECLUTTER, AUTHOR);
            return false;
        }
        // Without these the whole author view stands for the name's row, as before #955.
        int[] name = {id(owner, NAME), id(owner, PHOTO)};
        List<View> pagers = new ArrayList<>();
        shownWithId(owner.getWindow().getDecorView(), pagerId, pagers);
        boolean changed = false;
        for (View pager : pagers) {
            if (!(pager instanceof ViewGroup)) continue;
            ViewGroup pages = pagesOf((ViewGroup) pager);
            int count = Math.min(pages.getChildCount(), MAX_PAGES);
            for (int i = 0; i < count; i++) {
                View child = pages.getChildAt(i);
                if (child instanceof FrameLayout) changed |= update((FrameLayout) child, columnId, authorId, name);
            }
        }
        return changed;
    }

    /** Brings [page]'s row up to date with the buttons its column shows. Answers whether it changed. */
    private static boolean update(FrameLayout page, int columnId, int authorId, int[] name) {
        View column = page.findViewById(columnId);
        View author = page.findViewById(authorId);
        if (column == null || author == null || column == page || column.getVisibility() == View.GONE) return drop(page);
        // The column this hid still counts as showing; one Instagram hid itself takes the row away.
        if (column.getVisibility() == View.INVISIBLE && !hidden.containsKey(column)) return drop(page);
        if (shownIn(column, column, page) > 0.05f && restoreMoreInColumn(column, column)) {
            column.requestLayout();
        }
        List<View> buttons = new ArrayList<>();
        buttonsIn(column, buttons, 0);
        if (buttons.isEmpty()) return drop(page);
        inOrder(buttons, column);
        hidden.put(column, Boolean.TRUE);
        Row row = rows.get(page);
        if (row != null && row.column == column && row.author == author && row.holds(buttons)) return false;
        if (row != null) row.clear();
        row = new Row(page, column, author, buttons, name[0], name[1]);
        rows.put(page, row);
        HookStatus.counted(FamilyNames.REEL_DECLUTTER, COUNT_ROWS);
        if (!logged) {
            logged = true;
            Logger.printDebug(() -> "Reel buttons in a row: " + buttons.size() + " buttons");
        }
        return true;
    }

    /** Takes [page]'s row away and shows its column again. Answers whether anything changed. */
    private static boolean drop(FrameLayout page) {
        Row row = rows.remove(page);
        if (row == null) return false;
        row.clear();
        View column = row.column;
        if (hidden.remove(column) != null && column.getVisibility() == View.INVISIBLE) column.setVisibility(View.VISIBLE);
        return true;
    }

    /**
     * Adds to [found], top to bottom, each button under [view] that shows: a view that takes a tap,
     * with what's inside it, or a hold. Views that show nothing, and anything past {@link #MAX_BUTTONS},
     * are passed over. [view] itself is the column, which this hides while its row is up.
     */
    static void buttonsIn(View view, List<View> found, int depth) {
        if (found.size() >= MAX_BUTTONS || depth > MAX_DEPTH) return;
        if (depth > 0 && view.getVisibility() != View.VISIBLE) return;
        if (depth > 0 && (view.isClickable() || view.isLongClickable())) {
            if (view.getWidth() > 0 && view.getHeight() > 0 && view.getAlpha() > 0f) found.add(view);
            return;
        }
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) buttonsIn(group.getChildAt(i), found, depth + 1);
    }

    /**
     * Keeps the More/Options button (and any faded clickable button or wrapper inside a visible column)
     * from staying {@link View#INVISIBLE} or faded after an idle cycle, so {@link #buttonsIn} does not
     * drop the menu button from the row. {@link View#GONE} views are left untouched so hide switches work.
     */
    static boolean restoreMoreInColumn(View view, View column) {
        boolean restored = false;
        if (view != column) {
            int visibility = view.getVisibility();
            if (visibility == View.GONE) return false;
            boolean isMore = isMoreButton(view);
            boolean faded = view.getAlpha() < 0.99f;
            if (visibility == View.INVISIBLE && (isMore || faded)) {
                view.setVisibility(View.VISIBLE);
                restored = true;
            }
            if (faded && (isMore || view.isClickable() || visibility == View.VISIBLE)) {
                view.setAlpha(1f);
                restored = true;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (restoreMoreInColumn(group.getChildAt(i), column)) restored = true;
            }
        }
        return restored;
    }

    private static boolean isMoreButton(View view) {
        CharSequence description = view.getContentDescription();
        if (description == null) return false;
        String lower = description.toString().toLowerCase(Locale.ROOT);
        return lower.contains("more") || lower.contains("option") || lower.contains("menu");
    }

    /**
     * Moves Instagram's long-press Share quick-send popup ({@code PopupDecorView}) directly above and
     * centered over the row's Share stand-in button instead of floating above the hidden vertical column.
     */
    private static void repositionSharePopup(Activity owner) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        try {
            List<View> roots = WindowInspector.getGlobalWindowViews();
            if (roots == null || roots.size() <= 1) return;
            boolean hasPopup = false;
            for (int i = 0; i < roots.size(); i++) {
                View root = roots.get(i);
                if (root != null && root.isShown() && root.getClass().getName().contains("PopupDecorView")) {
                    hasPopup = true;
                    break;
                }
            }
            if (!hasPopup) return;
            View share = findShareButton(owner);
            if (share == null || !share.isShown()) return;
            float density = owner.getResources().getDisplayMetrics().density;
            int[] location = new int[2];
            share.getLocationInWindow(location);
            int shareTop = location[1];
            int shareCenterX = location[0] + Math.round(share.getWidth() * share.getScaleX() / 2f);
            int screenWidth = owner.getWindow().getDecorView().getWidth();
            WindowManager windowManager = (WindowManager) owner.getSystemService(Context.WINDOW_SERVICE);
            if (windowManager == null) return;
            for (int i = 0; i < roots.size(); i++) {
                View root = roots.get(i);
                if (root == null || !root.isShown() || root.getWidth() <= 0 || root.getHeight() <= 0) continue;
                if (!root.getClass().getName().contains("PopupDecorView")) continue;
                if (!(root.getLayoutParams() instanceof WindowManager.LayoutParams)) continue;
                int popupWidth = root.getWidth();
                int popupHeight = root.getHeight();
                root.getLocationInWindow(location);
                int[] target = sharePopupPosition(
                        location[1], popupWidth, popupHeight, shareTop, shareCenterX, screenWidth, density);
                if (target == null) continue;
                WindowManager.LayoutParams params = (WindowManager.LayoutParams) root.getLayoutParams();
                if (Math.abs(params.x - target[0]) > 2 || Math.abs(params.y - target[1]) > 2) {
                    params.gravity = Gravity.TOP | Gravity.START;
                    params.x = target[0];
                    params.y = target[1];
                    windowManager.updateViewLayout(root, params);
                }
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DECLUTTER, HOOK + " share popup", failure);
        }
    }

    /**
     * Target {@code [x, y]} for a quick-send Share popup sized {@code popupWidth}×{@code popupHeight}
     * currently at {@code popupTop}, anchored {@code 10dp} above {@code shareTop} and centered on
     * {@code shareCenterX}; or {@code null} when the popup does not match the Share quick-send row.
     */
    @Nullable
    static int[] sharePopupPosition(
            int popupTop, int popupWidth, int popupHeight,
            int shareTop, int shareCenterX, int screenWidth, float density) {
        if (popupHeight < 40f * density || popupHeight > 150f * density || popupWidth < 120f * density) return null;
        int gapAbove = shareTop - (popupTop + popupHeight);
        if (gapAbove <= 14f * density || gapAbove >= 280f * density) return null;
        int margin = Math.round(8f * density);
        int targetBottom = shareTop - Math.round(10f * density);
        int newY = Math.max(Math.round(48f * density), targetBottom - popupHeight);
        int newX = Math.max(margin, Math.min(screenWidth - popupWidth - margin, shareCenterX - popupWidth / 2));
        return new int[]{newX, newY};
    }

    @Nullable
    private static View findShareButton(Activity owner) {
        for (Map.Entry<FrameLayout, Row> each : rows.entrySet()) {
            FrameLayout page = each.getKey();
            Row row = each.getValue();
            if (page == null || row == null || !page.isAttachedToWindow() || !page.isShown()) continue;
            if (page.getRootView() != owner.getWindow().getDecorView()) continue;
            for (int i = 0; i < row.buttons.size(); i++) {
                Button button = row.buttons.get(i);
                if (button.getVisibility() != View.VISIBLE || button.getWidth() <= 0 || button.getHeight() <= 0) {
                    continue;
                }
                CharSequence description = button.getContentDescription();
                if (description == null) continue;
                String lower = description.toString().toLowerCase(Locale.ROOT);
                if (lower.contains("share") || lower.contains("send")) return button;
            }
        }
        return null;
    }

    /**
     * Puts [buttons] in the order they show down [column], top to bottom (#954, #955). Going back to a
     * reel, Instagram can hand the column's buttons back in another order than they show in, the bottom
     * one first, and the row came out backwards with each count beside its button rather than under it.
     */
    static void inOrder(List<View> buttons, View column) {
        Map<View, Float> tops = new IdentityHashMap<>();
        for (View button : buttons) {
            float[] at = placeIn(button, column);
            tops.put(button, at == null ? 0f : at[1]);
        }
        // A stable sort, so buttons side by side keep the column's order.
        buttons.sort((a, b) -> Float.compare(tops.get(a), tops.get(b)));
    }

    /**
     * Whether [view] is a button column this hid for its row. Burn-in guard dims it as one that shows,
     * since the stand-ins take their fade from it (#954, #955).
     */
    static boolean hid(View view) {
        return hidden.containsKey(view);
    }

    /** Adds to [found] each view under [root] with [id] that shows, until there are {@link #MAX_VIEWERS}. */
    static void shownWithId(View root, int id, List<View> found) {
        if (found.size() >= MAX_VIEWERS || root.getVisibility() != View.VISIBLE) return;
        if (root.getId() == id) {
            found.add(root);
            return;
        }
        if (!(root instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) shownWithId(group.getChildAt(i), id, found);
    }

    /** The view whose children are the reels' pages: the pager's one child when it holds a list, else the pager. */
    static ViewGroup pagesOf(ViewGroup pager) {
        if (pager.getChildCount() == 1 && pager.getChildAt(0) instanceof ViewGroup) return (ViewGroup) pager.getChildAt(0);
        return pager;
    }

    /**
     * Where [view]'s top left corner is in [page], with each view's own move on the way (a fade
     * that slides, Burn-in guard's shift), or null when [view] isn't in [page] anymore.
     */
    @Nullable
    static float[] placeIn(View view, View page) {
        float x = 0f;
        float y = 0f;
        View at = view;
        while (at != page) {
            x += at.getLeft() + at.getTranslationX();
            y += at.getTop() + at.getTranslationY();
            ViewParent parent = at.getParent();
            if (!(parent instanceof View)) return null;
            at = (View) parent;
            if (at != page) {
                x -= at.getScrollX();
                y -= at.getScrollY();
            }
        }
        return new float[]{x, y};
    }

    /**
     * How much of [view] shows between it and [page]: every view's alpha on the way multiplied, 0
     * when one of them is hidden, [column] aside since this hid it. 0 too when [view] isn't in [page].
     */
    static float shownIn(View view, View column, View page) {
        float alpha = 1f;
        View at = view;
        while (at != page) {
            if (at != column && at.getVisibility() != View.VISIBLE) return 0f;
            alpha *= at.getAlpha();
            ViewParent parent = at.getParent();
            if (!(parent instanceof View)) return 0f;
            at = (View) parent;
        }
        return alpha;
    }

    /**
     * Whether [view], or a view in it, changed since it was last drawn (a like filling the heart, a
     * new count, a press), so its stand-in draws it again. The column doesn't show, so nothing else does.
     */
    static boolean changed(View view, int depth) {
        if (view.isDirty()) return true;
        if (depth >= MAX_DEPTH || !(view instanceof ViewGroup)) return false;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            if (changed(group.getChildAt(i), depth + 1)) return true;
        }
        return false;
    }

    private static int id(Activity activity, String name) {
        return ids.resolve(activity.getResources(), Utils.resourcePackage(activity), name, false);
    }

    /** Tests give a view an id of their own, since a test app has none of Instagram's. */
    @VisibleForTesting
    static void idForTests(Context context, String name, int id) {
        ids.putForTests(Utils.resourcePackage(context), name, id);
    }

    /** The stand-ins on [page], left to right, or an empty list. */
    @VisibleForTesting
    static List<Button> buttonsForTests(FrameLayout page) {
        Row row = rows.get(page);
        return row == null ? new ArrayList<>() : new ArrayList<>(row.buttons);
    }

    /** Hides [column] as a row does, for tests of what follows a hidden column. */
    @VisibleForTesting
    static void hideForTests(View column) {
        hidden.put(column, Boolean.TRUE);
        column.setVisibility(View.INVISIBLE);
    }

    @VisibleForTesting
    static void resetForTests() {
        ids.clear();
        putBack();
        logged = false;
        synchronized (sessions) {
            for (Map.Entry<Activity, Session> each : new ArrayList<>(sessions.entrySet())) {
                if (each.getKey() != null) ViewWatcher.leave(each.getKey(), each.getValue());
            }
            sessions.clear();
        }
    }

    /** One reel page's stand-ins, with the column and the author's row they go by. */
    private static final class Row {
        final FrameLayout page;
        final View column;
        final View author;
        /** The ids of the author's name and picture, or 0 when Instagram has none. */
        final int nameId;
        final int photoId;
        final List<Button> buttons = new ArrayList<>();

        Row(FrameLayout page, View column, View author, List<View> originals, int nameId, int photoId) {
            this.page = page;
            this.column = column;
            this.author = author;
            this.nameId = nameId;
            this.photoId = photoId;
            for (View original : originals) {
                Button button = new Button(page.getContext(), original);
                buttons.add(button);
                page.addView(button, new FrameLayout.LayoutParams(original.getWidth(), original.getHeight(),
                        Gravity.TOP | Gravity.LEFT));
            }
        }

        /** Whether the stand-ins are for exactly [originals], in that order, at their sizes. */
        boolean holds(List<View> originals) {
            if (originals.size() != buttons.size()) return false;
            for (int i = 0; i < originals.size(); i++) {
                View original = originals.get(i);
                Button button = buttons.get(i);
                ViewGroup.LayoutParams params = button.getLayoutParams();
                if (button.original != original || button.getParent() != page) return false;
                if (params.width != original.getWidth() || params.height != original.getHeight()) return false;
            }
            return true;
        }

        boolean clear() {
            boolean changed = false;
            for (Button button : buttons) {
                if (button.getParent() instanceof ViewGroup) {
                    ((ViewGroup) button.getParent()).removeView(button);
                    changed = true;
                }
            }
            buttons.clear();
            return changed;
        }

        /**
         * Places the row for this frame and asks each stand-in to draw its button again. Answers false
         * when the column, the author's row or a button isn't on the page anymore, so the row goes.
         */
        boolean place() {
            float[] block = placeIn(author, page);
            if (block == null || column.getParent() == null || column.getVisibility() == View.GONE) return false;
            if (column.getVisibility() == View.VISIBLE) column.setVisibility(View.INVISIBLE);
            float blockLeft = block[0];
            float blockTop = block[1];
            float blockBottom = block[1] + author.getHeight();
            float[] name = nameRow(block);
            float nameRight = name[2];
            float nameTop = name[1];
            float nameBottom = name[3];
            float textBottom = name[4];
            float textTop = name[5];
            // Follow, or what else shows after the name on its row inside the author's column. Only what's
            // centered on the name's text counts: a line under the name sits beside the picture too, and a
            // piece of one starting past the name's end (the post time's "ago") made the name's row look as
            // wide as that line, so the row went on its own line above the caption (#1161, #955).
            nameRight = after(author, textTop, textBottom, nameRight, 0);
            if (author.getParent() instanceof ViewGroup) {
                // What follows the name on its line (Instagram's Follow and the like) counts as the name.
                ViewGroup line = (ViewGroup) author.getParent();
                for (int i = 0; i < line.getChildCount(); i++) {
                    View next = line.getChildAt(i);
                    if (next == author || next instanceof Button || next.getVisibility() != View.VISIBLE
                            || next.getWidth() <= 0) continue;
                    float[] at = placeIn(next, page);
                    if (at != null && at[0] >= nameRight - 1f && onTheLine(at[1], next.getHeight(), textTop, textBottom)) {
                        nameRight = Math.max(nameRight, at[0] + next.getWidth());
                    }
                }
            }
            float gap = GAP_DP * page.getResources().getDisplayMetrics().density;
            int count = buttons.size();
            float[] tops = new float[count];
            float right = 0f;
            for (int i = 0; i < count; i++) {
                View original = buttons.get(i).original;
                float[] at = placeIn(original, page);
                if (at == null) return false;
                tops[i] = at[1];
                right = Math.max(right, at[0] + original.getWidth());
            }
            // A count sits right under its button in the column, and stays under it in the row. A small
            // button flush under that count is a button of its own. The view count (#936) sits under the
            // comment count, or under the Comment button when that count is hidden, and stays with them.
            int[] slotOf = new int[count];
            float[] slotWide = new float[count];
            float[] slotTall = new float[count];
            int slots = 0;
            View head = null;
            for (int i = 0; i < count; i++) {
                View original = buttons.get(i).original;
                boolean under = head != null
                        && (buttons.get(i - 1).original == head || ReelViewCount.isViewCount(original.getContentDescription()))
                        && original.getHeight() <= head.getHeight() * COUNT_SHORTER
                        && Math.abs(tops[i] - tops[i - 1] - buttons.get(i - 1).original.getHeight()) <= gap;
                if (!under) {
                    head = original;
                    slots++;
                }
                int slot = slots - 1;
                slotOf[i] = slot;
                slotWide[slot] = Math.max(slotWide[slot], original.getWidth());
                slotTall[slot] += original.getHeight();
            }
            float total = gap * (slots - 1);
            float tall = 0f;
            for (int slot = 0; slot < slots; slot++) {
                total += slotWide[slot];
                tall = Math.max(tall, slotTall[slot]);
            }
            if (total <= 0f) return false;
            float scale = Math.min(1f, (right - nameRight - gap) / total);
            boolean beside = scale >= SMALLEST;
            if (!beside) scale = Math.max(0.1f, Math.min(1f, (right - blockLeft) / total));
            float top;
            if (beside) {
                top = (nameTop + nameBottom - tall * scale) / 2f;
                // Lines under the name (the audio, who follows them, the post time) start right under the
                // name: beside its picture on Instagram 458, so a row ending with the picture drew the
                // counts over the time. Only some lines are views, so the row ends where the name does
                // whenever the author's view reaches lower (#955).
                if (blockBottom > textBottom + 1f) top = Math.min(top, textBottom - tall * scale);
                // Lower the button row (#1157): that much lower, under the name, never past the author's block,
                // so it never reaches the caption.
                float lower = lowerBy() * page.getResources().getDisplayMetrics().density;
                if (lower > 0f) top = Math.min(top + lower, Math.max(top, blockBottom - tall * scale));
            } else {
                top = Math.min(nameTop, blockTop) - gap - tall * scale;
            }
            float x = right - total * scale;
            float y = top;
            int slot = -1;
            for (int i = 0; i < count; i++) {
                Button button = buttons.get(i);
                View original = button.original;
                if (slotOf[i] != slot) {
                    if (slot >= 0) x += (slotWide[slot] + gap) * scale;
                    slot = slotOf[i];
                    y = top;
                }
                float left = x + (slotWide[slot] - original.getWidth()) * scale / 2f;
                button.setPivotX(0f);
                button.setPivotY(0f);
                if (button.getScaleX() != scale) {
                    button.setScaleX(scale);
                    button.setScaleY(scale);
                }
                float moveX = left - button.getLeft();
                float moveY = y - button.getTop();
                if (button.getTranslationX() != moveX) button.setTranslationX(moveX);
                if (button.getTranslationY() != moveY) button.setTranslationY(moveY);
                y += original.getHeight() * scale;
                float alpha = shownIn(original, column, page);
                if (button.getAlpha() != alpha) button.setAlpha(alpha);
                int visibility = alpha <= 0.01f ? View.INVISIBLE : View.VISIBLE;
                if (button.getVisibility() != visibility) button.setVisibility(visibility);
                CharSequence description = original.getContentDescription();
                if (!same(description, button.getContentDescription())) button.setContentDescription(description);
                if (visibility == View.VISIBLE && changed(original, 0)) button.invalidate();
            }
            return true;
        }

        /**
         * The author's name's row in the page, as left, top, right and bottom (#955): the name, and the
         * picture beside it. Then the bottom of the name alone, where the lines under it start. The
         * author view is a column with a line under the name for the audio, who follows them and the
         * post time, and those lines made it as wide as the longest one and as tall as all of them, so
         * on those reels the row was centered among the lines or put above them. The whole author view
         * when the name isn't in it or doesn't show. Last, the top of the name alone.
         */
        private float[] nameRow(float[] block) {
            float bottom = block[1] + author.getHeight();
            float[] whole = {block[0], block[1], block[0] + author.getWidth(), bottom, bottom, block[1]};
            View name = shownView(author, nameId);
            float[] at = name == null ? null : placeIn(name, page);
            if (at == null) return whole;
            float[] row = {at[0], at[1], at[0] + name.getWidth(), at[1] + name.getHeight(), at[1] + name.getHeight(), at[1]};
            View photo = shownView(author, photoId);
            float[] pic = photo == null ? null : placeIn(photo, page);
            if (pic != null && pic[1] < row[3] && pic[1] + photo.getHeight() > row[1]) {
                row[0] = Math.min(row[0], pic[0]);
                row[1] = Math.min(row[1], pic[1]);
                row[3] = Math.max(row[3], pic[1] + photo.getHeight());
            }
            return row;
        }

        /** The view with [id] in [author] when it shows there and has a size, else null. */
        @Nullable
        private View shownView(View author, int id) {
            View view = id == 0 ? null : author.findViewById(id);
            if (view == null || view == author || view.getWidth() <= 0 || view.getHeight() <= 0) return null;
            for (View at = view; at != author; at = (View) at.getParent()) {
                if (at.getVisibility() != View.VISIBLE || !(at.getParent() instanceof View)) return null;
            }
            return view;
        }

        /**
         * How far right what follows the name on its row reaches: [right], or the right edge of any
         * view under [view] that starts where the name's row ends and is centered on the name's text,
         * between [top] and [bottom]. The views the name is in, and the lines under it, start further
         * left or lower.
         */
        private float after(View view, float top, float bottom, float right, int depth) {
            if (!(view instanceof ViewGroup) || depth >= MAX_DEPTH) return right;
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View next = group.getChildAt(i);
                if (next instanceof Button || next.getVisibility() != View.VISIBLE || next.getWidth() <= 0) continue;
                float[] at = placeIn(next, page);
                if (at == null) continue;
                if (at[0] >= right - 1f && onTheLine(at[1], next.getHeight(), top, bottom)) {
                    right = Math.max(right, at[0] + next.getWidth());
                } else {
                    right = after(next, top, bottom, right, depth + 1);
                }
            }
            return right;
        }

        /** Whether a view [tall] high starting at [at] is centered on the line between [top] and [bottom]. */
        static boolean onTheLine(float at, float tall, float top, float bottom) {
            float middle = at + tall / 2f;
            return middle >= top && middle <= bottom;
        }

        private static boolean same(@Nullable CharSequence a, @Nullable CharSequence b) {
            return a == null ? b == null : b != null && a.toString().equals(b.toString());
        }
    }

    /**
     * A stand-in for one of the column's buttons: draws the button as the button draws itself, and
     * hands every finger on it to the button, so a tap, a hold and a press are the button's own.
     */
    @SuppressLint("ViewConstructor")
    public static final class Button extends View {
        final View original;

        Button(Context context, View original) {
            super(context);
            this.original = original;
            setContentDescription(original.getContentDescription());
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            // TalkBack's tap and hold arrive as clicks. A finger's go through onTouchEvent.
            setOnClickListener(v -> pass(original::performClick));
            if (original.isLongClickable()) setOnLongClickListener(v -> pass(original::performLongClick));
        }

        private static boolean pass(BooleanSupplier action) {
            try {
                return action.getAsBoolean();
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_DECLUTTER, HOOK + " tap", failure);
                return false;
            }
        }

        /**
         * Hands the whole touch to the button, the lift included (#954). The stand-in is the button's
         * size and is drawn scaled, so a point on it is the same point on the button. A click passed on
         * by hand once left Instagram's hold on Share (its row of friends to send to) waiting for a lift
         * it never heard, so the row stayed on the screen.
         */
        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (original == null) return false;
            MotionEvent own = MotionEvent.obtain(event);
            try {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) letGo(original, getParent());
                return original.dispatchTouchEvent(own);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_DECLUTTER, HOOK + " touch", failure);
                return false;
            } finally {
                own.recycle();
            }
        }

        /**
         * The views between [view] and [page] never hear a touch start, so one that heard an earlier
         * hold ask its parents to keep their hands off would keep that ask and stop passing the next
         * one up to the reels' pager. They let go, top first, as a touch starts.
         */
        private static void letGo(View view, ViewParent page) {
            List<ViewGroup> between = new ArrayList<>();
            for (ViewParent at = view.getParent(); at instanceof ViewGroup && at != page; at = at.getParent()) {
                between.add((ViewGroup) at);
            }
            for (int i = between.size() - 1; i >= 0; i--) between.get(i).requestDisallowInterceptTouchEvent(false);
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            if (original == null || original.getWidth() <= 0 || original.getHeight() <= 0) return;
            try {
                original.draw(canvas);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_DECLUTTER, HOOK + " draw", failure);
            }
        }
    }

    /** One activity's place in the shared frame watcher. */
    private static final class Session implements ViewWatcher.Member {
        @Override
        public boolean wanted() {
            return Utils.settingsReady();
        }

        @Override
        public boolean preDraw(Activity owner, boolean laidOut) {
            try {
                if (!ReelButtonRow.wanted()) return (!rows.isEmpty() || !hidden.isEmpty()) && putBack();
                return look(owner, laidOut);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REEL_DECLUTTER, HOOK, failure);
                putBack();
                return false;
            }
        }

        /** A scroll brings in reel pages only while the switch is on; off, scrolls cost nothing here. */
        @Override
        public boolean followsScrolls() {
            return ReelButtonRow.wanted();
        }
    }
}
