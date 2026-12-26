/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Supplier;

import app.hushgram.extension.instagram.download.StoryDownload;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.instagram.settings.SettingsStatus;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for the "Three-dot menu items" patch (#697, #707): leaves the items the user unticks out of
 * the menus behind the three dots on feed posts, reels, feed videos and stories.
 *
 * <p>A feed post's menu is built as a list of rows, each holding one of Instagram's options (an
 * enum: {@code REPORT}, {@code MUTE_USER}, {@code UNFOLLOW_USER} and the rest). The patch hands
 * the list to {@link #feedRows} before the builder returns it, and the rows the setting names come
 * out. Reels and feed videos add each row through one method that takes the option, which asks
 * {@link #reelRow} first and adds nothing when the answer is yes. A reel made with Instagram's Edits
 * app gets a "Made with Edits" part (Remix and sequence, Use as reference, Use template, Get Edits),
 * added by one method that takes those rows as a list, each keyed by a name of its own. The patch
 * hands the list to {@link #editsRows} at that method's start, and the title goes too when no row is
 * left ({@link #editsTitle}). Loop this video is HushGram's own row, which {@link #hidesLoop} leaves
 * out.
 *
 * <p>A story's menu is a list of labels with no option behind them, and Instagram's strings live in
 * its own string packs, so a label can't be told by its text. Instagram gives each label its icon
 * through one method, though, and the icons keep their resource names. {@link #storyLabels} asks
 * that method, through {@link #storyIcon}, for each label's icon and drops Report and Mute by the
 * icon's name. The tap listener builds the labels again and picks by position, so it sees the same
 * list. The rest of Instagram's story rows (About this story, the song line, Audio) have no icon or
 * other mark this can tell across builds, so they stay. A post's and a reel's AI rows carry options
 * of their own (#1017): AI info is GEN_AI_INFO, and the Meta AI rows are CONTENT_DEEP_DIVE, which
 * the reel menu adds behind a server test, and AI_REMIX in the icon row of a post's menu. HushGram's own story rows (Download, Loop this
 * story, Playback speed, Copy text, Copy username, Add to Stories priority, Show the whole story) are
 * left out where they're added, through {@link #hidesOwn} (#1017).
 *
 * <p>Menu order (#1016) puts the items the user named first, in that order, and every other row
 * after them in the order Instagram gave it ({@link #ordered}). A post's rows move in {@link
 * #feedRows}; Instagram's own layout then still pulls its icon row (Share, Copy link, Save, Remix,
 * Favorites, Unfollow) to the top and Delete to the end where it uses that layout. A post's three
 * dots open a simplified sheet on 457, which keeps the rows whose option is in one list of options
 * and sorts them by where that option stands in it, so the list goes through {@link #shortOptions}
 * too. A reel's rows are added one at a time, so the adder tells {@link #reelRowAdding} and {@link
 * #reelRowAdded} around each one, and the rows it added move among themselves; a row it didn't add
 * keeps its place. A story's labels move in {@link #storyLabels} and again after HushGram adds its
 * own ({@link #orderStory}), with the rows of the story buttons at the top (#1012) kept there. The
 * story menu is a builder of its own, so its order is saved apart, each item marked {@link
 * #STORY_MARK}.
 *
 * <p>Fails open: with nothing saved, HushGram paused, the settings not read yet or anything thrown,
 * the menu shows as Instagram built it.
 */
public final class MenuItems {
    /** The items the setting can leave out, in the order the list shows them. */
    public static final List<String> OFFERED = Collections.unmodifiableList(Arrays.asList(
            "REPORT", "MUTE", "UNFOLLOW", "NOT_INTERESTED", "INTERESTED", "WHY", "PLAYBACK_SPEED", "PLAYBACK",
            "REMIX", "REFERENCE", "TEMPLATE", "GET_EDITS", "LOOP", "SAVE", "DOWNLOAD", "DOWNLOAD_PHOTO",
            "DOWNLOAD_VIDEO", "DOWNLOAD_COVER", "DETAILS", "ABOUT", "BLOCK", "HIDE_ACCOUNT", "AI_INFO", "META_AI",
            "STORY_LOOP", "PRIORITY", "COPY_USERNAME", "COPY_TEXT", "STORY_LINKS", "STORY_WHOLE", "HIGHLIGHT_COVER",
            "FULL_REEL"));

    /**
     * The items Menu order places in the menus of posts, reels and feed videos (#1016), in the order
     * its list shows them. The Made with Edits rows are a part of their own under a title, so they keep
     * their place.
     */
    public static final List<String> POST_ORDER = Collections.unmodifiableList(Arrays.asList(
            "REPORT", "MUTE", "UNFOLLOW", "NOT_INTERESTED", "INTERESTED", "WHY", "PLAYBACK_SPEED", "PLAYBACK",
            "LOOP", "SAVE", "DOWNLOAD", "DOWNLOAD_PHOTO", "DOWNLOAD_VIDEO", "DOWNLOAD_COVER", "DETAILS", "ABOUT",
            "BLOCK", "HIDE_ACCOUNT"));

    /** The items Menu order places in a story's menu (#1016), in the order its list shows them. */
    public static final List<String> STORY_ORDER = Collections.unmodifiableList(Arrays.asList(
            "REPORT", "MUTE", "PLAYBACK_SPEED", "DOWNLOAD", "DOWNLOAD_PHOTO", "DOWNLOAD_VIDEO", "STORY_LOOP",
            "PRIORITY", "COPY_USERNAME", "COPY_TEXT", "STORY_LINKS", "STORY_WHOLE", "HIGHLIGHT_COVER", "FULL_REEL"));

    /** What Menu order's saved value puts before each story item, which come after the posts' and reels'. */
    public static final String STORY_MARK = "story:";

    /** What {@link StoryDownload#menuItemOf} answers for a row that keeps its place at the top of a story's menu. */
    public static final String STAYS = "stays";

    /** What's counted for each row left out of a menu. */
    static final String LEFT_OFF = "Three-dot menu items left off";
    static final String HOOK = "three-dot menu items";

    /** What's counted for each menu Menu order changed. */
    static final String ORDERED = "Three-dot menus put in your order";
    static final String ORDER_HOOK = "three-dot menu order";

    /** The story menu the builder on this thread is building labels for. */
    private static final ThreadLocal<WeakReference<Object>> STORY_MENU = new ThreadLocal<>();

    /** The reel menu rows being added on this thread, the innermost first. */
    private static final ThreadLocal<ArrayDeque<Adding>> ADDING = ThreadLocal.withInitial(ArrayDeque::new);

    /** The reel menu whose rows this thread added last, with the item of each. */
    private static final ThreadLocal<Sheet> SHEET = new ThreadLocal<>();

    /** One row being added to a reel's menu: the menu's rows, those there before it, and the row's item. */
    private static final class Adding {
        static final Adding NONE = new Adding(null, null, "");

        @Nullable final List<?> rows;
        @Nullable final Set<Object> before;
        final String item;

        Adding(@Nullable List<?> rows, @Nullable Set<Object> before, String item) {
            this.rows = rows;
            this.before = before;
            this.item = item;
        }
    }

    /** A reel menu's rows, and the item of each row its adder added, by the row itself. */
    private static final class Sheet {
        final WeakReference<List<?>> rows;
        final Map<Object, String> items = new IdentityHashMap<>();
        boolean counted;

        Sheet(List<?> rows) {
            this.rows = new WeakReference<>(rows);
        }
    }

    /** The icon names of the story labels this can tell, Instagram's report and mute icons. */
    static final String REPORT_ICON = "instagram_report_outline_24";
    static final String MUTE_ICON = "instagram_alert_off_outline_24";

    private MenuItems() {
    }

    /** Instagram's Report option, the sample a row's option is read against. The patch writes the body. Null as built. */
    public static Object reportOption() {
        return null;
    }

    /** The drawable Instagram's story menu [menu] shows beside [label], or 0. The patch writes the body. */
    public static int storyIcon(Object menu, CharSequence label) {
        return 0;
    }

    /** The key Instagram gives [row], one of a reel's Edits rows, like "remix_and_sequence". The patch writes the body. */
    public static String editsRowKey(Object row) {
        return null;
    }

    /** The rows [sheet], a reel menu's sheet, holds in the order it shows them. The patch writes the body. Null as built. */
    public static List<?> sheetRows(Object sheet) {
        return null;
    }

    /** The item the Edits row Instagram keys [key] is, or null when the setting doesn't offer it. */
    @Nullable
    static String itemOfEditsKey(@Nullable String key) {
        if (key == null) return null;
        switch (key) {
            case "remix_and_sequence":
                return "REMIX";
            case "use_as_reference":
                return "REFERENCE";
            case "show_as_template":
                return "TEMPLATE";
            case "basel_made_with_edits_audio_menu":
                return "GET_EDITS";
            default:
                return null;
        }
    }

    /**
     * The item Instagram's option named [option] is, or null when the setting doesn't offer it. The
     * rows HushGram adds to these menus carry options of its own, named HUSHGRAM_ and the rest, and go
     * by the same names. Instagram 456 gives a feed video's Interested and Not interested rows SEE_MORE
     * and SEE_FEWER (#707), and a post from an account the user follows has SEE_FEWER_CONNECTED
     * for Not interested (#1016).
     */
    @Nullable
    static String itemOf(@Nullable String option) {
        if (option == null) return null;
        switch (option) {
            case "REPORT":
            case "REPORT_AD":
                return "REPORT";
            case "MUTE_USER":
                return "MUTE";
            case "UNFOLLOW_USER":
                return "UNFOLLOW";
            case "NOT_INTERESTED":
            case "SEE_FEWER":
            case "SEE_FEWER_CONNECTED":
                return "NOT_INTERESTED";
            case "INTERESTED":
            case "SEE_MORE":
                return "INTERESTED";
            case "WHY_AM_I_SEEING_THIS":
                return "WHY";
            case "PLAYBACK_SPEED":
            case "HUSHGRAM_POST_SPEED":
            case "HUSHGRAM_REEL_SPEED":
                return "PLAYBACK_SPEED";
            case "PLAYBACK_CONTROLS":
                return "PLAYBACK";
            case "SAVE":
            case "UNSAVE":
                return "SAVE";
            case "DOWNLOAD":
            case "HUSHGRAM_DOWNLOAD_REEL":
                return "DOWNLOAD";
            case "HUSHGRAM_DOWNLOAD_AS_PHOTO":
                return "DOWNLOAD_PHOTO";
            case "HUSHGRAM_DOWNLOAD_AS_VIDEO":
                return "DOWNLOAD_VIDEO";
            case "HUSHGRAM_DOWNLOAD_COVER":
                return "DOWNLOAD_COVER";
            case "HUSHGRAM_POST_DETAILS":
            case "HUSHGRAM_REEL_DETAILS":
                return "DETAILS";
            case "ABOUT_THIS_ACCOUNT":
                return "ABOUT";
            case "HUSHGRAM_POST_BLOCK":
                return "BLOCK";
            case "HUSHGRAM_POST_COPY_TEXT":
            case "HUSHGRAM_REEL_COPY_TEXT":
                return "COPY_TEXT";
            case "HUSHGRAM_HIDE_ACCOUNT":
                return "HIDE_ACCOUNT";
            case "GEN_AI_INFO":
                return "AI_INFO";
            case "CONTENT_DEEP_DIVE":
            case "AI_REMIX":
                return "META_AI";
            default:
                return null;
        }
    }

    /**
     * The item Menu order reads the row of Instagram's option named [option] as: its item, Loop this
     * video for HushGram's own loop row, or "" for an option it doesn't offer, which follows the
     * named ones in the order it came.
     */
    static String orderItem(String option) {
        if ("HUSHGRAM_VIDEO_LOOP".equals(option)) return "LOOP";
        String item = itemOf(option);
        return item == null ? "" : item;
    }

    /** The item a story label with the icon named [icon] is, or null. Unmute has an icon of its own and stays. */
    @Nullable
    static String itemOfIcon(@Nullable String icon) {
        if (REPORT_ICON.equals(icon)) return "REPORT";
        if (MUTE_ICON.equals(icon)) return "MUTE";
        return null;
    }

    /**
     * Injected before each return of the feed menu's builder with the rows it built. Takes out the
     * rows whose option the setting names, then puts the rest in Menu order's order (#1016). Never
     * throws.
     */
    public static void feedRows(Object rows) {
        feedRows(rows, MenuItems::hidden, MenuItems::postOrderNow, MenuItems::reportOption, FeedSaveRow::optionOf);
    }

    static void feedRows(Object rows, Supplier<Set<String>> hiddenNow, Supplier<Object> sample, FeedSaveRow.OptionReader reader) {
        feedRows(rows, hiddenNow, Collections::emptyList, sample, reader);
    }

    static void feedRows(Object rows, Supplier<Set<String>> hiddenNow, Supplier<List<String>> orderNow, Supplier<Object> sample,
            FeedSaveRow.OptionReader reader) {
        try {
            if (!(rows instanceof List)) return;
            HookStatus.invoked(FamilyNames.MENU_ITEMS);
            Set<String> hidden = hiddenNow.get();
            List<String> order = orderNow.get();
            if (hidden.isEmpty() && order.isEmpty()) return;
            Object report = sample.get();
            if (report == null) return;
            List<?> list = (List<?>) rows;
            for (int index = hidden.isEmpty() ? -1 : list.size() - 1; index >= 0; index--) {
                Object option = reader.optionOf(list.get(index), report);
                if (!(option instanceof Enum<?>)) continue;
                String item = itemOf(((Enum<?>) option).name());
                if (item == null || !hidden.contains(item)) continue;
                list.remove(index);
                HookStatus.counted(FamilyNames.MENU_ITEMS, LEFT_OFF);
            }
            if (put(list, row -> feedItem(row, report, reader), order)) HookStatus.counted(FamilyNames.MENU_ITEMS, ORDERED);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.MENU_ITEMS, HOOK, failure);
        }
    }

    /**
     * Injected before the return of the list of options a feed post's simplified menu keeps, which
     * Instagram also sorts that menu's rows by (#1016). Answers the list in Menu order's order, as a
     * new list, or the list itself when nothing moves. Never throws.
     */
    public static List<?> shortOptions(List<?> options) {
        return shortOptions(options, MenuItems::postOrderNow);
    }

    static List<?> shortOptions(List<?> options, Supplier<List<String>> orderNow) {
        try {
            if (options == null) return null;
            List<String> order = orderNow.get();
            if (order.isEmpty()) return options;
            HookStatus.invoked(FamilyNames.MENU_ITEMS);
            @SuppressWarnings("unchecked")
            List<Object> list = (List<Object>) options;
            List<Object> sorted = ordered(list, option -> option instanceof Enum<?> ? orderItem(((Enum<?>) option).name()) : null, order);
            if (sorted == list) return options;
            HookStatus.counted(FamilyNames.MENU_ITEMS, ORDERED);
            return sorted;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.MENU_ITEMS, ORDER_HOOK, failure);
            return options;
        }
    }

    /** The item Menu order reads [row] of a post's menu as, or null for a row with no option, which keeps its place. */
    @Nullable
    private static String feedItem(Object row, Object report, FeedSaveRow.OptionReader reader) {
        Object option;
        try {
            option = reader.optionOf(row, report);
        } catch (ReflectiveOperationException unreadable) {
            return null;
        }
        return option instanceof Enum<?> ? orderItem(((Enum<?>) option).name()) : null;
    }

    /**
     * Injected at the start of the method that adds one row to a reel's or feed video's menu, with
     * the row's option. Answers true when the setting names it, and the row isn't added. Never throws.
     */
    public static boolean reelRow(Object option) {
        return reelRow(option, MenuItems::hidden);
    }

    static boolean reelRow(Object option, Supplier<Set<String>> hiddenNow) {
        try {
            if (!(option instanceof Enum<?>)) return false;
            String item = itemOf(((Enum<?>) option).name());
            if (item == null) return false;
            HookStatus.invoked(FamilyNames.MENU_ITEMS);
            if (!hiddenNow.get().contains(item)) return false;
            HookStatus.counted(FamilyNames.MENU_ITEMS, LEFT_OFF);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.MENU_ITEMS, HOOK, failure);
            return false;
        }
    }

    /**
     * Injected at the start of the method that adds one row to a reel's or feed video's menu, after
     * {@link #reelRow} lets the row in, with the row's option and the menu's sheet. Notes the rows
     * the sheet holds already, so {@link #reelRowAdded} can tell the ones this call adds (#1016).
     * Never throws.
     */
    public static void reelRowAdding(Object option, Object sheet) {
        reelRowAdding(option, sheet, MenuItems::sheetRows, MenuItems::postOrderNow);
    }

    static void reelRowAdding(Object option, Object sheet, Function<Object, List<?>> rowsOf, Supplier<List<String>> orderNow) {
        ArrayDeque<Adding> adding = ADDING.get();
        // A call that threw before its end leaves its entry behind; no menu nests anywhere near this deep.
        if (adding.size() >= 8) adding.clear();
        Adding entry = Adding.NONE;
        try {
            if (option instanceof Enum<?> && sheet != null && !orderNow.get().isEmpty()) {
                List<?> rows = rowsOf.apply(sheet);
                if (rows != null) {
                    Set<Object> before = Collections.newSetFromMap(new IdentityHashMap<>());
                    before.addAll(rows);
                    entry = new Adding(rows, before, orderItem(((Enum<?>) option).name()));
                }
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.MENU_ITEMS, ORDER_HOOK, failure);
        }
        adding.push(entry);
    }

    /**
     * Injected before each return of the method that adds one row to a reel's menu. Marks the rows
     * this call added with its item, and puts the menu's rows in Menu order's order (#1016): the ones
     * it names first, then the rest the adder added in the order they came. A row the adder didn't
     * add, like a header, keeps its place. Never throws.
     */
    public static void reelRowAdded() {
        reelRowAdded(MenuItems::postOrderNow);
    }

    static void reelRowAdded(Supplier<List<String>> orderNow) {
        Adding done = ADDING.get().poll();
        if (done == null || done.rows == null || done.before == null) return;
        try {
            Sheet sheet = SHEET.get();
            if (sheet == null || sheet.rows.get() != done.rows) {
                sheet = new Sheet(done.rows);
                SHEET.set(sheet);
            }
            for (Object row : done.rows) {
                if (!done.before.contains(row) && !sheet.items.containsKey(row)) sheet.items.put(row, done.item);
            }
            Map<Object, String> items = sheet.items;
            if (put(done.rows, items::get, orderNow.get()) && !sheet.counted) {
                sheet.counted = true;
                HookStatus.counted(FamilyNames.MENU_ITEMS, ORDERED);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.MENU_ITEMS, ORDER_HOOK, failure);
        }
    }

    /**
     * Injected at the start of the method that adds the "Made with Edits" part of a reel's menu, with
     * its Edits rows (Remix and sequence, Use as reference, Use template, Get Edits). Answers a new
     * list without the ones the setting names, or the same list when none goes. Never throws.
     */
    public static List<?> editsRows(List<?> rows) {
        return editsRows(rows, MenuItems::hidden, MenuItems::editsRowKey);
    }

    static List<?> editsRows(List<?> rows, Supplier<Set<String>> hiddenNow, Function<Object, String> keys) {
        try {
            if (rows == null || rows.isEmpty()) return rows;
            HookStatus.invoked(FamilyNames.MENU_ITEMS);
            Set<String> hidden = hiddenNow.get();
            if (hidden.isEmpty()) return rows;
            List<Object> kept = new ArrayList<>(rows.size());
            for (Object row : rows) {
                String item = row == null ? null : itemOfEditsKey(keys.apply(row));
                if (item != null && hidden.contains(item)) {
                    HookStatus.counted(FamilyNames.MENU_ITEMS, LEFT_OFF);
                    continue;
                }
                kept.add(row);
            }
            return kept.size() == rows.size() ? rows : kept;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.MENU_ITEMS, HOOK, failure);
            return rows;
        }
    }

    /**
     * Injected after {@link #editsRows} with the part's title, "Made with Edits", and the rows before
     * and after. Answers no title when every Edits row was left out, so the title goes with them.
     */
    @Nullable
    public static CharSequence editsTitle(@Nullable CharSequence title, @Nullable List<?> before, @Nullable List<?> after) {
        if (before == null || after == null || before.isEmpty() || !after.isEmpty()) return title;
        return null;
    }

    /**
     * Whether the setting leaves HushGram's own Loop this video row out of the menus of reels and feed
     * videos. Answers no without this patch in the build. Never throws.
     */
    public static boolean hidesLoop() {
        return hidesOwn("LOOP");
    }

    /**
     * Whether the setting leaves out [item], a row HushGram adds to a menu itself rather than one
     * Instagram builds, like a story's Download or Loop this story (#707). Answers no without this
     * patch in the build. Never throws.
     */
    public static boolean hidesOwn(String item) {
        try {
            return SettingsStatus.menuItems() && hidden().contains(item);
        } catch (Throwable failure) {
            return false;
        }
    }

    /** Injected at the start of each builder of a story's menu labels, with the menu. Never throws. */
    public static void storyMenu(Object menu) {
        STORY_MENU.set(menu == null ? null : new WeakReference<>(menu));
    }

    /**
     * Injected before each return of a story menu's builder with its labels. Answers them without
     * Report and Mute where the setting names them, told by the icon Instagram gives each label, and
     * in Menu order's order for stories (#1016). Never throws.
     */
    public static CharSequence[] storyLabels(CharSequence[] labels) {
        WeakReference<Object> held = STORY_MENU.get();
        Object menu = held == null ? null : held.get();
        return storyLabels(labels, menu, MenuItems::hidden, MenuItems::storyOrderNow, MenuItems::storyIcon,
                MenuItems::iconName, label -> StoryDownload.menuItemOf(label, menu));
    }

    interface IconReader {
        int iconOf(Object menu, CharSequence label);
    }

    static CharSequence[] storyLabels(CharSequence[] labels, @Nullable Object menu, Supplier<Set<String>> hiddenNow,
            IconReader icons, IntFunction<String> names) {
        return storyLabels(labels, menu, hiddenNow, Collections::emptyList, icons, names, label -> null);
    }

    static CharSequence[] storyLabels(CharSequence[] labels, @Nullable Object menu, Supplier<Set<String>> hiddenNow,
            Supplier<List<String>> orderNow, IconReader icons, IntFunction<String> names, Function<CharSequence, String> own) {
        try {
            if (labels == null || menu == null) return labels;
            HookStatus.invoked(FamilyNames.MENU_ITEMS);
            Set<String> hidden = hiddenNow.get();
            CharSequence[] shown = labels;
            if (hidden.contains("REPORT") || hidden.contains("MUTE")) {
                List<CharSequence> kept = new ArrayList<>(labels.length);
                for (CharSequence label : labels) {
                    String item = label == null ? null : storyItem(menu, label, icons, names);
                    if (item != null && hidden.contains(item)) {
                        HookStatus.counted(FamilyNames.MENU_ITEMS, LEFT_OFF);
                        continue;
                    }
                    kept.add(label);
                }
                if (kept.size() != labels.length) shown = kept.toArray(new CharSequence[0]);
            }
            return storyOrdered(shown, menu, orderNow.get(), icons, names, own);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.MENU_ITEMS, HOOK, failure);
            return labels;
        }
    }

    /**
     * [labels] of the story menu [menu] in Menu order's order for stories (#1016), for HushGram's own
     * rows once they're in: called by {@link StoryDownload} after it adds them, since the builder may
     * hand its labels here before it does. Answers [labels] as they came without this patch in the
     * build, while paused, or when nothing moves. Never throws.
     */
    public static CharSequence[] orderStory(CharSequence[] labels, @Nullable Object menu) {
        try {
            if (labels == null || menu == null) return labels;
            return storyOrdered(labels, menu, storyOrderNow(), MenuItems::storyIcon, MenuItems::iconName,
                    label -> StoryDownload.menuItemOf(label, menu));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.MENU_ITEMS, ORDER_HOOK, failure);
            return labels;
        }
    }

    /**
     * [labels] in [order]: Report and Mute told by their icons, HushGram's own rows by [own], which
     * answers {@link #STAYS} for the rows of the story buttons at the top, which keep their place, and
     * every other label after the named ones in the order it came.
     */
    static CharSequence[] storyOrdered(CharSequence[] labels, Object menu, List<String> order, IconReader icons,
            IntFunction<String> names, Function<CharSequence, String> own) {
        if (order.isEmpty() || labels.length < 2) return labels;
        List<CharSequence> rows = Arrays.asList(labels);
        List<CharSequence> sorted = ordered(rows, label -> {
            if (label == null) return null;
            String item = own.apply(label);
            if (STAYS.equals(item)) return null;
            if (item != null) return item;
            String byIcon = storyItem(menu, label, icons, names);
            return byIcon == null ? "" : byIcon;
        }, order);
        if (sorted == rows) return labels;
        HookStatus.counted(FamilyNames.MENU_ITEMS, ORDERED);
        return sorted.toArray(new CharSequence[0]);
    }

    private static String iconName(int icon) {
        return Utils.getContext().getResources().getResourceEntryName(icon);
    }

    /** The item [label] is by its icon, or null when it has none or one this doesn't know. */
    @Nullable
    private static String storyItem(Object menu, CharSequence label, IconReader icons, IntFunction<String> names) {
        int icon = icons.iconOf(menu, label);
        if (icon == 0) return null;
        try {
            return itemOfIcon(names.apply(icon));
        } catch (RuntimeException notAResource) {
            // Resources.NotFoundException: an icon id the app's resources don't hold is none of ours.
            return null;
        }
    }

    /** The items the setting names now, or none while HushGram is paused or the settings aren't read. */
    static Set<String> hidden() {
        if (!Utils.settingsReady() || HushgramPause.isPaused()) return Collections.emptySet();
        return parse(Settings.HIDDEN_MENU_ITEMS.get());
    }

    /** The offered names in [saved], without blanks, repeats or anything this doesn't offer. */
    public static Set<String> parse(@Nullable String saved) {
        Set<String> names = new LinkedHashSet<>();
        if (saved == null) return names;
        for (String part : saved.split(",")) {
            String name = part.trim();
            if (OFFERED.contains(name)) names.add(name);
        }
        return names;
    }

    /** [hidden] as the saved value, in the order the items are offered. */
    public static String join(Set<String> hidden) {
        List<String> names = new ArrayList<>();
        for (String name : OFFERED) {
            if (hidden.contains(name)) names.add(name);
        }
        return String.join(",", names);
    }

    /** Menu order's order for posts and reels now, or none while HushGram is paused, the settings aren't read or the patch isn't in. */
    static List<String> postOrderNow() {
        return postOrder(orderNow());
    }

    /** Menu order's order for stories now, or none as {@link #postOrderNow} answers none. */
    static List<String> storyOrderNow() {
        return storyOrder(orderNow());
    }

    private static String orderNow() {
        if (!Utils.settingsReady() || HushgramPause.isPaused() || !SettingsStatus.menuItems()) return "";
        return Settings.MENU_ORDER.get();
    }

    /** The posts' and reels' items in Menu order's [saved] value, in its order, without blanks, repeats or anything it doesn't place. */
    public static List<String> postOrder(@Nullable String saved) {
        return orderIn(saved, false);
    }

    /** The story items in Menu order's [saved] value, each marked {@link #STORY_MARK} there, in its order. */
    public static List<String> storyOrder(@Nullable String saved) {
        return orderIn(saved, true);
    }

    private static List<String> orderIn(@Nullable String saved, boolean stories) {
        List<String> names = new ArrayList<>();
        if (saved == null) return names;
        List<String> placed = stories ? STORY_ORDER : POST_ORDER;
        for (String part : saved.split(",")) {
            String name = part.trim();
            if (name.startsWith(STORY_MARK) != stories) continue;
            if (stories) name = name.substring(STORY_MARK.length());
            if (placed.contains(name) && !names.contains(name)) names.add(name);
        }
        return names;
    }

    /** Menu order's saved value for [posts], the posts' and reels' order, and [stories], the stories'. */
    public static String joinOrder(List<String> posts, List<String> stories) {
        List<String> parts = new ArrayList<>();
        for (String name : postOrder(String.join(",", posts))) parts.add(name);
        for (String name : stories) {
            if (STORY_ORDER.contains(name) && !parts.contains(STORY_MARK + name)) parts.add(STORY_MARK + name);
        }
        return String.join(",", parts);
    }

    /**
     * [rows] in [order], Menu order's items (#1016): the rows whose item it names first, in its order,
     * then the other rows that can move, in the order they came, in the places the rows that can move
     * held. A row [itemOf] answers null for keeps its place, like a header Instagram pins; one it
     * answers an item the order doesn't name for, or "", follows the named ones. Answers [rows] itself
     * when nothing moves.
     */
    static <T> List<T> ordered(List<T> rows, Function<? super T, String> itemOf, List<String> order) {
        if (order.isEmpty() || rows.size() < 2) return rows;
        List<T> all = new ArrayList<>(rows);
        List<Integer> places = new ArrayList<>();
        List<T> named = new ArrayList<>();
        List<Integer> ranks = new ArrayList<>();
        List<T> rest = new ArrayList<>();
        for (int at = 0; at < all.size(); at++) {
            T row = all.get(at);
            String item = itemOf.apply(row);
            if (item == null) continue;
            places.add(at);
            int rank = order.indexOf(item);
            if (rank < 0) {
                rest.add(row);
                continue;
            }
            // After every row ranked the same or before it, so two rows of one item keep their order.
            int to = ranks.size();
            while (to > 0 && ranks.get(to - 1) > rank) to--;
            ranks.add(to, rank);
            named.add(to, row);
        }
        named.addAll(rest);
        List<T> sorted = null;
        for (int i = 0; i < places.size(); i++) {
            int at = places.get(i);
            if (all.get(at) == named.get(i)) continue;
            if (sorted == null) sorted = new ArrayList<>(all);
            sorted.set(at, named.get(i));
        }
        return sorted == null ? rows : sorted;
    }

    /** Puts [rows], a list a menu shows, in [order] where it stands. Answers whether any row moved. */
    @SuppressWarnings("unchecked")
    static boolean put(List<?> rows, Function<Object, String> itemOf, List<String> order) {
        List<Object> list = (List<Object>) rows;
        List<Object> sorted = ordered(list, itemOf, order);
        if (sorted == list) return false;
        ListIterator<Object> at = list.listIterator();
        for (Object row : sorted) {
            at.next();
            at.set(row);
        }
        return true;
    }

    public static void resetForTests() {
        STORY_MENU.remove();
        ADDING.remove();
        SHEET.remove();
    }
}
