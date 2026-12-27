/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.reels;

import android.content.Context;

import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import app.hushgram.extension.instagram.comment.SelectText;
import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Transcript in the reel menu (#993): View transcript in the menu a reel's three dots open lists what
 * that reel's captions say, each line with the time it starts, with Copy all.
 *
 * <p>It reads only the caption file Instagram's player already loaded to show the captions. Instagram
 * hands a reel's player the address of the reel's caption file ({@code video_subtitles_uri}), and the
 * player's loader of a single file (Media3's SingleSampleMediaPeriod) reads the whole file before the
 * first caption shows. The patch hands {@link #loaded} the bytes and the address each time such a load
 * completes, and the last {@link #KEPT} files are kept by address. The row looks the reel up by the
 * address its own Media lists, so a file the player loaded ahead, for the next reel, never shows for
 * the reel the menu belongs to. Nothing is fetched here: with no file loaded for that reel, the row
 * says to turn captions on first.
 *
 * <p>Instagram's player is told the files are SubRip, and WebVTT files read the same way here: a line
 * holding {@code -->} starts a cue at the time before the arrow, and the lines after it, up to a blank
 * one, are what it says. Markup ({@code <i>}, {@code {\an8}}) is left out, and a line said twice in a
 * row, which Instagram's generated captions do as they roll, shows once.
 */
public final class ReelTranscript {
    /** How many caption files are kept, the newest. */
    static final int KEPT = 24;

    /** A caption file past this many bytes isn't kept. */
    static final int MOST_BYTES = 512 * 1024;

    /** What a kept caption file, a transcript shown and a row tapped with no file loaded are counted under. */
    static final String COUNT_KEPT = "caption files kept";
    static final String COUNT_SHOWN = "transcripts shown";
    static final String COUNT_NONE = "transcript asked with no captions loaded";

    /** The caption files the player loaded, by address, the one used last at the end. */
    private static final Map<String, String> FILES = new LinkedHashMap<String, String>(KEPT, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > KEPT;
        }
    };

    private static final Pattern TAG = Pattern.compile("<[^>]*>");
    private static final Pattern OVERRIDE = Pattern.compile("\\{\\\\[^}]*\\}");

    /** One cue of a caption file: when it starts, in milliseconds, and what it says. */
    static final class Cue {
        final long start;
        final String text;

        Cue(long start, String text) {
            this.start = start;
            this.text = text;
        }
    }

    private ReelTranscript() {
    }

    /** Whether Transcript in the reel menu is on. Paused answers no. Never throws. */
    public static boolean inMenu() {
        try {
            return Utils.settingsReady() && Settings.TRANSCRIPT_IN_REEL_MENU.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "transcript switch", failure);
            return false;
        }
    }

    /**
     * Called by the patch when Instagram's player has read a whole caption file: its first [size]
     * bytes of [data], loaded from [address], an android.net.Uri. Keeps the file while the switch is
     * on. Never throws.
     */
    public static void loaded(byte[] data, int size, Object address) {
        try {
            if (data == null || address == null || size <= 0 || size > data.length || size > MOST_BYTES || !inMenu()) return;
            String file = new String(data, 0, size, StandardCharsets.UTF_8);
            if (!file.contains("-->")) return;
            synchronized (FILES) {
                FILES.put(address.toString(), file);
            }
            HookStatus.counted(FamilyNames.REEL_DOWNLOAD, COUNT_KEPT);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "transcript file", failure);
        }
    }

    /** Whether the reel [media] gets View transcript: the switch is on and its Media lists a caption file. Never throws. */
    public static boolean fits(@Nullable Object media) {
        try {
            return media != null && inMenu() && address(media) != null;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "transcript row", failure);
            return false;
        }
    }

    /**
     * Shows the transcript of the reel [media] in a window with Copy all, or says to turn captions on
     * when the player hasn't loaded its caption file. [context] is the menu's. Never throws.
     */
    public static void open(@Nullable Context context, @Nullable Object media) {
        try {
            Context shown = context != null ? context : Utils.getActivity();
            if (shown == null) shown = Utils.getContext();
            String address = media == null ? null : address(media);
            String file = address == null ? null : file(address);
            List<Cue> cues = file == null ? Collections.emptyList() : cues(file);
            if (cues.isEmpty()) {
                HookStatus.counted(FamilyNames.REEL_DOWNLOAD, COUNT_NONE);
                Utils.showToastShort(L10n.t(shown, "Turn on captions first."));
                return;
            }
            HookStatus.counted(FamilyNames.REEL_DOWNLOAD, COUNT_SHOWN);
            SelectText.show(shown, L10n.t(shown, "Transcript"), transcript(cues));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.REEL_DOWNLOAD, "transcript", failure);
        }
    }

    /** The address of the caption file the reel [media] lists, or null when it lists none. */
    @Nullable
    static String address(Object media) {
        String address = InstagramMedia.subtitlesUri(media);
        if (address == null) return null;
        address = address.trim();
        return address.isEmpty() ? null : address;
    }

    /**
     * The caption file loaded from [address], or else from an address on another server with the
     * same file name and path, as one host of Meta's servers hands over to another. Null when none.
     */
    @Nullable
    static String file(String address) {
        synchronized (FILES) {
            String exact = FILES.get(address);
            if (exact != null) return exact;
            String path = filePath(address);
            if (path == null) return null;
            String found = null;
            for (Map.Entry<String, String> kept : FILES.entrySet()) {
                if (path.equals(filePath(kept.getKey()))) found = kept.getValue();
            }
            return found;
        }
    }

    /**
     * The path of [address] without its server and its query, when its last part names a file (holds
     * a dot), else null: an address whose file is told apart only by its query never matches another.
     */
    @Nullable
    static String filePath(String address) {
        int scheme = address.indexOf("://");
        int start = address.indexOf('/', scheme < 0 ? 0 : scheme + 3);
        if (start < 0) return null;
        int end = address.length();
        for (char stop : new char[] {'?', '#'}) {
            int at = address.indexOf(stop, start);
            if (at >= 0 && at < end) end = at;
        }
        String path = address.substring(start, end);
        String name = path.substring(path.lastIndexOf('/') + 1);
        return name.indexOf('.') > 0 ? path : null;
    }

    /** Forgets every kept caption file, for tests. */
    public static void forgetForTests() {
        synchronized (FILES) {
            FILES.clear();
        }
    }

    /** The cues of a SubRip or WebVTT [file], by the time they start, each said once in a row. */
    static List<Cue> cues(String file) {
        String[] lines = file.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        List<Cue> found = new ArrayList<>();
        int at = 0;
        while (at < lines.length) {
            String line = lines[at++];
            int arrow = line.indexOf("-->");
            if (arrow < 0) continue;
            long start = millis(line.substring(0, arrow));
            StringBuilder said = new StringBuilder();
            while (at < lines.length && !lines[at].trim().isEmpty() && !lines[at].contains("-->")) {
                String words = plain(lines[at++]);
                if (words.isEmpty()) continue;
                if (said.length() > 0) said.append(' ');
                said.append(words);
            }
            if (start < 0 || said.length() == 0) continue;
            found.add(new Cue(start, said.toString()));
        }
        found.sort(Comparator.comparingLong(cue -> cue.start));
        List<Cue> once = new ArrayList<>(found.size());
        for (Cue cue : found) {
            if (once.isEmpty() || !once.get(once.size() - 1).text.equals(cue.text)) once.add(cue);
        }
        return once;
    }

    /** [cues] one to a line, each after the time it starts. */
    static String transcript(List<Cue> cues) {
        StringBuilder text = new StringBuilder();
        for (Cue cue : cues) {
            if (text.length() > 0) text.append('\n');
            text.append(clock(cue.start)).append("  ").append(cue.text);
        }
        return text.toString();
    }

    /** [millis] as minutes and seconds, with hours in front past an hour: 0:07, 12:30, 1:02:03. */
    static String clock(long millis) {
        long seconds = millis / 1000;
        long hours = seconds / 3600;
        long minutes = seconds / 60 % 60;
        return hours > 0
                ? String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds % 60)
                : String.format(Locale.ROOT, "%d:%02d", minutes, seconds % 60);
    }

    /**
     * A cue's time, {@code 00:01:02,500} (SubRip) or {@code 01:02.500} (WebVTT), in milliseconds, or
     * -1 when it isn't one.
     */
    static long millis(String time) {
        String[] parts = time.trim().split(":");
        if (parts.length < 2 || parts.length > 3) return -1;
        try {
            long whole = 0;
            for (int i = 0; i < parts.length - 1; i++) whole = whole * 60 + Long.parseLong(parts[i].trim());
            String last = parts[parts.length - 1].trim().replace(',', '.');
            int dot = last.indexOf('.');
            long seconds = Long.parseLong(dot < 0 ? last : last.substring(0, dot));
            long fraction = 0;
            if (dot >= 0) {
                String digits = (last.substring(dot + 1) + "000").substring(0, 3);
                fraction = Long.parseLong(digits);
            }
            return (whole * 60 + seconds) * 1000 + fraction;
        } catch (NumberFormatException notATime) {
            return -1;
        }
    }

    /** One line of a cue without its markup, its entities read, trimmed. */
    static String plain(String line) {
        String text = OVERRIDE.matcher(TAG.matcher(line).replaceAll("")).replaceAll("");
        text = text.replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&lrm;", "").replace("&rlm;", "").replace("&amp;", "&");
        return text.trim();
    }
}
