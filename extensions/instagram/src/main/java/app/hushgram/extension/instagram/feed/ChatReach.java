/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.graphics.Rect;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowInsets;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Runs a chat's messages on under its glass header and up behind the status bar (#684), the way Home's feed
 * runs under its own ({@link GlassReach}).
 *
 * <p>Instagram lays the messages out below the header, so the glass had only the chat's background to blur
 * and stopped at the header's top edge. Here the view holding the message list, the nearest one a FrameLayout
 * lays out from its top, is pulled up to the window's top (to the header's top when the header isn't right
 * below the status bar), the list is padded by as much so the oldest message still stops where it did, and
 * the parents in between stop clipping. The view holding the messages stays clipped to its own bounds on
 * screen, since Instagram draws it after the header: what runs on under the header is only seen blurred, in
 * the glass, which records the messages too. With the header right below the status bar, every parent from
 * the header's up to the one at the window's top stops clipping as well, so the glass reaches up behind the
 * clock.
 *
 * <p>The list runs on down the same way (#729). Instagram ends it about 33dp above the bottom of the view holding
 * the messages, halfway down the message bar, and that view ends above the navigation bar, where the window shows
 * black. So the message bar's glass had messages behind its top half only, cut off sharp across it, and black
 * under that. The view whose bottom the list shares is stretched down to the window's bottom (to the bottom of
 * the view holding the messages while the keyboard is up), the list padded by as much so the newest message
 * still stops where it did, and the parents down to the one at the window's bottom stop clipping.
 *
 * <p>Nothing moves unless the list starts at the header's bottom edge and the header is where it rests. A
 * view whose parent lays it out where it likes, margin or not, is let go on the first layout and the next one up
 * tried. Everything goes back when the glass comes off or the header is hidden. Main thread only.
 *
 * <p>Instagram's floating header, which some accounts get (#1249), has Instagram run the list on up under it
 * itself, by a margin and padding of its own. That list is kept where Instagram put it, with nothing pulled or
 * padded here: the glass records it, the view holding it is clipped to its own bounds the same way, and when the
 * glass comes off only that clip and the list's own clipping and fade go back.
 *
 * <p>Instagram 460 draws some chats' messages in a Compose list, with the old list still there but hidden (#1210). That
 * one is pulled up the same way but not padded, since padding a ComposeView shrinks what it draws in, so the oldest
 * message can scroll up under the glass. It's taken down the same way too (#1283), with the room handed to the list
 * as padding at the bottom of its content instead: the patch sends the bottom padding Instagram gives that list
 * through {@link #composeBottomPadding}, which adds it, so the newest message still stops above the message bar.
 * Until Instagram's list has asked for that padding there, the list keeps its bottom, and the message bar's glass has
 * messages behind its top half only, as before #729.
 *
 * <p>The Messages inbox's chats run on under its top bar too with Glass top bars on Explore, profiles and Messages on
 * (#1285, {@link #inbox}). Instagram 460 lays that Compose list out below the bar, so the list is pulled up to the bar's
 * top, not behind the status bar, and never taken down: it already runs down behind the tab bar. The room above goes to
 * the padding at the top of its content: the patch hands each padding Instagram builds for that list to
 * {@link #inboxPadding} and sends the top of every padding of its kind through {@link #composeTopPadding}, which adds
 * the room to the inbox's own only, so the search row and the first chat still sit below the bar until they're
 * scrolled up under it. Until the inbox's list has handed its padding over, the inbox's bar isn't glazed this way.
 */
final class ChatReach {
    /** How many parents up from the header's the one at the window's top is looked for. */
    private static final int DEPTH = 16;
    /** How many views up from the list the one to pull is looked for, below the view holding the messages. */
    private static final int PULL_DEPTH = 6;

    /** The height of [view]'s window, and of the navigation bar at its bottom. Swapped in tests. */
    static ToIntFunction<View> window = view -> view.getRootView().getHeight();
    static ToIntFunction<View> navigation = ChatReach::navigationBar;

    /** The lists taken down now, by the reach that took each. Weak, so a chat that's gone goes with it. Main thread. */
    private static final Map<View, ChatReach> STRETCHED = new WeakHashMap<>();

    /**
     * The reach that took a Compose list down, whose {@link #room} that list has at the bottom of its content (#1283).
     * Only one chat shows at a time, and the patch finds one padding for that list, so one owner does. Weak, so a chat
     * that's gone takes its room with it. Main thread.
     */
    @Nullable static WeakReference<ChatReach> composeOwner;
    /**
     * Whether Instagram's Compose list has read its bottom padding through {@link #composeBottomPadding}. It reads it
     * each time it's measured, so by the time the list shows, a patch that found the padding has had it asked for.
     */
    static boolean composeAsked;

    /**
     * The paddings Instagram's inbox list built and handed over through {@link #inboxPadding}, by identity: two paddings
     * of that kind with the same sides are equal, and only the inbox's own take its room (#1285). Weak, so a padding the
     * list dropped goes. Guarded by itself.
     */
    private static final List<WeakReference<Object>> INBOX_PADDINGS = new ArrayList<>();
    /** The reach whose {@link #topRoom} the inbox's list has at the top of its content now, or null (#1285). */
    @Nullable static volatile WeakReference<ChatReach> topOwner;
    /** Whether Instagram's inbox list has handed its padding over through the hook, so its top can take the room. */
    static volatile boolean inboxAsked;

    /** Counted for each chat whose messages run on under the glass, and once a chat for each reason they don't yet. */
    static final String UNDER = "chats with messages under the top bar";
    static final String NOT_UNDER = "messages not under the top bar, ";
    /** Counted once a chat whose Compose list keeps its bottom, since its padding doesn't come through the hook. */
    static final String COMPOSE_NOT_DOWN = "Compose message lists kept above the message bar, no padding hook";
    /** Counted for each Messages inbox whose chats run on under its glass top bar, and for each reason they don't (#1285). */
    static final String INBOX_UNDER = "inbox chats under the top bar";
    static final String INBOX_NOT_UNDER = "inbox chats not under the top bar, ";

    /** Whether this runs the Messages inbox's Compose list on under its top bar, not a chat's messages (#1285). */
    private final boolean inbox;

    /** The ids of the view beside the header holding the messages, of the list in it, and of the pinned message's bar. */
    private final int messagesId;
    private final int listId;
    /** The id of the Compose list some chats draw their messages in instead, 0 for none (#1210). */
    private final int lazyListId;
    private final int pinnedId;
    /** The reasons already told, so each is told once. */
    private final Set<String> told = new HashSet<>();

    @Nullable private View messages;
    @Nullable private View list;
    @Nullable private View pulled;
    /** The pulled view's own top margin, the list's own top padding and whether it clipped to it. */
    private int pulledMargin;
    private int listPadding;
    private boolean listClipped;
    /**
     * Whether the list had its own fading edges, turned off while its messages run on under the glass. Android draws a
     * list's fade at its padded edges, so with the header's height in the padding the top one sat right at the glass's
     * bottom edge: the glass showed the messages above it whole and the fade cleared a band out of them there, a dark
     * line along the bar's bottom that deepened as the chat scrolled (#900). The glass's soft edge fades them instead.
     */
    private boolean listFaded;
    /** The clip the messages' view had before this one, put back with it. */
    @Nullable private Rect messagesClip;
    /** How far the list was taken up. */
    private int by;
    /** Whether Instagram ran the list on up under the header itself, so its margin and padding are its own (#1249). */
    private boolean theirs;
    /**
     * Whether the view holding the messages comes before the header in their parent, drawn under it, so it isn't kept
     * inside its own bounds: the Messages inbox's frame on some accounts (#1285).
     */
    private boolean before;
    /**
     * Whether the list is the Compose one (#1210), which is pulled up and taken down but never padded: padding a
     * ComposeView shrinks what it draws in, so the messages would still stop at the header. The room below goes into
     * its content's padding instead ({@link #room}, #1283).
     */
    private boolean lazy;
    /** The parents this reach told not to clip. */
    private final List<ViewGroup> unclipped = new ArrayList<>();
    /** How many of the views that could be pulled didn't move when they were, and whether this one did. */
    private int skipped;
    private boolean checked;
    private boolean failed;
    private boolean described;
    /** How far the glass reaches above the header, behind the status bar, 0 while it doesn't. */
    int gap;
    /** Whether a margin or padding was set since {@link #moved()} was last asked, which only the next layout takes. */
    private boolean moved;

    /** The view stretched down, whose bottom the list shares, with its own bottom margin, and the list's own bottom padding. */
    @Nullable private View stretched;
    private int stretchedMargin;
    private int listBottomPadding;
    /** How far the list was taken down, and how much of that is behind the navigation bar. */
    private int down;
    private int beneath;
    /** The room in dp a Compose list taken down has at the bottom of its content: {@link #down} in its units (#1283). */
    private float room;
    /** The room in dp the inbox's list pulled up has at the top of its content: {@link #by} in its units (#1285). */
    private float topRoom;
    /** Whether the parents down to the window's bottom stopped clipping, and whether the stretch was checked or let go. */
    private boolean unclippedBelow;
    private boolean checkedDown;
    private boolean failedDown;

    ChatReach(int messagesId, int listId, int pinnedId) {
        this(messagesId, listId, 0, pinnedId);
    }

    ChatReach(int messagesId, int listId, int lazyListId, int pinnedId) {
        this(messagesId, listId, lazyListId, pinnedId, false);
    }

    private ChatReach(int messagesId, int listId, int lazyListId, int pinnedId, boolean inbox) {
        this.messagesId = messagesId;
        this.listId = listId;
        this.lazyListId = lazyListId;
        this.pinnedId = pinnedId;
        this.inbox = inbox;
    }

    /**
     * The reach for the Messages inbox's chats (#1285): the frame with the id [frame], after the inbox's top bar, holds
     * the view with the id [holder], whose one child is the Compose list of chats.
     */
    static ChatReach inbox(int frame, int holder) {
        return new ChatReach(frame, 0, holder, 0, true);
    }

    /**
     * The list showing in [content]: the one with the list's id, else the Compose list some chats draw their messages
     * in (#1210), else whichever of them is there, for the report. Null when neither is. For the inbox, the one child
     * shown in the view with the holder's id, the Compose list, else that view.
     */
    @Nullable
    private View listIn(View content) {
        if (inbox) {
            View holding = lazyListId == 0 ? null : content.findViewById(lazyListId);
            View only = holding instanceof ViewGroup ? onlyShownChild((ViewGroup) holding) : null;
            return only != null ? only : holding;
        }
        View found = listId == 0 ? null : content.findViewById(listId);
        if (found != null && found.isShown()) return found;
        View lazy = lazyListId == 0 ? null : content.findViewById(lazyListId);
        if (lazy != null && lazy.isShown()) return lazy;
        return found != null ? found : lazy;
    }

    /**
     * [bottom], the padding Instagram's helper is setting at the bottom of [view], with the room this gives the list
     * when [view] is one taken down. Instagram pads a chat's messages again each time the message bar changes height
     * and scrolls them by the difference to keep the newest in view, so without the room in it the messages dropped
     * behind the bar until it was put back, and could stay there (#528, #757).
     */
    static int bottomPadding(@Nullable View view, int bottom) {
        ChatReach reach = view == null || STRETCHED.isEmpty() ? null : STRETCHED.get(view);
        if (reach == null || reach.list != view) return bottom;
        reach.listBottomPadding = bottom;
        return bottom + reach.down;
    }

    /** [bottom], [view]'s bottom padding as read, as Instagram set it: without the room this gives a list taken down. */
    static int ownBottomPadding(@Nullable View view, int bottom) {
        ChatReach reach = view == null || STRETCHED.isEmpty() ? null : STRETCHED.get(view);
        if (reach == null || reach.list != view || bottom != reach.listBottomPadding + reach.down) return bottom;
        return reach.listBottomPadding;
    }

    /**
     * [bottom], the padding in dp Instagram gives the bottom of its Compose chat list's content, with the room this
     * gives that list while it's taken down behind the message bar (#1283). The list reads it each time it's measured,
     * and a list taken down is measured again at its new height, so the room and the height change together.
     */
    static float composeBottomPadding(float bottom) {
        composeAsked = true;
        WeakReference<ChatReach> held = composeOwner;
        ChatReach owner = held == null ? null : held.get();
        return owner == null ? bottom : bottom + owner.room;
    }

    /**
     * Keeps [values], a padding Instagram's inbox list just built for its content, so its top takes the room this gives
     * that list while it's pulled up under the inbox's top bar (#1285). The list builds one each time it's composed, and
     * keeps the first while the sides stay the same, so every one is kept until it's dropped.
     */
    static void inboxPadding(@Nullable Object values) {
        inboxAsked = true;
        if (values == null) return;
        synchronized (INBOX_PADDINGS) {
            for (int i = INBOX_PADDINGS.size() - 1; i >= 0; i--) {
                Object kept = INBOX_PADDINGS.get(i).get();
                if (kept == null) INBOX_PADDINGS.remove(i);
                else if (kept == values) return;
            }
            INBOX_PADDINGS.add(new WeakReference<>(values));
        }
    }

    /**
     * [top], the padding in dp at the top of a Compose list's content as [values] answers it, with the room the inbox's
     * list has while it's pulled up under its top bar when [values] is one of that list's own (#1285). Any other padding
     * of the kind, a chat's included, answers its own top, an equal one too.
     */
    static float composeTopPadding(@Nullable Object values, float top) {
        WeakReference<ChatReach> held = topOwner;
        ChatReach owner = held == null ? null : held.get();
        if (owner == null || values == null || owner.topRoom <= 0f) return top;
        synchronized (INBOX_PADDINGS) {
            for (WeakReference<Object> kept : INBOX_PADDINGS) {
                if (kept.get() == values) return top + owner.topRoom;
            }
        }
        return top;
    }

    /** Hands the inbox's list [px] of room at the top of its content, or takes this reach's back at 0 (#1285). */
    private void inboxRoom(@Nullable View list, int px) {
        topRoom = px > 0 && list != null ? dp(px, list.getResources().getDisplayMetrics().density) : 0f;
        WeakReference<ChatReach> held = topOwner;
        ChatReach owner = held == null ? null : held.get();
        if (topRoom > 0f && owner != this) {
            topOwner = new WeakReference<>(this);
        } else if (topRoom <= 0f && owner == this) {
            topOwner = null;
        }
    }

    /** Forgets the inbox list's paddings and who holds its room. For tests. */
    static void resetInboxForTests() {
        synchronized (INBOX_PADDINGS) {
            INBOX_PADDINGS.clear();
        }
        topOwner = null;
        inboxAsked = false;
    }

    /** [group]'s one child shown, or null when it shows none or more than one. */
    @Nullable
    private static View onlyShownChild(ViewGroup group) {
        View only = null;
        for (int i = 0, n = group.getChildCount(); i < n; i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            if (only != null) return null;
            only = child;
        }
        return only;
    }

    /** [px] in dp at [density], the way Compose turns a view's pixels into its own units. 0 at no density. */
    static float dp(int px, float density) {
        return density > 0f ? px / density : 0f;
    }

    /** Hands the Compose list [px] of room at the bottom of its content, or takes this reach's back at 0. */
    private void composeRoom(View list, int px) {
        room = px > 0 ? dp(px, list.getResources().getDisplayMetrics().density) : 0f;
        WeakReference<ChatReach> held = composeOwner;
        ChatReach owner = held == null ? null : held.get();
        if (px > 0 && owner != this) {
            composeOwner = new WeakReference<>(this);
        } else if (px <= 0 && owner == this) {
            composeOwner = null;
        }
    }

    /**
     * Whether the Compose list can be taken down: only once it has read its bottom padding through the hook, which
     * adds the room, or its newest message would drop behind the message bar. Says once a chat when it can't.
     */
    private boolean composeReady() {
        if (composeAsked) return true;
        if (told.add(COMPOSE_NOT_DOWN)) {
            HookStatus.counted(FamilyNames.GLASS_CHAT, COMPOSE_NOT_DOWN);
            Logger.printDebug(() -> "Chat glass: the Compose list keeps its bottom, its padding isn't read through the hook");
        }
        return false;
    }

    static int navigationBar(View view) {
        WindowInsets insets = view.getRootWindowInsets();
        if (insets == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return 0;
        return insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
    }

    /**
     * Whether this set a margin or padding since last asked. The frame laid out before it would show the messages
     * where Instagram put them, a line or more off for that one frame (#757), so that frame is better not drawn.
     */
    boolean moved() {
        boolean was = moved;
        moved = false;
        return was;
    }

    /** Sets [view]'s layout params, which only the next layout takes. */
    private void relay(View view, ViewGroup.LayoutParams params) {
        view.setLayoutParams(params);
        moved = true;
    }

    /** Sets [view]'s top and bottom padding, which only the next layout takes. */
    private void pad(View view, int top, int bottom) {
        view.setPadding(view.getPaddingLeft(), top, view.getPaddingRight(), bottom);
        moved = true;
    }

    /** The view holding the messages while they run on under the header, else null. */
    @Nullable
    View messages() {
        return pulled == null ? null : messages;
    }

    /** The message list while it runs on under the header, else null. */
    @Nullable
    View list() {
        return pulled == null ? null : list;
    }

    /**
     * Instagram's bar for a pinned message while it shows over the messages running on under the header, else null.
     * It lies beside the list in one of the views between the list and the view holding the messages, and stays
     * right below the header while the list goes up (#900).
     */
    @Nullable
    View pinned() {
        if (pinnedId == 0 || pulled == null || list == null) return null;
        ViewParent up = list.getParent();
        for (int depth = 0; up instanceof ViewGroup && depth < DEPTH; depth++) {
            ViewGroup group = (ViewGroup) up;
            for (int i = 0, n = group.getChildCount(); i < n; i++) {
                View child = group.getChildAt(i);
                if (child.getId() == pinnedId) return child.isShown() && child.getHeight() > 0 ? child : null;
            }
            if (up == messages) return null;
            up = up.getParent();
        }
        return null;
    }

    /**
     * Says once a chat why its messages stay below the header, with [measured], and keeps the glass off the status bar.
     * The inbox's under its own family and name (#1285).
     */
    private int notUnder(String why, Supplier<String> measured) {
        if (told.add(why)) {
            String not = inbox ? INBOX_NOT_UNDER : NOT_UNDER;
            HookStatus.counted(family(), not + why);
            Logger.printDebug(() -> name() + not + why + " " + measured.get());
        }
        return 0;
    }

    /** The family this reach's glass counts under: Glass in chats, or for the inbox the glass tab bar's (#1285). */
    private String family() {
        return inbox ? FamilyNames.GLASS_TAB_BAR : FamilyNames.GLASS_CHAT;
    }

    /** How this reach's lines in the debug log start. */
    private String name() {
        return inbox ? "Inbox glass: " : "Chat glass: ";
    }

    /**
     * Puts each view from [list]'s parent up to [content], [content] too, in [into]. The glass draws those piece by
     * piece and the list in them whole, so what runs on above [content]'s top is in it. Drawn whole, a parent
     * cuts what it holds to its own bounds, whatever its clipChildren says, when it has a clip rectangle, an
     * outline that clips or an alpha layer: on a phone the glass showed the messages from the header's bottom
     * edge down only.
     */
    static void pathTo(View list, View content, Set<View> into) {
        ViewParent up = list.getParent();
        for (int depth = 0; up instanceof ViewGroup && depth < DEPTH; depth++) {
            into.add((View) up);
            if (up == content) return;
            up = up.getParent();
        }
    }

    /** Whatever from [list]'s parent up to [content] cuts what it holds to its own bounds, for the debug log. */
    static String cuts(View list, View content) {
        StringBuilder found = new StringBuilder();
        ViewParent up = list.getParent();
        for (int depth = 0; up instanceof ViewGroup && depth < DEPTH; depth++) {
            View view = (View) up;
            String cut = (view.getClipBounds() != null ? " clip " + view.getClipBounds().toShortString() : "")
                    + (view.getClipToOutline() ? " outline" : "")
                    + (view.getLayerType() != View.LAYER_TYPE_NONE ? " layer " + view.getLayerType() : "")
                    + (view.getAlpha() < 1f ? " alpha " + view.getAlpha() : "");
            if (!cut.isEmpty()) found.append(view.getClass().getSimpleName()).append(cut).append(", ");
            if (up == content) break;
            up = up.getParent();
        }
        return found.length() == 0 ? "nothing" : found.toString();
    }

    /**
     * Runs the messages, in the view after [index] in [source] with the messages' id, on under [header], or
     * keeps them there, and says how far above the header the glass reaches: the status bar's height, or 0.
     */
    int reach(View header, ViewGroup source, int index) {
        if (pulled != null) {
            if (holds(header)) return gap;
            retreat();
            return 0;
        }
        if (failed) return 0;
        if (index < 0 || !header.isShown()) return notUnder("header hidden", () -> "at " + index);
        View content = messagesIn(source, index);
        if (content == null) {
            return notUnder("no messages after the header", () -> (inbox ? "beside it " + beside(source, index) + "in " : "")
                    + GlassReach.parents(header));
        }
        View holder = GlassTopBar.childIn(source, content);
        // The glass records the messages through the view beside the header holding them, never the header's own view
        // or one holding the header: its backdrop would hold its own glass and the soft edge's, and that loop crashes
        // the render thread (#1285).
        if (holder == null || holder == source.getChildAt(index)) {
            return notUnder("messages not beside the header", () -> GlassReach.parents(content));
        }
        // Before the header, the chats are drawn under it: the header covers them, so nothing keeps them below it (#1285).
        boolean under = source.indexOfChild(holder) < index;
        View found = listIn(content);
        if (found == null || !found.isShown()) {
            return notUnder("no message list", () -> found == null ? "found" : "showing, " + GlassReach.parents(found));
        }
        int headerTop = windowTop(header);
        int contentTop = windowTop(content);
        int listTop = windowTop(found);
        // Instagram's floating header has the list run on up under it already (#1249): nothing moves then.
        boolean instagrams = listTop < contentTop && listTop <= headerTop + 1 && contentTop > headerTop;
        if (!instagrams && listTop != contentTop) {
            return notUnder("list lower than its holder", () -> listTop + " and " + contentTop + ", " + GlassReach.parents(found));
        }
        if (!instagrams && Math.abs(contentTop - headerTop - header.getHeight()) > 1) {
            return notUnder("not right below the header", () -> "header " + headerTop + " and " + header.getHeight()
                    + " tall, messages " + contentTop);
        }
        int status = GlassReach.insets.applyAsInt(source);
        // The inbox's list goes up to its bar's top only: its bar sits in the main tabs, whose pages would all have to
        // stop clipping for the glass to reach behind the status bar (#1285).
        boolean belowStatus = !inbox && status > 0 && headerTop == status;
        // Anywhere else, the chat is still sliding in. The inbox's bar doesn't slide in from above.
        if (!instagrams && !inbox && !belowStatus && headerTop != 0) {
            return notUnder("header not at the top", () -> "header " + headerTop + ", status bar " + status);
        }
        View pull = instagrams ? found : pullable(found, content, skipped);
        if (pull == null) {
            failed = true;
            return notUnder("no view to pull up", () -> GlassReach.parents(found));
        }
        View top = belowStatus && !instagrams ? frameAbove(header, status) : null;
        int up = instagrams ? 0 : contentTop - (top != null ? 0 : headerTop);
        String cut = described ? "" : cuts(found, content);
        if (!instagrams) {
            // Drawn under the header, every view up to the one beside it lets the chats run on up past its top.
            unclipBetween(pull, under ? holder : content);
            if (top != null) unclipBetween(header, top);
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) pull.getLayoutParams();
            pulledMargin = params.topMargin;
            params.topMargin -= up;
            relay(pull, params);
        }
        theirs = instagrams;
        listPadding = found.getPaddingTop();
        listClipped = !(found instanceof ViewGroup) || ((ViewGroup) found).getClipToPadding();
        lazy = inbox || (lazyListId != 0 && found.getId() == lazyListId);
        if (!instagrams && !lazy) pad(found, listPadding + up, found.getPaddingBottom());
        // The inbox's list takes the room at the top of its content instead, so its first rows stay below the bar.
        if (inbox) inboxRoom(found, up);
        if (found instanceof ViewGroup) ((ViewGroup) found).setClipToPadding(false);
        listFaded = found.isVerticalFadingEdgeEnabled();
        if (listFaded) found.setVerticalFadingEdgeEnabled(false);
        messagesClip = content.getClipBounds();
        messages = content;
        list = found;
        pulled = pull;
        by = up;
        gap = top != null ? status : 0;
        // The inbox's list already runs down behind the tab bar.
        View stretch = inbox || failedDown || (lazy && !composeReady()) ? null : stretchable(found, content);
        if (stretch != null) {
            unclipBetween(stretch, content, true);
            stretched = stretch;
            stretchedMargin = ((ViewGroup.MarginLayoutParams) stretch.getLayoutParams()).bottomMargin;
            listBottomPadding = found.getPaddingBottom();
            reachDown(stretch, found, content);
        }
        before = under;
        if (!under) clipToBounds(content, beneath);
        if (!described) {
            described = true;
            HookStatus.counted(family(), inbox ? INBOX_UNDER : UNDER);
            String stretching = inbox ? "its content padded " + topRoom + "dp more at the top"
                    : stretch == null ? "nothing to stretch down" : "taken down " + down + " on "
                    + stretch.getClass().getSimpleName() + ", behind the navigation bar " + beneath
                    + (lazy ? ", the Compose list's content padded " + room + "dp more" : "");
            String fade = listFaded ? ", the list's own fade off" : "";
            String pulling = instagrams ? "messages already under the header, " + (headerTop - listTop) + " above its top"
                    : (inbox ? "chats" : "messages") + " pulled up " + up + " on " + pull.getClass().getSimpleName()
                    + (under ? " in " + holder.getClass().getSimpleName() + " before the header" : "");
            Logger.printDebug(() -> name() + pulling + ", behind the status bar " + gap + ", " + stretching
                    + ", cut short by " + cut + fade);
        }
        return gap;
    }

    /**
     * Stretches [stretch], and [found] in it, down to the bottom of [content], or on to the window's bottom when
     * only the navigation bar is below [content], padding the list by as much, or the Compose list's content
     * (#1283). Puts back the margin and padding Instagram set again since. Says how far down it goes.
     */
    private void reachDown(View stretch, View found, View content) {
        if (!(stretch.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) || !(stretch.getParent() instanceof View)) return;
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) stretch.getLayoutParams();
        if (params.bottomMargin != stretchedMargin - down) stretchedMargin = params.bottomMargin;
        if (!lazy && found.getPaddingBottom() != listBottomPadding + down) listBottomPadding = found.getPaddingBottom();
        View parent = (View) stretch.getParent();
        int natural = windowTop(parent) + parent.getHeight() - parent.getPaddingBottom() - stretchedMargin;
        int bottom = windowTop(content) + content.getHeight();
        int below = window.applyAsInt(content) - bottom;
        int under = below > 0 && below <= navigation.applyAsInt(content) + 1 ? below : 0;
        if (under > 0 && !unclippedBelow) {
            View frame = frameBelow(content, bottom + under);
            if (frame != null) {
                unclipBetween(content, frame, true);
                unclippedBelow = true;
            } else {
                under = 0;
            }
        }
        beneath = under;
        int want = Math.max(0, bottom + under - natural);
        if (params.bottomMargin != stretchedMargin - want) {
            params.bottomMargin = stretchedMargin - want;
            relay(stretch, params);
        }
        if (lazy) {
            composeRoom(found, want);
        } else if (found.getPaddingBottom() != listBottomPadding + want) {
            pad(found, found.getPaddingTop(), listBottomPadding + want);
        }
        down = want;
        if (want > 0 && !lazy) {
            STRETCHED.put(found, this);
        } else if (STRETCHED.get(found) == this) {
            STRETCHED.remove(found);
        }
    }

    /** Puts the stretched view's margin and the list's bottom padding, or the Compose list's room, back as Instagram had them. */
    private void letDown() {
        View stretch = stretched;
        if (stretch != null && stretch.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) stretch.getLayoutParams();
            if (params.bottomMargin == stretchedMargin - down) {
                params.bottomMargin = stretchedMargin;
                relay(stretch, params);
            }
        }
        View found = list;
        if (lazy) {
            if (found != null) composeRoom(found, 0);
        } else if (stretch != null && found != null && found.getPaddingBottom() == listBottomPadding + down) {
            pad(found, found.getPaddingTop(), listBottomPadding);
        }
        if (found != null && STRETCHED.get(found) == this) STRETCHED.remove(found);
        stretched = null;
        down = 0;
        beneath = 0;
        room = 0f;
        checkedDown = false;
    }

    /**
     * Whether the messages still run on under [header], putting back what Instagram set again since: a clip on
     * a parent, the list's padding, the pull's margin. False when the header is hidden, or the list didn't go
     * up once laid out, and then the next view up is tried.
     */
    private boolean holds(View header) {
        View pull = pulled;
        View found = list;
        View content = messages;
        if (pull == null || found == null || content == null || !header.isShown() || !found.isAttachedToWindow()
                || !(pull.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return false;
        // Instagram took its list back down below the header: the next frame looks afresh.
        if (theirs && windowTop(found) > windowTop(header) + 1) return false;
        for (ViewGroup group : unclipped) {
            if (group.getClipChildren()) group.setClipChildren(false);
        }
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) pull.getLayoutParams();
        if (!theirs && params.topMargin != pulledMargin - by) {
            pulledMargin = params.topMargin;
            params.topMargin -= by;
            relay(pull, params);
        }
        if (!theirs && !lazy && found.getPaddingTop() != listPadding + by) {
            listPadding = found.getPaddingTop();
            pad(found, listPadding + by, found.getPaddingBottom());
        }
        if (found instanceof ViewGroup && ((ViewGroup) found).getClipToPadding()) ((ViewGroup) found).setClipToPadding(false);
        if (found.isVerticalFadingEdgeEnabled()) {
            listFaded = true;
            found.setVerticalFadingEdgeEnabled(false);
        }
        View stretch = stretched;
        if (stretch != null) {
            reachDown(stretch, found, content);
            if (!checkedDown && !stretch.isLayoutRequested() && !found.isLayoutRequested()) checkDown(stretch);
        }
        if (!before) clipToBounds(content, beneath);
        // Checked once, on the first layout since the pull: an animation moving the list later isn't the parent.
        if (theirs || checked || pull.isLayoutRequested() || found.isLayoutRequested()) return true;
        ViewParent parent = pull.getParent();
        if (parent instanceof View && pull.getTop() == ((View) parent).getPaddingTop() + params.topMargin) {
            checked = true;
            return true;
        }
        skipped++;
        Logger.printDebug(() -> name() + pull.getClass().getSimpleName() + " didn't move, trying the next view up");
        return false;
    }

    /**
     * Checks once, laid out since, that [stretch]'s parent took its bottom margin. One laying it out where it
     * likes leaves the list where Instagram had it at the bottom, while the top stays under the header.
     */
    private void checkDown(View stretch) {
        checkedDown = true;
        ViewParent parent = stretch.getParent();
        if (!(parent instanceof View) || !(stretch.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return;
        int margin = ((ViewGroup.MarginLayoutParams) stretch.getLayoutParams()).bottomMargin;
        View holding = (View) parent;
        if (stretch.getBottom() == holding.getHeight() - holding.getPaddingBottom() - margin) return;
        failedDown = true;
        letDown();
        Logger.printDebug(() -> "Chat glass: " + stretch.getClass().getSimpleName() + " didn't stretch, the list keeps its bottom");
    }

    /** Puts everything back as Instagram had it, leaving what Instagram set itself since. */
    void retreat() {
        letDown();
        if (inbox) inboxRoom(list, 0);
        unclippedBelow = false;
        View pull = pulled;
        if (!theirs && pull != null && pull.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) pull.getLayoutParams();
            if (params.topMargin == pulledMargin - by) {
                params.topMargin = pulledMargin;
                relay(pull, params);
            }
        }
        View found = list;
        if (found != null) {
            if (!theirs && !lazy && found.getPaddingTop() == listPadding + by) pad(found, listPadding, found.getPaddingBottom());
            if (found instanceof ViewGroup) ((ViewGroup) found).setClipToPadding(listClipped);
            if (listFaded) found.setVerticalFadingEdgeEnabled(true);
        }
        listFaded = false;
        View content = messages;
        if (content != null && pull != null) content.setClipBounds(messagesClip);
        for (ViewGroup group : unclipped) GlassReach.clipAgain(group);
        unclipped.clear();
        checked = false;
        pulled = null;
        list = null;
        messages = null;
        messagesClip = null;
        by = 0;
        gap = 0;
        theirs = false;
        before = false;
        lazy = false;
    }

    /**
     * The view after [index] in [source] with the messages' id, showing, or null. The Messages inbox's frame can sit
     * elsewhere beside its bar too (#1285): inside a view after the bar, or before the bar, drawn under it, directly in
     * [source] or inside a view there.
     */
    @Nullable
    private View messagesIn(ViewGroup source, int index) {
        if (messagesId == 0 || (listId == 0 && lazyListId == 0)) return null;
        for (int i = index + 1, n = source.getChildCount(); i < n; i++) {
            View child = source.getChildAt(i);
            if (child.getId() == messagesId && child.isShown()) return child;
        }
        if (!inbox) return null;
        for (int i = index + 1, n = source.getChildCount(); i < n; i++) {
            View found = shownIn(source.getChildAt(i));
            if (found != null) return found;
        }
        for (int i = index - 1; i >= 0; i--) {
            View found = shownIn(source.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    /** The view with the messages' id in [view], [view] itself included, showing, or null. */
    @Nullable
    private View shownIn(View view) {
        View found = view.findViewById(messagesId);
        return found != null && found.isShown() ? found : null;
    }

    /** Each view directly in [source] but its [index]th, its class and where it starts and ends, for the debug log. */
    static String beside(ViewGroup source, int index) {
        StringBuilder found = new StringBuilder();
        for (int i = 0, n = source.getChildCount(); i < n; i++) {
            if (i == index) continue;
            View child = source.getChildAt(i);
            found.append(i).append(' ').append(child.getClass().getSimpleName()).append(' ').append(child.getTop())
                    .append(" to ").append(child.getBottom()).append(child.isShown() ? "" : " hidden").append(", ");
        }
        return found.length() == 0 ? "nothing" : found.toString();
    }

    /**
     * The view from [list] up to, not counting, [content] that a FrameLayout lays out filling it from its top, past
     * the first [skip] of them, or null when there's none left. Only through FrameLayouts: pulled up in any other
     * parent, a view could take the ones laid out beside it, a banner over the messages, up under the header too.
     */
    @Nullable
    static View pullable(View list, View content, int skip) {
        View at = list;
        for (int depth = 0; depth < PULL_DEPTH && at != content; depth++) {
            ViewParent up = at.getParent();
            if (!(up instanceof FrameLayout) || !(at.getLayoutParams() instanceof FrameLayout.LayoutParams)) return null;
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) at.getLayoutParams();
            boolean fromTop = params.gravity == -1 || (params.gravity & Gravity.VERTICAL_GRAVITY_MASK) == Gravity.TOP;
            if (params.height == ViewGroup.LayoutParams.MATCH_PARENT && fromTop && skip-- == 0) return at;
            at = (View) up;
        }
        return null;
    }

    /**
     * The parent of [header] at the window's top, when [header] starts [status] below it and every view between
     * them is laid out from their parent's top. Null otherwise.
     */
    @Nullable
    private static View frameAbove(View header, int status) {
        View view = header;
        for (int depth = 0; depth < DEPTH + GlassTopBar.HOST_DEPTH; depth++) {
            ViewParent up = view.getParent();
            if (!(up instanceof ViewGroup)) return null;
            view = (View) up;
            int top = windowTop(view);
            if (top == 0) return view;
            if (top != status) return null;
        }
        return null;
    }

    /** Every parent from [from]'s up to [top], [top] too, stops clipping. */
    private void unclipBetween(View from, View top) {
        unclipBetween(from, top, false);
    }

    /** {@link #unclipBetween(View, View)}, and with [bottom], each with bottom padding lets the list draw over it too. */
    private void unclipBetween(View from, View top, boolean bottom) {
        for (View at = (View) from.getParent(); at instanceof ViewGroup; at = (View) at.getParent()) {
            ViewGroup group = (ViewGroup) at;
            if (!unclipped.contains(group)) {
                unclipped.add(group);
                GlassReach.stopClipping(group);
            }
            if (bottom && group.getPaddingBottom() > 0 && group.getClipToPadding()) group.setClipToPadding(false);
            if (at == top || !(at.getParent() instanceof View)) break;
        }
    }

    /**
     * The view holding the messages, down to the bottom of [list]'s parent, that a FrameLayout lays out filling it,
     * from [list] up to, not counting, [content]: stretched down, it takes the list down with it. Null when the list
     * isn't laid out like that.
     */
    @Nullable
    static View stretchable(View list, View content) {
        int bottom = windowTop(list) + list.getHeight();
        View found = null;
        View at = list;
        for (int depth = 0; depth < PULL_DEPTH && at != content; depth++) {
            ViewParent up = at.getParent();
            if (!(up instanceof FrameLayout) || !(at.getLayoutParams() instanceof FrameLayout.LayoutParams)) break;
            if (at.getLayoutParams().height != ViewGroup.LayoutParams.MATCH_PARENT || windowTop(at) + at.getHeight() != bottom) break;
            found = at;
            at = (View) up;
        }
        return found;
    }

    /** The parent of [content] reaching down to [bottom] in the window, or null. */
    @Nullable
    private static View frameBelow(View content, int bottom) {
        View view = content;
        for (int depth = 0; depth < DEPTH + GlassTopBar.HOST_DEPTH; depth++) {
            ViewParent up = view.getParent();
            if (!(up instanceof ViewGroup)) return null;
            view = (View) up;
            if (windowTop(view) + view.getHeight() >= bottom) return view;
        }
        return null;
    }

    /** Keeps [content] drawing inside its own bounds, and [beneath] more below them, wherever the list in it runs. */
    private static void clipToBounds(View content, int beneath) {
        int wide = content.getWidth();
        int tall = content.getHeight() + beneath;
        Rect now = content.getClipBounds();
        if (now != null && now.left == 0 && now.top == 0 && now.right == wide && now.bottom == tall) return;
        content.setClipBounds(new Rect(0, 0, wide, tall));
    }

    private static int windowTop(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return at[1];
    }
}
