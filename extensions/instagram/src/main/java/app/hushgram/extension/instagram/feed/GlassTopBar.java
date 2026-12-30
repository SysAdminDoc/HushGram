/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.feed;

import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

import app.hushgram.extension.instagram.misc.BlurCheck;
import app.hushgram.extension.instagram.misc.GlassBlur;
import app.hushgram.extension.instagram.misc.GlassLens;
import app.hushgram.extension.instagram.misc.GlassTabBar;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.IntegerSetting;

/**
 * Helper for the See-through top bar switch (#418): Home's header shows the feed blurred under it,
 * like frosted glass, with a hairline along its bottom.
 *
 * <p>{@link HomeTopBar#slidingViews} hands the header here as Home sets it up. The header gets a
 * background of its own: a render node holding the views its parent draws before it, the feed, blurred
 * and tinted the way the glass tab bar does it, with the tab bar's blur and opacity sliders. Nothing is
 * copied. The node records those views once more, as the glass tab bar does, so the posts move under the
 * bar as they scroll. Below Android 12 there's no blur, so the header gets a firmer plain tint.
 *
 * <p>A background Instagram puts on the header or on a view in it as wide as the header would cover the
 * glass, so each frame takes it off and keeps it. Everything goes back when the switch is off, HushGram
 * is paused or the header leaves the window. It fails open: anything thrown puts Instagram's header back.
 *
 * <p>On Home the feed is also taken behind the status bar and the glass reaches up over it (#462), see
 * {@link GlassReach}. In a chat the messages run on under the header and up behind the status bar the same way
 * (#684), see {@link ChatReach}, and come out from under it through a soft edge ({@link Edge}). While the glass tab bar is on, every header, Home's and a chat's, takes the pill's sheen
 * too, and its rim bend along the bottom edge while the pill's bends (#513).
 *
 * <p>A message box, a chat's message bar or the reply box on a story, takes the same glass as a pill (#391),
 * see {@link #glazeBox}, with the tab bar's sheen while that's on and its rim bent all the way round while the
 * pill's bends.
 */
public final class GlassTopBar {
    static final String HOOK = "top bar glass";
    static final String COUNT_GLAZED = "top bar glazed";
    static final String COUNT_BOXES = "message boxes glazed";
    /** The backdrop is recorded at this fraction of its size and blurred there, like the glass tab bar's. */
    static final int DOWNSAMPLE = 4;
    /** The hairline along the bottom of a dark bar, and of a light one. */
    static final int HAIRLINE_DARK = 0x1fffffff;
    static final int HAIRLINE_LIGHT = 0x1f000000;
    /** The rim round a chat's message bar with Rim around the message bar on, dark bar and light (D#966). */
    static final int BOX_RIM_DARK = 0x80ffffff;
    static final int BOX_RIM_LIGHT = 0x59000000;
    /** How wide that rim is, in dp. */
    static final float BOX_RIM_DP = 1.5f;
    /** How deep under the header a view as wide as it is has its background taken off. */
    private static final int CLEAR_DEPTH = 3;
    /** How far the strip behind the status bar fades out below it, with no edge or hairline, in dp (#450). */
    static final float STRIP_FADE = 24;
    /** How far the glass fades out below a bar with Soft fade on, in dp (#912). */
    static final float SOFT_FADE = 56;
    /** With Soft fade on, Home's glass starts thinning this share of the header's height above its bottom edge (#912). */
    static final float SOFT_FADE_INTO_HEADER = 0.5f;
    /** Where along a soft fade its {@link #softFadeAlphas()} sit, from its top to its bottom (#912). */
    static final float[] SOFT_STOPS = {0f, 0.2f, 0.4f, 0.6f, 0.8f, 1f};

    /** Whether Soft fade is on now (#912): the switch on, with Home's see-through top bar or Glass in chats on. */
    static boolean softFade() {
        return Utils.settingsReady() && Settings.GLASS_SOFT_FADE.isAvailable() && Settings.GLASS_SOFT_FADE.get();
    }

    /**
     * How much of the glass a soft fade keeps at each of {@link #SOFT_STOPS}, 0 to 255: an ease in and out, whole at
     * the top and gone at the bottom, so neither end of the fade reads as a line (#912).
     */
    public static int[] softFadeAlphas() {
        int[] alphas = new int[SOFT_STOPS.length];
        for (int i = 0; i < alphas.length; i++) {
            float t = SOFT_STOPS[i];
            float eased = t * t * (3f - 2f * t);
            alphas[i] = Math.round(255 * (1f - eased));
        }
        return alphas;
    }

    /** A copy of {@link #SOFT_STOPS}, for the frosted edges elsewhere to fade the same way (#912). */
    public static float[] softStops() {
        return SOFT_STOPS.clone();
    }

    /** The mask that thins the glass from whole at [from] to nothing at [to]: straight, or eased with [soft] (#912). */
    public static Shader fadeShader(float from, float to, boolean soft) {
        if (!soft) return new LinearGradient(0, from, 0, to, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP);
        int[] alphas = softFadeAlphas();
        int[] colors = new int[alphas.length];
        for (int i = 0; i < alphas.length; i++) colors[i] = Color.argb(alphas[i], 0, 0, 0);
        return new LinearGradient(0, from, 0, to, colors, SOFT_STOPS, Shader.TileMode.CLAMP);
    }

    /** How far a chat's soft edge over its messages fades out, in pixels at [density]: longer with [soft] (#912). */
    static int edgeFadePx(boolean soft, float density) {
        return Math.round((soft ? SOFT_FADE : STRIP_FADE) * density);
    }

    /**
     * How far Home's glass runs on below a header still showing, and how far its fade reaches up from the bottom of
     * that, in pixels: {@link #STRIP_FADE} for both, or with [soft] {@link #SOFT_FADE} below and the fade starting
     * {@link #SOFT_FADE_INTO_HEADER} of the header's [headerHeight] above its bottom edge, so the glass thins
     * across the header's lower half and on past it with no line where the bar ends (#912).
     */
    static int[] homeFade(boolean soft, int headerHeight, float density) {
        if (!soft) {
            int fade = Math.round(STRIP_FADE * density);
            return new int[] {fade, fade};
        }
        int below = Math.round(SOFT_FADE * density);
        return new int[] {below, below + Math.round(Math.max(0, headerHeight) * SOFT_FADE_INTO_HEADER)};
    }
    /**
     * How much of a header slid up behind the status bar may still show below it and count as slid away, in dp,
     * at least a pixel: Instagram stops the slide with the header's one pixel divider still below the clock (#450).
     */
    static final float SLID_SLACK = 1;
    /** How many parents up from the header the one drawing the feed before it is looked for. */
    static final int HOST_DEPTH = 6;
    /**
     * How many parents up from the view holding a chat's messages, or the inbox's chats, the view beside the header
     * holding it is looked for ({@link #childIn}): the inbox's frame can sit a few views inside its neighbour (#1285).
     */
    static final int HOLD_DEPTH = 16;
    /** How many parents up from a message box the view drawing what's under it is looked for. */
    public static final int BOX_DEPTH = 8;
    /** How deep into the header a view drawing inside it is looked for, before it's taken that one does. */
    private static final int SHOWN_DEPTH = 6;

    /** Headers already given the glass. Weak, so a header Home lets go of goes with it. Main thread. */
    private static final Set<View> GLAZED = Collections.newSetFromMap(new WeakHashMap<>());

    /**
     * The other screens' top bars given the glass by {@link #glazeBar}, each with what keeps it in place while its glass
     * shows (#1285). Weak, so a bar whose screen goes goes with it. Main thread.
     */
    private static final Map<View, Pin> PINS = new WeakHashMap<>();
    /** How many parents apart a view Instagram slides and a glazed bar may be and still be taken as the same bar. */
    static final int PIN_DEPTH = 4;
    /** Counted once per bar the first time Instagram's slide is held back for it (#1285). */
    public static final String COUNT_PINNED = "glass top bars kept in place";

    /**
     * What keeps a glazed bar in place: the switch its glass follows, and the id of the view in its screen that the bar
     * lets go for once that view reaches under it (#1285): a profile's tabs, which Instagram keeps at the top as the
     * profile scrolls and the bar would otherwise cover. 0 for none. Holds no view, so the bar can go.
     */
    private static final class Pin {
        final BooleanSupplier on;
        final int stop;
        boolean told;

        Pin(BooleanSupplier on, int stop) {
            this.on = on;
            this.stop = stop;
        }
    }

    private GlassTopBar() {
    }

    /** Gives each view in [views] the glass while the switch is on. Never throws. */
    static void glaze(List<?> views) {
        glaze(views, GlassTopBar::switchedOn);
    }

    static void glaze(List<?> views, BooleanSupplier on) {
        try {
            if (views == null || !on.getAsBoolean()) return;
            for (Object view : views) {
                if (view instanceof View) attach((View) view, GlassTopBar::switchedOn, FamilyNames.HOME_TOP_BAR, null);
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.HOME_TOP_BAR, HOOK, failure);
        }
    }

    /**
     * Gives a chat's header the same glass while [on] says so (#449), its tint under the chat top bar's
     * own slider too (#688). Never throws. Done once per header: the glass puts itself on and takes itself
     * off by [on], whatever the header does.
     */
    public static void glazeChat(@Nullable View header, BooleanSupplier on) {
        glazeChat(header, 0, 0, 0, on);
    }

    /**
     * {@link #glazeChat(View, BooleanSupplier)}, with the messages running on under the glass and up behind the
     * status bar (#684): the list with the id [list], in the view beside the header with the id [messages]. See
     * {@link ChatReach}. Either id 0 leaves the messages where Instagram has them. The bar with the id [pinned],
     * a pinned message's right below the header, stays out of the glass and shows whole (#900).
     */
    public static void glazeChat(@Nullable View header, int messages, int list, int pinned, BooleanSupplier on) {
        glazeChat(header, messages, list, 0, pinned, on);
    }

