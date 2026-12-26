/*
 * Forked from:
 * https://github.com/andrewliang25/morphe-patches/blob/5db2e57e133aede5297c48b419168cf30fd89953/extensions/extension/src/main/java/app/andrewliang/extension/DashManifest.java
 * Copyright 2026 Andrew Liang (GPL-3.0).
 *
 * Modified for Hushfacebook (Facebook), 2026.
 * Modified for HushGram (Instagram), 2026.
 * The ranking of a manifest's pictures, the walk down them when a join fails and the AV1 join retry
 * are Hiiva's, from PR #1058: https://github.com/SysAdminDoc/HushGram/pull/1058
 */
package app.hushgram.extension.instagram.download;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The tracks of a DASH manifest, and the best video track and audio track of them.
 *
 * <p>This class holds no Android type, like {@link RenditionPicker}. So {@code javac} alone can
 * test it against a manifest from a device.
 *
 * <p>Facebook writes each track as one {@code Representation} with one {@code BaseURL}. That is the
 * address of a whole MP4 file that holds only this track. So one plain fetch gets a track, and the
 * video and the audio are two files. A track with no {@code BaseURL} is not used, because one fetch
 * cannot get it.
 *
 * <p>This reads only that one shape. It is not a general XML parser.
 */
final class DashManifest {

    private DashManifest() {}

    /** One track of the manifest. */
    static final class Track {
        final String mime;
        final String codecs;
        final int width;
        final int height;
        final long bandwidth;
        final String url;

        /**
         * The quality Facebook's own menu names this track by, such as 480 for {@code 480p}, or 0
         * when the track carries no label. Facebook encodes several of a video's tracks at one
         * frame size and tells them apart by this: a 720 by 1280 track can be its 480p.
         */
        final int label;

        /**
         * Whether the picture is HDR, or 10-bit, which Meta streams only for HDR: PQ or HLG in the
         * codecs string or the manifest's cicp properties, BT.2020 primaries there, or a 10-bit
         * profile. An app that plays it as SDR gives it a yellow or green cast (#352).
         */
        final boolean hdr;

        /** Frames a second, rounded so 30000/1001 reads as 30, or 0 when the manifest doesn't say. */
        final int frameRate;

        /**
         * Where the track's index is, from its {@code SegmentBase}, so a save asks for the file in
         * the segments Instagram's player asks for, or null to ask for it whole.
         */
        final Downloader.Segments segments;

        Track(String mime, String codecs, int width, int height, long bandwidth, String url) {
            this(mime, codecs, width, height, bandwidth, url, 0);
        }

        Track(String mime, String codecs, int width, int height, long bandwidth, String url, int label) {
            this(mime, codecs, width, height, bandwidth, url, label, hdrCodecs(codecs));
        }

        Track(String mime, String codecs, int width, int height, long bandwidth, String url, int label, boolean hdr) {
            this(mime, codecs, width, height, bandwidth, url, label, hdr, 0);
        }

        Track(String mime, String codecs, int width, int height, long bandwidth, String url, int label, boolean hdr,
                int frameRate) {
            this(mime, codecs, width, height, bandwidth, url, label, hdr, frameRate, null);
        }

        Track(String mime, String codecs, int width, int height, long bandwidth, String url, int label, boolean hdr,
                int frameRate, Downloader.Segments segments) {
            this.mime = mime;
            this.codecs = codecs;
            this.width = width;
            this.height = height;
            this.bandwidth = bandwidth;
            this.url = url;
            this.label = label;
            this.hdr = hdr;
            this.frameRate = frameRate;
            this.segments = segments;
        }

        boolean isVideo() {
            return mime.startsWith("video/");
        }

        boolean isAudio() {
            return mime.startsWith("audio/");
        }

        /** The quality in the same unit as {@code 720p}: the short side, in pixels. */
        int shortSide() {
            return Math.min(width, height);
        }

        /** The quality a setting below the best is held to: the label, else the short side. */
        int quality() {
            return label > 0 ? label : shortSide();
        }

        @Override
        public String toString() {
            return mime + " " + codecs + " " + width + "x" + height + " " + (bandwidth / 1000) + "kbps"
                + (label > 0 ? " " + label + "p" : "") + (hdr ? " HDR" : "")
                + (frameRate > 0 ? " " + frameRate + "fps" : "");
        }
    }

