/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LongSparseArray;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.Reference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the reels a Likes grid has loaded, in the grid's order, for Swipe through liked reels (#1143).
 *
 * <p>Your activity > Likes is a Bloks screen, and each tile's tap action holds the item's id. Instagram's
 * obfuscated names change from build to build, so nothing here is named: it calibrates at tap time. It
 * looks through what the grid's adapters and the Bloks context hold for the id that was tapped, takes
 * the path that led there, and reads the same path in every other tile, with each position in a list
 * or an array left open. An id counts as a reel's in one of two ways. Where the tap hands Instagram's
 * open the item's type beside its id, "clips" for a reel, the id must have "clips" beside it. Where it
 * hands only the id, to an open of reels alone (Your activity's own, on 458), each call on the way from
 * the tile's tap action down to the id must be to the same function as the tapped one's: a Bloks call
 * keeps its function's minified name in an object of plain numbers or text, which the read compares
 * field by field. Photos, videos that aren't reels
 * and carousels have other types and other opens, so only reels come back. A call every tile makes,
 * such as one logging the tile, reads photos too, so of two readings by call the one holding all of
 * the other's reels and more is left out.
 *
 * <p>The read only follows fields and the contents of lists, arrays and maps, and calls none of
 * Instagram's methods. It stops at views, contexts, the session and fragment managers, which lead to
 * the rest of the app rather than the grid, and gives up after a set number of objects or
 * milliseconds, in which case Instagram's own open stands.
 */
final class LikedGrid {
    /** The type the Likes grid hands its open for a reel. */
    static final String REEL = "clips";

    /** The most reels one viewer pages through, the tapped one first. */
    static final int MOST = 50;

    /** How many objects one look may read, and how long it may take, before it gives up. */
    static final int NODES = 200_000;
    static final long MILLIS = 250;

    /** How deep a look goes from where it starts. */
    private static final int DEPTH = 40;

    /** How many places holding the tapped id it tries. */
    private static final int HITS = 16;

    /**
     * How far above the tapped id a tile's tap action may start: a call, its list of arguments, a
     * wrapped value, and a struct holding the id and its fields.
     */
    private static final int REACH = 5;

    /** How many steps to each place holding the id the debug log shows when nothing could be read. */
    private static final int TRAIL = 10;

    /** How far "clips" may sit from the id in a tap action kept as text. */
    private static final int TEXT_REACH = 48;

    private static final String LIST_TYPE = "androidx.recyclerview.widget.RecyclerView";
    private static final String HOLDER_TYPE = "androidx.recyclerview.widget.RecyclerView$ViewHolder";
    private static final String MANAGER_TYPE = "androidx.fragment.app.FragmentManager";
    private static final String SESSION_TYPE = "com.instagram.common.session.UserSession";

    /** What a read found: the reels to page through, the tapped one first, and where it sat among them all. */
    static final class Found {
        final List<String> ids;
        final int start;
        final int total;
        final String where;

        Found(List<String> ids, int start, int total, String where) {
            this.ids = ids;
            this.start = start;
            this.total = total;
            this.where = where;
        }
    }

    /** One step from an object to one it holds: a field, a map's key, or a place in a list or an array. */
    static final class Step {
        @Nullable final Field field;
        @Nullable final Object key;
        final int index;

        private Step(@Nullable Field field, @Nullable Object key, int index) {
            this.field = field;
            this.key = key;
            this.index = index;
        }

        static Step of(Field field) {
            return new Step(field, null, -1);
        }

        static Step key(Object key) {
            return new Step(null, key, -1);
        }

        static Step at(int index) {
            return new Step(null, null, index);
        }

        boolean isKey() {
            return field == null && index < 0;
        }

        boolean isIndex() {
            return index >= 0;
        }

        /** Whether the same path in another tile may hold anything here: a place, or a key that isn't a name. */
        boolean open() {
            return isIndex() || isKey() && !(key instanceof CharSequence);
        }

        boolean sameKind(Step other) {
            return isIndex() == other.isIndex() && isKey() == other.isKey() && (field == null) == (other.field == null);
        }
    }

    /** One place a look found the tapped id: the steps there, the objects along them, and how it held it. */
    private static final class Hit {
        final List<Step> steps;
        final List<Object> nodes;
        @Nullable final Pattern text;

        Hit(List<Step> steps, List<Object> nodes, @Nullable Pattern text) {
            this.steps = steps;
            this.nodes = nodes;
            this.text = text;
        }
    }

    /** One way of reading the grid: its reel ids in order, whether "clips" beside each marked it, and where. */
    private static final class Reading {
        final List<String> ids;
        final boolean typed;
        final String where;

        Reading(List<String> ids, boolean typed, String where) {
            this.ids = ids;
            this.typed = typed;
            this.where = where;
        }
    }

    /** How many objects a look may still read, and until when. */
    private static final class Budget {
        private final int most;
        private final long until;
        private int used;
        private boolean out;

        Budget(int most, long millis) {
            this.most = most;
            this.until = System.nanoTime() + millis * 1_000_000L;
        }

        /** Counts one object read and says whether the look has run out. */
        boolean spend() {
            if (out) return true;
            used++;
            if (used > most || (used & 255) == 0 && System.nanoTime() > until) out = true;
            return out;
        }

        boolean out() {
            return out;
        }
    }

    private interface Each {
        /** Takes one thing [step] leads to and says whether to go on. */
        boolean take(Step step, Object child);
    }

    private final String tapped;
    private final String shape;
    private final int nodes;
    private final long millis;
    private final Map<Class<?>, Field[]> fields = new HashMap<>();
    private final Map<Class<?>, Field[]> values = new HashMap<>();
    private final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<Hit> hits = new ArrayList<>();
    private final List<Reading> readings = new ArrayList<>();
    private final List<Step> path = new ArrayList<>();
    private final List<Object> trail = new ArrayList<>();
    private Budget budget;
    private int looked;
    private boolean ranOut;

    LikedGrid(String tapped, int nodes, long millis) {
        this.tapped = tapped;
        this.shape = shape(tapped);
        this.nodes = nodes;
        this.millis = millis;
    }

    /** The reels behind the grid [roots] holds, from the [tapped] one on, or null when they can't be read in order. */
    @Nullable
    static Found read(List<Object> roots, String tapped) {
        return new LikedGrid(tapped, NODES, MILLIS).find(roots);
    }

    /**
     * Where to look: the adapters of the lists [activity] shows, the biggest first, then the Bloks
     * [context] the tap was handed with.
     */
    static List<Object> roots(@Nullable Object activity, @Nullable Object context) {
        List<Object> roots = new ArrayList<>();
        if (activity instanceof Activity) {
            Window window = ((Activity) activity).getWindow();
            View decor = window == null ? null : window.peekDecorView();
            List<View> lists = new ArrayList<>();
            if (decor != null) lists(decor, lists);
            Collections.sort(lists, (a, b) -> Long.compare(area(b), area(a)));
            for (View list : lists) {
                Object adapter = adapter(list);
                if (adapter != null && !containsSame(roots, adapter)) roots.add(adapter);
            }
        }
        if (context != null && !containsSame(roots, context)) roots.add(context);
        return roots;
    }

    @Nullable
    Found find(List<Object> roots) {
        if (shape.indexOf('9') < 0) return null;
        budget = new Budget(nodes, millis);
        for (Object root : roots) {
            if (root == null || hits.size() >= HITS || budget.out()) break;
            trail.add(root);
            look(root, 0);
            trail.clear();
            path.clear();
        }
        looked = budget.used;
        ranOut = budget.out();
        budget = new Budget(nodes, millis);
        for (Hit hit : hits) {
            if (budget.out()) break;
            // The lowest tap action reading the grid wins, one marked by "clips" over one by its call,
            // and one by its call over one finding the tapped reel alone.
            Reading typed = null;
            Reading byCall = null;
            Reading alone = null;
            for (int up = hit.text != null ? 0 : 1; up <= (hit.text != null ? 0 : REACH); up++) {
                Reading reading = calibrate(hit, up, byCall == null);
                if (reading == null) continue;
                if (reading.typed && reading.ids.size() > 1) {
                    typed = reading;
                    break;
                }
                if (reading.ids.size() > 1) {
                    byCall = reading;
                } else if (alone == null) {
                    alone = reading;
                }
            }
            Reading kept = typed != null ? typed : byCall != null ? byCall : alone;
            if (kept != null) readings.add(kept);
        }
        ranOut |= budget.out();
        Reading best = best(readings);
        if (best == null) return null;
        int start = best.ids.indexOf(tapped);
        List<String> paged = new ArrayList<>(best.ids.subList(start, Math.min(best.ids.size(), start + MOST)));
        return new Found(paged, start, best.ids.size(), best.where);
    }

    /**
     * The reading to page through. One marked by "clips" beside its ids where there is one, the most
     * reels first. Otherwise one marked by its tap action's call, the most reels first, leaving out any
     * that holds every reel of another reading and more: a call every tile makes, such as one logging
     * the tile, reads the photos too, where the reel's own open reads the reels alone, even when it
     * finds only the tapped one. Null when no reading has the tapped reel and one more.
     */
    @Nullable
    private static Reading best(List<Reading> readings) {
        Reading best = null;
        for (Reading reading : readings) {
            if (reading.typed && reading.ids.size() > 1 && (best == null || reading.ids.size() > best.ids.size())) best = reading;
        }
        if (best != null) return best;
        for (Reading reading : readings) {
            if (reading.typed || reading.ids.size() < 2 || holdsAnother(reading, readings)) continue;
            if (best == null || reading.ids.size() > best.ids.size()) best = reading;
        }
        return best;
    }

    private static boolean holdsAnother(Reading reading, List<Reading> readings) {
        for (Reading other : readings) {
            if (other.ids.size() < reading.ids.size() && reading.ids.containsAll(other.ids)) return true;
        }
        return false;
    }

    /** Looks through [node] and what it holds for the tapped id. */
    private void look(Object node, int depth) {
        if (hits.size() >= HITS || budget.spend()) return;
        if (node instanceof String) {
            held((String) node);
            return;
        }
        if (depth >= DEPTH || skipped(node) || !seen.add(node)) return;
        children(node, (step, child) -> {
            path.add(step);
            trail.add(child);
            look(child, depth + 1);
            path.remove(path.size() - 1);
            trail.remove(trail.size() - 1);
            return hits.size() < HITS && !budget.out();
        });
    }

    /** Keeps the path to [text] when it's the tapped id, or a tap action written out that holds it next to "clips". */
    private void held(String text) {
        if (text.equals(tapped)) {
            hits.add(new Hit(new ArrayList<>(path), new ArrayList<>(trail), null));
            return;
        }
        if (text.length() <= tapped.length() || !text.contains(tapped)) return;
        Pattern pattern = textPattern(text);
        if (pattern != null) hits.add(new Hit(new ArrayList<>(path), new ArrayList<>(trail), pattern));
    }

    /**
     * The reel ids read the way [hit] holds the tapped one, with its tile's tap action [up] steps above
     * the id, or null when that reading doesn't give the tapped reel, or runs out. Below a
     * text hit, "clips" beside each id marks a reel; otherwise "clips" the same way from the action as
     * from the tapped one's, or failing that and when [calls], each call from the action down to the id
     * being to the same function as on the tapped one's way.
     */
    @Nullable
    private Reading calibrate(Hit hit, int up, boolean calls) {
        int at = hit.steps.size() - up;
        if (at < 0) return null;
        Object anchor = hit.nodes.get(at);
        List<Step> outer = hit.steps.subList(0, at);
        Set<String> ids = new LinkedHashSet<>();
        Consumer<Object> keep;
        boolean typed;
        if (hit.text != null) {
            typed = true;
            keep = candidate -> {
                if (!(candidate instanceof String)) return;
                Matcher match = hit.text.matcher((String) candidate);
                while (match.find()) ids.add(match.group(1));
            };
        } else {
            if (skipped(anchor)) return null;
            List<Step> inner = hit.steps.subList(at, hit.steps.size());
            List<Step> type = typePath(anchor, up + 1);
            Class<?> kind = anchor.getClass();
            typed = type != null;
            if (type != null) {
                keep = candidate -> {
                    if (candidate.getClass() != kind) return;
                    Object id = follow(candidate, inner);
                    if (id instanceof String && shape.equals(shape((String) id)) && REEL.equals(follow(candidate, type))) {
                        ids.add((String) id);
                    }
                };
            } else {
                if (!calls) return null;
                // Every call on the way from the action down to the id must be to the same function as
                // the tapped one's, so a wrapper every tile shares can't stand in for the reel's open.
                List<Map<Field, Object>> marks = new ArrayList<>();
                boolean marked = false;
                for (int i = at; i < hit.steps.size(); i++) {
                    Map<Field, Object> each = signature(hit.nodes.get(i), hit.steps.get(i).field);
                    marks.add(each);
                    marked |= !each.isEmpty();
                }
                if (!marked) return null;
                keep = candidate -> {
                    if (candidate.getClass() != kind) return;
                    Object node = candidate;
                    for (int i = 0; i < inner.size() && node != null; i++) {
                        if (!sameSignature(node, marks.get(i))) return;
                        node = follow(node, inner.get(i));
                    }
                    if (node instanceof String && shape.equals(shape((String) node))) ids.add((String) node);
                };
            }
        }
        walk(hit.nodes.get(0), outer, 0, keep);
        if (budget.out() || !ids.contains(tapped)) return null;
        return new Reading(new ArrayList<>(ids), typed, describe(hit, up, typed));
    }

    /**
     * What says which call [anchor] is, when it's a call in a Bloks tree: each object it holds, other
     * than through [through], the way to the id, whose fields all hold numbers, flags or text, as a
     * call's minified function name does. Empty when it holds none. Its own numbers aren't compared,
     * since a call keeps where it sits in the tile's code among them.
     */
    private Map<Field, Object> signature(Object anchor, @Nullable Field through) {
        Map<Field, Object> marks = new LinkedHashMap<>();
        Class<?> type = anchor.getClass();
        if (type.isArray() || framework(type)) return marks;
        for (Field field : fields(type)) {
            if (field.equals(through)) continue;
            try {
                Object value = field.get(anchor);
                if (value != null && valueFields(value.getClass()) != null) marks.put(field, value);
            } catch (Throwable unreadable) {
                // A field that can't be read says nothing about the call.
            }
        }
        return marks;
    }

    /** Whether [candidate] holds, in each of [marks]' fields, an object of the same class with the same values. */
    private boolean sameSignature(Object candidate, Map<Field, Object> marks) {
        try {
            for (Map.Entry<Field, Object> mark : marks.entrySet()) {
                Object value = mark.getKey().get(candidate);
                Object wanted = mark.getValue();
                if (value == null || value.getClass() != wanted.getClass()) return false;
                for (Field field : valueFields(wanted.getClass())) {
                    if (!Objects.equals(field.get(value), field.get(wanted))) return false;
                }
            }
            return true;
        } catch (Throwable unreadable) {
            return false;
        }
    }

    /**
     * [type]'s instance fields, up to the first framework class, when there's at least one and every
     * one holds a number, a flag or text, so two of its objects compare by value; null otherwise.
     */
    @Nullable
    private Field[] valueFields(Class<?> type) {
        if (values.containsKey(type)) return values.get(type);
        Field[] found = null;
        if (!type.isArray() && !framework(type)) {
            List<Field> kept = new ArrayList<>();
            boolean plain = true;
            for (Class<?> at = type; plain && at != null && !framework(at); at = at.getSuperclass()) {
                for (Field field : at.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers())) continue;
                    Class<?> held = field.getType();
                    if (!held.isPrimitive() && held != String.class) {
                        plain = false;
                        break;
                    }
                    try {
                        field.setAccessible(true);
                        kept.add(field);
                    } catch (Throwable closed) {
                        plain = false;
                        break;
                    }
                }
            }
            if (plain && !kept.isEmpty()) found = kept.toArray(new Field[0]);
        }
        values.put(type, found);
        return found;
    }

    /** Hands [keep] every object the [outer] steps reach from [node], with each open step taking every place. */
    private void walk(Object node, List<Step> outer, int from, Consumer<Object> keep) {
        if (budget.spend()) return;
        if (from == outer.size()) {
            keep.accept(node);
            return;
        }
        Step step = outer.get(from);
        if (!step.open()) {
            Object next = follow(node, step);
            if (next != null) walk(next, outer, from + 1, keep);
            return;
        }
        children(node, (each, child) -> {
            if (each.sameKind(step)) walk(child, outer, from + 1, keep);
            return !budget.out();
        });
    }

    /** The steps from [anchor] to a "clips" no more than [depth] steps down, or null. */
    @Nullable
    private List<Step> typePath(Object anchor, int depth) {
        List<Step> steps = new ArrayList<>();
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        return typePath(anchor, depth, steps, visited) ? steps : null;
    }

    private boolean typePath(Object node, int depth, List<Step> steps, Set<Object> visited) {
        if (budget.spend()) return false;
        if (node instanceof String) return REEL.equals(node);
        if (depth <= 0 || skipped(node) || !visited.add(node)) return false;
        boolean[] found = {false};
        children(node, (step, child) -> {
            steps.add(step);
            if (typePath(child, depth - 1, steps, visited)) {
                found[0] = true;
                return false;
            }
            steps.remove(steps.size() - 1);
            return !budget.out();
        });
        return found[0];
    }

    /** What [steps] lead to from [node], or null where one of them finds nothing. */
    @Nullable
    private Object follow(Object node, List<Step> steps) {
        Object at = node;
        for (Step step : steps) {
            if (at == null) return null;
            at = follow(at, step);
        }
        return at;
    }

    @Nullable
    private Object follow(Object node, Step step) {
        try {
            if (step.field != null) return step.field.getDeclaringClass().isInstance(node) ? step.field.get(node) : null;
            if (step.isKey()) {
                if (node instanceof Map && framework(node.getClass())) return ((Map<?, ?>) node).get(step.key);
                if (node instanceof JSONObject && step.key instanceof String) return ((JSONObject) node).opt((String) step.key);
                return null;
            }
            Object[] found = {null};
            children(node, (each, child) -> {
                if (!each.isIndex() || each.index != step.index) return each.index < step.index;
                found[0] = child;
                return false;
            });
            return found[0];
        } catch (Throwable unreadable) {
            return null;
        }
    }

    /** Hands [each] what [node] holds, in order: an array's or a list's items, a map's values, an object's fields. */
    private void children(Object node, Each each) {
        try {
            if (node instanceof Object[]) {
                Object[] items = (Object[]) node;
                for (int i = 0; i < items.length; i++) {
                    if (items[i] != null && !each.take(Step.at(i), items[i])) return;
                }
                return;
            }
            Class<?> type = node.getClass();
            if (type.isArray()) return;
            if (framework(type)) {
                frameworkChildren(node, each);
                return;
            }
            for (Field field : fields(type)) {
                Object value = field.get(node);
                if (value != null && !each.take(Step.of(field), value)) return;
            }
        } catch (Throwable unreadable) {
            // Something changed under the look or can't be read: what it holds is left out.
        }
    }

    private static void frameworkChildren(Object node, Each each) throws Exception {
        if (node instanceof List && node instanceof RandomAccess) {
            List<?> items = (List<?>) node;
            int size = items.size();
            for (int i = 0; i < size; i++) {
                Object item = items.get(i);
                if (item != null && !each.take(Step.at(i), item)) return;
            }
        } else if (node instanceof Collection) {
            int i = 0;
            for (Object item : (Collection<?>) node) {
                if (item != null && !each.take(Step.at(i), item)) return;
                i++;
            }
        } else if (node instanceof Map) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) node).entrySet()) {
                Object value = entry.getValue();
                if (value != null && entry.getKey() != null && !each.take(Step.key(entry.getKey()), value)) return;
            }
        } else if (node instanceof SparseArray) {
            SparseArray<?> items = (SparseArray<?>) node;
            for (int i = 0; i < items.size(); i++) {
                Object item = items.valueAt(i);
                if (item != null && !each.take(Step.at(i), item)) return;
            }
        } else if (node instanceof LongSparseArray) {
            LongSparseArray<?> items = (LongSparseArray<?>) node;
            for (int i = 0; i < items.size(); i++) {
                Object item = items.valueAt(i);
                if (item != null && !each.take(Step.at(i), item)) return;
            }
        } else if (node instanceof JSONArray) {
            JSONArray items = (JSONArray) node;
            for (int i = 0; i < items.length(); i++) {
                Object item = items.opt(i);
                if (item != null && item != JSONObject.NULL && !each.take(Step.at(i), item)) return;
            }
        } else if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            for (Iterator<String> keys = object.keys(); keys.hasNext(); ) {
                String key = keys.next();
                Object value = object.opt(key);
                if (value != null && value != JSONObject.NULL && !each.take(Step.key(key), value)) return;
            }
        }
    }

    /** [type]'s instance fields holding objects, its own first, up to the first framework class. */
    private Field[] fields(Class<?> type) {
        Field[] known = fields.get(type);
        if (known != null) return known;
        List<Field> found = new ArrayList<>();
        for (Class<?> at = type; at != null && !framework(at); at = at.getSuperclass()) {
            for (Field field : at.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
                try {
                    field.setAccessible(true);
                    found.add(field);
                } catch (Throwable closed) {
                    // A field that can't be opened is left out.
                }
            }
        }
        known = found.toArray(new Field[0]);
        fields.put(type, known);
        return known;
    }

    /**
     * Whether the look stops at [node]: views, contexts, pictures, threads and the like hold no grid,
     * and the session and a fragment manager lead to everything else the app keeps.
     */
    private static boolean skipped(Object node) {
        if (node instanceof View || node instanceof Context || node instanceof Drawable || node instanceof Bitmap
                || node instanceof Thread || node instanceof ClassLoader || node instanceof Reference
                || node instanceof Handler || node instanceof Looper || node instanceof Class
                || node instanceof Enum || node instanceof Number || node instanceof Boolean
                || node instanceof Character || node instanceof CharSequence || node instanceof Throwable) {
            return true;
        }
        for (Class<?> at = node.getClass(); at != null; at = at.getSuperclass()) {
            String name = at.getName();
            if (name.equals(HOLDER_TYPE) || name.equals(MANAGER_TYPE) || name.equals(SESSION_TYPE)) return true;
        }
        return false;
    }

    /** Whether [type] is Android's or Java's, whose fields aren't read, only what a list, an array or a map holds. */
    private static boolean framework(Class<?> type) {
        String name = type.getName();
        return name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("android.")
                || name.startsWith("dalvik.") || name.startsWith("libcore.") || name.startsWith("sun.")
                || name.startsWith("com.android.") || name.startsWith("org.json.") || name.startsWith("org.apache.")
                || name.startsWith("org.xml.") || name.startsWith("org.w3c.");
    }

    /**
     * A pattern reading reel ids out of tap actions written the way [text] writes the tapped one: the
     * same text between the id and "clips", and the same character before the id. Null when no
     * "clips" sits close to it.
     */
    @Nullable
    private Pattern textPattern(String text) {
        String id = idPattern(tapped);
        for (int at = text.indexOf(tapped); at >= 0; at = text.indexOf(tapped, at + 1)) {
            int end = at + tapped.length();
            if (at > 0 && idChar(text.charAt(at - 1)) || end < text.length() && idChar(text.charAt(end))) continue;
            String before = at > 0 ? Pattern.quote(String.valueOf(text.charAt(at - 1))) : "^";
            int reel = text.indexOf(REEL, end);
            if (reel >= 0 && reel - end <= TEXT_REACH && !hasDigit(text, end, reel)) {
                return Pattern.compile(before + "(" + id + ")" + Pattern.quote(text.substring(end, reel)) + REEL);
            }
            int prior = text.lastIndexOf(REEL, at - 1);
            if (prior >= 0 && at - (prior + REEL.length()) <= TEXT_REACH && at >= prior + REEL.length()
                    && !hasDigit(text, prior + REEL.length(), at)) {
                String after = end < text.length() ? Pattern.quote(String.valueOf(text.charAt(end))) : "$";
                return Pattern.compile(REEL + Pattern.quote(text.substring(prior + REEL.length(), at)) + "(" + id + ")" + after);
            }
        }
        return null;
    }

    /** A pattern for ids written like [id]: each run of digits any run of digits, the rest as it is. */
    private static String idPattern(String id) {
        StringBuilder pattern = new StringBuilder();
        StringBuilder literal = new StringBuilder();
        boolean inDigits = false;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (Character.isDigit(c)) {
                if (literal.length() > 0) {
                    pattern.append(Pattern.quote(literal.toString()));
                    literal.setLength(0);
                }
                if (!inDigits) pattern.append("[0-9]+");
                inDigits = true;
            } else {
                literal.append(c);
                inDigits = false;
            }
        }
        if (literal.length() > 0) pattern.append(Pattern.quote(literal.toString()));
        return pattern.toString();
    }

    /** [id] with each run of digits written as one 9, so 3612_4471 and 18_2 are both 9_9. */
    static String shape(String id) {
        StringBuilder shape = new StringBuilder();
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (Character.isDigit(c)) {
                if (shape.length() == 0 || shape.charAt(shape.length() - 1) != '9') shape.append('9');
            } else {
                shape.append(c);
            }
        }
        return shape.toString();
    }

    private static boolean idChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private static boolean hasDigit(String text, int from, int to) {
        for (int i = from; i < to; i++) {
            if (Character.isDigit(text.charAt(i))) return true;
        }
        return false;
    }

    /**
     * Where a reading started, how far above the id its tiles' tap actions sat and what marked a reel,
     * for the debug log.
     */
    private static String describe(Hit hit, int up, boolean typed) {
        String root = hit.nodes.get(0).getClass().getName();
        return root + (hit.text != null ? ", written out" : ", " + up + " up, " + (typed ? "beside clips" : "by its call"));
    }

    /**
     * Why the last {@link #find} in [roots] read nothing, for the debug log: where it looked, how much it
     * read, and the last steps to each of the first places holding the tapped id, with what the calls
     * along the way were. The ids themselves are left out.
     */
    String missed(List<Object> roots) {
        if (shape.indexOf('9') < 0) return "the tapped id has no number in it";
        StringBuilder why = new StringBuilder("looked in ").append(roots.size()).append(roots.size() == 1 ? " place" : " places");
        for (int i = 0; i < Math.min(roots.size(), 4); i++) why.append(i == 0 ? ": " : ", ").append(name(roots.get(i)));
        why.append("; read ").append(looked).append(" objects").append(ranOut ? " and ran out" : "");
        why.append("; ").append(hits.size()).append(hits.size() == 1 ? " place holds" : " places hold").append(" the id");
        for (int i = 0; i < Math.min(hits.size(), 3); i++) why.append("; ").append(trail(hits.get(i)));
        for (int i = 0; i < Math.min(readings.size(), 4); i++) {
            Reading reading = readings.get(i);
            why.append("; read ").append(reading.ids.size()).append(reading.ids.size() == 1 ? " id at " : " ids at ").append(reading.where);
        }
        return why.toString();
    }

    /** The last [TRAIL] steps to where [hit] found the id, each with the object it reached. */
    private String trail(Hit hit) {
        int from = Math.max(0, hit.steps.size() - TRAIL);
        StringBuilder text = new StringBuilder();
        if (from > 0) text.append(from).append(" steps in ");
        text.append(label(hit.nodes.get(from)));
        for (int i = from; i < hit.steps.size(); i++) {
            Step step = hit.steps.get(i);
            if (step.field != null) {
                text.append(" .").append(step.field.getName());
            } else if (step.isIndex()) {
                text.append(" [").append(step.index).append(']');
            } else {
                text.append(" {").append(step.key instanceof CharSequence ? clipped(step.key.toString()) : name(step.key)).append('}');
            }
            Object node = hit.nodes.get(i + 1);
            text.append(' ').append(node instanceof String ? "the id" : label(node));
        }
        return hit.text != null ? text.append(", written out").toString() : text.toString();
    }

    /** [node]'s class, and for a call, the plain objects that say which one it is. */
    private String label(Object node) {
        StringBuilder text = new StringBuilder(name(node));
        Map<Field, Object> marks = signature(node, null);
        if (marks.isEmpty()) return text.toString();
        text.append('(');
        boolean first = true;
        for (Map.Entry<Field, Object> mark : marks.entrySet()) {
            text.append(first ? "" : ", ").append(mark.getKey().getName()).append('=').append(name(mark.getValue())).append('{');
            Field[] plain = valueFields(mark.getValue().getClass());
            for (int i = 0; plain != null && i < plain.length; i++) {
                Object held;
                try {
                    held = plain[i].get(mark.getValue());
                } catch (Throwable unreadable) {
                    held = "?";
                }
                text.append(i == 0 ? "" : ", ").append(plain[i].getName()).append('=')
                        .append(held instanceof String ? clipped((String) held) : held);
            }
            text.append('}');
            first = false;
        }
        return text.append(')').toString();
    }

    private static String name(Object node) {
        Class<?> type = node.getClass();
        return type.isArray() || framework(type) ? type.getSimpleName() : type.getName();
    }

    private String clipped(String text) {
        if (text.contains(tapped)) return "the id";
        return '"' + (text.length() > 32 ? text.substring(0, 32) + "..." : text) + '"';
    }

    private static void lists(View view, List<View> found) {
        if (!view.isShown()) return;
        for (Class<?> at = view.getClass(); at != null; at = at.getSuperclass()) {
            if (at.getName().equals(LIST_TYPE)) {
                found.add(view);
                break;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) lists(group.getChildAt(i), found);
        }
    }

    private static long area(View view) {
        return (long) view.getWidth() * view.getHeight();
    }

    @Nullable
    private static Object adapter(View list) {
        try {
            return list.getClass().getMethod("getAdapter").invoke(list);
        } catch (Throwable none) {
            return null;
        }
    }

    private static boolean containsSame(List<Object> items, Object item) {
        for (Object each : items) {
            if (each == item) return true;
        }
        return false;
    }
}
