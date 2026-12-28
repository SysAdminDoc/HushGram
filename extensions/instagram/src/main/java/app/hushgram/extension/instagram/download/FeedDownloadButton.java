/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.LocaleList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.RelativeLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

import app.hushgram.extension.instagram.misc.GlassMenu;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * A Download icon in the action row of a feed post, just left of Save, for "Download button on feed
 * posts" (#97).
 *
 * <p>Instagram binds each post's action row in one method that holds the row's holder, the post's
 * feed state and the post. The patch calls {@link #bind} first thing in it with the holder's Save
 * button, the post, the feed state that knows which carousel page is showing, and the activity.
 * Save's parent is the row that holds it, so the icon is added there beside it: before it in a
 * linear row, to its start in a relative one, and shifted in by Save's width in any other. It takes
 * Save's size, padding and scale type, and the row's primary icon color, so it reads as one of
 * Instagram's own. Nothing sits in the way of the row's other buttons, so hiding Repost or Comments
 * moves nothing of it.
 *
 * <p>A tap saves through {@link VideoDownload#save}, so the file name, the account folder, the
 * quality and the Send downloads to another app switch are the ones the post's menu uses. A carousel
 * asks first: Download saves the page on screen, as its menu row does, and Save all saves every
 * page, as its other row does. With Choose carousel pages on, it also offers Choose pages, the
 * menu's list of pages to tick ({@link CarouselPages}). With Save every page without asking on, a
 * carousel skips the question and saves every page (#190). A press and hold on a video lists the
 * qualities it comes in, and the one tapped saves it at that quality this once ({@link QualityPick},
 * #1135); on anything else a hold does what a tap does.
 *
 * <p>Most of Home draws the same row as components instead: a Litho host that only Instagram's
 * own mounting may add children to (addView on it throws), whose Save button is a component spec
 * built each time the row is composed. There the patch calls {@link #litho} right after Save's
 * spec is made, with the list of buttons Save is about to join, the spec and the row's state. A
 * spec for the Download icon is made from Save's, its modifier keeping Save's size, padding and
 * placement but none of Save's binders or common props ({@link #iconModifier}), with a new id,
 * description and tap, and put in the list ahead of Save, so Instagram lays it out, mounts it and
 * recycles it like its own buttons. The first hook above stays for the rows still bound the old
 * way (#97).
 *
 * <p>Some accounts get the row drawn with Compose instead: one host per row, a frame that takes no
 * child but its Compose view (addView on it throws), with every button inside that one view. The
 * patch calls {@link #composeRowMade} where Instagram makes the preparable that binds such a row,
 * with the functions it reads the post and its feed state through, and {@link #composeRow} where
 * that preparable binds a host. The icon goes in the host beside the Compose view, laid in the way
 * a layout pass adds a child, which the host doesn't refuse: at the row's end one icon step in from
 * Save, in a box no taller than the row, so it never makes the row taller, drawn and touched above
 * the Compose view (#792).
 *
 * <p>The icon goes only on a post a tap would save with the download switches as they are, the
 * check the post's menu makes for its Download and Save all rows ({@link VideoDownload#saves}): a
 * photo with Download feed photos off gets none, in either row (#97). A tap that still finds nothing
 * to save, once a switch has changed since, says so.
 *
 * <p>With Mark what you've saved on, the icon takes the green dot of a post saved before, the way
 * the icon beside a reel does ({@link SavedDot}, #792). The view row wraps its own glyph on each
 * bind. A component row's icon is drawn by Instagram from a glyph id, so the patch calls
 * {@link #rowIcon} in the icon spec's render with the spec's modifier and the drawable it made, and
 * the drawable of a spec this class made for a post is handed back wrapped.
 *
 * <p>Every part fails open. With the switch off, or while paused, the icon is hidden, and a row
 * that can't take it is left as it was.
 */
public final class FeedDownloadButton {
    private static final String SOURCE = "FeedDownloadButton";
    private static final String COUNT_PLACED = "feed button placed";
    private static final String COUNT_REFUSED = "feed button not placed";
    private static final String COUNT_LITHO_PLACED = "feed button placed (litho row)";
    private static final String COUNT_LITHO_REFUSED = "feed button not placed (litho row)";
    private static final String COUNT_COMPOSE_PLACED = "feed button placed (compose row)";
    private static final String COUNT_COMPOSE_REFUSED = "feed button not placed (compose row)";
    private static final String COUNT_TYPE_OFF = "feed button left off a post whose type is switched off";
    private static final String COUNT_ICON_KEPT = "row icon kept at its own size";
    static final String COUNT_HELD = "feed button held for a quality";
    /** Instagram's download glyphs, by resource name since the numbers change; the first one found is used. */
    private static final String[] ICON_NAMES = {"instagram_download_outline_24", "instagram_download_pano_outline_24"};
    /** The theme attribute Instagram colors its action-row icons with; looked up by name since the numbers change. */
    private static final String ICON_COLOR_ATTR = "igds_color_primary_icon";
    private static final int ICON_DP = 24;
    private static final int GAP_DP = 4;
    /** The Compose row's icon box: as tall as the row (46dp, its icons' middles 23dp up) and an icon plus its ripple wide. */
    static final int COMPOSE_BOX_WIDTH_DP = 40;
    static final int COMPOSE_BOX_HEIGHT_DP = 46;
    /**
     * How far the Compose row's icon box sits in from the row's end: Save's middle is 24dp in, the
     * row's icons are 48dp apart, so the box's middle goes 72dp in, half its width past this.
     */
    static final int COMPOSE_END_DP = 52;

    private static volatile boolean logged;
    private static volatile boolean lithoLogged;
    private static volatile boolean composeLogged;
    /** ViewGroup.addViewInLayout, which a Compose host doesn't refuse as it does addView. Found once. */
    private static volatile Method addInLayout;
    private static volatile int lithoId;
    /** What notes a post that came up on screen. Tests stand in. */
    static java.util.function.Consumer<Object> seen = ViewingHistory::post;
    /**
     * Instagram's download glyph, found once since its id can't change while the app runs: 0 until
     * it's looked up, -1 when this build has none. A row composes on every scroll, and the lookup by
     * name is a search through the app's resource table.
     */
    static volatile int glyph;
    /** The icon's description, with the languages it was written for. */
    static volatile Label label;

    /** A description and the languages Instagram ran in when it was written. */
    static final class Label {
        final LocaleList locales;
        final String text;

        Label(LocaleList locales, String text) {
            this.locales = locales;
            this.text = text;
        }
    }

    /** What a tap saves, and what shows the carousel choice. Replaced by tests. */
    interface Actions {
        /** Whether a tap could save anything of [post] with the download switches as they are. */
        boolean saves(Object post);

        List<?> pages(Object post);

        boolean save(Object post, Object itemState, Activity activity);

        void saveAll(Object post, Activity activity);

        void choose(View anchor, Runnable page, Runnable all);

        /** The same question with a third answer, Choose pages, when [some] isn't null. */
        default void choose(View anchor, Runnable page, Runnable all, @Nullable Runnable some) {
            choose(anchor, page, all);
        }

        /** Opens the list of [post]'s carousel pages over [activity]. */
        default void choosePages(Object post, @Nullable Activity activity) {
            VideoDownload.choosePages(post, activity);
        }

        /** Whether a tap's Download of [post], or its page on screen, is a photo with music (#71). */
        default boolean music(Object post, Object itemState) {
            return VideoDownload.music(post, itemState);
        }

        /** Download as video: saves the photo with music as a video. Answers whether it started. */
        default boolean saveAsVideo(Object post, Object itemState, Activity activity) {
            return VideoDownload.saveAsVideo(post, itemState, activity);
        }

        /** Asks Download as video or Download as photo at [anchor], as the Reels viewer does. */
        void chooseMusic(View anchor, Runnable video, Runnable photo);

        void nothing(Context context);

        /**
         * The qualities a hold offers for [post]'s video, or the carousel page's on screen, or none
         * for a photo or a video with only one (#1135).
         */
        default List<DownloadQuality> qualities(Object post, Object itemState) {
            return Collections.emptyList();
        }

        /** Lists [offered] at [anchor]; the one tapped runs [save] at that quality, then [nothing] if it didn't start. */
        default void pickQuality(View anchor, List<DownloadQuality> offered, BooleanSupplier save, Runnable nothing) {
            QualityPick.ask(anchor, offered, save, nothing);
        }

        /** [post]'s own id on Instagram, the one a save's history key holds, or null (#792). */
        @Nullable
        default String mediaId(Object post) {
            return InstagramMedia.mediaId(post);
        }

        /** The own ids of [post]'s carousel pages in order, or null when it isn't a carousel (#792). */
        @Nullable
        default List<String> pageIds(Object post) {
            return SavedDot.pageIds(post);
        }
    }

    static Actions actions = new Actions() {
        @Override public boolean saves(Object post) {
            return VideoDownload.saves(post);
        }

        @Override public List<?> pages(Object post) {
            return post == null ? null : InstagramMedia.carouselMedia(post);
        }

        @Override public boolean save(Object post, Object itemState, Activity activity) {
            return VideoDownload.saveNow(post, itemState, activity);
        }

        @Override public void saveAll(Object post, Activity activity) {
            VideoDownload.saveAll(post, activity);
        }

        @Override public List<DownloadQuality> qualities(Object post, Object itemState) {
            if (!VideoDownload.videos()) return Collections.emptyList();
            Object shown = VideoDownload.shown(post, itemState);
            return VideoDownload.hasVideo(shown) ? QualityPick.offered(shown, true) : Collections.<DownloadQuality>emptyList();
        }

        @Override public void choose(View anchor, Runnable page, Runnable all) {
            choose(anchor, page, all, null);
        }

        @Override public void choose(View anchor, Runnable page, Runnable all, @Nullable Runnable some) {
            PopupMenu menu = new PopupMenu(anchor.getContext(), anchor);
            menu.getMenu().add(0, 0, 0, L10n.t("Download"));
            menu.getMenu().add(0, 1, 1, L10n.t("Save all"));
            if (some != null) menu.getMenu().add(0, 2, 2, L10n.t("Choose pages"));
            menu.setOnMenuItemClickListener(item -> {
                int id = item.getItemId();
                (id == 0 ? page : id == 1 || some == null ? all : some).run();
                return true;
            });
            GlassMenu.pop(menu, anchor);
        }

        @Override public void chooseMusic(View anchor, Runnable video, Runnable photo) {
            PopupMenu menu = new PopupMenu(anchor.getContext(), anchor);
            menu.getMenu().add(0, 0, 0, StoryDownload.label(StoryDownload.Choice.VIDEO));
            menu.getMenu().add(0, 1, 1, StoryDownload.label(StoryDownload.Choice.PHOTO));
            menu.setOnMenuItemClickListener(item -> {
                (item.getItemId() == 0 ? video : photo).run();
                return true;
            });
            GlassMenu.pop(menu, anchor);
        }

        @Override public void nothing(Context context) {
            Feedback.show(context.getApplicationContext(), L10n.t(context, "Nothing to download on this post"), false);
        }
    };

    /**
     * What the component-backed row needs from Instagram's own classes, which the patch writes in
     * as bridges. Replaced by tests.
     */
    interface Litho {
        Object post(Object state);

        Object item(Object state);

        int drawable(Context context);

        /** The parts of Save's modifier in the order they apply, or null when they can't be read. */
        @Nullable
        List<Object> parts(Object save);

        /** Whether a part belongs to Save alone: a binder, or a common prop such as its id, tap or selected state. */
        boolean saveOnly(Object part);

        /** A modifier made of [parts], in order. */
        @Nullable
        Object modifier(List<Object> parts);

        Object icon(Object save, Object modifier, Function1<Object, Object> click, Function1<Object, Object> consume, int id,
                    CharSequence description, int drawable);

        /** The modifier an icon spec keeps, the one its render hands {@link #rowIcon}, or null. */
        @Nullable
        default Object specModifier(Object spec) {
            return lithoModifier(spec);
        }
    }

    static Litho litho = new Litho() {
        @Override public Object post(Object state) {
            return lithoPost(state);
        }

        @Override public Object item(Object state) {
            return lithoItem(state);
        }

        @Override public int drawable(Context context) {
            int known = glyph;
            if (known != 0) return Math.max(known, 0);
            Resources resources = context.getResources();
            int found = 0;
            for (String name : ICON_NAMES) {
                found = resources.getIdentifier(name, "drawable", Utils.resourcePackage(context));
                if (found != 0) break;
            }
            glyph = found != 0 ? found : -1;
            return found;
        }

        @Override public List<Object> parts(Object save) {
            Object modifier = lithoModifier(save);
            if (modifier == null) return null;
            List<Object> parts = new ArrayList<>();
            lithoParts(modifier, new Collect(parts));
            return parts;
        }

        @Override public boolean saveOnly(Object part) {
            return lithoSaveOnly(part) != 0;
        }

        @Override public Object modifier(List<Object> parts) {
            Object modifier = lithoEmpty();
            if (modifier == null) return null;
            for (Object part : parts) modifier = lithoJoin(modifier, part);
            return modifier;
        }

        @Override public Object icon(Object save, Object modifier, Function1<Object, Object> click, Function1<Object, Object> consume,
                                     int id, CharSequence description, int drawable) {
            return lithoIcon(save, modifier, click, consume, id, description, drawable);
        }
    };

    /** The post a row's state keeps. The patch replaces this body. */
    public static Object lithoPost(Object state) {
        return null;
    }

    /** The feed state a row's state keeps, which knows the carousel page on screen. The patch replaces this body. */
    public static Object lithoItem(Object state) {
        return null;
    }

    /** The modifier Instagram's spec for Save keeps. The patch replaces this body. */
    public static Object lithoModifier(Object save) {
        return null;
    }

    /** Hands each part of [modifier] to [visit] in the order they apply. The patch replaces this body. */
    public static void lithoParts(Object modifier, Object visit) {
    }

    /** The modifier with no parts. The patch replaces this body. */
    public static Object lithoEmpty() {
        return null;
    }

    /** [modifier] with [part] added at its end. The patch replaces this body. */
    public static Object lithoJoin(Object modifier, Object part) {
        return null;
    }

    /** 1 when [part] is of one of the two kinds Save's id is made in (binders and common props), else 0. The patch replaces this body. */
    public static int lithoSaveOnly(Object part) {
        return 0;
    }

    /**
     * A spec for the Download icon made from [save], Instagram's spec for Save: its scale type,
     * color and flag, with [modifier] given the id [id], the tap [click], the long press [consume]
     * and the description, and [drawable]. The patch replaces this body.
     */
    public static Object lithoIcon(Object save, Object modifier, Object click, Object consume, int id,
                                   CharSequence description, int drawable) {
        return null;
    }

    /**
     * The bounds an icon of a component row hands its glyph, from [bounds], the box its component
     * got (#840). Litho draws a row icon at the icon's own size, centered by a matrix it works out
     * when it measures the icon. An icon mounted without that matrix gets the whole box instead, and
     * Instagram's glyphs stretch to fill it: Share came out tall and Save wide in a row holding the
     * Download icon, and Save without it on 0.0.23, since Instagram's icons stretch less often with
     * no Download icon too. So whatever the download switches say, while HushGram isn't paused, a box
     * bigger than the icon keeps the glyph at the icon's size in the middle of it. A box the icon
     * fills or overflows, and an icon with no size of its own, are left as they are. The patch calls
     * this first thing in the bounds change of the class Instagram's row icons extend, with [rowIcon]
     * 1 when [icon] is one of them and 0 for any other drawable of that class, so it runs when an icon
     * is mounted, not on every frame. Never throws.
     */
    public static Rect iconBounds(Drawable icon, Rect bounds, int rowIcon) {
        try {
            if (rowIcon == 0 || icon == null || bounds == null || !Utils.settingsReady()
                    || HushgramPause.isPaused()) return bounds;
            int width = icon.getIntrinsicWidth();
            int height = icon.getIntrinsicHeight();
            if (width <= 0 || height <= 0) return bounds;
            if (bounds.width() <= width && bounds.height() <= height) return bounds;
            int keptWidth = Math.min(width, bounds.width());
            int keptHeight = Math.min(height, bounds.height());
            int left = bounds.left + (bounds.width() - keptWidth) / 2;
            int top = bounds.top + (bounds.height() - keptHeight) / 2;
            HookStatus.counted(FamilyNames.VIDEO_DOWNLOAD, COUNT_ICON_KEPT);
            return new Rect(left, top, left + keptWidth, top + keptHeight);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed row icon bounds", failure);
            return bounds;
        }
    }

    /**
     * Called right after Instagram makes the component spec for Save, before it joins [row], the
     * list of the right-hand buttons: [save] is that spec and [state] the row's state. Puts the
     * Download icon's spec in [row] ahead of it. Never throws.
     */
    public static void litho(@Nullable List<Object> row, @Nullable Object save, @Nullable Object state) {
        try {
            if (row == null || save == null || state == null) return;
            // Home and the post viewer draw their rows here, so bind() never sees those posts (#228).
            seen.accept(litho.post(state));
            if (!enabled()) return;
            HookStatus.invoked(FamilyNames.VIDEO_DOWNLOAD);
            if (!actions.saves(litho.post(state))) {
                HookStatus.counted(FamilyNames.VIDEO_DOWNLOAD, COUNT_TYPE_OFF);
                return;
            }
            Object icon = lithoSpec(save, state);
            if (icon == null) {
                HookStatus.counted(FamilyNames.VIDEO_DOWNLOAD, COUNT_LITHO_REFUSED);
                return;
            }
            row.add(icon);
            HookStatus.counted(FamilyNames.VIDEO_DOWNLOAD, COUNT_LITHO_PLACED);
            if (!lithoLogged) {
                lithoLogged = true;
                Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "feed download button added to a component row");
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed download button (litho row)", failure);
        }
    }

    @Nullable
    private static Object lithoSpec(Object save, Object state) {
        Context context = Utils.getContext();
        if (context == null) return null;
        int drawable = litho.drawable(context);
        if (drawable == 0) return null;
        Object modifier = iconModifier(save);
        if (modifier == null) return null;
        Object post = litho.post(state);
        Object item = litho.item(state);
        if (lithoId == 0) lithoId = View.generateViewId();
        Object icon = litho.icon(save, modifier, new Click(post, item), new Hold(post, item), lithoId, description(context), drawable);
        if (icon != null && post != null && SavedDot.wraps()) {
            Object kept = litho.specModifier(icon);
            if (kept != null) {
                synchronized (MARKED) {
                    MARKED.put(kept, post);
                }
            }
        }
        return icon;
    }

    /**
     * The post behind each Download icon spec made while Mark what you've saved was on, by the
     * modifier the spec keeps (#792). A copy Instagram makes of a spec keeps the same modifier.
     * Held weakly, so a spec Instagram lets go of takes its entry with it.
     */
    private static final Map<Object, Object> MARKED = new WeakHashMap<>();

    /**
     * Called in the render of Instagram's row icon spec, for every icon of the row, with the spec's
     * [modifier] and the [icon] drawable it made from its glyph id, which it then mounts. The
     * Download icon of a post gets the drawable back wrapped in {@link SavedDot}, with the dot when
     * the post was saved before and the ring while it's saved. Any other icon, and any icon with both
     * Mark what you've saved and Show progress on the Download icon off, gets [icon] itself. Never throws.
     */
    public static Drawable rowIcon(Object modifier, Drawable icon) {
        try {
            if (icon == null || modifier == null) return icon;
            Object post;
            synchronized (MARKED) {
                if (MARKED.isEmpty()) return icon;
                post = MARKED.get(modifier);
            }
            if (post == null || !SavedDot.wraps()) return icon;
            Context context = Utils.getContext();
            if (context == null) return icon;
            return SavedDot.mark(context, icon, actions.mediaId(post), actions.pageIds(post));
        } catch (Throwable failure) {
            return icon;
        }
    }

    /**
     * "Download" in Instagram's language, written again only when the languages change. L10n reads
     * them from the application's configuration, so the same list is the key here. Burn-in guard
     * knows the reel's Download button by it.
     */
    public static String description(Context context) {
        Context application = context.getApplicationContext();
        LocaleList locales = (application != null ? application : context).getResources().getConfiguration().getLocales();
        Label known = label;
        if (known != null && known.locales.equals(locales)) return known.text;
        String text = L10n.t(context, "Download");
        label = new Label(locales, text);
        return text;
    }

    /** Back to how a fresh start finds it. */
    static void resetForTests() {
        glyph = 0;
        label = null;
        synchronized (MARKED) {
            MARKED.clear();
        }
        synchronized (MADE) {
            MADE.clear();
        }
    }

    /**
     * Save's modifier without what belongs to Save alone, so the icon keeps Save's size, padding and
     * placement and nothing else: not its binders (one registers the view with Instagram's
     * view-interaction tracker as the post's Save, so taps and impressions on Download would be
     * reported as Save), and not its id, tap, long press or selected state (TalkBack would call
     * Download selected on a saved post). Null when Save's parts can't be read, or when none of them
     * reads as Save's own, since then a binder can't be told apart and the row is better left as it is.
     */
    @Nullable
    static Object iconModifier(Object save) {
        List<Object> parts = litho.parts(save);
        if (parts == null) return null;
        List<Object> kept = new ArrayList<>(parts.size());
        for (Object part : parts) {
            if (!litho.saveOnly(part)) kept.add(part);
        }
        if (kept.size() == parts.size()) return null;
        return litho.modifier(kept);
    }

    /** Collects the parts a modifier walk hands out, in order. */
    static final class Collect implements Function1<Object, Object> {
        final List<Object> into;

        Collect(List<Object> into) {
            this.into = into;
        }

        @Override public Object invoke(Object part) {
            into.add(part);
            return null;
        }
    }

    /** A tap on the component icon: what the bound icon's tap does, with the view the tap came from as the anchor. */
    static final class Click implements Function1<Object, Object> {
        final Object post;
        final Object itemState;

        Click(Object post, Object itemState) {
            this.post = post;
            this.itemState = itemState;
        }

        @Override public Object invoke(Object event) {
            try {
                View anchor = viewOf(event);
                Activity activity = activityOf(anchor);
                if (anchor == null && activity != null) anchor = activity.getWindow().getDecorView();
                if (anchor == null) return null;
                tap(anchor, post, itemState, activity);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed download button tap (litho row)", failure);
            }
            return null;
        }
    }

    /**
     * The long press on the component icon: what the bound icon's hold does (#1135). Always taken, so
     * Save's own menu doesn't open from it.
     */
    static final class Hold implements Function1<Object, Object> {
        final Object post;
        final Object itemState;

        Hold(Object post, Object itemState) {
            this.post = post;
            this.itemState = itemState;
        }

        @Override public Object invoke(Object event) {
            try {
                View anchor = viewOf(event);
                Activity activity = activityOf(anchor);
                if (anchor == null && activity != null) anchor = activity.getWindow().getDecorView();
                if (anchor != null) held(anchor, post, itemState, activity);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed download button hold (litho row)", failure);
            }
            return Boolean.TRUE;
        }
    }

    /** The view a click event came from: the event itself, or the first view one of its fields holds. */
    @Nullable
    static View viewOf(@Nullable Object event) {
        if (event == null) return null;
        if (event instanceof View) return (View) event;
        for (Class<?> type = event.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || !View.class.isAssignableFrom(field.getType())) continue;
                try {
                    field.setAccessible(true);
                    Object value = field.get(event);
                    if (value instanceof View) return (View) value;
                } catch (ReflectiveOperationException | RuntimeException unreadable) {
                    // The next field.
                }
            }
        }
        return null;
    }

    /** The activity [view] belongs to, else the one HushGram last saw. */
    @Nullable
    static Activity activityOf(@Nullable View view) {
        if (view != null) {
            Context context = view.getContext();
            while (context instanceof ContextWrapper) {
                if (context instanceof Activity) return (Activity) context;
                context = ((ContextWrapper) context).getBaseContext();
            }
        }
        return Utils.getActivity();
    }

    private FeedDownloadButton() {
    }

    /** The button's tag, and what a tap saves: replaced on every bind, since Instagram reuses a row for another post. */
    private static final class Target {
        Object post;
        Object itemState;
        WeakReference<Activity> activity = new WeakReference<>(null);
    }

    /**
     * Called first thing where Instagram binds a post's action row, with [save], the row's Save
     * button, [post], [itemState], the feed state that holds the carousel page on screen, and the
     * [activity] the row belongs to. Never throws.
     */
    public static void bind(@Nullable View save, @Nullable Object post, @Nullable Object itemState, @Nullable Activity activity) {
        seen.accept(post);
        try {
            if (save == null) return;
            ViewParent parent = save.getParent();
            if (!(parent instanceof ViewGroup)) return;
            ViewGroup row = (ViewGroup) parent;
            ImageView button = existing(row);
            if (!enabled()) {
                hide(button);
                return;
            }
            HookStatus.invoked(FamilyNames.VIDEO_DOWNLOAD);
            if (!actions.saves(post)) {
                // A row Instagram reuses for this post can hold the icon from a post that had one.
                hide(button);
                HookStatus.counted(FamilyNames.VIDEO_DOWNLOAD, COUNT_TYPE_OFF);
                return;
            }
            if (button == null) {
                button = make(save);
                if (!place(row, save, button)) {
                    HookStatus.counted(FamilyNames.VIDEO_DOWNLOAD, COUNT_REFUSED);
                    return;
                }
                HookStatus.counted(FamilyNames.VIDEO_DOWNLOAD, COUNT_PLACED);
                if (!logged) {
                    logged = true;
                    final String where = row.getClass().getName();
                    Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "feed download button placed in " + where);
                }
            }
            point(button, post, itemState, activity);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed download button", failure);
        }
    }

    /** Points [button]'s tap at [post], colors it as the row's icons are, gives it the saved dot when that's on, and shows it. */
    private static void point(ImageView button, Object post, @Nullable Object itemState, @Nullable Activity activity) {
        Target target = (Target) button.getTag();
        target.post = post;
        target.itemState = itemState;
        target.activity = new WeakReference<>(activity);
        Glyph glyph = (Glyph) SavedDot.unwrap(button.getDrawable());
        glyph.color = iconColor(button.getContext());
        Drawable shown = SavedDot.wraps()
                ? SavedDot.mark(button.getContext(), glyph, actions.mediaId(post), actions.pageIds(post)) : glyph;
        if (shown != button.getDrawable()) button.setImageDrawable(shown);
        button.setVisibility(View.VISIBLE);
    }

    private static void hide(@Nullable ImageView button) {
        if (button != null && button.getVisibility() != View.GONE) button.setVisibility(View.GONE);
    }

    /**
     * The functions each Compose row's preparable reads its post through, by the preparable (#792).
     * The preparable is held weakly, and so are the functions, which it keeps alive itself, so an
     * entry never holds up the preparable it's for.
     */
    private static final Map<Object, Made> MADE = new WeakHashMap<>();

    /** What a Compose row's preparable reads its post through: the feed entry, then its post and its feed state. */
    private static final class Made {
        final WeakReference<Function0<?>> source;
        final WeakReference<Function1<Object, ?>> toPost;
        final WeakReference<Function1<Object, ?>> toItem;

        Made(Function0<?> source, Function1<Object, ?> toPost, Function1<Object, ?> toItem) {
            this.source = new WeakReference<>(source);
            this.toPost = new WeakReference<>(toPost);
            this.toItem = new WeakReference<>(toItem);
        }
    }

    /**
     * Called right after Instagram makes the preparable that binds a post's Compose row, with the
     * [preparable], [source], which answers the post's feed entry, and [toPost] and [toItem], which
     * answer that entry's post and its feed state. Kept for {@link #composeRow}. Never throws.
     */
    @SuppressWarnings("unchecked")
    public static void composeRowMade(@Nullable Object preparable, @Nullable Object source, @Nullable Object toPost,
                                      @Nullable Object toItem) {
        try {
            if (preparable == null || !(source instanceof Function0) || !(toPost instanceof Function1)
                    || !(toItem instanceof Function1)) return;
            Made made = new Made((Function0<?>) source, (Function1<Object, ?>) toPost, (Function1<Object, ?>) toItem);
            synchronized (MADE) {
                MADE.put(preparable, made);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed download button (compose row)", failure);
        }
    }

    /**
     * Called right after a Compose row's [preparable] binds [host], the row's host view. Reads the
     * post and its feed state through what {@link #composeRowMade} kept, the way the preparable does
     * on each bind, and puts the Download icon in the host, or hides it there. Never throws.
     */
    public static void composeRow(@Nullable View host, @Nullable Object preparable) {
        try {
            if (!(host instanceof FrameLayout) || preparable == null) return;
            Made made;
            synchronized (MADE) {
                made = MADE.get(preparable);
            }
            if (made == null) return;
            Function0<?> source = made.source.get();
            Function1<Object, ?> toPost = made.toPost.get();
            Function1<Object, ?> toItem = made.toItem.get();
            if (source == null || toPost == null || toItem == null) return;
            Object entry = source.invoke();
            if (entry == null) return;
            Object post = toPost.invoke(entry);
            // These rows are drawn by neither hook above, so neither sees the post (#228).
            seen.accept(post);
            Object itemState;
            try {
                itemState = toItem.invoke(entry);
            } catch (RuntimeException unreadable) {
                // A tap still saves a post; only a carousel's Download loses the page on screen.
                itemState = null;
            }
            onComposeRow((FrameLayout) host, post, itemState);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed download button (compose row)", failure);
        }
    }

    private static void onComposeRow(FrameLayout host, @Nullable Object post, @Nullable Object itemState) {
        ImageView button = existing(host);
        if (!enabled()) {
            hide(button);
            return;
        }
        HookStatus.invoked(FamilyNames.VIDEO_DOWNLOAD);
        if (post == null || !actions.saves(post)) {
            hide(button);
            if (post != null) HookStatus.counted(FamilyNames.VIDEO_DOWNLOAD, COUNT_TYPE_OFF);
            return;
        }
        if (button == null) {
            button = dress(new RowButton(host.getContext()));
            button.setScaleType(ImageView.ScaleType.CENTER);
            if (!layIn(host, button)) {
                HookStatus.counted(FamilyNames.VIDEO_DOWNLOAD, COUNT_COMPOSE_REFUSED);
                return;
            }
            HookStatus.counted(FamilyNames.VIDEO_DOWNLOAD, COUNT_COMPOSE_PLACED);
            if (!composeLogged) {
                composeLogged = true;
                final String where = host.getClass().getName();
                Logger.diagnosticInfo(DiagnosticCategory.DOWNLOADS, SOURCE, () -> "feed download button placed in the Compose row " + where);
            }
        } else if (host.indexOfChild(button) != host.getChildCount() - 1) {
            // Drawn and touched first only while it's the host's last child.
            host.bringChildToFront(button);
        }
        point(button, post, itemState, activityOf(host));
    }

    /**
     * Lays [button] into [host] at the row's end, {@link #COMPOSE_END_DP} in from it and down at its
     * bottom, as a layout pass adds a child: the host refuses addView for anything but its Compose
     * view, and doesn't look at what else it holds. Answers whether it went in.
     */
    private static boolean layIn(FrameLayout host, ImageView button) {
        Context context = host.getContext();
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(context, COMPOSE_BOX_WIDTH_DP),
                dp(context, COMPOSE_BOX_HEIGHT_DP), Gravity.BOTTOM | Gravity.END);
        params.setMarginEnd(dp(context, COMPOSE_END_DP));
        try {
            Method add = addInLayout;
            if (add == null) {
                add = ViewGroup.class.getDeclaredMethod("addViewInLayout", View.class, int.class, ViewGroup.LayoutParams.class, boolean.class);
                add.setAccessible(true);
                addInLayout = add;
            }
            add.invoke(host, button, -1, params, false);
        } catch (ReflectiveOperationException | RuntimeException refused) {
            return false;
        }
        if (button.getParent() != host) return false;
        host.requestLayout();
        host.invalidate();
        return true;
    }

    /**
     * The Download icon of a Compose row. Its box is never taller than the host's other children,
     * so it never makes the row taller than Instagram drew it, and a row Instagram measures at no
     * height, which the host acts on, still measures at none.
     */
    static final class RowButton extends ImageView {
        RowButton(Context context) {
            super(context);
        }

        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            ViewParent parent = getParent();
            if (!(parent instanceof ViewGroup)) return;
            ViewGroup host = (ViewGroup) parent;
            int tallest = 0;
            for (int i = 0; i < host.getChildCount(); i++) {
                View child = host.getChildAt(i);
                if (child != this && child.getVisibility() != GONE) tallest = Math.max(tallest, child.getMeasuredHeight());
            }
            if (getMeasuredHeight() > tallest) setMeasuredDimension(tallest == 0 ? 0 : getMeasuredWidth(), tallest);
        }
    }

    /** Whether the button shows: its switch, and something a tap could save. Paused answers no. */
    static boolean enabled() {
        return Utils.settingsReady() && Settings.FEED_DOWNLOAD_BUTTON.get()
                && (Settings.DOWNLOAD_VIDEOS.get() || Settings.DOWNLOAD_PHOTOS.get());
    }

    /** Whether the button's own switch is on, whatever the download switches say. Paused answers no. */
    private static boolean switchedOn() {
        return Utils.settingsReady() && Settings.FEED_DOWNLOAD_BUTTON.get();
    }

    @Nullable
    static ImageView existing(ViewGroup row) {
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child instanceof ImageView && child.getTag() instanceof Target) return (ImageView) child;
        }
        return null;
    }

    private static ImageView make(View save) {
        ImageView button = dress(new ImageView(save.getContext()));
        button.setScaleType(save instanceof ImageView ? ((ImageView) save).getScaleType() : ImageView.ScaleType.CENTER);
        button.setPaddingRelative(save.getPaddingStart(), save.getPaddingTop(), save.getPaddingEnd(), save.getPaddingBottom());
        return button;
    }

    /** [button] as a Download icon: the glyph, its description, the ripple of Instagram's row icons, the tag, a tap and a hold. */
    private static <T extends ImageView> T dress(T button) {
        Context context = button.getContext();
        button.setImageDrawable(new Glyph(dp(context, ICON_DP)));
        button.setContentDescription(L10n.t(context, "Download"));
        button.setClickable(true);
        button.setFocusable(true);
        button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        TypedValue ripple = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
                && ripple.resourceId != 0) {
            button.setBackgroundResource(ripple.resourceId);
        }
        button.setTag(new Target());
        button.setOnClickListener(FeedDownloadButton::tap);
        button.setOnLongClickListener(FeedDownloadButton::held);
        return button;
    }

    /**
     * Adds [button] to [row] just before [save], in the way the row lays its children out. Answers
     * whether it went in; a row of a kind that isn't known gets the icon shifted in from the end by
     * Save's width, which holds for a frame or a constraint row anchored at its end.
     */
    static boolean place(ViewGroup row, View save, ImageView button) {
        Context context = save.getContext();
        ViewGroup.LayoutParams base = save.getLayoutParams();
        int width = sized(base == null ? 0 : base.width);
        int height = sized(base == null ? 0 : base.height);
        if (row instanceof LinearLayout) {
            LinearLayout.LayoutParams made = new LinearLayout.LayoutParams(width, height);
            if (base instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams from = (LinearLayout.LayoutParams) base;
                made.gravity = from.gravity;
                made.topMargin = from.topMargin;
                made.bottomMargin = from.bottomMargin;
            } else {
                made.gravity = Gravity.CENTER_VERTICAL;
            }
            row.addView(button, row.indexOfChild(save), made);
            return true;
        }
        if (row instanceof RelativeLayout) {
            RelativeLayout.LayoutParams made = new RelativeLayout.LayoutParams(width, height);
            if (base instanceof RelativeLayout.LayoutParams) {
                RelativeLayout.LayoutParams from = (RelativeLayout.LayoutParams) base;
                // Only the rules that place it up and down: the horizontal ones are Save's own.
                int[] rules = from.getRules();
                for (int verb : new int[]{RelativeLayout.ALIGN_PARENT_TOP, RelativeLayout.ALIGN_PARENT_BOTTOM,
                        RelativeLayout.CENTER_VERTICAL, RelativeLayout.ALIGN_TOP, RelativeLayout.ALIGN_BOTTOM,
                        RelativeLayout.ALIGN_BASELINE, RelativeLayout.ABOVE, RelativeLayout.BELOW}) {
                    if (rules[verb] != 0) made.addRule(verb, rules[verb]);
                }
                made.topMargin = from.topMargin;
                made.bottomMargin = from.bottomMargin;
            } else {
                made.addRule(RelativeLayout.CENTER_VERTICAL);
            }
            if (save.getId() == View.NO_ID) save.setId(View.generateViewId());
            made.addRule(RelativeLayout.START_OF, save.getId());
            row.addView(button, made);
            return true;
        }
        if (row instanceof FrameLayout || base instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams from = base instanceof ViewGroup.MarginLayoutParams
                    ? (ViewGroup.MarginLayoutParams) base : null;
            ViewGroup.LayoutParams made = shifted(row, base, width, height, from, dp(context, GAP_DP));
            if (made == null) return false;
            row.addView(button, made);
            return true;
        }
        return false;
    }

    /** A copy of Save's params, moved in from the end by Save's own width, its end margin and a gap. */
    @Nullable
    private static ViewGroup.LayoutParams shifted(ViewGroup row, ViewGroup.LayoutParams base, int width, int height,
                                                  @Nullable ViewGroup.MarginLayoutParams from, int gap) {
        try {
            ViewGroup.LayoutParams made;
            try {
                made = base.getClass().getConstructor(base.getClass()).newInstance(base);
            } catch (ReflectiveOperationException copyless) {
                made = new ViewGroup.MarginLayoutParams(width, height);
            }
            made.width = width;
            made.height = height;
            if (!(made instanceof ViewGroup.MarginLayoutParams)) return null;
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) made;
            int saved = width == ViewGroup.LayoutParams.WRAP_CONTENT ? dp(row.getContext(), ICON_DP) : width;
            margins.setMarginEnd((from == null ? 0 : from.getMarginEnd()) + saved + gap);
            return made;
        } catch (Throwable failure) {
            return null;
        }
    }

    /** A size Save asked for, or wrap content for a stretch or a weight, which this icon doesn't take. */
    private static int sized(int size) {
        return size > 0 ? size : ViewGroup.LayoutParams.WRAP_CONTENT;
    }

    private static void tap(View button) {
        try {
            if (!(button.getTag() instanceof Target)) return;
            Target target = (Target) button.getTag();
            tap(button, target.post, target.itemState, target.activity.get());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed download button tap", failure);
        }
    }

    private static boolean held(View button) {
        try {
            if (!(button.getTag() instanceof Target)) return false;
            Target target = (Target) button.getTag();
            held(button, target.post, target.itemState, target.activity.get());
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed download button hold", failure);
        }
        return true;
    }

    /**
     * What a press and hold does with [post] (#1135): on a video, or a carousel page with one on
     * screen, it lists the qualities that video comes in, and the one tapped saves it at that quality
     * for this save only. Anything with nothing to pick between does what a tap does. Never throws.
     */
    static void held(View anchor, Object post, Object itemState, @Nullable Activity activity) {
        try {
            List<DownloadQuality> offered = enabled() && actions.saves(post)
                    ? actions.qualities(post, itemState) : Collections.emptyList();
            if (offered.isEmpty()) {
                tap(anchor, post, itemState, activity);
                return;
            }
            HookStatus.counted(FamilyNames.VIDEO_DOWNLOAD, COUNT_HELD);
            actions.pickQuality(anchor, offered, () -> actions.save(post, itemState, activity),
                    () -> actions.nothing(contextOf(anchor, activity)));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed download button hold", failure);
        }
    }

    /**
     * What a tap does with [post]: save it, or on a carousel ask which, or save every page when Save
     * every page without asking is on. A post the switches no longer let a tap save, since the icon
     * went on, gets a short note instead. Off or paused, nothing. With Vibrate when you tap Download
     * on, a tap the icon takes ticks first (#792). Never throws.
     */
    static void tap(View anchor, Object post, Object itemState, @Nullable Activity activity) {
        try {
            boolean on = enabled();
            if (on) DownloadTick.tick(anchor, FamilyNames.VIDEO_DOWNLOAD);
            if (!on || !actions.saves(post)) {
                if (switchedOn()) actions.nothing(contextOf(anchor, activity));
                return;
            }
            List<?> pages = actions.pages(post);
            if (pages != null && pages.size() > 1) {
                if (Settings.FEED_DOWNLOAD_ALL_PAGES.get()) {
                    saveEvery(anchor, post, activity);
                    return;
                }
                Runnable some = VideoDownload.chooses() ? () -> pickPages(anchor, post, activity) : null;
                actions.choose(anchor, () -> saveOne(anchor, post, itemState, activity), () -> saveEvery(anchor, post, activity), some);
                return;
            }
            saveOne(anchor, post, itemState, activity);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.VIDEO_DOWNLOAD, "feed download button tap", failure);
        }
    }

    /**
     * Download of one post or page: a photo with music asks video or photo first (#71), unless Save every page
     * without asking is on, which saves it as a photo, as its row says and the Reels icon does (#1049).
     */
    private static void saveOne(View anchor, Object post, Object itemState, @Nullable Activity activity) {
        if (post != null && !Settings.FEED_DOWNLOAD_ALL_PAGES.get() && actions.music(post, itemState)) {
            actions.chooseMusic(anchor, () -> saveVideo(anchor, post, itemState, activity), () -> savePhoto(anchor, post, itemState, activity));
            return;
        }
        savePhoto(anchor, post, itemState, activity);
    }

    private static void savePhoto(View anchor, Object post, Object itemState, @Nullable Activity activity) {
        if (post == null || !actions.save(post, itemState, activity)) actions.nothing(contextOf(anchor, activity));
    }

    private static void saveVideo(View anchor, Object post, Object itemState, @Nullable Activity activity) {
        if (!actions.saveAsVideo(post, itemState, activity)) actions.nothing(contextOf(anchor, activity));
    }

    private static void saveEvery(View anchor, Object post, @Nullable Activity activity) {
        if (post == null) {
            actions.nothing(contextOf(anchor, activity));
            return;
        }
        actions.saveAll(post, activity);
    }

    /** Choose pages from the icon's question: the list opens over [activity], or the anchor's own. */
    private static void pickPages(View anchor, Object post, @Nullable Activity activity) {
        if (post == null) {
            actions.nothing(contextOf(anchor, activity));
            return;
        }
        actions.choosePages(post, activity != null ? activity : activityOf(anchor));
    }

    private static Context contextOf(View anchor, @Nullable Activity activity) {
        return activity != null ? activity : anchor.getContext();
    }

    private static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    /** Instagram's primary icon color for [context]'s theme, then the theme's own text color, then black or white by mode. */
    public static int iconColor(Context context) {
        Resources resources = context.getResources();
        int attr = resources.getIdentifier(ICON_COLOR_ATTR, "attr", Utils.resourcePackage(context));
        Integer found = attr == 0 ? null : themeColor(context, attr);
        if (found == null) found = themeColor(context, android.R.attr.textColorPrimary);
        if (found != null) return found;
        boolean night = (resources.getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        return night ? 0xFFFFFFFF : 0xFF262626;
    }

    @Nullable
    private static Integer themeColor(Context context, int attr) {
        TypedValue value = new TypedValue();
        if (!context.getTheme().resolveAttribute(attr, value, true)) return null;
        if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT) return value.data;
        if (value.resourceId == 0) return null;
        try {
            return context.getResources().getColorStateList(value.resourceId, context.getTheme()).getDefaultColor();
        } catch (Resources.NotFoundException notAColor) {
            return null;
        }
    }

    /** A line-style download glyph, an arrow into a tray, drawn on a 24 unit grid like Instagram's own icons. */
    static final class Glyph extends Drawable {
        private final int size;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        int color = 0xFF262626;

        Glyph(int size) {
            this.size = size;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public void draw(@NonNull Canvas canvas) {
            Rect bounds = getBounds();
            float unit = Math.min(bounds.width(), bounds.height()) / 24f;
            if (unit <= 0) return;
            paint.setColor(color);
            paint.setStrokeWidth(2f * unit);
            path.rewind();
            path.moveTo(12f * unit, 4f * unit);
            path.lineTo(12f * unit, 15f * unit);
            path.moveTo(7.5f * unit, 10.5f * unit);
            path.lineTo(12f * unit, 15f * unit);
            path.lineTo(16.5f * unit, 10.5f * unit);
            path.moveTo(4.5f * unit, 15.5f * unit);
            path.lineTo(4.5f * unit, 19.5f * unit);
            path.lineTo(19.5f * unit, 19.5f * unit);
            path.lineTo(19.5f * unit, 15.5f * unit);
            int save = canvas.save();
            canvas.translate(bounds.left + (bounds.width() - 24f * unit) / 2f, bounds.top + (bounds.height() - 24f * unit) / 2f);
            canvas.drawPath(path, paint);
            canvas.restoreToCount(save);
        }

        @Override public int getIntrinsicWidth() {
            return size;
        }

        @Override public int getIntrinsicHeight() {
            return size;
        }

        @Override public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override public void setColorFilter(@Nullable ColorFilter filter) {
            paint.setColorFilter(filter);
        }

        @Override public ColorFilter getColorFilter() {
            return paint.getColorFilter();
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
