/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.Setting;

/**
 * A switch family a feature registers from its own folder, in place of a {@link PatchFamily}
 * constant. The feature's folder holds a class named for it with Feature at the end (DimFeature.java
 * for a Dim feature) that extends this and declares the family's switches as its own static fields.
 * The build lists every such class in FeatureIndex, which :extensions:instagram:generateFeatureIndex
 * writes from the sources, so adding one edits no shared file.
 *
 * <p>The rest of the extension treats a registered family as it treats a {@link PatchFamily}: the
 * diagnostic report gives it a line written the same way, Patch health lists it, a backup carries
 * its switches while it's in the build, the red ! line and mark count the settings it names in
 * {@link #metaSees()}, its settings are built with every other ({@link Settings#buildAll}), and Pause
 * turns its switches off like any switch.
 *
 * <p>The feature's patch switches it on with enableFeatureStatus and the subclass's type, which
 * rewrites the subclass's own {@link #status()} to answer true, as enableStatus does for a
 * {@link SettingsStatus} method.
 */
public abstract class RegisteredFamily {
    /** Written like an enum constant's name, and unique among every family's. */
    public final String name;

    /** The name Morphe Manager lists the patch under. */
    public final String patchName;

    /** The switches Pause turns off for this patch, its main switch first. Never empty. */
    public final List<BooleanSetting> switches;

    /** The registered families a test sets, in place of the build's. */
    @Nullable
    static volatile List<RegisteredFamily> allForTests;

    /** The names of the registered families a test says this build carries, instead of asking each. */
    @Nullable
    static volatile Set<String> inBuildForTests;

    @Nullable
    private static volatile List<RegisteredFamily> all;

    protected RegisteredFamily(String name, String patchName, BooleanSetting... switches) {
        if (switches.length == 0) throw new IllegalArgumentException(name + " registers no switch");
        this.name = name;
        this.patchName = patchName;
        this.switches = Collections.unmodifiableList(Arrays.asList(switches));
    }

    /**
     * Whether the feature's patch was selected for this build. Every subclass declares its own that
     * answers false, and the patch rewrites that one to answer true.
     */
    protected abstract boolean status();

    /** The settings of this family that change what Instagram sends to Meta, which get the red !. */
    protected List<Setting<?>> metaSees() {
        return Collections.emptyList();
    }

    /**
     * Whether this patch was selected for this build. A test that says which {@link PatchFamily}
     * families are in leaves the registered ones out unless it names them in {@link #inBuildForTests}.
     */
    public final boolean inBuild() {
        Set<String> forced = inBuildForTests;
        if (forced != null) return forced.contains(name);
        if (PatchFamily.inBuildForTests != null) return false;
        try {
            return status();
        } catch (RuntimeException failure) {
            Logger.printException(() -> "Could not ask whether " + patchName + " is in this build", failure);
            return false;
        }
    }

    /** Every registered family, in the order of their sources' paths. Building it builds their settings. */
    public static List<RegisteredFamily> all() {
        List<RegisteredFamily> forced = allForTests;
        if (forced != null) return forced;
        List<RegisteredFamily> found = all;
        if (found == null) {
            synchronized (RegisteredFamily.class) {
                found = all;
                if (found == null) all = found = Collections.unmodifiableList(Arrays.asList(FeatureIndex.all()));
            }
        }
        return found;
    }

    /** The registered families this build carries, in the order of {@link #all()}. */
    public static List<RegisteredFamily> inThisBuild() {
        List<RegisteredFamily> found = new ArrayList<>();
        for (RegisteredFamily family : all()) {
            if (family.inBuild()) found.add(family);
        }
        return found;
    }

    /** Whether [key] is the key of a setting a registered family gives the red !. */
    static boolean metaSeesKey(String key) {
        for (RegisteredFamily family : all()) {
            for (Setting<?> setting : family.metaSees()) {
                if (setting.key.equals(key)) return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return name;
    }
}
