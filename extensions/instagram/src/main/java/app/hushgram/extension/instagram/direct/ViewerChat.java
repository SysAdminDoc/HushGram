/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;

import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Whether a Reels viewer is a chat's, read off its ClipsViewerConfig, for every patch keyed on a
 * chat's viewer (#804).
 *
 * <p>Only a tap on a reel in a chat hands the viewer the chat. Until Instagram has loaded a chat's
 * Blend that tap opens the viewer as the chat's (DIRECT), and once it has, as the Blend's (BLEND),
 * still holding the chat, so where it was opened alone took it for a Blend's. A Blend opened anywhere
 * else holds no chat. The patch writes {@link #viewerSource(Object)} and {@link #chatData(Object)}
 * to read a config.
 */
public final class ViewerChat {
    /** The name of Instagram's viewer source for a reel opened from a chat. */
    static final String CHAT_SOURCE = "DIRECT";

    /**
     * The name of Instagram's viewer source for a Blend. A reel tapped in a chat that has a Blend opens
     * with it once Instagram has loaded the chat's Blend, and as a chat's before that (#804).
     */
    static final String BLEND_SOURCE = "BLEND";

    /** What a failed read in {@link #moduleBuilt(String, Object)} is counted against: the reel filters asking {@link #fromChat(String)}. */
    static final String REEL_FILTERS = "Reel filters";

    /** How many chat viewers' module names are kept at most, past which the oldest goes. */
    static final int MAX_CHAT_MODULES = 32;

    /** How a viewer's config is read, its ClipsViewerSource and its chat's data: the patch's bridges, or a test's. */
    private static volatile Function<Object, Object> sources = ViewerChat::viewerSource;
    private static volatile Function<Object, Object> chats = ViewerChat::chatData;

    /**
     * The module names of the Reels viewers opened from a chat, each the very String its viewer built, while
     * Instagram still holds it. A chat's Blend-opened viewer is named like the Blend's own ("clips_viewer_" and
     * its source), so only the instance tells them apart (#982).
     */
    private static final List<WeakReference<String>> CHAT_MODULES = new ArrayList<>();

    private ViewerChat() {
    }

    /**
     * Injected where a Reels viewer's analytics module keeps the module name it built, with the viewer's
     * ClipsViewerConfig. Every page and insert of that viewer's reels carries this same String, so a viewer
     * opened from a chat has it kept for {@link #fromChat(String)}. Holding a chat's data is enough: Instagram
     * can leave the chat's id out of it, and asking for the id left such a chat's reels to the filters (#1230).
     * Never throws.
     */
    public static void moduleBuilt(@Nullable String module, @Nullable Object config) {
        if (module == null || config == null) return;
        try {
            if (chats.apply(config) == null) return;
            synchronized (CHAT_MODULES) {
                for (Iterator<WeakReference<String>> kept = CHAT_MODULES.iterator(); kept.hasNext(); ) {
                    String held = kept.next().get();
                    if (held == null) kept.remove();
                    else if (held == module) return;
                }
                if (CHAT_MODULES.size() >= MAX_CHAT_MODULES) CHAT_MODULES.remove(0);
                CHAT_MODULES.add(new WeakReference<>(module));
            }
            Logger.printDebug(() -> "Reels viewer from a chat: the reel filters leave its reels alone");
        } catch (Throwable failure) {
            HookStatus.threw(REEL_FILTERS, "chat viewer's module name", failure);
        }
    }

    /**
     * Whether [module], a Reels viewer's module name as its pages and inserts carry it, is the very String a
     * viewer opened from a chat built ({@link #moduleBuilt(String, Object)}). The reel filters leave such a viewer
     * alone, since the reel the user tapped in the chat is on it (#982). Never throws.
     */
    public static boolean fromChat(@Nullable String module) {
        if (module == null) return false;
        synchronized (CHAT_MODULES) {
            for (WeakReference<String> kept : CHAT_MODULES) {
                if (kept.get() == module) return true;
            }
        }
        return false;
    }

    /** Forgets every chat viewer's module name, for tests. */
    static void forgetChatModules() {
        synchronized (CHAT_MODULES) {
            CHAT_MODULES.clear();
        }
    }

    /**
     * Whether [config], a Reels viewer's ClipsViewerConfig, is a chat's: it holds a chat's data and was
     * opened as the chat's or as its Blend's. The chat's id isn't asked for, since Instagram gives the
     * viewer none for a chat it only knows by its newer id, and every switch read those chats' viewers as
     * any other (#1230, #1242). No for a null config and on a failed read, which is counted against
     * [family], the asking switch's. Never throws.
     */
    public static boolean holdsChat(@Nullable Object config, String family) {
        if (config == null) return false;
        try {
            return chats.apply(config) != null && fromChatOrBlend(sources.apply(config));
        } catch (Throwable failure) {
            HookStatus.threw(family, "chat reels viewer", failure);
            return false;
        }
    }

    /**
     * Where the viewer whose ClipsViewerConfig is [config] was opened from, its ClipsViewerSource, or
     * null for a null config and on a failed read, which is counted against [family]. Never throws.
     */
    @Nullable
    public static Object sourceOf(@Nullable Object config, String family) {
        if (config == null) return null;
        try {
            return sources.apply(config);
        } catch (Throwable failure) {
            HookStatus.threw(family, "viewer source", failure);
            return null;
        }
    }

    /**
     * Whether a viewer opened from [source], its ClipsViewerSource, holding the chat with the id
     * [thread] is that chat's: the id is there and the source is a chat's or a Blend's.
     */
    public static boolean isChat(@Nullable Object source, @Nullable String thread) {
        return thread != null && !thread.isEmpty() && fromChatOrBlend(source);
    }

    /** Whether [source], a viewer's ClipsViewerSource, is a chat's or a Blend's. */
    private static boolean fromChatOrBlend(@Nullable Object source) {
        return named(source, CHAT_SOURCE) || named(source, BLEND_SOURCE);
    }

    /** Whether [source], a viewer's ClipsViewerSource, is the one Instagram names [name]. */
    static boolean named(@Nullable Object source, String name) {
        return source instanceof Enum && name.equals(((Enum<?>) source).name());
    }

    /** Stub: the patch writes this, answering the ClipsViewerSource of [config], a viewer's ClipsViewerConfig. */
    @Nullable
    public static Object viewerSource(Object config) {
        return null;
    }

    /** Stub: the patch writes this, answering the chat's data [config], a viewer's ClipsViewerConfig, holds, or null. */
    @Nullable
    public static Object chatData(Object config) {
        return null;
    }

    /** Reads viewer configs with [sources] and [chats] in place of the patch's bridges, for tests; nulls put the bridges back. */
    static void readConfigsWith(@Nullable Function<Object, Object> sources, @Nullable Function<Object, Object> chats) {
        ViewerChat.sources = sources == null ? ViewerChat::viewerSource : sources;
        ViewerChat.chats = chats == null ? ViewerChat::chatData : chats;
    }
}