    /**
     * Whether [codecs] names an HDR picture, or a 10-bit one, which Meta encodes only for HDR: PQ
     * or HLG (16 or 18) in the transfer field, AV1's eighth and VP9's seventh, 10 or 12 in the bit
     * depth field, AV1's and VP9's fourth, or H.265's Main 10 profile (2). A file can leave its
     * colour out of its own boxes, so the manifest's word is taken before a byte is fetched.
     */
    static boolean hdrCodecs(String codecs) {
        String[] fields = codecs.split("\\.");
        if (codecs.startsWith("av01")) {
            return (fields.length > 3 && number(fields[3]) > 8) || (fields.length > 7 && pqOrHlg(fields[7]));
        }
        if (codecs.startsWith("vp09")) {
            return (fields.length > 3 && number(fields[3]) > 8) || (fields.length > 6 && pqOrHlg(fields[6]));
        }
        if (codecs.startsWith("hvc1") || codecs.startsWith("hev1")) {
            // The profile may carry a general profile space letter in front, "A2".
            return fields.length > 1 && fields[1].replaceAll("[a-cA-C]", "").equals("2");
        }
        return false;
    }

    private static boolean pqOrHlg(String transfer) {
        return transfer.equals("16") || transfer.equals("18");
    }

    private static final Pattern PROPERTY = Pattern.compile("<(?:Supplemental|Essential)Property\\b([^>]*?)/?>");

    /**
     * Whether [body], the inside of an adaptation set with its representations taken out, or of one
     * representation, carries a cicp property that names HDR: TransferCharacteristics 16 (PQ) or 18
     * (HLG), or ColourPrimaries 9 (BT.2020). Meta writes all three cicp properties on every set,
     * value 1 for its SDR pictures.
     */
    static boolean hdrSignalled(String body) {
        if (body == null) return false;
        Matcher properties = PROPERTY.matcher(body);
        while (properties.find()) {
            String scheme = attribute(properties.group(1), "schemeIdUri");
            String value = attribute(properties.group(1), "value");
            if (scheme == null || value == null) continue;
            value = value.trim();
            if (scheme.endsWith(":cicp:TransferCharacteristics") && pqOrHlg(value)) return true;
            if (scheme.endsWith(":cicp:ColourPrimaries") && value.equals("9")) return true;
        }
        return false;
    }

    private static final Pattern ADAPTATION_SET =
        Pattern.compile("<AdaptationSet\\b([^>]*)>(.*?)</AdaptationSet>", Pattern.DOTALL);

    private static final Pattern REPRESENTATION =
        Pattern.compile("<Representation\\b([^>]*?)(?:/>|>(.*?)</Representation>)", Pattern.DOTALL);

    private static final Pattern ATTRIBUTE = Pattern.compile("([\\w:]+)\\s*=\\s*\"([^\"]*)\"");

    private static final Pattern BASE_URL = Pattern.compile("<BaseURL[^>]*>(.*?)</BaseURL>", Pattern.DOTALL);

    private static final Pattern SEGMENT_BASE = Pattern.compile("<SegmentBase\\b([^>]*)>(.*?)</SegmentBase>", Pattern.DOTALL);

    private static final Pattern INITIALIZATION = Pattern.compile("<Initialization\\b([^>]*?)/?>");

    /**
     * The longest manifest that's kept or read, in characters. The captured one in the tests is
     * 6.7 KB with nine tracks, and a track with Facebook's full signed address runs to about 1.5 KB.
     */
    static final int MAX_CHARS = 128 * 1024;

    /** The most tracks, and track groups, a manifest that's kept or read may list. */
    static final int MAX_REPRESENTATIONS = 64;
    static final int MAX_ADAPTATION_SETS = 16;

    /**
     * Whether [manifest] is small enough to keep and to read. The expressions below scan ahead for
     * each tag they find, so an unbounded manifest could stall a save or hold megabytes for a
     * player long gone. Counting the tags is one pass, and stops at the limit.
     */
    static boolean withinLimits(String manifest) {
        return manifest != null && manifest.length() <= MAX_CHARS
            && atMost(manifest, "<Representation", MAX_REPRESENTATIONS)
            && atMost(manifest, "<AdaptationSet", MAX_ADAPTATION_SETS);
    }

