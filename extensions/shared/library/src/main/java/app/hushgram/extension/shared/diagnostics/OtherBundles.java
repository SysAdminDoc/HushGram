/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.shared.diagnostics;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import app.hushgram.extension.shared.Utils;

/**
 * Other patch bundles' code in this app, for the diagnostic report's other_bundles line. Bundles
 * patch the same APK as HushGram and hook its classes, so their bugs arrive as HushGram reports,
 * and a report has to say whether one is there before it's read as HushGram's alone.
 *
 * <p>Morphe and ReVanced bundles keep their extension code under {@code app.}, and Instagram keeps
 * nothing there (none of 460's dex files on any of its three ABIs, checked 2026-12-25). So a class
 * under {@code app.} outside this bundle's own package is another bundle's. The line names each
 * such package, cut to its first {@link #PARTS} parts, with how many classes it has. The app's dex
 * files are read once per process, on the worker the report is built on.
 */
public final class OtherBundles {
    /** The packages the line names before it counts the rest. */
    static final int LISTED = 8;
    /** How many parts of a package the line keeps, as app.someone.extension.instagram. */
    static final int PARTS = 4;
    private static final String ROOT = "Lapp/";

    private static final Object LOCK = new Object();
    @Nullable private static String known;
    /** The packages {@link #known} names, empty for none, null until the app's code was read. */
    @Nullable private static String found;
    @Nullable private static volatile List<File> apksForTests;

    private OtherBundles() {
    }

    /**
     * "none found", the other bundles' packages with their class counts, or why the app's code
     * couldn't be read. Never throws.
     */
    public static String line() {
        synchronized (LOCK) {
            if (known != null) return known;
            List<File> apks = apksForTests != null ? apksForTests : installedApks();
            // Asked before the app has a context: said, and asked again next time.
            if (apks == null) return "not read, the app wasn't ready";
            String line;
            try {
                Map<String, Integer> counts = count(apks, ownRoot());
                line = describe(counts);
                found = counts.isEmpty() ? "" : line;
            } catch (Throwable failure) {
                line = "couldn't read the app's code (" + failure.getClass().getSimpleName() + ")";
            }
            known = line;
            return line;
        }
    }

    /**
     * The other bundles' packages with their class counts, as {@link #line} names them, empty when
     * there's none, or null when the app's code couldn't be read. The same one read as the line's,
     * so not on the main thread the first time. Never throws.
     */
    @Nullable
    public static String found() {
        synchronized (LOCK) {
            line();
            return found;
        }
    }

    /** This bundle's own package root as a descriptor prefix, "Lapp/hushgram/", read off this class. */
    static String ownRoot() {
        String[] parts = OtherBundles.class.getName().split("\\.");
        return "L" + parts[0] + "/" + parts[1] + "/";
    }

    /** Classes under app. outside [own] in [apks], by package cut to {@link #PARTS} parts. */
    static Map<String, Integer> count(List<File> apks, String own) throws IOException {
        Map<String, Integer> counts = new TreeMap<>();
        for (File apk : apks) {
            DexClassNames.read(apk, ROOT, descriptor -> {
                if (!descriptor.startsWith(own)) counts.merge(packageOf(descriptor), 1, Integer::sum);
            });
        }
        return counts;
    }

    /** "Lapp/someone/extension/instagram/glass/Bar;" as app.someone.extension.instagram. */
    static String packageOf(String descriptor) {
        String[] parts = descriptor.substring(1, descriptor.length() - 1).split("/");
        int kept = Math.max(1, Math.min(PARTS, parts.length - 1));
        StringBuilder name = new StringBuilder(parts[0]);
        for (int i = 1; i < kept; i++) name.append('.').append(parts[i]);
        return name.toString();
    }

    /** The packages, most classes first, the first {@link #LISTED} of them named. */
    static String describe(Map<String, Integer> counts) {
        if (counts.isEmpty()) return "none found";
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(counts.entrySet());
        entries.sort((a, b) -> b.getValue().intValue() != a.getValue().intValue()
                ? Integer.compare(b.getValue(), a.getValue()) : a.getKey().compareTo(b.getKey()));
        StringBuilder line = new StringBuilder();
        int listed = Math.min(LISTED, entries.size());
        for (int i = 0; i < listed; i++) {
            Map.Entry<String, Integer> entry = entries.get(i);
            if (i > 0) line.append(", ");
            line.append(entry.getKey()).append(" (").append(entry.getValue())
                    .append(entry.getValue() == 1 ? " class)" : " classes)");
        }
        if (entries.size() > listed) line.append(", and ").append(entries.size() - listed).append(" more");
        return line.toString();
    }

    /** The installed APK and its splits, or null before the app has a context. */
    @Nullable
    private static List<File> installedApks() {
        Context context = Utils.getContext();
        ApplicationInfo info = context == null ? null : context.getApplicationInfo();
        if (info == null || info.sourceDir == null) return null;
        List<File> apks = new ArrayList<>();
        apks.add(new File(info.sourceDir));
        if (info.splitSourceDirs != null) {
            for (String split : info.splitSourceDirs) {
                if (split != null) apks.add(new File(split));
            }
        }
        return apks;
    }

    /** Reads [apks] in place of the installed app's, or the app's again with null, and forgets the last answer. */
    @VisibleForTesting
    static void useApksForTests(@Nullable List<File> apks) {
        synchronized (LOCK) {
            apksForTests = apks;
            known = null;
            found = null;
        }
    }
}
