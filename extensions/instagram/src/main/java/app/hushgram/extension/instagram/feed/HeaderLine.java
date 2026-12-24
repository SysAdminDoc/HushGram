/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import androidx.annotation.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * Helper for the Hide the line under names patch (#771). The line under a feed post's author shows
 * the song, the place, "Made with Edits" and Instagram's other labels, sliding from one to the next
 * when there are two or more. Instagram decides that from a list of label kinds (an enum whose
 * constants keep their own names, LOCATION, CLIPS_AUDIO_ATTRIBUTION, MUSIC_ATTRIBUTION and the rest)
 * while it builds the post's header: two or more slide, one stays put, none gives the header with the
 * name alone, centered beside the picture.
 *
 * <p>The patch hands that list over right where Instagram counts it, and with the switch on this
 * takes off the kinds in the groups picked under it ({@link #OFFERED}: the song, the place, the
 * suggestion lines and the other labels, all picked to start). The disclosure labels, Sponsored and
 * Paid partnership, always stay. Of the kinds left alone only the first stays, so it stays put instead
 * of taking turns, and with nothing left the post gets Instagram's own name-only header, with no empty
 * line left behind.
 *
 * <p>Reels have a switch and a pick of their own. There the line is already built when the props of
 * the reel's author row are made: one label, a sliding line of turns, or Instagram's empty line. The
 * patch hands it to {@link #reelLine} first thing in that constructor, past Sponsored and Paid
 * partnership. A label alone stays when its group isn't picked; a sliding line keeps the turn of a
 * disclosure, or else its first turn of a group that isn't picked, on its own.
 *
 * <p>Hide AI labels under names (#787) takes only the AI labels off both lines: AI info, the
 * AI-generated profile label, Translated with AI and Meta AI's credits. On a post that's its kinds
 * by name. On a reel it's a single label by the kind the patch read for its class (its shape on builds that keep
 * toString), or a sliding line's AI turns, where the first
 * other turn stays on its own. The same switch takes the "Translate with AI" offer off captions: the
 * caption's pill builder asks {@link #dropsPill} with the pill's kind before it switches on it, and a
 * yes gets Instagram's own empty pill.
 */
public final class HeaderLine {
    static final String HOOK = "header line";
    static final String COUNT_HIDDEN = "header labels hidden";
    static final String COUNT_LEFT = "header labels left by the pick";
    static final String COUNT_ONE_LEFT = "header labels cut so one stays put";
    static final String COUNT_UNKNOWN = "header labels of an unknown type";

    /** The groups the pick under each switch names, in the order its list shows them. */
    public static final String SONG = "SONG";
    public static final String PLACE = "PLACE";
    public static final String SUGGESTED = "SUGGESTED";
    public static final String OTHER = "OTHER";
    public static final List<String> OFFERED = Collections.unmodifiableList(Arrays.asList(SONG, PLACE, SUGGESTED, OTHER));

    /** Every group picked, the pick's start: the whole line goes, as before it had a pick. */
    public static final String ALL = "SONG,PLACE,SUGGESTED,OTHER";

    /** The kinds that stay: an ad's Sponsored and a paid partnership's label. */
    static final Set<String> KEPT = new HashSet<>(Arrays.asList("SPONSORED", "ORGANIC_BRANDED_CONTENT"));

    /** The feed's kinds in a group other than {@link #OTHER}, by their names on 457. */
    static final Map<String, String> FEED_GROUPS = groups(
            SONG, "CLIPS_AUDIO_ATTRIBUTION", "MUSIC_ATTRIBUTION", "DOLBY_ATMOS_ATTRIBUTION",
            PLACE, "LOCATION",
            SUGGESTED, "MEDIA_TOPIC", "CARRERA_TOPIC_ATTRIBUTION");

    static final String REEL_HOOK = "reel header line";
    static final String COUNT_REEL_HIDDEN = "reel header lines hidden";
    static final String COUNT_REEL_KEPT = "reel header lines cut to a disclosure";
    static final String COUNT_REEL_LEFT = "reel header lines left by the pick";

    /** The same two on a reel, as the reel line's own kinds name them on 456. */
    static final Set<String> REEL_KEPT = new HashSet<>(Arrays.asList("SPONSORED_LABEL", "PAID_PARTNERSHIP"));

    /** A sliding reel line's turn kinds in a group other than {@link #OTHER}, by their names on 457. */
    static final Map<String, String> REEL_GROUPS = groups(
            SONG, "MUSIC", "DOLBY_ATMOS",
            PLACE, "LOCAL_BUSINESS",
            SUGGESTED, "SUGGESTED_IN_TOPIC", "PUBLIC_ACCOUNT_FOLLOWERS");

    /** A reel's single label in a group other than {@link #OTHER}, by how its toString opens on 457. */
    static final Map<String, String> REEL_SHAPE_GROUPS = groups(
            SONG, "Music", "GlimmerMusic",
            PLACE, "LocalBusiness",
            SUGGESTED, "SuggestedInTopic", "PublicAccountFollowers");

    static final String COUNT_AI_HIDDEN = "AI labels hidden";

    /** What the report counts each "Translate with AI" offer taken off a caption (#787). */
    static final String COUNT_TRANSLATE_HIDDEN = "Translate with AI offers hidden";

    /** The step a failure in {@link #dropsPill} is reported under. */
    static final String PILL_HOOK = "caption translate pill";

    /**
     * The kind of caption pill that offers "Translate with AI" on a reel's or post's caption, as 457 names it (#787).
     * Its sibling META_AI_TRANSLATED, the "Translated with AI" pill that leads back to the original words, stays, and
     * so do the plain translate pills (BYOA_TRANSLATE, BYOA_TRANSLATED) and the creator's own ones.
     */
    static final String TRANSLATE_PILL = "META_AI_TRANSLATE";

    /** The AI label kinds, as the feed's kinds and the reel line's kinds name them on 457 (#787). */
    static final Set<String> AI_KINDS = new HashSet<>(Arrays.asList("META_AI", "AI_CHARACTER", "VOWEL_AI_ATTRIBUTION",
            "TRANSLATED_WITH_AI", "META_AI_VIDEO_ATTRIBUTION", "META_AI_APP_ATTRIBUTION", "META_AI_IMAGINE_VIDEO",
            "VIBES_APP_ATTRIBUTION", "GEN_AI_ATTRIBUTION", "AIGM_ACCOUNT_LABEL", "AIGM_MEDIA_LABEL"));

    /** The reel line's AI shapes, by how their toString opens on 457, up to its parenthesis (#787). */
    static final Set<String> AI_SHAPES = new HashSet<>(Arrays.asList("AICharacterAttribution", "AIGMAccountLabel",
            "AIGMMediaLabel", "VowelAIAttribution", "TranslatedWithAI", "MetaAIAttribution", "MetaAIVideoAttribution"));

    /** How each class of reel line read so far opens its toString, up to its parenthesis. */
    private static final Map<Class<?>, String> SHAPE = new ConcurrentHashMap<>();

    /** The instance fields of each class a reel line's parts have been read from. */
    private static final Map<Class<?>, Field[]> FIELDS = new ConcurrentHashMap<>();

    /** The reel line classes by name with the kind each is made for, read once from {@link #reelKinds}. */
    @Nullable
    private static volatile Map<String, String> kindsByClass;

    private HeaderLine() {
    }

    /**
     * Filled by the patch with every line class Instagram's reel line factory makes, by class name, then "=" and the
     * kind it makes it for, entries split by ";" (#787). 460's build drops those classes' toString, so a single
     * label's kind is told by its class. Null unpatched.
     */
    @Nullable
    public static String reelKinds() {
        return null;
    }

    /**
     * [table] as {@link #reelKinds} writes it: class name to kind. A class made for kinds that don't agree on being
     * an AI label or on their group is kept with no kind, so it's told by its shape as before.
     */
    static Map<String, String> parseKinds(@Nullable String table) {
        Map<String, String> kinds = new HashMap<>();
        if (table == null) return kinds;
        for (String entry : table.split(";")) {
            int is = entry.indexOf('=');
            if (is <= 0 || is == entry.length() - 1) continue;
            String type = entry.substring(0, is);
            String kind = entry.substring(is + 1);
            String before = kinds.get(type);
            if (before == null) kinds.put(type, kind);
            else if (!before.isEmpty() && !category(before).equals(category(kind))) kinds.put(type, "");
        }
        return kinds;
    }

    /** "AI" for an AI label's kind, otherwise the reel group it's in. */
    private static String category(String kind) {
        return AI_KINDS.contains(kind) ? "AI" : group(REEL_GROUPS, kind);
    }

    static void kindsForTests(@Nullable String table) {
        kindsByClass = table == null ? null : parseKinds(table);
    }

    /** The kind Instagram made the reel line [line] for, by its class, or null when the patch didn't name it. */
    @Nullable
    static String kindOf(@Nullable Object line) {
        if (line == null) return null;
        Map<String, String> kinds = kindsByClass;
        if (kinds == null) {
            kinds = parseKinds(reelKinds());
            kindsByClass = kinds;
        }
        String kind = kinds.get(line.getClass().getName());
        return kind == null || kind.isEmpty() ? null : kind;
    }

    /** [line]'s kind when the patch named its class, or else how its toString opens, for the log. */
    private static String label(Object line) {
        String kind = kindOf(line);
        return kind != null ? kind : shape(line);
    }

    /** [pairs]: a group, then the names in it, then the next group and its names. */
    private static Map<String, String> groups(String... pairs) {
        Map<String, String> groups = new HashMap<>();
        String group = null;
        for (String name : pairs) {
            if (OFFERED.contains(name)) group = name;
            else groups.put(name, group);
        }
        return Collections.unmodifiableMap(groups);
    }

    /** The offered groups in [saved], without blanks, repeats or anything this doesn't offer. */
    public static Set<String> parse(@Nullable String saved) {
        Set<String> picked = new LinkedHashSet<>();
        if (saved == null) return picked;
        for (String part : saved.split(",")) {
            String name = part.trim();
            if (OFFERED.contains(name)) picked.add(name);
        }
        return picked;
    }

    /** [picked] as the saved value, in the order the groups are offered. */
    public static String join(Set<String> picked) {
        List<String> names = new ArrayList<>();
        for (String name : OFFERED) {
            if (picked.contains(name)) names.add(name);
        }
        return String.join(",", names);
    }

    /** The label kinds of a feed post's header: [kinds] without the picked groups while the switch is on. */
    @Nullable
    public static List<?> kinds(@Nullable List<?> kinds) {
        return kinds(kinds, HeaderLine::wanted, HeaderLine::feedPicks, HeaderLine::aiWanted);
    }

    static List<?> kinds(@Nullable List<?> kinds, BooleanSupplier on) {
        return kinds(kinds, on, () -> parse(ALL), () -> false);
    }

    /**
     * [kinds] while [on] without the kinds in the groups [picks] names, the disclosure labels always kept,
     * and of the kinds left alone only the first, so the line stays put (#771). With [on] off, [ai] takes
     * only the AI labels out (#787), and with it on, the AI labels go whatever the pick.
     */
    static List<?> kinds(@Nullable List<?> kinds, BooleanSupplier on, Supplier<Set<String>> picks, BooleanSupplier ai) {
        if (kinds == null || kinds.isEmpty()) return kinds;
        try {
            HookStatus.invoked(FamilyNames.FEED_HEADER_LINE);
            boolean all = on.getAsBoolean();
            boolean aiOn = ai.getAsBoolean();
            if (!all && !aiOn) return kinds;
            Set<String> hidden = all ? picks.get() : Collections.emptySet();
            boolean left = false;
            List<Object> kept = new ArrayList<>(kinds.size());
            for (Object kind : kinds) {
                // Anything that isn't one of Instagram's kinds stays, so a changed list is left as it came.
                if (!(kind instanceof Enum)) {
                    HookStatus.counted(FamilyNames.FEED_HEADER_LINE, COUNT_UNKNOWN);
                    kept.add(kind);
                    continue;
                }
                String name = ((Enum<?>) kind).name();
                if (aiOn && AI_KINDS.contains(name)) {
                    HookStatus.counted(FamilyNames.FEED_HEADER_LINE, all ? COUNT_HIDDEN : COUNT_AI_HIDDEN);
                } else if (!all || KEPT.contains(name)) {
                    kept.add(kind);
                } else if (hidden.contains(group(FEED_GROUPS, name))) {
                    HookStatus.counted(FamilyNames.FEED_HEADER_LINE, COUNT_HIDDEN);
                } else if (left) {
                    HookStatus.counted(FamilyNames.FEED_HEADER_LINE, COUNT_ONE_LEFT);
                } else {
                    left = true;
                    HookStatus.counted(FamilyNames.FEED_HEADER_LINE, COUNT_LEFT);
                    kept.add(kind);
                }
            }
            List<?> answer = kept.size() == kinds.size() ? kinds : kept;
            Logger.printDebug(() -> "Line under a name: " + names(kinds) + " shows " + names(answer));
            return answer;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HEADER_LINE, HOOK, failure);
            return kinds;
        }
    }

    /** The group [name] is in, by [groups], and {@link #OTHER} for any name it doesn't list. */
    static String group(Map<String, String> groups, String name) {
        String group = groups.get(name);
        return group == null ? OTHER : group;
    }

    /** [kinds] by name, for the log. */
    private static String names(List<?> kinds) {
        List<String> names = new ArrayList<>(kinds.size());
        for (Object kind : kinds) {
            names.add(kind instanceof Enum ? ((Enum<?>) kind).name() : kind == null ? "null" : kind.getClass().getName());
        }
        return names.toString();
    }

    static boolean wanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.HIDE_FEED_HEADER_LINE.get();
    }

    static Set<String> feedPicks() {
        return parse(Settings.FEED_HEADER_LINE_HIDDEN.get());
    }

    static Set<String> reelPicks() {
        return parse(Settings.REEL_HEADER_LINE_HIDDEN.get());
    }

    /**
     * Asked by the caption's pill builder with the kind of pill it's about to make (#787): true while Hide AI labels
     * under names is on and the pill is the "Translate with AI" offer, so the builder makes its empty pill instead and
     * the caption shows without the offer. False for any other pill, with the switch off, HushGram paused, the settings
     * not read yet, or anything thrown. Never throws.
     */
    public static boolean dropsPill(@Nullable Object kind) {
        return dropsPill(kind, HeaderLine::aiWanted);
    }

    static boolean dropsPill(@Nullable Object kind, BooleanSupplier ai) {
        try {
            if (!(kind instanceof Enum) || !TRANSLATE_PILL.equals(((Enum<?>) kind).name())) return false;
            HookStatus.invoked(FamilyNames.FEED_HEADER_LINE);
            if (!ai.getAsBoolean()) return false;
            HookStatus.counted(FamilyNames.FEED_HEADER_LINE, COUNT_TRANSLATE_HIDDEN);
            Logger.printDebug(() -> "Caption: left out the Translate with AI offer");
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HEADER_LINE, PILL_HOOK, failure);
            return false;
        }
    }

    static boolean aiWanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.HIDE_AI_HEADER_LABELS.get();
    }

    /**
     * The line under a reel's author, as the props of the reel's author row are built: [line] with the
     * switch on is [none], Instagram's own empty line, or a part of it. A single label stays when its
     * group isn't picked, and a sliding line keeps the turn of a disclosure label in it, or else its first
     * turn of a group that isn't picked. The patch leaves Sponsored and Paid partnership lines alone before
     * asking. Any other answer, or anything that throws, is [line] as it came.
     */
    public static Object reelLine(@Nullable Object line, @Nullable Object none) {
        return reelLine(line, none, HeaderLine::reelWanted, HeaderLine::reelPicks, HeaderLine::aiWanted);
    }

    static Object reelLine(@Nullable Object line, @Nullable Object none, BooleanSupplier on) {
        return reelLine(line, none, on, () -> parse(ALL), () -> false);
    }

    /** As {@link #reelLine(Object, Object)}, and with [on] off, [ai] takes only an AI label off (#787). */
    static Object reelLine(@Nullable Object line, @Nullable Object none, BooleanSupplier on, Supplier<Set<String>> picks,
                           BooleanSupplier ai) {
        if (line == null || none == null || line == none) return line;
        try {
            HookStatus.invoked(FamilyNames.FEED_HEADER_LINE);
            boolean aiOn = ai.getAsBoolean();
            if (!on.getAsBoolean()) {
                if (!aiOn) return line;
                Object kept = withoutAi(line, none);
                if (kept != line) HookStatus.counted(FamilyNames.FEED_HEADER_LINE, COUNT_AI_HIDDEN);
                Logger.printDebug(() -> "Line under a reel's name, AI labels only: " + label(line) + " shows "
                        + (kept == none ? "nothing" : label(kept)));
                return kept;
            }
            Object kept = picked(line, none, picks.get(), aiOn);
            HookStatus.counted(FamilyNames.FEED_HEADER_LINE,
                    kept == none ? COUNT_REEL_HIDDEN : kept == line ? COUNT_REEL_LEFT : COUNT_REEL_KEPT);
            Logger.printDebug(() -> "Line under a reel's name: " + label(line) + " shows "
                    + (kept == none ? "nothing" : label(kept)));
            return kept;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.FEED_HEADER_LINE, REEL_HOOK, failure);
            return line;
        }
    }

    /**
     * [line] by the groups [hidden] names: a single label stays when its group isn't one of them, and an
     * AI label goes too with [ai] on. A sliding line gives {@link #disclosureTurn}, or with none its first
     * turn the same rules leave alone, on its own. Anything else is [none].
     */
    static Object picked(Object line, Object none, Set<String> hidden, boolean ai) throws IllegalAccessException {
        List<?> turns = turns(line);
        if (turns == null) {
            String kind = kindOf(line);
            String group = kind != null ? group(REEL_GROUPS, kind) : group(REEL_SHAPE_GROUPS, shape(line));
            boolean left = !hidden.contains(group) && !(ai && aiShape(line));
            return left ? line : none;
        }
        Object disclosure = disclosureTurn(line, none);
        if (disclosure != none) return disclosure;
        for (Object turn : turns) {
            if (turn == null) continue;
            Enum<?> kind = null;
            Object shown = null;
            for (Object value : values(turn)) {
                if (value instanceof Enum) kind = (Enum<?>) value;
                else if (value != null) shown = value;
            }
            if (kind == null || hidden.contains(group(REEL_GROUPS, kind.name()))) continue;
            if (ai && (AI_KINDS.contains(kind.name()) || aiShape(shown))) continue;
            if (sameKind(shown, none)) return shown;
        }
        return none;
    }

    /** The turns of a sliding line, the list among its fields, or null for a line that isn't one. */
    @Nullable
    private static List<?> turns(Object line) throws IllegalAccessException {
        List<?> turns = null;
        for (Object value : values(line)) {
            if (value instanceof List) turns = (List<?>) value;
        }
        return turns;
    }

    /**
     * A sliding line holds its turns in a list, each turn a label kind (an enum keeping Instagram's
     * names) beside the line it shows. The first turn of a {@link #REEL_KEPT} kind whose line is the
     * same kind of thing as [none] is what stays, and with none of those it's [none].
     */
    static Object disclosureTurn(Object line, Object none) throws IllegalAccessException {
        List<?> turns = turns(line);
        if (turns == null) return none;
        for (Object turn : turns) {
            if (turn == null) continue;
            Enum<?> kind = null;
            Object shown = null;
            for (Object value : values(turn)) {
                if (value instanceof Enum) kind = (Enum<?>) value;
                else if (value != null) shown = value;
            }
            if (kind != null && REEL_KEPT.contains(kind.name()) && sameKind(shown, none)) return shown;
        }
        return none;
    }

    /**
     * [line] without its AI label: [none] for an AI shape alone. A sliding line with an AI turn keeps the first
     * other turn whose line is the same kind of thing as [none], on its own, or becomes [none]. Any other line is
     * [line] as it came.
     */
    static Object withoutAi(Object line, Object none) throws IllegalAccessException {
        if (aiShape(line)) return none;
        List<?> turns = turns(line);
        if (turns == null) return line;
        boolean labeled = false;
        Object first = null;
        for (Object turn : turns) {
            if (turn == null) continue;
            Enum<?> kind = null;
            Object shown = null;
            for (Object value : values(turn)) {
                if (value instanceof Enum) kind = (Enum<?>) value;
                else if (value != null) shown = value;
            }
            if (kind == null) continue;
            if (AI_KINDS.contains(kind.name())) labeled = true;
            else if (first == null && sameKind(shown, none) && !aiShape(shown)) first = shown;
        }
        if (!labeled) return line;
        return first != null ? first : none;
    }

    /** Whether [line] is an AI label: by the kind its class is made for, or else one of {@link #AI_SHAPES}. */
    static boolean aiShape(@Nullable Object line) {
        if (line == null) return false;
        String kind = kindOf(line);
        return kind != null ? AI_KINDS.contains(kind) : AI_SHAPES.contains(shape(line));
    }

    /** How [line]'s toString opens, up to its parenthesis or whole without one, read once for its class. */
    static String shape(@Nullable Object line) {
        if (line == null) return "";
        String known = SHAPE.get(line.getClass());
        if (known == null) {
            String text = String.valueOf(line);
            int open = text.indexOf('(');
            known = open >= 0 ? text.substring(0, open) : text;
            SHAPE.put(line.getClass(), known);
        }
        return known;
    }

    /** Whether [shown] is everything [none] is: it implements each of the interfaces [none]'s class does. */
    static boolean sameKind(@Nullable Object shown, Object none) {
        Class<?>[] kinds = none.getClass().getInterfaces();
        if (shown == null || kinds.length == 0) return false;
        for (Class<?> kind : kinds) {
            if (!kind.isInstance(shown)) return false;
        }
        return true;
    }

    /** The values of [owner]'s own instance fields, read once per class for their fields. */
    private static List<Object> values(Object owner) throws IllegalAccessException {
        Field[] fields = FIELDS.get(owner.getClass());
        if (fields == null) {
            List<Field> own = new ArrayList<>();
            for (Field field : owner.getClass().getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                own.add(field);
            }
            fields = own.toArray(new Field[0]);
            FIELDS.put(owner.getClass(), fields);
        }
        List<Object> values = new ArrayList<>(fields.length);
        for (Field field : fields) values.add(field.get(owner));
        return values;
    }

    static boolean reelWanted() {
        return Utils.settingsReady() && !HushgramPause.isPaused() && Settings.HIDE_REEL_HEADER_LINE.get();
    }
}
