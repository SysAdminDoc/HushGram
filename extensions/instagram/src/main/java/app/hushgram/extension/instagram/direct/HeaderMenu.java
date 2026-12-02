/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.direct;

import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.settings.HushgramPause;

/**
 * The buttons a chat's top bar sends to one three-dot menu (#966).
 *
 * <p>{@link Settings#CHAT_HEADER_MENU} names the buttons picked for the menu, in the order the menu lists them.
 * Instagram's video call, audio call and Blend buttons go off the bar as they're bound ({@link CallButtons#bound}),
 * and HushGram's chat history button and its Seen eye as they're placed ({@link ChatHeaderFit}). They all wait under
 * one More button, and a button left out of the list stays on the bar as before. With nothing picked the bar is as
 * Instagram and HushGram draw it. A call picked from the menu taps Instagram's own button, which stays in the bar
 * hidden, so Ask before a call still asks.
 */
public final class HeaderMenu {
    public static final String VIDEO_CALL = "VIDEO_CALL";
    public static final String AUDIO_CALL = "AUDIO_CALL";
    public static final String BLEND = "BLEND";
    public static final String HISTORY = "HISTORY";
    public static final String SEEN = "SEEN";
    /** Every button the list offers, in the order it shows them before any is picked. */
    public static final List<String> ACTIONS = Collections.unmodifiableList(Arrays.asList(
            VIDEO_CALL, AUDIO_CALL, BLEND, HISTORY, SEEN));
    /** Stands for a button offering both calls in one, such as Instagram's call pill. It goes in with either call. */
    static final String CALLS = "CALLS";
    /** What's counted for each of Instagram's buttons moved into the menu. */
    static final String MOVED = "buttons moved into the chat menu";
    /** How deep inside one of Instagram's buttons the view taking its taps and its glyph are looked for. */
    private static final int DEPTH = 3;

    /** Instagram's buttons in a bar that went into the menu, each with what it does. Main thread only. */
    private static final Map<View, String> IN_MENU = new WeakHashMap<>();

    private HeaderMenu() {
    }

    /** The known buttons in [saved], comma separated, each once, in its order. */
    public static List<String> parse(@Nullable String saved) {
        List<String> actions = new ArrayList<>();
        if (saved == null) return actions;
        for (String part : saved.split(",")) {
            String action = part.trim();
            if (ACTIONS.contains(action) && !actions.contains(action)) actions.add(action);
        }
        return actions;
    }

    /** [actions] as they're saved. */
    public static String join(List<String> actions) {
        return String.join(",", parse(String.join(",", actions)));
    }

    /** The list's rows for [saved]: the buttons picked, in the menu's order, then the rest. */
    public static List<String> rows(@Nullable String saved) {
        List<String> rows = parse(saved);
        for (String action : ACTIONS) {
            if (!rows.contains(action)) rows.add(action);
        }
        return rows;
    }

    /** The buttons in the menu now, in its order: none while HushGram is paused or the settings aren't read yet. */
    static List<String> picked() {
        if (!Utils.settingsReady() || HushgramPause.isPaused()) return Collections.emptyList();
        return parse(Settings.CHAT_HEADER_MENU.get());
    }

    /**
     * What Instagram's header button of [kind] does, as its button enum names it, or null for one that never goes in
     * the menu. A button that offers both calls in one is {@link #CALLS}.
     */
    @Nullable
    static String actionOf(@Nullable String kind) {
        if (kind == null) return null;
        switch (kind) {
            case "VIDEO_CALL":
            case "AI_VIDEO_CALL":
                return VIDEO_CALL;
            case "AUDIO_CALL":
            case "AI_AUDIO_CALL":
                return AUDIO_CALL;
            case "BLEND":
            case "BLEND_ADD":
                return BLEND;
            default:
                return CallButtons.CALL_KINDS.contains(kind) ? CALLS : null;
        }
    }

