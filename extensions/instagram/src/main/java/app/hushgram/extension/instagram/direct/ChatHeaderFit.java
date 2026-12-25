/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.download.FeedDownloadButton;
import app.hushgram.extension.instagram.misc.GlassMenu;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Keeps a chat's header readable with HushGram's buttons in it (#802).
 *
 * <p>HushGram puts up to three buttons first in Instagram's row of call buttons: the check mark of
 * {@link MarkReadButton}, the eye of {@link SeenChoiceButton} and the menu of {@link ChatPager}. A phone
 * about 384dp wide fits the back arrow, the picture and Instagram's own three buttons with little to
 * spare, so three more pushed the chat's name out of the bar and the last call button past the screen's
 * edge, where it was cut off. Before the first frame after the row is laid out again, this works out the
 * room the row and the name share. When two or more of ours would leave the name less than
 * {@link #NAME_ROOM_DP}, or less than Instagram's own buttons leave it when that's already smaller, they
 * fold into one More button whose menu holds everything they do. With room again they come back.
 *
 * <p>Every width is the one a button asks for, not the one the row gave it, and the room is read from
 * where Instagram laid the name and the row out, translations left out, so the answer never depends on
 * the answer before it and the bar doesn't flip between the two. Each of ours says whether it's wanted
 * through {@link #show}, and stays hidden while the row is folded. With no name in the header nothing
 * folds, as before.
 *
 * <p>The check mark is the one button that says something just by showing up: the chat has a Seen held.
 * Folded into More it said nothing, so the button looked gone (#924). While it's wanted it stays on the
 * bar beside More whenever the two leave the name {@link #CHECK_NAME_ROOM_DP}, and only the others fold.
 * Where even that doesn't fit, More wears a dot while Mark as read is in it.
 *
 * <p>Buttons picked for the chat menu ({@link HeaderMenu}, #966) live under More whatever the room: Instagram's
 * call and Blend buttons, the chat history button and the eye. More's menu lists them first, in the order picked,
 * then whatever folded for room. It opens as glass while Glass in chats or Glass menus is on ({@link GlassMenu}).
 */
final class ChatHeaderFit {
    static final String MORE_TAG = "hushgram_chat_more";
    /** Instagram's glyphs for More, by name since the numbers change; the first one found is used. */
    static final String[] MORE_ICONS = {"instagram_more_vertical_pano_outline_24", "instagram_more_vertical_outline_24",
            "instagram_more_horizontal_pano_outline_24", "instagram_more_horizontal_outline_24"};
    /** Our buttons, in the order the More menu lists what they do. */
    static final String[] OURS = {MarkReadButton.TAG, SeenChoiceButton.TAG, ChatPager.BUTTON_TAG};
    /** The room the chat's name keeps beside the buttons. */
    static final int NAME_ROOM_DP = 80;
    /**
     * The room the name gives up to while a Seen is held, so the check mark keeps its place on the bar:
     * one button's width, the picture and the name's first letters still there.
     */
    static final int CHECK_NAME_ROOM_DP = 48;
    /** Instagram's unread blue, the color of the dot on an unread chat in its inbox. */
    static final int HELD_DOT_COLOR = 0xFF0095F6;
    static final String STEP = "chat header fit";
    /** Fits in a row, each changing it, past which the row is left as it is until a fit changes nothing. */
    private static final int MOST_CHANGES = 3;
    private static final int GROUP_ACTIONS = 0;
    private static final int GROUP_SEEN = 1;
    private static final int GROUP_PAGER = 2;
    private static final int GROUP_THEIRS = 3;

    /** Whether each of our buttons is wanted, apart from the row being folded. */
    private static final Map<View, Boolean> WANTED = new WeakHashMap<>();
    /** The rows watched for layout. */
    private static final Map<View, Boolean> WATCHED = new WeakHashMap<>();
    /** The rows with a fit waiting for their next frame. */
    private static final Map<View, Boolean> PENDING = new WeakHashMap<>();
    /** Fits in a row that changed something in a row, for {@link #MOST_CHANGES}. */
    private static final Map<View, Integer> CHANGES = new WeakHashMap<>();
    /** The rows whose own buttons are folded into More for room, apart from what the chat menu holds. */
    private static final Map<View, Boolean> FOLDED = new WeakHashMap<>();
    private static volatile WeakReference<PopupMenu> shown = new WeakReference<>(null);

    private static final View.OnLayoutChangeListener LAID_OUT = new View.OnLayoutChangeListener() {
        @Override public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                             int oldLeft, int oldTop, int oldRight, int oldBottom) {
            if (v instanceof LinearLayout) dirty((LinearLayout) v);
        }
    };

    private static final View.OnClickListener MORE_TAP = new View.OnClickListener() {
        @Override public void onClick(View v) {
            try {
                openMore(v);
            } catch (Throwable t) {
                HookStatus.threw(FamilyNames.THREAD_SEEN, STEP, t);
            }
        }
    };

    private static final View.OnAttachStateChangeListener NO_KEEP = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View v) {
        }

        @Override public void onViewDetachedFromWindow(View v) {
        }
    };

    private ChatHeaderFit() {
    }

    /** Called as a button of ours goes into [row]: the row is watched from then on and fitted before its next frame. */
    static void watch(LinearLayout row) {
        if (WATCHED.put(row, Boolean.TRUE) == null) row.addOnLayoutChangeListener(LAID_OUT);
        dirty(row);
    }

    /**
     * Says whether [button] is wanted, and shows it, or keeps it hidden while its row is folded into More.
     * A check mark already showing beside More stays for the row's next fit to decide.
     */
    static void show(View button, boolean wanted) {
        WANTED.put(button, wanted);
        ViewParent parent = button.getParent();
        // Instagram's floating header has no row to fold and no More button of ours, so a button picked for the
        // chat menu stays on it, where it can still be reached (#1214).
        if (ChatHeader.holdsCentered(button)) {
            setShown(button, wanted);
            FloatingHeader.lay((FrameLayout) parent);
            return;
        }
        LinearLayout row = parent instanceof LinearLayout ? (LinearLayout) parent : null;
        boolean folded = row != null && folded(row);
        boolean besideMore = folded && wanted && isCheck(button) && button.getVisibility() == View.VISIBLE;
        boolean inMenu = HeaderMenu.place(HeaderMenu.picked(), actionOf(button)) >= 0;
        int visibility = wanted && !inMenu && (!folded || besideMore) ? View.VISIBLE : View.GONE;
        if (button.getVisibility() != visibility) button.setVisibility(visibility);
        if (row != null) dirty(row);
    }

    /** Whether [row]'s own buttons are folded into More to give the name room. */
    static boolean folded(LinearLayout row) {
        return Boolean.TRUE.equals(FOLDED.get(row));
    }

    /**
     * What [button] of ours does in the chat menu's list (#966), or null for the check mark, which says something by
     * showing up and stays on the bar (#924).
     */
    @Nullable
    static String actionOf(View button) {
        Object tag = button.getTag();
        if (SeenChoiceButton.TAG.equals(tag)) return HeaderMenu.SEEN;
        if (ChatPager.BUTTON_TAG.equals(tag)) return HeaderMenu.HISTORY;
        return null;
    }

    /** Whether one of Instagram's buttons in [row] went into the chat menu. */
    private static boolean theirsInMenu(LinearLayout row) {
        for (int i = 0; i < row.getChildCount(); i++) {
            if (HeaderMenu.inMenu(row.getChildAt(i)) != null) return true;
        }
        return false;
    }

    /** Puts Instagram's buttons in [row] that went into the menu back on the bar, for a row More can't be made in. */
    private static void theirsBack(LinearLayout row) {
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (HeaderMenu.inMenu(child) == null) continue;
            HeaderMenu.takeOut(child);
            child.setVisibility(View.VISIBLE);
        }
    }

    /** Fits [row] before its next frame, once however many times it's asked. */
    static void dirty(final LinearLayout row) {
        if (PENDING.put(row, Boolean.TRUE) != null) return;
        row.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                ViewTreeObserver observer = row.getViewTreeObserver();
                if (observer.isAlive()) observer.removeOnPreDrawListener(this);
                PENDING.remove(row);
                return !fitChanged(row);
            }
        });
    }

    /** Fits [row], counting changes so two answers can't take turns forever. True when it changed something. */
    private static boolean fitChanged(LinearLayout row) {
        try {
            Integer before = CHANGES.get(row);
            int changes = before == null ? 0 : before;
            if (changes >= MOST_CHANGES) {
                CHANGES.remove(row);
                log("left the header as it is after " + changes + " changes in a row");
                return false;
            }
            boolean changed = fit(row);
            if (changed) CHANGES.put(row, changes + 1);
            else CHANGES.remove(row);
            return changed;
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.THREAD_SEEN, STEP, t);
            return false;
        }
    }

    /**
     * Folds our buttons in [row] into More when they'd crowd the name or the call buttons, and unfolds them
     * when there's room. Takes More out once none of ours is left. True when it changed something.
     */
    static boolean fit(LinearLayout row) {
        List<String> picked = HeaderMenu.picked();
        List<View> ours = new ArrayList<>();
        // Ours that are wanted and not picked for the chat menu: the ones that fold only for room.
        List<View> wanted = new ArrayList<>();
        List<View> inMenu = new ArrayList<>();
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (!isOurs(child)) continue;
            ours.add(child);
            if (!wanted(child)) continue;
            if (HeaderMenu.place(picked, actionOf(child)) >= 0) inMenu.add(child);
            else wanted.add(child);
        }
        boolean theirs = theirsInMenu(row);
        View more = child(row, MORE_TAG);
        if (ours.isEmpty() && !theirs) {
            if (more == null) return false;
            row.removeView(more);
            FOLDED.remove(row);
            dismiss();
            return true;
        }
        // Buttons picked for the chat menu put More on the bar whatever the room (#966).
        boolean menu = theirs || !inMenu.isEmpty();
        // With every button moved into the menu the row holds nothing that shows, so it has no width until More
        // is in it. Waiting for a width there left the menu with no button at all (D#966).
        boolean sized = row.getWidth() > 0;
        if (!sized && !menu) return false;
        boolean changed = false;
        if (menu && more == null) {
            more = makeMore(row);
            if (more == null) {
                // Nowhere to reach them from, so they stay on the bar.
                theirsBack(row);
                wanted.addAll(inMenu);
                inMenu.clear();
                menu = false;
            } else {
                changed = true;
            }
        }
        boolean fold;
        View kept;
        if (menu) {
            // More is there anyway, so ours fold as soon as they and More crowd the name.
            List<View> withMore = new ArrayList<>(wanted);
            withMore.add(more);
            // Room is judged once the row is laid out with More in it.
            fold = sized && !wanted.isEmpty() && crowded(row, withMore, more, NAME_ROOM_DP);
            kept = fold ? checkBesideMore(row, wanted, more) : null;
        } else {
            fold = wanted.size() >= 2 && crowded(row, wanted, more, NAME_ROOM_DP);
            kept = fold ? checkBesideMore(row, wanted, more) : null;
            // The check mark and one other button take the same room as the check mark and More.
            if (kept != null && wanted.size() == 2) {
                fold = false;
                kept = null;
            }
            if (fold && more == null) {
                more = makeMore(row);
                if (more == null) {
                    fold = false;
                    kept = null;
                } else {
                    changed = true;
                }
            }
        }
        boolean shows = menu || fold;
        boolean was = more != null && more.getVisibility() == View.VISIBLE;
        boolean foldedBefore = folded(row);
        View check = child(row, MarkReadButton.TAG);
        boolean keptBefore = foldedBefore && check != null && check.getVisibility() == View.VISIBLE;
        FOLDED.put(row, fold);
        for (View button : ours) changed |= setShown(button, button == kept || (!fold && wanted.contains(button)));
        if (more != null) {
            changed |= setShown(more, shows);
            // A dot only draws over More, so it needs no new layout.
            markHeld(more, fold && kept == null && heldInside(row));
            // The name's room can move after the first fold (the picture laid out late), taking the check mark in or out.
            if (was != shows || foldedBefore != fold || (fold && keptBefore != (kept != null))) {
                if (!shows) dismiss();
                final String how = fold ? "folded " + (kept == null ? wanted.size() : wanted.size() - 1) + " buttons into More"
                        + (kept == null ? "" : ", the check mark stays beside it")
                        : menu ? "More holds the chat menu's buttons, the rest stay on the bar" : "unfolded, the bar has room";
                log(how);
            }
        }
        return changed;
    }

    /**
     * The check mark, when it's wanted and it and More leave the name {@link #CHECK_NAME_ROOM_DP} beside
     * Instagram's buttons, else null. More isn't there before the first fold, and it asks for what the
     * check mark does, both made by {@link ChatPager#addHeaderButton}.
     */
    @Nullable
    private static View checkBesideMore(LinearLayout row, List<View> wanted, @Nullable View more) {
        View check = child(row, MarkReadButton.TAG);
        if (check == null || !wanted.contains(check)) return null;
        List<View> pair = new ArrayList<>(2);
        pair.add(check);
        pair.add(more != null ? more : check);
        return crowded(row, pair, more, CHECK_NAME_ROOM_DP) ? null : check;
    }

    /** Whether More holds Mark as read: the check mark is wanted and folded away. */
    private static boolean heldInside(LinearLayout row) {
        View check = child(row, MarkReadButton.TAG);
        return check != null && wanted(check) && check.getVisibility() != View.VISIBLE;
    }

    /** Puts the held dot on More, or takes it off. */
    private static void markHeld(View more, boolean held) {
        Drawable now = more.getForeground();
        if (held == now instanceof HeldDot) return;
        more.setForeground(held ? new HeldDot(more.getResources().getDisplayMetrics().density) : null);
    }

    /**
     * Whether [wanted], each as wide as it asks, would leave the chat's name less than [nameDp] (or less
     * than Instagram's own buttons leave it, when that's smaller), or wouldn't fit beside Instagram's own
     * buttons at all.
     */
    static boolean crowded(LinearLayout row, List<View> wanted, @Nullable View more, int nameDp) {
        int room = room(row);
        if (room < 0) return false;
        int theirs = row.getPaddingLeft() + row.getPaddingRight();
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child == more || isOurs(child) || child.getVisibility() == View.GONE) continue;
            theirs += asked(child);
        }
        int ourWidth = 0;
        for (View button : wanted) ourWidth += asked(button);
        int floor = Math.min(dp(row, nameDp), Math.max(0, room - theirs));
        boolean crowded = theirs + ourWidth + floor > room;
        if (nameDp == NAME_ROOM_DP && crowded != folded(row)) {
            final String line = String.format(Locale.US, "room %d, Instagram's buttons %d, ours %d, the name keeps %d",
                    room, theirs, ourWidth, floor);
            log(line);
        }
        return crowded;
    }

    /**
     * The room the row and the chat's name share, from the start of the name's area to the far end of the
     * row (the other way round right to left), or -1 when the header shows no name. Positions are where
     * Instagram laid the views out, without translations, so a name moved to the middle doesn't change it.
     */
    static int room(LinearLayout row) {
        View name = ChatPager.nearest(row, ChatHeader.NAME_AREA);
        if (name == null || name == row || name.getVisibility() == View.GONE || !name.isLaidOut()) return -1;
        int rowStart = laidOutLeft(row);
        int rowEnd = rowStart + row.getWidth();
        int nameStart = laidOutLeft(name);
        int nameEnd = nameStart + name.getWidth();
        return rowStart + rowEnd >= nameStart + nameEnd ? rowEnd - nameStart : nameEnd - rowStart;
    }

    /** Where [view]'s left edge is laid out in its window, scrolling counted and translations not. */
    static int laidOutLeft(View view) {
        int x = 0;
        View at = view;
        while (true) {
            x += at.getLeft();
            ViewParent parent = at.getParent();
            if (!(parent instanceof View)) return x;
            at = (View) parent;
            x -= at.getScrollX();
        }
    }

    /** How wide [child] asks to be in its row, margins counted, even when the row gave it less or it's hidden. */
    static int asked(View child) {
        ViewGroup.LayoutParams params = child.getLayoutParams();
        int margins = 0;
        if (params instanceof ViewGroup.MarginLayoutParams) {
            margins = ((ViewGroup.MarginLayoutParams) params).leftMargin + ((ViewGroup.MarginLayoutParams) params).rightMargin;
        }
        if (params != null && params.width > 0) return params.width + margins;
        if (child.getMeasuredWidth() > 0 && (child.getMeasuredWidthAndState() & View.MEASURED_STATE_TOO_SMALL) == 0) {
            return child.getMeasuredWidth() + margins;
        }
        if (child instanceof ImageView) {
            Drawable glyph = ((ImageView) child).getDrawable();
            if (glyph != null && glyph.getIntrinsicWidth() > 0) {
                return Math.max(glyph.getIntrinsicWidth() + child.getPaddingLeft() + child.getPaddingRight(),
                        child.getMinimumWidth()) + margins;
            }
        }
        int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        child.measure(unspecified, unspecified);
        return child.getMeasuredWidth() + margins;
    }

    /** More, made like the call buttons and put where ours start, or null when Instagram has no glyph for it. */
    @Nullable
    private static View makeMore(LinearLayout row) {
        Drawable glyph = ChatPager.icon(row.getContext(), MORE_ICONS);
        if (glyph == null) return null;
        ImageView more = ChatPager.addHeaderButton(row, glyph, L10n.t("More"), MORE_TAG, MORE_TAP, NO_KEEP);
        more.setVisibility(View.GONE);
        return more;
    }

    /**
     * Opens what the folded buttons do under More: Mark as read first while the chat's receipt is held,
     * the check mark beside More or not, the chat's three Seen choices with its own checked, and the chat
     * menu's lines. Mark as read lets the held Seen go once; the choices are what the chat does from
     * then on, so the one is never taken for the other (#924).
     */
    static void openMore(View anchor) {
        ViewParent parent = anchor.getParent();
        if (!(parent instanceof LinearLayout)) return;
        LinearLayout row = (LinearLayout) parent;
        Context context = anchor.getContext();
        PopupMenu popup = new PopupMenu(context, anchor, Gravity.END);
        Menu menu = popup.getMenu();
        final List<Runnable> actions = new ArrayList<>();
        View check = child(row, MarkReadButton.TAG);
        View eye = child(row, SeenChoiceButton.TAG);
        View clock = child(row, ChatPager.BUTTON_TAG);
        List<String> picked = HeaderMenu.picked();
        boolean markRead = false;
        // What the chat menu holds comes first, in its order (#966).
        for (int place = 0; place < picked.size(); place++) {
            String action = picked.get(place);
            if (HeaderMenu.SEEN.equals(action)) {
                if (!inMore(eye)) continue;
                markRead |= MarkReadButton.addMarkRead(context, menu, GROUP_ACTIONS, actions);
                SeenChoiceButton.addChoices(context, menu, GROUP_SEEN, actions);
            } else if (HeaderMenu.HISTORY.equals(action)) {
                if (inMore(clock)) ChatPager.addLines(anchor, menu, GROUP_PAGER, actions);
            } else {
                addTheirs(row, picked, place, menu, actions);
            }
        }
        // Then what folded for room.
        boolean seenPicked = picked.contains(HeaderMenu.SEEN);
        if (!markRead && (inMore(check) || (!seenPicked && inMore(eye)) || (folded(row) && check != null && wanted(check)))) {
            MarkReadButton.addMarkRead(context, menu, GROUP_ACTIONS, actions);
        }
        if (!seenPicked && inMore(eye)) SeenChoiceButton.addChoices(context, menu, GROUP_SEEN, actions);
        if (!picked.contains(HeaderMenu.HISTORY) && inMore(clock)) ChatPager.addLines(anchor, menu, GROUP_PAGER, actions);
        if (menu.size() == 0) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) popup.setForceShowIcon(true);
        popup.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(MenuItem item) {
                int id = item.getItemId();
                try {
                    if (id >= 0 && id < actions.size()) actions.get(id).run();
                } catch (Throwable t) {
                    HookStatus.threw(FamilyNames.THREAD_SEEN, STEP, t);
                }
                return true;
            }
        });
        GlassMenu.onClose(popup, closed -> {
            if (shown.get() == closed) shown = new WeakReference<>(null);
        });
        shown = new WeakReference<>(popup);
        GlassMenu.show(popup, anchor, GlassChat.on() || GlassMenu.wanted(), FamilyNames.THREAD_SEEN);
    }

    /** Whether [button] of ours is wanted and out of sight, so More holds what it does. */
    private static boolean inMore(@Nullable View button) {
        return button != null && wanted(button) && button.getVisibility() != View.VISIBLE;
    }

    /**
     * Adds Instagram's buttons in [row] that went into the chat menu at [place] of [picked]: each by its own name and
     * glyph, and a tap on the line taps the button, which stays in the bar out of sight.
     */
    private static void addTheirs(LinearLayout row, List<String> picked, int place, Menu menu, List<Runnable> actions) {
        int color = FeedDownloadButton.iconColor(row.getContext());
        for (int i = 0; i < row.getChildCount(); i++) {
            View button = row.getChildAt(i);
            String action = HeaderMenu.inMenu(button);
            if (action == null || HeaderMenu.place(picked, action) != place) continue;
            final View target = HeaderMenu.clickTarget(button);
            if (target == null) continue;
            int id = actions.size();
            MenuItem item = menu.add(GROUP_THEIRS, id, id, HeaderMenu.title(button, target, action));
            Drawable glyph = HeaderMenu.glyph(button, color);
            if (glyph != null) item.setIcon(glyph);
            actions.add(target::performClick);
        }
    }

    private static void dismiss() {
        PopupMenu open = shown.get();
        shown = new WeakReference<>(null);
        GlassMenu.dismiss(open);
    }

    private static boolean isOurs(View child) {
        Object tag = child.getTag();
        for (String ours : OURS) {
            if (ours.equals(tag)) return true;
        }
        return false;
    }

    private static boolean isCheck(View child) {
        return MarkReadButton.TAG.equals(child.getTag());
    }

    /** Whether [button] is wanted; one that never said is wanted while it shows. */
    private static boolean wanted(View button) {
        Boolean said = WANTED.get(button);
        return said != null ? said : button.getVisibility() == View.VISIBLE;
    }

    @Nullable
    private static View child(LinearLayout row, String tag) {
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (tag.equals(child.getTag())) return child;
        }
        return null;
    }

    private static boolean setShown(View view, boolean shown) {
        int visibility = shown ? View.VISIBLE : View.GONE;
        if (view.getVisibility() == visibility) return false;
        view.setVisibility(visibility);
        return true;
    }

    private static int dp(View view, int dp) {
        return Math.round(dp * view.getResources().getDisplayMetrics().density);
    }

    private static void log(final String line) {
        Logger.diagnosticDebug(DiagnosticCategory.OTHER, STEP, () -> line);
    }

    /**
     * The dot More wears while Mark as read is folded into it, in {@link #HELD_DOT_COLOR} at the glyph's
     * top end. It's More's foreground, so the call buttons' tint never reaches it.
     */
    static final class HeldDot extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float radius;
        private final float reach;

        HeldDot(float density) {
            paint.setColor(HELD_DOT_COLOR);
            radius = 4 * density;
            reach = 10 * density;
        }

        @Override public void draw(Canvas canvas) {
            Rect box = getBounds();
            float end = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -reach : reach;
            canvas.drawCircle(box.exactCenterX() + end, box.exactCenterY() - reach, radius, paint);
        }

        @Override public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override public void setColorFilter(@Nullable ColorFilter filter) {
            paint.setColorFilter(filter);
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Forgets every row and button. For tests. */
    static void resetForTests() {
        WANTED.clear();
        WATCHED.clear();
        PENDING.clear();
        CHANGES.clear();
        FOLDED.clear();
        shown = new WeakReference<>(null);
    }
}
