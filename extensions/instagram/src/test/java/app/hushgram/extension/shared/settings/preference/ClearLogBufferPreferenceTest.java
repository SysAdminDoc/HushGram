package app.hushgram.extension.shared.settings.preference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.Looper;

import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** The diagnostic clear row keeps a complete, one-tap way back. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 30)
public class ClearLogBufferPreferenceTest {
    private Context context;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        Utils.setContext(context);
        BaseSettings.DEBUG_LOG_FILTERS.save("all");
        emptyEverythingAndDropUndo();
        LogBufferManager.clearedMessage = "Diagnostic data cleared. Tap again to put it back.";
        LogBufferManager.nothingToClearMessage = "There is no diagnostic data to clear";
        LogBufferManager.restoredMessage = "Diagnostic data put back";
        LogBufferManager.nothingToRestoreMessage = "There is no diagnostic data to put back";
        LogBufferManager.restoreFailedMessage =
                "Couldn't put back the diagnostic data. Try again.";
        ShadowToast.reset();
    }

    @After public void tearDown() {
        emptyEverythingAndDropUndo();
        BaseSettings.DEBUG_LOG_FILTERS.resetToDefault();
        // Robolectric shares statics between test classes in one sandbox: left set, these English
        // messages reach any later class's screen as text outside the translation catalog.
        LogBufferManager.clearedMessage = null;
        LogBufferManager.nothingToClearMessage = null;
        LogBufferManager.restoredMessage = null;
        LogBufferManager.nothingToRestoreMessage = null;
        LogBufferManager.restoreFailedMessage = null;
        ShadowToast.reset();
    }

    @Test public void theNextTapRestoresEveryDiagnosticSurfaceAndKeepsNewFindings()
            throws Exception {
        LogBufferManager.appendEvent(DiagnosticCategory.OTHER,
                "BeforeClear", "INFO", "old buffered event");
        HookStatus.bound("comments", "like_button");
        HookStatus.missingViewId("comments", "missing_button");
        LogBufferManager.persistCrashReport(context, "old java crash");
        LogBufferManager.persistNpthCrashReport(context, "old native crash");

        ClearLogBufferPreference first = row();
        assertTrue(first.getOnPreferenceClickListener().onPreferenceClick(first));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(LogBufferManager.canUndoClear());
        assertEquals("Cleared summary", first.getSummary());
        // A report still has the build's facts, and none of what was cleared.
        String cleared = LogBufferManager.buildExportText();
        assertFalse(cleared, cleared.contains("old buffered event"));
        assertFalse(cleared, cleared.contains("[LATEST JAVA CRASH]"));
        assertFalse(cleared, cleared.contains("[LATEST NATIVE CRASH SIGNAL]"));
        assertFalse(cleared, cleared.contains("[HOOK STATUS]"));
        assertFalse(HookStatus.anyMissing());
        assertEquals("", LogBufferManager.readCrashReport(context));
        assertEquals("", LogBufferManager.readNpthCrashReport(context));
        assertEquals("Diagnostic data cleared. Tap again to put it back.",
                ShadowToast.getTextOfLatestToast());

        // The row can be rebuilt while its offer survives. New evidence arriving meanwhile is
        // retained after the older data is put back in front of it.
        ClearLogBufferPreference rebuilt = row();
        assertEquals("Cleared summary", rebuilt.getSummary());
        LogBufferManager.appendEvent(DiagnosticCategory.OTHER,
                "AfterClear", "INFO", "new buffered event");
        HookStatus.bound("inbox", "item_view");
        assertTrue(rebuilt.getOnPreferenceClickListener().onPreferenceClick(rebuilt));
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertFalse(LogBufferManager.canUndoClear());
        assertEquals("Clear summary", rebuilt.getSummary());
        assertEquals("old java crash", LogBufferManager.readCrashReport(context));
        assertEquals("old native crash", LogBufferManager.readNpthCrashReport(context));
        String report = LogBufferManager.buildExportText();
        assertTrue(report, report.contains("old buffered event"));
        assertTrue(report, report.contains("new buffered event"));
        assertTrue(report, report.contains("comments: invoked 0, 1 found, 1 missing"));
        assertTrue(report, report.contains("inbox: invoked 0, 1 found, 0 missing"));

        // Restoring a raw miss key, rather than only its displayed sentence, keeps the normal
        // repeat guard working when the same hook runs again.
        HookStatus.missingViewId("comments", "missing_button");
        assertEquals(1, HookStatus.missing("comments").size());
        assertEquals("Diagnostic data put back", ShadowToast.getTextOfLatestToast());
    }

    @Test public void clearingNothingDoesNotPromiseAnUndoThatDoesNotExist() {
        ClearLogBufferPreference preference = row();

        assertTrue(preference.getOnPreferenceClickListener().onPreferenceClick(preference));
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertFalse(LogBufferManager.canUndoClear());
        assertEquals("Clear summary", preference.getSummary());
        assertEquals("There is no diagnostic data to clear",
                ShadowToast.getTextOfLatestToast());
    }

    /**
     * A report section that keeps counts of its own, as the background work part does (#341), is
     * emptied with the rest, counts alone make a clear worth an Undo, and Undo adds them back to
     * what was counted since.
     */
    @Test public void aSectionsOwnCountsClearAndComeBack() {
        KeepingSection section = KeepingSection.INSTANCE;
        LogBufferManager.registerReportSection(section);
        section.count = 3;
        try {
            ClearLogBufferPreference first = row();
            assertTrue(first.getOnPreferenceClickListener().onPreferenceClick(first));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertTrue(LogBufferManager.canUndoClear());
            assertEquals(0, section.count);
            assertEquals("Diagnostic data cleared. Tap again to put it back.",
                    ShadowToast.getTextOfLatestToast());

            section.count = 1;
            ClearLogBufferPreference again = row();
            assertTrue(again.getOnPreferenceClickListener().onPreferenceClick(again));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("the cleared 3 back beside the 1 counted since", 4, section.count);
            assertEquals("Diagnostic data put back", ShadowToast.getTextOfLatestToast());
        } finally {
            section.count = 0;
        }
    }

    /** A section that keeps a count. Registered once per sandbox, and says nothing at rest. */
    private static final class KeepingSection implements LogBufferManager.ReportSection {
        static final KeepingSection INSTANCE = new KeepingSection();
        int count;

        @Override public String title() {
            return "KEEPING";
        }

        @Override public java.util.List<String> lines() {
            return count == 0 ? java.util.Collections.emptyList()
                    : java.util.Collections.singletonList("count " + count);
        }

        @Override public Object clear() {
            if (count == 0) return null;
            Integer cleared = count;
            count = 0;
            return cleared;
        }

        @Override public void restore(Object cleared) {
            count += (Integer) cleared;
        }
    }

    @Test public void anEventArrivingDuringClearStartsTheNewGeneration() throws Exception {
        LogBufferManager.appendEvent(DiagnosticCategory.OTHER,
                "BeforeClear", "INFO", "old event");
        BlockingFilesContext blocked = new BlockingFilesContext(context, 1);
        Utils.setContext(blocked);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread clear = thread("clear diagnostics", failure, LogBufferManager::clearLogBuffer);
        clear.start();
        assertTrue("clear never reached its snapshot boundary",
                blocked.blocked.await(2, TimeUnit.SECONDS));

        Thread producer = thread("record during clear", failure, () ->
                LogBufferManager.appendEvent(DiagnosticCategory.OTHER,
                        "DuringClear", "INFO", "new event"));
        producer.start();
        blocked.release.countDown();
        join(clear);
        join(producer);
        if (failure.get() != null) throw new AssertionError(failure.get());

        String afterClear = LogBufferManager.buildExportText();
        assertFalse(afterClear, afterClear.contains("old event"));
        assertTrue(afterClear, afterClear.contains("new event"));
        assertEquals(LogBufferManager.UndoResult.RESTORED, LogBufferManager.undoClear());
        String restored = LogBufferManager.buildExportText();
        assertTrue(restored, restored.contains("old event"));
        assertTrue(restored, restored.contains("new event"));
    }

    /*
     * API 29, not 30: from API 30 AtomicFile writes a new file and renames it over the old one.
     * A phone's rename replaces the target, and so does JDK 25's on Windows, but JDK 21's on
     * Windows refuses to, so there the newer crash never lands and this fails whichever write
     * wins. API 29's AtomicFile moves the old file aside first, which behaves the same on every
     * JDK, and the lock under test is the same at every level. HushGram's floor is API 28.
     */
    @Config(manifest = Config.NONE, sdk = 29)
    @Test public void undoDoesNotOverwriteACrashSavedWhileItRestores() throws Exception {
        LogBufferManager.persistCrashReport(context, "cleared crash");
        LogBufferManager.clearLogBuffer();
        assertTrue(LogBufferManager.canUndoClear());

        BlockingFilesContext blocked = new BlockingFilesContext(context, 2);
        Utils.setContext(blocked);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread undo = thread("restore diagnostics", failure, LogBufferManager::undoClear);
        undo.start();
        assertTrue("undo never reached its crash write boundary",
                blocked.blocked.await(2, TimeUnit.SECONDS));

        Thread producer = thread("save newer crash", failure,
                () -> LogBufferManager.persistCrashReport(blocked, "newer crash"));
        producer.start();
        // In the broken implementation the producer reaches the file while Undo is paused
        // between its check and write. Wait for that path before releasing the boundary so the
        // final value proves which write won. In the fixed implementation it waits on the
        // diagnostic generation lock and reaches the file only after Undo.
        if (blocked.laterCall.await(300, TimeUnit.MILLISECONDS)) join(producer);
        blocked.release.countDown();
        join(undo);
        join(producer);
        if (failure.get() != null) throw new AssertionError(failure.get());

        assertEquals("newer crash", LogBufferManager.readCrashReport(context));
    }

    private ClearLogBufferPreference row() {
        ClearLogBufferPreference preference = new ClearLogBufferPreference(context);
        preference.setClearAndUndoSummaries("Clear summary", "Cleared summary");
        return preference;
    }

    private static void emptyEverythingAndDropUndo() {
        // The second empty clear replaces the first clear's snapshot with nothing.
        LogBufferManager.clearLogBuffer();
        LogBufferManager.clearLogBuffer();
        HookStatus.clear();
    }

    private static Thread thread(
            String name,
            AtomicReference<Throwable> failure,
            ThrowingRunnable action
    ) {
        return new Thread(() -> {
            try {
                action.run();
            } catch (Throwable error) {
                failure.compareAndSet(null, error);
            }
        }, name);
    }

    private static void join(Thread thread) throws Exception {
        thread.join(TimeUnit.SECONDS.toMillis(5));
        assertFalse(thread.getName() + " did not finish", thread.isAlive());
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    /** Pauses one exact file lookup so a producer can be placed on the other side of Clear. */
    private static final class BlockingFilesContext extends ContextWrapper {
        final CountDownLatch blocked = new CountDownLatch(1);
        final CountDownLatch laterCall = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        private final int blockAt;
        private final AtomicInteger calls = new AtomicInteger();

        BlockingFilesContext(Context base, int blockAt) {
            super(base);
            this.blockAt = blockAt;
        }

        @Override public File getFilesDir() {
            int call = calls.incrementAndGet();
            if (call > blockAt) laterCall.countDown();
            if (call == blockAt) {
                blocked.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw new AssertionError("file boundary was not released");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(interrupted);
                }
            }
            return super.getFilesDir();
        }
    }
}
