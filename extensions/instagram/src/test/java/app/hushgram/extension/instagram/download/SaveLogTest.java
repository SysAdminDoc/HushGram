/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import app.hushgram.extension.instagram.settings.DownloadLogPageForTests;
import app.hushgram.extension.shared.SettingsContextRule;

/** The Download log (#1116) and its tabs by kind (#1169). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class SaveLogTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        SaveLog.clear(context);
        SaveLog.forgetForTests();
    }

    @After
    public void tearDown() throws Exception {
        SaveLog.clear(context);
        SaveLog.forgetForTests();
        app.hushgram.extension.shared.Utils.awaitBackgroundTasksForTests();
    }

    /**
     * A failed save is written down under the kind its details name, with its account, and runs
     * again once from its row while the process lives. After a restart the row is still there, but
     * the save can't run again from it.
     */
    @Test
    public void aFailedSaveIsLoggedAndRunsAgainFromItsRowUntilARestart() throws InterruptedException {
        AtomicInteger runs = new AtomicInteger();
        CountDownLatch again = new CountDownLatch(2);
        PostDetails reel = PostDetails.of("3141592653", "poster", null).withFrom(SaveLog.Kind.REEL);
        finish(MediaSave.startPicture(context, reel, (writer, progress) -> {
            runs.incrementAndGet();
            again.countDown();
            return Downloader.Result.fail(Downloader.Status.BUILD_ERROR, "the test's own failure");
        }));

        List<SaveLog.Entry> logged = SaveLog.all(context);
        assertEquals(1, logged.size());
        SaveLog.Entry failed = logged.get(0);
        assertEquals(SaveLog.Kind.REEL, failed.kind);
        assertEquals(SaveLog.Status.FAILED, failed.status);
        assertEquals("poster", failed.owner);
        assertTrue("a failed save says why", !failed.reason.isEmpty());
        assertTrue(failed.retryable());
        assertEquals(1, SaveLog.matching(logged, SaveLog.Filter.FAILED).size());
        assertEquals(1, SaveLog.matching(logged, SaveLog.Filter.REEL).size());
        assertEquals(0, SaveLog.matching(logged, SaveLog.Filter.POST).size());

        assertTrue(SaveLog.retry(failed));
        assertTrue("the save never ran again", again.await(30, TimeUnit.SECONDS));
        assertEquals(2, runs.get());
        assertFalse("a row runs again once", SaveLog.retry(failed));
        awaitEntries(2);

        SaveLog.forgetForTests();
        List<SaveLog.Entry> read = SaveLog.all(context);
        assertEquals("the log is read back from its file", 2, read.size());
        assertEquals(SaveLog.Kind.REEL, read.get(0).kind);
        assertFalse("nothing to run again after a restart", read.get(0).retryable());
    }

    /** The page lists the log's rows with the account and what happened, and Clear empties it. */
    @Test
    public void thePageListsTheLogAndClearEmptiesIt() throws Exception {
        SaveLog.add(context, SaveLog.Kind.STORY, SaveLog.Status.LOWER, PostDetails.of("1", "amy", null),
                DownloadQuality.P720, "Pictures/HushGram", null, null);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            DownloadLogPageForTests page = DownloadLogPageForTests.open(controller.get());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            app.hushgram.extension.shared.Utils.awaitBackgroundTasksForTests();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, page.count());
            LinearLayout row = page.row(0);
            LinearLayout words = (LinearLayout) row.getChildAt(1);
            assertEquals("@amy", String.valueOf(((TextView) words.getChildAt(0)).getText()));
            String what = String.valueOf(((TextView) words.getChildAt(1)).getText());
            assertTrue(what, what.startsWith("Saved in lower quality · " + app.hushgram.extension.shared.L10n.isolate("720p")));
            assertTrue(what, what.endsWith("\nPictures/HushGram"));

            page.clear();
            assertEquals(0, page.count());
            assertEquals(0, SaveLog.all(context).size());
            page.dismiss();
        }
    }

    /**
     * Saving now is the download queue (#792): only the saves running or waiting, each named by the
     * account or file its notification shows, and a tap cancels one. The log's rows stay off it.
     */
    @Test
    public void savingNowListsTheQueueAloneAndATapCancels() throws Exception {
        SaveLog.add(context, SaveLog.Kind.REEL, SaveLog.Status.FAILED, PostDetails.of("2", "bo", null),
                null, null, "the test's own failure", null);
        SaveControl.Save save = SaveControl.begin(context, true);
        save.label = "@amy";
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            DownloadLogPageForTests page = DownloadLogPageForTests.open(controller.get());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            app.hushgram.extension.shared.Utils.awaitBackgroundTasksForTests();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("All lists the running save and the log's", 2, page.count());

            page.pick(SaveLog.Filter.QUEUE);
            assertEquals(1, page.count());
            LinearLayout words = (LinearLayout) page.row(0).getChildAt(1);
            assertEquals(app.hushgram.extension.shared.L10n.isolate("@amy") + " · Saving a video",
                    String.valueOf(((TextView) words.getChildAt(0)).getText()));

            page.tap(0);
            assertTrue("the tap didn't cancel the save", save.cancelled());
            save.end();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(0, page.count());
            assertEquals("Nothing is saving or waiting.", String.valueOf(page.empty().getText()));
            page.dismiss();
        } finally {
            save.end();
        }
    }

    private void awaitEntries(int count) throws InterruptedException {
        long until = System.currentTimeMillis() + 30_000;
        while (SaveLog.all(context).size() < count && System.currentTimeMillis() < until) Thread.sleep(20);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(count, SaveLog.all(context).size());
    }

    private static void finish(Thread worker) throws InterruptedException {
        assertNotNull("the save didn't start", worker);
        worker.join(30_000);
        assertFalse("the save never finished", worker.isAlive());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
}