    /** Whether [text] holds [tag] no more than [limit] times. */
    private static boolean atMost(String text, String tag, int limit) {
        int found = 0;
        for (int at = text.indexOf(tag); at >= 0; at = text.indexOf(tag, at + tag.length())) {
            if (++found > limit) return false;
        }
        return true;
    }

    /**
     * Every track with a single file address, or none for a manifest over the limits. Never throws,
     * and never returns {@code null}.
     */
    static List<Track> parse(String manifest) {
        List<Track> tracks = new ArrayList<>();
        if (!withinLimits(manifest)) return tracks;

        try {
            Matcher sets = ADAPTATION_SET.matcher(manifest);
            while (sets.find()) {
                String setAttributes = sets.group(1);
                // A set's own colour properties speak for every track in it (#352).
                boolean setHdr = hdrSignalled(REPRESENTATION.matcher(sets.group(2)).replaceAll(""));
                Matcher representations = REPRESENTATION.matcher(sets.group(2));

                while (representations.find()) {
                    Track track = track(setAttributes, setHdr, representations.group(1), representations.group(2));
                    if (track != null) tracks.add(track);
                }
            }
        } catch (Throwable ignored) {
            // A manifest of an unexpected shape answers with what was read so far.
        }

        return tracks;
    }

    /**
     * The tracks of [manifest] that {@link #parse} leaves out, each as {@link Track#toString} would
     * describe it and why it's left out: no file of its own, as for a track in segments, an address
     * that isn't https, or no type. For the report, so never an address. Empty for a manifest over
     * the limits, which isn't read. Never throws, and never returns {@code null}.
     */
    static List<String> leftOut(String manifest) {
        List<String> left = new ArrayList<>();
        if (!withinLimits(manifest)) return left;

        try {
            Matcher sets = ADAPTATION_SET.matcher(manifest);
            while (sets.find()) {
                String setAttributes = sets.group(1);
                Matcher representations = REPRESENTATION.matcher(sets.group(2));
                while (representations.find()) {
                    String attributes = representations.group(1);
                    String why = whyLeftOut(setAttributes, attributes, representations.group(2));
                    if (why == null) continue;
                    String mime = mimeOf(setAttributes, attributes);
                    Track track = new Track(mime == null ? "no type" : mime.toLowerCase(Locale.US),
                        codecsOf(setAttributes, attributes), number(attribute(attributes, "width")),
                        number(attribute(attributes, "height")), number(attribute(attributes, "bandwidth")), "",
                        qualityLabel(attribute(attributes, "FBQualityLabel")));
                    left.add(track + " (" + why + ")");
                }
            }
        } catch (Throwable ignored) {
            // A manifest of an unexpected shape answers with what was read so far, as parse does.
        }

        return left;
    }

    /** The best supported video track, using the same ranking as retries. */
    static Track bestVideo(List<Track> tracks, boolean allowAv1) {
        return pickVideo(tracks, allowAv1, DownloadQuality.BEST);
    }

    /**
     * A ceiling is held to the manifest's labels, while Best uses actual dimensions.
     * A codec must be supported. Only similarly rated pictures with similar bitrates
     * are ranked by codec efficiency.
     */
    static Track pickVideo(List<Track> tracks, boolean allowAv1, DownloadQuality quality) {
        List<Track> ranked = rankedVideos(tracks, allowAv1, quality, false);
        return ranked.isEmpty() ? null : ranked.get(0);
    }

    /** The candidates in selection order, without repeating a URL on retry. */
    static List<Track> rankedVideos(List<Track> tracks, boolean allowAv1, DownloadQuality quality,
            boolean compatible) {
        DownloadQuality wanted = quality == null ? DownloadQuality.BEST : quality;
        List<Track> ranked = new ArrayList<>();
        for (Track track : tracks) {
            if (track.isVideo() && supportsVideo(track, allowAv1)
                    && (!compatible || isCompatibleVideo(track))) ranked.add(track);
        }
        ranked.sort((a, b) -> {
            int order = comparePicture(a, b, wanted);
            if (order == 0) order = compareBandwidth(a.bandwidth, b.bandwidth, wanted == DownloadQuality.SMALLEST);
            return order != 0 ? order : a.url.compareTo(b.url);
        });
        if (wanted != DownloadQuality.SMALLEST && !compatible) {
            preferEfficientCodecs(ranked, wanted);
        }
        Set<String> seen = new HashSet<>();
        ranked.removeIf(track -> !seen.add(track.url));
        return ranked;
    }

