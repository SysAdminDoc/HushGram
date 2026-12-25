/*
 * Modified for Hushfacebook (Facebook), 2026, and for HushGram (Instagram), 2026.
 * Forked from MorpheApp/morphe-patches (GPL-3.0), by way of
 * icysymmetra/tiktok-patches-for-morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * Imported carrying no notice of its own. Morphe hard forked ReVanced, so parts of
 * this file may originate there.
 */
package app.hushgram.extension.shared.settings;

import static app.hushgram.extension.shared.StringRef.str;


import androidx.annotation.NonNull;
import androidx.annotation.Nullable;


import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.StringRef;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.preference.SharedPrefCategory;

public abstract class Setting<T> {

    /**
     * Indicates if a {@link Setting} is available to edit and use.
     * Typically, this is dependent upon other BooleanSetting(s) set to 'true',
     * but this can be used to call into extension code and check other conditions.
     */
    public interface Availability {
        boolean isAvailable();

        /**
         * @return parent settings (dependencies) of this availability.
         */
        default List<Setting<?>> getParentSettings() {
            return Collections.emptyList();
        }
    }

    /**
     * Availability based on a single parent setting being enabled, and that parent being available
     * itself, so a switch two levels down rests while the top one is off.
     */
    public static Availability parent(BooleanSetting parent) {
        return new Availability() {
            @Override
            public boolean isAvailable() {
                return parent.savedValue() && parent.isAvailable();
            }

            @Override
            public List<Setting<?>> getParentSettings() {
                return Collections.singletonList(parent);
            }
        };
    }

    /**
     * Availability based on any parent being enabled and available itself.
     */
    public static Availability parentsAny(BooleanSetting... parents) {
        return new Availability() {
            @Override
            public boolean isAvailable() {
                for (BooleanSetting parent : parents) {
                    if (parent.savedValue() && parent.isAvailable()) return true;
                }
                return false;
            }

            @Override
            public List<Setting<?>> getParentSettings() {
                return Collections.unmodifiableList(Arrays.asList(parents));
            }
        };
    }

    /**
     * All settings that were instantiated.
     * When a new setting is created, it is automatically added to this list.
     */
    private static final List<Setting<?>> SETTINGS = new ArrayList<>();

    /**
     * Map of setting path to setting object.
     */
    private static final Map<String, Setting<?>> PATH_TO_SETTINGS = new HashMap<>();

    /**
     * The preferences file every setting is saved to. A constant, so code that runs before
     * HushGram has a context can name the file without loading this class.
     */
    public static final String PREFERENCES_NAME = "morphe_prefs";

    /**
     * Preference all instances are saved to.
     */
    public static final SharedPrefCategory preferences = new SharedPrefCategory(PREFERENCES_NAME);

    /**
     * The setting saved under [str], its key, or null. Other bundles call this and
     * {@link #resetToDefault} by name ({@code AddOnNamesTest}).
     */
    @Nullable
    public static Setting<?> getSettingFromPath(String str) {
        return PATH_TO_SETTINGS.get(str);
    }

    /**
     * @return All settings that have been created.
     */
    public static List<Setting<?>> allLoadedSettings() {
        return Collections.unmodifiableList(SETTINGS);
    }

    /**
     * The key used to store the value in the shared preferences.
     */
    public final String key;

    /**
     * The default value of the setting.
     */
    public final T defaultValue;

    /**
     * If the app should be rebooted, if this setting is changed
     */
    public final boolean rebootApp;

    /**
     * If this setting should be included when importing/exporting settings.
     */
    public final boolean includeWithImportExport;

    /**
     * If this setting is available to edit and use.
     * Not to be confused with its status returned from {@link #get()}.
     */
    @Nullable
    private final Availability availability;

    /**
     * Confirmation message to display, if the user tries to change the setting from the default value.
     */
    @Nullable
    public final StringRef userDialogMessage;

    // Must be volatile, as some settings are read/write from different threads.
    // Of note, the object value is persistently stored using SharedPreferences (which is thread safe).
    /**
     * The value of the setting.
     */
    protected volatile T value;
    /** Process-local write identity, including a choice changed away and then back. */
    long savedRevision; // Guarded by Setting.class, including framework preference callbacks.

    /**
     * Pause HushGram, decided once when the process starts (see {@link HushgramPause}). While it
     * is on, every setting that changes Instagram answers the value that leaves Instagram as it ships.
     */
    private static volatile boolean pausedForProcess;

