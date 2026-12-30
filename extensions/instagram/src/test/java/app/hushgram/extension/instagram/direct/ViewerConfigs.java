/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

/**
 * Stand-ins for a Reels viewer's ClipsViewerConfig, which the patch hands the hooks keyed on a chat's
 * viewer, read through {@link ViewerChat#readConfigsWith} in place of the patch's bridges. Install
 * them in a test's {@code @Before} and reset them in its {@code @After}.
 */
public final class ViewerConfigs {
    /** Stand-ins for Instagram's viewer sources, named as its enum names them. */
    public enum Source { DIRECT, DIRECT_SEARCH, CLIPS_TAB, BLEND }

    /** A chat's id as Instagram's threads carry it. */
    public static final String THREAD = "340282366841710300949128";

    /** A reel tapped in a chat: opened as the chat's, holding the chat. */
    public static final Config CHAT = new Config(Source.DIRECT, THREAD);
    /**
     * A reel tapped in a chat that has a Blend, once Instagram has loaded the Blend: opened as the
     * Blend's, still holding the chat (#804).
     */
    public static final Config CHATS_BLEND = new Config(Source.BLEND, THREAD);
    /** A Blend opened outside a chat, from the inbox: the Blend's, holding no chat. */
    public static final Config BLEND = new Config(Source.BLEND, null);
    /** A viewer opened as a chat's that holds no chat. */
    public static final Config NO_CHAT = new Config(Source.DIRECT, null);
    /**
     * A reel tapped in a chat that has a Blend, whose chat Instagram gave no id yet: opened as the Blend's,
     * holding the chat all the same (#1230).
     */
    public static final Config CHATS_BLEND_WITHOUT_ID = new Config(Source.BLEND, null, false, true);
    /** The Reels tab. */
    public static final Config CLIPS_TAB = new Config(Source.CLIPS_TAB, null);
    /** A reel found by searching a chat, which isn't the chat's viewer. */
    public static final Config SEARCH = new Config(Source.DIRECT_SEARCH, THREAD);

    private ViewerConfigs() {
    }

    /** Has the extension read [Config]s, and nothing else, as viewer configs. */
    public static void install() {
        ViewerChat.readConfigsWith(
            config -> config instanceof Config ? ((Config) config).source : null,
            config -> config instanceof Config && ((Config) config).holdsChat ? config : null);
    }

    /** Puts the patch's bridges back, and forgets every chat viewer's module name (#982). */
    public static void reset() {
        ViewerChat.readConfigsWith(null, null);
        ViewerChat.forgetChatModules();
    }

    /**
     * A viewer config opened from [source], holding the chat with the id [thread], or none, which has
     * disappearing messages on when [disappearing] is (460's isCutoverOrDm field, filled from the chat's
     * disappearing messages mode).
     */
    public static final class Config {
        final Object source;
        /** The chat's id, or null for none. */
        final String thread;
        final boolean disappearing;
        /** Whether it holds a chat's data, which it can without the chat's id. */
        final boolean holdsChat;

        public Config(Object source, String thread) {
            this(source, thread, false);
        }

        public Config(Object source, String thread, boolean disappearing) {
            this(source, thread, disappearing, thread != null);
        }

        Config(Object source, String thread, boolean disappearing, boolean holdsChat) {
            this.source = source;
            this.thread = thread;
            this.disappearing = disappearing;
            this.holdsChat = holdsChat;
        }

        @Override public String toString() {
            return source + (holdsChat ? " holding a chat" : " without a chat") + (holdsChat && thread == null ? " with no id" : "");
        }
    }
}
