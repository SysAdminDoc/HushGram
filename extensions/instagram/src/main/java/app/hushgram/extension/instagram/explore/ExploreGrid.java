/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.explore;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import app.hushgram.extension.instagram.reels.AiLabeledReels;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.FeedFilterCounters;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Hide the Explore grid" patch.
 *
 * <p>The Search tab's grid comes from Instagram's topical Explore pages, read from the server (or
 * its copy of the last one) by one parser. The patch asks {@link #hide} as that parser finishes a
 * page, and while the switch is on it empties the page's sections and marks it the last, so the
 * grid stays empty and nothing more is fetched. The load more row state the Explore fragment hands
 * its grid adapter is noted when the adapter's built, and {@link #loadMoreRow} hides that row's
 * button on the empty grid. Search, recent searches and search results come from other requests and
 * stay. With the grid kept, Hide tall reels in Explore takes the sections built around a tall reel
 * out of each page instead, and Hide wide videos in Explore the wide video sections and the single
 * wide videos in its grid sections ({@link #drop}), read through {@link ExploreModel}. Hide
 * AI-labeled posts on Home takes the grid sections' posts carrying Instagram's AI label out the
 * same way (#174).
 */
public final class ExploreGrid {
    /** The Explore fragments' load more row states. Their classes keep Object's identity equals. */
    private static final Map<Object, Boolean> EXPLORE_STATES = Collections.synchronizedMap(new WeakHashMap<>());

    private ExploreGrid() {
    }

    /**
     * Injected where Instagram finishes reading an Explore page, with the page's sections. Answers
     * true while Hide the Explore grid is on, and false otherwise, or when anything goes wrong.
     * With the grid kept, it counts the page's layouts ({@link #countLayouts}), and with Hide tall
     * reels in Explore or Hide wide videos in Explore on it takes those sections out of [sections]
     * itself ({@link #drop}) and answers false, as it does with the grid's posts carrying
     * Instagram's AI label while Hide AI-labeled posts on Home is on. Never throws, and never waits
     * for the settings: before they're ready the page stays.
     */
    public static boolean hide(List<?> sections) {
        try {
            HookStatus.invoked(FamilyNames.EXPLORE_GRID);
            if (!Utils.settingsReady()) return false;
            if (!Settings.HIDE_EXPLORE_GRID.get()) {
                countLayouts(sections);
                boolean tall = Settings.HIDE_EXPLORE_TALL_REELS.get();
                boolean wide = Settings.HIDE_EXPLORE_WIDE_VIDEOS.get();
                boolean labeled = AiLabeledReels.hidesLabeledPosts();
                if (tall || wide || labeled) drop(sections, tall, wide, labeled);
                return false;
            }
            int count = sections == null ? 0 : sections.size();
            Logger.printDebug(() -> "Explore: emptied a page of " + count + " sections");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPLORE_GRID, "explore page", failure);
            return false;
        }
    }

    /** What the diagnostic report counts when a page loses its tall reels. */
    static final String DROPPED_TALL = "Explore tall reel sections left out";

    /** What the diagnostic report counts for each wide video section a page loses (#985). */
    static final String DROPPED_WIDE = "Explore wide video sections left out";

    /**
     * The Diagnostics line that counts each Explore page and the layout of each of its sections, so
     * a report names the layouts someone else's grid carries, and what the two switches took out.
     */
    static final String ROUTE = "Explore grid";

    /** Why sections left, on {@link #ROUTE}'s line. */
    static final String TALL_REASON = "tall reel";
    static final String WIDE_REASON = "wide video";

    /**
     * The start of the names of Instagram's Explore layouts built around a tall reel, one tile wide
     * and two rows tall: ONE_BY_TWO_LEFT, ONE_BY_TWO_RIGHT, ONE_BY_TWO_CENTER, ONE_BY_TWO_ROW and
     * their forms with an ad or a fallback. The layouts are constants of an enum that keeps the
     * server's names on every build (457: "ONE_BY_TWO_LEFT" for "one_by_two_left").
     */
    static final String TALL_LAYOUT = "ONE_BY_TWO";

    /**
     * Instagram's Explore layouts for a wide video (#985): one the whole width of the grid, and one
     * two tiles wide and a row tall on either side. Instagram's own code on 457 keeps these three
     * apart from the grid layouts as one set, in the method that finds where a page's grid goes on.
     * The tall, square and grid layouts (MEDIA_GRID, DYNAMIC_GRID, TWO_BY_TWO_RIGHT and the like)
     * and FULL_WIDTH_WITH_NESTED, a full-width section holding other sections, aren't among them.
     */
    static final Set<String> WIDE_LAYOUTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "FULL_WIDTH", "TWO_BY_ONE_LEFT", "TWO_BY_ONE_RIGHT")));

    /**
     * Instagram's Explore layouts that lay a section's items out as a plain grid, three square tiles
     * to a row, the ad's tile among them (#985). A wide video in one is cut down to a square tile, and
     * Hide wide videos in Explore takes it out of the section's items ({@link #cut}). The tiles
     * around a tall reel or a two-by-two post sit in fixed places, so those sections stay whole.
     */
    static final Set<String> GRID_LAYOUTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "MEDIA_GRID", "MEDIA_GRID_WITH_AD", "DYNAMIC_GRID", "DYNAMIC_GRID_WITH_AD")));

    /** The tiles in a row of a grid section. */
    static final int ROW = 3;

    /**
     * The Diagnostics line that counts the grid sections and their items, with the marks the items
     * carry ({@link #marks}), and the items Hide wide videos in Explore took out of them (#985). It's
     * a line of its own so the marks don't crowd the layouts out of {@link #ROUTE}'s kinds.
     */
    static final String ITEM_ROUTE = "Explore grid items";

    /** Why the posts after a wide video left, on {@link #ITEM_ROUTE}'s line: to fill its row. */
    static final String ROW_REASON = "row fill";

    /** The marks {@link #ITEM_ROUTE}'s line counts. */
    static final String MARK_WIDE_VIDEO = "landscape video";
    static final String MARK_WIDE = "landscape";
    static final String MARK_LONG_FORM = "long form";
    static final String MARK_LONG = "over 3 min";
    static final String MARK_PRODUCT = "product ";

    /** A video longer than this, in seconds, is counted {@link #MARK_LONG}. */
    static final double LONG_SECONDS = 180;

    /** A post's {@code media_type} for a video, and the {@code product_type} of a reel. */
    static final int VIDEO = 2;
    static final String REEL = "clips";

    /** What the diagnostic report counts for each wide video a grid section loses (#985). */
    static final String DROPPED_WIDE_ITEMS = "Explore wide videos left out of a grid section";

    /** Why a grid post left, on {@link #ITEM_ROUTE}'s line, and a section that lost every post to it, on {@link #ROUTE}'s: its AI label. */
    static final String LABELED_REASON = "AI label";

    /** What the diagnostic report counts for each post carrying Instagram's AI label a grid section loses (#174). */
    static final String DROPPED_LABELED_ITEMS = "Explore AI-labeled posts left out of a grid section";

    /** What it counts for each page with a grid section on a build whose items couldn't be read. */
    static final String ITEMS_UNREAD = "Explore grid items unreadable on this build";

    /** The enum fields of each section class, found once per class. */
    private static final Map<Class<?>, List<Field>> LAYOUT_FIELDS = new ConcurrentHashMap<>();

    /** The object fields of each section class, among which its content is, found once per class. */
    private static final Map<Class<?>, List<Field>> OBJECT_FIELDS = new ConcurrentHashMap<>();

    /**
     * Counts [sections] as one page on {@link #ROUTE}, with the layout of each section that names
     * one, and each grid section on {@link #ITEM_ROUTE} with its items' marks, before either switch
     * decides anything, so a page nothing left still shows on the lines.
     */
    static void countLayouts(List<?> sections) throws IllegalAccessException {
        if (sections == null) return;
        FeedFilterCounters.sawList(ROUTE, sections.size());
        for (Object section : sections) {
            String layout = layoutOf(section);
            if (layout != null) FeedFilterCounters.sawKind(ROUTE, layout);
        }
        countItems(ExploreModel.reader, sections);
    }

    /** Counts each grid section of [sections] and the marks of its items on {@link #ITEM_ROUTE}. */
    private static void countItems(ExploreModel.Reader reader, List<?> sections) throws IllegalAccessException {
        boolean unread = false;
        for (Object section : sections) {
            if (!isGrid(section)) continue;
            if (reader.contentType() == null) {
                unread = true;
                continue;
            }
            Object content = contentOf(reader, section);
            List<?> items = content == null ? null : reader.items(content);
            if (items == null) continue;
            FeedFilterCounters.sawList(ITEM_ROUTE, items.size());
            for (Object item : items) {
                Object media = item == null ? null : reader.media(item);
                if (media == null) continue;
                for (String mark : marks(reader, media)) FeedFilterCounters.sawKind(ITEM_ROUTE, mark);
            }
        }
        if (unread) HookStatus.counted(FamilyNames.EXPLORE_GRID, ITEMS_UNREAD);
    }

    /**
     * The marks [media] carries, for {@link #ITEM_ROUTE}'s line: wider than tall (a video, or
     * anything else), a long video's title, a video over {@link #LONG_SECONDS}, and its product type.
     * Only fixed words and Instagram's own product type names, never anything that names the post.
     */
    static List<String> marks(ExploreModel.Reader reader, Object media) {
        List<String> marks = new ArrayList<>(4);
        if (landscape(reader, media)) marks.add(isVideo(reader, media) ? MARK_WIDE_VIDEO : MARK_WIDE);
        if (reader.longformTitle(media) != null) marks.add(MARK_LONG_FORM);
        Double seconds = reader.duration(media);
        if (seconds != null && seconds > LONG_SECONDS) marks.add(MARK_LONG);
        String product = reader.productType(media);
        if (product != null) marks.add(MARK_PRODUCT + (plainName(product) ? product : "other"));
        return marks;
    }

    /** Whether [name] is a short lower-case word with underscores, as Instagram's product types are. */
    private static boolean plainName(String name) {
        if (name.isEmpty() || name.length() > 32) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if ((c < 'a' || c > 'z') && c != '_') return false;
        }
        return true;
    }

    /**
     * Whether [media] is a wide video that Hide wide videos in Explore takes out of a grid section: a
     * video, not a reel, posted wider than tall, or, where its size isn't known, one of Instagram's
     * long videos, which it makes for a landscape screen. Square and tall videos and every reel stay.
     */
    static boolean isWideVideo(ExploreModel.Reader reader, Object media) {
        if (media == null || !isVideo(reader, media) || REEL.equals(reader.productType(media))) return false;
        Integer width = reader.width(media);
        Integer height = reader.height(media);
        if (width != null && height != null && width > 0 && height > 0) return width > height;
        return reader.longformTitle(media) != null;
    }

    private static boolean isVideo(ExploreModel.Reader reader, Object media) {
        Integer type = reader.mediaType(media);
        return type != null && type == VIDEO;
    }

    private static boolean landscape(ExploreModel.Reader reader, Object media) {
        Integer width = reader.width(media);
        Integer height = reader.height(media);
        return width != null && height != null && height > 0 && width > height;
    }

    /**
     * What leaves one grid section: which of its items, and where its ad's tile is. A grid section
     * lays its items out in order, three to a row, and Instagram numbers the tiles from the list as it
     * builds them, so a shorter list closes up with no hole. To keep the last row as full as Instagram
     * sent it, the posts at the end of the list go too, as many as make what leaves whole rows.
     */
    static final class GridCut {
        final Object content;
        final List<?> items;
        final boolean[] going;
        /** The item the section's ad takes the place of, or -1. It never leaves. */
        final int ad;
        final int wide;
        /** The posts leaving for their AI label, wide videos among them counted as wide. */
        final int labeled;
        final int filler;

        GridCut(Object content, List<?> items, boolean[] going, int ad, int wide, int labeled, int filler) {
            this.content = content;
            this.items = items;
            this.going = going;
            this.ad = ad;
            this.wide = wide;
            this.labeled = labeled;
            this.filler = filler;
        }

        /** Whether nothing but the ad's place would be left, so the section goes whole. */
        boolean emptiesTheSection() {
            for (int i = 0; i < going.length; i++) {
                if (!going[i] && i != ad) return false;
            }
            return true;
        }

        /** Takes the items out, from the end so each index still holds, and moves the ad's place down past those before it. */
        void apply(ExploreModel.Reader reader) {
            int slot = ad;
            for (int i = going.length - 1; i >= 0; i--) {
                if (!going[i]) continue;
                items.remove(i);
                if (i < ad) slot--;
            }
            if (ad >= 0 && slot != ad) reader.setAdSlot(content, slot);
        }
    }

    /**
     * The cut [section] takes when it's a grid section holding a wide video, with [wide], or a post
     * carrying Instagram's AI label, with [labeled] (#174), or null.
     */
    static GridCut cut(ExploreModel.Reader reader, Object section, boolean wide, boolean labeled) throws IllegalAccessException {
        if (!isGrid(section)) return null;
        Object content = contentOf(reader, section);
        List<?> items = content == null ? null : reader.items(content);
        if (items == null || items.isEmpty()) return null;
        int size = items.size();
        Integer slot = reader.adSlot(content);
        int ad = slot == null || slot < 0 || slot >= size ? -1 : slot;
        boolean[] going = new boolean[size];
        int wideGoing = 0;
        int labeledGoing = 0;
        for (int i = 0; i < size; i++) {
            Object item = items.get(i);
            if (i == ad || item == null) continue;
            Object media = reader.media(item);
            if (wide && isWideVideo(reader, media)) {
                wideGoing++;
            } else if (labeled && media != null && reader.aiLabeled(media)) {
                labeledGoing++;
            } else {
                continue;
            }
            going[i] = true;
        }
        int gone = wideGoing + labeledGoing;
        if (gone == 0) return null;
        int filler = 0;
        for (int i = size - 1; i >= 0 && (gone + filler) % ROW != 0; i--) {
            if (going[i] || i == ad) continue;
            going[i] = true;
            filler++;
        }
        return new GridCut(content, items, going, ad, wideGoing, labeledGoing, filler);
    }

    /**
     * Takes the sections Instagram lays out around a tall reel ([tall], Hide tall reels in Explore,
     * #880) and its wide video sections ([wide], Hide wide videos in Explore, #985) out of
     * [sections]. Each section of an Explore page fills its own block of the grid and names its
     * layout, so taking a whole section out leaves the blocks around it as they were and the grid
     * closes up. The few posts sharing a tall reel's block go with it. With [wide], a wide video
     * among a grid section's items leaves that section ({@link #cut}), and a grid section left with
     * nothing goes whole. A page whose sections would all go keeps them, and its items, since
     * Explore shows its loading placeholder for a page with nothing in it. With [labeled] (Hide
     * AI-labeled posts on Home, #174), a grid section's posts carrying Instagram's AI label leave it
     * the same way. Answers how many sections and items went. Throws only what the lists throw,
     * which {@link #hide} catches.
     */
    static int drop(List<?> sections, boolean tall, boolean wide, boolean labeled) throws IllegalAccessException {
        if (sections == null || sections.isEmpty()) return 0;
        ExploreModel.Reader reader = ExploreModel.reader;
        Map<Object, GridCut> cuts = new IdentityHashMap<>();
        int going = 0;
        for (Object section : sections) {
            if (tall && isTall(section) || wide && isWide(section)) {
                going++;
            } else if (wide || labeled) {
                GridCut cut = cut(reader, section, wide, labeled);
                if (cut == null) continue;
                cuts.put(section, cut);
                if (cut.emptiesTheSection()) going++;
            }
        }
        if (going == 0 && cuts.isEmpty()) return 0;
        if (going == sections.size()) {
            int kept = going;
            Logger.printDebug(() -> "Explore: kept a page of " + kept + " sections that would all go, so it isn't left empty");
            return 0;
        }
        int tallGone = 0;
        int wideGone = 0;
        int wideItems = 0;
        int labeledGone = 0;
        int labeledItems = 0;
        int filler = 0;
        for (Iterator<?> each = sections.iterator(); each.hasNext(); ) {
            Object section = each.next();
            GridCut cut = cuts.get(section);
            if (tall && isTall(section)) {
                each.remove();
                tallGone++;
            } else if (wide && isWide(section)) {
                String layout = layoutOf(section);
                each.remove();
                wideGone++;
                HookStatus.counted(FamilyNames.EXPLORE_GRID, DROPPED_WIDE);
                Logger.printDebug(() -> "Explore: left out a wide video section, layout " + layout);
            } else if (cut != null) {
                if (cut.emptiesTheSection()) {
                    each.remove();
                    if (cut.wide > 0) {
                        wideGone++;
                        HookStatus.counted(FamilyNames.EXPLORE_GRID, DROPPED_WIDE);
                    } else {
                        labeledGone++;
                    }
                } else {
                    cut.apply(reader);
                }
                wideItems += cut.wide;
                labeledItems += cut.labeled;
                filler += cut.filler;
                for (int i = 0; i < cut.wide; i++) HookStatus.counted(FamilyNames.EXPLORE_GRID, DROPPED_WIDE_ITEMS);
                for (int i = 0; i < cut.labeled; i++) HookStatus.counted(FamilyNames.EXPLORE_GRID, DROPPED_LABELED_ITEMS);
                int took = cut.wide;
                int tookLabeled = cut.labeled;
                int rowFill = cut.filler;
                Logger.printDebug(() -> "Explore: left out " + took + " wide videos, " + tookLabeled + " AI-labeled posts and "
                        + rowFill + " posts to fill the row from a grid section");
            }
        }
        int left = sections.size();
        if (tallGone > 0) {
            int dropped = tallGone;
            HookStatus.counted(FamilyNames.EXPLORE_GRID, DROPPED_TALL);
            FeedFilterCounters.removed(ROUTE, tallGone, TALL_REASON);
            Logger.printDebug(() -> "Explore: left out " + dropped + " tall reel sections, " + left + " sections stay");
        }
        if (wideGone > 0) FeedFilterCounters.removed(ROUTE, wideGone, WIDE_REASON);
        if (labeledGone > 0) FeedFilterCounters.removed(ROUTE, labeledGone, LABELED_REASON);
        if (wideItems > 0) FeedFilterCounters.removed(ITEM_ROUTE, wideItems, WIDE_REASON);
        if (labeledItems > 0) FeedFilterCounters.removed(ITEM_ROUTE, labeledItems, LABELED_REASON);
        if (filler > 0) FeedFilterCounters.removed(ITEM_ROUTE, filler, ROW_REASON);
        return tallGone + wideGone + labeledGone + wideItems + labeledItems + filler;
    }

    /** Whether [section] lays its items out as a plain grid: its layout is one of the {@link #GRID_LAYOUTS}. */
    static boolean isGrid(Object section) throws IllegalAccessException {
        String layout = layoutOf(section);
        return layout != null && GRID_LAYOUTS.contains(layout);
    }

    /** [section]'s content, the one of its fields holding the reader's content type, or null. */
    static Object contentOf(ExploreModel.Reader reader, Object section) throws IllegalAccessException {
        Class<?> type = section == null ? null : reader.contentType();
        if (type == null) return null;
        List<Field> fields = OBJECT_FIELDS.get(section.getClass());
        if (fields == null) {
            fields = new ArrayList<>();
            for (Class<?> at = section.getClass(); at != null && at != Object.class; at = at.getSuperclass()) {
                for (Field field : at.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
                    field.setAccessible(true);
                    fields.add(field);
                }
            }
            OBJECT_FIELDS.put(section.getClass(), fields);
        }
        for (Field field : fields) {
            if (field.getType() != type) continue;
            Object content = field.get(section);
            if (content != null) return content;
        }
        return null;
    }

    /** Whether [section] is laid out around a tall reel: one of its enum fields holds a {@link #TALL_LAYOUT} layout. */
    static boolean isTall(Object section) throws IllegalAccessException {
        if (section == null) return false;
        for (Field field : layoutFields(section.getClass())) {
            Object layout = field.get(section);
            if (layout instanceof Enum && ((Enum<?>) layout).name().startsWith(TALL_LAYOUT)) return true;
        }
        return false;
    }

    /** Whether [section] is a wide video's: one of its enum fields holds one of the {@link #WIDE_LAYOUTS}. */
    static boolean isWide(Object section) throws IllegalAccessException {
        if (section == null) return false;
        for (Field field : layoutFields(section.getClass())) {
            Object layout = field.get(section);
            if (layout instanceof Enum && WIDE_LAYOUTS.contains(((Enum<?>) layout).name())) return true;
        }
        return false;
    }

    /** The name of [section]'s layout, its first enum field that holds one, or null. */
    static String layoutOf(Object section) throws IllegalAccessException {
        if (section == null) return null;
        for (Field field : layoutFields(section.getClass())) {
            Object layout = field.get(section);
            if (layout instanceof Enum) return ((Enum<?>) layout).name();
        }
        return null;
    }

    private static List<Field> layoutFields(Class<?> type) {
        List<Field> known = LAYOUT_FIELDS.get(type);
        if (known != null) return known;
        List<Field> found = new ArrayList<>();
        for (Class<?> at = type; at != null && at != Object.class; at = at.getSuperclass()) {
            for (Field field : at.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || !Enum.class.isAssignableFrom(field.getType())) continue;
                field.setAccessible(true);
                found.add(field);
            }
        }
        LAYOUT_FIELDS.put(type, found);
        return found;
    }

    /**
     * Injected right after the Explore fragment builds its grid adapter, with the load more row
     * state it hands that adapter. The adapter's type also draws other grids, a location's page
     * among them, so the state is what marks Explore's row. Held weakly. Never throws.
     */
    public static void track(Object state) {
        try {
            if (state != null) EXPLORE_STATES.put(state, Boolean.TRUE);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPLORE_GRID, "explore row", failure);
        }
    }

    /**
     * Injected where a load more button binds and asks whether to show itself, with the row's state
     * and Instagram's answer, non-zero for yes. Instagram shows the row, a "+" that fetches one more
     * page, on any empty grid, so for Explore's state this answers 0 while Hide the Explore grid is
     * on, and the button hides itself. Every other list gets Instagram's answer. Never throws.
     */
    public static int loadMoreRow(Object state, int show) {
        try {
            if (show == 0 || state == null || !EXPLORE_STATES.containsKey(state)) return show;
            HookStatus.invoked(FamilyNames.EXPLORE_GRID);
            if (!Utils.settingsReady() || !Settings.HIDE_EXPLORE_GRID.get()) return show;
            return 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.EXPLORE_GRID, "load more row", failure);
            return show;
        }
    }
}
