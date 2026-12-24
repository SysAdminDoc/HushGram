/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.content.Context;
import android.view.View;

import androidx.annotation.Nullable;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.download.MediaSave;
import app.hushgram.extension.instagram.download.StoryDownload;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Highlight cover and details (#1035): on a highlight, the story Download button's press and hold
 * list gets View the cover, which opens the highlight's cover full screen with a Save button, and
 * greyed lines saying what Instagram sent with the highlight: how many stories it holds, when it was
 * made and when its newest story was posted. The highlight's three-dot menu gets View the cover too
 * ({@link #menuLabel}), so the cover needs no Download button. Everything comes from what the viewer
 * already holds for the reel on screen; nothing is asked of Instagram. A reel that isn't a highlight
 * has no cover, so its list and its menu stay as they were.
 */
public final class StoryHighlight {
    private StoryHighlight() { }

    /** What's counted when a press and hold found a highlight's cover. */
    static final String FOUND = "highlight cover found";

    /** Where {@link #read} gets the highlight from. Tests hand in their own. */
    interface Reads {
        @Nullable Object menuReel(Object menu);

        @Nullable Object response(Object reel);

        @Nullable Object cover(Object response);

        @Nullable Object croppedCover(Object cover);

        @Nullable Object fullCover(Object cover);

        @Nullable String coverUrl(Object size);

        int coverWidth(Object size);

        int coverHeight(Object size);

        @Nullable Integer storyCount(Object response);

        @Nullable Integer madeAt(Object response);

        @Nullable Long newestAt(Object response);
    }

    static final Reads PATCHED = new Reads() {
        @Override public Object menuReel(Object menu) { return StoryHighlightReader.menuReel(menu); }
        @Override public Object response(Object reel) { return StoryHighlightReader.response(reel); }
        @Override public Object cover(Object response) { return StoryHighlightReader.cover(response); }
        @Override public Object croppedCover(Object cover) { return StoryHighlightReader.croppedCover(cover); }
        @Override public Object fullCover(Object cover) { return StoryHighlightReader.fullCover(cover); }
        @Override public String coverUrl(Object size) { return StoryHighlightReader.coverUrl(size); }
        @Override public int coverWidth(Object size) { return StoryHighlightReader.coverWidth(size); }
        @Override public int coverHeight(Object size) { return StoryHighlightReader.coverHeight(size); }
        @Override public Integer storyCount(Object response) { return StoryHighlightReader.storyCount(response); }
        @Override public Integer madeAt(Object response) { return StoryHighlightReader.madeAt(response); }
        @Override public Long newestAt(Object response) { return StoryHighlightReader.newestAt(response); }
    };

    /** What Instagram sent with a highlight. */
    static final class Facts {
        /** The cover's sizes, the whole picture first, then the square the profile shows. Never empty. */
        final List<MediaSave.Rendition> cover;
        /** How many stories it holds, or 0 when Instagram didn't say. */
        final int count;
        /** When it was made and when its newest story was posted, in milliseconds, or 0 when Instagram didn't say. */
        final long made;
        final long newest;

        Facts(List<MediaSave.Rendition> cover, int count, long made, long newest) {
            this.cover = Collections.unmodifiableList(cover);
            this.count = count;
            this.made = made;
            this.newest = newest;
        }
    }

    /** Whether the switch is on and the settings are read. */
    static boolean on() {
        return Utils.settingsReady() && Settings.STORY_HIGHLIGHT_COVER.get();
    }

    /**
     * What Instagram sent with [reel], the viewer's model of the reel on screen, or null when it
     * isn't a highlight, sent no cover with an address, or can't be read. Never throws.
     */
    @Nullable
    static Facts read(@Nullable Object reel, Reads reads) {
        try {
            Object response = reel == null ? null : reads.response(reel);
            Object cover = response == null ? null : reads.cover(response);
            if (cover == null) return null;
            List<MediaSave.Rendition> sizes = new ArrayList<>();
            add(sizes, reads, reads.fullCover(cover));
            add(sizes, reads, reads.croppedCover(cover));
            if (sizes.isEmpty()) return null;
            Integer count = reads.storyCount(response);
            Integer made = reads.madeAt(response);
            Long newest = reads.newestAt(response);
            return new Facts(sizes, count == null ? 0 : Math.max(0, count), millis(made == null ? 0 : made), millis(newest == null ? 0 : newest));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "highlight details", failure);
            return null;
        }
    }

    /** Adds [size] to [sizes] when it has an address not already there. */
    private static void add(List<MediaSave.Rendition> sizes, Reads reads, @Nullable Object size) {
        if (size == null) return;
        String url = reads.coverUrl(size);
        if (url == null || url.isEmpty()) return;
        for (MediaSave.Rendition known : sizes) {
            if (known.url.equals(url)) return;
        }
        sizes.add(new MediaSave.Rendition(url, reads.coverWidth(size), reads.coverHeight(size), 0));
    }

    /** Instagram's time in seconds as milliseconds, kept as it is when it's already in milliseconds, or 0. */
    static long millis(long time) {
        if (time <= 0) return 0;
        return time > 100_000_000_000L ? time : time * 1000;
    }

    /**
     * The rows for [facts]: View the cover, which runs [view], then a greyed line for each thing
     * Instagram said. Dates are written by [dates].
     */
    static List<StoryDownload.Row> rows(Facts facts, Runnable view, DateFormat dates) {
        List<StoryDownload.Row> rows = new ArrayList<>();
        rows.add(new StoryDownload.Row(L10n.t("View the cover"), view));
        if (facts.count > 0) rows.add(new StoryDownload.Row(L10n.f("Stories: %1$d", facts.count), null));
        if (facts.made > 0) rows.add(new StoryDownload.Row(L10n.f("Created: %1$s", dates.format(new Date(facts.made))), null));
        if (facts.newest > 0) {
            rows.add(new StoryDownload.Row(L10n.f("Newest story: %1$s", dates.format(new Date(facts.newest))), null));
        }
        return rows;
    }

    /**
     * The rows a press and hold on [button] adds for [reel] with [media] in front, or none while the
     * switch is off or the reel isn't a highlight. View the cover names a save after [media]'s owner,
     * the highlight's. Never throws.
     */
    static List<StoryDownload.Row> rows(@Nullable Object reel, View button, Object media) {
        try {
            if (!on()) return Collections.emptyList();
            Facts facts = read(reel, PATCHED);
            if (facts == null) return Collections.emptyList();
            HookStatus.counted(FamilyNames.STORY_DOWNLOAD, FOUND);
            Context context = button.getContext();
            Object user = InstagramMedia.owner(media);
            String owner = user == null ? null : InstagramMedia.username(user);
            return rows(facts, () -> StoryDownload.viewCover(context, facts.cover, owner, StoryHighlight::on),
                    DateFormat.getDateInstance(DateFormat.MEDIUM, L10n.locale()));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "highlight details", failure);
            return Collections.emptyList();
        }
    }

    /**
     * The highlight [menu], the class running a story's three-dot menu, opened on, or null while the
     * switch is off or the reel there isn't a highlight. The menu holds the same model of the reel the
     * Download button reads, so the row needs no button (#1035). Never throws.
     */
    @Nullable
    static Facts inMenu(@Nullable Object menu, Reads reads) {
        try {
            if (menu == null || !on()) return null;
            return read(reads.menuReel(menu), reads);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "highlight details", failure);
            return null;
        }
    }

    /** View the cover for the story menu [menu] when it opened on a highlight and the switch is on, else null. */
    @Nullable
    public static String menuLabel(@Nullable Object menu) {
        return inMenu(menu, PATCHED) == null ? null : L10n.t("View the cover");
    }

    /** Whether [label] is View the cover, however the menu styled it. */
    public static boolean isMenuLabel(@Nullable CharSequence label) {
        return label != null && L10n.t("View the cover").contentEquals(label);
    }

    /**
     * A tap on View the cover in the story menu [menu]: opens the highlight's cover full screen, saved
     * under the name of [media]'s owner, the highlight's, and answers whether it did. No for a menu
     * that isn't on a highlight, so Instagram's handler passes over the label. Never throws.
     */
    public static boolean fromMenu(@Nullable Object menu, @Nullable Object media) {
        try {
            Facts facts = inMenu(menu, PATCHED);
            Context context = Utils.getActivity();
            if (facts == null || context == null) return false;
            HookStatus.counted(FamilyNames.STORY_DOWNLOAD, FOUND);
            Object user = media == null ? null : InstagramMedia.owner(media);
            String owner = user == null ? null : InstagramMedia.username(user);
            StoryDownload.viewCover(context, facts.cover, owner, StoryHighlight::on);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_DOWNLOAD, "highlight details", failure);
            return false;
        }
    }
}