    /**
     * Negative when [a]'s picture is preferred, before comparing bitrates or codecs.
     */
    private static int comparePicture(Track a, Track b, DownloadQuality wanted) {
        int order = wanted.compare(wanted.best() ? a.shortSide() : a.quality(),
                wanted.best() ? b.shortSide() : b.quality());
        if (order != 0) return order;
        if (wanted == DownloadQuality.SMALLEST) return 0;

        order = Integer.compare(b.shortSide(), a.shortSide());
        if (order != 0) return order;
        order = Long.compare((long) b.width * b.height, (long) a.width * a.height);
        if (order != 0) return order;
        order = Integer.compare(b.frameRate, a.frameRate);
        if (order != 0) return order;
        order = Boolean.compare(b.hdr, a.hdr);
        if (order != 0) return order;
        return Integer.compare(b.quality(), a.quality());
    }

    /**
     * For otherwise equal pictures, treat bitrates within 10% of the highest as close.
     * Prefer the more efficient codec within that window, without claiming that a bitrate
     * ratio measures visual quality. Anchor each band to its highest bitrate, not to the
     * pair being compared: a pairwise tolerance would make sorting non-transitive.
     * After a band, apply the same rule to the remaining candidates for retries.
     * Unknown bitrates stay last; Smallest does not use this preference.
     */
    private static void preferEfficientCodecs(List<Track> ranked, DownloadQuality quality) {
        for (int first = 0; first < ranked.size();) {
            Track highest = ranked.get(first);
            if (highest.bandwidth <= 0) {
                first++;
                continue;
            }
            long minimum = highest.bandwidth - highest.bandwidth / 10;
            int end = first + 1;
            while (end < ranked.size()
                    && comparePicture(highest, ranked.get(end), quality) == 0
                    && ranked.get(end).bandwidth >= minimum) {
                end++;
            }
            ranked.subList(first, end).sort((a, b) -> {
                int order = Integer.compare(codecPreference(b), codecPreference(a));
                if (order == 0) order = compareBandwidth(a.bandwidth, b.bandwidth, false);
                return order != 0 ? order : a.url.compareTo(b.url);
            });
            first = end;
        }
    }

    /** A tie-break for close bitrates, not a fixed codec hierarchy for all tracks. */
    private static int codecPreference(Track track) {
        if (track.codecs.startsWith("av01")) return 2;
        if (track.codecs.startsWith("vp09") || track.codecs.startsWith("hvc1")
                || track.codecs.startsWith("hev1")) return 1;
        return 0;
    }

    /** Whether a retry kept an equally ranked picture, irrespective of its URL. */
    static boolean sameVideoQuality(Track a, Track b, DownloadQuality quality) {
        DownloadQuality wanted = quality == null ? DownloadQuality.BEST : quality;
        return comparePicture(a, b, wanted) == 0
                && compareBandwidth(a.bandwidth, b.bandwidth, wanted == DownloadQuality.SMALLEST) == 0
                && (wanted == DownloadQuality.SMALLEST || a.bandwidth <= 0
                    || codecPreference(a) == codecPreference(b));
    }

    /** A missing bitrate is unknown, not a zero-byte track. */
    static int compareBandwidth(long a, long b, boolean smallest) {
        if ((a > 0) != (b > 0)) return a > 0 ? -1 : 1;
        return smallest ? Long.compare(a, b) : Long.compare(b, a);
    }

    /**
     * The sound an ordinary save joins: AAC-LC or HE-AAC that gallery players and chat apps open,
     * without lowering the video's resolution, and another AAC profile only when neither is
     * offered. Stories can list only xHE-AAC ({@code mp4a.40.42}), so discarding it would lose
     * their sound (#14).
     */
    static Track bestAudio(List<Track> tracks) {
        return bestAudio(tracks, false);
    }

    /**
     * As above. With [original], Keep the original sound, the sound with the highest bitrate
     * whatever its AAC profile, as PR #1058 had it: on Instagram that's xHE-AAC, which some players
     * and galleries can't play.
     */
    static Track bestAudio(List<Track> tracks, boolean original) {
        List<Track> ranked = rankedAudio(tracks, false, original);
        return ranked.isEmpty() ? null : ranked.get(0);
    }

