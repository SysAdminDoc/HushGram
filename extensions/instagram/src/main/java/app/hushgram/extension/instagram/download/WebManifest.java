/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * The DASH manifest Instagram's website plays a public post or reel from, for Ask for VP9 instead
 * of AV1 (#546). The app's manifest can come as AV1 only even with the device status saying the
 * phone has no AV1 decoder, while the website, which can't count on AV1 in a browser, offers the
 * same video as VP9 at full size. The website also has a 60 fps reel at 60 fps when the app gets it at
 * 30 fps only, as VP9 or AV1. A save whose own manifest would be AV1, or no smoother than
 * {@link #STANDARD_FPS}, asks the website, logged out, the way its post page does: the home page for
 * its LSD token and cookies, then the post's GraphQL query by media id.
 *
 * <p>The query answers only with a browser's fetch headers ({@code Sec-Fetch-Site},
 * {@code -Mode} and {@code -Dest}); without them it hands back an HTML page, whatever the TLS. A
 * token stays good for a while, so it's kept for {@link #SESSION_MS} and a query answered without
 * JSON gets one more try on a fresh one. Stories have no public post, so they never come here.
 *
 * <p>The ids below are copied from the website and Instagram rotates them. A question the
 * website then turns down leaves the save with the app's own tracks, a miss in the report
 * ({@link HookStatus#unanswered}) and a toast after the save's own that says so.
 *
 * <p>Nothing here throws, and nothing it logs holds an address, token or cookie: the report is
 * pasted into public issues.
 */
final class WebManifest {

    static final String HOME = "https://www.instagram.com/";
    static final String GRAPHQL = "https://www.instagram.com/api/graphql";
    static final String QUERY = "PolarisLoggedOutDesktopWWWPostRootContentQuery";
    static final String DOC_ID = "27130156389949648";
    static final String APP_ID = "936619743392459";
    static final String ASBD_ID = "359341";

    /**
     * What Chrome on any Windows PC sends since its user agent reduction, so no machine is named. The
     * website caps a phone browser's manifest at 1080p, while a desktop one also gets the 1440p
     * pictures, a 60 fps one among them when the reel has it (#546).
     */
    static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
        + "Chrome/146.0.0.0 Safari/537.36";

    /** Where the home page keeps the token the query sends back, in its server-side config. */
    static final String LSD_MARKER = "[\"LSD\",[],{\"token\":\"";

    /** The home page runs about 540 KB and a reel's query about 400 KB; more is something else. */
    static final int MAX_BODY = 4 * 1024 * 1024;

    /** The frame rate the app's manifest comes at even for a 60 fps reel, which the website may have smoother (#546). */
    static final int STANDARD_FPS = 30;

    static final long SESSION_MS = 10 * 60 * 1000L;
    static final int CONNECT_TIMEOUT_MS = 10_000;
    static final int READ_TIMEOUT_MS = 15_000;

    /** What the report calls the website's question, when its answer says the ids above moved. */
    static final String WEBSITE_QUERY = "website's post query";

    /**
     * Why the last ask on this thread came back with nothing to use: [how] is fixed text for the
     * report, [answered] when the website did answer, only not the way the ids above used to get.
     */
    private static final class Failure {
        final String how;
        final boolean answered;

        Failure(String how, boolean answered) {
            this.how = how;
            this.answered = answered;
        }
    }

    /** The last ask's failure on this thread, or null when it was answered. */
    private static final ThreadLocal<Failure> LAST = new ThreadLocal<>();

    /** Set on a save's thread once Ask for VP9 instead of AV1's request failed there, until the save takes it. */
    private static final ThreadLocal<Boolean> VP9_FAILED = new ThreadLocal<>();

    /** One request: a GET when [form] is null, else a POST of the form. */
    interface Http {
        Reply exchange(String url, Map<String, String> headers, byte[] form) throws IOException;
    }

    /** An answer's status, content type, body (empty unless 200) and Set-Cookie values. */
    static final class Reply {
        final int status;
        final String type;
        final String body;
        final List<String> cookies;

        Reply(int status, String type, String body, List<String> cookies) {
            this.status = status;
            this.type = type;
            this.body = body == null ? "" : body;
            this.cookies = cookies == null ? Collections.emptyList() : cookies;
        }
    }

    /** The home page's token and cookies, and when they were fetched. */
    private static final class Session {
        final String token;
        final String cookies;
        final String csrf;
        final long at;

        Session(String token, String cookies, String csrf, long at) {
            this.token = token;
            this.cookies = cookies;
            this.csrf = csrf;
            this.at = at;
        }
    }

    private static final WebManifest SHARED = new WebManifest(WebManifest::connect, System::currentTimeMillis);

    /** A website a test answers for, in place of the real one. */
    static volatile WebManifest forTests;

    private final Http http;
    private final LongSupplier clock;
    private final Object lock = new Object();
    private Session session;

    WebManifest(Http http, LongSupplier clock) {
        this.http = http;
        this.clock = clock;
    }

    /**
     * [tracks], the app's manifest of the media [details] names, with the website's VP9 pictures
     * and sound added when the app's best picture is AV1 and it has no VP9, or is no smoother than
     * {@link #STANDARD_FPS}. The pick ranks AV1 over VP9 at one size and frame rate, so the app's AV1
     * pictures go when the website's largest VP9 is at least as large. Answers [tracks] itself when
     * the website isn't asked or has no VP9.
     */
    static List<DashManifest.Track> withVp9(String label, List<DashManifest.Track> tracks, PostDetails details) {
        WebManifest web = forTests;
        return withVp9(label, tracks, details, web != null ? web : SHARED);
    }

    static List<DashManifest.Track> withVp9(String label, List<DashManifest.Track> tracks, PostDetails details,
            WebManifest web) {
        try {
            if (!wanted(tracks)) return tracks;
            long media = ExternalDownload.pk(details == null ? null : details.videoId);
            long post = details == null || !details.hasShortcode() ? 0 : pk(details.shortcode);
            if (media <= 0 || post <= 0) {
                String why = reason(tracks);
                MediaSave.info(() -> "the manifest of " + label + " " + why + " and it has no public post to ask "
                    + "the website for VP9");
                return tracks;
            }
            String manifest = web.manifest(post, media);
            if (manifest == null) {
                failedVp9(label);
                return tracks;
            }
            if (!DashManifest.withinLimits(manifest)) {
                MediaSave.info(() -> "the website's manifest of " + label + " is over the limits a save reads");
                return tracks;
            }
            List<DashManifest.Track> found = new ArrayList<>();
            for (DashManifest.Track track : DashManifest.parse(manifest)) {
                if (MediaUrlPolicy.shapeRefusal(track.url) == null) found.add(track);
            }
            List<DashManifest.Track> merged = merged(tracks, found);
            if (merged == tracks) {
                String also = hasVp9(tracks) ? "" : " either";
                MediaSave.info(() -> "the website has no VP9 of " + label + also + ": " + found);
                return tracks;
            }
            int added = 0;
            boolean av1Left = false;
            boolean av1Before = false;
            for (DashManifest.Track track : merged) {
                if (!tracks.contains(track)) added++;
                av1Left |= track.isVideo() && isAv1(track);
            }
            for (DashManifest.Track track : tracks) av1Before |= track.isVideo() && isAv1(track);
            int count = added;
            String where = av1Left ? " beside the app's larger AV1" : av1Before ? " in place of the app's AV1"
                : " beside the app's own";
            MediaSave.info(() -> "the website offers VP9 of " + label + ", adding its " + count + " VP9 and sound "
                + "track(s)" + where);
            return merged;
        } catch (Throwable t) {
            MediaSave.failure(() -> "asking the website for VP9 of " + label + " failed", t);
            HookStatus.threw(FamilyNames.VP9_VIDEO, "website manifest", t);
            VP9_FAILED.set(Boolean.TRUE);
            return tracks;
        }
    }

    /**
     * The website gave Ask for VP9 instead of AV1 nothing for [label]. When that's because the
     * question failed, rather than a post that has nothing to give, the save's toast says so, and
     * an answer the ids above used to get otherwise is a miss in the report: they moved.
     */
    private static void failedVp9(String label) {
        Failure failure = LAST.get();
        LAST.remove();
        if (failure == null) return;
        if (failure.answered) HookStatus.unanswered(FamilyNames.VP9_VIDEO, WEBSITE_QUERY, failure.how);
        VP9_FAILED.set(Boolean.TRUE);
        MediaSave.info(() -> "asking the website for VP9 of " + label + " failed (" + failure.how
            + "), so the save keeps the app's own tracks");
    }

    /**
     * Whether Ask for VP9 instead of AV1's request failed on this thread since the last call,
     * which forgets it. A save takes it before it starts, and again when it ends for its toast.
     */
    static boolean takeVp9Failure() {
        boolean failed = VP9_FAILED.get() != null;
        VP9_FAILED.remove();
        return failed;
    }

    /** What a save's toast adds when {@link #takeVp9Failure} says the website failed it. */
    static String vp9FailureText(Context application) {
        return L10n.t(application, "VP9 request failed. Saved the app's copy.");
    }

    /** Remembers why the ask now running on this thread came back with nothing. [how] is fixed text. */
    private static void failed(String how, boolean answered) {
        LAST.set(new Failure(how, answered));
    }

    /** The largest short side Instagram's servers put in the manifest they send the app. */
    static final int APP_SHORT_SIDE = 1080;

    /**
     * [tracks], the app's manifest of the media [details] names, with the website's pictures that are
     * larger than any of them, for a save that asks for the best above 1080p too (#1159). Only a
     * manifest that ends at {@link #APP_SHORT_SIDE} asks: a smaller one is all there is. A picture
     * this phone has no decoder for at its size stays out. Answers [tracks] itself when there's
     * nothing larger.
     */
    static List<DashManifest.Track> withLarger(String label, List<DashManifest.Track> tracks, PostDetails details) {
        WebManifest web = forTests;
        return withLarger(label, tracks, details, web != null ? web : SHARED, DashSave::plays);
    }

    static List<DashManifest.Track> withLarger(String label, List<DashManifest.Track> tracks, PostDetails details,
            WebManifest web, Predicate<DashManifest.Track> plays) {
        try {
            int largest = 0;
            for (DashManifest.Track track : tracks) {
                if (track.isVideo()) largest = Math.max(largest, track.shortSide());
            }
            if (largest != APP_SHORT_SIDE) return tracks;
            long media = ExternalDownload.pk(details == null ? null : details.videoId);
            long post = details == null || !details.hasShortcode() ? 0 : pk(details.shortcode);
            if (media <= 0 || post <= 0) {
                MediaSave.info(() -> "the manifest of " + label + " ends at 1080p and it has no public post to ask "
                    + "the website for more");
                return tracks;
            }
            String manifest = web.manifest(post, media);
            if (manifest == null || !DashManifest.withinLimits(manifest)) return tracks;
            List<DashManifest.Track> larger = new ArrayList<>();
            int unplayable = 0;
            for (DashManifest.Track track : DashManifest.parse(manifest)) {
                if (!track.isVideo() || track.shortSide() <= largest || MediaUrlPolicy.shapeRefusal(track.url) != null) {
                    continue;
                }
                if (plays.test(track)) larger.add(track);
                else unplayable++;
            }
            int found = larger.size();
            int left = unplayable;
            MediaSave.info(() -> "the website has " + (found + left) + " picture(s) of " + label + " above 1080p"
                + (left == 0 ? "" : ", " + left + " of them past what this phone decodes"));
            if (larger.isEmpty()) return tracks;
            larger.addAll(tracks);
            return larger;
        } catch (Throwable t) {
            MediaSave.failure(() -> "asking the website for more than 1080p of " + label + " failed", t);
            return tracks;
        }
    }

    /**
     * Whether the website could do better than [tracks]: their best picture is AV1 and none is VP9,
     * or it states a frame rate no higher than {@link #STANDARD_FPS}, which the website may have
     * smoother (#546).
     */
    static boolean wanted(List<DashManifest.Track> tracks) {
        DashManifest.Track best = DashManifest.bestVideo(tracks, true);
        if (best == null) return false;
        if (best.frameRate > 0 && best.frameRate <= STANDARD_FPS) return true;
        return !hasVp9(tracks) && isAv1(best);
    }

    /** Whether any picture among [tracks] is VP9. */
    private static boolean hasVp9(List<DashManifest.Track> tracks) {
        for (DashManifest.Track track : tracks) {
            if (track.isVideo() && isVp9(track)) return true;
        }
        return false;
    }

    /** Why [tracks] would ask the website, for the log: their best picture is AV1, or its frame rate. */
    private static String reason(List<DashManifest.Track> tracks) {
        DashManifest.Track best = DashManifest.bestVideo(tracks, true);
        return best == null || isAv1(best) ? "is AV1" : "is at " + best.frameRate + " fps";
    }

    /**
     * [tracks] with [web]'s VP9 pictures and its sound, less [tracks]' AV1 pictures when the largest
     * VP9 is at least as large as the largest of them; [tracks] itself when [web] has no VP9.
     */
    static List<DashManifest.Track> merged(List<DashManifest.Track> tracks, List<DashManifest.Track> web) {
        int vp9 = 0;
        for (DashManifest.Track track : web) {
            if (track.isVideo() && isVp9(track)) vp9 = Math.max(vp9, track.shortSide());
        }
        if (vp9 == 0) return tracks;
        int av1 = 0;
        for (DashManifest.Track track : tracks) {
            if (track.isVideo() && isAv1(track)) av1 = Math.max(av1, track.shortSide());
        }
        boolean replace = vp9 >= av1;
        List<DashManifest.Track> merged = new ArrayList<>(tracks.size() + web.size());
        for (DashManifest.Track track : tracks) {
            if (!(replace && track.isVideo() && isAv1(track))) merged.add(track);
        }
        for (DashManifest.Track track : web) {
            if (track.isAudio() || (track.isVideo() && isVp9(track))) merged.add(track);
        }
        return merged;
    }

    private static boolean isAv1(DashManifest.Track track) {
        return track.codecs.startsWith("av01");
    }

    private static boolean isVp9(DashManifest.Track track) {
        return track.codecs.startsWith("vp09") && track.mime.equals("video/mp4");
    }

    /**
     * The number a post's shortcode spells in Instagram's base 64, or 0 when [code] isn't one that
     * fits a long. A public post's code is at most 11 characters, the first of them small.
     */
    static long pk(String code) {
        if (code == null || code.isEmpty() || code.length() > 11) return 0;
        long pk = 0;
        for (int i = 0; i < code.length(); i++) {
            int digit = ExternalDownload.ALPHABET.indexOf(code.charAt(i));
            if (digit < 0 || pk > (Long.MAX_VALUE >> 6)) return 0;
            pk = (pk << 6) | digit;
        }
        return pk;
    }

    /**
     * The website's manifest of media [media] in post [post], the same number for a post or reel
     * that isn't a carousel, or null when it has none to give. Never throws.
     */
    String manifest(long post, long media) {
        LAST.remove();
        try {
            JSONObject found = post(post);
            if (found == null) return null;
            String manifest = dash(found, media);
            if (manifest == null) MediaSave.info(() -> "the website's post has no manifest for that video");
            return manifest;
        } catch (Throwable t) {
            MediaSave.failure(() -> "the website's VP9 manifest could not be read", t);
            failed("no answer (" + t.getClass().getSimpleName() + ")", false);
            return null;
        }
    }

    /**
     * What the website shows of post [post] logged out, or null, which the report gets the reason
     * of. A null that's the question failing, not a post that's gated, leaves {@link #LAST} set.
     */
    private JSONObject post(long post) throws IOException {
        Session current = cached();
        boolean fresh = current == null;
        if (fresh) current = open();
        if (current == null) return null;
        JSONObject answer = query(current, post);
        if (answer == null && !fresh) {
            forget(current);
            // The kept token may only have gone stale: the fresh one's answer is the one that counts.
            LAST.remove();
            current = open();
            if (current == null) return null;
            answer = query(current, post);
        }
        if (answer == null) {
            forget(current);
            MediaSave.info(() -> "the website answered the VP9 question with no data");
            return null;
        }
        JSONObject data = answer.optJSONObject("data");
        JSONObject polaris = data == null ? null : data.optJSONObject("xig_polaris_media");
        // Without these two the question itself was turned down, as a query id Instagram retired is.
        if (polaris == null) {
            MediaSave.info(() -> "the website's answer to the VP9 question holds no post");
            failed("an answer with no post in it", true);
            return null;
        }
        JSONObject found = polaris.optJSONObject("if_not_gated_logged_out");
        if (found == null) MediaSave.info(() -> "the website shows nothing of that post logged out");
        return found;
    }

    /** [found]'s own manifest when it's media [media], else its carousel page's that is, or null. */
    static String dash(JSONObject found, long media) {
        JSONObject page = page(found, media);
        return page == null ? null : nonEmpty(page.optString("video_dash_manifest", ""));
    }

    /** [found] when it's media [media], else its carousel page that is, or null. */
    private static JSONObject page(JSONObject found, long media) {
        String wanted = Long.toString(media);
        if (wanted.equals(String.valueOf(found.opt("pk")))) return found;
        JSONArray pages = found.optJSONArray("carousel_media");
        if (pages == null) return null;
        for (int i = 0; i < pages.length(); i++) {
            JSONObject page = pages.optJSONObject(i);
            if (page != null && wanted.equals(String.valueOf(page.opt("pk")))) return page;
        }
        return null;
    }

    /** A media's addresses as the website has them now, in place of the app's expired ones (#1239). */
    static final class Fresh {
        /** The DASH manifest, or null. */
        final String manifest;
        final List<MediaSave.Rendition> videos;
        final List<MediaSave.Rendition> pictures;

        private Fresh(JSONObject media) {
            manifest = nonEmpty(media.isNull("video_dash_manifest") ? "" : media.optString("video_dash_manifest", ""));
            videos = files(media.optJSONArray("video_versions"));
            JSONObject images = media.optJSONObject("image_versions2");
            pictures = files(images == null ? null : images.optJSONArray("candidates"));
        }

        private static List<MediaSave.Rendition> files(JSONArray list) {
            List<MediaSave.Rendition> files = new ArrayList<>();
            for (int i = 0; list != null && i < list.length() && i < 64; i++) {
                JSONObject file = list.optJSONObject(i);
                String url = file == null ? null : file.optString("url", "");
                if (MediaUrlPolicy.shapeRefusal(url) != null) continue;
                files.add(new MediaSave.Rendition(url, file.optInt("width"), file.optInt("height"), 0));
            }
            return files;
        }
    }

    /**
     * The media [details] names as the website has it now, asked once, or null when it has no public
     * post or the website won't show it. Never throws.
     */
    static Fresh fresh(PostDetails details) {
        try {
            long media = ExternalDownload.pk(details == null ? null : details.videoId);
            long post = details == null || !details.hasShortcode() ? 0 : pk(details.shortcode);
            if (media <= 0 || post <= 0) return null;
            WebManifest web = forTests;
            JSONObject found = (web != null ? web : SHARED).post(post);
            JSONObject page = found == null ? null : page(found, media);
            return page == null ? null : new Fresh(page);
        } catch (Throwable t) {
            MediaSave.failure(() -> "the website could not be asked for a fresh link", t);
            return null;
        }
    }

    private static String nonEmpty(String text) {
        return text == null || text.isEmpty() ? null : text;
    }

    private Session cached() {
        synchronized (lock) {
            if (session == null) return null;
            long age = clock.getAsLong() - session.at;
            return age >= 0 && age < SESSION_MS ? session : null;
        }
    }

    private void forget(Session stale) {
        synchronized (lock) {
            if (session == stale) session = null;
        }
    }

    /** A fresh token and cookies from the home page, kept for the next save, or null. */
    private Session open() throws IOException {
        synchronized (lock) {
            Reply home = http.exchange(HOME, pageHeaders(), null);
            if (home.status != HttpURLConnection.HTTP_OK) {
                MediaSave.info(() -> "the website's home page answered " + home.status);
                failed("a home page answering HTTP " + home.status, true);
                return null;
            }
            String token = lsd(home.body);
            if (token == null) {
                MediaSave.info(() -> "the website's home page has no token to ask with");
                failed("a home page with no token", true);
                return null;
            }
            Map<String, String> jar = cookies(home.cookies);
            StringBuilder header = new StringBuilder();
            for (Map.Entry<String, String> cookie : jar.entrySet()) {
                if (header.length() > 0) header.append("; ");
                header.append(cookie.getKey()).append('=').append(cookie.getValue());
            }
            session = new Session(token, header.toString(), jar.get("csrftoken"), clock.getAsLong());
            return session;
        }
    }

    /** The post's query answer as JSON, or null when the website sent anything else. */
    private JSONObject query(Session current, long post) throws IOException {
        Map<String, String> headers = fetchHeaders();
        headers.put("Accept", "*/*");
        headers.put("Content-Type", "application/x-www-form-urlencoded");
        headers.put("Origin", "https://www.instagram.com");
        headers.put("Referer", HOME);
        headers.put("X-IG-App-ID", APP_ID);
        headers.put("X-ASBD-ID", ASBD_ID);
        headers.put("X-IG-WWW-Claim", "0");
        headers.put("X-Requested-With", "XMLHttpRequest");
        headers.put("X-FB-Friendly-Name", QUERY);
        headers.put("X-FB-LSD", current.token);
        if (current.csrf != null) headers.put("X-CSRFToken", current.csrf);
        if (!current.cookies.isEmpty()) headers.put("Cookie", current.cookies);
        Reply reply = http.exchange(GRAPHQL, headers, form(current.token, post));
        if (reply.status != HttpURLConnection.HTTP_OK) {
            MediaSave.info(() -> "the website's query answered " + reply.status);
            failed("HTTP " + reply.status, true);
            return null;
        }
        String body = reply.body.trim();
        if (body.startsWith("for (;;);")) body = body.substring("for (;;);".length());
        if (body.isEmpty()) {
            failed("an empty answer", true);
            return null;
        }
        try {
            if (body.startsWith("{")) return new JSONObject(body);
        } catch (JSONException notJson) {
            // Said below.
        }
        failed("an answer that isn't JSON", true);
        return null;
    }

    static byte[] form(String token, long post) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("lsd", token);
        fields.put("fb_api_caller_class", "RelayModern");
        fields.put("fb_api_req_friendly_name", QUERY);
        fields.put("server_timestamps", "true");
        fields.put("variables", "{\"media_id\":\"" + post + "\"}");
        fields.put("doc_id", DOC_ID);
        StringBuilder form = new StringBuilder();
        try {
            for (Map.Entry<String, String> field : fields.entrySet()) {
                if (form.length() > 0) form.append('&');
                form.append(field.getKey()).append('=').append(URLEncoder.encode(field.getValue(), "UTF-8"));
            }
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible);
        }
        return form.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static Map<String, String> pageHeaders() {
        Map<String, String> headers = fetchHeaders();
        headers.put("Accept", "text/html");
        return headers;
    }

    /** What every request carries: a browser's name, language and fetch headers. */
    private static Map<String, String> fetchHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", USER_AGENT);
        headers.put("Accept-Language", "en-US,en;q=0.9");
        headers.put("Sec-Fetch-Site", "same-origin");
        headers.put("Sec-Fetch-Mode", "cors");
        headers.put("Sec-Fetch-Dest", "empty");
        return headers;
    }

    /** The LSD token in [page], or null when it has none or it isn't a plain token. */
    static String lsd(String page) {
        int start = page.indexOf(LSD_MARKER);
        if (start < 0) return null;
        start += LSD_MARKER.length();
        int end = page.indexOf('"', start);
        if (end <= start || end - start > 256) return null;
        String token = page.substring(start, end);
        return plain(token) ? token : null;
    }

    /**
     * The name and value of each of [setCookies], the last of a name winning, leaving out any that
     * would break a Cookie header.
     */
    static Map<String, String> cookies(List<String> setCookies) {
        Map<String, String> jar = new LinkedHashMap<>();
        for (String line : setCookies) {
            if (line == null) continue;
            int end = line.indexOf(';');
            String pair = (end < 0 ? line : line.substring(0, end)).trim();
            int equals = pair.indexOf('=');
            if (equals <= 0) continue;
            String name = pair.substring(0, equals).trim();
            String value = pair.substring(equals + 1).trim();
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1);
            }
            if (!plain(name) || value.length() > 1024 || !cookieValue(value)) continue;
            jar.put(name, value);
            if (jar.size() >= 32) break;
        }
        return jar;
    }

    /** Whether [text] is letters, digits, {@code -}, {@code _} and {@code .} only, and not empty. */
    private static boolean plain(String text) {
        if (text.isEmpty()) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                || c == '-' || c == '_' || c == '.';
            if (!ok) return false;
        }
        return true;
    }

    /** Whether [value] holds only what a cookie value may: printable ASCII without a space, quote, comma, semicolon or backslash. */
    private static boolean cookieValue(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= ' ' || c >= 0x7f || c == '"' || c == ',' || c == ';' || c == '\\') return false;
        }
        return true;
    }

    /** One request over HttpURLConnection, never following a redirect. */
    private static Reply connect(String url, Map<String, String> headers, byte[] form) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            for (Map.Entry<String, String> header : headers.entrySet()) {
                connection.setRequestProperty(header.getKey(), header.getValue());
            }
            if (form != null) {
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(form.length);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(form);
                }
            }
            int status = connection.getResponseCode();
            List<String> cookies = new ArrayList<>();
            for (Map.Entry<String, List<String>> field : connection.getHeaderFields().entrySet()) {
                if (field.getKey() != null && "Set-Cookie".equalsIgnoreCase(field.getKey()) && field.getValue() != null) {
                    cookies.addAll(field.getValue());
                }
            }
            String body = "";
            if (status == HttpURLConnection.HTTP_OK) {
                try (InputStream in = connection.getInputStream()) {
                    body = read(in);
                }
            }
            return new Reply(status, connection.getContentType(), body, cookies);
        } finally {
            connection.disconnect();
        }
    }

    /** [in] as UTF-8, or an IOException past {@link #MAX_BODY}. */
    static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
        byte[] buffer = new byte[16 * 1024];
        int total = 0;
        for (int n; (n = in.read(buffer)) != -1; ) {
            total += n;
            if (total > MAX_BODY) throw new IOException("the answer is over " + MAX_BODY + " bytes");
            out.write(buffer, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
