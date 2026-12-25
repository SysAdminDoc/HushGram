/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.download;

import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.diagnostics.DiagnosticCategory;

/**
 * Instagram's own User-Agent, the one its network stack is given when it starts and sends with its
 * requests, the player's and the picture loader's fetches of Meta's file servers among them. A save
 * sends it too, so its fetch of an address issued to the account goes out under the app's name
 * rather than Android's {@code Dalvik/2.1.0} (piko #2304).
 *
 * <p>It is read from the app as it runs, never made up here. {@link #fromApp} answers null as
 * built, and the patch writes its body at patch time, as a call to the method Instagram keeps the
 * string in. A build where that method can't be found keeps the null, and a save then sends no
 * User-Agent of its own, as saves always did.
 *
 * <p>Holds no Android type, like {@link Downloader}, so the fetch tests run under plain JUnit.
 */
@SuppressWarnings("SameReturnValue")
public final class AppUserAgent {
    private AppUserAgent() {
    }

    /** The source a line about the User-Agent carries in the diagnostic report. */
    private static final String SOURCE = "Downloader";

    /** The longest User-Agent that goes in a header. Instagram's runs about 150 characters. */
    static final int MAX_LENGTH = 512;

    /** Set by a test in place of the app's, or null. */
    static volatile String forTests;

    /** The app's, once it was read and found fit for a header. */
    private static volatile String read;

    /**
     * Instagram's User-Agent as its network stack has it. The patch writes this body; as built it
     * answers null, and so does a build where the patch couldn't place it.
     */
    public static String fromApp() {
        return null;
    }

    /** The User-Agent a save's requests carry, or null for none. Never throws. */
    static String header() {
        String test = forTests;
        if (test != null) return usable(test) ? test : null;
        String known = read;
        if (known != null) return known;
        String agent;
        try {
            agent = fromApp();
        } catch (Throwable failure) {
            // Asked before Instagram has its context, or the written body no longer fits the build.
            Logger.diagnosticDebug(DiagnosticCategory.DOWNLOADS, SOURCE,
                () -> "Instagram's User-Agent could not be read: " + failure.getClass().getSimpleName());
            return null;
        }
        if (!usable(agent)) return null;
        read = agent;
        return agent;
    }

    /**
     * Whether [agent] can go in a header as it is: printable ASCII only, so no line break, and not
     * empty or too long. A phone whose model name is spelled in another script gives a User-Agent
     * Android's HTTP client refuses to send, and then the save sends none rather than a changed one.
     */
    static boolean usable(String agent) {
        if (agent == null || agent.isEmpty() || agent.length() > MAX_LENGTH) return false;
        for (int i = 0; i < agent.length(); i++) {
            char c = agent.charAt(i);
            if (c < 0x20 || c > 0x7E) return false;
        }
        return agent.trim().length() == agent.length();
    }

    /**
     * What the diagnostic report says of [agent]: the app and its version, the part before the
     * device's details, such as {@code Instagram 460.0.0.45.74 Android}.
     */
    static String product(String agent) {
        if (agent == null) return null;
        int details = agent.indexOf(" (");
        return details > 0 ? agent.substring(0, details) : agent;
    }
}