    static boolean isXheAac(String codecs) {
        return "mp4a.40.42".equals(codecs);
    }

    /**
     * The sound tracks in the order a save tries them: AAC-LC, then HE-AAC, then any other AAC
     * profile, the higher bitrate first within each. [compatible] leaves out the profiles other
     * apps refuse.
     */
    static List<Track> rankedAudio(List<Track> tracks, boolean compatible) {
        return rankedAudio(tracks, compatible, false);
    }

    /**
     * As above. With [original] and not [compatible], the higher bitrate first whatever the profile,
     * so the xHE-AAC Instagram streams above its AAC-LC leads.
     */
    static List<Track> rankedAudio(List<Track> tracks, boolean compatible, boolean original) {
        boolean byBitrate = original && !compatible;
        List<Track> ranked = new ArrayList<>();
        for (Track track : tracks) {
            if (!track.isAudio() || !track.codecs.startsWith("mp4a")) continue;
            if (!compatible || compatibleAudioRank(track) > 0) ranked.add(track);
        }
        ranked.sort((a, b) -> {
            int order = byBitrate ? 0 : Integer.compare(compatibleAudioRank(b), compatibleAudioRank(a));
            if (order == 0) order = compareBandwidth(a.bandwidth, b.bandwidth, false);
            return order != 0 ? order : a.url.compareTo(b.url);
        });
        Set<String> seen = new HashSet<>();
        ranked.removeIf(track -> !seen.add(track.url));
        return ranked;
    }

    // ---------------------------------------------------------------- files other apps can open

    /**
     * Whether a video track is H.264 ({@code avc1} or {@code avc3}), the one video format every app
     * that takes an MP4 plays. WhatsApp names H.264 with AAC sound as what it sends, and turned
     * down a reel saved as AV1 with xHE-AAC sound that Gallery and VLC played (issue #11).
     */
    static boolean isCompatibleVideo(Track track) {
        return track.isVideo() && (track.codecs.startsWith("avc1") || track.codecs.startsWith("avc3"));
    }

