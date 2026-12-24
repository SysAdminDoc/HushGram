/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.stories;

import android.content.Context;
import android.view.View;
import android.view.ViewParent;

import java.util.List;

import app.hushgram.extension.instagram.misc.BoxedColors;
import app.hushgram.extension.instagram.misc.CustomAccent;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.Logger;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Helper for the "Story ring size" patch.
 *
 * <p>Instagram works out the size of each item in the stories row from the screen's width: about
 * 3.75 items a screen, kept between 66dp and 100dp. The ring, the picture inside it and the space
 * around it all follow from that one size. The patch passes the size through {@link #size} wherever
 * Instagram settles it, so everything in the row grows or shrinks together.
 *
 * <p>The ring itself is one view that builds its gradient from the colors and stops it was given,
 * in its static builder and, on most builds, in a setter of its own that the stories row goes
 * through. The patch passes those through {@link #colors} first in each, which swaps the colors of
 * Instagram's own story gradient for the chosen ones. Nothing is kept: Instagram still holds its
 * own colors, and asks again each time a ring is measured or bound to another story. Compose
 * screens build their default ring apart from the view, and pass its colors through
 * {@link #defaultColors}, and the chat list's rings make their brush from a list of Compose colors
 * that goes through {@link #brush}. The spinning ring around a group of profile pictures pairs
 * each of its colors with a stop itself, and each goes through {@link #composeStop}.
 *
 * <p>The view also reads the width of its ring wherever it measures or draws one, and the patch
 * passes each read through {@link #thickness} (#528).
 */
public final class StoryRing {
    /**
     * The four stops of Instagram's own story gradient, the yellow to lavender one around a story
     * that hasn't been watched. No other ring has them: Close Friends, subscribers and a Live's
     * pink are one flat color from 0 to 1, and the rainbow has seven. The patch fails unless the
     * app still builds its default ring with these.
     */
    static final float FIRST_STOP = 0.1435f;
    static final float SECOND_STOP = 0.3779f;
    static final float THIRD_STOP = 0.6071f;
    static final float FOURTH_STOP = 0.831f;
    /** How far a stop may be from its number and still be it, since Instagram keeps them as doubles. */
    private static final float STOP_SLACK = 0.001f;

    private static final float[] INSTAGRAM_STOPS = {FIRST_STOP, SECOND_STOP, THIRD_STOP, FOURTH_STOP};

    /** The view holding the stories row at the top of Home, under the name Instagram's resources give it. */
    public static final String TRAY = "reels_tray_container";
    /** How many levels up from a ring to look for {@link #TRAY}. A ring in the row sits six below it. */
    static final int TRAY_DEPTH = 12;
    /**
     * Where Instagram moves the stories row while it floats over Home's feed (#1163), out of
     * {@link #TRAY}, under the name Instagram's resources give it. Its rings are the row's too.
     */
    public static final String FLOATING_TRAY = "overlay_stories_tray_container";
    /** The list of highlights on a profile, under the name Instagram's resources give it (#1036). */
    public static final String HIGHLIGHTS = "highlights_reel_tray_recycler_view";
    /** How many levels up from a ring to look for {@link #HIGHLIGHTS}. A highlight's ring sits four below it. */
    static final int HIGHLIGHTS_DEPTH = 8;
    /** Counted each time a highlight's ring skips its draw. */
    static final String HIGHLIGHT_RINGS = "highlight ring draws skipped";

    private static volatile boolean logged;
    private static volatile boolean colorLogged;
    private static volatile boolean hideLogged;
    private static volatile boolean trayLogged;
    private static volatile boolean highlightsLogged;
    /** {@link #TRAY}'s id once found, 0 until then. Tests set it, since their resources don't have it. */
    static volatile int trayId;
    /** {@link #FLOATING_TRAY}'s id once looked up, -1 when the build has none, 0 before. Tests set it. */
    static volatile int floatingTrayId;
    /** {@link #HIGHLIGHTS}' id once found, 0 until then. Tests set it, since their resources don't have it. */
    static volatile int highlightsId;

    private StoryRing() {
    }

    /**
     * Injected right after Instagram settles a stories row item's size, in pixels. Answers [size]
     * times the chosen share while the switch is on, and [size] itself otherwise, or when anything
     * goes wrong. Never throws, and never waits for the settings: before they're ready the row keeps
     * Instagram's size.
     */
    public static float size(float size) {
        try {
            HookStatus.invoked(FamilyNames.STORY_RING);
            if (!(size > 0f) || !Utils.settingsReady() || !Settings.STORY_RING.get()) return size;
            StoryRingSize chosen = Settings.STORY_RING_SCALE.get();
            if (chosen == null || chosen == StoryRingSize.INSTAGRAM) return size;
            if (!logged) {
                logged = true;
                Logger.printDebug(() -> "Story ring size: drawing the stories row at " + chosen.percent() + "%");
            }
            return size * chosen.scale;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_RING, "ring size", failure);
            return size;
        }
    }

    /**
     * Injected first where a ring builds its gradient, with the colors and the stops it was given.
     * Answers the chosen color's shades, as many as Instagram gave, when these are Instagram's own
     * story gradient and the switch is on. Answers [colors] itself for every other ring (Close
     * Friends, subscribers, a Live's pink, the rainbow, a spinner that is loading), for Instagram's
     * own choice, while paused or before the settings are ready, and when anything goes wrong. It
     * never changes the array it was given, which Instagram keeps, and never throws.
     *
     * <p>A watched story's ring isn't built here at all, so it stays grey. A Live that Instagram
     * rings with its story gradient rather than its pink takes the chosen color too, since it is
     * the same gradient, and keeps its LIVE badge.
     */
    public static int[] colors(int[] colors, float[] stops) {
        try {
            HookStatus.invoked(FamilyNames.STORY_RING);
            if (!instagramsOwn(colors, stops) || !Utils.settingsReady() || !Settings.STORY_RING.get()) return colors;
            StoryRingColor chosen = Settings.STORY_RING_COLOR.get();
            int[] shades = shades(chosen, colors.length);
            if (shades == null) return colors;
            if (!colorLogged) {
                colorLogged = true;
                Logger.printDebug(() -> "Story ring size: drawing unwatched story rings in " + chosen.name());
            }
            return shades;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_RING, "ring color", failure);
            return colors;
        }
    }

    /**
     * Injected first in the ring view's own draw (#719). Answers 1, so the ring draws nothing this
     * frame, while Hide rings outside the stories row is on and [ring] sits anywhere but inside the
     * stories row at the top of Home: a post's header, a comment, a reel, a profile. The picture
     * inside the ring is a view of its own and stays. Answers 0, and Instagram draws the ring, in
     * the stories row, while the switch is off or paused, before the settings are ready, when the
     * row's id can't be found and when anything goes wrong.
     *
     * <p>Hide highlight rings answers 1 as well for a ring in the list of highlights on a profile
     * (#1036), so a highlight shows its cover without the ring a new story in it adds. Every other
     * ring draws as the other switch says. Never throws.
     */
    public static int hides(View ring) {
        try {
            HookStatus.invoked(FamilyNames.STORY_RING);
            if (ring == null || !Utils.settingsReady() || !Settings.STORY_RING.get()) return 0;
            if (Settings.HIDE_OTHER_STORY_RINGS.get()) {
                int tray = trayId(ring);
                int floating = floatingTrayId(ring);
                if (tray != 0 && !inside(ring, tray, TRAY_DEPTH) && (floating <= 0 || !inside(ring, floating, TRAY_DEPTH))) {
                    if (!hideLogged) {
                        hideLogged = true;
                        Logger.printDebug(() -> "Story ring size: hiding rings outside the stories row");
                    }
                    return 1;
                }
            }
            if (Settings.HIDE_HIGHLIGHT_RINGS.get()) {
                int highlights = highlightsId(ring);
                if (highlights != 0 && inside(ring, highlights, HIGHLIGHTS_DEPTH)) {
                    HookStatus.counted(FamilyNames.STORY_RING, HIGHLIGHT_RINGS);
                    return 1;
                }
            }
            return 0;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_RING, "hide ring", failure);
            return 0;
        }
    }

    /**
     * Injected where Compose screens turn the default ring's colors into an array, the ring their
     * unwatched stories get (#528). The ring view's builder never sees those, so a picked color
     * left them in Instagram's gradient. Answers the chosen color's shades, as many as Instagram
     * gave, while the switch is on, and [colors] itself otherwise. Never throws.
     */
    public static int[] defaultColors(int[] colors) {
        try {
            HookStatus.invoked(FamilyNames.STORY_RING);
            if (colors == null || !Utils.settingsReady() || !Settings.STORY_RING.get()) return colors;
            int[] shades = shades(Settings.STORY_RING_COLOR.get(), colors.length);
            return shades == null ? colors : shades;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_RING, "Compose ring color", failure);
            return colors;
        }
    }

    /** What's counted each time a ring on the chat list takes the chosen color. */
    static final String CHAT_LIST = "chat list story rings given the ring color";

    /**
     * Injected first in the brush the chat list's story rings are made with (#187), with the list of
     * Compose colors it pairs with the default ring's four stops: Compose's own yellow, orange, pink and
     * purple, or the ones the server sends. Those rings never see the default ring, so a picked color
     * left them in Instagram's gradient. Answers the chosen color's shades in a list of their own, boxed
     * as Instagram's are, for four colors that aren't all one while the switch is on, as {@link #colors}
     * does for the ring view. Answers [colors] itself for any other list, one it can't read included,
     * and never changes it. Never throws.
     */
    public static List<?> brush(List<?> colors) {
        try {
            HookStatus.invoked(FamilyNames.STORY_RING);
            if (colors == null || colors.size() != INSTAGRAM_STOPS.length) return colors;
            if (!Utils.settingsReady() || !Settings.STORY_RING.get()) return colors;
            int[] shades = shades(Settings.STORY_RING_COLOR.get(), colors.size());
            if (shades == null) return colors;
            int[] argb = BoxedColors.argb(colors);
            if (argb == null || !instagramsOwn(argb, INSTAGRAM_STOPS)) return colors;
            List<Object> boxed = BoxedColors.boxed(colors.get(0), shades);
            if (boxed == null) return colors;
            HookStatus.counted(FamilyNames.STORY_RING, CHAT_LIST);
            return boxed;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_RING, "chat list ring color", failure);
            return colors;
        }
    }

    /** What's counted each time the spinning ring around a group of profile pictures takes the chosen color. */
    static final String GROUP = "group story rings given the ring color";

    /** The low half of a Compose color, which holds its color space and is all zero for an sRGB one. */
    private static final long COLOR_SPACE = 0xffffffffL;

    /**
     * Injected right before the spinning ring around a group of profile pictures pairs each of its
     * colors with one of the default ring's four stops (#187), with that stop and the Compose color it
     * gets: Instagram's yellow, orange, pink and purple from Compose's palette. That ring never sees
     * the default ring or the chat list's brush. Answers the chosen color's shade for that stop, as a
     * Compose color, while the switch is on and a color is picked, and [color] for any other stop and
     * a color outside sRGB. Counted once a ring, at its first stop. Never throws.
     */
    public static long composeStop(float stop, long color) {
        try {
            HookStatus.invoked(FamilyNames.STORY_RING);
            int at = stopAt(stop);
            if (at < 0 || (color & COLOR_SPACE) != 0) return color;
            if (!Utils.settingsReady() || !Settings.STORY_RING.get()) return color;
            int[] shades = shades(Settings.STORY_RING_COLOR.get(), INSTAGRAM_STOPS.length);
            if (shades == null) return color;
            if (at == 0) HookStatus.counted(FamilyNames.STORY_RING, GROUP);
            return (long) shades[at] << 32;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_RING, "group ring color", failure);
            return color;
        }
    }

    /**
     * {@link #composeStop(float, long)} for a build whose group ring boxes each stop as a Float before
     * pairing it (457's 386314341). Anything but a Float keeps [color]. Never throws.
     */
    public static long composeBoxedStop(Object stop, long color) {
        return stop instanceof Float ? composeStop((Float) stop, color) : color;
    }

    /** Which of the default ring's four stops [stop] is, first to last, or -1 for none of them. */
    public static int stopAt(float stop) {
        for (int at = 0; at < INSTAGRAM_STOPS.length; at++) {
            if (Math.abs(stop - INSTAGRAM_STOPS[at]) <= STOP_SLACK) return at;
        }
        return -1;
    }

    /**
     * Whether a parent of [ring], no more than {@link #TRAY_DEPTH} levels up, has the id [tray]. A
     * ring in the stories row is six levels below the row's container, and every other ring is
     * under no such container at all.
     */
    static boolean inside(View ring, int tray) {
        return inside(ring, tray, TRAY_DEPTH);
    }

    /** Whether a parent of [ring], no more than [depth] levels up, has the id [tray]. */
    static boolean inside(View ring, int tray, int depth) {
        ViewParent parent = ring.getParent();
        for (int level = 0; level < depth && parent instanceof View; level++) {
            if (((View) parent).getId() == tray) return true;
            parent = parent.getParent();
        }
        return false;
    }

    /** The id of the stories row's container, looked up once. 0 while it can't be found. */
    private static int trayId(View ring) {
        int known = trayId;
        if (known != 0) return known;
        Context context = ring.getContext();
        known = context.getResources().getIdentifier(TRAY, "id", Utils.resourcePackage(context));
        if (known == 0) {
            if (!trayLogged) {
                trayLogged = true;
                Logger.printDebug(() -> "Story ring size: no " + TRAY + " id, so every ring stays");
            }
            return 0;
        }
        trayId = known;
        return known;
    }

    /** The id of the container the row floats in, looked up once, or -1 when the build has none. */
    private static int floatingTrayId(View ring) {
        int known = floatingTrayId;
        if (known != 0) return known;
        Context context = ring.getContext();
        known = context.getResources().getIdentifier(FLOATING_TRAY, "id", Utils.resourcePackage(context));
        floatingTrayId = known == 0 ? -1 : known;
        return floatingTrayId;
    }

    /** The id of the list of highlights on a profile, looked up once. 0 while it can't be found. */
    private static int highlightsId(View ring) {
        int known = highlightsId;
        if (known != 0) return known;
        Context context = ring.getContext();
        known = context.getResources().getIdentifier(HIGHLIGHTS, "id", Utils.resourcePackage(context));
        if (known == 0) {
            if (!highlightsLogged) {
                highlightsLogged = true;
                Logger.printDebug(() -> "Story ring size: no " + HIGHLIGHTS + " id, so highlight rings stay");
            }
            return 0;
        }
        highlightsId = known;
        return known;
    }

    /**
     * Injected right after the ring view reads the width of its ring, the one around an unwatched
     * story or the thinner one around a watched story (#528). Answers [width] times the chosen
     * share while the switch is on, and [width] itself otherwise, or when anything goes wrong.
     * Instagram keeps its own width and the ring is measured from the answer, so a thicker ring
     * grows inward from where its outer edge was and never past the view. Never throws.
     */
    public static float thickness(float width) {
        try {
            HookStatus.invoked(FamilyNames.STORY_RING);
            if (!(width > 0f) || !Utils.settingsReady() || !Settings.STORY_RING.get()) return width;
            StoryRingThickness chosen = Settings.STORY_RING_THICKNESS.get();
            if (chosen == null || chosen == StoryRingThickness.INSTAGRAM) return width;
            return width * chosen.scale;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.STORY_RING, "ring thickness", failure);
            return width;
        }
    }

    /**
     * Whether Ring color is drawing unwatched story rings in a color of its own: the switch on, a
     * color other than Instagram's picked (Custom only once a color is typed for it), and the patch
     * in this build. Story rings in the accent color leaves those rings to it, so the two never
     * answer the same ring.
     */
    public static boolean picksColor() {
        if (!Utils.settingsReady() || !Settings.STORY_RING.get()) return false;
        return shades(Settings.STORY_RING_COLOR.get(), 2) != null && PatchFamily.STORY_RING.inBuild();
    }

    /**
     * The chosen color's shades for a gradient of {@code count} stops, or null to keep Instagram's.
     * Custom (#696) takes the colors typed for it: the first alone draws the ring in that one color,
     * and an end color makes it fade from the first to that. With no first color, or one that isn't
     * a color, Custom keeps Instagram's.
     */
    static int[] shades(StoryRingColor chosen, int count) {
        if (chosen == null) return null;
        if (chosen != StoryRingColor.CUSTOM) return chosen.colors(count);
        Integer from = typed(Settings.STORY_RING_CUSTOM.get());
        if (from == null) return null;
        Integer to = typed(Settings.STORY_RING_CUSTOM_END.get());
        return StoryRingColor.gradient(from, to == null ? from : to, count);
    }

    /** A color typed for Custom, opaque, or null when nothing is typed or it isn't a color. */
    static Integer typed(String text) {
        String color = CustomAccent.normalize(text);
        return color == null ? null : 0xFF000000 | Integer.parseInt(color.substring(1), 16);
    }

    /**
     * Whether these are the colors and stops of Instagram's own story gradient: its four stops,
     * and more than one color between them. A ring of one color is a state, never a story's.
     */
    public static boolean instagramsOwn(int[] colors, float[] stops) {
        if (colors == null || stops == null) return false;
        if (colors.length != INSTAGRAM_STOPS.length || stops.length != INSTAGRAM_STOPS.length) return false;
        for (int at = 0; at < INSTAGRAM_STOPS.length; at++) {
            if (!(Math.abs(stops[at] - INSTAGRAM_STOPS[at]) <= STOP_SLACK)) return false;
        }
        for (int at = 1; at < colors.length; at++) {
            if (colors[at] != colors[0]) return true;
        }
        return false;
    }
}
