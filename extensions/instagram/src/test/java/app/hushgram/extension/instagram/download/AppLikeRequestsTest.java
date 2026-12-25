/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * What a save sends, read off the requests a local server gets (piko #2304): Instagram's own
 * User-Agent on each of them, and a DASH track asked for in the ranges Instagram's player asks for,
 * its initialization and index first, then one segment at a time. A file or picture with no index
 * is asked for whole, with no Range, as the app's video source asks for a file read from the start.
 */
public class AppLikeRequestsTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    /** Instagram 460's User-Agent on a test phone, in the shape its builder writes. */
    private static final String AGENT = "Instagram 460.0.0.45.74 Android (34/14; 450dpi; 1080x2340; samsung; SM-S901U; r0q; qcom; en_US; 386614099)";

    private LocalServer server;
    private String origin;
    private MediaUrlPolicy policy;

    @Before
    public void startServer() throws IOException {
        server = new LocalServer();
        int port = server.port();
        origin = server.origin();
        policy = new MediaUrlPolicy(host -> new InetAddress[] { InetAddress.getByName("157.240.22.19") }) {
            @Override
            Refusal refusal(URL url) {
                if (url.getHost().equals("127.0.0.1") && url.getPort() == port) return null;
                return super.refusal(url);
            }
        };
        AppUserAgent.forTests = AGENT;
    }

    @After
    public void stopServer() throws IOException {
        AppUserAgent.forTests = null;
        server.close();
    }

    // ------------------------------------------------------------------ the User-Agent

    /** Every request of a fetch carries the app's User-Agent: the first, a redirect's and a resume's. */
    @Test
    public void everyRequestCarriesInstagramsUserAgent() throws IOException {
        byte[] body = mp4(200_000);
        server.redirect("/hop.mp4", origin + "/cut.mp4");
        server.serveResumable("/cut.mp4", "video/mp4", body, 70_000);
        File into = temp.newFile();

        Downloader.Result result = Downloader.fetch(origin + "/hop.mp4", Downloader.Kind.VIDEO, into, policy,
            Downloader.MAX_BYTES, Downloader.SILENT);

        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        // The second try starts over at the address the save was given, so it's redirected again.
        assertEquals(Arrays.asList(AGENT, AGENT), server.agentsSent("/hop.mp4"));
        assertEquals(Arrays.asList(AGENT, AGENT), server.agentsSent("/cut.mp4"));
        assertEquals("a file with no index is asked for whole", Arrays.asList("", "bytes=70000-"),
            server.rangesAsked("/cut.mp4"));
        assertArrayEquals(body, Files.readAllBytes(into.toPath()));
    }

    /** A build where the app's User-Agent can't be read sends none, as saves always did. */
    @Test
    public void noUserAgentGoesOutWhenTheAppsCantBeRead() throws IOException {
        AppUserAgent.forTests = null;
        server.serve("/plain.mp4", "video/mp4", mp4(5_000));

        Downloader.Result result = Downloader.fetch(origin + "/plain.mp4", Downloader.Kind.VIDEO, temp.newFile(), policy,
            Downloader.MAX_BYTES, Downloader.SILENT);

        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        // The JDK's client sends its own name when none is set, as Android's does; never one of ours.
        assertFalse(server.agentsSent("/plain.mp4").get(0).startsWith("Instagram"));
    }

    /** A User-Agent that can't go in a header as it is goes out not at all, never changed. */
    @Test
    public void aUserAgentThatCantGoInAHeaderIsLeftOut() {
        assertTrue(AppUserAgent.usable(AGENT));
        assertFalse("a line break", AppUserAgent.usable("Instagram 460 Android\r\nX-Other: 1"));
        assertFalse("another script", AppUserAgent.usable("Instagram 460 Android (34/14; \u5c0f\u7c73)"));
        assertFalse("empty", AppUserAgent.usable(""));
        assertFalse("too long", AppUserAgent.usable(String.join("", Collections.nCopies(AppUserAgent.MAX_LENGTH + 1, "a"))));
        AppUserAgent.forTests = "Instagram 460 Android\r\nX-Other: 1";
        assertNull(AppUserAgent.header());
        assertEquals("Instagram 460.0.0.45.74 Android", AppUserAgent.product(AGENT));
    }

    // ------------------------------------------------------------------ the ranges

    /**
     * A DASH track goes out as Instagram's player asks for it: the initialization and the index in
     * one range, then each segment the index names in a range of its own, and the file comes out
     * whole. The progress counts the whole file from the first answer and never goes back.
     */
    @Test
    public void aDashTrackIsAskedForInThePlayersSegments() throws IOException {
        int[] segments = { 30_000, 50_000, 40_000 };
        byte[] body = dashFile(827, segments);
        server.serveResumable("/track.mp4", "video/mp4", body);
        List<long[]> shown = new ArrayList<>();
        File into = temp.newFile();

        Downloader.Result result = Downloader.fetch(origin + "/track.mp4", Downloader.Kind.VIDEO, into, policy,
            Downloader.MAX_BYTES, shownTo(shown), segmentsOf(827, segments.length));

        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        int index = 827 + 32 + 12 * segments.length;
        assertEquals(Arrays.asList("bytes=0-" + (index - 1), "bytes=" + index + "-" + (index + 29_999),
                "bytes=" + (index + 30_000) + "-" + (index + 79_999), "bytes=" + (index + 80_000) + "-" + (index + 119_999)),
            server.rangesAsked("/track.mp4"));
        assertEquals(Collections.nCopies(4, AGENT), server.agentsSent("/track.mp4"));
        assertArrayEquals(body, Files.readAllBytes(into.toPath()));
        for (int i = 0; i < shown.size(); i++) {
            assertEquals("the whole file's length", body.length, shown.get(i)[1]);
            if (i > 0) assertTrue("the progress went back", shown.get(i)[0] >= shown.get(i - 1)[0]);
        }
        assertEquals(body.length, shown.get(shown.size() - 1)[0]);
    }

    /** A segment the network cuts off goes on from the byte it reached, to that segment's last byte. */
    @Test
    public void aCutOffSegmentGoesOnToItsOwnEnd() throws IOException {
        int[] segments = { 30_000, 50_000 };
        byte[] body = dashFile(827, segments);
        int index = 827 + 32 + 12 * segments.length;
        server.serveResumable("/cut-track.mp4", "video/mp4", body, index + 30_000 + 20_000);
        File into = temp.newFile();

        Downloader.Result result = Downloader.fetch(origin + "/cut-track.mp4", Downloader.Kind.VIDEO, into, policy,
            Downloader.MAX_BYTES, Downloader.SILENT, segmentsOf(827, segments.length));

        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        int second = index + 30_000;
        assertEquals(Arrays.asList("bytes=0-" + (index - 1), "bytes=" + index + "-" + (second - 1),
                "bytes=" + second + "-" + (second + 49_999), "bytes=" + (second + 20_000) + "-" + (second + 49_999)),
            server.rangesAsked("/cut-track.mp4"));
        assertArrayEquals(body, Files.readAllBytes(into.toPath()));
    }

    /** An index this can't follow leaves the rest of the file to one request, from where it got to. */
    @Test
    public void anIndexThatIsntASidxLeavesTheRestToOneRequest() throws IOException {
        byte[] body = dashFile(827, new int[] { 30_000, 50_000 });
        body[827 + 4] = 'x';
        server.serveResumable("/odd.mp4", "video/mp4", body);
        File into = temp.newFile();

        Downloader.Result result = Downloader.fetch(origin + "/odd.mp4", Downloader.Kind.VIDEO, into, policy,
            Downloader.MAX_BYTES, Downloader.SILENT, segmentsOf(827, 2));

        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        int index = 827 + 32 + 24;
        assertEquals(Arrays.asList("bytes=0-" + (index - 1), "bytes=" + index + "-"), server.rangesAsked("/odd.mp4"));
        assertArrayEquals(body, Files.readAllBytes(into.toPath()));
    }

    /** A server that answers a range with the whole file ends the fetch there, with the file whole. */
    @Test
    public void aServerThatSendsTheWholeFileForARangeEndsTheFetch() throws IOException {
        byte[] body = dashFile(827, new int[] { 30_000, 50_000 });
        server.serve("/whole.mp4", "video/mp4", body);
        File into = temp.newFile();

        Downloader.Result result = Downloader.fetch(origin + "/whole.mp4", Downloader.Kind.VIDEO, into, policy,
            Downloader.MAX_BYTES, Downloader.SILENT, segmentsOf(827, 2));

        assertEquals(result.toString(), Downloader.Status.OK, result.status);
        assertEquals(1, server.hits("/whole.mp4"));
        assertArrayEquals(body, Files.readAllBytes(into.toPath()));
    }

    /** A range the server answers from another place, or past where it was asked to stop, isn't kept. */
    @Test
    public void aSegmentAnsweredFromTheWrongPlaceIsNotKept() throws IOException {
        byte[] body = dashFile(827, new int[] { 30_000, 50_000 });
        server.serveResumable("/shifted-track.mp4", "video/mp4", body);
        server.claimRange("/shifted-track.mp4", "bytes 0-2000/" + body.length);
        File into = temp.newFile();

        Downloader.Result result = Downloader.fetch(origin + "/shifted-track.mp4", Downloader.Kind.VIDEO, into, policy,
            Downloader.MAX_BYTES, Downloader.SILENT, segmentsOf(827, 2));

        assertEquals(result.toString(), Downloader.Status.HTTP_ERROR, result.status);
        assertFalse("the part file was kept", into.exists());
    }

    // ------------------------------------------------------------------ where the index is

    /** Each track of a captured manifest names its initialization and its index, which follow each other. */
    @Test
    public void theManifestSaysWhereEachTracksIndexIs() throws IOException {
        List<DashManifest.Track> tracks = DashManifest.parse(resource("meta-public-dash.mpd"));
        assertEquals(9, tracks.size());
        for (DashManifest.Track track : tracks) {
            assertNotNull(track + " has no index", track.segments);
            assertEquals(track.toString(), track.segments.initEnd + 1, track.segments.indexStart);
        }
        DashManifest.Track video = tracks.get(0);
        assertEquals(826, video.segments.initEnd);
        assertEquals(1014, video.segments.indexEnd);
        DashManifest.Track sound = tracks.get(8);
        assertTrue(sound.isAudio());
        assertEquals(823, sound.segments.initEnd);
        assertEquals(1251, sound.segments.indexEnd);
    }

    /** A track laid out otherwise, or with no SegmentBase, is asked for whole. */
    @Test
    public void anIndexLaidOutOtherwiseIsNotFollowed() {
        assertNull(Downloader.Segments.of("0-826", "900-1014"));
        assertNull(Downloader.Segments.of("10-826", "827-1014"));
        assertNull(Downloader.Segments.of("0-826", null));
        assertNull(Downloader.Segments.of("0-x", "827-1014"));
        assertNotNull(Downloader.Segments.of("0-826", "827-1014"));
        String manifest = "<MPD><Period><AdaptationSet contentType=\"video\"><Representation mimeType=\"video/mp4\""
            + " width=\"720\" height=\"1280\" bandwidth=\"1\"><BaseURL>https://video.xx.fbcdn.net/v.mp4</BaseURL>"
            + "</Representation></AdaptationSet></Period></MPD>";
        assertNull(DashManifest.parse(manifest).get(0).segments);
    }

    /** The index box is read as ISO 14496-12 writes it, and one this can't follow is turned down. */
    @Test
    public void anIndexIsReadAsTheFormatWritesIt() {
        byte[] version1 = sidx(1, 0, 3000, 5000);
        List<long[]> parts = Downloader.Segments.sidx(version1, 100, 100 + version1.length + 8000);
        assertNotNull(parts);
        assertArrayEquals(new long[] { 100 + version1.length, 100 + version1.length + 2999 }, parts.get(0));
        assertArrayEquals(new long[] { 100 + version1.length + 3000, 100 + version1.length + 7999 }, parts.get(1));

        assertNull("past the file's end", Downloader.Segments.sidx(sidx(0, 0, 3000, 5000), 100, 100 + 32 + 24 + 7000));
        assertNull("a gap after the box", Downloader.Segments.sidx(sidx(0, 16, 3000), 100, -1));
        byte[] nested = sidx(0, 0, 3000);
        nested[32] |= (byte) 0x80;
        assertNull("an index of indexes", Downloader.Segments.sidx(nested, 100, -1));
    }

    // ------------------------------------------------------------------ fixtures

    private static Downloader.Segments segmentsOf(int initLength, int count) {
        return Downloader.Segments.of("0-" + (initLength - 1), initLength + "-" + (initLength + 32 + 12 * count - 1));
    }

    /** A file of [initLength] bytes of initialization, a sidx box listing [segments], and the segments. */
    private static byte[] dashFile(int initLength, int[] segments) {
        byte[] index = sidx(0, 0, segments);
        int total = initLength + index.length;
        for (int size : segments) total += size;
        byte[] body = new byte[total];
        byte[] head = { 0, 0, 0, 0x20, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm' };
        for (int i = head.length; i < total; i++) body[i] = (byte) (i * 31);
        System.arraycopy(head, 0, body, 0, head.length);
        System.arraycopy(index, 0, body, initLength, index.length);
        return body;
    }

    /** A sidx box of [version] listing [sizes], with [firstOffset] between it and the first segment. */
    private static byte[] sidx(int version, long firstOffset, int... sizes) {
        int size = (version == 0 ? 32 : 40) + 12 * sizes.length;
        ByteBuffer box = ByteBuffer.allocate(size);
        box.putInt(size).put("sidx".getBytes(StandardCharsets.US_ASCII)).put((byte) version).put(new byte[3]);
        box.putInt(1).putInt(1000);
        if (version == 0) box.putInt(0).putInt((int) firstOffset);
        else box.putLong(0).putLong(firstOffset);
        box.putShort((short) 0).putShort((short) sizes.length);
        for (int length : sizes) box.putInt(length).putInt(2000).putInt(0x90000000);
        return box.array();
    }

    private static byte[] mp4(int size) {
        byte[] body = new byte[size];
        byte[] head = { 0, 0, 0, 0x20, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm' };
        System.arraycopy(head, 0, body, 0, head.length);
        for (int i = head.length; i < size; i++) body[i] = (byte) i;
        return body;
    }

    /** A progress that keeps each count it's told, as {done, total}. */
    private static Downloader.Progress shownTo(List<long[]> shown) {
        return new Downloader.Progress() {
            @Override
            public void transferred(long done, long total) {
                shown.add(new long[] { done, total });
            }

            @Override
            public void reading(Runnable close) {
            }

            @Override
            public boolean cancelled() {
                return false;
            }
        };
    }

    private static String resource(String name) throws IOException {
        try (InputStream in = AppLikeRequestsTest.class.getResourceAsStream(name)) {
            if (in == null) throw new IOException("no " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
