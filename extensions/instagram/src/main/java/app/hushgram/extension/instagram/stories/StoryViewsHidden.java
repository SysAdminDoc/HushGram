/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import app.hushgram.extension.instagram.download.InstagramMedia;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for Hide my views from (#1217), the list of usernames under View stories anonymously.
 *
 * <p>With View stories anonymously off, the stories of the people on the list still don't put you
 * on their viewer lists: {@link StorySeen} hands each batch of views here before it goes, and their
 * entries come out of it. They're dropped, never kept and sent later. The rest of the batch goes as
 * Instagram built it. With View stories anonymously on, every view is held back anyway.
 *
 * <p>A batch names each story's owner by user ID (its keys are "media_owner_reel"), and the list
 * holds usernames, so each story the viewer binds teaches its owner's ID and username
 * ({@link #bound}). The username is read off the story's Media, which needs Download any story's
 * reads in the build; the settings row shows only then. A story is always bound before its view is
 * gathered, so the owner is known by the time the batch goes. One whose owner wasn't learned in this
 * run, from a batch an earlier run saved, goes out. Nothing is fetched.
 *
 * <p>A failure taking the entries out holds the whole batch back, as View stories anonymously
 * would, rather than send a listed person's view.
 */
public final class StoryViewsHidden {
    /** The owners remembered at most, the least recently bound going first. */
    static final int MAX_OWNERS = 500;

    static final String HOOK = "story views hidden from";

    /** What a dropped entry is counted under in the diagnostics. */
    static final String DROPPED = "views of people on your list";

    private static final Map<String, String> OWNERS = new LinkedHashMap<String, String>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > MAX_OWNERS;
        }
    };

    /** Reads a story's owner. The patch-filled stubs outside tests. */
    interface Reader {
        /** The owner's user ID of [item], a story in the viewer, or null. */
        @Nullable
        String ownerId(Object item);

        /** The owner's username of [item], or null. */
        @Nullable
        String username(Object item);
    }

    static final Reader PATCHED = new Reader() {
        @Override
        public String ownerId(Object item) {
            return StoryMarks.ownerOf(StorySeenButton.storyId(item));
        }

        @Override
        public String username(Object item) {
            Object media = InstagramMedia.storyItemMedia(item);
            Object owner = media == null ? null : InstagramMedia.owner(media);
            return owner == null ? null : InstagramMedia.username(owner);
        }
    };

    private StoryViewsHidden() {
    }

    /** Called as the viewer binds [item]: learns its owner's ID and username while the list has names. Never throws. */
    static void bound(@Nullable Object item) {
        bound(item, StoryViewsHidden::listed, PATCHED);
    }

    static void bound(@Nullable Object item, Supplier<List<String>> listed, Reader reader) {
        try {
            if (item == null || listed.get().isEmpty()) return;
            String owner = reader.ownerId(item);
            String name = reader.username(item);
            if (owner == null || name == null) return;
            String normalized = StoryPriority.normalize(name);
            if (normalized == null) return;
            synchronized (OWNERS) {
                OWNERS.put(owner, normalized);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_SEEN, HOOK, failure);
        }
    }

    /**
     * The batch to send in place of [batch] while views aren't held back: [batch] itself when it holds
     * no story of anyone on the list, a new batch of Instagram's holding the rest when it does, or null
     * when nothing is left or the entries can't be taken out. Throws only what [batches] throws.
     */
    @Nullable
    static Object without(@Nullable Object batch, StorySeen.Batches batches, List<String> listed) {
        if (batch == null || listed.isEmpty()) return batch;
        Map<Object, Object> stories = batches.stories(batch);
        if (stories == null || stories.isEmpty()) return batch;
        Map<Object, Object> kept = new LinkedHashMap<>();
        int dropped = 0;
        for (Map.Entry<Object, Object> entry : stories.entrySet()) {
            String name = nameOf(ownerOfKey(entry.getKey()));
            if (name != null && listed.contains(name)) dropped++;
            else kept.put(entry.getKey(), entry.getValue());
        }
        if (dropped == 0) return batch;
        int gone = dropped;
        Logger.printDebug(() -> "Story views: dropped " + gone + " of people on your list");
        if (kept.isEmpty()) return null;
        Object fresh = batches.empty();
        Map<Object, Object> into = fresh == null ? null : batches.stories(fresh);
        if (into == null) return null;
        into.putAll(kept);
        return fresh;
    }

    /** The usernames on the list, normalized, or none while the settings aren't ready. */
    static List<String> listed() {
        if (!Utils.settingsReady()) return Collections.emptyList();
        return StoryPriority.accounts(Settings.STORY_VIEWS_HIDDEN_FROM.get());
    }

    /** The username learned for [owner], or null. */
    @Nullable
    static String nameOf(@Nullable String owner) {
        if (owner == null) return null;
        synchronized (OWNERS) {
            return OWNERS.get(owner);
        }
    }

    /** The owner's user ID a batch's key is for, the second of its media, owner and reel parts, or null. */
    @Nullable
    static String ownerOfKey(@Nullable Object key) {
        if (StoryMarks.storyOfKey(key) == null) return null;
        String text = (String) key;
        int first = text.indexOf('_');
        return text.substring(first + 1, text.indexOf('_', first + 1));
    }

    static void forgetForTests() {
        synchronized (OWNERS) {
            OWNERS.clear();
        }
    }
}
