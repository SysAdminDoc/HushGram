/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.content.Context;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Keeps the name on a story readable when HushGram's buttons crowd its header (#1052).
 *
 * <p>The name and the time sit in the header's text box, and the buttons in the row to its right
 * ({@link StoryDownloadButton#CONTAINER}) take their width first: Instagram gives the box whatever the
 * row leaves. Download, Mark as seen, Copy text and the Speed button each add a 48dp box there, and
 * the mentions pill its "@1 mention", so with a few of them on, and the long time Show a story's exact
 * time writes, the name was cut down to a dot or three, on a 1080 px phone too.
 *
 * <p>Each button HushGram puts in the row is noted here, and the row and its header are looked at
 * after each of their layouts. The room the name's line asks for is measured from its text, so it
 * doesn't depend on how the row is laid out now. While the text box would be narrower than that, or
 * than {@link #ROOM_DP}, with every button at its full size, HushGram's icon buttons take
 * {@link #COMPACT_DP} of the row's width instead of 48dp, which still fits their 24dp icons. If the
 * name still wouldn't show whole, the mentions pill in the row says "@1" instead of "@1 mention".
 * Each goes back once the box would hold the name with it, so a header doesn't switch back and
 * forth. Instagram's own buttons and the Speed button's text keep their size. Nothing here hides a
 * button. Never throws.
 *
 * <p>Instagram can draw the name and the time as one Compose row ({@link #COMPOSE_ROW}, an id every
 * 460 build holds and looks up), as it did on the S22 in #1052, with no name view to measure. That
 * row is as wide as what it says until the box holds it to the box's own width, and then Compose
 * cuts the name, so a row filling its box asks for more than the box has, and any other row for its
 * own width. Reading only the name view, the room asked for was 0, and on the S22 the pill kept
 * "@1 mention" while the name went to "..." on each video story, where the Speed button's 1x takes
 * its place in the row.
 */
final class StoryNameRoom {
    /** The header's box holding the name and the time, under the name Instagram's resources give it. */
    static final String TEXT = "reel_viewer_text_container";

    /** The Compose row in that box holding the name and the time, where Instagram draws them with Compose. */
    static final String COMPOSE_ROW = "reel_viewer_title_row_compose";

    /** How wide the text box has to be, in dp, before HushGram's buttons take their full boxes. */
    static final int ROOM_DP = 200;

    /** The full box of each of HushGram's header buttons, and the narrow one, in dp. */
    static final int FULL_DP = 48;
    static final int COMPACT_DP = 32;

    /** How much room past the name's own, in dp, the pill waits for before its long label comes back. */
    static final int SLACK_DP = 2;

    /** What the diagnostic report counts each time a header's buttons were made narrower. */
    static final String COUNT = "story headers given room for the name";

    private static final String HOOK = "story name room";
    private static final ResourceIdCache IDS = new ResourceIdCache();
    private static final Set<View> OURS = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<View> WATCHED = Collections.newSetFromMap(new WeakHashMap<>());
    /** The room each row's name was last seen to need while cut short, for a text box this can't measure. */
    private static final Map<View, Cut> CUTS = new WeakHashMap<>();
    private static volatile boolean logged;

    private static final View.OnLayoutChangeListener LAID_OUT =
            (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                if (view instanceof LinearLayout) view.post(() -> fit((LinearLayout) view));
            };

    /** A name seen cut short, and how wide its text box had to be to show it. */
    private static final class Cut {
        final String name;
        final int need;

        Cut(String name, int need) {
            this.name = name;
            this.need = need;
        }
    }

    private StoryNameRoom() {
    }

    /** HushGram just put [button] in the header's [row]: it counts as one of ours, and the row is looked at from now on. */
    static void added(LinearLayout row, View button) {
        try {
            OURS.add(button);
            watch(row);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, HOOK, failure);
        }
    }

    /**
     * [row] in a story's header holds something of HushGram's: it's looked at after its layouts, and
     * after its header's, since a new name lays the header out again without moving the row.
     */
    static void watch(LinearLayout row) {
        try {
            if (!WATCHED.add(row)) return;
            row.addOnLayoutChangeListener(LAID_OUT);
            ViewParent parent = row.getParent();
            if (!(parent instanceof View)) return;
            WeakReference<LinearLayout> held = new WeakReference<>(row);
            ((View) parent).addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                LinearLayout watched = held.get();
                if (watched != null && watched.getParent() == view) view.post(() -> fit(watched));
            });
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, HOOK, failure);
        }
    }

    /**
     * Gives HushGram's icon buttons in [row] their narrow or their full box, and the mentions pill
     * there its short or its whole label, whichever the name beside the row needs now, and lays the
     * row out again when that changed. True when it changed.
     */
    static boolean fit(LinearLayout row) {
        try {
            View text = text(row);
            if (text == null || text.getWidth() <= 0) return false;
            // A change waiting for its layout would be measured twice, so the next layout's look decides.
            if (row.isLayoutRequested() || text.isLayoutRequested()) return false;
            float density = row.getResources().getDisplayMetrics().density;
            int full = Math.round(FULL_DP * density);
            int compact = Math.round(COMPACT_DP * density);
            int room = Math.round(ROOM_DP * density);

            List<View> icons = new ArrayList<>();
            boolean narrowed = false;
            StoryMentions.Pill pill = null;
            for (int i = 0; i < row.getChildCount(); i++) {
                View child = row.getChildAt(i);
                if (child.getVisibility() == View.GONE) continue;
                if (child instanceof StoryMentions.Pill && ((StoryMentions.Pill) child).topBarLabel != null) {
                    pill = (StoryMentions.Pill) child;
                    continue;
                }
                if (!(child instanceof ImageView) || !OURS.contains(child)) continue;
                if (!(child.getLayoutParams() instanceof LinearLayout.LayoutParams)) continue;
                icons.add(child);
                if (child.getLayoutParams().width == compact) narrowed = true;
            }
            if (icons.isEmpty() && pill == null) return false;

            // How wide the box would be with every button at its full size and the pill's whole label.
            int iconsGive = (full - compact) * icons.size();
            int pillGives = pill != null && pill.shortForName ? Math.max(0, whole(pill) - pill.getWidth()) : 0;
            int wouldBe = text.getWidth() - (narrowed ? iconsGive : 0) - pillGives;
            int need = need(row, text);

            boolean narrow = wouldBe < room || wouldBe < need;
            // Only then, if the name still wouldn't show whole, does the pill say less.
            int box = wouldBe + (narrow ? iconsGive : 0);
            boolean shorten = pill != null && !pill.shortLabel().equals(pill.topBarLabel)
                    && box < need + (pill.shortForName ? Math.round(SLACK_DP * density) : 0);

            int width = narrow ? compact : full;
            boolean changed = false;
            boolean gaveWay = false;
            for (View icon : icons) {
                ViewGroup.LayoutParams params = icon.getLayoutParams();
                if (params.width == width) continue;
                params.width = width;
                icon.setLayoutParams(params);
                changed = true;
                gaveWay |= narrow;
            }
            if (pill != null && pill.shortForName != shorten) {
                pill.shortForName = shorten;
                pill.setText(pill.topBarText());
                changed = true;
                gaveWay |= shorten;
            }
            if (!changed) return false;
            if (gaveWay) {
                HookStatus.counted(FamilyNames.STORY_DOWNLOAD, COUNT);
                if (!logged) {
                    logged = true;
                    Logger.printDebug(() -> "Story header: narrower buttons so the name has room");
                }
            }
            row.requestLayout();
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, HOOK, failure);
            return false;
        }
    }

    /** The pill's width with its whole label. */
    private static int whole(StoryMentions.Pill pill) {
        return (int) Math.ceil(Layout.getDesiredWidth(pill.topBarLabel, pill.getPaint()))
                + pill.getCompoundPaddingLeft() + pill.getCompoundPaddingRight();
    }

    /**
     * How wide [text] has to be for the name's line to show whole, measured from what the line
     * says rather than how it's laid out now, or 0 when the name isn't there.
     */
    private static int need(LinearLayout row, View text) {
        int id = StoryMentions.titleId(text.getContext());
        View found = id == 0 || !(text instanceof ViewGroup) ? null : text.findViewById(id);
        if (!(found instanceof TextView) || found.getVisibility() != View.VISIBLE) return composeNeed(text);
        TextView title = (TextView) found;
        CharSequence name = title.getText();
        if (name == null || name.length() == 0) return 0;

        int wanted;
        View at;
        ViewParent parent = title.getParent();
        if (parent instanceof LinearLayout && ((LinearLayout) parent).getOrientation() == LinearLayout.HORIZONTAL) {
            // The name's line: the name, the time and whatever else sits beside them.
            LinearLayout line = (LinearLayout) parent;
            wanted = line.getPaddingLeft() + line.getPaddingRight();
            for (int i = 0; i < line.getChildCount(); i++) {
                View child = line.getChildAt(i);
                if (child.getVisibility() == View.GONE || child instanceof StoryMentions.Pill) continue;
                wanted += wants(child) + margins(child);
            }
            at = line;
        } else {
            wanted = wants(title);
            at = title;
        }
        while (at != text) {
            wanted += margins(at);
            ViewParent up = at.getParent();
            if (!(up instanceof View)) return 0;
            at = (View) up;
            wanted += at.getPaddingLeft() + at.getPaddingRight();
        }

        // A box laid out some other way can still show the name cut short, so how short is kept for that name.
        String key = name.toString();
        float whole = Layout.getDesiredWidth(name, title.getPaint())
                + title.getCompoundPaddingLeft() + title.getCompoundPaddingRight();
        int missing = (int) Math.ceil(whole) - title.getWidth();
        if (title.isLaidOut() && missing > 1) {
            int cut = text.getWidth() + missing;
            Cut seen = CUTS.get(row);
            if (seen == null || !seen.name.equals(key) || seen.need < cut) CUTS.put(row, new Cut(key, cut));
        }
        Cut seen = CUTS.get(row);
        return seen != null && seen.name.equals(key) ? Math.max(wanted, seen.need) : wanted;
    }

    /**
     * How wide [text] has to be for the name in its Compose row to show whole, or 0 with no such
     * row. The row wraps what it says, so one as wide as the box allows has its name cut, and asks
     * for a pixel more than the box has. Any other row asks for its own width.
     */
    private static int composeNeed(View text) {
        if (!(text instanceof ViewGroup)) return 0;
        int id = IDS.resolve(text.getResources(), Utils.resourcePackage(text.getContext()), COMPOSE_ROW, false);
        View compose = id == 0 ? null : text.findViewById(id);
        if (compose == null || compose.getVisibility() != View.VISIBLE || compose.getWidth() <= 0) return 0;
        int wanted = compose.getWidth();
        View at = compose;
        while (at != text) {
            wanted += margins(at);
            ViewParent up = at.getParent();
            if (!(up instanceof View)) return 0;
            at = (View) up;
            wanted += at.getPaddingLeft() + at.getPaddingRight();
        }
        return wanted >= text.getWidth() ? text.getWidth() + 1 : wanted;
    }

    /** How wide [view] asks to be: a text's whole line, or what it measured. */
    private static int wants(View view) {
        if (view instanceof TextView) {
            TextView label = (TextView) view;
            CharSequence words = label.getText();
            float width = words == null ? 0 : Layout.getDesiredWidth(words, label.getPaint());
            return (int) Math.ceil(width) + label.getCompoundPaddingLeft() + label.getCompoundPaddingRight();
        }
        return view.getMeasuredWidth();
    }

    private static int margins(View view) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (!(params instanceof ViewGroup.MarginLayoutParams)) return 0;
        ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) params;
        return margins.leftMargin + margins.rightMargin;
    }

    /** The text box beside [row], in the header holding both, or null. */
    @Nullable
    private static View text(LinearLayout row) {
        ViewParent parent = row.getParent();
        if (!(parent instanceof ViewGroup)) return null;
        Context context = row.getContext();
        int id = IDS.resolve(row.getResources(), Utils.resourcePackage(context), TEXT, false);
        return id == 0 ? null : ((ViewGroup) parent).findViewById(id);
    }

    @VisibleForTesting
    static void putIdForTests(Context context, int id) {
        IDS.putForTests(Utils.resourcePackage(context), TEXT, id);
    }

    @VisibleForTesting
    static void putComposeIdForTests(Context context, int id) {
        IDS.putForTests(Utils.resourcePackage(context), COMPOSE_ROW, id);
    }

    @VisibleForTesting
    static void resetForTests() {
        IDS.clear();
        OURS.clear();
        WATCHED.clear();
        CUTS.clear();
    }
}
