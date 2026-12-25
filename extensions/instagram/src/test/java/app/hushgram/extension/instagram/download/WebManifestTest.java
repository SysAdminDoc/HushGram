/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Looper;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.PauseForTests;
import app.hushgram.extension.shared.settings.preference.LogBufferManager;

/**
 * Ask for VP9 instead of AV1 asking Instagram's website (#546). A save whose manifest would be AV1
 * fetches the website's manifest of the same public post, logged out and with a browser's fetch
 * headers, and its VP9 takes the AV1's place when it's as large. Stories and saves with the switch
 * off never ask, and a website that answers with anything else leaves the app's manifest as it was.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 37})
public class WebManifestTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();

    /** The reel in the #546 thread, and its shortcode on the website. */
    private static final long REEL = 4015859002104765753L;
    private static final String CODE = "De7MnxIgl05";
    private static final String TOKEN = "AVq1x-Token_9";
    private static final String AV1 = "av01.0.08M.08.0.110.01.01.01.0";
    /** The parser keeps codecs in lower case, so the save report names AV1 this way. */
    private static final String AV1_SAVED = "av01.0.08m.08.0.110.01.01.01.0";
    private static final String VP9 = "vp09.00.40.08.00.01.01.01.00";

    /** What the reporter's app was sent: AV1 pictures only, and xHE-AAC sound. */
    private static final String APP = manifest(
            video(AV1, 720, 1280, 900_000, "a720", "fbcdn.net") + video(AV1, 1080, 1920, 1_400_000, "a1080", "fbcdn.net"),
            sound("mp4a.40.42", 84_000, "xhe", "fbcdn.net"));

    /** What the website sends for the same reel: VP9 up to 1080p, and HE-AAC sound. */
    private static final String WEB = manifest(
            video(VP9, 360, 640, 149_000, "w360", "cdninstagram.com")
                + video(VP9, 1080, 1920, 1_507_000, "w1080", "cdninstagram.com"),
            sound("mp4a.40.5", 76_000, "he", "cdninstagram.com"));

    private static final String WEB_PAIR = "video/mp4 " + VP9 + " 1080x1920 1507kbps + audio/mp4 mp4a.40.5 0x0 76kbps";

    private Context context;
    private Boolean av1Before;

    private static String manifest(String videos, String sounds) {
        return "<MPD><Period><AdaptationSet mimeType=\"video/mp4\">" + videos
            + "</AdaptationSet><AdaptationSet mimeType=\"audio/mp4\">" + sounds + "</AdaptationSet></Period></MPD>";
    }

    private static String video(String codecs, int width, int height, long bandwidth, String name, String domain) {
        return "<Representation codecs=\"" + codecs + "\" width=\"" + width + "\" height=\"" + height
            + "\" bandwidth=\"" + bandwidth + "\">" + base(name, domain) + "</Representation>";
    }

    /** A picture that states its frame rate, as Instagram's manifests do. */
    private static String rated(String codecs, int width, int height, long bandwidth, int fps, String name, String domain) {
        return "<Representation codecs=\"" + codecs + "\" width=\"" + width + "\" height=\"" + height
            + "\" bandwidth=\"" + bandwidth + "\" frameRate=\"" + fps + "\">" + base(name, domain) + "</Representation>";
    }

    private static String sound(String codecs, long bandwidth, String name, String domain) {
        return "<Representation codecs=\"" + codecs + "\" bandwidth=\"" + bandwidth + "\">" + base(name, domain)
            + "</Representation>";
    }

    private static String base(String name, String domain) {
        return "<BaseURL>https://scontent-mia5-1." + domain + "/o1/v/t16/f2/m69/" + name + ".mp4?oh=1&amp;oe=2</BaseURL>";
    }

    /** One request the website was sent. */
    private static final class Sent {
        final String url;
        final Map<String, String> headers;
        final String form;

        Sent(String url, Map<String, String> headers, byte[] form) {
            this.url = url;
            this.headers = headers;
            this.form = form == null ? null : new String(form, StandardCharsets.UTF_8);
        }

        String field(String name) throws IOException {
            for (String pair : form.split("&")) {
                int equals = pair.indexOf('=');
                if (pair.substring(0, equals).equals(name)) return URLDecoder.decode(pair.substring(equals + 1), "UTF-8");
            }
            return null;
        }
    }

    /** A website that answers from a queue per address and keeps what it was sent. */
    private static final class Website implements WebManifest.Http {
        final List<Sent> sent = new ArrayList<>();
        final Deque<WebManifest.Reply> home = new ArrayDeque<>();
        final Deque<WebManifest.Reply> query = new ArrayDeque<>();

        @Override public WebManifest.Reply exchange(String url, Map<String, String> headers, byte[] form) throws IOException {
            sent.add(new Sent(url, headers, form));
            Deque<WebManifest.Reply> replies = url.equals(WebManifest.HOME) ? home : query;
            if (replies.isEmpty()) throw new IOException("nothing more to answer " + url);
            return replies.size() == 1 ? replies.peek() : replies.poll();
        }

        int count(String url) {
            int found = 0;
            for (Sent request : sent) if (request.url.equals(url)) found++;
            return found;
        }
    }

    private static WebManifest.Reply homePage(String token) {
        String page = "<html><script>requireLazy([[\"LSD\",[],{\"token\":\"" + token + "\"},323]])</script></html>";
        return new WebManifest.Reply(200, "text/html; charset=utf-8", page, Arrays.asList(
            "csrftoken=Csrf42; Path=/; Secure; SameSite=Lax",
            "mid=\"Zz9_\"; Domain=.instagram.com",
            "spaced=a b; Path=/",
            "broken=a\r\nX-Evil: 1"));
    }

    private static WebManifest.Reply answer(JSONObject media) throws Exception {
        JSONObject body = new JSONObject().put("data", new JSONObject().put("xig_polaris_media",
            new JSONObject().put("if_not_gated_logged_out", media)));
        return new WebManifest.Reply(200, "text/javascript; charset=utf-8", body.toString(), null);
    }

    private static JSONObject reel(String manifest) throws Exception {
        return new JSONObject().put("pk", Long.toString(REEL)).put("code", CODE).put("media_type", 2)
            .put("video_dash_manifest", manifest);
    }

    private static WebManifest.Reply page(String body) {
        return new WebManifest.Reply(200, "text/html", body, null);
    }

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        LogBufferManager.clearLogBuffer();
        HookStatus.clear();
        PauseForTests.resume();
        MediaSave.policyForTests = new MediaUrlPolicy(host -> new InetAddress[] { InetAddress.getByName("10.9.8.7") });
        av1Before = ReflectionHelpers.getStaticField(DashSave.class, "canWriteAv1");
        ReflectionHelpers.setStaticField(DashSave.class, "canWriteAv1", Boolean.TRUE);
    }

    @After
    public void tearDown() throws InterruptedException {
        long deadline = System.nanoTime() + 20_000_000_000L;
        while (MediaSave.savesInFlight() > 0) {
            assertTrue("a save never finished", System.nanoTime() < deadline);
            Thread.sleep(10);
        }
        WebManifest.forTests = null;
        MediaSave.policyForTests = null;
        ReflectionHelpers.setStaticField(DashSave.class, "canWriteAv1", av1Before);
        Settings.ASK_FOR_VP9.resetToDefault();
        PauseForTests.resume();
        LogBufferManager.clearLogBuffer();
        HookStatus.clear();
    }

    private String reelSave(PostDetails details) throws InterruptedException {
        return reelSave(APP, details);
    }

    private String reelSave(String app, PostDetails details) throws InterruptedException {
        LogBufferManager.clearLogBuffer();
        assertTrue(MediaSave.saveVideo(context, Collections.emptyList(), app, details));
        long deadline = System.nanoTime() + 20_000_000_000L;
        while (MediaSave.savesInFlight() > 0) {
            assertTrue("a save never finished", System.nanoTime() < deadline);
            Thread.sleep(10);
        }
        return LogBufferManager.buildExportText();
    }

    private static PostDetails reelDetails() {
        return PostDetails.of(Long.toString(REEL)).withPostId(Long.toString(REEL));
    }

    @Test
    public void aShortcodeReadsBackAsThePostsNumber() {
        assertEquals(CODE, ExternalDownload.shortcode(Long.toString(REEL)));
        assertEquals(REEL, WebManifest.pk(CODE));
        assertEquals(REEL, WebManifest.pk(reelDetails().shortcode));
        assertEquals(0, WebManifest.pk("DE7MnxIgl05x"));
        assertEquals("past a long", 0, WebManifest.pk("_" + CODE.substring(1)));
        assertEquals(0, WebManifest.pk("De7Mn+Igl05"));
        assertEquals(0, WebManifest.pk(""));
        assertEquals(0, WebManifest.pk(null));
    }

    @Test
    public void theWebsiteIsAskedTheWayItsPostPageAsks() throws Exception {
        Website site = new Website();
        site.home.add(homePage(TOKEN));
        site.query.add(answer(reel(WEB)));
        assertEquals(WEB, new WebManifest(site, () -> 1_000L).manifest(REEL, REEL));

        assertEquals(2, site.sent.size());
        Sent home = site.sent.get(0);
        assertEquals(WebManifest.HOME, home.url);
        assertNull("the home page is a GET", home.form);
        Sent query = site.sent.get(1);
        assertEquals(WebManifest.GRAPHQL, query.url);
        for (Sent request : site.sent) {
            // Without all three the query hands back an HTML page.
            assertEquals("same-origin", request.headers.get("Sec-Fetch-Site"));
            assertEquals("cors", request.headers.get("Sec-Fetch-Mode"));
            assertEquals("empty", request.headers.get("Sec-Fetch-Dest"));
            assertEquals(WebManifest.USER_AGENT, request.headers.get("User-Agent"));
        }
        assertEquals(TOKEN, query.headers.get("X-FB-LSD"));
        assertEquals("Csrf42", query.headers.get("X-CSRFToken"));
        assertEquals("the cookies go back without their attributes, and a broken one not at all",
            "csrftoken=Csrf42; mid=Zz9_", query.headers.get("Cookie"));
        assertEquals(WebManifest.APP_ID, query.headers.get("X-IG-App-ID"));
        assertEquals(WebManifest.QUERY, query.headers.get("X-FB-Friendly-Name"));
        assertEquals(TOKEN, query.field("lsd"));
        assertEquals(WebManifest.DOC_ID, query.field("doc_id"));
        assertEquals(WebManifest.QUERY, query.field("fb_api_req_friendly_name"));
        assertEquals("{\"media_id\":\"" + REEL + "\"}", query.field("variables"));
        for (Sent request : site.sent) {
            assertFalse("no account cookie goes out", String.valueOf(request.headers.get("Cookie")).contains("sessionid"));
        }
    }

    @Test
    public void theWebsiteIsAskedAsADesktopBrowser() throws Exception {
        // A phone browser's manifest stops at 1080p; a reel the website has at 1440p 60 fps only shows it to a desktop.
        Website site = new Website();
        site.home.add(homePage(TOKEN));
        site.query.add(answer(reel(WEB)));
        assertEquals(WEB, new WebManifest(site, () -> 1_000L).manifest(REEL, REEL));

        assertEquals(2, site.sent.size());
        for (Sent request : site.sent) {
            String agent = request.headers.get("User-Agent");
            assertEquals("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/146.0.0.0 Safari/537.36", agent);
            assertFalse("a phone browser gets the smaller manifest", agent.contains("Mobile") || agent.contains("Android"));
        }
    }

    @Test
    public void aCarouselPageIsFoundByItsOwnNumber() throws Exception {
        long post = 3900000000000000001L;
        long page = 3900000000000000002L;
        JSONObject media = new JSONObject().put("pk", Long.toString(post)).put("carousel_media", new JSONArray()
            .put(new JSONObject().put("pk", Long.toString(post + 7)).put("video_dash_manifest", APP))
            .put(new JSONObject().put("pk", page).put("video_dash_manifest", WEB)));
        Website site = new Website();
        site.home.add(homePage(TOKEN));
        site.query.add(answer(media));
        WebManifest web = new WebManifest(site, () -> 1_000L);
        assertEquals(WEB, web.manifest(post, page));
        assertEquals("{\"media_id\":\"" + post + "\"}", site.sent.get(1).field("variables"));
        assertNull("a page the post doesn't hold", web.manifest(post, page + 1));
    }

    @Test
    public void theTokenIsKeptForAWhileAndRenewedWhenItStopsWorking() throws Exception {
        Website site = new Website();
        site.home.add(homePage(TOKEN));
        site.query.add(answer(reel(WEB)));
        AtomicLong now = new AtomicLong(1_000L);
        WebManifest web = new WebManifest(site, now::get);
        assertEquals(WEB, web.manifest(REEL, REEL));
        assertEquals(WEB, web.manifest(REEL, REEL));
        assertEquals("a second save reuses the token", 1, site.count(WebManifest.HOME));

        now.addAndGet(WebManifest.SESSION_MS);
        assertEquals(WEB, web.manifest(REEL, REEL));
        assertEquals("an old token is renewed", 2, site.count(WebManifest.HOME));

        // A kept token the website no longer takes gets one fresh try.
        site.query.clear();
        site.query.add(page("<html>Log in</html>"));
        site.query.add(answer(reel(WEB)));
        assertEquals(WEB, web.manifest(REEL, REEL));
        assertEquals(3, site.count(WebManifest.HOME));
        assertEquals(5, site.count(WebManifest.GRAPHQL));
    }

    @Test
    public void aFreshTokenAnsweredWithAPageGivesUpAtOnce() throws Exception {
        Website site = new Website();
        site.home.add(homePage(TOKEN));
        site.query.add(page("<!DOCTYPE html><html>Log in</html>"));
        assertNull(new WebManifest(site, () -> 1_000L).manifest(REEL, REEL));
        assertEquals(1, site.count(WebManifest.HOME));
        assertEquals(1, site.count(WebManifest.GRAPHQL));
    }

    @Test
    public void anythingElseTheWebsiteSendsIsNoManifest() throws Exception {
        Website site = new Website();
        site.home.add(homePage("bad token\""));
        assertNull("a token that isn't plain", new WebManifest(site, () -> 1_000L).manifest(REEL, REEL));
        assertEquals("nothing is asked without a token", 0, site.count(WebManifest.GRAPHQL));

        site = new Website();
        site.home.add(new WebManifest.Reply(302, null, "", null));
        assertNull("a redirect", new WebManifest(site, () -> 1_000L).manifest(REEL, REEL));

        site = new Website();
        site.home.add(homePage(TOKEN));
        site.query.add(new WebManifest.Reply(200, "text/javascript", "{\"data\":{\"xig_polaris_media\":{}}}", null));
        assertNull("a post the website won't show logged out", new WebManifest(site, () -> 1_000L).manifest(REEL, REEL));

        site = new Website();
        site.home.add(homePage(TOKEN));
        site.query.add(answer(reel("")));
        assertNull("a post with no manifest", new WebManifest(site, () -> 1_000L).manifest(REEL, REEL));

        site = new Website();
        site.home.add(homePage(TOKEN));
        site.query.add(new WebManifest.Reply(200, "text/javascript", "for (;;);" + answer(reel(WEB)).body, null));
        assertEquals("the guard some answers start with", WEB, new WebManifest(site, () -> 1_000L).manifest(REEL, REEL));

        Website down = new Website();
        assertNull("no connection", new WebManifest(down, () -> 1_000L).manifest(REEL, REEL));
    }

    @Test
    public void anAnswerPastTheCapIsRefused() throws Exception {
        byte[] small = "{}".getBytes(StandardCharsets.UTF_8);
        assertEquals("{}", WebManifest.read(new ByteArrayInputStream(small)));
        byte[] big = new byte[WebManifest.MAX_BODY + 1];
        try {
            WebManifest.read(new ByteArrayInputStream(big));
            throw new AssertionError("an answer past the cap was read");
        } catch (IOException expected) {
            // refused
        }
    }

    @Test
    public void theWebsitesVp9TakesTheAv1sPlaceWhenItsAsLarge() {
        List<DashManifest.Track> app = DashManifest.parse(APP);
        List<DashManifest.Track> web = DashManifest.parse(WEB);
        assertTrue(WebManifest.wanted(app));
        List<DashManifest.Track> merged = WebManifest.merged(app, web);
        for (DashManifest.Track track : merged) assertFalse("an AV1 picture stayed: " + track, track.codecs.startsWith("av01"));
        assertEquals("both VP9 pictures and both sounds", 4, merged.size());
        DashManifest.Pick pick = DashManifest.pick(merged, true, DownloadQuality.BEST, false);
        assertEquals(WEB_PAIR, pick.video + " + " + pick.audio);

        // A website VP9 smaller than the app's AV1 stays beside it, and the pick keeps the larger.
        List<DashManifest.Track> small = DashManifest.parse(manifest(video(VP9, 720, 1280, 800_000, "w720",
            "cdninstagram.com"), ""));
        merged = WebManifest.merged(app, small);
        assertEquals(app.size() + 1, merged.size());
        assertEquals(1080, DashManifest.bestVideo(merged, true).shortSide());

        List<DashManifest.Track> h264 = DashManifest.parse(manifest(video("avc1.640028", 1080, 1920, 2_000_000,
            "h1080", "cdninstagram.com"), ""));
        assertSame("no VP9, nothing changes", app, WebManifest.merged(app, h264));
    }

    @Test
    public void onlyAnAv1ManifestWithNoVp9AsksTheWebsite() {
        assertFalse("VP9 already there", WebManifest.wanted(DashManifest.parse(manifest(
            video(AV1, 1080, 1920, 1_400_000, "a1080", "fbcdn.net") + video(VP9, 720, 1280, 800_000, "v720", "fbcdn.net"),
            ""))));
        assertFalse("the higher-bitrate picture is H.264", WebManifest.wanted(DashManifest.parse(manifest(
            video(AV1, 1080, 1920, 1_400_000, "a1080", "fbcdn.net")
                + video("avc1.640028", 1080, 1920, 2_000_000, "h1080", "fbcdn.net"), ""))));
        assertTrue("a larger AV1 beside H.264", WebManifest.wanted(DashManifest.parse(manifest(
            video(AV1, 1080, 1920, 1_400_000, "a1080", "fbcdn.net")
                + video("avc1.64001f", 720, 1280, 1_200_000, "h720", "fbcdn.net"), ""))));
        assertFalse("no picture at all", WebManifest.wanted(Collections.emptyList()));
    }

    @Test
    public void aThirtyFpsPictureAsksTheWebsiteForASmootherOne() {
        assertTrue("the app's VP9 at 30 fps (#546)", WebManifest.wanted(DashManifest.parse(manifest(
            rated(VP9, 1080, 1920, 801_000, 30, "v1080", "fbcdn.net"), ""))));
        assertTrue("H.264 at 30 fps", WebManifest.wanted(DashManifest.parse(manifest(
            rated("avc1.64001f", 720, 1280, 1_200_000, 30, "h720", "fbcdn.net"), ""))));
        assertTrue("AV1 at 30 fps beside a smaller VP9", WebManifest.wanted(DashManifest.parse(manifest(
            rated(AV1, 1080, 1920, 1_400_000, 30, "a1080", "fbcdn.net")
                + rated(VP9, 720, 1280, 564_000, 30, "v720", "fbcdn.net"), ""))));
        assertFalse("VP9 at 60 fps is as smooth as it gets", WebManifest.wanted(DashManifest.parse(manifest(
            rated(VP9, 1080, 1920, 1_900_000, 60, "v1080", "fbcdn.net")
                + rated(VP9, 720, 1280, 564_000, 30, "v720", "fbcdn.net"), ""))));
        assertTrue("AV1 at 60 fps with no VP9 still asks for VP9", WebManifest.wanted(DashManifest.parse(manifest(
            rated(AV1, 1080, 1920, 1_900_000, 60, "a1080", "fbcdn.net"), ""))));

        // The website's larger 60 fps VP9 joins the app's 30 fps one, and the pick takes it.
        List<DashManifest.Track> app = DashManifest.parse(manifest(
            rated(VP9, 720, 1280, 564_000, 30, "v720", "fbcdn.net") + rated(VP9, 1080, 1920, 801_000, 30, "v1080", "fbcdn.net"),
            sound("mp4a.40.5", 76_000, "he", "fbcdn.net")));
        List<DashManifest.Track> web = DashManifest.parse(manifest(
            rated(VP9, 1080, 1920, 2_100_000, 60, "w1080", "cdninstagram.com")
                + rated(VP9, 1440, 2560, 3_900_000, 60, "w1440", "cdninstagram.com"),
            sound("mp4a.40.5", 76_000, "he", "cdninstagram.com")));
        List<DashManifest.Track> merged = WebManifest.merged(app, web);
        assertEquals("the app's two pictures and sound, and the website's", app.size() + web.size(), merged.size());
        DashManifest.Track best = DashManifest.bestVideo(merged, true);
        assertEquals(1440, best.shortSide());
        assertEquals(60, best.frameRate);
    }

    /** Best, even above 1080p asks the website when the app's copy ends at 1080p, and only then (#1159). */
    @Test
    public void theWebsitesLargerPictureIsTakenWhenTheQualityAsksPast1080p() throws Exception {
        String app = manifest(rated(VP9, 1080, 1920, 801_000, 60, "v1080", "fbcdn.net"),
            sound("mp4a.40.2", 84_000, "lc", "fbcdn.net"));
        String larger = manifest(rated(VP9, 1440, 2560, 4_100_000, 30, "w1440", "cdninstagram.com")
            + rated(VP9, 2160, 3840, 9_000_000, 30, "w2160", "cdninstagram.com"),
            sound("mp4a.40.5", 76_000, "he", "cdninstagram.com"));
        Website site = new Website();
        site.home.add(homePage(TOKEN));
        site.query.add(answer(reel(larger)));
        WebManifest web = new WebManifest(site, () -> 1_000L);

        List<DashManifest.Track> tracks = WebManifest.withLarger("the video", DashManifest.parse(app), reelDetails(), web,
            track -> track.shortSide() <= 1440);
        assertEquals("the 2160p this phone can't play got in, or the 1440p didn't", 3, tracks.size());
        DashManifest.Pick pick = DashManifest.pick(tracks, true, DownloadQuality.ABOVE_1080, false);
        assertEquals(1440, pick.video.shortSide());
        assertEquals("mp4a.40.2", pick.audio.codecs);

        int asked = site.sent.size();
        List<DashManifest.Track> small = DashManifest.parse(manifest(video(VP9, 720, 1280, 800_000, "v720", "fbcdn.net"), ""));
        assertSame("a post that ends at 720p has no more to give", small,
            WebManifest.withLarger("the video", small, reelDetails(), web, track -> true));
        assertEquals(asked, site.sent.size());

        // The best stays with what the app has, and asks nobody.
        WebManifest.forTests = web;
        Settings.DOWNLOAD_QUALITY.save(DownloadQuality.BEST);
        reelSave(app, reelDetails());
        assertEquals(asked, site.sent.size());
        Settings.DOWNLOAD_QUALITY.save(DownloadQuality.ABOVE_1080);
        String report = reelSave(app, reelDetails());
        assertTrue(report, report.contains("the website has 2 picture(s) of the video above 1080p"));
    }

    @Test
    public void aThirtyFpsReelIsSavedFromTheWebsitesSixtyFpsVp9() throws Exception {
        String app = manifest(rated(VP9, 1080, 1920, 801_000, 30, "v1080", "fbcdn.net"),
            sound("mp4a.40.42", 84_000, "xhe", "fbcdn.net"));
        String smooth = manifest(rated(VP9, 1080, 1920, 2_100_000, 60, "w1080", "cdninstagram.com"),
            sound("mp4a.40.5", 76_000, "he", "cdninstagram.com"));
        Website site = new Website();
        site.home.add(homePage(TOKEN));
        site.query.add(answer(reel(smooth)));
        WebManifest.forTests = new WebManifest(site, () -> 1_000L);

        Settings.ASK_FOR_VP9.save(true);
        String report = reelSave(app, reelDetails());
        assertTrue(report, report.contains("the website offers VP9 of the video, adding its 2 VP9 and sound track(s) "
            + "beside the app's own"));
        assertTrue(report, report.contains("saving the video from its DASH manifest: video/mp4 " + VP9
            + " 1080x1920 2100kbps 60fps"));

        // A story, with no post to ask about, says why it would have asked.
        report = reelSave(app, PostDetails.of(Long.toString(REEL)).withPostId(null));
        assertTrue(report, report.contains("the manifest of the video is at 30 fps and it has no public post to ask "
            + "the website for VP9"));
        assertTrue(report, report.contains("saving the video from its DASH manifest: video/mp4 " + VP9
            + " 1080x1920 801kbps 30fps"));
    }

    @Test
    public void aSaveWithTheSwitchOnTakesTheWebsitesVp9() throws Exception {
        Website site = new Website();
        site.home.add(homePage(TOKEN));
        site.query.add(answer(reel(WEB)));
        WebManifest.forTests = new WebManifest(site, () -> 1_000L);

        Settings.ASK_FOR_VP9.save(true);
        String report = reelSave(reelDetails());
        assertTrue(report, report.contains("the website offers VP9 of the video, adding its 3 VP9 and sound track(s) "
            + "in place of the app's AV1"));
        assertTrue(report, report.contains("saving the video from its DASH manifest: " + WEB_PAIR));
        assertFalse("an address or the token reached the report: " + report,
            report.contains("cdninstagram.com/") || report.contains(TOKEN) || report.contains("Csrf42"));

        Settings.ASK_FOR_VP9.save(false);
        int asked = site.sent.size();
        report = reelSave(reelDetails());
        assertEquals("the switch off asks nothing", asked, site.sent.size());
        assertTrue(report, report.contains("saving the video from its DASH manifest: video/mp4 " + AV1_SAVED + " 1080x1920"));
    }

    /**
     * A photo or a video whose link has expired is looked up on the website once, and the fresh
     * addresses are its own media's, less any that isn't Meta's (#1239).
     */
    @Test
    public void anExpiredLinkGetsOneFreshLookUp() throws Exception {
        long post = 3451234567890123456L;
        PostDetails details = PostDetails.of(Long.toString(post), "someone", null).withPostId(Long.toString(post));
        JSONObject media = reel(APP).put("pk", Long.toString(post))
                .put("video_versions", new org.json.JSONArray()
                        .put(new JSONObject().put("url", "https://scontent.cdninstagram.com/v/new.mp4").put("width", 720).put("height", 1280))
                        .put(new JSONObject().put("url", "https://example.com/v/other.mp4")))
                .put("image_versions2", new JSONObject().put("candidates", new org.json.JSONArray()
                        .put(new JSONObject().put("url", "https://scontent.cdninstagram.com/v/new.jpg").put("width", 1080).put("height", 1350))));
        int[] asked = new int[1];
        WebManifest.forTests = new WebManifest((url, headers, form) -> {
            asked[0]++;
            return form == null ? homePage("token") : answerOf(media);
        }, () -> 0L);
        WebManifest.Fresh fresh = WebManifest.fresh(details);
        assertEquals(APP, fresh.manifest);
        assertEquals(1, fresh.videos.size());
        assertEquals(720, fresh.videos.get(0).width);
        assertEquals("https://scontent.cdninstagram.com/v/new.jpg", fresh.pictures.get(0).url);
        assertEquals("the home page and the post, once each", 2, asked[0]);
        assertNull("a story has no public post", WebManifest.fresh(PostDetails.of("3451234567890123456", "someone", null)));
        assertEquals(2, asked[0]);
    }

    private static WebManifest.Reply answerOf(JSONObject media) {
        try {
            return answer(media);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void aStoryHasNoPostToAskAbout() throws Exception {
        Website site = new Website();
        WebManifest.forTests = new WebManifest(site, () -> 1_000L);
        Settings.ASK_FOR_VP9.save(true);
        String report = reelSave(PostDetails.of(Long.toString(REEL)).withPostId(null));
        assertEquals(0, site.sent.size());
        assertTrue(report, report.contains("the manifest of the video is AV1 and it has no public post to ask the website "
            + "for VP9"));
        assertTrue(report, report.contains("saving the video from its DASH manifest: video/mp4 " + AV1_SAVED + " 1080x1920"));
    }

    @Test
    public void aWebsiteThatFailsLeavesTheAppsManifest() throws Exception {
        WebManifest.forTests = new WebManifest(new Website(), () -> 1_000L);
        Settings.ASK_FOR_VP9.save(true);
        String report = reelSave(reelDetails());
        assertTrue(report, report.contains("saving the video from its DASH manifest: video/mp4 " + AV1_SAVED + " 1080x1920"));
        assertTrue("a website out of reach isn't a moved id", HookStatus.missing(FamilyNames.VP9_VIDEO).isEmpty());
    }

    /**
     * When Instagram rotates the website's query id, its answer comes back empty or as HTTP 400.
     * Either is a miss in the report, the save keeps the app's own tracks and its toast says so.
     * A post the website only won't show logged out is no miss and no toast.
     */
    @Test
    public void anEmptyAnswerOrAnHttp400IsAMissAndTheAppsTracksAreKept() throws Exception {
        List<DashManifest.Track> app = DashManifest.parse(APP);
        WebManifest.Reply[] answers = {
            new WebManifest.Reply(200, "text/javascript", "", null),
            new WebManifest.Reply(400, "text/html", "", null),
            new WebManifest.Reply(200, "text/javascript", "{\"data\":null,\"errors\":[{\"code\":1675030}]}", null),
        };
        String[] misses = {"an answer to the website's post query (it got an empty answer)",
            "an answer to the website's post query (it got HTTP 400)",
            "an answer to the website's post query (it got an answer with no post in it)"};
        for (int i = 0; i < answers.length; i++) {
            HookStatus.clear();
            Website site = new Website();
            site.home.add(homePage(TOKEN));
            site.query.add(answers[i]);
            assertSame(app, WebManifest.withVp9("the video", app, reelDetails(), new WebManifest(site, () -> 1_000L)));
            assertEquals(Collections.singletonList(misses[i]), HookStatus.missing(FamilyNames.VP9_VIDEO));
            assertTrue(misses[i], WebManifest.takeVp9Failure());
            assertFalse("the word outlived the save that took it", WebManifest.takeVp9Failure());
        }

        HookStatus.clear();
        Website gated = new Website();
        gated.home.add(homePage(TOKEN));
        gated.query.add(new WebManifest.Reply(200, "text/javascript", "{\"data\":{\"xig_polaris_media\":{}}}", null));
        assertSame(app, WebManifest.withVp9("the video", app, reelDetails(), new WebManifest(gated, () -> 1_000L)));
        assertTrue(HookStatus.missing(FamilyNames.VP9_VIDEO).isEmpty());
        assertFalse("a gated post is no failure", WebManifest.takeVp9Failure());

        HookStatus.clear();
        Website site = new Website();
        site.home.add(homePage(TOKEN));
        site.query.add(new WebManifest.Reply(400, "text/html", "", null));
        WebManifest.forTests = new WebManifest(site, () -> 1_000L);
        Settings.ASK_FOR_VP9.save(true);
        ShadowToast.reset();
        String report = reelSave(reelDetails());
        assertTrue(report, report.contains("asking the website for VP9 of the video failed (HTTP 400), so the save "
            + "keeps the app's own tracks"));
        assertTrue(report, report.contains("saving the video from its DASH manifest: video/mp4 " + AV1_SAVED + " 1080x1920"));
        assertTrue("the miss isn't in the report", HookStatus.report().toString().contains("(it got HTTP 400)"));
        HookStatus.clear();
    }

    /**
     * A save the website failed ends with its own toast and then one saying the VP9 request failed
     * and the app's copy was saved. A save the website answered says nothing of it. Android 9
     * writes a save to a file path the test gallery doesn't stand in for, so this runs on 37 only.
     */
    @Test
    @Config(sdk = 37)
    public void aSaveTheWebsiteFailedSaysItKeptTheAppsCopy() throws Exception {
        SaveProgressTest.Gallery gallery = Robolectric.setupContentProvider(SaveProgressTest.Gallery.class,
            MediaStore.AUTHORITY);
        List<DashManifest.Track> app = DashManifest.parse(APP);
        String said = "VP9 request failed. Saved the app's copy.";
        long id = 1;
        for (boolean fails : new boolean[] {true, false}) {
            // Toasts still on screen from before leave no room in Android's queue.
            ShadowLooper.idleMainLooper(10, TimeUnit.SECONDS);
            Shadows.shadowOf(context.getContentResolver()).registerOutputStream(gallery.videoUri(id++),
                new ByteArrayOutputStream());
            Website site = new Website();
            site.home.add(homePage(TOKEN));
            site.query.add(fails ? new WebManifest.Reply(400, "text/html", "", null) : answer(reel(WEB)));
            WebManifest web = new WebManifest(site, () -> 1_000L);
            ShadowToast.reset();
            Thread worker = MediaSave.start(context, true, reelDetails(), (writer, progress) -> {
                WebManifest.withVp9("the video", app, reelDetails(), web);
                try {
                    writer.open("video/mp4").write(new byte[16]);
                    writer.commit();
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
                return Downloader.Result.ok("video/mp4");
            });
            worker.join(20_000);
            assertFalse("the save never finished", worker.isAlive());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertTrue("no word the save went well", ShadowToast.showedToast("Saved to " + L10n.isolate("Movies/Instagram")));
            assertEquals(fails ? "no word the VP9 request failed" : "a save the website answered said it failed",
                fails, ShadowToast.showedToast(said));
        }
        HookStatus.clear();
    }
}
