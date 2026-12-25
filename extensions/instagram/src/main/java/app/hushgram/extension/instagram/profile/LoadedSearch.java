/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.ScreenColors;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for Search loaded posts, a part of the "Sort reels on profiles" patch (#1095).
 *
 * <p>A row in the menu on a profile ({@link app.hushgram.extension.instagram.download.ProfilePicture})
 * opens a text box. The profile's posts grid and Reels tab then show only the posts and reels they
 * have loaded whose caption, hashtags or alt text hold every word typed, through the same two list
 * hooks Order of loaded posts uses ({@link LoadedPosts}). Nothing is asked of Instagram's servers.
 * The row turns into Clear the search on that profile, and leaving the profile drops the search.
 *
 * <p>A grid left short by the search keeps its end on screen, and Instagram loads the next page when
 * a grid's end shows, so it would page on by itself. While a search is on, the profile loads nothing
 * more: the patch asks {@link #mayLoadMore} first thing in the profile's load more, with the profile's
 * screen, and {@link #mayFetchMore} first thing in the Reels tab's fetch of its next page, with the
 * fetcher, and each skips its load when it's the searched profile's. Clearing the search lets scrolling
 * load more again.
 *
 * <p>The search is tied to the profile's screen (Instagram's UserDetailFragment), which each grid is
 * found in up its fragments' parents. The menu offers it on the one profile screen showing. With the
 * switch off, HushGram paused, the settings not read yet or anything thrown, every grid shows what
 * Instagram has and every load goes on.
 */
public final class LoadedSearch {
    /** The steps a failure is reported under. */
    static final String FILTER = "search loaded posts";
    static final String GUARD = "hold a search's loads";
    static final String MENU = "search loaded posts row";

    /** Counted when a grid shows only matches, and when a load is held while a search is on. */
    static final String FILTERED = "showed only matching posts";
    static final String HELD = "held a load while searching";

    /** The profile's screen, which a grid's fragments lead up to. */
    static final String PROFILE_SCREEN = "com.instagram.profile.fragment.UserDetailFragment";

    /** How far up a grid's fragments the screen is looked for. */
    private static final int SCREEN_DEPTH = 4;

    /** Reads a post's words. A test swaps them. */
    interface Texts {
        @Nullable String caption(Object media);
        @Nullable String altText(Object media);
    }

    static final Texts NATIVE_TEXTS = new Texts() {
        public String caption(Object media) {
            Object caption = InstagramMedia.caption(media);
            return caption == null ? null : InstagramMedia.captionText(caption);
        }
        public String altText(Object media) {
            return InstagramMedia.accessibilityCaption(media);
        }
    };

    static volatile Texts texts = NATIVE_TEXTS;

    /** Tells a grid's screen and whether a screen shows. A test swaps it. */
    interface Screens {
        /** The profile screen [grid] sits in, or null. */
        @Nullable Object of(Object grid);
        /** The fragment holding [grid], which holds the grid's loader too, or null. */
        @Nullable Object holder(Object grid);
        /** Whether [screen] is still added and not on its way out. */
        boolean alive(Object screen);
        /** Whether [screen] is on screen now. */
        boolean shown(Object screen);
    }

    static volatile Screens screens = new Reflected();

    /** Rebuilds a grid's rows from what it has loaded. A test swaps it. */
    interface Rebuilder {
        void posts(Object grid);
        void reels(Object grid);
    }

    static volatile Rebuilder rebuilder = new Rebuilder() {
        public void posts(Object grid) { rebuildPosts(grid); }
        public void reels(Object grid) { rebuildReels(grid); }
    };

    /** One search: the screen it's on and the words each shown post holds. */
    static final class Search {
        final WeakReference<Object> screen;
        final String[] words;

        Search(Object screen, String[] words) {
            this.screen = new WeakReference<>(screen);
            this.words = words;
        }
    }

    static volatile Search search;

    /** The grids seen building their rows, true for a posts grid, false for a Reels grid. Main thread. */
    private static final Map<Object, Boolean> GRIDS = Collections.synchronizedMap(new WeakHashMap<>());

    /** What the last rebuild of the searched posts grid, else Reels grid, showed of how many. */
    static int lastShown = -1;
    static int lastLoaded = -1;
    private static boolean lastFromPosts;

    private LoadedSearch() {
    }

    /** Whether the switch is on and this build has the part, which a pause answers off. */
    public static boolean on() {
        try {
            return Utils.settingsReady() && !HushgramPause.isPaused() && PatchFamily.loadedSearchInBuild()
                    && Settings.PROFILE_LOADED_SEARCH.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, MENU, failure);
            return false;
        }
    }

    /** Told by {@link LoadedPosts} as each grid builds its rows, so a search can rebuild it. */
    static void seen(Object grid, boolean posts) {
        if (grid != null && on()) GRIDS.put(grid, posts);
    }

    /** Whether a search is on, without asking about any grid. */
    static boolean active() {
        return search != null;
    }

    /**
     * [items], a grid's loaded items, as they are, or only those whose post ([post]) holds the
     * searched words when [grid] sits in the searched profile's screen.
     */
    static List<?> filter(Object grid, List<?> items, LoadedPosts.Read post, boolean posts) {
        Search now = search;
        if (now == null || items == null || grid == null || !on()) return items;
        Object screen = searched();
        if (screen == null || screens.of(grid) != screen) return items;
        List<Object> kept = new ArrayList<>(items.size());
        int loaded = 0;
        Texts with = texts;
        for (Object item : items) {
            Object media = post.of(item);
            if (media == null) continue;
            loaded++;
            if (matches(now.words, with.caption(media), with.altText(media))) kept.add(item);
        }
        if (posts || !lastFromPosts || lastShown < 0) {
            lastShown = kept.size();
            lastLoaded = loaded;
            lastFromPosts = posts;
        }
        HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, FILTERED);
        return kept;
    }

    /** The screen the search is on, or null, dropping a search whose screen has gone. */
    @Nullable
    static Object searched() {
        Search now = search;
        if (now == null) return null;
        Object screen = now.screen.get();
        if (screen == null || !screens.alive(screen)) {
            if (search == now) search = null;
            return null;
        }
        return screen;
    }

    /**
     * Injected first thing in the profile's load more, with its screen. Answers 0 to skip the load
     * while that profile has a search on, else 1. Never throws.
     */
    public static int mayLoadMore(Object screen) {
        try {
            HookStatus.invoked(FamilyNames.PROFILE_REEL_SORT);
            if (screen == null || search == null || !on() || searched() != screen) return 1;
            HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, HELD);
            return 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, GUARD, failure);
            return 1;
        }
    }

    /**
     * Injected first thing in a reels fetcher's fetch of its next page, with the fetcher. Answers 0 to
     * skip it when it's the Reels tab's of the profile with a search on, or Saved's Reels screen's
     * with a search in Saved on ({@link SavedSearch#holdsFetch}), else 1. Never throws.
     */
    public static int mayFetchMore(Object fetcher) {
        try {
            if (fetcher != null && SavedSearch.holdsFetch(fetcher)) {
                HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, HELD);
                return 0;
            }
            if (fetcher == null || search == null || !on()) return 1;
            Object screen = searched();
            if (screen == null) return 1;
            for (Map.Entry<Object, Boolean> grid : grids()) {
                if (grid.getValue() || screens.of(grid.getKey()) != screen) continue;
                Object tab = screens.holder(grid.getKey());
                if (tab != null && holds(tab, fetcher)) {
                    HookStatus.counted(FamilyNames.PROFILE_REEL_SORT, HELD);
                    return 0;
                }
            }
            return 1;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, GUARD, failure);
            return 1;
        }
    }

    /** Whether every word is in the caption or the alt text, ignoring case and accents. */
    static boolean matches(String[] words, @Nullable String caption, @Nullable String altText) {
        if (words.length == 0) return true;
        String text = folded((caption == null ? "" : caption) + "\n" + (altText == null ? "" : altText));
        for (String word : words) {
            if (!text.contains(word)) return false;
        }
        return true;
    }

    /** What was typed as words to look for, each folded, none empty. */
    static String[] words(@Nullable String typed) {
        if (typed == null) return new String[0];
        List<String> words = new ArrayList<>();
        for (String word : folded(typed).trim().split("\\s+")) {
            if (!word.isEmpty() && !word.equals("#")) words.add(word);
        }
        return words.toArray(new String[0]);
    }

    /** [text] in lower case without accents, so "Café" and "cafe" match. */
    static String folded(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }

    /** The menu row for a profile, Search loaded posts or Clear the search, or null with the switch off. */
    @Nullable
    public static Row row(Context context) {
        try {
            if (context == null || !on()) return null;
            Object screen = searched();
            return new Row(context, screen != null && screens.shown(screen));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, MENU, failure);
            return null;
        }
    }

    /** The row: a tap clears the search on the profile showing, or asks for the words to look for. */
    public static final class Row implements View.OnClickListener {
        final Context context;
        final boolean clears;

        Row(Context context, boolean clears) {
            this.context = context;
            this.clears = clears;
        }

        /** What the row reads. */
        public String label() {
            return clears ? L10n.t(context, "Clear the search") : L10n.t(context, "Search loaded posts");
        }

        @Override
        public void onClick(View view) {
            try {
                if (clears) {
                    clear();
                    Utils.showToastShort(L10n.t("Showing all loaded posts"));
                    return;
                }
                Object screen = shownScreen();
                if (screen == null) {
                    Utils.showToastShort(L10n.t("No loaded posts to search"));
                    return;
                }
                ask(context, screen);
            } catch (Throwable failure) {
                HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, MENU, failure);
            }
        }
    }

    /** The one profile screen showing with a grid seen, or null when there's none or more than one. */
    @Nullable
    static Object shownScreen() {
        Object found = null;
        for (Map.Entry<Object, Boolean> grid : grids()) {
            Object screen = screens.of(grid.getKey());
            if (screen == null || screen == found || !screens.alive(screen) || !screens.shown(screen)) continue;
            if (found != null) return null;
            found = screen;
        }
        return found;
    }

    /** Starts a search for [typed] on [screen] and rebuilds its grids. Answers whether it started. */
    static boolean start(Object screen, String typed) {
        String[] words = words(typed);
        if (screen == null || words.length == 0) return false;
        search = new Search(screen, words);
        lastShown = -1;
        lastLoaded = -1;
        lastFromPosts = false;
        rebuild(screen);
        return true;
    }

    /** Drops the search and shows the grids it was on as Instagram has them. */
    static void clear() {
        Object screen = searched();
        search = null;
        if (screen != null) rebuild(screen);
    }

    /** Rebuilds the rows of every grid seen in [screen]: its posts grid, and its Reels tab's. */
    private static void rebuild(Object screen) {
        for (Map.Entry<Object, Boolean> grid : grids()) {
            if (screens.of(grid.getKey()) != screen) continue;
            if (grid.getValue()) {
                rebuilder.posts(grid.getKey());
            } else if (LoadedPosts.profileReels(grid.getKey())) {
                rebuilder.reels(grid.getKey());
            }
        }
    }

    private static List<Map.Entry<Object, Boolean>> grids() {
        synchronized (GRIDS) {
            return new ArrayList<>(GRIDS.entrySet());
        }
    }

    /** Forgets every grid and the search. For tests. */
    static void resetForTests() {
        GRIDS.clear();
        search = null;
        lastShown = -1;
        lastLoaded = -1;
        lastFromPosts = false;
    }

    /** The small text box asking for the words, which starts the search on [screen]. */
    private static void ask(Context context, Object screen) {
        final WeakReference<Object> target = new WeakReference<>(screen);
        box(context, L10n.t("Words or #hashtags"), typed -> searchFor(target, typed));
    }

    /**
     * The small text box titled Search loaded posts, with [hint] in its field, which hands what was
     * typed to [then] when Search is tapped. Search in Saved asks through it too ({@link SavedSearch}).
     */
    static void box(Context context, String hint, Consumer<String> then) {
        Activity activity = activity(context);
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        final EditText field = new EditText(activity);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        ScreenColors.styleField(field);
        FrameLayout frame = new FrameLayout(activity);
        int side = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        frame.setPadding(side, side / 2, side, 0);
        frame.addView(field);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(L10n.t("Search loaded posts"))
                .setView(frame)
                .setPositiveButton(L10n.t("Search"), (box, which) -> then.accept(field.getText().toString()))
                .setNegativeButton(L10n.t("Cancel"), null)
                .create();
        field.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH || words(field.getText().toString()).length == 0) return false;
            dialog.dismiss();
            then.accept(field.getText().toString());
            return true;
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        ScreenColors.dialog(dialog);
        final Button go = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (go != null) {
            go.setEnabled(false);
            field.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {
                }
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                }
                @Override public void afterTextChanged(Editable text) {
                    go.setEnabled(words(text.toString()).length > 0);
                }
            });
        }
        field.requestFocus();
    }

    /** Starts the search the box was opened for and says how many loaded posts match. */
    private static void searchFor(WeakReference<Object> target, String typed) {
        try {
            Object screen = target.get();
            if (screen == null || !screens.alive(screen) || !start(screen, typed)) return;
            Utils.showToastShort(L10n.f("%1$d of %2$d loaded posts match", Math.max(lastShown, 0), Math.max(lastLoaded, 0)));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, FILTER, failure);
        }
    }

    @Nullable
    static Activity activity(Context context) {
        for (Context at = context; at != null; at = at instanceof ContextWrapper ? ((ContextWrapper) at).getBaseContext() : null) {
            if (at instanceof Activity) return (Activity) at;
            if (!(at instanceof ContextWrapper)) break;
        }
        return null;
    }

    /** Whether one of [holder]'s own fields holds [value] itself. */
    static boolean holds(Object holder, Object value) throws IllegalAccessException {
        for (Field field : Reflected.fields(holder.getClass())) {
            if (field.get(holder) == value) return true;
        }
        return false;
    }

    /** The posts grid's rebuild of its rows, which the patch writes as the call to it. Does nothing as built. */
    public static void rebuildPosts(Object grid) {
    }

    /**
     * The Reels grid's rebuild: drops the rows it keeps and builds them again from what it has loaded.
     * The patch writes the body. Does nothing as built.
     */
    public static void rebuildReels(Object grid) {
    }

    /** Instagram's grids and fragments, read by reflection: names of Android's fragment methods are kept. */
    static final class Reflected implements Screens {
        private static final Map<Class<?>, Field[]> FIELDS = new ConcurrentHashMap<>();
        private static final Map<Class<?>, Method> PARENTS = new ConcurrentHashMap<>();
        private static final Method NONE;

        static {
            try {
                NONE = Object.class.getMethod("hashCode");
            } catch (NoSuchMethodException impossible) {
                throw new IllegalStateException(impossible);
            }
        }

        /** Every instance field of [type] and its superclasses up to Android's and Java's own, open to reading. */
        static Field[] fields(Class<?> type) {
            return FIELDS.computeIfAbsent(type, start -> {
                List<Field> found = new ArrayList<>();
                for (Class<?> at = start; at != null && !at.getName().startsWith("java.") && !at.getName().startsWith("android."); at = at.getSuperclass()) {
                    for (Field field : at.getDeclaredFields()) {
                        if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
                        try {
                            field.setAccessible(true);
                            found.add(field);
                        } catch (RuntimeException closed) {
                            // A field Java won't open is left out.
                        }
                    }
                }
                return found.toArray(new Field[0]);
            });
        }

        /** [type]'s public getParentFragment(), or null when it's no fragment. */
        @Nullable
        private static Method parent(Class<?> type) {
            Method found = PARENTS.computeIfAbsent(type, at -> {
                try {
                    return at.getMethod("getParentFragment");
                } catch (NoSuchMethodException none) {
                    return NONE;
                }
            });
            return found == NONE ? null : found;
        }

        @Nullable
        @Override
        public Object holder(Object grid) {
            try {
                for (Field field : fields(grid.getClass())) {
                    Object value = field.get(grid);
                    if (value != null && value != grid && parent(value.getClass()) != null && up(value) != null) return value;
                }
            } catch (ReflectiveOperationException failure) {
                HookStatus.threw(FamilyNames.PROFILE_REEL_SORT, FILTER, failure);
            }
            return null;
        }

        @Nullable
        @Override
        public Object of(Object grid) {
            Object fragment = holder(grid);
            return fragment == null ? null : up(fragment);
        }

        /** The profile screen up [fragment]'s parents, itself included, or null. */
        @Nullable
        static Object up(Object fragment) {
            Object at = fragment;
            for (int step = 0; at != null && step <= SCREEN_DEPTH; step++) {
                if (PROFILE_SCREEN.equals(at.getClass().getName())) return at;
                Method parent = parent(at.getClass());
                if (parent == null) return null;
                try {
                    at = parent.invoke(at);
                } catch (ReflectiveOperationException failure) {
                    return null;
                }
            }
            return null;
        }

        @Override
        public boolean alive(Object screen) {
            return asks(screen, "isAdded") && !asks(screen, "isRemoving");
        }

        @Override
        public boolean shown(Object screen) {
            try {
                Object view = screen.getClass().getMethod("getView").invoke(screen);
                return view instanceof View && ((View) view).isShown();
            } catch (ReflectiveOperationException failure) {
                return false;
            }
        }

        private static boolean asks(Object screen, String question) {
            try {
                return Boolean.TRUE.equals(screen.getClass().getMethod(question).invoke(screen));
            } catch (ReflectiveOperationException failure) {
                return false;
            }
        }
    }
}
