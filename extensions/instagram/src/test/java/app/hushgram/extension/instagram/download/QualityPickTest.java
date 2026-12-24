/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Looper;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;

/** Hold Download to pick the quality of one save (#1135). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class QualityPickTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After
    public void tearDown() throws Exception {
        Settings.DOWNLOAD_QUALITY.resetToDefault();
        app.hushgram.extension.shared.Utils.awaitBackgroundTasksForTests();
    }

    private static MediaSave.Rendition file(int width, int height) {
        return new MediaSave.Rendition("https://scontent.cdninstagram.com/v/" + height + ".mp4", width, height, 0);
    }

    /**
     * Only the steps that save something no step before them does: a 360p cap on a video that ends
     * at 480p saves what 480p does, and Smallest too. Best, even above 1080p follows Best on a 1080p
     * video where the website can be asked, and a video with one size offers nothing.
     */
    @Test
    public void onlyTheStepsThatSaveSomethingDifferentAreOffered() {
        List<MediaSave.Rendition> files = Arrays.asList(file(1080, 1920), file(720, 1280), file(480, 854));
        assertEquals(Arrays.asList(DownloadQuality.BEST, DownloadQuality.ABOVE_1080, DownloadQuality.P720,
                DownloadQuality.P480), QualityPick.offered(files, null, true));
        assertEquals(Arrays.asList(DownloadQuality.BEST, DownloadQuality.P720, DownloadQuality.P480),
                QualityPick.offered(files, null, false));
        assertEquals(Collections.emptyList(), QualityPick.offered(Collections.singletonList(file(720, 1280)), null, false));
        assertEquals(Collections.emptyList(), QualityPick.offered(Collections.emptyList(), null, true));
    }

    /**
     * A pick made on the tap reaches the save's own thread, where the quality is read again, and goes
     * no further: the tap's thread and the next save are back on Download quality.
     */
    @Test
    public void aPickReachesItsSavesWorkerAndOnlyThatSave() throws InterruptedException {
        Context context = RuntimeEnvironment.getApplication();
        Settings.DOWNLOAD_QUALITY.save(DownloadQuality.P1080);
        AtomicReference<DownloadQuality> picked = new AtomicReference<>();
        Thread[] worker = new Thread[1];
        assertTrue(QualityPick.with(DownloadQuality.P480, () -> {
            worker[0] = MediaSave.startAudio(context, PostDetails.NONE, (writer, progress) -> {
                picked.set(MediaSave.quality());
                return Downloader.Result.fail(Downloader.Status.CANCELLED, "the test's own save");
            });
            return worker[0] != null;
        }));
        assertNull("the tap's thread is back on the setting", QualityPick.picked());
        assertEquals(DownloadQuality.P1080, MediaSave.quality());
        finish(worker[0]);
        assertEquals(DownloadQuality.P480, picked.get());

        AtomicReference<DownloadQuality> next = new AtomicReference<>();
        finish(MediaSave.startAudio(context, PostDetails.NONE, (writer, progress) -> {
            next.set(MediaSave.quality());
            return Downloader.Result.fail(Downloader.Status.CANCELLED, "the test's own save");
        }));
        assertEquals(DownloadQuality.P1080, next.get());
    }

    private static void finish(Thread worker) throws InterruptedException {
        assertNotNull("the save didn't start", worker);
        worker.join(30_000);
        assertFalse("the save never finished", worker.isAlive());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
}