    /** HushGram's own state rather than a change to Instagram: it keeps its value while paused. */
    private volatile boolean keptWhenPaused;

    /** Whether this process runs with HushGram paused. */
    public static boolean isPaused() {
        return pausedForProcess;
    }

    static void setPausedForProcess(boolean paused) {
        pausedForProcess = paused;
    }

    /**
     * Marks settings that hold HushGram's own state (a remembered position, an observed list, a
     * counter, a diagnostics option) so they keep answering their value while HushGram is paused.
     * Every other setting answers {@link #pausedValue()} then.
     */
    public static void keepWhenPaused(Setting<?>... settings) {
        for (Setting<?> setting : settings) setting.keptWhenPaused = true;
    }

    public boolean isKeptWhenPaused() {
        return keptWhenPaused;
    }

    public Setting(String key, T defaultValue) {
        this(key, defaultValue, false, true, null, null);
    }
    public Setting(String key, T defaultValue, boolean rebootApp) {
        this(key, defaultValue, rebootApp, true, null, null);
    }
    public Setting(String key, T defaultValue, boolean rebootApp, boolean includeWithImportExport) {
        this(key, defaultValue, rebootApp, includeWithImportExport, null, null);
    }
    public Setting(String key, T defaultValue, String userDialogMessage) {
        this(key, defaultValue, false, true, userDialogMessage, null);
    }
    public Setting(String key, T defaultValue, Availability availability) {
        this(key, defaultValue, false, true, null, availability);
    }
    public Setting(String key, T defaultValue, boolean rebootApp, String userDialogMessage) {
        this(key, defaultValue, rebootApp, true, userDialogMessage, null);
    }
    public Setting(String key, T defaultValue, boolean rebootApp, Availability availability) {
        this(key, defaultValue, rebootApp, true, null, availability);
    }
    public Setting(String key, T defaultValue, boolean rebootApp, String userDialogMessage, Availability availability) {
        this(key, defaultValue, rebootApp, true, userDialogMessage, availability);
    }

    /**
     * A setting backed by a shared preference.
     *
     * @param key                     The key used to store the value in the shared preferences.
     * @param defaultValue            The default value of the setting.
     * @param rebootApp               If the app should be rebooted, if this setting is changed.
     * @param includeWithImportExport If this setting should be shown in the import/export dialog.
     * @param userDialogMessage       Confirmation message to display, if the user tries to change the setting from the default value.
     * @param availability            Condition that must be true, for this setting to be available to configure.
     */
    public Setting(String key,
                   T defaultValue,
                   boolean rebootApp,
                   boolean includeWithImportExport,
                   @Nullable String userDialogMessage,
                   @Nullable Availability availability
    ) {
        this.key = Objects.requireNonNull(key);
        this.value = this.defaultValue = Objects.requireNonNull(defaultValue);
        this.rebootApp = rebootApp;
        this.includeWithImportExport = includeWithImportExport;
        this.userDialogMessage = (userDialogMessage == null) ? null : new StringRef(userDialogMessage);
        this.availability = availability;

        SETTINGS.add(this);
        if (PATH_TO_SETTINGS.put(key, this) != null) {
            Logger.printException(() -> this.getClass().getSimpleName()
                    + " error: Duplicate Setting key found: " + key);
        }

        load();
    }

    /**
     * Sets, but does _not_ persistently save the value.
     * This method is only to be used by the Settings preference code.
     * <p>
     * This intentionally is a static method to deter
     * accidental usage when {@link #save(Object)} was intended.
     */
    public static synchronized void privateSetValueFromString(Setting<?> setting, String newValue) {
        Object previous = setting.value;
        setting.setValueFromString(newValue);
        if (!previous.equals(setting.value)) setting.savedRevision++;

        // Clear the preference value since default is used, to allow changing
        // the default for a future release.  Without this after upgrading
        // the saved value will be whatever was the default when the app was first installed.
        if (setting.isSetToDefault()) {
            try {
                setting.removeFromPreferences();
            } catch (RuntimeException failure) {
                // The framework already stored the selected default. Leaving that explicit value
                // is semantically correct, even if the cleanup that normally removes it failed.
                Logger.printException(() -> "Could not clear explicit default: " + setting.key, failure);
            }
        }
    }

    /**
     * Sets the value of {@link #value}, but do not save to {@link #preferences}.
     */
    protected abstract void setValueFromString(String newValue);

