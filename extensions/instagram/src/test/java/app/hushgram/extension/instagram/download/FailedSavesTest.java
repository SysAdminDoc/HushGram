/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.util.List;

import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * The last failed saves in the diagnostic report (#1239): five at most, the oldest dropped first,
 * each naming the file server's domain, how the save ended and what was thrown, and never the
 * address it asked for.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class FailedSavesTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    /** A signed address as a save asks for it: a city in the host, a path and a query. */
    private static final String SIGNED = "https://scontent-lax3-1.cdninstagram.com/o1/v/t16/f2/m86/"
            + "AQNx7_n.mp4?efg=eyJ2ZW5jb2RlX3RhZyI6&_nc_ht=scontent-lax3-1.cdninstagram.com&oh=00_AfB9xyz&oe=6789ABCD";

    @Before
    public void setUp() {
        FailedSaves.clearForTests();
        LogBufferManager.clearLogBuffer();
    }

    @After
    public void tearDown() {
        FailedSaves.clearForTests();
        LogBufferManager.clearLogBuffer();
    }

    @Test
    public void keepsTheLastFiveAndDropsTheOldestFirst() {
        for (int code = 501; code <= 507; code++) FailedSaves.add(Downloader.Result.answered(Downloader.Status.HTTP_ERROR, code));
        List<String> lines = FailedSaves.SECTION.lines();
        assertEquals(String.join("\n", lines), 1 + FailedSaves.MAX, lines.size());
        assertEquals(FailedSaves.HEADING, lines.get(0));
        for (int i = 1; i <= FailedSaves.MAX; i++) {
            assertTrue(lines.get(i), lines.get(i).endsWith(" | none | HTTP_ERROR, HTTP " + (502 + i) + " | none"));
        }
    }

    @Test
    public void aSaveThatWentWellOrWasCancelledIsNotListed() {
        FailedSaves.add(Downloader.Result.ok("video/mp4"));
        FailedSaves.add(Downloader.Result.fail(Downloader.Status.CANCELLED, "the person saving cancelled it"));
        FailedSaves.add(null);
        assertTrue(FailedSaves.SECTION.lines().isEmpty());
    }

    /** The report shows the domain, the status and the exception class, and nothing of the address. */
    @Test
    public void aLineNamesTheHostStatusAndExceptionButNoPathOrQuery() {
        SocketTimeoutException thrown = new SocketTimeoutException("failed to connect to " + SIGNED);
        FailedSaves.add(Downloader.Result.fail(Downloader.Status.NETWORK_ERROR, "the fetch failed: SocketTimeoutException")
                .because(Downloader.Trouble.of(thrown)).thrown(thrown).at(MediaUrlPolicy.host(SIGNED)));

        LogBufferManager.registerReportSection(FailedSaves.SECTION);
        String section = section(LogBufferManager.buildExportText());
        assertTrue(section, section.startsWith("[FAILED SAVES]\n" + FailedSaves.HEADING + "\n"));
        assertTrue(section, section.contains(" | cdninstagram | NETWORK_ERROR, TIMED_OUT | SocketTimeoutException\n"));
        assertFalse("the redactor took the host out:\n" + section, section.contains("omitted"));
        for (String part : new String[] { "scontent", "lax3", "/o1/", "AQNx7", ".mp4", "?", "efg", "_nc_ht", "oh=", "oe=",
                "6789ABCD", "failed to connect" }) {
            assertFalse(part + " in\n" + section, section.contains(part));
        }
    }

    /** A real fetch to a port nothing listens on keeps the exception it threw, and not the address. */
    @Test
    public void aFetchThatThrewKeepsTheExceptionClass() throws Exception {
        LocalServer server = new LocalServer();
        String gone = server.origin();
        server.close();
        MediaUrlPolicy open = new MediaUrlPolicy(MediaUrlPolicy.DNS) {
            @Override
            Refusal refusal(URL url) {
                return null;
            }
        };
        File into = temp.newFile();
        Downloader.Result result = Downloader.fetch(gone + "/v/t51.2885-15/123_n.mp4?oh=00_secret&oe=6789", Downloader.Kind.VIDEO,
                into, open, 1 << 20, Downloader.SILENT);
        FailedSaves.add(result);

        List<String> lines = FailedSaves.SECTION.lines();
        assertEquals(String.join("\n", lines), 2, lines.size());
        assertTrue(lines.get(1), lines.get(1).endsWith(" | another host | NETWORK_ERROR, BLOCKED | ConnectException"));
        assertTrue(lines.get(1), lines.get(1).matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\dZ \\| .*"));
        for (String part : new String[] { "127.0.0.1", "/v/", "123_n", "?", "oh=", "secret", "6789" }) {
            assertFalse(part + " in " + lines.get(1), lines.get(1).contains(part));
        }
    }

    @Test
    public void aSaveStoppedByAnErrorIsListed() {
        FailedSaves.stopped(new IllegalStateException("at " + SIGNED));
        List<String> lines = FailedSaves.SECTION.lines();
        assertTrue(lines.get(1), lines.get(1).endsWith(" | none | STOPPED | IllegalStateException"));
    }

    /** Clear diagnostic data empties the list, and Undo puts it back ahead of saves that failed since. */
    @Test
    public void clearEmptiesItAndRestoreKeepsWhatCameSince() {
        assertNull("nothing to clear", FailedSaves.SECTION.clear());
        for (int code = 501; code <= 504; code++) FailedSaves.add(Downloader.Result.answered(Downloader.Status.HTTP_ERROR, code));
        Object cleared = FailedSaves.SECTION.clear();
        assertTrue(FailedSaves.SECTION.lines().isEmpty());
        FailedSaves.add(Downloader.Result.answered(Downloader.Status.HTTP_ERROR, 505));
        FailedSaves.add(Downloader.Result.answered(Downloader.Status.HTTP_ERROR, 506));
        FailedSaves.SECTION.restore(cleared);
        List<String> lines = FailedSaves.SECTION.lines();
        assertEquals(String.join("\n", lines), 1 + FailedSaves.MAX, lines.size());
        assertTrue(lines.get(1), lines.get(1).contains("HTTP 502"));
        assertTrue(lines.get(5), lines.get(5).contains("HTTP 506"));
    }

    /** The [FAILED SAVES] section of [report], up to the next section. */
    private static String section(String report) {
        int start = report.indexOf("[FAILED SAVES]");
        assertTrue(report, start >= 0);
        int end = report.indexOf("\n\n[", start);
        int next = report.indexOf("\n[", start + 1);
        int stop = end < 0 ? next : next < 0 ? end : Math.min(end, next);
        return stop < 0 ? report.substring(start) : report.substring(start, stop + 1);
    }
}
