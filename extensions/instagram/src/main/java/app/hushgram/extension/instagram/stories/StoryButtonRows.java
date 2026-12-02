/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;

import app.hushgram.extension.instagram.misc.AccentTheme;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.ResourceIdCache;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Where the Mark as seen and Download buttons sit on a story (#647): in the header's row at the top,
 * as they always have, or with Story buttons at the bottom on, in the row at the bottom right of
 * someone else's story that holds Like and Share, where a thumb reaches them.
 *
 * <p>Both buttons are bound first thing in the story item binder's toolbar bind, before Instagram
 * shows or hides that bottom row for the story, and the holder was last bound for another story. So
 * a bind puts the button where the rows stand then, and posts a look on the button that runs once
 * Instagram's bind is done and moves it if the bottom row was shown or hidden since. A story whose
 * bottom row isn't showing (your own, or one with replies off) keeps the button in the header.
 *
 * <p>On your own story or highlight Instagram can leave that row showing with Like and Share hidden in
 * it, over your own toolbar (Activity to More), so a button put there sat on Send and More (#850). The
 * row counts only while it shows Like or Share. Instagram can hide them well after its bind, so a
 * button in the row is looked at again each frame and goes back up the moment they're gone (#964).
 *
 * <p>Both buttons draw in the color Instagram's own icons on a story take: white, or the picked
 * color's shade with Icons in the accent color on (#963).
 */
final class StoryButtonRows {
    /** Instagram's row of buttons at the bottom right of a story, and the Like button's box and Share in it. */
    static final String FOOTER = "toolbar_buttons_container";
    static final String LIKE = "toolbar_like_container";
    static final String SHARE = "toolbar_reshare_button";

    private static final ResourceIdCache IDS = new ResourceIdCache();

    /** The white the buttons draw in, which {@link AccentTheme#storyButton} answers for. */
    private static final ColorStateList WHITE = ColorStateList.valueOf(Color.WHITE);

    static final String FOLLOW_HOOK = "story button in the bottom row";

    /** The look each button in a bottom row gets each frame, by the button. Main thread only. */
    private static final Map<View, Follow> FOLLOWS = new WeakHashMap<>();

    private StoryButtonRows() {
    }

    /** A button's icon drawn in code, in a color it can be told. */
    interface Colored {
        /** Draws the icon's lines in [color], keeping the alpha they're drawn with. */
        void color(int color);
    }

    /**
     * Draws [button]'s icon in the color Instagram's own icons on a story take (#963): white, or with
     * Icons in the accent color on, the picked color's shade, as the heart and the three dots get it.
     */
    static void color(ImageView button) {
        Drawable icon = button.getDrawable();
        if (!(icon instanceof Colored)) return;
        ColorStateList shade = AccentTheme.storyButton(WHITE);
        ((Colored) icon).color(shade == null ? Color.WHITE : shade.getDefaultColor());
    }

    /** Whether the buttons go in the bottom row. Reads off while paused or before the settings are read. */
    static boolean byThumb() {
        return Utils.settingsReady() && Settings.STORY_BUTTONS_BY_THUMB.get();
    }

    /**
     * The bottom row of buttons under [root], or null when this story's layout has none. A build
     * without the row's id is reported for [family] while the row is [wanted].
     */
    @Nullable
    static LinearLayout footer(View root, String family, boolean wanted) {
        int id = id(root, FOOTER);
        if (id == 0) {
            if (wanted) HookStatus.missingViewId(family, FOOTER);
            return null;
        }
        View found = root.findViewById(id);
        return found instanceof LinearLayout ? (LinearLayout) found : null;
    }

    /** Whether [view] shows within [root]: it and every parent up to [root] are visible. */
    static boolean shownWithin(View view, View root) {
        View at = view;
        while (at != null) {
            if (at.getVisibility() != View.VISIBLE) return false;
            if (at == root) return true;
            ViewParent parent = at.getParent();
            at = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    /**
     * Whether [footer] shows within [root] with neither Like nor Share showing in it, as on your own
     * story (#850). False when this build names neither, so the row is taken as it shows.
     */
    static boolean bare(LinearLayout footer, View root) {
        if (!shownWithin(footer, root)) return false;
        int like = id(footer, LIKE);
        int share = id(footer, SHARE);
        if (like == 0 && share == 0) return false;
        return !shows(footer, like, root) && !shows(footer, share, root);
    }

    private static boolean shows(LinearLayout row, int id, View root) {
        if (id == 0) return false;
        View found = row.findViewById(id);
        return found != null && shownWithin(found, root);
    }

    /**
     * Puts [button] in the row it belongs in on this story: the bottom row while [byThumb] is on and
     * that row shows Like or Share (or the header has no row and the bottom row is hidden), the
     * header's row otherwise, moving it out of the other row when it's there. With neither, it comes
     * out of the bottom row (#964). [intoHeader] adds a button to the header's row where that button
     * goes. With [recheck], posts the same look on the button for after Instagram's bind. A button
     * left in the bottom row gets the same look each frame while it's there, reporting for [family].
     */
    static void place(View button, View root, @Nullable LinearLayout header, @Nullable LinearLayout footer,
                      boolean byThumb, BiConsumer<LinearLayout, View> intoHeader, boolean recheck, String family) {
        boolean low = byThumb && footer != null && (header == null || shownWithin(footer, root)) && !bare(footer, root);
        LinearLayout target = low ? footer : header;
        if (target == null) {
            if (footer != null && button.getParent() == footer) footer.removeView(button);
            return;
        }
        if (button.getParent() != target) {
            ViewParent old = button.getParent();
            if (old instanceof ViewGroup) ((ViewGroup) old).removeView(button);
            if (low) intoFooter(target, button);
            else intoHeader.accept(target, button);
        }
        if (low) follow(button).watch(root, header, target, intoHeader, family);
        if (recheck && byThumb && footer != null) {
            button.post(() -> place(button, root, header, footer, true, intoHeader, false, family));
        }
    }

    private static Follow follow(View button) {
        Follow follow = FOLLOWS.get(button);
        if (follow == null) {
            follow = new Follow(button);
            FOLLOWS.put(button, follow);
        }
        return follow;
    }

    /**
     * Looks at a button in the bottom row before each frame, and puts it where {@link #place} would
     * once the row stops showing Like and Share (#964). Stops as soon as the button is out of the row.
     * Holds every view weakly, so a recycled page lets go of it.
     */
    private static final class Follow implements ViewTreeObserver.OnPreDrawListener {
        private final WeakReference<View> button;
        private WeakReference<View> root = new WeakReference<>(null);
        private WeakReference<LinearLayout> header = new WeakReference<>(null);
        private WeakReference<LinearLayout> footer = new WeakReference<>(null);
        @Nullable private BiConsumer<LinearLayout, View> intoHeader;
        private String family = "";
        private boolean watching;

        Follow(View button) {
            this.button = new WeakReference<>(button);
        }

        void watch(View root, @Nullable LinearLayout header, LinearLayout footer,
                   BiConsumer<LinearLayout, View> intoHeader, String family) {
            this.root = new WeakReference<>(root);
            this.header = new WeakReference<>(header);
            this.intoHeader = intoHeader;
            this.family = family;
            if (watching && this.footer.get() == footer) return;
            stop();
            this.footer = new WeakReference<>(footer);
            watching = true;
            footer.getViewTreeObserver().addOnPreDrawListener(this);
        }

        private void stop() {
            watching = false;
            LinearLayout row = footer.get();
            if (row == null) return;
            ViewTreeObserver observer = row.getViewTreeObserver();
            if (observer.isAlive()) observer.removeOnPreDrawListener(this);
        }

        @Override
        public boolean onPreDraw() {
            try {
                View view = button.get();
                View page = root.get();
                LinearLayout row = footer.get();
                if (view == null || page == null || row == null || intoHeader == null || view.getParent() != row) {
                    stop();
                    return true;
                }
                if (!bare(row, page)) return true;
                stop();
                place(view, page, header.get(), row, true, intoHeader, false, family);
                // The rows changed, so this frame is laid out again with the button where it went.
                return false;
            } catch (Throwable failure) {
                stop();
                HookStatus.threw(family, FOLLOW_HOOK, failure);
                return true;
            }
        }
    }

    /**
     * Puts [button] before Like in the bottom row, or first when the row has no Like, so Instagram's
     * Like and Share keep their places at the edge. The same 48dp box as in the header, taking 40dp
     * of the row's height.
     */
    static void intoFooter(LinearLayout row, View button) {
        int at = 0;
        int like = id(row, LIKE);
        for (int i = 0; i < row.getChildCount(); i++) {
            if (like != 0 && row.getChildAt(i).getId() == like) {
                at = i;
                break;
            }
        }
        float density = row.getResources().getDisplayMetrics().density;
        int target = Math.round(48 * density);
        int overhang = -Math.round(4 * density);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(target, target);
        params.topMargin = overhang;
        params.bottomMargin = overhang;
        params.gravity = Gravity.CENTER;
        row.addView(button, at, params);
    }

    private static int id(View view, String name) {
        return IDS.resolve(view.getResources(), Utils.resourcePackage(view.getContext()), name, false);
    }

    /** Forgets the ids looked up and the buttons followed. */
    static void resetForTests() {
        IDS.clear();
        FOLLOWS.clear();
    }

    static void putIdForTests(Context context, String name, int id) {
        IDS.putForTests(Utils.resourcePackage(context), name, id);
    }
}
