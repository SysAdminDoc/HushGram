/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for the Hide the Reels tab patch's Tab bar switch that puts Instagram's logo in the middle
 * of Home's header.
 *
 * <p>Instagram's newer header does this itself: it gives the header's two rows of buttons the same
 * width, so the title view between them sits in the middle, and centers the logo and the feed's
 * name inside the title view. The server flags that turn that header on also change the tab bar and
 * the profile, so the patch leaves them alone, and {@link #center} does the same two things once the
 * header has drawn (GhostHeaderButton queues it behind each draw, after HushGram's own header
 * buttons go in):
 *
 * <ul>
 *   <li>the views the title switches between (the logo, the feed's name, and the views it keeps
 *       them in) are centered across it, keeping their vertical gravity. A name not shown yet still
 *       waits in a ViewStub, whose layout params the name takes over when it shows, so it's centered
 *       too;</li>
 *   <li>each row of buttons gets a minimum width so the space from the header's edge to the title
 *       view is the same on both sides, whatever buttons are hidden or added. Where the rows sit
 *       different distances from the header's edges, the nearer one gets that much more.</li>
 * </ul>
 *
 * <p>The widths come from the buttons as the header last measured them, so they're worked out each
 * time the header lays out, which also covers buttons that change between draws. They're only set
 * when they differ, so a layout never asks for another one that changes nothing.
 *
 * <p>Logo and titles at the start (#310) does the opposite for accounts whose header centers the
 * logo itself: the views the title switches between go to its start, keeping their vertical
 * gravity, and both rows' minimum widths are cleared, so the title view begins right after the
 * start row's buttons. It wins over the centering switch. A start row left with no buttons, as
 * hiding Create leaves it, keeps the room the end row's last button has from the header's other
 * edge, so the logo doesn't sit against the screen's edge (#407).
 *
 * <p>Header buttons side (#912) gathers the buttons on one side of a centered logo: the row on the
 * other side slides over, as one piece, until its buttons sit right beside the other row's, so the
 * logo stays in the middle and every button keeps its own size and touch area. The slid row is
 * lifted a pixel so it's drawn, and touched, over the title view it now crosses.
 *
 * <p>With both switches off, HushGram paused or the settings not read yet, the header is left as it
 * is. What an earlier draw changed goes back at the next draw, and only what HushGram set and nothing
 * has changed since. Anything thrown leaves the header as it is.
 */
public final class HomeLogo {
    /** What's counted each time the logo is centered after a draw. */
    static final String CENTERED = "Home header logo centered";

    /** What's counted each time the logo is put at the start after a draw. */
    static final String AT_START = "Home header logo at the start";

    /** What's counted each time the buttons are gathered on one side of the centered logo (#912). */
    static final String ONE_SIDE = "Home header buttons on one side";

    /** What's counted when the header's rows or title view can't be read. */
    static final String NOT_FOUND = "Home header logo not centered, no rows or title view";

    /** Where the logo goes: left as Instagram drew it, in the middle, or at the start. */
    static final int AS_IS = 0;
    static final int MIDDLE = 1;
    static final int START = 2;

    /** A minimum width HushGram hasn't set. */
    private static final int NONE = -1;

    /** The headers centered so far, with what was changed on each. Main thread only. */
    private static final Map<View, Changes> CHANGED = new WeakHashMap<>();

    /** The title view's class and its LinearLayout fields, looked up once. */
    private static volatile Class<?> heldIn;
    private static volatile Field[] held;

    private static volatile boolean logged;
    private static volatile boolean loggedSide;

    private HomeLogo() {
    }

    /** Whether the logo goes in the middle now: the switch on, HushGram not paused, the settings read. */
    static boolean wanted() {
        return placement() == MIDDLE;
    }

    /**
     * Where the logo goes now: {@link #AS_IS} with HushGram paused or the settings not read,
     * {@link #START} with Logo and titles at the start on, {@link #MIDDLE} with only the centering
     * switch on.
     */
    static int placement() {
        if (!Utils.settingsReady() || HushgramPause.isPaused()) return AS_IS;
        if (Settings.TITLES_AT_START.get()) return START;
        return Settings.CENTER_HOME_LOGO.get() ? MIDDLE : AS_IS;
    }

    /**
     * Called on the main thread once Home's header has drawn from its state and HushGram's own header
     * buttons are in. Centers the logo or puts it at the start, as {@link #placement} says, and
     * otherwise puts back what an earlier call changed. Never throws.
     */
    public static void center(View header) {
        try {
            if (header == null) return;
            Changes changes = CHANGED.get(header);
            int placement = placement();
            if (placement == AS_IS) {
                if (changes != null) undo(header, changes);
                return;
            }
            LinearLayout start = HomeHeader.startRowOf(header);
            LinearLayout end = HomeHeader.endRowOf(header);
            ViewGroup title = HomeHeader.titleOf(header);
            if (start == null || end == null || title == null) {
                HookStatus.counted(FamilyNames.REELS_TAB, NOT_FOUND);
                return;
            }
            if (changes == null) {
                changes = new Changes(start.getMinimumWidth(), end.getMinimumWidth());
                CHANGED.put(header, changes);
                header.addOnLayoutChangeListener(changes);
            }
            placeTitle(title, changes, placement);
            if (placement == START) {
                changes.startSet = widen(start, startInset(header, start, end));
                changes.endSet = widen(end, 0);
                // The side choice is only for a centered logo.
                gather(header, start, end, changes);
            }
            // The buttons the header just put in haven't been measured yet, so the rows are evened
            // out by the layout check once the layout this asks for has measured them.
            header.requestLayout();
            HookStatus.counted(FamilyNames.REELS_TAB, placement == START ? AT_START : CENTERED);
            if (!logged) {
                logged = true;
                Logger.printDebug(() -> placement == START
                        ? "Home header: Instagram's logo is at the start"
                        : "Home header: Instagram's logo is in the middle");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REELS_TAB, "home header logo", failure);
        }
    }

    /**
     * Called as Instagram's title view pads the start of the views holding its logo by [room], what
     * the logo's chevron takes, which keeps a logo in the middle there once the chevron shows. Answers
     * 0 with the logo at the start, so that padding goes back to the views' end padding and the logo
     * stays where the start row ends (#602), and [room] otherwise. Never throws.
     */
    public static int chevronRoom(int room) {
        try {
            return placement() == START ? 0 : room;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REELS_TAB, "home header chevron", failure);
            return room;
        }
    }

    /** Centers each view [title] switches between across it, as {@link #placeTitle} does. */
    static void centerTitle(ViewGroup title, Changes changes) throws IllegalAccessException {
        placeTitle(title, changes, MIDDLE);
    }

    /**
     * Centers each view [title] switches between, and each LinearLayout it keeps in a field, across
     * [title], or puts it at [title]'s start, where its layout params are a FrameLayout's. Notes the
     * gravity it had before HushGram changed it, so a switch from one placement to the other still
     * puts back Instagram's.
     */
    static void placeTitle(ViewGroup title, Changes changes, int placement) throws IllegalAccessException {
        List<View> views = new ArrayList<>();
        for (int i = 0; i < title.getChildCount(); i++) views.add(title.getChildAt(i));
        views.addAll(heldBy(title));
        boolean moved = false;
        for (View view : views) {
            if (!(view.getLayoutParams() instanceof FrameLayout.LayoutParams)) continue;
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) view.getLayoutParams();
            int[] noted = changes.gravities.get(params);
            int original = noted != null && params.gravity == noted[1] ? noted[0] : params.gravity;
            int wanted = placement == START ? started(original) : centered(original);
            changes.gravities.put(params, new int[] {original, wanted});
            if (params.gravity != wanted) {
                params.gravity = wanted;
                moved = true;
            }
        }
        if (moved) title.requestLayout();
    }

    /** [gravity] centered across: its vertical part kept, its horizontal part centered. */
    static int centered(int gravity) {
        int vertical = gravity == FrameLayout.LayoutParams.UNSPECIFIED_GRAVITY ? 0 : gravity & Gravity.VERTICAL_GRAVITY_MASK;
        return vertical | Gravity.CENTER_HORIZONTAL;
    }

    /** [gravity] at the start: its vertical part kept, its horizontal part the start. */
    static int started(int gravity) {
        int vertical = gravity == FrameLayout.LayoutParams.UNSPECIFIED_GRAVITY ? 0 : gravity & Gravity.VERTICAL_GRAVITY_MASK;
        return vertical | Gravity.START;
    }

    /** The LinearLayouts [title] keeps in its own fields: on Instagram, the logo's and the feed name's. */
    private static List<View> heldBy(ViewGroup title) throws IllegalAccessException {
        Class<?> type = title.getClass();
        Field[] fields = held;
        if (fields == null || heldIn != type) {
            List<Field> found = new ArrayList<>();
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || !LinearLayout.class.isAssignableFrom(field.getType())) continue;
                field.setAccessible(true);
                found.add(field);
            }
            fields = found.toArray(new Field[0]);
            held = fields;
            heldIn = type;
        }
        List<View> views = new ArrayList<>(fields.length);
        for (Field field : fields) {
            Object view = field.get(title);
            if (view instanceof View) views.add((View) view);
        }
        return views;
    }

    /** Which side the buttons go on now (#912): both unless the logo is in the middle and a side is picked. */
    static HomeButtonsSide side() {
        if (placement() != MIDDLE) return HomeButtonsSide.BOTH_SIDES;
        HomeButtonsSide side = Settings.HOME_HEADER_BUTTONS_SIDE.get();
        return side == null ? HomeButtonsSide.BOTH_SIDES : side;
    }

    /**
     * How far to slide [start] and [end] across the header, in pixels to the right, to put every button on
     * [side] (#912). The row on the other side slides until its buttons meet the near edge of this side's
     * buttons. With no buttons on this side, it slides to as far from this side's edge as it sat from its own.
     * Worked out from where the rows were laid out, so it's the same each time.
     */
    static float[] sideShifts(View header, LinearLayout start, LinearLayout end, HomeButtonsSide side) {
        float[] none = {0f, 0f};
        if (side == null || side == HomeButtonsSide.BOTH_SIDES) return none;
        int startLeft = leftIn(start, header);
        int endLeft = leftIn(end, header);
        if (startLeft == NONE || endLeft == NONE) return none;
        boolean startOnLeft = startLeft <= endLeft;
        LinearLayout leftRow = startOnLeft ? start : end;
        LinearLayout rightRow = startOnLeft ? end : start;
        int[] left = buttonsSpan(leftRow, startOnLeft ? startLeft : endLeft);
        int[] right = buttonsSpan(rightRow, startOnLeft ? endLeft : startLeft);
        int width = header.getWidth();
        float shift;
        boolean movesLeftRow = side == HomeButtonsSide.RIGHT;
        if (movesLeftRow) {
            if (left == null) return none;
            int to = right != null ? right[0] : width - left[0];
            shift = to - left[1];
        } else {
            if (right == null) return none;
            int to = left != null ? left[1] : width - right[1];
            shift = to - right[0];
        }
        boolean startMoves = movesLeftRow == startOnLeft;
        return startMoves ? new float[] {shift, 0f} : new float[] {0f, shift};
    }

    /**
     * Where [row]'s buttons that show start and end across the header, [rowLeft] being the row's own left edge
     * there, or null with none showing.
     */
    @Nullable
    private static int[] buttonsSpan(LinearLayout row, int rowLeft) {
        int from = Integer.MAX_VALUE;
        int to = Integer.MIN_VALUE;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE || child.getWidth() == 0) continue;
            from = Math.min(from, rowLeft + child.getLeft());
            to = Math.max(to, rowLeft + child.getRight());
        }
        return from > to ? null : new int[] {from, to};
    }

    /**
     * Slides the rows to put the buttons on the side picked (#912), or back where they were with both sides
     * picked or the logo not centered. Called as the header lays out.
     */
    static void gather(View header, LinearLayout start, LinearLayout end, Changes changes) {
        HomeButtonsSide side = side();
        float[] shifts = sideShifts(header, start, end, side);
        float lift = Math.max(1f, header.getResources().getDisplayMetrics().density / 2f);
        changes.startMoved = move(start, shifts[0], changes.startMoved, lift);
        changes.endMoved = move(end, shifts[1], changes.endMoved, lift);
        if (shifts[0] != 0f || shifts[1] != 0f) {
            HookStatus.counted(FamilyNames.REELS_TAB, ONE_SIDE);
            if (!loggedSide) {
                loggedSide = true;
                Logger.printDebug(() -> "Home header: buttons gathered on the " + (side == HomeButtonsSide.LEFT ? "left" : "right"));
            }
        }
    }

    /**
     * Slides [row] [shift] pixels from where it was before HushGram moved it, lifted by [lift] while it's
     * moved, and answers what was changed, or null when it was never moved.
     */
    @Nullable
    private static Moved move(View row, float shift, @Nullable Moved moved, float lift) {
        if (moved == null) {
            if (shift == 0f) return null;
            moved = new Moved(row.getTranslationX(), row.getTranslationZ());
        }
        float x = moved.originalX + shift;
        float z = shift == 0f ? moved.originalZ : Math.max(moved.originalZ, lift);
        if (row.getTranslationX() != x) row.setTranslationX(x);
        if (row.getTranslationZ() != z) row.setTranslationZ(z);
        moved.setX = x;
        moved.setZ = z;
        return moved;
    }

    /** Puts [row] back where it was before HushGram slid it, while it still sits where HushGram put it. */
    private static void putBack(@Nullable View row, @Nullable Moved moved) {
        if (row == null || moved == null) return;
        if (row.getTranslationX() == moved.setX) row.setTranslationX(moved.originalX);
        if (row.getTranslationZ() == moved.setZ) row.setTranslationZ(moved.originalZ);
    }

    /** Where a row slid for the side choice was, and where HushGram put it. Holds no view. */
    static final class Moved {
        final float originalX;
        final float originalZ;
        float setX;
        float setZ;

        Moved(float originalX, float originalZ) {
            this.originalX = originalX;
            this.originalZ = originalZ;
        }
    }

    /**
     * Gives [start] and [end] the minimum widths that leave as much room from the header's start edge
     * to the title view as from its end edge. Called as the header lays out. Where the rows haven't
     * been laid out yet, their distances from the header's edges count as equal.
     */
    static void balance(View header, LinearLayout start, LinearLayout end, Changes changes) {
        int[] edges = edges(header, start, end);
        int outer = Math.max(edges[0] + natural(start), edges[1] + natural(end));
        changes.startSet = widen(start, outer - edges[0]);
        changes.endSet = widen(end, outer - edges[1]);
    }

    /**
     * How far [start] sits from the header's start edge and [end] from its end edge. Where the rows
     * haven't been laid out yet, both count as 0.
     */
    private static int[] edges(View header, LinearLayout start, LinearLayout end) {
        int startEdge = 0;
        int endEdge = 0;
        if (header.getWidth() > 0 && start.isLaidOut() && end.isLaidOut()) {
            int startLeft = leftIn(start, header);
            int endLeft = leftIn(end, header);
            if (startLeft != NONE && endLeft != NONE) {
                boolean rtl = header.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
                startEdge = Math.max(0, rtl ? header.getWidth() - startLeft - start.getWidth() : startLeft);
                endEdge = Math.max(0, rtl ? endLeft : header.getWidth() - endLeft - end.getWidth());
            }
        }
        return new int[] {startEdge, endEdge};
    }

    /**
     * The room the logo keeps from the header's edge with nothing at the start and no end button to
     * copy, in dp. The Messages and Reels titles keep it too ({@link app.hushgram.extension.instagram.profile.ProfileTitle}).
     */
    public static final int EDGE_DP = 16;

    /**
     * The minimum width [start] takes with the logo at the start: 0 with a button in it, so the logo
     * follows its buttons. With none, enough that the logo sits as far from the header's start edge
     * as the end row's last button's content sits from its end edge, or {@link #EDGE_DP} from it
     * with no end button either.
     */
    static int startInset(View header, LinearLayout start, LinearLayout end) {
        if (lastButtonOf(start) != null) return 0;
        int[] edges = edges(header, start, end);
        View last = lastButtonOf(end);
        int room;
        if (last != null) {
            int margin = last.getLayoutParams() instanceof ViewGroup.MarginLayoutParams
                    ? ((ViewGroup.MarginLayoutParams) last.getLayoutParams()).getMarginEnd() : 0;
            room = edges[1] + end.getPaddingEnd() + margin + contentEndInset(last);
        } else {
            room = Math.round(EDGE_DP * header.getResources().getDisplayMetrics().density);
        }
        return Math.max(0, room - edges[0]);
    }

    /**
     * How far [button]'s content sits in from its end edge: its end padding, or for a frame that
     * centers a smaller child with no padding, as Instagram's heart does (#407), the room past
     * that child.
     */
    public static int contentEndInset(View button) {
        int inset = button.getPaddingEnd();
        if (!(button instanceof ViewGroup) || !button.isLaidOut()) return inset;
        ViewGroup group = (ViewGroup) button;
        boolean rtl = button.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        int nearest = -1;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE || child.getWidth() == 0) continue;
            int room = rtl ? child.getLeft() : button.getWidth() - child.getRight();
            if (nearest < 0 || room < nearest) nearest = room;
        }
        return nearest < 0 ? inset : Math.max(inset, nearest);
    }

    /** [row]'s last button that isn't gone, the one nearest its end edge, or null with none. */
    private static View lastButtonOf(LinearLayout row) {
        for (int i = row.getChildCount() - 1; i >= 0; i--) {
            View child = row.getChildAt(i);
            if (child.getVisibility() != View.GONE) return child;
        }
        return null;
    }

    private static int widen(View row, int width) {
        if (row.getMinimumWidth() != width) row.setMinimumWidth(width);
        return width;
    }

    /** How wide [row]'s own buttons make it, from their last measure, whatever minimum width it has. */
    static int natural(LinearLayout row) {
        boolean across = row.getOrientation() == LinearLayout.HORIZONTAL;
        int buttons = 0;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child.getVisibility() == View.GONE) continue;
            int width = child.getMeasuredWidth();
            if (child.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) child.getLayoutParams();
                width += margins.leftMargin + margins.rightMargin;
            }
            buttons = across ? buttons + width : Math.max(buttons, width);
        }
        return row.getPaddingLeft() + buttons + row.getPaddingRight();
    }

    /** [view]'s left edge in [header]'s coordinates, or {@link #NONE} when it isn't inside [header]. */
    private static int leftIn(View view, View header) {
        int left = 0;
        View at = view;
        while (at != header) {
            left += at.getLeft();
            ViewParent parent = at.getParent();
            if (!(parent instanceof View)) return NONE;
            at = (View) parent;
        }
        return left;
    }

    /**
     * Puts back what HushGram changed on [header]: the rows' minimum widths and the title's gravities,
     * each only while it still holds what HushGram set. Stops the layout check.
     */
    private static void undo(View header, Changes changes) {
        header.removeOnLayoutChangeListener(changes);
        CHANGED.remove(header);
        LinearLayout start = HomeHeader.startRowOf(header);
        LinearLayout end = HomeHeader.endRowOf(header);
        if (start != null && changes.startSet != NONE && start.getMinimumWidth() == changes.startSet) {
            start.setMinimumWidth(changes.startOriginal);
        }
        if (end != null && changes.endSet != NONE && end.getMinimumWidth() == changes.endSet) {
            end.setMinimumWidth(changes.endOriginal);
        }
        putBack(start, changes.startMoved);
        putBack(end, changes.endMoved);
        for (Map.Entry<FrameLayout.LayoutParams, int[]> noted : changes.gravities.entrySet()) {
            if (noted.getKey().gravity == noted.getValue()[1]) noted.getKey().gravity = noted.getValue()[0];
        }
        ViewGroup title = HomeHeader.titleOf(header);
        (title != null ? title : header).requestLayout();
    }

    /**
     * What HushGram changed on one header: the rows' minimum widths before and after, and each title
     * view's layout params' gravity before and after. Also the header's layout check, which evens the
     * rows out again when its buttons change, or keeps them cleared for the start. It holds no view, so the header it's kept for can go.
     */
    static final class Changes implements View.OnLayoutChangeListener {
        final int startOriginal;
        final int endOriginal;
        int startSet = NONE;
        int endSet = NONE;
        /** Where the side choice slid each row from and to (#912), null while it never has. */
        @Nullable Moved startMoved;
        @Nullable Moved endMoved;
        final Map<FrameLayout.LayoutParams, int[]> gravities = new IdentityHashMap<>();

        Changes(int startOriginal, int endOriginal) {
            this.startOriginal = startOriginal;
            this.endOriginal = endOriginal;
        }

        @Override
        public void onLayoutChange(View header, int left, int top, int right, int bottom,
                                   int oldLeft, int oldTop, int oldRight, int oldBottom) {
            try {
                int placement = placement();
                if (placement == AS_IS) return;
                LinearLayout start = HomeHeader.startRowOf(header);
                LinearLayout end = HomeHeader.endRowOf(header);
                if (start == null || end == null) return;
                if (placement == START) {
                    startSet = widen(start, startInset(header, start, end));
                    endSet = widen(end, 0);
                } else {
                    balance(header, start, end, this);
                }
                gather(header, start, end, this);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.REELS_TAB, "home header logo", failure);
            }
        }
    }
}