    /**
     * The value this setting will really hold, given one it has been asked to hold. A
     * setting with a range gives back the nearest value inside it; every other setting gives
     * back what it was handed.
     *
     * <p>Every path that assigns {@link #value} goes through this, because a value arrives
     * from a restored backup file as readily as from a dialog, and only the dialog asks
     * questions about it.
     */
    @NonNull
    protected T coerce(@NonNull T newValue) {
        return newValue;
    }

    /**
     * Load and set the value of {@link #value}.
     */
    protected abstract void load();

    /**
     * Persistently saves the value.
     */
    public final boolean save(T newValue) {
        // Every Setting shares one preference file. Keep the live-value swap, disk commit and
        // possible rollback in the same class lock as saveAll(), so a failed write cannot roll a
        // newer successful write back after the newer caller has already returned.
        synchronized (Setting.class) {
            if (!Utils.isMainProcess()) {
                Logger.printInfo(() -> "Ignored persistent setting write from a secondary process: " + key);
                return false;
            }
            newValue = coerce(Objects.requireNonNull(newValue));
            savedRevision++;
            if (value.equals(newValue)) {
                return true;
            }

            // Must set before saving to preferences (otherwise importing fails to update UI correctly).
            T previousValue = value;
            value = newValue;
            try {
                persistCurrentValue();
                return true;
            } catch (RuntimeException failure) {
                // A failed commit means the value that survives a restart is still the old one.
                // Keep the live process on that same value, then make a best effort to restore
                // storage in case a platform implementation reports failure after touching it.
                value = previousValue;
                try {
                    persistCurrentValue();
                } catch (RuntimeException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
                Logger.printException(() -> "Could not save setting: " + key, failure);
                return false;
            }
        }
    }

    private void persistCurrentValue() {
        if (defaultValue.equals(value)) removeFromPreferences();
        else saveToPreferences();
    }

    /**
     * Save {@link #value} to {@link #preferences}.
     */
    protected abstract void saveToPreferences();

    /**
     * Remove {@link #value} from {@link #preferences}.
     */
    protected final void removeFromPreferences() {
        Logger.printDebug(() -> "Clearing stored preference value (reset to default): " + key);
        preferences.removeKey(key);
    }

    /**
     * What the setting says now, which is what every hook reads. While HushGram is paused, a
     * setting that changes Instagram answers {@link #pausedValue()}; the saved value is untouched.
     */
    @NonNull
    public final T get() {
        return pausedForProcess && !keptWhenPaused ? pausedValue() : value;
    }

    /**
     * The value this setting holds, paused or not. The settings screen, backups and undo read
     * this: they show and keep what the user chose, not what a paused Instagram is answered.
     */
    @NonNull
    public final T savedValue() {
        return value;
    }

    /**
     * The answer while paused. For a value setting the default is the unpatched behaviour: an
     * empty list, a zero limit, "auto", "default". A switch answers false instead.
     */
    @NonNull
    protected T pausedValue() {
        return defaultValue;
    }

    /**
     * Identical to calling {@link #save(Object)} using {@link #defaultValue}.
     *
     * @return The newly saved default value.
     */
    public T resetToDefault() {
        save(defaultValue);
        return defaultValue;
    }

    public final long savedRevision() {
        synchronized (Setting.class) { return savedRevision; }
    }

    /** A batch that didn't land. Whether every setting it named is back on its value from before is known and said. */
    public static final class BatchFailed extends java.io.IOException {
        /** Every setting the batch named holds its value from before, live and in the store. */
        public final boolean restored;

        BatchFailed(boolean restored, @Nullable Throwable cause) {
            super(restored ? "Could not save settings" : "Could not save settings or roll back; use Undo", cause);
            this.restored = restored;
        }
    }

    /**
     * Apply a validated batch in one preference transaction. Call on a worker thread.
     *
     * @throws BatchFailed when the batch was attempted and didn't land. Each setting it named then
     *                     runs the value the store holds, which is what a restart loads. Anything
     *                     else is thrown before a write.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static synchronized void saveAll(Map<Setting<?>, Object> updates) throws java.io.IOException {
        if (!Utils.isMainProcess()) {
            throw new java.io.IOException("Persistent settings are writable only from the main process");
        }
        Map<Setting<?>, Object> previous = new HashMap<>();
        Map<Setting<?>, Object> bounded = new HashMap<>();
        for (var entry : updates.entrySet()) {
            Setting setting = entry.getKey();
            Object next = entry.getValue();
            Class<?> type = setting.defaultValue instanceof Enum
                    ? ((Enum) setting.defaultValue).getDeclaringClass() : setting.defaultValue.getClass();
            if (next == null || !type.isInstance(next)) {
                throw new IllegalArgumentException("Invalid value for " + setting.key);
            }
            // A backup file is not a dialog and was never asked to stay in range. Into a copy
            // rather than back into the caller's map, which need not accept being written to.
            bounded.put(setting, setting.coerce(next));
            previous.put(setting, setting.savedValue());
        }
        Throwable failure = null;
        List<String> keys = new ArrayList<>(bounded.size());
        for (Setting<?> setting : bounded.keySet()) {
            setting.savedRevision++;
            keys.add(setting.key);
        }
        // On the main thread the store tells its listeners before commit returns, one key at a time
        // as before. From a worker it posts them, so they're marked until the main thread is past them.
        boolean marked = !Utils.isCurrentlyOnMainThread();
        if (marked) landing(keys, true);
        try {
            boolean committing = false;
            try {
                var editor = stage(bounded);
                committing = true;
                if (editor.commit()) return;
            } catch (RuntimeException thrown) {
                // An editor that wouldn't open, a value it refused or a commit that threw.
                failure = thrown;
            }
            boolean restored = true;
            if (committing) {
                // A commit that failed may still have landed, so the values from before are written back.
                try {
                    restored = stage(previous).commit();
                } catch (RuntimeException thrown) {
                    restored = false;
                }
            }
            // Each setting runs what the store holds, which is what a restart loads, and the batch
            // counts as put back only when that is the value from before.
            for (var entry : previous.entrySet()) {
                Setting setting = entry.getKey();
                setting.value = entry.getValue();
                try {
                    setting.load();
                    setting.value = setting.coerce(setting.value);
                } catch (RuntimeException unreadable) {
                    setting.value = entry.getValue();
                    restored = false;
                }
                if (!setting.value.equals(entry.getValue())) restored = false;
            }
            throw new BatchFailed(restored, failure);
        } finally {
            // Each commit posted its notices before returning, and the main thread runs posts in
            // order, so this comes after every one of them.
            if (marked) Utils.runOnMainThread(() -> landing(keys, false));
        }
    }

    /** The keys of batches whose change notices the main thread hasn't reached yet, each with how many. */
    private static final Map<String, Integer> landing = new HashMap<>();

    private static void landing(List<String> keys, boolean start) {
        synchronized (landing) {
            for (String key : keys) {
                if (start) landing.merge(key, 1, Integer::sum);
                else landing.computeIfPresent(key, (k, count) -> count > 1 ? count - 1 : null);
            }
        }
    }

    /**
     * Whether a change notice for [key] comes from a batch saved off the main thread. The store
     * hands such a batch to its listeners one key at a time, all in one main-thread message, so a
     * page that redid its whole list for each key redid it once per setting: a 618-setting file
     * held Instagram long enough for Android to offer to close it (#341).
     */
    public static boolean landingInBatch(String key) {
        synchronized (landing) {
            return landing.containsKey(key);
        }
    }

    /** An editor holding [values], each already the setting's live value, so an import's page shows them. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static android.content.SharedPreferences.Editor stage(Map<Setting<?>, Object> values) {
        var editor = preferences.preferences.edit();
        for (var entry : values.entrySet()) {
            Setting setting = entry.getKey();
            Object next = entry.getValue();
            setting.value = next;
            if (setting.defaultValue.equals(next)) editor.remove(setting.key);
            else if (next instanceof Boolean) editor.putBoolean(setting.key, (Boolean) next);
            else editor.putString(setting.key, next instanceof Enum ? ((Enum) next).name() : next.toString());
        }
        return editor;
    }

    /**
     * @return if this setting can be configured and used.
     */
    public boolean isAvailable() {
        return availability == null || availability.isAvailable();
    }

    /**
     * Get the parent Settings that this setting depends on.
     * @return List of parent Settings, or empty list if no dependencies exist.
     *         Defensive: handles null availability or missing getParentSettings() override.
     */
    public List<Setting<?>> getParentSettings() {
        return availability == null
                ? Collections.emptyList()
                : Objects.requireNonNullElse(availability.getParentSettings(), Collections.emptyList());
    }

    /**
     * @return if the currently set value is the same as {@link #defaultValue}.
     */
    public boolean isSetToDefault() {
        return value.equals(defaultValue);
    }

    @NonNull
    @Override
    public String toString() {
        return key + "=" + savedValue();
    }

    // region Import / export

}