    /**
     * {@link #glazeChat(View, int, int, int, BooleanSupplier)}, with [lazyList] the id of the Compose list some chats
     * draw their messages in, taken when the list with the id [list] doesn't show (#1210).
     */
    public static void glazeChat(@Nullable View header, int messages, int list, int lazyList, int pinned,
                                 BooleanSupplier on) {
        try {
            if (header == null || !on.getAsBoolean() || !GLAZED.add(header)) return;
            Glass glass = new Glass(header, on, FamilyNames.GLASS_CHAT, 0, false, Settings.GLASS_CHAT_TOP_BAR_OPACITY, false);
            // Below Android 12 there's no blur, so messages under the header would only be hidden.
            if (messages != 0 && (list != 0 || lazyList != 0) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                glass.chat = new ChatReach(messages, list, lazyList, pinned);
            }
            listen(glass);
            HookStatus.counted(FamilyNames.GLASS_CHAT, COUNT_GLAZED);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_CHAT, HOOK, failure);
        }
    }

    /**
     * Injected in Instagram's helper setting a view's bottom padding, which a chat runs on its messages each time
     * the message bar changes height: [bottom], with the room the glass gives the messages under the bar when
     * [view] is a chat's list it took down (#528). Answers [bottom] itself for any other view. Never throws.
     */
    public static int bottomPadding(@Nullable View view, int bottom) {
        try {
            HookStatus.invoked(FamilyNames.GLASS_CHAT);
            return ChatReach.bottomPadding(view, bottom);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_CHAT, HOOK, failure);
            return bottom;
        }
    }

    /**
     * Injected where a chat reads its message list's bottom padding to work out the next one: [bottom], as
     * Instagram set it, without the room {@link #bottomPadding} adds (#528). Never throws.
     */
    public static int ownBottomPadding(@Nullable View view, int bottom) {
        try {
            HookStatus.invoked(FamilyNames.GLASS_CHAT);
            return ChatReach.ownBottomPadding(view, bottom);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_CHAT, HOOK, failure);
            return bottom;
        }
    }

    /**
     * Injected where the Compose list Instagram 460 draws some chats' messages in reads the padding at the bottom of its
     * content, in dp: [bottom], with the room the glass gives the messages under the message bar while it takes that
     * list down behind the bar (#1283). Never throws.
     */
    public static float composeBottomPadding(float bottom) {
        try {
            HookStatus.invoked(FamilyNames.GLASS_CHAT);
            return ChatReach.composeBottomPadding(bottom);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_CHAT, HOOK, failure);
            return bottom;
        }
    }

    /**
     * Injected right after Instagram's Messages inbox builds the padding for its Compose list of chats, [values] (#1285).
     * Kept, so that padding's top can take the room the glass gives the chats under the inbox's top bar
     * ({@link #composeTopPadding}). Never throws.
     */
    public static void inboxPadding(@Nullable Object values) {
        try {
            HookStatus.invoked(FamilyNames.GLASS_TAB_BAR);
            ChatReach.inboxPadding(values);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK, failure);
        }
    }

    /**
     * Injected where Compose's own padding class answers the top of a padding, [values], in dp: [top], with the room the
     * glass gives the inbox's chats under its top bar when [values] is the inbox list's own, and [top] for every other
     * one (#1285). Read on every measure of every list padded this way, so it does no more than that. Never throws.
     */
    public static float composeTopPadding(@Nullable Object values, float top) {
        try {
            return ChatReach.composeTopPadding(values, top);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK, failure);
            return top;
        }
    }

    /**
     * Gives a message box, [box], the glass as a pill while [on] says so (#391): a chat's message bar or the
     * reply box on a story. The glass records what the view with the id [source] draws before the view holding
     * the box, the messages or the story, and [dark] keeps it dark whatever the theme, as the story viewer is.
     * A box with views in it takes the glass behind them, under the background it had, so an outline it draws
     * stays. A box with none, a picture of the pill, takes the glass over that picture, and the views laid over the
     * whole picture lose their fill while it's on. Never throws. Done once per box.
     */
    public static void glazeBox(@Nullable View box, int source, boolean dark, BooleanSupplier on, String family) {
        glazeBox(box, source, dark, on, family, null);
    }

    /** {@link #glazeBox(View, int, boolean, BooleanSupplier, String)} with the tint under [tintSlider] too (#688). */
    public static void glazeBox(@Nullable View box, int source, boolean dark, BooleanSupplier on, String family,
                                @Nullable IntegerSetting tintSlider) {
        glazeBox(box, source, dark, on, family, tintSlider, 0);
    }

    /**
     * {@link #glazeBox(View, int, boolean, BooleanSupplier, String, IntegerSetting)}, with the pill's ends rounding
     * about the view with the id [corner] beside the box, its first button, when that sits nearer the end than half
     * the box's height (#729). 0 keeps the ends fully round.
     */
    public static void glazeBox(@Nullable View box, int source, boolean dark, BooleanSupplier on, String family,
                                @Nullable IntegerSetting tintSlider, int corner) {
        glazeBox(box, source, dark, on, family, tintSlider, corner, false);
    }

    /**
     * #759: gives [row], the view Instagram draws a chat's message bar pill on when it hides the pill's picture,
     * the glass in place of that fill, as {@link #glazeBox(View, int, boolean, BooleanSupplier, String,
     * IntegerSetting, int)} does a picture. The views laid over the whole row lose their fill while it's on, and
     * the row gets its own back when it comes off. Never throws. Done once per row.
     */
    public static void glazeRow(@Nullable View row, int source, BooleanSupplier on, String family,
                                @Nullable IntegerSetting tintSlider, int corner) {
        glazeBox(row, source, false, on, family, tintSlider, corner, true);
    }

    private static void glazeBox(@Nullable View box, int source, boolean dark, BooleanSupplier on, String family,
                                 @Nullable IntegerSetting tintSlider, int corner, boolean replaces) {
        try {
            if (box == null || source == 0 || !on.getAsBoolean() || under(box, source) == null || !GLAZED.add(box)) return;
            Glass glass = new Glass(box, on, family, source, dark, tintSlider, replaces);
            glass.cornerId = corner;
            listen(glass);
            HookStatus.counted(family, COUNT_BOXES);
        } catch (Throwable failure) {
            HookStatus.threw(family, HOOK, failure);
        }
    }

    /** {@link #glazeBar(View, BooleanSupplier, String, int)} with nothing in the screen the bar lets go for. */
    public static boolean glazeBar(@Nullable View bar, BooleanSupplier on, String family) {
        return glazeBar(bar, on, family, 0);
    }

    /**
     * Gives another screen's top bar, [bar], the glass Home's header has while [on] says so (#1285): Search's bar
     * over Explore, a profile's. Only a bar its screen draws something under first takes it, as Home's header does, so
     * what scrolls up under the bar shows blurred in it ({@link #drawnUnder}). A bar laid out above its list has nothing
     * under it, and its glass would only be a plain tint, so it's left as Instagram draws it. Nothing is padded: the
     * Messages inbox's chats are run on under its bar by {@link #glazeInbox}.
     *
     * <p>Instagram slides Search's bar and your own profile's away as the screen scrolls, and its glass went with it, so
     * the bar is kept in place while its glass shows ({@link #pinned}), with what scrolls under it blurred, until the
     * view with the id [stop] in its screen reaches under it. Answers whether the bar has the glass. Never throws. Done
     * once per bar.
     */
    public static boolean glazeBar(@Nullable View bar, BooleanSupplier on, String family, int stop) {
        try {
            if (bar == null || !on.getAsBoolean()) return false;
            if (GLAZED.contains(bar)) return true;
            if (!drawnUnder(bar)) return false;
            attach(bar, on, family, null);
            PINS.put(bar, new Pin(on, stop));
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(family, HOOK, failure);
            return false;
        }
    }

    /**
     * Injected, through Keep Home's top bar's hook, at the top of the slide step Instagram runs for every bar it slides
     * away as a screen scrolls, with the views it slides: whether one of them is, holds or sits in a bar given the glass
     * by {@link #glazeBar} whose glass shows now, so the step is held at the top and the bar stays where it is, the
     * screen scrolling on under it (#1285). Not once the view the bar lets go for reaches under it. Never throws.
     */
    public static boolean pinned(@Nullable List<?> sliding) {
        try {
            if (sliding == null || sliding.isEmpty() || PINS.isEmpty()) return false;
            for (Map.Entry<View, Pin> entry : PINS.entrySet()) {
                View bar = entry.getKey();
                Pin pin = entry.getValue();
                if (bar == null || pin == null || !slides(sliding, bar) || !holds(bar, pin)) continue;
                if (!pin.told) {
                    pin.told = true;
                    HookStatus.counted(FamilyNames.GLASS_TAB_BAR, COUNT_PINNED);
                    Logger.printDebug(() -> "Top bar glass: kept " + bar.getClass().getSimpleName() + " in place while its glass shows");
                }
                return true;
            }
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.GLASS_TAB_BAR, HOOK + " pin", failure);
            return false;
        }
    }

    /** Whether one of the views in [sliding] is [bar], holds it or sits in it, a few parents apart at most. */
    private static boolean slides(List<?> sliding, View bar) {
        for (Object item : sliding) {
            if (!(item instanceof View)) continue;
            View view = (View) item;
            if (view == bar || within(bar, view) || within(view, bar)) return true;
        }
        return false;
    }

    /** Whether [outer] is one of [view]'s parents, {@link #PIN_DEPTH} up at most. */
    private static boolean within(View view, View outer) {
        ViewParent up = view.getParent();
        for (int depth = 0; up instanceof View && depth < PIN_DEPTH; depth++) {
            if (up == outer) return true;
            up = up.getParent();
        }
        return false;
    }

    /**
     * Whether [bar] stays in place now: its glass on and showing, and the view it lets go for, if its screen shows one,
     * still below where the bar sits unslid.
     */
    private static boolean holds(View bar, Pin pin) {
        if (!pin.on.getAsBoolean() || !showing(bar) || !bar.isAttachedToWindow()) return false;
        if (pin.stop == 0 || !(bar.getParent() instanceof View)) return true;
        View stop = ((View) bar.getParent()).findViewById(pin.stop);
        if (stop == null || !stop.isShown()) return true;
        int[] at = new int[2];
        bar.getLocationInWindow(at);
        float barBottom = at[1] - bar.getTranslationY() + bar.getHeight();
        stop.getLocationInWindow(at);
        return at[1] >= barBottom - SLID_SLACK;
    }

    /** Counted once when the inbox's top bar is left as it was because its list's padding never came through the hook. */
    static final String COUNT_INBOX_NO_HOOK = "inbox top bar left as it was, no padding hook";
    /** Counted for each inbox top bar glazed over chats Instagram already lays out under it (#1285). */
    public static final String COUNT_INBOX_THEIRS = "inbox chats already under the top bar";
    /** Whether that was told yet. Main thread. */
    private static boolean inboxHookTold;

    /**
     * Gives the Messages inbox's top bar, [bar], the glass Home's header has while [on] says so, with the inbox's chats
     * running on up under it (#1285): Instagram 460 lays its Compose list of chats out below the bar, so nothing was
     * under it to blur. The list in the view with the id [holder], in the frame with the id [frame] beside the bar (after
     * it, before it or inside a view next to it), is pulled up to the bar's top, and the bar's height goes to the padding
     * at the top of its content ({@link ChatReach#inbox}), so its first rows still show whole below the bar. Only once
     * the inbox's list has handed its padding over through {@link #inboxPadding}, on Android 12 or newer, where the glass
     * blurs. Where Instagram already lays the chats out up under its bar, the floating bar some accounts get, the bar
     * takes the glass as Search's does and nothing moves. Answers whether the bar has the glass. Never throws. Done once
     * per bar.
     */
    public static boolean glazeInbox(@Nullable View bar, BooleanSupplier on, String family, int frame, int holder) {
        try {
            if (bar == null || !on.getAsBoolean()) return false;
            if (GLAZED.contains(bar)) return true;
            // Some accounts get Instagram's floating inbox bar, its chats already laid out up under it: nothing to move.
            if (drawnUnder(bar)) {
                attach(bar, on, family, null);
                HookStatus.counted(family, COUNT_INBOX_THEIRS);
                Logger.printDebug(() -> "Inbox glass: Instagram's chats already run under the top bar, nothing moved");
                return true;
            }
            if (frame == 0 || holder == 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false;
            if (!ChatReach.inboxAsked) {
                if (!inboxHookTold && bar.getHeight() > 0) {
                    inboxHookTold = true;
                    HookStatus.counted(family, COUNT_INBOX_NO_HOOK);
                    Logger.printDebug(() -> "Inbox glass: the inbox list's padding hasn't come through the hook, its top bar stays as it is");
                }
                return false;
            }
            Glass glass = new Glass(bar, on, family, 0, false, null, false);
            glass.chat = ChatReach.inbox(frame, holder);
            GLAZED.add(bar);
            listen(glass);
            HookStatus.counted(family, COUNT_GLAZED);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(family, HOOK, failure);
            return false;
        }
    }

    /** Forgets that the inbox's missing hook was told, and the inbox list's paddings. For tests. */
    public static void resetInboxForTests() {
        inboxHookTold = false;
        ChatReach.resetInboxForTests();
    }

    /**
     * Whether something shown is drawn before [bar] and under it: a view before the bar's {@link #host} in the host's
     * parent that reaches over the bar's top to bottom, the glass's backdrop (#1285).
     */
    static boolean drawnUnder(View bar) {
        View host = host(bar);
        if (host == null || !(host.getParent() instanceof ViewGroup) || bar.getHeight() <= 0) return false;
        ViewGroup source = (ViewGroup) host.getParent();
        int index = source.indexOfChild(host);
        float top = 0f;
        for (View at = bar; at != source; at = (View) at.getParent()) {
            top += at.getY();
            ViewGroup up = (ViewGroup) at.getParent();
            if (up != source) top -= up.getScrollY();
        }
        float bottom = top + bar.getHeight();
        for (int i = 0; i < index; i++) {
            View sibling = source.getChildAt(i);
            if (sibling.getVisibility() != View.VISIBLE || sibling.getWidth() <= 0 || sibling.getHeight() <= 0) continue;
            if (sibling.getTop() < bottom && sibling.getBottom() > top) return true;
        }
        return false;
    }

    private static void attach(View header, BooleanSupplier on, String family, @Nullable IntegerSetting tintSlider) {
        if (!GLAZED.add(header)) return;
        listen(new Glass(header, on, family, 0, false, tintSlider, false));
        HookStatus.counted(family, COUNT_GLAZED);
    }

    private static void listen(Glass glass) {
        glass.header.addOnAttachStateChangeListener(glass);
        if (glass.header.isAttachedToWindow()) glass.onViewAttachedToWindow(glass.header);
    }

    /** Whether the message box [box] has the glass showing now. */
    public static boolean boxShowing(View box) {
        return box.getBackground() instanceof Frost || box.getForeground() instanceof Frost;
    }

    /** The view holding [box] whose parent has the id [source], at most {@link #BOX_DEPTH} up, or null. */
    @Nullable
    static View under(View box, int source) {
        View at = box;
        for (int depth = 0; depth < BOX_DEPTH; depth++) {
            ViewParent up = at.getParent();
            if (!(up instanceof ViewGroup)) return null;
            if (((ViewGroup) up).getId() == source) return at;
            at = (View) up;
        }
        return null;
    }

    /**
     * Whether [view], beside [box] in one parent or inside a view that is, is laid out over the whole of it, to
     * a pixel.
     */
    static boolean covers(View view, View box) {
        ViewParent parent = box.getParent();
        int left = 0;
        int top = 0;
        View at = view;
        while (at.getParent() != parent) {
            left += at.getLeft();
            top += at.getTop();
            ViewParent up = at.getParent();
            if (!(up instanceof View)) return false;
            at = (View) up;
            left -= at.getScrollX();
            top -= at.getScrollY();
        }
        left += at.getLeft();
        top += at.getTop();
        return view.getWidth() > 0 && left <= box.getLeft() + 1 && top <= box.getTop() + 1
                && left + view.getWidth() >= box.getRight() - 1 && top + view.getHeight() >= box.getBottom() - 1;
    }

    static boolean switchedOn() {
        return Utils.settingsReady() && Settings.SEE_THROUGH_HOME_TOP_BAR.get();
    }

    /** Whether [header] has the glass showing now. */
    public static boolean showing(View header) {
        return header.getBackground() instanceof Frost;
    }

    /**
     * Whether [header]'s glass shows with the list run on under it and its own soft edge over that list, a chat's or the
     * Messages inbox's (#1285), so no frosted band of another switch needs to go under it.
     */
    public static boolean runsOnUnder(View header) {
        Drawable background = header.getBackground();
        return background instanceof Frost && ((Frost) background).glass.banded != null;
    }

    /** How far [header]'s glass reaches above its top edge and below its bottom one, behind the status bar. */
    static int[] reach(View header) {
        Drawable background = header.getBackground();
        if (!(background instanceof Frost)) return new int[] {0, 0};
        Glass glass = ((Frost) background).glass;
        return new int[] {glass.above, glass.below};
    }

    /**
     * Whether [header]'s glass is only the strip behind the status bar: nothing shows in it, or it slid up
     * behind the status bar whole.
     */
    static boolean hollow(View header) {
        Drawable background = header.getBackground();
        return background instanceof Frost && ((Frost) background).glass.hollow;
    }

    /**
     * Whether [header] has views in it and none would draw inside it: all hidden, faded out or moved out
     * of its bounds. A header with no views in it at all isn't counted, that's nothing to go on.
     */
    static boolean showsNothing(View header) {
        return header instanceof ViewGroup && ((ViewGroup) header).getChildCount() > 0
                && !drawsInside((ViewGroup) header, 0f, 0f, header.getWidth(), header.getHeight(), 0);
    }

    private static boolean drawsInside(ViewGroup group, float x, float y, int wide, int tall, int depth) {
        for (int i = 0, n = group.getChildCount(); i < n; i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE || child.getAlpha() <= 0f) continue;
            if (child.getWidth() <= 0 || child.getHeight() <= 0) continue;
            float left = x + child.getX() - group.getScrollX();
            float top = y + child.getY() - group.getScrollY();
            if (left >= wide || top >= tall || left + child.getWidth() <= 0 || top + child.getHeight() <= 0) continue;
            if (!(child instanceof ViewGroup) || ((ViewGroup) child).getChildCount() == 0 || depth >= SHOWN_DEPTH) return true;
            if (drawsInside((ViewGroup) child, left, top, wide, tall, depth + 1)) return true;
        }
        return false;
    }

    /** Each view directly in [header], its class, visibility, alpha, top and height, for the debug log. */
    private static String children(View header) {
        StringBuilder found = new StringBuilder();
        if (!(header instanceof ViewGroup)) return "";
        ViewGroup group = (ViewGroup) header;
        for (int i = 0, n = group.getChildCount(); i < n; i++) {
            View child = group.getChildAt(i);
            found.append(child.getClass().getSimpleName()).append(' ').append(child.getVisibility())
                    .append(' ').append(child.getAlpha()).append(' ').append(child.getY())
                    .append(' ').append(child.getHeight()).append(", ");
        }
        return found.toString();
    }

    /** How round the ends of [box]'s pill are, drawn over the whole box, 0 with no glass on it (#729). */
    static float pillRadius(View box) {
        Drawable frost = box.getForeground() instanceof Frost ? box.getForeground() : box.getBackground();
        return frost instanceof Frost ? ((Frost) frost).glass.pillRadius(new Rect(0, 0, box.getWidth(), box.getHeight())) : 0f;
    }

    /** Whether [header]'s glass has its backdrop recorded. */
    static boolean recorded(View header) {
        Drawable background = header.getBackground();
        return background instanceof Frost && ((Frost) background).glass.recorded;
    }

    /** How many times [view]'s glass recorded its backdrop, a message box's included. */
    static int recordings(View view) {
        Drawable frost = view.getBackground() instanceof Frost ? view.getBackground() : view.getForeground();
        return frost instanceof Frost ? ((Frost) frost).glass.recordings : 0;
    }

    /**
     * Draws what [view]'s glass last recorded under it into [canvas], full size and unblurred, with [view]'s top
     * left at the canvas's, and says whether it had a recording.
     */
    static boolean replayBackdrop(View view, Canvas canvas) {
        Drawable frost = view.getBackground() instanceof Frost ? view.getBackground() : view.getForeground();
        return frost instanceof Frost && ((Frost) frost).glass.replay(canvas);
    }

    /** How many times [header]'s glass recorded a chat's messages into its backdrop (#684). */
    static int messagesRecorded(View header) {
        Drawable background = header.getBackground();
        return background instanceof Frost ? ((Frost) background).glass.messagesRecorded : 0;
    }

    /**
     * Draws [header]'s chat messages into [canvas], at their place in the header's parent, as its glass records
     * them, and says whether it has any (#684).
     */
    static boolean recordMessages(View header, Canvas canvas) {
        Drawable background = header.getBackground();
        if (!(background instanceof Frost)) return false;
        Glass glass = ((Frost) background).glass;
        if (!(glass.banded instanceof ViewGroup)) return false;
        glass.recordMessages(canvas, (ViewGroup) glass.banded);
        return true;
    }

    /** How many times [header]'s glass asked for the tab bar's rim bend along its bottom edge (#513). */
    static int bends(View header) {
        Drawable background = header.getBackground();
        return background instanceof Frost ? ((Frost) background).glass.bends : 0;
    }

    /** Whether [header]'s glass drew the tab bar's sheen the last time it drew (#513). */
    static boolean sheened(View header) {
        Drawable background = header.getBackground();
        return background instanceof Frost && ((Frost) background).sheened;
    }

    /** How far below [header]'s top its sheen runs on over Home's stories row, 0 while it doesn't (#800). */
    static int sheenTo(View header) {
        Drawable background = header.getBackground();
        return background instanceof Frost ? ((Frost) background).glass.sheenTo : 0;
    }

    /**
     * The view directly in [source] that is [view] or holds it, {@link #HOLD_DEPTH} parents up at most, or null when
     * [view] is null or not in [source].
     */
    @Nullable
    static View childIn(ViewGroup source, @Nullable View view) {
        View at = view;
        for (int depth = 0; at != null && depth <= HOLD_DEPTH; depth++) {
            ViewParent up = at.getParent();
            if (up == source) return at;
            if (!(up instanceof View)) return null;
            at = (View) up;
        }
        return null;
    }

    /**
     * A chat's or the inbox's messages to record after the views before the bar: the view [held] in [source] holding
     * them when it comes after [index], the bar's. Null when they sit before the bar, recorded in their place among
     * the views before it ({@link Glass#drawUnder}).
     */
    @Nullable
    static View messagesAfter(ViewGroup source, int index, @Nullable View held) {
        return held instanceof ViewGroup && source.indexOfChild(held) > index ? held : null;
    }

    /** Where [view] sits in [source], one of its parents: across and down, moves and scrolls counted. */
    static float[] offsetIn(View view, View source) {
        float x = 0f;
        float y = 0f;
        for (View at = view; at != source; ) {
            x += at.getX();
            y += at.getY();
            if (!(at.getParent() instanceof View)) break;
            View up = (View) at.getParent();
            if (up != source) {
                x -= up.getScrollX();
                y -= up.getScrollY();
            }
            at = up;
        }
        return new float[] {x, y};
    }

    /**
     * The view under [header]'s parent, [header] or one of the views wrapped round it, whose parent
     * draws the feed before it: the first parent more than twice as tall as [header]. Null when there's
     * none yet.
     */
    @Nullable
    static View host(View header) {
        View at = header;
        int tall = Math.max(1, header.getHeight());
        for (int depth = 0; depth < HOST_DEPTH; depth++) {
            ViewParent up = at.getParent();
            if (!(up instanceof ViewGroup)) return null;
            if (((ViewGroup) up).getHeight() > 2 * tall) return at;
            at = (View) up;
        }
        return null;
    }

    /** Whether [background] fills its view with colour, so the glass under it wouldn't show. */
    static boolean fills(@Nullable Drawable background) {
        if (background == null || background instanceof Frost) return false;
        if (background instanceof ColorDrawable) return Color.alpha(((ColorDrawable) background).getColor()) != 0;
        return background.getOpacity() == PixelFormat.OPAQUE;
    }

    /** How many views the glass looks through in a view behind a chat's messages before leaving it out (#966). */
    static final int BEHIND_SCAN = 64;

    /**
     * Whether [view] or a view in it has a drawable of HushGram's own on it, glass that may record what's under it,
     * looking through at most {@link #BEHIND_SCAN} views and saying yes past that (#966). Glass drawn into the
     * recording of glass it records would draw the two into each other without end.
     */
    static boolean holdsGlass(View view) {
        int[] left = {BEHIND_SCAN};
        return holdsGlass(view, left);
    }

    private static boolean holdsGlass(View view, int[] left) {
        if (--left[0] < 0) return true;
        if (ours(view.getBackground()) || ours(view.getForeground())) return true;
        if (!(view instanceof ViewGroup)) return false;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0, n = group.getChildCount(); i < n; i++) {
            if (holdsGlass(group.getChildAt(i), left)) return true;
        }
        return false;
    }

    private static boolean ours(@Nullable Drawable drawable) {
        return drawable != null && drawable.getClass().getName().startsWith(OUR_PACKAGES);
    }

    /** Where HushGram's own classes live. */
    private static final String OUR_PACKAGES = "app.hushgram.";

    /** The colour the glass is tinted from: Instagram's own fill when it had a solid one, else the theme's. */
    static int base(@Nullable Drawable original, Iterable<Drawable> cleared, boolean night) {
        int found = solid(original);
        for (Drawable background : cleared) {
            if (found != 0) break;
            found = solid(background);
        }
        if (found != 0) return found;
        return night ? Color.BLACK : Color.WHITE;
    }

    private static int solid(@Nullable Drawable background) {
        if (!(background instanceof ColorDrawable)) return 0;
        int colour = ((ColorDrawable) background).getColor();
        return Color.alpha(colour) == 255 ? colour : 0;
    }

    /** How far apart a fill's red, green and blue can be for it to count as one of Instagram's greys. */
    static final int GREY_SPREAD = 0x10;

    /**
     * The colour a message box's glass is tinted from (#683). A chat theme colours Instagram's message bar pill,
     * and the glass takes that colour: from [fill], the pill the glass covers or takes the place of, or else from a
     * fill taken off a view over it. A see-through one counts as it shows over the theme's white or black. A grey
     * fill, Instagram's own pill with no theme, and none at all leave the glass white, or black at [night], as it
     * always was. A box kept [dark] stays black whatever it's given.
     */
    static int boxBase(@Nullable Drawable fill, Iterable<Drawable> cleared, boolean dark, boolean night) {
        int plain = dark || night ? Color.BLACK : Color.WHITE;
        if (dark) return plain;
        int found = themed(fill);
        for (Drawable background : cleared) {
            if (found != 0) break;
            found = themed(background);
        }
        if (found == 0) return plain;
        float share = Color.alpha(found) / 255f;
        return Color.rgb(
                Math.round(Color.red(plain) + (Color.red(found) - Color.red(plain)) * share),
                Math.round(Color.green(plain) + (Color.green(found) - Color.green(plain)) * share),
                Math.round(Color.blue(plain) + (Color.blue(found) - Color.blue(plain)) * share));
    }

    /** [fill]'s one colour when it's a colour, not a grey or see-through, or 0. */
    private static int themed(@Nullable Drawable fill) {
        int colour;
        if (fill instanceof ColorDrawable) {
            colour = ((ColorDrawable) fill).getColor();
        } else if (fill instanceof GradientDrawable) {
            ColorStateList colours = ((GradientDrawable) fill).getColor();
            if (colours == null) return 0;
            colour = colours.getDefaultColor();
        } else {
            return 0;
        }
        if (Color.alpha(colour) == 0) return 0;
        int most = Math.max(Color.red(colour), Math.max(Color.green(colour), Color.blue(colour)));
        int least = Math.min(Color.red(colour), Math.min(Color.green(colour), Color.blue(colour)));
        return most - least <= GREY_SPREAD ? 0 : colour;
    }

    /** One header's glass: puts it on before each frame, records what's under it, takes it off again. */
    private static final class Glass implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        final View header;
        final Frost frost;
        /** Whether the glass is wanted now, and the family the report counts it under. */
        private final BooleanSupplier enabled;
        private final String family;
        /** A slider of this glass's own over its tint, in percent, or null for the tab bar's alone (#688). */
        @Nullable private final IntegerSetting tintSlider;
        @Nullable private ViewTreeObserver observer;
        /** Instagram's latest background on the header, put back when the glass comes off. */
        @Nullable private Drawable original;
        /** The views in the header whose fill was taken off, with that fill. */
        private final Map<View, Drawable> cleared = new HashMap<>();
        private final Set<View> leftOut = new HashSet<>();
        private final GlassTabBar.BlurTries tries = new GlassTabBar.BlurTries();
        private boolean on;
        private boolean broken;
        int base = Color.BLACK;
        /** Takes Home's feed behind the status bar (#462). Null for a chat's header. */
        @Nullable private final GlassReach reach;
        /** Runs a chat's messages on under its header and behind the status bar (#684). Null elsewhere. */
        @Nullable ChatReach chat;
        /** Whether the last frame wasn't drawn because a reach had just moved something (#757, #1106). */
        private boolean heldBack;
        /** The view holding a chat's messages while they run on under the glass, with its soft edge on it. */
        @Nullable View banded;
        @Nullable private Edge edge;
        private final Set<View> leftOutMessages = new HashSet<>();
        /** Whether the backdrop is being recorded now, when the soft edge mustn't draw itself into it. */
        boolean drawingBackdrop;
        /** How many times the messages were recorded into the backdrop. Read by tests. */
        int messagesRecorded;
        /** Whether the hairline runs along the bottom: Home's header has it, a chat's runs on into the messages (#537). */
        final boolean lined;
        /** For a message box, the id of the view drawing what's under it (#391). 0 for a header. */
        final int sourceId;
        /** For a message box, the id of its first button, which the pill's ends round about (#729). 0 for none. */
        int cornerId;
        @Nullable private WeakReference<View> corner;
        private final int[] cornerAt = new int[2];
        /** Whether a message box's glass stays dark whatever the theme. */
        private final boolean dark;
        /**
         * Whether a chat's message bar also records what the chat draws beside the view holding its messages, the
         * chat's theme picture (#966).
         */
        private final boolean behind;
        private final Set<View> leftOutBehind = new HashSet<>();
        private float lastSourceX = Float.NaN;
        private float lastSourceY = Float.NaN;
        /** Whether a message box takes the glass over itself, as a foreground, and not as its background. */
        final boolean over;
        /** Whether a message box's glass takes the place of its fill, which isn't drawn over it (#759). */
        final boolean replaces;
        @Nullable private GlassLens rim;
        private final RectF rimBox = new RectF();
        /** How many times the rim bend was asked for. Read by tests. */
        int bends;
        private boolean described;
        /** How far the glass reaches past the header's top and bottom edges, to cover the status bar. */
        int above;
        int below;
        /**
         * Whether Home's header shows nothing or sits behind the status bar whole, where the status bar is measured
         * from its top edge, and how far
         * the strip behind it fades out below it (#450).
         */
        boolean hollow;
        int stripTop;
        int stripBottom;
        int fade;
        /** How far Home's glass fades out below a header still showing, so it never ends on a hard line (#462). */
        int softEdge;
        /** Finds Home's stories row under the header. Null for a chat's header. */
        @Nullable private final TraySheen traySheen;
        /**
         * How far below the header's top the stories row ends while the glass tab bar's sheen runs on down over
         * it, 0 while it doesn't (#800).
         */
        int sheenTo;
        private boolean describedHollow;
        private int describedCovers = -1;

        @Nullable private RenderNode node;
        private int nodeBlurDp = -1;
        float nodePad;
        private int nodeAbove;
        private int nodeBelow;
        boolean recorded;
        /** How many times the backdrop was recorded. Read by tests. */
        int recordings;
        private float recordedLeft;
        private float recordedTop;
        private float recordedWide;
        private float recordedTall;
        private long recordedAt;
        private float lastX = Float.NaN;
        private float lastY = Float.NaN;
        private int lastWidth;
        private int lastHeight;

        Glass(View header, BooleanSupplier enabled, String family, int sourceId, boolean dark,
              @Nullable IntegerSetting tintSlider, boolean replaces) {
            this.header = header;
            this.enabled = enabled;
            this.family = family;
            this.tintSlider = tintSlider;
            this.sourceId = sourceId;
            this.dark = dark;
            this.behind = sourceId != 0 && !dark && FamilyNames.GLASS_CHAT.equals(family);
            this.replaces = sourceId != 0 && replaces;
            this.over = sourceId != 0 && !this.replaces && !(header instanceof ViewGroup);
            boolean home = sourceId == 0 && FamilyNames.HOME_TOP_BAR.equals(family);
            this.lined = sourceId == 0 && !FamilyNames.GLASS_CHAT.equals(family);
            this.frost = new Frost(this, header.getResources().getDisplayMetrics().density);
            this.reach = home ? new GlassReach() : null;
            this.traySheen = home ? new TraySheen() : null;
        }

        /** The view whose parent draws what's under the glass, under that parent: see {@link #host} and {@link #under}. */
        @Nullable
        View host() {
            return sourceId == 0 ? GlassTopBar.host(header) : under(header, sourceId);
        }

        /**
         * How strong the tint is, as a share of the standard one: the tab bar's opacity slider, which every glass
         * follows, times this glass's own slider when it has one. Read as it draws, so a move shows at once.
         */
        float tintScale() {
            float scale = GlassTabBar.opacityScale();
            IntegerSetting slider = tintSlider;
            return slider == null ? scale : scale * slider.get() / 100f;
        }

        /**
         * Whether this is a chat's message bar, the glass that follows the message bar's tint slider, with Rim around
         * the message bar on (D#966). Read as it draws. A story's reply box keeps its hairline.
         */
        boolean clearRim() {
            return tintSlider == Settings.GLASS_CHAT_BOX_OPACITY && Settings.GLASS_CHAT.get()
                    && Settings.GLASS_CHAT_BOX_RIM.get();
        }

        /** The background a message box had, drawn over its glass, or null when there's none to keep. */
        @Nullable
        Drawable kept() {
            return sourceId == 0 || over || replaces ? null : original;
        }

        @Override
        public void onViewAttachedToWindow(View view) {
            if (broken || observer != null) return;
            observer = header.getViewTreeObserver();
            observer.addOnPreDrawListener(this);
            // The glass goes on in a frame, and a still screen draws none.
            header.invalidate();
        }

        @Override
        public void onViewDetachedFromWindow(View view) {
            stopListening();
            takeOff();
            forgetBackdrop();
        }

        private void stopListening() {
            ViewTreeObserver listening = observer;
            observer = null;
            if (listening != null && listening.isAlive()) listening.removeOnPreDrawListener(this);
            else header.getViewTreeObserver().removeOnPreDrawListener(this);
        }

        @Override
        public boolean onPreDraw() {
            try {
                // A message box Instagram hides keeps no glass, so what it took off the views round it comes back (#759).
                if (!enabled.getAsBoolean() || (sourceId != 0 && !header.isShown())) {
                    takeOff();
                    return true;
                }
                putOn();
                // Instagram pads a chat's messages again each time the message bar changes height, so this frame
                // was laid out without the room the reach gives them and would show them a line or more off. The
                // reach has put it back, and the next frame lays it out, so this one isn't drawn (#757). Home's
                // feed is moved up and back the same way as it comes and goes (#1106). Never two in a row, so a
                // reach that moves something every frame still draws.
                ChatReach messages = chat;
                boolean moved = messages != null && messages.moved();
                if (reach != null && reach.moved() && header.isShown()) moved = true;
                if (moved && !heldBack) {
                    heldBack = true;
                    return false;
                }
                heldBack = false;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) record(SystemClock.uptimeMillis());
            } catch (Throwable failure) {
                // Instagram's header as it was, for as long as this header lives.
                broken = true;
                stopListening();
                try {
                    takeOff();
                } catch (Throwable ignored) {
                    // Already reporting the first failure.
                }
                HookStatus.threw(family, HOOK, failure);
            }
            return true;
        }

        private void putOn() {
            boolean night = (header.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
            Drawable now = over ? header.getForeground() : header.getBackground();
            if (now != frost) {
                original = now;
                if (over) header.setForeground(frost);
                else header.setBackground(frost);
            }
            on = true;
            if (sourceId != 0) {
                // A message box keeps what's round it as it is: the glass is only the pill.
                if (over) uncover();
                else if (replaces) uncoverInside();
                base = boxBase(over ? header.getBackground() : original, cleared.values(), dark, night);
                return;
            }
            View host = host();
            int wide = header.getWidth();
            // The views wrapped round the header, then the header's own, down to CLEAR_DEPTH.
            for (View at = header; host != null && at != host; ) {
                at = (View) at.getParent();
                clear(at, wide);
            }
            if (header instanceof ViewGroup) clearIn((ViewGroup) header, wide, 1);
            base = base(original, cleared.values(), night);
            int wasAbove = above;
            int wasBelow = below;
            boolean wasHollow = hollow;
            int wasSoftEdge = softEdge;
            int wasFade = fade;
            int wasSheenTo = sheenTo;
            reachUnder(host);
            // While the glass reaches over Home, slid away to the strip or not, with the glass tab bar's look on it.
            sheenTo = traySheen != null && reach != null && (softEdge > 0 || hollow) && GlassTabBar.onNow()
                    ? traySheen.end(header, reach.home()) : 0;
            // A header sliding only moves its node, and how far the glass reaches is drawn into that node.
            if (above != wasAbove || below != wasBelow || hollow != wasHollow || softEdge != wasSoftEdge
                    || fade != wasFade || sheenTo != wasSheenTo) {
                frost.invalidateSelf();
                if (edge != null) edge.invalidateSelf();
            }
        }

        /** Takes the feed behind the status bar, then works out how far the glass reaches over it. */
        private void reachUnder(@Nullable View host) {
            above = 0;
            below = 0;
            hollow = false;
            softEdge = 0;
            ChatReach messages = chat;
            if (messages != null) {
                if (host == null || !(host.getParent() instanceof ViewGroup)) {
                    messages.retreat();
                    band(null);
                    return;
                }
                ViewGroup source = (ViewGroup) host.getParent();
                // A chat's header never slides: the glass covers it and the status bar above it, no more.
                above = messages.reach(header, source, source.indexOfChild(host));
                band(messages.messages());
                return;
            }
            if (reach == null || host == null || !(host.getParent() instanceof ViewGroup)) return;
            ViewGroup source = (ViewGroup) host.getParent();
            int gap = reach.reach(header, source, source.indexOfChild(host));
            if (gap <= 0) return;
            int top = reach.headerTop(header);
            if (!described) {
                described = true;
                String how = reach.pulledUp() ? "feed pulled up " : "Instagram's feed already up ";
                Logger.printDebug(() -> "Top bar glass: " + how + gap + ", header at " + top + ", parents " + GlassReach.parents(header));
            }
            if (top == Integer.MIN_VALUE) return;
            // From the window's top edge down, even with the header slid partly away.
            above = Math.max(0, top);
            below = Math.max(0, gap - top - header.getHeight());
            // An empty frosted band across the feed helps nobody: only the strip behind the clock stays (#513).
            // Instagram slides the header itself up behind the status bar, not its views out of it, so a
            // header with no more than its divider still below the status bar leaves only that strip too (#450).
            float density = header.getResources().getDisplayMetrics().density;
            int slack = Math.max(1, Math.round(SLID_SLACK * density));
            hollow = showsNothing(header) || top + header.getHeight() - gap <= slack;
            stripTop = -top;
            stripBottom = gap - top;
            // Soft fade (#912) draws the fade out longer and starts it inside the header, eased at both ends.
            int[] reachAndFade = homeFade(softFade(), header.getHeight(), density);
            // The backdrop is recorded down to where the strip's fade ends, past a header slid away above it.
            if (hollow) {
                fade = reachAndFade[0];
                below = Math.max(below, stripBottom + fade - header.getHeight());
            } else {
                softEdge = reachAndFade[0];
                fade = reachAndFade[1];
            }
            if (hollow && !describedHollow) {
                describedHollow = true;
                Logger.printDebug(() -> "Top bar glass: only the strip behind the status bar, header at " + top + ", holding " + children(header));
            }
        }

        /**
         * Puts the soft edge on [messages], the view holding a chat's messages run on under the glass, and takes it
         * off the one that had it. A view with a foreground of Instagram's own is left without.
         */
        private void band(@Nullable View messages) {
            View was = banded;
            if (was == messages) return;
            if (was != null && edge != null && was.getForeground() == edge) was.setForeground(null);
            banded = null;
            if (messages == null || messages.getForeground() != null) return;
            if (edge == null) edge = new Edge(this);
            messages.setForeground(edge);
            banded = messages;
        }

        /** How far the soft edge under a chat's header fades out, in pixels: longer with Soft fade on (#912). */
        int edgeFade() {
            return edgeFadePx(softFade(), header.getResources().getDisplayMetrics().density);
        }

        /**
         * Takes the fill off the views drawn after a pill picture that cover the whole of it, and off the views in
         * them that do, down to {@link #CLEAR_DEPTH}: Instagram's text area sits in a row over its message
         * bar's pill, and the glass on the picture under them would never show (#391).
         */
        private void uncover() {
            ViewParent up = header.getParent();
            if (!(up instanceof ViewGroup) || header.getWidth() <= 0) return;
            ViewGroup parent = (ViewGroup) up;
            int at = parent.indexOfChild(header);
            if (at < 0) return;
            for (int i = at + 1, n = parent.getChildCount(); i < n; i++) uncover(parent.getChildAt(i), 1);
            describe("");
        }

        /** Takes the fill off the views in a row given the glass in its fill's place that cover the whole row (#759). */
        private void uncoverInside() {
            if (!(header instanceof ViewGroup) || header.getWidth() <= 0) return;
            ViewGroup row = (ViewGroup) header;
            for (int i = 0, n = row.getChildCount(); i < n; i++) uncover(row.getChildAt(i), 1);
            describe("the row in place of the hidden pill, ");
        }

        private void describe(String where) {
            if (cleared.size() == describedCovers) return;
            describedCovers = cleared.size();
            Logger.printDebug(() -> "Message box glass: on " + where + header.getClass().getSimpleName() + " alpha "
                    + header.getAlpha() + ", fills taken off " + takenOff());
        }

        private void uncover(View view, int depth) {
            if (!covers(view, header)) return;
            Drawable background = view.getBackground();
            if (background != null && !(background instanceof Frost)) {
                cleared.put(view, background);
                view.setBackground(null);
            }
            if (depth >= CLEAR_DEPTH || !(view instanceof ViewGroup)) return;
            ViewGroup group = (ViewGroup) view;
            for (int i = 0, n = group.getChildCount(); i < n; i++) uncover(group.getChildAt(i), depth + 1);
        }

        private String takenOff() {
            StringBuilder found = new StringBuilder();
            for (Map.Entry<View, Drawable> entry : cleared.entrySet()) {
                found.append(entry.getKey().getClass().getSimpleName()).append(' ')
                        .append(entry.getValue().getClass().getSimpleName()).append(", ");
            }
            return found.length() == 0 ? "none" : found.toString();
        }

        private void clearIn(ViewGroup group, int wide, int depth) {
            for (int i = 0, n = group.getChildCount(); i < n; i++) {
                View child = group.getChildAt(i);
                clear(child, wide);
                if (depth < CLEAR_DEPTH && child instanceof ViewGroup) clearIn((ViewGroup) child, wide, depth + 1);
            }
        }

        private void clear(View view, int wide) {
            Drawable background = view.getBackground();
            if (!fills(background) || view.getWidth() < wide - 1) return;
            cleared.put(view, background);
            view.setBackground(null);
        }

        private void takeOff() {
            if (!on) return;
            on = false;
            if (over) {
                if (header.getForeground() == frost) header.setForeground(original);
            } else if (header.getBackground() == frost) {
                header.setBackground(original);
            }
            for (Map.Entry<View, Drawable> entry : cleared.entrySet()) {
                if (entry.getKey().getBackground() == null) entry.getKey().setBackground(entry.getValue());
            }
            cleared.clear();
            original = null;
            if (reach != null) reach.retreat();
            if (chat != null) chat.retreat();
            band(null);
            above = 0;
            below = 0;
            hollow = false;
            softEdge = 0;
            sheenTo = 0;
        }

        private void forgetBackdrop() {
            recorded = false;
            lastX = Float.NaN;
            lastSourceX = Float.NaN;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && node != null) node.discardDisplayList();
            GlassLens lens = rim;
            rim = null;
            if (lens != null) lens.discard();
        }

        /**
         * Records the views drawn before the header in its host's parent, round the header and the blur's
         * reach past it, into the node at a quarter of their size. It references their render nodes, so a
         * post moving under the bar moves in the glass too. Recorded again when the header moves or every
         * {@link GlassTabBar#RECORD_EVERY_MS}, for views coming and going under it.
         */
        @RequiresApi(Build.VERSION_CODES.S)
        private void record(long now) {
            View host = host();
            if (host == null) {
                recorded = false;
                return;
            }
            ViewGroup source = (ViewGroup) host.getParent();
            int index = source.indexOfChild(host);
            int width = header.getWidth();
            int height = header.getHeight();
            View held = childIn(source, banded);
            View messages = messagesAfter(source, index, held);
            // The inbox's bar comes first in its parent, with only the chats run on under it after it (#1285).
            if (index < 0 || (index == 0 && messages == null) || width <= 0 || height <= 0) {
                recorded = false;
                return;
            }
            float x = 0f;
            float y = 0f;
            for (View at = header; at != source; at = (View) at.getParent()) {
                x += at.getX();
                y += at.getY();
                ViewGroup up = (ViewGroup) at.getParent();
                if (up != source) {
                    x -= up.getScrollX();
                    y -= up.getScrollY();
                }
            }
            int blurDp = Settings.GLASS_TAB_BAR_BLUR_RADIUS.get();
            int up = above;
            // A chat's messages are recorded down to where the soft edge over them fades out.
            // Before the bar too (#1285): the soft edge over them draws this recording below the bar.
            int down = held == null ? below + softEdge
                    : below + Math.max(0, Math.round(offsetIn(banded, source)[1] - y - height)) + edgeFade();
            // A chat's bar records again at once when the view holding the messages moves over the theme picture.
            float sourceX = behind ? source.getX() - source.getScrollX() : 0f;
            float sourceY = behind ? source.getY() - source.getScrollY() : 0f;
            boolean same = recorded && x == lastX && y == lastY && width == lastWidth && height == lastHeight
                    && blurDp == nodeBlurDp && up == nodeAbove && down == nodeBelow
                    && sourceX == lastSourceX && sourceY == lastSourceY;
            if (same && now - recordedAt < GlassTabBar.RECORD_EVERY_MS) return;
            // Where a blur draws nothing (#1210), the bar keeps the firmer tint it has with no recording.
            if (!BlurCheck.blurDraws() || tries.resting(now)) return;
            try {
                float density = header.getResources().getDisplayMetrics().density;
                float scale = 1f / DOWNSAMPLE;
                float pad = GlassBlur.radiusPx(blurDp, density);
                float wide = width + 2 * pad;
                float tall = height + up + down + 2 * pad;
                int nodeWidth = Math.max(1, (int) Math.ceil(wide * scale));
                int nodeHeight = Math.max(1, (int) Math.ceil(tall * scale));
                RenderNode backdrop = node;
                if (backdrop == null) {
                    backdrop = new RenderNode("hushgram-top-bar-glass");
                    node = backdrop;
                    nodeBlurDp = -1;
                }
                if (blurDp != nodeBlurDp) {
                    float blur = GlassBlur.effectRadius(blurDp, density, scale);
                    ColorMatrix saturate = new ColorMatrix();
                    saturate.setSaturation(1.5f);
                    ColorFilter colour = new ColorMatrixColorFilter(saturate);
                    backdrop.setRenderEffect(RenderEffect.createChainEffect(
                            RenderEffect.createColorFilterEffect(colour),
                            RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)));
                    nodeBlurDp = blurDp;
                }
                backdrop.setPosition(0, 0, nodeWidth, nodeHeight);
                float left = x - pad;
                float top = y - up - pad;
                Canvas recording = backdrop.beginRecording(nodeWidth, nodeHeight);
                try {
                    recording.scale(scale, scale);
                    drawUnder(recording, source, index, held, left, top, wide, tall);
                } finally {
                    backdrop.endRecording();
                }
                if (edge != null && !same) edge.invalidateSelf();
                nodePad = pad;
                nodeAbove = up;
                nodeBelow = down;
                recordedLeft = left;
                recordedTop = top;
                recordedWide = wide;
                recordedTall = tall;
                recordings++;
                recorded = true;
                recordedAt = now;
                lastX = x;
                lastY = y;
                lastWidth = width;
                lastHeight = height;
                lastSourceX = sourceX;
                lastSourceY = sourceY;
                tries.worked();
            } catch (Throwable failure) {
                // A recording cut short isn't shown: the bar draws its plain tint until one works.
                recorded = false;
                if (tries.failed(now)) HookStatus.threw(family, HOOK, failure);
            }
        }

        /**
         * Draws what's under the glass into [recording]: from [source]'s point at [left], [top], a box [wide] by
         * [tall], the bar's colour and over it the views before [index] in [source], then a chat's messages in
         * [held], the view in [source] holding them, when it comes after the bar.
         *
         * <p>Held before the bar, as the Messages inbox's frame is on some accounts, the messages are recorded in
         * their place among those views the way they are after it ({@link #recordMessages}), never drawn whole: the
         * view holding them has the soft edge on it, which draws this glass's backdrop, so a backdrop drawing that
         * view whole drew itself, and its render node held the backdrop that held it. The render thread's endless walk
         * through that crashed Instagram on opening the inbox (#1285).
         */
        private void drawUnder(Canvas recording, ViewGroup source, int index, @Nullable View held, float left,
                               float top, float wide, float tall) {
            recording.translate(-left, -top);
            recording.clipRect(left, top, left + wide, top + tall);
            // Where nothing draws, the glass shows the bar's own colour and not the sharp feed under it.
            recording.drawColor(base);
            if (behind) recordBehind(recording, source, top, tall);
            GlassTabBar.surfacePaths(source, index, leftOut);
            for (int i = 0; i < index; i++) {
                View sibling = source.getChildAt(i);
                if (sibling.getWidth() <= 0 || sibling.getBottom() <= top || sibling.getTop() >= top + tall) continue;
                if (sibling == held) {
                    if (held instanceof ViewGroup) recordMessages(recording, (ViewGroup) held);
                    continue;
                }
                Throwable leftOutDraw = GlassTabBar.drawLeavingOutSurfaces(recording, sibling, leftOut, 0);
                if (leftOutDraw != null) HookStatus.threw(family, HOOK + " view", leftOutDraw);
            }
            View messages = messagesAfter(source, index, held);
            if (messages != null) recordMessages(recording, (ViewGroup) messages);
        }

        /**
         * Draws into [recording], at [source]'s place, the views before [source] in its parent from [top] down
         * [tall]: a chat draws its theme picture beside the view holding the messages, not in it, so without them the
         * bar's glass showed the theme's colour in its place, the same wherever the keyboard moved the bar (#966).
         * Skipped while [source] fills itself. A view holding HushGram's own glass is left out, as that glass records
         * the messages, this bar with them, and the two would draw each other without end.
         */
        private void recordBehind(Canvas recording, ViewGroup source, float top, float tall) {
            if (fills(source.getBackground()) || !(source.getParent() instanceof ViewGroup)) return;
            ViewGroup parent = (ViewGroup) source.getParent();
            int index = parent.indexOfChild(source);
            float dx = source.getX() - source.getScrollX();
            float dy = source.getY() - source.getScrollY();
            float from = top + dy;
            GlassTabBar.surfacePaths(parent, index, leftOutBehind);
            int saved = recording.save();
            try {
                recording.translate(-dx, -dy);
                for (int i = 0; i < index; i++) {
                    View sibling = parent.getChildAt(i);
                    if (sibling.getVisibility() != View.VISIBLE || sibling.getWidth() <= 0 || sibling.getBottom() <= from
                            || sibling.getTop() >= from + tall || holdsGlass(sibling)) continue;
                    Throwable failed = GlassTabBar.drawLeavingOutSurfaces(recording, sibling, leftOutBehind, 0);
                    if (failed != null) HookStatus.threw(family, HOOK + " view", failed);
                }
            } finally {
                recording.restoreToCount(saved);
            }
        }

        /**
         * Draws what the glass last recorded under it into [canvas], full size and unblurred, with the header's top
         * left at the canvas's, and says whether there was a recording. Read by tests.
         */
        boolean replay(Canvas canvas) {
            View host = host();
            if (!recorded || host == null || !(host.getParent() instanceof ViewGroup)) return false;
            ViewGroup source = (ViewGroup) host.getParent();
            int index = source.indexOfChild(host);
            View held = childIn(source, banded);
            int saved = canvas.save();
            try {
                canvas.translate(-nodePad, -nodePad - nodeAbove);
                drawUnder(canvas, source, index, held, recordedLeft, recordedTop, recordedWide, recordedTall);
            } finally {
                canvas.restoreToCount(saved);
            }
            return true;
        }

        /**
         * Records a chat's [messages], drawn after the header (or the inbox's before it, #1285), running on under it
         * (#684). They're drawn past
         * the clip that keeps them below the header on screen, and without the soft edge over them, which draws
         * this backdrop itself. The views down to the list are drawn piece by piece and the list whole
         * ({@link ChatReach#pathTo}), so none of them cuts it off at the messages' top.
         */
        private void recordMessages(Canvas recording, ViewGroup messages) {
            drawingBackdrop = true;
            try {
                GlassTabBar.surfacePaths(messages, messages.getChildCount(), leftOutMessages);
                leftOutMessages.add(messages);
                ChatReach reach = chat;
                View list = reach == null ? null : reach.list();
                if (list != null) ChatReach.pathTo(list, messages, leftOutMessages);
                // The view with the soft edge and every view up to [messages] go piece by piece too, never whole: a view
                // drawn whole draws the ones in it by their render nodes, the soft edge's view's holding this backdrop.
                View edged = banded;
                if (edged != null && edged != messages) {
                    if (edged instanceof ViewGroup) leftOutMessages.add(edged);
                    ChatReach.pathTo(edged, messages, leftOutMessages);
                }
                // A pinned message's bar stays below the header, so the glass would only show it blurred up over its edge.
                View pinned = reach == null ? null : reach.pinned();
                Set<View> skipped = pinned == null ? Collections.emptySet() : Collections.singleton(pinned);
                Throwable failed = GlassTabBar.drawLeavingOut(recording, messages, leftOutMessages, skipped);
                if (failed != null) HookStatus.threw(family, HOOK + " view", failed);
                messagesRecorded++;
            } finally {
                drawingBackdrop = false;
            }
        }

        /** Draws the blurred backdrop over [bounds], the header's plus the reach past it, and says whether it did. */
        boolean drawBackdrop(Canvas canvas, Rect bounds) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !recorded || node == null
                    || !canvas.isHardwareAccelerated()) return false;
            int saved = canvas.save();
            try {
                canvas.clipRect(bounds);
                canvas.translate(-nodePad, -nodePad - nodeAbove);
                canvas.scale(DOWNSAMPLE, DOWNSAMPLE);
                canvas.drawRenderNode(node);
            } finally {
                canvas.restoreToCount(saved);
            }
            return true;
        }

        /**
         * Bends the blurred backdrop along [area]'s bottom edge as the glass tab bar's rim does (#513), in a band
         * the rim's share of half [across] deep, and says whether it drew. The lens's box runs [across] past the
         * other three edges, off the glass, so only the bottom one bends: the top is the screen's edge and the
         * sides run off it.
         */
        boolean bend(Canvas canvas, Rect area, float across) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !recorded || node == null) return false;
            bends++;
            int saved = canvas.save();
            try {
                canvas.clipRect(area);
                canvas.translate(area.left, area.top);
                rimBox.set(-across, -across, area.width() + across, area.height());
                return lens().paint(canvas, node, -nodePad - area.left, -nodePad - nodeAbove - area.top, DOWNSAMPLE,
                        area.width(), area.height(), rimBox, 0f, across);
            } finally {
                canvas.restoreToCount(saved);
            }
        }

        /**
         * Bends the blurred backdrop all the way round a message box's pill over [bounds], the way the glass tab
         * bar's rim bends round its own (#391), and says whether it drew. The canvas is already clipped to the pill.
         */
        boolean bendPill(Canvas canvas, Rect bounds) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !recorded || node == null) return false;
            bends++;
            int saved = canvas.save();
            try {
                canvas.translate(bounds.left, bounds.top);
                int height = bounds.height();
                rimBox.set(0, 0, bounds.width(), height);
                return lens().paint(canvas, node, -nodePad - bounds.left, -nodePad - nodeAbove - bounds.top, DOWNSAMPLE,
                        bounds.width(), height, rimBox, pillRadius(bounds), height);
            } finally {
                canvas.restoreToCount(saved);
            }
        }

        /**
         * How round a message box's pill over [bounds] is at its ends: fully, unless its first button sits nearer
         * the end than half the box's height. Bigger text makes the box taller while Instagram keeps its buttons
         * the same size, the same distance from its edges (#729), so the ends then round about the button and it
         * stays in the middle of the curve, not out in the corner.
         */
        float pillRadius(Rect bounds) {
            float full = bounds.height() / 2f;
            View button = corner();
            if (button == null || !button.isShown() || button.getWidth() == 0) return full;
            header.getLocationInWindow(cornerAt);
            int boxLeft = cornerAt[0] + bounds.left;
            button.getLocationInWindow(cornerAt);
            float round = cornerAt[0] - boxLeft + button.getWidth() / 2f;
            return round > 0 && round < full ? round : full;
        }

        /** The box's first button, found beside it by its id, or null. */
        @Nullable
        private View corner() {
            if (cornerId == 0) return null;
            View known = corner == null ? null : corner.get();
            if (known != null && known.isAttachedToWindow()) return known;
            ViewParent up = header.getParent();
            View found = up instanceof View ? ((View) up).findViewById(cornerId) : null;
            corner = found == null ? null : new WeakReference<>(found);
            return found;
        }

        private GlassLens lens() {
            GlassLens lens = rim;
            if (lens == null) {
                lens = new GlassLens(true);
                rim = lens;
            }
            return lens;
        }
    }

    /**
     * The header's background while the glass is on: the blur, the tint over it and, on Home, the hairline, with
     * the glass tab bar's rim bend and sheen while that's on (#513).
     */
    static final class Frost extends Drawable {
        final Glass glass;
        private final Paint paint = new Paint();
        private final Paint sheen = new Paint();
        private final Rect area = new Rect();
        private final int hairline;
        /** A message box's pill, and the hairline rim round it (#391). */
        private final Path pill = new Path();
        private final RectF pillBox = new RectF();
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        /** The hairline rim's width, and the clear rim's (D#966), in pixels. */
        private final float thinWidth;
        private final float clearWidth;
        private int sheenTop = Integer.MIN_VALUE;
        private int sheenBottom;
        private boolean sheenDark;
        private float sheenScale = Float.NaN;
        /** Keeps what's under it as much as its gradient is opaque: the strip's fade (#450). */
        private final Paint fader = new Paint();
        private int fadeFrom = Integer.MIN_VALUE;
        private int fadeTo;
        private boolean fadeSoft;
        /** Whether the last draw put the sheen on. Read by tests. */
        boolean sheened;

        Frost(Glass glass, float density) {
            this.glass = glass;
            this.hairline = Math.max(1, Math.round(density / 2f));
            thinWidth = Math.max(1f, density / 2f);
            clearWidth = Math.max(1f, density * BOX_RIM_DP);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(thinWidth);
            fader.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;
            if (glass.sourceId != 0) {
                drawPill(canvas, bounds);
                return;
            }
            int base = glass.base;
            // Past the header's edges over the status bar: nothing clips a background's own node there.
            boolean hollow = glass.hollow;
            if (hollow) {
                area.set(bounds.left, bounds.top + glass.stripTop, bounds.right, bounds.top + glass.stripBottom + glass.fade);
            } else {
                area.set(bounds.left, bounds.top - glass.above, bounds.right, bounds.bottom + glass.below + glass.softEdge);
            }
            // The strip fades out under the status bar and Home's glass below its header, so each is drawn in a
            // layer the fade can thin (#450, #462).
            boolean fades = hollow || glass.softEdge > 0;
            // Over Home's stories row the sheen runs on to the row's bottom, whole through the fade, so the row and
            // the header, or the strip left of it once it slid away, read as one pane of glass (#800).
            int sheenTo = glass.sheenTo <= 0 ? Integer.MIN_VALUE : bounds.top + glass.sheenTo;
            boolean runsOn = sheenTo > area.bottom && GlassTabBar.onNow();
            int layer = fades ? canvas.saveLayer(area.left, area.top, area.right, area.bottom, null) : -1;
            try {
                drawGlass(canvas, bounds, base, !runsOn);
                if (fades) fadeOut(canvas, area.bottom - glass.fade);
            } finally {
                if (layer >= 0) canvas.restoreToCount(layer);
            }
            if (runsOn) {
                sheened = true;
                keepSheen(GlassTabBar.isDark(base), area.top, sheenTo);
                canvas.drawRect(area.left, area.top, area.right, sheenTo, sheen);
            }
            // Soft fade leaves the hairline off too, so nothing marks where the bar ends (#912).
            if (!glass.lined || fades || softFade()) return;
            paint.setColor(hairline(base));
            canvas.drawRect(area.left, area.bottom - hairline, area.right, area.bottom, paint);
        }

        /** The blur over [area], its rim bend and the tint over it, and the sheen too when [withSheen]. */
        private void drawGlass(Canvas canvas, Rect bounds, int base, boolean withSheen) {
            boolean blurred = glass.drawBackdrop(canvas, area);
            // Every header follows the glass tab bar's pill: its rim bend, measured on the header, and its sheen.
            boolean likeTabBar = GlassTabBar.onNow();
            // Not where a chat's glass runs on over the messages: drawn whole along the header's bottom edge, right
            // where the soft edge starts, the bend showed as a sharp line across the fade (D#966). Home's header
            // bends inside the layer its fade thins, so it keeps it.
            if (blurred && likeTabBar && GlassTabBar.bendsNow() && glass.banded == null) {
                glass.bend(canvas, area, Math.min(area.height(), bounds.height()));
            }
            paint.setColor(GlassTabBar.tint(base, blurred, glass.tintScale()));
            canvas.drawRect(area, paint);
            sheened = likeTabBar;
            if (likeTabBar && withSheen) {
                keepSheen(GlassTabBar.isDark(base), area.top, area.bottom);
                canvas.drawRect(area, sheen);
            }
        }

        /** Thins what's drawn in [area] from whole at [from] to nothing at its bottom. */
        private void fadeOut(Canvas canvas, int from) {
            boolean soft = softFade();
            if (fadeFrom != from || fadeTo != area.bottom || fadeSoft != soft) {
                fadeFrom = from;
                fadeTo = area.bottom;
                fadeSoft = soft;
                fader.setShader(fadeShader(from, area.bottom, soft));
            }
            canvas.drawRect(area.left, from, area.right, area.bottom, fader);
        }

        /**
         * A message box's glass (#391): the blur and tint inside a pill with fully round ends, with the glass tab
         * bar's rim bend and sheen while that's on, a hairline rim round it, then the box's own background over
         * it, so an outline Instagram draws on it stays.
         */
        private void drawPill(Canvas canvas, Rect bounds) {
            float radius = glass.pillRadius(bounds);
            pillBox.set(bounds);
            pill.rewind();
            pill.addRoundRect(pillBox, radius, radius, Path.Direction.CW);
            int saved = canvas.save();
            try {
                canvas.clipPath(pill);
                boolean blurred = glass.drawBackdrop(canvas, bounds);
                boolean likeTabBar = GlassTabBar.onNow();
                if (blurred && likeTabBar && GlassTabBar.bendsNow()) glass.bendPill(canvas, bounds);
                paint.setColor(GlassTabBar.tint(glass.base, blurred, glass.tintScale()));
                canvas.drawRect(bounds, paint);
                sheened = likeTabBar;
                if (likeTabBar) {
                    keepSheen(GlassTabBar.isDark(glass.base), bounds.top, bounds.bottom);
                    canvas.drawRect(bounds, sheen);
                }
            } finally {
                canvas.restoreToCount(saved);
            }
            boolean clear = glass.clearRim();
            rim.setStrokeWidth(clear ? clearWidth : thinWidth);
            float inset = rim.getStrokeWidth() / 2f;
            pillBox.inset(inset, inset);
            rim.setColor(clear ? boxRim(glass.base) : hairline(glass.base));
            canvas.drawRoundRect(pillBox, radius - inset, radius - inset, rim);
            Drawable kept = glass.kept();
            if (kept == null) return;
            kept.setBounds(bounds);
            kept.draw(canvas);
        }

        /**
         * Makes the sheen's gradient again when its [top], [bottom], shade or tint changed. It thins with the tint, as
         * the tab bar's does, so glass with the tint taken to 0 is even from top to bottom (#875).
         */
        private void keepSheen(boolean dark, int top, int bottom) {
            float scale = glass.tintScale();
            if (sheenTop == top && sheenBottom == bottom && sheenDark == dark && sheenScale == scale) return;
            sheenTop = top;
            sheenBottom = bottom;
            sheenDark = dark;
            sheenScale = scale;
            sheen.setShader(new LinearGradient(0, top, 0, bottom,
                    GlassTabBar.sheenTop(dark, scale), 0x00ffffff, Shader.TileMode.CLAMP));
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { }
        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * The soft edge under a chat's header (#684), the foreground of the view holding the messages: the header's
     * glass carried on over the top of the messages and faded out over {@link #STRIP_FADE}, so they come out of
     * the blur and don't meet it at a hard line. Instagram draws the messages after the header, so only a
     * foreground of theirs gets over them.
     */
    static final class Edge extends Drawable {
        private final Glass glass;
        private final Paint paint = new Paint();
        private final Paint fader = new Paint();
        private final Rect strip = new Rect();
        private int fadeFor = -1;
        private boolean fadeSoft;
        /** How many times the edge drew. Read by tests. */
        int draws;

        Edge(Glass glass) {
            this.glass = glass;
            fader.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        }

        @Override
        public void draw(Canvas canvas) {
            Glass owner = glass;
            View messages = owner.banded;
            // Drawn into the backdrop, the edge would draw the backdrop into itself.
            if (owner.drawingBackdrop || !owner.on || !owner.recorded || messages == null || Float.isNaN(owner.lastX)) return;
            Rect bounds = getBounds();
            int fade = Math.min(owner.edgeFade(), bounds.height());
            if (bounds.isEmpty() || fade <= 0) return;
            // Over a pinned message's bar the edge would only blur the bar's own top, so it ends on the header there (#900).
            View pinned = owner.chat == null ? null : owner.chat.pinned();
            if (pinned != null && topIn(pinned, messages) < fade) return;
            // Where the messages' top is under the header, in the header's own coordinates the backdrop is drawn in.
            // The messages may sit a view or two inside the header's parent (#1285).
            View host = owner.host();
            if (host == null || !(host.getParent() instanceof View)) return;
            float[] at = offsetIn(messages, (View) host.getParent());
            int dx = Math.round(at[0] - owner.lastX);
            int dy = Math.round(at[1] - owner.lastY);
            int layer = canvas.saveLayer(bounds.left, bounds.top, bounds.right, bounds.top + fade, null);
            try {
                int saved = canvas.save();
                try {
                    canvas.translate(bounds.left - dx, bounds.top - dy);
                    strip.set(dx, dy, dx + bounds.width(), dy + fade);
                    boolean blurred = owner.drawBackdrop(canvas, strip);
                    paint.setColor(GlassTabBar.tint(owner.base, blurred, owner.tintScale()));
                    canvas.drawRect(strip, paint);
                } finally {
                    canvas.restoreToCount(saved);
                }
                boolean soft = softFade();
                if (fadeFor != fade || fadeSoft != soft) {
                    fadeFor = fade;
                    fadeSoft = soft;
                    fader.setShader(fadeShader(0, fade, soft));
                }
                canvas.translate(bounds.left, bounds.top);
                canvas.drawRect(0, 0, bounds.width(), fade, fader);
            } finally {
                canvas.restoreToCount(layer);
            }
            draws++;
        }

        /** How far below [parent]'s top [view], somewhere in it, starts. */
        private static float topIn(View view, View parent) {
            float top = 0f;
            for (View at = view; at != parent; at = (View) at.getParent()) {
                top += at.getY();
                if (!(at.getParent() instanceof View)) break;
            }
            return top;
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { }
        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** How many times the soft edge over [messages] drew, or -1 when it has none (#684). */
    static int edgeDraws(View messages) {
        Drawable foreground = messages.getForeground();
        return foreground instanceof Edge ? ((Edge) foreground).draws : -1;
    }

    /** The hairline's colour along the bottom of a bar tinted from [base]. */
    static int hairline(int base) {
        return GlassTabBar.isDark(base) ? HAIRLINE_DARK : HAIRLINE_LIGHT;
    }

    /** The clear rim round a chat's message bar on glass of [base] (D#966): light on dark glass, dark on light. */
    static int boxRim(int base) {
        return GlassTabBar.isDark(base) ? BOX_RIM_DARK : BOX_RIM_LIGHT;
    }
}