    /**
     * How widely an audio track plays: 2 for AAC-LC ({@code mp4a.40.2}), 1 for HE-AAC and HE-AAC v2
     * ({@code mp4a.40.5}, {@code mp4a.40.29}), which carry an AAC-LC core, and 0 for anything else.
     * xHE-AAC ({@code mp4a.40.42}, USAC) is a different codec under the same {@code mp4a.40} name,
     * and apps that take AAC refuse it.
     */
    static int compatibleAudioRank(Track track) {
        if (!track.isAudio() || !track.codecs.startsWith("mp4a.40.")) return 0;
        int objectType;
        try {
            objectType = Integer.parseInt(track.codecs.substring("mp4a.40.".length()).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
        if (objectType == 2) return 2;
        if (objectType == 5 || objectType == 29) return 1;
        return 0;
    }

    /** The H.264 track that suits [quality] best, by the rules of {@link #pickVideo}, or null. */
    static Track pickCompatibleVideo(List<Track> tracks, DownloadQuality quality) {
        List<Track> h264 = new ArrayList<>();
        for (Track track : tracks) {
            if (isCompatibleVideo(track)) h264.add(track);
        }
        return pickVideo(h264, false, quality);
    }

    /**
     * The AAC-LC track with the highest bitrate, else the HE-AAC track with the highest, else
     * {@code null}. Never xHE-AAC or any other profile.
     */
    static Track bestCompatibleAudio(List<Track> tracks) {
        Track best = null;
        int bestRank = 0;

        for (Track track : tracks) {
            int rank = compatibleAudioRank(track);
            if (rank == 0) continue;
            if (best == null || rank > bestRank || (rank == bestRank && track.bandwidth > best.bandwidth)) {
                best = track;
                bestRank = rank;
            }
        }

        return best;
    }

    /** A video track and the audio track to join it with, or no audio for a video with no sound. */
    static final class Pick {
        final Track video;
        final Track audio;

        Pick(Track video, Track audio) {
            this.video = video;
            this.audio = audio;
        }
    }

    /**
     * The tracks a save of this manifest joins, or {@code null} when it has none to offer.
     *
     * <p>Not [compatible], that's {@link #pickVideo} and {@link #bestAudio}. [compatible] holds
     * both to what other apps open: an H.264 track
     * ({@link #pickCompatibleVideo}) and an AAC-LC or HE-AAC one ({@link #bestCompatibleAudio}).
     * A manifest that has sound but none of it in those profiles has no pick, rather than a silent
     * one: the caller saves the single file instead.
     */
    static Pick pick(List<Track> tracks, boolean allowAv1, DownloadQuality quality, boolean compatible) {
        return pick(tracks, allowAv1, quality, compatible, false);
    }

    /** As above. With [original] and not [compatible], the sound is {@link #bestAudio}'s original one. */
    static Pick pick(List<Track> tracks, boolean allowAv1, DownloadQuality quality, boolean compatible,
            boolean original) {
        if (!compatible) {
            Track video = pickVideo(tracks, allowAv1, quality);
            Track audio = bestAudio(tracks, original);
            // A supported picture beside unsupported sound must not become a silent save.
            if (video == null || (audio == null && hasSound(tracks))) return null;
            return new Pick(video, audio);
        }

        Track video = pickCompatibleVideo(tracks, quality);
        if (video == null) return null;

        Track audio = bestCompatibleAudio(tracks);
        if (audio == null && hasSound(tracks)) return null;
        return new Pick(video, audio);
    }

    /**
     * The VP9 or AV1 picture a save converts to H.264 for other apps (#236), by the rules of
     * {@link #pickVideo} among those [convertible] passes, with the sound
     * {@link #bestCompatibleAudio} gives. Null with no such picture, or with sound but none of it
     * in a profile other apps open.
     */
    static Pick pickToConvert(List<Track> tracks, boolean allowAv1, DownloadQuality quality,
            Predicate<Track> convertible) {
        return pickToConvert(tracks, allowAv1, quality, convertible, false);
    }

    /**
     * As above. With [soundElsewhere], sound none of which is in such a profile (xHE-AAC only) leaves
     * the pick without sound rather than without a pick: the caller takes the sound from elsewhere.
     */
    static Pick pickToConvert(List<Track> tracks, boolean allowAv1, DownloadQuality quality,
            Predicate<Track> convertible, boolean soundElsewhere) {
        List<Track> pictures = new ArrayList<>();
        for (Track track : tracks) {
            if (track.isVideo() && (track.codecs.startsWith("vp09") || track.codecs.startsWith("av01"))
                    && convertible.test(track)) {
                pictures.add(track);
            }
        }
        Track video = pickVideo(pictures, allowAv1, quality);
        if (video == null) return null;
        if (video.hdr) {
            // Converted, HDR only loses its range: a standard range picture that suits as well is
            // the better source (#1093).
            List<Track> standard = new ArrayList<>();
            for (Track track : pictures) if (!track.hdr) standard.add(track);
            Track plain = pickVideo(standard, allowAv1, quality);
            if (plain != null && (quality.best() ? plain.shortSide() >= video.shortSide()
                    : quality.compare(plain.quality(), video.quality()) <= 0)) {
                video = plain;
            }
        }

        Track audio = bestCompatibleAudio(tracks);
        if (audio == null && hasSound(tracks) && !soundElsewhere) return null;
        return new Pick(video, audio);
    }

    /** Whether the manifest lists any sound at all, whatever its codec. */
    static boolean hasSound(List<Track> tracks) {
        for (Track track : tracks) {
            if (track.isAudio()) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- internals

    /**
     * Formats the MP4 join can write. VP9 counts only in an MP4, the container
     * {@link Mp4Join} copies it from.
     */
    private static boolean supportsVideo(Track track, boolean allowAv1) {
        String codecs = track.codecs;
        return codecs.startsWith("avc1") || codecs.startsWith("avc3")
                || codecs.startsWith("hvc1") || codecs.startsWith("hev1")
                || (allowAv1 && codecs.startsWith("av01"))
                || (codecs.startsWith("vp09") && track.mime.equals("video/mp4"));
    }

    private static Track track(String setAttributes, boolean setHdr, String attributes, String body) {
        if (whyLeftOut(setAttributes, attributes, body) != null) return null;

        Matcher base = BASE_URL.matcher(body);
        base.find();
        String url = unescape(base.group(1).trim());
        String mime = mimeOf(setAttributes, attributes);
        String codecs = codecsOf(setAttributes, attributes);
        String rate = attribute(attributes, "frameRate");

        return new Track(
            mime.toLowerCase(Locale.US),
            codecs,
            number(attribute(attributes, "width")),
            number(attribute(attributes, "height")),
            number(attribute(attributes, "bandwidth")),
            url,
            qualityLabel(attribute(attributes, "FBQualityLabel")),
            setHdr || hdrSignalled(body) || hdrCodecs(codecs),
            frameRate(rate == null ? attribute(setAttributes, "frameRate") : rate),
            segments(body)
        );
    }

    /**
     * Why {@link #track} leaves the track [attributes] and [body] describe out, in the report's
     * words, or null when it reads it: one fetch of a {@code BaseURL} of its own must get the whole
     * track, over https, and the track must say what it is.
     */
    private static String whyLeftOut(String setAttributes, String attributes, String body) {
        if (body == null) return "no file of its own";
        Matcher base = BASE_URL.matcher(body);
        if (!base.find()) return "no file of its own";
        if (!unescape(base.group(1).trim()).toLowerCase(Locale.US).startsWith("https://")) {
            return "an address that isn't https";
        }
        return mimeOf(setAttributes, attributes) == null ? "no type" : null;
    }

    /** A track's type, which it gives on itself or on its adaptation set, or null. */
    private static String mimeOf(String setAttributes, String attributes) {
        String mime = attribute(attributes, "mimeType");
        if (mime == null) mime = attribute(setAttributes, "mimeType");
        if (mime == null) {
            String content = attribute(setAttributes, "contentType");
            if (content != null) mime = content + "/mp4";
        }
        return mime;
    }

    /** A track's codecs, on itself or on its adaptation set, in lower case; empty when neither says. */
    private static String codecsOf(String setAttributes, String attributes) {
        String codecs = attribute(attributes, "codecs");
        if (codecs == null) codecs = attribute(setAttributes, "codecs");
        return codecs == null ? "" : codecs.toLowerCase(Locale.US);
    }

    /**
     * The index a track's {@code SegmentBase} names, with its {@code Initialization} range, as
     * Meta writes them: {@code <SegmentBase indexRange="827-1014"><Initialization range="0-826"/>}.
     * Null for a track without one, or with one laid out otherwise.
     */
    private static Downloader.Segments segments(String body) {
        Matcher base = SEGMENT_BASE.matcher(body);
        if (!base.find()) return null;
        Matcher initialization = INITIALIZATION.matcher(base.group(2));
        if (!initialization.find()) return null;
        return Downloader.Segments.of(attribute(initialization.group(1), "range"), attribute(base.group(1), "indexRange"));
    }

    /** A DASH frame rate, {@code 30} or {@code 30000/1001}, rounded to whole frames, or 0 for anything else. */
    static int frameRate(String text) {
        if (text == null) return 0;
        try {
            int slash = text.indexOf('/');
            double value = slash < 0
                ? Double.parseDouble(text.trim())
                : Double.parseDouble(text.substring(0, slash).trim()) / Double.parseDouble(text.substring(slash + 1).trim());
            return value > 0 && value < 1000 ? (int) Math.round(value) : 0;
        } catch (NumberFormatException notARate) {
            return 0;
        }
    }

    /** The number in a label such as {@code 720p}, or 0 for anything else. */
    private static int qualityLabel(String label) {
        if (label == null) return 0;
        String text = label.trim().toLowerCase(Locale.US);
        int digits = text.length() - 1;
        if (digits < 3 || digits > 4 || text.charAt(digits) != 'p') return 0;
        for (int i = 0; i < digits; i++) {
            if (text.charAt(i) < '0' || text.charAt(i) > '9') return 0;
        }
        return number(text.substring(0, digits));
    }

    private static String attribute(String attributes, String name) {
        if (attributes == null) return null;

        Matcher matcher = ATTRIBUTE.matcher(attributes);
        while (matcher.find()) {
            if (matcher.group(1).equals(name)) return unescape(matcher.group(2));
        }
        return null;
    }

    private static int number(String text) {
        if (text == null) return 0;
        try {
            long value = Long.parseLong(text.trim());
            return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) value;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The five entities of XML. {@code &amp;} is the last. Thus {@code &amp;lt;} becomes {@code &lt;}. */
    private static String unescape(String text) {
        return text
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&amp;", "&");
    }
}
