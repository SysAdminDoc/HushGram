/*
 * Modified for Hushfacebook (Facebook), 2026, and for HushGram (Instagram), 2026.
 * Copyright 2026 Hushfeed contributors
 * https://github.com/SysAdminDoc/hushfeed
 *
 * Built on icysymmetra/tiktok-patches-for-morphe (GPL-3.0).
 */
package app.hushgram.extension.shared;

import android.content.Context;

import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.preference.SharedPrefCategory;

import java.lang.reflect.Field;

import org.junit.rules.ExternalResource;
import org.robolectric.RuntimeEnvironment;

/**
 * Installs the application context before each test, and again after it.
 *
 * <p>{@code Setting}'s static initialiser reads {@link Utils#getContext()}. A test class that
 * touches the settings registry without one poisons {@code BaseSettings} for every later class
 * in the same Robolectric sandbox, and nothing in the failure says which class did it: the
 * classes that follow report {@code NoClassDefFoundError} and the class at fault passes. Whether
 * a given class got away with it therefore depended on an earlier class having set a context,
 * which is to say on the order Gradle happened to scan the tree in. Adding three test classes on
 * 2026-09-08 changed that order and 419 of 736 tests failed at once.
 *
 * <p>Declare it as a {@code @Rule} in any test class that reads or writes a {@code Setting}:
 *
 * <pre>{@code @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();}</pre>
 *
 * <p>An {@code @Before} method that calls {@code Utils.setContext} itself does the same job. What
 * neither of them is, is a call in {@code @After}: by the time that runs the registry has already
 * been touched. ColdStartHooksTest declares neither on purpose.
 */
public final class SettingsContextRule extends ExternalResource {
    @Override
    protected void before() {
        Utils.setContext(RuntimeEnvironment.getApplication());
        restartExportProcessForTests();
        // Robolectric hands every test method a fresh application and preference cache, but
        // Setting's store is a static captured when its class first loaded in this sandbox,
        // which is whichever class ran first. A fragment resolves its own store from the
        // activity, so after the first class the two are different objects and a value
        // written through one is invisible through the other: that was the [23] recovery
        // flake. Point the static one at this test's store.
        try {
            Field store = SharedPrefCategory.class.getDeclaredField("preferences");
            store.setAccessible(true);
            store.set(Setting.preferences, RuntimeEnvironment.getApplication()
                    .getSharedPreferences(Setting.preferences.name, Context.MODE_PRIVATE));
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Could not re-point Setting's store", exception);
        }
        // The restart debt is process-wide by design, and the test JVM is one process: a
        // restart-gated toggle in one class would pin the row on every page captured after it.
        app.hushgram.extension.shared.settings.preference.AbstractPreferenceFragment
                .restartPending.clear();
        // A page left open by an earlier test would otherwise keep its restart feedback here.
        app.hushgram.extension.shared.settings.preference.AbstractPreferenceFragment
                .setRestartFeedbackPresenter(null);
        // The debt is measured against the value each setting first ran with, which is just as
        // process-wide: a test that ran with safe mode on left the next test owing a restart for
        // a switch it never touched.
        try {
            Field running = app.hushgram.extension.shared.settings.preference.AbstractPreferenceFragment
                    .class.getDeclaredField("runningValues");
            running.setAccessible(true);
            ((java.util.Map<?, ?>) running.get(null)).clear();
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Could not clear the running values", exception);
        }
        // HushGram's settings open as a list of categories (#80, #100), which keeps every
        // category's rows off the screen until one is tapped. The settings tests find their rows
        // on the one long list, so that's where they start. CategoryPagesSettingsTest resets it
        // to test the default.
        app.hushgram.extension.instagram.settings.Settings.CATEGORY_PAGES.save(false);
        // Both start on (#650). The tests read a category's rows in place and a row's line under
        // its title, so they start off; CategoryPagesSettingsTest and DescriptionInfoTest test them.
        app.hushgram.extension.instagram.settings.Settings.CATEGORY_OWN_PAGE.save(false);
        app.hushgram.extension.instagram.settings.Settings.DESCRIPTIONS_BEHIND_INFO.save(false);
        // A PIN is hashed on a thread of its own on a phone. The tests that tap Unlock or Save read
        // the answer when the tap returns; PinLockTest's own threads cover the other way.
        app.hushgram.extension.instagram.direct.MessagesLockForTests.checkPinsInPlace();
    }

    /**
     * Runs [body] the way a hook runs when Instagram calls it before its application's onCreate:
     * with no context set. The context comes back afterwards, whatever [body] does.
     */
    public static void withoutContext(Runnable body) {
        Context saved = Utils.context;
        boolean ready = Utils.settingsReady;
        Utils.context = null;
        Utils.settingsReady = false;
        try {
            body.run();
        } finally {
            Utils.context = saved;
            Utils.settingsReady = ready;
        }
    }

    /**
     * Runs [body] the way a hook runs inside setContext's window: the context is set, and whether
     * this process runs paused isn't decided yet. The flag comes back afterwards.
     */
    public static void beforeThePauseIsDecided(Runnable body) {
        boolean ready = Utils.settingsReady;
        Utils.settingsReady = false;
        try {
            body.run();
        } finally {
            Utils.settingsReady = ready;
        }
    }

    /** Drop process-only receipts and view subscriptions without serializing either one. */
    public static void restartExportProcessForTests() {
        try {
            Class<?> type = app.hushgram.extension.shared.settings.preference.ExportStatus.class;
            Field current = type.getDeclaredField("current");
            Field watchers = type.getDeclaredField("watchers");
            current.setAccessible(true);
            watchers.setAccessible(true);
            for (Object status : new Object[]{
                    app.hushgram.extension.shared.settings.preference.ExportStatus.CONFIGURATION,
                    app.hushgram.extension.shared.settings.preference.ExportStatus.DIAGNOSTICS}) {
                current.set(status, null);
                ((java.util.Collection<?>) watchers.get(status)).clear();
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not reset process export feedback", failure);
        }
    }

    @Override
    protected void after() {
        // The sandbox is shared with whatever runs next, and a test is free to swap the context
        // for one of its own.
        Utils.setContext(RuntimeEnvironment.getApplication());
        app.hushgram.extension.instagram.settings.Settings.CATEGORY_PAGES.resetToDefault();
        app.hushgram.extension.instagram.settings.Settings.CATEGORY_OWN_PAGE.resetToDefault();
        app.hushgram.extension.instagram.settings.Settings.DESCRIPTIONS_BEHIND_INFO.resetToDefault();
        // Every test that reads the top of the home page expects the risk notice there.
        app.hushgram.extension.instagram.settings.Settings.RISK_NOTICE_DISMISSED.resetToDefault();
        // The ways into the settings are read by every test that opens them.
        app.hushgram.extension.instagram.settings.Settings.SETTINGS_SHORTCUT.resetToDefault();
        app.hushgram.extension.instagram.settings.Settings.SETTINGS_LOGO_PRESS.resetToDefault();
    }
}
