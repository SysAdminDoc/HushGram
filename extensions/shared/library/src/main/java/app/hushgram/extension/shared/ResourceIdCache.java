/*
 * Copyright 2026 Hushfeed contributors
 * https://github.com/SysAdminDoc/hushfeed
 *
 * Built on icysymmetra/tiktok-patches-for-morphe (GPL-3.0).
 */
package app.hushgram.extension.shared;

import android.content.res.Resources;

import java.util.HashMap;
import java.util.Map;

/** Resolves resource ids once while allowing dynamic feature packages to appear later. */
public final class ResourceIdCache {
    /**
     * The ids by package, then by name. Hooks ask for an id on every frame a list scrolls, so a
     * known one is answered with no key built for the lookup (#341, #911).
     */
    private final Map<String, Map<String, Integer>> ids = new HashMap<>();

    /**
     * Resolves an id by name and package. A zero result is cached unless the package may load
     * after the first lookup.
     */
    public synchronized int resolve(
            Resources resources,
            String packageName,
            String name,
            boolean retryMissing
    ) {
        Map<String, Integer> named = ids.get(packageName);
        Integer cached = named == null ? null : named.get(name);
        if (cached != null) {
            return cached;
        }

        int id;
        try {
            id = resources == null ? 0 : resources.getIdentifier(name, "id", packageName);
        } catch (Throwable ignored) {
            id = 0;
        }
        if (id != 0 || !retryMissing) {
            put(packageName, name, id);
        }
        return id;
    }

    private void put(String packageName, String name, int id) {
        Map<String, Integer> named = ids.get(packageName);
        if (named == null) {
            named = new HashMap<>();
            ids.put(packageName, named);
        }
        named.put(name, id);
    }

    /** Supplies a deterministic id for an isolated test fixture. */
    public synchronized void putForTests(String packageName, String name, int id) {
        put(packageName, name, id);
    }

    /** Clears values when a host activity or dynamic resource package is replaced. */
    public synchronized void clear() {
        ids.clear();
    }
}
