/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.settings;

import android.content.Context;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import app.hushgram.extension.shared.L10n;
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
 *
 * <p>Its rows go at the end of a category the page already shows, named by its title
 * ({@link #rows}), and its text can sit in a table beside it, NameFeature.tsv, that
 * scripts/gen-l10n.py turns into NameFeatureText.java there; FeatureIndex lists those too, and
 * {@link L10n} reads them with the shared tables. So neither a category's file nor a shared table
 * changes when a feature comes.
 */
@SuppressWarnings("deprecation")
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

    /** Every feature's own rows, one object so setting it twice changes nothing. */
    private static final L10n.FeatureRows TEXT = FeatureIndex::text;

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

    /** Adds this family's rows to the settings page while it's in the build. None by default. */
    protected void rows(Rows rows) {
    }

    /** What {@link #rows} adds rows through: the page being built. */
    public static final class Rows {
        private final PreferenceScreen screen;
        private final Context context;

        Rows(PreferenceScreen screen, Context context) {
            this.screen = screen;
            this.context = context;
        }

        /**
         * A switch row for [setting] at the end of the category whose title is [category], the text
         * the page shows (L10n.t("Explore")). A category the page doesn't show, because none of its
         * own patches is in the build, gets nothing.
         */
        public void toggle(String category, BooleanSetting setting, String title, String summary) {
            for (int i = 0; i < screen.getPreferenceCount(); i++) {
                Preference item = screen.getPreference(i);
                if (item instanceof PreferenceCategory && TextUtils.equals(category, item.getTitle())) {
                    ((PreferenceCategory) item).addPreference(HushgramPreferenceFragment.toggle(context, setting, title, summary));
                    return;
                }
            }
        }
    }

    /** Lets every registered family in the build add its rows to [screen], before the categories are arranged. */
    static void addRowsTo(PreferenceScreen screen, Context context) {
        Rows rows = new Rows(screen, context);
        for (RegisteredFamily family : inThisBuild()) {
            try {
                family.rows(rows);
            } catch (RuntimeException failure) {
                Logger.printException(() -> "Could not add the rows of " + family.patchName, failure);
            }
        }
    }

    /**
     * Lets {@link L10n} read every feature's own rows. The settings entry calls it as Instagram
     * starts, and {@link #all()} does too; once is enough, and again changes nothing.
     */
    public static void registerText() {
        L10n.featureRows(TEXT);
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
        registerText();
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
