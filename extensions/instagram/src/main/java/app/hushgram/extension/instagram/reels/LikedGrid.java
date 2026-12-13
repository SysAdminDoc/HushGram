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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the reels a Likes grid has loaded, in the grid's order, for Swipe through liked reels (#1143).
 *
 * <p>Your activity > Likes is a Bloks screen. A tile's tap hands Instagram's open the item's id and its
 * type, "clips" for a reel, and those two sit side by side in each tile's tap action, wherever the
 * screen keeps it. Instagram's obfuscated names change from build to build, so nothing here is named:
 * it calibrates at tap time. It looks through what the grid's adapters and the Bloks context hold for
 * the id that was tapped, takes the path that led there, and reads the same path in every other tile,
 * with each position in a list or an array left open, keeping an id only where the type beside it is
 * "clips". Photos, videos that aren't reels and carousels have other types, so only reels come back.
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

    /** How far above the tapped id a tile's tap action may start. */
    private static final int REACH = 3;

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
    private final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<Hit> hits = new ArrayList<>();
    private final List<Step> path = new ArrayList<>();
    private final List<Object> trail = new ArrayList<>();
    private Budget budget;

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
        budget = new Budget(nodes, millis);
        List<String> best = null;
        String bestWhere = null;
        for (Hit hit : hits) {
            if (budget.out()) break;
            for (int up = hit.text != null ? 0 : 1; up <= (hit.text != null ? 0 : REACH); up++) {
                List<String> ids = calibrate(hit, up);
                if (ids == null) continue;
                if (best == null || ids.size() > best.size()) {
                    best = ids;
                    bestWhere = describe(hit, up);
                }
                break;
            }
        }
        if (best == null) return null;
        int start = best.indexOf(tapped);
        List<String> paged = new ArrayList<>(best.subList(start, Math.min(best.size(), start + MOST)));
        return new Found(paged, start, best.size(), bestWhere);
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
     * the id, or null when that reading doesn't give the tapped reel and one more, or runs out.
     */
    @Nullable
    private List<String> calibrate(Hit hit, int up) {
        int at = hit.steps.size() - up;
        if (at < 0) return null;
        Object anchor = hit.nodes.get(at);
        List<Step> outer = hit.steps.subList(0, at);
        Set<String> ids = new LinkedHashSet<>();
        Consumer<Object> keep;
        if (hit.text != null) {
            keep = candidate -> {
                if (!(candidate instanceof String)) return;
                Matcher match = hit.text.matcher((String) candidate);
                while (match.find()) ids.add(match.group(1));
            };
        } else {
            if (skipped(anchor)) return null;
            List<Step> inner = hit.steps.subList(at, hit.steps.size());
            List<Step> type = typePath(anchor, up + 1);
            if (type == null) return null;
            Class<?> kind = anchor.getClass();
            keep = candidate -> {
                if (candidate.getClass() != kind) return;
                Object id = follow(candidate, inner);
                if (id instanceof String && shape.equals(shape((String) id)) && REEL.equals(follow(candidate, type))) {
                    ids.add((String) id);
                }
            };
        }
        walk(hit.nodes.get(0), outer, 0, keep);
        if (budget.out() || !ids.contains(tapped) || ids.size() < 2) return null;
        return new ArrayList<>(ids);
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

    /** Where a reading started and how far above the id its tiles' tap actions sat, for the debug log. */
    private static String describe(Hit hit, int up) {
        String root = hit.nodes.get(0).getClass().getName();
        return root + (hit.text != null ? ", written out" : ", " + up + " up");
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
