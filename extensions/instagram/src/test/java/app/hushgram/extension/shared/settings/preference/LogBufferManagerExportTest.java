/*
 * Modified for Hushfacebook (Facebook), 2026, and for HushGram (Instagram), 2026.
 * Copyright 2026 Hushfeed contributors
 * https://github.com/SysAdminDoc/hushfeed
 *
 * Built on icysymmetra/tiktok-patches-for-morphe (GPL-3.0).
 */
package app.hushgram.extension.shared.settings.preference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.instagram.settings.HushgramPreferenceFragment;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentProvider;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Rule;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {30, 37})
public class LogBufferManagerExportTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();
    @Before public void hostTarget() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 37;
    }
    @Config(sdk = {28, 30, 37})
    @Test public void noExitOnRecordMeansNoLastExitSection() {
        // Android has kept no exit for this process yet, so the section has to be absent rather
        // than empty or guessed at.
        app.hushgram.extension.shared.Utils.setContext(RuntimeEnvironment.getApplication());
        app.hushgram.extension.shared.settings.BaseSettings.DEBUG_LOG_FILTERS.save("all");
        app.hushgram.extension.shared.diagnostics.HookStatus.clear();
        LogBufferManager.clearLogBuffer();
        app.hushgram.extension.shared.diagnostics.HookStatus.missingViewId("comments", "jlk");

        String report = LogBufferManager.buildExportText();
        assertNotEquals("nothing was reported at all", "", report);
        assertTrue("the report claimed to know why the process went away: " + report,
                report.indexOf("[LAST EXITS]") < 0);
    }

    @Test
    public void theReportSaysWhyTheProcessWentAwayLastTime() throws Exception {
        // A Java crash handler sees none of the ways the system ends an app. Android 17 kills one
        // that goes over a RAM-proportional limit and leaves only this behind.
        app.hushgram.extension.shared.Utils.setContext(RuntimeEnvironment.getApplication());
        app.hushgram.extension.shared.settings.BaseSettings.DEBUG_LOG_FILTERS.save("all");
        app.hushgram.extension.shared.diagnostics.HookStatus.clear();
        LogBufferManager.clearLogBuffer();

        android.app.ApplicationExitInfo exit =
                org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
                .setReason(13)
                .setTimestamp(1757260800000L)
                .setProcessName(RuntimeEnvironment.getApplication().getPackageName())
                .setDescription("MemoryLimiter:AnonSwap")
                .build();

        // Instagram runs several processes, and the most recent record is routinely a background
        // helper the system reaped. Reporting that as why the app went away is worse than saying
        // nothing, so the newer of the two here must be passed over.
        android.app.ApplicationExitInfo helper = org.robolectric.shadows.ShadowActivityManager
                .ApplicationExitInfoBuilder.newBuilder()
                .setReason(10)
                .setTimestamp(1757260900000L)
                .setProcessName(RuntimeEnvironment.getApplication().getPackageName() + ":push")
                .setDescription("a background helper nobody asked about")
                .build();
        android.app.ActivityManager manager = (android.app.ActivityManager) RuntimeEnvironment
                .getApplication().getSystemService(Context.ACTIVITY_SERVICE);
        org.robolectric.Shadows.shadowOf(manager).addApplicationExitInfo(exit);
        org.robolectric.Shadows.shadowOf(manager).addApplicationExitInfo(helper);

        // Every report asked for carries the line, a healthy one with nothing else found included.
        String report = LogBufferManager.buildExportText();
        assertTrue("the report does not say why the process went away: " + report,
                report.contains("[LAST EXITS]"));
        assertTrue("the reason was not named: " + report, report.contains("reason: OTHER"));
        assertTrue("the description the kill carried was dropped: " + report,
                report.contains("MemoryLimiter:AnonSwap"));
        assertTrue("a background helper's exit was reported as the app's: " + report,
                report.indexOf("a background helper nobody asked about") < 0);
        java.text.SimpleDateFormat utc =
                new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US);
        utc.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        String when = utc.format(new java.util.Date(1757260800000L));
        assertTrue("the time it happened was left out or in another format: " + report,
                report.contains(when));
    }

    /**
     * Android 9 has no Downloads collection, so the report goes to Instagram's own folder on
     * shared storage, and the path handed back is the one a file manager shows.
     */
    @Config(manifest = Config.NONE, sdk = 28)
    @Test public void android9SavesTheReportInInstagramsOwnFolder() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        String report = "MORPHE DIAGNOSTIC REPORT\nschema: 1\n";

        String saved = LogBufferManager.writeToFile(context, report);

        String folder = "Android/data/" + context.getPackageName() + "/files/"
                + Environment.DIRECTORY_DOWNLOADS + "/Morphe/";
        assertTrue(saved, saved.startsWith(folder + "morphe-diagnostics-") && saved.endsWith(".txt"));
        java.io.File file = new java.io.File(context.getExternalFilesDir(null),
                Environment.DIRECTORY_DOWNLOADS + "/Morphe/" + saved.substring(folder.length()));
        assertTrue(file.getPath(), file.isFile());
        assertEquals(report, new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
    }

    @Config(manifest = Config.NONE, sdk = {28, 29, 37})
    @Test public void reportRowAndChooserNameTheFolderThatTheWriterUses() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            Downloads downloads = Robolectric.setupContentProvider(Downloads.class, MediaStore.AUTHORITY);
            Shadows.shadowOf(context.getContentResolver()).registerOutputStream(
                    downloads.uriFor(1), new ByteArrayOutputStream());
        }
        String saved = LogBufferManager.writeToFile(context, "diagnostic report");
        String folder = saved.substring(0, saved.lastIndexOf('/'));
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible()) {
            HushgramPreferenceFragment page = new HushgramPreferenceFragment();
            controller.get().getFragmentManager().beginTransaction()
                    .add(android.R.id.content, page).commitNow();
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            android.preference.Preference export = page.findPreference("action_export_diagnostic_report");
            String summary = String.valueOf(export.getSummary());
            assertTrue(summary, summary.contains(folder));
            assertTrue(export.getOnPreferenceClickListener().onPreferenceClick(export));
            AlertDialog chooser = ShadowAlertDialog.getLatestAlertDialog();
            android.widget.ListView choices = chooser.getListView();
            View save = choices.getAdapter().getView(1, null, choices);
            String description = textIn(save);
            assertTrue(description, description.contains(folder));
            chooser.dismiss();
        } finally {
            app.hushgram.extension.shared.Utils.awaitBackgroundTasksForTests();
        }
    }

    private static String textIn(View view) {
        StringBuilder text = new StringBuilder();
        if (view instanceof TextView) text.append(((TextView) view).getText());
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) text.append(' ').append(textIn(group.getChildAt(index)));
        }
        return text.toString();
    }

    /**
     * On Android 10 and newer the report goes through MediaStore into Download/Morphe. The path handed back is the name MediaStore gave the file, which differs
     * from the one asked for when a file of that name is already there.
     */
    @Test public void repeatedExportsEachGetTheirOwnDownloadsEntry() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        Downloads downloads = Robolectric.setupContentProvider(Downloads.class, MediaStore.AUTHORITY);
        ByteArrayOutputStream firstBody = new ByteArrayOutputStream();
        ByteArrayOutputStream secondBody = new ByteArrayOutputStream();
        ShadowContentResolver resolver = Shadows.shadowOf(context.getContentResolver());
        resolver.registerOutputStream(downloads.uriFor(1), firstBody);
        resolver.registerOutputStream(downloads.uriFor(2), secondBody);

        String report = "MORPHE DIAGNOSTIC REPORT\nschema: 1\n";
        String first = LogBufferManager.writeToFile(context, report);
        String second = LogBufferManager.writeToFile(context, report);

        String folder = Environment.DIRECTORY_DOWNLOADS + "/Morphe/";
        assertTrue(first, first.startsWith(folder + "morphe-diagnostics-") && first.endsWith(".txt"));
        assertTrue(second, second.startsWith(folder + "morphe-diagnostics-") && second.endsWith(".txt"));
        assertNotEquals(first, second);
        assertEquals(folder + downloads.row(1).getAsString(MediaStore.MediaColumns.DISPLAY_NAME), first);
        assertEquals(folder + downloads.row(2).getAsString(MediaStore.MediaColumns.DISPLAY_NAME), second);
        for (int id = 1; id <= 2; id++) {
            assertEquals("entry " + id + " was left pending", Integer.valueOf(0),
                    downloads.row(id).getAsInteger(MediaStore.MediaColumns.IS_PENDING));
            assertEquals(Environment.DIRECTORY_DOWNLOADS + "/Morphe",
                    downloads.row(id).getAsString(MediaStore.MediaColumns.RELATIVE_PATH));
        }
        assertEquals(report, firstBody.toString(StandardCharsets.UTF_8.name()));
        assertEquals(report, secondBody.toString(StandardCharsets.UTF_8.name()));
    }

    /**
     * The file's place is a value set into a sentence, so the toast isolates it: a right-to-left
     * sentence then keeps "Download/Morphe/..." in the order it was written.
     */
    @Test public void theSavedPathIsIsolatedInItsToast() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        Downloads downloads = Robolectric.setupContentProvider(Downloads.class, MediaStore.AUTHORITY);
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(downloads.uriFor(1), new ByteArrayOutputStream());
        app.hushgram.extension.shared.Utils.setContext(context);
        app.hushgram.extension.shared.settings.BaseSettings.DEBUG_LOG_FILTERS.save("all");
        app.hushgram.extension.shared.diagnostics.HookStatus.clear();
        LogBufferManager.clearLogBuffer();
        app.hushgram.extension.shared.diagnostics.HookStatus.missingViewId("comments", "jlk");
        org.robolectric.shadows.ShadowToast.reset();

        LogBufferManager.exportToFile();
        String toast = null;
        long until = System.currentTimeMillis() + 20_000;
        while (toast == null && System.currentTimeMillis() < until) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            toast = org.robolectric.shadows.ShadowToast.getTextOfLatestToast();
            if (toast == null) Thread.sleep(50);
        }

        assertNotNull("the export said nothing", toast);
        String saved = Environment.DIRECTORY_DOWNLOADS + "/Morphe/" + downloads.row(1).getAsString(MediaStore.MediaColumns.DISPLAY_NAME);
        assertEquals("Full report saved to " + app.hushgram.extension.shared.L10n.isolate(saved), toast);
    }

    /**
     * Both exports end to end, with the redactor's credential corpus in every place a report takes
     * text from: buffered events, the saved crash and a section the bundle registers. No synthetic
     * secret reaches the clipboard or the saved file, and the build lines, timestamps and stack
     * frames a maintainer reads the report for arrive intact.
     */
    @Test public void neitherExportCarriesASyntheticCredential() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        app.hushgram.extension.shared.Utils.setContext(context);
        app.hushgram.extension.shared.settings.BaseSettings.DEBUG_LOG_FILTERS.save("all");
        app.hushgram.extension.shared.diagnostics.HookStatus.clear();
        LogBufferManager.clearLogBuffer();
        String[][] corpus = app.hushgram.extension.shared.diagnostics.DiagnosticRedactorTest.CREDENTIAL_CORPUS;
        java.util.List<String> lines = new java.util.ArrayList<>();
        StringBuilder crash = new StringBuilder("complete: true\njava.io.IOException: 401\n");
        for (String[] row : corpus) {
            LogBufferManager.appendEvent(app.hushgram.extension.shared.diagnostics.DiagnosticCategory.DOWNLOADS,
                    "Probe", "INFO", row[0]);
            lines.add(row[0]);
            crash.append(row[0]).append('\n');
        }
        String frame = "\tat app.hushgram.extension.instagram.download.Downloader.connect(Downloader.java:120)";
        crash.append(frame).append('\n');
        LogBufferManager.persistCrashReport(context, crash.toString());
        LogBufferManager.registerReportSection(new LogBufferManager.ReportSection() {
            @Override public String title() {
                return "PROBE";
            }

            @Override public java.util.List<String> lines() {
                return lines;
            }
        });
        try {
            android.content.ClipboardManager clipboard = context.getSystemService(android.content.ClipboardManager.class);
            LogBufferManager.exportToClipboard();
            app.hushgram.extension.shared.Utils.awaitBackgroundTasksForTests();
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            String copied = String.valueOf(clipboard.getPrimaryClip().getItemAt(0).getText());

            Downloads downloads = Robolectric.setupContentProvider(Downloads.class, MediaStore.AUTHORITY);
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            Shadows.shadowOf(context.getContentResolver()).registerOutputStream(downloads.uriFor(1), body);
            LogBufferManager.exportToFile();
            app.hushgram.extension.shared.Utils.awaitBackgroundTasksForTests();
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            String saved = body.toString(StandardCharsets.UTF_8.name());

            String[][] exports = {{"clipboard", copied}, {"file", saved}};
            for (String[] export : exports) {
                String where = export[0];
                String text = export[1];
                assertTrue(where + " holds no report: " + text, text.startsWith("MORPHE DIAGNOSTIC REPORT\n"));
                for (String[] row : corpus) {
                    for (int i = 1; i < row.length; i++) {
                        assertTrue(row[i] + " reached the " + where + ":\n" + text, text.indexOf(row[i]) < 0);
                    }
                }
                assertTrue(where + " lost the app line: " + text,
                        text.contains("\napp: " + context.getPackageName() + " "));
                assertTrue(where + " lost the abi line: " + text, text.contains("\nabi: app "));
                assertTrue(where + " lost the report time: " + text,
                        java.util.regex.Pattern.compile("\ngenerated_utc: \\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{3}Z\n")
                                .matcher(text).find());
                assertTrue(where + " lost the event times: " + text,
                        java.util.regex.Pattern.compile("\ndownloads \\| \\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{3}Z \\| ")
                                .matcher(text).find());
                assertTrue(where + " lost the stack frame: " + text, text.contains(frame + "\n"));
                assertTrue(where + " lost the crash heading: " + text, text.contains("[LATEST JAVA CRASH]"));
                assertTrue(where + " lost the section: " + text, text.contains("[PROBE]"));
            }
        } finally {
            LogBufferManager.clearReportSectionsForTests();
            LogBufferManager.clearLogBuffer();
        }
    }

    /** MediaStore's Downloads table, as much of it as an export touches. */
    public static final class Downloads extends ContentProvider {
        private final Map<Long, ContentValues> rows = new HashMap<>();
        private long nextId = 1;

        Uri uriFor(long id) {
            return ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id);
        }

        ContentValues row(long id) {
            ContentValues row = rows.get(id);
            assertTrue("no Downloads entry " + id, row != null);
            return row;
        }

        @Override public boolean onCreate() {
            return true;
        }

        @Override public Uri insert(Uri uri, ContentValues values) {
            ContentValues row = new ContentValues(values);
            // MediaStore keeps names in a folder unique by numbering the newcomer.
            String name = row.getAsString(MediaStore.MediaColumns.DISPLAY_NAME);
            for (ContentValues other : rows.values()) {
                if (name.equals(other.getAsString(MediaStore.MediaColumns.DISPLAY_NAME))) {
                    row.put(MediaStore.MediaColumns.DISPLAY_NAME, name.replace(".txt", " (1).txt"));
                }
            }
            long id = nextId++;
            rows.put(id, row);
            return uriFor(id);
        }

        @Override public Cursor query(Uri uri, String[] projection, String selection,
                String[] selectionArgs, String sortOrder) {
            MatrixCursor cursor = new MatrixCursor(projection);
            ContentValues row = rows.get(ContentUris.parseId(uri));
            if (row != null) {
                Object[] values = new Object[projection.length];
                for (int i = 0; i < projection.length; i++) values[i] = row.get(projection[i]);
                cursor.addRow(values);
            }
            return cursor;
        }

        @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
            ContentValues row = rows.get(ContentUris.parseId(uri));
            if (row == null) return 0;
            row.putAll(values);
            return 1;
        }

        @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
            return rows.remove(ContentUris.parseId(uri)) == null ? 0 : 1;
        }

        @Override public String getType(Uri uri) {
            return "text/plain";
        }
    }

    @Test @Config(sdk = 30)
    public void anAnrShowsTheMainThreadOfArtsJavaDump() throws Exception {
        // A freeze leaves no exception behind. The dump Android took is the only stack there is,
        // and the main thread is the one that held the app.
        StringBuilder dump = new StringBuilder()
                .append("----- pid 12345 at 2026-11-19 10:20:30.123456789-0500 -----\n")
                .append("Cmd line: com.instagram.android\n")
                .append("ABI: 'arm64'\n")
                .append("DALVIK THREADS (3):\n")
                .append("\"Signal Catcher\" daemon prio=10 tid=7 Runnable\n")
                .append("  | group=\"system\" sCount=0 ucsCount=0 flags=0 obj=0x12c80000 self=0xb400007a1c2d3e40\n")
                .append("  at java.lang.Object.wait(Native method)\n")
                .append("\n")
                .append("\"main\" prio=5 tid=1 Blocked\n")
                .append("  | group=\"main\" sCount=1 ucsCount=0 flags=1 obj=0x72a1b2c8 self=0xb400007a1c2d3e40\n")
                .append("  | sysTid=12345 nice=-10 cgrp=top-app sched=0/0 handle=0x7b5c6d7e88\n")
                .append("  | held mutexes=\n")
                .append("  native: #00 pc 000000000009c5b8  /apex/com.android.runtime/lib64/bionic/libc.so (__epoll_pwait+8) (BuildId: 3e8a1b2c)\n")
                .append("  at android.os.MessageQueue.nativePollOnce(Native method)\n")
                .append("  at com.instagram.feed.FeedHolder.bind(FeedHolder.java:100)\n")
                .append("  - waiting to lock <0x0a1b2c3d> (a java.lang.Object) held by thread 23\n");
        for (int frame = 2; frame < 60; frame++) {
            dump.append("  at com.instagram.feed.Frame").append(frame)
                    .append(".run(Frame").append(frame).append(".java:").append(frame).append(")\n");
        }
        dump.append("\n\"RenderThread\" daemon prio=7 tid=12 Native\n")
                .append("  at com.instagram.render.Other.loop(Other.java:9)\n")
                .append("----- end 12345 -----\n");
        addExit(6, 12345, dump.toString().getBytes(StandardCharsets.UTF_8));

        String section = lastExits(LogBufferManager.buildExportText());
        assertTrue(section, section.contains("\n  trace: main thread, java dump (40 of 61 frames)\n"));
        assertTrue("ART's lowercase native frame was redacted: " + section,
                section.contains("\n  at android.os.MessageQueue.nativePollOnce(Native method)\n"));
        assertTrue(section, section.contains("\n  \"main\" prio=5 tid=1 Blocked\n"));
        assertTrue("a native frame was not shortened to its library and symbol: " + section,
                section.contains("\n  native: #00 libc.so (__epoll_pwait+8)\n"));
        assertTrue(section, section.contains("\n  at com.instagram.feed.FeedHolder.bind(FeedHolder.java:100)\n"));
        assertTrue("the lock the main thread waits on was dropped: " + section,
                section.contains("\n  - waiting to lock <0x0a1b2c3d> (a java.lang.Object) held by thread 23\n"));
        assertTrue("the 40th frame is missing: " + section, section.contains("Frame38.run(Frame38.java:38)"));
        assertFalse("a 41st frame was shown: " + section, section.contains("Frame39.run"));
        assertFalse("another thread's frame was shown: " + section, section.contains("Other.loop"));
        assertFalse(section, section.contains("Object.wait"));
    }

    @Test @Config(sdk = 30)
    public void anAnrShowsTheMainThreadOfDebuggerdsNativeBacktrace() throws Exception {
        // When ART can't dump a frozen process, Android keeps debuggerd's backtrace instead. Its
        // headers say sysTid= and never tid=, so the main thread is the one with the exit's pid.
        java.io.ByteArrayOutputStream dump = new java.io.ByteArrayOutputStream();
        writeAscii(dump, "----- pid 4321 at 2026-11-19 10:20:30 -----\nCmd line: com.instagram.android\n\n"
                + "\"Signal Catcher\" sysTid=4330\n"
                + "    #00 pc 00000000000a1b2c  /apex/com.android.runtime/lib64/bionic/libc.so (__rt_sigtimedwait+8) (BuildId: 0f1e)\n"
                + "    #01 pc 0000000000001234  /data/app/x/lib/arm64/libbroken.so (bad_");
        // A dump cut in the middle of a character still reads.
        dump.write(0xe2);
        dump.write(0x82);
        writeAscii(dump, ")\n\n\"zhiliaoapp.mus\" sysTid=4321\n"
                + "    #00 pc 000000000009c5b8  /apex/com.android.runtime/lib64/bionic/libc.so (__epoll_pwait+8) (BuildId: 3e8a)\n"
                + "    #01 pc 0000000000012345  /system/lib64/libutils.so (android::Looper::pollOnce(int, int*, int*, void**)+256) (BuildId: abcd)\n"
                + "    #02 pc 0000000000054321  /data/app/~~a1==/com.instagram.android-b2==/lib/arm64/libtiktok.so (BuildId: 77)\n"
                + "    #03 pc 00000000002a0000  /memfd:jit-cache (deleted) (offset 0x2000000) (art_jni_trampoline+112)\n");
        for (int frame = 4; frame < 45; frame++) {
            writeAscii(dump, "    #" + frame + " pc 00000000000000ff  /system/lib64/libart.so (art::Frame" + frame + "()+4)\n");
        }
        writeAscii(dump, "\n\"HeapTaskDaemon\" sysTid=4335\n    #00 pc 0000000000000010  /system/lib64/libart.so (art::gc::Other()+1)\n");
        addExit(6, 4321, dump.toByteArray());

        String section = lastExits(LogBufferManager.buildExportText());
        assertTrue(section, section.contains("\n  trace: main thread, native backtrace (40 of 45 frames)\n"));
        assertTrue(section, section.contains("\n  \"zhiliaoapp.mus\" sysTid=4321\n"));
        assertTrue(section, section.contains("\n  #00 libc.so (__epoll_pwait+8)\n"));
        assertTrue("a symbol with parentheses of its own was cut: " + section,
                section.contains("\n  #01 libutils.so (android::Looper::pollOnce(int, int*, int*, void**)+256)\n"));
        assertTrue("a frame with no symbol lost its pc: " + section, section.contains("\n  #02 libtiktok.so pc 54321\n"));
        assertTrue("a deleted mapping's offset and flag were taken for its symbol: " + section,
                section.contains("\n  #03 memfd:jit-cache (art_jni_trampoline+112)\n"));
        assertTrue(section, section.contains("art::Frame39()+4"));
        assertFalse("a 41st frame was shown: " + section, section.contains("art::Frame40()"));
        assertFalse("another thread's frame was shown: " + section, section.contains("__rt_sigtimedwait"));
        assertFalse(section, section.contains("art::gc::Other"));
    }

    @Test @Config(sdk = 33)
    public void aNativeCrashShowsItsSignalAndTheCrashingThread() throws Exception {
        // From Android 12 a native crash record carries its tombstone, as tombstone.proto.
        java.io.ByteArrayOutputStream crashed = new java.io.ByteArrayOutputStream();
        field(crashed, 1, 777);
        field(crashed, 2, "RenderThread");
        for (int frame = 0; frame < 45; frame++) {
            java.io.ByteArrayOutputStream backtraceFrame = new java.io.ByteArrayOutputStream();
            field(backtraceFrame, 1, 0x1000 + frame);
            field(backtraceFrame, 2, 0x7000001000L + frame);
            if (frame != 1) {
                field(backtraceFrame, 4, "android::uirenderer::Step" + frame + "()");
                field(backtraceFrame, 5, 40 + frame);
            }
            field(backtraceFrame, 6, "/system/lib64/libhwui.so");
            field(backtraceFrame, 8, "ab12");
            field(crashed, 4, backtraceFrame.toByteArray());
        }
        java.io.ByteArrayOutputStream other = new java.io.ByteArrayOutputStream();
        field(other, 1, 100);
        field(other, 2, "main");
        java.io.ByteArrayOutputStream otherFrame = new java.io.ByteArrayOutputStream();
        field(otherFrame, 4, "OnlyOnMain()");
        field(otherFrame, 6, "/system/lib64/libmain.so");
        field(other, 4, otherFrame.toByteArray());

        java.io.ByteArrayOutputStream signal = new java.io.ByteArrayOutputStream();
        field(signal, 1, 11);
        field(signal, 2, "SIGSEGV");
        field(signal, 3, 1);
        field(signal, 4, "SEGV_MAPERR");
        field(signal, 8, 1);
        field(signal, 9, 0x10);
        java.io.ByteArrayOutputStream cause = new java.io.ByteArrayOutputStream();
        field(cause, 1, "null pointer dereference");

        java.io.ByteArrayOutputStream tombstone = new java.io.ByteArrayOutputStream();
        field(tombstone, 1, 1);
        field(tombstone, 2, "samsung/r0quew/r0q:14/UP1A/1:user/release-keys");
        field(tombstone, 5, 100);
        field(tombstone, 6, 777);
        field(tombstone, 10, signal.toByteArray());
        field(tombstone, 15, cause.toByteArray());
        for (java.io.ByteArrayOutputStream thread : new java.io.ByteArrayOutputStream[] {other, crashed}) {
            java.io.ByteArrayOutputStream entry = new java.io.ByteArrayOutputStream();
            field(entry, 1, thread == crashed ? 777 : 100);
            field(entry, 2, thread.toByteArray());
            field(tombstone, 16, entry.toByteArray());
        }
        field(tombstone, 20, 12345);
        addExit(5, 100, tombstone.toByteArray());

        String section = lastExits(LogBufferManager.buildExportText());
        assertTrue(section, section.contains("reason: CRASH_NATIVE"));
        assertTrue(section, section.contains("\n  trace: tombstone (40 of 45 frames)\n"));
        assertTrue(section, section.contains("\n  signal: SIGSEGV (11), code SEGV_MAPERR (1), fault address 0x10\n"));
        assertTrue(section, section.contains("\n  cause: null pointer dereference\n"));
        assertTrue(section, section.contains("\n  thread 777 \"RenderThread\"\n"));
        assertTrue(section, section.contains("\n  #00 libhwui.so (android::uirenderer::Step0()+40)\n"));
        assertTrue("a frame with no symbol lost its pc: " + section, section.contains("\n  #01 libhwui.so pc 1001\n"));
        assertTrue(section, section.contains("\n  #39 libhwui.so (android::uirenderer::Step39()+79)\n"));
        assertFalse("a 41st frame was shown: " + section, section.contains("Step40()"));
        assertFalse("a thread that didn't crash was shown: " + section, section.contains("OnlyOnMain"));
    }

    @Test @Config(sdk = 33)
    public void aBrokenTombstoneSaysSoInsteadOfDroppingTheSection() throws Exception {
        addExit(5, 100, new byte[] {(byte) 0x82, 0x01, 0x7f});
        String section = lastExits(LogBufferManager.buildExportText());
        assertTrue(section, section.contains("reason: CRASH_NATIVE"));
        assertTrue(section, section.contains("\n  trace: tombstone unreadable (3 bytes)"));
    }

    @Test @Config(sdk = 30)
    public void tracesStayUnderOneSizeCapForTheWholeSection() throws Exception {
        // Five freezes in a row, each with a long dump, must not push the rest of the report out.
        app.hushgram.extension.shared.Utils.setContext(RuntimeEnvironment.getApplication());
        reportEverything();
        android.app.ActivityManager manager = (android.app.ActivityManager) RuntimeEnvironment
                .getApplication().getSystemService(Context.ACTIVITY_SERVICE);
        String wide = new String(new char[150]).replace('\0', 'x');
        for (int exit = 0; exit < 5; exit++) {
            StringBuilder dump = new StringBuilder("\"main\" prio=5 tid=1 Native\n");
            for (int frame = 0; frame < 60; frame++) {
                dump.append("  at com.instagram.").append(wide).append(".f").append(frame)
                        .append("(A.java:").append(frame).append(")\n");
            }
            org.robolectric.Shadows.shadowOf(manager).addApplicationExitInfo(
                    org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
                            .setReason(6)
                            .setPid(500 + exit)
                            .setTimestamp(1757260800000L + exit * 60_000L)
                            .setProcessName(RuntimeEnvironment.getApplication().getPackageName())
                            .setTraceInputStream(new java.io.ByteArrayInputStream(
                                    dump.toString().getBytes(StandardCharsets.UTF_8)))
                            .build());
        }

        String section = lastExits(LogBufferManager.buildExportText());
        int traceChars = 0;
        int exitLines = 0;
        for (String line : section.split("\n")) {
            if (line.startsWith("  ")) traceChars += line.length() + 1;
            else if (line.startsWith("at: ")) exitLines++;
        }
        assertEquals("an exit line was pushed out by the traces: " + section, 5, exitLines);
        assertTrue("the traces took " + traceChars + " characters: " + section,
                traceChars <= LogBufferManager.EXIT_TRACE_MAX_CHARS + 60);
        assertTrue("the cap was hit without saying so: " + section,
                section.contains("\n  trace: cut here, the section is at its size cap"));
        assertEquals(section, section.indexOf("size cap"), section.lastIndexOf("size cap"));
    }

    @Test @Config(sdk = 30)
    public void androidSeventeenExitReasonsHaveNames() throws Exception {
        app.hushgram.extension.shared.Utils.setContext(RuntimeEnvironment.getApplication());
        reportEverything();
        android.app.ActivityManager manager = (android.app.ActivityManager) RuntimeEnvironment
                .getApplication().getSystemService(Context.ACTIVITY_SERVICE);
        for (int reason = 17; reason <= 18; reason++) {
            org.robolectric.Shadows.shadowOf(manager).addApplicationExitInfo(
                    org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
                            .setReason(reason)
                            .setTimestamp(1757260800000L + reason)
                            .setProcessName(RuntimeEnvironment.getApplication().getPackageName())
                            .build());
        }
        String section = lastExits(LogBufferManager.buildExportText());
        assertTrue(section, section.contains("reason: MEMORY_LIMITER"));
        assertTrue(section, section.contains("reason: ANOMALY"));
        assertFalse(section, section.contains("REASON 1"));
        assertFalse("an exit with no trace to read got trace lines: " + section, section.contains("trace:"));
    }

    /** An empty log with every category on, so the report holds only what the test puts in. */
    private static void reportEverything() {
        app.hushgram.extension.shared.settings.BaseSettings.DEBUG_LOG_FILTERS.save("all");
        app.hushgram.extension.shared.diagnostics.HookStatus.clear();
        LogBufferManager.clearLogBuffer();
    }

    /** One exit of the app's own process carrying the trace Android kept, in a report worth making. */
    private static void addExit(int reason, int pid, byte[] trace) {
        app.hushgram.extension.shared.Utils.setContext(RuntimeEnvironment.getApplication());
        reportEverything();
        android.app.ActivityManager manager = (android.app.ActivityManager) RuntimeEnvironment
                .getApplication().getSystemService(Context.ACTIVITY_SERVICE);
        org.robolectric.Shadows.shadowOf(manager).addApplicationExitInfo(
                org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
                        .setReason(reason)
                        .setPid(pid)
                        .setTimestamp(1757260800000L)
                        .setProcessName(RuntimeEnvironment.getApplication().getPackageName())
                        .setTraceInputStream(new java.io.ByteArrayInputStream(trace))
                        .build());
    }

    /** The LAST EXITS section, up to the next section's header. */
    private static String lastExits(String report) {
        int start = report.indexOf("[LAST EXITS]\n");
        assertTrue("no last exits: " + report, start >= 0);
        int end = report.indexOf("\n[", start + 1);
        return report.substring(start, end < 0 ? report.length() : end + 1);
    }

    private static void writeAscii(java.io.ByteArrayOutputStream out, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.US_ASCII);
        out.write(bytes, 0, bytes.length);
    }

    /** A protobuf varint field, the way tombstone.proto's numbers travel. */
    private static void field(java.io.ByteArrayOutputStream out, int number, long value) {
        varint(out, (long) number << 3);
        varint(out, value);
    }

    /** A protobuf length-delimited field: a string or a nested message. */
    private static void field(java.io.ByteArrayOutputStream out, int number, byte[] value) {
        varint(out, ((long) number << 3) | 2);
        varint(out, value.length);
        out.write(value, 0, value.length);
    }

    private static void field(java.io.ByteArrayOutputStream out, int number, String value) {
        field(out, number, value.getBytes(StandardCharsets.UTF_8));
    }

    private static void varint(java.io.ByteArrayOutputStream out, long value) {
        while ((value & ~0x7fL) != 0) {
            out.write((int) ((value & 0x7f) | 0x80));
            value >>>= 7;
        }
        out.write((int) value);
    }
}