    /** Where [action] goes in the menu [picked], or -1 when it stays on the bar. */
    static int place(List<String> picked, @Nullable String action) {
        if (action == null) return -1;
        if (!CALLS.equals(action)) return picked.indexOf(action);
        int video = picked.indexOf(VIDEO_CALL);
        int audio = picked.indexOf(AUDIO_CALL);
        if (video < 0) return audio;
        return audio < 0 ? video : Math.min(video, audio);
    }

    /** What the list and the menu call [action]. */
    public static String label(String action) {
        switch (action) {
            case VIDEO_CALL:
                return L10n.t("Video call");
            case AUDIO_CALL:
                return L10n.t("Audio call");
            case BLEND:
                return L10n.t("Blend");
            case HISTORY:
                return L10n.t("Chat history");
            case SEEN:
                return L10n.t("Seen");
            default:
                return L10n.t("Call");
        }
    }

    // ---- Instagram's buttons in the menu ------------------------------------------------------------

    /** Keeps [button] as one of Instagram's that went into the menu, doing [action], and has its bar fitted. */
    static void putInMenu(final View button, String action) {
        IN_MENU.put(button, action);
        ViewParent parent = button.getParent();
        if (parent instanceof LinearLayout) {
            ChatHeaderFit.watch((LinearLayout) parent);
            return;
        }
        // Bound before it went into the bar: fitted once it's there.
        button.post(() -> {
            ViewParent now = button.getParent();
            if (now instanceof LinearLayout && IN_MENU.containsKey(button)) ChatHeaderFit.watch((LinearLayout) now);
        });
    }

    /** Takes [button] out of the menu, back on the bar or hidden by its own switch, and has its bar fitted again. */
    static void takeOut(View button) {
        if (IN_MENU.remove(button) == null) return;
        ViewParent parent = button.getParent();
        if (parent instanceof LinearLayout) ChatHeaderFit.dirty((LinearLayout) parent);
    }

    /** What [button] does in the menu, or null when it isn't one of Instagram's buttons put there. */
    @Nullable
    static String inMenu(View button) {
        return IN_MENU.get(button);
    }

    /** What a tap on [button] reaches: the button when it listens itself, else the first view inside it that does. */
    @Nullable
    static View clickTarget(View button) {
        return button.hasOnClickListeners() ? button : listening(button, 0);
    }

    @Nullable
    private static View listening(View at, int depth) {
        if (!(at instanceof ViewGroup) || depth >= DEPTH) return null;
        ViewGroup group = (ViewGroup) at;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.hasOnClickListeners()) return child;
            View inside = listening(child, depth + 1);
            if (inside != null) return inside;
        }
        return null;
    }

    /** What the menu calls [button]: Instagram's own description of it, else its text, else {@link #label}. */
    static String title(View button, @Nullable View target, String action) {
        CharSequence said = target == null ? null : target.getContentDescription();
        if (empty(said)) said = button.getContentDescription();
        if (empty(said) && button instanceof TextView) said = ((TextView) button).getText();
        return empty(said) ? label(action) : said.toString();
    }

    /** A copy of [button]'s glyph in [color], or null when it shows none that can be copied. */
    @Nullable
    static Drawable glyph(View button, int color) {
        ImageView image = image(button, 0);
        Drawable shown = image == null ? null : image.getDrawable();
        Drawable.ConstantState state = shown == null ? null : shown.getConstantState();
        if (state == null) return null;
        Drawable copy = state.newDrawable(button.getResources()).mutate();
        copy.setTintList(ColorStateList.valueOf(color));
        return copy;
    }

    @Nullable
    private static ImageView image(View at, int depth) {
        if (at instanceof ImageView) return (ImageView) at;
        if (!(at instanceof ViewGroup) || depth >= DEPTH) return null;
        ViewGroup group = (ViewGroup) at;
        for (int i = 0; i < group.getChildCount(); i++) {
            ImageView found = image(group.getChildAt(i), depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    private static boolean empty(@Nullable CharSequence text) {
        return text == null || text.toString().trim().isEmpty();
    }

    /** Forgets every button put in the menu. For tests. */
    static void resetForTests() {
        IN_MENU.clear();
    }
}
