/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import android.view.View;
import android.widget.PopupMenu;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.misc.GlassMenu;
import app.hushgram.extension.instagram.settings.HushgramPreferenceFragment;
import app.hushgram.extension.shared.L10n;

/**
 * Hold Download to pick the quality of one save (#1135). A press and hold on a Download button lists
 * the steps of Download quality that this video really tells apart, and the one tapped saves the
 * video at that quality while the setting stays as it is.
 *
 * <p>The quality is read in several places during a save, some on the tap and some on the save's own
 * thread. So the pick is held for the thread that starts the save ({@link #with}), and
 * {@link MediaSave} hands it to the save's worker when the save is queued, where it's held again for
 * as long as the save runs ({@link #carried}). {@link MediaSave#quality} answers it before the setting.
 */
public final class QualityPick {
    /** The steps offered, in the order the list shows them. Best, even above 1080p follows Best. */
    private static final DownloadQuality[] STEPS = {
        DownloadQuality.BEST, DownloadQuality.P1080, DownloadQuality.P720, DownloadQuality.P480,
        DownloadQuality.P360, DownloadQuality.SMALLEST,
    };

    /** The quality picked for the saves this thread starts or runs, or null for the setting's. */
    private static final ThreadLocal<DownloadQuality> PICKED = new ThreadLocal<>();

    /** Shows a list at an anchor and runs the row tapped. Tests stand in. */
    interface Shows {
        @Nullable
        PopupMenu show(View anchor, List<CharSequence> labels, List<Runnable> runs);
    }

    static Shows shows = (anchor, labels, runs) -> {
        PopupMenu menu = new PopupMenu(anchor.getContext(), anchor);
        for (int i = 0; i < labels.size(); i++) menu.getMenu().add(0, i, i, labels.get(i));
        menu.setOnMenuItemClickListener(item -> {
            runs.get(item.getItemId()).run();
            return true;
        });
        GlassMenu.pop(menu, anchor);
        return menu;
    };

    private QualityPick() {
    }

    /** The quality picked for the save running or starting on this thread, or null when none was. */
    @Nullable
    static DownloadQuality picked() {
        return PICKED.get();
    }

    /**
     * Runs [save] with [quality] standing in for Download quality in every save it starts, and
     * answers what it answers. The thread's own pick comes back after.
     */
    static boolean with(DownloadQuality quality, BooleanSupplier save) {
        DownloadQuality before = PICKED.get();
        PICKED.set(quality);
        try {
            return save.getAsBoolean();
        } finally {
            if (before == null) PICKED.remove();
            else PICKED.set(before);
        }
    }

    /** [work], run with [picked] held on whatever thread runs it, or [work] itself when nothing was picked. */
    static Runnable carried(@Nullable DownloadQuality picked, Runnable work) {
        if (picked == null) return work;
        return () -> with(picked, () -> {
            work.run();
            return true;
        });
    }

    /**
     * The steps of Download quality worth offering for [media]'s video: those that would save it at a
     * quality no step before them does. Empty for a video with only one quality, or a photo.
     * [website] offers Best, even above 1080p after Best on a video whose best is 1080p or more.
     */
    public static List<DownloadQuality> offered(Object media, boolean website) {
        if (media == null) return Collections.emptyList();
        return offered(ReelDownload.renditions(media), InstagramMedia.dashManifest(media), website);
    }

    /**
     * As above, for a video with the single [files] and the DASH [manifest], either of which may be
     * missing. Each step's pick follows {@link DownloadQuality#compare}, the rule a save ranks by.
     */
    static List<DownloadQuality> offered(@Nullable List<MediaSave.Rendition> files, @Nullable String manifest,
            boolean website) {
        Set<Integer> sizes = new TreeSet<>();
        if (files != null) {
            for (MediaSave.Rendition file : files) {
                int quality = RenditionPicker.qualityOf(file);
                if (quality > 0) sizes.add(quality);
            }
        }
        if (manifest != null) {
            for (DashManifest.Track track : DashManifest.parse(manifest)) {
                if (track.isVideo() && track.quality() > 0) sizes.add(track.quality());
            }
        }
        List<DownloadQuality> offered = new ArrayList<>();
        Set<Integer> picks = new HashSet<>();
        for (DownloadQuality step : STEPS) {
            Integer pick = null;
            for (int size : sizes) {
                if (pick == null || step.compare(size, pick) < 0) pick = size;
            }
            if (pick == null) continue;
            if (picks.add(pick)) offered.add(step);
            if (step == DownloadQuality.BEST && website && pick >= 1080) offered.add(DownloadQuality.ABOVE_1080);
        }
        return offered.size() < 2 ? Collections.emptyList() : offered;
    }

    /**
     * Lists [offered] at [anchor]. The step tapped runs [save] at that quality, and [nothing] when the
     * save didn't start. Answers the list, or null when it couldn't show.
     */
    @Nullable
    public static PopupMenu ask(View anchor, List<DownloadQuality> offered, BooleanSupplier save, Runnable nothing) {
        return ask(anchor, offered, save, nothing, null);
    }

    /**
     * As above, with Download cover last when [cover] isn't null, for a reel whose cover saves on its
     * own (#214). Tapped, it runs [cover], and [nothing] when that save didn't start.
     */
    @Nullable
    public static PopupMenu ask(View anchor, List<DownloadQuality> offered, BooleanSupplier save, Runnable nothing,
            @Nullable BooleanSupplier cover) {
        List<CharSequence> labels = new ArrayList<>(offered.size() + 1);
        List<Runnable> runs = new ArrayList<>(offered.size() + 1);
        for (DownloadQuality quality : offered) {
            labels.add(HushgramPreferenceFragment.qualityLabel(quality));
            runs.add(() -> {
                MediaSave.info(() -> "quality picked for one save: " + quality.fileValue);
                if (!with(quality, save)) nothing.run();
            });
        }
        if (cover != null) {
            labels.add(L10n.t(anchor.getContext(), "Download cover"));
            runs.add(() -> {
                MediaSave.info(() -> "cover picked from the list of qualities");
                if (!cover.getAsBoolean()) nothing.run();
            });
        }
        return shows.show(anchor, labels, runs);
    }
}
