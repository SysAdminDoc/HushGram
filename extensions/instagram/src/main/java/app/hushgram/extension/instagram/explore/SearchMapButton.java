/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewStub;
import android.widget.ImageView;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.ToIntBiFunction;

import app.hushgram.extension.instagram.download.FeedDownloadButton;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * A map button on the Search tab's top bar, for the Map button on Search switch (#953).
 *
 * <p>The patch hands the bar to {@link #bind} as Instagram binds it to the Search tab, with the
 * session it binds it for, and {@link #place} runs right after the bind. The bar has two spare
 * slots for buttons Instagram shows to some accounts, the Saved bookmark and a sports button, each
 * a ViewStub until Instagram fills it. The button goes in the first one still empty, so it sits
 * where Instagram's own buttons sit. Instagram finds those slots by id whether they're filled or
 * not, so one Instagram wants later takes the button over, and the button goes to the other slot
 * at the next bind.
 *
 * <p>A tap opens Instagram's own map through the stub {@link #openMap}, which the patch writes to
 * call the map launcher Instagram's location pages and Saved call, with Instagram's own default
 * map query. Instagram builds the map's arguments and opens it like it does from those places. The
 * map asks for location permission itself when it wants it. When it doesn't open, a toast says so.
 *
 * <p>With the switch off or HushGram paused the button is hidden at the next bind or when settings
 * close. A tap while paused does nothing. The bar goes on to {@link SearchBoxRoom} after each bind and
 * when settings close, for Room above the search bar (#1218). Nothing in here throws.
 */
public final class SearchMapButton {
    private SearchMapButton() { }

    static final String ROUTE = FamilyNames.SEARCH_MAP;
    static final String PLACED = "Search map button placed";
    static final String NO_SLOT = "Search map button not placed, no free slot on the bar";
    static final String OPENED = "Search map button opened Instagram's map";
    static final String NOT_OPENED = "Search map button found no map to open";

    /** The bar's spare slots, in the order the button takes them. */
    static final String[] SLOTS = {"explore_action_bar_secondary_button_stub", "explore_action_bar_sports_button_stub"};

    /** Instagram's map glyphs, newest first. */
    static final String[] ICONS = {"instagram_location_map_pano_outline_24", "instagram_location_map_outline_24"};

    /** Stand ins for the slot ids and the patched stub in tests, or null for the real ones. */
    @Nullable
    static volatile int[] slotsForTests;
    @Nullable
    static volatile ToIntBiFunction<Object, Object> openForTests;

    /** The session each bar was bound for, held weakly: a closed Search tab isn't kept for this. */
    private static final Map<View, Object> SESSIONS = new WeakHashMap<>();

    /** The button placed on each bar, with the label it was given. */
    private static final Map<View, Owned> OWNED = new WeakHashMap<>();

    @Nullable
    private static volatile WeakReference<View> lastBar;

    private static final class Owned {
        final WeakReference<ImageView> button;
        final CharSequence label;
        boolean hidden;

        Owned(ImageView button, CharSequence label) {
            this.button = new WeakReference<>(button);
            this.label = label;
        }
    }

    /**
     * Called first thing as Instagram binds the Search tab's top bar [bar] for [fragment] and
     * [activity] with [session]. Notes the session and places the button after the bind. Never throws.
     */
    public static void bind(Object bar, Object fragment, Object activity, Object session) {
        try {
            HookStatus.invoked(ROUTE);
            if (!(bar instanceof View)) return;
            View view = (View) bar;
            if (session != null) {
                synchronized (SESSIONS) {
                    SESSIONS.put(view, session);
                }
            }
            lastBar = new WeakReference<>(view);
            view.post(() -> {
                place(view);
                SearchBoxRoom.place(view);
            });
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "map button bind", failure);
        }
    }

    /** Settings closed: shows or hides the button on the last bar bound, as the switch now says. */
    public static void settingsClosed() {
        try {
            WeakReference<View> last = lastBar;
            View bar = last != null ? last.get() : null;
            if (bar != null && bar.isAttachedToWindow()) {
                bar.post(() -> {
                    place(bar);
                    SearchBoxRoom.place(bar);
                });
            }
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "map button", failure);
        }
    }

    /** Puts the button in a free slot, shows the one there, or hides it, as the switch and Pause say. Never throws. */
    static void place(View bar) {
        try {
            if (bar == null) return;
            boolean wanted = Utils.settingsReady() && !HushgramPause.isPaused() && Settings.SEARCH_MAP_BUTTON.get();
            Owned owned = ownedOn(bar);
            ImageView existing = owned != null ? owned.button.get() : null;
            if (existing != null) {
                owned.hidden = !wanted;
                int visibility = wanted ? View.VISIBLE : View.GONE;
                if (existing.getVisibility() != visibility) existing.setVisibility(visibility);
                return;
            }
            if (!wanted) return;
            ImageView button = takeSlot(bar);
            if (button == null) {
                HookStatus.counted(ROUTE, NO_SLOT);
                return;
            }
            CharSequence label = dress(button);
            synchronized (OWNED) {
                OWNED.put(bar, new Owned(button, label));
            }
            HookStatus.counted(ROUTE, PLACED);
            Logger.printDebug(() -> "Explore: the map button is on the Search tab's bar");
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "map button", failure);
            Logger.printException(() -> "Explore: could not put the map button on the Search tab's bar", failure);
        }
    }

    /** The tap: opens Instagram's map, or says it didn't. Does nothing while paused. Never throws. */
    static void press(View view) {
        try {
            if (!Utils.settingsReady() || HushgramPause.isPaused()) return;
            if (!Settings.SEARCH_MAP_BUTTON.get()) {
                view.setVisibility(View.GONE);
                return;
            }
            Activity activity = activityOf(view.getContext());
            Object session = sessionFor(view);
            if (activity == null || session == null || open(activity, session) == 0) {
                HookStatus.counted(ROUTE, NOT_OPENED);
                Utils.showToastLong(L10n.t("Instagram's map didn't open."));
                return;
            }
            HookStatus.counted(ROUTE, OPENED);
            Logger.printDebug(() -> "Explore: the map button opened Instagram's map");
        } catch (Throwable failure) {
            HookStatus.threw(ROUTE, "map button tap", failure);
            Logger.printException(() -> "Explore: Instagram's map didn't open", failure);
            Utils.showToastLong(L10n.t("Instagram's map didn't open."));
        }
    }

    private static int open(Activity activity, Object session) {
        ToIntBiFunction<Object, Object> stand = openForTests;
        return stand != null ? stand.applyAsInt(activity, session) : openMap(activity, session);
    }

    /**
     * Opens Instagram's map over [activity], a FragmentActivity, for [session], a UserSession, the
     * way Instagram's own entry points open it. 1 when it asked Instagram's map launcher, 0
     * otherwise. A stub: the patch writes its body. Answers 0 unpatched.
     */
    public static int openMap(Object activity, Object session) {
        return 0;
    }

    /** The button on [bar], or null. One Instagram took back for a button of its own is let go, and shown again if it was hidden here. */
    @Nullable
    private static Owned ownedOn(View bar) {
        Owned owned;
        synchronized (OWNED) {
            owned = OWNED.get(bar);
        }
        if (owned == null) return null;
        ImageView button = owned.button.get();
        if (button != null && TextUtils.equals(button.getContentDescription(), owned.label)) return owned;
        synchronized (OWNED) {
            OWNED.remove(bar);
        }
        if (button != null && owned.hidden && button.getVisibility() == View.GONE) button.setVisibility(View.VISIBLE);
        return null;
    }

    /**
     * Fills the first slot of [bar] still a ViewStub and hands back the image it made, or null when
     * none is free. The view keeps the stub's id, so Instagram finds it where it looks for its own.
     */
    @Nullable
    private static ImageView takeSlot(View bar) {
        for (int id : slotIds(bar.getContext())) {
            if (id == 0) continue;
            View slot = bar.findViewById(id);
            if (!(slot instanceof ViewStub)) continue;
            View made = ((ViewStub) slot).inflate();
            if (made.getId() != id) made.setId(id);
            if (made instanceof ImageView) return (ImageView) made;
            made.setVisibility(View.GONE);
        }
        return null;
    }

    private static int[] slotIds(Context context) {
        int[] forTests = slotsForTests;
        if (forTests != null) return forTests;
        int[] ids = new int[SLOTS.length];
        String owner = Utils.resourcePackage(context);
        for (int i = 0; i < SLOTS.length; i++) ids[i] = context.getResources().getIdentifier(SLOTS[i], "id", owner);
        return ids;
    }

    /** Gives [button] the map glyph, the padding Instagram gives its buttons in these slots, and the tap. Returns its label. */
    private static CharSequence dress(ImageView button) {
        Context context = button.getContext();
        Drawable icon = icon(context);
        icon.setTint(FeedDownloadButton.iconColor(context));
        button.setImageDrawable(icon);
        button.setPaddingRelative(dp(context, 12), button.getPaddingTop(), 0, button.getPaddingBottom());
        button.setVisibility(View.VISIBLE);
        button.setClickable(true);
        button.setFocusable(true);
        button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        if (button.getBackground() == null) {
            TypedValue ripple = new TypedValue();
            if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
                    && ripple.resourceId != 0) {
                button.setBackgroundResource(ripple.resourceId);
            }
        }
        CharSequence label = L10n.t("Map");
        button.setContentDescription(label);
        button.setOnClickListener(SearchMapButton::press);
        return label;
    }

    /** Instagram's map glyph, or Android's own map icon when this build has none of Instagram's. */
    static Drawable icon(Context context) {
        String owner = Utils.resourcePackage(context);
        for (String name : ICONS) {
            int id = context.getResources().getIdentifier(name, "drawable", owner);
            if (id == 0) continue;
            Drawable found = context.getDrawable(id);
            if (found != null) return found.mutate();
        }
        return context.getDrawable(android.R.drawable.ic_dialog_map).mutate();
    }

    @Nullable
    private static Object sessionFor(View button) {
        synchronized (SESSIONS) {
            for (ViewParent at = button.getParent(); at instanceof View; at = at.getParent()) {
                Object session = SESSIONS.get(at);
                if (session != null) return session;
            }
        }
        return null;
    }

    /** The activity [context] is, or wraps, or null. */
    @Nullable
    private static Activity activityOf(@Nullable Context context) {
        Context at = context;
        for (int depth = 0; at != null && depth < 16; depth++) {
            if (at instanceof Activity) return (Activity) at;
            if (!(at instanceof ContextWrapper)) return null;
            at = ((ContextWrapper) at).getBaseContext();
        }
        return null;
    }

    private static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }
}
