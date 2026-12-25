/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

/**
 * Which of Instagram's two chat headers a chat has, and where its buttons and its name are (#1214, #1205). Every
 * part of HushGram that puts a button in a chat's header, glazes it or reads its name asks here.
 *
 * <p>The old header is a row in the chat's header bar: the back button, the name with the line under it, and the
 * row of call buttons on the right, which our buttons join. Some accounts get the centered header instead: the
 * picture and name centered in a pill with round buttons, drawn in Compose in a frame inside the same bar
 * ({@link FloatingHeader}). It has no row and no view holding the name, so our buttons go in that frame, and the
 * name can't be read from it. A chat whose header isn't up yet has neither.
 */
public final class ChatHeader {
    public static final String OLD = "old";
    public static final String CENTERED = "centered";

    /** The chat's header bar, which holds either header. */
    static final String BAR = "direct_thread_header";
    /** The old header's back button. */
    static final String BACK = "header_left_button";
    /** The old header's row of call buttons, on its right. */
    static final String BUTTON_ROW = "header_right_buttons";
    /** The area around the old header's name and the line under it. */
    static final String NAME_AREA = "header_title_subtitle_container";
    /** The names the old header's name view has had, the current one first. */
    static final String[] TITLES = {"header_title", "thread_title"};
    /** The line under the old header's name. */
    static final String SUBTITLE = "header_subtitle";
    /** The chat's root, which the open chat on a screen is told by. */
    static final String CHAT = "thread_view_root";
    /** How many parents up from the old header's back button the view holding the whole header is looked for. */
    static final int HOLDER_REACH = 5;
    /** No bound on how far up from a chat's root its header is looked for. */
    static final int ANY_REACH = Integer.MAX_VALUE;

    /** Turns a view's name into its id in [context]'s build, 0 when the build has none. */
    interface Ids {
        int id(Context context, String name);
    }

    /** {@link #OLD} or {@link #CENTERED}. */
    final String kind;
    /** Where buttons of ours go: the old header's row of call buttons, or the frame the centered one is drawn in. */
    final ViewGroup buttons;
    /** The chat's name: the old header's view of it, or null, always on the centered header, which draws it itself. */
    @Nullable final View title;
    /**
     * The view holding the whole header, which takes the glass: on the old header the nearest view over its back
     * button holding its row too, null when the back button isn't there, and on the centered header its bar.
     */
    @Nullable final View holder;

    /** The kind of header found last, for the report once the chat is closed. */
    @Nullable private static volatile String lastKind;

    private ChatHeader(String kind, ViewGroup buttons, @Nullable View title, @Nullable View holder) {
        this.kind = kind;
        this.buttons = buttons;
        this.title = title;
        this.holder = holder;
    }

    boolean centered() {
        return CENTERED.equals(kind);
    }

    /** The header of the chat [root] shows, by the chat lock's ids from [root] all the way up, or null. */
    @Nullable
    static ChatHeader of(View root) {
        return of(root, MessagesLock::id, ANY_REACH);
    }

    /**
     * The header of the chat [root] shows, its views told by [ids] and looked for from [root] up at most [reach]
     * parents, or null while it has neither. The old header's row of call buttons is looked for first, as every
     * part of HushGram did before the centered header came.
     */
    @Nullable
    static ChatHeader of(View root, Ids ids, int reach) {
        Context context = root.getContext();
        View row = nearest(root, ids.id(context, BUTTON_ROW), reach);
        ChatHeader found;
        if (row instanceof LinearLayout) {
            View back = nearest(root, ids.id(context, BACK), reach);
            found = new ChatHeader(OLD, (ViewGroup) row, titleIn(root, ids, reach), holderOf(back, row));
        } else {
            View bar = nearest(root, ids.id(context, BAR), reach);
            FrameLayout frame = bar instanceof ViewGroup ? FloatingHeader.frameIn((ViewGroup) bar) : null;
            if (frame == null) return null;
            found = new ChatHeader(CENTERED, frame, null, bar);
        }
        lastKind = found.kind;
        return found;
    }

    /** The old header's name view in the chat [root] shows, by the chat lock's ids, or null. */
    @Nullable
    static View titleIn(View root) {
        return titleIn(root, MessagesLock::id, ANY_REACH);
    }

    /** The nearest view of the old header's name, by its current name first, or null. */
    @Nullable
    private static View titleIn(View root, Ids ids, int reach) {
        for (String name : TITLES) {
            View title = nearest(root, ids.id(root.getContext(), name), reach);
            if (title != null) return title;
        }
        return null;
    }

    /** The nearest view over [back] holding [row] too, at most {@link #HOLDER_REACH} up, or null. */
    @Nullable
    private static View holderOf(@Nullable View back, View row) {
        View at = back;
        for (int up = 0; up < HOLDER_REACH && at != null; up++) {
            if (at != row && contains(at, row)) return at;
            ViewParent parent = at.getParent();
            at = parent instanceof View ? (View) parent : null;
        }
        return null;
    }

    /** Whether [button] of ours sits in a centered header, where there's no row to fold it into. */
    static boolean holdsCentered(View button) {
        return FloatingHeader.holds(button);
    }

    /**
     * The report's line naming the open chat's header on [activity]'s screen, or the last chat's when none is open.
     * Null before any chat's header was found.
     */
    @Nullable
    public static String reportLine(@Nullable Activity activity) {
        if (activity != null) {
            int chat = GlassChat.id(activity, CHAT);
            View root = chat == 0 ? null : activity.findViewById(chat);
            if (root != null && root.isShown()) {
                ChatHeader header = of(root, GlassChat::id, GlassChat.REACH);
                return "chat header: " + (header == null ? "none found in the open chat" : header.kind);
            }
        }
        String last = lastKind;
        return last == null ? null : "chat header: no chat open, the last one had the " + last + " header";
    }

    @Nullable
    private static View nearest(View root, int id, int reach) {
        if (id == 0) return null;
        View at = root;
        for (int up = 0; up <= reach && at != null; up++) {
            View found = at.findViewById(id);
            if (found != null) return found;
            ViewParent parent = at.getParent();
            at = parent instanceof View ? (View) parent : null;
        }
        return null;
    }

    private static boolean contains(View group, View child) {
        for (ViewParent at = child.getParent(); at != null; at = at.getParent()) {
            if (at == group) return true;
        }
        return false;
    }

    /** Forgets the last header found. For tests. */
    static void resetForTests() {
        lastKind = null;
    }
}
