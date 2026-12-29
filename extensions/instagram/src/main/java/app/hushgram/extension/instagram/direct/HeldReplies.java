/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The seen receipts held while Mark a chat seen when you reply was on, each by the account and the chat, with the
 * message it points at and who sent that message: at most {@link #MAX_CHATS} of them, none older than
 * {@link #KEEP_MS}.
 *
 * <p>Instagram queues a chat's receipt once, when the chat first shows a message as unseen. With Keep chats unread
 * here off, the chat is recorded seen on this phone as it opens, so after Instagram restarts it never queues that
 * receipt again, and a reply found nothing held to let go (#1287). So a held receipt a reply may send lives in a
 * preferences file of its own, written only in Instagram's main process, and a reply in that chat sends it, once.
 * The file holds only ids, never reaches the settings export or the diagnostic report, and is read once, the first
 * time a chat is asked about. The chat held longest ago goes first once there are too many.
 */
final class HeldReplies {
    /** The preferences file, in Instagram's own preferences folder. Only this class writes it. */
    static final String FILE = "hushgram_held_replies";

    /** How many chats are kept. The one held longest ago goes first. */
    static final int MAX_CHATS = 200;

    /** How long a held receipt waits for a reply: a week. */
    static final long KEEP_MS = 7L * 24 * 60 * 60 * 1000;

    private final SharedPreferences store;
    /** Each chat's held receipt, the one held longest ago first. */
    private final LinkedHashMap<String, Held> chats = new LinkedHashMap<>();
    private boolean loaded;

    HeldReplies(SharedPreferences store) {
        this.store = store;
    }

    /** Keeps the receipt for [message] from [sender] in [thread] on [account], as the one held last. */
    synchronized void keep(String account, String thread, String message, String sender, long now) {
        load(now);
        String key = ReadHere.key(account, thread);
        chats.remove(key);
        chats.put(key, new Held(now, message, sender));
        SharedPreferences.Editor edit = store.edit().putString(key, now + "\n" + message + "\n" + sender);
        Iterator<String> oldest = chats.keySet().iterator();
        while (chats.size() > MAX_CHATS && oldest.hasNext()) {
            String gone = oldest.next();
            oldest.remove();
            edit.remove(gone);
        }
        edit.apply();
    }

    /** The receipt held for [thread] on [account], or null when there's none or it's past its age. */
    @Nullable
    synchronized Held find(String account, String thread, long now) {
        load(now);
        String key = ReadHere.key(account, thread);
        Held held = chats.get(key);
        if (held == null || now - held.at <= KEEP_MS) return held;
        chats.remove(key);
        store.edit().remove(key).apply();
        return null;
    }

    /** Forgets the receipt held for [thread] on [account], or only the one for [message] when that's given. */
    synchronized void forget(String account, String thread, @Nullable String message) {
        load(Long.MIN_VALUE);
        String key = ReadHere.key(account, thread);
        Held held = chats.get(key);
        if (held == null || (message != null && !message.equals(held.message))) return;
        chats.remove(key);
        store.edit().remove(key).apply();
    }

    /** Forgets every chat, on file too, for tests. */
    synchronized void clear() {
        chats.clear();
        loaded = true;
        store.edit().clear().commit();
    }

    /**
     * Reads the file the first time, in the order the receipts were held. A value that isn't a time, a message and a
     * sender, one past its age at [now] and the ones held longest ago past the limit are removed from it.
     */
    private void load(long now) {
        if (loaded) return;
        chats.clear();
        List<String> dropped = new ArrayList<>();
        List<Map.Entry<String, Held>> read = new ArrayList<>();
        for (Map.Entry<String, ?> entry : store.getAll().entrySet()) {
            Held held = Held.parse(entry.getValue());
            if (held == null || (now != Long.MIN_VALUE && now - held.at > KEEP_MS)) dropped.add(entry.getKey());
            else read.add(new AbstractMap.SimpleImmutableEntry<>(entry.getKey(), held));
        }
        Collections.sort(read, (a, b) -> Long.compare(a.getValue().at, b.getValue().at));
        int surplus = Math.max(0, read.size() - MAX_CHATS);
        for (int index = 0; index < read.size(); index++) {
            Map.Entry<String, Held> entry = read.get(index);
            if (index < surplus) dropped.add(entry.getKey());
            else chats.put(entry.getKey(), entry.getValue());
        }
        if (!dropped.isEmpty()) {
            SharedPreferences.Editor edit = store.edit();
            for (String key : dropped) edit.remove(key);
            edit.apply();
        }
        loaded = true;
    }

    /** One held receipt: when it was held, the message it points at and who sent that message. */
    static final class Held {
        final long at;
        final String message;
        final String sender;

        Held(long at, String message, String sender) {
            this.at = at;
            this.message = message;
            this.sender = sender;
        }

        @Nullable
        static Held parse(Object value) {
            if (!(value instanceof String)) return null;
            String[] parts = ((String) value).split("\n", -1);
            if (parts.length != 3 || parts[1].isEmpty() || parts[2].isEmpty()) return null;
            try {
                return new Held(Long.parseLong(parts[0]), parts[1], parts[2]);
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }
}
